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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SmartphoneImuCadenceEstimator
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor

/**
 * Coordinates smartphone IMU cadence & stride estimation and dynamic `CADENCE`/`STRIDES`
 * sensor registration for [AttFusedDevice] and legacy [SpeedAndLocationDevice_ATTFused]
 * (`REQ-FIL-029`, `REQ-FIL-064.1`, `ATT-9859`).
 *
 * Lock discipline: [cadenceLock] is strictly a leaf lock; host registration callbacks always run
 * after releasing [cadenceLock].
 */
@Suppress("TooGenericExceptionCaught")
class AttFusedCadenceController(
    private val context: Context,
    private val host: CadenceSensorHost
) {
    /** Host adapter decoupling dynamic sensor registration from [MyDevice] inheritance. */
    interface CadenceSensorHost {
        val isShuttingDown: Boolean
        fun ensureCadenceSensorRegistered(): MySensor<Double>
        fun unregisterCadenceSensor()
        fun ensureStridesSensorRegistered(preservedTotal: Int?, lastEstimatorTotal: Int): MyIntegerAccumulatorSensor
        fun unregisterStridesSensor(): Int?
        fun applyOutputsSynchronized(action: () -> Unit)
    }

    private val cadenceLock = Any()
    private var pendingCadenceChanged = false
    private var pendingCadenceValue: Double? = null
    private var pendingStrideChanged = false
    private var pendingCumulativeStrides = 0
    private var lastEstimatorTotalStrides = 0
    private var preservedStridesTotal = 0
    private var hasPreservedStridesTotal = false

    @Volatile
    var lastObservedSportHint: SportContextHint = SportContextHint.UNKNOWN
        private set

    @Volatile
    var explicitSportHintForTest: SportContextHint? = null

    val cadenceEstimator = SmartphoneImuCadenceEstimator(
        onCadence = { cadence ->
            pendingCadenceChanged = true
            pendingCadenceValue = cadence
        },
        onStride = { cumulativeStrides ->
            pendingStrideChanged = true
            pendingCumulativeStrides = cumulativeStrides
        }
    )

    companion object {
        private const val MIN_VECTOR_SIZE = 3
    }

    fun onAccelerometerSample(values: FloatArray, timestampMs: Long, mode: PhoneCarriageMode, isGlanceActive: Boolean) {
        if (values.size < MIN_VECTOR_SIZE) return
        val sportHint = resolveSportContextHint()
        val gyroEnabled = AttFusedPreferences.isEffectiveGyroActive(context)
        synchronized(cadenceLock) {
            cadenceEstimator.onAccSample(
                values[0].toDouble(), values[1].toDouble(), values[2].toDouble(),
                timestampMs, mode, sportHint, gyroEnabled, isGlanceActive
            )
        }
        flushOutputs()
    }

    fun onGyroSample(values: FloatArray, timestampMs: Long, mode: PhoneCarriageMode, isGlanceActive: Boolean) {
        if (values.size < MIN_VECTOR_SIZE) return
        val sportHint = resolveSportContextHint()
        synchronized(cadenceLock) {
            cadenceEstimator.onGyroSample(
                values[0].toDouble(), values[1].toDouble(), values[2].toDouble(),
                timestampMs, mode, sportHint, isGlanceActive
            )
        }
        flushOutputs()
    }

    fun onStepDetected(timestampMs: Long, mode: PhoneCarriageMode, isGlanceActive: Boolean) {
        val sportHint = resolveSportContextHint()
        synchronized(cadenceLock) {
            cadenceEstimator.onStepDetected(timestampMs, mode, sportHint, isGlanceActive)
        }
        flushOutputs()
    }

    fun onCarriageModeChanged(mode: PhoneCarriageMode, sportHint: SportContextHint, timestampMs: Long) {
        synchronized(cadenceLock) { cadenceEstimator.onModeOrSportChanged(mode, sportHint, timestampMs) }
        if (!isStridesAllowed(sportHint)) host.applyOutputsSynchronized { unregisterStridesAndPreserveLocked() }
        flushOutputs()
    }

    fun handleSportTypeChanged(mode: PhoneCarriageMode, timestampMs: Long) {
        val sportHint = resolveSportContextHint()
        lastObservedSportHint = sportHint
        synchronized(cadenceLock) { cadenceEstimator.onModeOrSportChanged(mode, sportHint, timestampMs) }
        if (!isStridesAllowed(sportHint)) host.applyOutputsSynchronized { unregisterStridesAndPreserveLocked() }
        flushOutputs()
    }

    fun resolveCarriageSportContextHint(): SportContextHint = explicitSportHintForTest ?: try {
        val auth = (context as? BANALService)?.authoritativeBSportType
            ?: BANALService.getAuthoritativeActiveBSportType()
        SportContextHint.fromBSportType(auth)
    } catch (_: Throwable) {
        SportContextHint.UNKNOWN
    }

    fun resolveSportContextHint(): SportContextHint = explicitSportHintForTest ?: try {
        val active = resolveActiveBSportType()
        if (active == BSportType.UNKNOWN && isUserSportLocked()) {
            SportContextHint.OTHER
        } else {
            SportContextHint.fromBSportType(active)
        }
    } catch (_: Throwable) {
        SportContextHint.UNKNOWN
    }

    fun reset(clearSensors: Boolean = true) {
        lastObservedSportHint = SportContextHint.UNKNOWN
        synchronized(cadenceLock) {
            cadenceEstimator.reset()
            pendingCadenceChanged = false
            pendingCadenceValue = null
            pendingStrideChanged = false
            pendingCumulativeStrides = 0
        }
        if (clearSensors) {
            host.applyOutputsSynchronized {
                host.unregisterCadenceSensor()
                host.unregisterStridesSensor()
                lastEstimatorTotalStrides = 0
                preservedStridesTotal = 0
                hasPreservedStridesTotal = false
            }
        }
    }

    fun unregisterAllSensors() {
        host.applyOutputsSynchronized {
            host.unregisterCadenceSensor()
            unregisterStridesAndPreserveLocked()
        }
    }

    private fun flushOutputs() {
        var hasCadence = false
        var cadenceVal: Double? = null
        var hasStride = false
        var strideTotal = 0
        synchronized(cadenceLock) {
            if (pendingCadenceChanged) {
                hasCadence = true
                cadenceVal = pendingCadenceValue
                pendingCadenceChanged = false
            }
            if (pendingStrideChanged) {
                hasStride = true
                strideTotal = pendingCumulativeStrides
                pendingStrideChanged = false
            }
        }
        if (!hasCadence && !hasStride) return
        host.applyOutputsSynchronized { applyOutputsLocked(hasCadence, cadenceVal, hasStride, strideTotal) }
    }

    private fun applyOutputsLocked(hasCadence: Boolean, cadenceVal: Double?, hasStride: Boolean, strideTotal: Int) {
        if (host.isShuttingDown) {
            host.unregisterCadenceSensor()
            unregisterStridesAndPreserveLocked()
            return
        }
        val stridesAllowed = isStridesAllowed(resolveSportContextHint())
        if (!stridesAllowed) unregisterStridesAndPreserveLocked()
        if (hasCadence) {
            if (cadenceVal == null) {
                host.unregisterCadenceSensor()
                unregisterStridesAndPreserveLocked()
            } else {
                host.ensureCadenceSensorRegistered().newValue(cadenceVal)
                if (stridesAllowed) ensureStridesRegisteredLocked()
            }
        }
        if (hasStride) {
            val emitStride = stridesAllowed && !(hasCadence && cadenceVal == null)
            if (emitStride) {
                val strideSensor = ensureStridesRegisteredLocked()
                if (strideTotal < lastEstimatorTotalStrides) {
                    lastEstimatorTotalStrides = 0
                    strideSensor.accumulate(0)
                }
                lastEstimatorTotalStrides = strideTotal
                strideSensor.accumulate(strideTotal)
            } else {
                lastEstimatorTotalStrides = strideTotal
            }
        }
    }

    private fun ensureStridesRegisteredLocked(): MyIntegerAccumulatorSensor {
        val preserved = if (hasPreservedStridesTotal) preservedStridesTotal else null
        return host.ensureStridesSensorRegistered(preserved, lastEstimatorTotalStrides)
    }

    private fun unregisterStridesAndPreserveLocked() {
        host.unregisterStridesSensor()?.let {
            preservedStridesTotal = it
            hasPreservedStridesTotal = true
        }
    }

    private fun isStridesAllowed(sportHint: SportContextHint): Boolean =
        sportHint == SportContextHint.RUNNING ||
            (sportHint == SportContextHint.UNKNOWN && cadenceEstimator.isRunningOrWalkingActive)

    private fun isUserSportLocked(): Boolean = try {
        (context as? BANALService)?.isUserSportLocked ?: BANALService.isActiveUserSportLocked()
    } catch (_: Throwable) {
        false
    }

    internal fun resolveActiveBSportType(): BSportType {
        val testHint = explicitSportHintForTest
        if (testHint != null) {
            return when (testHint) {
                SportContextHint.RUNNING -> BSportType.RUN
                SportContextHint.CYCLING -> BSportType.BIKE
                SportContextHint.UNKNOWN, SportContextHint.OTHER -> BSportType.UNKNOWN
            }
        }
        return try {
            (context as? BANALService)?.effectiveBSportType ?: BANALService.getEffectiveActiveBSportType()
        } catch (_: Throwable) {
            BSportType.UNKNOWN
        }
    }
}
