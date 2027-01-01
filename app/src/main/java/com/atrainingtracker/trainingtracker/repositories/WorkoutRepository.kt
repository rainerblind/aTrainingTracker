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

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.SQLException
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.collection.LruCache
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.database.BatchedClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.CardioPowerTrendSample
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutCandidateDto
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.database.MmpTimeWindow
import com.atrainingtracker.trainingtracker.database.SummariesManagerClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepositoryDao
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.EncodedStreams
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.ExtremaRecord
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesRepositoryDao
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRepositoryPort
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRepositoryRegistry
import com.atrainingtracker.trainingtracker.domain.crop.CropCoordinator
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutTimestampParser
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.tracker.model.AltitudeStatsSnapshot
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.tracker.model.ResumedWorkoutState
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.tracker.model.TrackerBroadcastContracts
import com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.PowerSpeedHrSamples
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.SampleConsumer
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDuplicateMetadata
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutExportHeader
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSummaryUpdateData
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityResult
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutDeletionNotificationManager
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TelemetrySourceSeries
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.zones.HrvSessionThreshold
import com.atrainingtracker.util.LifecycleUtils
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin reactive facade and singleton hub for workout history (`REQ-DAT-057.1`, `.2`, `.3`).
 *
 * Delegates all domain/persistence workflows to cohesive collaborators backed by `database/` DAOs
 * with zero raw SQLite/Cursor/PreferenceManager backdoors.
 */
