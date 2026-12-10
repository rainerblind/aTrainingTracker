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

import com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsDsp as Dsp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin, zero-allocation bilateral Ground Contact Balance (`% L / % R`) estimator
 * (`ATT-10360`, `REQ-FIL-080.1`).
 *
 * Dual-mode Schmitt-gated architecture:
 * - **Mode A (Primary — Rotation-Invariant Pelvic Yaw + Midline AP->ML Coherence)**: Uses stance
 *   vertical axial yaw rate `omega_Up = omega_body · e_Up` (`GYRO` preferred, `ROTVEC` short-arc
 *   finite-diff fallback; `> 0` CCW = Left, `<= 0` CW = Right) cross-gated over `20` steps against
 *   midline AP->ML acceleration (`e_Left = e_Up x unit(apEma)`). Suppresses off-center hip coupling.
 * - **Mode B (Fallback — Magnetometer-Referenced `TYPE_ROTATION_VECTOR` + Travel Heading `psi`)**:
 *   Strictly gated on `isWorldYawReferenced && useRotVecAligned && headingValid`, projecting raw
 *   body specific force `a` onto world `(-sin(psi), cos(psi), 0)` (zero roll gravity leakage).
 */
internal class SmartphoneGroundContactBalanceEstimator {

    companion object {
        private const val DETREND_WIN = 8; private const val CONF_WIN = 20; private const val MIN_CONF_STEPS = 16
        private const val SIDE_WIN = 8; private const val MIN_SIDE_STEPS = 3
        private const val AP_KEEP = 0.90; private const val AP_ALPHA = 0.10; private const val MIN_AP_EPS = 1e-6
        private const val MA_EN_WR1 = -0.65; private const val MA_EX_WR1 = -0.50
        private const val MA_EN_WRMS = 0.15; private const val MA_EX_WRMS = 0.12
        private const val MA_EN_LR1 = -0.35; private const val MA_EX_LR1 = -0.20
        private const val MA_EN_CORR = 0.50; private const val MA_EX_CORR = 0.35
        private const val MA_EN_AP = 3.2; private const val MA_EX_AP = 2.5
        private const val MB_EN_LWR1 = -0.70; private const val MB_EX_LWR1 = -0.55
        private const val MB_EN_LWRMS = 0.35; private const val MB_EX_LWRMS = 0.30
        private const val MB_EN_ALT = 0.85; private const val MB_EX_ALT = 0.80
        private const val MIN_BAL_PCT = 40.0; private const val MAX_BAL_PCT = 60.0
        private const val FULL_PCT = 100.0; private const val ROUND_SCALE = 10.0
    }

    // 100-Hz circular history rings (3.0 s, 12 KB fixed, zero hotpath allocations)
    private val historyHorizX = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyHorizY = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyHorizZ = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyOmegaUp = DoubleArray(Dsp.HISTORY_CAPACITY)
    private val historyWorldLat = DoubleArray(Dsp.HISTORY_CAPACITY)

    // Cached ROTVEC finite-diff, GYRO, and EKF/GNSS travel heading state
    private var isWorldYawReferenced = false; private var hasPrevRotQ = false
    private var prevQx = 0.0; private var prevQy = 0.0; private var prevQz = 0.0; private var prevQw = 1.0
    private var prevRotTsMs = Long.MIN_VALUE; private val rotDiffOmega = DoubleArray(3)
    private var hasRotDiffOmega = false; private var lastRotDiffTsMs = Long.MIN_VALUE
    private var hasGyro = false; private var gyroX = 0.0; private var gyroY = 0.0; private var gyroZ = 0.0
    private var lastGyroTsMs = Long.MIN_VALUE
    private var hasTravelHeading = false; private var travelHeadingRad = Double.NaN
    private var travelSpeedMps = 0.0; private var travelStationary = true; private var lastHeadingTsMs = Long.MIN_VALUE

