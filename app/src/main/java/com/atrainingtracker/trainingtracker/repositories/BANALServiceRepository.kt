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

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.SpeedAndLocationDevice
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.PrimaryHrSensorArbitrator
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.DualWheelTpmsEstimator
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.tracking.LiveSparklineBuffer
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.atrainingtracker.util.LifecycleUtils
import com.google.android.gms.maps.model.LatLng
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull


/**
 * A singleton repository that acts as the single source of truth for all tracking-related data from the sensors.
 * It connects to the BANALService to provide a clean data source for all ViewModels.
 */
class BANALServiceRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    internal val repositoryDispatcher: CoroutineDispatcher = dispatcherOverrideForTesting ?: Dispatchers.Default
    private val repositoryScope = CoroutineScope(repositoryDispatcher + SupervisorJob())
    private val backgroundIoJobs: MutableSet<Job> =
        java.util.Collections.newSetFromMap(ConcurrentHashMap<Job, Boolean>())

    private fun trackBackgroundIoJob(job: Job) {
        backgroundIoJobs.add(job)
        job.invokeOnCompletion { backgroundIoJobs.remove(job) }
    }

    // --- Live Cockpit Sparkline Buffers (REQ-TRK-059.6, ATT-6710) ---
    private val sparklineBuffers = ConcurrentHashMap<Long, SparklineRegistration>()

    private var workoutSamplesRepo: WorkoutSamplesRepository = WorkoutSamplesRepository.getInstance(context)
    private val trackLock = Any()
    private val connectionLock = Any()
    private val wheelCacheLock = Any()
    private val trackSessionGeneration = AtomicLong(0L)
    private val wheelPositionsRefreshGeneration = AtomicLong(0L)
    private val activeSportTypeRefreshGeneration = AtomicLong(0L)
    private val pathPointTimestampByDistance = HashMap<Double, Long>()
    private val registeredReceivers = mutableListOf<BroadcastReceiver>()

    @VisibleForTesting
    @Volatile
    internal var wallClockMsProvider: () -> Long = System::currentTimeMillis

    @Volatile
    private var cachedRehydrationSamples: List<WorkoutTelemetrySample>? = null

    private val isRehydrating = AtomicBoolean(false)

    @VisibleForTesting
    fun setWorkoutSamplesRepositoryForTesting(repo: WorkoutSamplesRepository) {
        workoutSamplesRepo = repo
    }

    // --- Service Connection State ---
    private val _serviceBinder = MutableStateFlow<BANALService.BANALServiceComm?>(null)
    private val _isServiceConnected = MutableStateFlow(false)
    val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()
    private val pendingFilters = ConcurrentHashMap<String, FilterData>()
    private var isBoundToBanalService = false
    private var isBinding = false
    private var bindReferenceCount = 0
    private var foregroundHostLeaseActive = false
    private var pendingScopedSearchDeviceType: DeviceType? = null
    private val registeredRrBeatListeners = java.util.concurrent.CopyOnWriteArraySet<RrBeatListener>()
    internal val lifecycleCoordinator = BanalServiceLifecycleCoordinator(onIdleTeardown = ::forceUnbindFromBANALService)


    // --- Reactive Data Streams (StateFlows for UI) ---
    
    private val _activityType = MutableStateFlow<ActivityType>(ActivityType.getDefaultActivityType())
    val activityType: StateFlow<ActivityType> = _activityType
    // Note that we get the data by observing the BANALServiceComm.activityType

    private val _allFilteredSensorData = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
    val allFilteredSensorData: StateFlow<List<FilteredSensorData<*>>> = _allFilteredSensorData.asStateFlow()
    // Note that we get the filtered sensor data from the BANALServiceComm

    // Lightweight decoupled liveness signals so steady-value StateFlow conflation on
    // _allFilteredSensorData never freezes sparkline progression or falsely triggers W'bal staleness (REQ-UI-2800.1).
    private val _sparklineTick = MutableStateFlow(0L)
    val sparklineTick: StateFlow<Long> = _sparklineTick.asStateFlow()

    private val _wPrimeTelemetryHeartbeat = MutableStateFlow(0L)
    val wPrimeTelemetryHeartbeat: StateFlow<Long> = _wPrimeTelemetryHeartbeat.asStateFlow()

    // The name of the device the BANALService is currently searching for (e.g., "Heart Rate Monitor")
    private val _searchingForDevice = MutableStateFlow<String?>(null)
    val searchingForDevice: StateFlow<String?> = _searchingForDevice.asStateFlow()

    // Status whether the service is actively searching for NEW devices
    private val _isSearchingForNewDevices = MutableStateFlow(false)
    val isSearchingForNewDevices: StateFlow<Boolean> = _isSearchingForNewDevices.asStateFlow()

    private val _bSportType = MutableStateFlow<BSportType>(BSportType.UNKNOWN)
    val bSportType: StateFlow<BSportType> = _bSportType.asStateFlow()
    private val _isUserSportLocked = MutableStateFlow(false)
    val isUserSportLocked: StateFlow<Boolean> = _isUserSportLocked.asStateFlow()
    private val _explicitUserSportTypeId = MutableStateFlow<Long?>(null)
    val explicitUserSportTypeId: StateFlow<Long?> = _explicitUserSportTypeId.asStateFlow()

    /**
     * Live specific `SportType` ID when explicitly selected by the athlete or uniquely inferred via
     * sensor -> equipment -> sport linkage, or `null` when only `BSportType` (e.g. movement-pattern
     * inference) or Global fallback applies (`REQ-MAP-082.3`).
     */
    private val _activeSportTypeId = MutableStateFlow<Long?>(null)
    val activeSportTypeId: StateFlow<Long?> = _activeSportTypeId.asStateFlow()

    @Volatile
    private var lastSportDetectionInput: LiveSportTypeDetectionInput? = null

    private val _activeRemoteDevicesIds = MutableStateFlow<List<Long>>(emptyList())
    val activeRemoteDevicesIds: StateFlow<List<Long>> = _activeRemoteDevicesIds.asStateFlow()

    // he newly found devices
    private val _newlyFoundDevicesIds = MutableStateFlow<List<Long>>(emptyList())
    val newlyFoundDevicesIds: StateFlow<List<Long>> = _newlyFoundDevicesIds.asStateFlow()

    private val _activeSensors = MutableStateFlow<Set<SensorType>>(emptySet())
    val activeSensors: StateFlow<Set<SensorType>> = _activeSensors.asStateFlow()

    /**
     * Whether a speed source (SPEED_mps) is currently registered or available in BANALService (REQ-TRK-044, ATT-4925).
     */
    val hasSpeedSource: Boolean
        get() = _serviceBinder.value?.availableSensorTypeSet?.contains(SensorType.SPEED_mps)
            ?: _activeSensors.value.contains(SensorType.SPEED_mps)

    // Mapping from SensorType to the ID of the device currently providing the "best" value
    private val _sensorSourceDeviceIds = MutableStateFlow<Map<SensorType, Long>>(emptyMap())
    val sensorSourceDeviceIds: StateFlow<Map<SensorType, Long>> = _sensorSourceDeviceIds.asStateFlow()

    // all active devices telemetry (synchronized every second)
    private val _allActiveDevicesTelemetry = MutableStateFlow<List<DeviceTelemetry>>(emptyList())
    val allActiveDevicesTelemetry: StateFlow<List<DeviceTelemetry>> = _allActiveDevicesTelemetry.asStateFlow()

    // StateFlow for the current location & GNSS horizontal accuracy (REQ-FIL-051.2)
    private val _currentLocation = MutableStateFlow<LatLng?>(null)
    val currentLocation: StateFlow<LatLng?> = _currentLocation.asStateFlow()
    private val _currentLocationAccuracy = MutableStateFlow<Double?>(null)
    val currentLocationAccuracy: StateFlow<Double?> = _currentLocationAccuracy.asStateFlow()

    // Current speed (mps)
    private val _currentSpeed = MutableStateFlow<Double?>(null)
    val currentSpeed: StateFlow<Double?> = _currentSpeed.asStateFlow()

    // Total distance accumulated in current workout
    private val _currentDistance = MutableStateFlow<Double?>(null)
    val currentDistance: StateFlow<Double?> = _currentDistance.asStateFlow()

    val itpmsEstimator = IndirectTpmsEstimator()
    val perDeviceItpmsEstimators = ConcurrentHashMap<Long, IndirectTpmsEstimator>()
    val dualWheelTpmsEstimator = DualWheelTpmsEstimator()
    private val itpmsCoordinator = ItpmsSessionCoordinator(
        appContext = appContext,
        repositoryScope = repositoryScope,
        itpmsEstimator = itpmsEstimator,
        perDeviceItpmsEstimators = perDeviceItpmsEstimators,
        dualWheelTpmsEstimator = dualWheelTpmsEstimator,
        activeDeviceIdsProvider = {
            BANALService.getDeviceManager()?.databaseIdsOfActiveRemoteDevices?.takeIf { it.isNotEmpty() }
                ?: _activeRemoteDevicesIds.value
        },
        activeEquipmentIdProvider = { activeEquipmentId }
    )

    @Suppress("LongParameterList")
    @VisibleForTesting
    internal fun configureItpmsForTesting(
        loader: (suspend (Long) -> Double)? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        rawReader: ((Long) -> Double)? = null,
        writer: ((Long, Double) -> Unit)? = null,
        historyReader: ((Long) -> List<WheelCircumferenceRecord>)? = null,
        carryOverReader: ((Long, Long, Long) -> List<IndirectTpmsEstimator.CalibrationBlock>)? = null,
        carryOverWriter: ((Long, Long, List<IndirectTpmsEstimator.CalibrationBlock>, Long) -> Unit)? = null,
        carryOverPairClearer: ((Long, Long) -> Unit)? = null,
        carryOverDeviceClearer: ((Long) -> Unit)? = null,
        clockProvider: (() -> Long)? = null
    ) {
        itpmsCoordinator.configureForTesting(
            loader = loader,
            ioDispatcher = ioDispatcher,
            rawReader = rawReader,
            writer = writer,
            historyReader = historyReader,
            carryOverReader = carryOverReader,
            carryOverWriter = carryOverWriter,
            carryOverPairClearer = carryOverPairClearer,
            carryOverDeviceClearer = carryOverDeviceClearer,
            clockProvider = clockProvider
        )
    }

    // --- Cached Wheel Positions & Active Equipment (REQ-SEN-030.2, ATT-7753 Finding 1 & 2, REQ-STB-045.3) ---
    @Volatile
    private var cachedActiveWheelPositions: Map<Long, WheelPosition> = emptyMap()
    @Volatile
    private var cachedScopedWheelPositions: Map<Pair<Long, Long>, WheelPosition> = emptyMap()
    @Volatile
    private var activeEquipmentId: Long? = null
    @Volatile
    private var lastObservedItpmsWheelIds: Set<Long> = emptySet()

    // Current movement bearing
    private val _currentBearing = MutableStateFlow<Double?>(null)
    val currentBearing: StateFlow<Double?> = _currentBearing.asStateFlow()

    // Current altitude in meters (REQ-TRK-047)
    private val _currentAltitude = MutableStateFlow<Double?>(null)
    val currentAltitude: StateFlow<Double?> = _currentAltitude.asStateFlow()

    // --- Current Track (Breadcrumbs for the Map Polyline) ---
    private val _currentTrack = MutableStateFlow<List<LatLng>>(SnapshotChunkedList.empty())
    val currentTrack: StateFlow<List<LatLng>> = _currentTrack.asStateFlow()

    // --- Current Path Points (Distance + LatLng + Altitude) for Elevation Profile ---
    private val _currentPathPoints = MutableStateFlow<List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>>(SnapshotChunkedList.empty())
    val currentPathPoints: StateFlow<List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>> = _currentPathPoints.asStateFlow()

    // Altimeter calibration status (REQ-UI-199)
    private val _isAltimeterCalibrated = MutableStateFlow(false)
    val isAltimeterCalibrated: StateFlow<Boolean> = _isAltimeterCalibrated.asStateFlow()

    // --- Tracking Mode and Lifecycle Events ---
    private val _wasAutoPaused = MutableStateFlow(false)
    val wasAutoPaused: StateFlow<Boolean> = _wasAutoPaused.asStateFlow()

    private val stoppingCoordinator = StoppingWorkoutStateCoordinator(repositoryScope)
    val isStoppingWorkout: StateFlow<Boolean> = stoppingCoordinator.isStoppingWorkout
    fun markStoppingWorkoutRequested() = stoppingCoordinator.markStoppingRequested()
    fun onTrackingFinished() = stoppingCoordinator.onTrackingFinished()
    fun onTrackingAborted() = stoppingCoordinator.onTrackingAborted()
    private val _trackingMode = MutableLiveData<TrackingMode>()
    val trackingMode: LiveData<TrackingMode> = _trackingMode
    @Volatile
    private var lastObservedTrackingMode: TrackingMode = TrainingApplication.getTrackingMode()

    // Listens for tracking state changes (READY, TRACKING, PAUSED) from TrainingApplication
    @VisibleForTesting
    internal val trackingModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val wasAuto = intent?.getBooleanExtra(TrainingApplication.EXTRA_WAS_AUTO_PAUSED, false)
                ?: TrainingApplication.wasAutoPaused()
            _wasAutoPaused.value = wasAuto
            val previousMode = lastObservedTrackingMode
            val newTrackingMode = TrainingApplication.getTrackingMode()
            lastObservedTrackingMode = newTrackingMode
            if (_trackingMode.value != newTrackingMode) _trackingMode.postValue(newTrackingMode)
            stoppingCoordinator.onTrackingModeChanged(newTrackingMode, TrainingApplication.isStoppingWorkout())
            if (newTrackingMode == TrackingMode.READY) {
                clearBreadcrumbs()
                lifecycleCoordinator.onTrackingStopped()
            }
            val wasIdle = previousMode == TrackingMode.READY
            val isActive = newTrackingMode == TrackingMode.TRACKING || newTrackingMode == TrackingMode.PAUSED
            if (wasIdle && isActive) {
                synchronized(trackLock) { trackSessionGeneration.incrementAndGet() }
                clearSparklineBuffers()
                refreshWheelPositionsCache()
                itpmsCoordinator.onTrackingStarted()
            }
            if (newTrackingMode == TrackingMode.PAUSED) itpmsCoordinator.breakAllSegments()
            if (isActive) checkAndTriggerRehydration()
        }
    }

    // Listens for accumulator resets (REQ-TRK-059.10, ATT-6689)
    private val resetAccumulatorsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (DEBUG) Log.i(TAG, "resetAccumulatorsReceiver onReceive -> clearSparklineBuffers()")
            clearSparklineBuffers()
        }
    }

    private val _lapEvent = SingleLiveEvent<LapEvent?>()
    val lapEvent: LiveData<LapEvent?> = _lapEvent

    // Listens for lap completions from BANALService to trigger the UI summary dialog
    private val lapSummaryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let {
                // If this lap was triggered by a "Pause", do not notify the UI
                if (it.getBooleanExtra(BANALService.IS_PAUSE, false)) {
                    if (DEBUG) Log.i(TAG, "Suppressing lap summary dialog due to pause")
                    return
                }

                val lapEvent = LapEvent(
                    lapNumber = it.getIntExtra(BANALService.PREV_LAP_NR, 0),
                    lapTime = it.getStringExtra(BANALService.PREV_LAP_TIME_STRING),
                    lapDistance = it.getStringExtra(BANALService.PREV_LAP_DISTANCE_STRING),
                    lapSpeed = it.getStringExtra(BANALService.PREV_LAP_SPEED_STRING)
                )
                _lapEvent.postValue(lapEvent)
            }
        }
    }

    fun clearLapEvent() {
        _lapEvent.postValue(null)
    }

    // Listens for barometric altitude correction broadcasts to adjust live path points (REQ-TRK-047.2, REQ-FIL-072.3)
    private val altitudeCorrectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let {
                val delta = it.getDoubleExtra(
                    com.atrainingtracker.banalservice.devices.AttFusedDevice.ALTITUDE_CORRECTION_VALUE,
                    0.0
                )
                if (Math.abs(delta) >= 0.1 && Math.abs(delta) <= 500.0) {
                    val t0 = it.getLongExtra(
                        com.atrainingtracker.banalservice.devices.AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA,
                        -1L
                    )
                    val t1 = it.getLongExtra(
                        com.atrainingtracker.banalservice.devices.AttFusedDevice.CALIBRATION_TIME_MS_EXTRA,
                        System.currentTimeMillis()
                    )
                    applyRetroactiveAltitudeCorrection(delta, t0, t1)
                }
            }
        }
    }
    // Listens for user sport-type selection broadcasts for immediate live map theme updates (REQ-MAP-082.3)
    private val sportTypeChangedByUserReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val binder = _serviceBinder.value ?: return
            _bSportType.value = binder.bSportType
            _isUserSportLocked.value = binder.isUserSportLocked
            _explicitUserSportTypeId.value = binder.explicitUserSelectedSportTypeId.takeIf { it > 0L }
            refreshActiveSportTypeId(binder, force = true)
        }
    }

    // Listens for wheel calibration / iTPMS baseline broadcasts (REQ-SEN-034.1)
    private val calibrationFactorChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleCalibrationFactorChangedBroadcast(intent)
        }
    }

    @VisibleForTesting
    internal fun handleCalibrationFactorChangedBroadcast(intent: Intent?) {
        val deviceId = intent?.getLongExtra(BANALService.DEVICE_ID, -1L) ?: -1L
        if (deviceId > 0L) {
            refreshItpmsBaselineForDevice(deviceId)
        } else {
            refreshAllItpmsBaselines()
        }
    }

    private fun registerInternalReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (android.os.Build.VERSION.SDK_INT == 0) return
        androidx.core.content.ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        synchronized(registeredReceivers) { registeredReceivers.add(receiver) }
    }

    internal fun unregisterAllReceivers() {
        val list: MutableList<BroadcastReceiver>? = registeredReceivers
        if (list == null) return
        val toUnregister = synchronized(list) { list.toList().also { list.clear() } }
        for (receiver in toUnregister) {
            LifecycleUtils.safeUnregisterReceiver(appContext, receiver, TAG)
        }
    }

    init {
        _wasAutoPaused.value = TrainingApplication.wasAutoPaused()
        lastObservedTrackingMode = TrainingApplication.getTrackingMode()
        _trackingMode.postValue(lastObservedTrackingMode)

        registerInternalReceiver(trackingModeReceiver, IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED))

        registerInternalReceiver(
            lapSummaryReceiver,
            IntentFilter(BANALService.LAP_SUMMARY)
        )

        registerInternalReceiver(
            altitudeCorrectionReceiver,
            IntentFilter(com.atrainingtracker.banalservice.devices.AttFusedDevice.ALTITUDE_CORRECTION_INTENT)
        )

        registerInternalReceiver(
            resetAccumulatorsReceiver,
            IntentFilter(BANALService.RESET_ACCUMULATORS_INTENT)
        )

        registerInternalReceiver(
            calibrationFactorChangedReceiver,
            IntentFilter(BANALService.CALIBRATION_FACTOR_CHANGED)
        )

        registerInternalReceiver(
            sportTypeChangedByUserReceiver,
            IntentFilter(BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT)
        )

        // Initial wheel position cache load off the main thread (ATT-7753 Finding 1 & 2)
        refreshWheelPositionsCache()

        // Observe equipment link changes reactively to keep the in-memory cache warm
        repositoryScope.launch {
            EquipmentRepository.equipmentLinksChanged.collect {
                refreshWheelPositionsCache()
                _serviceBinder.value?.let { refreshActiveSportTypeId(it, force = true) }
            }
        }

        // Observe sport-type changes reactively for live map theme resolution (REQ-MAP-082.3)
        repositoryScope.launch {
            SportTypesRepository.sportTypesChanged.collect {
                _serviceBinder.value?.let { refreshActiveSportTypeId(it, force = true) }
            }
        }

        // Observe persisted iTPMS baseline updates reactively (REQ-SEN-034.1)
        repositoryScope.launch {
            DeviceDataRepository.baselineCircumferenceChanged.collect { deviceId ->
                refreshItpmsBaselineForDevice(deviceId)
            }
        }

        checkAndTriggerRehydration()
        lifecycleCoordinator.attach()
        startObservingBANALService()
    }

    private fun releaseServiceConnectionLocked(unbindFromContext: Boolean) {
        _serviceBinder.value = null
        _isSearchingForNewDevices.value = false
        _searchingForDevice.value = null
        isBoundToBanalService = false
        isBinding = false
        pendingScopedSearchDeviceType = null
        if (unbindFromContext) {
            try { appContext.unbindService(banalServiceConnection) } catch (e: IllegalArgumentException) {
                runCatching { Log.e(TAG, "Service not registered or already unbound: ${e.message}") }
            }
            if (!TrainingApplication.isTracking()) {
                runCatching { appContext.stopService(Intent(appContext, BANALService::class.java)) }
            }
        }
    }

    private val banalServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? BANALService.BANALServiceComm
            if (DEBUG) Log.i(TAG, "onServiceConnected - binder=$binder")
            var pendingScopedSearch: DeviceType? = null
            val accepted = synchronized(connectionLock) {
                isBinding = false
                if (bindReferenceCount <= 0) {
                    releaseServiceConnectionLocked(unbindFromContext = true)
                    false
                } else {
                    isBoundToBanalService = true
                    _serviceBinder.value = binder
                    pendingScopedSearch = pendingScopedSearchDeviceType
                    pendingScopedSearchDeviceType = null
                    true
                }
            }
            if (!accepted) return
            if (binder != null) registeredRrBeatListeners.forEach { binder.addRrBeatListener(it) }
            pendingScopedSearch?.let { startSearchingForPairedDevices(it) }
            checkAndTriggerRehydration()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (DEBUG) Log.i(TAG, "onServiceDisconnected")
            synchronized(connectionLock) { releaseServiceConnectionLocked(unbindFromContext = false) }
        }
    }

    private fun bindLocked(): Boolean {
        bindReferenceCount++
        if (DEBUG) Log.i(TAG, "bindToBANALService() - count=$bindReferenceCount, isBound=$isBoundToBanalService")
        if (isBoundToBanalService || isBinding) return true
        isBinding = true
        var bound = false
        var bindCallCompleted = false
        try {
            val intent = Intent(appContext, BANALService::class.java)
            bound = appContext.bindService(intent, banalServiceConnection, Context.BIND_AUTO_CREATE)
            bindCallCompleted = true
        } finally {
            if (!bound && !isBoundToBanalService) {
                isBinding = false
                if (bindReferenceCount > 0) bindReferenceCount--
                if (bindCallCompleted) {
                    safeUnbindOnFailedBindLocked()
                }
            }
        }
        return bound || isBoundToBanalService
    }

    @Suppress("TooGenericExceptionCaught")
    private fun safeUnbindOnFailedBindLocked() {
        try {
            appContext.unbindService(banalServiceConnection)
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "unbindService after bindService()==false ignored: ${e.message}") }
        }
    }

    private fun decrementBindLocked(minCount: Int) {
        if (bindReferenceCount > minCount) bindReferenceCount--
        if (DEBUG) Log.i(TAG, "unbindFromBANALService() - count=$bindReferenceCount")
        if (bindReferenceCount == 0) {
            releaseServiceConnectionLocked(unbindFromContext = isBoundToBanalService || isBinding)
        }
    }

    fun bindToBANALService() { synchronized(connectionLock) { bindLocked() } }

    fun acquireForegroundHostBinding() {
        synchronized(connectionLock) {
            if (foregroundHostLeaseActive) return
            foregroundHostLeaseActive = true
            try {
                if (!bindLocked()) foregroundHostLeaseActive = false
            } catch (t: Throwable) {
                foregroundHostLeaseActive = false
                throw t
            }
        }
    }

    fun releaseForegroundHostBinding() {
        synchronized(connectionLock) {
            if (!foregroundHostLeaseActive) return
            foregroundHostLeaseActive = false
            decrementBindLocked(minCount = 0)
        }
    }

    fun unbindFromBANALService() {
        synchronized(connectionLock) { decrementBindLocked(minCount = if (foregroundHostLeaseActive) 1 else 0) }
    }

    fun forceUnbindFromBANALService() {
        synchronized(connectionLock) {
            if (DEBUG) {
                Log.i(TAG, "forceUnbindFromBANALService() - count=$bindReferenceCount, isBound=$isBoundToBanalService")
            }
            foregroundHostLeaseActive = false
            bindReferenceCount = 0
            releaseServiceConnectionLocked(unbindFromContext = isBoundToBanalService || isBinding)
        }
    }

    fun onActivityStarted() = lifecycleCoordinator.onAppForegrounded()
    fun onActivityStopped() = lifecycleCoordinator.onAppBackgrounded()
    fun onForegroundRouteChanged(route: String?) {
        lifecycleCoordinator.onRouteChanged(route)
        stoppingCoordinator.onForegroundRouteChanged(route)
    }
    @Suppress("TooGenericExceptionCaught")
    private fun drainPendingFilters(binder: BANALService.BANALServiceComm) {
        if (pendingFilters.isEmpty()) return
        for (key in pendingFilters.keys.toList()) {
            val filter = pendingFilters[key] ?: continue
            try {
                binder.createFilter(filter)
                pendingFilters.remove(key, filter)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w(TAG, "Failed to register pending filter $key (will retry): ${e.message}") }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun startObservingBANALService() {
        if (DEBUG) Log.i(TAG, "startObservingBANALService()")

        repositoryScope.launch {
            _serviceBinder.collectLatest { binder ->
                _isServiceConnected.value = (binder != null)
                if (binder != null) {
                    if (DEBUG) Log.i(TAG, "Starting observation loop for binder: $binder")
                    while (true) {
                        try {
                            drainPendingFilters(binder)
                            pollBinderTick(binder)
                        } catch (e: Exception) {
                            e.rethrowIfCancellation()
                            runCatching { Log.w(TAG, "Observation loop tick error (will retry): ${e.message}") }
                        }
                        delay(1000) // Pulse every second — strictly outside try/catch so errors never spin
                    }
                } else {
                    _isSearchingForNewDevices.value = false
                    _searchingForDevice.value = null
                    if (DEBUG) Log.i(TAG, "Binder is null, observation loop is suspended")
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun pollBinderTick(binder: BANALService.BANALServiceComm) {
        // --- ACTIVITY TYPE ---
        val activityType = binder.activityType
        if (_activityType.value != activityType) _activityType.value = activityType

        // --- FILTERED SENSOR DATA ---
        val newSensorData = binder.allFilteredSensorData
        if (newSensorData != null) {
            val sparklineUpdated = updateSparklineBuffers(newSensorData)
            _allFilteredSensorData.value = newSensorData
            if (sparklineUpdated) _sparklineTick.value += 1L
            if (newSensorData.any { it.sensorType == SensorType.W_PRIME_BAL && it.value is Number }) {
                _wPrimeTelemetryHeartbeat.value += 1L
            }
        }

        // --- DEVICE AND SENSOR STATUS ---
        _searchingForDevice.value = binder.nameOfSearchingDevice
        _isSearchingForNewDevices.value = binder.isSearchingForNewRemoteDevices()
        _bSportType.value = binder.bSportType
        _isUserSportLocked.value = binder.isUserSportLocked
        _explicitUserSportTypeId.value = binder.explicitUserSelectedSportTypeId.takeIf { it > 0L }
        val currentActiveIds = binder.databaseIdsOfActiveRemoteDevices ?: emptyList()
        if (_activeRemoteDevicesIds.value != currentActiveIds) {
            _activeRemoteDevicesIds.value = currentActiveIds
            refreshWheelPositionsCache()
            refreshAllItpmsBaselines()
        }
        refreshActiveSportTypeId(binder, force = false)
        _newlyFoundDevicesIds.value = binder.getIdsOfNewlyFoundDevices()

        val activeSensors = binder.availableSensorTypeSet?.toSet() ?: emptySet()
        _activeSensors.value = activeSensors

        val sourceMapping = mutableMapOf<SensorType, Long>()
        activeSensors.forEach { type -> sourceMapping[type] = binder.getSourceDeviceId(type) }
        _sensorSourceDeviceIds.value = sourceMapping

        _allActiveDevicesTelemetry.value = binder.activeDevicesIncludingSpeedAndLocationDevices?.map { device ->
            val (hrHealthTier, hrModality) = PrimaryHrSensorArbitrator.resolveDeviceHrTelemetryMetadata(device)
            DeviceTelemetry(
                deviceId = device.deviceId,
                mainValue = device.mainSensorData,
                allValues = device.allSensorData ?: emptyList(),
                batteryPercentage = device.batteryPercentage,
                hrHealthTier = hrHealthTier,
                hrModality = hrModality
            )
        } ?: emptyList()

        // --- LOCATION AND NAVIGATION ---
        val lat = binder.getBestSensorData(SensorType.LATITUDE)?.value as? Double
        val lon = binder.getBestSensorData(SensorType.LONGITUDE)?.value as? Double
        var locationChanged = false
        if (lat != null && lon != null && GeoUtils.isValidGpsCoordinate(lat, lon)) {
            val newLocation = LatLng(lat, lon)
            if (_currentLocation.value != newLocation) {
                _currentLocation.value = newLocation
                locationChanged = true
            }
        }
        _currentLocationAccuracy.value = (binder.getBestSensorData(SensorType.ACCURACY)?.value as? Number)?.toDouble()

        // --- PRIMARY METRICS ---
        val currentSpeed = binder.getBestSensorData(SensorType.SPEED_mps)?.value as? Double
        val currentAltitude = binder.getBestSensorData(SensorType.ALTITUDE)?.value as? Double
        val currentDistance = binder.getBestSensorData(SensorType.DISTANCE_m)?.value as? Double
        val distanceChanged = (currentDistance != null && currentDistance != _currentDistance.value)

        _currentSpeed.value = currentSpeed
        _currentAltitude.value = currentAltitude
        _currentBearing.value = binder.getBestSensorData(SensorType.BEARING)?.value as? Double
        _currentDistance.value = currentDistance
        _isAltimeterCalibrated.value = binder.isAltimeterCalibrated()

        appendLiveTrackAndPathPoint(currentSpeed, currentAltitude, currentDistance, locationChanged, distanceChanged)
        if (DEBUG) Log.i(TAG, "BANALService update loop - binder=$binder")
    }

    private fun appendLiveTrackAndPathPoint(
        currentSpeed: Double?, currentAltitude: Double?, currentDistance: Double?,
        locationChanged: Boolean, distanceChanged: Boolean
    ) {
        val location = _currentLocation.value ?: return
        if (TrainingApplication.getTrackingMode() != TrackingMode.TRACKING) return
        val isStationary = (currentSpeed ?: 0.0) <= SpeedAndLocationDevice.SPEED_ZERO_THRESHOLD
        if (locationChanged && !isWithinSpiderDeadband(isStationary, _currentTrack.value.lastOrNull(), location)) {
            synchronized(trackLock) { _currentTrack.value = appendToTrack(_currentTrack.value, location) }
        }
        if (locationChanged || distanceChanged) {
            appendLivePathPoint(location, isStationary, currentAltitude, currentDistance, distanceChanged)
        }
    }

    private fun appendLivePathPoint(
        location: LatLng, isStationary: Boolean, currentAltitude: Double?,
        currentDistance: Double?, distanceChanged: Boolean
    ) {
        val lastPathPoint = _currentPathPoints.value.lastOrNull()?.latLng
        if (!distanceChanged && isWithinSpiderDeadband(isStationary, lastPathPoint, location)) return
        val resolvedDistance = currentDistance ?: if (_currentPathPoints.value.isEmpty()) 0.0 else null
        if (resolvedDistance == null || !resolvedDistance.isFinite() || resolvedDistance < 0.0) return
        val newPathPoint = com.atrainingtracker.trainingtracker.ui.map.PathPoint(
            distance = resolvedDistance,
            latLng = location,
            altitude = currentAltitude?.takeIf { it.isFinite() }
        )
        val nowMs = wallClockMsProvider()
        synchronized(trackLock) {
            val prev = _currentPathPoints.value
            val updated = com.atrainingtracker.trainingtracker.ui.map.ElevationProfilePathSanitizer
                .appendMonotonicLivePathPoint(prev, newPathPoint, ::appendToTrack)
            if (updated !== prev) pathPointTimestampByDistance[resolvedDistance] = nowMs
            _currentPathPoints.value = updated
        }
    }

    private fun isWithinSpiderDeadband(isStationary: Boolean, previous: LatLng?, current: LatLng): Boolean {
        if (!isStationary || previous == null) return false
        val results = FloatArray(1)
        Location.distanceBetween(previous.latitude, previous.longitude, current.latitude, current.longitude, results)
        return results[0] <= SPIDER_JITTER_DEADBAND_METERS
    }

    private fun refreshActiveSportTypeId(binder: BANALService.BANALServiceComm, force: Boolean) {
        val userLocked = runCatchingCancellable { binder.userSelectedBSportType != null }.getOrDefault(false)
        val explicitId = if (userLocked) {
            runCatchingCancellable { binder.explicitUserSelectedSportTypeId }.getOrDefault(-1L)
        } else -1L
        val isExplicit = explicitId > 0L
        val activeIds = (runCatchingCancellable { binder.databaseIdsOfActiveRemoteDevices }
            .getOrNull() ?: emptyList()).toSet()
        val currentBSport = runCatchingCancellable { binder.bSportType }.getOrDefault(BSportType.UNKNOWN)
        val input = LiveSportTypeDetectionInput(userLocked, explicitId, activeIds, currentBSport, isExplicit)
        if (!force && input == lastSportDetectionInput) return
        lastSportDetectionInput = input
        val generation = activeSportTypeRefreshGeneration.incrementAndGet()

        if (isExplicit || activeIds.isEmpty()) {
            _activeSportTypeId.value = LiveSportTypeDetector.resolveLiveSportTypeId(input) { _, _ -> null }
            return
        }
        val job = repositoryScope.launch(Dispatchers.IO) {
            val resolved = runCatchingCancellable {
                val discovery = com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
                    .getInstance(appContext)
                LiveSportTypeDetector.resolveLiveSportTypeId(input) { ids, bSport ->
                    if (userLocked) discovery.resolveLiveLinkedSportTypeId(ids, bSport, true)
                    else discovery.resolveLiveLinkedSportTypeId(ids, bSport)
                }
            }.getOrNull()
            if (activeSportTypeRefreshGeneration.get() == generation) _activeSportTypeId.value = resolved
        }
        trackBackgroundIoJob(job)
    }

    /** Event-driven single-wheel raw GNSS sample forwarded by [ItpmsLocationBridge] (`REQ-SEN-040.2`). */
    @Suppress("LongParameterList")
    internal fun onRawGnssItpmsSample(
        wheelDevices: List<MyDevice>, interpolatedWheelDistances: Map<Long, Double>, location: LatLng,
        accuracyMeters: Double, bearingDeg: Double, speedMps: Double?, altitudeMeters: Double?,
        yawRateRadPerSec: Double?, timestampMonoMs: Long
    ) {
        ensureWheelCacheFreshForDevices(wheelDevices)
        itpmsCoordinator.processSingleWheelGnssSample(
            ItpmsTelemetryTick(
                wheelDevices, location, accuracyMeters, bearingDeg, speedMps, altitudeMeters,
                yawRateRadPerSec, timestampMonoMs, timestampMonoMs, interpolatedWheelDistances
            )
        )
    }

    /** 1-Hz GPS-free dual-wheel clock tick forwarded by [ItpmsLocationBridge] (`REQ-SEN-040.2`). */
    internal fun onDualWheelClockTick(
        wheelDevices: List<MyDevice>, speedMps: Double?, yawRateRadPerSec: Double?,
        bearingDeg: Double?, accuracyMeters: Double?, bearingTimestampMs: Long?, timestampMonoMs: Long
    ) {
        ensureWheelCacheFreshForDevices(wheelDevices)
        val currentEqId = activeEquipmentId
        itpmsCoordinator.processDualWheelClockTick(
            ItpmsTelemetryTick(
                wheelDevices, null, accuracyMeters, bearingDeg, speedMps, null,
                yawRateRadPerSec, timestampMonoMs, bearingTimestampMs
            )
        ) { dev -> resolveCachedWheelPosition(currentEqId, dev.deviceId) }
    }

    internal fun onWheelSensorDisconnected(sensorId: Long) = itpmsCoordinator.onWheelSensorDisconnected(sensorId)
    internal fun onItpmsNonTrackingTick(mode: TrackingMode) {
        if (mode == TrackingMode.PAUSED) itpmsCoordinator.breakAllSegments()
    }
    internal fun onItpmsNoActiveWheelDevices() = itpmsCoordinator.breakDualWheelSegment()

    private fun ensureWheelCacheFreshForDevices(wheelDevices: List<MyDevice>) {
        val ids = wheelDevices.map { it.deviceId }.filter { it > 0L }.toSet()
        if (ids.isNotEmpty() && ids != lastObservedItpmsWheelIds) {
            lastObservedItpmsWheelIds = ids
            refreshWheelPositionsCache()
            refreshAllItpmsBaselines()
        }
    }

    private fun resolveCachedWheelPosition(eqId: Long?, deviceId: Long): WheelPosition? =
        if (eqId != null && eqId > 0L) {
            cachedScopedWheelPositions[Pair(eqId, deviceId)] ?: cachedActiveWheelPositions[deviceId]
        } else cachedActiveWheelPositions[deviceId]

    @VisibleForTesting
    internal fun processItpmsTelemetryTick(
        wheelDevices: List<MyDevice>, location: LatLng?, accuracyMeters: Double?, bearingDeg: Double?,
        speedMps: Double?, altitudeMeters: Double?, yawRateRadPerSec: Double?,
        timestampMs: Long = System.currentTimeMillis(),
        bearingTimestampMs: Long? = if (bearingDeg != null) timestampMs else null
    ) {
        val currentEqId = activeEquipmentId
        itpmsCoordinator.processTelemetryTick(
            ItpmsTelemetryTick(
                wheelDevices, location, accuracyMeters, bearingDeg, speedMps, altitudeMeters,
                yawRateRadPerSec, timestampMs, bearingTimestampMs
            )
        ) { dev -> resolveCachedWheelPosition(currentEqId, dev.deviceId) }
    }

    /**
     * Reloads the persisted `baselineCircumference` for [deviceId] off the main thread via
     * [ItpmsSessionCoordinator] (`REQ-SEN-034.1`, `REQ-SEN-036.4`, `REQ-UI-2800.1`).
     */
    fun refreshItpmsBaselineForDevice(deviceId: Long) {
        itpmsCoordinator.refreshBaselineForDevice(deviceId)
    }

    /**
     * Reloads persisted `baselineCircumference` values off the main thread for all known/active wheel
     * devices via [ItpmsSessionCoordinator] (`REQ-SEN-034.1`, `REQ-SEN-036.4`, `REQ-UI-2800.1`).
     */
    fun refreshAllItpmsBaselines() {
        itpmsCoordinator.refreshAllBaselines()
    }

    @VisibleForTesting
    internal fun onItpmsTrackingStartedForTesting() {
        itpmsCoordinator.onTrackingStarted()
    }

    @VisibleForTesting
    internal fun simulateActiveEquipmentResolvedForTesting(
        equipmentId: Long?,
        activeDeviceIds: List<Long>? = null
    ) {
        if (activeDeviceIds != null) _activeRemoteDevicesIds.value = activeDeviceIds
        synchronized(wheelCacheLock) {
            wheelPositionsRefreshGeneration.incrementAndGet()
            activeEquipmentId = equipmentId
        }
        itpmsCoordinator.onActiveEquipmentResolved(equipmentId)
    }

    @VisibleForTesting
    internal fun onItpmsTrackingPausedForTesting() = itpmsCoordinator.breakAllSegments()

    fun clearBreadcrumbs() {
        if (DEBUG) Log.i(TAG, "clearBreadcrumbs()")
        synchronized(trackLock) {
            trackSessionGeneration.incrementAndGet()
            _currentTrack.value = emptyList()
            _currentPathPoints.value = emptyList()
            pathPointTimestampByDistance.clear()
            cachedRehydrationSamples = null
        }
        ItpmsLocationBridge.resetSessionState()
        lastObservedItpmsWheelIds = emptySet()
        itpmsCoordinator.clearSession()
        clearSparklineBuffers()
    }

    /** Discards any unconsumed pending iTPMS circumference snapshot (REQ-SEN-038.2, REQ-SEN-041.3). */
    fun discardPendingItpmsSnapshot() = itpmsCoordinator.discardPendingPersist()

    /** Clears in-memory iTPMS session/carry-over state when a device is unpaired or deleted (`REQ-SEN-041.4`). */
    internal fun onItpmsDeviceUnpairedOrDeleted(deviceId: Long) =
        itpmsCoordinator.onDeviceUnpairedOrDeleted(deviceId)

    /** Invalidates equipment carry-over, clearing live state only if active (`REQ-SEN-041.4`). */
    internal fun onItpmsEquipmentCarryOverCleared(equipmentId: Long) =
        itpmsCoordinator.onEquipmentCarryOverCleared(equipmentId)

    /** Refreshes in-memory wheel position mappings off the main thread (`REQ-SEN-030.2`, `REQ-SEN-040.2`, `.4`). */
    @Suppress("TooGenericExceptionCaught")
    fun refreshWheelPositionsCache() {
        val generation = wheelPositionsRefreshGeneration.incrementAndGet()
        trackBackgroundIoJob(repositoryScope.launch(Dispatchers.IO) {
            try {
                val eqRepo = EquipmentRepository.getInstance(appContext)
                val equipmentList = eqRepo.equipmentList.filter { !it.isRetired }
                val newScopedMap = mutableMapOf<Pair<Long, Long>, WheelPosition>()
                val activeDeviceIds = BANALService.getDeviceManager()?.databaseIdsOfActiveRemoteDevices
                    ?.toSet()?.takeIf { it.isNotEmpty() } ?: _activeRemoteDevicesIds.value.toSet()

                for (eq in equipmentList) {
                    for ((devId, pos) in eqRepo.getDeviceWheelPositionsForEquipment(eq.id)) {
                        newScopedMap[Pair(eq.id, devId)] = pos
                    }
                }
                val resolvedEqId = resolveUniqueBikeIdForDevices(activeDeviceIds, eqRepo, equipmentList)
                val newActiveDeviceMap = mutableMapOf<Long, WheelPosition>()
                if (resolvedEqId != null) {
                    for ((key, pos) in newScopedMap) {
                        if (key.first == resolvedEqId) newActiveDeviceMap[key.second] = pos
                    }
                } else {
                    for ((key, pos) in newScopedMap) newActiveDeviceMap.putIfAbsent(key.second, pos)
                }

                val committed = synchronized(wheelCacheLock) {
                    if (wheelPositionsRefreshGeneration.get() != generation) {
                        false
                    } else {
                        cachedScopedWheelPositions = newScopedMap.toMap()
                        activeEquipmentId = resolvedEqId
                        cachedActiveWheelPositions = newActiveDeviceMap.toMap()
                        true
                    }
                }
                if (committed && wheelPositionsRefreshGeneration.get() == generation) {
                    itpmsCoordinator.onActiveEquipmentResolved(resolvedEqId)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { if (DEBUG) Log.w(TAG, "Failed to refresh wheel positions cache: ${e.message}") }
            }
        })
    }

    private fun resolveUniqueBikeIdForDevices(
        deviceIds: Set<Long>,
        eqRepo: EquipmentRepository,
        nonRetiredEquipment: List<com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData>
    ): Long? {
        val activeBikes = if (deviceIds.isEmpty()) emptyList() else {
            nonRetiredEquipment.filter { it.sportType == BSportType.BIKE }
        }
        val bikeLinkedDevices = activeBikes.associate { it.id to eqRepo.getDeviceIdsForEquipment(it.id).toSet() }
        val nonEmptyPerDeviceBikeSets = deviceIds.mapNotNull { devId ->
            activeBikes.filter { bikeLinkedDevices[it.id]?.contains(devId) == true }.map { it.id }.toSet()
                .takeIf { it.isNotEmpty() }
        }
        val intersection = if (nonEmptyPerDeviceBikeSets.isEmpty()) {
            emptySet()
        } else {
            nonEmptyPerDeviceBikeSets.reduce { acc, set -> acc intersect set }
        }
        return if (intersection.size == 1) intersection.first() else null
    }

    private fun resolveUniqueBikeIdForWheelDevices(convergedWheelIds: Set<Long>): Long? = runCatching {
        if (convergedWheelIds.isEmpty()) null else {
            val eqRepo = EquipmentRepository.getInstance(appContext)
            resolveUniqueBikeIdForDevices(convergedWheelIds, eqRepo, eqRepo.equipmentList.filter { !it.isRetired })
        }
    }.getOrNull()

    @androidx.annotation.VisibleForTesting
    fun setCachedWheelPosition(deviceId: Long, position: WheelPosition, equipmentId: Long? = null) {
        synchronized(wheelCacheLock) {
            wheelPositionsRefreshGeneration.incrementAndGet()
            cachedActiveWheelPositions = cachedActiveWheelPositions + (deviceId to position)
            if (equipmentId != null) {
                cachedScopedWheelPositions = cachedScopedWheelPositions + (Pair(equipmentId, deviceId) to position)
                activeEquipmentId = equipmentId
            }
        }
    }

    /** Persists converged wheel circumferences into WheelCircumferenceHistory (`REQ-SEN-030.3`, `REQ-SEN-040.4`). */
    @JvmOverloads
    fun persistConvergedCircumferences(
        equipmentId: Long? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): List<Long> {
        val targetEqId = equipmentId?.takeIf { it > 0L } ?: activeEquipmentId
        return itpmsCoordinator.persistConvergedCircumferences(
            targetEquipmentId = targetEqId,
            positionLookup = { eqId, devId ->
                cachedScopedWheelPositions[Pair(eqId, devId)]
                    ?: cachedActiveWheelPositions[devId]
                    ?: EquipmentRepository.getInstance(appContext).getWheelPosition(eqId, devId)
                    ?: WheelPosition.UNSPECIFIED
            },
            timestampMs = timestampMs,
            fallbackEquipmentResolver = { convergedWheelIds -> resolveUniqueBikeIdForWheelDevices(convergedWheelIds) }
        )
    }

    /**
     * Registers or retrieves a singleton-managed LiveSparklineBuffer for a cockpit tile (REQ-TRK-059.6, ATT-6710).
     */
    @JvmOverloads
    fun registerSparklineBuffer(
        sensorFieldId: Long,
        horizonSeconds: Int,
        sensorType: SensorType,
        filterType: FilterType,
        filterConstant: Double,
        sourceDeviceName: String?,
        sourceDeviceId: Long = -1L
    ): LiveSparklineBuffer {
        val configHash = Objects.hash(sensorType, filterType, filterConstant, sourceDeviceName)
        val deviceIdHash = if (sourceDeviceId > 0L) {
            Objects.hash(sensorType, filterType, filterConstant, sourceDeviceId)
        } else 0
        val matchingExisting = sparklineBuffers[sensorFieldId]?.takeIf {
            it.matchesRegistration(sensorType, filterType, filterConstant, sourceDeviceName, sourceDeviceId)
        }
        if (matchingExisting != null && matchingExisting.horizonSeconds == horizonSeconds) {
            return matchingExisting.buffer
        }
        val buffer = LiveSparklineBuffer(horizonSeconds)
        if (matchingExisting != null) {
            buffer.transferFrom(matchingExisting.buffer)
        } else {
            synchronized(trackLock) {
                cachedRehydrationSamples?.let { cached ->
                    val metricValues = cached.mapNotNull { extractSampleValueForSensorType(it, sensorType) }
                    if (metricValues.isNotEmpty()) {
                        buffer.backfillHistoricalSamples(metricValues)
                    }
                }
            }
        }
        sparklineBuffers[sensorFieldId] = SparklineRegistration(
            sensorFieldId = sensorFieldId,
            horizonSeconds = horizonSeconds,
            sensorType = sensorType,
            filterType = filterType,
            filterConstant = filterConstant,
            sourceDeviceName = sourceDeviceName,
            configHash = configHash,
            buffer = buffer,
            sourceDeviceId = sourceDeviceId,
            deviceIdHash = deviceIdHash
        )
        return buffer
    }

    /**
     * Removes a sparkline buffer registration when a tile is reconfigured or deleted.
     */
    fun removeSparklineBuffer(sensorFieldId: Long) {
        sparklineBuffers.remove(sensorFieldId)
    }

    /**
     * Returns an immutable snapshot list of sparkline samples for a sensorFieldId, or emptyList() if not registered.
     */
    fun getSparklineSamples(sensorFieldId: Long): List<Float> {
        return sparklineBuffers[sensorFieldId]?.buffer?.getSamples() ?: emptyList()
    }

    /**
     * Returns the elapsed temporal span in seconds for a sensorFieldId, or 0 if not registered (REQ-TRK-059.9, ATT-6695).
     */
    fun getSparklineSpanSeconds(sensorFieldId: Long): Int {
        return sparklineBuffers[sensorFieldId]?.buffer?.currentSpanSeconds ?: 0
    }

    /**
     * Returns the LiveSparklineBuffer instance for a sensorFieldId, if registered.
     */
    fun getSparklineBuffer(sensorFieldId: Long): LiveSparklineBuffer? {
        return sparklineBuffers[sensorFieldId]?.buffer
    }

    /**
     * Resets all registered sparkline buffers (REQ-TRK-059.6, ATT-6710).
     */
    fun clearSparklineBuffers() {
        synchronized(trackLock) {
            sparklineBuffers.values.forEach { it.buffer.clear() }
            cachedRehydrationSamples = null
        }
    }

    /**
     * Feeds incoming filtered sensor data to active sparkline buffers (REQ-TRK-059.6, ATT-6710, REQ-UI-2800.3).
     *
     * @return `true` if at least one registered sparkline buffer appended a sample.
     */
    fun updateSparklineBuffers(sensorDataList: List<FilteredSensorData<*>>): Boolean {
        if (sparklineBuffers.isEmpty() || sensorDataList.isEmpty()) return false
        var updated = false
        for (sensorData in sensorDataList) {
            val numericVal = (sensorData.value as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: continue
            for (reg in sparklineBuffers.values) {
                if (reg.matchesSensorData(sensorData)) {
                    reg.buffer.addSample(numericVal)
                    updated = true
                }
            }
        }
        return updated
    }

    @VisibleForTesting
    internal fun recordPathPointTimestampForTesting(distance: Double, timestampMs: Long) {
        synchronized(trackLock) { pathPointTimestampByDistance[distance] = timestampMs }
    }

    /**
     * REQ-TRK-047.2: Retroactively adjusts recorded path points for the live cockpit elevation profile.
     * When t0Ms <= 0, applies uniform shift (Case A).
     * When t0Ms > 0, applies piecewise-linear drift interpolation across [t0, t1] (Case B).
     */
    fun applyRetroactiveAltitudeCorrection(deltaOffset: Double, t0Ms: Long = -1L, t1Ms: Long = -1L) {
        synchronized(trackLock) {
            val currentPoints = _currentPathPoints.value
            if (currentPoints.isEmpty()) return
            val updatedPoints = applyRetroactiveAltitudeDrift(
                currentPoints, pathPointTimestampByDistance, deltaOffset, t0Ms, t1Ms
            )
            if (updatedPoints !== currentPoints) {
                _currentPathPoints.value = SnapshotChunkedList.from(updatedPoints)
            }
        }
    }

    private fun <T> appendToTrack(current: List<T>, element: T): SnapshotChunkedList<T> {
        return if (current is SnapshotChunkedList<T>) {
            current.append(element)
        } else {
            SnapshotChunkedList.from(current).append(element)
        }
    }

    private fun isActiveTrackingMode(): Boolean {
        val mode = TrainingApplication.getTrackingMode()
        return mode == TrackingMode.TRACKING || mode == TrackingMode.PAUSED
    }

    /**
     * Checks if active session requires telemetry rehydration on process restart / reconnect (REQ-TRK-080.1, ATT-7877).
     */
    @Suppress("TooGenericExceptionCaught")
    fun checkAndTriggerRehydration() {
        val mode = TrainingApplication.getTrackingMode()
        val skip = (mode != TrackingMode.TRACKING && mode != TrackingMode.PAUSED) || _currentTrack.value.isNotEmpty()
        if (skip || !isRehydrating.compareAndSet(false, true)) return

        val expectedGeneration = trackSessionGeneration.get()
        trackBackgroundIoJob(repositoryScope.launch(Dispatchers.IO) {
            try {
                if (trackSessionGeneration.get() != expectedGeneration || !isActiveTrackingMode()) return@launch
                val activeWorkoutId = TrainingApplication.getActiveWorkoutID()
                val baseFileName = if (activeWorkoutId > 0) {
                    WorkoutSummariesDatabaseManager.getInstance(appContext).getBaseFileName(activeWorkoutId)
                } else {
                    WorkoutRepository.getInstance(appContext).getResumedWorkoutState()?.baseFileName
                }

                if (!baseFileName.isNullOrBlank()) {
                    rehydrateActiveWorkoutTelemetryInternal(baseFileName, expectedGeneration)
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { if (DEBUG) Log.w(TAG, "Telemetry rehydration skipped", e) }
            } finally {
                isRehydrating.set(false)
            }
        })
    }

    /**
     * Asynchronously rehydrates GPS track breadcrumbs, elevation path points, and sparkline buffers
     * from WorkoutSamples.db for an active resumed workout session (REQ-TRK-080, ATT-7877).
     *
     * @param baseFileName SQLite table base file name for active workout.
     */
    suspend fun rehydrateActiveWorkoutTelemetry(baseFileName: String) = withContext(Dispatchers.IO) {
        rehydrateActiveWorkoutTelemetryInternal(baseFileName, trackSessionGeneration.get())
    }

    private fun toValidHistoricalPathPoint(
        s: WorkoutTelemetrySample,
        historicalTimestamps: MutableMap<Double, Long>
    ): com.atrainingtracker.trainingtracker.ui.map.PathPoint? =
        if (s.latitude == null || s.longitude == null || !GeoUtils.isValidGpsCoordinate(s.latitude, s.longitude)) {
            null
        } else if (s.distanceMeters == null || !s.distanceMeters.isFinite()) {
            null
        } else {
            val tsMs = parseWorkoutSampleTimeMs(s.timeString)
            if (tsMs > 0L) historicalTimestamps.putIfAbsent(s.distanceMeters, tsMs)
            com.atrainingtracker.trainingtracker.ui.map.PathPoint(
                distance = s.distanceMeters,
                latLng = LatLng(s.latitude, s.longitude),
                altitude = s.altitude?.takeIf { it.isFinite() }
            )
        }

    private suspend fun rehydrateActiveWorkoutTelemetryInternal(baseFileName: String, expectedGeneration: Long) {
        if (baseFileName.isBlank()) return
        val samples = workoutSamplesRepo.getSamples(baseFileName)
        if (samples.isEmpty()) return

        val historicalTrack = samples.mapNotNull { s ->
            if (s.latitude != null && s.longitude != null && GeoUtils.isValidGpsCoordinate(s.latitude, s.longitude)) {
                LatLng(s.latitude, s.longitude)
            } else null
        }
        val historicalTimestamps = HashMap<Double, Long>()
        val historicalPathPoints = samples.mapNotNull { toValidHistoricalPathPoint(it, historicalTimestamps) }

        synchronized(trackLock) {
            if (trackSessionGeneration.get() != expectedGeneration || !isActiveTrackingMode()) return@synchronized
            cachedRehydrationSamples = samples
            _currentTrack.value = SnapshotChunkedList.from(mergeRehydratedTrack(historicalTrack, _currentTrack.value))
            val mergedPathPoints = com.atrainingtracker.trainingtracker.ui.map.ElevationProfilePathSanitizer
                .mergeRehydratedPathPoints(historicalPathPoints, _currentPathPoints.value)
            _currentPathPoints.value = SnapshotChunkedList.from(mergedPathPoints)
            for ((dist, tsMs) in historicalTimestamps) pathPointTimestampByDistance.putIfAbsent(dist, tsMs)
            backfillSparklinesLocked(samples)
        }
    }

    private fun backfillSparklinesLocked(samples: List<WorkoutTelemetrySample>) {
        for (reg in sparklineBuffers.values) {
            val metricValues = samples.mapNotNull { extractSampleValueForSensorType(it, reg.sensorType) }
            if (metricValues.isNotEmpty()) reg.buffer.backfillHistoricalSamples(metricValues)
        }
    }

    private fun extractSampleValueForSensorType(sample: WorkoutTelemetrySample, sensorType: SensorType): Float? {
        return when (sensorType) {
            SensorType.HR -> sample.heartRate?.toFloat()
            SensorType.SPEED_mps -> sample.speedMps?.toFloat()
            SensorType.POWER -> sample.powerWatts?.toFloat()
            SensorType.CADENCE -> sample.cadenceRpm?.toFloat()
            SensorType.ALTITUDE -> sample.altitude?.toFloat()
            SensorType.DISTANCE_m -> sample.distanceMeters?.toFloat()
            else -> null
        }?.takeIf { it.isFinite() }
    }

    // --- Helper methods to communicate with BANALService via Binder ---

    fun createFilter(filterData: FilterData) {
        _serviceBinder.value?.let {
            it.createFilter(filterData)
            return
        }
        val key = filterData.hashKey
        pendingFilters[key] = filterData
        _serviceBinder.value?.let { live -> pendingFilters.remove(key)?.let { live.createFilter(it) } }
    }

    fun setUserSelectedSportType(bSportType: BSportType) {
        _bSportType.value = bSportType
        _isUserSportLocked.value = true
        _explicitUserSportTypeId.value = null
        val binder = _serviceBinder.value
        if (binder != null) binder.setUserSelectedSportType(bSportType) else _activeSportTypeId.value = null
    }

    /** Locks an explicit detailed `SportType` over sensors & base-sport defaults (`REQ-TRK-104.3`). */
    fun setUserSelectedSportTypeId(sportTypeId: Long) {
        if (sportTypeId <= 0L) {
            clearUserSelectedSportType()
            return
        }
        _isUserSportLocked.value = true
        _explicitUserSportTypeId.value = sportTypeId
        _activeSportTypeId.value = sportTypeId
        _serviceBinder.value?.setUserSelectedSportTypeId(sportTypeId)
    }

    /** Active user-locked sport, falling back to optimistic lock during async DB resolution (`REQ-SEN-043.3`). */
    fun getUserSelectedBSportType(): BSportType? =
        _serviceBinder.value?.userSelectedBSportType ?: if (_isUserSportLocked.value) _bSportType.value else null

    /** Releases manual sport lock back to automatic detection (`REQ-SEN-043.2`, `REQ-SEN-043.3`). */
    fun clearUserSelectedSportType() {
        _isUserSportLocked.value = false
        _explicitUserSportTypeId.value = null
        val binder = _serviceBinder.value ?: run {
            _bSportType.value = BSportType.UNKNOWN
            _activeSportTypeId.value = null
            return
        }
        binder.clearUserSelectedSportType()
        _bSportType.value = binder.bSportType
        refreshActiveSportTypeId(binder, force = true)
    }

    /**
     * REQ-TRK-077.1: Sets indoor workout mode via [BANALService.BANALServiceComm].
     */
    fun setIndoorMode(isIndoor: Boolean) {
        _serviceBinder.value?.setIndoorMode(isIndoor)
    }

    /**
     * REQ-TRK-077.1: Returns whether indoor mode is active on the connected service binder.
     */
    fun isIndoorMode(): Boolean {
        return _serviceBinder.value?.isIndoorMode() ?: false
    }

    /**
     * REQ-TRK-077.1: Updates indoor mode based on the given sport type id via [BANALService.BANALServiceComm].
     */
    fun updateIndoorModeForSportType(sportTypeId: Long) {
        _serviceBinder.value?.updateIndoorModeForSportType(sportTypeId)
    }

    fun startSearchingForPairedDevices() = sendPairedDeviceSearchBroadcast(null, manual = true)

    /** Requests paired-device search, optionally scoped to [deviceTypeFilter] (`REQ-CON-076.1`). */
    fun startSearchingForPairedDevices(deviceTypeFilter: DeviceType?) =
        sendPairedDeviceSearchBroadcast(deviceTypeFilter, manual = false)

    private fun sendPairedDeviceSearchBroadcast(deviceTypeFilter: DeviceType?, manual: Boolean) {
        synchronized(connectionLock) {
            pendingScopedSearchDeviceType = if (_serviceBinder.value == null) deviceTypeFilter else null
        }
        val intent = Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES).apply {
            deviceTypeFilter?.let { putExtra(BANALService.EXTRA_SEARCH_DEVICE_TYPE, it.name) }
            if (manual) putExtra(BANALService.EXTRA_MANUAL_SEARCH, true)
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    fun startSearchingForNewDevices(protocol: Protocol, deviceType: DeviceType) {
        val intent = Intent(BANALService.START_SEARCHING_FOR_NEW_DEVICES_INTENT).apply {
            putExtra(BANALService.PROTOCOL, protocol.name)
            putExtra(BANALService.DEVICE_TYPE, deviceType.name)
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    fun stopSearchingForNewDevices() {
        sendBroadcast(BANALService.STOP_SEARCHING_FOR_NEW_DEVICES_INTENT)
    }

    /**
     * Dispatches altimeter calibration with the specified reference altitude (REQ-UI-199).
     *
     * @param altitude Target reference altitude in meters.
     * @return true if calibration was accepted/applied, false if service is unbound.
     */
    fun calibrateAltimeter(altitude: Double): Boolean {
        val binder = _serviceBinder.value ?: return false
        val success = binder.calibrateAltimeter(altitude)
        _isAltimeterCalibrated.value = binder.isAltimeterCalibrated()
        return success
    }

    /**
     * Simple internal helper to send a broadcast within the application package
     */
    private fun sendBroadcast(action: String) {
        val intent = Intent(action).apply {
            `package` = appContext.packageName
        }
        appContext.sendBroadcast(intent)
    }

    /**
     * Subscribes an [RrBeatListener] to the stream of raw RR beat events.
     * Re-attaches automatically when reconnecting to BANALService (REQ-PER-032.3).
     */
    fun addRrBeatListener(listener: RrBeatListener) {
        registeredRrBeatListeners.add(listener)
        _serviceBinder.value?.addRrBeatListener(listener)
    }

    /**
     * Unsubscribes an [RrBeatListener] from the stream of raw RR beat events.
     */
    fun removeRrBeatListener(listener: RrBeatListener) {
        registeredRrBeatListeners.remove(listener)
        _serviceBinder.value?.removeRrBeatListener(listener)
    }

    /** Triggers lazy initialization of location devices after runtime permission grant (`REQ-STB-040.4`). */
    fun checkOrInitializeLocationDevices() { BANALService.checkOrInitializeLocationDevices() }

    /** Resolves current HRV signal quality and artifact rate for [deviceName] once per tick (`REQ-STB-040.1`). */
    fun resolveHrvDeviceStatus(deviceName: String?): HrvDeviceStatus {
        val provider = HrvDeviceLookup.resolveProvider(BANALService.getDeviceManager(), deviceName)
        return HrvDeviceStatus(provider?.signalQualityResult?.status, provider?.latestArtifactRatePercent)
    }

    data class HrvDeviceStatus(
        val signalQualityStatus: HrvSignalQualityStatus? = null,
        val artifactRatePercent: Double? = null
    )

    companion object {
        private const val TAG = "BANALServiceRepository"
        private const val SPIDER_JITTER_DEADBAND_METERS = 3.0f
        private val DEBUG = BANALService.getDebug(true)

        @Volatile
        private var INSTANCE: BANALServiceRepository? = null

        @VisibleForTesting @Volatile internal var dispatcherOverrideForTesting: CoroutineDispatcher? = null
        @VisibleForTesting
        fun setDispatcherForTesting(dispatcher: CoroutineDispatcher?) {
            dispatcherOverrideForTesting = dispatcher
        }
        @JvmStatic internal fun getExistingInstanceOrNull(): BANALServiceRepository? = INSTANCE
        @JvmStatic fun onTrackingAbortedIfInitialized() { INSTANCE?.onTrackingAborted() }
        fun getInstance(context: Context): BANALServiceRepository =
            INSTANCE ?: synchronized(this) { INSTANCE ?: BANALServiceRepository(context).also { INSTANCE = it } }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: BANALServiceRepository? = null) {
            val previous = synchronized(this) {
                val prev = INSTANCE
                INSTANCE = newInstance
                if (newInstance == null) dispatcherOverrideForTesting = null
                prev
            }
            if (previous != null && previous !== newInstance) {
                runCatching {
                    @Suppress("USELESS_CAST")
                    (previous.lifecycleCoordinator as BanalServiceLifecycleCoordinator?)?.detach()
                    previous.unregisterAllReceivers()
                    @Suppress("USELESS_CAST")
                    (previous.pendingFilters as MutableMap<*, *>?)?.clear()
                    val scope: CoroutineScope? = previous.repositoryScope
                    val scopeJob = scope?.coroutineContext?.get(Job)
                    val shouldJoinScope = scopeJob != null && previous.repositoryDispatcher === Dispatchers.Default
                    scope?.cancel()
                    val ioJobs = (previous.backgroundIoJobs as MutableSet<Job>?)?.toList().orEmpty()
                    ioJobs.forEach { it.cancel() }
                    if (shouldJoinScope || ioJobs.isNotEmpty()) {
                        runBlocking {
                            withTimeoutOrNull(2_000L) {
                                ioJobs.forEach { it.join() }
                                if (shouldJoinScope) scopeJob.join()
                            }
                        }
                    }
                }
            }
        }
    }
}
