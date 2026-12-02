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

import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimator
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType

/**
 * Coordinates smartphone hip-belt Running Dynamics (`VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME`)
 * estimation and dynamic Rule-52 sensor registration for [AttFusedDevice] and legacy
 * [SpeedAndLocationDevice_ATTFused] (`ATT-9970`, `REQ-FIL-067.3`).
 *
 * Lock discipline: [rdLock] is strictly a leaf lock; all [MySensor] registrations, value updates,
 * and unregistrations execute outside [rdLock] via [RunningDynamicsSensorHost.applyOutputsSynchronized].
 */
class AttFusedRunningDynamicsController(
    private val host: RunningDynamicsSensorHost
) {
    /** Host adapter decoupling dynamic RD sensor registration from [MyDevice] inheritance. */
    interface RunningDynamicsSensorHost {
        val isShuttingDown: Boolean
        fun ensureVerticalOscillationSensorRegistered(): MySensor<Double>
        fun unregisterVerticalOscillationSensor()
        fun ensureGroundContactTimeSensorRegistered(): MySensor<Double>
        fun unregisterGroundContactTimeSensor()
        fun applyOutputsSynchronized(action: () -> Unit)
    }

    private val rdLock = Any()
    private var pendingVoChanged = false
    private var pendingVoValue: Double? = null
    private var pendingGctChanged = false
    private var pendingGctValue: Double? = null

    val estimator = SmartphoneRunningDynamicsEstimator(
        onVerticalOscillation = { voCm ->
            pendingVoChanged = true
            pendingVoValue = voCm
        },
        onGroundContactTime = { gctMs ->
            pendingGctChanged = true
            pendingGctValue = gctMs
        }
    )

    companion object {
        private const val MIN_VECTOR_SIZE = 3
        private const val STEPS_PER_STRIDE = 2.0
    }

    /** Ingests hardware `TYPE_GAME_ROTATION_VECTOR` or `TYPE_ROTATION_VECTOR` samples. */
    fun onRotationVectorSample(values: FloatArray, timestampMs: Long) {
        if (values.size < MIN_VECTOR_SIZE) return
        synchronized(rdLock) { estimator.onRotationVector(values, timestampMs) }
    }

    /** Ingests `TYPE_ACCELEROMETER` (`m/s^2`) gated on [mode] and optional phone cadence (strides/min). */
    fun onAccelerometerSample(
        values: FloatArray,
        timestampMs: Long,
        mode: PhoneCarriageMode,
        phoneCadenceStridesPerMin: Double?
    ) {
        if (values.size < MIN_VECTOR_SIZE) return
        val externalCadenceSpm = phoneCadenceStridesPerMin
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.times(STEPS_PER_STRIDE)
        synchronized(rdLock) {
            estimator.onAccSample(
                values[0].toDouble(), values[1].toDouble(), values[2].toDouble(),
                timestampMs, mode, externalCadenceSpm
            )
        }
        flushOutputs()
    }

    /** Suppresses and unregisters RD sensors immediately on transitions out of `RUN_WAIST_HIP`. */
    fun onCarriageModeChanged(mode: PhoneCarriageMode) {
        synchronized(rdLock) { estimator.onCarriageModeChanged(mode) }
        flushOutputs()
    }

    /** Clears estimator filter state and optionally unregisters active smartphone RD sensors. */
    fun reset(clearSensors: Boolean = true) {
        synchronized(rdLock) {
            estimator.reset()
            pendingVoChanged = false
            pendingVoValue = null
            pendingGctChanged = false
            pendingGctValue = null
        }
        if (clearSensors) unregisterAllSensors()
    }

    /** Unregisters both smartphone RD sensors without touching estimator state. */
    fun unregisterAllSensors() {
        host.applyOutputsSynchronized {
            host.unregisterVerticalOscillationSensor()
            host.unregisterGroundContactTimeSensor()
        }
    }

    private fun flushOutputs() {
        var hasVo = false
        var voVal: Double? = null
        var hasGct = false
        var gctVal: Double? = null
        synchronized(rdLock) {
            if (pendingVoChanged) { hasVo = true; voVal = pendingVoValue; pendingVoChanged = false }
            if (pendingGctChanged) { hasGct = true; gctVal = pendingGctValue; pendingGctChanged = false }
        }
        if (hasVo || hasGct) {
            host.applyOutputsSynchronized { applyOutputsLocked(hasVo, voVal, hasGct, gctVal) }
        }
    }

    private fun applyOutputsLocked(hasVo: Boolean, voVal: Double?, hasGct: Boolean, gctVal: Double?) {
        if (host.isShuttingDown) {
            host.unregisterVerticalOscillationSensor()
            host.unregisterGroundContactTimeSensor()
            return
        }
        if (hasVo) {
            if (voVal == null) host.unregisterVerticalOscillationSensor()
            else host.ensureVerticalOscillationSensorRegistered().newValue(voVal)
        }
        if (hasGct) {
            if (gctVal == null) host.unregisterGroundContactTimeSensor()
            else host.ensureGroundContactTimeSensorRegistered().newValue(gctVal)
        }
    }

    internal data class SensorCallbacks(
        val getVo: () -> MySensor<Double>?,
        val setVo: (MySensor<Double>?) -> Unit,
        val getGct: () -> MySensor<Double>?,
        val setGct: (MySensor<Double>?) -> Unit,
        val addAndRegister: (MySensor<*>) -> Unit,
        val removeSensor: (SensorType) -> Unit,
        val notifyChanged: () -> Unit
    )

    internal class SensorHostAdapter(
        private val device: MyDevice,
        private val sensorManagerProvider: () -> MySensorManager?,
        private val shutdownCheck: () -> Boolean,
        private val callbacks: SensorCallbacks
    ) : RunningDynamicsSensorHost {
        override val isShuttingDown: Boolean get() = shutdownCheck()
        override fun ensureVerticalOscillationSensorRegistered(): MySensor<Double> =
            ensureSensor(SensorType.VERTICAL_OSCILLATION, callbacks.getVo, callbacks.setVo)
        override fun unregisterVerticalOscillationSensor() = unregisterSensor(callbacks.getVo, callbacks.setVo)
        override fun ensureGroundContactTimeSensorRegistered(): MySensor<Double> =
            ensureSensor(SensorType.GROUND_CONTACT_TIME, callbacks.getGct, callbacks.setGct)
        override fun unregisterGroundContactTimeSensor() = unregisterSensor(callbacks.getGct, callbacks.setGct)
        override fun applyOutputsSynchronized(action: () -> Unit) = synchronized(device) { action() }

        private fun ensureSensor(
            type: SensorType,
            getter: () -> MySensor<Double>?,
            setter: (MySensor<Double>?) -> Unit
        ): MySensor<Double> = getter() ?: MySensor<Double>(device, type).also {
            setter(it)
            callbacks.addAndRegister(it)
        }

        private fun unregisterSensor(
            getter: () -> MySensor<Double>?,
            setter: (MySensor<Double>?) -> Unit
        ) {
            val sensor = getter() ?: return
            AttFusedDeviceHardwareHelper.deactivateAndUnregister(
                listOf(sensor), sensorManagerProvider(), callbacks.removeSensor
            )
            setter(null)
            callbacks.notifyChanged()
        }
    }
}
