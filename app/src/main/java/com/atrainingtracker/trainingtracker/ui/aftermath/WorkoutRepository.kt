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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.collection.LruCache
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.R
import com.atrainingtracker.database.DatabaseConstants
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import java.util.Locale
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.tracker.model.AltitudeStatsSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.LiveLapSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.tracker.model.PostProcessingExportDeferralBridge
import com.atrainingtracker.trainingtracker.tracker.model.ResumedWorkoutState
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.tracker.model.TrackerBroadcastContracts
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.climbs.WorkoutClimbIngestionCoordinator
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.CardioPowerTrendSample
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.SummariesManagerClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculator
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.repositories.MultisportLapSamplesRepositoryHelper
import com.atrainingtracker.trainingtracker.repositories.MultisportLapTransitionWindow
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutDeletionNotificationManager
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusGroupData
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourcePoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourceSeries
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.map.TelemetryZoneMath
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutCandidateDto
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionCalculator
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneSample
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvProtocolType
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvScatterIntensityMode
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvThresholdEstimator
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.ThresholdConfidence
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import kotlin.math.roundToInt
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Domain representation of aggregated workout statistics for an equipment item or period (REQ-UI-511.1).
 */
data class WorkoutStatsSummary(
    val totalDistanceM: Double = 0.0,
    val totalActiveTimeS: Long = 0L,
    val totalAscentM: Int = 0,
    val firstUsage: String? = null,
    val lastUsage: String? = null,
    val count: Int = 0
)

/**
 * Acts as the centralized data hub and single source of truth for all workout-related history.
 *
 * This repository orchestrates the flow of data between the persistent SQLite databases
 * (Summaries and Samples) and the UI layer. It provides reactive StateFlows for observing
 * the complete workout list and individual sessions, while handling complex background
 * operations such as progressive history loading, spatial path decoding, and atomic
 * database synchronization.
 *
 * Architectural Role: Data access layer with state management.
 * Threading: Most operations are offloaded to [Dispatchers.IO] using a [SupervisorJob].
 */
class WorkoutRepository private constructor(private val context: Context) : CoroutineScope, ClusterWorkoutDataPort {

    init { ClusterWorkoutDataPortRegistry.registerProvider({ ctx -> getInstance(ctx) }, { resetForTesting(null) }) }

    private constructor(application: Application) : this(application as Context)

    private val application get() = context
    private val app get() = (context as? Application) ?: (context.applicationContext as? Application)

