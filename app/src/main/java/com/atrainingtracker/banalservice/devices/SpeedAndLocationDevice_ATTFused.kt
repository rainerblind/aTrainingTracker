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
import com.atrainingtracker.banalservice.odometry.AttFusedColdStartHelper
import com.atrainingtracker.banalservice.odometry.AttFusedTimestampNormalizer
import com.atrainingtracker.banalservice.odometry.KinematicSportTypeDiscriminator
import com.atrainingtracker.banalservice.odometry.MultisportTransitionDetector
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.QuaternionGyroProjector
import com.atrainingtracker.banalservice.odometry.SmartphoneImuCadenceEstimator
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import com.atrainingtracker.banalservice.odometry.WheelCircumferenceCalibrator
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.util.LifecycleUtils

/**
 * Legacy Android Device Driver shim for ATT Odometry Fusion Virtual Sensor
 * (`REQ-SEN-028`, `ATT-7751`, `REQ-FIL-064.1`, `ATT-9859`).
 *
 * Delegates all horizontal fusion, carriage classification, sport inference, wheel calibration,
 * and IMU cadence/strides logic to [AttFusedHorizontalController] and [AttFusedCadenceController]
 * while preserving 100% public/internal API compatibility ahead of `ATT-9860` cutover.
 */
@Suppress("ClassNaming", "TooGenericExceptionCaught", "EmptyFunctionBlock")
open class SpeedAndLocationDevice_ATTFused(
    context: Context,
    mySensorManager: MySensorManager
) : SpeedAndLocationDevice(context, mySensorManager, DeviceType.SPEED_AND_LOCATION_ATT_FUSED),
    LocationListener,
    SensorEventListener,
    MySensorManager.WheelMeasurementListener {

    companion object {
        private const val TAG = "SpeedAndLocationDev_ATT"
        private const val MIN_GYRO_VALUES = 3
        private const val NORTH_BEARING_OFFSET_DEG = 90.0
    }

    @Volatile private var mIsShuttingDown = false
    @Volatile private var mAllowColdStartPinRelease = false
    @Volatile private var mHasFreshMovingWheel = false

    var mWorldYawRateSensor: MySensor<Double>? = null; protected set
    var mActivityAndCarriageModeSensor: MySensor<Int>? = null; protected set
    var mCadenceSensor: MySensor<Double>? = null; protected set
    var mStridesSensor: MyIntegerAccumulatorSensor? = null; protected set
    var mVerticalOscillationSensor: MySensor<Double>? = null; protected set
    var mGroundContactTimeSensor: MySensor<Double>? = null; protected set
    var mGroundContactBalanceSensor: MySensor<Double>? = null; protected set
    var mStepLengthSensor: MySensor<Double>? = null; protected set
    var mVerticalRatioSensor: MySensor<Double>? = null; protected set

    protected var mLocationManager: LocationManager? = null
    protected var mHardwareSensorManager: SensorManager? = null
    protected var mUpdatesRegistered = false
    protected var mSensorsRegistered = false
    protected var mWheelListenerRegistered = false
    private var mSportChangedReceiverRegistered = false

    internal val cadenceController = AttFusedCadenceController(
        mContext,
        AttFusedDeviceHardwareHelper.CadenceSensorHostAdapter(
            device = this,
            sensorManagerProvider = { mMySensorManager },
            shutdownCheck = { mIsShuttingDown },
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
            shutdownCheck = { mIsShuttingDown },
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
            shutdownCheck = { mIsShuttingDown },
            callbacks = AttFusedStepLengthController.SensorCallbacks(
                getStepLength = { mStepLengthSensor }, setStepLength = { mStepLengthSensor = it },
                getVerticalRatio = { mVerticalRatioSensor }, setVerticalRatio = { mVerticalRatioSensor = it },
                addAndRegister = ::addAndRegisterSensor, removeSensor = ::removeSensor,
                notifyChanged = ::notifySensorsChanged
            )
        )
    )
    internal val horizontalController = AttFusedHorizontalController(
        context = mContext,
        elapsedRealtimeNanosProvider = ::elapsedRealtimeNanos,
        currentTimeMillisProvider = ::currentTimeMillis,
        host = createHorizontalHost()
    )

    val ekf: UnicycleOdometryEkf get() = horizontalController.ekf
    val gyroProjector: QuaternionGyroProjector get() = horizontalController.gyroProjector
    val wheelCalibrator: WheelCircumferenceCalibrator get() = horizontalController.wheelCalibrator
    val carriageClassifier: PhoneCarriageClassifier get() = horizontalController.carriageClassifier
    val sportDiscriminator: KinematicSportTypeDiscriminator get() = horizontalController.sportDiscriminator
    val multisportDetector: MultisportTransitionDetector get() = horizontalController.multisportDetector
    internal val coldStartHelper: AttFusedColdStartHelper get() = horizontalController.coldStartHelper
    internal val timestampNormalizer: AttFusedTimestampNormalizer get() = horizontalController.timestampNormalizer
    val cadenceEstimator: SmartphoneImuCadenceEstimator get() = cadenceController.cadenceEstimator

    var refLat: Double?
        get() = horizontalController.refLat
        set(value) { horizontalController.refLat = value }
    var refLon: Double?
        get() = horizontalController.refLon
        set(value) { horizontalController.refLon = value }
    val hasValidGnssAnchor: Boolean get() = horizontalController.hasValidGnssAnchor
    val currentTotalRevolutions: Double? get() = horizontalController.currentTotalRevolutions

    private val mSportChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (mIsShuttingDown) return
            val tsMs = timestampNormalizer.currentMonotonicMs()
            when (intent?.action) {
                BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT -> handleSportTypeChanged(tsMs)
                TrainingApplication.TRACKING_STATE_CHANGED ->
                    horizontalController.onTrackingModeChanged(TrainingApplication.getTrackingMode(), tsMs)
            }
        }
    }

    init {
        mDeviceId = DevicesDatabaseManager.getInstance(mContext).speedAndLocationAttFusedDeviceId
        mLocationManager = mContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        mHardwareSensorManager = mContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        registerUpdates()
        mSportChangedReceiverRegistered =
            AttFusedDeviceHardwareHelper.registerSportChangedReceiver(mContext, mSportChangedReceiver)
        horizontalController.refreshSportSpeedPriorsAsync()
    }

    protected open fun currentTimeMillis(): Long = System.currentTimeMillis()
    protected open fun elapsedRealtimeNanos(): Long = AttFusedDeviceHardwareHelper.safeElapsedRealtimeNanos()
    protected open fun hasActivityRecognitionPermission(): Boolean =
        AttFusedDeviceHardwareHelper.hasActivityRecognitionPermission(mContext)

    override fun addSensors() {
        super.addSensors()
        val yawRate = MySensor<Double>(this, SensorType.WORLD_YAW_RATE_radps)
        val carriage = MySensor<Int>(this, SensorType.ACTIVITY_AND_CARRIAGE_MODE)
        carriage.newValue(PhoneCarriageMode.UNKNOWN.code)
        mWorldYawRateSensor = yawRate
        mActivityAndCarriageModeSensor = carriage
        addSensor(yawRate)
        addSensor(carriage)
    }

    override fun getName(): String = "att_fused"
    override fun shouldReleaseColdStartStationaryPin(location: Location?): Boolean = mAllowColdStartPinRelease
    override fun hasFreshMovingExternalWheel(): Boolean = mHasFreshMovingWheel
    override fun trustsFusedLocationSpeed(): Boolean = true
    override fun recordsRawLocationDirectly(): Boolean = true
    override fun resolveFusedDistanceIncrementMeters(location: Location?, dtMs: Long, rawChordMeters: Double): Double =
        location?.let { horizontalController.consumePendingKinematicDistance(it) } ?: Double.NaN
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
    fun registerUpdates() {
        registerLocationUpdates()
        registerImuSensors()
        registerWheelMeasurementListener()
    }

    @Synchronized
    fun registerWheelMeasurementListener() {
        if (mWheelListenerRegistered) return
        mMySensorManager?.addWheelMeasurementListener(this)
        mWheelListenerRegistered = true
        setLastActive()
    }

    @Synchronized
    fun registerLocationUpdates() {
        if (mUpdatesRegistered || !AttFusedPreferences.isEffectiveGnssActive(mContext)) return
        if (AttFusedDeviceHardwareHelper.requestGpsLocationUpdates(
                mLocationManager, this, SAMPLING_TIME.toLong(), MIN_DISTANCE.toFloat(), TAG
            )
        ) {
            mUpdatesRegistered = true
            setLastActive()
        }
    }

    @Synchronized
    override fun registerAccelerometer() {
        if (!mSensorsRegistered) registerImuSensors()
    }

    @Synchronized
    override fun unregisterAccelerometer() {}

    @Synchronized
    override fun unregisterSensors() {
        stepLengthController.onStationaryOrSuppressed()
        runningDynamicsController.onTravelHeadingInvalidated()
        if (mIsShuttingDown) {
            super.unregisterSensors()
            return
        }
        val preserved = listOfNotNull(
            mCadenceSensor, mStridesSensor, mVerticalOscillationSensor, mGroundContactTimeSensor
        )
        preserved.forEach { removeSensor(it.sensorType) }
        super.unregisterSensors()
        preserved.forEach { addSensor(it) }
    }

    @Synchronized
    fun registerImuSensors() {
        if (mSensorsRegistered) return
        val req = AttFusedDeviceHardwareHelper.ImuRegistrationRequest(
            context = mContext,
            sensorManager = mHardwareSensorManager,
            listener = this,
            includePressure = true,
            hasStepPermission = hasActivityRecognitionPermission(),
            classifier = carriageClassifier,
            tag = TAG,
            onAccelRegistered = { accel -> mAccelerometerSensor = accel; mAccelRegistered = true }
        )
        if (AttFusedDeviceHardwareHelper.registerImuSensors(req)) {
            mSensorsRegistered = true
            setLastActive()
        }
    }

    @Synchronized
    override fun checkOrReRegisterLocationUpdates() {
        if (!mUpdatesRegistered) registerLocationUpdates()
        if (!mSensorsRegistered) registerImuSensors()
        if (!mWheelListenerRegistered) registerWheelMeasurementListener()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor == null || mIsShuttingDown) return
        val nowMs = timestampNormalizer.resolveSensorEventTimestampMs(event.sensor.type, event.timestamp)
        if (event.sensor.type == Sensor.TYPE_PRESSURE) {
            event.values?.firstOrNull()?.let { horizontalController.ingestPressureHpa(it.toDouble(), nowMs) }
        } else {
            AttFusedDeviceHardwareHelper.dispatchHorizontalImuEvent(
                event, nowMs, horizontalController, cadenceController, runningDynamicsController
            ) { super.onSensorChanged(it) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(location: Location) {
        val result = horizontalController.processLocation(location) ?: return
        if (!result.accepted) {
            stepLengthController.onStationaryOrSuppressed()
            runningDynamicsController.onTravelHeadingInvalidated()
            return
        }
        AttFusedDeviceHardwareHelper.applyFusedLocation(location, result)
        if (result.shouldPinStationary) {
            mStationaryAnchor = location
            mIsStationaryPinned = true
            mStationaryHysteresisCount = 0
            mFilteredLatitude = result.fusedLat
            mFilteredLongitude = result.fusedLon
        }
        mAllowColdStartPinRelease = result.allowColdStartPinRelease
        mHasFreshMovingWheel = result.isFreshWheelMovingFast
        onNewLocation(location)
        val isStationary = mIsStationaryPinned || mIsIndoorMode || result.shouldPinStationary ||
            result.carriageMode == PhoneCarriageMode.STATIONARY
        stepLengthController.onLocationSpeedSample(
            mSpeed, isStationary, cadenceController.resolveActiveBSportType()
        )
        val authoritativeSpeed = minOf(mSpeed, result.fusedSpeed)
        val headingRad = Math.toRadians(NORTH_BEARING_OFFSET_DEG - result.fusedBearing)
        runningDynamicsController.onTravelHeadingSample(
            headingRad, authoritativeSpeed, isStationary, result.timestampMs
        )
    }

    /** Ingests auxiliary `GNSS_FUSED` fix for cadence-backed canopy fallback (`REQ-FIL-078.2`). */
    fun onFallbackFusedLocation(location: Location) {
        if (!mIsShuttingDown) horizontalController.ingestFallbackFusedLocation(location)
    }

    override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) {
        horizontalController.onWheelMeasurement(speedMps, variance, timestampMs)
    }
    override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
        horizontalController.onWheelMeasurement(speedMps, variance, timestampMs, sensorId)
    }

    fun onWheelMeasurement(speedMps: Double, variance: Double = 0.05) {
        onWheelMeasurement(speedMps, variance, currentTimeMillis())
    }

    override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) {
        horizontalController.onWheelDistance(accumulatedDistanceMeters, timestampMs)
    }
    override fun onWheelDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
        horizontalController.onWheelDistance(accumulatedDistanceMeters, timestampMs, sensorId)
    }

    override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) {
        horizontalController.onWheelRevolutions(deltaRevolutions, totalRevolutions, timestampMs)
    }
    override fun onWheelRevolutions(
        sensorId: Long, deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long
    ) {
        horizontalController.onWheelRevolutions(deltaRevolutions, totalRevolutions, timestampMs, sensorId)
    }
    override fun onWheelSensorRemoved(sensorId: Long) {
        horizontalController.onWheelSensorRemoved(sensorId)
    }

    fun processWheelCalibrationStep(
        deltaDistance3d: Double,
        deltaRevolutions: Double,
        gnssAccuracyMeters: Double,
        speedMps: Double,
        yawRateRadPerSec: Double
    ): Boolean = horizontalController.processWheelCalibrationStep(
        deltaDistance3d, deltaRevolutions, gnssAccuracyMeters, speedMps, yawRateRadPerSec
    )

    @VisibleForTesting internal fun classifyEvaluationCountForTest(): Int =
        horizontalController.classifyEvaluationCountForTest()
    @VisibleForTesting internal fun modeEmissionCountForTest(): Int =
        horizontalController.modeEmissionCountForTest()
    @VisibleForTesting internal fun yawRateWindowSizeForTest(): Int =
        horizontalController.yawRateWindowSizeForTest()
    @VisibleForTesting internal fun effectiveGyroNoiseScaleForTest(): Double =
        horizontalController.effectiveGyroNoiseScaleForTest()
    @VisibleForTesting internal fun effectiveYawWindowSecForTest(): Double =
        horizontalController.effectiveYawWindowSecForTest()
    @VisibleForTesting internal fun ingestBarometerAltitudeForTesting(baroAltitudeM: Double, timestampMs: Long) =
        horizontalController.ingestBarometerAltitude(baroAltitudeM, timestampMs)
    @VisibleForTesting internal fun ingestStepEventForTesting(timestampMs: Long) {
        carriageClassifier.ingestStepEvent(timestampMs)
        sportDiscriminator.onStepDetected(timestampMs)
    }
    @VisibleForTesting internal fun setSportContextHintForTesting(hint: SportContextHint?) {
        cadenceController.explicitSportHintForTest = hint
    }
    @VisibleForTesting internal fun onTrackingModeChangedForTesting(mode: TrackingMode, timestampMs: Long) {
        if (!mIsShuttingDown) horizontalController.onTrackingModeChanged(mode, timestampMs)
    }

    @VisibleForTesting
    fun ingestImuMeasurement(
        gameRotationVector: FloatArray,
        gyroValues: FloatArray,
        dtSec: Double,
        timestampMs: Long = timestampNormalizer.currentMonotonicMs()
    ) {
        horizontalController.ingestImuMeasurement(gameRotationVector, gyroValues, dtSec, timestampMs)
        if (gyroValues.size >= MIN_GYRO_VALUES) {
            val mode = horizontalController.currentCarriageMode
            cadenceController.onGyroSample(
                gyroValues, timestampMs, mode, horizontalController.isGlanceActiveForCurrentMode(mode, timestampMs)
            )
        }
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
        cadenceController.reset(clearSensors = true)
        runningDynamicsController.reset(clearSensors = true)
        stepLengthController.reset(clearSensors = true)
        horizontalController.refreshSportSpeedPriorsAsync()
    }

    @Synchronized
    override fun shutDown() {
        mIsShuttingDown = true
        cadenceController.unregisterAllSensors()
        runningDynamicsController.unregisterAllSensors()
        stepLengthController.unregisterAllSensors()
        if (mSportChangedReceiverRegistered) {
            LifecycleUtils.safeUnregisterReceiver(mContext, mSportChangedReceiver, TAG)
            mSportChangedReceiverRegistered = false
        }
        if (mWheelListenerRegistered) {
            mMySensorManager?.removeWheelMeasurementListener(this)
            mWheelListenerRegistered = false
        }
        AttFusedDeviceHardwareHelper.safeRemoveLocationUpdates(mLocationManager, this, TAG)
        mUpdatesRegistered = false
        AttFusedDeviceHardwareHelper.safeUnregisterSensorListener(mHardwareSensorManager, this, TAG)
        mSensorsRegistered = false
        mAccelRegistered = false
        carriageClassifier.setStepDetectorRegistered(false)
        mAllowColdStartPinRelease = false
        mHasFreshMovingWheel = false
        horizontalController.reset()
        cadenceController.reset(clearSensors = true)
        runningDynamicsController.reset(clearSensors = true)
        stepLengthController.reset(clearSensors = true)
        super.shutDown()
    }

    @Synchronized
    override fun triggerDecayTick() {
        super.triggerDecayTick()
        stepLengthController.onStationaryOrSuppressed()
        runningDynamicsController.onTravelHeadingInvalidated()
        if (mSpeed <= SPEED_ZERO_THRESHOLD) horizontalController.onDecayZeroSpeed()
    }

    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {
        if (LocationManager.GPS_PROVIDER == provider && !mUpdatesRegistered) registerLocationUpdates()
    }
    override fun onProviderDisabled(provider: String) {}

    private fun createHorizontalHost() = object : AttFusedHorizontalController.HorizontalHost {
        override val isShuttingDown: Boolean get() = mIsShuttingDown
        override fun onEmitYawRate(yawRateRadPerSec: Double) { mWorldYawRateSensor?.newValue(yawRateRadPerSec) }
        override fun onEmitCarriageMode(modeCode: Int) { mActivityAndCarriageModeSensor?.newValue(modeCode) }
        override fun onMarkActive() = setLastActive()
        override fun onPublishStationaryZeroSpeed() {
            stepLengthController.onStationaryOrSuppressed()
            runningDynamicsController.onTravelHeadingInvalidated()
            publishStationaryZeroSpeed()
        }
        override fun onSportHintChanged(timestampMs: Long) = handleSportTypeChanged(timestampMs)
        override fun onCarriageModeChanged(mode: PhoneCarriageMode, sportHint: SportContextHint, timestampMs: Long) {
            cadenceController.onCarriageModeChanged(mode, sportHint, timestampMs)
            runningDynamicsController.onCarriageModeChanged(mode)
        }
        override fun resolveCarriageSportContextHint() = cadenceController.resolveCarriageSportContextHint()
        override fun resolveSportContextHint() = cadenceController.resolveSportContextHint()
        override fun currentYawRateValue(): Double = mWorldYawRateSensor?.value ?: 0.0
        override fun isExternalSpeedSensorStationary(timestampMs: Long) =
            this@SpeedAndLocationDevice_ATTFused.isExternalSpeedSensorStationary(timestampMs)
        override fun isAccelerometerAtRest(timestampMs: Long) =
            this@SpeedAndLocationDevice_ATTFused.isAccelerometerAtRest(timestampMs)
        override fun isStationaryPinned(): Boolean = mIsStationaryPinned
        override fun isIndoorMode(): Boolean = mIsIndoorMode
        override fun isDistanceAccumulationPaused(): Boolean =
            !TrainingApplication.isTracking() || TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()
        override fun isTrackingPausedOrAutoPaused(): Boolean =
            TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused()
        override fun onEmitKinematicDistance(deltaMeters: Double) {
            if (mIsShuttingDown || !LocationAvailable || mIsIndoorMode) return
            if (mIsStationaryPinned || !deltaMeters.isFinite() || deltaMeters <= 0.0) return
            mDistanceSensor?.increment(deltaMeters)
            mLapDistanceSensor?.increment(deltaMeters)
        }
        override fun currentImuCadenceStridesPerMin(): Double =
            cadenceController.cadenceEstimator.latestCadence ?: Double.NaN
    }
}
