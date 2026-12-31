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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.RrBeatNormalization
import com.atrainingtracker.banalservice.devices.RrBeatSource
import com.atrainingtracker.banalservice.devices.SensorReconnectBackoffPolicy
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleHrmSilentConnectionWatchdog
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarPmdStreamCoordinator.StreamSlot
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.HrvTelemetryProvider
import com.atrainingtracker.banalservice.devices.hrv.PerDeviceHrvController
import com.atrainingtracker.banalservice.sensor.HrHealthTier
import com.atrainingtracker.banalservice.sensor.HrModality
import com.atrainingtracker.banalservice.sensor.HrSensorHealthProvider
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.util.LifecycleUtils
import com.polar.androidcommunications.api.ble.model.DisInfo
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdMeasurementType
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.PolarBleApiCallback
import com.polar.sdk.api.model.PolarAccelerometerData
import com.polar.sdk.api.model.PolarDeviceInfo
import com.polar.sdk.api.model.PolarGyroData
import com.polar.sdk.api.model.PolarHealthThermometerData
import com.polar.sdk.api.model.PolarHrData
import com.polar.sdk.api.model.PolarPpiData
import com.polar.sdk.api.model.PolarSensorSetting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent single-GATT bridge for Polar H10 (`ACC`) and Verity Sense (`ACC` + `GYRO`) live
 * PMD streaming (`ATT-8016`, `REQ-SET-112`, `ATT-8451`, `REQ-CON-045`).
 *
 * Replaces a parallel `MyBTLEDevice` (`0x180D`) client when live IMU is opted in on Android 13+,
 * feeds `HR`/`RR` into [MySensorManager] and [RrBeatSource], shares the persistent [PolarBleApi]
 * session with [PolarOfflineGattCoordinator], and gates `CADENCE`/`STRIDES` strictly on
 * [BSportType.RUN] (including walking) at lowest cadence priority.
 */