    companion object {
        private val TAG = WorkoutRepository::class.java.simpleName
        private val DEBUG = TrainingApplication.getDebug(true)

        const val PREF_CLIMBS_WORKOUT_BACKFILL_V1 = "climbs_workout_backfill_v1"
        const val PREF_CLIMBS_WORKOUT_CLEANUP_V2 = "climbs_workout_cleanup_v2"
        const val PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3 = "climbs_workout_deduplication_v3"

        @JvmStatic
        val cropMutex get() = com.atrainingtracker.trainingtracker.domain.crop.CropCoordinator.mutex

        const val MIN_FREE_STORAGE_MB: Long = 50L

        @Volatile
        private var INSTANCE: WorkoutRepository? = null

        /**
         * Provides a thread-safe singleton instance of the repository.
         * Uses double-check locking to ensure performance and safety.
         *
         * @param application The application context used for initialization.
         */
        @JvmStatic
        fun getInstance(application: Application): WorkoutRepository {
            return getInstance(application as Context)
        }

        @JvmStatic
        fun getInstance(context: Context): WorkoutRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = try { context.applicationContext ?: context } catch (_: Throwable) { context }
                    val newInstance = WorkoutRepository(appContext)
                    INSTANCE = newInstance
                    newInstance
                }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: WorkoutRepository? = null) {
            INSTANCE?.job?.cancel()
            INSTANCE?.recentHrvThresholdsCache?.evictAll()
            INSTANCE = newInstance
            ClusterWorkoutDataPortRegistry.setTestOverride(newInstance)
        }

        internal const val MAX_OVERLAY_POINTS = WorkoutMultiSourceSampleDiscovery.MAX_OVERLAY_POINTS
        internal const val HRV_THRESHOLD_CACHE_SIZE = 64

        /**
         * Discovers source-qualified columns strictly matching `"^${type.name} \\((.+)\\)$"` or
         * `"^${type.name}_(gps|google_fused|att_fused)$"` so canonical ProxySensor columns are never
         * double-counted (`REQ-PER-042.1`, `REQ-PER-044.2`). Delegates to [WorkoutMultiSourceSampleDiscovery].
         */
        fun discoverNamedSourceColumns(
            existingColumns: Collection<String>,
            sensorType: SensorType
        ): List<Pair<String, String>> =
            WorkoutMultiSourceSampleDiscovery.discoverNamedSourceColumns(existingColumns, sensorType)

        /**
         * Maps overlay-eligible metrics (`ALTITUDE`, `SPEED_mps`, `SLOPE`, `HR`, `POWER`, `CADENCE`)
         * that have at least 2 distinct source columns (`REQ-PER-042.1`, `REQ-PER-044.2`).
         * Delegates to [WorkoutMultiSourceSampleDiscovery].
         */
        fun discoverMultiSourceOverlayColumns(
            existingColumns: Collection<String>
        ): Map<TelemetryMetricType, List<Pair<String, String>>> =
            WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(existingColumns)

        /**
         * Resolves the elapsed seconds offset of an ISO datetime timestamp relative to [initialEpochSec].
         *
         * @param timeStr Timestamp string in "yyyy-MM-dd HH:mm:ss" format.
         * @param initialEpochSec The anchor timestamp in epoch seconds, or null if this is the first sample.
         * @return A pair of (relativeElapsedSec, resolvedAnchorEpochSec). If parsing fails, returns (null, initialEpochSec).
         */
        @JvmStatic
        internal fun parseTimestampOffset(timeStr: String?, initialEpochSec: Long?): Pair<Long?, Long?> {
            if (timeStr.isNullOrBlank()) return Pair(null, initialEpochSec)
            return try {
                val formatted = if (timeStr.length == 19 && timeStr[10] == ' ') {
                    timeStr.replace(' ', 'T')
                } else {
                    timeStr
                }
                val epoch = java.time.LocalDateTime.parse(formatted).toEpochSecond(java.time.ZoneOffset.UTC)
                val anchor = initialEpochSec ?: epoch
                Pair((epoch - anchor).coerceAtLeast(0L), anchor)
            } catch (e: Exception) {
                Pair(null, initialEpochSec)
            }
        }

        /**
         * Quotes a SQL column identifier using standard double quotes, escaping embedded quotes.
         * Ensures source-qualified location columns like "LATITUDE (Google Fused)" are parsed
         * as identifiers rather than expressions or syntax errors by SQLiteQueryBuilder.
         * (ATT-4707 / REQ-DAT-033.4)
         */
        @JvmStatic
        internal fun quoteSqlIdentifier(col: String): String = "\"${col.replace("\"", "\"\"")}\""

        @JvmStatic
        fun getSamplesTableName(baseFileName: String): String =
            WorkoutSamplesDatabaseManager.getTableName(baseFileName)
    }

    private val job = SupervisorJob()
    override val coroutineContext = Dispatchers.Default + job

    // Helper instances, initialized lazily
    @VisibleForTesting
    internal var deletionHelperInstance: WorkoutDeletionHelper? = null
    private val deletionHelper get() = deletionHelperInstance ?: WorkoutDeletionHelper(application)
    private val summariesManager get() = WorkoutSummariesDatabaseManager.getInstance(application)
    private val samplesManager get() = WorkoutSamplesDatabaseManager.getInstance(application)
    private val equipmentDbHelper get() = EquipmentDbHelper.getInstance(application)
    private val sportTypeDatabaseManager get() = SportTypeDatabaseManager.getInstance(application)
    private val exportManager get() = ExportManager(application)
    private val stravaUploadDbHelper get() = StravaUploadDbHelper.getInstance(application)
    private val lapsDatabaseManager get() = LapsDatabaseManager.getInstance(application)
    private val clusterDataPort by lazy { SummariesManagerClusterWorkoutDataPort(application) }
    private val raceResultsStore by lazy {
        com.atrainingtracker.trainingtracker.repositories.RaceResultsStore { summariesManager }
    }
    private val pendingDeleteCascadeFlag = ThreadLocal<java.util.concurrent.atomic.AtomicBoolean>()
    private val deletionCoordinator by lazy {
        com.atrainingtracker.trainingtracker.repositories.WorkoutDeletionCoordinator(
            application = application,
            summariesManagerProvider = { summariesManager },
            samplesManagerProvider = { samplesManager },
            lapsDatabaseManagerProvider = { lapsDatabaseManager },
            stravaUploadDbHelperProvider = { stravaUploadDbHelper },
            resolvePreDeleteWorkout = { workoutId -> getWorkoutDataDirect(workoutId) },
            onEvictCaches = { workoutId ->
                recentHrvThresholdsCache.remove(workoutId)
                ineligibleCardioPowerWorkoutIds.remove(workoutId)
                if (isListLoading.get()) {
                    deletedDuringLoadIds.add(workoutId)
                }
                LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)
            },
            onRemoveFromAllWorkouts = { removedIds ->
                if (removedIds.isNotEmpty()) {
                    _allWorkouts.update { currentList ->
                        currentList.filterNot { it.id in removedIds }
                    }
                }
            },
            onEmitMutationEvent = { event ->
                _workoutMutationEvents.tryEmit(event)
            }
        )
    }

    fun getLaps(workoutId: Long): List<LapData> = lapsDatabaseManager.getLaps(workoutId) ?: emptyList()
    fun getLap(workoutId: Long, lapNr: Long): LapData? = getLaps(workoutId).find { it.lapNr == lapNr }
    override fun getExtremaPosition(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType): LatLng? =
        summariesManager.getExtremaPosition(workoutId, sensorType, extremaType)
    fun getExtremaValue(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType): Double? =
        summariesManager.getExtremaValue(workoutId, sensorType, extremaType)
    fun getHistoricalPowerBenchmarks(): Map<Int, Double> =
        summariesManager.historicalPowerBenchmarks
    fun getHistoricalPowerBenchmarks(window: MmpPrReferenceWindow): Map<Int, Double> =
        if (window == MmpPrReferenceWindow.ALL_TIME) getHistoricalPowerBenchmarks()
        else WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(summariesManager.database, window)
    suspend fun setWorkoutExcludedFromPrs(workoutId: Long, excluded: Boolean): Boolean =
        WorkoutMmpRepositoryHelper.setWorkoutExcludedFromPrs(
            { summariesManager.database },
            _allWorkouts,
            { _workoutMutationEvents.tryEmit(it) },
            workoutId,
            excluded
        )

    suspend fun getWorkoutMmpSnapshot(workoutId: Long): WorkoutMmpBenchmarkQueries.Snapshot = withContext(Dispatchers.IO) {
        WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(summariesManager.database, samplesManager.database, workoutId)
    }

    fun notifyHistoricalPowerBenchmarksUpdated(workoutId: Long = -1L) {
        _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
    }

    fun triggerHistoricalPowerPeakBackfillIfPending(): Job =
        WorkoutMmpRepositoryHelper.launchPowerPeakBackfillIfPending(this, application) {
            notifyHistoricalPowerBenchmarksUpdated()
        }
    fun getBaseFileName(workoutId: Long): String? = summariesManager.getBaseFileName(workoutId)
    fun getOldWorkouts(daysToKeep: Int): List<Long> = summariesManager.getOldWorkouts(daysToKeep)
    fun getFinishedWorkoutCount(): Int = summariesManager.finishedWorkoutCount
    /** Returns true if at least one finished workout exists for [localDate] in the local timezone (`REQ-UI-525.3`, `ATT-9798`). */
    suspend fun hasWorkoutOnDate(localDate: java.time.LocalDate): Boolean =
        withContext(Dispatchers.IO) { summariesManager.hasWorkoutOnDate(localDate) }
    fun getWorkoutTrainingLoadRecords(): List<WorkoutTrainingLoadSample> = summariesManager.workoutTrainingLoadRecords
    fun getCardioPowerDynamicsFitnessTrendSamples(minR2: Double): List<CardioPowerTrendSample> =
        summariesManager.getCardioPowerDynamicsFitnessTrendSamples(minR2)
    val allWorkoutStartLocations: List<LatLng> get() = summariesManager.allWorkoutStartLocations
    fun deleteWorkoutSummary(workoutId: Long): Boolean {
        recentHrvThresholdsCache.remove(workoutId)
        return summariesManager.deleteWorkout(workoutId)
    }
    fun deleteWorkoutLaps(workoutId: Long) = lapsDatabaseManager.deleteWorkout(workoutId)
    fun deleteWorkoutSamples(fileBaseName: String) = samplesManager.deleteWorkout(fileBaseName)
    override fun reassignClusterWorkouts(sourceId: Long, targetId: Long) = summariesManager.reassignClusterWorkouts(sourceId, targetId)

    @JvmOverloads
    fun createNewTrackedWorkout(
        baseFileName: String,
        sportTypeId: Long,
        bSportType: com.atrainingtracker.banalservice.BSportType,
        isTrainer: Boolean = false
    ): Long {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL, "")
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD, "")
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA, com.atrainingtracker.banalservice.sensor.MySensorManager.EMPTY_GC_DATA)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportTypeId)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, baseFileName)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SOURCE, WorkoutSource.TRACKED.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 0)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER, if (isTrainer) 1 else 0)
        }
        return insertWorkoutSummary(values)
    }

    fun updateWorkoutSportAndGcData(workoutId: Long, sportTypeId: Long, bSportType: com.atrainingtracker.banalservice.BSportType, gcData: String?) {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportTypeId)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
            if (gcData != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA, gcData)
            }
        }
        updateWorkoutSummary(workoutId, values)
    }

    fun updateWorkoutTotalTime(workoutId: Long, timeTotal_s: Int) {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, timeTotal_s)
        }
        updateWorkoutSummary(workoutId, values)
        LiveWorkoutCardStateStore.Default.onPausedTick(workoutId, timeTotal_s.toLong())
    }

    fun updateWorkoutAuxiliaryMetadata(workoutId: Long, gcData: String?, sportTypeId: Long?, bSportType: com.atrainingtracker.banalservice.BSportType?) {
        val values = ContentValues()
        if (gcData != null) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA, gcData)
        }
        if (sportTypeId != null && sportTypeId > 0) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportTypeId)
        }
        if (bSportType != null && bSportType != com.atrainingtracker.banalservice.BSportType.UNKNOWN) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
        }
        if (values.size() > 0) {
            updateWorkoutSummary(workoutId, values)
        }
    }

    fun createSamplesTable(baseFileName: String, sensorTypes: List<SensorType> = listOf(*SensorType.values())) {
        samplesManager.createNewTable(baseFileName, sensorTypes)
    }

    fun existsSamplesTable(baseFileName: String): Boolean = samplesManager.existsTable(baseFileName)

    @JvmOverloads
    fun applyAltitudeDriftCorrection(
        samplesTable: String,
        altitudeCorrection: Double,
        prevCalTimeMs: Long,
        currentCalTimeMs: Long,
        sessionEpochStartTimeMs: Long = -1L
    ): Int =
        samplesManager.applyAltitudeDriftCorrection(
            samplesTable,
            altitudeCorrection,
            prevCalTimeMs,
            currentCalTimeMs,
            sessionEpochStartTimeMs
        )

    fun shiftAltitudeData(workoutId: Long, altitudeCorrection: Double, prevCalTimeMs: Long, currentCalTimeMs: Long) {
        summariesManager.shiftAltitudeData(workoutId, altitudeCorrection, prevCalTimeMs, currentCalTimeMs)
    }

    fun syncAltitudeSummaryFromSession(
        workoutId: Long,
        sampledAltitudes: List<Double>?,
        ascent: Double,
        descent: Double,
        altStats: AltitudeStatsSnapshot?
    ) {
        summariesManager.syncAltitudeSummaryFromSession(
            workoutId,
            sampledAltitudes,
            ascent,
            descent,
            altStats
        )
    }

    fun getEncodedStreams(workoutId: Long): WorkoutSummariesDatabaseManager.EncodedStreams? =
        summariesManager.getEncodedStreams(workoutId)

    fun getExtremaForWorkouts(workoutIds: List<Long>): List<WorkoutSummariesDatabaseManager.ExtremaRecord> =
        summariesManager.getExtremaForWorkouts(workoutIds)

    fun saveAccumulatedSensorTypes(workoutId: Long, sensorTypes: Set<SensorType>) {
        summariesManager.saveAccumulatedSensorTypes(workoutId, sensorTypes)
    }

    /**
     * Idempotently upserts additional active [SensorType] entries into `AccumulatedSensors`
     * for [workoutId] without duplicating existing rows (`REQ-TRK-084.2`, `REQ-TRK-084.3`, `REQ-TRK-084.4`).
     */
    fun addAccumulatedSensorTypes(workoutId: Long, sensorTypes: Set<SensorType>) {
        if (workoutId <= 0L || sensorTypes.isEmpty()) return
        summariesManager.saveAccumulatedSensorTypes(workoutId, sensorTypes)
    }

    /**
     * Retrieves the persisted [SensorType] set recorded in `AccumulatedSensors` for [workoutId]
     * (`REQ-TRK-084.3`).
     */
    fun getAccumulatedSensorTypes(workoutId: Long): Set<SensorType> {
        if (workoutId <= 0L) return emptySet()
        return summariesManager.getAccumulatedSensorTypes(workoutId)
    }

    fun saveLap(workoutId: Long, lapNr: Long, lapTime: Int, lapDistance: Double, averageSpeed: Double) {
        lapsDatabaseManager.saveLap(workoutId, lapNr, lapTime, lapDistance, averageSpeed)
        LiveWorkoutCardStateStore.Default.onLapSaved(
            workoutId,
            LiveLapSnapshot(
                workoutId = workoutId,
                lapNr = lapNr,
                timeTotalS = lapTime,
                distanceTotalM = lapDistance,
                speedAverageMps = averageSpeed
            )
        )
    }

    fun updateMapAndStreams(workoutId: Long, polyline: String?, altitudeStream: String?, distanceStream: String?) {
        summariesManager.updateMapAndStreams(workoutId, polyline, altitudeStream, distanceStream)
        if (polyline != null) {
            setMapPolyline(workoutId, polyline)
        }
        if (altitudeStream != null && distanceStream != null) {
            setElevationStreams(workoutId, altitudeStream, distanceStream)
        }
    }

    fun updateWorkoutClusterId(workoutId: Long, clusterId: Long) {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID, clusterId)
        }
        updateWorkoutSummary(workoutId, values)
    }

    fun updateRecordingErrors(workoutId: Long, errorJson: String?) {
        if (errorJson != null) {
            summariesManager.updateRecordingErrors(workoutId, errorJson)
        }
        setRecordingErrors(workoutId, errorJson)
    }

    fun markWorkoutFinishedBlocking(workoutId: Long) {
        runCatching { WorkoutPauseRepository.getInstance(application).closeOpenPausesForWorkout(workoutId) }
        summariesManager.setWorkoutFinished(workoutId)
        LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)
    }

    fun warmUp() {
        summariesManager.database
    }

    fun getResumedWorkoutState(): ResumedWorkoutState? {
        val projection = arrayOf(
            WorkoutSummaries.FILE_BASE_NAME, WorkoutSummaries.C_ID, WorkoutSummaries.TIME_TOTAL_s,
            WorkoutSummaries.TIME_ACTIVE_s, WorkoutSummaries.CALORIES, WorkoutSummaries.LAPS,
            WorkoutSummaries.DISTANCE_TOTAL_m, WorkoutSummaries.ASCENDING, WorkoutSummaries.DESCENDING
        )
        return summariesManager.database.query(
            WorkoutSummaries.TABLE, projection, "${WorkoutSummaries.FINISHED} = 0",
            null, null, null, "${WorkoutSummaries.C_ID} DESC", "1"
        ).use { if (it.moveToFirst()) readResumedWorkoutStateFromCursor(it) else null }
    }

    private fun readResumedWorkoutStateFromCursor(cursor: Cursor): ResumedWorkoutState {
        val workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
        val baseFileName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)) ?: ""
        val timeActive = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_ACTIVE_s))
        val distanceTotal = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
        val laps = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.LAPS))
            .coerceAtLeast(com.atrainingtracker.banalservice.BANALService.INIT_LAP_NR)
        val ascentCol = cursor.getColumnIndex(WorkoutSummaries.ASCENDING)
        val descentCol = cursor.getColumnIndex(WorkoutSummaries.DESCENDING)
        val ascent = if (ascentCol >= 0 && !cursor.isNull(ascentCol)) cursor.getDouble(ascentCol) else 0.0
        val descent = if (descentCol >= 0 && !cursor.isNull(descentCol)) cursor.getDouble(descentCol) else 0.0
        val (timeLap, distanceLap) = resolveActiveLapCounters(workoutId, laps, timeActive, distanceTotal)
        return ResumedWorkoutState(
            baseFileName, workoutId, cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_TOTAL_s)),
            timeActive, cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.CALORIES)), laps,
            distanceTotal, ascent, descent, timeLap, distanceLap, queryLastFiniteAltitude(baseFileName)
        )
    }

    private fun resolveActiveLapCounters(
        workoutId: Long, laps: Int, timeActive: Int, distanceTotal: Double
    ): Pair<Int, Double> {
        if (laps <= 1) return timeActive to distanceTotal
        return try {
            val completed = getLaps(workoutId)
            if (completed.isNullOrEmpty()) timeActive to distanceTotal
            else maxOf(0, timeActive - completed.sumOf { it.timeTotalS }) to
                maxOf(0.0, distanceTotal - completed.sumOf { it.distanceTotalM })
        } catch (t: Throwable) {
            Log.w("WorkoutRepository", "Failed to compute active lap metrics for workout $workoutId", t)
            timeActive to distanceTotal
        }
    }

    private fun queryLastFiniteAltitude(baseFileName: String): Double =
        MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesManager, baseFileName)

    /**
     * Retroactively backfills or reconciles multisport `LAP_NR` windows in `WorkoutSamples.db`
     * behind the repository boundary (`REQ-TRK-096`, `REQ-WKO-044.4`, `coding_standards.md` §2.5).
     */
    fun applyMultisportTransitionLapWindows(
        baseFileName: String,
        windows: List<MultisportLapTransitionWindow>
    ) = MultisportLapSamplesRepositoryHelper.applyTransitionWindows(samplesManager, baseFileName, windows)

    fun interface LiveSampleFailureCallback {
        fun onFailure(message: String, exception: Exception?)
    }

    @JvmOverloads
    fun recordLiveSample(
        baseFileName: String,
        workoutId: Long,
        samplingValues: ContentValues,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrement: StreamIncrement?,
        name2Type: Map<String, SensorValueType>?,
        onSampleFailure: LiveSampleFailureCallback? = null
    ): Boolean {
        val samplesDb = samplesManager.database
        val summariesDb = summariesManager.database
        if (samplesDb == null || summariesDb == null) return false
        val tableName = getSamplesTableName(baseFileName)

        var sampleInserted = false
        var summariesCommitted = false
        samplesDb.beginTransaction()
        try {
            sampleInserted = writeSampleAndSummaryInNestedTransaction(
                samplesDb, summariesDb, tableName, baseFileName, workoutId,
                samplingValues, summaryValues, extremaUpdates, streamIncrement, name2Type, onSampleFailure
            )
            if (sampleInserted) samplesDb.setTransactionSuccessful()
            summariesCommitted = true
        } catch (e: Exception) {
            onSampleFailure?.onFailure("Error during async DB write for table $tableName", e)
        } finally {
            samplesDb.endTransaction()
        }

        if (summariesCommitted) {
            LiveWorkoutCardStateStore.Default.onLiveSamplePersisted(
                workoutId, summaryValues, samplingValues, extremaUpdates
            )
        }
        return sampleInserted
    }

    @Suppress("LongParameterList")
    private fun writeSampleAndSummaryInNestedTransaction(
        samplesDb: android.database.sqlite.SQLiteDatabase, summariesDb: android.database.sqlite.SQLiteDatabase,
        tableName: String, baseFileName: String, workoutId: Long,
        samplingValues: ContentValues, summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>, streamIncrement: StreamIncrement?,
        name2Type: Map<String, SensorValueType>?, onSampleFailure: LiveSampleFailureCallback?
    ): Boolean {
        summariesDb.beginTransaction()
        try {
            val sampleInserted = try {
                samplesDb.insertOrThrow(tableName, null, samplingValues)
                true
            } catch (e: android.database.SQLException) {
                handleMissingColumns(samplesDb, tableName, samplingValues, name2Type, e, baseFileName, onSampleFailure)
            }
            applyLiveExtremaAndSummaryUpdate(summariesDb, workoutId, summaryValues, extremaUpdates, streamIncrement)
            summariesDb.setTransactionSuccessful()
            return sampleInserted
        } finally {
            summariesDb.endTransaction()
        }
    }

    private fun applyLiveExtremaAndSummaryUpdate(
        summariesDb: android.database.sqlite.SQLiteDatabase, workoutId: Long,
        summaryValues: ContentValues, extremaUpdates: List<ExtremaUpdate>, streamIncrement: StreamIncrement?
    ) {
        for (u in extremaUpdates) {
            if (u.count != null) {
                summariesManager.updateExtremaValue(
                    summariesDb, workoutId, u.type, u.extrema, u.value, u.pos, u.count
                )
            } else {
                summariesManager.updateExtremaValue(summariesDb, workoutId, u.type, u.extrema, u.value, u.pos)
            }
        }
        summariesDb.update(
            WorkoutSummaries.TABLE, summaryValues, "${WorkoutSummaries.C_ID}=?", arrayOf(workoutId.toString())
        )
        if (streamIncrement != null) {
            summariesManager.appendToMapAndStreams(
                workoutId, streamIncrement.polylineIncrement,
                streamIncrement.altitudeIncrement, streamIncrement.distanceIncrement
            )
        }
    }

    @JvmOverloads
    fun handleMissingColumns(
        samplesDb: android.database.sqlite.SQLiteDatabase,
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        insertException: android.database.SQLException?,
        baseFileName: String,
        onSampleFailure: LiveSampleFailureCallback? = null
    ): Boolean {
        val errMsg = insertException?.message
        var currentTable = tableName
        if (errMsg != null && errMsg.contains("no such table")) {
            val validTable = try { getSamplesTableName(baseFileName) } catch (_: Exception) { null }
            if (validTable != null) {
                try {
                    samplesManager.createNewTable(baseFileName, listOf(*SensorType.values()))
                    currentTable = validTable
                } catch (createEx: Exception) {
                    onSampleFailure?.onFailure("Failed to self-heal missing sample table $validTable", createEx)
                    return false
                }
            } else {
                onSampleFailure?.onFailure("Unrecoverable SQLite error: sample table $currentTable does not exist and baseFileName ($baseFileName) is invalid", insertException)
                return false
            }
        } else if (errMsg != null && !errMsg.contains("no such column") && !errMsg.contains("has no column named")) {
            onSampleFailure?.onFailure("Unrecoverable SQLite error inserting sample into table $currentTable", insertException)
            return false
        }

        val existingColumns = SqliteSchemaUtils.getTableColumnNames(samplesDb, currentTable).toMutableSet()

        if (existingColumns.isEmpty()) {
            try {
                samplesDb.query(currentTable, null, null, null, null, null, null, "1").use { cursor ->
                    cursor?.columnNames?.let { existingColumns.addAll(it) }
                }
            } catch (_: Exception) {}
        }

        try {
            for (key in values.keySet()) {
                val queryKey = if (key.startsWith("\"") && key.endsWith("\"") && key.length >= 2) {
                    key.substring(1, key.length - 1).replace("\"\"", "\"")
                } else key
                if (!existingColumns.contains(queryKey)) {
                    val valueType = name2Type?.get(key)
                    val type = when (valueType) {
                        SensorValueType.INTEGER -> "int"
                        SensorValueType.DOUBLE -> "double"
                        else -> "text"
                    }
                    val quotedColumn = "\"${queryKey.replace("\"", "\"\"")}\""
                    samplesDb.execSQL("ALTER TABLE $currentTable ADD COLUMN $quotedColumn $type null;")
                    existingColumns.add(queryKey)
                }
            }
            samplesDb.insertOrThrow(currentTable, null, values)
            return true
        } catch (e: Exception) {
            onSampleFailure?.onFailure("Failed to fix schema or insert after schema fix for table $currentTable", e)
            return false
        }
    }
    fun getUploadToStravaStatus(workoutId: Long): Int {
        return try {
            summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.UPLOAD_TO_STRAVA),
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID} = ?",
                arrayOf(workoutId.toString()),
                null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else -1
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not query uploadToStrava for workout $workoutId", e)
            -1
        }
    }

    /**
     * Memory-bounded streaming callback for sample export (REQ-DAT-042.2).
     */
    fun streamSamples(fileBaseName: String, consumer: SampleConsumer) {
        val tableName = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        try {
            samplesManager.database.query(tableName, null, null, null, null, null, null).use { cursor ->
                if (cursor == null) return

                fun col(name: String): Int = try {
                    cursor.getColumnIndexOrThrow(name)
                } catch (e: Exception) {
                    cursor.getColumnIndex(name)
                }

                val timeIdx = col(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
                val lapIdx = col(SensorType.LAP_NR.name)
                val latIdx = col(SensorType.LATITUDE.name)
                val lngIdx = col(SensorType.LONGITUDE.name)
                val altIdx = col(SensorType.ALTITUDE.name)
                val distIdx = col(SensorType.DISTANCE_m.name)
                val spdIdx = col(SensorType.SPEED_mps.name)
                val hrIdx = col(SensorType.HR.name)
                val cadIdx = col(SensorType.CADENCE.name)
                val pwrIdx = col(SensorType.POWER.name)
                val tempIdx = col(SensorType.TEMPERATURE.name)
                val radarThreatCountIdx = col(SensorType.RADAR_THREAT_COUNT.name)
                val radarClosestDistIdx = col(SensorType.RADAR_CLOSEST_DISTANCE_m.name)
                val radarApproachSpdIdx = col(SensorType.RADAR_APPROACH_SPEED_mps.name)
                val radarVehCountIdx = col(SensorType.RADAR_VEHICLE_COUNT.name)
                val radarPassingDistIdx = col(SensorType.RADAR_PASSING_DISTANCE_m.name)
                val radarLargeVehCountIdx = col(SensorType.RADAR_LARGE_VEHICLE_COUNT.name)
                val balanceIdx = col(SensorType.PEDAL_POWER_BALANCE.name)
                val teLIdx = col(SensorType.TORQUE_EFFECTIVENESS_L.name)
                val teRIdx = col(SensorType.TORQUE_EFFECTIVENESS_R.name)
                val psLIdx = col(SensorType.PEDAL_SMOOTHNESS_L.name)
                val psRIdx = col(SensorType.PEDAL_SMOOTHNESS_R.name)
                val psCombIdx = col(SensorType.PEDAL_SMOOTHNESS.name)
                val voIdx = col(SensorType.VERTICAL_OSCILLATION.name)
                val gctIdx = col(SensorType.GROUND_CONTACT_TIME.name)
                val gctbIdx = col(SensorType.GROUND_CONTACT_BALANCE.name)
                val stepIdx = col(SensorType.STEP_LENGTH.name)
                val vrIdx = col(SensorType.VERTICAL_RATIO.name)

                fun getDoubleOrNull(idx: Int): Double? =
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        try { cursor.getDouble(idx) } catch (e: Exception) { null }
                    } else null

                fun getIntOrNull(idx: Int): Int? =
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        try { cursor.getInt(idx) } catch (e: Exception) { null }
                    } else null

                while (cursor.moveToNext()) {
                    val rawLap = if (lapIdx >= 0 && !cursor.isNull(lapIdx)) {
                        try { cursor.getInt(lapIdx) } catch (e: Exception) { 1 }
                    } else 1
                    val lapVal = if (rawLap >= 0) rawLap else 1

                    val timeVal = if (timeIdx >= 0) {
                        try { cursor.getString(timeIdx) } catch (e: Exception) { null }
                    } else null

                    val record = WorkoutSampleRecord(
                        time = timeVal,
                        lapNr = lapVal,
                        latitude = getDoubleOrNull(latIdx),
                        longitude = getDoubleOrNull(lngIdx),
                        altitude = getDoubleOrNull(altIdx),
                        distanceM = getDoubleOrNull(distIdx),
                        speedMps = getDoubleOrNull(spdIdx),
                        hr = getIntOrNull(hrIdx),
                        cadence = getDoubleOrNull(cadIdx),
                        power = getDoubleOrNull(pwrIdx),
                        temperature = getDoubleOrNull(tempIdx),
                        radarThreatCount = getIntOrNull(radarThreatCountIdx),
                        radarClosestDistanceM = getDoubleOrNull(radarClosestDistIdx),
                        radarApproachSpeedMps = getDoubleOrNull(radarApproachSpdIdx),
                        radarVehicleCount = getIntOrNull(radarVehCountIdx),
                        radarPassingDistanceM = getDoubleOrNull(radarPassingDistIdx),
                        radarLargeVehicleCount = getIntOrNull(radarLargeVehCountIdx),
                        pedalPowerBalance = getDoubleOrNull(balanceIdx),
                        torqueEffectivenessL = getDoubleOrNull(teLIdx),
                        torqueEffectivenessR = getDoubleOrNull(teRIdx),
                        pedalSmoothnessL = getDoubleOrNull(psLIdx),
                        pedalSmoothnessR = getDoubleOrNull(psRIdx),
                        pedalSmoothnessCombined = getDoubleOrNull(psCombIdx),
                        verticalOscillationCm = getDoubleOrNull(voIdx),
                        groundContactTimeMs = getDoubleOrNull(gctIdx),
                        groundContactBalancePct = getDoubleOrNull(gctbIdx),
                        stepLengthM = getDoubleOrNull(stepIdx),
                        verticalRatioPct = getDoubleOrNull(vrIdx)
                    )
                    consumer.accept(record)
                }
            }
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            Log.w(TAG, "streamSamples failed for $fileBaseName", e)
            throw e
        }
    }

    /**
     * Computes post-workout cycling radar traffic statistics from recorded sample points (REQ-RAD-005, REQ-TRK-073.4).
     */
    fun computeRadarTrafficSummaryFromSamples(
        fileBaseName: String,
        totalDistanceM: Double,
        activeTimeSec: Long,
        closePassThresholdM: Float = 1.5f
    ): RadarTrafficSummary? {
        var hasRadar = false
        var maxVehicles = 0
        var maxApproachSpeed = 0.0
        var maxAbsoluteSpeed = 0.0
        var highThreatCount = 0
        var minPassingDist: Double? = null
        var closePasses = 0
        var maxLargeVehicles = 0
        var prevVehicles = 0
        var currentOvertakeMinPassDist: Double? = null

        try {
            streamSamples(fileBaseName) { sample ->
                if (sample.radarVehicleCount != null || sample.radarThreatCount != null || sample.radarPassingDistanceM != null) {
                    hasRadar = true
                }
                sample.radarPassingDistanceM?.let { passDist ->
                    if (minPassingDist == null || passDist < minPassingDist!!) {
                        minPassingDist = passDist
                    }
                    if (currentOvertakeMinPassDist == null || passDist < currentOvertakeMinPassDist!!) {
                        currentOvertakeMinPassDist = passDist
                    }
                }
                sample.radarVehicleCount?.let { count ->
                    if (count > prevVehicles) {
                        if (currentOvertakeMinPassDist != null && currentOvertakeMinPassDist!! < closePassThresholdM) {
                            closePasses++
                        }
                        currentOvertakeMinPassDist = null
                        prevVehicles = count
                    }
                    if (count > maxVehicles) maxVehicles = count
                }
                sample.radarLargeVehicleCount?.let { count ->
                    if (count > maxLargeVehicles) maxLargeVehicles = count
                }
                sample.radarApproachSpeedMps?.let { appSpd ->
                    if (appSpd > maxApproachSpeed) maxApproachSpeed = appSpd
                    sample.speedMps?.let { riderSpd ->
                        val absSpd = riderSpd + appSpd
                        if (absSpd > maxAbsoluteSpeed) maxAbsoluteSpeed = absSpd
                    }
                }
                if (sample.radarThreatCount != null && sample.radarThreatCount > 1) {
                    highThreatCount++
                }
            }
            if (currentOvertakeMinPassDist != null && currentOvertakeMinPassDist!! < closePassThresholdM) {
                closePasses++
            }
        } catch (e: Exception) {
            Log.w(TAG, "computeRadarTrafficSummaryFromSamples failed for $fileBaseName", e)
            return null
        }

        if (!hasRadar || maxVehicles <= 0) return null

        val distanceKm = totalDistanceM / 1000.0
        val vehiclesPerKm = if (distanceKm > 0.0) maxVehicles / distanceKm else 0.0
        val durationHours = activeTimeSec / 3600.0
        val vehiclesPerHour = if (durationHours > 0.0) maxVehicles / durationHours else 0.0

        return RadarTrafficSummary(
            totalVehicles = maxVehicles,
            vehiclesPerKm = vehiclesPerKm,
            vehiclesPerHour = vehiclesPerHour,
            maxApproachSpeedMps = maxApproachSpeed,
            maxVehicleSpeedMps = if (maxAbsoluteSpeed > 0.0) maxAbsoluteSpeed else maxApproachSpeed,
            highThreatPassCount = highThreatCount,
            closePassCount = closePasses,
            minPassingDistanceM = minPassingDist,
            heavyVehicleCount = maxLargeVehicles
        )
    }

    /**
     * Checks whether a workout contains recorded cycling radar telemetry (REQ-EXP-042 / ATT-5088).
     */
    fun hasRadarData(workoutId: Long, fileBaseName: String): Boolean {
        if (workoutId > 0) {
            val extremaCount = summariesManager.getExtremaValue(workoutId, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX)
            if (extremaCount != null && extremaCount > 0.0) return true
        }

        return try {
            val tableName = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
            samplesManager.database.query(tableName, null, null, null, null, null, null, "1").use { cursor ->
                cursor != null && cursor.getColumnIndex(SensorType.RADAR_VEHICLE_COUNT.name) >= 0
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Retrieves post-workout cycling radar traffic statistics for a workout by [fileBaseName] (REQ-RAD-007 / ATT-5122).
     */
    fun getRadarTrafficSummary(fileBaseName: String): RadarTrafficSummary? {
        val exportHeader = getWorkoutExportHeader(fileBaseName)
        val totalDistanceM = exportHeader?.totalDistance?.toDoubleOrNull() ?: 0.0
        val activeTimeSec = exportHeader?.totalTime?.toLongOrNull() ?: 0L
        val closePassThresholdM = try {
            TuningPreferencesDataStore.getInstance(context).getTuningConfig().radarClosePassThresholdM
        } catch (_: Throwable) {
            1.5f
        }
        return computeRadarTrafficSummaryFromSamples(fileBaseName, totalDistanceM, activeTimeSec, closePassThresholdM)
    }

    /**
     * Retrieves workout export header metadata as a domain DTO (REQ-DAT-042.3).
     */
    fun getWorkoutExportHeader(fileBaseName: String): WorkoutExportHeader? {
        try {
            summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                null,
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME}=?",
                arrayOf(fileBaseName),
                null, null, null
            ).use { cursor ->
                if (!cursor.moveToFirst()) return null

                fun col(name: String): Int = try {
                    cursor.getColumnIndexOrThrow(name)
                } catch (e: Exception) {
                    cursor.getColumnIndex(name)
                }

                fun myGet(name: String, defaultVal: String): String {
                    val idx = col(name)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val v = cursor.getString(idx)
                        if (!v.isNullOrEmpty()) return v
                    }
                    return defaultVal
                }

                val idIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID)
                val sportIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID)
                val trainerIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER)
                val calIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.CALORIES)
                val ascIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.ASCENDING)
                val descIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCENDING)
                val spdIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps)
                val rpeIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.RPE)
                val feelIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.FEEL)
                val commuteIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.COMMUTE)
                val raceIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.RACE)
                val epicIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.EPIC)
                val eqIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID)

                val wId = if (idIdx >= 0 && !cursor.isNull(idIdx)) cursor.getLong(idIdx) else DatabaseConstants.INVALID_ID
                val eqId = if (eqIdx >= 0 && !cursor.isNull(eqIdx)) cursor.getLong(eqIdx) else null
                val eqName = if (eqId != null && eqId > 0) {
                    try {
                        com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.getInstance(application).getEquipmentNameFromId(eqId)
                    } catch (_: Exception) { null }
                } else null

                val np = if (wId > 0) getExtremaValue(wId, SensorType.NORMALIZED_POWER, ExtremaType.END) ?: getExtremaValue(wId, SensorType.NORMALIZED_POWER, ExtremaType.AVG) else null
                val ifVal = if (wId > 0) getExtremaValue(wId, SensorType.INTENSITY_FACTOR, ExtremaType.END) ?: getExtremaValue(wId, SensorType.INTENSITY_FACTOR, ExtremaType.AVG) else null
                val tss = if (wId > 0) getExtremaValue(wId, SensorType.TSS, ExtremaType.END) ?: getExtremaValue(wId, SensorType.TSS, ExtremaType.AVG) ?: getExtremaValue(wId, SensorType.TSS, ExtremaType.MAX) else null
                val work = if (wId > 0) getExtremaValue(wId, SensorType.WORK_KJ, ExtremaType.END) ?: getExtremaValue(wId, SensorType.WORK_KJ, ExtremaType.AVG) ?: getExtremaValue(wId, SensorType.WORK_KJ, ExtremaType.MAX) else null

                return WorkoutExportHeader(
                    workoutId = wId,
                    fileBaseName = fileBaseName,
                    startTime = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START, ""),
                    totalTime = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, "0"),
                    data = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA, "--------"),
                    goal = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL, ""),
                    method = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD, ""),
                    totalDistance = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m, "0"),
                    description = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCRIPTION, ""),
                    workoutName = myGet(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, ""),
                    sportTypeId = if (sportIdx >= 0 && !cursor.isNull(sportIdx)) cursor.getLong(sportIdx) else DatabaseConstants.INVALID_ID,
                    indoorTrainerSession = trainerIdx >= 0 && !cursor.isNull(trainerIdx) && cursor.getInt(trainerIdx) > 0,
                    calories = if (calIdx >= 0 && !cursor.isNull(calIdx)) cursor.getInt(calIdx) else null,
                    totalAscent = if (ascIdx >= 0 && !cursor.isNull(ascIdx)) cursor.getInt(ascIdx) else null,
                    totalDescent = if (descIdx >= 0 && !cursor.isNull(descIdx)) cursor.getInt(descIdx) else null,
                    avgSpeedMps = if (spdIdx >= 0 && !cursor.isNull(spdIdx)) cursor.getDouble(spdIdx) else null,
                    rpe = if (rpeIdx >= 0 && !cursor.isNull(rpeIdx)) cursor.getInt(rpeIdx) else null,
                    feel = if (feelIdx >= 0 && !cursor.isNull(feelIdx)) cursor.getInt(feelIdx) else null,
                    commute = commuteIdx >= 0 && !cursor.isNull(commuteIdx) && cursor.getInt(commuteIdx) > 0,
                    race = raceIdx >= 0 && !cursor.isNull(raceIdx) && cursor.getInt(raceIdx) > 0,
                    epic = epicIdx >= 0 && !cursor.isNull(epicIdx) && cursor.getInt(epicIdx) > 0,
                    equipmentId = eqId,
                    equipmentName = eqName,
                    normalizedPower = np,
                    intensityFactor = ifVal,
                    tss = tss,
                    workKj = work
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "getWorkoutExportHeader failed for $fileBaseName", e)
            return null
        }
    }

    /**
     * Retrieves workout metadata for Strava update payload (REQ-DAT-042.3).
     */
    fun getWorkoutSummaryUpdateData(fileBaseName: String): WorkoutSummaryUpdateData? {
        try {
            summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                null,
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME}=?",
                arrayOf(fileBaseName),
                null, null, null
            ).use { cursor ->
                if (!cursor.moveToFirst()) return null

                fun col(name: String): Int = try {
                    cursor.getColumnIndexOrThrow(name)
                } catch (e: Exception) {
                    cursor.getColumnIndex(name)
                }

                val sportIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID)
                val sportId = if (sportIdx >= 0 && !cursor.isNull(sportIdx)) cursor.getLong(sportIdx) else DatabaseConstants.INVALID_ID
                val nameIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME)
                val descIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCRIPTION)
                val trainerIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER)
                val commuteIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.COMMUTE)
                val raceIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.RACE)
                val bSportIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT)
                val eqIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID)

                val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else ""
                val desc = if (descIdx >= 0 && !cursor.isNull(descIdx)) cursor.getString(descIdx) else ""
                val trainer = trainerIdx >= 0 && !cursor.isNull(trainerIdx) && cursor.getInt(trainerIdx) > 0
                val commute = commuteIdx >= 0 && !cursor.isNull(commuteIdx) && cursor.getInt(commuteIdx) > 0
                val race = raceIdx >= 0 && !cursor.isNull(raceIdx) && cursor.getInt(raceIdx) > 0
                val bSportString = if (bSportIdx >= 0 && !cursor.isNull(bSportIdx)) cursor.getString(bSportIdx) else ""
                val bSportType = try {
                    BSportType.valueOf(bSportString)
                } catch (e: Exception) {
                    SportTypesRepository.getInstance(application).getBSportType(sportId)
                }
                val eqId = if (eqIdx >= 0 && !cursor.isNull(eqIdx)) cursor.getLong(eqIdx) else null

                return WorkoutSummaryUpdateData(
                    sportId = sportId,
                    workoutName = name,
                    description = desc,
                    trainer = trainer,
                    commute = commute,
                    race = race,
                    bSportString = bSportString,
                    bSportType = bSportType,
                    equipmentId = eqId
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "getWorkoutSummaryUpdateData failed for $fileBaseName", e)
            return null
        }
    }

    /**
     * Retrieves duplicate check metadata for Strava duplicate evaluation (REQ-DAT-042.3).
     */
    fun getWorkoutDuplicateCheckMetadata(fileBaseName: String): WorkoutDuplicateMetadata {
        try {
            val projection = arrayOf(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START,
                WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT,
                WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID,
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s,
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s
            )
            summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                projection,
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME}=?",
                arrayOf(fileBaseName),
                null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    fun col(name: String): Int = try {
                        cursor.getColumnIndexOrThrow(name)
                    } catch (e: Exception) {
                        cursor.getColumnIndex(name)
                    }

                    val startIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
                    val timeStartStr = if (startIdx >= 0 && !cursor.isNull(startIdx)) cursor.getString(startIdx) else null
                    val startEpochSeconds = timeStartStr?.let {
                        try {
                            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                            fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                            fmt.parse(it)?.time?.div(1000L)
                        } catch (e: Exception) {
                            null
                        }
                    }

                    val bSportIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT)
                    val sportIdIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID)
                    val bSportStr = if (bSportIdx >= 0 && !cursor.isNull(bSportIdx)) cursor.getString(bSportIdx) else null
                    val sportId = if (sportIdIdx >= 0 && !cursor.isNull(sportIdIdx)) cursor.getLong(sportIdIdx) else -1L

                    val bSportType = try {
                        if (bSportStr != null) BSportType.valueOf(bSportStr) else null
                    } catch (e: Exception) {
                        null
                    } ?: SportTypesRepository.getInstance(application).getBSportType(sportId)

                    val activeIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s)
                    val totalIdx = col(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s)
                    val activeTime = if (activeIdx >= 0 && !cursor.isNull(activeIdx)) cursor.getLong(activeIdx) else null
                    val totalTime = if (totalIdx >= 0 && !cursor.isNull(totalIdx)) cursor.getLong(totalIdx) else null
                    val duration = totalTime?.takeIf { it > 0 } ?: activeTime

                    return WorkoutDuplicateMetadata(
                        timeStartStr = timeStartStr,
                        startEpochSeconds = startEpochSeconds,
                        bSportType = bSportType,
                        durationSeconds = duration
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "getWorkoutDuplicateCheckMetadata failed for $fileBaseName", e)
        }
        return WorkoutDuplicateMetadata(null, null, null, null)
    }

    /**
     * Executes cascade deletion of a workout across all persistence tables (`REQ-DAT-042.5`, `REQ-DAT-049.1`).
     */
    fun deleteWorkoutCascade(workoutId: Long): Boolean {
        // Only mark the flag when invoked inside deleteWorkout(id); direct callers leave zero ThreadLocal residue.
        pendingDeleteCascadeFlag.get()?.set(true)
        return deletionCoordinator.deleteWorkoutCascade(workoutId)
    }

    /**
     * Synchronously bulk-deletes old workouts with progress tracking (`REQ-DAT-042.5`, `REQ-DAT-049.2`).
     */
    fun deleteOldWorkoutsCascade(
        daysToKeep: Int,
        progressCallback: WorkoutDeletionHelper.DeletionProgressCallback? = null
    ): Boolean = deletionCoordinator.deleteOldWorkoutsCascade(daysToKeep, progressCallback)

    /**
     * Checks if a workout exists by file base name or start time (REQ-DAT-042.4).
     */
    fun isWorkoutExisting(
        fileBaseName: String,
        timeStart: String? = null,
        bSportType: BSportType? = null
    ): Boolean {
        if (timeStart.isNullOrBlank()) {
            return summariesManager.database.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID),
                "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
                arrayOf(fileBaseName),
                null, null, null
            ).use { it.count > 0 }
        }

        val selection = if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE OR " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} = ? OR " +
                    "(${WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT} = ? AND ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} IS NOT NULL AND ABS(strftime('%s', ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START}) - strftime('%s', ?)) <= 180)"
        } else {
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE OR " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} = ? OR " +
                    "(${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} IS NOT NULL AND ABS(strftime('%s', ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START}) - strftime('%s', ?)) <= 180)"
        }

        val selectionArgs = if (bSportType != null && bSportType != BSportType.UNKNOWN) {
            arrayOf(fileBaseName, timeStart, bSportType.name, timeStart)
        } else {
            arrayOf(fileBaseName, timeStart, timeStart)
        }

        return summariesManager.database.query(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID),
            selection,
            selectionArgs,
            null, null, null
        ).use { it.count > 0 }
    }

    fun getWorkoutIdByBaseFileName(fileBaseName: String): Long {
        return summariesManager.database.query(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID),
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
            arrayOf(fileBaseName),
            null, null, null
        ).use { if (it.moveToFirst()) it.getLong(0) else -1L }
    }

    fun insertWorkoutSummary(values: ContentValues): Long {
        return summariesManager.database.insert(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null, values)
    }

    fun insertImportedWorkout(
        fileBaseName: String,
        workoutName: String,
        timeStart: String,
        sportId: Long,
        bSportType: BSportType,
        equipmentId: Long,
        workoutNotes: String?,
        goal: String?,
        isCommute: Boolean,
        source: String,
        uploadToStrava: Boolean,
        rpe: Int? = null,
        feel: Int? = null,
        method: String? = null,
        isTrainer: Boolean = false,
        isRace: Boolean = false,
        isEpic: Boolean = false
    ): Long {
        val summaryValues = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, workoutName)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportId)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID, if (equipmentId > 0) equipmentId else -1L)
            if (!workoutNotes.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCRIPTION, workoutNotes.trim())
            }
            if (!goal.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL, goal.trim())
            }
            if (!method.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD, method.trim())
            }
            if (isCommute) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.COMMUTE, 1)
            }
            if (isTrainer) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER, 1)
            }
            if (isRace) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.RACE, 1)
            }
            if (isEpic) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.EPIC, 1)
            }
            if (rpe != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.RPE, rpe)
            }
            if (feel != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FEEL, feel)
            }
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 1)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SOURCE, source)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.UPLOAD_TO_STRAVA, if (uploadToStrava) 1 else 0)
        }
        return summariesManager.database.insert(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE, null, summaryValues)
    }

    fun updateImportedWorkoutStats(
        workoutId: Long,
        totalDistance: Double,
        activeTime: Int,
        totalTime: Int,
        avgSpeed: Double,
        calories: Int?,
        workoutNotes: String?,
        workoutName: String?,
        bSportType: BSportType,
        lapCount: Int,
        gcData: String,
        ascending: Int?,
        descending: Int?,
        polyline: String,
        altitudeStream: String?,
        distanceStream: String?,
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?
    ): Int {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m, totalDistance)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, activeTime)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, totalTime)
            if (activeTime > 0) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeed)
            }
            if (calories != null && calories > 0) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.CALORIES, calories)
            }
            if (!workoutNotes.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCRIPTION, workoutNotes.trim())
            }
            if (!workoutName.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, workoutName.trim())
            }
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.LAPS, lapCount)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA, gcData)
            if (ascending != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.ASCENDING, ascending)
            }
            if (descending != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCENDING, descending)
            }
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE, polyline)
            if (!altitudeStream.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.ALTITUDE_STREAM, altitudeStream)
            }
            if (!distanceStream.isNullOrBlank()) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_STREAM, distanceStream)
            }
            if (minLat != null && minLng != null && maxLat != null && maxLng != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MIN_LAT, minLat)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MIN_LNG, minLng)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MAX_LAT, maxLat)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MAX_LNG, maxLng)
            }
            put("extremumValuesCalculated", 1)
        }
        return updateWorkoutSummary(workoutId, values)
    }

    override fun updateWorkoutSummary(workoutId: Long, values: ContentValues): Int {
        return summariesManager.database.update(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            values,
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString())
        )
    }

    fun updateWorkoutSummary(fileBaseName: String, values: ContentValues): Int {
        return summariesManager.database.update(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            values,
            "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME}=?",
            arrayOf(fileBaseName)
        )
    }

    /**
     * Enriches local workout summary with Strava cloud metadata (REQ-EXP-008/009 / REQ-DAT-042.3).
     */
    fun enrichWorkoutFromStrava(
        fileBaseName: String,
        workoutName: String? = null,
        equipmentId: Long? = null,
        sportId: Long? = null
    ) {
        val values = ContentValues()
        if (workoutName != null) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, workoutName)
        }
        if (equipmentId != null && equipmentId > 0) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID, equipmentId)
        }
        if (sportId != null && sportId > 0) {
            values.put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportId)
        }
        if (values.size() > 0) {
            updateWorkoutSummary(fileBaseName, values)
        }
    }

    fun insertWorkoutSamplesBatch(
        baseFileName: String,
        sensorTypes: List<SensorType>,
        bufferedSamples: List<ContentValues>
    ) {
        samplesManager.createNewTable(baseFileName, sensorTypes)
        val targetDb = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        targetDb.beginTransaction()
        try {
            bufferedSamples.forEach { sampleValues ->
                val rowId = targetDb.insert(tableName, null, sampleValues)
                require(rowId >= 0) { "Failed to insert sample into $tableName" }
            }
            targetDb.setTransactionSuccessful()
        } finally {
            targetDb.endTransaction()
        }
    }

    fun saveLap(
        workoutId: Long,
        lapNr: Long,
        startTime: String?,
        duration: Int,
        distance: Double,
        avgSpeed: Double,
        name: String? = null,
        description: String? = null
    ) {
        if (name != null || description != null) {
            lapsDatabaseManager.saveLap(workoutId, lapNr, startTime, duration, distance, avgSpeed, name, description)
        } else {
            lapsDatabaseManager.saveLap(workoutId, lapNr, startTime, duration, distance, avgSpeed)
        }
        LiveWorkoutCardStateStore.Default.onLapSaved(
            workoutId,
            LiveLapSnapshot(
                workoutId = workoutId,
                lapNr = lapNr,
                timeStart = startTime,
                timeTotalS = duration,
                distanceTotalM = distance,
                speedAverageMps = avgSpeed,
                name = name,
                description = description
            )
        )
    }

    fun saveLapWithRunningDynamics(workoutId: Long, lap: LapData) {
        lapsDatabaseManager.saveLap(
            workoutId, lap.lapNr, lap.timeStart, lap.timeTotalS, lap.distanceTotalM,
            lap.speedAverageMps, lap.name, lap.description, lap.toRunningDynamicsOrNull()
        )
    }

    fun calculateAndSaveExtrema(
        workoutId: Long,
        baseFileName: String,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null
    ) {
        val sensorsToCalculate = mutableListOf(
            SensorType.HR, SensorType.CADENCE, SensorType.POWER, SensorType.SPEED_mps,
            SensorType.ALTITUDE, SensorType.TEMPERATURE,
            SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME,
            SensorType.GROUND_CONTACT_BALANCE, SensorType.STEP_LENGTH, SensorType.VERTICAL_RATIO
        )
        if (hasRadarData(workoutId, baseFileName)) {
            sensorsToCalculate.addAll(
                listOf(
                    SensorType.RADAR_THREAT_COUNT,
                    SensorType.RADAR_VEHICLE_COUNT,
                    SensorType.RADAR_APPROACH_SPEED_mps,
                    SensorType.RADAR_PASSING_DISTANCE_m,
                    SensorType.RADAR_LARGE_VEHICLE_COUNT
                )
            )
        }
        val extremaTypes = listOf(ExtremaType.MIN, ExtremaType.MAX, ExtremaType.AVG)

        sensorsToCalculate.forEach { sensor ->
            extremaTypes.forEach { type ->
                val value = samplesManager.calcExtremaValue(summariesManager, baseFileName, type, sensor)
                if (value != null && !value.isNaN()) {
                    val pos = if (sensor == SensorType.ALTITUDE) {
                        when (type) {
                            ExtremaType.MIN -> minAltPos
                            ExtremaType.MAX -> maxAltPos
                            else -> null
                        }
                    } else null
                    summariesManager.updateExtremaValue(workoutId, sensor, type, value, pos)
                }
            }
        }
    }

    fun updateSpatialExtrema(
        workoutId: Long,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        maxDisp: Double
    ) {
        summariesManager.updateExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.START, start.latitude, start)
        summariesManager.updateExtremaValue(workoutId, SensorType.LONGITUDE, ExtremaType.START, start.longitude, start)
        summariesManager.updateExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.END, end.latitude, end)
        summariesManager.updateExtremaValue(workoutId, SensorType.LONGITUDE, ExtremaType.END, end.longitude, end)
        summariesManager.updateExtremaValue(workoutId, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex)
    }

    fun getPowerSpeedHrSamples(baseFileName: String): PowerSpeedHrSamples {
        val powerSamples = mutableListOf<Double?>()
        val speedSamples = mutableListOf<Double?>()
        val hrSamples = mutableListOf<Double?>()
        val timestampsSec = mutableListOf<Long?>()
        val positions = mutableListOf<LatLng?>()
        if (!samplesManager.existsTable(baseFileName)) {
            return PowerSpeedHrSamples(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        try {
            samplesManager.database.query(
                tableName,
                null,
                null,
                null,
                null,
                null,
                "${WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.C_ID} ASC"
            ).use { cursor ->
                if (cursor != null) {
                    val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
                    val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
                    val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
                    val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
                    val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
                    val lngIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
                    var anchorEpochSec: Long? = null
                    while (cursor.moveToNext()) {
                        val timeStr = if (timeIdx != -1 && !cursor.isNull(timeIdx)) cursor.getString(timeIdx) else null
                        val (relSec, nextAnchor) = parseTimestampOffset(timeStr, anchorEpochSec)
                        anchorEpochSec = nextAnchor
                        val p = if (powerIdx != -1 && !cursor.isNull(powerIdx)) cursor.getDouble(powerIdx) else null
                        val s = if (speedIdx != -1 && !cursor.isNull(speedIdx)) cursor.getDouble(speedIdx) else null
                        val hr = if (hrIdx != -1 && !cursor.isNull(hrIdx)) cursor.getDouble(hrIdx) else null
                        timestampsSec.add(relSec)
                        powerSamples.add(p)
                        speedSamples.add(s)
                        hrSamples.add(hr)
                        positions.add(MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, latIdx, lngIdx))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "getPowerSpeedHrSamples failed for $baseFileName", e)
        }
        return PowerSpeedHrSamples(powerSamples, speedSamples, hrSamples, timestampsSec, positions)
    }

    fun executeCompensatoryImportCleanup(baseFileName: String, workoutId: Long) {
        try {
            samplesManager.deleteWorkout(baseFileName)
        } catch (t: Throwable) {
            Log.e(TAG, "Compensatory cleanup failed to delete samples table for $baseFileName", t)
        }
        try {
            if (workoutId > 0) {
                summariesManager.deleteWorkout(workoutId)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Compensatory cleanup failed to delete summary row for $workoutId", t)
        }
    }

    override fun getWorkoutClusterId(workoutId: Long): Long {
        return summariesManager.getLong(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID) ?: -1L
    }

    fun setWorkoutClusterId(workoutId: Long, clusterId: Long) {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID, clusterId)
        }
        updateWorkoutSummary(workoutId, values)
    }

    override fun getWorkoutSportId(workoutId: Long): Long {
        return summariesManager.getLong(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID) ?: -1L
    }

    fun getWorkoutStartTime(workoutId: Long): String? {
        return summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
    }

    @JvmOverloads
    fun updateWorkoutSport(workoutId: Long, sportId: Long, bSportType: BSportType, isTrainer: Boolean? = null) {
        val updateVals = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID, sportId)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT, bSportType.name)
            if (isTrainer != null) {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER, if (isTrainer) 1 else 0)
            }
        }
        updateWorkoutSummary(workoutId, updateVals)
    }

    /**
     * Recalculates swim workout metrics, patches sample streams, and updates laps
     * following user adjustment in Aftermath (REQ-SET-111.3, ATT-8001).
     */
    suspend fun recalculateSwimWorkout(
        workoutId: Long,
        poolLengthMeters: Double,
        lengthCount: Int
    ): Boolean = withContext(Dispatchers.IO) {
        val baseFileName = summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME)
            ?: return@withContext false
        val activeTimeSec = summariesManager.getLong(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s) ?: 0L
        val startTimeStr = summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
        val sportId = summariesManager.getLong(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.SPORT_ID) ?: 0L
        val bSportName = summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT) ?: BSportType.UNKNOWN.name

        val startTimeMs = if (!startTimeStr.isNullOrEmpty()) {
            try {
                java.time.LocalDateTime.parse(startTimeStr.replace(" ", "T"))
                    .atZone(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            } catch (e: Exception) {
                System.currentTimeMillis() - (activeTimeSec * 1000L)
            }
        } else {
            System.currentTimeMillis() - (activeTimeSec * 1000L)
        }

        val totalDurationMs = Math.max(1000L, activeTimeSec * 1000L)
        val safeLengthCount = Math.max(1, lengthCount)
        val totalDistanceM = safeLengthCount * poolLengthMeters
        val avgSpeedMps = if (totalDurationMs > 0) totalDistanceM / (totalDurationMs / 1000.0) else 0.0

        // 1. Patch samples with uniform swim kinematics
        samplesManager.patchSwimKinematicsUniform(
            baseFileName,
            startTimeMs,
            totalDurationMs,
            safeLengthCount,
            poolLengthMeters
        )

        // 2. Re-create discrete laps in Laps.db
        lapsDatabaseManager.deleteWorkout(workoutId)
        val intervalDurMs = Math.max(500L, totalDurationMs / safeLengthCount)
        var prevLapMs = startTimeMs
        for (i in 0 until safeLengthCount) {
            val lapNr = (i + 1).toLong()
            val lapEndMs = if (i == safeLengthCount - 1) (startTimeMs + totalDurationMs) else (startTimeMs + (i + 1) * intervalDurMs)
            val lapDurSec = Math.max(1, ((lapEndMs - prevLapMs) / 1000L).toInt())
            val lapSpeedMps = if (lapDurSec > 0) poolLengthMeters / lapDurSec else 0.0
            lapsDatabaseManager.saveLap(workoutId, lapNr, lapDurSec, poolLengthMeters, lapSpeedMps)
            prevLapMs = lapEndMs
        }

        // 3. Update summaries in WorkoutSummaries.db
        summariesManager.updateSwimMetrics(
            workoutId,
            sportId,
            bSportName,
            totalDistanceM,
            safeLengthCount,
            avgSpeedMps
        )

        // 4. Invalidate export cache
        try {
            exportManager.invalidateWorkoutExport(baseFileName)
        } catch (e: Exception) {
            Log.w(TAG, "Non-fatal export cache invalidation exception after swim recalculate: ${e.message}")
        }

        // 5. Reload workout in memory
        reloadWorkoutData(workoutId)
        true
    }

    fun updateWorkoutName(workoutId: Long, name: String) {
        val updateVals = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, name)
        }
        updateWorkoutSummary(workoutId, updateVals)
        setWorkoutName(workoutId, name)
    }

    override fun getWorkoutBounds(workoutId: Long): Map<String, Double> =
        clusterDataPort.getWorkoutBounds(workoutId)

    fun forEachWorkoutAsc(block: (ClusterWorkoutCandidateDto) -> Unit) {
        summariesManager.getCursorForAllWorkoutsAsc()?.use { cursor ->
            while (cursor.moveToNext()) {
                val candidate = ClusterWorkoutCandidateDto.fromCursor(cursor)
                block(candidate)
            }
        }
    }

    override fun forEachWorkoutAscWithProgress(block: (candidate: ClusterWorkoutCandidateDto, count: Int, total: Int) -> Unit) =
        clusterDataPort.forEachWorkoutAscWithProgress(block)

    override fun getWorkoutName(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME)

    fun getWorkoutMethod(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD)

    override fun getWorkoutFileBaseName(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME)

    override fun getWorkoutCountForCluster(clusterId: Long): Int =
        summariesManager.getWorkoutCountForCluster(clusterId)

    override fun getWorkoutCountsForAllClusters(): Map<Long, Int> =
        summariesManager.workoutCountsForAllClusters

    override fun getWorkoutPolyline(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE)

    override fun getWorkoutSportString(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT)

    override fun getWorkoutAvgSpeed(workoutId: Long): Double? =
        summariesManager.getDouble(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps)

    override fun getWorkoutDistance(workoutId: Long): Double? =
        summariesManager.getDouble(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m)

    override fun applyInferredIdentity(workoutId: Long, identity: EquipmentAndSportTypeDiscoveryManager.InferredIdentity) =
        summariesManager.applyInferredIdentity(workoutId, identity)

    override fun getMostFrequentSportIdForCluster(clusterId: Long): Long =
        summariesManager.getMostFrequentSportIdForCluster(clusterId)

    override fun forEachWorkoutBoundsForCluster(clusterId: Long, block: (com.atrainingtracker.trainingtracker.database.WorkoutBoundsDto) -> Unit) =
        clusterDataPort.forEachWorkoutBoundsForCluster(clusterId, block)

    override fun forEachWorkoutPolylineCandidate(block: (com.atrainingtracker.trainingtracker.database.WorkoutPolylineCandidateDto) -> Unit) =
        clusterDataPort.forEachWorkoutPolylineCandidate(block)

    override fun forEachWorkoutDistanceCandidateForCluster(clusterId: Long, block: (com.atrainingtracker.trainingtracker.database.WorkoutDistanceCandidateDto) -> Unit) =
        clusterDataPort.forEachWorkoutDistanceCandidateForCluster(clusterId, block)

    override fun forEachRemainingWorkoutForClusterDesc(clusterId: Long, block: (ClusterWorkoutCandidateDto) -> Unit) =
        clusterDataPort.forEachRemainingWorkoutForClusterDesc(clusterId, block)

    override fun <T> runInTransaction(block: () -> T): T =
        clusterDataPort.runInTransaction(block)

    private val batchMetadataLoader by lazy {
        com.atrainingtracker.trainingtracker.repositories.BatchMetadataLoader(
            context = application,
            summariesManagerProvider = { summariesManager },
            sportTypeDbProvider = { sportTypeDatabaseManager },
            equipmentDbProvider = { equipmentDbHelper },
            stravaUploadDbProvider = { stravaUploadDbHelper }
        )
    }

    private val mapper by lazy {
        WorkoutDataMapper(
            context = application,
            workoutSummariesDatabaseManager = summariesManager,
            sportTypeDatabaseManager = sportTypeDatabaseManager,
            equipmentDbHelper = equipmentDbHelper,
            stravaUploadDbHelper = stravaUploadDbHelper,
            batchMetadataLoader = batchMetadataLoader
        )
    }

    // --- StateFlow for Data and LiveData for Progress ---

    /**
     * A reactive StateFlow containing the complete list of workouts currently in memory.
     * This list is populated progressively by [loadAllWorkouts].
     */
    private val _allWorkouts = MutableStateFlow<List<WorkoutData>>(emptyList())
    val allWorkouts: StateFlow<List<WorkoutData>> = _allWorkouts.asStateFlow()

    /**
     * Bounded post-commit domain event stream emitted on workout deletions and finished-workout
     * mutations (`REQ-DAT-049.3`, `REQ-PRO-130.1`). Strictly never emitted on 1-Hz unfinished ticks.
     */
    private val _workoutMutationEvents = MutableSharedFlow<WorkoutMutationEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val workoutMutationEvents: SharedFlow<WorkoutMutationEvent> = _workoutMutationEvents.asSharedFlow()
    private val activeReloadWorkoutIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private val dirtyReloadWorkoutIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private val pendingNotifyInitialLoadedIds = mutableSetOf<Long>()
    internal val ineligibleCardioPowerWorkoutIds: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val recentHrvThresholdsCache = LruCache<Long, HrvSessionThreshold>(HRV_THRESHOLD_CACHE_SIZE)
    @VisibleForTesting internal fun getHrvThresholdsCacheSize(): Int = recentHrvThresholdsCache.size()

    /**
     * Provides a reactive stream for a specific workout ID.
     *
     * Implementation: Transforms the global [allWorkouts] flow to isolate the target session.
     * Use this in detail screens to receive updates when a specific workout is edited or enriched.
     *
     * @param id The unique identifier of the workout session.
     * @return A Flow that emits the workout data or null if not found.
     */
    fun getWorkoutById(id: Long): kotlinx.coroutines.flow.Flow<WorkoutData?> {
        return allWorkouts.map { list ->
            list.find { it.id == id }
        }
    }

    /**
     * Resolves [WorkoutData] directly by [workoutId] without reactive Flow observation (REQ-MIG-052.4).
     * Inspects the in-memory cache first, falling back to database query and cursor mapping.
     */
    fun getWorkoutDataDirect(workoutId: Long): WorkoutData? {
        val cached = _allWorkouts.value.find { it.id == workoutId }
        if (cached != null) return cached
        return summariesManager.getWorkoutCursor(workoutId)?.use { cursor ->
            if (cursor.moveToFirst()) {
                mapper.fromCursor(cursor)
            } else {
                null
            }
        }
    }

    /**
     * Emits a one-time event when a workout has been successfully loaded into memory.
     */
    private val _initialWorkoutLoaded = SingleLiveEvent<WorkoutData>()
    val initialWorkoutLoaded: LiveData<WorkoutData> = _initialWorkoutLoaded

    /**
     * Exposes granular progress updates during bulk deletion operations.
     */
    private val _deletionProgress = MutableLiveData<DeletionProgress>(DeletionProgress.Idle)
    val deletionProgress: LiveData<DeletionProgress> = _deletionProgress

    @VisibleForTesting
    var notificationManagerProvider: ((Context) -> WorkoutDeletionNotificationManager)? = null

    val saveFinishedEvent = SingleLiveEvent<Pair<Long, Boolean>>()
    val deleteFinishedEvent = SingleLiveEvent<Pair<Long, Boolean>>()

    /**
     * Checks if there is an unfinished workout recorded in SQLite (REQ-UI-507.5).
     */
    fun hasUnfinishedWorkout(): Boolean = summariesManager.hasUnfinishedWorkout()

    /**
     * Discards or finishes any unfinished workout in SQLite (REQ-UI-507.5).
     */
    fun discardOrFinishUnfinishedWorkout() {
        runCatching { WorkoutPauseRepository.getInstance(application).closeOpenPausesForUnfinishedWorkouts() }
        summariesManager.discardOrFinishUnfinishedWorkout()
    }

    /**
     * Gets aggregate lifetime equipment statistics (REQ-UI-507.5, REQ-UI-511.1).
     */
    fun getEquipmentStats(equipmentId: Long): WorkoutStatsSummary {
        val s = summariesManager.getEquipmentStats(equipmentId)
        return WorkoutStatsSummary(
            totalDistanceM = s.totalDistanceM,
            totalActiveTimeS = s.totalActiveTimeS,
            totalAscentM = s.totalAscentM,
            firstUsage = s.firstUsage,
            lastUsage = s.lastUsage,
            count = s.count
        )
    }

    /**
     * Gets aggregate equipment statistics for a specific time period (REQ-UI-507.5, REQ-UI-511.1).
     */
    fun getEquipmentStatsForPeriod(equipmentId: Long, startS: Long, endS: Long): WorkoutStatsSummary {
        val s = summariesManager.getEquipmentStatsForPeriod(equipmentId, startS, endS)
        return WorkoutStatsSummary(
            totalDistanceM = s.totalDistanceM,
            totalActiveTimeS = s.totalActiveTimeS,
            totalAscentM = s.totalAscentM,
            firstUsage = s.firstUsage,
            lastUsage = s.lastUsage,
            count = s.count
        )
    }

    /**
     * Gets aggregate lifetime sport type statistics (REQ-ARC-009.1).
     */
    fun getSportTypeStats(sportTypeId: Long): WorkoutStatsSummary {
        val s = summariesManager.getSportTypeStats(sportTypeId)
        return WorkoutStatsSummary(
            totalDistanceM = s.totalDistanceM,
            totalActiveTimeS = s.totalActiveTimeS,
            totalAscentM = s.totalAscentM,
            firstUsage = s.firstUsage,
            lastUsage = s.lastUsage,
            count = s.count
        )
    }

    /**
     * Gets aggregate sport type statistics for a specific time period (REQ-ARC-009.1).
     */
    fun getSportTypeStatsForPeriod(sportTypeId: Long, startS: Long, endS: Long): WorkoutStatsSummary {
        val s = summariesManager.getSportTypeStatsForPeriod(sportTypeId, startS, endS)
        return WorkoutStatsSummary(
            totalDistanceM = s.totalDistanceM,
            totalActiveTimeS = s.totalActiveTimeS,
            totalAscentM = s.totalAscentM,
            firstUsage = s.firstUsage,
            lastUsage = s.lastUsage,
            count = s.count
        )
    }

    /**
     * Listens for workout state changes (Updates, Completion) broadcast by `TrackerService`.
     */
    private val workoutUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val workoutId = intent.getLongExtra(TrackerBroadcastContracts.WORKOUT_ID, -1L)

            when (intent.action) {
                TrackerBroadcastContracts.WORKOUT_UPDATED_INTENT,
                TrackerBroadcastContracts.TRACKING_FINISHED_INTENT -> {
                    if (workoutId != -1L) {
                        if (DEBUG) Log.d(TAG, "Workout update broadcast received for workoutId=$workoutId. Reloading.")
                        launch { reloadWorkoutData(workoutId) }
                    }
                }
            }
        }
    }

    /**
     * Listens for changes in file export and cloud upload status.
     */
    private val exportStatusUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val fileName = intent.getStringExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME)
            if (fileName != null) {
                if (DEBUG) Log.d(TAG, "Export status changed for $fileName. Reloading statuses in memory.")
                reloadExportStatusesFor(fileName)
            }
        }
    }

    /**
     * Refreshes the export and upload status markers for a specific workout in memory.
     *
     * Implementation: Performs a fresh query of export logs in the IO context and
     * atomically updates the relevant session in the [allWorkouts] list.
     *
     * @param fileName The unique file base name associated with the session.
     */
    private fun reloadExportStatusesFor(fileName: String) {
        launch(Dispatchers.IO) {
            val exportStatuses: MutableList<ExportStatusGroupData> = mutableListOf()
            for (type in orderedExportTypes) {
                val groupData = exportStatusDataProvider.createGroupData(fileName, type)
                if (groupData.hasContent) {
                    exportStatuses.add(groupData)
                }
            }

            val stravaActivityData = stravaUploadDbHelper.getStravaActivityData(fileName)

            val current = allWorkouts.value.find { it.fileBaseName == fileName } ?: return@launch
            val freshWorkout = summariesManager.getWorkoutCursor(current.id)?.use { cursor ->
                if (cursor.moveToFirst()) mapper.fromCursor(cursor) else null
            }
            Log.i(TAG, "update from reloadExportStatusesFor")
            if (freshWorkout != null) {
                updateWorkoutInList(current.id, freshWorkout.copy(
                    exportStatuses = exportStatuses,
                    stravaActivityData = stravaActivityData
                ))
            } else {
                val freshName = summariesManager.getString(current.id, WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME)
                val updatedName = if (!freshName.isNullOrBlank()) freshName else current.workoutName
                updateWorkoutInList(current.id, current.copy(
                    workoutName = updatedName,
                    exportStatuses = exportStatuses,
                    stravaActivityData = stravaActivityData
                ))
            }
        }
    }

    /**
     * Retrieves the exhaustive list of GPS/Sensor points for a specific workout track.
     *
     * Implementation: Accesses the high-fidelity Samples database for the session.
     * It dynamically selects the coordinate columns based on the requested [TrackType].
     *
     * @param workoutId The unique identifier of the workout.
     * @param trackType The specific track provider to retrieve (BEST, GPS, FUSED, ATT_FUSED).
     * @return A list of [PathPoint] objects containing distance, location, and altitude.
     */
    /**
     * DTO containing consolidated telemetry tracks, zone distributions, and multi-sensor overlays
     * (ATT-4003 / REQ-DAT-033 / ATT-5487 / REQ-PER-042).
     */
    data class WorkoutDetailTelemetry @JvmOverloads constructor(
        val tracks: Map<TrackType, List<PathPoint>>,
        val hrZoneDistribution: ZoneDistributionData?,
        val powerZoneDistribution: ZoneDistributionData?,
        val hrThresholds: HeartRateZoneThresholds? = null,
        val powerThresholds: PowerZoneThresholds? = null,
        val gradeZoneDistribution: ZoneDistributionData? = null,
        val multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
        val activityCarriageTimeline: ActivityCarriageTimeline? = null
    )

    private fun getExistingColumns(db: android.database.sqlite.SQLiteDatabase, tableName: String): Set<String> {
        return SqliteSchemaUtils.getTableColumnNames(db, tableName)
    }

    suspend fun getWorkoutTrackPoints(
        workoutId: Long,
        trackType: TrackType
    ): List<PathPoint> = withContext(Dispatchers.IO) {

        val points = mutableListOf<PathPoint>()

        // 1. Get the base file name (same as TrackOnMapHelper)
        val baseFileName = summariesManager.getBaseFileName(workoutId)
            ?: return@withContext emptyList()

        // 2. Access the Samples database
        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        if (!samplesManager.existsTable(baseFileName)) {
            return@withContext emptyList()
        }

        val existingColumns = getExistingColumns(db, tableName)
        val (latName, lonName) = WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(existingColumns, trackType)
            ?: return@withContext emptyList()

        val candidateCols = listOf(
            latName, lonName,
            SensorType.ALTITUDE.name,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME,
            SensorType.HR.name,
            SensorType.POWER.name,
            SensorType.CADENCE.name,
            SensorType.SPEED_mps.name,
            SensorType.SLOPE.name,
            SensorType.W_PRIME_BAL.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_RMSSD.name,
            SensorType.HRV_ARTIFACT_RATE.name
        )
        val projection = candidateCols.filter { it in existingColumns }
            .map { quoteSqlIdentifier(it) }
            .toTypedArray()

        db.query(tableName, projection, null, null, null, null, null).use { cursor ->

            val latIdx = cursor.getColumnIndex(latName)
            val lonIdx = cursor.getColumnIndex(lonName)
            val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
            val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
            val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
            val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
            val cadenceIdx = cursor.getColumnIndex(SensorType.CADENCE.name)
            val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
            val slopeIdx = cursor.getColumnIndex(SensorType.SLOPE.name)
            val wPrimeIdx = cursor.getColumnIndex(SensorType.W_PRIME_BAL.name)
            val hrvDfaIdx = cursor.getColumnIndex(SensorType.HRV_DFA_A1.name)
            val hrvRmssdIdx = cursor.getColumnIndex(SensorType.HRV_RMSSD.name)
            val hrvArtifactIdx = cursor.getColumnIndex(SensorType.HRV_ARTIFACT_RATE.name)

            var initialEpochSec: Long? = null
            var sampleIndex = 0L

            // 3. Replicate the Roughness stepSize logic and extract full-fidelity telemetry
            while (cursor.moveToNext()) {
                val timeSec = when {
                    timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                    timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                    timeIdx != -1 && !cursor.isNull(timeIdx) -> {
                        val (offset, anchor) = parseTimestampOffset(cursor.getString(timeIdx), initialEpochSec)
                        initialEpochSec = anchor
                        offset ?: sampleIndex
                    }
                    else -> sampleIndex
                }

                if (latIdx != -1 && lonIdx != -1 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                    val dist = if (distIdx != -1 && !cursor.isNull(distIdx)) cursor.getDouble(distIdx) else 0.0
                    val alt = if (altIdx != -1 && !cursor.isNull(altIdx)) cursor.getDouble(altIdx) else null
                    val hr = if (hrIdx != -1 && !cursor.isNull(hrIdx)) cursor.getInt(hrIdx) else null
                    val power = if (powerIdx != -1 && !cursor.isNull(powerIdx)) cursor.getInt(powerIdx) else null
                    val cadence = cursor.optIntOrNull(cadenceIdx)
                    val speed = cursor.optDoubleOrNull(speedIdx)
                    val slope = cursor.optDoubleOrNull(slopeIdx)
                    val wPrimeBal = cursor.optDoubleOrNull(wPrimeIdx)
                    val hrvDfaA1 = cursor.optDoubleOrNull(hrvDfaIdx)
                    val hrvRmssd = cursor.optDoubleOrNull(hrvRmssdIdx)
                    val hrvArtifactRate = cursor.optDoubleOrNull(hrvArtifactIdx)

                    points.add(
                        PathPoint(
                            distance = dist,
                            latLng = LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx)),
                            altitude = alt,
                            timeSec = timeSec,
                            hr = hr,
                            power = power,
                            speedMps = speed,
                            slope = slope,
                            wPrimeBalKj = wPrimeBal,
                            hrvDfaA1 = hrvDfaA1,
                            hrvRmssd = hrvRmssd,
                            hrvArtifactRate = hrvArtifactRate,
                            cadence = cadence
                        )
                    )
                }
                sampleIndex++
            }
        }
        enrichPointsWithWPrimeBal(points)
    }

    /**
     * Extracts continuous sensor telemetry points (HR, Power, Cadence, Speed) across the Time domain
     * for trackless workouts where GPS coordinate fixes are absent (REQ-UI-235 / ATT-2006 / REQ-PER-042).
     */
    suspend fun getWorkoutTelemetryPoints(
        workoutId: Long
    ): List<PathPoint> = loadTracklessWorkoutTelemetry(workoutId).first

    /**
     * Extracts continuous time-domain [PathPoint]s and multi-sensor overlay streams (`>= 2` named sources)
     * for trackless indoor workouts (REQ-UI-235, REQ-PER-042.1).
     */
    suspend fun loadTracklessWorkoutTelemetry(
        workoutId: Long
    ): Pair<List<PathPoint>, Map<TelemetryMetricType, List<TelemetrySourceSeries>>> = withContext(Dispatchers.IO) {
        val points = mutableListOf<PathPoint>()

        val baseFileName = summariesManager.getBaseFileName(workoutId)
            ?: return@withContext emptyList<PathPoint>() to emptyMap()

        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        if (!samplesManager.existsTable(baseFileName)) {
            return@withContext emptyList<PathPoint>() to emptyMap()
        }

        var overlayAccumulators: List<WorkoutMultiSourceSampleDiscovery.OverlaySeriesAccumulator> = emptyList()

        db.query(tableName, null, null, null, null, null, null).use { cursor ->
            val columnIndexMap = WorkoutMultiSourceSampleDiscovery.buildColumnIndexMap(cursor)
            val overlayColumnsByMetric = discoverMultiSourceOverlayColumns(columnIndexMap.keys)
            overlayAccumulators = WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(
                overlayColumnsByMetric,
                columnIndexMap
            )
            readTracklessTelemetryRows(cursor, overlayAccumulators, points)
        }

        val enrichedPoints = enrichPointsWithWPrimeBal(points)
        val finalPoints = if (enrichedPoints.size > 800) {
            val step = kotlin.math.ceil(enrichedPoints.size / 800.0).toInt()
            enrichedPoints.filterIndexed { index, _ ->
                index == 0 || index == enrichedPoints.lastIndex || index % step == 0
            }
        } else {
            enrichedPoints
        }
        return@withContext finalPoints to WorkoutMultiSourceSampleDiscovery.finalizeOverlaySeries(overlayAccumulators)
    }

    private fun android.database.Cursor.optIntOrNull(idx: Int): Int? =
        if (idx != -1 && !isNull(idx)) getInt(idx) else null

    private fun android.database.Cursor.optDoubleOrNull(idx: Int): Double? =
        if (idx != -1 && !isNull(idx)) getDouble(idx) else null

    private fun readTracklessTelemetryRows(
        cursor: android.database.Cursor,
        overlayAccumulators: List<WorkoutMultiSourceSampleDiscovery.OverlaySeriesAccumulator>,
        points: MutableList<PathPoint>
    ) {
        val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
        val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
        val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
        val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
        val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
        val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
        val cadenceIdx = cursor.getColumnIndex(SensorType.CADENCE.name)
        val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
        val slopeIdx = cursor.getColumnIndex(SensorType.SLOPE.name)
        val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
        val wPrimeIdx = cursor.getColumnIndex(SensorType.W_PRIME_BAL.name)
        val hrvDfaIdx = cursor.getColumnIndex(SensorType.HRV_DFA_A1.name)
        val hrvRmssdIdx = cursor.getColumnIndex(SensorType.HRV_RMSSD.name)
        val hrvArtifactIdx = cursor.getColumnIndex(SensorType.HRV_ARTIFACT_RATE.name)

        var initialEpochSec: Long? = null
        var sampleIndex = 0L

        while (cursor.moveToNext()) {
            val timeSec = when {
                timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                timeIdx != -1 && !cursor.isNull(timeIdx) -> {
                    val (offset, anchor) = parseTimestampOffset(cursor.getString(timeIdx), initialEpochSec)
                    initialEpochSec = anchor
                    offset ?: sampleIndex
                }
                else -> sampleIndex
            }
            val dist = cursor.optDoubleOrNull(distIdx) ?: 0.0
            val hr = cursor.optIntOrNull(hrIdx)
            val power = cursor.optIntOrNull(powerIdx)
            val cadence = cursor.optIntOrNull(cadenceIdx)
            val speed = cursor.optDoubleOrNull(speedIdx)
            val slope = cursor.optDoubleOrNull(slopeIdx)
            val alt = cursor.optDoubleOrNull(altIdx)
            val hrvDfaA1 = cursor.optDoubleOrNull(hrvDfaIdx)
            val hrvRmssd = cursor.optDoubleOrNull(hrvRmssdIdx)
            overlayAccumulators.forEach { it.record(cursor, dist, timeSec) }

            val hasSample = listOf(hr, power, cadence, speed, slope, alt, hrvDfaA1, hrvRmssd).any { it != null }
            if (hasSample) {
                points.add(
                    PathPoint(
                        distance = dist,
                        latLng = LatLng(0.0, 0.0),
                        altitude = alt,
                        timeSec = timeSec,
                        hr = hr,
                        power = power,
                        speedMps = speed,
                        slope = slope,
                        wPrimeBalKj = cursor.optDoubleOrNull(wPrimeIdx),
                        hrvDfaA1 = hrvDfaA1,
                        hrvRmssd = hrvRmssd,
                        hrvArtifactRate = cursor.optDoubleOrNull(hrvArtifactIdx),
                        cadence = cadence
                    )
                )
            }
            sampleIndex++
        }
    }

    /**
     * Enriches [points] with calculated Skiba $W'_{\text{bal}}$ (`kJ`) values when power telemetry
     * is present and `wPrimeBalKj` was not directly stored in the raw samples table (`REQ-UI-399.3`).
     */
    private fun enrichPointsWithWPrimeBal(points: List<PathPoint>): List<PathPoint> {
        if (points.isEmpty() || points.any { it.wPrimeBalKj != null }) return points
        if (points.none { (it.power ?: 0) > 0 }) return points
        val effectiveCp = SettingsDataStoreJavaHelper.getEffectiveCpWatts(application) ?: return points
        val effectiveWPrimeKj = SettingsDataStoreJavaHelper.getEffectiveWPrimeKj(application).toDouble()
        if (effectiveCp <= 0 || effectiveWPrimeKj <= 0.0) return points

        val summary = com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator.computeWPrimeBalanceSeries(
            powerSamplesWatts = points.map { it.power?.toDouble() },
            cpWatts = effectiveCp.toDouble(),
            wPrimeKj = effectiveWPrimeKj
        )
        if (summary.seriesKj.size != points.size) return points
        return points.mapIndexed { idx, pt ->
            pt.copy(wPrimeBalKj = summary.seriesKj[idx]?.toDouble())
        }
    }

    /**
     * Resolves the workout start timestamp in milliseconds from WorkoutSummaries (REQ-SET-082.3).
     */
    internal fun getWorkoutStartTimeMs(workoutId: Long): Long {
        val dateStr = summariesManager.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
        if (!dateStr.isNullOrBlank()) {
            try {
                val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                return format.parse(dateStr)?.time ?: 0L
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    /**
     * Calculates the 5-zone heart rate distribution for a workout from stored samples,
     * resolved against the zone thresholds active at workout time (REQ-SET-082.3).
     *
     * @param workoutId The database ID of the workout summary.
     * @param bSportType The sport type of the workout (used to determine bike vs run HR zones).
     * @return [ZoneDistributionData] or null if no heart rate telemetry is available.
     */
    suspend fun getHeartRateZoneDistribution(
        workoutId: Long,
        bSportType: BSportType?
    ): ZoneDistributionData? = withContext(Dispatchers.IO) {
        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: return@withContext null
        if (!samplesManager.existsTable(baseFileName)) return@withContext null

        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingColumns = getExistingColumns(db, tableName)
        if (SensorType.HR.name !in existingColumns) return@withContext null

        val zoneType = if (bSportType == BSportType.BIKE) SettingsDataStore.ZoneType.HR_BIKE else SettingsDataStore.ZoneType.HR_RUN

        val workoutStartTimeMs = getWorkoutStartTimeMs(workoutId)
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
        val z1 = bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) }
        val z2 = bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) }
        val z3 = bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 3) }
        val z4 = bounds.getOrElse(3) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 4) }
        val thresholds = HeartRateZoneThresholds(z1, z2, z3, z4)

        val candidateCols = listOf(
            SensorType.HR.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        )
        val projection = candidateCols.filter { it in existingColumns }
            .map { quoteSqlIdentifier(it) }
            .toTypedArray()
        val samples = mutableListOf<ZoneSample>()

        db.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
            if (hrIdx == -1) return@withContext null

            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)

            var initialEpochSec: Long? = null
            var sampleIndex = 0L

            while (cursor.moveToNext()) {
                val timeSec = when {
                    timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                    timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                    timeIdx != -1 && !cursor.isNull(timeIdx) -> {
                        val (offset, anchor) = parseTimestampOffset(cursor.getString(timeIdx), initialEpochSec)
                        initialEpochSec = anchor
                        offset ?: sampleIndex
                    }
                    else -> sampleIndex
                }

                if (!cursor.isNull(hrIdx)) {
                    val hr = cursor.getInt(hrIdx)
                    if (hr > 0) {
                        samples.add(ZoneSample(timeActiveSec = timeSec, value = hr))
                    }
                }
                sampleIndex++
            }
        }

        ZoneDistributionCalculator.calculateHeartRateDistribution(samples, thresholds)
    }

    /**
     * Extracts power samples from the workout's samples table and calculates
     * a 5-zone time distribution based on athlete cycling power thresholds.
     *
     * @param workoutId The session identifier.
     * @return [ZoneDistributionData] or null if no power telemetry is available.
     */
    suspend fun getPowerZoneDistribution(
        workoutId: Long
    ): ZoneDistributionData? = withContext(Dispatchers.IO) {
        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: return@withContext null
        if (!samplesManager.existsTable(baseFileName)) return@withContext null

        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val existingColumns = getExistingColumns(db, tableName)
        if (SensorType.POWER.name !in existingColumns) return@withContext null

        val zoneType = SettingsDataStore.ZoneType.PWR_BIKE

        val workoutStartTimeMs = getWorkoutStartTimeMs(workoutId)
        val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
        val z1 = bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) }
        val z2 = bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) }
        val z3 = bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 3) }
        val z4 = bounds.getOrElse(3) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 4) }
        val z5 = bounds.getOrElse(4) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 5) }
        val z6 = bounds.getOrElse(5) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 6) }
        val thresholds = PowerZoneThresholds(z1, z2, z3, z4, z5, z6)

        val candidateCols = listOf(
            SensorType.POWER.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        )
        val projection = candidateCols.filter { it in existingColumns }
            .map { quoteSqlIdentifier(it) }
            .toTypedArray()
        val samples = mutableListOf<ZoneSample>()

        db.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val pwrIdx = cursor.getColumnIndex(SensorType.POWER.name)
            if (pwrIdx == -1) return@withContext null

            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)

            var initialEpochSec: Long? = null
            var sampleIndex = 0L

            while (cursor.moveToNext()) {
                val timeSec = when {
                    timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                    timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                    timeIdx != -1 && !cursor.isNull(timeIdx) -> {
                        val (offset, anchor) = parseTimestampOffset(cursor.getString(timeIdx), initialEpochSec)
                        initialEpochSec = anchor
                        offset ?: sampleIndex
                    }
                    else -> sampleIndex
                }

                if (!cursor.isNull(pwrIdx)) {
                    val pwr = cursor.getInt(pwrIdx)
                    if (pwr >= 0) {
                        samples.add(ZoneSample(timeActiveSec = timeSec, value = pwr))
                    }
                }
                sampleIndex++
            }
        }

        ZoneDistributionCalculator.calculatePowerDistribution(samples, thresholds)
    }

    /**
     * Calculates 7-zone slope / grade distribution data for a workout (REQ-UI-453 / ATT-5487).
     */
    suspend fun getGradeZoneDistribution(
        workoutId: Long
    ): ZoneDistributionData? = withContext(Dispatchers.IO) {
        val trackPoints = getWorkoutTrackPoints(workoutId, TrackType.BEST)
        ZoneDistributionCalculator.calculateGradeDistribution(trackPoints)
    }

    /**
     * ATT-4003 / REQ-DAT-033: Consolidated single-pass extraction of tracks and zone telemetry.
     * Replaces multiple unprojected table scans across track types and zone distributions
     * with a single projected query over the workout's samples table.
     */
    suspend fun loadWorkoutDetailTelemetry(
        workoutId: Long,
        bSportType: BSportType?
    ): WorkoutDetailTelemetry = withContext(Dispatchers.IO) {
        val baseFileName = summariesManager.getBaseFileName(workoutId)
            ?: return@withContext WorkoutDetailTelemetry(emptyMap(), null, null)

        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        if (!samplesManager.existsTable(baseFileName)) {
            return@withContext WorkoutDetailTelemetry(emptyMap(), null, null)
        }

        val existingColumns = getExistingColumns(db, tableName)

        val resolvedTrackColumns = TrackType.entries.mapNotNull { type ->
            WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(existingColumns, type)?.let { type to it }
        }.toMap()
        val availableTrackTypes = resolvedTrackColumns.keys.toList()

        val hasHr = SensorType.HR.name in existingColumns
        val hasPower = SensorType.POWER.name in existingColumns
        val hasCadence = SensorType.CADENCE.name in existingColumns
        val hasScalarSensor = hasHr || hasPower || hasCadence ||
            SensorType.SPEED_mps.name in existingColumns ||
            SensorType.SLOPE.name in existingColumns ||
            SensorType.ALTITUDE.name in existingColumns
        val hasCarriageMode = SensorType.ACTIVITY_AND_CARRIAGE_MODE.name in existingColumns
        val overlayColumnsByMetric = discoverMultiSourceOverlayColumns(existingColumns)

        if (availableTrackTypes.isEmpty() && !hasScalarSensor && !hasCarriageMode && overlayColumnsByMetric.isEmpty()) {
            return@withContext WorkoutDetailTelemetry(emptyMap(), null, null)
        }

        val workoutStartTimeMs = getWorkoutStartTimeMs(workoutId)

        val hrThresholds = if (hasHr) {
            val zoneType = if (bSportType == BSportType.BIKE) SettingsDataStore.ZoneType.HR_BIKE else SettingsDataStore.ZoneType.HR_RUN
            val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
            val z1 = bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) }
            val z2 = bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) }
            val z3 = bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 3) }
            val z4 = bounds.getOrElse(3) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 4) }
            HeartRateZoneThresholds(z1, z2, z3, z4)
        } else null

        val powerThresholds = if (hasPower) {
            val zoneType = SettingsDataStore.ZoneType.PWR_BIKE
            val bounds = SettingsDataStoreJavaHelper.getEffectiveZoneBoundaries(application, zoneType, workoutStartTimeMs)
            val z1 = bounds.getOrElse(0) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 1) }
            val z2 = bounds.getOrElse(1) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 2) }
            val z3 = bounds.getOrElse(2) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 3) }
            val z4 = bounds.getOrElse(3) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 4) }
            val z5 = bounds.getOrElse(4) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 5) }
            val z6 = bounds.getOrElse(5) { SettingsDataStoreJavaHelper.getZoneMax(application, zoneType, 6) }
            PowerZoneThresholds(z1, z2, z3, z4, z5, z6)
        } else null

        val projectionSet = mutableSetOf<String>()
        for ((latCol, lonCol) in resolvedTrackColumns.values) {
            projectionSet.add(latCol)
            projectionSet.add(lonCol)
        }
        val commonCols = listOf(
            SensorType.ALTITUDE.name,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME,
            SensorType.HR.name,
            SensorType.POWER.name,
            SensorType.CADENCE.name,
            SensorType.SPEED_mps.name,
            SensorType.SLOPE.name,
            SensorType.W_PRIME_BAL.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_RMSSD.name,
            SensorType.HRV_ARTIFACT_RATE.name,
            SensorType.ACTIVITY_AND_CARRIAGE_MODE.name
        )
        for (col in commonCols) {
            if (col in existingColumns) projectionSet.add(col)
        }
        for (sources in overlayColumnsByMetric.values) {
            for ((_, colName) in sources) {
                projectionSet.add(colName)
            }
        }

        val projection = projectionSet.map { quoteSqlIdentifier(it) }.toTypedArray()
        val trackPointsMap = availableTrackTypes.associateWith { ArrayList<PathPoint>() }
        val hrSamples = if (hasHr) mutableListOf<ZoneSample>() else null
        val powerSamples = if (hasPower) mutableListOf<ZoneSample>() else null
        val carriageAccumulator = if (hasCarriageMode) ActivityCarriageTimelineCalculator.Accumulator() else null
        var overlayAccumulators: List<WorkoutMultiSourceSampleDiscovery.OverlaySeriesAccumulator> = emptyList()

        db.query(tableName, projection, null, null, null, null, null).use { cursor ->
            val columnIndexMap = WorkoutMultiSourceSampleDiscovery.buildColumnIndexMap(cursor)
            overlayAccumulators = WorkoutMultiSourceSampleDiscovery.createOverlayAccumulators(
                overlayColumnsByMetric,
                columnIndexMap
            )
            val colIndices = resolvedTrackColumns.mapValues { (_, cols) ->
                Pair(cursor.getColumnIndex(cols.first), cursor.getColumnIndex(cols.second))
            }
            val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
            val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
            val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
            val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
            val cadenceIdx = cursor.getColumnIndex(SensorType.CADENCE.name)
            val speedIdx = cursor.getColumnIndex(SensorType.SPEED_mps.name)
            val slopeIdx = cursor.getColumnIndex(SensorType.SLOPE.name)
            val wPrimeIdx = cursor.getColumnIndex(SensorType.W_PRIME_BAL.name)
            val hrvDfaIdx = cursor.getColumnIndex(SensorType.HRV_DFA_A1.name)
            val hrvRmssdIdx = cursor.getColumnIndex(SensorType.HRV_RMSSD.name)
            val hrvArtifactIdx = cursor.getColumnIndex(SensorType.HRV_ARTIFACT_RATE.name)
            val carriageModeIdx = if (hasCarriageMode) cursor.getColumnIndex(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name) else -1

            var initialEpochSec: Long? = null
            var sampleIndex = 0L

            while (cursor.moveToNext()) {
                val timeSec = when {
                    timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                    timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                    timeIdx != -1 && !cursor.isNull(timeIdx) -> {
                        val (offset, anchor) = parseTimestampOffset(cursor.getString(timeIdx), initialEpochSec)
                        initialEpochSec = anchor
                        offset ?: sampleIndex
                    }
                    else -> sampleIndex
                }

                val dist = if (distIdx != -1 && !cursor.isNull(distIdx)) cursor.getDouble(distIdx) else 0.0
                val alt = if (altIdx != -1 && !cursor.isNull(altIdx)) cursor.getDouble(altIdx) else null
                val hr = if (hrIdx != -1 && !cursor.isNull(hrIdx)) cursor.getInt(hrIdx) else null
                val power = if (powerIdx != -1 && !cursor.isNull(powerIdx)) cursor.getInt(powerIdx) else null
                val cadence = if (cadenceIdx != -1 && !cursor.isNull(cadenceIdx)) cursor.getInt(cadenceIdx) else null
                val speed = if (speedIdx != -1 && !cursor.isNull(speedIdx)) cursor.getDouble(speedIdx) else null
                val slope = if (slopeIdx != -1 && !cursor.isNull(slopeIdx)) cursor.getDouble(slopeIdx) else null
                val wPrimeBal = if (wPrimeIdx != -1 && !cursor.isNull(wPrimeIdx)) cursor.getDouble(wPrimeIdx) else null
                val hrvDfaA1 = if (hrvDfaIdx != -1 && !cursor.isNull(hrvDfaIdx)) cursor.getDouble(hrvDfaIdx) else null
                val hrvRmssd = if (hrvRmssdIdx != -1 && !cursor.isNull(hrvRmssdIdx)) cursor.getDouble(hrvRmssdIdx) else null
                val hrvArtifactRate = if (hrvArtifactIdx != -1 && !cursor.isNull(hrvArtifactIdx)) cursor.getDouble(hrvArtifactIdx) else null

                for (acc in overlayAccumulators) {
                    acc.record(cursor, dist, timeSec)
                }
                carriageAccumulator?.record(timeSec, dist, cursor.optIntOrNull(carriageModeIdx))

                for (type in availableTrackTypes) {
                    val (latIdx, lonIdx) = colIndices[type] ?: continue
                    if (latIdx != -1 && lonIdx != -1 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                        trackPointsMap[type]?.add(
                            PathPoint(
                                distance = dist,
                                latLng = LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx)),
                                altitude = alt,
                                timeSec = timeSec,
                                hr = hr,
                                power = power,
                                speedMps = speed,
                                slope = slope,
                                wPrimeBalKj = wPrimeBal,
                                hrvDfaA1 = hrvDfaA1,
                                hrvRmssd = hrvRmssd,
                                hrvArtifactRate = hrvArtifactRate,
                                cadence = cadence
                            )
                        )
                    }
                }

                if (hr != null && hr > 0) {
                    hrSamples?.add(ZoneSample(timeActiveSec = timeSec, value = hr))
                }
                if (power != null && power >= 0) {
                    powerSamples?.add(ZoneSample(timeActiveSec = timeSec, value = power))
                }
                sampleIndex++
            }
        }

        val enrichedTracks = availableTrackTypes.associateWith { type ->
            enrichPointsWithWPrimeBal(trackPointsMap[type] ?: emptyList())
        }

        val hrDistribution = if (hrSamples != null && hrThresholds != null) {
            ZoneDistributionCalculator.calculateHeartRateDistribution(hrSamples, hrThresholds)
        } else null

        val powerDistribution = if (powerSamples != null && powerThresholds != null) {
            ZoneDistributionCalculator.calculatePowerDistribution(powerSamples, powerThresholds)
        } else null

        val elevationPoints = enrichedTracks[TrackType.BEST] ?: enrichedTracks.values.firstOrNull() ?: emptyList()
        val gradeDistribution = ZoneDistributionCalculator.calculateGradeDistribution(elevationPoints)

        WorkoutDetailTelemetry(
            tracks = enrichedTracks,
            hrZoneDistribution = hrDistribution,
            powerZoneDistribution = powerDistribution,
            hrThresholds = hrThresholds,
            powerThresholds = powerThresholds,
            gradeZoneDistribution = gradeDistribution,
            multiSensorOverlays = WorkoutMultiSourceSampleDiscovery.finalizeOverlaySeries(overlayAccumulators),
            activityCarriageTimeline = carriageAccumulator?.build()
        )
    }

    private val extremaSensorTypes = arrayOf(
        SensorType.ALTITUDE, SensorType.TEMPERATURE,
        SensorType.HR, SensorType.POWER, SensorType.LINE_DISTANCE_m, SensorType.SPEED_mps
    )

    /**
     * Generates a list of geographical markers for a workout, including Start, Stop, and extrema.
     *
     * Implementation: Combines primary spatial data from [WorkoutData] with detailed sensor
     * peaks retrieved from the Extrema database table.
     *
     * @param workoutData The session to generate markers for.
     * @return A list of [LocationMarker] objects ready for map display.
     */
    suspend fun getWorkoutMarkers(workoutData: WorkoutData): List<LocationMarker> = withContext(Dispatchers.IO) {
        val workoutId = workoutData.id
        val markerList = mutableListOf<LocationMarker>()

        // 1. Primary spatial markers (Fast, from WorkoutData)
        workoutData.startLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val startTitle = if (!workoutData.startLocationName.isNullOrBlank()) {
                "${application.getString(R.string.Start)}: ${workoutData.startLocationName}"
            } else {
                application.getString(R.string.Start)
            }
            markerList.add(LocationMarker(it, R.drawable.control_start, startTitle))
        }
        workoutData.endLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val stopTitle = if (!workoutData.endLocationName.isNullOrBlank()) {
                "${application.getString(R.string.Stop)}: ${workoutData.endLocationName}"
            } else {
                application.getString(R.string.Stop)
            }
            markerList.add(LocationMarker(it, R.drawable.control_stop, stopTitle))
        }
        workoutData.maxDisplacementLatLng?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }?.let {
            val apexTitle = if (workoutData.isPointToPoint) {
                application.getString(R.string.route_apex)
            } else {
                application.getString(R.string.max_line_distance)
            }
            markerList.add(LocationMarker(it, R.drawable.ic_distance, apexTitle))
        }

        // 2. Sensor Max/Min Markers (from Extremum table)
        extremaSensorTypes.forEach { sensor ->
            // Skip line distance as it's already added as the Apex above
            if (sensor != SensorType.LINE_DISTANCE_m) {
                addExtremaMarkerIfPresent(workoutId, sensor, ExtremaType.MAX, markerList)
                if (sensor == SensorType.ALTITUDE || sensor == SensorType.TEMPERATURE) {
                    addExtremaMarkerIfPresent(workoutId, sensor, ExtremaType.MIN, markerList)
                }
            }
        }

        // 3. Photo Location Markers (REQ-UI-448.3 / ATT-43 / ATT-5479)
        val photos = getWorkoutPhotos(workoutId)
        photos.forEach { photo ->
            if (GeoUtils.isValidGpsCoordinate(photo.latitude, photo.longitude)) {
                val title = photo.caption ?: application.getString(R.string.workout_photos_marker_title)
                markerList.add(
                    LocationMarker(
                        position = LatLng(photo.latitude!!, photo.longitude!!),
                        iconResId = R.drawable.ic_place,
                        title = title
                    )
                )
            }
        }

        // 4. Radar Vehicle Pass Markers (REQ-RAD-006 / ATT-5088 / ATT-8735 / ATT-9812, REQ-TRK-073.5)
        val radarSummary = workoutData.radarTrafficSummary
        val fileBaseName = workoutData.fileBaseName
        if (radarSummary != null && radarSummary.totalVehicles > 0 && !fileBaseName.isNullOrBlank()) {
            RadarPassMarkerExtractor.extract(
                application = application,
                context = context,
                fileBaseName = fileBaseName,
                streamSamples = { baseName, consumer -> streamSamples(baseName, consumer) },
                destination = markerList
            )
        }

        markerList
    }

    /**
     * Retrieves all photos attached to the given workout (REQ-DAT-038 / ATT-43 / ATT-5479).
     */
    fun getWorkoutPhotos(workoutId: Long): List<WorkoutPhotoEntry> {
        val rawPhotos = summariesManager.getPhotosForWorkout(workoutId)
        return WorkoutPhotoManager.selfHealPhotos(application, workoutId, rawPhotos)
    }

    /**
     * Batch-loads bounded attached photos for multiple workouts (`REQ-REV-019.6`, `ATT-9843`).
     */
    fun getWorkoutPhotosForWorkouts(
        workoutIds: Collection<Long>,
        maxPerWorkout: Int = WorkoutPhotoManager.DEFAULT_MAX_SHOWCASE_PHOTOS_PER_WORKOUT
    ): Map<Long, List<WorkoutPhotoEntry>> =
        WorkoutPhotoManager.getPhotosForWorkouts(application, workoutIds, maxPerWorkout)

    /**
     * Attaches an athlete-selected photo URI to the workout.
     */
    suspend fun addWorkoutPhoto(workoutId: Long, sourceUri: Uri, caption: String? = null): WorkoutPhotoEntry? {
        return WorkoutPhotoManager.addPhoto(application, workoutId, sourceUri, caption)
    }

    /**
     * Deletes a photo from the workout database and disk.
     */
    fun deleteWorkoutPhoto(photoId: Long): Boolean {
        return WorkoutPhotoManager.deletePhoto(application, photoId)
    }

    /**
     * Saves or updates 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    fun saveCardioPowerDynamics(workoutId: Long, record: CardioPowerDynamicsRecord) {
        summariesManager.saveCardioPowerDynamics(workoutId, record)
    }

    /**
     * Retrieves stored 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    fun getCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? {
        return summariesManager.getCardioPowerDynamics(workoutId)
    }

    private val _raceResultsVersion = MutableStateFlow(0L)
    val raceResultsVersion: StateFlow<Long> = _raceResultsVersion.asStateFlow()

    /** Official race result CRUD delegated to encapsulated [RaceResultsStore] (`REQ-DAT-051.2`, `ATT-9025`). */
    fun getRaceResultForWorkout(workoutId: Long): RaceResult? =
        raceResultsStore.getRaceResultForWorkout(workoutId)

    /** Suspend IO helper for ViewModel/UI callers (`REQ-WKO-040.3`, `ATT-9026`). */
    suspend fun loadRaceResultForWorkout(workoutId: Long): RaceResult? = withContext(Dispatchers.IO) {
        raceResultsStore.getRaceResultForWorkout(workoutId)
    }

    fun upsertRaceResult(raceResult: RaceResult): Long =
        raceResultsStore.upsertRaceResult(raceResult).also { id ->
            if (id > 0L) _raceResultsVersion.update { it + 1L }
        }

    fun deleteRaceResultForWorkout(workoutId: Long): Boolean =
        raceResultsStore.deleteRaceResultForWorkout(workoutId).also { deleted ->
            if (deleted) _raceResultsVersion.update { it + 1L }
        }

    fun getAllRaceResults(): List<RaceResult> =
        raceResultsStore.getAllRaceResults()

    /**
     * Lazily computes and persists 1st-order dynamical Power-HR parameters for historical workouts
     * if not already cached in the database (REQ-REV-009 / ATT-3904 / ATT-6722).
     */
    suspend fun getOrComputeCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? = withContext(Dispatchers.IO) {
        if (ineligibleCardioPowerWorkoutIds.contains(workoutId)) {
            return@withContext null
        }

        val cached = summariesManager.getCardioPowerDynamics(workoutId)
        if (cached != null) return@withContext cached

        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: run {
            ineligibleCardioPowerWorkoutIds.add(workoutId)
            return@withContext null
        }
        if (!samplesManager.existsTable(baseFileName)) {
            ineligibleCardioPowerWorkoutIds.add(workoutId)
            return@withContext null
        }

        val db = samplesManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        val powerSamples = ArrayList<Double?>()
        val hrSamples = ArrayList<Double?>()
        val timestampsSec = ArrayList<Long>()

        try {
            val existingColumns = getExistingColumns(db, tableName)
            if (SensorType.POWER.name !in existingColumns || SensorType.HR.name !in existingColumns) {
                ineligibleCardioPowerWorkoutIds.add(workoutId)
                return@withContext null
            }

            val candidateCols = listOf(
                android.provider.BaseColumns._ID,
                SensorType.POWER.name,
                SensorType.HR.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.TIME_TOTAL.name,
                WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
            )
            val projection = candidateCols.filter { it in existingColumns }
                .map { quoteSqlIdentifier(it) }
                .toTypedArray()

            db.query(
                tableName,
                projection,
                null,
                null,
                null,
                null,
                "${quoteSqlIdentifier(android.provider.BaseColumns._ID)} ASC"
            ).use { cursor ->
                val powerIdx = cursor.getColumnIndex(SensorType.POWER.name)
                val hrIdx = cursor.getColumnIndex(SensorType.HR.name)
                val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
                val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
                val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)

                if (powerIdx == -1 || hrIdx == -1) {
                    ineligibleCardioPowerWorkoutIds.add(workoutId)
                    return@withContext null
                }

                while (cursor.moveToNext()) {
                    val p = if (!cursor.isNull(powerIdx)) cursor.getDouble(powerIdx) else null
                    val hr = if (!cursor.isNull(hrIdx)) cursor.getDouble(hrIdx) else null
                    val tSec: Long = when {
                        timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx) -> cursor.getLong(timeActiveIdx)
                        timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx) -> cursor.getLong(timeTotalIdx)
                        timeIdx != -1 && !cursor.isNull(timeIdx) -> cursor.position.toLong()
                        else -> cursor.position.toLong()
                    }
                    powerSamples.add(p)
                    hrSamples.add(hr)
                    timestampsSec.add(tSec)
                }
            }
        } catch (e: Exception) {
            Log.w("WorkoutRepository", "Could not query samples for cardio-power lazy backfill: ${e.message}")
            ineligibleCardioPowerWorkoutIds.add(workoutId)
            return@withContext null
        }

        val calculated = PowerHrDynamicsCalculator.calculate(
            powerSamples,
            hrSamples,
            workoutId = workoutId,
            dt = 1.0,
            timestampsSec = timestampsSec
        )
        if (calculated != null) {
            summariesManager.saveCardioPowerDynamics(workoutId, calculated)
            updateWorkoutInMemory(workoutId) { it.copy(cardioPowerDynamics = calculated) }
        } else {
            ineligibleCardioPowerWorkoutIds.add(workoutId)
        }
        calculated
    }

    /**
     * Executes bounded background backfill for historical qualifying workouts missing cardio-power
     * dynamics (REQ-REV-009.2c / ATT-6722).
     *
     * @param limit Maximum number of qualifying historical workouts to compute per pass (defaults to 20).
     * @return Number of successfully identified and persisted workout records.
     */
    suspend fun backfillHistoricalCardioPowerDynamics(limit: Int = 20): Int = withContext(Dispatchers.IO) {
        val candidates = _allWorkouts.value.filter { workout ->
            workout.cardioPowerDynamics == null &&
                !ineligibleCardioPowerWorkoutIds.contains(workout.id) &&
                workout.activeTimeSec >= PowerHrDynamicsCalculator.MIN_QUALIFYING_DURATION_SEC
        }

        var processed = 0
        for (workout in candidates) {
            if (processed >= limit) break
            val result = getOrComputeCardioPowerDynamics(workout.id)
            if (result != null) {
                processed++
            }
        }
        processed
    }

    /**
     * Helper to conditionally add a sensor extremum marker if it has valid spatial data.
     *
     * Implementation: Queries the summary database for the peak value and its associated
     * coordinate. If found, a new marker is appended to the provided list.
     */
    private fun addExtremaMarkerIfPresent(
        workoutId: Long,
        sensor: SensorType,
        extremaType: ExtremaType,
        markerList: MutableList<LocationMarker>
    ) {
        // Try to get both from the summary record first (efficient, new way)
        var value: Double? = summariesManager.getExtremaValue(workoutId, sensor, extremaType)
        var pos: LatLng? = summariesManager.getExtremaPosition(workoutId, sensor, extremaType)

        // Fallback for legacy data if position is missing in the summary table
        if (pos == null) {
            val legacyExtrema = samplesManager.getExtremaPosition(summariesManager, workoutId, sensor, extremaType)
            if (legacyExtrema != null) {
                pos = legacyExtrema.latLng
                value = legacyExtrema.value
            }
        }

        if (value != null && pos != null) {
            val title = application.getString(
                R.string.location_extrema_format,
                extremaType.toString(), // Use localized name ("Max", "Min")
                sensor.getFullName(application),
                sensor.myFormatter.format(value),
                application.getString(MyHelper.getShortUnitsId(sensor))
            )
            markerList.add(LocationMarker(pos, getExtremaIcon(sensor, extremaType), title))
        }
    }

    /**
     * Identifies the appropriate technical icon for a sensor peak.
     */
    private fun getExtremaIcon(sensor: SensorType, type: ExtremaType): Int {
        return when (sensor) {
            SensorType.ALTITUDE -> if (type == ExtremaType.MAX) { R.drawable.ic_altitude_max} else { R.drawable.ic_altitude_min }
            SensorType.TEMPERATURE -> if (type == ExtremaType.MAX) R.drawable.ic_temp_max else R.drawable.ic_temp_min
            SensorType.HR -> R.drawable.ic_heart_rate
            SensorType.POWER -> R.drawable.ic_power
            SensorType.LINE_DISTANCE_m -> R.drawable.ic_distance
            SensorType.SPEED_mps -> R.drawable.ic_speed
            else -> -1
        }
    }

    init {
        // --- EVENT REGISTRATION ---
        // Registers receivers for workout state changes and export status updates.
        try {
            val filter = IntentFilter()
            filter.addAction(TrackerBroadcastContracts.WORKOUT_UPDATED_INTENT)
            filter.addAction(TrackerBroadcastContracts.TRACKING_FINISHED_INTENT)
            LocalBroadcastManager.getInstance(application).registerReceiver(workoutUpdateReceiver, filter)

            val exportFilter = IntentFilter(ExportStatusChangedBroadcaster.EXPORT_STATUS_CHANGED_INTENT)
            ContextCompat.registerReceiver(application, exportStatusUpdateReceiver, exportFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

            reconcilePendingCropRecovery()
            triggerHistoricalClimbBackfillIfPending()

            if (DEBUG) Log.d(TAG, "WorkoutRepository initialized and receivers registered.")
        } catch (e: Throwable) {
            // Defensive guard for non-Robolectric local unit tests where Android IntentFilter/BroadcastManager is unmocked
        }
    }

    /**
     * Checks and removes any orphaned ephemeral crop snapshots left behind by an aborted process,
     * verifying database integrity and reloading workout data before deletion.
     *
     * @return [Job] representing the background recovery task.
     */
    fun reconcilePendingCropRecovery(): Job = launch(Dispatchers.IO) {
            try {
                val backupFiles = application.cacheDir.listFiles { file ->
                    file.name.startsWith("crop_backup_") && file.name.endsWith(".json")
                }
                backupFiles?.forEach { file ->
                    Log.w(TAG, "reconcilePendingCropRecovery: Found pending/orphaned crop backup: ${file.name}")
                    try {
                        val text = file.readText()
                        val json = org.json.JSONObject(text)
                        val workoutId = json.optLong("workoutId", -1L)
                        if (workoutId != -1L) {
                            Log.i(TAG, "reconcilePendingCropRecovery: Verifying integrity and reloading workoutId=$workoutId")
                            reloadWorkoutData(workoutId)
                        }
                        file.delete()
                    } catch (ex: Exception) {
                        Log.e(TAG, "reconcilePendingCropRecovery: Failed to verify/recover for ${file.name}. Preserving backup file.", ex)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in reconcilePendingCropRecovery", e)
            }
        }

    /**
     * Dispatches background backfill of historical outdoor GPS workouts into Climbs.db (REQ-MAP-066.1 / ATT-6691)
     * if the [PREF_CLIMBS_WORKOUT_BACKFILL_V1] preference flag is not yet marked.
     *
     * @return [Job] representing the asynchronous background backfill task.
     */
    fun triggerHistoricalClimbBackfillIfPending(): Job = launch(Dispatchers.IO) {
        try {
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
            if (!prefs.getBoolean(PREF_CLIMBS_WORKOUT_BACKFILL_V1, false)) {
                backfillHistoricalClimbs()
            }
            if (!prefs.getBoolean(PREF_CLIMBS_WORKOUT_CLEANUP_V2, false)) {
                cleanupCorruptedWorkoutClimbs()
            }
            if (!prefs.getBoolean(PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3, false)) {
                deduplicateHistoricalClimbs()
            }
        } catch (e: Exception) {
            try {
                Log.w(TAG, "Error checking/triggering historical climb backfill/cleanup", e)
            } catch (_: Throwable) {
                // Guard against unmocked android.util.Log when background IO coroutine finishes after test tearDown
            }
        }
    }

    /**
     * Executes an idempotent background backfill for historical outdoor GPS workouts (REQ-MAP-066.1 / ATT-6691).
     * Iterates finished outdoor sessions (Sport in BIKE, RUN, UNKNOWN; trainer = 0/null; non-empty polyline),
     * Backfills climbs from historical outdoor GPS workouts by delegating extraction to [WorkoutClimbIngestionCoordinator]
     * without per-workout [LiveClimbsRepository.refreshClimbs] calls, then refreshing once at completion.
     *
     * Marks [PREF_CLIMBS_WORKOUT_BACKFILL_V1] as true in SharedPreferences and refreshes [LiveClimbsRepository].
     *
     * @return Total count of qualifying climb records persisted during this backfill pass (0 if already completed).
     */
    suspend fun backfillHistoricalClimbs(): Int = withContext(Dispatchers.IO) {
        val prefs = try {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
        } catch (_: Throwable) {
            null
        }

        if (prefs?.getBoolean(PREF_CLIMBS_WORKOUT_BACKFILL_V1, false) == true) {
            return@withContext 0
        }

        val candidateIds = mutableListOf<Long>()
        try {
            val db = summariesManager.database
            if (db != null && db.isOpen) {
                val selection = "${WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED} = 1 AND " +
                    "(${WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER} IS NULL OR ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER} = 0) AND " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.B_SPORT} IN ('BIKE', 'RUN', 'UNKNOWN') AND " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE} IS NOT NULL AND " +
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE} != ''"

                db.query(
                    WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                    arrayOf(android.provider.BaseColumns._ID),
                    selection,
                    null,
                    null,
                    null,
                    "${android.provider.BaseColumns._ID} ASC"
                ).use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(android.provider.BaseColumns._ID)
                    while (cursor.moveToNext()) {
                        candidateIds.add(cursor.getLong(idCol))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query historical workout candidates for climb backfill", e)
        }

        if (candidateIds.isEmpty() && _allWorkouts.value.isNotEmpty()) {
            val fallbackCandidates = _allWorkouts.value.filter { w ->
                w.finished &&
                    !w.trainer &&
                    (w.bSportType == BSportType.BIKE || w.bSportType == BSportType.RUN || w.bSportType == BSportType.UNKNOWN) &&
                    !w.mapPolyline.isNullOrEmpty()
            }.map { it.id }
            candidateIds.addAll(fallbackCandidates)
        }

        var totalClimbsPersisted = 0
        for (workoutId in candidateIds) {
            try {
                val persistedIds = extractAndPersistClimbsWithoutRefresh(workoutId)
                totalClimbsPersisted += persistedIds.size
            } catch (e: Exception) {
                Log.w(TAG, "Error extracting climbs for historical workout $workoutId", e)
            }
        }

        try {
            prefs?.edit()?.putBoolean(PREF_CLIMBS_WORKOUT_BACKFILL_V1, true)?.apply()
            if (totalClimbsPersisted > 0) {
                LiveClimbsRepository.getInstance(application).refreshClimbs()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to finalize climbs_workout_backfill_v1 preference", e)
        }

        totalClimbsPersisted
    }

    /**
     * Executes an idempotent one-time cleanup pass for Climbs.db (REQ-CLM-009.3 / ATT-7159).
     * Purges corrupted workout-extracted climbs (routeId == null) that violate physical plausibility
     * (avgGradePercent > 25.0%, maxGradePercent > 45.0%, or step jumps > 25.0m) or DEM ground-truth gain.
     *
     * Marks [PREF_CLIMBS_WORKOUT_CLEANUP_V2] as true in SharedPreferences and refreshes [LiveClimbsRepository].
     *
     * @return Total count of purged corrupted climb records (0 if already completed).
     */
    suspend fun cleanupCorruptedWorkoutClimbs(): Int = withContext(Dispatchers.IO) {
        val prefs = try {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
        } catch (_: Throwable) {
            null
        }

        if (prefs?.getBoolean(PREF_CLIMBS_WORKOUT_CLEANUP_V2, false) == true) {
            return@withContext 0
        }

        val climbsDb = ClimbsDatabaseManager.getInstance(application)
        val allClimbs = climbsDb.getAllClimbs()
        val elevationCache = ElevationCacheDatabaseManager.getInstance(application)
        var purgedCount = 0

        for (climb in allClimbs) {
            if (climb.routeId == null) {
                var isCorrupted = false

                // 1. Plausibility bounds
                if (climb.avgGradePercent > 25.0 || climb.maxGradePercent > 45.0) {
                    isCorrupted = true
                }

                // 2. Vertical discontinuity step jumps across points
                if (!isCorrupted && climb.pathPoints.size >= 2) {
                    for (k in 0 until climb.pathPoints.size - 1) {
                        val a1 = climb.pathPoints[k].altitude
                        val a2 = climb.pathPoints[k + 1].altitude
                        val d1 = climb.pathPoints[k].distance
                        val d2 = climb.pathPoints[k + 1].distance
                        val stepDist = d2 - d1
                        val stepAlt = if (a1 != null && a2 != null) kotlin.math.abs(a2 - a1) else 0.0
                        if ((stepDist <= 50.0 && stepAlt > 25.0) ||
                            (stepDist >= 10.0 && (stepAlt / stepDist) * 100.0 > 45.0)
                        ) {
                            isCorrupted = true
                            break
                        }
                    }
                }

                // 3. DEM cross-validation if cached elevations exist
                if (!isCorrupted) {
                    val startDem = elevationCache.getElevation(climb.startLat, climb.startLng, toleranceE5 = 20)
                    val endDem = elevationCache.getElevation(climb.endLat, climb.endLng, toleranceE5 = 20)
                    if (startDem != null && endDem != null) {
                        val demGain = endDem.toDouble() - startDem.toDouble()
                        val demAvgGrade = if (climb.distanceMeters > 0) (demGain / climb.distanceMeters) * 100.0 else 0.0
                        if (demGain < 15.0 || demAvgGrade < 2.2 || climb.elevationGainMeters > kotlin.math.max(demGain * 1.6 + 18.0, demGain + 35.0)) {
                            isCorrupted = true
                        }
                    }
                }

                if (isCorrupted) {
                    climbsDb.deleteClimb(climb.id)
                    purgedCount++
                }
            }
        }

        try {
            prefs?.edit()?.putBoolean(PREF_CLIMBS_WORKOUT_CLEANUP_V2, true)?.apply()
            if (purgedCount > 0) {
                LiveClimbsRepository.getInstance(application).refreshClimbs()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to finalize climbs_workout_cleanup_v2 preference", e)
        }

        purgedCount
    }

    /**
     * Executes an idempotent one-time deduplication pass for Climbs.db (REQ-CLM-011.2 / ATT-7311).
     * Purges redundant duplicate and heavily overlapping climb records resulting from historical backfills.
     *
     * Marks [PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3] as true in SharedPreferences and refreshes [LiveClimbsRepository].
     *
     * @return Total count of purged duplicate climb records (0 if already completed).
     */
    suspend fun deduplicateHistoricalClimbs(): Int = withContext(Dispatchers.IO) {
        val prefs = try {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
        } catch (_: Throwable) {
            null
        }

        if (prefs?.getBoolean(PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3, false) == true) {
            return@withContext 0
        }

        val climbsDb = ClimbsDatabaseManager.getInstance(application)
        val purgedCount = climbsDb.deduplicateExistingClimbs(thresholdMeters = 100.0f)

        try {
            prefs?.edit()?.putBoolean(PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3, true)?.apply()
            if (purgedCount > 0) {
                LiveClimbsRepository.getInstance(application).refreshClimbs()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to finalize climbs_workout_deduplication_v3 preference", e)
        }

        purgedCount
    }

    /**
     * Retrieves lightweight ordered sample points for crop visualization and boundary calculation.
     */
    suspend fun getCropSamplePoints(workoutId: Long): List<com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint> = withContext(Dispatchers.IO) {
        val baseFileName = summariesManager.getBaseFileName(workoutId) ?: return@withContext emptyList()
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        if (!samplesManager.existsTable(baseFileName)) return@withContext emptyList()

        val points = mutableListOf<com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint>()
        val db = samplesManager.database
        db.query(tableName, null, null, null, null, null, "${android.provider.BaseColumns._ID} ASC").use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(android.provider.BaseColumns._ID)
            val timeIdx = cursor.getColumnIndex(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
            val timeTotalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name)
            val timeActiveIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name)
            val distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
            val latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name)
            val lonIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name)
            val altIdx = cursor.getColumnIndex(SensorType.ALTITUDE.name)
            val lapNrIdx = cursor.getColumnIndex(SensorType.LAP_NR.name)

            var idx = 0
            while (cursor.moveToNext()) {
                val rowId = cursor.getLong(idIdx)
                val timeStr = if (timeIdx != -1 && !cursor.isNull(timeIdx)) cursor.getString(timeIdx) else null
                val timeTotal = if (timeTotalIdx != -1 && !cursor.isNull(timeTotalIdx)) cursor.getLong(timeTotalIdx) else 0L
                val timeActive = if (timeActiveIdx != -1 && !cursor.isNull(timeActiveIdx)) cursor.getLong(timeActiveIdx) else 0L
                val dist = if (distIdx != -1 && !cursor.isNull(distIdx)) cursor.getDouble(distIdx) else 0.0
                val latLng = if (latIdx != -1 && lonIdx != -1 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                    LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx))
                } else null
                val alt = if (altIdx != -1 && !cursor.isNull(altIdx)) cursor.getDouble(altIdx) else null
                val lapNr = if (lapNrIdx != -1 && !cursor.isNull(lapNrIdx)) cursor.getLong(lapNrIdx) else 1L

                points.add(
                    com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint(
                        rowId = rowId,
                        index = idx++,
                        timeStr = timeStr,
                        timeTotalS = timeTotal,
                        timeActiveS = timeActive,
                        distanceTotalM = dist,
                        latLng = latLng,
                        altitude = alt,
                        lapNr = lapNr
                    )
                )
            }
        }
        points
    }

    /**
     * Executes atomic workout cropping across multiple domain database managers:
     *
     * Architectural Atomicity & Invariant Guarantees:
     * 1. Multi-Database Architecture: [WorkoutSamples.db], [Laps.db], and [WorkoutSummaries.db]
     *    are distinct SQLite database files maintained by independent SQLiteOpenHelper instances.
     * 2. Transaction Scope: Each underlying operation ([WorkoutSamplesDatabaseManager.pruneAndShiftSamples],
     *    [LapsDatabaseManager.replaceCroppedLaps], and [WorkoutSummariesDatabaseManager.updateCroppedWorkoutSummary])
     *    executes within an ACID transaction (`beginTransaction` / `setTransactionSuccessful` / `endTransaction`).
     * 3. Cross-Database Synchronization & Invariants:
     *    - [cropMutex] non-blocking serialization prevents concurrent mutations or conflicting exports.
     *    - Ephemeral snapshot `crop_backup_<workoutId>_<timestamp>.json` persists recovery metadata to disk.
     *    - Linear phase ordering (Samples -> Laps -> Summary) guarantees referential integrity.
     *    - In event of failure, defensive reload [reloadWorkoutData] resynchronizes in-memory caches.
     *    - [reconcilePendingCropRecovery] detects aborted operations across app restarts.
     *
     * @param workoutId The database ID of the workout.
     * @param startIndex 0-based sample start index to retain.
     * @param endIndex 0-based sample end index to retain.
     * @throws IllegalStateException If samples table does not exist or database integrity verification fails.
     * @throws com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropStorageException If insufficient storage space exists.
     * @return Result.success on success, Result.failure on storage or validation errors.
     */
    suspend fun cropWorkout(
        workoutId: Long,
        startIndex: Int,
        endIndex: Int,
        triggerExport: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        cropMutex.withLock {
            val baseFileName = summariesManager.getBaseFileName(workoutId)
                ?: return@withContext Result.failure(IllegalArgumentException("Workout not found: $workoutId"))
            val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
            if (!samplesManager.existsTable(baseFileName)) {
                return@withContext Result.failure(IllegalStateException("Samples table does not exist for $baseFileName"))
            }

            // 1. Dynamic Storage Pre-Flight Check (>= max(50 MB, 5 * dbFileSize))
            val dbFile = application.getDatabasePath(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
            val dbFileSize = if (dbFile.exists()) dbFile.length() else 0L
            val requiredBytes = maxOf(MIN_FREE_STORAGE_MB * 1024 * 1024, 5L * dbFileSize)
            val stat = android.os.StatFs(application.filesDir.path)
            if (stat.availableBytes < requiredBytes) {
                Log.e(TAG, "Insufficient storage for crop: available=${stat.availableBytes}, required=$requiredBytes")
                return@withContext Result.failure(com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropStorageException())
            }

            val samples = getCropSamplePoints(workoutId)
            val totalRows = samples.size
            if (samples.isEmpty() || startIndex < 0 || endIndex >= totalRows || startIndex >= endIndex) {
                return@withContext Result.failure(IllegalArgumentException("Invalid crop indices: start=$startIndex, end=$endIndex, total=$totalRows"))
            }

            val durationSec = com.atrainingtracker.trainingtracker.domain.crop.VehicleDrivingTrimMath
                .effectiveDurationSeconds(samples, startIndex, endIndex).toDouble()
            if (!com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath.isCropValid(startIndex, endIndex, totalRows, durationSec)) {
                return@withContext Result.failure(IllegalArgumentException("Crop invalid: duration=$durationSec, retained=${endIndex - startIndex + 1}"))
            }

            val startSample = samples[startIndex]
            val endSample = samples[endIndex]
            val startRowId = startSample.rowId
            val endRowId = endSample.rowId
            val expectedRetainedRows = endIndex - startIndex + 1
            val lapOffset = (startSample.lapNr - 1L).coerceAtLeast(0L).toInt()
            val newStartLatLng = startSample.latLng

            // 2. Pre-commit defensive cache invalidation (strictly gated on triggerExport; REQ-WKO-041.3)
            if (triggerExport) {
                exportManager.invalidateWorkoutExport(baseFileName)
            }

            // 3. Ephemeral snapshot for crash recovery
            val backupFile = java.io.File(application.cacheDir, "crop_backup_${workoutId}_${System.currentTimeMillis()}.json")
            try {
                backupFile.writeText("{\"workoutId\":$workoutId,\"fileBaseName\":\"$baseFileName\",\"startIndex\":$startIndex,\"endIndex\":$endIndex}")
            } catch (e: Exception) {
                Log.w(TAG, "Could not write ephemeral backup file", e)
            }

            try {
                // 4. Calculate updated lap metrics
                val retainedSamples = samples.subList(startIndex, endIndex + 1)
                val existingLaps = lapsDatabaseManager.getLaps(workoutId)
                val retainedByLap = retainedSamples.groupBy { it.lapNr }

                val recalculatedLaps = mutableListOf<LapData>()
                var newLapSequence = 1L
                for (existingLap in existingLaps) {
                    val lapPoints = retainedByLap[existingLap.lapNr] ?: continue
                    if (lapPoints.isEmpty()) continue
                    val firstPt = lapPoints.first()
                    val lastPt = lapPoints.last()
                    val lapDurationS = (lastPt.timeTotalS - firstPt.timeTotalS).coerceAtLeast(0L).toInt()
                    val lapDistanceM = (lastPt.distanceTotalM - firstPt.distanceTotalM).coerceAtLeast(0.0)
                    if (lapDurationS <= 0 && lapDistanceM <= 0.0) continue

                    val lapAvgSpeed = com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath.calculateAverageSpeed(lapDistanceM, lapDurationS)
                    val lapTimeStart = firstPt.timeStr ?: existingLap.timeStart

                    recalculatedLaps.add(
                        LapData(
                            id = 0L,
                            workoutId = workoutId,
                            lapNr = newLapSequence++,
                            timeStart = lapTimeStart,
                            timeTotalS = lapDurationS,
                            distanceTotalM = lapDistanceM,
                            speedAverageMps = lapAvgSpeed,
                            name = existingLap.name,
                            description = existingLap.description
                        )
                    )
                }

                val newTimeStart = startSample.timeStr
                val newTimeTotalS = (endSample.timeTotalS - startSample.timeTotalS).coerceAtLeast(0L)
                val newTimeActiveS = (endSample.timeActiveS - startSample.timeActiveS).coerceAtLeast(0L)
                val newDistanceTotalM = (endSample.distanceTotalM - startSample.distanceTotalM).coerceAtLeast(0.0)
                val newSpeedAverageMps = com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath.calculateAverageSpeed(newDistanceTotalM, newTimeActiveS.toInt())

                if (recalculatedLaps.isEmpty() && (newTimeTotalS > 0L || newDistanceTotalM > 0.0)) {
                    recalculatedLaps.add(
                        LapData(
                            id = 0L,
                            workoutId = workoutId,
                            lapNr = 1L,
                            timeStart = newTimeStart,
                            timeTotalS = newTimeTotalS.toInt(),
                            distanceTotalM = newDistanceTotalM,
                            speedAverageMps = newSpeedAverageMps,
                            name = existingLaps.firstOrNull()?.name,
                            description = existingLaps.firstOrNull()?.description
                        )
                    )
                }

                // 5. Streams, Polyline & Extrema (REQ-DAT-047.4)
                val retainedLatLngs = retainedSamples.mapNotNull { it.latLng }
                val newPolyline = StreamSummaryCalculator.encodePolyline(retainedLatLngs)

                val bounds = StreamSummaryCalculator.computeBounds(retainedLatLngs)
                val minLat: Double? = bounds?.minLat
                val minLng: Double? = bounds?.minLng
                val maxLat: Double? = bounds?.maxLat
                val maxLng: Double? = bounds?.maxLng

                // Downsample streams for summary with distance-weighted missing-altitude interpolation
                val downsampled = StreamSummaryCalculator.subsampleWithAltitudeInterpolation(
                    altitudes = retainedSamples.map { it.altitude },
                    distances = retainedSamples.map { it.distanceTotalM },
                    distanceOrigin = startSample.distanceTotalM,
                    stepSize = WorkoutSummariesDatabaseManager.WorkoutSummaries.ENCODING_STEP_SIZE
                )
                val encodedAltitudes = StreamSummaryCalculator.encodeDoubleStream(downsampled.sampledAltitudes)
                val encodedDistances = StreamSummaryCalculator.encodeDoubleStream(downsampled.sampledDistances)

                // Ascent / Descent calculation (nullable-gap-preserving raw delta)
                val ascentDescent = StreamSummaryCalculator.computeAscentDescentRaw(retainedSamples.map { it.altitude })
                val ascending = ascentDescent.ascending
                val descending = ascentDescent.descending

                // Extrema recalculation
                val extremaUpdates = mutableListOf<WorkoutSummariesDatabaseManager.ExtremaUpdateRecord>()
                if (newStartLatLng != null) {
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.LATITUDE, ExtremaType.START, newStartLatLng.latitude, newStartLatLng))
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.LONGITUDE, ExtremaType.START, newStartLatLng.longitude, newStartLatLng))
                }
                val newEndLatLng = endSample.latLng
                if (newEndLatLng != null) {
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.LATITUDE, ExtremaType.END, newEndLatLng.latitude, newEndLatLng))
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.LONGITUDE, ExtremaType.END, newEndLatLng.longitude, newEndLatLng))
                }

                // Max Line distance and apex
                if (newStartLatLng != null) {
                    var maxDisp = 0.0
                    var apex = newStartLatLng
                    for (pt in retainedLatLngs) {
                        val results = FloatArray(1)
                        android.location.Location.distanceBetween(
                            newStartLatLng.latitude, newStartLatLng.longitude,
                            pt.latitude, pt.longitude, results
                        )
                        if (results[0] > maxDisp) {
                            maxDisp = results[0].toDouble()
                            apex = pt
                        }
                    }
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.LINE_DISTANCE_m, ExtremaType.MAX, maxDisp, apex))
                }

                // Recompute min/max for altitude
                val retainedAltitudes = retainedSamples.mapNotNull { it.altitude }
                if (retainedAltitudes.isNotEmpty()) {
                    val minAlt = retainedAltitudes.minOrNull() ?: 0.0
                    val maxAlt = retainedAltitudes.maxOrNull() ?: 0.0
                    val avgAlt = retainedAltitudes.average()
                    val minAltPt = retainedSamples.firstOrNull { it.altitude == minAlt }?.latLng
                    val maxAltPt = retainedSamples.firstOrNull { it.altitude == maxAlt }?.latLng
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.MIN, minAlt, minAltPt))
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.MAX, maxAlt, maxAltPt))
                    extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.ALTITUDE, ExtremaType.AVG, avgAlt, null))
                }

                // Speed avg extrema + pre-commit retained-sample extrema, CALORIES & physiology (REQ-WKO-041.3)
                extremaUpdates.add(WorkoutSummariesDatabaseManager.ExtremaUpdateRecord(SensorType.SPEED_mps, ExtremaType.AVG, newSpeedAverageMps, null))
                val bSport = getWorkoutSummaryUpdateData(baseFileName)?.bSportType ?: BSportType.UNKNOWN
                val retainedStats = com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputer
                    .computeRetainedStats(
                        context = application,
                        samplesDb = samplesManager.database,
                        request = com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputer
                            .RetainedCropRequest(
                                tableName = tableName,
                                workoutId = workoutId,
                                startRowId = startRowId,
                                endRowId = endRowId,
                                retainedActiveTimeS = newTimeActiveS.toInt(),
                                bSportType = bSport
                            )
                    )
                extremaUpdates.addAll(retainedStats.extremaRecords)

                // Build summary ContentValues
                val summaryValues = android.content.ContentValues().apply {
                    newTimeStart?.let { put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START, it) }
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s, newTimeTotalS)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s, newTimeActiveS)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m, newDistanceTotalM)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps, newSpeedAverageMps)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.ASCENDING, ascending)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCENDING, descending)
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.LAPS, recalculatedLaps.size)
                    retainedStats.calories?.let { put(WorkoutSummariesDatabaseManager.WorkoutSummaries.CALORIES, it) }
                    newPolyline?.let { put(WorkoutSummariesDatabaseManager.WorkoutSummaries.MAP_POLYLINE, it) }
                    encodedAltitudes?.let { put(WorkoutSummariesDatabaseManager.WorkoutSummaries.ALTITUDE_STREAM, it) }
                    encodedDistances?.let { put(WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_STREAM, it) }
                    if (minLat != null) {
                        put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MIN_LAT, minLat)
                        put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MIN_LNG, minLng)
                        put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MAX_LAT, maxLat)
                        put(WorkoutSummariesDatabaseManager.WorkoutSummaries.BOUND_MAX_LNG, maxLng)
                    }
                }

                // 6. Execute atomic database operations
                samplesManager.pruneAndShiftSamples(baseFileName, startRowId, endRowId, expectedRetainedRows, lapOffset, newStartLatLng)
                lapsDatabaseManager.replaceCroppedLaps(workoutId, recalculatedLaps)
                val staleSensorsToClear =
                    com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputer.STALE_DERIVED_POWER_SENSORS +
                        retainedStats.emptyColumnSensors
                summariesManager.updateCroppedWorkoutSummary(workoutId, summaryValues, extremaUpdates, staleSensorsToClear)
                retainedStats.cardioPowerDynamics?.let { saveCardioPowerDynamics(workoutId, it) }
                retainedStats.retainedEndTimestampMs?.let { cutoffMs ->
                    runCatching {
                        WorkoutRrRepository.getInstance(application)
                            .deleteIntervalsAfterTimestamp(workoutId, cutoffMs)
                    }
                }
                val retainedStartMs = com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
                    .parseTimestampMs(startSample.timeStr)
                val retainedEndMs = com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
                    .parseTimestampMs(endSample.timeStr) ?: retainedStats.retainedEndTimestampMs
                if (retainedStartMs != null && retainedEndMs != null && retainedEndMs > retainedStartMs) {
                    runCatching {
                        com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
                            .getInstance(application)
                            .pruneOrClampPausesForCrop(
                                workoutId,
                                retainedStartMs,
                                retainedEndMs,
                                startSample.distanceTotalM
                            )
                    }
                }

                // 7. Cleanup ephemeral backup upon transaction success
                try {
                    backupFile.delete()
                } catch (e: Exception) {
                    // Ignore
                }

                // 8. Refresh climbs, idempotent clusters, cache & UI (never double-bumping hitCount; REQ-WKO-041.3)
                runCatching { if (retainedLatLngs.isNotEmpty()) extractAndPersistClimbsFromWorkout(workoutId) }
                reloadWorkoutData(workoutId)
                val updatedAfterCrop = allWorkouts.value.find { it.id == workoutId }
                if (updatedAfterCrop == null || updatedAfterCrop.finished) {
                    _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
                }
                if (retainedLatLngs.isNotEmpty()) {
                    runCatching { WorkoutClusterRepository.getInstance(application).refreshClustersAsync() }
                }

                // 9. Enqueue fresh export post-commit (strictly gated on triggerExport; REQ-WKO-041.3)
                if (triggerExport) {
                    try {
                        val updatedWorkout = allWorkouts.value.find { it.id == workoutId }
                        if (updatedWorkout != null) {
                            exportManager.exportWorkout(updatedWorkout)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error triggering post-crop export for workout $workoutId", e)
                    }
                }

                // 10. Background fragmentation check / incremental vacuum
                val deletedRows = totalRows - expectedRetainedRows
                if (deletedRows > 0.20 * totalRows) {
                    launch(Dispatchers.IO) {
                        samplesManager.vacuumIfFragmented(deletedRows, totalRows)
                    }
                }

                Result.success(Unit)
            } catch (e: android.database.sqlite.SQLiteFullException) {
                Log.e(TAG, "Disk full during crop operation for workout $workoutId", e)
                reloadWorkoutData(workoutId)
                Result.failure(e)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error during crop operation for workout $workoutId", t)
                reloadWorkoutData(workoutId)
                Result.failure(t)
            }
        }
    }

    // --- Public API for ViewModels ---

    /**
     * Loads a single workout by its ID into the repository's LiveData and memory cache.
     *
     * Implementation: Performs a direct database query and atomically updates the
     * in-memory workout list to ensure UI consistency.
     *
     * @param id The primary key of the session to load.
     */
    suspend fun loadWorkout(id: Long) {
        withContext(Dispatchers.IO) {
            summariesManager.getWorkoutCursor(id).use { cursor ->
                if (cursor?.moveToFirst() == true) {
                    val rawWorkout = mapper.fromCursor(cursor)
                    val workout = if (rawWorkout.radarTrafficSummary != null && !rawWorkout.fileBaseName.isNullOrBlank()) {
                        val fullRadar = getRadarTrafficSummary(rawWorkout.fileBaseName)
                        if (fullRadar != null) rawWorkout.copy(radarTrafficSummary = fullRadar) else rawWorkout
                    } else {
                        rawWorkout
                    }
                    _initialWorkoutLoaded.postValue(workout)

                    addOrUpdateWorkout(workout)
                }
            }
        }
    }


    val exportStatusDataProvider = ExportStatusDataProvider(application)
    val orderedExportTypes = listOf(ExportType.FILE, ExportType.DROPBOX, ExportType.GOOGLE_DRIVE, ExportType.COMMUNITY)

    private val isListLoading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val deletedDuringLoadIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /**
     * Merges freshly streamed workout entities from local persistence into [_allWorkouts],
     * strictly excluding sessions deleted via [deleteWorkout] during loading and preserving
     * active in-memory transient fields (REQ-STB-018.2).
     */
    private fun emitMergedWorkouts(loadedWorkouts: List<WorkoutData>) {
        val deleted = deletedDuringLoadIds.toSet()
        _allWorkouts.update { currentMemoryList ->
            val memoryMap = currentMemoryList.associateBy { it.id }
            val mergedLoaded = loadedWorkouts
                .filterNot { it.id in deleted }
                .map { loaded ->
                    val existing = memoryMap[loaded.id]
                    if (existing != null) {
                        loaded.copy(
                            mapPolyline = if (loaded.mapPolyline.isEmpty()) existing.mapPolyline else loaded.mapPolyline,
                            encodedAltitudes = if (loaded.encodedAltitudes.isEmpty()) existing.encodedAltitudes else loaded.encodedAltitudes,
                            encodedDistances = if (loaded.encodedDistances.isEmpty()) existing.encodedDistances else loaded.encodedDistances,
                            extremaRows = if (loaded.extremaRows.isEmpty()) existing.extremaRows else loaded.extremaRows,
                            exportStatuses = if (loaded.exportStatuses.isEmpty()) existing.exportStatuses else loaded.exportStatuses
                        )
                    } else {
                        loaded
                    }
                }
            val loadedIds = mergedLoaded.map { it.id }.toSet()
            val unstreamed = currentMemoryList.filter { it.id !in deleted && it.id !in loadedIds }
            if (unstreamed.isEmpty()) {
                mergedLoaded
            } else {
                (unstreamed + mergedLoaded).sortedByDescending { it.headerData.startTimeS }
            }
        }
    }

    /**
     * Performs a progressive background scan of the entire workout history.
     *
     * Implementation:
     * 1. Acquires a cursor for all workouts sorted descending (newest first).
     * 2. Iterates through the cursor in chunks (100 sessions per batch) to maintain UI responsiveness.
     * 3. For each chunk, vectorized queries are used to fetch metadata (Strava logs, extrema).
     * 4. Batches are emitted into [allWorkouts] as they are ready, providing immediate feedback.
     */
    suspend fun loadAllWorkouts() {
        if (!isListLoading.compareAndSet(false, true)) {
            if (DEBUG) Log.d(TAG, "loadAllWorkouts: already in progress, skipping redundant call.")
            return
        }

        Log.i(TAG, "loadAllWorkouts: starting optimized progressive streaming load.")
        deletedDuringLoadIds.clear()
        try {
            withContext(Dispatchers.IO) {
                val cursor = summariesManager.getCursorForAllWorkouts()
                val allLoadedWorkouts = mutableListOf<WorkoutData>()
                
                cursor?.use { c ->
                    if (!c.moveToFirst()) return@withContext

                    val batchSize = 50
                    var processedCount = 0
                    val totalCount = c.count

                    while (!c.isAfterLast) {
                        // 1. Gather raw snapshots for the next chunk in a single forward-only pass (ATT-2309 / REQ-STB-013)
                        val snapshots = mutableListOf<WorkoutDataMapper.RawCursorSnapshot>()
                        var i = 0
                        while (i < batchSize && !c.isAfterLast) {
                            try {
                                val snapshot = mapper.readCursorSnapshot(c)
                                snapshots.add(snapshot)
                            } catch (e: Exception) {
                                Log.e(TAG, "loadAllWorkouts: error reading row at position ${c.position}, skipping", e)
                            }
                            c.moveToNext()
                            i++
                        }

                        if (snapshots.isEmpty()) {
                            continue
                        }

                        // 2. Fetch Metadata & Export Statuses for the chunk in O(1) batch queries (ATT-359/388/6038)
                        val chunkNames = snapshots.mapNotNull { it.fileBaseName }
                        val batchMetadata = batchMetadataLoader.loadForSnapshots(snapshots)
                        val exportRowsByFile = if (chunkNames.isNotEmpty()) {
                            try {
                                com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository
                                    .getInstance(application)
                                    .getExportStatusEntriesForWorkouts(chunkNames)
                            } catch (e: Exception) {
                                try {
                                    Log.w(TAG, "loadAllWorkouts: error batch-loading export status rows: ${e.message}")
                                } catch (_: Throwable) {
                                }
                                emptyMap()
                            }
                        } else {
                            emptyMap()
                        }

                        // 3. Map the chunk in memory without cursor seeking or N+1 DB fallbacks (ATT-2309 / ATT-6038)
                        for (snapshot in snapshots) {
                            try {
                                val workoutData = mapper.fromSnapshot(snapshot, batchMetadata)

                                val exportStatuses: MutableList<ExportStatusGroupData> = mutableListOf()
                                val baseName = workoutData.fileBaseName
                                if (baseName != null) {
                                    val preloadedRows = exportRowsByFile[baseName] ?: emptyList()
                                    for (type in orderedExportTypes) {
                                        try {
                                            val groupData = exportStatusDataProvider.createGroupDataFromEntries(type, preloadedRows)
                                            if (groupData.hasContent) exportStatuses.add(groupData)
                                        } catch (e: Exception) {
                                            Log.w(TAG, "loadAllWorkouts: error creating export status group data for type $type", e)
                                        }
                                    }
                                }

                                allLoadedWorkouts.add(workoutData.copy(exportStatuses = exportStatuses))
                                processedCount++
                            } catch (e: Exception) {
                                Log.e(TAG, "loadAllWorkouts: error mapping snapshot for workout ${snapshot.workoutId}, skipping", e)
                            }
                        }

                        // 4. PROGRESSIVE UI PUMP (ATT-346 Style)
                        // Emit updates to provide immediate feedback
                        if (processedCount <= 10 || processedCount % batchSize == 0 || processedCount == totalCount) {
                            Log.d(TAG, "Streaming batch to UI: $processedCount items.")
                            emitMergedWorkouts(allLoadedWorkouts)
                        }
                    }
                }
                // Unconditional terminal batch publication (REQ-STB-018.2)
                emitMergedWorkouts(allLoadedWorkouts)
                Log.i(TAG, "Load complete. Total workouts: ${allLoadedWorkouts.size}")
            }
        } finally {
            deletedDuringLoadIds.clear()
            isListLoading.set(false)
        }
    }

    // --- Public API for Direct Memory Updates (Avoids DB Read) ---

    /**
     * Replaces the entire polyline for a workout in memory.
     */
    fun setMapPolyline(workoutId: Long, polyline: String) {
        updateWorkoutInMemory(workoutId) { it.copy(mapPolyline = polyline) }
    }

    /**
     * Appends a new segment to an existing workout polyline in memory.
     */
    fun appendMapPolyline(workoutId: Long, polylineSuffix: String) {
        updateWorkoutInMemory(workoutId) { it.copy(mapPolyline = it.mapPolyline + polylineSuffix) }
    }

    /**
     * Replaces the altitude and distance streams for a workout in memory.
     */
    fun setElevationStreams(workoutId: Long, altitudes: String, distances: String) {
        updateWorkoutInMemory(workoutId) { it.copy(encodedAltitudes = altitudes, encodedDistances = distances) }
    }

    /**
     * Appends new data to existing altitude and distance streams in memory.
     */
    fun appendElevationStreams(workoutId: Long, altitudeSuffix: String, distanceSuffix: String) {
        updateWorkoutInMemory(workoutId) {
            it.copy(
                encodedAltitudes = it.encodedAltitudes + altitudeSuffix,
                encodedDistances = it.encodedDistances + distanceSuffix
            )
        }
    }

    /**
     * Updates the commute and trainer flags for a workout in memory.
     */
    fun setCommuteAndTrainer(workoutId: Long, commute: Boolean, trainer: Boolean) {
        val values = ContentValues().apply {
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.COMMUTE, commute)
            put(WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER, trainer)
        }
        updateWorkoutSummary(workoutId, values)
        updateWorkoutInMemory(workoutId) { it.copy(commute = commute, trainer = trainer) }
    }

    /**
     * Updates the display name of a workout in memory.
     */
    fun setWorkoutName(workoutId: Long, name: String) {
        updateWorkoutInMemory(workoutId) { it.copy(workoutName = name) }
    }

    /**
     * Updates the diagnostic recording errors payload for a workout in memory (REQ-TRK-053.3).
     */
    fun setRecordingErrors(workoutId: Long, recordingErrors: String?) {
        updateWorkoutInMemory(workoutId) { it.copy(recordingErrors = recordingErrors) }
    }

    /**
     * Clears diagnostic recording errors for a workout both in database and in memory (REQ-TRK-053.1, REQ-TRK-053.3).
     */
    suspend fun clearRecordingErrors(workoutId: Long) {
        withContext(Dispatchers.IO) {
            summariesManager.clearRecordingErrors(workoutId)
        }
        updateWorkoutInMemory(workoutId) { it.copy(recordingErrors = null) }
    }

    /**
     * Marks an old unfinished workout as finished in database and memory,
     * and rolls its metrics into historical period summaries (ATT-987 / REQ-UI-146).
     */
    fun markWorkoutFinished(workoutId: Long) {
        LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)
        launch {
            withContext(Dispatchers.IO) {
                runCatching { WorkoutPauseRepository.getInstance(application).closeOpenPausesForWorkout(workoutId) }
                summariesManager.setWorkoutFinished(workoutId)
            }
            updateWorkoutInMemory(workoutId) { current ->
                current.copy(finished = true)
            }
            _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
        }
    }

    /**
     * Updates a specific sensor peak (Extremum) for a workout in memory.
     *
     * Implementation: Updates both the flat [WorkoutData] fields and the specific
     * row in the [WorkoutData.extremaRows] list to ensure the UI reflects the change immediately.
     */
    /**
     * Updates an extrema value in SQLite and in the reactive in-memory [_allWorkouts] cache.
     */
    override fun updateExtremaValue(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double,
        position: LatLng?
    ) {
        summariesManager.updateExtremaValue(workoutId, sensorType, extremaType, value, position)
        updateExtremaValueInMemory(workoutId, sensorType, extremaType, value, position)
    }

    fun updateExtremaValue(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double,
        position: LatLng?,
        count: Int?
    ) {
        if (count != null) {
            summariesManager.updateExtremaValue(workoutId, sensorType, extremaType, value, position, count)
        } else {
            summariesManager.updateExtremaValue(workoutId, sensorType, extremaType, value, position)
        }
        updateExtremaValueInMemory(workoutId, sensorType, extremaType, value, position)
    }

    /**
     * Updates an extrema value purely in the reactive in-memory [_allWorkouts] cache without
     * performing synchronous SQLite I/O on the caller thread (used by 1-Hz [TrackerService] ticks,
     * whose DB writes are batched atomically in [recordLiveSample] on `mDbExecutor`).
     */
    @JvmOverloads
    fun updateExtremaValueInMemory(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double,
        position: LatLng? = null
    ) {
        val formattedValue = sensorType.myFormatter.format(value)
        updateWorkoutInMemory(workoutId) { workout ->
            var updated = workout

            // 1. Update specific raw fields
            when (sensorType) {
                SensorType.LINE_DISTANCE_m -> if (extremaType == ExtremaType.MAX) updated = updated.copy(maxDisplacement = value)
                SensorType.ALTITUDE -> {
                    when (extremaType) {
                        ExtremaType.MIN -> updated = updated.copy(minAltitude = value)
                        ExtremaType.MAX -> updated = updated.copy(maxAltitude = value)
                        else -> {}
                    }
                }
                else -> {}
            }

            // 2. Update the ExtremaDataRow in the list (language-independent SensorType match, lazy label fallback)
            val fallbackLabel by lazy { application.getString(sensorType.shortNameId) }
            val updatedRows = updated.extremaRows.map { row ->
                if (row.sensorType == sensorType || (row.sensorType == null && row.sensorLabel == fallbackLabel)) {
                    when (extremaType) {
                        ExtremaType.MIN -> row.copy(minValue = formattedValue, minLatLng = position ?: row.minLatLng)
                        ExtremaType.AVG -> row.copy(avgValue = formattedValue)
                        ExtremaType.MAX -> row.copy(maxValue = formattedValue, maxLatLng = position ?: row.maxLatLng)
                        else -> row
                    }
                } else row
            }
            updated.copy(extremaRows = updatedRows)
        }
    }

    /**
     * Updates the custom name and description for a specific lap (ATT-511).
     * Persists changes to LapsDatabaseManager on Dispatchers.IO and atomically
     * updates the in-memory cache so UI updates reactively without reloading.
     */
    suspend fun updateLapDetails(workoutId: Long, lapNr: Long, name: String?, description: String?) {
        withContext(Dispatchers.IO) {
            LapsDatabaseManager.getInstance(application).updateLapDetails(workoutId, lapNr, name, description)
        }
        updateWorkoutInMemory(workoutId) { current ->
            val updatedLaps = current.laps.map { lap ->
                if (lap.lapNr == lapNr) lap.copy(name = name, description = description) else lap
            }
            current.copy(laps = updatedLaps)
        }
    }

    /**
     * Splits a lap at the specified sample index in both WorkoutSamples.db and Laps.db (REQ-UI-449.3 / ATT-907).
     *
     * @param workoutId The ID of the workout.
     * @param splitSampleIndex The 0-based sample index within the full workout samples list where the split begins.
     * @return Result.success with updated List<LapData>, or Result.failure with descriptive error.
     */
    suspend fun splitLapAtSample(workoutId: Long, splitSampleIndex: Int): Result<List<LapData>> = withContext(Dispatchers.IO) {
        try {
            val baseFileName = summariesManager.getBaseFileName(workoutId)
                ?: return@withContext Result.failure(IllegalStateException("No baseFileName found for workout $workoutId"))
            if (!samplesManager.existsTable(baseFileName)) {
                return@withContext Result.failure(IllegalStateException("Samples table does not exist for $baseFileName"))
            }

            val samples = getCropSamplePoints(workoutId)
            if (samples.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No samples found for workout $workoutId"))
            }
            if (splitSampleIndex !in samples.indices) {
                return@withContext Result.failure(IndexOutOfBoundsException("Split index $splitSampleIndex out of bounds [0, ${samples.size})"))
            }

            val existingLaps = lapsDatabaseManager.getLaps(workoutId)
            val validation = com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator.validateSplit(
                samples = samples,
                splitSampleIndex = splitSampleIndex,
                existingLaps = existingLaps
            )
            if (!validation.isValid) {
                return@withContext Result.failure(IllegalArgumentException(validation.errorMessage ?: "Invalid split point"))
            }

            val splitPoint = samples[splitSampleIndex]

            // 1. Transactional update in WorkoutSamples.db: Increment LAP_NR for all rows >= splitPoint.rowId
            samplesManager.incrementLapNumbersFromSample(baseFileName, splitPoint.rowId)

            // 2. Map updated samples with new lap numbers
            val updatedSamples = samples.map { pt ->
                if (pt.index >= splitSampleIndex) pt.copy(lapNr = pt.lapNr + 1) else pt
            }

            // 3. Recalculate all laps
            val newLaps = com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator.recalculateLapsAfterSplit(
                workoutId = workoutId,
                existingLaps = existingLaps,
                updatedSamples = updatedSamples
            )

            // 4. Persist updated laps to Laps.db atomically
            lapsDatabaseManager.replaceCroppedLaps(workoutId, newLaps)

            // 5. Invalidate export cache
            try {
                val updatedWorkout = allWorkouts.value.find { it.id == workoutId }
                if (updatedWorkout != null) {
                    exportManager.exportWorkout(updatedWorkout)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Non-fatal export cache refresh exception after split lap: ${e.message}")
            }

            // 6. Refresh in-memory reactive state
            reloadWorkoutData(workoutId)

            Result.success(newLaps)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to split lap at sample index $splitSampleIndex for workout $workoutId", e)
            Result.failure(e)
        }
    }

    /**
     * Moves an existing boundary between [boundaryLapNr] (Lap k) and [boundaryLapNr] + 1 (Lap k+1)
     * to [newBoundarySampleIndex] (REQ-UI-450.4 / ATT-908).
     *
     * Atomically reassigns sample lap numbers in WorkoutSamples.db for the shifted range,
     * updates affected lap summaries in Laps.db via replaceCroppedLaps, invalidates export cache,
     * and refreshes in-memory workout data.
     */
    suspend fun moveLapBoundary(
        workoutId: Long,
        boundaryLapNr: Long,
        newBoundarySampleIndex: Int
    ): Result<List<LapData>> = withContext(Dispatchers.IO) {
        try {
            val baseFileName = summariesManager.getBaseFileName(workoutId)
                ?: return@withContext Result.failure(IllegalStateException("No base file name for workout $workoutId"))
            if (!samplesManager.existsTable(baseFileName)) {
                return@withContext Result.failure(IllegalStateException("Samples table does not exist for $baseFileName"))
            }

            val samples = getCropSamplePoints(workoutId)
            if (samples.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No samples for workout $workoutId"))
            }

            val existingLaps = lapsDatabaseManager.getLaps(workoutId)
            val validation = com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator.validateBoundaryMove(
                samples = samples,
                boundaryLapNr = boundaryLapNr,
                newBoundaryIndex = newBoundarySampleIndex,
                existingLaps = existingLaps
            )
            if (!validation.isValid) {
                return@withContext Result.failure(IllegalArgumentException(validation.errorMessage ?: "Invalid boundary position"))
            }

            val lapKPlus1Indices = samples.indices.filter { samples[it].lapNr == boundaryLapNr + 1L }
            if (lapKPlus1Indices.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Lap ${boundaryLapNr + 1} not found in samples"))
            }
            val currentBoundaryIndex = lapKPlus1Indices.first()
            val targetBoundaryIndex = validation.clampedSampleIndex

            if (targetBoundaryIndex != currentBoundaryIndex) {
                if (targetBoundaryIndex > currentBoundaryIndex) {
                    // Shifted forward: samples in [currentBoundaryIndex, targetBoundaryIndex - 1] move from lap k+1 to lap k
                    val startRowId = samples[currentBoundaryIndex].rowId
                    val endRowId = samples[targetBoundaryIndex - 1].rowId
                    samplesManager.updateLapNumberForSampleRange(baseFileName, startRowId, endRowId, boundaryLapNr)
                } else {
                    // Shifted backward: samples in [targetBoundaryIndex, currentBoundaryIndex - 1] move from lap k to lap k+1
                    val startRowId = samples[targetBoundaryIndex].rowId
                    val endRowId = samples[currentBoundaryIndex - 1].rowId
                    samplesManager.updateLapNumberForSampleRange(baseFileName, startRowId, endRowId, boundaryLapNr + 1L)
                }
            }

            // Recalculate laps
            val newLaps = com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator.recalculateLapsAfterBoundaryMove(
                workoutId = workoutId,
                existingLaps = existingLaps,
                samples = samples,
                boundaryLapNr = boundaryLapNr,
                newBoundarySampleIndex = targetBoundaryIndex
            )

            // Persist updated laps to Laps.db atomically
            lapsDatabaseManager.replaceCroppedLaps(workoutId, newLaps)

            // Invalidate export cache
            try {
                val updatedWorkout = allWorkouts.value.find { it.id == workoutId }
                if (updatedWorkout != null) {
                    exportManager.exportWorkout(updatedWorkout)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Non-fatal export cache refresh exception after move lap boundary: ${e.message}")
            }

            // Refresh in-memory reactive state
            reloadWorkoutData(workoutId)

            Result.success(newLaps)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to move lap boundary for lap $boundaryLapNr at index $newBoundarySampleIndex for workout $workoutId", e)
            Result.failure(e)
        }
    }

    /**
     * Deletes a lap boundary and merges the adjacent laps in both WorkoutSamples.db and Laps.db (REQ-UI-454.3 / ATT-5482).
     *
     * Removes the boundary between [removedBoundaryLapNr] (Lap k) and Lap k+1, merging them into Lap k,
     * decrementing LAP_NR for all subsequent samples in WorkoutSamples.db, recalculating contiguous 1..N-1
     * lap summaries, persisting to Laps.db via replaceCroppedLaps, invalidating export cache, and reloading WorkoutData.
     *
     * @param workoutId The ID of the workout.
     * @param removedBoundaryLapNr The 1-based lap number of the first lap in the merged pair (1 <= k < N).
     * @return Result.success with updated List<LapData>, or Result.failure with descriptive error.
     */
    suspend fun deleteLap(workoutId: Long, removedBoundaryLapNr: Long): Result<List<LapData>> = withContext(Dispatchers.IO) {
        try {
            val baseFileName = summariesManager.getBaseFileName(workoutId)
                ?: return@withContext Result.failure(IllegalStateException("No baseFileName found for workout $workoutId"))
            if (!samplesManager.existsTable(baseFileName)) {
                return@withContext Result.failure(IllegalStateException("Samples table does not exist for $baseFileName"))
            }

            val existingLaps = lapsDatabaseManager.getLaps(workoutId)
            if (existingLaps.size < 2) {
                return@withContext Result.failure(IllegalStateException("Cannot delete lap: workout must have at least 2 laps"))
            }
            if (removedBoundaryLapNr < 1L || removedBoundaryLapNr >= existingLaps.size.toLong()) {
                return@withContext Result.failure(IllegalArgumentException("Invalid boundary lap number $removedBoundaryLapNr for ${existingLaps.size} laps"))
            }

            // 1. Transactional update in WorkoutSamples.db: Decrement LAP_NR for all rows where LAP_NR > removedBoundaryLapNr
            samplesManager.decrementLapNumbersAbove(baseFileName, removedBoundaryLapNr)

            // 2. Recalculate all laps
            val newLaps = com.atrainingtracker.trainingtracker.domain.laps.LapSplitAndMoveCalculator.recalculateLapsAfterMerge(
                workoutId = workoutId,
                existingLaps = existingLaps,
                removedBoundaryLapNr = removedBoundaryLapNr
            )

            // 3. Persist updated laps to Laps.db atomically
            lapsDatabaseManager.replaceCroppedLaps(workoutId, newLaps)

            // 4. Invalidate export cache
            try {
                val updatedWorkout = allWorkouts.value.find { it.id == workoutId }
                if (updatedWorkout != null) {
                    exportManager.exportWorkout(updatedWorkout)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Non-fatal export cache refresh exception after delete lap: ${e.message}")
            }

            // 5. Refresh in-memory reactive state
            reloadWorkoutData(workoutId)

            Result.success(newLaps)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete lap boundary at lap $removedBoundaryLapNr for workout $workoutId", e)
            Result.failure(e)
        }
    }

    /**
     * Semantic alias for [deleteLap] (REQ-UI-454.3 / ATT-5482).
     */
    suspend fun mergeAdjacentLaps(workoutId: Long, removedBoundaryLapNr: Long): Result<List<LapData>> =
        deleteLap(workoutId, removedBoundaryLapNr)

    /**
     * Atomically updates a workout session in memory while handling potential race conditions.
     *
     * Implementation: If the workout is already cached, it applies the [block] transform purely in-place
     * with zero coroutine launches inside CAS (REQ-STB-018.3). If not, it fetches the session from the
     * database asynchronously outside CAS retry loops, ensuring pure functional invariants.
     */
    private fun updateWorkoutInMemory(workoutId: Long, block: (WorkoutData) -> WorkoutData) {
        val isCached = _allWorkouts.value.any { it.id == workoutId }
        if (isCached) {
            _allWorkouts.update { currentList ->
                val index = currentList.indexOfFirst { it.id == workoutId }
                if (index != -1) {
                    currentList.map { if (it.id == workoutId) block(it) else it }
                } else {
                    currentList
                }
            }
            return
        }

        // Workout is NOT in the list yet (e.g. background worker finished before UI load)
        launch(Dispatchers.IO) {
            summariesManager.getWorkoutCursor(workoutId).use { cursor ->
                if (cursor?.moveToFirst() == true) {
                    val freshWorkout = mapper.fromCursor(cursor)
                    val updatedWorkout = block(freshWorkout)

                    _allWorkouts.update { list ->
                        if (list.any { it.id == workoutId }) {
                            list.map { if (it.id == workoutId) updatedWorkout else it }
                        } else {
                            (list + updatedWorkout).sortedByDescending { it.headerData.startTimeS }
                        }
                    }
                }
            }
        }
    }

    /**
     * Adds a new workout to the memory cache or performs a surgical merge with an existing record.
     *
     * Implementation: To prevent overwriting real-time background data (like active tracks)
     * with stale database snapshots, this method performs a field-level merge of
     * transient metadata.
     */
    private fun addOrUpdateWorkout(workout: WorkoutData) {
        _allWorkouts.update { currentList ->
            val index = currentList.indexOfFirst { it.id == workout.id }
            if (index != -1) {
                // UPDATE & MERGE: Preserve background-calculated fields from memory
                currentList.map { existing ->
                    if (existing.id == workout.id) {
                        val mergedExtremaRows = workout.extremaRows.map { rowFromDb ->
                            val existingRow = existing.extremaRows.find {
                                if (rowFromDb.sensorType != null && it.sensorType != null) {
                                    it.sensorType == rowFromDb.sensorType
                                } else {
                                    it.sensorLabel == rowFromDb.sensorLabel
                                }
                            }
                            if (existingRow != null) {
                                rowFromDb.copy(
                                    minLatLng = if (rowFromDb.minLatLng == null) existingRow.minLatLng else rowFromDb.minLatLng,
                                    maxLatLng = if (rowFromDb.maxLatLng == null) existingRow.maxLatLng else rowFromDb.maxLatLng
                                )
                            } else {
                                rowFromDb
                            }
                        }

                        workout.copy(
                            mapPolyline = if (workout.mapPolyline.isEmpty()) existing.mapPolyline else workout.mapPolyline,
                            encodedAltitudes = if (workout.encodedAltitudes.isEmpty()) existing.encodedAltitudes else workout.encodedAltitudes,
                            encodedDistances = if (workout.encodedDistances.isEmpty()) existing.encodedDistances else workout.encodedDistances,
                            extremaRows = if (mergedExtremaRows.isEmpty()) existing.extremaRows else mergedExtremaRows,
                            exportStatuses = if (workout.exportStatuses.isEmpty()) existing.exportStatuses else workout.exportStatuses
                        )
                    } else existing
                }
            } else {
                // ADD: Append and re-sort
                (currentList + workout).sortedByDescending { it.headerData.startTimeS }
            }
        }
    }

    /**
     * Replaces a workout in the memory list with a fresh instance.
     */
    private fun updateWorkoutInList(workoutId: Long, updatedWorkout: WorkoutData) {
        if (com.atrainingtracker.BuildConfig.DEBUG) {
            val hasRoute = !updatedWorkout.mapPolyline.isNullOrEmpty()
            Log.d(TAG, "updateWorkoutInList: workoutId=$workoutId (${updatedWorkout.fileBaseName}), hasPolyline=$hasRoute, extremaRows: ${updatedWorkout.extremaRows}, exportStatuses: ${updatedWorkout.exportStatuses}")
        }
        _allWorkouts.update { currentList ->
            currentList.map {
                if (it.id == workoutId) updatedWorkout else it
            }
        }
    }

    /**
     * Dispatches an asynchronous reload of in-memory workout data for the specified workout ID (REQ-PER-034.3).
     */
    fun refreshWorkout(workoutId: Long) {
        recentHrvThresholdsCache.remove(workoutId)
        launch {
            reloadWorkoutData(workoutId)
        }
    }

    /**
     * Updates [WorkoutData.clusterName] in memory for all cached workouts linked to [clusterId]
     * while preserving user-defined [WorkoutData.workoutName] (REQ-PER-040.1).
     */
    fun onClusterRenamed(clusterId: Long, newName: String) {
        if (clusterId == -1L) return
        _allWorkouts.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == clusterId && workout.clusterName != newName) {
                    changed = true
                    workout.copy(clusterName = newName)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    /**
     * Clears [WorkoutData.clusterId] and [WorkoutData.clusterName] in memory for all cached workouts
     * previously linked to [clusterId] while preserving [WorkoutData.workoutName] (REQ-PER-040.1).
     */
    fun onClusterDeleted(clusterId: Long) {
        if (clusterId == -1L) return
        _allWorkouts.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == clusterId) {
                    changed = true
                    workout.copy(clusterId = -1L, clusterName = null)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    /**
     * Reassigns [WorkoutData.clusterId] and [WorkoutData.clusterName] in memory from [sourceId]
     * to [targetId] ([targetName]) while preserving [WorkoutData.workoutName] (REQ-PER-040.1).
     */
    fun onClusterMerged(sourceId: Long, targetId: Long, targetName: String) {
        if (targetId == -1L) return
        _allWorkouts.update { currentList ->
            var changed = false
            val updatedList = currentList.map { workout ->
                if (workout.clusterId == sourceId ||
                    (workout.clusterId == targetId && workout.clusterName != targetName)
                ) {
                    changed = true
                    workout.copy(clusterId = targetId, clusterName = targetName)
                } else {
                    workout
                }
            }
            if (changed) updatedList else currentList
        }
    }

    /**
     * Reloads in-memory [WorkoutData] entries from SQLite for every specified workout ID,
     * keeping [_allWorkouts] aligned after bulk reassignments such as cluster splits (REQ-PER-040.1).
     */
    suspend fun reloadWorkouts(workoutIds: Collection<Long>) {
        if (workoutIds.isEmpty()) return
        workoutIds.distinct().forEach { workoutId ->
            reloadWorkoutData(workoutId)
        }
    }

    /**
     * Public accessor to force a reload of a single workout from the database.
     *
     * Implementation: Uses a conflated reload pipeline (REQ-STB-018.1). If a reload for [workoutId]
     * is already active, concurrent reload requests are flagged as dirty rather than dropped,
     * guaranteeing a sequential re-query pass that catches trailing state transitions
     * (e.g. TRACKING_FINISHED_INTENT) and triggers lifecycle observers on finalization.
     *
     * @param workoutId The primary key of the session to reload.
     */
    suspend fun reloadWorkoutData(workoutId: Long) {
        reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = false)
    }

    private suspend fun reloadWorkoutDataInternal(workoutId: Long, notifyInitialLoaded: Boolean) {
        var shouldNotify = notifyInitialLoaded
        val shouldStart = synchronized(activeReloadWorkoutIds) {
            if (!activeReloadWorkoutIds.add(workoutId)) {
                dirtyReloadWorkoutIds.add(workoutId)
                if (notifyInitialLoaded) {
                    pendingNotifyInitialLoadedIds.add(workoutId)
                }
                false
            } else {
                if (pendingNotifyInitialLoadedIds.remove(workoutId)) {
                    shouldNotify = true
                }
                true
            }
        }
        if (!shouldStart) {
            if (DEBUG) Log.d(TAG, "reloadWorkoutData: workoutId=$workoutId already reloading, marked dirty for sequential pass")
            return
        }

        var released = false
        try {
            do {
                val notifyThisPass = synchronized(activeReloadWorkoutIds) {
                    val hadPending = pendingNotifyInitialLoadedIds.remove(workoutId)
                    val effective = shouldNotify || hadPending
                    shouldNotify = false
                    effective
                }
                if (DEBUG) Log.i(TAG, "reloadWorkoutData: executing pass for workoutId=$workoutId (notifyInitialLoaded=$notifyThisPass)")

                withContext(Dispatchers.IO) {
                    summariesManager.getWorkoutCursor(workoutId).use { cursor ->
                        if (cursor?.moveToFirst() == true) {
                            // Get the fresh data from the database.
                            val rawWorkoutData = mapper.fromCursor(cursor)
                            val freshWorkoutData = if (notifyThisPass && rawWorkoutData.radarTrafficSummary != null && !rawWorkoutData.fileBaseName.isNullOrBlank()) {
                                val fullRadar = getRadarTrafficSummary(rawWorkoutData.fileBaseName)
                                if (fullRadar != null) rawWorkoutData.copy(radarTrafficSummary = fullRadar) else rawWorkoutData
                            } else {
                                rawWorkoutData
                            }
                            
                            // --- SURGICAL PERIOD UPDATE (ATT-346) & CLUSTER UPDATE (ATT-354 / REQ-MIG-025) ---
                            val existing = _allWorkouts.value.find { it.id == workoutId }
                            val isLiveSessionFinish = (existing != null && !existing.finished) && freshWorkoutData.finished
                            val isNewImportOrFinish = (existing == null || !existing.finished) && freshWorkoutData.finished
                            
                            if (isNewImportOrFinish) {
                                extractAndPersistClimbsFromWorkout(workoutId)
                            }

                            if (isLiveSessionFinish && freshWorkoutData.clusterId != -1L) {
                                WorkoutClusterEngine.getInstance(application).onWorkoutFinished(application, freshWorkoutData.toClusterWorkoutSnapshot())
                            }

                            if (notifyThisPass) {
                                _initialWorkoutLoaded.postValue(freshWorkoutData)
                            }

                            addOrUpdateWorkout(freshWorkoutData)
                            if (isNewImportOrFinish) {
                                _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
                            }
                        }
                    }
                }
            } while (synchronized(activeReloadWorkoutIds) {
                if (dirtyReloadWorkoutIds.remove(workoutId)) {
                    if (pendingNotifyInitialLoadedIds.remove(workoutId)) {
                        shouldNotify = true
                    }
                    true
                } else if (pendingNotifyInitialLoadedIds.remove(workoutId)) {
                    shouldNotify = true
                    true
                } else {
                    activeReloadWorkoutIds.remove(workoutId)
                    released = true
                    false
                }
            })
        } finally {
            if (!released) {
                synchronized(activeReloadWorkoutIds) {
                    activeReloadWorkoutIds.remove(workoutId)
                    dirtyReloadWorkoutIds.remove(workoutId)
                    pendingNotifyInitialLoadedIds.remove(workoutId)
                }
            }
        }
    }

    /**
     * Extracts qualifying climbs from a finished or imported workout's track points
     * and persists them to Climbs.db with 50m spatial deduplication (REQ-MAP-064.1).
     * Refreshes LiveClimbsRepository to enable free-riding live ClimbPro.
     */
    suspend fun extractAndPersistClimbsFromWorkout(workoutId: Long): List<Long> =
        WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = application,
            workoutId = workoutId,
            refreshLiveClimbs = true
        ) { id -> getWorkoutTrackPoints(id, TrackType.BEST) }

    internal suspend fun extractAndPersistClimbsWithoutRefresh(workoutId: Long): List<Long> =
        WorkoutClimbIngestionCoordinator.extractAndPersistClimbs(
            context = application,
            workoutId = workoutId,
            refreshLiveClimbs = false
        ) { id -> getWorkoutTrackPoints(id, TrackType.BEST) }


    /**
     * Reads the authoritative latest [WorkoutData] directly from SQLite for deferred post-processing
     * export, bypassing conflated in-memory reload guards so both user-saved metadata and backfilled/
     * smoothed telemetry are guaranteed fresh (`REQ-TRK-091.2`, `ATT-9154`).
     */
    suspend fun loadFreshWorkoutForExport(workoutId: Long): WorkoutData? = withContext(Dispatchers.IO) {
        summariesManager.getWorkoutCursor(workoutId).use { cursor ->
            if (cursor?.moveToFirst() == true) {
                mapper.fromCursor(cursor)
            } else {
                null
            }
        }
    }

    /**
     * Saves the user-editable state of a WorkoutData object to the databases.
     *
     * Implementation: Performs a surgical database update and triggers a re-export of
     * the session data (or defers export cleanly while asynchronous post-workout processing
     * is active for [WorkoutData.id] per `REQ-TRK-091.2`). Additionally, it executes the
     * 'Learning Loop' to refine Workout Cluster centroids and identities based on the new user input.
     *
     * @param userEditedWorkout The modified session data to persist.
     */
    fun saveWorkout(userEditedWorkout: WorkoutData?) {
        saveWorkoutWithRaceResult(userEditedWorkout = userEditedWorkout)
    }

    /**
     * Atomically persists [userEditedWorkout] alongside optional `RaceResults` mutations
     * strictly before triggering deferred/immediate FIT export (`REQ-WKO-040.3`, `ATT-9026`).
     */
    fun saveWorkoutWithRaceResult(
        userEditedWorkout: WorkoutData?,
        raceResultToUpsert: RaceResult? = null,
        deleteRaceResult: Boolean = false
    ) {
        if (userEditedWorkout == null) return
        val workoutId = userEditedWorkout.id

        // Launch a coroutine in the IO dispatcher to perform database operations off the main thread.
        launch(Dispatchers.IO) {

            // 1. Update the Database first (strict happens-before edge for deferred export SQLite reload)
            summariesManager.updateWorkoutData(userEditedWorkout)
            if (deleteRaceResult) {
                deleteRaceResultForWorkout(workoutId)
            } else if (raceResultToUpsert != null) {
                upsertRaceResult(raceResultToUpsert)
            }

            // 2. Trigger export immediately unless async post-processing is still active (REQ-TRK-091.2)
            val deferredExport = PostProcessingExportDeferralBridge
                .deferExportIfPostProcessing(workoutId, userEditedWorkout.syncToHealthConnect)
            if (!deferredExport) {
                exportManager.exportWorkout(userEditedWorkout)
            }

            // --- LEARNING LOOP (SCRUM-44 / ATT-4862, REQ-SET-081) ---
            // Only update cluster learning (centroids / sport) if the workout is already assigned to a cluster (clusterId > 0).
            // Unclustered workouts ('Offen', clusterId <= 0) strictly remain unclustered regardless of custom workout name edits.
            // Cluster creation and assignment occur exclusively via explicit user actions in EditWorkoutClusterDialog.
            if (userEditedWorkout.clusterId > 0 && userEditedWorkout.startLatLng != null && userEditedWorkout.endLatLng != null && userEditedWorkout.maxDisplacementLatLng != null) {
                val finalName = userEditedWorkout.workoutName.replace(Regex(" #\\d+$"), "").trim()
                // Only learn names that aren't the default timestamp
                if (finalName.isNotEmpty() && finalName != userEditedWorkout.fileBaseName) {
                    val engine = com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.getInstance(application)
                    engine.learnFromWorkout(
                        userEditedWorkout.startLatLng,
                        userEditedWorkout.endLatLng,
                        userEditedWorkout.maxDisplacementLatLng,
                        userEditedWorkout.totalDistance,
                        finalName,
                        userEditedWorkout.sportId,
                        userEditedWorkout.clusterId
                    )
                }
            }

            // 3. Update memory surgically - perform the merge ATOMICALLY inside update
            Log.i(TAG, "update from saveWorkout")
            val oldWorkout = _allWorkouts.value.find { it.id == workoutId }
            _allWorkouts.update { currentList ->
                currentList.map { current ->
                    if (current.id == workoutId) {
                        current.copy(
                            workoutName = userEditedWorkout.workoutName,
                            sportId = userEditedWorkout.sportId,
                            sportName = userEditedWorkout.sportName,
                            bSportType = userEditedWorkout.bSportType,
                            equipmentId = userEditedWorkout.equipmentId,
                            equipmentName = userEditedWorkout.equipmentName,
                            clusterId = userEditedWorkout.clusterId,
                            clusterName = userEditedWorkout.clusterName,
                            description = userEditedWorkout.description,
                            goal = userEditedWorkout.goal,
                            method = userEditedWorkout.method,
                            rpe = userEditedWorkout.rpe,
                            feel = userEditedWorkout.feel,
                            commute = userEditedWorkout.commute,
                            trainer = userEditedWorkout.trainer,
                            race = userEditedWorkout.race,
                            epic = userEditedWorkout.epic,
                            excludeFromPrs = userEditedWorkout.excludeFromPrs,
                            source = current.source,
                            uploadToStrava = userEditedWorkout.uploadToStrava,
                            syncToHealthConnect = userEditedWorkout.syncToHealthConnect
                        )
                    } else current
                }
            }

            // --- SURGICAL UPDATES (ATT-346 / ATT-354) ---
            oldWorkout?.let { old ->
                if (old.sportId != userEditedWorkout.sportId) {
                    WorkoutClusterEngine.getInstance(application).onWorkoutSportChanged(userEditedWorkout.toClusterWorkoutSnapshot(), old.toClusterWorkoutSnapshot())
                }
            }

            if (userEditedWorkout.finished) {
                _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
            }
            saveFinishedEvent.postValue(Pair(workoutId, true))
        }
    }

    /**
     * Manually triggers a file export for a specific session.
     */
    suspend fun exportWorkoutTo(workoutId: Long, fileFormat: FileFormat) {
        withContext(Dispatchers.IO) {
            exportManager.exportWorkoutTo(workoutId, fileFormat)
        }
    }

    /**
     * Dismisses the Polar H10 retry sync banner for a workout, setting polarSyncPending to 0 (REQ-SET-106.4, ATT-7919).
     */
    fun dismissPolarSyncPending(workoutId: Long) {
        launch(Dispatchers.IO) {
            summariesManager.clearPolarSyncPending(workoutId)
            refreshWorkout(workoutId)
        }
    }

    /**
     * Deletes a workout session from the database and memory.
     *
     * Implementation: Triggers surgical cleanup for dependent modules (Periods, Clusters)
     * and posts granular progress updates for UI feedback.
     *
     * @param id The unique identifier of the workout to delete.
     */
    fun deleteWorkout(id: Long) {
        if (isListLoading.get()) {
            deletedDuringLoadIds.add(id)
        }
        launch(Dispatchers.IO) {
            // Resolve authoritative workout metadata *before* deleting it (in-memory first, SQLite fallback).
            val workout = _allWorkouts.value.find { it.id == id }
                ?: runCatching { getWorkoutDataDirect(id) }.getOrNull()
            val workoutName = workout?.headerData?.workoutName ?: "Workout ID: $id"

            // --- START PROGRESS ---
            _deletionProgress.postValue(DeletionProgress.InProgress(workoutName, id))

            var success = false
            val cascadeExecuted = java.util.concurrent.atomic.AtomicBoolean(false)
            pendingDeleteCascadeFlag.set(cascadeExecuted)
            try {
                // Perform the actual deletion in the database first
                success = deletionHelper.deleteWorkout(id)
                if (success && !cascadeExecuted.get()) {
                    // Fallback for injected test mocks of WorkoutDeletionHelper that bypass deleteWorkoutCascade.
                    deletionCoordinator.reconcileExternalDelete(id, workout)
                }
            } catch (e: Exception) {
                Log.e(TAG, "deleteWorkout: exception deleting workoutId=$id", e)
                success = false
            } finally {
                pendingDeleteCascadeFlag.remove()
                // REQ-STB-018.4 / Rule 74 (ATT-5565): Reset progress to Idle BEFORE posting
                // deleteFinishedEvent so observers awakened by the event never observe a stale InProgress state.
                _deletionProgress.postValue(DeletionProgress.Idle)
                deleteFinishedEvent.postValue(Pair(id, success))
            }
        }
    }


    /**
     * Bulk deletes all workouts older than the specified retention period.
     *
     * Implementation: Delegates to [WorkoutDeletionHelper] and provides a callback
     * to reactively update dependent modules and the UI list.
     *
     * @param daysToKeep Number of days of workout history to preserve.
     */
    suspend fun deleteOldWorkouts(daysToKeep: Int) {
        withContext(Dispatchers.IO) {
            val notificationManager = notificationManagerProvider?.invoke(application)
                ?: WorkoutDeletionNotificationManager(application)
            try {
                // The callback invoked inside the helper to update UI progress.
                val progressCallback = WorkoutDeletionHelper.DeletionProgressCallback { current, total, workoutId ->
                    val workout = allWorkouts.value.find { it.id == workoutId }
                    val workoutName = workout?.headerData?.workoutName ?: "Workout ID: $workoutId"
                    _deletionProgress.postValue(DeletionProgress.Deleting(current, total, workoutName, workoutId))
                    notificationManager.showProgressNotification(current, total, workoutName)
                }

                val success = deletionHelper.deleteOldWorkouts(daysToKeep, progressCallback)

                // After deleting, reload workouts and resynchronize downstream analytical caches (REQ-DAT-011, REQ-UI-427.4).
                if (success) {
                    withContext(NonCancellable) {
                        _deletionProgress.postValue(DeletionProgress.Resyncing)
                        notificationManager.showResyncNotification()

                        loadAllWorkouts()
                        WorkoutClusterRepository.getInstance(application).refreshClusters(forceShowProgress = false, forceCheckIntegrity = true)
                        WorkoutClusterEngine.getInstance(application).enrichAllClusterMetadata(application)
                    }
                }
            } finally {
                // Reset the state to Idle when done or if an error occurs.
                _deletionProgress.postValue(DeletionProgress.Idle)
                notificationManager.cancelNotification()
            }
        }
    }

    /**
     * Converts a workout's path into a permanent Route record.
     *
     * Implementation: Fetches the high-fidelity track points and creates a new
     * [RouteSummary] entry in the Routes database.
     *
     * @param workout The source session data.
     * @return The unique ID of the newly created route.
     */
    suspend fun saveAsRoute(workout: WorkoutData): Long? = withContext(Dispatchers.IO) {
        val points = getWorkoutTrackPoints(workout.id, TrackType.BEST)
        if (points.isEmpty()) return@withContext null

        val routeSummary = RouteSummary(
            id = 0, // Auto-increment
            externalId = workout.fileBaseName ?: "",
            name = workout.workoutName,
            description = workout.description ?: "",
            isSelected = false,
            distance = workout.totalDistance,
            elevationGain = workout.ascentMeters.toDouble(),
            bSportType = workout.bSportType,
            source = RouteSource.WORKOUT
        )

        val routesRepo = RoutesRepository.getInstance(application)
        routesRepo.insertRoute(routeSummary, points)
    }

    /**
     * Manually assigns a Workout Cluster to a specific session.
     *
     * Implementation: Updates the database link and triggers a full identity
     * re-evaluation to propagate inferred sport and gear settings.
     *
     * @param workoutId Target workout session.
     * @param clusterId Target route family (cluster).
     */
    fun assignClusterToWorkout(workoutId: Long, clusterId: Long) {
        launch(Dispatchers.IO) {
            WorkoutClusterEngine.getInstance(application)
                .assignClusterToWorkout(application, workoutId, clusterId, forceIdentity = true)
            WorkoutClusterRepository.getInstance(application).refreshClusters()

            // Single coalesced DB reload updating both _allWorkouts and _initialWorkoutLoaded (ATT-8128)
            reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = true)
        }
    }

    /**
     * Unassigns the workout from its cluster, decrementing the cluster's hit count (REQ-SET-059).
     */
    fun unassignClusterFromWorkout(workoutId: Long): Job = launch(Dispatchers.IO) {
        WorkoutClusterEngine.getInstance(application)
            .unassignClusterFromWorkout(application, workoutId)

        WorkoutClusterRepository.getInstance(application).refreshClusters()

        reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = true)
    }

    /**
     * Creates a new cluster from the workout's spatial fingerprint and assigns the workout to it (REQ-SET-059, REQ-SET-072).
     */
    fun createNewClusterFromWorkout(
        workout: WorkoutData,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ) {
        launch(Dispatchers.IO) {
            WorkoutClusterEngine.getInstance(application)
                .createNewClusterFromWorkout(application, workout.toClusterWorkoutSnapshot(), customName, hasCounter, customWorkoutName)
            WorkoutClusterRepository.getInstance(application).refreshClusters()

            reloadWorkoutDataInternal(workout.id, notifyInitialLoaded = true)
        }
    }

    /**
     * Creates a new cluster from raw workout metadata and assigns the workout to it (REQ-SET-059, REQ-SET-072).
     */
    fun createNewClusterFromWorkout(
        workoutId: Long,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ) {
        launch(Dispatchers.IO) {
            WorkoutClusterEngine.getInstance(application)
                .createNewClusterFromWorkout(application, workoutId, customName, hasCounter, customWorkoutName)
            WorkoutClusterRepository.getInstance(application).refreshClusters()

            reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = true)
        }
    }

    /**
     * Resolves historical workout sessions within [windowDays] having valid HRV DFA a1 and Power telemetry,
     * computing their HRVT2 anaerobic power estimates for multi-session consensus evaluation (REQ-PER-037.3).
     */
    suspend fun getRecentHrvSessionThresholds(
        currentWorkoutId: Long,
        referenceTimestampMs: Long = System.currentTimeMillis(),
        windowDays: Int = 30
    ): List<HrvSessionThreshold> = withContext(Dispatchers.IO) {
        val cutoffMs = referenceTimestampMs - windowDays * 24L * 3600L * 1000L
        val cutoffS = cutoffMs / 1000L
        val refS = referenceTimestampMs / 1000L
        val candidateWorkouts = allWorkouts.value.filter {
            it.id != currentWorkoutId && it.startTimeS in cutoffS..refS && it.finished
        }
        val results = mutableListOf<HrvSessionThreshold>()
        for (workout in candidateWorkouts) {
            val cached = recentHrvThresholdsCache.get(workout.id)
            if (cached != null) {
                results.add(cached)
                continue
            }
            val points = getWorkoutTelemetryPoints(workout.id)
            if (points.isNotEmpty() && points.any { it.hrvDfaA1 != null }) {
                var hrvt2Watts: Int? = null
                var powerConfidence = ThresholdConfidence.LOW
                if (points.any { it.power != null && it.power > 0 }) {
                    val est = HrvThresholdEstimator.estimateThresholds(
                        points = points,
                        mode = HrvScatterIntensityMode.POWER,
                        protocolType = HrvProtocolType.FREE_WORKOUT
                    )
                    hrvt2Watts = est.hrvt2.intensity?.roundToInt()
                    powerConfidence = est.hrvt2.confidence
                }
                var hrvt1Bpm: Int? = null
                var hrvt2Bpm: Int? = null
                var hrConfidence = ThresholdConfidence.LOW
                if (points.any { it.hr != null && it.hr > 0 }) {
                    val estHr = HrvThresholdEstimator.estimateThresholds(
                        points = points,
                        mode = HrvScatterIntensityMode.HEART_RATE,
                        protocolType = HrvProtocolType.FREE_WORKOUT
                    )
                    hrvt1Bpm = estHr.hrvt1.intensity?.roundToInt()
                    hrvt2Bpm = estHr.hrvt2.intensity?.roundToInt()
                    hrConfidence = estHr.overallConfidence
                }
                if (hrvt2Watts != null || (hrvt1Bpm != null && hrvt2Bpm != null)) {
                    val session = HrvSessionThreshold(
                        workoutId = workout.id,
                        timestampEpochMs = workout.startTimeS * 1000L,
                        hrvt2Watts = hrvt2Watts,
                        confidence = powerConfidence,
                        hrvt1Bpm = hrvt1Bpm,
                        hrvt2Bpm = hrvt2Bpm,
                        hrConfidence = hrConfidence
                    )
                    recentHrvThresholdsCache.put(workout.id, session)
                    results.add(session)
                }
            }
        }
        results
    }

    /**
     * Evaluates whether a workout's beat-to-beat RR stream exhibited smoothed or quantized sensor artifacts
     * (REQ-TRK-068.4).
     */
    suspend fun isWorkoutHrvSmoothed(workoutId: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            val rrRepository = WorkoutRrRepository.getInstance(application)
            val intervals = rrRepository.getIntervalsForWorkout(workoutId)
            if (intervals.isEmpty() || intervals.size < 10) return@withContext false
            val beats = intervals.map { interval ->
                com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat(
                    beatTimestampMs = interval.beatTimestampMs,
                    rawRrMs = interval.rrMs.toDouble(),
                    correctedRrMs = interval.rrMs.toDouble(),
                    artifactFlag = interval.artifactFlag,
                    isArtifact = interval.artifactFlag != com.atrainingtracker.banalservice.devices.RrBeatEvent.ARTIFACT_NORMAL
                )
            }
            val quality = com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer.analyzeSignalQuality(beats)
            quality.status == com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.SMOOTHED_STREAM ||
                quality.status == com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
        } catch (e: Exception) {
            Log.w(TAG, "Error evaluating HRV signal quality for workout $workoutId", e)
            false
        }
    }

    fun getAthleteMmpBenchmarks(window: com.atrainingtracker.trainingtracker.database.MmpTimeWindow, nowMs: Long = System.currentTimeMillis()): List<com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark> =
        com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmarkQueries.queryBenchmarks(summariesManager.database, window, nowMs)
    fun getAthleteMmpDensityGrid(window: com.atrainingtracker.trainingtracker.database.MmpTimeWindow, nowMs: Long = System.currentTimeMillis()): com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid = com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmarkQueries.queryDensityGrid(summariesManager.database, window, nowMs)
}
