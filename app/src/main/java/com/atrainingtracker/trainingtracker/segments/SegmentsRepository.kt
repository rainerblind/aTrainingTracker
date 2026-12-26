/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.segments

import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.GradeFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaSegment
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaStream
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicLong

@Suppress("ConstructorParameterNaming")
data class SegmentSummary @JvmOverloads constructor(
    val stravaId: Long,
    val name: String,
    val bSportType: BSportType,
    val climbCategory_raw: Int,
    val climbCategory: String,
    val prTime_raw: Int,
    val prTime: String,
    val city: String,
    val distance: String,
    val distance_raw: Double,
    val averageGrade_raw: Double,
    val averageGrade: String,
    val maxGrade: String,
    val elevationGain_raw: Double, // necessary for sorting
    val elevationGain: String,
    val elevationMin: String,
    val elevationMax: String,
    val map_polyline: String,
    // Persisted spatial bounds (ATT-352)
    val minLat: Double? = null,
    val minLng: Double? = null,
    val maxLat: Double? = null,
    val maxLng: Double? = null,
    val syncedAt: Long = 0L
)

data class SegmentWithPath(
    val summary: SegmentSummary,
    val path: List<PathPoint>,
    val latLngs: List<LatLng> = path.map { it.latLng }
)

private fun StravaSegment.toBSportType(): BSportType = when {
    activityType.equals("Ride", ignoreCase = true) -> BSportType.BIKE
    activityType.equals("Run", ignoreCase = true) -> BSportType.RUN
    else -> BSportType.UNKNOWN
}

/**
 * Extension function to convert a StravaSegment (API Model)
 * to a SegmentSummary (Internal App Model).
 */
private fun StravaSegment.toSummary(): SegmentSummary {
    val sportType = toBSportType()
    val tf = TimeFormatter()
    val df = DistanceFormatter()
    val af = AltitudeFormatter()
    val gf = GradeFormatter()
    val locale = java.util.Locale.getDefault()
    val elevationGain = this.totalElevationGain ?: (this.elevationHigh - this.elevationLow)

    return SegmentSummary(
        stravaId = this.id,
        name = this.name,
        bSportType = sportType,
        climbCategory_raw = this.climbCategory,
        climbCategory = StravaHelper.translateClimbCategory(this.climbCategory),
        prTime_raw = this.prTime ?: 0,
        prTime = if (this.prTime != null) tf.format(this.prTime) else "",
        city = this.city ?: "",
        distance = df.format_with_units(this.distance),
        distance_raw = this.distance,
        averageGrade_raw = this.averageGrade,
        averageGrade = gf.formatAverage(this.averageGrade, locale),
        maxGrade = gf.formatMax(this.maximumGrade, locale),
        elevationGain_raw = elevationGain,
        elevationGain = af.format_with_units(elevationGain),
        elevationMin = af.format_with_units(this.elevationLow),
        elevationMax = af.format_with_units(this.elevationHigh),
        map_polyline = this.map?.polyline ?: ""
    )
}

private val json = Json {
    ignoreUnknownKeys = true // CRITICAL: Strava sends many fields we don't need
    coerceInputValues = true
}

