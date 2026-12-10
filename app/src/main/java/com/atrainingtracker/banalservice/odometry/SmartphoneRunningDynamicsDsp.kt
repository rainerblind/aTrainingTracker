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

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure stateless DSP math helpers & rolling-window primitives for [SmartphoneRunningDynamicsEstimator]
 * (`ATT-9970`, `REQ-FIL-067`). Zero Android imports, zero hotpath heap allocations.
 */
internal object SmartphoneRunningDynamicsDsp {
    const val FS_100_HZ = 100.0
    const val GRID_STEP_MS = 10L
    const val GRID_DT_SEC = 0.01
    const val MAX_ALLOWED_DT_MS = 25.0 // >= 40 Hz minimum input rate
    const val MAX_GAP_MS = 500.0
    const val DT_EMA_KEEP = 0.92
    const val DT_EMA_ALPHA = 0.08
    const val STANDSTILL_TIMEOUT_MS = 2_500L
    const val ROTVEC_STALENESS_MS = 2_000L

    const val MIN_ROTVEC_VALUES = 3
    const val FULL_ROTVEC_VALUES = 4
    const val ROTVEC_W_INDEX = 3
    const val MIN_QUAT_NORM_SQ = 1e-12
    const val HALF = 0.5

    const val GRAVITY_LPF_HZ = 0.25
    val GRAVITY_LPF_ALPHA_100HZ = 1.0 - exp(-2.0 * PI * GRAVITY_LPF_HZ * GRID_DT_SEC)
    const val GRAVITY_MPS2 = 9.80665
    const val MIN_GRAVITY_MPS2 = 3.0
    const val MIN_ROTVEC_LPF_NORM = 0.3
    const val ROTVEC_ALIGN_ENTER_COS = 0.95
    const val ROTVEC_ALIGN_EXIT_COS = 0.92
    const val ROTVEC_DC_ENTER_REL_ERR = 0.15
    const val ROTVEC_DC_EXIT_REL_ERR = 0.18
    const val VO_HARMONIC_EXCESS_THRESHOLD = 0.60
    const val VO_WHIP_DAMPING_GAIN = 0.90
    const val VO_F1_RMS_FLOOR_MPS2 = 1.0
    const val SQRT2 = 1.4142135623730951
    const val TWO_PI = 2.0 * PI
    const val CM_PER_METER = 100.0
    const val MILLIS_PER_SEC = 1000.0
    const val MILLIS_PER_MINUTE = 60_000.0

    const val HISTORY_CAPACITY = 300 // 3.0 s at 100 Hz
    const val MAX_STEP_SAMPLES = 96  // > 0.90 s at 100 Hz
    const val LOOKAHEAD_MARGIN_SAMPLES = 4

    const val STEP_HPF_HZ = 1.2
    const val STEP_LPF_HZ = 4.0
    const val STANCE_LPF_HZ = 8.0
    const val ENVELOPE_DECAY_100HZ = 0.995
    const val MOTION_THRESHOLD_MPS2 = 1.2
    const val MIN_STEP_PEAK_MPS2 = 1.2
    const val STEP_PEAK_RATIO = 0.35
    const val MIN_STEP_INTERVAL_MS = 240L
    const val MAX_STEP_INTERVAL_MS = 900L
    const val TOE_OFF_LOOKAHEAD_MS = 220L

    const val MIN_STEP_SAMPLES = 15
    const val MIN_STEP_DURATION_SEC = 0.24
    const val MAX_STEP_DURATION_SEC = 0.90
    const val RAW_VO_SANITY_MIN_CM = 1.5
    const val RAW_VO_SANITY_MAX_CM = 20.0
    const val MIN_BOUNDED_VO_CM = 5.0
    const val MAX_BOUNDED_VO_CM = 13.0
    const val VO_ROUND_SCALE = 10.0

    const val WALKING_CADENCE_CUTOFF_SPM = 130.0
    const val MIN_HALF_SPAN_SAMPLES = 9
    const val MAX_HALF_SPAN_SAMPLES = 35
    const val MIN_BOUND_MARGIN = 4
    const val STANCE_PEAK_SEARCH_BACK_SAMPLES = 10
    const val STANCE_PEAK_SEARCH_FWD_SAMPLES = 4
    const val MIN_STANCE_AMPLITUDE_MPS2 = 6.0
    const val STANCE_BOUNDARY_FRACTION = 0.12
    const val MIN_VALID_GCT_MS = 140.0
    const val MAX_VALID_GCT_MS = 400.0
    const val SMOOTH_WINDOW_STEPS = 6

