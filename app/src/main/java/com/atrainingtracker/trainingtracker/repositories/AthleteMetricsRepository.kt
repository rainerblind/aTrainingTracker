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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ZoneSnapshotEntry
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Resolved physiological threshold snapshot for a given [sportType] effective at [timestampMs] (`REQ-SET-135.2`).
 */
data class EffectivePhysiologicalThresholds(
    val sportType: BSportType,
    val timestampMs: Long,
    val hrMaxBpm: Int? = null,
    val hrRestBpm: Int? = null,
    val lthrBpm: Int? = null,
    val lt1HrBpm: Int? = null,
    val ftpWatts: Int? = null,
    val cpWatts: Int? = null,
    val wPrimeKj: Float? = null,
    val lt1PowerWatts: Int? = null
)

/**
 * Storage abstraction used by [AthleteMetricsRepository] so pure JVM unit tests can verify the
 * unidirectional state machine without requiring an Android SQLite runtime (`TST-UI-354.2`).
 */
interface AthleteMetricsDataSource {
    fun getAllEntries(): List<AthleteMetricEntry>
    fun getLatestEntry(metricType: AthleteMetricType): AthleteMetricEntry?
    fun getEntryEffectiveAt(metricType: AthleteMetricType, timestampMs: Long): AthleteMetricEntry? =
        getLatestEntry(metricType)
    fun insertEntry(timestampMs: Long, metricType: AthleteMetricType, value: Double): Long
    fun updateEntry(id: Long, metricType: AthleteMetricType, timestampMs: Long, value: Double): Int
    fun deleteEntry(id: Long): Int
    fun seedEntriesInTransaction(seedCandidates: List<AthleteMetricEntry>)

    // Zone History methods (REQ-SET-082)
    fun getAllZoneSnapshots(): List<ZoneSnapshotEntry>
    fun getEffectiveZoneSnapshot(zoneType: SettingsDataStore.ZoneType, timestampMs: Long): ZoneSnapshotEntry?
    fun getLatestZoneSnapshot(zoneType: SettingsDataStore.ZoneType): ZoneSnapshotEntry?
    fun getZoneHistory(zoneType: SettingsDataStore.ZoneType): List<ZoneSnapshotEntry>
    fun insertZoneSnapshot(timestampMs: Long, zoneType: SettingsDataStore.ZoneType, boundaries: List<Int>): Long
    fun updateZoneSnapshot(
        id: Long,
        timestampMs: Long,
        zoneType: SettingsDataStore.ZoneType,
        boundaries: List<Int>
    ): Int
    fun deleteZoneSnapshot(id: Long): Int
    fun seedZoneSnapshotsInTransaction(seedCandidates: List<ZoneSnapshotEntry>)
}

/**
 * Production [AthleteMetricsDataSource] delegating to [AthleteMetricsDatabaseManager] (`AthleteMetrics.db`).
 */