    // Midline AP EMA, rolling detrend/confidence rings, side GCT rings & Schmitt latches
    private var apInit = false
    private var apX = 0.0; private var apY = 0.0; private var apZ = 0.0
    private val wRawRing = OrderedDoubleRing(DETREND_WIN)
    private val lRawRing = OrderedDoubleRing(DETREND_WIN)
    private val lwRawRing = OrderedDoubleRing(DETREND_WIN)
    private val wDetRing = OrderedDoubleRing(CONF_WIN)
    private val lDetRing = OrderedDoubleRing(CONF_WIN)
    private val lwDetRing = OrderedDoubleRing(CONF_WIN)
    private val gctLeftRing = FixedRollingMean(SIDE_WIN)
    private val gctRightRing = FixedRollingMean(SIDE_WIN)
    private var leftCount = 0; private var rightCount = 0
    private var modeALatched = false; private var modeBLatched = false

    /** Ingests normalized ROTVEC sample for finite-diff `omega_body` & `isWorldYawReferenced` tracking. */
    @Suppress("LongParameterList")
    fun onNormalizedRotationVector(
        nqx: Double, nqy: Double, nqz: Double, nqw: Double, tsMs: Long, worldYawRef: Boolean
    ) {
        isWorldYawReferenced = worldYawRef
        if (!hasPrevRotQ) {
            anchorPrevRot(nqx, nqy, nqz, nqw, tsMs)
        } else {
            val dtSec = (tsMs - prevRotTsMs) / Dsp.MILLIS_PER_SEC
            if (dtSec >= Dsp.MIN_ROTVEC_DIFF_DT_SEC) {
                if (dtSec > Dsp.MAX_ROTVEC_DIFF_DT_SEC) {
                    hasRotDiffOmega = false
                } else if (Dsp.computeBodyAngularVelocity(
                        prevQx, prevQy, prevQz, prevQw, nqx, nqy, nqz, nqw, dtSec, rotDiffOmega
                    )
                ) {
                    hasRotDiffOmega = true
                    lastRotDiffTsMs = tsMs
                }
                anchorPrevRot(nqx, nqy, nqz, nqw, tsMs)
            }
        }
    }

    /** Ingests hardware `TYPE_GYROSCOPE` angular velocity (`rad/s`) with monotonic `tsMs`. */
    fun onGyroscope(gx: Double, gy: Double, gz: Double, tsMs: Long) {
        if (tsMs < 0L || (lastGyroTsMs != Long.MIN_VALUE && tsMs < lastGyroTsMs)) return
        if (!gx.isFinite() || !gy.isFinite() || !gz.isFinite()) return
        gyroX = gx; gyroY = gy; gyroZ = gz
        lastGyroTsMs = tsMs; hasGyro = true
    }

    /**
     * Ingests EKF/GNSS travel heading (`headingRad` ENU), authoritative speed (`m/s`), and stationary flag.
     * Returns `false` if stationary/slow/invalid (caller must immediately suppress GCTB).
     */
    fun onTravelHeading(headingRad: Double, speedMps: Double, isStationary: Boolean, tsMs: Long): Boolean {
        val inputsValid = tsMs >= 0L && headingRad.isFinite() && speedMps.isFinite()
        val valid = inputsValid && !isStationary && speedMps >= Dsp.MIN_HEADING_SPEED_MPS
        if (valid) {
            travelHeadingRad = headingRad; travelSpeedMps = speedMps; travelStationary = false
            lastHeadingTsMs = tsMs; hasTravelHeading = true
        } else {
            clearTravelHeading()
            clearConfidenceAndSideWindows()
        }
        return valid
    }

    /** Invalidates cached travel heading and clears confidence/side windows. */
    fun clearTravelHeading() {
        hasTravelHeading = false; travelHeadingRad = Double.NaN
        travelSpeedMps = 0.0; travelStationary = true; lastHeadingTsMs = Long.MIN_VALUE
    }

