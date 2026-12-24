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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.atrainingtracker.trainingtracker.TrackingMode
import com.polar.androidcommunications.api.ble.model.gatt.client.pmd.PmdMeasurementType
import com.polar.sdk.api.model.PolarAccelerometerData
import com.polar.sdk.api.model.PolarGyroData

/**
 * Immutable PMD stream eligibility policy for [PolarOnlineStreamingBridge], decoupling Verity
 * Sense resting optical `PPI` streaming from `ACC`/`GYRO` live IMU streaming (`REQ-SET-155.3`,
 * `REQ-HRV-051.2`, `REQ-SET-126.1`, `ATT-10903`).
 */
internal data class PolarBridgeStreamConfig(
    val liveImuEnabled: Boolean = true,
    val ppiEnabled: Boolean = true
) {
    /** True iff PMD `ACC` streaming and H10/Verity IMU running-cadence/dynamics are permitted. */
    fun shouldStartAcc(): Boolean = liveImuEnabled

    /** True iff PMD `GYRO` streaming is permitted (Verity Sense + live IMU opt-in). */
    fun shouldStartGyro(isVeritySense: Boolean): Boolean = liveImuEnabled && isVeritySense

    /** True iff optical `PPI` streaming is opted in for a Verity Sense device (never H10). */
    fun shouldStartPpi(isVeritySense: Boolean): Boolean = isVeritySense && ppiEnabled

    /** True iff optical `PPI` should actively stream under the current [mode] (`REQ-SET-126.1`). */
    fun shouldStreamPpi(isVeritySense: Boolean, mode: TrackingMode): Boolean =
        shouldStartPpi(isVeritySense) && PolarHrStreamHealthMonitor.shouldStreamVerityPpi(true, mode)

    /** True iff IMU-derived `CADENCE`/`STRIDES`/running-dynamics sensors may register in `RUN`. */
    fun shouldRegisterImuCadence(): Boolean = liveImuEnabled

    /** True iff this bridge's immutable configuration matches [liveImuEnabled] and [ppiEnabled]. */
    fun matches(liveImuEnabled: Boolean, ppiEnabled: Boolean): Boolean =
        this.liveImuEnabled == liveImuEnabled && this.ppiEnabled == ppiEnabled

    /** Returns only the PMD measurement types enabled on this bridge for shutdown stop commands. */
    fun stopTypesOnShutdown(isVeritySense: Boolean): List<PmdMeasurementType> = buildList {
        if (shouldStartAcc()) add(PmdMeasurementType.ACC)
        if (shouldStartGyro(isVeritySense)) add(PmdMeasurementType.GYRO)
        if (shouldStartPpi(isVeritySense)) add(PmdMeasurementType.PPI)
    }
}

/**
 * Thread-safe cadence and H10 running-dynamics estimator holder extracted from
 * [PolarOnlineStreamingBridge] to keep the bridge well below its 1,500-LoC budget (`REQ-PRO-129.2`).
 */
internal class PolarBridgeCadenceController(
    private val onCadence: (Double) -> Unit,
    private val onStrideDelta: (Int) -> Unit,
    private val onVerticalOscillation: (Double?) -> Unit,
    private val onGroundContactTime: (Double?) -> Unit,
    private val onGroundContactBalance: (Double?) -> Unit
) {
    companion object {
        private const val NS_PER_MS = 1_000_000L
    }

    private val lock = Any()
    private var cadenceEstimator: PolarLiveRunningCadenceEstimator? = null
    private var cadenceEstimatorMode: PolarLiveRunningCadenceEstimator.Mode? = null
    private var lastEstimatorStrides = 0

    private val runningDynamicsEstimator: PolarH10RunningDynamicsEstimator by lazy {
        PolarH10RunningDynamicsEstimator(
            onVerticalOscillation = onVerticalOscillation,
            onGroundContactTime = onGroundContactTime,
            onGroundContactBalance = onGroundContactBalance
        )
    }

    private fun resolveEstimatorLocked(isVeritySense: Boolean): PolarLiveRunningCadenceEstimator {
        val desiredMode = if (isVeritySense) {
            PolarLiveRunningCadenceEstimator.Mode.VERITY_SENSE_ARM
        } else {
            PolarLiveRunningCadenceEstimator.Mode.H10_CHEST
        }
        val current = cadenceEstimator
        if (current != null && cadenceEstimatorMode == desiredMode) return current
        lastEstimatorStrides = 0
        return PolarLiveRunningCadenceEstimator(
            mode = desiredMode,
            onCadence = onCadence,
            onStride = { cumulative ->
                val delta = if (cumulative >= lastEstimatorStrides) cumulative - lastEstimatorStrides else cumulative
                lastEstimatorStrides = cumulative
                if (delta > 0) onStrideDelta(delta)
            }
        ).also {
            cadenceEstimator = it
            cadenceEstimatorMode = desiredMode
        }
    }

    fun processAccSamples(data: PolarAccelerometerData, isVeritySense: Boolean) {
        synchronized(lock) {
            val estimator = resolveEstimatorLocked(isVeritySense)
            for (sample in data.samples) {
                val timestampMs = if (sample.timeStamp > 0L) sample.timeStamp / NS_PER_MS else 0L
                estimator.onAccSample(sample.x, sample.y, sample.z, timestampMs)
                if (!isVeritySense) {
                    runningDynamicsEstimator.setCurrentCadenceStepsPerMin(estimator.latestCadenceStridesPerMin * 2.0)
                    runningDynamicsEstimator.onAccSample(sample.x, sample.y, sample.z, timestampMs)
                }
            }
        }
    }

    fun processGyroSamples(data: PolarGyroData) {
        synchronized(lock) {
            val estimator = resolveEstimatorLocked(isVeritySense = true)
            for (sample in data.samples) {
                val timestampMs = if (sample.timeStamp > 0L) sample.timeStamp / NS_PER_MS else 0L
                estimator.onGyroSample(sample.x, sample.y, sample.z, timestampMs)
            }
        }
    }

    fun resetRunningDynamics() = synchronized(lock) { runningDynamicsEstimator.reset() }

    fun resetAll() = synchronized(lock) {
        cadenceEstimator?.reset()
        lastEstimatorStrides = 0
        runningDynamicsEstimator.reset()
    }
}
