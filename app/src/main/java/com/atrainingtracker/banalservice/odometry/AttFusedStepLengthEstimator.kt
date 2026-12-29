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

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath

/**
 * Pure-Kotlin, zero-allocation virtual `STEP_LENGTH` (`m`) and `VERTICAL_RATIO` (`%`) estimator
 * shared by live `ATT_FUSED` (`AttFusedStepLengthController`) and post-workout ERTS recomputation
 * (`ErtsRunningDynamicsRecomputer`) (`REQ-FIL-075.1`, `REQ-FIL-075.3`, `ATT-10011`, `ATT-10387`).
 *
 * Unit invariant: `SensorType.CADENCE` across `BANALService`, `SmartphoneImuCadenceEstimator`,
 * `PolarLiveRunningCadenceEstimator`, `ANTRunSpeedDevice`, `BTLERunSpeedDevice`, and
 * `WorkoutSamples.db` is canonical **strides/min** (`1 stride = 2 steps`), so:
 * - `stepsPerMin = cadenceStridesPerMin * 2.0` (`>= 130.0 spm <=> >= 65.0 strides/min`)
 * - `stepLengthM = speedMps / (stepsPerMin / 60.0) = (speedMps * 30.0) / cadenceStridesPerMin`
 */
class AttFusedStepLengthEstimator {

    /** Evaluated causal output for one tick (`null` indicates suppressed / non-running). */
    data class StepLengthEstimate(
        val stepLengthM: Double?,
        val verticalRatioPct: Double?
    )

    /** Batch ERTS output arrays aligned 1:1 with input sample rows. */
    data class BatchRecomputeResult(
        val stepLengthM: Array<Double?>,
        val verticalRatioPct: Array<Double?>
    )

    companion object {
        /** Conversion factor from canonical `SensorType.CADENCE` (`strides/min`) to `steps/min`. */
        const val STEPS_PER_STRIDE: Double = 2.0

        /** Minimum running step cadence (`steps/min`) required to emit virtual Step Length. */
        const val MIN_CADENCE_STEPS_PER_MIN: Double = 130.0

        /** Equivalent minimum canonical cadence (`strides/min = 130 / 2`) for `SensorType.CADENCE`. */
        const val MIN_CADENCE_STRIDES_PER_MIN: Double = MIN_CADENCE_STEPS_PER_MIN / STEPS_PER_STRIDE

        /** Minimum fused horizontal running speed (`m/s`) required to avoid low-speed singularities. */
        const val MIN_SPEED_MPS: Double = 1.0

        /** Plausible kinematic raw Step Length range (`[0.40, 2.50] m`). */
        const val MIN_STEP_LENGTH_M: Double = 0.40
        const val MAX_STEP_LENGTH_M: Double = 2.50

        /** Causal moving-average smoothing window length (`3` samples, growing `1..3` on start). */
        const val SMOOTHING_WINDOW_SIZE: Int = 3

        private const val SECONDS_PER_MINUTE: Double = 60.0

        private val SUPPRESSED = StepLengthEstimate(stepLengthM = null, verticalRatioPct = null)

        /**
         * Computes unsmoothed kinematic step length (`m`) from horizontal [speedMps] and canonical
         * [cadenceStridesPerMin] (`strides/min`), returning `null` if any guard fails.
         */
        @JvmStatic
        fun computeRawStepLengthM(speedMps: Double?, cadenceStridesPerMin: Double?): Double? {
            val s = speedMps ?: Double.NaN
            val c = cadenceStridesPerMin ?: Double.NaN
            val speedOk = s.isFinite() && s >= MIN_SPEED_MPS
            val cadOk = c.isFinite() && c >= MIN_CADENCE_STRIDES_PER_MIN
            if (!speedOk || !cadOk) return null
            val stepsPerSec = (c * STEPS_PER_STRIDE) / SECONDS_PER_MINUTE
            val rawStepM = s / stepsPerSec
            return rawStepM.takeIf { it.isFinite() && it in MIN_STEP_LENGTH_M..MAX_STEP_LENGTH_M }
        }

        /**
         * Stateless causal batch recomputation shared with `ErtsRunningDynamicsRecomputer`,
         * resetting the 3-sample ring immediately at every pause boundary or non-qualifying row.
         */
        @JvmStatic
        fun recomputeBatch(
            sportType: BSportType,
            speedsMps: DoubleArray,
            cadencesStridesPerMin: Array<Double?>,
            verticalOscillationsCm: Array<Double?>,
            stationaryMask: BooleanArray,
            pauseBoundaryMask: BooleanArray
        ): BatchRecomputeResult {
            val n = speedsMps.size
            val outSl = arrayOfNulls<Double>(n)
            val outVr = arrayOfNulls<Double>(n)
            if (sportType != BSportType.RUN || n == 0) {
                return BatchRecomputeResult(outSl, outVr)
            }
            val estimator = AttFusedStepLengthEstimator()
            for (i in 0 until n) {
                if (i < pauseBoundaryMask.size && pauseBoundaryMask[i]) {
                    estimator.reset()
                }
                val isStationary = i < stationaryMask.size && stationaryMask[i]
                val est = estimator.evaluate(
                    sportType = sportType,
                    isStationary = isStationary,
                    speedMps = speedsMps[i],
                    cadenceStridesPerMin = cadencesStridesPerMin.getOrNull(i),
                    verticalOscillationCm = verticalOscillationsCm.getOrNull(i)
                )
                outSl[i] = est.stepLengthM
                outVr[i] = est.verticalRatioPct
            }
            return BatchRecomputeResult(outSl, outVr)
        }
    }

    private val ring = DoubleArray(SMOOTHING_WINDOW_SIZE)
    private var ringHead = 0
    private var ringCount = 0

    /**
     * Evaluates one causal tick of virtual `STEP_LENGTH` (`m`) and `VERTICAL_RATIO` (`%`).
     * Resets the 3-sample smoothing ring immediately whenever any guard fails.
     */
    fun evaluate(
        sportType: BSportType,
        isStationary: Boolean,
        speedMps: Double?,
        cadenceStridesPerMin: Double?,
        verticalOscillationCm: Double?
    ): StepLengthEstimate {
        val rawStepM = if (sportType == BSportType.RUN && !isStationary) {
            computeRawStepLengthM(speedMps, cadenceStridesPerMin)
        } else {
            null
        }
        if (rawStepM == null) {
            reset()
            return SUPPRESSED
        }
        ring[ringHead] = rawStepM
        ringHead = (ringHead + 1) % SMOOTHING_WINDOW_SIZE
        if (ringCount < SMOOTHING_WINDOW_SIZE) {
            ringCount++
        }
        var sum = 0.0
        for (i in 0 until ringCount) {
            sum += ring[i]
        }
        val smoothedStepM = sum / ringCount
        val vrPct = RunningDynamicsMath.deriveVerticalRatioPct(verticalOscillationCm, smoothedStepM)
        return StepLengthEstimate(stepLengthM = smoothedStepM, verticalRatioPct = vrPct)
    }

    /** Clears the 3-sample smoothing buffer immediately. */
    fun reset() {
        ringHead = 0
        ringCount = 0
    }
}