    /** Clears cached ROTVEC finite-diff, `isWorldYawReferenced`, and GYRO state (`clearCachedRotVec` / gap). */
    fun clearCachedMotionState() {
        isWorldYawReferenced = false; hasPrevRotQ = false
        prevQx = 0.0; prevQy = 0.0; prevQz = 0.0; prevQw = 1.0; prevRotTsMs = Long.MIN_VALUE
        hasRotDiffOmega = false; rotDiffOmega[0] = 0.0; rotDiffOmega[1] = 0.0; rotDiffOmega[2] = 0.0
        lastRotDiffTsMs = Long.MIN_VALUE
        hasGyro = false; gyroX = 0.0; gyroY = 0.0; gyroZ = 0.0; lastGyroTsMs = Long.MIN_VALUE
    }

    fun isTravelHeadingValidAt(tsMs: Long): Boolean = hasTravelHeading && !travelStationary &&
        travelHeadingRad.isFinite() && travelSpeedMps.isFinite() && travelSpeedMps >= Dsp.MIN_HEADING_SPEED_MPS &&
        lastHeadingTsMs != Long.MIN_VALUE && abs(tsMs - lastHeadingTsMs) <= Dsp.HEADING_STALENESS_MS

    /** Records one 100-Hz grid sample; returns `true` iff travel heading is valid at `gridTsMs`. */
    @Suppress("LongParameterList")
    fun recordGridSample(
        slot: Int, gridTsMs: Long,
        ax: Double, ay: Double, az: Double,
        gx: Double, gy: Double, gz: Double,
        useRotVecAligned: Boolean, qx: Double, qy: Double, qz: Double, qw: Double
    ): Boolean {
        val headingValid = isTravelHeadingValidAt(gridTsMs)
        val gyroFresh = hasGyro && lastGyroTsMs != Long.MIN_VALUE &&
            abs(gridTsMs - lastGyroTsMs) <= Dsp.GYRO_STALENESS_MS
        val diffFresh = !gyroFresh && hasRotDiffOmega && lastRotDiffTsMs != Long.MIN_VALUE &&
            abs(gridTsMs - lastRotDiffTsMs) <= Dsp.GYRO_STALENESS_MS
        val ox = when { gyroFresh -> gyroX; diffFresh -> rotDiffOmega[0]; else -> 0.0 }
        val oy = when { gyroFresh -> gyroY; diffFresh -> rotDiffOmega[1]; else -> 0.0 }
        val oz = when { gyroFresh -> gyroZ; diffFresh -> rotDiffOmega[2]; else -> 0.0 }

        val gMag = sqrt(gx * gx + gy * gy + gz * gz)
        if (gMag >= Dsp.MIN_GRAVITY_MPS2) {
            val ux = gx / gMag; val uy = gy / gMag; val uz = gz / gMag
            val dx = ax - gx; val dy = ay - gy; val dz = az - gz
            val dUp = dx * ux + dy * uy + dz * uz
            historyHorizX[slot] = dx - dUp * ux
            historyHorizY[slot] = dy - dUp * uy
            historyHorizZ[slot] = dz - dUp * uz
            historyOmegaUp[slot] = ox * ux + oy * uy + oz * uz
        } else {
            historyHorizX[slot] = 0.0; historyHorizY[slot] = 0.0; historyHorizZ[slot] = 0.0; historyOmegaUp[slot] = 0.0
        }
        val wl = if (isWorldYawReferenced && useRotVecAligned && headingValid) {
            Dsp.projectWorldLeftRawAcc(ax, ay, az, qx, qy, qz, qw, travelHeadingRad)
        } else 0.0
        historyWorldLat[slot] = if (wl.isFinite()) wl else 0.0
        return headingValid
    }

