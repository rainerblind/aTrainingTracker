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

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Legacy Android Device Driver shim for ATT Kinematic Altitude & Slope Fusion Virtual Sensor
 * (`REQ-FIL-016`, `ATT-6279`, `REQ-FIL-064.1`, `ATT-9859`).
 *
 * Delegates vertical EKF, barometer filtering, causal DEM/GPS anchoring, and hysteresis logic to
 * [AttFusedVerticalController] while preserving 100% legacy API, companion constants, and wall-clock
 * polling compatibility ahead of `ATT-9860` cutover.
 */
@Suppress("ClassNaming", "TooGenericExceptionCaught", "EmptyFunctionBlock")
open class AltitudeAndSlopeDevice_ATTFused @JvmOverloads constructor(
    context: Context,
    mySensorManager: MySensorManager,
    autoStartScheduler: Boolean = true
) : MyDevice(context, mySensorManager, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED),
    SensorEventListener {

    companion object {
        private const val TAG = "AltitudeSlopeDev_ATT"
        const val TECHNICAL_DEVICE_NAME = "att_fused_altitude_slope"
        const val ASCENT_DESCENT_HYSTERESIS_METERS = AttFusedVerticalController.ASCENT_DESCENT_HYSTERESIS_METERS
        const val DEM_STALENESS_THRESHOLD_MS = AttFusedVerticalController.DEM_STALENESS_THRESHOLD_MS
        const val STANDSTILL_SLOPE_CLEAR_DELAY_MS = AttFusedVerticalController.STANDSTILL_SLOPE_CLEAR_DELAY_MS
        const val BARO_AGGREGATION_WINDOW_MS = AttFusedVerticalController.BARO_AGGREGATION_WINDOW_MS
        const val STARTUP_REFERENCE_GRACE_MS = AttFusedVerticalController.STARTUP_REFERENCE_GRACE_MS
    }

    var mAltitudeSensor: MySensor<Number>? = null; protected set
    var mSlopeSensor: MySensor<Int>? = null; protected set
    var mVerticalSpeedSensor: MySensor<Int>? = null; protected set
    var mAscentSensor: MyDoubleAccumulatorSensor? = null; protected set
    var mDescentSensor: MyDoubleAccumulatorSensor? = null; protected set

    protected var mHardwareSensorManager: SensorManager? = null
    protected var mPressureSensor: Sensor? = null
    protected var mPressureSensorRegistered = false
    private var mScheduler: ScheduledExecutorService? = null

    internal val verticalController = AttFusedVerticalController(
        context = mContext,
        useDirectPreferences = false,
        host = createVerticalHost()
    )

    val ekf: KinematicAltitudeSlopeEkf get() = verticalController.ekf
    val baroFilter: BarometricAltitudeFilter get() = verticalController.baroFilter
    val isEffectiveBarometer: Boolean get() = verticalController.isEffectiveBarometer
    val isEffectiveDem: Boolean get() = verticalController.isEffectiveDem
    val isEffectiveGps: Boolean get() = verticalController.isEffectiveGps
    val isEffectiveSpeed: Boolean get() = verticalController.isEffectiveSpeed

    @VisibleForTesting
    var lastDemUpdateTimestampMs: Long
        get() = verticalController.lastDemUpdateTimestampMsForTest
        set(value) { verticalController.lastDemUpdateTimestampMsForTest = value }

    @VisibleForTesting
    var lastGpsUpdateTimestampMs: Long
        get() = verticalController.lastGpsUpdateTimestampMsForTest
        set(value) { verticalController.lastGpsUpdateTimestampMsForTest = value }

    private val mPrefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("pref_att_fused_alt_")) refreshCachedPreferences()
    }

    init {
        mDeviceId = DevicesDatabaseManager.getInstance(mContext).altitudeAndSlopeAttFusedDeviceId
        mHardwareSensorManager = mContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        AttFusedDeviceHardwareHelper.registerPrefListener(mContext, mPrefChangeListener, TAG)
        refreshCachedPreferences()
        registerSensors()
        registerPressureSensor()
        if (autoStartScheduler) {
            val scheduler = Executors.newSingleThreadScheduledExecutor()
            mScheduler = scheduler
            scheduler.scheduleWithFixedDelay({ calculateMetrics() }, 1, 1, TimeUnit.SECONDS)
        }
    }

    override fun addSensors() {
        val alt = MySensor<Number>(this, SensorType.ALTITUDE)
        val slope = MySensor<Int>(this, SensorType.SLOPE)
        val vam = MySensor<Int>(this, SensorType.VERTICAL_SPEED)
        val ascent = MyDoubleAccumulatorSensor(this, SensorType.ASCENT, true)
        val descent = MyDoubleAccumulatorSensor(this, SensorType.DESCENT, true)
        mAltitudeSensor = alt
        mSlopeSensor = slope
        mVerticalSpeedSensor = vam
        mAscentSensor = ascent
        mDescentSensor = descent
        listOf(alt, slope, vam, ascent, descent).forEach { addSensor(it) }
    }

    override fun getName(): String = TECHNICAL_DEVICE_NAME

    @Synchronized
    override fun shutDown() {
        super.shutDown()
        mScheduler?.let { if (!it.isShutdown) it.shutdown() }
        AttFusedDeviceHardwareHelper.unregisterPrefListener(mContext, mPrefChangeListener, TAG)
        AttFusedDeviceHardwareHelper.safeUnregisterSensorListener(mHardwareSensorManager, this, TAG)
        mPressureSensor = null
        mPressureSensorRegistered = false
        verticalController.reset()
    }

    @Synchronized
    fun registerPressureSensor() {
        if (mPressureSensorRegistered || !isEffectiveBarometer) return
        val pressure = AttFusedDeviceHardwareHelper.registerPressureSensor(mHardwareSensorManager, this, TAG)
        if (pressure != null) {
            mPressureSensor = pressure
            mPressureSensorRegistered = true
            setLastActive()
        }
    }

    @Synchronized
    fun unregisterPressureSensor() {
        if (!mPressureSensorRegistered) return
        AttFusedDeviceHardwareHelper.safeUnregisterSensorListener(mHardwareSensorManager, this, TAG)
        mPressureSensor = null
        mPressureSensorRegistered = false
    }

    @Synchronized
    fun refreshCachedPreferences() {
        syncPressureListener(verticalController.refreshCachedPreferences().isBarometerActive)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_PRESSURE || !isEffectiveBarometer) return
        handlePressureMeasurement(event.values[0], System.currentTimeMillis())
    }

    @VisibleForTesting
    fun handlePressureMeasurement(pressureHpa: Float, timestampMs: Long = System.currentTimeMillis()) {
        verticalController.handlePressureMeasurement(pressureHpa, timestampMs)
    }

    @VisibleForTesting
    fun handleReferenceAltitude(refAltM: Double, isDem: Boolean = true, nowMs: Long = System.currentTimeMillis()) {
        verticalController.handleReferenceAltitude(refAltM, isDem, nowMs)
    }

    @VisibleForTesting
    fun calculateMetrics(nowMs: Long = System.currentTimeMillis()) {
        val state = verticalController.calculateMetrics(nowMs) ?: return
        syncPressureListener(state.isBarometerActive)
    }

    fun getCurrentSpeed(): Double = verticalController.getCurrentSpeed()
    fun reanchorOnResume(lastAltitudeM: Double) = verticalController.reanchorOnResume(lastAltitudeM)

    @Synchronized
    protected override fun onAccumulatorsReset() {
        super.onAccumulatorsReset()
        verticalController.onAccumulatorsReset()
    }

    @VisibleForTesting internal fun effectiveRBaroForTest(): Double = verticalController.effectiveRBaroForTest()
    @VisibleForTesting internal fun resolvedCarriageModeForTest(): PhoneCarriageMode =
        verticalController.resolvedCarriageModeForTest()
    @VisibleForTesting internal fun baroDispersionVarForTest(): Double = verticalController.baroDispersionVarForTest()
    @VisibleForTesting internal fun resetAccumulatorsForTest() = onAccumulatorsReset()

    @Synchronized
    private fun syncPressureListener(barometerActive: Boolean) {
        if (barometerActive && !mPressureSensorRegistered) {
            registerPressureSensor()
        } else if (!barometerActive && mPressureSensorRegistered) {
            unregisterPressureSensor()
        }
    }

    @Suppress("DEPRECATION")
    private fun createVerticalHost() = object : AttFusedVerticalController.VerticalHost {
        override fun resolveCarriageMode(): PhoneCarriageMode {
            val sensor = try {
                mMySensorManager.getSensorForDeviceType(
                    SensorType.ACTIVITY_AND_CARRIAGE_MODE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED
                ) ?: mMySensorManager.getSensor(SensorType.ACTIVITY_AND_CARRIAGE_MODE)
            } catch (_: Throwable) {
                null
            }
            return PhoneCarriageMode.fromCode((sensor?.value as? Number)?.toInt() ?: return PhoneCarriageMode.UNKNOWN)
        }
        override fun resolveSpeedMps(): Double =
            (mMySensorManager.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble() ?: 0.0
        override fun readLegacyDemSensor(): Pair<Double, Long>? = readSensorPair(
            mMySensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        )
        override fun readLegacyGpsSensor(): Pair<Double, Long>? {
            val s = mMySensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GPS)
                ?: mMySensorManager.getSensorForDeviceType(
                    SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED
                )
                ?: mMySensorManager.getSensorForDeviceType(
                    SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED
                )
            return readSensorPair(s)
        }
        override fun onEmitAltitude(altM: Double?) { mAltitudeSensor?.newValue(altM) }
        override fun onEmitAscentIncrement(deltaM: Double) { mAscentSensor?.increment(deltaM) }
        override fun onEmitDescentIncrement(deltaM: Double) { mDescentSensor?.increment(deltaM) }
        override fun onEmitSlope(slopePercent: Int) { mSlopeSensor?.newValue(slopePercent) }
        override fun onEmitVerticalSpeed(vamMph: Int) { mVerticalSpeedSensor?.newValue(vamMph) }
        override fun currentAltitudeValue(): Double? = (mAltitudeSensor?.value as? Number)?.toDouble()
    }

    private fun readSensorPair(sensor: MySensor<*>?): Pair<Double, Long>? {
        val value = (sensor?.value as? Number)?.toDouble() ?: return null
        return value to sensor.lastUpdateTimestamp
    }
}
