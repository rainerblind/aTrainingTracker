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

package com.atrainingtracker.banalservice.devices

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore
import com.atrainingtracker.banalservice.odometry.AttFusedTimestampNormalizer
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.util.LifecycleUtils

/**
 * Unified 3D ATT-Fused virtual device composing [AttFusedHorizontalController],
 * [AttFusedCadenceController], [AttFusedVerticalController], and [AttFusedDemResolver]
 * (`REQ-FIL-064.2`, `REQ-FIL-064.3`, `ATT-9859`).
 *
 * Enforces strictly ONE `Sensor.TYPE_PRESSURE` listener, pairing-free direct barometer & DEM access,
 * independent position/altitude master toggles, and 3-level lock ordering (`this -> horizontal -> vertical`).
 */
@Suppress("TooGenericExceptionCaught", "EmptyFunctionBlock")
open class AttFusedDevice @JvmOverloads constructor(
    context: Context,
    mySensorManager: MySensorManager,
    deviceType: DeviceType = DeviceType.ATT_FUSED,
    private val autoStartScheduler: Boolean = true,
    private val demResolverFactory: (((Double) -> Unit) -> AttFusedDemResolver)? = null
) : SpeedAndLocationDevice(context, mySensorManager, deviceType),
    LocationListener,
    SensorEventListener,
    MySensorManager.WheelMeasurementListener,
    MySensorManager.FootPodMeasurementListener {

    companion object {
        private const val TAG = "AttFusedDevice"
        const val TECHNICAL_DEVICE_NAME = "att_fused"
        const val ALTITUDE_CORRECTION_VALUE =
            "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE"
        const val ALTITUDE_CORRECTION_INTENT =
            "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.ALTITUDE_CORRECTION_INTENT"
        const val PREV_CALIBRATION_TIME_MS_EXTRA =
            "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.PREV_CALIBRATION_TIME_MS_EXTRA"
        const val CALIBRATION_TIME_MS_EXTRA =
            "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.CALIBRATION_TIME_MS_EXTRA"
        private const val NORTH_BEARING_OFFSET_DEG = 90.0
    }

    @Volatile private var mIsShuttingDown = false
    @Volatile private var mAllowColdStartPinRelease = false
    @Volatile private var mHasFreshMovingWheel = false
    @Volatile private var mIndoorFootPodSensorsRegistered = false
    @Volatile var isPositionFusionEnabled: Boolean = true; private set
    @Volatile var isAltitudeFusionEnabled: Boolean = true; private set

    var mWorldYawRateSensor: MySensor<Double>? = null; protected set
    var mActivityAndCarriageModeSensor: MySensor<Int>? = null; protected set
    var mCadenceSensor: MySensor<Double>? = null; protected set
    var mStridesSensor: MyIntegerAccumulatorSensor? = null; protected set
    var mVerticalOscillationSensor: MySensor<Double>? = null; protected set
    var mGroundContactTimeSensor: MySensor<Double>? = null; protected set
    var mGroundContactBalanceSensor: MySensor<Double>? = null; protected set
    var mStepLengthSensor: MySensor<Double>? = null; protected set
    var mVerticalRatioSensor: MySensor<Double>? = null; protected set

    private var mVerticalBundle: AttFusedDeviceHardwareHelper.VerticalSensorBundle? = null
    val mVerticalAltitudeSensor: MySensor<Number>? get() = mVerticalBundle?.altitude
    val mSlopeSensor: MySensor<Int>? get() = mVerticalBundle?.slope
    val mVerticalSpeedSensor: MySensor<Int>? get() = mVerticalBundle?.verticalSpeed
    val mAscentSensor: MyDoubleAccumulatorSensor? get() = mVerticalBundle?.ascent
    val mDescentSensor: MyDoubleAccumulatorSensor? get() = mVerticalBundle?.descent

    private var mHorizontalSensorsAdded = false
    private var mSportChangedReceiverRegistered = false
    @Volatile private var mDemResolver: AttFusedDemResolver? = null
    private val locationPublishLock = Any()
    @VisibleForTesting internal var fallbackLocationCopyFactory: (Location) -> Location = { Location(it) }
    @VisibleForTesting internal var drLocationFactory: (AttFusedHorizontalController.LocationFusionResult) -> Location =
        { result ->
            Location(LocationManager.GPS_PROVIDER).apply {
                time = timestampNormalizer.toWallClockEpochMs(result.timestampMs)
                elapsedRealtimeNanos = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(result.timestampMs)
            }
        }
    private val hardwareBinder: AttFusedDeviceHardwareHelper.AttFusedHardwareBinder

    protected val mUpdatesRegistered: Boolean get() = hardwareBinder.updatesRegistered
    protected val mImuSensorsRegistered: Boolean get() = hardwareBinder.imuSensorsRegistered
    protected val mPressureListenerRegistered: Boolean get() = hardwareBinder.pressureListenerRegistered
    protected val mWheelListenerRegistered: Boolean get() = hardwareBinder.wheelListenerRegistered

    internal val cadenceController = AttFusedCadenceController(
        mContext,
        AttFusedDeviceHardwareHelper.CadenceSensorHostAdapter(
            device = this,
            sensorManagerProvider = { mMySensorManager },
            shutdownCheck = { mIsShuttingDown || !isPositionFusionEnabled },
            callbacks = AttFusedDeviceHardwareHelper.CadenceSensorCallbacks(
                getCadence = { mCadenceSensor }, setCadence = { mCadenceSensor = it },
                getStrides = { mStridesSensor }, setStrides = { mStridesSensor = it },
                addAndRegister = ::addAndRegisterSensor, removeSensor = ::removeSensor,
                notifyChanged = ::notifySensorsChanged
            )
        )
    )
    internal val runningDynamicsController = AttFusedRunningDynamicsController(
        AttFusedRunningDynamicsController.SensorHostAdapter(
            device = this,
            sensorManagerProvider = { mMySensorManager },
            shutdownCheck = { mIsShuttingDown || !isPositionFusionEnabled },
            callbacks = AttFusedRunningDynamicsController.SensorCallbacks(
                getVo = { mVerticalOscillationSensor }, setVo = { mVerticalOscillationSensor = it },
                getGct = { mGroundContactTimeSensor }, setGct = { mGroundContactTimeSensor = it },
                getGctb = { mGroundContactBalanceSensor }, setGctb = { mGroundContactBalanceSensor = it },
                addAndRegister = ::addAndRegisterSensor, removeSensor = ::removeSensor,
                notifyChanged = ::notifySensorsChanged
            )
        )
    )
    internal val stepLengthController = AttFusedStepLengthController(
        AttFusedStepLengthController.SensorHostAdapter(
            device = this,
            sensorManagerProvider = { mMySensorManager },
            shutdownCheck = { mIsShuttingDown || !isPositionFusionEnabled },
            callbacks = AttFusedStepLengthController.SensorCallbacks(
                getStepLength = { mStepLengthSensor }, setStepLength = { mStepLengthSensor = it },
                getVerticalRatio = { mVerticalRatioSensor }, setVerticalRatio = { mVerticalRatioSensor = it },
                addAndRegister = ::addAndRegisterSensor, removeSensor = ::removeSensor,
                notifyChanged = ::notifySensorsChanged
            )
        )
    )
    internal val horizontalController = AttFusedHorizontalController(
        mContext, ::elapsedRealtimeNanos, ::currentTimeMillis, createHorizontalHost()
    )
    internal val verticalController = AttFusedVerticalController(mContext, true, createVerticalHost())

    val horizontalEkf: UnicycleOdometryEkf get() = horizontalController.ekf
    val verticalEkf: KinematicAltitudeSlopeEkf get() = verticalController.ekf
    internal val carriageClassifier get() = horizontalController.carriageClassifier
    internal val sportDiscriminator get() = horizontalController.sportDiscriminator
    internal val timestampNormalizer: AttFusedTimestampNormalizer get() = horizontalController.timestampNormalizer

    private val mSportChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (mIsShuttingDown || !isPositionFusionEnabled) return
            val tsMs = timestampNormalizer.currentMonotonicMs()
            when (intent?.action) {
                BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT -> handleSportTypeChanged(tsMs)
                TrainingApplication.TRACKING_STATE_CHANGED ->
                    horizontalController.onTrackingModeChanged(TrainingApplication.getTrackingMode(), tsMs)
            }
        }
    }
    private val mPrefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("pref_att_fused_")) refreshPreferences()
    }

    init {
        val db = DevicesDatabaseManager.getInstance(mContext)
        mDeviceId = if (deviceType == DeviceType.ATT_FUSED) db.attFusedDeviceId
        else db.getSmartphoneDeviceId(deviceType)
        val locationManager = mContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val sensorManager = mContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        hardwareBinder = AttFusedDeviceHardwareHelper.AttFusedHardwareBinder(
            mContext, locationManager, sensorManager, mMySensorManager, TAG, ::setLastActive
        )
        AttFusedDeviceHardwareHelper.registerPrefListener(mContext, mPrefChangeListener, TAG)
        refreshPreferences()
        mSportChangedReceiverRegistered =
            AttFusedDeviceHardwareHelper.registerSportChangedReceiver(mContext, mSportChangedReceiver)
        if (isPositionFusionEnabled) horizontalController.refreshSportSpeedPriorsAsync()
    }

    protected open fun currentTimeMillis(): Long = System.currentTimeMillis()
    protected open fun elapsedRealtimeNanos(): Long = AttFusedDeviceHardwareHelper.safeElapsedRealtimeNanos()
    protected open fun hasActivityRecognitionPermission(): Boolean =
        AttFusedDeviceHardwareHelper.hasActivityRecognitionPermission(mContext)

    override fun addSensors() {}
    override fun getMainSensor(): MySensor<*>? =
        getSensor(SensorType.SPEED_mps) ?: mVerticalAltitudeSensor ?: getSensor(SensorType.ALTITUDE)
    override fun managesOwnAltitudeSensor(): Boolean = true
    override fun getName(): String = TECHNICAL_DEVICE_NAME
    override fun shouldReleaseColdStartStationaryPin(location: Location?): Boolean = mAllowColdStartPinRelease
    override fun hasFreshMovingExternalWheel(): Boolean = mHasFreshMovingWheel
    override fun shouldIgnoreExternalSpeedStationary(deviceType: DeviceType?, nowMs: Long): Boolean =
        deviceType == DeviceType.RUN_SPEED && isPositionFusionEnabled &&
            horizontalController.footPodCoordinator.isZeroVetoedAt(nowMs)
    override fun hasIndoorExternalSpeedSource(): Boolean =
        isPositionFusionEnabled && !mIsShuttingDown && horizontalController.footPodCoordinator.hasFreshIndoorSpeed()
    override fun trustsFusedLocationSpeed(): Boolean = true
    override fun recordsRawLocationDirectly(): Boolean = true
    override fun resolveFusedDistanceIncrementMeters(location: Location?, dtMs: Long, rawChordMeters: Double): Double =
        if (isPositionFusionEnabled && location != null) {
            horizontalController.consumePendingKinematicDistance(location)
        } else {
            Double.NaN
        }
    override fun onDistanceSuppressedByStationaryPin() {
        horizontalController.clearPendingKinematicDistance()
        stepLengthController.onStationaryOrSuppressed()
        runningDynamicsController.onTravelHeadingInvalidated()
    }

    @Synchronized
    override fun setIndoorMode(isIndoorMode: Boolean) {
        super.setIndoorMode(isIndoorMode)
        if (isIndoorMode) {
            stepLengthController.onStationaryOrSuppressed()
            runningDynamicsController.onTravelHeadingInvalidated()
        }
    }

    @Synchronized
    fun refreshPreferences() {
        if (mIsShuttingDown) return
        val posEnabled = AttFusedPreferences.isPositionFusionEnabled(mContext)
        val altEnabled = AttFusedPreferences.isAltitudeFusionEnabled(mContext)
        isPositionFusionEnabled = posEnabled
        isAltitudeFusionEnabled = altEnabled
        syncHorizontalAxis(posEnabled)
        val altState = verticalController.refreshCachedPreferences()
        syncVerticalAxis(altEnabled)
        if (altEnabled && altState.isDemActive) {
            getOrCreateDemResolver()?.triggerBackgroundSeedingAsync()
        }
        val needGnss = (posEnabled && AttFusedPreferences.isEffectiveGnssActive(mContext)) ||
            (altEnabled && (altState.isDemActive || altState.isGpsActive))
        hardwareBinder.syncLocationListener(this, needGnss, SAMPLING_TIME.toLong(), MIN_DISTANCE.toFloat())
        hardwareBinder.syncPressureListener(this, posEnabled, altEnabled && altState.isBarometerActive)
    }

    @Synchronized override fun checkOrReRegisterLocationUpdates() { if (!mIsShuttingDown) refreshPreferences() }
    @Synchronized override fun registerAccelerometer() { if (isPositionFusionEnabled) registerImuSensors() }
    @Synchronized override fun unregisterAccelerometer() {}

    @Synchronized
    override fun unregisterSensors() {
        unregisterIndoorFootPodSensorsIfNeeded()
        stepLengthController.onStationaryOrSuppressed()
        runningDynamicsController.onTravelHeadingInvalidated()
        if (mIsShuttingDown) {
            super.unregisterSensors()
            return
        }
        // Preserve VO & GCT across brief LocationUnavailable() dropouts (TST-FIL-067.3); GCTB excluded.
        val preserved = mVerticalBundle?.asList().orEmpty() +
            listOfNotNull(mCadenceSensor, mStridesSensor, mVerticalOscillationSensor, mGroundContactTimeSensor)
        preserved.forEach { removeSensor(it.sensorType) }
        super.unregisterSensors()
        preserved.forEach { addSensor(it) }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor == null || mIsShuttingDown) return
        val eventEpochNs = timestampNormalizer.resolveSensorEventTimestampNs(event.sensor.type, event.timestamp)
        val nowMs = eventEpochNs / AttFusedTimestampNormalizer.NS_PER_MS
        if (event.sensor.type == Sensor.TYPE_PRESSURE) {
            handlePressureEvent(event.values, nowMs)
        } else if (isPositionFusionEnabled) {
            AttFusedDeviceHardwareHelper.dispatchHorizontalImuEvent(
                event, nowMs, horizontalController, cadenceController, runningDynamicsController, eventEpochNs
            ) { super.onSensorChanged(it) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(location: Location) {
        if (mIsShuttingDown) return
        if (isPositionFusionEnabled) handleLocationWithHorizontal(location)
        else if (isAltitudeFusionEnabled) handleLocationVerticalOnly(location)
    }

    /** Ingests auxiliary `GNSS_FUSED` fix and publishes blackout Tier-1 fixes (`REQ-FIL-078.2`, `REQ-FIL-083.3`). */
    fun onFallbackFusedLocation(location: Location) {
        if (mIsShuttingDown || !isPositionFusionEnabled) return
        val result = horizontalController.ingestFallbackFusedLocation(location) ?: return
        if (result.accepted) {
            publishAcceptedLocationResult(fallbackLocationCopyFactory(location), result)
            if (isAltitudeFusionEnabled && verticalController.isEffectiveDem) {
                getOrCreateDemResolver()?.resolveLocation(result.fusedLat, result.fusedLon)
            }
        }
    }

    override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) =
        onWheelMeasurement(0L, speedMps, variance, timestampMs)
    override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.onWheelMeasurement(speedMps, variance, timestampMs, sensorId)
        }
    }
    override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) =
        onWheelDistance(0L, accumulatedDistanceMeters, timestampMs)
    override fun onWheelDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.onWheelDistance(accumulatedDistanceMeters, timestampMs, sensorId)
        }
    }
    override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) =
        onWheelRevolutions(0L, deltaRevolutions, totalRevolutions, timestampMs)
    override fun onWheelRevolutions(
        sensorId: Long, deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long
    ) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.onWheelRevolutions(deltaRevolutions, totalRevolutions, timestampMs, sensorId)
        }
    }
    override fun onWheelSensorRemoved(sensorId: Long) {
        if (!mIsShuttingDown) horizontalController.onWheelSensorRemoved(sensorId)
    }

    override fun onFootPodMeasurement(sensorId: Long, speedMps: Double, timestampMs: Long) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.footPodCoordinator.onMeasurement(sensorId, speedMps, timestampMs)
        }
    }
    override fun onFootPodDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.footPodCoordinator.onDistance(sensorId, accumulatedDistanceMeters, timestampMs)
        }
    }
    override fun onFootPodCadence(sensorId: Long, cadenceSpm: Double, timestampMs: Long) {
        if (isPositionFusionEnabled && !mIsShuttingDown) {
            horizontalController.footPodCoordinator.onCadence(sensorId, cadenceSpm, timestampMs)
        }
    }
    override fun onFootPodSensorRemoved(sensorId: Long) {
        if (!mIsShuttingDown) horizontalController.footPodCoordinator.onSensorRemoved(sensorId)
    }

    @VisibleForTesting
    fun calculateVerticalMetrics(nowMs: Long = timestampNormalizer.currentMonotonicMs()) {
        if (mIsShuttingDown || !isAltitudeFusionEnabled) return
        val state = verticalController.calculateMetrics(nowMs) ?: return
        synchronized(this) {
            if (!mIsShuttingDown) {
                hardwareBinder.syncPressureListener(
                    this, isPositionFusionEnabled, isAltitudeFusionEnabled && state.isBarometerActive
                )
            }
        }
    }

    fun reanchorOnResume(lastAltitudeM: Double) {
        if (isAltitudeFusionEnabled && !mIsShuttingDown) verticalController.reanchorOnResume(lastAltitudeM)
    }

    /** Calibrates vertical altitude (`REQ-FIL-072.3`) using UTC wall-clock ms, broadcasting outside vertical lock. */
    fun calibrateAltimeter(referenceAltitudeM: Double): Boolean {
        if (!isAltitudeFusionEnabled || mIsShuttingDown) return false
        val outcome = verticalController.calibrate(referenceAltitudeM, currentTimeMillis())
        outcome.dispatch?.let { d ->
            runCatching {
                mContext.sendBroadcast(
                    Intent(ALTITUDE_CORRECTION_INTENT).setPackage(mContext.packageName)
                        .putExtra(ALTITUDE_CORRECTION_VALUE, d.deltaOffset)
                        .putExtra(PREV_CALIBRATION_TIME_MS_EXTRA, d.prevCalibrationWallMs)
                        .putExtra(CALIBRATION_TIME_MS_EXTRA, d.currentCalibrationWallMs)
                )
            }
        }
        return outcome.applied
    }

    /** Returns `true` when vertical altitude is calibrated or anchored (`REQ-FIL-072.3`). */
    fun isAltimeterCalibrated(): Boolean =
        isAltitudeFusionEnabled && !mIsShuttingDown && verticalController.isCalibrated()

    /** Lock-free read of cached local DEM elevation near ([latitude], [longitude]) (`REQ-FIL-104.2`). */
    fun getCurrentDemAltitude(latitude: Double, longitude: Double): Double? =
        if (!isAltitudeFusionEnabled || mIsShuttingDown || !verticalController.isEffectiveDem) null
        else mDemResolver?.getLatestElevationNear(latitude, longitude)

    @VisibleForTesting internal fun resetAccumulatorsForTest() = onAccumulatorsReset()
    @VisibleForTesting internal fun onTrackingModeChangedForTesting(mode: TrackingMode, timestampMs: Long) {
        if (!mIsShuttingDown && isPositionFusionEnabled) horizontalController.onTrackingModeChanged(mode, timestampMs)
    }

    @VisibleForTesting
    internal fun handleSportTypeChanged(timestampMs: Long) {
        val mode = horizontalController.currentCarriageMode
        cadenceController.handleSportTypeChanged(mode, timestampMs)
        runningDynamicsController.onCarriageModeChanged(mode)
        stepLengthController.onSportChanged(cadenceController.resolveActiveBSportType())
        horizontalController.updateObservedSportHint(cadenceController.lastObservedSportHint)
    }

    @Synchronized
    override fun onAccumulatorsReset() {
        super.onAccumulatorsReset()
        mAllowColdStartPinRelease = false
        mHasFreshMovingWheel = false
        horizontalController.reset()
        RadarPoseTrailStore.clear()
        cadenceController.reset(clearSensors = true)
        runningDynamicsController.reset(clearSensors = true)
        stepLengthController.reset(clearSensors = true)
        verticalController.onAccumulatorsReset()
        mDemResolver?.reset()
        if (isPositionFusionEnabled) horizontalController.refreshSportSpeedPriorsAsync()
    }

    @Synchronized
    override fun shutDown() {
        mIsShuttingDown = true
        hardwareBinder.syncVerticalScheduler(false, autoStartScheduler) { calculateVerticalMetrics() }
        mDemResolver?.shutDown()
        mDemResolver = null
        AttFusedDeviceHardwareHelper.unregisterPrefListener(mContext, mPrefChangeListener, TAG)
        if (mSportChangedReceiverRegistered) {
            LifecycleUtils.safeUnregisterReceiver(mContext, mSportChangedReceiver, TAG)
            mSportChangedReceiverRegistered = false
        }
        hardwareBinder.syncWheelListener(this, false)
        hardwareBinder.syncFootPodListener(this, false)
        unregisterIndoorFootPodSensorsIfNeeded()
        hardwareBinder.unregisterLocationUpdates(this)
        hardwareBinder.unregisterImuAndPressure(this, horizontalController.carriageClassifier) {
            mAccelRegistered = false
        }
        cadenceController.unregisterAllSensors()
        runningDynamicsController.unregisterAllSensors()
        stepLengthController.unregisterAllSensors()
        unregisterVerticalSensors()
        mAllowColdStartPinRelease = false
        mHasFreshMovingWheel = false
        horizontalController.reset()
        RadarPoseTrailStore.clear()
        cadenceController.reset(clearSensors = true)
        runningDynamicsController.reset(clearSensors = true)
        stepLengthController.reset(clearSensors = true)
        verticalController.reset()
        super.shutDown()
    }

    @Synchronized
    override fun triggerDecayTick() {
        if (mIsIndoorMode && hasIndoorExternalSpeedSource()) return
        super.triggerDecayTick()
        if (isPositionFusionEnabled) {
            stepLengthController.onStationaryOrSuppressed()
            runningDynamicsController.onTravelHeadingInvalidated()
            if (mSpeed <= SPEED_ZERO_THRESHOLD) horizontalController.onDecayZeroSpeed()
        }
    }

    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {
        if (LocationManager.GPS_PROVIDER == provider && !mUpdatesRegistered) refreshPreferences()
    }
    override fun onProviderDisabled(provider: String) {}

    private fun syncHorizontalAxis(posEnabled: Boolean) {
        if (posEnabled) {
            ensureHorizontalSensorsAdded()
            registerImuSensors()
            hardwareBinder.syncWheelListener(this, true)
            hardwareBinder.syncFootPodListener(this, true)
        } else {
            RadarPoseTrailStore.clear()
            removeAndUnregisterHorizontalSensors()
            hardwareBinder.syncWheelListener(this, false)
            hardwareBinder.syncFootPodListener(this, false)
            hardwareBinder.unregisterImuAndPressure(this, horizontalController.carriageClassifier) {
                mAccelRegistered = false
            }
        }
    }

    private fun syncVerticalAxis(altEnabled: Boolean) {
        if (altEnabled) {
            registerVerticalSensors()
            hardwareBinder.syncVerticalScheduler(true, autoStartScheduler) { calculateVerticalMetrics() }
        } else {
            hardwareBinder.syncVerticalScheduler(false, autoStartScheduler) { calculateVerticalMetrics() }
            unregisterVerticalSensors()
        }
    }

    private fun registerImuSensors() = hardwareBinder.registerImuSensors(
        this, hasActivityRecognitionPermission(), horizontalController.carriageClassifier
    ) { accel -> mAccelerometerSensor = accel; mAccelRegistered = true }

    private fun handlePressureEvent(values: FloatArray?, nowMs: Long) {
        if (values == null || values.isEmpty()) return
        val hpa = values[0]
        if (isPositionFusionEnabled) horizontalController.ingestPressureHpa(hpa.toDouble(), nowMs)
        if (isAltitudeFusionEnabled && verticalController.isEffectiveBarometer) {
            verticalController.handlePressureMeasurement(hpa, nowMs)
        }
    }

    private fun handleLocationWithHorizontal(location: Location) {
        val result = horizontalController.processLocation(location)
        if (result == null) {
            if (isAltitudeFusionEnabled) handleLocationVerticalOnly(location)
            return
        }
        if (result.accepted) {
            publishAcceptedLocationResult(location, result)
        } else {
            stepLengthController.onStationaryOrSuppressed()
            runningDynamicsController.onTravelHeadingInvalidated()
        }
        if (isAltitudeFusionEnabled) {
            result.rawAltitudeM?.let { verticalController.bufferDirectGpsReference(it, result.timestampMs) }
            if (result.accepted && verticalController.isEffectiveDem) {
                getOrCreateDemResolver()?.resolveLocation(result.fusedLat, result.fusedLon)
            }
        }
    }

    private fun publishAcceptedLocationResult(
        location: Location, result: AttFusedHorizontalController.LocationFusionResult
    ) = synchronized(locationPublishLock) {
        if (!mIsShuttingDown && isPositionFusionEnabled) publishAcceptedLocationResultLocked(location, result)
    }

    private fun publishAcceptedLocationResultLocked(
        location: Location, result: AttFusedHorizontalController.LocationFusionResult
    ) {
        AttFusedDeviceHardwareHelper.applyFusedLocation(location, result)
        if (result.shouldPinStationary) {
            mStationaryAnchor = location; mIsStationaryPinned = true; mStationaryHysteresisCount = 0
            mFilteredLatitude = result.fusedLat; mFilteredLongitude = result.fusedLon
        }
        mAllowColdStartPinRelease = result.allowColdStartPinRelease
        mHasFreshMovingWheel = result.isFreshWheelMovingFast
        onNewLocation(location)
        val isStationary = mIsStationaryPinned || mIsIndoorMode || result.shouldPinStationary ||
            result.carriageMode == PhoneCarriageMode.STATIONARY
        stepLengthController.onLocationSpeedSample(mSpeed, isStationary, cadenceController.resolveActiveBSportType())
        val authoritativeSpeed = minOf(mSpeed, result.fusedSpeed)
        val headingRad = Math.toRadians(NORTH_BEARING_OFFSET_DEG - result.fusedBearing)
        runningDynamicsController.onTravelHeadingSample(
            headingRad, authoritativeSpeed, isStationary, result.timestampMs
        )
    }

    private fun handleLocationVerticalOnly(location: Location) {
        val elapsedNs = try { location.elapsedRealtimeNanos } catch (_: Throwable) { 0L }
        val monoMs = timestampNormalizer.resolveLocationTimestampMs(elapsedNs, location.time)
        AttFusedDeviceHardwareHelper.extractRawAltitudeMeters(location, mContext)?.let {
            verticalController.bufferDirectGpsReference(it, monoMs)
        }
        if (verticalController.isEffectiveDem) {
            getOrCreateDemResolver()?.resolveLocation(location.latitude, location.longitude)
        }
    }

    private fun onDirectDemResolved(elevationM: Double) {
        if (!mIsShuttingDown && isAltitudeFusionEnabled) {
            verticalController.bufferDirectDemReference(elevationM, timestampNormalizer.currentMonotonicMs())
        }
    }

    @VisibleForTesting
    internal fun getOrCreateDemResolver(): AttFusedDemResolver? = synchronized(this) {
        if (mIsShuttingDown) {
            null
        } else {
            mDemResolver ?: (demResolverFactory?.invoke(::onDirectDemResolved)
                ?: AttFusedDemResolver(mContext, ::onDirectDemResolved)).also { mDemResolver = it }
        }
    }

    private fun resolveVerticalSpeedMps(): Double = if (isPositionFusionEnabled) {
        horizontalController.currentFusedSpeedMps
    } else {
        (mMySensorManager?.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble() ?: 0.0
    }

    private fun ensureHorizontalSensorsAdded() {
        if (mHorizontalSensorsAdded) return
        super.addSensors()
        val yawRate = MySensor<Double>(this, SensorType.WORLD_YAW_RATE_radps)
        val carriage = MySensor<Int>(this, SensorType.ACTIVITY_AND_CARRIAGE_MODE).apply {
            newValue(PhoneCarriageMode.UNKNOWN.code)
        }
        mWorldYawRateSensor = yawRate; mActivityAndCarriageModeSensor = carriage
        addSensor(yawRate); addSensor(carriage); mHorizontalSensorsAdded = true
    }

    @Synchronized
    private fun publishIndoorFootPodTelemetry(speedMps: Double, deltaDistanceMeters: Double, isStopped: Boolean) {
        if (mIsShuttingDown || !isPositionFusionEnabled) return
        ensureHorizontalSensorsAdded()
        if (!LocationAvailable && !mIndoorFootPodSensorsRegistered) {
            listOfNotNull(mSpeedSensor, mPaceSensor, mDistanceSensor, mLapDistanceSensor).takeIf { it.isNotEmpty() }
                ?.let { addAndRegisterSensors(it); mIndoorFootPodSensorsRegistered = true }
        }
        if (speedMps.isFinite()) {
            cancelWatchdog(); mIsDecaying = false
            val pub = if (isStopped || speedMps <= SPEED_ZERO_THRESHOLD) 0.0 else speedMps
            mSpeed = pub; mSpeedSensor?.newValue(pub)
            mPaceSensor?.newValue(if (pub > SPEED_ZERO_THRESHOLD) 1.0 / pub else null)
            if (pub > SPEED_ZERO_THRESHOLD) resetWatchdog()
        }
        if (deltaDistanceMeters.isFinite() && deltaDistanceMeters > 0.0) {
            mDistanceSensor?.increment(deltaDistanceMeters); mLapDistanceSensor?.increment(deltaDistanceMeters)
        }
    }

    private fun unregisterIndoorFootPodSensorsIfNeeded() {
        if (!mIndoorFootPodSensorsRegistered) return
        mIndoorFootPodSensorsRegistered = false
        if (!LocationAvailable) {
            val indoor = listOfNotNull(mSpeedSensor, mPaceSensor, mDistanceSensor, mLapDistanceSensor)
            indoor.forEach { it.deactivateSensor(); mMySensorManager?.unregisterSensor(it) }
            if (indoor.isNotEmpty()) notifySensorsChanged()
        }
    }

    private fun removeAndUnregisterHorizontalSensors() {
        if (!mHorizontalSensorsAdded) return
        unregisterIndoorFootPodSensorsIfNeeded()
        unregisterSensors()
        cadenceController.unregisterAllSensors()
        runningDynamicsController.reset(clearSensors = true)
        stepLengthController.reset(clearSensors = true)
        AttFusedDeviceHardwareHelper.deactivateAndUnregister(
            AttFusedDeviceHardwareHelper.HORIZONTAL_SENSOR_TYPES.mapNotNull { getSensor(it) }, mMySensorManager
        ) { removeSensor(it) }
        mWorldYawRateSensor = null; mActivityAndCarriageModeSensor = null
        mSpeedSensor = null; mPaceSensor = null; mLapDistanceSensor = null
        LocationAvailable = false; mHorizontalSensorsAdded = false; notifySensorsChanged()
    }

    private fun registerVerticalSensors() {
        if (mVerticalBundle != null) return
        val bundle = AttFusedDeviceHardwareHelper.createVerticalSensorBundle(this)
        mVerticalBundle = bundle
        addAndRegisterSensors(bundle.asList())
    }

    private fun unregisterVerticalSensors() {
        val bundle = mVerticalBundle ?: return
        AttFusedDeviceHardwareHelper.deactivateAndUnregister(bundle.asList(), mMySensorManager) { removeSensor(it) }
        mVerticalBundle = null
        notifySensorsChanged()
    }

    private fun createHorizontalHost(): AttFusedHorizontalController.HorizontalHost =
        object : AttFusedHorizontalController.HorizontalHost {
        override val isShuttingDown: Boolean get() = mIsShuttingDown
        override fun onEmitYawRate(yawRateRadPerSec: Double) {
            if (isPositionFusionEnabled) mWorldYawRateSensor?.newValue(yawRateRadPerSec)
        }
        override fun onEmitCarriageMode(modeCode: Int) {
            if (isPositionFusionEnabled) mActivityAndCarriageModeSensor?.newValue(modeCode)
        }
        override fun onMarkActive() = setLastActive()
        override fun onPublishStationaryZeroSpeed() {
            if (isPositionFusionEnabled) {
                stepLengthController.onStationaryOrSuppressed()
                runningDynamicsController.onTravelHeadingInvalidated()
                publishStationaryZeroSpeed()
            }
        }
        override fun onSportHintChanged(timestampMs: Long) = handleSportTypeChanged(timestampMs)
        override fun onCarriageModeChanged(mode: PhoneCarriageMode, sportHint: SportContextHint, timestampMs: Long) {
            if (isPositionFusionEnabled) {
                cadenceController.onCarriageModeChanged(mode, sportHint, timestampMs)
                runningDynamicsController.onCarriageModeChanged(mode)
            }
        }
        override fun resolveCarriageSportContextHint() = cadenceController.resolveCarriageSportContextHint()
        override fun resolveSportContextHint() = cadenceController.resolveSportContextHint()
        override fun currentYawRateValue(): Double = mWorldYawRateSensor?.value ?: 0.0
        override fun isExternalSpeedSensorStationary(timestampMs: Long) =
            this@AttFusedDevice.isExternalSpeedSensorStationary(timestampMs)
        override fun isAccelerometerAtRest(timestampMs: Long) = this@AttFusedDevice.isAccelerometerAtRest(timestampMs)
        override fun isStationaryPinned(): Boolean = mIsStationaryPinned
        override fun isIndoorMode(): Boolean = mIsIndoorMode
        override fun isDistanceAccumulationPaused(): Boolean =
            !TrainingApplication.isTracking() || TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()
        override fun isTrackingPausedOrAutoPaused(): Boolean =
            TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused()
        override fun onEmitKinematicDistance(deltaMeters: Double) {
            val active = isPositionFusionEnabled && !mIsShuttingDown && LocationAvailable
            val moving = !mIsIndoorMode && !mIsStationaryPinned && !isDistanceAccumulationPaused()
            if (!active || !moving) return
            if (deltaMeters.isFinite() && deltaMeters > 0.0) {
                mDistanceSensor?.increment(deltaMeters)
                mLapDistanceSensor?.increment(deltaMeters)
            }
        }
        override fun currentImuCadenceStridesPerMin(): Double =
            cadenceController.cadenceEstimator.latestCadence ?: Double.NaN
        override fun currentVerticalSlopeFraction(): Double =
            if (isAltitudeFusionEnabled && verticalController.ekf.isInitialized) {
                verticalController.ekf.slope
            } else Double.NaN
        override fun onPublishIndoorFootPodTelemetry(
            speedMps: Double, deltaDistanceMeters: Double, isStopped: Boolean
        ) = publishIndoorFootPodTelemetry(speedMps, deltaDistanceMeters, isStopped)
        override fun onIndoorFootPodDisconnected() {
            synchronized(this@AttFusedDevice) { if (!LocationAvailable) unregisterIndoorFootPodSensorsIfNeeded() }
        }
        override fun onPublishOutageDeadReckonedLocation(result: AttFusedHorizontalController.LocationFusionResult) {
            synchronized(locationPublishLock) {
                val active = isPositionFusionEnabled && !mIsShuttingDown
                val moving = !mIsIndoorMode && !mIsStationaryPinned
                if (!active || !moving) return
                publishAcceptedLocationResultLocked(drLocationFactory(result), result)
            }
        }
    }

    private fun createVerticalHost(): AttFusedVerticalController.VerticalHost =
        object : AttFusedVerticalController.VerticalHost {
        override fun resolveCarriageMode(): PhoneCarriageMode = horizontalController.currentCarriageMode
        override fun resolveSpeedMps(): Double = resolveVerticalSpeedMps()
        override fun readLegacyDemSensor(): Pair<Double, Long>? = null
        override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
        override fun onEmitAltitude(altM: Double?) { mVerticalAltitudeSensor?.newValue(altM) }
        override fun onEmitAscentIncrement(deltaM: Double) { mAscentSensor?.increment(deltaM) }
        override fun onEmitDescentIncrement(deltaM: Double) { mDescentSensor?.increment(deltaM) }
        override fun onEmitSlope(slopePercent: Int) { mSlopeSensor?.newValue(slopePercent) }
        override fun onEmitVerticalSpeed(vamMph: Int) { mVerticalSpeedSensor?.newValue(vamMph) }
        override fun currentAltitudeValue(): Double? = mVerticalAltitudeSensor?.value?.toDouble()
    }
}