    /** Evaluates completed stance `[icIdx..peakIdx..toIdx]`, returning `% L` in `[40.0, 60.0]` or `null`. */
    @Suppress("LongParameterList", "ReturnCount")
    fun onCompletedStance(
        stanceTsMs: Long, stance: Dsp.StanceDetectionResult,
        gx: Double, gy: Double, gz: Double, useRotVecAligned: Boolean
    ): Double? {
        val headingValid = isTravelHeadingValidAt(stanceTsMs)
        val gMag = sqrt(gx * gx + gy * gy + gz * gz)
        val stanceOk = stance.gctMs.isFinite() && stance.toIdx >= stance.icIdx
        if (!headingValid || !stanceOk || gMag < Dsp.MIN_GRAVITY_MPS2) {
            clearConfidenceAndSideWindows(); return null
        }
        val ux = gx / gMag; val uy = gy / gMag; val uz = gz / gMag
        if (stance.peakIdx > stance.icIdx && stance.toIdx > stance.peakIdx) {
            updateApEma(stance.icIdx, stance.peakIdx, stance.toIdx)
        }
        val apNorm = sqrt(apX * apX + apY * apY + apZ * apZ)
        val latBody = computeStanceBodyLeftAcc(stance.icIdx, stance.toIdx, ux, uy, uz, apNorm)
        val omegaUp = meanRing(historyOmegaUp, stance.icIdx, stance.toIdx)
        val allowModeB = isWorldYawReferenced && useRotVecAligned
        val worldLat = if (allowModeB) meanRing(historyWorldLat, stance.icIdx, stance.toIdx) else 0.0

        val wDet = omegaUp - wRawRing.pushAndMean(omegaUp)
        val lDet = latBody - lRawRing.pushAndMean(latBody)
        val lwDet = worldLat - lwRawRing.pushAndMean(worldLat)
        wDetRing.push(wDet); lDetRing.push(lDet); lwDetRing.push(lwDet)
        if (wDetRing.size < MIN_CONF_STEPS) return null

        updateModeLatches(apNorm, allowModeB)
        if (!modeALatched && !modeBLatched) { clearSideWindowsOnly(); return null }
        val isLeft = if (modeALatched) wDet > 0.0 else lwDet < 0.0
        return pushSideGctAndComputeBalance(isLeft, stance.gctMs)
    }

    /** Clears AP EMA, detrend/confidence rings, latches, and side windows (stream reset / gap / carriage exit). */
    fun resetStreamState() {
        apInit = false; apX = 0.0; apY = 0.0; apZ = 0.0
        clearConfidenceAndSideWindows()
    }

    /** Clears latches, detrend/confidence rings, and side GCT windows so resumption requires fresh warm-up. */
    fun clearConfidenceAndSideWindows() {
        modeALatched = false; modeBLatched = false
        wRawRing.clear(); lRawRing.clear(); lwRawRing.clear()
        wDetRing.clear(); lDetRing.clear(); lwDetRing.clear()
        clearSideWindowsOnly()
    }
    internal fun isModeALatchedForTest(): Boolean = modeALatched
    internal fun isModeBLatchedForTest(): Boolean = modeBLatched

    private fun anchorPrevRot(nqx: Double, nqy: Double, nqz: Double, nqw: Double, tsMs: Long) {
        prevQx = nqx; prevQy = nqy; prevQz = nqz; prevQw = nqw; prevRotTsMs = tsMs; hasPrevRotQ = true
    }

    private fun updateApEma(icIdx: Int, peakIdx: Int, toIdx: Int) {
        val dx = meanRing(historyHorizX, peakIdx, toIdx) - meanRing(historyHorizX, icIdx, peakIdx)
        val dy = meanRing(historyHorizY, peakIdx, toIdx) - meanRing(historyHorizY, icIdx, peakIdx)
        val dz = meanRing(historyHorizZ, peakIdx, toIdx) - meanRing(historyHorizZ, icIdx, peakIdx)
        if (!apInit) {
            apInit = true; apX = dx; apY = dy; apZ = dz
        } else {
            apX = AP_KEEP * apX + AP_ALPHA * dx
            apY = AP_KEEP * apY + AP_ALPHA * dy
            apZ = AP_KEEP * apZ + AP_ALPHA * dz
        }
    }