    /** Body-frame components of world +Z (row 2 of normalized quaternion rotation matrix). */
    fun quaternionWorldUpX(qx: Double, qy: Double, qz: Double, qw: Double): Double = 2.0 * (qx * qz - qw * qy)
    fun quaternionWorldUpY(qx: Double, qy: Double, qz: Double, qw: Double): Double = 2.0 * (qy * qz + qw * qx)
    fun quaternionWorldUpZ(qx: Double, qy: Double): Double = 1.0 - 2.0 * (qx * qx + qy * qy)

    /** Projects body-frame acceleration onto world +Z using normalized quaternion `(qx, qy, qz, qw)`. */
    @Suppress("LongParameterList")
    fun projectQuaternionWorldUp(
        ax: Double, ay: Double, az: Double, qx: Double, qy: Double, qz: Double, qw: Double
    ): Double = quaternionWorldUpX(qx, qy, qz, qw) * ax +
        quaternionWorldUpY(qx, qy, qz, qw) * ay + quaternionWorldUpZ(qx, qy) * az

    /** Schmitt-trigger alignment latch validating `0.25 Hz` `ROTVEC` world-up & DC vs 3D gravity (`REQ-FIL-079.1`). */
    @Suppress("LongParameterList", "ReturnCount")
    fun updateRotVecAlignmentLatch(
        currentlyAligned: Boolean,
        rotUpX: Double, rotUpY: Double, rotUpZ: Double,
        gx: Double, gy: Double, gz: Double, upDcMps2: Double
    ): Boolean {
        val gravMag = sqrt(gx * gx + gy * gy + gz * gz)
        val rotUpNorm = sqrt(rotUpX * rotUpX + rotUpY * rotUpY + rotUpZ * rotUpZ)
        val gravOk = gravMag.isFinite() && gravMag >= MIN_GRAVITY_MPS2
        val rotOk = rotUpNorm.isFinite() && rotUpNorm >= MIN_ROTVEC_LPF_NORM
        if (!gravOk || !rotOk || !upDcMps2.isFinite()) return false
        val cosAlign = (rotUpX * gx + rotUpY * gy + rotUpZ * gz) / (rotUpNorm * gravMag)
        val relDcErr = abs(upDcMps2 - gravMag) / gravMag
        if (!cosAlign.isFinite() || !relDcErr.isFinite()) return false
        return if (currentlyAligned) {
            cosAlign >= ROTVEC_ALIGN_EXIT_COS && relDcErr <= ROTVEC_DC_EXIT_REL_ERR
        } else {
            cosAlign >= ROTVEC_ALIGN_ENTER_COS && relDcErr <= ROTVEC_DC_ENTER_REL_ERR
        }
    }

    /** Damps higher-harmonic elastic belt whip using exact single-period `n = count - 1` DFT (`REQ-FIL-079.2`). */
    fun dampElasticBeltWhipVo(historyDynMps2: DoubleArray, startIdx: Int, count: Int, rawVoCm: Double): Double {
        val n = count - 1
        if (n < MIN_STEP_SAMPLES - 1) return rawVoCm
        var sumN = 0.0
        for (k in 0 until n) sumN += historyDynMps2[(startIdx + k) % HISTORY_CAPACITY]
        val meanN = sumN / n
        var re = 0.0; var im = 0.0; var sumSq = 0.0
        val invN = 1.0 / n
        for (k in 0 until n) {
            val v = historyDynMps2[(startIdx + k) % HISTORY_CAPACITY] - meanN
            sumSq += v * v
            val angle = TWO_PI * k * invN
            re += v * cos(angle); im += v * sin(angle)
        }
        val rms = sqrt(sumSq * invN)
        val f1Rms = (2.0 * invN * sqrt(re * re + im * im)) / SQRT2
        val hiRatio = sqrt(max(0.0, rms * rms - f1Rms * f1Rms)) / max(VO_F1_RMS_FLOOR_MPS2, f1Rms)
        return if (!hiRatio.isFinite() || hiRatio <= VO_HARMONIC_EXCESS_THRESHOLD) rawVoCm
        else rawVoCm / (1.0 + VO_WHIP_DAMPING_GAIN * (hiRatio - VO_HARMONIC_EXCESS_THRESHOLD))
    }

    /** Projects body-frame acceleration onto a smoothed 3D gravity vector and removes `|g|`. */
    fun projectGravityFallback(ax: Double, ay: Double, az: Double, gx: Double, gy: Double, gz: Double): Double {
        val gravMag = sqrt(gx * gx + gy * gy + gz * gz)
        if (gravMag < MIN_GRAVITY_MPS2) return 0.0
        return (ax * gx + ay * gy + az * gz) / gravMag - gravMag
    }