@Suppress("TooGenericExceptionCaught")
class SegmentsRepository internal constructor(
    private val context: Context,
    private val segmentsDbProvider: () -> SegmentsDatabaseManager = {
        SegmentsDatabaseManager.getInstance(context)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val httpClient: OkHttpClient = AppHttpClient.shared,
    private val stravaApiBaseUrl: String = STRAVA_API_BASE_URL,
    private val streamRowFactory: (PathPoint) -> ContentValues = ::toStreamContentValues
) {

    private class TokenHolder(
        var token: String,
        var hasRefreshedOn401: Boolean = false
    )

    internal sealed interface StarredSegmentsPageResult {
        data class Success(val segments: List<StravaSegment>) : StarredSegmentsPageResult
        data class Failure(val reason: String, val cause: Throwable? = null) : StarredSegmentsPageResult
    }

    private val segmentsDb: SegmentsDatabaseManager
        get() = segmentsDbProvider()

    // Repository scope for background loading & sync (REQ-EXP-057.2.1, .4.2)
    private val repositoryScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val syncMutex = Mutex()
    private val dbWriteLock = Any()
    private val clearGeneration = AtomicLong(0L)
    private val opSequence = AtomicLong(0L)

    private val _allSegmentsWithPath = MutableStateFlow(emptyList<SegmentWithPath>())
    val allSegmentsWithPath: StateFlow<List<SegmentWithPath>> = _allSegmentsWithPath.asStateFlow()

    /** Non-blocking snapshot of loaded starred segment summaries (REQ-UI-510.2, REQ-EXP-057.2.1). */
    val allSegmentSummaries: List<SegmentSummary>
        get() = _allSegmentsWithPath.value.map { it.summary }

    val connectedToStrava: Boolean
        get() = TrainingApplication.getStravaAccessToken() != null

    private val _refreshingSports = MutableStateFlow<Set<BSportType>>(emptySet())
    val refreshingSports: StateFlow<Set<BSportType>> = _refreshingSports.asStateFlow()

    // Unified in-progress sync state for UI progress presentation (REQ-EXP-014 / ATT-1219)
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    init {
        if (DEBUG) Log.i(TAG, "init")
        val initClearGen = clearGeneration.get()
        repositoryScope.launch {
            var isEmptyAfterLoad = false
            syncMutex.withLock {
                try {
                    pruneExpiredSegmentsLocked(DEFAULT_STRAVA_TTL_MS)
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w(TAG, "Failed to prune expired Strava segments during init", e)
                }
                try {
                    refreshSegmentsLocked(initClearGen)
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w(TAG, "Failed initial segment load during init", e)
                }
                isEmptyAfterLoad = _allSegmentsWithPath.value.isEmpty()
            }
            val stravaConnected = try {
                connectedToStrava
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                false
            }
            if (stravaConnected && isEmptyAfterLoad && clearGeneration.get() == initClearGen) {
                try {
                    syncStarredSegments(BSportType.UNKNOWN)
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w(TAG, "Failed initial Strava segments auto-sync", e)
                }
            }
        }
    }

    /** Asynchronously reads all persisted starred segment summaries on [ioDispatcher] (REQ-EXP-057.2.1). */
    suspend fun getAllSegmentSummaries(): List<SegmentSummary> = withContext(ioDispatcher) {
        segmentsDb.allSegmentSummaries
    }

    /** Executes TTL pruning of expired cached Strava segments on [ioDispatcher] under [syncMutex]. */
    suspend fun pruneExpiredSegments(maxAgeMs: Long = DEFAULT_STRAVA_TTL_MS): Int {
        opSequence.incrementAndGet()
        val expectedClearGen = clearGeneration.get()
        return withContext(ioDispatcher) {
            syncMutex.withLock {
                val pruned = pruneExpiredSegmentsLocked(maxAgeMs)
                if (pruned > 0) refreshSegmentsLocked(expectedClearGen)
                pruned
            }
        }
    }

    private fun pruneExpiredSegmentsLocked(maxAgeMs: Long = DEFAULT_STRAVA_TTL_MS): Int =
        segmentsDb.pruneExpiredSegments(maxAgeMs)

    /** Reloads segments from DB into [_allSegmentsWithPath], serialized under [syncMutex] (REQ-EXP-057.4.1). */
    fun refreshSegments() {
        opSequence.incrementAndGet()
        val expectedClearGen = clearGeneration.get()
        repositoryScope.launch {
            try {
                syncMutex.withLock { refreshSegmentsLocked(expectedClearGen) }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Failed to refresh segments from database", e)
            }
        }
    }

    private fun refreshSegmentsLocked(expectedClearGen: Long) {
        if (clearGeneration.get() != expectedClearGen) return
        val segmentSummaries = segmentsDb.getAllSegmentSummaries()
        val loaded = segmentSummaries.distinctBy { it.stravaId }.map { segmentSummary ->
            SegmentWithPath(segmentSummary, segmentsDb.getSegmentPath(segmentSummary.stravaId))
        }
        if (clearGeneration.get() == expectedClearGen) {
            _allSegmentsWithPath.value = loaded
        }
    }

    /***********************************************************************************************
     * Get segments from Strava
     **********************************************************************************************/

    /**
     * Java-friendly method to trigger a sync without dealing with Coroutines in Java code.
     * Executes on [repositoryScope] and catches unhandled non-cancellation exceptions (REQ-MAP-061.1).
     */
    fun syncSegmentsAsync(bSportType: BSportType) {
        repositoryScope.launch {
            try {
                syncStarredSegments(bSportType)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Async segment sync failed", e)
            }
        }
    }

    /**
     * Synchronizes starred segments from Strava on [ioDispatcher], protected by [syncMutex]
     * (ATT-1078, REQ-EXP-057).
     *
     * Returns `true` strictly when all pages fetched cleanly (`2xx`) and completed without hitting
     * the page safety limit or a concurrent [clearSegmentsCache]; returns `false` without pruning
     * local segments or updating `last_update_time_of_strava_segments` on transient fetch/auth errors.
     */
    suspend fun syncStarredSegments(bSportType: BSportType): Boolean {
        opSequence.incrementAndGet()
        val startClearGen = clearGeneration.get()
        return withContext(ioDispatcher) {
            syncMutex.withLock {
                _isSyncing.value = true
                try {
                    if (clearGeneration.get() != startClearGen) return@withLock false

                    // Prune expired segments once on ioDispatcher (Section 6.2 compliance)
                    val pruned = pruneExpiredSegmentsLocked(DEFAULT_STRAVA_TTL_MS)
                    if (pruned > 0) {
                        refreshSegmentsLocked(startClearGen)
                    }
                    if (clearGeneration.get() != startClearGen) return@withLock false

                    val succeeded = syncStarredSegmentsWorker(bSportType, startClearGen)
                    val completedCleanly = succeeded && clearGeneration.get() == startClearGen
                    if (completedCleanly) {
                        val timestamp = java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
                        TrainingApplication.setLastUpdateTimeOfStravaSegments(timestamp)
                    }
                    completedCleanly
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.e(TAG, "Error syncing starred segments", e)
                    throw e
                } finally {
                    _isSyncing.value = false
                }
            }
        }
    }

    private suspend fun syncStarredSegmentsWorker(
        bSportType: BSportType,
        startClearGen: Long
    ): Boolean = withContext(ioDispatcher) {
        val activeSports = if (bSportType == BSportType.UNKNOWN) {
            setOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)
        } else {
            setOf(bSportType)
        }
        _refreshingSports.update { it + activeSports }
        try {
            syncStarredSegmentsWorkerBody(bSportType, startClearGen)
        } finally {
            _refreshingSports.update { it - activeSports }
        }
    }

    private suspend fun syncStarredSegmentsWorkerBody(
        bSportType: BSportType,
        startClearGen: Long
    ): Boolean {
        val initialToken = if (clearGeneration.get() == startClearGen) StravaHelper.getRefreshedAccessToken() else null
        val fetched = if (!initialToken.isNullOrBlank()) {
            val tokenHolder = TokenHolder(initialToken)
            fetchAllStarredSegments(tokenHolder, startClearGen)?.let { tokenHolder to it }
        } else {
            if (clearGeneration.get() == startClearGen) {
                Log.w(TAG, "Strava access token is null or blank; aborting segment sync without pruning")
            }
            null
        }
        var succeeded = false
        if (fetched != null) {
            val (tokenHolder, pageData) = fetched
            val (allFetchedSegments, paginationComplete) = pageData
            val newIds = upsertMatchingSegments(allFetchedSegments, bSportType, tokenHolder, startClearGen)
            if (newIds != null && clearGeneration.get() == startClearGen) {
                if (paginationComplete) {
                    pruneUnstarredSegments(bSportType, newIds, startClearGen)
                    succeeded = true
                } else {
                    Log.w(TAG, "Strava segment pagination hit safety cap ($MAX_STRAVA_SEGMENT_PAGES pages)")
                }
            }
        }
        return succeeded
    }

    private suspend fun upsertMatchingSegments(
        allFetchedSegments: List<StravaSegment>,
        bSportType: BSportType,
        tokenHolder: TokenHolder,
        startClearGen: Long
    ): Set<Long>? {
        val newIds = mutableSetOf<Long>()
        val matching = allFetchedSegments.filter {
            bSportType == BSportType.UNKNOWN || it.toBSportType() == bSportType
        }
        var aborted = false
        for (segment in matching) {
            if (!upsertSingleSegment(segment, tokenHolder, startClearGen)) {
                aborted = true
                break
            }
            newIds.add(segment.id)
        }
        return if (aborted) null else newIds
    }

    private suspend fun upsertSingleSegment(
        segment: StravaSegment,
        tokenHolder: TokenHolder,
        startClearGen: Long
    ): Boolean {
        if (clearGeneration.get() != startClearGen) return false
        val detailedSegment = fetchDetailedSegment(segment.id, tokenHolder) ?: segment
        detailedSegment.prTime = segment.prTime

        val persisted = synchronized(dbWriteLock) {
            if (clearGeneration.get() == startClearGen) {
                addOrUpdateSegmentOnDb(detailedSegment)
                true
            } else false
        }
        var completed = false
        if (persisted) {
            val existing = _allSegmentsWithPath.value.find { it.summary.stravaId == segment.id }
            val path = if (existing == null) {
                fetchAndInsertStream(segment.id, tokenHolder, startClearGen) ?: emptyList()
            } else null
            if (clearGeneration.get() == startClearGen) {
                if (path != null) upsertSegmentInStateFlow(detailedSegment.toSummary(), path)
                else updateSegmentSummaryInStateFlow(detailedSegment.toSummary())
                completed = true
            }
        }
        return completed
    }

    private fun pruneUnstarredSegments(
        bSportType: BSportType,
        newIds: Set<Long>,
        startClearGen: Long
    ) {
        val dbSummaries = segmentsDb.getAllSegmentSummaries()
        val oldIds = if (bSportType == BSportType.UNKNOWN) {
            dbSummaries.map { it.stravaId }.toSet()
        } else {
            dbSummaries.filter { it.bSportType == bSportType }.map { it.stravaId }.toSet()
        }
        val toDelete = oldIds - newIds
        if (toDelete.isEmpty()) return
        toDelete.forEach { deleteSegment(it) }
        if (clearGeneration.get() == startClearGen) {
            _allSegmentsWithPath.update { currentList ->
                currentList.filterNot { toDelete.contains(it.summary.stravaId) }
            }
        }
    }

    private fun upsertSegmentInStateFlow(summary: SegmentSummary, path: List<PathPoint>) {
        _allSegmentsWithPath.update { currentList ->
            if (currentList.none { it.summary.stravaId == summary.stravaId }) {
                currentList + SegmentWithPath(summary, path)
            } else {
                currentList.map { item ->
                    if (item.summary.stravaId == summary.stravaId) {
                        item.copy(summary = summary, path = path.ifEmpty { item.path })
                    } else item
                }
            }
        }
    }

    private fun updateSegmentSummaryInStateFlow(summary: SegmentSummary) {
        _allSegmentsWithPath.update { currentList ->
            currentList.map { item ->
                if (item.summary.stravaId == summary.stravaId) item.copy(summary = summary) else item
            }
        }
    }

    private fun fetchAllStarredSegments(
        tokenHolder: TokenHolder,
        startClearGen: Long
    ): Pair<List<StravaSegment>, Boolean>? {
        val seen = LinkedHashMap<Long, StravaSegment>()
        var paginationComplete = false
        var aborted = false
        var page = 1
        while (page <= MAX_STRAVA_SEGMENT_PAGES && !paginationComplete && !aborted) {
            val pageResult = if (clearGeneration.get() == startClearGen) {
                fetchStarredSegmentsPage(page, tokenHolder)
            } else {
                null
            }
            if (pageResult is StarredSegmentsPageResult.Success) {
                pageResult.segments.forEach { seen.putIfAbsent(it.id, it) }
                paginationComplete = pageResult.segments.size < STRAVA_SEGMENTS_PER_PAGE
            } else {
                if (pageResult is StarredSegmentsPageResult.Failure) {
                    Log.e(TAG, "Aborting segments sync on page $page: ${pageResult.reason}", pageResult.cause)
                }
                aborted = true
            }
            page++
        }
        return if (aborted) null else (seen.values.toList() to paginationComplete)
    }

    private fun fetchStarredSegmentsPage(
        page: Int,
        tokenHolder: TokenHolder
    ): StarredSegmentsPageResult {
        val url = "$stravaApiBaseUrl/segments/starred?page=$page&per_page=$STRAVA_SEGMENTS_PER_PAGE"
        return try {
            val body = executeStravaGet(url, tokenHolder)
                ?: return StarredSegmentsPageResult.Failure("Non-2xx HTTP response or empty body on page $page")
            val segments = json.decodeFromString<List<StravaSegment>>(body)
            StarredSegmentsPageResult.Success(segments)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            StarredSegmentsPageResult.Failure("Exception fetching/decoding page $page", e)
        }
    }

    private fun executeStravaGet(url: String, tokenHolder: TokenHolder): String? {
        var responseBody: String? = null
        var shouldRetry = false
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${tokenHolder.token}")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                responseBody = response.body.string()
            } else if (response.code == HTTP_UNAUTHORIZED && !tokenHolder.hasRefreshedOn401) {
                tokenHolder.hasRefreshedOn401 = true
                val refreshed = StravaHelper.getRefreshedAccessToken()
                if (!refreshed.isNullOrBlank() && refreshed != tokenHolder.token) {
                    tokenHolder.token = refreshed
                    shouldRetry = true
                } else {
                    Log.e(TAG, "Strava request returned 401 without a new refreshed token: $url")
                }
            } else {
                Log.e(TAG, "Failed Strava GET (${response.code} ${response.message}): $url")
            }
        }
        if (!shouldRetry) return responseBody

        val retryRequest = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${tokenHolder.token}")
            .build()
        return httpClient.newCall(retryRequest).execute().use { retryResponse ->
            if (!retryResponse.isSuccessful) {
                Log.e(TAG, "Failed Strava GET retry (${retryResponse.code} ${retryResponse.message}): $url")
                null
            } else {
                retryResponse.body.string()
            }
        }
    }

    private fun addOrUpdateSegmentOnDb(segment: StravaSegment) = segmentsDb.addOrUpdateSegment(segment)

    private fun deleteSegment(segmentId: Long) = segmentsDb.deleteSegment(segmentId)

    /** Atomically updates the personal best (PR) time of a segment in [_allSegmentsWithPath]. */
    fun updateSegmentPr(stravaSegmentId: Long, newPrTimeSeconds: Int) {
        if (newPrTimeSeconds <= 0) return
        val tf = TimeFormatter()
        _allSegmentsWithPath.update { currentList ->
            currentList.map { item ->
                if (item.summary.stravaId == stravaSegmentId) {
                    val updatedSummary = item.summary.copy(
                        prTime_raw = newPrTimeSeconds,
                        prTime = tf.format(newPrTimeSeconds)
                    )
                    item.copy(summary = updatedSummary)
                } else {
                    item
                }
            }
        }
    }

    /** Updates personal record (PR) time in DB and reactive state flow on [ioDispatcher] (REQ-EXP-057.2.1). */
    suspend fun updateSegmentPrTime(stravaSegmentId: Long, newPrTimeSeconds: Int): Boolean =
        withContext(ioDispatcher) {
            val updated = segmentsDb.updateSegmentPrTime(stravaSegmentId, newPrTimeSeconds)
            if (updated) updateSegmentPr(stravaSegmentId, newPrTimeSeconds)
            updated
        }

    private suspend fun fetchDetailedSegment(
        segmentId: Long,
        tokenHolder: TokenHolder
    ): StravaSegment? = withContext(ioDispatcher) {
        val url = "$stravaApiBaseUrl/segments/$segmentId"
        return@withContext try {
            val body = executeStravaGet(url, tokenHolder) ?: return@withContext null
            json.decodeFromString<StravaSegment>(body)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error fetching details for segment $segmentId", e)
            null
        }
    }

    private suspend fun fetchAndInsertStream(
        segmentId: Long,
        tokenHolder: TokenHolder,
        startClearGen: Long
    ): List<PathPoint>? = withContext(ioDispatcher) {
        val url = "$stravaApiBaseUrl/segments/$segmentId/streams/latlng,distance,altitude,time"
        val responseBody = try {
            executeStravaGet(url, tokenHolder)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error fetching streams for $segmentId", e)
            null
        } ?: return@withContext null

        if (clearGeneration.get() != startClearGen) return@withContext null
        val streams = try {
            json.decodeFromString<List<StravaStream>>(responseBody)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error decoding stream JSON for segment $segmentId", e)
            return@withContext null
        }

        val pathPoints = parseStravaSegmentStreams(streams) ?: return@withContext null
        val effortRows = pathPoints.map(streamRowFactory)
        // Fence DB stream write under dbWriteLock so mid-flight purge cannot be resurrected in SQLite
        val inserted = synchronized(dbWriteLock) {
            if (clearGeneration.get() == startClearGen) {
                segmentsDb.insertSegmentStreams(segmentId, effortRows, false)
                true
            } else false
        }
        return@withContext if (inserted) pathPoints else null
    }

    /**
     * Clears the in-memory cache of segments, fencing all in-flight refreshes/syncs against
     * resurrecting purged entries in DB or memory while preserving post-purge syncs (REQ-EXP-057.4.1).
     */
    fun clearSegmentsCache() = resetSegmentsState(wipeDb = false)

    /**
     * Atomically purges all persisted segment tables and fences in-memory caches (`§2.5`, `REQ-GEO-005.3`).
     */
    fun purgeAllSegmentsData() = resetSegmentsState(wipeDb = true)

    private fun resetSegmentsState(wipeDb: Boolean) {
        val mySeq: Long
        synchronized(dbWriteLock) {
            clearGeneration.incrementAndGet()
            mySeq = opSequence.incrementAndGet()
            if (wipeDb) segmentsDb.deleteAllTables()
            _allSegmentsWithPath.value = emptyList()
        }
        repositoryScope.launch {
            try {
                syncMutex.withLock {
                    if (opSequence.get() == mySeq) _allSegmentsWithPath.value = emptyList()
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Failed to synchronize segment cache reset (wipeDb=$wipeDb)", e)
            }
        }
    }

    /**
     * Streams persisted segment `(latitude, longitude, altitude)` samples for elevation cache seeding
     * without exposing SQLite managers or cursors (`§2.5`, `REQ-GEO-005.3`).
     */
    fun forEachSegmentElevationPoint(consumer: (lat: Double, lng: Double, altitude: Double) -> Unit) {
        segmentsDb.forEachSegmentElevationPoint { lat, lng, alt -> consumer(lat, lng, alt) }
    }

    @androidx.annotation.VisibleForTesting
    fun cancelScope() = repositoryScope.cancel()

    @androidx.annotation.VisibleForTesting
    internal fun isScopeActiveForTesting(): Boolean = repositoryScope.isActive

    companion object {
        val DEBUG = com.atrainingtracker.BuildConfig.DEBUG
        const val TAG = "SegmentsRepository"
        internal const val STRAVA_API_BASE_URL = "https://www.strava.com/api/v3"
        internal const val STRAVA_SEGMENTS_PER_PAGE = 30
        internal const val MAX_STRAVA_SEGMENT_PAGES = 50
        private const val HTTP_UNAUTHORIZED = 401
        internal const val DEFAULT_STRAVA_TTL_MS = 7L * 24L * 60L * 60L * 1000L

        @Volatile
        private var instance: SegmentsRepository? = null

        fun getInstance(context: Context): SegmentsRepository =
            instance ?: synchronized(this) {
                instance ?: SegmentsRepository(context.applicationContext).also { instance = it }
            }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: SegmentsRepository? = null) {
            val previous = synchronized(this) { val old = instance; instance = newInstance; old }
            if (previous != null && previous !== newInstance) runCatching { previous.cancelScope() }
        }

        internal fun toStreamContentValues(point: PathPoint): ContentValues = ContentValues().apply {
            put(SegmentsDatabaseManager.Segments.LATITUDE, point.latLng.latitude)
            put(SegmentsDatabaseManager.Segments.LONGITUDE, point.latLng.longitude)
            put(SegmentsDatabaseManager.Segments.DISTANCE, point.distance)
            if (point.altitude != null) put(SegmentsDatabaseManager.Segments.ALTITUDE, point.altitude)
            else putNull(SegmentsDatabaseManager.Segments.ALTITUDE)
        }

        private fun JsonElement.safeFiniteDoubleOrNull(): Double? =
            (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }

        private fun parseValidLatLng(element: JsonElement): LatLng? {
            val coords = (element as? JsonArray)?.takeIf { it.size >= 2 }
            val lat = coords?.get(0)?.safeFiniteDoubleOrNull()
            val lng = coords?.get(1)?.safeFiniteDoubleOrNull()
            return if (lat != null && lng != null && GeoUtils.isValidGpsCoordinate(lat, lng)) LatLng(lat, lng) else null
        }

        /**
         * Safely parses Strava segment streams into valid [PathPoint]s, guarding missing `latlng`,
         * unequal companion stream lengths, malformed JSON elements, non-finite values, and
         * Null-Island coordinates while preserving `null` altitude (REQ-EXP-057.3.1).
         */
        internal fun parseStravaSegmentStreams(streams: List<StravaStream>): List<PathPoint>? {
            val latLngStream = streams.find { it.type == "latlng" } ?: return null
            val distanceStream = streams.find { it.type == "distance" }
            val altitudeStream = streams.find { it.type == "altitude" }

            val pathPoints = ArrayList<PathPoint>(latLngStream.data.size)
            var prevValidLatLng: LatLng? = null
            var lastDistance = 0.0

            for (i in 0 until latLngStream.data.size) {
                val currentLatLng = parseValidLatLng(latLngStream.data[i]) ?: continue

                val rawDist = distanceStream?.data?.getOrNull(i)?.safeFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val dist = when {
                    rawDist != null -> maxOf(lastDistance, rawDist)
                    prevValidLatLng != null -> lastDistance + GeoUtils.haversineDistanceMeters(
                        prevValidLatLng.latitude, prevValidLatLng.longitude,
                        currentLatLng.latitude, currentLatLng.longitude
                    )
                    else -> lastDistance
                }
                lastDistance = dist
                prevValidLatLng = currentLatLng

                val alt = altitudeStream?.data?.getOrNull(i)?.safeFiniteDoubleOrNull()
                pathPoints.add(PathPoint(dist, currentLatLng, alt))
            }

            return pathPoints.takeIf { it.isNotEmpty() }
        }
    }
}