    private fun computeStanceBodyLeftAcc(
        icIdx: Int, toIdx: Int, ux: Double, uy: Double, uz: Double, apNorm: Double
    ): Double {
        if (apNorm <= MIN_AP_EPS) return 0.0
        val fx = apX / apNorm; val fy = apY / apNorm; val fz = apZ / apNorm
        val lx = uy * fz - uz * fy; val ly = uz * fx - ux * fz; val lz = ux * fy - uy * fx
        return meanRing(historyHorizX, icIdx, toIdx) * lx +
            meanRing(historyHorizY, icIdx, toIdx) * ly + meanRing(historyHorizZ, icIdx, toIdx) * lz
    }

    private fun updateModeLatches(apNorm: Double, allowModeB: Boolean) {
        modeALatched = evaluateModeALatch(apNorm)
        modeBLatched = !modeALatched && allowModeB && evaluateModeBLatch()
    }

    private fun evaluateModeALatch(apNorm: Double): Boolean {
        val wR1 = wDetRing.lag1Autocorrelation(); val wRms = wDetRing.centeredRms()
        val lR1 = lDetRing.lag1Autocorrelation(); val corr = OrderedDoubleRing.pearsonCorrelation(wDetRing, lDetRing)
        val yawOk = if (modeALatched) wR1 <= MA_EX_WR1 && wRms >= MA_EX_WRMS else wR1 <= MA_EN_WR1 && wRms >= MA_EN_WRMS
        val mlOk = if (modeALatched) {
            lR1 <= MA_EX_LR1 && corr >= MA_EX_CORR && apNorm >= MA_EX_AP
        } else {
            lR1 <= MA_EN_LR1 && corr >= MA_EN_CORR && apNorm >= MA_EN_AP
        }
        return yawOk && mlOk
    }

    private fun evaluateModeBLatch(): Boolean {
        val lwR1 = lwDetRing.lag1Autocorrelation(); val lwRms = lwDetRing.centeredRms()
        val alt = lwDetRing.signAlternationFraction()
        return if (modeBLatched) lwR1 <= MB_EX_LWR1 && lwRms >= MB_EX_LWRMS && alt >= MB_EX_ALT
        else lwR1 <= MB_EN_LWR1 && lwRms >= MB_EN_LWRMS && alt >= MB_EN_ALT
    }

    private fun pushSideGctAndComputeBalance(isLeft: Boolean, gctMs: Double): Double? {
        if (isLeft) { gctLeftRing.pushAndAverage(gctMs); if (leftCount < SIDE_WIN) leftCount++ }
        else { gctRightRing.pushAndAverage(gctMs); if (rightCount < SIDE_WIN) rightCount++ }
        if (leftCount < MIN_SIDE_STEPS || rightCount < MIN_SIDE_STEPS) return null
        val mL = gctLeftRing.currentMean(); val denom = mL + gctRightRing.currentMean()
        return if (!denom.isFinite() || denom <= 0.0) {
            null
        } else {
            val pct = (FULL_PCT * mL / denom).coerceIn(MIN_BAL_PCT, MAX_BAL_PCT)
            (pct * ROUND_SCALE).roundToInt() / ROUND_SCALE
        }
    }

    private fun clearSideWindowsOnly() { gctLeftRing.clear(); gctRightRing.clear(); leftCount = 0; rightCount = 0 }

    private fun meanRing(ring: DoubleArray, fromIdx: Int, toIdx: Int): Double {
        var sum = 0.0; var c = 0
        for (i in fromIdx..toIdx) { sum += ring[i % Dsp.HISTORY_CAPACITY]; c++ }
        return if (c > 0) sum / c else 0.0
    }
}