@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
class PolarOnlineStreamingBridge @JvmOverloads constructor(
    context: Context,
    mySensorManager: MySensorManager?,
    deviceId: Long,
    private val macAddress: String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val sportTypeProvider: () -> BSportType = { BANALService.getActiveBSportType() },
    private val apiFactory: ((Context, Set<PolarBleApi.PolarBleSdkFeature>) -> PolarBleApi)? = null,
    private val searchTimeoutMsProvider: () -> Long = { TrainingApplication.getBtleSearchPeriodMs() },
    internal val liveImuEnabled: Boolean = true,
    internal val ppiEnabled: Boolean = true
) : MyRemoteDevice(context, mySensorManager, DeviceType.HRM, deviceId),
    RrBeatSource,
    HrvTelemetryProvider,
    HrSensorHealthProvider {

    /** Java convenience constructor for [DeviceManager] specifying independent IMU and PPI flags (`REQ-SET-155.2`). */
    constructor(
        context: Context,
        mySensorManager: MySensorManager?,
        deviceId: Long,
        macAddress: String,
        liveImuEnabled: Boolean,
        ppiEnabled: Boolean
    ) : this(
        context = context, mySensorManager = mySensorManager, deviceId = deviceId, macAddress = macAddress,
        dispatcher = Dispatchers.IO, liveImuEnabled = liveImuEnabled, ppiEnabled = ppiEnabled
    )

    private val streamConfig = PolarBridgeStreamConfig(liveImuEnabled = liveImuEnabled, ppiEnabled = ppiEnabled)

    /** Returns true iff this bridge matches the requested `(liveImuEnabled, ppiEnabled)` config (`REQ-SET-155.4`). */
    fun matchesStreamConfig(liveImuEnabled: Boolean, ppiEnabled: Boolean): Boolean =
        streamConfig.matches(liveImuEnabled, ppiEnabled)

    /**
     * Listener interface for raw live 3-axis accelerometer and gyroscope frames from Polar PMD streams.
     */
    interface ImuFrameListener {
        fun onAccFrame(polarId: String, data: PolarAccelerometerData)
        fun onGyroFrame(polarId: String, data: PolarGyroData) {}
        fun onHrSample(polarId: String, hrBpm: Int, timestampNs: Long) {}
        fun onRrSample(polarId: String, event: RrBeatEvent) {}
    }

    companion object {
        private const val TAG = "PolarOnlineImuBridge"
        private const val NS_PER_MS = 1_000_000L
        internal const val DEFAULT_CONNECTING_HANDSHAKE_TIMEOUT_MS = 15_000L
        private val SYNCED_SDK_FEATURES = listOf(
            PolarBleApi.PolarBleSdkFeature.FEATURE_HR,
            PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING,
            PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING,
            PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING,
            PolarBleApi.PolarBleSdkFeature.FEATURE_BATTERY_INFO
        )

        private val activeBridges = CopyOnWriteArrayList<PolarOnlineStreamingBridge>()

        @JvmStatic
        fun attachActiveRecorder(recorder: PolarRawTelemetryRecorder) {
            activeBridges.forEach {
                it.pushRawDeviceMetadata(recorder)
                it.addImuFrameListener(recorder)
            }
        }

        @JvmStatic
        fun detachActiveRecorder(recorder: PolarRawTelemetryRecorder) {
            activeBridges.forEach { it.removeImuFrameListener(recorder) }
        }

        @VisibleForTesting
        fun getActiveBridgesForTesting(): List<PolarOnlineStreamingBridge> = activeBridges
    }

    private lateinit var mHeartRateSensor: MySensor<Int>
    @Volatile private var mRrIntervalSensor: MySensor<Int>? = null
    @Volatile private var mCadenceSensor: MySensor<Double>? = null
    @Volatile private var mStridesSensor: MyIntegerAccumulatorSensor? = null
    @Volatile private var mVerticalOscillationSensor: MySensor<Double>? = null
    @Volatile private var mGroundContactTimeSensor: MySensor<Double>? = null
    @Volatile private var mGroundContactBalanceSensor: MySensor<Double>? = null

    private val rrBeatListeners = CopyOnWriteArrayList<RrBeatListener>()
    private val perDeviceHrvController: PerDeviceHrvController = PerDeviceHrvController(
        context = context, hostDevice = this,
        hostCallbacks = object : PerDeviceHrvController.HostCallbacks {
            @Suppress("UNCHECKED_CAST")
            override fun addAndRegisterSensors(sensors: List<MySensor<*>>) {
                val bridge = this@PolarOnlineStreamingBridge
                if (mMySensorManager != null) bridge.addAndRegisterSensors(ArrayList(sensors) as List<MySensor<*>>)
                else {
                    sensors.forEach {
                        addSensor(it)
                        it.activateSensor()
                    }
                    notifySensorsChanged()
                }
            }
            override fun unregisterSensor(sensor: MySensor<*>) { mMySensorManager?.unregisterSensor(sensor) }
            override fun removeSensor(sensorType: SensorType) {
                this@PolarOnlineStreamingBridge.removeSensor(sensorType)
            }
        }
    )

    override val signalQualityResult: HrvSignalQualityResult
        get() = perDeviceHrvController.signalQualityResult

    override val latestArtifactRatePercent: Double?
        get() = perDeviceHrvController.latestArtifactRatePercent

    @VisibleForTesting
    fun getPerDeviceHrvController(): PerDeviceHrvController = perDeviceHrvController

    private val imuFrameListeners = CopyOnWriteArrayList<ImuFrameListener>()
    private val scope = CoroutineScope(dispatcher + SupervisorJob())

    private val isShutDown = AtomicBoolean(false)
    private val bleEnabled = AtomicBoolean(true)
    private val isConnectedFlag = AtomicBoolean(false)
    private val hasConnectedInSession = AtomicBoolean(false)
    private val sessionOpenPendingFeatures = AtomicBoolean(false)
    private val onlineStreamingReady = AtomicBoolean(false)
    private val reconnectLock = Any()
    private val gattActionLock = Any()
    private val streamCoordinator = PolarPmdStreamCoordinator(
        scope, deviceId, { deviceNameStr }, { polarId }, macAddress, { isConnectedFlag.get() }, { isShutDown.get() }
    )

    @Volatile private var currentReconnectDelayMs: Long = SensorReconnectBackoffPolicy.INITIAL_DELAY_MS
    @Volatile private var armedReconnectDelayMs: Long = 0L
    @Volatile private var reconnectJob: Job? = null
    private val sensorStateLock = Any()
    @Volatile private var sensorsDetached = false
    private val stridesSensorRegistered = AtomicBoolean(false)
    private val idleTornDownAfterSession = AtomicBoolean(false)
    @Volatile private var polarApi: PolarBleApi? = null
    @Volatile private var coordinatorSessionKey: String? = null
    @Volatile private var activeSdkStreamId: String? = null
    private val sdkSessionId: String get() = activeSdkStreamId ?: coordinatorSessionKey ?: polarId
    private val ppiStreamProcessor = PolarPpiStreamProcessor()
    @Volatile var highRateRunningDynamicsActive: Boolean = false
    @Volatile private var availableAccRates: Set<Int> = emptySet()
    @Volatile private var activeAccSampleRateHz: Int? = null
    @Volatile private var activeGyroSampleRateHz: Int? = null

    private var lastBeatTimestampMs = 0.0
    private var lastNormalRrMs = RrBeatNormalization.DEFAULT_REFERENCE_RR_MS
    private var packetCounter = 0

    private val cadenceController = PolarBridgeCadenceController(
        onCadence = { cadenceSpm -> mCadenceSensor?.newValue(cadenceSpm) },
        onStrideDelta = { delta -> mStridesSensor?.increment(delta) },
        onVerticalOscillation = { voCm -> mVerticalOscillationSensor?.newValue(voCm) },
        onGroundContactTime = { gctMs -> mGroundContactTimeSensor?.newValue(gctMs) },
        onGroundContactBalance = { pct -> mGroundContactBalanceSensor?.newValue(pct) }
    )

    private val deviceNameStr: String by lazy { getName() ?: macAddress }
    private val manufacturerStr: String by lazy { getManufacturerName() ?: "" }
    val polarId: String
        get() = PolarOfflineGattCoordinator.extractPolarId(mContext, deviceNameStr, macAddress)
    val isVeritySense: Boolean
        get() = PolarOfflineGattCoordinator.isPolarVeritySenseDevice(
            mContext, deviceNameStr, manufacturerStr, macAddress
        )

    private val sportChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isConnectedFlag.get()) syncCadenceSensorRegistration()
            syncVerityPpiForTrackingMode()
            onTrackingModeChangedForLifecycle()
        }
    }
    private val demandListener: (Boolean) -> Unit = { demanded -> onLiveConsumerDemandChanged(demanded) }

    init {
        PolarOfflineCapabilityStore.getPolarDeviceId(mContext, macAddress)?.let { persistedPolarId ->
            PolarOfflineGattCoordinator.registerDeviceAliases(persistedPolarId, macAddress)
        }
        try {
            val sportFilter = IntentFilter(BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT).apply {
                addAction(BANALService.MULTISPORT_TRANSITION_INTENT)
                addAction(BANALService.COLD_START_SPORT_ESTABLISHED_INTENT)
                addAction(TrainingApplication.TRACKING_STATE_CHANGED)
            }
            ContextCompat.registerReceiver(mContext, sportChangedReceiver, sportFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Throwable) {
            // Ignored in minimal unit test contexts without receiver registration.
        }
    }

    private val searchCoordinator = PolarSearchPreScanCoordinator(mContext, scope, sdkIntProvider)
    @VisibleForTesting internal var connectingHandshakeTimeoutMs: Long = DEFAULT_CONNECTING_HANDSHAKE_TIMEOUT_MS
    private val resumeSearchAfterOfflineSync = AtomicBoolean(false)
    private val resumeSilentWatchdogAfterOfflineSync = AtomicBoolean(false)

    private val silentHrWatchdog = BleHrmSilentConnectionWatchdog()
    private val silentHrWatchdogTimer = PolarPmdStreamCoordinator.OneShotTimer(scope)
    @VisibleForTesting internal var silentHrWatchdogTimeoutMs: Long = BleHrmSilentConnectionWatchdog.DEFAULT_WATCHDOG_TIMEOUT_MS

    private val hrHealthMonitor = PolarHrStreamHealthMonitor(isOpticalSensorProvider = { isVeritySense })
    private val hrStalenessTimer = PolarPmdStreamCoordinator.OneShotTimer(scope)
    private val verityPpiRecovery = PolarPmdStreamCoordinator.YieldAwareDelayedRestart(scope)
    private val batteryRefreshHelper = PolarBatteryRefreshHelper(
        scope, { isShutDown.get() }, { !isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded() },
        { action -> synchronized(gattActionLock) { action() } }, { polarApi }, ::bridgeSessionIdentifiers,
        { id ->
            PolarOfflineGattCoordinator.getLastBatteryLevel(
                id, activeSdkStreamId, coordinatorSessionKey, polarId, macAddress
            )
        },
        ::getBatteryPercentage, ::setBatteryPercentage
    )
    @VisibleForTesting internal var verityPpiRecoveryRestartDelayMs: Long = PolarPmdStreamCoordinator.RETRY_BACKOFF_MS[0]

    override fun getHrHealthTier(nowMs: Long): HrHealthTier = hrHealthMonitor.getHrHealthTier(nowMs)

    override fun getHrModality(): HrModality = if (isVeritySense) HrModality.OPTICAL_PPG else HrModality.ECG

    private fun matchesBridgeIdentifier(candidate: String?): Boolean =
        PolarOfflineGattCoordinator.matchesDeviceIdentifier(polarId, candidate) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(macAddress, candidate) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(activeSdkStreamId, candidate) ||
            PolarOfflineGattCoordinator.matchesDeviceIdentifier(coordinatorSessionKey, candidate)

    private val offlineYieldListener = object : PolarOfflineGattCoordinator.OfflineYieldListener {
        override fun matchesDevice(polarId: String?, macAddress: String?): Boolean =
            matchesBridgeIdentifier(polarId) || matchesBridgeIdentifier(macAddress)
        override fun onOfflineYieldStarted() = pauseForOfflineSync()
        override fun onOfflineYieldFinished() = resumeAfterOfflineSync()
    }

    init {
        PolarOfflineGattCoordinator.registerOfflineYieldListener(offlineYieldListener)
        PolarStreamingLifecycleCoordinator.registerDemandListener(demandListener)
    }

    internal fun isOfflineGattYielded(): Boolean =
        PolarOfflineGattCoordinator.isOfflineGattYieldActive(polarId, macAddress, activeSdkStreamId, coordinatorSessionKey)

    /** Pauses reconnect, watchdogs, and live PMD streams during offline sync (`REQ-SET-120.2`, `REQ-SET-148.1`). */
    internal fun pauseForOfflineSync() {
        if (isShutDown.get() || !isOfflineGattYielded()) return
        if (isSearching) resumeSearchAfterOfflineSync.set(true)
        if (isConnectedFlag.get() && silentHrWatchdog.getState() != BleHrmSilentConnectionWatchdog.State.DISARMED) {
            resumeSilentWatchdogAfterOfflineSync.set(true)
        }
        cancelReconnectJob()
        searchCoordinator.cancelWatchdogAndStopScan()
        cancelSilentHrWatchdog(resetState = true)
        cancelHrStalenessTimer()
        batteryRefreshHelper.cancel()
        verityPpiRecovery.pauseForYield()
        val paused = streamCoordinator.pausePmdSlotsForYield(StreamSlot.ACC, StreamSlot.GYRO, StreamSlot.PPI) {
            if (StreamSlot.ACC in it) {
                activeAccSampleRateHz = null
                releaseOnlineAccChannels()
            }
            if (StreamSlot.GYRO in it) activeGyroSampleRateHz = null
        }
        synchronized(gattActionLock) {} // Quiescence barrier for in-flight GATT ops (`REQ-SET-129.1`).
        if (isConnectedFlag.get()) PolarPmdStreamCoordinator.stopPausedPmdStreamsQuietly(polarApi, sdkSessionId, paused)
    }

    private fun canResumeDeferredPmd(): Boolean = !isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded()

    private fun resumeDeferredPmdStreamsIfDemanded() {
        if (!canResumeDeferredPmd() || !isStreamingDemanded()) return
        val api = polarApi ?: return
        val deferred = streamCoordinator.consumeDeferredForYield()
        if (StreamSlot.ACC in deferred && streamConfig.shouldStartAcc()) {
            if (streamCoordinator.isActive(StreamSlot.ACC)) syncCadenceSensorRegistration()
            else startAccCollection(api)
        }
        if (StreamSlot.GYRO in deferred && streamConfig.shouldStartGyro(isVeritySense)) startGyroCollection(api)
        if (StreamSlot.PPI in deferred && streamConfig.shouldStartPpi(isVeritySense)) startPpiCollection(api)
    }

    private fun resumeConnectedTimers(forceWatchdog: Boolean) {
        val needsWatchdog = forceWatchdog || silentHrWatchdogTimer.currentJob() == null
        if (needsWatchdog && silentHrWatchdog.getState() != BleHrmSilentConnectionWatchdog.State.DISARMED) {
            armSilentHrWatchdog()
        }
        scheduleNextHrStalenessCheck(System.currentTimeMillis())
        batteryRefreshHelper.ensureStarted()
    }

    /** Resumes session sync, watchdog, or demand-gated PMD/reconnect after final lease release (`REQ-SET-148.1`). */
    internal fun resumeAfterOfflineSync() {
        if (isShutDown.get() || isOfflineGattYielded()) return
        if (isConnectedFlag.get()) {
            resumeConnectedTimers(resumeSilentWatchdogAfterOfflineSync.getAndSet(false))
            resumeDeferredPmdStreamsIfDemanded()
            verityPpiRecovery.resumeAfterYield(::canRestartVerityPpi, ::isOfflineGattYielded, ::restartVerityPpiAfterRecovery)
            return
        }
        resumeSilentWatchdogAfterOfflineSync.set(false)
        streamCoordinator.clearDeferredForYield()
        verityPpiRecovery.cancel()
        polarApi?.let { syncAlreadyOpenSessionIfReady(it) }
        if (isConnectedFlag.get()) {
            resumeSearchAfterOfflineSync.set(false)
            resumeConnectedTimers(forceWatchdog = false)
            return
        }
        if (!isStreamingDemanded()) {
            resumeSearchAfterOfflineSync.set(false)
            teardownIdleReconnectState(markIdleTornDown = true)
            return
        }
        if (resumeSearchAfterOfflineSync.getAndSet(false)) startSearching()
        else if (bleEnabled.get() && hasConnectedInSession.get()) scheduleBackoffReconnect()
    }

    private fun detachBridgeSessionState() {
        sessionOpenPendingFeatures.set(false)
        onlineStreamingReady.set(false)
        streamCoordinator.clearDeferredForYield()
        isConnectedFlag.set(false)
        cancelHrStalenessTimer()
        verityPpiRecovery.cancel()
        batteryRefreshHelper.cancel()
        activeBridges.remove(this@PolarOnlineStreamingBridge)
        cancelActiveStreamJobs()
        streamCoordinator.resetSessionWarningState(polarId, activeSdkStreamId, macAddress)
        unregisterSensors()
        PolarRawTelemetryRecorder.getActiveRecorder()?.let { recorder ->
            removeImuFrameListener(recorder)
        }
    }

    private fun scheduleNextHrStalenessCheck(nowMs: Long) {
        hrHealthMonitor.nextCheckDelayMs(nowMs)?.let(::scheduleHrStalenessTimer)
    }

    private fun scheduleHrStalenessTimer(delayMs: Long) {
        hrStalenessTimer.schedule(
            delayMs = delayMs,
            shouldArm = { !isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded() },
            onElapsed = { evaluateHrStaleness(System.currentTimeMillis()) }
        )
    }

    private fun cancelHrStalenessTimer() = hrStalenessTimer.cancel()

    private fun effectiveOpticalArtifactRatePercent(mode: TrackingMode): Double? =
        if (isVeritySense && !streamConfig.shouldStreamPpi(true, mode)) null else latestArtifactRatePercent

    private fun evaluateHrStaleness(nowMs: Long) {
        if (isShutDown.get() || !isConnectedFlag.get() || isOfflineGattYielded()) return
        val mode = TrainingApplication.getTrackingMode()
        val decision = hrHealthMonitor.evaluateStaleness(
            nowMs, PolarHrStreamHealthMonitor.isWorkoutActive(mode), effectiveOpticalArtifactRatePercent(mode)
        )
        if (decision.shouldClearHr) mHeartRateSensor.newValue(null)
        if (decision.shouldClearRr) mRrIntervalSensor?.newValue(null)
        if (decision.healthTierChanged) mMySensorManager?.reevaluatePrimaryHrSensor()
        if (decision.shouldTriggerRecovery) recoverHrStream()
        if (!isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded()) scheduleNextHrStalenessCheck(nowMs)
    }

    private fun isOnlineStreamingReady(): Boolean = polarApi?.let { api ->
        onlineStreamingReady.get() || findReadySessionIdentifier(api, PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING) != null
    } ?: false

    private fun canRestartVerityPpi(): Boolean = !isShutDown.get() && isConnectedFlag.get() &&
        streamConfig.shouldStreamPpi(isVeritySense, TrainingApplication.getTrackingMode()) && isOnlineStreamingReady()

    private fun restartVerityPpiAfterRecovery() {
        if (canRestartVerityPpi() && !isOfflineGattYielded()) polarApi?.let(::startPpiCollection)
    }

    private fun recoverHrStream() {
        if (isShutDown.get() || !isConnectedFlag.get() || isOfflineGattYielded()) return
        Log.w(TAG, "Recovering degraded/stale Polar HR stream on $sdkSessionId")
        if (streamConfig.shouldStartPpi(isVeritySense)) stopVerityPpiAndClearLatchedRr(forceStopFirmwarePpi = true)
        streamCoordinator.cancelSlot(PolarPmdStreamCoordinator.StreamSlot.HR)
        if (isShutDown.get() || !isConnectedFlag.get() || isOfflineGattYielded()) return
        startHrCollection()
        if (canRestartVerityPpi()) {
            verityPpiRecovery.schedule(verityPpiRecoveryRestartDelayMs, ::canRestartVerityPpi, ::isOfflineGattYielded, ::restartVerityPpiAfterRecovery)
        }
    }

    @VisibleForTesting internal fun getVerityPpiRecoveryJobForTesting(): Job? = verityPpiRecovery.currentJob()
    @VisibleForTesting internal fun triggerHrStalenessCheckForTesting(nowMs: Long) = evaluateHrStaleness(nowMs)
    @VisibleForTesting internal fun getHrStalenessJobForTesting(): Job? = hrStalenessTimer.currentJob()
    @VisibleForTesting internal fun syncVerityPpiForTrackingModeForTesting() = syncVerityPpiForTrackingMode()
    @VisibleForTesting internal fun getSilentHrWatchdogGenerationForTesting(): Long = silentHrWatchdog.getGeneration()
    @VisibleForTesting internal fun getSilentHrWatchdogJobForTesting(): Job? = silentHrWatchdogTimer.currentJob()
    @VisibleForTesting internal fun triggerSilentHrWatchdogTimeoutForTesting(expectedGeneration: Long) = onSilentHrWatchdogTimeout(expectedGeneration)

    private fun armSilentHrWatchdog() {
        val generation = silentHrWatchdog.armOnConnected()
        scheduleSilentHrWatchdogTimer(generation)
    }

    private fun scheduleSilentHrWatchdogTimer(expectedGeneration: Long) {
        if (isShutDown.get() || !isConnectedFlag.get() || silentHrWatchdog.getGeneration() != expectedGeneration) return
        if (isOfflineGattYielded()) {
            resumeSilentWatchdogAfterOfflineSync.set(true)
            return
        }
        silentHrWatchdogTimer.schedule(
            delayMs = silentHrWatchdogTimeoutMs,
            shouldArm = {
                !isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded() &&
                    silentHrWatchdog.getGeneration() == expectedGeneration
            },
            onElapsed = { onSilentHrWatchdogTimeout(expectedGeneration) }
        )
    }

    private fun cancelSilentHrWatchdog(resetState: Boolean = true) {
        silentHrWatchdogTimer.cancel { if (resetState) silentHrWatchdog.reset() }
    }

    private fun onSilentHrWatchdogTimeout(expectedGeneration: Long) {
        if (isShutDown.get() || !isConnectedFlag.get() || isOfflineGattYielded() || silentHrWatchdog.getGeneration() != expectedGeneration) return
        when (silentHrWatchdog.onWatchdogElapsed(expectedGeneration)) {
            BleHrmSilentConnectionWatchdog.Action.REENABLE_CCCD -> {
                if (isShutDown.get() || !isConnectedFlag.get() || silentHrWatchdog.getGeneration() != expectedGeneration) return
                Log.w(TAG, "Silent Polar HR connection on $sdkSessionId (${silentHrWatchdogTimeoutMs}ms without HR packets); re-subscribing HR stream")
                streamCoordinator.cancelSlot(PolarPmdStreamCoordinator.StreamSlot.HR)
                if (isShutDown.get() || !isConnectedFlag.get() || silentHrWatchdog.getGeneration() != expectedGeneration) return
                startHrCollection()
                scheduleSilentHrWatchdogTimer(expectedGeneration)
            }
            BleHrmSilentConnectionWatchdog.Action.DISCONNECT_AND_RECONNECT -> {
                val disconnected = synchronized(gattActionLock) {
                    if (isShutDown.get() || !isConnectedFlag.get() || silentHrWatchdog.getGeneration() != expectedGeneration) return
                    if (isOfflineGattYielded()) {
                        resumeSilentWatchdogAfterOfflineSync.set(true)
                        return
                    }
                    Log.w(TAG, "Persistent silent Polar HR connection on $sdkSessionId after HR re-subscribe; disconnecting aliases and reconnecting")
                    cancelSilentHrWatchdog(resetState = true)
                    detachBridgeSessionState()
                    val sessionId = sdkSessionId
                    PolarOfflineGattCoordinator.registerDeviceAliases(coordinatorSessionKey, activeSdkStreamId, polarId, macAddress)
                    PolarOfflineGattCoordinator.forceDisconnectDevice(mContext, macAddress, sessionId, clearRegistrations = false)
                    true
                }
                if (disconnected && !isShutDown.get() && !isOfflineGattYielded()) scheduleBackoffReconnect()
            }
            BleHrmSilentConnectionWatchdog.Action.NONE -> Unit
        }
    }

    private fun canArmSearchWatchdog(): Boolean =
        !isShutDown.get() && !isOfflineGattYielded() && !isConnectedFlag.get() && bleEnabled.get()

    private fun isStreamingDemanded(): Boolean = PolarStreamingLifecycleCoordinator.isStreamingDemanded(
        TrainingApplication.getTrackingMode(), BANALService.getDeviceManager()?.isSearchingForNewRemoteDevices() == true
    )

    private fun cancelReconnectJob(resetBackoffIfConnectedInSession: Boolean = false) {
        val prev = synchronized(reconnectLock) {
            armedReconnectDelayMs = 0L
            if (resetBackoffIfConnectedInSession && hasConnectedInSession.get()) {
                currentReconnectDelayMs = SensorReconnectBackoffPolicy.INITIAL_DELAY_MS
            }
            reconnectJob.also { reconnectJob = null }
        }
        prev?.cancel()
    }

    private fun onLiveConsumerDemandChanged(demanded: Boolean) {
        if (isShutDown.get()) return
        if (!demanded) {
            if (!isReceivingData() && !isOfflineGattYielded() && !isStreamingDemanded()) dispatchIdleReconnectTeardown()
        } else {
            resumeDeferredPmdStreamsIfDemanded()
            scope.launch { maybeWakeUpAfterIdleTeardown() }
        }
    }

    private fun isBridgeInactiveForLifecycle(): Boolean =
        isShutDown.get() || isReceivingData() || isOfflineGattYielded()
    private fun clearReconnectJobRef(job: Job?) = synchronized(reconnectLock) {
        if (job === reconnectJob) {
            reconnectJob = null
            armedReconnectDelayMs = 0L
        }
    }

    private fun onTrackingModeChangedForLifecycle() {
        resumeDeferredPmdStreamsIfDemanded()
        if (isBridgeInactiveForLifecycle()) return
        val maxActiveDelayMs = PolarStreamingLifecycleCoordinator.ACTIVE_WORKOUT_MAX_RECONNECT_DELAY_MS
        if (PolarHrStreamHealthMonitor.isWorkoutActive(TrainingApplication.getTrackingMode())) {
            val shouldRearm = synchronized(reconnectLock) {
                reconnectJob?.isActive == true && armedReconnectDelayMs > maxActiveDelayMs
            }
            if (shouldRearm) {
                cancelReconnectJob()
                currentReconnectDelayMs = maxActiveDelayMs
                scheduleBackoffReconnect()
            } else scope.launch { maybeWakeUpAfterIdleTeardown() }
        } else if (!isStreamingDemanded()) dispatchIdleReconnectTeardown()
    }

    private fun maybeWakeUpAfterIdleTeardown() {
        if (isBridgeInactiveForLifecycle() || isSearching) return
        if (!bleEnabled.get() || !isStreamingDemanded()) return
        if (idleTornDownAfterSession.compareAndSet(true, false)) {
            PolarStreamingLifecycleCoordinator.requestPairedDeviceSearchWakeUp()
        }
    }

    override fun hasConnectedInSession(): Boolean = hasConnectedInSession.get()

    /** Resets backoff and re-enables BLE readiness on Bluetooth {@code STATE_ON} ({@code REQ-CON-070.3}). */
    fun resetBackoffForBluetoothStateOn() {
        if (isShutDown.get()) return
        bleEnabled.set(true)
        idleTornDownAfterSession.set(false)
        cancelReconnectJob()
        currentReconnectDelayMs = SensorReconnectBackoffPolicy.INITIAL_DELAY_MS
    }
    /** Unwinds an active Polar search slot when Bluetooth turns OFF ({@code REQ-CON-070.3}). */
    fun onBluetoothAdapterTurnedOff() {
        if (isShutDown.get()) return
        bleEnabled.set(false)
        cancelReconnectJob()
        searchCoordinator.cancelWatchdogAndStopScan()
        if (isSearching) notifyStopSearching(false)
    }
    override fun resetSessionConnectionState() {
        idleTornDownAfterSession.set(false)
        teardownIdleReconnectState(markIdleTornDown = false)
    }

    private fun teardownIdleReconnectState(markIdleTornDown: Boolean) {
        if (isBridgeInactiveForLifecycle() || (markIdleTornDown && isStreamingDemanded())) return
        val wasConnectedInSession = hasConnectedInSession.getAndSet(false)
        if (markIdleTornDown && wasConnectedInSession) idleTornDownAfterSession.set(true)
        currentReconnectDelayMs = SensorReconnectBackoffPolicy.INITIAL_DELAY_MS
        cancelReconnectJob()
        super.resetSessionConnectionState()
        if (disconnectIdleSdkSessionLocked()) searchCoordinator.stopScan()
    }

    private fun disconnectIdleSdkSessionLocked(): Boolean =
        if (isBridgeInactiveForLifecycle() || isSearching) false
        else synchronized(gattActionLock) {
            if (isBridgeInactiveForLifecycle() || isSearching) false else {
                searchCoordinator.cancelWatchdogOnly()
                sessionOpenPendingFeatures.set(false)
                val sessionId = sdkSessionId
                try { polarApi?.disconnectFromDevice(sessionId) } catch (_: Throwable) {}
                PolarOfflineGattCoordinator.clearConnectingState(sessionId, macAddress)
                true
            }
        }

    override fun shouldKeepAliveOnSearchTimeout(): Boolean =
        !isShutDown.get() && (isOfflineGattYielded() || (hasConnectedInSession.get() && isStreamingDemanded()))

    @SuppressLint("NewApi")
    private fun scheduleBackoffReconnect(minDelayOverrideMs: Long = 0L) {
        val blocked = isShutDown.get() || !bleEnabled.get() || isOfflineGattYielded() ||
            !hasConnectedInSession.get() || sdkIntProvider() < Build.VERSION_CODES.TIRAMISU
        if (blocked) return
        if (!isStreamingDemanded()) {
            dispatchIdleReconnectTeardown()
            return
        }
        val teardownAfterLock = synchronized(reconnectLock) {
            when {
                isBridgeInactiveForLifecycle() || !bleEnabled.get() -> false
                !isStreamingDemanded() -> true
                reconnectJob?.isActive != true -> {
                    armBackoffReconnectJobLocked(minDelayOverrideMs)
                    false
                }
                else -> false
            }
        }
        if (teardownAfterLock) dispatchIdleReconnectTeardown()
    }
    private fun dispatchIdleReconnectTeardown() {
        cancelReconnectJob()
        scope.launch { teardownIdleReconnectState(markIdleTornDown = true) }
    }
    @SuppressLint("NewApi")
    private fun armBackoffReconnectJobLocked(minDelayOverrideMs: Long = 0L) {
        val mode = TrainingApplication.getTrackingMode()
        val coord = PolarStreamingLifecycleCoordinator
        val baseDelay = coord.computeEffectiveReconnectDelayMs(currentReconnectDelayMs, mode, mContext)
        val delayMs = maxOf(baseDelay, minDelayOverrideMs)
        currentReconnectDelayMs = coord.computeNextReconnectDelayMs(baseDelay, mode, mContext)
        armedReconnectDelayMs = delayMs
        reconnectJob = scope.launch {
            try {
                delay(delayMs)
                clearReconnectJobRef(coroutineContext[Job])
                if (isBridgeInactiveForLifecycle() || !bleEnabled.get()) return@launch
                if (!isStreamingDemanded()) {
                    teardownIdleReconnectState(markIdleTornDown = true)
                    return@launch
                }
                val quotaTs = searchCoordinator.tryAcquireBackgroundConnectSlot(isAlreadyConnectedOnSharedApi())
                if (quotaTs == null) {
                    scheduleBackoffReconnect(searchCoordinator.computeDeferredBackoffDelayMs(currentReconnectDelayMs))
                    return@launch
                }
                Log.i(TAG, "Polar background reconnect firing for $polarId after ${delayMs}ms backoff")
                PolarOfflineGattCoordinator.registerDeviceAliases(polarId, macAddress)
                val gen = searchCoordinator.armDirectConnectWatchdog(
                    searchTimeoutMsProvider(), ::canArmSearchWatchdog, ::onSearchTimeout
                )
                if (gen == null) searchCoordinator.rollbackAcquiredQuotaIfNeeded(quotaTs)
                else connectPersistentSession(expectedWatchdogGen = gen, preAcquiredQuotaTs = quotaTs)
            } finally { clearReconnectJobRef(coroutineContext[Job]) }
        }
    }

    private fun onSearchTimeout(expectedGeneration: Long, timeoutMs: Long) {
        var yieldBailedWhileSearching = false
        val timedOut = synchronized(gattActionLock) {
            if (isShutDown.get()) return
            if (isOfflineGattYielded()) {
                yieldBailedWhileSearching = isSearching
                false
            } else if (isReceivingData()) {
                return
            } else {
                when (val outcome = searchCoordinator.consumeTimeoutIfCurrent(expectedGeneration)) {
                    PolarSearchPreScanCoordinator.TimeoutOutcome.Stale -> return
                    is PolarSearchPreScanCoordinator.TimeoutOutcome.TimedOut -> {
                        val sessionId = sdkSessionId
                        Log.i(TAG, "Search timed out for Polar sensor $sessionId after $timeoutMs ms")
                        if (outcome.shouldDisconnectSdk) {
                            try { polarApi?.disconnectFromDevice(sessionId) } catch (t: Throwable) {
                                Log.w(TAG, "Polar disconnect error on timeout ($sessionId): ${t.message}")
                            }
                            PolarOfflineGattCoordinator.clearConnectingState(sessionId, macAddress)
                        }
                        true
                    }
                }
            }
        }
        searchCoordinator.stopScanIfAttempt(expectedGeneration)
        if (yieldBailedWhileSearching) {
            resumeSearchAfterOfflineSync.set(true)
            if (isSearching) notifyStopSearching(false)
            return
        }
        if (!timedOut) return
        if (isSearching) notifyStopSearching(false)
        if (hasConnectedInSession.get() && !isOfflineGattYielded()) scheduleBackoffReconnect()
    }

    private fun releaseOnlineAccChannels(vararg extraIds: String?) {
        listOfNotNull(polarId, activeSdkStreamId, coordinatorSessionKey, *extraIds).distinct().forEach {
            PolarOfflineGattCoordinator.releaseAccChannel(it, PolarOfflineGattCoordinator.ACC_OWNER_ONLINE)
        }
    }

    private fun cancelActiveStreamJobs() {
        activeAccSampleRateHz = null
        activeGyroSampleRateHz = null
        availableAccRates = emptySet()
        streamCoordinator.cancelAllStreams { releaseOnlineAccChannels() }
    }

    private fun markBridgeConnected(notifySearchSuccess: Boolean) {
        sessionOpenPendingFeatures.set(false)
        searchCoordinator.cancelWatchdogAndStopScan()
        cancelReconnectJob()
        idleTornDownAfterSession.set(false)
        hasConnectedInSession.set(true)
        currentReconnectDelayMs = SensorReconnectBackoffPolicy.INITIAL_DELAY_MS
        val wasConnected = isConnectedFlag.getAndSet(true)
        setLastActive()
        if (!wasConnected) {
            streamCoordinator.resetSessionWarningState(polarId, activeSdkStreamId, macAddress)
            registerSensors()
            armSilentHrWatchdog()
        }
        batteryRefreshHelper.ensureStarted()
        syncCadenceSensorRegistration()
        activeBridges.addIfAbsent(this@PolarOnlineStreamingBridge)
        PolarRawTelemetryRecorder.getActiveRecorder()?.let { recorder ->
            pushRawDeviceMetadata(recorder)
            addImuFrameListener(recorder)
        }
        if (notifySearchSuccess && (!wasConnected || isSearching)) {
            notifyStopSearching(true)
        }
    }

    private fun matchesBridgeDeviceInfo(info: PolarDeviceInfo): Boolean =
        PolarOfflineGattCoordinator.matchesDeviceInfo(polarId, macAddress, info) ||
            PolarOfflineGattCoordinator.matchesDeviceInfo(activeSdkStreamId, macAddress, info) ||
            PolarOfflineGattCoordinator.matchesDeviceInfo(coordinatorSessionKey, macAddress, info)

    private fun recordPolarDeviceCapability(type: PolarOfflineCapabilityStore.PolarDeviceType, identifier: String) {
        val store = PolarOfflineCapabilityStore
        store.recordGattServiceCapabilities(
            mContext, macAddress, hasPmdService = store.hasPmdService(mContext, macAddress), hasPftpService = true
        )
        store.recordSdkDeviceType(
            mContext, macAddress, type, identifier.takeIf { store.isValidCanonicalPolarId(it) }
        )
    }

    private val sdkCallback = object : PolarBleApiCallback() {
        override fun blePowerStateChanged(powered: Boolean) {
            bleEnabled.set(powered)
            if (!powered) {
                cancelReconnectJob()
                searchCoordinator.cancelWatchdogAndStopScan()
                cancelSilentHrWatchdog(resetState = true)
                detachBridgeSessionState()
                if (isSearching) notifyStopSearching(false)
            } else if (!isBridgeInactiveForLifecycle()) {
                if (hasConnectedInSession.get()) scheduleBackoffReconnect()
                else if (isStreamingDemanded()) scope.launch { maybeWakeUpAfterIdleTeardown() }
            }
        }

        override fun deviceConnecting(polarDeviceInfo: PolarDeviceInfo) {
            if (!matchesBridgeDeviceInfo(polarDeviceInfo) || isShutDown.get() || isConnectedFlag.get() || isOfflineGattYielded()) return
            val graceMs = maxOf(searchTimeoutMsProvider(), connectingHandshakeTimeoutMs)
            val extended = searchCoordinator.extendForConnectingHandshakeIfEligible(
                graceMs, ::canArmSearchWatchdog, ::onSearchTimeout
            )
            if (extended != null) {
                Log.i(TAG, "Polar sensor ${polarDeviceInfo.deviceId} connecting; extending handshake timeout to ${graceMs}ms")
            }
        }

        override fun deviceConnected(polarDeviceInfo: PolarDeviceInfo) {
            if (!matchesBridgeDeviceInfo(polarDeviceInfo)) return
            PolarOfflineCapabilityStore.recordDisMetadata(mContext, macAddress, serialNumber = polarDeviceInfo.deviceId)
            markBridgeConnected(notifySearchSuccess = true)
            hydrateBatteryLevel(polarApi, polarDeviceInfo.deviceId)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun deviceDisconnected(polarDeviceInfo: PolarDeviceInfo) {
            if (!matchesBridgeDeviceInfo(polarDeviceInfo)) return
            cancelSilentHrWatchdog(resetState = true)
            detachBridgeSessionState()
            if (!isShutDown.get() && !isOfflineGattYielded() && hasConnectedInSession.get()) {
                scheduleBackoffReconnect()
            }
        }

        override fun bleSdkFeatureReady(identifier: String, feature: PolarBleApi.PolarBleSdkFeature) {
            if (!matchesBridgeIdentifier(identifier)) return
            if (!isConnectedFlag.get() && sessionOpenPendingFeatures.get()) {
                val cur = activeSdkStreamId
                val newReady = !cur.equals(identifier, true) && isFeatureReadySafe(polarApi, identifier, feature)
                if (cur == null || (newReady && !isFeatureReadySafe(polarApi, cur, feature))) {
                    activeSdkStreamId = identifier
                    PolarOfflineGattCoordinator.registerDeviceAliases(identifier, macAddress)
                }
                markBridgeConnected(notifySearchSuccess = true)
                hydrateBatteryLevel(polarApi, identifier)
            }
            when (feature) {
                PolarBleApi.PolarBleSdkFeature.FEATURE_HR -> startHrCollection()
                PolarBleApi.PolarBleSdkFeature.FEATURE_BATTERY_INFO ->
                    hydrateBatteryLevel(polarApi, identifier, allowApiFallback = true)
                PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING -> {
                    val store = PolarOfflineCapabilityStore
                    val hasPftp = store.hasPftpService(mContext, macAddress)
                    store.recordGattServiceCapabilities(mContext, macAddress, true, hasPftp)
                    if (!isShutDown.get() && isConnectedFlag.get()) {
                        onlineStreamingReady.set(true)
                        startImuCollection()
                    }
                }
                PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING -> {
                    recordPolarDeviceCapability(PolarOfflineCapabilityStore.PolarDeviceType.H10, identifier)
                    if (isConnectedFlag.get()) syncCadenceSensorRegistration()
                }
                PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING -> {
                    recordPolarDeviceCapability(PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE, identifier)
                    if (isConnectedFlag.get()) {
                        syncCadenceSensorRegistration()
                        maybeStartVerityStreamsIfReady()
                    }
                }
                else -> Unit
            }
        }

        override fun batteryLevelReceived(identifier: String, level: Int) {
            if (!isShutDown.get() && matchesBridgeIdentifier(identifier) && isValidPolarBatteryLevel(level)) {
                setBatteryPercentage(level)
                batteryRefreshHelper.resetTimer()
            }
        }

        override fun disInformationReceived(identifier: String, uuid: UUID, value: String) {
            if (matchesBridgeIdentifier(identifier)) handleDisCharacteristic(uuid.toString(), value)
        }
        override fun disInformationReceived(identifier: String, disInfo: DisInfo) {
            if (matchesBridgeIdentifier(identifier)) handleDisCharacteristic(disInfo.key, disInfo.value)
        }
        override fun htsNotificationReceived(identifier: String, data: PolarHealthThermometerData) = Unit
    }
    override fun addSensors() {
        mHeartRateSensor = MySensor(this, SensorType.HR)
        addSensor(mHeartRateSensor)
    }
    override fun getProtocol(): Protocol = Protocol.BLUETOOTH_LE
    fun getAddress(): String = macAddress
    override fun isReceivingData(): Boolean = isConnectedFlag.get() && !isShutDown.get()

    private fun isAlreadyConnectedOnSharedApi(): Boolean = bleEnabled.get() && (
        bridgeSessionIdentifiers().any { PolarOfflineGattCoordinator.isDeviceConnected(it) } ||
            resolveSharedPolarApi()?.let { api ->
                SYNCED_SDK_FEATURES.any { findReadySessionIdentifier(api, it) != null }
            } == true
        )
    private fun resolveSharedPolarApi(): PolarBleApi? = polarApi
        ?: PolarOfflineGattCoordinator.getActiveSession(polarId)
        ?: PolarOfflineGattCoordinator.getActiveSession(macAddress)
    private fun releaseUnarmedSearch() {
        if (isOfflineGattYielded()) resumeSearchAfterOfflineSync.set(true)
        if (isSearching) notifyStopSearching(isConnectedFlag.get())
    }
    @SuppressLint("NewApi")
    override fun startSearching() {
        if (isShutDown.get() || sdkIntProvider() < Build.VERSION_CODES.TIRAMISU) {
            notifySearchResult(false)
            return
        }
        if (isOfflineGattYielded()) {
            resumeSearchAfterOfflineSync.set(true)
            notifySearchResult(false)
            return
        }
        if (isReceivingData()) {
            notifySearchResult(true)
            return
        }
        idleTornDownAfterSession.set(false)
        cancelReconnectJob(resetBackoffIfConnectedInSession = true)
        notifyStartSearching()
        PolarOfflineGattCoordinator.registerDeviceAliases(polarId, macAddress)
        val timeoutMs = searchTimeoutMsProvider()
        if (isAlreadyConnectedOnSharedApi()) {
            val gen = searchCoordinator.armDirectConnectWatchdog(timeoutMs, ::canArmSearchWatchdog, ::onSearchTimeout)
            if (gen == null) releaseUnarmedSearch() else connectPersistentSession(expectedWatchdogGen = gen)
            return
        }
        val attemptGen = searchCoordinator.armPreScanWatchdog(timeoutMs, ::canArmSearchWatchdog, ::onSearchTimeout)
        if (attemptGen == null) {
            releaseUnarmedSearch()
            return
        }
        val startResult = searchCoordinator.startPreScan(
            attemptGen = attemptGen, macAddress = macAddress, polarId = polarId,
            onTargetDetected = { _, id -> launchPreScanCallback { onPreScanTargetDetected(attemptGen, id) } },
            onScanFailed = { code -> launchPreScanCallback { onPreScanFailed(attemptGen, code) } }
        )
        if (startResult == PolarSearchPreScanCoordinator.StartResult.UNAVAILABLE) {
            searchCoordinator.tryAcquirePreScanUnavailableFallback(attemptGen)?.let {
                connectPersistentSession(expectedWatchdogGen = attemptGen, preAcquiredQuotaTs = it)
            }
        }
    }
    private fun launchPreScanCallback(action: () -> Unit) {
        scope.launch {
            if (isShutDown.get() || isConnectedFlag.get() || !bleEnabled.get()) return@launch
            if (isOfflineGattYielded()) {
                resumeSearchAfterOfflineSync.set(true)
                if (isSearching) notifyStopSearching(false)
            } else action()
        }
    }
    @SuppressLint("NewApi")
    private fun onPreScanTargetDetected(attemptGen: Long, discoveredPolarId: String?) {
        if (!discoveredPolarId.isNullOrBlank()) {
            PolarOfflineGattCoordinator.registerDeviceAliases(discoveredPolarId, polarId, macAddress)
        }
        val graceMs = maxOf(searchTimeoutMsProvider(), connectingHandshakeTimeoutMs)
        val gen = searchCoordinator.consumePreScanDetection(
            attemptGen, graceMs, ::canArmSearchWatchdog, ::onSearchTimeout
        ) ?: return
        connectPersistentSession(expectedWatchdogGen = gen, recordExternalScanOnDispatch = true)
    }
    @SuppressLint("NewApi")
    private fun onPreScanFailed(attemptGen: Long, errorCode: Int) {
        searchCoordinator.tryAcquirePreScanFailedFallback(attemptGen, errorCode)?.let {
            connectPersistentSession(expectedWatchdogGen = attemptGen, preAcquiredQuotaTs = it)
        }
    }
    private fun canConnectNow(expectedWatchdogGen: Long?): Boolean =
        !isShutDown.get() && bleEnabled.get() &&
            (expectedWatchdogGen == null || searchCoordinator.isWatchdogGenerationCurrent(expectedWatchdogGen))
    private fun acquirePersistentApiIfNeeded(coordKey: String): Pair<PolarBleApi, Boolean> {
        val existing = synchronized(gattActionLock) { polarApi }
        return if (existing != null) existing to false else PolarOfflineGattCoordinator.acquirePersistentSession(
            context = mContext, polarId = coordKey, macAddress = macAddress,
            callback = sdkCallback, apiFactory = apiFactory
        ).also { it.setAutomaticReconnection(true) } to true
    }
    private fun publishApiLocked(api: PolarBleApi, acquiredNow: Boolean, allowed: Boolean): Int = when {
        !acquiredNow -> 0
        !allowed -> if (polarApi == null) 2 else 1
        polarApi == null -> {
            polarApi = api
            0
        }
        else -> 1
    }
    private fun cleanupUnpublishedApi(coordKey: String, api: PolarBleApi, mode: Int) {
        if (mode == 2) PolarOfflineGattCoordinator.releasePersistentSession(coordKey, macAddress, api, sdkCallback)
        else if (mode == 1) PolarOfflineGattCoordinator.releasePolarApi(api)
    }
    private fun handleConnectSessionFailure(t: Throwable) {
        sessionOpenPendingFeatures.set(false)
        Log.w(TAG, "Failed to start persistent Polar PMD session for $polarId: ${t.message}", t)
        searchCoordinator.cancelWatchdogAndStopScan()
        if (isSearching) notifyStopSearching(false)
        if (!isShutDown.get() && bleEnabled.get() && !isOfflineGattYielded() && hasConnectedInSession.get()) {
            scheduleBackoffReconnect()
        }
    }
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun connectPersistentSession(
        expectedWatchdogGen: Long? = null,
        preAcquiredQuotaTs: Long? = null,
        recordExternalScanOnDispatch: Boolean = false
    ) {
        if (!canConnectNow(expectedWatchdogGen)) {
            searchCoordinator.rollbackAcquiredQuotaIfNeeded(preAcquiredQuotaTs)
            return
        }
        var dispatched = false
        var recordedTs: Long? = null
        try {
            val needExt = recordExternalScanOnDispatch && preAcquiredQuotaTs == null && !isAlreadyConnectedOnSharedApi()
            val coordKey = coordinatorSessionKey ?: polarId.also { coordinatorSessionKey = it }
            val streamId = activeSdkStreamId ?: coordKey.also { activeSdkStreamId = it }
            val (api, acquiredNow) = acquirePersistentApiIfNeeded(coordKey)
            var releaseMode = 0
            var yieldBailed = false
            val targetApi = synchronized(gattActionLock) {
                val allowed = canConnectNow(expectedWatchdogGen)
                releaseMode = publishApiLocked(api, acquiredNow, allowed)
                val active = polarApi ?: api
                when {
                    !allowed -> null
                    isOfflineGattYielded() -> {
                        yieldBailed = true
                        null
                    }
                    else -> {
                        sessionOpenPendingFeatures.set(true)
                        active.connectToDevice(streamId)
                        dispatched = true
                        if (needExt) recordedTs = searchCoordinator.recordPostPreScanConnectDispatch()
                        active
                    }
                }
            }
            finalizeConnectAttempt(coordKey, api, targetApi, releaseMode, yieldBailed, dispatched, preAcquiredQuotaTs)
        } catch (t: Throwable) {
            if (!dispatched) searchCoordinator.rollbackAcquiredQuotaIfNeeded(preAcquiredQuotaTs)
            searchCoordinator.rollbackAcquiredQuotaIfNeeded(recordedTs)
            handleConnectSessionFailure(t)
        }
    }
    @Suppress("LongParameterList")
    private fun finalizeConnectAttempt(
        coordKey: String, api: PolarBleApi, targetApi: PolarBleApi?, releaseMode: Int,
        yieldBailed: Boolean, dispatched: Boolean, preAcquiredQuotaTs: Long?
    ) {
        if (!dispatched) searchCoordinator.rollbackAcquiredQuotaIfNeeded(preAcquiredQuotaTs)
        if (releaseMode != 0) cleanupUnpublishedApi(coordKey, api, releaseMode)
        if (yieldBailed && isSearching) {
            resumeSearchAfterOfflineSync.set(true)
            notifyStopSearching(false)
        }
        if (targetApi != null) syncAlreadyOpenSessionIfReady(targetApi)
    }

    private fun isFeatureReadySafe(
        api: PolarBleApi?, identifier: String, feature: PolarBleApi.PolarBleSdkFeature
    ): Boolean = api != null && identifier.isNotBlank() &&
        try { api.isFeatureReady(identifier, feature) } catch (_: Throwable) { false }
    private fun bridgeSessionIdentifiers(extraId: String? = null): Set<String> =
        collectBridgeIdentifiers(extraId, activeSdkStreamId, coordinatorSessionKey, polarId, macAddress)
    private fun hydrateBatteryLevel(api: PolarBleApi?, extraId: String? = null, allowApiFallback: Boolean = false) =
        batteryRefreshHelper.hydrate(api, extraId, allowApiFallback)
    private fun findReadySessionIdentifier(api: PolarBleApi, feature: PolarBleApi.PolarBleSdkFeature): String? =
        bridgeSessionIdentifiers().firstOrNull { isFeatureReadySafe(api, it, feature) }
    private fun syncAlreadyOpenSessionIfReady(api: PolarBleApi) {
        if (isShutDown.get()) return
        fun readyId(f: PolarBleApi.PolarBleSdkFeature) = findReadySessionIdentifier(api, f)
        val hrReadyId = readyId(PolarBleApi.PolarBleSdkFeature.FEATURE_HR)
        val streamingReadyId = readyId(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING)
        val h10ReadyId = readyId(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_H10_EXERCISE_RECORDING)
        val verityReadyId = readyId(PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_OFFLINE_RECORDING)
        val batteryReadyId = readyId(PolarBleApi.PolarBleSdkFeature.FEATURE_BATTERY_INFO)
        val resolvedReadyId = hrReadyId ?: streamingReadyId ?: h10ReadyId ?: verityReadyId ?: batteryReadyId
        val coord = PolarOfflineGattCoordinator
        val coordinatorConnected = coord.isDeviceConnected(coordinatorSessionKey) ||
            coord.isDeviceConnected(polarId) || coord.isDeviceConnected(macAddress)
        if (resolvedReadyId == null && !coordinatorConnected) return
        if (resolvedReadyId != null && !resolvedReadyId.equals(activeSdkStreamId, ignoreCase = true)) {
            activeSdkStreamId = resolvedReadyId
            coord.registerDeviceAliases(resolvedReadyId, macAddress)
        }
        h10ReadyId?.let { recordPolarDeviceCapability(PolarOfflineCapabilityStore.PolarDeviceType.H10, it) }
        verityReadyId?.let { recordPolarDeviceCapability(PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE, it) }
        markBridgeConnected(notifySearchSuccess = true)
        hydrateBatteryLevel(api, batteryReadyId, allowApiFallback = batteryReadyId != null)
        if (hrReadyId != null) startHrCollection()
        if (streamingReadyId != null) {
            onlineStreamingReady.set(true)
            val store = PolarOfflineCapabilityStore
            store.recordGattServiceCapabilities(mContext, macAddress, true, store.hasPftpService(mContext, macAddress))
            startImuCollection()
        }
    }
    private fun startHrCollection() {
        val api = polarApi ?: return
        val sessionId = sdkSessionId
        streamCoordinator.launchStream(StreamSlot.HR) {
            streamCoordinator.collectBounded(api.startHrStreaming(sessionId)) {
                processHrData(it, System.currentTimeMillis())
            }
        }
    }
    private fun handleDisCharacteristic(key: String, value: String) {
        if (PolarPmdStreamCoordinator.recordDisCharacteristic(mContext, macAddress, key, value) && isConnectedFlag.get()) {
            syncCadenceSensorRegistration()
            maybeStartVerityStreamsIfReady()
        }
        if (getBatteryPercentage() < 0) hydrateBatteryLevel(polarApi)
        if (isConnectedFlag.get()) pushRawDeviceMetadata()
    }
    private fun maybeStartVerityStreamsIfReady() {
        val api = polarApi ?: return
        val online = PolarBleApi.PolarBleSdkFeature.FEATURE_POLAR_ONLINE_STREAMING
        if (isShutDown.get() || !isVeritySense || findReadySessionIdentifier(api, online) == null) return
        if (streamConfig.shouldStartGyro(true)) startGyroCollection(api)
        if (streamConfig.shouldStartPpi(true)) startPpiCollection(api)
    }
    private fun startImuCollection() {
        val api = polarApi ?: return
        if (isShutDown.get()) return
        if (streamConfig.shouldStartAcc()) startAccCollection(api)
        if (streamConfig.shouldStartGyro(isVeritySense)) startGyroCollection(api)
        if (streamConfig.shouldStartPpi(isVeritySense)) startPpiCollection(api)
    }
    /** Starts Verity optical PPI when opted in and resting (`REQ-SET-155.3`, `REQ-SET-126.1`). */
    private fun startPpiCollection(api: PolarBleApi) {
        if (!streamConfig.shouldStartPpi(isVeritySense)) return
        if (!PolarHrStreamHealthMonitor.shouldStreamVerityPpi(true, TrainingApplication.getTrackingMode())) {
            stopVerityPpiAndClearLatchedRr(forceStopFirmwarePpi = !isOfflineGattYielded())
            return
        }
        val sessionId = sdkSessionId
        val shouldStreamPpi = {
            canResumeDeferredPmd() && streamConfig.shouldStreamPpi(isVeritySense, TrainingApplication.getTrackingMode())
        }
        streamCoordinator.launchYieldAwarePmdStream(StreamSlot.PPI, ::isOfflineGattYielded, shouldStreamPpi) {
            val hasPpi = api.getAvailableOnlineStreamDataTypes(sessionId).contains(PolarBleApi.PolarDeviceDataType.PPI)
            if (!hasPpi || !shouldStreamPpi()) return@launchYieldAwarePmdStream
            streamCoordinator.collectPmdWithAlreadyInStateRecovery(
                PmdMeasurementType.PPI, sessionId, { api.stopStreaming(sessionId, PmdMeasurementType.PPI) },
                { api.startPpiStreaming(sessionId) }, shouldStreamPpi, ::isOfflineGattYielded
            ) { processPpiData(it, System.currentTimeMillis()) }
        }
    }

    private fun syncVerityPpiForTrackingMode() {
        if (isShutDown.get() || !isConnectedFlag.get() || !streamConfig.shouldStartPpi(isVeritySense)) return
        if (PolarHrStreamHealthMonitor.shouldStreamVerityPpi(true, TrainingApplication.getTrackingMode())) {
            if (!isOfflineGattYielded()) maybeStartVerityStreamsIfReady()
        } else {
            stopVerityPpiAndClearLatchedRr()
        }
    }

    private fun stopVerityPpiAndClearLatchedRr(forceStopFirmwarePpi: Boolean = false) {
        verityPpiRecovery.cancel()
        val wasStreamingPpi = streamCoordinator.isActive(PolarPmdStreamCoordinator.StreamSlot.PPI) ||
            streamCoordinator.isJobActive(PolarPmdStreamCoordinator.StreamSlot.PPI)
        streamCoordinator.cancelSlot(PolarPmdStreamCoordinator.StreamSlot.PPI)
        if (wasStreamingPpi || forceStopFirmwarePpi) {
            polarApi?.let { PolarPmdStreamCoordinator.stopPmdStreamsQuietly(it, sdkSessionId, PmdMeasurementType.PPI) }
        }
        mRrIntervalSensor?.newValue(null)
        ppiStreamProcessor.reset()
        perDeviceHrvController.onAccumulatorsReset()
        hrHealthMonitor.resetRrAndOpticalArtifactState()
        mMySensorManager?.reevaluatePrimaryHrSensor()
    }

    private fun tryAcquireOnlineAccChannel(accOwnerKey: String): Boolean {
        if (isShutDown.get() || !isConnectedFlag.get()) return false
        val acquired = PolarOfflineGattCoordinator.tryAcquireAccChannel(accOwnerKey, PolarOfflineGattCoordinator.ACC_OWNER_ONLINE)
        if (!acquired) Log.w(TAG, "Skipping online ACC stream on $accOwnerKey: ACC channel locked by offline recording.")
        return acquired
    }

    private fun startAccCollection(api: PolarBleApi) {
        if (!streamConfig.shouldStartAcc()) return
        val accOwnerKey = polarId
        val sessionId = sdkSessionId
        streamCoordinator.launchYieldAwarePmdStream(
            StreamSlot.ACC, ::isOfflineGattYielded,
            preAcquire = { tryAcquireOnlineAccChannel(accOwnerKey) },
            onFinalCleanup = {
                activeAccSampleRateHz = null
                releaseOnlineAccChannels(accOwnerKey)
            }
        ) {
            highRateRunningDynamicsActive = !isVeritySense && isRunSportActive()
            val setting = resolveAccSetting(api, sessionId)
            if (isOfflineGattYielded()) return@launchYieldAwarePmdStream
            streamCoordinator.collectPmdWithAlreadyInStateRecovery(
                pmdType = PmdMeasurementType.ACC, sessionId = sessionId,
                stopStreaming = { api.stopStreaming(sessionId, PmdMeasurementType.ACC) },
                streamFactory = { api.startAccStreaming(sessionId, setting) },
                isOfflineYielded = ::isOfflineGattYielded, onSample = { processAccData(it) }
            )
        }
    }

    private fun startGyroCollection(api: PolarBleApi) {
        if (!streamConfig.shouldStartGyro(isVeritySense)) return
        val sessionId = sdkSessionId
        streamCoordinator.launchYieldAwarePmdStream(
            StreamSlot.GYRO, ::isOfflineGattYielded, { !isShutDown.get() && isConnectedFlag.get() },
            onFinalCleanup = { activeGyroSampleRateHz = null }
        ) {
            val setting = PolarPmdStreamCoordinator.resolveGyroSetting(api, sessionId)
            if (isOfflineGattYielded()) return@launchYieldAwarePmdStream
            activeGyroSampleRateHz = setting.settings[PolarSensorSetting.SettingType.SAMPLE_RATE]?.firstOrNull()
            pushRawDeviceMetadata()
            streamCoordinator.collectPmdWithAlreadyInStateRecovery(
                pmdType = PmdMeasurementType.GYRO, sessionId = sessionId,
                stopStreaming = { api.stopStreaming(sessionId, PmdMeasurementType.GYRO) },
                streamFactory = { api.startGyroStreaming(sessionId, setting) },
                isOfflineYielded = ::isOfflineGattYielded, onSample = { processGyroData(it) }
            )
        }
    }

    private suspend fun resolveAccSetting(api: PolarBleApi, sessionId: String): PolarSensorSetting {
        highRateRunningDynamicsActive = !isVeritySense && isRunSportActive()
        val (setting, rates) = PolarPmdStreamCoordinator.resolveAccSetting(api, sessionId, isVeritySense, highRateRunningDynamicsActive)
        availableAccRates = rates
        activeAccSampleRateHz = setting.settings[PolarSensorSetting.SettingType.SAMPLE_RATE]?.firstOrNull()
        pushRawDeviceMetadata()
        return setting
    }

    /**
     * Processes a live [PolarHrData] packet into `SensorType.HR`, `SensorType.RR_INTERVAL`, and
     * [RrBeatSource] listeners, applying stream-health validation and flatline/invalid clearing (`REQ-SET-126.2`).
     */
    fun processHrData(data: PolarHrData, packetArrivalMs: Long) {
        if (isShutDown.get()) return
        val mode = TrainingApplication.getTrackingMode()
        val isWorkoutActive = PolarHrStreamHealthMonitor.isWorkoutActive(mode)
        val artifactRate = effectiveOpticalArtifactRatePercent(mode)
        val ts = packetArrivalMs
        for (sample in data.samples) {
            val decision = hrHealthMonitor.onHrSample(
                sample.hr, sample.contactStatusSupported, sample.contactStatus, ts, isWorkoutActive, artifactRate
            )
            if (decision.acceptForSensor) {
                if (silentHrWatchdog.onHrPacketReceived()) cancelSilentHrWatchdog(resetState = false)
                mHeartRateSensor.newValue(sample.hr)
                notifyImuListeners("onHrSample") { it.onHrSample(polarId, sample.hr, ts * NS_PER_MS) }
            } else {
                if (decision.shouldClearHr) mHeartRateSensor.newValue(null)
                if (decision.shouldClearRr) mRrIntervalSensor?.newValue(null)
            }
            scheduleNextHrStalenessCheck(ts)
            if (decision.healthTierChanged) mMySensorManager?.reevaluatePrimaryHrSensor()
            if (decision.shouldTriggerRecovery) recoverHrStream()
            if (decision.acceptForSensor && sample.rrAvailable && sample.rrsMs.isNotEmpty())
                dispatchRrSamples(sample.rrsMs, ts)
        }
    }

    private fun isSensorDispatchBlocked(): Boolean = isShutDown.get() || sensorsDetached
    private fun canProcessPpi(): Boolean = !isSensorDispatchBlocked() &&
        streamConfig.shouldStreamPpi(isVeritySense, TrainingApplication.getTrackingMode())
    private fun dispatchRrSamples(rrListMs: List<Int>, packetArrivalMs: Long) {
        if (rrListMs.isEmpty()) return
        var sensorAdded = false
        val (rrSensor, events) = synchronized(sensorStateLock) {
            if (isSensorDispatchBlocked()) return
            val sensor = mRrIntervalSensor ?: MySensor<Int>(this, SensorType.RR_INTERVAL).also {
                mRrIntervalSensor = it
                registerDynamicSensorLocked(it)
                sensorAdded = true
            }
            packetCounter++
            val bundle = RrBeatNormalization.reconstructBundle(
                rrListMs.map { it.toDouble() }, packetArrivalMs,
                lastBeatTimestampMs, lastNormalRrMs, packetCounter, ProtocolType.BLE
            )
            lastBeatTimestampMs = bundle.lastBeatTimestampMs
            lastNormalRrMs = bundle.lastNormalRrMs
            sensor to bundle.events
        }
        if (sensorAdded) notifySensorsChanged()
        for (event in events) {
            if (isSensorDispatchBlocked()) break
            rrSensor.newValue(Math.round(event.rrMs).toInt())
            dispatchRrBeat(event)
        }
    }

    private fun ensureRrSensorForPpi(): MySensor<Int>? {
        var sensorAdded = false
        val sensor = synchronized(sensorStateLock) {
            if (!canProcessPpi()) null else mRrIntervalSensor ?: MySensor<Int>(this, SensorType.RR_INTERVAL).also {
                mRrIntervalSensor = it
                registerDynamicSensorLocked(it)
                sensorAdded = true
            }
        }
        if (sensorAdded) notifySensorsChanged()
        return sensor
    }

    /** Processes Verity Sense optical [PolarPpiData] packets via [PolarPpiStreamProcessor] (`REQ-HRV-051.1`). */
    fun processPpiData(data: PolarPpiData, packetArrivalMs: Long) {
        if (!canProcessPpi()) return
        for (event in ppiStreamProcessor.processSamples(data.samples, packetArrivalMs)) {
            if (isSensorDispatchBlocked()) return
            val isClean = event.artifactFlag == RrBeatEvent.ARTIFACT_NORMAL
            if (isClean) {
                val rrSensor = ensureRrSensorForPpi() ?: break
                rrSensor.newValue(Math.round(event.rrMs).toInt())
            }
            dispatchRrBeat(event)
            val artifactRate = effectiveOpticalArtifactRatePercent(TrainingApplication.getTrackingMode())
            val rrDecision = hrHealthMonitor.onRrSample(isClean, packetArrivalMs, artifactRate)
            if (rrDecision.shouldClearRr) mRrIntervalSensor?.newValue(null)
            if (rrDecision.healthTierChanged) mMySensorManager?.reevaluatePrimaryHrSensor()
        }
    }

    private inline fun notifyImuListeners(eventName: String, invoke: (ImuFrameListener) -> Unit) {
        for (listener in imuFrameListeners) {
            try { invoke(listener) } catch (e: Exception) { Log.w(TAG, "ImuFrameListener.$eventName: ${e.message}") }
        }
    }

    /**
     * Processes live [PolarAccelerometerData] frames, notifies raw IMU listeners, and emits
     * IMU-derived `CADENCE`/`STRIDES` strictly when [BSportType.RUN] is active (`REQ-SET-112.4`).
     */
    fun processAccData(data: PolarAccelerometerData) {
        if (isShutDown.get() || !streamConfig.shouldStartAcc()) return
        notifyImuListeners("onAccFrame") { it.onAccFrame(polarId, data) }
        val isRunSport = isRunSportActive()
        syncCadenceSensorRegistration(isRunSport)
        if (!isRunSport) return
        cadenceController.processAccSamples(data, isVeritySense)
    }

    /**
     * Processes live [PolarGyroData] frames, notifies raw IMU listeners, and feeds Verity Sense
     * arm-swing gyroscope telemetry into [PolarLiveRunningCadenceEstimator] when [BSportType.RUN]
     * is active (`REQ-SET-114.3`).
     */
    fun processGyroData(data: PolarGyroData) {
        if (isShutDown.get() || !streamConfig.shouldStartGyro(isVeritySense)) return
        notifyImuListeners("onGyroFrame") { it.onGyroFrame(polarId, data) }
        val isRunSport = isRunSportActive()
        syncCadenceSensorRegistration(isRunSport)
        if (!isRunSport || !isVeritySense) return
        cadenceController.processGyroSamples(data)
    }

    /**
     * Synchronizes registration of IMU-derived [SensorType.CADENCE] and [SensorType.STRIDES]
     * strictly to [BSportType.RUN] when live IMU streaming is enabled (`REQ-SET-155.3`).
     */
    fun syncCadenceSensorRegistration(runActive: Boolean = isRunSportActive()) {
        if (isShutDown.get()) return
        val effectiveRun = runActive && streamConfig.shouldRegisterImuCadence()
        val verity = isVeritySense
        highRateRunningDynamicsActive = !verity && effectiveRun
        var changed = false
        var shouldResetEstimator = false
        synchronized(sensorStateLock) {
            if (isShutDown.get() || (effectiveRun && sensorsDetached)) return
            if (effectiveRun) {
                val prevCad = mCadenceSensor
                mCadenceSensor = ensureDoubleDynLocked(prevCad, SensorType.CADENCE)
                changed = ensureStridesSensorRegisteredLocked() || (prevCad == null) || changed
                if (!verity) changed = ensureH10DynamicsLocked() || changed
            } else {
                unregisterImuCadenceSensorsLocked()
                shouldResetEstimator = true
            }
        }
        if (changed) notifySensorsChanged()
        if (shouldResetEstimator) resetCadenceEstimators()
        maybeRenegotiateAccRate(effectiveRun)
    }

    private fun ensureH10DynamicsLocked(): Boolean {
        val vo = mVerticalOscillationSensor
        val gct = mGroundContactTimeSensor
        val bal = mGroundContactBalanceSensor
        mVerticalOscillationSensor = ensureDoubleDynLocked(vo, SensorType.VERTICAL_OSCILLATION)
        mGroundContactTimeSensor = ensureDoubleDynLocked(gct, SensorType.GROUND_CONTACT_TIME)
        mGroundContactBalanceSensor = ensureDoubleDynLocked(bal, SensorType.GROUND_CONTACT_BALANCE)
        return vo == null || gct == null || bal == null
    }

    private fun ensureDoubleDynLocked(cur: MySensor<Double>?, type: SensorType): MySensor<Double> =
        cur ?: MySensor<Double>(this, type).also { registerDynamicSensorLocked(it) }

    private fun registerDynamicSensorLocked(sensor: MySensor<*>, preActivate: Boolean = false) {
        if (preActivate) sensor.activateSensor()
        addSensor(sensor)
        mMySensorManager?.registerSensor(sensor)
        if (!preActivate) sensor.activateSensor()
    }

    private fun ensureStridesSensorRegisteredLocked(): Boolean {
        val sensor = if (isSensorDispatchBlocked()) null else {
            mStridesSensor ?: MyIntegerAccumulatorSensor(this, SensorType.STRIDES, true).also { mStridesSensor = it }
        }
        return if (sensor != null && stridesSensorRegistered.compareAndSet(false, true)) {
            registerDynamicSensorLocked(sensor, preActivate = true)
            true
        } else false
    }

    private fun maybeRenegotiateAccRate(runActive: Boolean) {
        val api = polarApi ?: return
        if (!streamConfig.shouldStartAcc() || isVeritySense || !isConnectedFlag.get()) return
        if (isOfflineGattYielded() || !streamCoordinator.isActive(StreamSlot.ACC)) return
        val currentRate = activeAccSampleRateHz ?: return
        val desiredRate = PolarPmdStreamCoordinator.computeDesiredAccRateHz(availableAccRates, isVeritySense = false, highRateRunningDynamicsActive = runActive) ?: return
        if (desiredRate == currentRate) return
        val sessionId = sdkSessionId
        streamCoordinator.renegotiateSlot(
            slot = PolarPmdStreamCoordinator.StreamSlot.ACC,
            isAllowedToRelaunch = { !isShutDown.get() && isConnectedFlag.get() && !isOfflineGattYielded() },
            onOldSlotCancelled = {
                activeAccSampleRateHz = null
                releaseOnlineAccChannels()
            },
            stopStreaming = { api.stopStreaming(sessionId, PmdMeasurementType.ACC) },
            beforeRelaunch = { cadenceController.resetRunningDynamics() },
            onAborted = { onAccRenegotiationAborted() },
            relaunch = { startAccCollection(api) }
        )
    }
    @VisibleForTesting internal fun setOnRenegotiationExitForTesting(listener: (() -> Unit)?) {
        streamCoordinator.onRenegotiationFinallyForTesting = listener?.let { f -> { _ -> f() } }
    }
    private fun onAccRenegotiationAborted() {
        if (isShutDown.get() || !isConnectedFlag.get() || !streamConfig.shouldStartAcc()) return
        if (isOfflineGattYielded()) {
            streamCoordinator.markDeferredForYield(PolarPmdStreamCoordinator.StreamSlot.ACC)
            if (isOfflineGattYielded()) return
        }
        if (!streamCoordinator.isActive(PolarPmdStreamCoordinator.StreamSlot.ACC) && !streamCoordinator.isRenegotiating(PolarPmdStreamCoordinator.StreamSlot.ACC)) {
            if (isStreamingDemanded()) {
                streamCoordinator.clearDeferredForYield(PolarPmdStreamCoordinator.StreamSlot.ACC)
                polarApi?.let(::startAccCollection)
            } else streamCoordinator.markDeferredForYield(PolarPmdStreamCoordinator.StreamSlot.ACC)
        }
    }

    private fun unregisterAndRemoveSensor(sensor: MySensor<*>?, sensorType: SensorType) {
        if (sensor == null) return
        sensor.deactivateSensor()
        mMySensorManager?.unregisterSensor(sensor)
        removeSensor(sensorType)
    }
    private fun unregisterImuCadenceSensorsLocked(clearStridesInstance: Boolean = false) {
        unregisterAndRemoveSensor(mCadenceSensor, SensorType.CADENCE)
        mCadenceSensor = null
        stridesSensorRegistered.set(false)
        unregisterAndRemoveSensor(mStridesSensor, SensorType.STRIDES)
        if (clearStridesInstance || isShutDown.get()) mStridesSensor = null
        val vo = mVerticalOscillationSensor
        mVerticalOscillationSensor = null
        val gct = mGroundContactTimeSensor
        mGroundContactTimeSensor = null
        val bal = mGroundContactBalanceSensor
        mGroundContactBalanceSensor = null
        unregisterAndRemoveSensor(vo, SensorType.VERTICAL_OSCILLATION)
        unregisterAndRemoveSensor(gct, SensorType.GROUND_CONTACT_TIME)
        unregisterAndRemoveSensor(bal, SensorType.GROUND_CONTACT_BALANCE)
    }
    private fun resetCadenceEstimators() = cadenceController.resetAll()
    private fun isRunSportActive(): Boolean = sportTypeProvider() == BSportType.RUN
    fun addImuFrameListener(listener: ImuFrameListener) { imuFrameListeners.addIfAbsent(listener) }
    fun removeImuFrameListener(listener: ImuFrameListener) { imuFrameListeners.remove(listener) }
    override fun addRrBeatListener(listener: RrBeatListener) { rrBeatListeners.addIfAbsent(listener) }
    override fun removeRrBeatListener(listener: RrBeatListener) { rrBeatListeners.remove(listener) }
    private fun pushRawDeviceMetadata(target: PolarRawTelemetryRecorder? = PolarRawTelemetryRecorder.getActiveRecorder()) {
        target?.registerDeviceMetadata(PolarRawTelemetryRecorder.buildDeviceMetadata(mContext, polarId, macAddress, deviceNameStr, isVeritySense, activeAccSampleRateHz ?: 0, activeGyroSampleRateHz ?: 0))
    }
    private fun dispatchRrBeat(event: RrBeatEvent) {
        if (isSensorDispatchBlocked()) return
        perDeviceHrvController.onRrBeat(event)
        if (isSensorDispatchBlocked()) {
            perDeviceHrvController.onDisconnect()
            return
        }
        notifyImuListeners("onRrSample") { it.onRrSample(polarId, event) }
        for (listener in rrBeatListeners) {
            try { listener.onRrBeat(event) } catch (e: Exception) { Log.e(TAG, "Error in RrBeatListener callback", e) }
        }
    }

    @VisibleForTesting fun getSdkCallbackForTesting(): PolarBleApiCallback = sdkCallback
    @VisibleForTesting fun isAccStreamingForTesting(): Boolean = streamCoordinator.isActive(PolarPmdStreamCoordinator.StreamSlot.ACC)
    @VisibleForTesting fun isGyroStreamingForTesting(): Boolean = streamCoordinator.isActive(PolarPmdStreamCoordinator.StreamSlot.GYRO)
    @VisibleForTesting fun isPpiStreamingForTesting(): Boolean = streamCoordinator.isActive(PolarPmdStreamCoordinator.StreamSlot.PPI)
    @VisibleForTesting fun getSearchTimeoutJobForTesting(): Job? = searchCoordinator.currentTimeoutJob()
    @VisibleForTesting internal fun getSearchPreScanCoordinatorForTesting() = searchCoordinator
    @VisibleForTesting fun getReconnectJobForTesting(): Job? = reconnectJob
    @VisibleForTesting fun getCurrentReconnectDelayMsForTesting(): Long = currentReconnectDelayMs
    @VisibleForTesting internal fun getArmedReconnectDelayMsForTesting(): Long = armedReconnectDelayMs
    @VisibleForTesting internal fun isIdleTornDownAfterSessionForTesting(): Boolean = idleTornDownAfterSession.get()
    @VisibleForTesting internal fun getSportChangedReceiverForTesting(): BroadcastReceiver = sportChangedReceiver
    @VisibleForTesting fun getPolarBleSessionIdForTesting(): String? = activeSdkStreamId
    @VisibleForTesting fun getCoordinatorSessionKeyForTesting(): String? = coordinatorSessionKey
    @VisibleForTesting fun isHrJobActiveForTesting(): Boolean = streamCoordinator.isJobActive(PolarPmdStreamCoordinator.StreamSlot.HR)
    @VisibleForTesting fun isAccJobActiveForTesting(): Boolean = streamCoordinator.isJobActive(PolarPmdStreamCoordinator.StreamSlot.ACC)
    @VisibleForTesting fun isGyroJobActiveForTesting(): Boolean = streamCoordinator.isJobActive(PolarPmdStreamCoordinator.StreamSlot.GYRO)
    @VisibleForTesting internal fun getBatteryRefreshHelperForTesting() = batteryRefreshHelper
    @VisibleForTesting fun isPpiJobActiveForTesting(): Boolean = streamCoordinator.isJobActive(PolarPmdStreamCoordinator.StreamSlot.PPI)

    override fun onAccumulatorsReset() {
        super.onAccumulatorsReset()
        synchronized(sensorStateLock) { if (!stridesSensorRegistered.get()) mStridesSensor?.reset() }
        resetCadenceEstimators()
        ppiStreamProcessor.reset()
        perDeviceHrvController.onAccumulatorsReset()
    }

    override fun registerSensors() {
        val proceed = synchronized(sensorStateLock) {
            if (isShutDown.get()) false else {
                sensorsDetached = false
                true
            }
        }
        if (proceed) super.registerSensors()
    }

    override fun unregisterSensors() {
        cancelHrStalenessTimer()
        hrHealthMonitor.reset()
        synchronized(sensorStateLock) {
            sensorsDetached = true
            unregisterImuCadenceSensorsLocked()
            unregisterAndRemoveSensor(mRrIntervalSensor, SensorType.RR_INTERVAL)
            mRrIntervalSensor = null
            lastBeatTimestampMs = 0.0
            lastNormalRrMs = RrBeatNormalization.DEFAULT_REFERENCE_RR_MS
            packetCounter = 0
        }
        perDeviceHrvController.onDisconnect()
        resetCadenceEstimators()
        ppiStreamProcessor.reset()
        super.unregisterSensors()
    }
    override fun shutDown() = shutDown(null)
    override fun shutDown(onTeardownComplete: Runnable?) {
        if (!isShutDown.compareAndSet(false, true)) {
            onTeardownComplete?.run()
            return
        }
        PolarOfflineGattCoordinator.unregisterOfflineYieldListener(offlineYieldListener)
        PolarStreamingLifecycleCoordinator.unregisterDemandListener(demandListener)
        idleTornDownAfterSession.set(false)
        streamCoordinator.clearDeferredForYield()
        resumeSearchAfterOfflineSync.set(false)
        resumeSilentWatchdogAfterOfflineSync.set(false)
        sessionOpenPendingFeatures.set(false)
        onlineStreamingReady.set(false)
        hasConnectedInSession.set(false)
        searchCoordinator.cancelWatchdogAndStopScan()
        cancelReconnectJob()
        cancelSilentHrWatchdog(resetState = true)
        cancelHrStalenessTimer()
        verityPpiRecovery.cancel()
        batteryRefreshHelper.cancel()
        hrHealthMonitor.reset()
        isConnectedFlag.set(false)
        cancelActiveStreamJobs()
        LifecycleUtils.safeUnregisterReceiver(mContext, sportChangedReceiver, TAG)
        val streamId = sdkSessionId
        val coordKey = coordinatorSessionKey ?: streamId
        streamCoordinator.resetSessionWarningState(polarId, streamId, coordKey, macAddress)
        activeSdkStreamId = null
        coordinatorSessionKey = null
        val api = synchronized(gattActionLock) { polarApi.also { polarApi = null } }
        if (api != null) {
            if (!isOfflineGattYielded()) {
                streamConfig.stopTypesOnShutdown(isVeritySense)
                    .forEach { PolarPmdStreamCoordinator.stopPmdStreamsQuietly(api, streamId, it) }
            }
            PolarOfflineGattCoordinator.registerDeviceAliases(coordKey, streamId, polarId, macAddress)
            PolarOfflineGattCoordinator.unregisterActiveSession(coordKey, api, macAddress, sdkCallback)
        }
        releaseOnlineAccChannels(streamId, coordKey)
        PolarStopCleanupGattHoldCoordinator.disconnectOrDeferForTeardown(mContext, macAddress, streamId)
        api?.let(PolarOfflineGattCoordinator::releasePolarApi)
        activeBridges.remove(this)
        perDeviceHrvController.shutDown()
        unregisterSensors()
        rrBeatListeners.clear()
        imuFrameListeners.clear()
        scope.cancel()
        super.shutDown()
        onTeardownComplete?.run()
    }
}
