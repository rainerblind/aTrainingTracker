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
import com.atrainingtracker.util.safeStartService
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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.tracking.LiveSparklineBuffer
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList
import com.google.android.gms.maps.model.LatLng
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap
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

    @Volatile
    private var cachedRehydrationSamples: List<WorkoutTelemetrySample>? = null

    @Volatile
    private var isRehydrating = false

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
    // Guard to prevent multiple simultaneous bind attempts during app startup
    private var isBinding = false
    // Reference count to manage multiple ViewModels binding/unbinding
    private var bindReferenceCount = 0
    private val registeredRrBeatListeners = java.util.concurrent.CopyOnWriteArraySet<RrBeatListener>()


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

    // --- Cached Wheel Positions & Active Equipment (REQ-SEN-030.2, ATT-7753 Finding 1 & 2) ---
    private val cachedActiveWheelPositions = ConcurrentHashMap<Long, WheelPosition>()
    private val cachedScopedWheelPositions = ConcurrentHashMap<Pair<Long, Long>, WheelPosition>()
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
            if (newTrackingMode == TrackingMode.READY) clearBreadcrumbs()
            val wasIdle = previousMode == TrackingMode.READY
            val isActive = newTrackingMode == TrackingMode.TRACKING || newTrackingMode == TrackingMode.PAUSED
            if (wasIdle && isActive) {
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
        _lapEvent.value = null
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
        if (android.os.Build.VERSION.SDK_INT == 0) {
            // Plain JVM unit test stub where Process.myPid() inside ContextCompat is not mocked
            return
        }
        androidx.core.content.ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    init {
        _wasAutoPaused.value = TrainingApplication.wasAutoPaused()
        lastObservedTrackingMode = TrainingApplication.getTrackingMode()
        _trackingMode.postValue(lastObservedTrackingMode)

        registerInternalReceiver(
            trackingModeReceiver,
            IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED)
        )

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

        // Start the long-lived observation loop that reacts to the binder state.
        // It will automatically start/stop based on whether we are connected to the service.
        startObservingBANALService()
    }

    // Handles the low-level Android Service Connection
    private val banalServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? BANALService.BANALServiceComm
            if (DEBUG) Log.i(TAG, "onServiceConnected - binder=$binder")
            val shouldUnbindLate = synchronized(connectionLock) {
                isBinding = false
                if (bindReferenceCount <= 0) {
                    isBoundToBanalService = false
                    _serviceBinder.value = null
                    true
                } else {
                    isBoundToBanalService = true
                    _serviceBinder.value = binder // This "wakes up" the observation loop
                    false
                }
            }
            if (shouldUnbindLate) {
                try {
                    appContext.unbindService(this)
                } catch (e: IllegalArgumentException) {
                    Log.e(TAG, "Late unbindService skipped: ${e.message}")
                }
                return
            }
            if (binder != null) {
                registeredRrBeatListeners.forEach { binder.addRrBeatListener(it) }
            }
            checkAndTriggerRehydration()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (DEBUG) Log.i(TAG, "onServiceDisconnected")
            synchronized(connectionLock) {
                _serviceBinder.value = null // This suspends the observation loop
                isBoundToBanalService = false
                isBinding = false
            }
        }
    }

    /**
     * Binds the repository to the BANALService. 
     * Uses startService first to ensure the service remains alive even if the Activity unbinds.
     */
    fun bindToBANALService() {
        val shouldBind = synchronized(connectionLock) {
            bindReferenceCount++
            if (DEBUG) Log.i(TAG, "bindToBANALService() - count=$bindReferenceCount, isBound=$isBoundToBanalService")
            if (!isBoundToBanalService && !isBinding) {
                isBinding = true
                true
            } else {
                false
            }
        }
        if (shouldBind) {
            val intent = Intent(appContext, BANALService::class.java)
            var bound = false
            try {
                appContext.safeStartService(intent, TAG)
                bound = appContext.bindService(intent, banalServiceConnection, Context.BIND_AUTO_CREATE)
            } finally {
                if (!bound) {
                    synchronized(connectionLock) {
                        if (!isBoundToBanalService) {
                            isBinding = false
                        }
                    }
                }
            }
        }
    }

    /**
     * Unbinds from the service. The observation loop will automatically stop.
     */
    fun unbindFromBANALService() {
        val shouldUnbind = synchronized(connectionLock) {
            if (bindReferenceCount > 0) bindReferenceCount--
            if (DEBUG) Log.i(TAG, "unbindFromBANALService() - count=$bindReferenceCount")
            if (bindReferenceCount == 0 && (isBoundToBanalService || isBinding)) {
                _serviceBinder.value = null
                isBoundToBanalService = false
                isBinding = false
                true
            } else {
                false
            }
        }
        if (shouldUnbind) {
            try {
                appContext.unbindService(banalServiceConnection)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Service not registered or already unbound: ${e.message}")
            }
        }
    }

    /**
     * Forcibly unbinds the repository from BANALService, resetting bindReferenceCount to 0
     * and releasing the service connection when idle (REQ-TRK-049.2).
     */
    fun forceUnbindFromBANALService() {
        val shouldUnbind = synchronized(connectionLock) {
            if (DEBUG) Log.i(TAG, "forceUnbindFromBANALService() - resetting count=$bindReferenceCount, isBound=$isBoundToBanalService, isBinding=$isBinding")
            bindReferenceCount = 0
            if (isBoundToBanalService || isBinding) {
                _serviceBinder.value = null
                isBoundToBanalService = false
                isBinding = false
                true
            } else {
                false
            }
        }
        if (shouldUnbind) {
            try {
                appContext.unbindService(banalServiceConnection)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Service not registered or already unbound: ${e.message}")
            }
        }
    }

    /**
     * The main observation loop. Using collectLatest on the binder flow ensures that:
     * 1. A single continuous loop runs as long as we have a binder.
     * 2. The loop is automatically cancelled if the binder becomes null (unbinding).
     * 3. We avoid "zombie" loops logging in the background after app shutdown.
     */
    private fun startObservingBANALService() {
        if (DEBUG) Log.i(TAG, "startObservingBANALService()")

        repositoryScope.launch {
            _serviceBinder.collectLatest { binder ->
                _isServiceConnected.value = (binder != null)
                if (binder != null) {
                    if (DEBUG) Log.i(TAG, "Starting observation loop for binder: $binder")
                    for (key in pendingFilters.keys.toList()) {
                        pendingFilters.remove(key)?.let { binder.createFilter(it) }
                    }
                    while (true) {
                        // --- ACTIVITY TYPE ---
                        val activityType = binder.activityType
                        if (_activityType.value != activityType) {
                            _activityType.value = activityType
                        }

                        // --- FILTERED SENSOR DATA ---
                        val newSensorData = binder.allFilteredSensorData
                        if (newSensorData != null) {
                            val sparklineUpdated = updateSparklineBuffers(newSensorData)
                            _allFilteredSensorData.value = newSensorData
                            if (sparklineUpdated) {
                                _sparklineTick.value += 1L
                            }
                            if (newSensorData.any { it.sensorType == SensorType.W_PRIME_BAL && it.value is Number }) {
                                _wPrimeTelemetryHeartbeat.value += 1L
                            }
                        }

                        // --- DEVICE AND SENSOR STATUS ---
                        _searchingForDevice.value = binder.nameOfSearchingDevice
                        _isSearchingForNewDevices.value = binder.isSearchingForNewRemoteDevices()
                        _bSportType.value = binder.bSportType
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

                        // Update source device mapping for active sensors
                        val sourceMapping = mutableMapOf<SensorType, Long>()
                        activeSensors.forEach { type ->
                            sourceMapping[type] = binder.getSourceDeviceId(type)
                        }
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
                        val latData = binder.getBestSensorData(SensorType.LATITUDE)
                        val lonData = binder.getBestSensorData(SensorType.LONGITUDE)

                        var locationChanged = false
                        if (latData?.value is Double && lonData?.value is Double) {
                            val newLocation = LatLng(latData.value as Double, lonData.value as Double)
                            if (_currentLocation.value != newLocation) {
                                _currentLocation.value = newLocation
                                locationChanged = true
                            }
                        }

                        val currentAccuracy = (binder.getBestSensorData(SensorType.ACCURACY)?.value as? Number)?.toDouble()
                        _currentLocationAccuracy.value = currentAccuracy

                        // --- PRIMARY METRICS ---
                        val currentSpeed = binder.getBestSensorData(SensorType.SPEED_mps)?.value as? Double
                        val currentAltitude = binder.getBestSensorData(SensorType.ALTITUDE)?.value as? Double
                        val currentDistance = binder.getBestSensorData(SensorType.DISTANCE_m)?.value as? Double

                        val distanceChanged = (currentDistance != null && currentDistance != _currentDistance.value)

                        _currentSpeed.value = currentSpeed
                        _currentAltitude.value = currentAltitude
                        val bearingData = binder.getBestSensorData(SensorType.BEARING)
                        _currentBearing.value = bearingData?.value as? Double
                        _currentDistance.value = currentDistance
                        _isAltimeterCalibrated.value = binder.isAltimeterCalibrated()

                        // REQ-TRK-048.5: Suppress appending redundant track breadcrumbs when stationary and within deadband (3.0m)
                        val location = _currentLocation.value
                        val isStationary = (currentSpeed ?: 0.0) <= SpeedAndLocationDevice.SPEED_ZERO_THRESHOLD
                        if (location != null && locationChanged) {
                            val lastTrackPoint = _currentTrack.value.lastOrNull()
                            var isSpiderJitter = false
                            if (isStationary && lastTrackPoint != null) {
                                val distanceResults = FloatArray(1)
                                Location.distanceBetween(
                                    lastTrackPoint.latitude, lastTrackPoint.longitude,
                                    location.latitude, location.longitude,
                                    distanceResults
                                )
                                if (distanceResults[0] <= 3.0f) {
                                    isSpiderJitter = true
                                }
                            }

                            if (!isSpiderJitter && TrainingApplication.getTrackingMode() == TrackingMode.TRACKING) {
                                synchronized(trackLock) {
                                    _currentTrack.value = appendToTrack(_currentTrack.value, location)
                                }
                            }
                        }

                        // REQ-TRK-042.1 & REQ-TRK-048.5: Only append PathPoint when location is valid and not stationary spider jitter
                        if (TrainingApplication.getTrackingMode() == TrackingMode.TRACKING && location != null && (locationChanged || distanceChanged)) {
                            val lastPathPoint = _currentPathPoints.value.lastOrNull()?.latLng
                            var isPathJitter = false
                            if (isStationary && !distanceChanged && lastPathPoint != null) {
                                val distanceResults = FloatArray(1)
                                Location.distanceBetween(
                                    lastPathPoint.latitude, lastPathPoint.longitude,
                                    location.latitude, location.longitude,
                                    distanceResults
                                )
                                if (distanceResults[0] <= 3.0f) {
                                    isPathJitter = true
                                }
                            }

                            if (!isPathJitter) {
                                val resolvedDistance = currentDistance ?: if (_currentPathPoints.value.isEmpty()) 0.0 else null
                                if (resolvedDistance != null && resolvedDistance.isFinite() && resolvedDistance >= 0.0) {
                                    val newPathPoint = com.atrainingtracker.trainingtracker.ui.map.PathPoint(
                                        distance = resolvedDistance, latLng = location, altitude = currentAltitude
                                    )
                                    synchronized(trackLock) {
                                        _currentPathPoints.value = com.atrainingtracker.trainingtracker.ui.map.ElevationProfilePathSanitizer
                                            .appendMonotonicLivePathPoint(_currentPathPoints.value, newPathPoint, ::appendToTrack)
                                    }
                                }
                            }
                        }

                        if (DEBUG) Log.i(TAG, "BANALService update loop - binder=$binder")

                        delay(1000) // Pulse every second
                    }
                } else {
                    if (DEBUG) Log.i(TAG, "Binder is null, observation loop is suspended")
                }
            }
        }
    }

    private fun refreshActiveSportTypeId(binder: BANALService.BANALServiceComm, force: Boolean) {
        val userLocked = runCatching { binder.userSelectedBSportType != null }.getOrDefault(false)
        val userSportId = if (userLocked) runCatching { binder.sportTypeId }.getOrDefault(-1L) else -1L
        val activeIds = (runCatching { binder.databaseIdsOfActiveRemoteDevices }.getOrNull() ?: emptyList()).toSet()
        val currentBSport = runCatching { binder.bSportType }.getOrDefault(BSportType.UNKNOWN)
        val input = LiveSportTypeDetectionInput(userLocked, userSportId, activeIds, currentBSport)
        if (!force && input == lastSportDetectionInput) return
        lastSportDetectionInput = input

        if (userLocked || activeIds.isEmpty()) {
            _activeSportTypeId.value = LiveSportTypeDetector.resolveLiveSportTypeId(input) { _, _ -> null }
            return
        }
        val job = repositoryScope.launch(Dispatchers.IO) {
            val resolved = runCatching {
                val discovery = com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
                    .getInstance(appContext)
                LiveSportTypeDetector.resolveLiveSportTypeId(input) { ids, bSport ->
                    discovery.resolveLiveLinkedSportTypeId(ids, bSport)
                }
            }.getOrNull()
            if (lastSportDetectionInput == input) {
                _activeSportTypeId.value = resolved
            }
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
        activeEquipmentId = equipmentId
        itpmsCoordinator.onActiveEquipmentResolved(equipmentId)
    }

    @VisibleForTesting
    internal fun onItpmsTrackingPausedForTesting() = itpmsCoordinator.breakAllSegments()

    fun clearBreadcrumbs() {
        if (DEBUG) Log.i(TAG, "clearBreadcrumbs()")
        synchronized(trackLock) {
            _currentTrack.value = emptyList()
            _currentPathPoints.value = emptyList()
        }
        ItpmsLocationBridge.resetSessionState()
        lastObservedItpmsWheelIds = emptySet()
        itpmsCoordinator.clearSession()
        clearSparklineBuffers()
        cachedRehydrationSamples = null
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
    fun refreshWheelPositionsCache() {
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
                cachedScopedWheelPositions.clear()
                cachedScopedWheelPositions.putAll(newScopedMap)

                val resolvedEqId = resolveUniqueBikeIdForDevices(activeDeviceIds, eqRepo, equipmentList)
                activeEquipmentId = resolvedEqId
                itpmsCoordinator.onActiveEquipmentResolved(resolvedEqId)

                val newActiveDeviceMap = mutableMapOf<Long, WheelPosition>()
                if (resolvedEqId != null) {
                    for ((key, pos) in newScopedMap) {
                        if (key.first == resolvedEqId) newActiveDeviceMap[key.second] = pos
                    }
                } else {
                    for ((key, pos) in newScopedMap) newActiveDeviceMap.putIfAbsent(key.second, pos)
                }
                cachedActiveWheelPositions.clear()
                cachedActiveWheelPositions.putAll(newActiveDeviceMap)
            } catch (t: Throwable) {
                runCatching { if (DEBUG) Log.w(TAG, "Failed to refresh wheel positions cache: ${t.message}") }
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
        cachedActiveWheelPositions[deviceId] = position
        if (equipmentId != null) {
            cachedScopedWheelPositions[Pair(equipmentId, deviceId)] = position
            activeEquipmentId = equipmentId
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
            (sourceDeviceId > 0L && it.sourceDeviceId == sourceDeviceId && it.deviceIdHash == deviceIdHash) ||
                (sourceDeviceId <= 0L && it.sourceDeviceId <= 0L && it.configHash == configHash)
        }
        if (matchingExisting != null && matchingExisting.horizonSeconds == horizonSeconds) {
            return matchingExisting.buffer
        }
        val buffer = LiveSparklineBuffer(horizonSeconds)
        if (matchingExisting != null) {
            buffer.transferFrom(matchingExisting.buffer)
        } else {
            cachedRehydrationSamples?.let { cached ->
                val metricValues = cached.mapNotNull { extractSampleValueForSensorType(it, sensorType) }
                if (metricValues.isNotEmpty()) {
                    buffer.backfillHistoricalSamples(metricValues)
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
        sparklineBuffers.values.forEach { it.buffer.clear() }
        cachedRehydrationSamples = null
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
            val numericVal = (sensorData.value as? Number)?.toFloat() ?: continue
            val nameHash = Objects.hash(sensorData.sensorType, sensorData.filterType, sensorData.filterConstant, sensorData.deviceName)
            val idHash = if (sensorData.deviceId > 0L) {
                Objects.hash(sensorData.sensorType, sensorData.filterType, sensorData.filterConstant, sensorData.deviceId)
            } else 0
            for (reg in sparklineBuffers.values) {
                val matched = if (sensorData.deviceId > 0L && reg.sourceDeviceId > 0L) {
                    reg.deviceIdHash == idHash
                } else {
                    reg.configHash == nameHash
                }
                if (matched) {
                    reg.buffer.addSample(numericVal)
                    updated = true
                }
            }
        }
        return updated
    }

    /**
     * REQ-TRK-047.2: Retroactively adjusts recorded path points for the live cockpit elevation profile.
     * When t0Ms <= 0, applies uniform shift (Case A).
     * When t0Ms > 0, applies piecewise-linear drift interpolation across [t0, t1] (Case B).
     */
    fun applyRetroactiveAltitudeCorrection(deltaOffset: Double, t0Ms: Long = -1L, t1Ms: Long = -1L) {
        if (Math.abs(deltaOffset) < 0.001) return
        synchronized(trackLock) {
            val currentPoints = _currentPathPoints.value
            if (currentPoints.isEmpty()) return

            val count = currentPoints.size
            val updatedPoints = if (t0Ms <= 0L || t1Ms <= t0Ms) {
                // Case A: Uniform shift
                currentPoints.map { point ->
                    val alt = point.altitude?.let { it + deltaOffset }
                    point.copy(altitude = alt)
                }
            } else {
                // Case B: Piecewise-linear drift across path points
                currentPoints.mapIndexed { index, point ->
                    val fraction = if (count > 1) index.toDouble() / (count - 1) else 1.0
                    val alt = point.altitude?.let { it + deltaOffset * fraction }
                    point.copy(altitude = alt)
                }
            }
            _currentPathPoints.value = SnapshotChunkedList.from(updatedPoints)
        }
    }

    private fun <T> appendToTrack(current: List<T>, element: T): SnapshotChunkedList<T> {
        return if (current is SnapshotChunkedList<T>) {
            current.append(element)
        } else {
            SnapshotChunkedList.from(current).append(element)
        }
    }

    /**
     * Checks if active session requires telemetry rehydration on process restart / reconnect (REQ-TRK-080.1, ATT-7877).
     */
    fun checkAndTriggerRehydration() {
        val mode = TrainingApplication.getTrackingMode()
        if (mode != TrackingMode.TRACKING && mode != TrackingMode.PAUSED) return
        if (_currentTrack.value.isNotEmpty()) return
        if (isRehydrating) return

        isRehydrating = true
        trackBackgroundIoJob(repositoryScope.launch(Dispatchers.IO) {
            try {
                val activeWorkoutId = TrainingApplication.getActiveWorkoutID()
                val baseFileName = if (activeWorkoutId > 0) {
                    WorkoutSummariesDatabaseManager.getInstance(appContext).getBaseFileName(activeWorkoutId)
                } else {
                    WorkoutRepository.getInstance(appContext).getResumedWorkoutState()?.baseFileName
                }

                if (!baseFileName.isNullOrBlank()) {
                    rehydrateActiveWorkoutTelemetry(baseFileName)
                }
            } catch (e: RuntimeException) {
                runCatching { if (DEBUG) Log.w(TAG, "Telemetry rehydration skipped", e) }
            } finally {
                isRehydrating = false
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
        if (baseFileName.isBlank()) return@withContext
        val samples = workoutSamplesRepo.getSamples(baseFileName)
        if (samples.isEmpty()) return@withContext

        cachedRehydrationSamples = samples

        // 1. Rehydrate map track and path points
        val historicalTrack = samples.mapNotNull { s ->
            if (s.latitude != null && s.longitude != null) {
                LatLng(s.latitude, s.longitude)
            } else null
        }
        val historicalPathPoints = samples.mapNotNull { s ->
            if (s.latitude != null && s.longitude != null && s.distanceMeters != null) {
                com.atrainingtracker.trainingtracker.ui.map.PathPoint(
                    distance = s.distanceMeters, latLng = LatLng(s.latitude, s.longitude), altitude = s.altitude
                )
            } else null
        }

        synchronized(trackLock) {
            _currentTrack.value = SnapshotChunkedList.from(historicalTrack + _currentTrack.value)
            val mergedPathPoints = com.atrainingtracker.trainingtracker.ui.map.ElevationProfilePathSanitizer
                .mergeRehydratedPathPoints(historicalPathPoints, _currentPathPoints.value)
            _currentPathPoints.value = SnapshotChunkedList.from(mergedPathPoints)
        }

        // 2. Backfill registered sparkline buffers
        for (reg in sparklineBuffers.values) {
            val metricValues = samples.mapNotNull { extractSampleValueForSensorType(it, reg.sensorType) }
            if (metricValues.isNotEmpty()) {
                reg.buffer.backfillHistoricalSamples(metricValues)
            }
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
        }
    }

    // --- Helper methods to communicate with BANALService via Binder ---

    fun createFilter(filterData: FilterData) {
        _serviceBinder.value?.let { it.createFilter(filterData); return }
        val key = filterData.hashKey
        pendingFilters[key] = filterData
        _serviceBinder.value?.let { live -> pendingFilters.remove(key)?.let { live.createFilter(it) } }
    }

    fun setUserSelectedSportType(bSportType: BSportType) {
        _bSportType.value = bSportType
        _serviceBinder.value?.setUserSelectedSportType(bSportType)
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

    fun startSearchingForPairedDevices() {
        sendBroadcast(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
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
        private val DEBUG = BANALService.getDebug(true)

        @Volatile
        private var INSTANCE: BANALServiceRepository? = null

        @VisibleForTesting
        @Volatile
        internal var dispatcherOverrideForTesting: CoroutineDispatcher? = null

        @VisibleForTesting
        fun setDispatcherForTesting(dispatcher: CoroutineDispatcher?) {
            dispatcherOverrideForTesting = dispatcher
        }

        /** Returns the already-instantiated singleton without cold-creating a new one (`§5.5`). */
        @JvmStatic
        internal fun getExistingInstanceOrNull(): BANALServiceRepository? = INSTANCE

        /**
         * Returns the thread-safe singleton instance of the repository.
         */
        fun getInstance(context: Context): BANALServiceRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: BANALServiceRepository(context).also { INSTANCE = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: BANALServiceRepository? = null) {
            val previous = synchronized(this) {
                val prev = INSTANCE
                INSTANCE = newInstance
                if (newInstance == null) {
                    dispatcherOverrideForTesting = null
                }
                prev
            }
            if (previous != null && previous !== newInstance) {
                runCatching {
                    previous.pendingFilters.clear()
                    val scope: CoroutineScope? = previous.repositoryScope
                    val scopeJob = scope?.coroutineContext?.get(Job)
                    val shouldJoinScope = scopeJob != null && previous.repositoryDispatcher === Dispatchers.Default
                    scope?.cancel()
                    val ioJobSet: MutableSet<Job>? = previous.backgroundIoJobs
                    val ioJobs = ioJobSet?.toList().orEmpty()
                    ioJobs.forEach { it.cancel() }
                    if (shouldJoinScope || ioJobs.isNotEmpty()) {
                        runBlocking {
                            withTimeoutOrNull(2_000L) {
                                ioJobs.forEach { it.join() }
                                if (shouldJoinScope) {
                                    scopeJob.join()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
