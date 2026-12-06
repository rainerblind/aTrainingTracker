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

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Shared Android HAL, sensor-slot, and permission helpers reused by [AttFusedDevice],
 * [SpeedAndLocationDevice_ATTFused], and [AltitudeAndSlopeDevice_ATTFused]
 * (`Coding Standards §1.1` DRY, `REQ-FIL-064`, `ATT-9859`).
 */
@Suppress("TooGenericExceptionCaught")
internal object AttFusedDeviceHardwareHelper {

    private const val MIN_ACCEL_VALUES = 3

    val HORIZONTAL_SENSOR_TYPES = listOf(
        SensorType.LONGITUDE, SensorType.LATITUDE, SensorType.ACCURACY, SensorType.BEARING,
        SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.LINE_DISTANCE_m,
        SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP,
        SensorType.WORLD_YAW_RATE_radps, SensorType.ACTIVITY_AND_CARRIAGE_MODE
    )

    internal data class ImuRegistrationRequest(
        val context: Context,
        val sensorManager: SensorManager?,
        val listener: SensorEventListener,
        val includePressure: Boolean,
        val hasStepPermission: Boolean,
        val classifier: PhoneCarriageClassifier,
        val tag: String,
        val onAccelRegistered: (Sensor) -> Unit
    )

    fun safeElapsedRealtimeNanos(): Long = try {
        val ns = SystemClock.elapsedRealtimeNanos()
        if (ns > 0L) ns else 0L
    } catch (_: Throwable) {
        0L
    }

