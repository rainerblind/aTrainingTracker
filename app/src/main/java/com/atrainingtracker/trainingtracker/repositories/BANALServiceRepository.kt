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
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.tpms.DualWheelTpmsEstimator
import com.atrainingtracker.banalservice.tpms.IndirectTpmsEstimator
import com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesRepository
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.util.SnapshotChunkedList
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.android.gms.maps.model.LatLng
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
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
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Singleton repository acting as the source of truth for live tracking telemetry from [BANALService].
 * Delegates sparklines to [LiveSparklineRegistry], track/elevation rehydration to
 * [LiveTrackRehydrationCoordinator], wheel-position caching to [ActiveWheelPositionCache],
 * and iTPMS session estimation to [ItpmsSessionCoordinator] (`REQ-ARC-011.3`).
 */
@Suppress("TooManyFunctions")
class BANALServiceRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    internal val repositoryDispatcher: CoroutineDispatcher = dispatcherOverrideForTesting ?: Dispatchers.Default
    @VisibleForTesting internal val repositoryScope = CoroutineScope(repositoryDispatcher + SupervisorJob())
    @VisibleForTesting internal val backgroundIoJobs: MutableSet<Job> =
        java.util.Collections.newSetFromMap(ConcurrentHashMap<Job, Boolean>())

    private fun trackBackgroundIoJob(job: Job) {
        backgroundIoJobs.add(job)
        job.invokeOnCompletion { backgroundIoJobs.remove(job) }
    }

    private var workoutSamplesRepo: WorkoutSamplesRepository = WorkoutSamplesRepository.getInstance(context)
    private val connectionLock = Any()
    private val activeSportTypeRefreshGeneration = AtomicLong(0L)
    @VisibleForTesting internal val registeredReceivers = mutableListOf<BroadcastReceiver>()

    @VisibleForTesting
    @Volatile
    internal var wallClockMsProvider: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    fun setWorkoutSamplesRepositoryForTesting(repo: WorkoutSamplesRepository) {
        workoutSamplesRepo = repo
    }

    // --- Service Connection State ---
    @Suppress("VariableNaming")
    @VisibleForTesting internal val _serviceBinder = MutableStateFlow<BANALService.BANALServiceComm?>(null)
    private val _isServiceConnected = MutableStateFlow(false)
    val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()
    @VisibleForTesting internal val pendingFilters = ConcurrentHashMap<String, FilterData>()
    private var isBoundToBanalService = false
    @VisibleForTesting internal var isBinding = false
    @VisibleForTesting internal var bindReferenceCount = 0
    private var foregroundHostLeaseActive = false
    private var pendingScopedSearchDeviceType: DeviceType? = null
    private val registeredRrBeatListeners = CopyOnWriteArraySet<RrBeatListener>()
    internal val lifecycleCoordinator = BanalServiceLifecycleCoordinator(onIdleTeardown = ::forceUnbindFromBANALService)

    // --- Reactive Data Streams (StateFlows for UI) ---
    private val _activityType = MutableStateFlow<ActivityType>(ActivityType.getDefaultActivityType())
    val activityType: StateFlow<ActivityType> = _activityType
    private val _allFilteredSensorData = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
    val allFilteredSensorData: StateFlow<List<FilteredSensorData<*>>> = _allFilteredSensorData.asStateFlow()
    private val _sparklineTick = MutableStateFlow(0L)
    val sparklineTick: StateFlow<Long> = _sparklineTick.asStateFlow()
    private val _wPrimeTelemetryHeartbeat = MutableStateFlow(0L)
    val wPrimeTelemetryHeartbeat: StateFlow<Long> = _wPrimeTelemetryHeartbeat.asStateFlow()
    @Suppress("VariableNaming")
    @VisibleForTesting internal val _searchingForDevice = MutableStateFlow<String?>(null)
    val searchingForDevice: StateFlow<String?> = _searchingForDevice.asStateFlow()
    @Suppress("VariableNaming")
    @VisibleForTesting internal val _isSearchingForNewDevices = MutableStateFlow(false)
    val isSearchingForNewDevices: StateFlow<Boolean> = _isSearchingForNewDevices.asStateFlow()
    private val _bSportType = MutableStateFlow<BSportType>(BSportType.UNKNOWN)
    val bSportType: StateFlow<BSportType> = _bSportType.asStateFlow()
    private val _isUserSportLocked = MutableStateFlow(false)
    val isUserSportLocked: StateFlow<Boolean> = _isUserSportLocked.asStateFlow()
    private val _explicitUserSportTypeId = MutableStateFlow<Long?>(null)
    val explicitUserSportTypeId: StateFlow<Long?> = _explicitUserSportTypeId.asStateFlow()
    private val _activeSportTypeId = MutableStateFlow<Long?>(null)
    val activeSportTypeId: StateFlow<Long?> = _activeSportTypeId.asStateFlow()
    @Volatile private var lastSportDetectionInput: LiveSportTypeDetectionInput? = null
    private val _activeRemoteDevicesIds = MutableStateFlow<List<Long>>(emptyList())
    val activeRemoteDevicesIds: StateFlow<List<Long>> = _activeRemoteDevicesIds.asStateFlow()
    private val _newlyFoundDevicesIds = MutableStateFlow<List<Long>>(emptyList())
    val newlyFoundDevicesIds: StateFlow<List<Long>> = _newlyFoundDevicesIds.asStateFlow()
    private val _activeSensors = MutableStateFlow<Set<SensorType>>(emptySet())
    val activeSensors: StateFlow<Set<SensorType>> = _activeSensors.asStateFlow()
    val hasSpeedSource: Boolean
        get() = _serviceBinder.value?.availableSensorTypeSet?.contains(SensorType.SPEED_mps)
            ?: _activeSensors.value.contains(SensorType.SPEED_mps)
    private val _sensorSourceDeviceIds = MutableStateFlow<Map<SensorType, Long>>(emptyMap())
    val sensorSourceDeviceIds: StateFlow<Map<SensorType, Long>> = _sensorSourceDeviceIds.asStateFlow()
    private val _allActiveDevicesTelemetry = MutableStateFlow<List<DeviceTelemetry>>(emptyList())
    val allActiveDevicesTelemetry: StateFlow<List<DeviceTelemetry>> = _allActiveDevicesTelemetry.asStateFlow()
    private val _currentLocation = MutableStateFlow<LatLng?>(null)
    val currentLocation: StateFlow<LatLng?> = _currentLocation.asStateFlow()
    private val _currentLocationAccuracy = MutableStateFlow<Double?>(null)
    val currentLocationAccuracy: StateFlow<Double?> = _currentLocationAccuracy.asStateFlow()
    private val _currentSpeed = MutableStateFlow<Double?>(null)
    val currentSpeed: StateFlow<Double?> = _currentSpeed.asStateFlow()
    private val _currentDistance = MutableStateFlow<Double?>(null)
    val currentDistance: StateFlow<Double?> = _currentDistance.asStateFlow()
    private val _currentBearing = MutableStateFlow<Double?>(null)
    val currentBearing: StateFlow<Double?> = _currentBearing.asStateFlow()
    private val _currentAltitude = MutableStateFlow<Double?>(null)
    val currentAltitude: StateFlow<Double?> = _currentAltitude.asStateFlow()
    private val _currentDemAltitude = MutableStateFlow<Double?>(null)
    val currentDemAltitude: StateFlow<Double?> = _currentDemAltitude.asStateFlow()
    @Suppress("VariableNaming")
    @VisibleForTesting internal val _currentTrack = MutableStateFlow<List<LatLng>>(SnapshotChunkedList.empty())
    val currentTrack: StateFlow<List<LatLng>> = _currentTrack.asStateFlow()
    @Suppress("VariableNaming")
    @VisibleForTesting internal val _currentPathPoints = MutableStateFlow<List<PathPoint>>(SnapshotChunkedList.empty())
    val currentPathPoints: StateFlow<List<PathPoint>> = _currentPathPoints.asStateFlow()
    private val _isAltimeterCalibrated = MutableStateFlow(false)
    val isAltimeterCalibrated: StateFlow<Boolean> = _isAltimeterCalibrated.asStateFlow()

    // --- Extracted Collaborators (REQ-ARC-011.3) ---
    internal val sparklineRegistry = LiveSparklineRegistry()

    internal val trackRehydrationCoordinator = LiveTrackRehydrationCoordinator(
        appContext = appContext,
        repositoryScope = repositoryScope,
        trackBackgroundIoJob = ::trackBackgroundIoJob,
        workoutSamplesRepoProvider = { workoutSamplesRepo },
        wallClockMsProvider = { wallClockMsProvider() },
        currentTrackFlow = _currentTrack,
        currentPathPointsFlow = _currentPathPoints,
        sparklineRegistry = sparklineRegistry
    )

    val itpmsEstimator = IndirectTpmsEstimator()
    val perDeviceItpmsEstimators = ConcurrentHashMap<Long, IndirectTpmsEstimator>()
    val dualWheelTpmsEstimator = DualWheelTpmsEstimator()

    internal val wheelPositionCache: ActiveWheelPositionCache = ActiveWheelPositionCache(
        appContext = appContext,
        repositoryScope = repositoryScope,
        trackBackgroundIoJob = ::trackBackgroundIoJob,
        activeDeviceIdsProvider = {
            BANALService.getDeviceManager()?.databaseIdsOfActiveRemoteDevices
                ?.toSet()?.takeIf { it.isNotEmpty() } ?: _activeRemoteDevicesIds.value.toSet()
        },
        onActiveEquipmentResolved = { eqId -> itpmsCoordinator.onActiveEquipmentResolved(eqId) }
    )

    private val itpmsCoordinator: ItpmsSessionCoordinator = ItpmsSessionCoordinator(
        appContext = appContext,
        repositoryScope = repositoryScope,
        itpmsEstimator = itpmsEstimator,
        perDeviceItpmsEstimators = perDeviceItpmsEstimators,
        dualWheelTpmsEstimator = dualWheelTpmsEstimator,
        activeDeviceIdsProvider = {
            BANALService.getDeviceManager()?.databaseIdsOfActiveRemoteDevices?.takeIf { it.isNotEmpty() }
                ?: _activeRemoteDevicesIds.value
        },
        activeEquipmentIdProvider = { wheelPositionCache.activeEquipmentId }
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
    ) = itpmsCoordinator.configureForTesting(
        loader, ioDispatcher, rawReader, writer, historyReader,
        carryOverReader, carryOverWriter, carryOverPairClearer, carryOverDeviceClearer, clockProvider
    )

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
                trackRehydrationCoordinator.bumpSessionGeneration()
                clearSparklineBuffers()
                refreshWheelPositionsCache()
                itpmsCoordinator.onTrackingStarted()
            }
            if (newTrackingMode == TrackingMode.PAUSED) itpmsCoordinator.breakAllSegments()
            if (isActive) checkAndTriggerRehydration()
        }
    }

    @VisibleForTesting
    internal val resetAccumulatorsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (DEBUG) Log.i(TAG, "resetAccumulatorsReceiver onReceive -> clearSparklineBuffers()")
            clearSparklineBuffers()
        }
    }

    private val _lapEvent = SingleLiveEvent<LapEvent?>()
    val lapEvent: LiveData<LapEvent?> = _lapEvent

    fun clearLapEvent() {
        _lapEvent.postValue(null)
    }

    private val broadcastBridge = BanalServiceBroadcastBridge(
        appContext = appContext,
        registeredReceivers = registeredReceivers,
        onLapEvent = { _lapEvent.postValue(it) },
        onAltitudeCorrection = { delta, t0, t1 -> applyRetroactiveAltitudeCorrection(delta, t0, t1) },
        onUserSportTypeChanged = {
            val binder = _serviceBinder.value ?: return@BanalServiceBroadcastBridge
            _bSportType.value = binder.bSportType
            _isUserSportLocked.value = binder.isUserSportLocked
            _explicitUserSportTypeId.value = binder.explicitUserSelectedSportTypeId.takeIf { it > 0L }
            refreshActiveSportTypeId(binder, force = true)
        },
        onCalibrationFactorChanged = ::handleCalibrationFactorChangedBroadcast
    )

    @VisibleForTesting
    internal fun handleCalibrationFactorChangedBroadcast(intent: Intent?) {
        val deviceId = intent?.getLongExtra(BANALService.DEVICE_ID, -1L) ?: -1L
        if (deviceId > 0L) refreshItpmsBaselineForDevice(deviceId) else refreshAllItpmsBaselines()
    }

    internal fun unregisterAllReceivers() {
        val bridge: BanalServiceBroadcastBridge? = broadcastBridge
        bridge?.unregisterAll()
    }

    init {
        _wasAutoPaused.value = TrainingApplication.wasAutoPaused()
        lastObservedTrackingMode = TrainingApplication.getTrackingMode()
        _trackingMode.postValue(lastObservedTrackingMode)

        broadcastBridge.registerAll(trackingModeReceiver, resetAccumulatorsReceiver)
        refreshWheelPositionsCache()

        repositoryScope.launch {
            EquipmentRepository.equipmentLinksChanged.collect {
                refreshWheelPositionsCache()
                _serviceBinder.value?.let { refreshActiveSportTypeId(it, force = true) }
            }
        }
        repositoryScope.launch {
            SportTypesRepository.sportTypesChanged.collect {
                _serviceBinder.value?.let { refreshActiveSportTypeId(it, force = true) }
            }
        }
        repositoryScope.launch {
            DeviceBaselineEvents.baselineCircumferenceChanged.collect { deviceId ->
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
            try {
                appContext.unbindService(banalServiceConnection)
            } catch (e: IllegalArgumentException) {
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

    fun bindToBANALService() {
        synchronized(connectionLock) { bindLocked() }
    }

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
                        delay(POLL_INTERVAL_MS)
                    }
                } else {
                    _isSearchingForNewDevices.value = false
                    _searchingForDevice.value = null
                    _currentDemAltitude.value = null
                    if (DEBUG) Log.i(TAG, "Binder is null, observation loop is suspended")
                }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun pollBinderTick(binder: BANALService.BANALServiceComm) {
        val activityType = binder.activityType
        if (_activityType.value != activityType) _activityType.value = activityType

        val newSensorData = binder.allFilteredSensorData
        if (newSensorData != null) {
            val sparklineUpdated = updateSparklineBuffers(newSensorData)
            _allFilteredSensorData.value = newSensorData
            if (sparklineUpdated) _sparklineTick.value += 1L
            if (newSensorData.any { it.sensorType == SensorType.W_PRIME_BAL && it.value is Number }) {
                _wPrimeTelemetryHeartbeat.value += 1L
            }
        }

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
        _sensorSourceDeviceIds.value = extractSensorSourceMapping(binder, activeSensors)
        _allActiveDevicesTelemetry.value = extractActiveDevicesTelemetry(binder)

        val newLocation = extractValidLocation(binder)
        val locationChanged = newLocation != null && _currentLocation.value != newLocation
        if (locationChanged) _currentLocation.value = newLocation
        _currentLocationAccuracy.value = (binder.getBestSensorData(SensorType.ACCURACY)?.value as? Number)?.toDouble()

        val currentSpeed = binder.getBestSensorData(SensorType.SPEED_mps)?.value as? Double
        val currentAltitude = binder.getBestSensorData(SensorType.ALTITUDE)?.value as? Double
        val currentDistance = binder.getBestSensorData(SensorType.DISTANCE_m)?.value as? Double
        val distanceChanged = (currentDistance != null && currentDistance != _currentDistance.value)

        _currentSpeed.value = currentSpeed
        _currentAltitude.value = currentAltitude
        _currentDemAltitude.value = _currentLocation.value?.let { loc ->
            binder.getCurrentDemAltitude(loc.latitude, loc.longitude)
        }
        _currentBearing.value = binder.getBestSensorData(SensorType.BEARING)?.value as? Double
        _currentDistance.value = currentDistance
        _isAltimeterCalibrated.value = binder.isAltimeterCalibrated()

        trackRehydrationCoordinator.appendLiveTrackAndPathPoint(
            location = _currentLocation.value,
            currentSpeed = currentSpeed,
            currentAltitude = currentAltitude,
            currentDistance = currentDistance,
            locationChanged = locationChanged,
            distanceChanged = distanceChanged
        )
        if (DEBUG) Log.i(TAG, "BANALService update loop - binder=$binder")
    }

    @VisibleForTesting
    internal fun refreshActiveSportTypeId(binder: BANALService.BANALServiceComm, force: Boolean) {
        val userLocked = runCatchingCancellable { binder.userSelectedBSportType != null }.getOrDefault(false)
        val explicitId = if (userLocked) {
            runCatchingCancellable { binder.explicitUserSelectedSportTypeId }.getOrDefault(-1L)
        } else {
            -1L
        }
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
                val discovery = EquipmentAndSportTypeDiscoveryManager.getInstance(appContext)
                LiveSportTypeDetector.resolveLiveSportTypeId(input) { ids, bSport ->
                    if (userLocked) {
                        discovery.resolveLiveLinkedSportTypeId(ids, bSport, true)
                    } else {
                        discovery.resolveLiveLinkedSportTypeId(ids, bSport)
                    }
                }
            }.getOrNull()
            if (activeSportTypeRefreshGeneration.get() == generation) _activeSportTypeId.value = resolved
        }
        trackBackgroundIoJob(job)
    }

    // --- iTPMS & Wheel Cache Delegations ---

    @Suppress("LongParameterList")
    internal fun onRawGnssItpmsSample(
        wheelDevices: List<MyDevice>, interpolatedWheelDistances: Map<Long, Double>, location: LatLng,
        accuracyMeters: Double, bearingDeg: Double, speedMps: Double?, altitudeMeters: Double?,
        yawRateRadPerSec: Double?, timestampMonoMs: Long
    ) {
        wheelPositionCache.ensureFreshForDevices(wheelDevices, ::refreshAllItpmsBaselines)
        itpmsCoordinator.processSingleWheelGnssSample(
            ItpmsTelemetryTick(
                wheelDevices, location, accuracyMeters, bearingDeg, speedMps, altitudeMeters,
                yawRateRadPerSec, timestampMonoMs, timestampMonoMs, interpolatedWheelDistances
            )
        )
    }

    @Suppress("LongParameterList")
    internal fun onDualWheelClockTick(
        wheelDevices: List<MyDevice>, speedMps: Double?, yawRateRadPerSec: Double?,
        bearingDeg: Double?, accuracyMeters: Double?, bearingTimestampMs: Long?, timestampMonoMs: Long
    ) {
        wheelPositionCache.ensureFreshForDevices(wheelDevices, ::refreshAllItpmsBaselines)
        val currentEqId = wheelPositionCache.activeEquipmentId
        itpmsCoordinator.processDualWheelClockTick(
            ItpmsTelemetryTick(
                wheelDevices, null, accuracyMeters, bearingDeg, speedMps, null,
                yawRateRadPerSec, timestampMonoMs, bearingTimestampMs
            )
        ) { dev -> wheelPositionCache.resolveCachedWheelPosition(currentEqId, dev.deviceId) }
    }

    internal fun onWheelSensorDisconnected(sensorId: Long) = itpmsCoordinator.onWheelSensorDisconnected(sensorId)
    internal fun onItpmsNonTrackingTick(mode: TrackingMode) {
        if (mode == TrackingMode.PAUSED) itpmsCoordinator.breakAllSegments()
    }
    internal fun onItpmsNoActiveWheelDevices() = itpmsCoordinator.breakDualWheelSegment()

    @Suppress("LongParameterList")
    @VisibleForTesting
    internal fun processItpmsTelemetryTick(
        wheelDevices: List<MyDevice>, location: LatLng?, accuracyMeters: Double?, bearingDeg: Double?,
        speedMps: Double?, altitudeMeters: Double?, yawRateRadPerSec: Double?,
        timestampMs: Long = System.currentTimeMillis(),
        bearingTimestampMs: Long? = if (bearingDeg != null) timestampMs else null
    ) {
        val currentEqId = wheelPositionCache.activeEquipmentId
        itpmsCoordinator.processTelemetryTick(
            ItpmsTelemetryTick(
                wheelDevices, location, accuracyMeters, bearingDeg, speedMps, altitudeMeters,
                yawRateRadPerSec, timestampMs, bearingTimestampMs
            )
        ) { dev -> wheelPositionCache.resolveCachedWheelPosition(currentEqId, dev.deviceId) }
    }

    fun refreshItpmsBaselineForDevice(deviceId: Long) = itpmsCoordinator.refreshBaselineForDevice(deviceId)
    fun refreshAllItpmsBaselines() = itpmsCoordinator.refreshAllBaselines()

    @VisibleForTesting
    internal fun onItpmsTrackingStartedForTesting() = itpmsCoordinator.onTrackingStarted()

    @VisibleForTesting
    internal fun simulateActiveEquipmentResolvedForTesting(
        equipmentId: Long?,
        activeDeviceIds: List<Long>? = null
    ) {
        if (activeDeviceIds != null) _activeRemoteDevicesIds.value = activeDeviceIds
        wheelPositionCache.simulateActiveEquipmentResolved(equipmentId)
        itpmsCoordinator.onActiveEquipmentResolved(equipmentId)
    }

    @VisibleForTesting
    internal fun onItpmsTrackingPausedForTesting() = itpmsCoordinator.breakAllSegments()

    fun clearBreadcrumbs() {
        if (DEBUG) Log.i(TAG, "clearBreadcrumbs()")
        trackRehydrationCoordinator.clearBreadcrumbs()
        ItpmsLocationBridge.resetSessionState()
        wheelPositionCache.resetObservedWheelIds()
        itpmsCoordinator.clearSession()
        clearSparklineBuffers()
    }

    fun discardPendingItpmsSnapshot() = itpmsCoordinator.discardPendingPersist()
    internal fun onItpmsDeviceUnpairedOrDeleted(deviceId: Long) = itpmsCoordinator.onDeviceUnpairedOrDeleted(deviceId)
    internal fun onItpmsEquipmentCarryOverCleared(equipmentId: Long) =
        itpmsCoordinator.onEquipmentCarryOverCleared(equipmentId)

    fun refreshWheelPositionsCache() = wheelPositionCache.refreshWheelPositionsCache()

    @VisibleForTesting
    fun setCachedWheelPosition(deviceId: Long, position: WheelPosition, equipmentId: Long? = null) =
        wheelPositionCache.setCachedWheelPosition(deviceId, position, equipmentId)

    /** Persists converged wheel circumferences into WheelCircumferenceHistory (`REQ-SEN-030.3`, `REQ-SEN-040.4`). */
    @JvmOverloads
    fun persistConvergedCircumferences(
        equipmentId: Long? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): List<Long> {
        val targetEqId = equipmentId?.takeIf { it > 0L } ?: wheelPositionCache.activeEquipmentId
        return itpmsCoordinator.persistConvergedCircumferences(
            targetEquipmentId = targetEqId,
            positionLookup = { eqId, devId -> wheelPositionCache.lookupPositionWithDbFallback(eqId, devId) },
            timestampMs = timestampMs,
            fallbackEquipmentResolver = { convergedWheelIds ->
                wheelPositionCache.resolveUniqueBikeIdForWheelDevices(convergedWheelIds)
            }
        )
    }

    // --- Sparkline Registry Delegations ---

    @Suppress("LongParameterList")
    @JvmOverloads
    fun registerSparklineBuffer(
        sensorFieldId: Long, horizonSeconds: Int, sensorType: SensorType,
        filterType: FilterType, filterConstant: Double, sourceDeviceName: String?, sourceDeviceId: Long = -1L
    ): LiveSparklineBuffer = sparklineRegistry.registerBuffer(
        sensorFieldId, horizonSeconds, sensorType, filterType, filterConstant,
        sourceDeviceName, sourceDeviceId
    ) { trackRehydrationCoordinator.getCachedRehydrationSamples() }

    fun removeSparklineBuffer(sensorFieldId: Long) = sparklineRegistry.removeBuffer(sensorFieldId)
    fun getSparklineSamples(sensorFieldId: Long): List<Float> = sparklineRegistry.getSamples(sensorFieldId)
    fun getSparklineSpanSeconds(sensorFieldId: Long): Int = sparklineRegistry.getSpanSeconds(sensorFieldId)
    fun getSparklineBuffer(sensorFieldId: Long): LiveSparklineBuffer? = sparklineRegistry.getBuffer(sensorFieldId)
    fun clearSparklineBuffers() = trackRehydrationCoordinator.clearSparklinesAndCache()
    fun updateSparklineBuffers(sensorDataList: List<FilteredSensorData<*>>): Boolean =
        sparklineRegistry.updateFromSensorData(sensorDataList)

    // --- Live Track & Rehydration Delegations ---

    @VisibleForTesting
    internal fun recordPathPointTimestampForTesting(distance: Double, timestampMs: Long) =
        trackRehydrationCoordinator.recordPathPointTimestamp(distance, timestampMs)

    fun applyRetroactiveAltitudeCorrection(deltaOffset: Double, t0Ms: Long = -1L, t1Ms: Long = -1L) =
        trackRehydrationCoordinator.applyRetroactiveAltitudeCorrection(deltaOffset, t0Ms, t1Ms)

    fun checkAndTriggerRehydration() = trackRehydrationCoordinator.checkAndTriggerRehydration()

    suspend fun rehydrateActiveWorkoutTelemetry(baseFileName: String) =
        trackRehydrationCoordinator.rehydrateActiveWorkoutTelemetry(baseFileName)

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

    fun setIndoorMode(isIndoor: Boolean) { _serviceBinder.value?.setIndoorMode(isIndoor) }

    fun isIndoorMode(): Boolean = _serviceBinder.value?.isIndoorMode() ?: false

    fun updateIndoorModeForSportType(sportTypeId: Long) =
        _serviceBinder.value?.updateIndoorModeForSportType(sportTypeId) ?: Unit

    fun startSearchingForPairedDevices() = sendPairedDeviceSearchBroadcast(null, manual = true)

    fun startSearchingForPairedDevices(deviceTypeFilter: DeviceType?) =
        sendPairedDeviceSearchBroadcast(deviceTypeFilter, manual = false)

    private fun sendPairedDeviceSearchBroadcast(deviceTypeFilter: DeviceType?, manual: Boolean) {
        synchronized(connectionLock) {
            pendingScopedSearchDeviceType = if (_serviceBinder.value == null) deviceTypeFilter else null
        }
        broadcastBridge.sendPairedDeviceSearchBroadcast(deviceTypeFilter, manual)
    }

    fun startSearchingForNewDevices(protocol: Protocol, deviceType: DeviceType) =
        broadcastBridge.sendStartSearchingForNewDevices(protocol, deviceType)

    fun stopSearchingForNewDevices() = broadcastBridge.sendStopSearchingForNewDevices()

    fun calibrateAltimeter(altitude: Double): Boolean {
        val binder = _serviceBinder.value ?: return false
        val success = binder.calibrateAltimeter(altitude)
        _isAltimeterCalibrated.value = binder.isAltimeterCalibrated()
        return success
    }

    fun addRrBeatListener(listener: RrBeatListener) {
        registeredRrBeatListeners.add(listener)
        _serviceBinder.value?.addRrBeatListener(listener)
    }

    fun removeRrBeatListener(listener: RrBeatListener) {
        registeredRrBeatListeners.remove(listener)
        _serviceBinder.value?.removeRrBeatListener(listener)
    }

    fun checkOrInitializeLocationDevices() = BANALService.checkOrInitializeLocationDevices()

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
        private const val POLL_INTERVAL_MS = 1_000L
        private const val RESET_JOIN_TIMEOUT_MS = 2_000L
        private val DEBUG = BANALService.getDebug(true)

        @Volatile
        private var INSTANCE: BANALServiceRepository? = null

        @VisibleForTesting
        @Volatile
        internal var dispatcherOverrideForTesting: CoroutineDispatcher? = null

        @VisibleForTesting
        fun setDispatcherForTesting(dispatcher: CoroutineDispatcher?) { dispatcherOverrideForTesting = dispatcher }

        @JvmStatic
        internal fun getExistingInstanceOrNull(): BANALServiceRepository? = INSTANCE

        @JvmStatic
        fun onTrackingAbortedIfInitialized() { INSTANCE?.onTrackingAborted() }

        fun getInstance(context: Context): BANALServiceRepository =
            INSTANCE ?: synchronized(this) { INSTANCE ?: BANALServiceRepository(context).also { INSTANCE = it } }

        @VisibleForTesting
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
                            withTimeoutOrNull(RESET_JOIN_TIMEOUT_MS) {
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