class SqliteAthleteMetricsDataSource(
    private val dbManager: AthleteMetricsDatabaseManager
) : AthleteMetricsDataSource {
    override fun getAllEntries(): List<AthleteMetricEntry> = dbManager.getAllEntries()
    override fun getLatestEntry(metricType: AthleteMetricType): AthleteMetricEntry? =
        dbManager.getLatestEntry(metricType)
    override fun getEntryEffectiveAt(metricType: AthleteMetricType, timestampMs: Long): AthleteMetricEntry? =
        dbManager.getEntryEffectiveAt(metricType, timestampMs)
    override fun insertEntry(timestampMs: Long, metricType: AthleteMetricType, value: Double): Long =
        dbManager.insertEntry(timestampMs, metricType, value)
    override fun updateEntry(
        id: Long,
        metricType: AthleteMetricType,
        timestampMs: Long,
        value: Double
    ): Int = dbManager.updateEntry(id, metricType, timestampMs, value)
    override fun deleteEntry(id: Long): Int = dbManager.deleteEntry(id)
    override fun seedEntriesInTransaction(seedCandidates: List<AthleteMetricEntry>) =
        dbManager.seedEntriesInTransaction(seedCandidates)

    override fun getAllZoneSnapshots(): List<ZoneSnapshotEntry> =
        dbManager.getAllZoneSnapshots()
    override fun getEffectiveZoneSnapshot(zoneType: SettingsDataStore.ZoneType, timestampMs: Long): ZoneSnapshotEntry? =
        dbManager.getEffectiveZoneSnapshot(zoneType, timestampMs)
    override fun getLatestZoneSnapshot(zoneType: SettingsDataStore.ZoneType): ZoneSnapshotEntry? =
        dbManager.getLatestZoneSnapshot(zoneType)
    override fun getZoneHistory(zoneType: SettingsDataStore.ZoneType): List<ZoneSnapshotEntry> =
        dbManager.getZoneHistory(zoneType)
    override fun insertZoneSnapshot(
        timestampMs: Long,
        zoneType: SettingsDataStore.ZoneType,
        boundaries: List<Int>
    ): Long = dbManager.insertZoneSnapshot(timestampMs, zoneType, boundaries)
    override fun updateZoneSnapshot(
        id: Long,
        timestampMs: Long,
        zoneType: SettingsDataStore.ZoneType,
        boundaries: List<Int>
    ): Int = dbManager.updateZoneSnapshot(id, timestampMs, zoneType, boundaries)
    override fun deleteZoneSnapshot(id: Long): Int =
        dbManager.deleteZoneSnapshot(id)
    override fun seedZoneSnapshotsInTransaction(seedCandidates: List<ZoneSnapshotEntry>) =
        dbManager.seedZoneSnapshotsInTransaction(seedCandidates)
}

/**
 * Unidirectional Single Source of Truth repository for timestamped athlete metrics (`REQ-UI-391.3`).
 *
 * Writes all Weight (`kg`), Resting HR (`bpm`), and FTP (`W`) measurements to SQLite (`AthleteMetrics.db`)
 * and projects the chronologically latest entry per metric (`ORDER BY timestamp_ms DESC, _id DESC LIMIT 1`)
 * into [SettingsDataStore].
 */
