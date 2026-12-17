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
import kotlin.math.atan2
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
    const val GYRO_STALENESS_MS = 500L
    const val HEADING_STALENESS_MS = 5_000L
    const val MIN_HEADING_SPEED_MPS = 1.2
    const val MIN_ROTVEC_DIFF_DT_SEC = 0.005
    const val MAX_ROTVEC_DIFF_DT_SEC = 0.10
    const val MIN_QUAT_DIFF_VEC_NORM = 1e-12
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
    const val VO_CARRIAGE_WHIP_DAMPING_GAIN = 0.94
    const val VO_PELVIS_TO_STERNUM_GAIN = 1.070
    const val CARRIAGE_HIRATIO_CLAMP_MAX = 1.35
    const val CARRIAGE_HIRATIO_EMA_MAX_STEPS = 150
    const val CARRIAGE_WHIP_ENTER_LOW = 0.72
    const val CARRIAGE_WHIP_ENTER_HIGH = 0.84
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
    const val STANCE_MID_FLANK_FRACTION = 0.30
    const val STANCE_PHYSICAL_FLOOR_FRACTION = 0.755
    const val STANCE_SUB_FREEFALL_WHIP_DAMPING = 0.62
    const val STANCE_MIN_FLOOR_MARGIN_FRACTION = 0.060
    const val STANCE_PEAK_CLEARANCE_MPS2 = 0.5
    const val STANCE_IMPULSE_FLIGHT_SCALE = 0.84
    const val STANCE_IMPULSE_WHIP_DIVISOR_EXCESS = 0.53
    const val STANCE_IMPULSE_GIBBS_GAIN = 0.80
    const val STANCE_IMPULSE_GIBBS_CAP_MPS2 = 1.0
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

    /** Projects **raw** body specific force `a` onto ENU `e_Left = (-sin(psi), cos(psi), 0)` (`REQ-FIL-080.1`). */
    @Suppress("LongParameterList")
    fun projectWorldLeftRawAcc(
        ax: Double, ay: Double, az: Double, qx: Double, qy: Double, qz: Double, qw: Double, headingRad: Double
    ): Double {
        val aE = (1.0 - 2.0 * (qy * qy + qz * qz)) * ax +
            2.0 * (qx * qy - qw * qz) * ay + 2.0 * (qx * qz + qw * qy) * az
        val aN = 2.0 * (qx * qy + qw * qz) * ax +
            (1.0 - 2.0 * (qx * qx + qz * qz)) * ay + 2.0 * (qy * qz - qw * qx) * az
        return -sin(headingRad) * aE + cos(headingRad) * aN
    }

    /** Short-arc finite-diff body `omega` (`rad/s`) from `q0 -> q1` (`dqW < 0 -> negate dq`, `REQ-FIL-080.1`). */
    @Suppress("LongParameterList")
    fun computeBodyAngularVelocity(
        x0: Double, y0: Double, z0: Double, w0: Double,
        x1: Double, y1: Double, z1: Double, w1: Double, dtSec: Double, outOmega: DoubleArray
    ): Boolean {
        if (!dtSec.isFinite() || dtSec < MIN_ROTVEC_DIFF_DT_SEC || dtSec > MAX_ROTVEC_DIFF_DT_SEC) return false
        var dx = w0 * x1 - x0 * w1 - y0 * z1 + z0 * y1
        var dy = w0 * y1 + x0 * z1 - y0 * w1 - z0 * x1
        var dz = w0 * z1 - x0 * y1 + y0 * x1 - z0 * w1
        var dw = w0 * w1 + x0 * x1 + y0 * y1 + z0 * z1
        if (dw < 0.0) { dx = -dx; dy = -dy; dz = -dz; dw = -dw }
        val vecNorm = sqrt(dx * dx + dy * dy + dz * dz)
        return when {
            !vecNorm.isFinite() || !dw.isFinite() -> false
            vecNorm <= MIN_QUAT_DIFF_VEC_NORM -> {
                outOmega[0] = 0.0; outOmega[1] = 0.0; outOmega[2] = 0.0; true
            }
            else -> {
                val s = (2.0 * atan2(vecNorm, dw)) / (dtSec * vecNorm)
                outOmega[0] = dx * s; outOmega[1] = dy * s; outOmega[2] = dz * s
                outOmega[0].isFinite() && outOmega[1].isFinite() && outOmega[2].isFinite()
            }
        }
    }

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

    /** Exact single-period (`n = count - 1`) higher-harmonic RMS ratio `hiRatio` (`REQ-FIL-079.2`). */
    fun computeStepHarmonicRatio(historyDynMps2: DoubleArray, startIdx: Int, count: Int): Double {
        val n = count - 1
        if (n < MIN_STEP_SAMPLES - 1) return Double.NaN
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
        return sqrt(max(0.0, rms * rms - f1Rms * f1Rms)) / max(VO_F1_RMS_FLOOR_MPS2, f1Rms)
    }

    /** Continuous `C^0` carriage-whip weight `[0.0, 1.0]` over `hiRatioEma in [0.72, 0.84]` (`REQ-FIL-079.2`). */
    fun computeWhipRegimeWeight(hiRatioEma: Double): Double = when {
        !hiRatioEma.isFinite() || hiRatioEma <= CARRIAGE_WHIP_ENTER_LOW -> 0.0
        hiRatioEma >= CARRIAGE_WHIP_ENTER_HIGH -> 1.0
        else -> (hiRatioEma - CARRIAGE_WHIP_ENTER_LOW) / (CARRIAGE_WHIP_ENTER_HIGH - CARRIAGE_WHIP_ENTER_LOW)
    }

    /** Blends rigid pelvis-to-sternum `+7.0%` calibration with loose-pocket harmonic whip damping (`REQ-FIL-079.2`). */
    fun calibrateWaistVoCm(rawVoCm: Double, stepHiRatio: Double, hiRatioEma: Double): Double {
        if (!rawVoCm.isFinite() || !stepHiRatio.isFinite()) return Double.NaN
        val w = computeWhipRegimeWeight(hiRatioEma)
        val excess = max(0.0, stepHiRatio - VO_HARMONIC_EXCESS_THRESHOLD)
        return (1.0 - w) * (rawVoCm * VO_PELVIS_TO_STERNUM_GAIN) +
            w * (rawVoCm / (1.0 + VO_CARRIAGE_WHIP_DAMPING_GAIN * excess))
    }

    /** Damps higher-harmonic elastic belt whip using exact single-period `n = count - 1` DFT (`REQ-FIL-079.2`). */
    fun dampElasticBeltWhipVo(historyDynMps2: DoubleArray, startIdx: Int, count: Int, rawVoCm: Double): Double {
        val hiRatio = computeStepHarmonicRatio(historyDynMps2, startIdx, count)
        return if (!hiRatio.isFinite() || hiRatio <= VO_HARMONIC_EXCESS_THRESHOLD) rawVoCm
        else rawVoCm / (1.0 + VO_WHIP_DAMPING_GAIN * (hiRatio - VO_HARMONIC_EXCESS_THRESHOLD))
    }

    /** Projects body-frame acceleration onto a smoothed 3D gravity vector and removes `|g|`. */
    fun projectGravityFallback(ax: Double, ay: Double, az: Double, gx: Double, gy: Double, gz: Double): Double {
        val gravMag = sqrt(gx * gx + gy * gy + gz * gz)
        if (gravMag < MIN_GRAVITY_MPS2) return 0.0
        return (ax * gx + ay * gy + az * gz) / gravMag - gravMag
    }

    /** Per-step Vertical Oscillation (`cm`) via zero-alloc detrended double integration over `[startIdx..endIdx]`. */
    @Suppress("LongParameterList", "ReturnCount")
    fun integrateVerticalOscillationCm(
        historyDynMps2: DoubleArray, historyTsMs: LongArray, scratchVel: DoubleArray, scratchPos: DoubleArray,
        totalPushed: Int, startIdx: Int, endIdx: Int, hiRatioEma: Double = Double.NaN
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
        for (k in 1 until count) scratchPos[k] = scratchPos[k - 1] + HALF * (scratchVel[k - 1] + scratchVel[k]) * dt
        val rawVoCm = detrendedRange(scratchPos, count) * CM_PER_METER
        if (!rawVoCm.isFinite() || rawVoCm !in RAW_VO_SANITY_MIN_CM..RAW_VO_SANITY_MAX_CM) return null
        val calibratedVoCm = if (hiRatioEma.isFinite()) {
            val stepHiRatio = computeStepHarmonicRatio(historyDynMps2, startIdx, count)
            if (stepHiRatio.isFinite()) calibrateWaistVoCm(rawVoCm, stepHiRatio, hiRatioEma) else rawVoCm
        } else {
            dampElasticBeltWhipVo(historyDynMps2, startIdx, count, rawVoCm)
        }
        return calibratedVoCm.takeIf { it.isFinite() && it in RAW_VO_SANITY_MIN_CM..RAW_VO_SANITY_MAX_CM }
    }

    /** Zero-allocation mutable holder populated by [detectStanceDuration] (`REQ-FIL-080.1`, `REQ-FIL-089.1`). */
    class StanceDetectionResult(
        var valid: Boolean = false, var gctMs: Double = 0.0,
        var icIdx: Int = -1, var peakIdx: Int = -1, var toIdx: Int = -1,
        var peakMps2: Double = 0.0, var amplitudeMps2: Double = 0.0, var midFlankGctMs: Double = Double.NaN
    ) {
        fun clear() {
            valid = false; gctMs = 0.0; icIdx = -1; peakIdx = -1; toIdx = -1
            peakMps2 = 0.0; amplitudeMps2 = 0.0; midFlankGctMs = Double.NaN
        }
    }

    /** Free-fall (`-g`) IC/TO threshold (`m/s^2`); returns `NaN` on invalid/inverted bounds (`REQ-FIL-087.1`). */
    fun computeStanceBoundaryThreshold(aPeak: Double, floor: Double): Double {
        val amplitude = aPeak - floor
        val inputsFinite = aPeak.isFinite() && floor.isFinite() && amplitude.isFinite()
        val minReachable = floor + STANCE_MIN_FLOOR_MARGIN_FRACTION * amplitude
        val maxReachable = aPeak - STANCE_PEAK_CLEARANCE_MPS2
        val boundsValid = inputsFinite && minReachable.isFinite() && maxReachable.isFinite()
        if (!boundsValid || minReachable > maxReachable) return Double.NaN
        val effFloor = if (floor >= -GRAVITY_MPS2) -GRAVITY_MPS2
        else -GRAVITY_MPS2 + (1.0 - STANCE_SUB_FREEFALL_WHIP_DAMPING) * (floor + GRAVITY_MPS2)
        return max(minReachable, min(STANCE_PHYSICAL_FLOOR_FRACTION * effFloor, maxReachable))
    }

    /** Cavagna positive-impulse GCT `T_step - (k / whipDiv) * I_+ / g_eff` (`ms`, `REQ-FIL-087.1`). */
    @Suppress("LongParameterList", "ReturnCount")
    fun computeImpulseFlightGctMs(
        stance: DoubleArray, peakIdx: Int, leftBound: Int, rightBound: Int,
        stepIntervalMs: Double, floor: Double, whipRegimeWeight: Double = 0.0
    ): Double {
        val valid = stepIntervalMs.isFinite() && floor.isFinite() && stepIntervalMs > 0.0
        if (!valid || leftBound < 0 || peakIdx !in leftBound..rightBound) return Double.NaN
        val impulseMps = integratePositiveStanceImpulse(stance, peakIdx, leftBound, rightBound)
        if (!impulseMps.isFinite()) return Double.NaN
        val w = if (whipRegimeWeight.isFinite()) whipRegimeWeight.coerceIn(0.0, 1.0) else 0.0
        val whipDiv = 1.0 + w * STANCE_IMPULSE_WHIP_DIVISOR_EXCESS
        val gibbs = min(STANCE_IMPULSE_GIBBS_CAP_MPS2, STANCE_IMPULSE_GIBBS_GAIN * max(0.0, -floor - GRAVITY_MPS2))
        val gEff = GRAVITY_MPS2 + (1.0 - w) * gibbs
        val gctMs = stepIntervalMs - (STANCE_IMPULSE_FLIGHT_SCALE / whipDiv) * MILLIS_PER_SEC * (impulseMps / gEff)
        return if (gctMs.isFinite()) gctMs else Double.NaN
    }

    private fun integratePositiveStanceImpulse(
        stance: DoubleArray, peakIdx: Int, leftBound: Int, rightBound: Int
    ): Double {
        if (!stance[peakIdx % HISTORY_CAPACITY].isFinite()) return Double.NaN
        var l = peakIdx; while (l > leftBound && stance[l % HISTORY_CAPACITY] > 0.0) l--
        var r = peakIdx; while (r < rightBound && stance[r % HISTORY_CAPACITY] > 0.0) r++
        var impulseMps = 0.0
        for (i in l until r) {
            val v0 = stance[i % HISTORY_CAPACITY]; val v1 = stance[(i + 1) % HISTORY_CAPACITY]
            if (!v0.isFinite() || !v1.isFinite()) { impulseMps = Double.NaN; break }
            impulseMps += HALF * (max(0.0, v0) + max(0.0, v1)) * GRID_DT_SEC
        }
        return impulseMps
    }

    /** Exact-period Cavagna impulse GCT (`ms`) & optional `0.12`-relative [outBalanceResult] (`REQ-FIL-087.1`). */
    @Suppress("LongParameterList", "ReturnCount")
    fun detectStanceDuration(
        historyStanceMps2: DoubleArray, historyTsMs: LongArray, totalPushed: Int,
        bpPeakIdx: Int, approxStepSamples: Int, outResult: StanceDetectionResult,
        outBalanceResult: StanceDetectionResult? = null,
        stepIntervalMs: Double = approxStepSamples * GRID_STEP_MS.toDouble(),
        whipRegimeWeight: Double = 0.0
    ): Boolean {
        outResult.clear(); outBalanceResult?.clear()
        val halfSpan = (approxStepSamples / 2).coerceIn(MIN_HALF_SPAN_SAMPLES, MAX_HALF_SPAN_SAMPLES)
        val leftBound = max(max(0, totalPushed - HISTORY_CAPACITY + 2), bpPeakIdx - halfSpan)
        val rightBound = min(totalPushed - 2, bpPeakIdx + halfSpan)
        if (bpPeakIdx - leftBound < MIN_BOUND_MARGIN || rightBound - bpPeakIdx < MIN_BOUND_MARGIN) return false
        val peakIdx = findLocalStancePeakIdx(historyStanceMps2, bpPeakIdx, leftBound, rightBound)
        if (peakIdx <= leftBound || peakIdx >= rightBound) return false
        val aPeak = historyStanceMps2[peakIdx % HISTORY_CAPACITY]
        val floor = HALF * (minStanceInRange(historyStanceMps2, leftBound, peakIdx - 1) +
            minStanceInRange(historyStanceMps2, peakIdx + 1, rightBound))
        val amplitude = aPeak - floor
        val inputsFinite = aPeak.isFinite() && floor.isFinite() && amplitude.isFinite()
        if (!inputsFinite || amplitude < MIN_STANCE_AMPLITUDE_MPS2) return false
        val thr = computeStanceBoundaryThreshold(aPeak, floor)
        val ok = populateCrossing(historyStanceMps2, historyTsMs, peakIdx, leftBound, rightBound, thr, outResult)
        if (!ok) return false
        val impGct = computeImpulseFlightGctMs(
            historyStanceMps2, peakIdx, leftBound, rightBound, stepIntervalMs, floor, whipRegimeWeight
        )
        if (!impGct.isFinite() || impGct !in MIN_VALID_GCT_MS..MAX_VALID_GCT_MS) { outResult.clear(); return false }
        outResult.gctMs = impGct
        val midThr = floor + STANCE_MID_FLANK_FRACTION * amplitude
        val midMs = computeMidFlankWidthMs(historyStanceMps2, historyTsMs, peakIdx, leftBound, rightBound, midThr)
        outResult.peakMps2 = aPeak; outResult.amplitudeMps2 = amplitude; outResult.midFlankGctMs = midMs
        outBalanceResult?.let {
            populateBalanceStanceResult(
                historyStanceMps2, historyTsMs, peakIdx, leftBound, rightBound, floor, aPeak, amplitude, midMs, it
            )
        }
        return true
    }

    @Suppress("LongParameterList")
    private fun populateBalanceStanceResult(
        stance: DoubleArray, tsMs: LongArray, peakIdx: Int, leftBound: Int, rightBound: Int,
        floor: Double, aPeak: Double, amplitude: Double, midFlankMs: Double, outBalance: StanceDetectionResult
    ) {
        val relThr = floor + STANCE_BOUNDARY_FRACTION * amplitude
        if (populateCrossing(stance, tsMs, peakIdx, leftBound, rightBound, relThr, outBalance)) {
            outBalance.peakMps2 = aPeak; outBalance.amplitudeMps2 = amplitude; outBalance.midFlankGctMs = midFlankMs
        }
    }

    @Suppress("LongParameterList")
    private fun computeMidFlankWidthMs(
        stance: DoubleArray, tsMs: LongArray, peakIdx: Int, leftBound: Int, rightBound: Int, threshold: Double
    ): Double {
        if (!threshold.isFinite()) return Double.NaN
        val icIdx = findLeftCrossingIdx(stance, peakIdx, leftBound, threshold)
        val toIdx = findRightCrossingIdx(stance, peakIdx, rightBound, threshold)
        val w = interpolateRightCrossingMs(stance, tsMs, peakIdx, toIdx, threshold) -
            interpolateLeftCrossingMs(stance, tsMs, peakIdx, icIdx, threshold)
        return if (w.isFinite() && w > 0.0) w else Double.NaN
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun populateCrossing(
        stance: DoubleArray, tsMs: LongArray, peakIdx: Int, leftBound: Int, rightBound: Int,
        threshold: Double, outResult: StanceDetectionResult
    ): Boolean {
        if (!threshold.isFinite()) return false
        val icIdx = findLeftCrossingIdx(stance, peakIdx, leftBound, threshold)
        val toIdx = findRightCrossingIdx(stance, peakIdx, rightBound, threshold)
        val gctMs = interpolateRightCrossingMs(stance, tsMs, peakIdx, toIdx, threshold) -
            interpolateLeftCrossingMs(stance, tsMs, peakIdx, icIdx, threshold)
        if (!gctMs.isFinite() || gctMs !in MIN_VALID_GCT_MS..MAX_VALID_GCT_MS) return false
        outResult.valid = true; outResult.gctMs = gctMs
        outResult.icIdx = icIdx; outResult.peakIdx = peakIdx; outResult.toIdx = toIdx
        return true
    }

    private fun detrendAndCenter(buf: DoubleArray, count: Int) {
        val slope = (buf[count - 1] - buf[0]) / (count - 1); val first = buf[0]; var sum = 0.0
        for (k in 0 until count) { buf[k] -= first + slope * k; sum += buf[k] }
        val mean = sum / count
        for (k in 0 until count) buf[k] -= mean
    }

    private fun detrendedRange(buf: DoubleArray, count: Int): Double {
        val slope = (buf[count - 1] - buf[0]) / (count - 1); val first = buf[0]
        var minVal = Double.POSITIVE_INFINITY; var maxVal = Double.NEGATIVE_INFINITY
        for (k in 0 until count) {
            val v = buf[k] - (first + slope * k)
            minVal = min(minVal, v); maxVal = max(maxVal, v)
        }
        return maxVal - minVal
    }

    private fun findLocalStancePeakIdx(stance: DoubleArray, bpPeakIdx: Int, leftBound: Int, rightBound: Int): Int {
        val searchLeft = max(leftBound, bpPeakIdx - STANCE_PEAK_SEARCH_BACK_SAMPLES)
        val searchRight = min(rightBound, bpPeakIdx + STANCE_PEAK_SEARCH_FWD_SAMPLES)
        var peakIdx = bpPeakIdx; var aPeak = stance[bpPeakIdx % HISTORY_CAPACITY]
        for (i in searchLeft..searchRight) {
            val v = stance[i % HISTORY_CAPACITY]
            if (v > aPeak) { aPeak = v; peakIdx = i }
        }
        return peakIdx
    }

    private fun minStanceInRange(stance: DoubleArray, fromIdx: Int, toIdx: Int): Double {
        var minVal = Double.POSITIVE_INFINITY
        for (i in fromIdx..toIdx) {
            val v = stance[i % HISTORY_CAPACITY]
            if (!v.isFinite()) return Double.NaN
            if (v < minVal) minVal = v
        }
        return minVal
    }

    private fun findLeftCrossingIdx(stance: DoubleArray, peakIdx: Int, leftBound: Int, threshold: Double): Int {
        var idx = peakIdx
        for (i in peakIdx downTo leftBound + 1) { idx = i; if (stance[i % HISTORY_CAPACITY] <= threshold) break }
        return idx
    }

    private fun interpolateLeftCrossingMs(
        stance: DoubleArray, tsMs: LongArray, peakIdx: Int, icIdx: Int, threshold: Double
    ): Double {
        val baseTs = tsMs[icIdx % HISTORY_CAPACITY].toDouble()
        if (icIdx < peakIdx) {
            val lo = stance[icIdx % HISTORY_CAPACITY]; val hi = stance[(icIdx + 1) % HISTORY_CAPACITY]
            if (hi > lo) {
                val frac = ((threshold - lo) / (hi - lo)).coerceIn(0.0, 1.0)
                return baseTs + frac * (tsMs[(icIdx + 1) % HISTORY_CAPACITY].toDouble() - baseTs)
            }
        }
        return baseTs
    }

    private fun findRightCrossingIdx(stance: DoubleArray, peakIdx: Int, rightBound: Int, threshold: Double): Int {
        var idx = peakIdx
        for (i in peakIdx until rightBound) { idx = i; if (stance[i % HISTORY_CAPACITY] <= threshold) break }
        return idx
    }

    private fun interpolateRightCrossingMs(
        stance: DoubleArray, tsMs: LongArray, peakIdx: Int, toIdx: Int, threshold: Double
    ): Double {
        val baseTs = tsMs[toIdx % HISTORY_CAPACITY].toDouble()
        if (toIdx > peakIdx) {
            val lo = stance[toIdx % HISTORY_CAPACITY]; val hi = stance[(toIdx - 1) % HISTORY_CAPACITY]
            if (hi > lo) {
                val frac = ((threshold - lo) / (hi - lo)).coerceIn(0.0, 1.0)
                return baseTs - frac * (baseTs - tsMs[(toIdx - 1) % HISTORY_CAPACITY].toDouble())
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
        values[head] = value; head = (head + 1) % values.size
        if (count < values.size) count++
        return currentMean()
    }
    fun currentMean(): Double {
        if (count == 0) return 0.0
        var sum = 0.0; for (i in 0 until count) sum += values[i]; return sum / count
    }
    fun clear() { head = 0; count = 0 }
}

/** Chronologically ordered zero-allocation circular buffer for rolling autocorrelation/correlation. */
internal class OrderedDoubleRing(private val capacity: Int) {
    private val buf = DoubleArray(capacity)
    private var head = 0
    var size = 0; private set
    fun push(value: Double) { buf[head] = value; head = (head + 1) % capacity; if (size < capacity) size++ }
    fun pushAndMean(value: Double): Double { push(value); return mean() }
    fun clear() { head = 0; size = 0 }
    fun getChronological(i: Int): Double = buf[((if (size < capacity) 0 else head) + i) % capacity]
    fun mean(): Double {
        if (size == 0) return 0.0
        var s = 0.0; for (i in 0 until size) s += getChronological(i); return s / size
    }
    fun centeredRms(): Double {
        if (size == 0) return 0.0
        val m = mean(); var sq = 0.0
        for (i in 0 until size) { val d = getChronological(i) - m; sq += d * d }
        return sqrt(sq / size)
    }
    fun lag1Autocorrelation(): Double {
        if (size < 2) return 0.0
        val m = mean(); var prev = getChronological(0) - m; var v = prev * prev; var c = 0.0
        for (i in 1 until size) { val cur = getChronological(i) - m; v += cur * cur; c += cur * prev; prev = cur }
        return if (v > MIN_VAR_EPS) c / v else 0.0
    }
    fun signAlternationFraction(): Double {
        if (size < 2) return 0.0
        var opp = 0; var prev = getChronological(0)
        for (i in 1 until size) {
            val cur = getChronological(i)
            if (cur * prev < 0.0) opp++
            prev = cur
        }
        return opp.toDouble() / (size - 1)
    }
    companion object {
        private const val MIN_VAR_EPS = 1e-9
        fun pearsonCorrelation(a: OrderedDoubleRing, b: OrderedDoubleRing): Double {
            val n = minOf(a.size, b.size); if (n < 2) return 0.0
            val ma = a.mean(); val mb = b.mean(); var sa = 0.0; var sb = 0.0; var sab = 0.0
            for (i in 0 until n) {
                val da = a.getChronological(i) - ma; val db = b.getChronological(i) - mb
                sa += da * da; sb += db * db; sab += da * db
            }
            val den = sqrt(sa * sb)
            return if (den > MIN_VAR_EPS) sab / den else 0.0
        }
    }
}