    fun hasActivityRecognitionPermission(context: Context): Boolean {
        val sdkInt = try { Build.VERSION.SDK_INT } catch (_: Throwable) { 0 }
        return when {
            sdkInt == 0 -> false
            sdkInt < Build.VERSION_CODES.Q -> true
            else -> try {
                context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) ==
                    PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun registerPrefListener(
        context: Context,
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
        tag: String
    ) {
        try {
            PreferenceManager.getDefaultSharedPreferences(context)
                ?.registerOnSharedPreferenceChangeListener(listener)
        } catch (e: Exception) {
            Log.d(tag, "Could not register SharedPreferences listener: ${e.message}")
        }
    }

    fun unregisterPrefListener(
        context: Context,
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
        tag: String
    ) {
        try {
            PreferenceManager.getDefaultSharedPreferences(context)
                ?.unregisterOnSharedPreferenceChangeListener(listener)
        } catch (e: Exception) {
            Log.d(tag, "Could not unregister SharedPreferences listener: ${e.message}")
        }
    }

    fun registerSportChangedReceiver(context: Context, receiver: BroadcastReceiver): Boolean = try {
        val filter = IntentFilter(BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT).apply {
            addAction(TrainingApplication.TRACKING_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        true
    } catch (_: Throwable) {
        false
    }

    @SuppressLint("MissingPermission")
    fun requestGpsLocationUpdates(
        lm: LocationManager?,
        listener: LocationListener,
        samplingTimeMs: Long,
        minDistanceM: Float,
        tag: String
    ): Boolean {
        if (lm == null) return false
        return try {
            if (lm.getProvider(LocationManager.GPS_PROVIDER) != null) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, samplingTimeMs, minDistanceM, listener)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.w(tag, "Failed to register GPS location updates: ${e.message}")
            false
        }
    }

    fun safeRemoveLocationUpdates(lm: LocationManager?, listener: LocationListener, tag: String) {
        try {
            lm?.removeUpdates(listener)
        } catch (e: Exception) {
            Log.w(tag, "Failed to remove GPS updates: ${e.message}")
        }
    }

    fun safeUnregisterSensorListener(sm: SensorManager?, listener: SensorEventListener, tag: String) {
        try {
            sm?.unregisterListener(listener)
        } catch (e: Exception) {
            Log.w(tag, "Failed to unregister sensor listeners: ${e.message}")
        }
    }

    fun registerPressureSensor(sm: SensorManager?, listener: SensorEventListener, tag: String): Sensor? {
        if (sm == null) return null
        return try {
            sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.also { pressure ->
                sm.registerListener(listener, pressure, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } catch (e: Exception) {
            Log.w(tag, "Failed to register pressure listener: ${e.message}")
            null
        }
    }

    fun unregisterPressureSensor(sm: SensorManager?, listener: SensorEventListener, tag: String) {
        if (sm == null) return
        try {
            sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { sm.unregisterListener(listener, it) }
        } catch (e: Exception) {
            Log.w(tag, "Failed to unregister pressure listener: ${e.message}")
        }
    }

    fun registerImuSensors(req: ImuRegistrationRequest): Boolean {
        val sm = req.sensorManager ?: return false
        val registeredSensors = mutableListOf<Sensor>()
        var registeredAccel: Sensor? = null
        return try {
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { accel ->
                sm.registerListener(req.listener, accel, SensorManager.SENSOR_DELAY_GAME)
                registeredSensors.add(accel)
                registeredAccel = accel
            }
            if (AttFusedPreferences.isEffectiveGyroActive(req.context)) {
                sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { gyro ->
                    sm.registerListener(req.listener, gyro, SensorManager.SENSOR_DELAY_GAME)
                    registeredSensors.add(gyro)
                }
            }
            val rot = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            rot?.let {
                sm.registerListener(req.listener, it, SensorManager.SENSOR_DELAY_GAME)
                registeredSensors.add(it)
            }
            if (req.includePressure) {
                sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { pressure ->
                    sm.registerListener(req.listener, pressure, SensorManager.SENSOR_DELAY_NORMAL)
                    registeredSensors.add(pressure)
                }
            }
            registerStepDetectorIfPermitted(sm, req)?.let(registeredSensors::add)
            registeredAccel?.let(req.onAccelRegistered)
            true
        } catch (e: Exception) {
            Log.w(req.tag, "Failed to register IMU sensors: ${e.message}")
            rollbackRegisteredSensors(sm, req.listener, registeredSensors, req.tag)
            req.classifier.setStepDetectorRegistered(false)
            false
        }
    }

    private fun rollbackRegisteredSensors(
        sm: SensorManager,
        listener: SensorEventListener,
        registeredSensors: List<Sensor>,
        tag: String
    ) {
        for (sensor in registeredSensors) {
            try {
                sm.unregisterListener(listener, sensor)
            } catch (rollbackError: Exception) {
                Log.w(tag, "Failed to roll back sensor listener registration: ${rollbackError.message}")
            }
        }
    }

    private fun registerStepDetectorIfPermitted(sm: SensorManager, req: ImuRegistrationRequest): Sensor? {
        if (!req.hasStepPermission) return null
        return try {
            sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.also { step ->
                sm.registerListener(req.listener, step, SensorManager.SENSOR_DELAY_NORMAL)
                req.classifier.setStepDetectorRegistered(true)
            }
        } catch (secEx: SecurityException) {
            Log.w(req.tag, "Step detector registration denied: ${secEx.message}")
            null
        }
    }

    fun dispatchHorizontalImuEvent(
        event: SensorEvent,
        nowMs: Long,
        horizontal: AttFusedHorizontalController,
        cadence: AttFusedCadenceController,
        runningDynamics: AttFusedRunningDynamicsController? = null,
        onSuperAccel: (SensorEvent) -> Unit
    ) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                onSuperAccel(event)
                val vals = event.values
                if (vals != null && vals.size >= MIN_ACCEL_VALUES) {
                    val mode = horizontal.ingestAccelerometer(vals, nowMs)
                    val glance = horizontal.isGlanceActiveForCurrentMode(mode, nowMs)
                    cadence.onAccelerometerSample(vals, nowMs, mode, glance)
                    runningDynamics?.onAccelerometerSample(vals, nowMs, mode, cadence.cadenceEstimator.latestCadence)
                }
            }
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR -> event.values?.let {
                horizontal.ingestRotationVector(it, nowMs)
                runningDynamics?.onRotationVectorSample(it, nowMs)
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                val mode = horizontal.ingestStepEvent(nowMs)
                cadence.onStepDetected(nowMs, mode, horizontal.isGlanceActiveForCurrentMode(mode, nowMs))
            }
            Sensor.TYPE_GYROSCOPE -> {
                val vals = event.values
                if (vals != null && horizontal.ingestGyroEvent(vals, event.timestamp, nowMs)) {
                    val mode = horizontal.currentCarriageMode
                    cadence.onGyroSample(vals, nowMs, mode, horizontal.isGlanceActiveForCurrentMode(mode, nowMs))
                }
            }
        }
    }

    fun applyFusedLocation(location: Location, result: AttFusedHorizontalController.LocationFusionResult) {
        location.latitude = result.fusedLat
        location.longitude = result.fusedLon
        location.speed = result.fusedSpeed.toFloat()
        location.bearing = result.fusedBearing.toFloat()
        location.accuracy = result.fusedAccuracy.toFloat()
    }

    fun extractRawAltitudeMeters(location: Location): Double? {
        if (!location.hasAltitude()) return null
        val alt = try {
            if (LocationCompat.hasMslAltitude(location)) {
                LocationCompat.getMslAltitudeMeters(location)
            } else {
                location.altitude
            }
        } catch (_: Throwable) {
            location.altitude
        }
        return if (alt.isFinite()) alt else null
    }

    fun deactivateAndUnregister(
        sensors: Iterable<MySensor<*>>,
        sensorManager: MySensorManager?,
        removeFromDevice: (SensorType) -> Unit
    ) {
        sensors.forEach { sensor ->
            sensor.deactivateSensor()
            sensorManager?.unregisterSensor(sensor)
            removeFromDevice(sensor.sensorType)
        }
    }

    fun createStridesSensor(
        device: MyDevice,
        preservedTotal: Int?,
        lastEstimatorTotal: Int,
        addAndRegister: (MySensor<*>) -> Unit
    ): MyIntegerAccumulatorSensor {
        val sensor = MyIntegerAccumulatorSensor(device, SensorType.STRIDES, true)
        if (preservedTotal != null) sensor.setInitialValue(preservedTotal)
        addAndRegister(sensor)
        sensor.accumulate(lastEstimatorTotal)
        return sensor
    }

    internal data class VerticalSensorBundle(
        val altitude: MySensor<Number>,
        val slope: MySensor<Int>,
        val verticalSpeed: MySensor<Int>,
        val ascent: MyDoubleAccumulatorSensor,
        val descent: MyDoubleAccumulatorSensor
    ) {
        fun asList(): List<MySensor<*>> = listOf(altitude, slope, verticalSpeed, ascent, descent)
    }

    fun createVerticalSensorBundle(device: MyDevice): VerticalSensorBundle = VerticalSensorBundle(
        altitude = MySensor<Number>(device, SensorType.ALTITUDE),
        slope = MySensor<Int>(device, SensorType.SLOPE),
        verticalSpeed = MySensor<Int>(device, SensorType.VERTICAL_SPEED),
        ascent = MyDoubleAccumulatorSensor(device, SensorType.ASCENT, true),
        descent = MyDoubleAccumulatorSensor(device, SensorType.DESCENT, true)
    )

    internal data class CadenceSensorCallbacks(
        val getCadence: () -> MySensor<Double>?,
        val setCadence: (MySensor<Double>?) -> Unit,
        val getStrides: () -> MyIntegerAccumulatorSensor?,
        val setStrides: (MyIntegerAccumulatorSensor?) -> Unit,
        val addAndRegister: (MySensor<*>) -> Unit,
        val removeSensor: (SensorType) -> Unit,
        val notifyChanged: () -> Unit
    )

    internal class CadenceSensorHostAdapter(
        private val device: MyDevice,
        private val sensorManagerProvider: () -> MySensorManager?,
        private val shutdownCheck: () -> Boolean,
        private val callbacks: CadenceSensorCallbacks
    ) : AttFusedCadenceController.CadenceSensorHost {
        override val isShuttingDown: Boolean get() = shutdownCheck()

        override fun ensureCadenceSensorRegistered(): MySensor<Double> = callbacks.getCadence()
            ?: MySensor<Double>(device, SensorType.CADENCE).also {
                callbacks.setCadence(it)
                callbacks.addAndRegister(it)
            }

        override fun unregisterCadenceSensor() {
            val sensor = callbacks.getCadence() ?: return
            deactivateAndUnregister(listOf(sensor), sensorManagerProvider(), callbacks.removeSensor)
            callbacks.setCadence(null)
            callbacks.notifyChanged()
        }

        override fun ensureStridesSensorRegistered(
            preservedTotal: Int?,
            lastEstimatorTotal: Int
        ): MyIntegerAccumulatorSensor = callbacks.getStrides()
            ?: createStridesSensor(device, preservedTotal, lastEstimatorTotal, callbacks.addAndRegister)
                .also(callbacks.setStrides)

        override fun unregisterStridesSensor(): Int? {
            val sensor = callbacks.getStrides() ?: return null
            val current = (sensor.value as? Number)?.toInt()
            deactivateAndUnregister(listOf(sensor), sensorManagerProvider(), callbacks.removeSensor)
            callbacks.setStrides(null)
            callbacks.notifyChanged()
            return current
        }

        override fun applyOutputsSynchronized(action: () -> Unit) = synchronized(device) { action() }
    }

    internal class AttFusedHardwareBinder(
        private val context: Context,
        private val locationManager: LocationManager?,
        private val sensorManager: SensorManager?,
        private val mySensorManager: MySensorManager?,
        private val tag: String,
        private val onMarkActive: () -> Unit
    ) {
        var updatesRegistered: Boolean = false
            private set
        var imuSensorsRegistered: Boolean = false
            private set
        var pressureListenerRegistered: Boolean = false
            private set
        var wheelListenerRegistered: Boolean = false
            private set
        private var scheduler: ScheduledExecutorService? = null

        fun registerImuSensors(
            listener: SensorEventListener,
            hasStepPermission: Boolean,
            classifier: PhoneCarriageClassifier,
            onAccelRegistered: (Sensor) -> Unit
        ) {
            if (imuSensorsRegistered) return
            val req = ImuRegistrationRequest(
                context, sensorManager, listener, false, hasStepPermission, classifier, tag, onAccelRegistered
            )
            if (AttFusedDeviceHardwareHelper.registerImuSensors(req)) {
                imuSensorsRegistered = true
                onMarkActive()
            }
        }

        fun syncPressureListener(
            listener: SensorEventListener,
            positionActive: Boolean,
            verticalBaroActive: Boolean
        ) {
            val wantPressure = positionActive || verticalBaroActive
            if (wantPressure && !pressureListenerRegistered) {
                if (registerPressureSensor(sensorManager, listener, tag) != null) {
                    pressureListenerRegistered = true
                    onMarkActive()
                }
            } else if (!wantPressure && pressureListenerRegistered) {
                unregisterPressureSensor(sensorManager, listener, tag)
                pressureListenerRegistered = false
            }
        }

        fun unregisterImuAndPressure(
            listener: SensorEventListener,
            classifier: PhoneCarriageClassifier,
            onCleared: () -> Unit
        ) {
            if (!imuSensorsRegistered && !pressureListenerRegistered) return
            safeUnregisterSensorListener(sensorManager, listener, tag)
            imuSensorsRegistered = false
            pressureListenerRegistered = false
            onCleared()
            classifier.setStepDetectorRegistered(false)
        }

        fun syncLocationListener(
            listener: LocationListener,
            needGnss: Boolean,
            samplingTimeMs: Long,
            minDistanceM: Float
        ) {
            if (needGnss && !updatesRegistered) {
                if (requestGpsLocationUpdates(locationManager, listener, samplingTimeMs, minDistanceM, tag)) {
                    updatesRegistered = true
                    onMarkActive()
                }
            } else if (!needGnss && updatesRegistered) {
                unregisterLocationUpdates(listener)
            }
        }

        fun unregisterLocationUpdates(listener: LocationListener) {
            if (!updatesRegistered) return
            safeRemoveLocationUpdates(locationManager, listener, tag)
            updatesRegistered = false
        }

        fun syncWheelListener(listener: MySensorManager.WheelMeasurementListener, enable: Boolean) {
            if (enable && !wheelListenerRegistered) {
                mySensorManager?.addWheelMeasurementListener(listener)
                wheelListenerRegistered = true
                onMarkActive()
            } else if (!enable && wheelListenerRegistered) {
                mySensorManager?.removeWheelMeasurementListener(listener)
                wheelListenerRegistered = false
            }
        }

        fun syncVerticalScheduler(enable: Boolean, autoStart: Boolean, tick: () -> Unit) {
            if (enable && autoStart && scheduler == null) {
                scheduler = Executors.newSingleThreadScheduledExecutor().also {
                    it.scheduleWithFixedDelay(tick, 1, 1, TimeUnit.SECONDS)
                }
            } else if (!enable) {
                scheduler?.let { if (!it.isShutdown) it.shutdown() }
                scheduler = null
            }
        }
    }
}
