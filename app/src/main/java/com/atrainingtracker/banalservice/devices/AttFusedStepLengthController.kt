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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.odometry.AttFusedStepLengthEstimator
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.ProxySensor
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType

/**
 * Coordinates lowest-priority virtual `STEP_LENGTH` (`m`) and `VERTICAL_RATIO` (`%`) derivation
 * and Rule-52 dynamic sensor registration for [AttFusedDevice] and legacy
 * [SpeedAndLocationDevice_ATTFused] (`REQ-FIL-075.1`, `ATT-10011`).
 *
 * Lock discipline: [slLock] is strictly a leaf lock; all [MySensorManager] reads occur BEFORE
 * acquiring [slLock], and all [MySensor] registrations, value updates, and unregistrations execute
 * strictly AFTER releasing [slLock] via [StepLengthSensorHost.applyOutputsSynchronized].
 */
class AttFusedStepLengthController(
    private val host: StepLengthSensorHost
) {
    /** Host adapter decoupling dynamic `STEP_LENGTH`/`VERTICAL_RATIO` sensors from [MyDevice]. */
    interface StepLengthSensorHost {
        val isShuttingDown: Boolean
        fun readBestCadenceStridesPerMin(): Double?
        fun readBestVerticalOscillationCm(): Double?
        fun readHigherPriorityStepLengthM(): Double? = null
        fun ensureStepLengthSensorRegistered(): MySensor<Double>
        fun unregisterStepLengthSensor()
        fun ensureVerticalRatioSensorRegistered(): MySensor<Double>
        fun unregisterVerticalRatioSensor()
        fun applyOutputsSynchronized(action: () -> Unit)
    }

    private val slLock = Any()
    private val estimator = AttFusedStepLengthEstimator()

    /**
     * Evaluates virtual `STEP_LENGTH` & `VERTICAL_RATIO` from authoritative post-`onNewLocation`
     * speed and stationary state, updating or unregistering sensors lazily per Rule 52.
     */
    fun onLocationSpeedSample(
        speedMps: Double,
        isStationary: Boolean,
        sportType: BSportType
    ) {
        if (host.isShuttingDown) {
            reset(clearSensors = true)
            return
        }
        val cadenceStridesPerMin = host.readBestCadenceStridesPerMin()
        val verticalOscillationCm = host.readBestVerticalOscillationCm()
        val higherPrioritySlM = host.readHigherPriorityStepLengthM()
        val estimate = synchronized(slLock) {
            estimator.evaluate(sportType, isStationary, speedMps, cadenceStridesPerMin, verticalOscillationCm)
        }
        val vrStepLengthM = when {
            estimate.stepLengthM != null -> higherPrioritySlM ?: estimate.stepLengthM
            sportType == BSportType.RUN && !isStationary -> higherPrioritySlM
            else -> null
        }
        val vrPct = RunningDynamicsMath.deriveVerticalRatioPct(verticalOscillationCm, vrStepLengthM)
        applyEstimate(estimate.stepLengthM, vrPct)
    }

    /** Immediately clears smoothing state and unregisters virtual sensors on standstill/loss. */
    fun onStationaryOrSuppressed() {
        synchronized(slLock) { estimator.reset() }
        unregisterAllSensors()
    }

    /** Suppresses and unregisters virtual sensors immediately whenever sport leaves `RUN`. */
    fun onSportChanged(sportType: BSportType) {
        if (sportType != BSportType.RUN) {
            onStationaryOrSuppressed()
        }
    }

    /** Clears estimator state and optionally unregisters both virtual sensors. */
    fun reset(clearSensors: Boolean = true) {
        synchronized(slLock) { estimator.reset() }
        if (clearSensors) unregisterAllSensors()
    }

    /** Unregisters both virtual sensors without clearing estimator state. */
    fun unregisterAllSensors() {
        host.applyOutputsSynchronized {
            host.unregisterStepLengthSensor()
            host.unregisterVerticalRatioSensor()
        }
    }

    private fun applyEstimate(stepLengthM: Double?, verticalRatioPct: Double?) {
        host.applyOutputsSynchronized {
            if (host.isShuttingDown) {
                host.unregisterStepLengthSensor()
                host.unregisterVerticalRatioSensor()
                return@applyOutputsSynchronized
            }
            if (stepLengthM == null) {
                host.unregisterStepLengthSensor()
            } else {
                host.ensureStepLengthSensorRegistered().newValue(stepLengthM)
            }
            if (verticalRatioPct == null) {
                host.unregisterVerticalRatioSensor()
            } else {
                host.ensureVerticalRatioSensorRegistered().newValue(verticalRatioPct)
            }
        }
    }

    internal data class SensorCallbacks(
        val getStepLength: () -> MySensor<Double>?,
        val setStepLength: (MySensor<Double>?) -> Unit,
        val getVerticalRatio: () -> MySensor<Double>?,
        val setVerticalRatio: (MySensor<Double>?) -> Unit,
        val addAndRegister: (MySensor<*>) -> Unit,
        val removeSensor: (SensorType) -> Unit,
        val notifyChanged: () -> Unit
    )

    internal class SensorHostAdapter(
        private val device: MyDevice,
        private val sensorManagerProvider: () -> MySensorManager?,
        private val shutdownCheck: () -> Boolean,
        private val callbacks: SensorCallbacks
    ) : StepLengthSensorHost {
        override val isShuttingDown: Boolean get() = shutdownCheck()

        // Numeric coercion via Number.toDouble() supports both MySensor<Integer> (BTLERunSpeedDevice)
        // and MySensor<Double> (ANTRunSpeedDevice / Polar / ATT_FUSED).
        override fun readBestCadenceStridesPerMin(): Double? =
            (sensorManagerProvider()?.getSensor(SensorType.CADENCE)?.value as? Number)?.toDouble()

        override fun readBestVerticalOscillationCm(): Double? =
            (sensorManagerProvider()?.getSensor(SensorType.VERTICAL_OSCILLATION)?.value as? Number)?.toDouble()

        override fun readHigherPriorityStepLengthM(): Double? {
            val sensor = sensorManagerProvider()?.getSensor(SensorType.STEP_LENGTH)
            val unwrapped = (sensor as? ProxySensor<*>)?.sourceSensor ?: sensor ?: return null
            val isExternal = unwrapped.device !== device &&
                unwrapped.device?.deviceType?.canonical() != DeviceType.ATT_FUSED
            return if (isExternal) {
                (unwrapped.value as? Number)?.toDouble()?.takeIf(RunningDynamicsMath::isValidStepLengthM)
            } else null
        }

        override fun ensureStepLengthSensorRegistered(): MySensor<Double> =
            ensureSensor(SensorType.STEP_LENGTH, callbacks.getStepLength, callbacks.setStepLength)

        override fun unregisterStepLengthSensor() =
            unregisterSensor(callbacks.getStepLength, callbacks.setStepLength)

        override fun ensureVerticalRatioSensorRegistered(): MySensor<Double> =
            ensureSensor(SensorType.VERTICAL_RATIO, callbacks.getVerticalRatio, callbacks.setVerticalRatio)

        override fun unregisterVerticalRatioSensor() =
            unregisterSensor(callbacks.getVerticalRatio, callbacks.setVerticalRatio)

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