    /**
     * Computes per-step Vertical Oscillation (`cm`) via zero-allocation detrended double integration
     * over `[startIdx..endIdx]` in the circular `historyDynMps2` / `historyTsMs` ring buffers.
     */
    @Suppress("LongParameterList", "ReturnCount")
    fun integrateVerticalOscillationCm(
        historyDynMps2: DoubleArray,
        historyTsMs: LongArray,
        scratchVel: DoubleArray,
        scratchPos: DoubleArray,
        totalPushed: Int,
        startIdx: Int,
        endIdx: Int
    ): Double? {
        val count = endIdx - startIdx + 1
        if (count < MIN_STEP_SAMPLES || count > MAX_STEP_SAMPLES || totalPushed - startIdx >= HISTORY_CAPACITY) {
            return null
        }
        val durationSec = (historyTsMs[endIdx % HISTORY_CAPACITY] -
            historyTsMs[startIdx % HISTORY_CAPACITY]) / MILLIS_PER_SEC
        if (durationSec !in MIN_STEP_DURATION_SEC..MAX_STEP_DURATION_SEC) return null
        val dt = durationSec / (count - 1)

        var sumA = 0.0
        for (k in 0 until count) sumA += historyDynMps2[(startIdx + k) % HISTORY_CAPACITY]
        val meanA = sumA / count

        scratchVel[0] = 0.0
        for (k in 1 until count) {
            val aPrev = historyDynMps2[(startIdx + k - 1) % HISTORY_CAPACITY] - meanA
            val aCurr = historyDynMps2[(startIdx + k) % HISTORY_CAPACITY] - meanA
            scratchVel[k] = scratchVel[k - 1] + HALF * (aPrev + aCurr) * dt
        }
        detrendAndCenter(scratchVel, count)

        scratchPos[0] = 0.0
        for (k in 1 until count) {
            scratchPos[k] = scratchPos[k - 1] + HALF * (scratchVel[k - 1] + scratchVel[k]) * dt
        }
        val rawVoCm = detrendedRange(scratchPos, count) * CM_PER_METER
        if (!rawVoCm.isFinite() || rawVoCm !in RAW_VO_SANITY_MIN_CM..RAW_VO_SANITY_MAX_CM) return null
        val dampedVoCm = dampElasticBeltWhipVo(historyDynMps2, startIdx, count, rawVoCm)
        return dampedVoCm.takeIf { it.isFinite() && it in RAW_VO_SANITY_MIN_CM..RAW_VO_SANITY_MAX_CM }
    }

    /**
     * Computes single-step Ground Contact Time (`ms`) from the `8.0 Hz` low-pass filtered stance
     * waveform using local peak search and `0.12` relative floor boundary sub-sample interpolation.
     */
    @Suppress("ReturnCount")
    fun detectStanceDurationMs(
        historyStanceMps2: DoubleArray,
        historyTsMs: LongArray,
        totalPushed: Int,
        bpPeakIdx: Int,
        approxStepSamples: Int
    ): Double? {
        val halfSpan = (approxStepSamples / 2).coerceIn(MIN_HALF_SPAN_SAMPLES, MAX_HALF_SPAN_SAMPLES)
        val oldestValid = max(0, totalPushed - HISTORY_CAPACITY + 2)
        val leftBound = max(oldestValid, bpPeakIdx - halfSpan)
        val rightBound = min(totalPushed - 2, bpPeakIdx + halfSpan)
        if (bpPeakIdx - leftBound < MIN_BOUND_MARGIN || rightBound - bpPeakIdx < MIN_BOUND_MARGIN) return null

        val peakIdx = findLocalStancePeakIdx(historyStanceMps2, bpPeakIdx, leftBound, rightBound)
        if (peakIdx <= leftBound || peakIdx >= rightBound) return null

        val aPeak = historyStanceMps2[peakIdx % HISTORY_CAPACITY]
        val leftMin = minStanceInRange(historyStanceMps2, leftBound, peakIdx - 1)
        val rightMin = minStanceInRange(historyStanceMps2, peakIdx + 1, rightBound)
        val floor = HALF * (leftMin + rightMin)
        val amplitude = aPeak - floor
        if (!amplitude.isFinite() || amplitude < MIN_STANCE_AMPLITUDE_MPS2) return null

        val threshold = floor + STANCE_BOUNDARY_FRACTION * amplitude
        val tIc = findLeftCrossingMs(historyStanceMps2, historyTsMs, peakIdx, leftBound, threshold)
        val tTo = findRightCrossingMs(historyStanceMps2, historyTsMs, peakIdx, rightBound, threshold)
        val rawGctMs = tTo - tIc
        return if (rawGctMs.isFinite() && rawGctMs in MIN_VALID_GCT_MS..MAX_VALID_GCT_MS) rawGctMs else null
    }