@Suppress("TooManyFunctions")
class WorkoutRepository @JvmOverloads @VisibleForTesting internal constructor(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : CoroutineScope,
    BatchedClusterWorkoutDataPort by SummariesManagerClusterWorkoutDataPort(context),
    HrvPostWorkoutRepositoryPort {

    private constructor(application: Application) : this(application as Context)

    private val application get() = context

    fun interface LiveSampleFailureCallback {
        fun onFailure(message: String, exception: Exception?)
    }

    /** DTO containing consolidated telemetry tracks, zone distributions, and multi-sensor overlays. */
    data class WorkoutDetailTelemetry @JvmOverloads constructor(
        val tracks: Map<TrackType, List<PathPoint>>,
        val hrZoneDistribution: ZoneDistributionData?,
        val powerZoneDistribution: ZoneDistributionData?,
        val hrThresholds: HeartRateZoneThresholds? = null,
        val powerThresholds: PowerZoneThresholds? = null,
        val gradeZoneDistribution: ZoneDistributionData? = null,
        val multiSensorOverlays: Map<TelemetryMetricType, List<TelemetrySourceSeries>> = emptyMap(),
        val activityCarriageTimeline: ActivityCarriageTimeline? = null,
        val hrvTelemetryPath: List<PathPoint> = emptyList(),
        val hrvDurabilityResult: HrvDurabilityResult? = null,
        val singleSourceNames: Map<TelemetryMetricType, String> = emptyMap()
    )

    companion object {
        private val TAG = WorkoutRepository::class.java.simpleName
        private val DEBUG = TrainingApplication.getDebug(true)

        const val PREF_CLIMBS_WORKOUT_BACKFILL_V1 = "climbs_workout_backfill_v1"
        const val PREF_CLIMBS_WORKOUT_CLEANUP_V2 = "climbs_workout_cleanup_v2"
        const val PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3 = "climbs_workout_deduplication_v3"
        const val MIN_FREE_STORAGE_MB: Long = 50L
        internal const val MAX_OVERLAY_POINTS = WorkoutMultiSourceSampleDiscovery.MAX_OVERLAY_POINTS
        internal const val HRV_THRESHOLD_CACHE_SIZE = 64
        private const val MILLIS_PER_SECOND = 1000L
        private const val RESET_JOIN_TIMEOUT_MS = 1_500L
        private const val MUTATION_EVENT_BUFFER_CAPACITY = 64
        private const val DEFAULT_CARDIO_BACKFILL_LIMIT = 20
        private const val DEFAULT_HRV_WINDOW_DAYS = 30
        private const val DEFAULT_CLOSE_PASS_M = 1.5f

        @JvmStatic val cropMutex get() = CropCoordinator.mutex
        @Volatile private var INSTANCE: WorkoutRepository? = null

        init { PersistencePortBootstrap.registerWorkoutPorts() }

        @JvmStatic
        fun getInstance(application: Application): WorkoutRepository = getInstance(application as Context)

        @JvmStatic
        fun getInstance(context: Context): WorkoutRepository = INSTANCE ?: synchronized(this) {
            INSTANCE ?: run {
                val appContext = runCatching { context.applicationContext ?: context }.getOrDefault(context)
                WorkoutRepository(appContext).also { INSTANCE = it }
            }
        }

        @VisibleForTesting
        fun resetForTesting(newInstance: WorkoutRepository? = null) {
            val prev = synchronized(this) { INSTANCE.also { INSTANCE = newInstance } }
            ClusterWorkoutDataPortRegistry.setTestOverride(newInstance)
            HrvPostWorkoutRepositoryRegistry.setTestOverride(newInstance)
            if (prev == null || prev === newInstance) return
            runCatching { prev.recentHrvThresholdsCache.evictAll() }
            runCatching {
                prev.job.cancel()
                runBlocking { withTimeoutOrNull(RESET_JOIN_TIMEOUT_MS) { prev.job.join() } }
            }
            runCatching { prev.unregisterReceivers() }
        }

        fun discoverNamedSourceColumns(
            existingColumns: Collection<String>,
            sensorType: SensorType
        ): List<Pair<String, String>> =
            WorkoutMultiSourceSampleDiscovery.discoverNamedSourceColumns(existingColumns, sensorType)

        fun discoverMultiSourceOverlayColumns(
            existingColumns: Collection<String>
        ): Map<TelemetryMetricType, List<Pair<String, String>>> =
            WorkoutMultiSourceSampleDiscovery.discoverMultiSourceOverlayColumns(existingColumns)

        @JvmStatic
        internal fun parseTimestampOffset(timeStr: String?, initialEpochSec: Long?): Pair<Long?, Long?> {
            val epochMs = timeStr?.takeIf { it.isNotBlank() }?.let(WorkoutTimestampParser::parseIsoToEpochMillis)
            return if (epochMs == null) {
                Pair(null, initialEpochSec)
            } else {
                val epoch = Math.floorDiv(epochMs, MILLIS_PER_SECOND)
                val anchor = initialEpochSec ?: epoch
                Pair((epoch - anchor).coerceAtLeast(0L), anchor)
            }
        }

        @JvmStatic internal fun quoteSqlIdentifier(col: String): String = "\"${col.replace("\"", "\"\"")}\""
        const val COLUMN_FILE_BASE_NAME: String = WorkoutSummaries.FILE_BASE_NAME
        @JvmStatic fun isSampleMetadataColumn(columnName: String?): Boolean =
            WorkoutSamplesRepositoryDao.isMetadataColumn(columnName)
        @JvmStatic fun getSamplesTableName(baseFileName: String): String =
            WorkoutSamplesDatabaseManager.getTableName(baseFileName)
    }

    private val job = SupervisorJob()
    override val coroutineContext = defaultDispatcher + job

    @VisibleForTesting internal var deletionHelperInstance: WorkoutDeletionHelper? = null
    internal fun resolveDeletionHelper(): WorkoutDeletionHelper =
        deletionHelperInstance ?: WorkoutDeletionHelper(application)

    private val summariesManager get() = WorkoutSummariesDatabaseManager.getInstance(application)
    private val samplesManager get() = WorkoutSamplesDatabaseManager.getInstance(application)
    private val equipmentDbHelper get() = EquipmentDbHelper.getInstance(application)
    private val sportTypeDatabaseManager get() = SportTypeDatabaseManager.getInstance(application)
    private val exportManager get() = ExportManager(application)
    private val stravaUploadDbHelper get() = StravaUploadDbHelper.getInstance(application)
    private val lapsDatabaseManager get() = LapsDatabaseManager.getInstance(application)
    private val summariesDao by lazy { WorkoutSummariesRepositoryDao { summariesManager } }
    private val samplesDao by lazy { WorkoutSamplesRepositoryDao { samplesManager } }
    private val activeCascadeTrackers = ConcurrentHashMap<Long, AtomicBoolean>()

    val exportStatusDataProvider = ExportStatusDataProvider(application)
    val orderedExportTypes = listOf(ExportType.FILE, ExportType.DROPBOX, ExportType.GOOGLE_DRIVE, ExportType.COMMUNITY)

    private val _allWorkouts = MutableStateFlow<List<WorkoutData>>(emptyList())
    val allWorkouts: StateFlow<List<WorkoutData>> = _allWorkouts.asStateFlow()
    private val _workoutMutationEvents = MutableSharedFlow<WorkoutMutationEvent>(
        replay = 0,
        extraBufferCapacity = MUTATION_EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val workoutMutationEvents: SharedFlow<WorkoutMutationEvent> = _workoutMutationEvents.asSharedFlow()

    private val activeReloadWorkoutIds = ConcurrentHashMap.newKeySet<Long>()
    private val dirtyReloadWorkoutIds = ConcurrentHashMap.newKeySet<Long>()
    private val pendingNotifyInitialLoadedIds = mutableSetOf<Long>()
    private val isListLoading = AtomicBoolean(false)
    private val deletedDuringLoadIds = ConcurrentHashMap.newKeySet<Long>()
    internal val ineligibleCardioPowerWorkoutIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val recentHrvThresholdsCache = LruCache<Long, HrvSessionThreshold>(HRV_THRESHOLD_CACHE_SIZE)
    @VisibleForTesting internal fun getHrvThresholdsCacheSize(): Int = recentHrvThresholdsCache.size()

    private val _initialWorkoutLoaded = SingleLiveEvent<WorkoutData>()
    val initialWorkoutLoaded: LiveData<WorkoutData> = _initialWorkoutLoaded
    private val _deletionProgress = MutableLiveData<DeletionProgress>(DeletionProgress.Idle)
    val deletionProgress: LiveData<DeletionProgress> = _deletionProgress
    @VisibleForTesting var notificationManagerProvider: ((Context) -> WorkoutDeletionNotificationManager)? = null
    val saveFinishedEvent = SingleLiveEvent<Pair<Long, Boolean>>()
    val deleteFinishedEvent = SingleLiveEvent<Pair<Long, Boolean>>()

    private val batchMetadataLoader by lazy {
        BatchMetadataLoader(
            application,
            { summariesManager },
            { sportTypeDatabaseManager },
            { equipmentDbHelper },
            { stravaUploadDbHelper }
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

    @Volatile
    private var _collaborators: WorkoutRepositoryCollaborators? = null
    @Volatile
    private var _collaboratorsOwner: WorkoutRepository? = null

    private val collaborators: WorkoutRepositoryCollaborators
        get() {
            val cached = _collaborators
            if (cached != null && _collaboratorsOwner === this) return cached
            return synchronized(this) {
                val existing = _collaborators
                if (existing != null && _collaboratorsOwner === this) {
                    existing
                } else {
                    buildCollaborators().also {
                        _collaborators = it
                        _collaboratorsOwner = this
                    }
                }
            }
        }

    private fun buildCollaborators(): WorkoutRepositoryCollaborators =
        WorkoutRepositoryCollaborators(
            repo = this,
            application = application,
            ioDispatcher = ioDispatcher,
            summariesDao = summariesDao,
            samplesDao = samplesDao,
            managers = WorkoutRepositoryManagers(
                { summariesManager },
                { samplesManager },
                { lapsDatabaseManager },
                { exportManager },
                { stravaUploadDbHelper },
                { RaceResultsStore { summariesManager } },
                { mapper },
                { batchMetadataLoader }
            ),
            state = WorkoutCacheHandles(
                _allWorkouts,
                _initialWorkoutLoaded,
                _deletionProgress,
                saveFinishedEvent,
                deleteFinishedEvent,
                isListLoading,
                deletedDuringLoadIds,
                activeReloadWorkoutIds,
                dirtyReloadWorkoutIds,
                pendingNotifyInitialLoadedIds,
                activeCascadeTrackers
            ),
            recentHrvThresholdsCache = recentHrvThresholdsCache,
            emitMutationEvent = { _workoutMutationEvents.tryEmit(it) }
        )

    private val workoutUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val workoutId = intent.getLongExtra(TrackerBroadcastContracts.WORKOUT_ID, -1L)
            val isUpdate = intent.action == TrackerBroadcastContracts.WORKOUT_UPDATED_INTENT ||
                intent.action == TrackerBroadcastContracts.TRACKING_FINISHED_INTENT
            if (workoutId != -1L && isUpdate) {
                if (DEBUG) Log.d(TAG, "Workout update broadcast received for workoutId=$workoutId. Reloading.")
                launch { reloadWorkoutData(workoutId) }
            }
        }
    }

    private val exportStatusUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.getStringExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME)?.let { fileName ->
                if (DEBUG) Log.d(TAG, "Export status changed for $fileName. Reloading statuses in memory.")
                reloadExportStatusesFor(fileName)
            }
        }
    }

    internal fun unregisterReceivers() {
        LifecycleUtils.safeUnregisterLocalReceiver(application, workoutUpdateReceiver, TAG)
        LifecycleUtils.safeUnregisterReceiver(application, exportStatusUpdateReceiver, TAG)
    }

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(TrackerBroadcastContracts.WORKOUT_UPDATED_INTENT)
                addAction(TrackerBroadcastContracts.TRACKING_FINISHED_INTENT)
            }
            LocalBroadcastManager.getInstance(application).registerReceiver(workoutUpdateReceiver, filter)
        }
        runCatching {
            val exportFilter = IntentFilter(ExportStatusChangedBroadcaster.EXPORT_STATUS_CHANGED_INTENT)
            ContextCompat.registerReceiver(
                application,
                exportStatusUpdateReceiver,
                exportFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        runCatching {
            reconcilePendingCropRecovery()
            triggerHistoricalClimbBackfillIfPending()
            if (DEBUG) Log.d(TAG, "WorkoutRepository initialized and receivers registered.")
        }
    }

    // --- Port Overrides & Direct Manager Facade ---

    override suspend fun getBestOrTelemetryTrackPoints(workoutId: Long): List<PathPoint> =
        getWorkoutTrackPoints(workoutId, TrackType.BEST).ifEmpty { getWorkoutTelemetryPoints(workoutId) }
    fun getExtremaValue(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType): Double? =
        summariesManager.getExtremaValue(workoutId, sensorType, extremaType)
    fun getBaseFileName(workoutId: Long): String? = summariesManager.getBaseFileName(workoutId)
    fun getOldWorkouts(daysToKeep: Int): List<Long> = summariesManager.getOldWorkouts(daysToKeep)
    fun getFinishedWorkoutCount(): Int = summariesManager.finishedWorkoutCount
    suspend fun hasWorkoutOnDate(localDate: LocalDate): Boolean =
        withContext(ioDispatcher) { summariesManager.hasWorkoutOnDate(localDate) }
    fun getWorkoutTrainingLoadRecords(): List<WorkoutTrainingLoadSample> = summariesManager.workoutTrainingLoadRecords
    fun getCardioPowerDynamicsFitnessTrendSamples(minR2: Double): List<CardioPowerTrendSample> =
        summariesManager.getCardioPowerDynamicsFitnessTrendSamples(minR2)
    val allWorkoutStartLocations: List<LatLng> get() = summariesManager.allWorkoutStartLocations
    fun deleteWorkoutSummary(workoutId: Long): Boolean {
        recentHrvThresholdsCache.remove(workoutId)
        if (isListLoading.get()) deletedDuringLoadIds.add(workoutId)
        return summariesManager.deleteWorkout(workoutId)
    }
    fun deleteWorkoutLaps(workoutId: Long) = lapsDatabaseManager.deleteWorkout(workoutId)
    fun deleteWorkoutSamples(fileBaseName: String) = samplesManager.deleteWorkout(fileBaseName)
    fun createSamplesTable(baseFileName: String, sensorTypes: List<SensorType> = SensorType.values().toList()) =
        samplesManager.createNewTable(baseFileName, sensorTypes)
    fun existsSamplesTable(baseFileName: String): Boolean = samplesManager.existsTable(baseFileName)
    fun applyAltitudeDriftCorrection(
        samplesTable: String,
        altitudeCorrection: Double,
        prevCalTimeMs: Long,
        currentCalTimeMs: Long,
        sessionEpochStartTimeMs: Long = -1L
    ): Int = samplesManager.applyAltitudeDriftCorrection(
        samplesTable, altitudeCorrection, prevCalTimeMs, currentCalTimeMs, sessionEpochStartTimeMs
    )
    fun shiftAltitudeData(workoutId: Long, altitudeCorrection: Double, prevCalTimeMs: Long, currentCalTimeMs: Long) =
        summariesManager.shiftAltitudeData(workoutId, altitudeCorrection, prevCalTimeMs, currentCalTimeMs)
    fun syncAltitudeSummaryFromSession(
        workoutId: Long,
        sampledAltitudes: List<Double>?,
        ascent: Double,
        descent: Double,
        altStats: AltitudeStatsSnapshot?
    ) = summariesManager.syncAltitudeSummaryFromSession(workoutId, sampledAltitudes, ascent, descent, altStats)
    fun getEncodedStreams(workoutId: Long): EncodedStreams? =
        summariesManager.getEncodedStreams(workoutId)
    fun getExtremaForWorkouts(workoutIds: List<Long>): List<ExtremaRecord> =
        summariesManager.getExtremaForWorkouts(workoutIds)
    fun saveAccumulatedSensorTypes(workoutId: Long, sensorTypes: Set<SensorType>) =
        summariesManager.saveAccumulatedSensorTypes(workoutId, sensorTypes)
    fun addAccumulatedSensorTypes(workoutId: Long, sensorTypes: Set<SensorType>) =
        summariesManager.saveAccumulatedSensorTypes(
            workoutId,
            summariesManager.getAccumulatedSensorTypes(workoutId) + sensorTypes
        )
    fun getAccumulatedSensorTypes(workoutId: Long): Set<SensorType> =
        summariesManager.getAccumulatedSensorTypes(workoutId)
    fun updateMapAndStreams(workoutId: Long, polyline: String?, altitudeStream: String?, distanceStream: String?) {
        summariesManager.updateMapAndStreams(workoutId, polyline, altitudeStream, distanceStream)
        if (!polyline.isNullOrEmpty()) setMapPolyline(workoutId, polyline)
        if (!altitudeStream.isNullOrEmpty() && !distanceStream.isNullOrEmpty()) {
            setElevationStreams(workoutId, altitudeStream, distanceStream)
        }
    }
    fun updateWorkoutClusterId(workoutId: Long, clusterId: Long) {
        val values = ContentValues().apply { put(WorkoutSummaries.CLUSTER_ID, clusterId) }
        updateWorkoutSummary(workoutId, values)
        updateWorkoutInMemoryInternal(workoutId) { it.copy(clusterId = clusterId) }
    }
    fun setWorkoutClusterId(workoutId: Long, clusterId: Long) = updateWorkoutClusterId(workoutId, clusterId)
    fun updateRecordingErrors(workoutId: Long, errorJson: String?) {
        if (errorJson != null) summariesManager.updateRecordingErrors(workoutId, errorJson)
        setRecordingErrors(workoutId, errorJson)
    }
    fun hasUnfinishedWorkout(): Boolean = summariesManager.hasUnfinishedWorkout()
    /** Discards or finishes stale unfinished workouts, excluding any active recording (REQ-UI-507.5, REQ-STB-064.1). */
    fun discardOrFinishUnfinishedWorkout(): Int {
        val activeId = if (TrainingApplication.isTracking()) {
            LiveWorkoutCardStateStore.Default.snapshot.value?.workoutId?.takeIf { it > 0L }
        } else {
            null
        }
        return discardOrFinishUnfinishedWorkout(activeId)
    }
    fun discardOrFinishUnfinishedWorkout(excludeWorkoutId: Long?): Int {
        runCatching {
            WorkoutPauseRepository.getInstance(application)
                .closeOpenPausesForUnfinishedWorkouts(excludeWorkoutId = excludeWorkoutId)
        }
        return summariesManager.discardOrFinishUnfinishedWorkout(excludeWorkoutId)
    }
    fun getWorkoutStartTime(workoutId: Long): String? =
        summariesManager.getString(workoutId, WorkoutSummaries.TIME_START)
    fun getWorkoutMethod(workoutId: Long): String? = summariesManager.getString(workoutId, WorkoutSummaries.METHOD)
    fun forEachWorkoutAsc(block: (ClusterWorkoutCandidateDto) -> Unit) = summariesDao.forEachWorkoutAsc(block)
    fun updateWorkoutSport(workoutId: Long, sportId: Long, bSportType: BSportType, isTrainer: Boolean? = null) {
        val updateVals = ContentValues().apply {
            put(WorkoutSummaries.SPORT_ID, sportId)
            put(WorkoutSummaries.B_SPORT, bSportType.name)
            if (isTrainer != null) put(WorkoutSummaries.TRAINER, if (isTrainer) 1 else 0)
        }
        updateWorkoutSummary(workoutId, updateVals)
    }
    fun updateWorkoutName(workoutId: Long, name: String) {
        val updateVals = ContentValues().apply { put(WorkoutSummaries.WORKOUT_NAME, name) }
        updateWorkoutSummary(workoutId, updateVals)
        setWorkoutName(workoutId, name)
    }

    // --- Live Ingestion & Import/Export Delegations ---

    fun warmUp() = collaborators.liveIngestion.warmUp()
    @JvmOverloads
    fun createNewTrackedWorkout(
        baseFileName: String,
        sportTypeId: Long,
        bSportType: BSportType,
        isTrainer: Boolean = false
    ) = collaborators.liveIngestion.createNewTrackedWorkout(baseFileName, sportTypeId, bSportType, isTrainer)
    fun updateWorkoutSportAndGcData(workoutId: Long, sportTypeId: Long, bSportType: BSportType, gcData: String?) =
        collaborators.liveIngestion.updateWorkoutSportAndGcData(workoutId, sportTypeId, bSportType, gcData)
    fun updateWorkoutTotalTime(workoutId: Long, timeTotalS: Int) =
        collaborators.liveIngestion.updateWorkoutTotalTime(workoutId, timeTotalS)
    fun updateWorkoutAuxiliaryMetadata(
        workoutId: Long,
        gcData: String?,
        sportTypeId: Long?,
        bSportType: BSportType?
    ) = collaborators.liveIngestion.updateWorkoutAuxiliaryMetadata(workoutId, gcData, sportTypeId, bSportType)
    fun markWorkoutFinishedBlocking(workoutId: Long): Boolean =
        collaborators.liveIngestion.markWorkoutFinishedBlocking(workoutId)
    fun getResumedWorkoutState(): ResumedWorkoutState? = collaborators.liveIngestion.getResumedWorkoutState()
    @Suppress("LongParameterList")
    @JvmOverloads
    fun recordLiveSample(
        baseFileName: String,
        workoutId: Long,
        samplingValues: ContentValues,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate> = emptyList(),
        streamIncrement: StreamIncrement? = null,
        name2Type: Map<String, SensorValueType>? = null,
        onSampleFailure: LiveSampleFailureCallback? = null
    ) = collaborators.liveIngestion.recordLiveSample(
        baseFileName, workoutId, samplingValues, summaryValues,
        extremaUpdates, streamIncrement, name2Type, onSampleFailure
    )
    @JvmOverloads
    fun handleMissingColumns(
        tableName: String,
        values: ContentValues,
        name2Type: Map<String, SensorValueType>?,
        insertException: SQLException?,
        baseFileName: String,
        onSampleFailure: LiveSampleFailureCallback? = null
    ): Boolean = collaborators.liveIngestion.handleMissingColumns(
        tableName, values, name2Type, insertException, baseFileName, onSampleFailure
    )
    fun getUploadToStravaStatus(workoutId: Long): Int = collaborators.liveIngestion.getUploadToStravaStatus(workoutId)
    fun streamSamples(fileBaseName: String, consumer: SampleConsumer) =
        collaborators.liveIngestion.streamSamples(fileBaseName, consumer)
    fun streamSamplesWhile(fileBaseName: String, consumer: AbortableSampleConsumer) =
        collaborators.liveIngestion.streamSamplesWhile(fileBaseName, consumer)
    fun streamRawSampleTable(fileBaseName: String, consumer: RawSampleTableConsumer) =
        collaborators.liveIngestion.streamRawSampleTable(fileBaseName, consumer)
    fun getWorkoutExportHeader(fileBaseName: String): WorkoutExportHeader? =
        collaborators.liveIngestion.getWorkoutExportHeader(fileBaseName)
    fun getWorkoutSummaryUpdateData(fileBaseName: String): WorkoutSummaryUpdateData? =
        collaborators.liveIngestion.getWorkoutSummaryUpdateData(fileBaseName)
    fun getWorkoutDuplicateCheckMetadata(fileBaseName: String): WorkoutDuplicateMetadata =
        collaborators.liveIngestion.getWorkoutDuplicateCheckMetadata(fileBaseName)
    fun isWorkoutExisting(fileBaseName: String, timeStart: String? = null, bSportType: BSportType? = null): Boolean =
        collaborators.liveIngestion.isWorkoutExisting(fileBaseName, timeStart, bSportType)
    fun getWorkoutIdByBaseFileName(fileBaseName: String): Long =
        collaborators.liveIngestion.getWorkoutIdByBaseFileName(fileBaseName)
    fun insertWorkoutSummary(values: ContentValues): Long = collaborators.liveIngestion.insertWorkoutSummary(values)
    @Suppress("LongParameterList")
    fun insertImportedWorkout(
        fileBaseName: String, workoutName: String, timeStart: String, sportId: Long, bSportType: BSportType,
        equipmentId: Long, workoutNotes: String?, goal: String?, isCommute: Boolean, source: String,
        uploadToStrava: Boolean, rpe: Int? = null, feel: Int? = null, method: String? = null,
        isTrainer: Boolean = false, isRace: Boolean = false, isEpic: Boolean = false
    ): Long = collaborators.liveIngestion.insertImportedWorkout(
        fileBaseName, workoutName, timeStart, sportId, bSportType, equipmentId, workoutNotes, goal,
        isCommute, source, uploadToStrava, rpe, feel, method, isTrainer, isRace, isEpic
    )
    @Suppress("LongParameterList")
    fun updateImportedWorkoutStats(
        workoutId: Long, totalDistance: Double, activeTime: Int, totalTime: Int, avgSpeed: Double, calories: Int?,
        workoutNotes: String?, workoutName: String?, bSportType: BSportType, lapCount: Int, gcData: String,
        ascending: Int?, descending: Int?, polyline: String, altitudeStream: String?, distanceStream: String?,
        minLat: Double?, minLng: Double?, maxLat: Double?, maxLng: Double?
    ): Int = collaborators.liveIngestion.updateImportedWorkoutStats(
        workoutId, totalDistance, activeTime, totalTime, avgSpeed, calories, workoutNotes, workoutName, bSportType,
        lapCount, gcData, ascending, descending, polyline, altitudeStream, distanceStream,
        minLat, minLng, maxLat, maxLng
    )
    override fun updateWorkoutSummary(workoutId: Long, values: ContentValues): Int =
        collaborators.liveIngestion.updateWorkoutSummary(workoutId, values)
    fun updateWorkoutSummary(fileBaseName: String, values: ContentValues): Int =
        collaborators.liveIngestion.updateWorkoutSummary(fileBaseName, values)
    fun enrichWorkoutFromStrava(
        fileBaseName: String,
        workoutName: String? = null,
        equipmentId: Long? = null,
        sportId: Long? = null
    ) = collaborators.liveIngestion.enrichWorkoutFromStrava(fileBaseName, workoutName, equipmentId, sportId)
    fun insertWorkoutSamplesBatch(
        baseFileName: String,
        sensorTypes: List<SensorType>,
        bufferedSamples: List<ContentValues>
    ) = collaborators.liveIngestion.insertWorkoutSamplesBatch(baseFileName, sensorTypes, bufferedSamples)
    fun calculateAndSaveExtrema(
        workoutId: Long,
        baseFileName: String,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null
    ) = collaborators.liveIngestion.calculateAndSaveExtrema(workoutId, baseFileName, minAltPos, maxAltPos)
    fun updateSpatialExtrema(workoutId: Long, start: LatLng, end: LatLng, apex: LatLng, maxDisp: Double) =
        collaborators.liveIngestion.updateSpatialExtrema(workoutId, start, end, apex, maxDisp)
    fun getPowerSpeedHrSamples(baseFileName: String): PowerSpeedHrSamples =
        collaborators.liveIngestion.getPowerSpeedHrSamples(baseFileName)
    fun executeCompensatoryImportCleanup(baseFileName: String, workoutId: Long) =
        collaborators.liveIngestion.executeCompensatoryImportCleanup(baseFileName, workoutId)
    suspend fun recalculateSwimWorkout(workoutId: Long, poolLengthMeters: Double, lengthCount: Int): Boolean =
        collaborators.liveIngestion.recalculateSwimWorkout(workoutId, poolLengthMeters, lengthCount)
    suspend fun loadFreshWorkoutForExport(workoutId: Long): WorkoutData? =
        collaborators.liveIngestion.loadFreshWorkoutForExport(workoutId)

    // --- Telemetry Stream, Zone, Photo & Stats Delegations ---

    fun computeRadarTrafficSummaryFromSamples(
        fileBaseName: String,
        totalDistanceM: Double,
        activeTimeSec: Long,
        closePassThresholdM: Float = DEFAULT_CLOSE_PASS_M
    ): RadarTrafficSummary? = collaborators.telemetryStream.computeRadarTrafficSummaryFromSamples(
        fileBaseName, totalDistanceM, activeTimeSec, closePassThresholdM
    )
    fun hasRadarData(workoutId: Long, fileBaseName: String): Boolean =
        collaborators.telemetryStream.hasRadarData(workoutId, fileBaseName)
    fun getRadarTrafficSummary(fileBaseName: String): RadarTrafficSummary? =
        collaborators.telemetryStream.getRadarTrafficSummary(fileBaseName)
    suspend fun getWorkoutTrackPoints(workoutId: Long, trackType: TrackType): List<PathPoint> =
        collaborators.telemetryStream.getWorkoutTrackPoints(workoutId, trackType)
    suspend fun getWorkoutTelemetryPoints(workoutId: Long): List<PathPoint> =
        collaborators.telemetryStream.getWorkoutTelemetryPoints(workoutId)
    suspend fun loadTracklessWorkoutTelemetry(
        workoutId: Long
    ): Pair<List<PathPoint>, Map<TelemetryMetricType, List<TelemetrySourceSeries>>> =
        collaborators.telemetryStream.loadTracklessWorkoutTelemetry(workoutId)
    internal fun getWorkoutStartTimeMs(workoutId: Long): Long =
        collaborators.telemetryStream.getWorkoutStartTimeMs(workoutId)
    suspend fun getHeartRateZoneDistribution(workoutId: Long, bSportType: BSportType?): ZoneDistributionData? =
        collaborators.telemetryStream.getHeartRateZoneDistribution(workoutId, bSportType)
    suspend fun getPowerZoneDistribution(workoutId: Long): ZoneDistributionData? =
        collaborators.telemetryStream.getPowerZoneDistribution(workoutId)
    suspend fun getGradeZoneDistribution(workoutId: Long): ZoneDistributionData? =
        collaborators.telemetryStream.getGradeZoneDistribution(workoutId)
    suspend fun loadWorkoutDetailTelemetry(workoutId: Long, bSportType: BSportType?): WorkoutDetailTelemetry =
        collaborators.telemetryStream.loadWorkoutDetailTelemetry(workoutId, bSportType)
    suspend fun getWorkoutMarkers(workoutData: WorkoutData): List<LocationMarker> =
        collaborators.telemetryStream.getWorkoutMarkers(workoutData)
    fun getWorkoutPhotos(workoutId: Long): List<WorkoutPhotoEntry> =
        collaborators.telemetryStream.getWorkoutPhotos(workoutId)
    fun getWorkoutPhotosForWorkouts(
        workoutIds: Collection<Long>,
        maxPerWorkout: Int = WorkoutPhotoManager.DEFAULT_MAX_SHOWCASE_PHOTOS_PER_WORKOUT
    ): Map<Long, List<WorkoutPhotoEntry>> =
        collaborators.telemetryStream.getWorkoutPhotosForWorkouts(workoutIds, maxPerWorkout)
    suspend fun addWorkoutPhoto(workoutId: Long, sourceUri: Uri, caption: String? = null): WorkoutPhotoEntry? =
        collaborators.telemetryStream.addWorkoutPhoto(workoutId, sourceUri, caption)
    /** Persists an already-staged imported photo record for [workoutId] (`REQ-ARC-013.2`). */
    fun insertWorkoutPhoto(
        workoutId: Long,
        filePath: String,
        takenAtMs: Long,
        latitude: Double?,
        longitude: Double?,
        caption: String?
    ): Long = summariesManager.insertPhoto(workoutId, filePath, takenAtMs, latitude, longitude, caption)
    fun deleteWorkoutPhoto(photoId: Long): Boolean = collaborators.telemetryStream.deleteWorkoutPhoto(photoId)
    fun saveCardioPowerDynamics(workoutId: Long, record: CardioPowerDynamicsRecord) =
        collaborators.telemetryStream.saveCardioPowerDynamics(workoutId, record)
    fun getCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? =
        collaborators.telemetryStream.getCardioPowerDynamics(workoutId)
    suspend fun getOrComputeCardioPowerDynamics(workoutId: Long): CardioPowerDynamicsRecord? =
        collaborators.telemetryStream.getOrComputeCardioPowerDynamics(workoutId)
    suspend fun backfillHistoricalCardioPowerDynamics(limit: Int = DEFAULT_CARDIO_BACKFILL_LIMIT): Int =
        collaborators.telemetryStream.backfillHistoricalCardioPowerDynamics(limit)
    fun getEquipmentStats(equipmentId: Long): WorkoutStatsSummary =
        collaborators.telemetryStream.getEquipmentStats(equipmentId)
    fun getEquipmentStatsForPeriod(equipmentId: Long, startS: Long, endS: Long): WorkoutStatsSummary =
        collaborators.telemetryStream.getEquipmentStatsForPeriod(equipmentId, startS, endS)
    fun getSportTypeStats(sportTypeId: Long): WorkoutStatsSummary =
        collaborators.telemetryStream.getSportTypeStats(sportTypeId)
    fun getSportTypeStatsForPeriod(sportTypeId: Long, startS: Long, endS: Long): WorkoutStatsSummary =
        collaborators.telemetryStream.getSportTypeStatsForPeriod(sportTypeId, startS, endS)
    suspend fun saveAsRoute(workout: WorkoutData): Long? = collaborators.telemetryStream.saveAsRoute(workout)
    suspend fun getRecentHrvSessionThresholds(
        currentWorkoutId: Long,
        referenceTimestampMs: Long = System.currentTimeMillis(),
        windowDays: Int = DEFAULT_HRV_WINDOW_DAYS
    ): List<HrvSessionThreshold> =
        collaborators.telemetryStream.getRecentHrvSessionThresholds(currentWorkoutId, referenceTimestampMs, windowDays)
    suspend fun isWorkoutHrvSmoothed(workoutId: Long): Boolean =
        collaborators.telemetryStream.isWorkoutHrvSmoothed(workoutId)

    // --- Crop, Lap, Backfill, Race & Cluster Delegations ---

    fun reconcilePendingCropRecovery(): Job = collaborators.cropTransaction.reconcilePendingCropRecovery(this)
    suspend fun getCropSamplePoints(workoutId: Long): List<CropSamplePoint> =
        collaborators.cropTransaction.getCropSamplePoints(workoutId)
    suspend fun cropWorkout(
        workoutId: Long,
        startIndex: Int,
        endIndex: Int,
        triggerExport: Boolean = true
    ): Result<Unit> = collaborators.cropTransaction.cropWorkout(workoutId, startIndex, endIndex, triggerExport)
    fun getLaps(workoutId: Long): List<LapData> = collaborators.lapMutation.getLaps(workoutId)
    fun getLap(workoutId: Long, lapNr: Long): LapData? = collaborators.lapMutation.getLap(workoutId, lapNr)
    fun saveLap(workoutId: Long, lapNr: Long, lapTime: Int, lapDistance: Double, averageSpeed: Double) =
        collaborators.lapMutation.saveLap(workoutId, lapNr, lapTime, lapDistance, averageSpeed)
    @Suppress("LongParameterList")
    fun saveLap(
        workoutId: Long, lapNr: Long, startTime: String?, duration: Int, distance: Double,
        avgSpeed: Double, name: String? = null, description: String? = null
    ) = collaborators.lapMutation.saveLap(workoutId, lapNr, startTime, duration, distance, avgSpeed, name, description)
    fun saveLapWithRunningDynamics(workoutId: Long, lap: LapData) =
        collaborators.lapMutation.saveLapWithRunningDynamics(workoutId, lap)
    @Suppress("LongParameterList")
    fun saveLapWithRunningDynamics(
        workoutId: Long, lapNr: Long, startTime: String?, duration: Int, distance: Double,
        avgSpeed: Double, name: String?, description: String?, runningDynamics: LapRunningDynamics?
    ) = collaborators.lapMutation.saveLapWithRunningDynamics(
        workoutId, lapNr, startTime, duration, distance, avgSpeed, name, description, runningDynamics
    )
    fun syncLapRunningDynamicsFromSamples(workoutId: Long, baseFileName: String?) =
        collaborators.lapMutation.syncLapRunningDynamicsFromSamples(workoutId, baseFileName)
    fun applyMultisportTransitionLapWindows(baseFileName: String, windows: List<MultisportLapTransitionWindow>) =
        collaborators.lapMutation.applyMultisportTransitionLapWindows(baseFileName, windows)
    suspend fun updateLapDetails(workoutId: Long, lapNr: Long, name: String?, description: String?) =
        collaborators.lapMutation.updateLapDetails(workoutId, lapNr, name, description)
    suspend fun splitLapAtSample(workoutId: Long, splitSampleIndex: Int): Result<List<LapData>> =
        collaborators.lapMutation.splitLapAtSample(workoutId, splitSampleIndex)
    suspend fun moveLapBoundary(
        workoutId: Long,
        boundaryLapNr: Long,
        newBoundarySampleIndex: Int
    ): Result<List<LapData>> =
        collaborators.lapMutation.moveLapBoundary(workoutId, boundaryLapNr, newBoundarySampleIndex)
    suspend fun deleteLap(workoutId: Long, removedBoundaryLapNr: Long): Result<List<LapData>> =
        collaborators.lapMutation.deleteLap(workoutId, removedBoundaryLapNr)
    suspend fun mergeAdjacentLaps(workoutId: Long, removedBoundaryLapNr: Long): Result<List<LapData>> =
        deleteLap(workoutId, removedBoundaryLapNr)

    val raceResultsVersion: StateFlow<Long> get() = collaborators.backfillAndRace.raceResultsVersion
    fun getHistoricalPowerBenchmarks(): Map<Int, Double> = collaborators.backfillAndRace.getHistoricalPowerBenchmarks()
    fun getHistoricalPowerBenchmarks(window: MmpPrReferenceWindow): Map<Int, Double> =
        collaborators.backfillAndRace.getHistoricalPowerBenchmarks(window)
    suspend fun setWorkoutExcludedFromPrs(workoutId: Long, excluded: Boolean): Boolean =
        collaborators.backfillAndRace.setWorkoutExcludedFromPrs(workoutId, excluded)
    suspend fun dismissSoftPowerAnomaly(workoutId: Long): Boolean =
        collaborators.backfillAndRace.dismissSoftPowerAnomaly(workoutId)
    fun applyHardPowerOutlierIfNotOverridden(workoutId: Long): Boolean =
        collaborators.backfillAndRace.applyHardPowerOutlierIfNotOverridden(workoutId)
    fun onHistoricalPowerOutliersExcluded(excludedIds: List<Long>) =
        collaborators.backfillAndRace.onHistoricalPowerOutliersExcluded(excludedIds)
    suspend fun getWorkoutMmpSnapshot(workoutId: Long): WorkoutMmpBenchmarkQueries.Snapshot =
        collaborators.backfillAndRace.getWorkoutMmpSnapshot(workoutId)
    fun notifyHistoricalPowerBenchmarksUpdated(workoutId: Long = -1L) =
        collaborators.backfillAndRace.notifyHistoricalPowerBenchmarksUpdated(workoutId)
    fun triggerHistoricalPowerPeakBackfillIfPending(): Job =
        collaborators.backfillAndRace.triggerHistoricalPowerPeakBackfillIfPending(this)
    fun getAthleteMmpBenchmarks(
        window: MmpTimeWindow,
        nowMs: Long = System.currentTimeMillis()
    ): List<AthleteMmpBenchmark> = collaborators.backfillAndRace.getAthleteMmpBenchmarks(window, nowMs)
    fun getAthleteMmpDensityGrid(window: MmpTimeWindow, nowMs: Long = System.currentTimeMillis()): MmpDensityGrid =
        collaborators.backfillAndRace.getAthleteMmpDensityGrid(window, nowMs)
    fun triggerHistoricalClimbBackfillIfPending(): Job =
        collaborators.backfillAndRace.triggerHistoricalClimbBackfillIfPending(this)
    suspend fun backfillHistoricalClimbs(): Int = collaborators.backfillAndRace.backfillHistoricalClimbs()
    suspend fun cleanupCorruptedWorkoutClimbs(): Int = collaborators.backfillAndRace.cleanupCorruptedWorkoutClimbs()
    suspend fun deduplicateHistoricalClimbs(): Int = collaborators.backfillAndRace.deduplicateHistoricalClimbs()
    suspend fun extractAndPersistClimbsFromWorkout(workoutId: Long): List<Long> =
        collaborators.backfillAndRace.extractAndPersistClimbsFromWorkout(workoutId)
    internal suspend fun extractAndPersistClimbsWithoutRefresh(workoutId: Long): List<Long> =
        collaborators.backfillAndRace.extractAndPersistClimbsWithoutRefresh(workoutId)
    fun getRaceResultForWorkout(workoutId: Long): RaceResult? =
        collaborators.backfillAndRace.getRaceResultForWorkout(workoutId)
    suspend fun loadRaceResultForWorkout(workoutId: Long): RaceResult? =
        collaborators.backfillAndRace.loadRaceResultForWorkout(workoutId)
    fun upsertRaceResult(raceResult: RaceResult): Long = collaborators.backfillAndRace.upsertRaceResult(raceResult)
    fun deleteRaceResultForWorkout(workoutId: Long): Boolean =
        collaborators.backfillAndRace.deleteRaceResultForWorkout(workoutId)
    fun deleteRaceResultById(raceResultId: Long): Boolean =
        collaborators.backfillAndRace.deleteRaceResultById(raceResultId)
    fun getAllRaceResults(): List<RaceResult> = collaborators.backfillAndRace.getAllRaceResults()
    suspend fun findSameDayRaceCandidates(date: LocalDate, preferredSport: BSportType): List<WorkoutData> =
        findSameDayRaceCandidates(date, preferredSport, ZoneId.systemDefault())
    internal suspend fun findSameDayRaceCandidates(
        date: LocalDate,
        preferredSport: BSportType,
        zoneId: ZoneId
    ): List<WorkoutData> = collaborators.backfillAndRace.findSameDayRaceCandidates(date, preferredSport, zoneId)
    suspend fun linkRaceResultToWorkout(workout: WorkoutData, raceResult: RaceResult): Long =
        collaborators.backfillAndRace.linkRaceResultToWorkout(workout, raceResult)
    fun onClusterRenamed(clusterId: Long, newName: String) =
        collaborators.backfillAndRace.onClusterRenamed(clusterId, newName)
    fun onClusterDeleted(clusterId: Long) = collaborators.backfillAndRace.onClusterDeleted(clusterId)
    fun onClusterMerged(sourceId: Long, targetId: Long, targetName: String) =
        collaborators.backfillAndRace.onClusterMerged(sourceId, targetId, targetName)
    fun assignClusterToWorkout(workoutId: Long, clusterId: Long) =
        assignClusterToWorkout(workoutId, clusterId, customWorkoutName = null)
    fun assignClusterToWorkout(workoutId: Long, clusterId: Long, customWorkoutName: String?) =
        collaborators.backfillAndRace.assignClusterToWorkout(this, workoutId, clusterId, customWorkoutName)
    fun unassignClusterFromWorkout(workoutId: Long): Job =
        collaborators.backfillAndRace.unassignClusterFromWorkout(this, workoutId)
    fun createNewClusterFromWorkout(
        workout: WorkoutData,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ) = collaborators.backfillAndRace.createNewClusterFromWorkout(
        this, workout, customName, hasCounter, customWorkoutName
    )
    fun createNewClusterFromWorkout(
        workoutId: Long,
        customName: String? = null,
        hasCounter: Boolean = true,
        customWorkoutName: String? = null
    ) = collaborators.backfillAndRace.createNewClusterFromWorkout(
        this, workoutId, customName, hasCounter, customWorkoutName
    )
    private fun reloadExportStatusesFor(fileName: String) =
        collaborators.backfillAndRace.reloadExportStatusesFor(this, fileName)

    // --- Reactive Cache, Load, Save & Deletion Delegations ---

    fun getWorkoutById(id: Long): Flow<WorkoutData?> = allWorkouts.map { list -> list.find { it.id == id } }
    fun getWorkoutDataDirect(workoutId: Long): WorkoutData? = collaborators.cacheSync.getWorkoutDataDirect(workoutId)
    suspend fun loadWorkout(id: Long) = collaborators.cacheSync.loadWorkout(id)
    suspend fun loadAllWorkouts() = collaborators.cacheSync.loadAllWorkouts()
    fun setMapPolyline(workoutId: Long, polyline: String) =
        updateWorkoutInMemoryInternal(workoutId) { it.copy(mapPolyline = polyline) }
    fun appendMapPolyline(workoutId: Long, polylineSuffix: String) =
        updateWorkoutInMemoryInternal(workoutId) { it.copy(mapPolyline = it.mapPolyline + polylineSuffix) }
    fun setElevationStreams(workoutId: Long, altitudes: String, distances: String) =
        updateWorkoutInMemoryInternal(workoutId) { it.copy(encodedAltitudes = altitudes, encodedDistances = distances) }
    fun appendElevationStreams(workoutId: Long, altitudeSuffix: String, distanceSuffix: String) =
        updateWorkoutInMemoryInternal(workoutId) {
            it.copy(
                encodedAltitudes = it.encodedAltitudes + altitudeSuffix,
                encodedDistances = it.encodedDistances + distanceSuffix
            )
        }
    fun setCommuteAndTrainer(workoutId: Long, commute: Boolean, trainer: Boolean) {
        val values = ContentValues().apply {
            put(WorkoutSummaries.COMMUTE, commute)
            put(WorkoutSummaries.TRAINER, trainer)
        }
        updateWorkoutSummary(workoutId, values)
        updateWorkoutInMemoryInternal(workoutId) { it.copy(commute = commute, trainer = trainer) }
    }
    fun setWorkoutName(workoutId: Long, name: String) =
        updateWorkoutInMemoryInternal(workoutId) { it.copy(workoutName = name) }
    fun setRecordingErrors(workoutId: Long, recordingErrors: String?) =
        updateWorkoutInMemoryInternal(workoutId) { it.copy(recordingErrors = recordingErrors) }
    suspend fun clearRecordingErrors(workoutId: Long) {
        withContext(ioDispatcher) { summariesManager.clearRecordingErrors(workoutId) }
        updateWorkoutInMemoryInternal(workoutId) { it.copy(recordingErrors = null) }
    }
    /** Marks an unfinished workout as finished in DB and memory strictly on DB success (REQ-UI-146, REQ-STB-064.1). */
    @Suppress("TooGenericExceptionCaught")
    fun markWorkoutFinished(workoutId: Long) {
        launch {
            val finished = try {
                withContext(ioDispatcher) {
                    runCatching { WorkoutPauseRepository.getInstance(application).closeOpenPausesForWorkout(workoutId) }
                    summariesManager.setWorkoutFinished(workoutId)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "Failed to mark workout $workoutId finished in SQLite", e)
                false
            }
            if (finished) {
                LiveWorkoutCardStateStore.Default.clearIfMatches(workoutId)
                updateWorkoutInMemoryInternal(workoutId) { it.copy(finished = true) }
                _workoutMutationEvents.tryEmit(WorkoutMutationEvent.Finalized(workoutId))
            }
        }
    }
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
    @JvmOverloads
    fun updateExtremaValueInMemory(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double,
        position: LatLng? = null
    ) = collaborators.cacheSync.updateExtremaValueInMemory(this, workoutId, sensorType, extremaType, value, position)
    internal fun updateWorkoutInMemoryInternal(workoutId: Long, block: (WorkoutData) -> WorkoutData) =
        collaborators.cacheSync.updateWorkoutInMemory(this, workoutId, block)
    private fun addOrUpdateWorkout(workout: WorkoutData) = collaborators.cacheSync.addOrUpdateWorkout(workout)
    override fun refreshWorkout(workoutId: Long) {
        recentHrvThresholdsCache.remove(workoutId)
        launch { reloadWorkoutData(workoutId) }
    }
    suspend fun reloadWorkouts(workoutIds: Collection<Long>) {
        if (workoutIds.isEmpty()) return
        workoutIds.distinct().forEach { reloadWorkoutData(it) }
    }
    suspend fun reloadWorkoutData(workoutId: Long) =
        collaborators.cacheSync.reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = false)
    fun saveWorkout(userEditedWorkout: WorkoutData?) =
        saveWorkoutWithRaceResult(userEditedWorkout = userEditedWorkout)
    fun saveWorkoutWithRaceResult(
        userEditedWorkout: WorkoutData?,
        raceResultToUpsert: RaceResult? = null,
        deleteRaceResult: Boolean = false
    ) = collaborators.cacheSync.saveWorkoutWithRaceResult(this, userEditedWorkout, raceResultToUpsert, deleteRaceResult)
    suspend fun exportWorkoutTo(workoutId: Long, fileFormat: FileFormat) {
        withContext(ioDispatcher) { exportManager.exportWorkoutTo(workoutId, fileFormat) }
    }
    fun dismissPolarSyncPending(workoutId: Long) {
        launch(ioDispatcher) {
            summariesManager.clearPolarSyncPending(workoutId)
            refreshWorkout(workoutId)
        }
    }
    fun deleteWorkoutCascade(workoutId: Long): Boolean {
        activeCascadeTrackers[workoutId]?.set(true)
        return collaborators.deletionCoordinator.deleteWorkoutCascade(workoutId)
    }
    fun deleteOldWorkoutsCascade(
        daysToKeep: Int,
        progressCallback: WorkoutDeletionHelper.DeletionProgressCallback? = null
    ): Boolean = collaborators.deletionCoordinator.deleteOldWorkoutsCascade(daysToKeep, progressCallback)
    fun deleteWorkout(id: Long) = collaborators.cacheSync.deleteWorkout(this, id)
    suspend fun deleteOldWorkouts(daysToKeep: Int) = collaborators.cacheSync.deleteOldWorkouts(daysToKeep)
}