class AthleteMetricsRepository(
    private val dataSource: AthleteMetricsDataSource,
    private val settingsDataStore: SettingsDataStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val mutex = Mutex()
    private val _entriesFlow = MutableStateFlow<List<AthleteMetricEntry>>(emptyList())
    val entriesFlow: StateFlow<List<AthleteMetricEntry>> = _entriesFlow.asStateFlow()

    /**
     * Loads all entries from SQLite, seeding initial entries once inside a transaction if not yet
     * seeded (`REQ-UI-391.3`).
     */
    suspend fun initializeAndRefresh(nowMs: Long = System.currentTimeMillis()) = withContext(ioDispatcher) {
        mutex.withLock {
            ensureSeededLocked(nowMs)
            _entriesFlow.value = dataSource.getAllEntries()
        }
    }

    /**
     * Atomically seeds existing positive baselines from [SettingsDataStore] into the history table
     * once, guarded by `SettingsDataStore.athleteMetricsSeededFlow` (`REQ-UI-391.3`).
     */
    suspend fun ensureSeededFromDataStore(nowMs: Long = System.currentTimeMillis()) = withContext(ioDispatcher) {
        mutex.withLock {
            ensureSeededLocked(nowMs)
            _entriesFlow.value = dataSource.getAllEntries()
        }
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private suspend fun ensureSeededLocked(
        nowMs: Long,
        excludeSportHrMaxType: AthleteMetricType? = null
    ) {
        val alreadySeeded = settingsDataStore.athleteMetricsSeededFlow.first()
        if (!alreadySeeded) {
            val candidates = mutableListOf<AthleteMetricEntry>()

            val currentWeightKg = settingsDataStore.athleteWeightKgFlow.first().toDouble()
            if (AthleteMetricType.WEIGHT_KG.isValidMetricValue(currentWeightKg)) {
                candidates.add(
                    AthleteMetricEntry(
                        timestampMs = nowMs,
                        metricType = AthleteMetricType.WEIGHT_KG,
                        value = currentWeightKg
                    )
                )
            }

            val currentHrRest = settingsDataStore.hrRestFlow.first()?.toDouble()
            if (currentHrRest != null && AthleteMetricType.HR_REST_BPM.isValidMetricValue(currentHrRest)) {
                candidates.add(
                    AthleteMetricEntry(
                        timestampMs = nowMs,
                        metricType = AthleteMetricType.HR_REST_BPM,
                        value = currentHrRest
                    )
                )
            }

            val currentFtp = settingsDataStore.ftpFlow.first()?.toDouble()
            val ftpTimestamp = settingsDataStore.ftpUpdatedAtFlow.first() ?: nowMs
            if (currentFtp != null && AthleteMetricType.FTP_WATTS.isValidMetricValue(currentFtp)) {
                candidates.add(
                    AthleteMetricEntry(
                        timestampMs = ftpTimestamp,
                        metricType = AthleteMetricType.FTP_WATTS,
                        value = currentFtp
                    )
                )
            }

            dataSource.seedEntriesInTransaction(candidates)
            settingsDataStore.setAthleteMetricsSeeded(true)
        }

        // Independent idempotent migration for legacy KEY_HR_MAX -> HR_MAX_RUN_BPM & HR_MAX_BIKE_BPM (REQ-SET-135.1).
        // Guard against fabricating cross-sport entries when either sport-specific key is already populated.
        val sportHrMaxSeeded = settingsDataStore.sportHrMaxSeededFlow.first()
        if (!sportHrMaxSeeded) {
            val existingRunHrMax = settingsDataStore.hrMaxRunFlow.first()
            val existingBikeHrMax = settingsDataStore.hrMaxBikeFlow.first()
            val legacyHrMax = if (existingRunHrMax == null && existingBikeHrMax == null) {
                settingsDataStore.legacyHrMaxRawFlow.first()?.toDouble()
            } else {
                null
            }
            val sportCandidates = mutableListOf<AthleteMetricEntry>()
            if (legacyHrMax != null) {
                if (excludeSportHrMaxType != AthleteMetricType.HR_MAX_RUN_BPM &&
                    AthleteMetricType.HR_MAX_RUN_BPM.isValidMetricValue(legacyHrMax) &&
                    dataSource.getLatestEntry(AthleteMetricType.HR_MAX_RUN_BPM) == null
                ) {
                    sportCandidates.add(
                        AthleteMetricEntry(
                            timestampMs = nowMs,
                            metricType = AthleteMetricType.HR_MAX_RUN_BPM,
                            value = legacyHrMax
                        )
                    )
                }
                if (excludeSportHrMaxType != AthleteMetricType.HR_MAX_BIKE_BPM &&
                    AthleteMetricType.HR_MAX_BIKE_BPM.isValidMetricValue(legacyHrMax) &&
                    dataSource.getLatestEntry(AthleteMetricType.HR_MAX_BIKE_BPM) == null
                ) {
                    sportCandidates.add(
                        AthleteMetricEntry(
                            timestampMs = nowMs,
                            metricType = AthleteMetricType.HR_MAX_BIKE_BPM,
                            value = legacyHrMax
                        )
                    )
                }
            }
            if (sportCandidates.isNotEmpty()) {
                dataSource.seedEntriesInTransaction(sportCandidates)
                sportCandidates.forEach { syncLatestToDataStoreLocked(it.metricType) }
            }
            settingsDataStore.setSportHrMaxSeeded(true)
        }
    }

    /**
     * Inserts a new measurement entry, refreshes [entriesFlow], and projects the chronologically latest
     * entry for [metricType] into [SettingsDataStore].
     */
    suspend fun addEntry(
        metricType: AthleteMetricType,
        value: Double,
        timestampMs: Long = System.currentTimeMillis()
    ): Long = withContext(ioDispatcher) {
        mutex.withLock {
            ensureSeededLocked(timestampMs, excludeSportHrMaxType = metricType)
            val id = dataSource.insertEntry(timestampMs, metricType, value)
            syncLatestToDataStoreLocked(metricType)
            _entriesFlow.value = dataSource.getAllEntries()
            id
        }
    }

    /**
     * Updates an existing measurement entry, refreshes [entriesFlow], and projects the chronologically latest
     * entry for [metricType] into [SettingsDataStore].
     */
    suspend fun updateEntry(
        id: Long,
        metricType: AthleteMetricType,
        value: Double,
        timestampMs: Long
    ) = withContext(ioDispatcher) {
        mutex.withLock {
            dataSource.updateEntry(id, metricType, timestampMs, value)
            syncLatestToDataStoreLocked(metricType)
            _entriesFlow.value = dataSource.getAllEntries()
        }
    }

    /**
     * Deletes a measurement entry by [id], refreshes [entriesFlow], and projects the remaining latest
     * entry (or clears when empty) into [SettingsDataStore].
     */
    suspend fun deleteEntry(
        id: Long,
        metricType: AthleteMetricType
    ) = withContext(ioDispatcher) {
        mutex.withLock {
            dataSource.deleteEntry(id)
            syncLatestToDataStoreLocked(metricType)
            _entriesFlow.value = dataSource.getAllEntries()
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun syncLatestToDataStoreLocked(metricType: AthleteMetricType) {
        val latest = dataSource.getLatestEntry(metricType)
        when (metricType) {
            AthleteMetricType.WEIGHT_KG -> {
                settingsDataStore.setAthleteWeightKg(latest?.value?.takeIf { it.isFinite() }?.toFloat() ?: 0.0f)
            }
            AthleteMetricType.HR_REST_BPM -> {
                settingsDataStore.setHrRest(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.FTP_WATTS -> {
                settingsDataStore.setFtp(
                    ftp = latest?.value?.takeIf { it.isFinite() }?.roundToInt(),
                    updatedAtMillis = latest?.timestampMs ?: 0L
                )
            }
            AthleteMetricType.CP_WATTS -> {
                settingsDataStore.setCpWatts(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.W_PRIME_KJ -> {
                settingsDataStore.setWPrimeKj(latest?.value?.takeIf { it.isFinite() }?.toFloat())
            }
            AthleteMetricType.HR_MAX_RUN_BPM -> {
                settingsDataStore.setHrMaxRun(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.HR_MAX_BIKE_BPM -> {
                settingsDataStore.setHrMaxBike(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.LTHR_RUN_BPM -> {
                settingsDataStore.setLthrRun(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.LTHR_BIKE_BPM -> {
                settingsDataStore.setLthrBike(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.LT1_HR_RUN_BPM -> {
                settingsDataStore.setLt1HrRun(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.LT1_HR_BIKE_BPM -> {
                settingsDataStore.setLt1HrBike(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
            AthleteMetricType.LT1_PWR_BIKE_WATTS -> {
                settingsDataStore.setLt1PwrBike(latest?.value?.takeIf { it.isFinite() }?.roundToInt())
            }
        }
    }

    /**
     * Resolves the sport-specific physiological thresholds effective at [timestampMs] (`REQ-SET-135.2`).
     * Uses timestamped SQLite lookups (`getEntryEffectiveAt`) with DataStore snapshot fallbacks;
     * strictly leaves [EffectivePhysiologicalThresholds.lthrBpm] as `null` when unconfigured so
     * callers fall back bit-for-bit to the standard 85% HRR formula.
     */
    @Suppress("CyclomaticComplexMethod")
    fun getEffectiveThresholdsAt(
        sportType: BSportType,
        timestampMs: Long
    ): EffectivePhysiologicalThresholds {
        fun effectiveInt(type: AthleteMetricType): Int? =
            dataSource.getEntryEffectiveAt(type, timestampMs)
                ?.value?.takeIf { it.isFinite() }?.roundToInt()?.takeIf { it > 0 }

        fun effectiveFloat(type: AthleteMetricType): Float? =
            dataSource.getEntryEffectiveAt(type, timestampMs)
                ?.value?.takeIf { it.isFinite() }?.toFloat()?.takeIf { it > 0.0f }

        val hrRest = effectiveInt(AthleteMetricType.HR_REST_BPM) ?: settingsDataStore.getHrRestSync()
        val hrMax = when (sportType) {
            BSportType.RUN -> effectiveInt(AthleteMetricType.HR_MAX_RUN_BPM)
                ?: settingsDataStore.getHrMaxRunSync()
                ?: settingsDataStore.getHrMaxSync()
            BSportType.BIKE -> effectiveInt(AthleteMetricType.HR_MAX_BIKE_BPM)
                ?: settingsDataStore.getHrMaxBikeSync()
                ?: settingsDataStore.getHrMaxSync()
            else -> listOfNotNull(
                effectiveInt(AthleteMetricType.HR_MAX_RUN_BPM),
                effectiveInt(AthleteMetricType.HR_MAX_BIKE_BPM)
            ).maxOrNull() ?: settingsDataStore.getHrMaxSync()
        }
        val lthr = when (sportType) {
            BSportType.RUN -> effectiveInt(AthleteMetricType.LTHR_RUN_BPM) ?: settingsDataStore.getLthrRunSync()
            BSportType.BIKE -> effectiveInt(AthleteMetricType.LTHR_BIKE_BPM) ?: settingsDataStore.getLthrBikeSync()
            else -> null
        }
        val lt1Hr = when (sportType) {
            BSportType.RUN -> effectiveInt(AthleteMetricType.LT1_HR_RUN_BPM) ?: settingsDataStore.getLt1HrRunSync()
            BSportType.BIKE -> effectiveInt(AthleteMetricType.LT1_HR_BIKE_BPM) ?: settingsDataStore.getLt1HrBikeSync()
            else -> null
        }
        val includeCyclingPower = sportType != BSportType.RUN
        val ftp = if (includeCyclingPower) {
            effectiveInt(AthleteMetricType.FTP_WATTS) ?: settingsDataStore.getFtpSync()
        } else {
            null
        }
        val cp = if (includeCyclingPower) {
            effectiveInt(AthleteMetricType.CP_WATTS) ?: settingsDataStore.getCpWattsSync()
        } else {
            null
        }
        val wPrime = if (includeCyclingPower) {
            effectiveFloat(AthleteMetricType.W_PRIME_KJ) ?: settingsDataStore.getWPrimeKjSync()
        } else {
            null
        }
        val lt1Pwr = if (includeCyclingPower) {
            effectiveInt(AthleteMetricType.LT1_PWR_BIKE_WATTS) ?: settingsDataStore.getLt1PwrBikeSync()
        } else {
            null
        }

        return EffectivePhysiologicalThresholds(
            sportType = sportType,
            timestampMs = timestampMs,
            hrMaxBpm = hrMax,
            hrRestBpm = hrRest,
            lthrBpm = lthr,
            lt1HrBpm = lt1Hr,
            ftpWatts = ftp,
            cpWatts = cp,
            wPrimeKj = wPrime,
            lt1PowerWatts = lt1Pwr
        )
    }

    // --- ZONE HISTORY PERSISTENCE & RESOLUTION (REQ-SET-082, REQ-UI-2825.3) ---

    // Deadlock-free lock hierarchy: coroutine `mutex` -> `synchronized(zoneReadLock)` -> `dbManager.@Synchronized`.
    // Never invoke suspend calls inside `zoneReadLock`.
    private val zoneReadLock = Any()

    @Volatile
    private var zoneHistoryCache: Map<SettingsDataStore.ZoneType, List<ZoneSnapshotEntry>> = emptyMap()

    @Volatile
    private var zoneHistoryCacheLoaded: Boolean = false

    private val _zoneHistoryFlow =
        MutableStateFlow<Map<SettingsDataStore.ZoneType, List<ZoneSnapshotEntry>>>(emptyMap())
    val zoneHistoryFlow: StateFlow<Map<SettingsDataStore.ZoneType, List<ZoneSnapshotEntry>>> =
        _zoneHistoryFlow.asStateFlow()

    suspend fun refreshZoneHistory() = withContext(ioDispatcher) {
        mutex.withLock {
            refreshZoneHistoryLocked()
        }
    }

    private fun refreshZoneHistoryLocked() {
        val map = synchronized(zoneReadLock) {
            val loaded = LinkedHashMap<SettingsDataStore.ZoneType, List<ZoneSnapshotEntry>>(
                SettingsDataStore.ZoneType.entries.size
            )
            for (type in SettingsDataStore.ZoneType.entries) {
                loaded[type] = dataSource.getZoneHistory(type)
            }
            zoneHistoryCache = loaded
            zoneHistoryCacheLoaded = true
            loaded
        }
        _zoneHistoryFlow.value = map
    }

    suspend fun ensureZoneHistorySeeded(nowMs: Long = System.currentTimeMillis()) = withContext(ioDispatcher) {
        mutex.withLock {
            ensureZoneHistorySeededLocked(nowMs)
            refreshZoneHistoryLocked()
        }
    }

    private suspend fun ensureZoneHistorySeededLocked(nowMs: Long) {
        if (settingsDataStore.zoneHistorySeededFlow.first()) return
        val candidates = mutableListOf<ZoneSnapshotEntry>()
        for (type in SettingsDataStore.ZoneType.entries) {
            val existing = synchronized(zoneReadLock) { dataSource.getLatestZoneSnapshot(type) }
            if (existing == null) {
                val profile = settingsDataStore.loadZoneProfile(type)
                val bounds = profile.toBoundariesList()
                if (profile.isMonotonic()) {
                    candidates.add(
                        ZoneSnapshotEntry(
                            timestampMs = nowMs,
                            zoneType = type,
                            boundaries = bounds
                        )
                    )
                }
            }
        }
        if (candidates.isNotEmpty()) {
            synchronized(zoneReadLock) {
                dataSource.seedZoneSnapshotsInTransaction(candidates)
            }
        }
        settingsDataStore.setZoneHistorySeeded(true)
    }

    suspend fun saveZoneSnapshot(
        zoneType: SettingsDataStore.ZoneType,
        boundaries: List<Int>,
        timestampMs: Long = System.currentTimeMillis()
    ): Long = withContext(ioDispatcher) {
        mutex.withLock {
            ensureZoneHistorySeededLocked(timestampMs)
            val id = synchronized(zoneReadLock) { dataSource.insertZoneSnapshot(timestampMs, zoneType, boundaries) }
            syncLatestZoneSnapshotToDataStoreLocked(zoneType)
            refreshZoneHistoryLocked()
            id
        }
    }

    suspend fun updateZoneSnapshot(
        id: Long,
        zoneType: SettingsDataStore.ZoneType,
        boundaries: List<Int>,
        timestampMs: Long
    ) = withContext(ioDispatcher) {
        mutex.withLock {
            synchronized(zoneReadLock) { dataSource.updateZoneSnapshot(id, timestampMs, zoneType, boundaries) }
            syncLatestZoneSnapshotToDataStoreLocked(zoneType)
            refreshZoneHistoryLocked()
        }
    }

    suspend fun deleteZoneSnapshot(id: Long, zoneType: SettingsDataStore.ZoneType) = withContext(ioDispatcher) {
        mutex.withLock {
            synchronized(zoneReadLock) { dataSource.deleteZoneSnapshot(id) }
            settingsDataStore.setZoneHistorySeeded(true)
            syncLatestZoneSnapshotToDataStoreLocked(zoneType)
            refreshZoneHistoryLocked()
        }
    }

    /** Off-Main resolver for effective zone boundaries at [timestampMs] (`REQ-UI-2825.3`). */
    suspend fun getEffectiveZoneBoundariesAsync(
        zoneType: SettingsDataStore.ZoneType,
        timestampMs: Long
    ): List<Int> = withContext(ioDispatcher) {
        mutex.withLock {
            if (!zoneHistoryCacheLoaded) refreshZoneHistoryLocked()
            resolveEffectiveZoneBoundariesFromCache(zoneType, timestampMs)
        }
    }

    /** Thread-safe effective zone boundaries lookup (`REQ-SET-082.3`, `REQ-UI-2825.3`). */
    fun getEffectiveZoneBoundaries(zoneType: SettingsDataStore.ZoneType, timestampMs: Long): List<Int> = when {
        zoneHistoryCacheLoaded -> resolveEffectiveZoneBoundariesFromCache(zoneType, timestampMs)
        isOnAndroidMainThread() -> loadDataStoreFallbackBoundaries(zoneType)
        else -> synchronized(zoneReadLock) { dataSource.getEffectiveZoneSnapshot(zoneType, timestampMs) }
            ?.boundaries?.takeIf { it.size == zoneType.boundaryCount }
            ?: loadDataStoreFallbackBoundaries(zoneType)
    }

    private fun resolveEffectiveZoneBoundariesFromCache(
        zoneType: SettingsDataStore.ZoneType,
        timestampMs: Long
    ): List<Int> = resolveEffectiveSnapshotInMemory(zoneHistoryCache[zoneType].orEmpty(), timestampMs)
        ?.boundaries?.takeIf { it.size == zoneType.boundaryCount }
        ?: loadDataStoreFallbackBoundaries(zoneType)

    private fun resolveEffectiveSnapshotInMemory(
        history: List<ZoneSnapshotEntry>,
        timestampMs: Long
    ): ZoneSnapshotEntry? {
        val comparator = compareBy<ZoneSnapshotEntry> { it.timestampMs }.thenBy { it.id }
        val effective = if (timestampMs > 0L) {
            history.filter { it.timestampMs <= timestampMs }.maxWithOrNull(comparator)
        } else {
            null
        }
        return effective ?: history.minWithOrNull(comparator)
    }

    private fun loadDataStoreFallbackBoundaries(zoneType: SettingsDataStore.ZoneType): List<Int> =
        (1..zoneType.boundaryCount).map { idx -> settingsDataStore.getZoneMaxSync(zoneType, idx) }

    private fun isOnAndroidMainThread(): Boolean = runCatching {
        android.os.Looper.getMainLooper()?.thread === Thread.currentThread()
    }.getOrDefault(false)

    private suspend fun syncLatestZoneSnapshotToDataStoreLocked(zoneType: SettingsDataStore.ZoneType) {
        val latest = synchronized(zoneReadLock) { dataSource.getLatestZoneSnapshot(zoneType) }
        if (latest != null && latest.boundaries.size == zoneType.boundaryCount) {
            settingsDataStore.applyLatestZoneBoundaries(zoneType, latest.boundaries)
        } else {
            settingsDataStore.resetToDefaults(zoneType)
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: AthleteMetricsRepository? = null

        @JvmStatic
        fun getInstance(context: Context): AthleteMetricsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AthleteMetricsRepository(
                    dataSource = SqliteAthleteMetricsDataSource(
                        AthleteMetricsDatabaseManager.getInstance(context.applicationContext)
                    ),
                    settingsDataStore = SettingsDataStore.getInstance(context.applicationContext)
                ).also { INSTANCE = it }
            }
        }
    }
}