    private fun detrendAndCenter(buf: DoubleArray, count: Int) {
        val slope = (buf[count - 1] - buf[0]) / (count - 1)
        val first = buf[0]
        var sum = 0.0
        for (k in 0 until count) {
            buf[k] -= first + slope * k
            sum += buf[k]
        }
        val mean = sum / count
        for (k in 0 until count) buf[k] -= mean
    }

    private fun detrendedRange(buf: DoubleArray, count: Int): Double {
        val slope = (buf[count - 1] - buf[0]) / (count - 1)
        val first = buf[0]
        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        for (k in 0 until count) {
            val v = buf[k] - (first + slope * k)
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
        return maxVal - minVal
    }

    private fun findLocalStancePeakIdx(
        stance: DoubleArray,
        bpPeakIdx: Int,
        leftBound: Int,
        rightBound: Int
    ): Int {
        val searchLeft = max(leftBound, bpPeakIdx - STANCE_PEAK_SEARCH_BACK_SAMPLES)
        val searchRight = min(rightBound, bpPeakIdx + STANCE_PEAK_SEARCH_FWD_SAMPLES)
        var peakIdx = bpPeakIdx
        var aPeak = stance[bpPeakIdx % HISTORY_CAPACITY]
        for (i in searchLeft..searchRight) {
            val v = stance[i % HISTORY_CAPACITY]
            if (v > aPeak) {
                aPeak = v
                peakIdx = i
            }
        }
        return peakIdx
    }

    private fun minStanceInRange(stance: DoubleArray, fromIdx: Int, toIdx: Int): Double {
        var minVal = Double.POSITIVE_INFINITY
        for (i in fromIdx..toIdx) {
            val v = stance[i % HISTORY_CAPACITY]
            if (v < minVal) minVal = v
        }
        return minVal
    }

    private fun findLeftCrossingMs(
        stance: DoubleArray,
        tsMs: LongArray,
        peakIdx: Int,
        leftBound: Int,
        threshold: Double
    ): Double {
        var icIdx = peakIdx
        for (i in peakIdx downTo leftBound + 1) {
            icIdx = i
            if (stance[i % HISTORY_CAPACITY] <= threshold) break
        }
        val baseTs = tsMs[icIdx % HISTORY_CAPACITY].toDouble()
        if (icIdx < peakIdx) {
            val lowVal = stance[icIdx % HISTORY_CAPACITY]
            val highVal = stance[(icIdx + 1) % HISTORY_CAPACITY]
            if (highVal > lowVal) {
                val frac = ((threshold - lowVal) / (highVal - lowVal)).coerceIn(0.0, 1.0)
                val nextTs = tsMs[(icIdx + 1) % HISTORY_CAPACITY].toDouble()
                return baseTs + frac * (nextTs - baseTs)
            }
        }
        return baseTs
    }

    private fun findRightCrossingMs(
        stance: DoubleArray,
        tsMs: LongArray,
        peakIdx: Int,
        rightBound: Int,
        threshold: Double
    ): Double {
        var toIdx = peakIdx
        for (i in peakIdx until rightBound) {
            toIdx = i
            if (stance[i % HISTORY_CAPACITY] <= threshold) break
        }
        val baseTs = tsMs[toIdx % HISTORY_CAPACITY].toDouble()
        if (toIdx > peakIdx) {
            val lowVal = stance[toIdx % HISTORY_CAPACITY]
            val highVal = stance[(toIdx - 1) % HISTORY_CAPACITY]
            if (highVal > lowVal) {
                val frac = ((threshold - lowVal) / (highVal - lowVal)).coerceIn(0.0, 1.0)
                val prevTs = tsMs[(toIdx - 1) % HISTORY_CAPACITY].toDouble()
                return baseTs - frac * (baseTs - prevTs)
            }
        }
        return baseTs
    }
}

/** Fixed-capacity zero-allocation rolling mean buffer for multi-step output smoothing. */
internal class FixedRollingMean(capacity: Int) {
    private val values = DoubleArray(capacity)
    private var head = 0
    private var count = 0

    fun pushAndAverage(value: Double): Double {
        values[head] = value
        head = (head + 1) % values.size
        if (count < values.size) count++
        var sum = 0.0
        for (i in 0 until count) sum += values[i]
        return sum / count
    }

    fun clear() {
        head = 0
        count = 0
    }
}
