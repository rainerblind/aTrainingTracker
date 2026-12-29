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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Zero-allocation SO(3)-invariant 3D sternum Ground Contact Balance (`%` Left share) tracker
 * for 200 Hz Polar H10 accelerometer streams (`ATT-10359`, `REQ-SET-149`).
 *
 * Pair-averages horizontal braking-to-propulsion vectors (`post - pre`) orthogonal to `e_Up` into
 * sagittal `e_Fwd`, derives anatomical Left as `e_Left = e_Up x e_Fwd` (tilt/inversion invariant),
 * classifies Left/Right via mediolateral dipole `ml = pre_ml - 0.5 * post_ml`, enforces sagittal
 * and lateral SNR/alternation hysteresis, and emits rolling `8`-stride-pair `GCT_L / (GCT_L + GCT_R)`.
 */
internal class PolarH10GroundContactBalanceTracker(
    private val historyDynXMps2: DoubleArray,
    private val historyDynYMps2: DoubleArray,
    private val historyDynZMps2: DoubleArray,
    private val historyCapacity: Int,
    private val gravityUnit: DoubleArray,
    private val onGroundContactBalance: (Double?) -> Unit
) {
    private val preHoriz = DoubleArray(VEC_LEN)
    private val postHoriz = DoubleArray(VEC_LEN)
    private val prevBp = DoubleArray(VEC_LEN)
    private var hasPrevBp = false
    private var fwdX = 0.0; private var fwdY = 0.0; private var fwdZ = 0.0; private var fwdSteps = 0

    private var lastStanceTsMs = 0L
    private var prevStepSide = SIDE_NONE
    private var prevStepMlFeat = 0.0; private var prevStepGctMs = 0.0
    private var mlAbsEma = 0.0; private var altConsistencyEma = 0.0
    private var hasAltSample = false; private var isLocked = false

    private val leftGctWindow = DoubleArray(BALANCE_STRIDE_WINDOW)
    private val rightGctWindow = DoubleArray(BALANCE_STRIDE_WINDOW)
    private var balHead = 0; private var balCount = 0

    /** Latest smoothed Left-foot ground contact share (`%` in `[35.0, 65.0]`), or `null` when suppressed. */
    var latestGroundContactBalancePct: Double? = null
        private set

    /** Ingests one validated running stance (`>= 130 spm`) with sub-sample-interpolated [gctMs]. */
    fun onStance(icIdx: Int, peakIdx: Int, toIdx: Int, stanceTsMs: Long, gctMs: Double, totalPushed: Int) {
        if (!isValidStanceInput(icIdx, peakIdx, toIdx, gctMs, totalPushed)) return
        // Break step pairing across missed steps / stumbles (> 900 ms) so same-side steps never pair-average.
        if (isStanceGapExceeded(stanceTsMs)) {
            hasPrevBp = false; prevBp.fill(0.0); clearPrevStep()
        }
        lastStanceTsMs = stanceTsMs

        val ux = gravityUnit[0]; val uy = gravityUnit[1]; val uz = gravityUnit[2]
        computeHorizontalMean(icIdx, peakIdx - 1, ux, uy, uz, preHoriz)
        computeHorizontalMean(peakIdx, toIdx, ux, uy, uz, postHoriz)
        updateSagittalForwardAxis(ux, uy, uz)
        projectAndRecordMediolateralStep(ux, uy, uz, gctMs)
    }

    /** Clears all transient tracker state and emits `null` once if a balance value was active. */
    fun suppress() {
        val hadValue = latestGroundContactBalancePct != null
        hasPrevBp = false; prevBp.fill(0.0)
        fwdX = 0.0; fwdY = 0.0; fwdZ = 0.0; fwdSteps = 0
        lastStanceTsMs = 0L; clearPrevStep()
        mlAbsEma = 0.0; altConsistencyEma = 0.0; hasAltSample = false; isLocked = false
        clearBalanceWindows()
        if (hadValue) onGroundContactBalance(null)
    }

    private fun isValidStanceInput(icIdx: Int, peakIdx: Int, toIdx: Int, gctMs: Double, totalPushed: Int): Boolean {
        val ux = gravityUnit[0]; val uy = gravityUnit[1]; val uz = gravityUnit[2]
        return icIdx >= 0 && icIdx < peakIdx && peakIdx < toIdx &&
            totalPushed - icIdx < historyCapacity && gctMs.isFinite() && gctMs > 0.0 &&
            (ux * ux + uy * uy + uz * uz) >= MIN_GRAVITY_UNIT_NORM_SQ
    }

    private fun isStanceGapExceeded(stanceTsMs: Long): Boolean =
        lastStanceTsMs > 0L && (stanceTsMs <= lastStanceTsMs || stanceTsMs - lastStanceTsMs > MAX_STANCE_GAP_MS)

    private fun projectAndRecordMediolateralStep(ux: Double, uy: Double, uz: Double, gctMs: Double) {
        val fwdMag = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ)
        if (fwdSteps < MIN_SAGITTAL_STEPS || !fwdMag.isFinite() || fwdMag < MIN_SAGITTAL_AMP_MPS2) {
            clearPrevStep(); unlockAndEmitNullIfActive(); return
        }
        val fx = fwdX / fwdMag; val fy = fwdY / fwdMag; val fz = fwdZ / fwdMag
        val lxRaw = uy * fz - uz * fy; val lyRaw = uz * fx - ux * fz; val lzRaw = ux * fy - uy * fx
        val lMag = sqrt(lxRaw * lxRaw + lyRaw * lyRaw + lzRaw * lzRaw)
        if (!lMag.isFinite() || lMag < MIN_CROSS_NORM) {
            clearPrevStep(); unlockAndEmitNullIfActive(); return
        }
        val preMl = (preHoriz[0] * lxRaw + preHoriz[1] * lyRaw + preHoriz[2] * lzRaw) / lMag
        val postMl = (postHoriz[0] * lxRaw + postHoriz[1] * lyRaw + postHoriz[2] * lzRaw) / lMag
        recordMediolateralStep(preMl - POST_DIPOLE_WEIGHT * postMl, gctMs)
    }

    private fun computeHorizontalMean(
        startIdx: Int, endInclusiveIdx: Int, ux: Double, uy: Double, uz: Double, out: DoubleArray
    ) {
        var sx = 0.0; var sy = 0.0; var sz = 0.0
        val count = (endInclusiveIdx - startIdx + 1).coerceAtLeast(1)
        for (i in startIdx..endInclusiveIdx) {
            val slot = i % historyCapacity
            val dx = historyDynXMps2[slot]; val dy = historyDynYMps2[slot]; val dz = historyDynZMps2[slot]
            val dot = dx * ux + dy * uy + dz * uz
            sx += dx - dot * ux; sy += dy - dot * uy; sz += dz - dot * uz
        }
        out[0] = sx / count; out[1] = sy / count; out[2] = sz / count
    }

    private fun updateSagittalForwardAxis(ux: Double, uy: Double, uz: Double) {
        val bpX = postHoriz[0] - preHoriz[0]
        val bpY = postHoriz[1] - preHoriz[1]
        val bpZ = postHoriz[2] - preHoriz[2]
        if (hasPrevBp) {
            var sx = HALF * (prevBp[0] + bpX); var sy = HALF * (prevBp[1] + bpY); var sz = HALF * (prevBp[2] + bpZ)
            val sDot = sx * ux + sy * uy + sz * uz
            sx -= sDot * ux; sy -= sDot * uy; sz -= sDot * uz
            if (fwdSteps == 0) {
                fwdX = sx; fwdY = sy; fwdZ = sz
            } else {
                fwdX += FWD_EMA_ALPHA * (sx - fwdX)
                fwdY += FWD_EMA_ALPHA * (sy - fwdY)
                fwdZ += FWD_EMA_ALPHA * (sz - fwdZ)
            }
            val fDot = fwdX * ux + fwdY * uy + fwdZ * uz
            fwdX -= fDot * ux; fwdY -= fDot * uy; fwdZ -= fDot * uz
            fwdSteps++
        }
        prevBp[0] = bpX; prevBp[1] = bpY; prevBp[2] = bpZ
        hasPrevBp = true
    }

    private fun recordMediolateralStep(mlFeat: Double, gctMs: Double) {
        val absMl = abs(mlFeat)
        mlAbsEma = if (mlAbsEma == 0.0) absMl else EMA_DECAY * mlAbsEma + EMA_ALPHA * absMl
        val side = when {
            mlFeat < 0.0 -> SIDE_LEFT
            mlFeat > 0.0 -> SIDE_RIGHT
            else -> SIDE_NONE
        }
        if (prevStepSide != SIDE_NONE && side != SIDE_NONE) {
            val alternated = side == -prevStepSide
            val altScore = if (alternated) 1.0 else 0.0
            altConsistencyEma = if (!hasAltSample) {
                hasAltSample = true; altScore
            } else {
                EMA_DECAY * altConsistencyEma + EMA_ALPHA * altScore
            }
            if (alternated && absMl >= MIN_PAIR_ML_MPS2 && abs(prevStepMlFeat) >= MIN_PAIR_ML_MPS2) {
                leftGctWindow[balHead] = if (side == SIDE_LEFT) gctMs else prevStepGctMs
                rightGctWindow[balHead] = if (side == SIDE_LEFT) prevStepGctMs else gctMs
                balHead = (balHead + 1) % BALANCE_STRIDE_WINDOW
                if (balCount < BALANCE_STRIDE_WINDOW) balCount++
            }
        }
        prevStepSide = side; prevStepMlFeat = mlFeat; prevStepGctMs = gctMs
        evaluateAndPublishBalance()
    }

    private fun evaluateAndPublishBalance() {
        val shouldUnlock = mlAbsEma < UNLOCK_ML_AMP_MPS2 ||
            (hasAltSample && altConsistencyEma < UNLOCK_ALT_CONSISTENCY)
        val lockSatisfied = isLocked || (mlAbsEma >= LOCK_ML_AMP_MPS2 && altConsistencyEma >= LOCK_ALT_CONSISTENCY)
        if (shouldUnlock) {
            unlockAndEmitNullIfActive()
        } else if (balCount >= MIN_WARMUP_STRIDE_PAIRS && lockSatisfied) {
            var sumLeft = 0.0; var sumRight = 0.0
            for (i in 0 until balCount) { sumLeft += leftGctWindow[i]; sumRight += rightGctWindow[i] }
            val total = sumLeft + sumRight
            if (total.isFinite() && total > 0.0) {
                val roundedPct = (((sumLeft / total) * FULL_PERCENT * TENTHS_SCALE).roundToInt() / TENTHS_SCALE)
                    .coerceIn(MIN_CLAMPED_BALANCE_PCT, MAX_CLAMPED_BALANCE_PCT)
                isLocked = true; latestGroundContactBalancePct = roundedPct; onGroundContactBalance(roundedPct)
            }
        }
    }

    private fun clearPrevStep() { prevStepSide = SIDE_NONE; prevStepMlFeat = 0.0; prevStepGctMs = 0.0 }

    private fun unlockAndEmitNullIfActive() {
        val hadValue = latestGroundContactBalancePct != null
        isLocked = false
        clearBalanceWindows()
        if (hadValue) onGroundContactBalance(null)
    }

    private fun clearBalanceWindows() {
        balHead = 0; balCount = 0
        leftGctWindow.fill(0.0); rightGctWindow.fill(0.0)
        latestGroundContactBalancePct = null
    }

    companion object {
        private const val VEC_LEN = 3; private const val HALF = 0.5
        private const val SIDE_NONE = 0; private const val SIDE_LEFT = 1; private const val SIDE_RIGHT = -1
        private const val BALANCE_STRIDE_WINDOW = 8; private const val MIN_WARMUP_STRIDE_PAIRS = 3
        private const val MAX_STANCE_GAP_MS = 900L; private const val MIN_GRAVITY_UNIT_NORM_SQ = 0.25
        private const val MIN_CROSS_NORM = 1e-6; private const val MIN_SAGITTAL_STEPS = 3
        private const val MIN_SAGITTAL_AMP_MPS2 = 0.35; private const val FWD_EMA_ALPHA = 0.08
        private const val POST_DIPOLE_WEIGHT = 0.5; private const val EMA_DECAY = 0.85
        private const val EMA_ALPHA = 0.15; private const val MIN_PAIR_ML_MPS2 = 0.25
        private const val LOCK_ML_AMP_MPS2 = 0.35; private const val UNLOCK_ML_AMP_MPS2 = 0.25
        private const val LOCK_ALT_CONSISTENCY = 0.70; private const val UNLOCK_ALT_CONSISTENCY = 0.55
        private const val FULL_PERCENT = 100.0; private const val TENTHS_SCALE = 10.0
        private const val MIN_CLAMPED_BALANCE_PCT = 35.0; private const val MAX_CLAMPED_BALANCE_PCT = 65.0
    }
}
