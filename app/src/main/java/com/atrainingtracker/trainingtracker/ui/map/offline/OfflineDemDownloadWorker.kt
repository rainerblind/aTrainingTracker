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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.DemGeoBounds
import com.atrainingtracker.trainingtracker.elevation.DemTileStreamInstallStatus
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.OfflineDemDownloadPlan
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.elevation.OfflineDemTilePlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** UI-facing lifecycle status of an online Skadi SRTM1 DEM tile batch download (`REQ-MAP-081.6`). */
enum class OfflineDemDownloadStatus {
    IDLE,
    ENQUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

/** Reactive download progress snapshot for `OfflineDemSection` (`REQ-MAP-081.6`, `ATT-10047`). */
data class OfflineDemDownloadState(
    val status: OfflineDemDownloadStatus = OfflineDemDownloadStatus.IDLE,
    val workId: String = "",
    val completedTiles: Int = 0,
    val totalTiles: Int = 0,
    val downloadedTiles: Int = 0,
    val skippedTiles: Int = 0,
    val oceanTiles: Int = 0,
    val currentTileId: String? = null,
    val errorCode: String? = null
) {
    val isActive: Boolean
        get() = status == OfflineDemDownloadStatus.ENQUEUED || status == OfflineDemDownloadStatus.RUNNING

    val progressFraction: Float
        get() = if (totalTiles > 0) (completedTiles.toFloat() / totalTiles.toFloat()).coerceIn(0f, 1f) else 0f
}

/** Pure-JVM stream response abstraction enabling deterministic unit testing without live S3 calls. */
sealed interface DemTileStreamResponse {
    data class Ok(val inputStream: InputStream) : DemTileStreamResponse
    data object NotFound : DemTileStreamResponse
    data class HttpError(val statusCode: Int) : DemTileStreamResponse
}

/** Batch execution outcome status returned by [OfflineDemDownloadWorker.executeBatchCore]. */
enum class DemBatchOutcomeStatus {
    SUCCESS,
    CANCELLED,
    INTERRUPTED,
    FAILURE
}

/** Deterministic summary returned by [OfflineDemDownloadWorker.executeBatchCore]. */
data class DemBatchDownloadOutcome(
    val status: DemBatchOutcomeStatus,
    val downloadedCount: Int,
    val alreadyInstalledCount: Int,
    val oceanSkippedCount: Int,
    val newlyDiscoveredOceanTileIds: Set<String> = emptySet(),
    val errorCode: String? = null,
    val retriable: Boolean = false
)

/**
 * `WorkManager` [CoroutineWorker] downloading AWS Open Data / Mapzen Skadi SRTM1 `.hgt.gz` DEM
 * tiles matching installed offline `.map` bounding boxes (`REQ-MAP-081.6`, `ATT-10047`, `ATT-10168`).
 *
 * Reuses [OfflineMapDownloadWorker.sharedHttpClient], silent progress notification channel (zero
 * `dataSync` FGS permission), and [OfflineDemStorage.importGzipOrRawHgtStream] atomic decompression,
 * while remaining isolated from the `.map` FIFO queue via dedicated tag [TAG_OFFLINE_DEM_DOWNLOAD].
 */
@Suppress("TooGenericExceptionCaught")
class OfflineDemDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val rawTileIds = inputData.getStringArray(KEY_TILE_IDS)?.toList().orEmpty()
        val workIdStr = id.toString()
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) activeCallsByWorkId[workIdStr]?.cancel()
        }
        return@withContext demDownloadMutex.withLock {
            runBatchUnderLock(rawTileIds, workIdStr, completionHandle)
        }
    }

    private suspend fun runBatchUnderLock(
        rawTileIds: List<String>,
        workIdStr: String,
        completionHandle: kotlinx.coroutines.DisposableHandle?
    ): Result {
        activeWorkId = workIdStr
        val isCancelledCheck = { cancelledWorkIds.contains(workIdStr) }
        val isStoppedCheck = { isStopped && !cancelledWorkIds.contains(workIdStr) }
        return try {
            val demDir = OfflineDemStorage.getDemDirectory(applicationContext, createIfMissing = true)
            if (demDir == null) {
                Result.failure(workDataOf(KEY_ERROR_CODE to ERR_STORAGE_UNAVAILABLE))
            } else {
                executeAndMapResult(rawTileIds, demDir, workIdStr, isCancelledCheck, isStoppedCheck)
            }
        } finally {
            cancelProgressNotification(applicationContext)
            cancelledWorkIds.remove(workIdStr)
            completionHandle?.dispose()
            activeCallsByWorkId.remove(workIdStr)
            if (activeWorkId == workIdStr) activeWorkId = null
        }
    }

    private suspend fun executeAndMapResult(
        rawTileIds: List<String>,
        demDir: File,
        workIdStr: String,
        isCancelledCheck: () -> Boolean,
        isStoppedCheck: () -> Boolean
    ): Result {
        notifyProgressUpdate(applicationContext, 0, rawTileIds.size)
        var lastNotifMs = 0L
        val outcome = executeBatchCore(
            tileIds = rawTileIds,
            demDir = demDir,
            availableBytesProvider = OfflineDemStorage::getAvailableBytes,
            streamOpener = { url ->
                streamOpenerOverrideForTesting?.invoke(url) ?: openSkadiHttpsStream(url, workIdStr)
            },
            onProgress = { completed, total, currentTile ->
                setProgressAsync(
                    workDataOf(
                        KEY_COMPLETED_TILES to completed,
                        KEY_TOTAL_TILES to total,
                        KEY_CURRENT_TILE to currentTile
                    )
                )
                val now = System.currentTimeMillis()
                if (completed == total || now - lastNotifMs >= NOTIFICATION_THROTTLE_MS) {
                    lastNotifMs = now
                    notifyProgressUpdate(applicationContext, completed, total)
                }
            },
            isCancelled = isCancelledCheck,
            isStopped = isStoppedCheck,
            isTileStillNeeded = { tileId -> isTileRequiredByInstalledMaps(applicationContext, tileId) },
            onStorageChanged = {
                OfflineDemStorage.notifyDemStorageChanged()
                OfflineMapTileProviderManager.syncRenderTheme(applicationContext)
            }
        )
        val stillNeededOceanIds = outcome.newlyDiscoveredOceanTileIds
            .filter { isTileRequiredByInstalledMaps(applicationContext, it) }
            .toSet()
        if (stillNeededOceanIds.isNotEmpty()) {
            OfflineMapPreferences.addUnavailableDemTiles(applicationContext, stillNeededOceanIds)
        }
        return mapOutcomeToWorkResult(outcome, rawTileIds.size)
    }

    private fun mapOutcomeToWorkResult(outcome: DemBatchDownloadOutcome, totalTiles: Int): Result {
        val completed = outcome.downloadedCount + outcome.alreadyInstalledCount + outcome.oceanSkippedCount
        val baseOutput = workDataOf(
            KEY_COMPLETED_TILES to completed,
            KEY_TOTAL_TILES to totalTiles,
            KEY_DOWNLOADED_TILES to outcome.downloadedCount,
            KEY_SKIPPED_TILES to outcome.alreadyInstalledCount,
            KEY_OCEAN_TILES to outcome.oceanSkippedCount,
            KEY_ERROR_CODE to outcome.errorCode
        )
        return when (outcome.status) {
            DemBatchOutcomeStatus.SUCCESS -> Result.success(baseOutput)
            DemBatchOutcomeStatus.CANCELLED -> Result.failure(
                workDataOf(
                    KEY_DOWNLOADED_TILES to outcome.downloadedCount,
                    KEY_ERROR_CODE to ERR_CANCELLED
                )
            )
            DemBatchOutcomeStatus.INTERRUPTED -> {
                val canRetry = isStopped || (outcome.retriable && runAttemptCount < MAX_TRANSIENT_RETRY_ATTEMPTS)
                if (canRetry) Result.retry() else Result.failure(baseOutput)
            }
            DemBatchOutcomeStatus.FAILURE -> Result.failure(baseOutput)
        }
    }

    private fun ensureNotInterrupted(workId: String, call: Call? = null) {
        if (isStopped || cancelledWorkIds.contains(workId)) {
            call?.cancel()
            throw InterruptedIOException("DEM download interrupted")
        }
    }

    private fun openSkadiHttpsStream(url: String, workId: String): DemTileStreamResponse {
        ensureNotInterrupted(workId)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Encoding", "identity")
            .get()
            .build()
        val call = OfflineMapDownloadWorker.sharedHttpClient.newCall(request)
        activeCallsByWorkId[workId] = call
        ensureNotInterrupted(workId, call)
        val response = call.execute()
        val allHopsTrusted = OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(response) { hop ->
            OfflineDemTilePlanner.isTrustedSkadiRedirectUrl(hop.scheme, hop.host)
        }
        val code = response.code
        return when {
            !allHopsTrusted -> {
                val finalUrl = response.request.url
                response.close()
                throw SecurityException("Refused untrusted or non-HTTPS Skadi redirect hop ending at $finalUrl")
            }
            code == HTTP_NOT_FOUND -> {
                response.close()
                DemTileStreamResponse.NotFound
            }
            code != HTTP_OK -> {
                response.close()
                DemTileStreamResponse.HttpError(code)
            }
            else -> DemTileStreamResponse.Ok(response.body.byteStream())
        }
    }

    companion object {
        private const val TAG = "OfflineDemDownloadWorker"
        private const val USER_AGENT = "aTrainingTracker/5.0 (OfflineDem)"
        private const val HTTP_OK = 200
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVER_ERROR_MIN = 500
        private const val HTTP_SERVER_ERROR_MAX = 599
        private const val NOTIFICATION_THROTTLE_MS = 1_000L
        private const val PERCENT_MAX = 100

        const val MAX_TRANSIENT_RETRY_ATTEMPTS: Int = 3
        const val RETRY_BACKOFF_DELAY_SECONDS: Long = 30L
        const val NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD: Int = 8051
        const val TAG_OFFLINE_DEM_DOWNLOAD: String = "offline_dem_download"
        const val TIMESTAMP_TAG_PREFIX: String = "offline_dem_ts_"
        const val UNIQUE_WORK_NAME: String = "offline_dem_download"

        const val KEY_TILE_IDS: String = "tile_ids"
        const val KEY_COMPLETED_TILES: String = "completed_tiles"
        const val KEY_TOTAL_TILES: String = "total_tiles"
        const val KEY_DOWNLOADED_TILES: String = "downloaded_tiles"
        const val KEY_SKIPPED_TILES: String = "skipped_tiles"
        const val KEY_OCEAN_TILES: String = "ocean_tiles"
        const val KEY_CURRENT_TILE: String = "current_tile"
        const val KEY_ERROR_CODE: String = "error_code"

        const val ERR_STORAGE_UNAVAILABLE: String = "storage_unavailable"
        const val ERR_INSUFFICIENT_SPACE: String = "insufficient_space"
        const val ERR_HTTP_ERROR: String = "http_error"
        const val ERR_IO_ERROR: String = "io_error"
        const val ERR_INVALID_TILE: String = "invalid_tile"
        const val ERR_CANCELLED: String = "cancelled"

        private val demDownloadMutex = Mutex()
        private val activeCallsByWorkId = ConcurrentHashMap<String, Call>()
        private val cancelledWorkIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val backgroundEnqueueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lastEnqueueTimestampMs = AtomicLong(0L)

        fun timestampTag(enqueuedAtMs: Long): String = "$TIMESTAMP_TAG_PREFIX$enqueuedAtMs"

        private fun nextMonotonicTimestampMs(nowMs: Long = System.currentTimeMillis()): Long =
            lastEnqueueTimestampMs.updateAndGet { prev -> maxOf(nowMs, prev + 1L) }

        @Volatile
        private var activeWorkId: String? = null

        @Volatile
        internal var streamOpenerOverrideForTesting: ((String) -> DemTileStreamResponse)? = null

        /** Computes the missing SRTM1 DEM tile batch plan for all currently installed `.map` files. */
        fun planForInstalledMaps(context: Context?): OfflineDemDownloadPlan {
            if (context == null) return OfflineDemDownloadPlan()
            val installedMaps = OfflineMapRepository.listInstalledMaps(context)
            val installedDem = OfflineDemStorage.listInstalledTiles(context)
            val unavailable = OfflineMapPreferences.getUnavailableDemTiles(context)
            return planForMapsAndDem(installedMaps, installedDem.map { it.fileName }.toSet(), unavailable)
        }

        /** Pure helper computing [OfflineDemDownloadPlan] from already-loaded maps & DEM filenames. */
        fun planForMapsAndDem(
            installedMaps: List<InstalledOfflineMap>,
            installedDemFileNames: Set<String>,
            unavailableTileIds: Set<String> = emptySet()
        ): OfflineDemDownloadPlan {
            val geoBounds = installedMaps.mapNotNull { map ->
                map.boundingBox?.takeIf { it.isValid() }?.let { b ->
                    DemGeoBounds(b.minLat, b.minLon, b.maxLat, b.maxLon)
                }
            }
            return OfflineDemTilePlanner.planMissingTiles(
                boundsList = geoBounds,
                installedFileNames = installedDemFileNames,
                unavailableTileIds = unavailableTileIds
            )
        }

        /** Enqueues missing DEM tiles for all installed offline maps; returns count enqueued (`0` if none). */
        fun enqueueForInstalledMaps(
            context: Context,
            wifiOnly: Boolean,
            replaceExisting: Boolean = false,
            keepIfActive: Boolean = false
        ): Int {
            val plan = planForInstalledMaps(context)
            val enqueued = if (plan.isEmpty) {
                false
            } else {
                enqueueForTileIds(context, plan.tileIds, wifiOnly, replaceExisting, keepIfActive)
            }
            return if (enqueued) plan.tileIds.size else 0
        }

        /**
         * Safely triggers [enqueueForInstalledMaps] off the Main Thread (guarded for plain-JVM tests
         * where `sdkInt == 0`, per `Coding Standards §5.5`).
         */
        @JvmOverloads
        fun enqueueForInstalledMapsAsync(
            context: Context,
            wifiOnly: Boolean,
            sdkInt: Int = Build.VERSION.SDK_INT
        ) {
            if (sdkInt <= 0) return
            val appCtx = context.applicationContext ?: context
            backgroundEnqueueScope.launch {
                try {
                    enqueueForInstalledMaps(appCtx, wifiOnly = wifiOnly, replaceExisting = false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Best-effort auto-fetch
                }
            }
        }

        /** Enqueues missing DEM tiles for a newly downloaded `.map` bounding box; returns count enqueued. */
        fun enqueueForBounds(
            context: Context,
            bounds: OfflineMapBounds,
            wifiOnly: Boolean
        ): Int {
            if (!bounds.isValid()) return 0
            val installedDem = OfflineDemStorage.listInstalledTiles(context).map { it.fileName }.toSet()
            val unavailable = OfflineMapPreferences.getUnavailableDemTiles(context)
            val plan = OfflineDemTilePlanner.planMissingTiles(
                boundsList = listOf(DemGeoBounds(bounds.minLat, bounds.minLon, bounds.maxLat, bounds.maxLon)),
                installedFileNames = installedDem,
                unavailableTileIds = unavailable
            )
            val enqueued = if (plan.isEmpty) {
                false
            } else {
                enqueueForTileIds(context, plan.tileIds, wifiOnly = wifiOnly, replaceExisting = false)
            }
            return if (enqueued) plan.tileIds.size else 0
        }

        /** Enqueues a bounded WorkManager batch download for explicit canonical [tileIds]. */
        fun enqueueForTileIds(
            context: Context,
            tileIds: List<String>,
            wifiOnly: Boolean,
            replaceExisting: Boolean = false,
            keepIfActive: Boolean = false
        ): Boolean {
            val canonical = tileIds.mapNotNull(OfflineDemTilePlanner::canonicalizeTileId)
                .distinct()
                .take(OfflineDemTilePlanner.MAX_TILES_PER_BATCH)
            if (canonical.isEmpty()) return false
            return try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build()
                val inputData = Data.Builder()
                    .putStringArray(KEY_TILE_IDS, canonical.toTypedArray())
                    .build()
                val request = OneTimeWorkRequestBuilder<OfflineDemDownloadWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_BACKOFF_DELAY_SECONDS, TimeUnit.SECONDS)
                    .setInputData(inputData)
                    .addTag(TAG_OFFLINE_DEM_DOWNLOAD)
                    .addTag(timestampTag(nextMonotonicTimestampMs()))
                    .build()
                val policy = when {
                    replaceExisting -> ExistingWorkPolicy.REPLACE
                    keepIfActive -> ExistingWorkPolicy.KEEP
                    else -> ExistingWorkPolicy.APPEND_OR_REPLACE
                }
                WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to enqueue DEM download batch (${canonical.size} tiles)", e)
                false
            }
        }

        /** Cancels any active or queued DEM tile batch download cleanly. */
        fun cancelDownload(context: Context): Boolean = try {
            val currentId = activeWorkId
            if (!currentId.isNullOrBlank()) cancelledWorkIds.add(currentId)
            try {
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            } finally {
                if (!currentId.isNullOrBlank()) activeCallsByWorkId[currentId]?.cancel()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to cancel DEM download", e)
            false
        }

        /**
         * Cancels the unique DEM batch strictly if a batch is currently running or queued so a
         * partial `.map` deletion can prune orphan tiles and re-enqueue only remaining regions.
         * Returns `true` iff active/queued DEM work existed and was cancelled.
         */
        internal fun cancelActiveDownloadForReconcile(context: Context): Boolean = try {
            val hasActiveWork = activeWorkId != null || WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(UNIQUE_WORK_NAME)
                .get()
                .any { !it.state.isFinished }
            if (hasActiveWork) {
                cancelDownload(context)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }

        /**
         * Live installed-map coverage check used by [OfflineDemDownloadWorker] before opening a
         * network stream, after installing a tile, and before persisting ocean-404 IDs so a
         * concurrently deleted `.map` cannot resurrect orphan `.hgt` tiles (`REQ-MAP-080.2`).
         */
        internal fun isTileRequiredByInstalledMaps(context: Context, tileId: String): Boolean {
            val installedMaps = OfflineMapRepository.listInstalledMaps(context)
            return if (installedMaps.isEmpty()) {
                false
            } else {
                val validBounds = installedMaps.mapNotNull { map ->
                    map.boundingBox?.takeIf { it.isValid() }?.let { b ->
                        DemGeoBounds(b.minLat, b.minLon, b.maxLat, b.maxLon)
                    }
                }
                validBounds.size < installedMaps.size ||
                    OfflineDemTilePlanner.isTileCoveredByAnyBounds(tileId, validBounds)
            }
        }

        /** Observes live WorkManager DEM batch download state (plain-JVM/uninitialized safe). */
        fun observeDownloadState(context: Context): Flow<OfflineDemDownloadState> {
            val appCtx = context.applicationContext ?: context
            val workFlow = try {
                WorkManager.getInstance(appCtx).getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
            } catch (_: Throwable) {
                null
            }
            return workFlow?.map(::parseWorkInfos) ?: flowOf(OfflineDemDownloadState())
        }

        /** Maps WorkManager [WorkInfo] entries into a single UI-facing [OfflineDemDownloadState]. */
        fun parseWorkInfos(workInfos: List<WorkInfo>): OfflineDemDownloadState {
            val selected = workInfos.maxWithOrNull(
                compareBy<WorkInfo>({ statePriority(it.state) }, { extractTimestampTag(it) })
            )
            return if (selected == null) {
                OfflineDemDownloadState()
            } else {
                val rawError = if (selected.state == WorkInfo.State.FAILED) {
                    selected.outputData.getString(KEY_ERROR_CODE)
                } else {
                    null
                }
                val status = mapWorkInfoState(selected.state, rawError)
                val data = if (status == OfflineDemDownloadStatus.RUNNING) selected.progress else selected.outputData
                OfflineDemDownloadState(
                    status = status,
                    workId = selected.id.toString(),
                    completedTiles = data.getInt(KEY_COMPLETED_TILES, 0).coerceAtLeast(0),
                    totalTiles = data.getInt(KEY_TOTAL_TILES, 0).coerceAtLeast(0),
                    downloadedTiles = selected.outputData.getInt(KEY_DOWNLOADED_TILES, 0).coerceAtLeast(0),
                    skippedTiles = selected.outputData.getInt(KEY_SKIPPED_TILES, 0).coerceAtLeast(0),
                    oceanTiles = selected.outputData.getInt(KEY_OCEAN_TILES, 0).coerceAtLeast(0),
                    currentTileId = data.getString(KEY_CURRENT_TILE)?.takeIf { it.isNotBlank() },
                    errorCode = if (status == OfflineDemDownloadStatus.FAILED) rawError else null
                )
            }
        }

        /**
         * Pure-JVM deterministic batch downloader core (`TST-MAP-081.6`):
         * skips installed tiles, tolerates HTTP `404` ocean tiles, validates free storage and
         * trusted Skadi URLs, decompresses `.hgt.gz` atomically via [OfflineDemStorage], and fires
         * [onStorageChanged] whenever at least 1 tile was installed.
         */
        @Suppress("LongParameterList")
        internal fun executeBatchCore(
            tileIds: List<String>,
            demDir: File,
            availableBytesProvider: (File) -> Long = OfflineDemStorage::getAvailableBytes,
            streamOpener: (String) -> DemTileStreamResponse,
            onProgress: (completed: Int, total: Int, currentTileId: String) -> Unit = { _, _, _ -> },
            isCancelled: () -> Boolean = { false },
            isStopped: () -> Boolean = { false },
            isTileStillNeeded: (String) -> Boolean = { true },
            onStorageChanged: () -> Unit = {}
        ): DemBatchDownloadOutcome {
            val canonicalIds = tileIds.mapNotNull(OfflineDemTilePlanner::canonicalizeTileId)
                .distinct()
                .take(OfflineDemTilePlanner.MAX_TILES_PER_BATCH)
            return when {
                canonicalIds.isEmpty() -> DemBatchDownloadOutcome(DemBatchOutcomeStatus.SUCCESS, 0, 0, 0)
                !demDir.exists() && !demDir.mkdirs() -> DemBatchDownloadOutcome(
                    DemBatchOutcomeStatus.FAILURE, 0, 0, 0, errorCode = ERR_STORAGE_UNAVAILABLE
                )
                else -> {
                    val state = BatchRunState()
                    try {
                        runTileLoop(
                            canonicalIds = canonicalIds,
                            demDir = demDir,
                            availableBytesProvider = availableBytesProvider,
                            streamOpener = streamOpener,
                            onProgress = onProgress,
                            isCancelled = isCancelled,
                            isStopped = isStopped,
                            isTileStillNeeded = isTileStillNeeded,
                            state = state
                        )
                    } finally {
                        if (state.downloaded > 0) onStorageChanged()
                    }
                }
            }
        }

        private class BatchRunState(
            var downloaded: Int = 0,
            var skipped: Int = 0,
            var ocean: Int = 0,
            var dropped: Int = 0,
            val oceanIds: LinkedHashSet<String> = LinkedHashSet()
        ) {
            fun completed(): Int = downloaded + skipped + ocean + dropped
            fun toOutcome(
                status: DemBatchOutcomeStatus,
                errorCode: String? = null,
                retriable: Boolean = false
            ): DemBatchDownloadOutcome = DemBatchDownloadOutcome(
                status = status,
                downloadedCount = downloaded,
                alreadyInstalledCount = skipped,
                oceanSkippedCount = ocean,
                newlyDiscoveredOceanTileIds = oceanIds.toSet(),
                errorCode = errorCode,
                retriable = retriable
            )
        }

        @Suppress("LongParameterList")
        private fun runTileLoop(
            canonicalIds: List<String>,
            demDir: File,
            availableBytesProvider: (File) -> Long,
            streamOpener: (String) -> DemTileStreamResponse,
            onProgress: (completed: Int, total: Int, currentTileId: String) -> Unit,
            isCancelled: () -> Boolean,
            isStopped: () -> Boolean,
            isTileStillNeeded: (String) -> Boolean,
            state: BatchRunState
        ): DemBatchDownloadOutcome {
            val total = canonicalIds.size
            var earlyStop: DemBatchDownloadOutcome? = null
            var idx = 0
            while (idx < total && earlyStop == null) {
                val tileId = canonicalIds[idx]
                onProgress(state.completed(), total, tileId)
                earlyStop = processSingleTile(
                    tileId = tileId,
                    demDir = demDir,
                    availableBytesProvider = availableBytesProvider,
                    streamOpener = streamOpener,
                    isCancelled = isCancelled,
                    isStopped = isStopped,
                    isTileStillNeeded = isTileStillNeeded,
                    state = state
                )
                if (earlyStop == null) {
                    onProgress(state.completed(), total, tileId)
                }
                idx++
            }
            return earlyStop ?: state.toOutcome(DemBatchOutcomeStatus.SUCCESS)
        }

        @Suppress("LongParameterList")
        private fun processSingleTile(
            tileId: String,
            demDir: File,
            availableBytesProvider: (File) -> Long,
            streamOpener: (String) -> DemTileStreamResponse,
            isCancelled: () -> Boolean,
            isStopped: () -> Boolean,
            isTileStillNeeded: (String) -> Boolean,
            state: BatchRunState
        ): DemBatchDownloadOutcome? {
            val fileName = "$tileId${OfflineDemStorage.HGT_EXTENSION}"
            val url = OfflineDemTilePlanner.skadiUrlForTile(tileId)
            val alreadyPresent = OfflineDemStorage.findTileFileInDirectory(demDir, fileName) != null
            return when {
                isCancelled() -> state.toOutcome(DemBatchOutcomeStatus.CANCELLED, ERR_CANCELLED)
                isStopped() -> state.toOutcome(DemBatchOutcomeStatus.INTERRUPTED, ERR_IO_ERROR, retriable = true)
                !isTileStillNeeded(tileId) -> {
                    state.dropped++
                    null
                }
                url == null || !OfflineDemTilePlanner.isTrustedSkadiUrl(url) ->
                    state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_INVALID_TILE)
                alreadyPresent -> {
                    state.skipped++
                    null
                }
                !hasEnoughSpaceForSrtm1(demDir, availableBytesProvider) ->
                    state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_INSUFFICIENT_SPACE)
                else -> fetchAndInstallTile(
                    tileId,
                    fileName,
                    url,
                    demDir,
                    availableBytesProvider,
                    streamOpener,
                    isCancelled,
                    isStopped,
                    isTileStillNeeded,
                    state
                )
            }
        }

        @Suppress("LongParameterList")
        private fun fetchAndInstallTile(
            tileId: String,
            fileName: String,
            url: String,
            demDir: File,
            availableBytesProvider: (File) -> Long,
            streamOpener: (String) -> DemTileStreamResponse,
            isCancelled: () -> Boolean,
            isStopped: () -> Boolean,
            isTileStillNeeded: (String) -> Boolean,
            state: BatchRunState
        ): DemBatchDownloadOutcome? = try {
            when (val response = streamOpener(url)) {
                DemTileStreamResponse.NotFound -> {
                    if (isTileStillNeeded(tileId)) {
                        state.ocean++
                        state.oceanIds.add(tileId)
                    } else {
                        state.dropped++
                    }
                    null
                }
                is DemTileStreamResponse.HttpError -> mapHttpError(response.statusCode, state)
                is DemTileStreamResponse.Ok -> installTileStream(
                    tileId,
                    fileName,
                    demDir,
                    response.inputStream,
                    availableBytesProvider,
                    isCancelled,
                    isStopped,
                    isTileStillNeeded,
                    state
                )
            }
        } catch (_: IOException) {
            if (isCancelled()) {
                state.toOutcome(DemBatchOutcomeStatus.CANCELLED, ERR_CANCELLED)
            } else {
                state.toOutcome(DemBatchOutcomeStatus.INTERRUPTED, ERR_IO_ERROR, retriable = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_IO_ERROR)
        }

        @Suppress("LongParameterList")
        private fun installTileStream(
            tileId: String,
            fileName: String,
            demDir: File,
            inputStream: InputStream,
            availableBytesProvider: (File) -> Long,
            isCancelled: () -> Boolean,
            isStopped: () -> Boolean,
            isTileStillNeeded: (String) -> Boolean,
            state: BatchRunState
        ): DemBatchDownloadOutcome? {
            val status = inputStream.use { raw ->
                OfflineDemStorage.importGzipOrRawHgtStream(
                    demDir = demDir,
                    canonicalFileName = fileName,
                    inputStream = raw,
                    availableBytesProvider = availableBytesProvider,
                    isCancelled = { isCancelled() || isStopped() },
                    notifyStorage = false
                )
            }
            return when (status) {
                DemTileStreamInstallStatus.SUCCESS -> {
                    if (isTileStillNeeded(tileId)) {
                        state.downloaded++
                    } else {
                        OfflineDemStorage.deleteTileFromDirectory(demDir, fileName)
                        state.dropped++
                    }
                    null
                }
                DemTileStreamInstallStatus.INSUFFICIENT_SPACE ->
                    state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_INSUFFICIENT_SPACE)
                DemTileStreamInstallStatus.CANCELLED -> if (isCancelled()) {
                    state.toOutcome(DemBatchOutcomeStatus.CANCELLED, ERR_CANCELLED)
                } else {
                    state.toOutcome(DemBatchOutcomeStatus.INTERRUPTED, ERR_IO_ERROR, retriable = true)
                }
                DemTileStreamInstallStatus.IO_ERROR ->
                    state.toOutcome(DemBatchOutcomeStatus.INTERRUPTED, ERR_IO_ERROR, retriable = true)
                DemTileStreamInstallStatus.OVERSIZED, DemTileStreamInstallStatus.INVALID ->
                    state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_INVALID_TILE)
            }
        }

        private fun mapHttpError(statusCode: Int, state: BatchRunState): DemBatchDownloadOutcome {
            val retriable = statusCode == HTTP_REQUEST_TIMEOUT ||
                statusCode == HTTP_TOO_MANY_REQUESTS ||
                statusCode in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX
            return if (retriable) {
                state.toOutcome(DemBatchOutcomeStatus.INTERRUPTED, ERR_HTTP_ERROR, retriable = true)
            } else {
                state.toOutcome(DemBatchOutcomeStatus.FAILURE, ERR_HTTP_ERROR)
            }
        }

        private fun hasEnoughSpaceForSrtm1(demDir: File, availableBytesProvider: (File) -> Long): Boolean {
            val avail = availableBytesProvider(demDir)
            val needed = HgtDemReader.SRTM1_FILE_SIZE_BYTES + OfflineDemStorage.MIN_FREE_STORAGE_MARGIN_BYTES
            return avail < 0L || avail >= needed
        }

        private fun mapWorkInfoState(state: WorkInfo.State, rawError: String?): OfflineDemDownloadStatus = when {
            state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED -> OfflineDemDownloadStatus.ENQUEUED
            state == WorkInfo.State.RUNNING -> OfflineDemDownloadStatus.RUNNING
            state == WorkInfo.State.SUCCEEDED -> OfflineDemDownloadStatus.SUCCEEDED
            state == WorkInfo.State.FAILED && rawError == ERR_CANCELLED -> OfflineDemDownloadStatus.CANCELLED
            state == WorkInfo.State.FAILED -> OfflineDemDownloadStatus.FAILED
            else -> OfflineDemDownloadStatus.CANCELLED
        }

        private fun extractTimestampTag(info: WorkInfo): Long = info.tags
            .firstOrNull { it.startsWith(TIMESTAMP_TAG_PREFIX) }
            ?.removePrefix(TIMESTAMP_TAG_PREFIX)
            ?.toLongOrNull()
            ?: 0L

        private fun statePriority(state: WorkInfo.State): Int = when (state) {
            WorkInfo.State.RUNNING -> PRIORITY_RUNNING
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> PRIORITY_ENQUEUED
            WorkInfo.State.FAILED -> PRIORITY_FAILED
            WorkInfo.State.SUCCEEDED -> PRIORITY_SUCCEEDED
            WorkInfo.State.CANCELLED -> PRIORITY_CANCELLED
        }

        private const val PRIORITY_RUNNING = 5
        private const val PRIORITY_ENQUEUED = 4
        private const val PRIORITY_FAILED = 3
        private const val PRIORITY_SUCCEEDED = 2
        private const val PRIORITY_CANCELLED = 1

        internal fun buildProgressNotification(
            context: Context,
            completedTiles: Int,
            totalTiles: Int
        ): Notification {
            val title = try {
                context.getString(R.string.offline_dem_notification_downloading_title)
            } catch (_: Throwable) {
                "Downloading elevation data"
            }
            val text = if (totalTiles > 0) {
                try {
                    context.getString(
                        R.string.offline_dem_downloading_progress_format,
                        completedTiles.coerceIn(0, totalTiles),
                        totalTiles
                    )
                } catch (_: Throwable) {
                    "$completedTiles / $totalTiles"
                }
            } else {
                title
            }
            val percent = if (totalTiles > 0) {
                ((completedTiles * PERCENT_MAX) / totalTiles).coerceIn(0, PERCENT_MAX)
            } else {
                0
            }
            return NotificationCompat.Builder(
                context,
                OfflineMapDownloadWorker.NOTIFICATION_CHANNEL_OFFLINE_MAP_DOWNLOAD
            )
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(PERCENT_MAX, percent, totalTiles <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        @SuppressLint("MissingPermission")
        internal fun notifyProgressUpdate(
            context: Context,
            completedTiles: Int,
            totalTiles: Int,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            val canPost = sdkInt != 0 && (
                sdkInt < Build.VERSION_CODES.TIRAMISU || try {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                } catch (_: Throwable) { false }
                )
            return if (!canPost) {
                false
            } else {
                try {
                    OfflineMapDownloadWorker.ensureNotificationChannel(context, sdkInt)
                    NotificationManagerCompat.from(context).notify(
                        NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD,
                        buildProgressNotification(context, completedTiles, totalTiles)
                    )
                    true
                } catch (_: Throwable) { false }
            }
        }

        internal fun cancelProgressNotification(context: Context, sdkInt: Int = Build.VERSION.SDK_INT) {
            if (sdkInt == 0) return
            try {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD)
            } catch (_: Throwable) {
                // Non-fatal in mocked/JVM environments
            }
        }

        internal fun resetForTesting() {
            streamOpenerOverrideForTesting = null
            cancelledWorkIds.clear()
            activeCallsByWorkId.values.forEach { it.cancel() }
            activeCallsByWorkId.clear()
            activeWorkId = null
        }
    }
}
