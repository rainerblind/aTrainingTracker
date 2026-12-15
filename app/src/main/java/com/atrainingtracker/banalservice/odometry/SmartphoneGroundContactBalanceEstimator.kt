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
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin, zero-allocation bilateral Ground Contact Balance (`% L / % R`) estimator
 * (`ATT-10360`, `REQ-FIL-080.1`, `ATT-10483`, `REQ-FIL-089.1`).
 *
 * Dual-mode Schmitt-gated architecture (100% magnetometer-free on gyro-equipped phones):
 * - **Mode A (Rear/High-AP Midline Pelvic Yaw + AP->ML Coherence)**: Uses stance vertical axial
 *   yaw rate `omega_Up = omega_body · e_Up` (`GYRO` preferred, `ROTVEC` short-arc finite-diff
 *   fallback; `> 0` CCW = Left, `<= 0` CW = Right) cross-gated against midline AP->ML acceleration
 *   (`e_Left = e_Up x unit(apEma)`) with `0.12`-relative stance duration.
 * - **Mode B-Sym (Primary Front/Centered Midline Symmetry-Gated Pelvic Yaw)**: Active whenever
 *   `!modeALatched` on gyro-equipped phones (`TYPE_GAME_ROTATION_VECTOR` + `GYRO`). Cross-gates
 *   alternating pelvic axial yaw (`wR1`, `wRms`, `wAlt`) against bilateral vertical impact symmetry
 *   (`apkAsym`, `ampAsym`) and dimensionless off-center coupling (`ampAsym * max(0, -corr(amp, gct))`),
 *   using scale-invariant `0.30`-relative `midFlankGctMs` to eliminate front-belt flight-trough bias.
 * - **Mode B-WorldLat (No-Gyro Fallback)**: Strictly gated on `!modeALatched && !modeBSymLatched &&
 *   isWorldYawReferenced && useRotVecAligned && headingValid`, projecting raw specific force `a` onto
 *   world `(-sin(psi), cos(psi), 0)`. Active-mode switches clear side GCT windows immediately.
 */
internal class SmartphoneGroundContactBalanceEstimator {

    companion object {
        private const val DETREND_WIN = 8; private const val CONF_WIN = 20; private const val MIN_CONF_STEPS = 16
        private const val SIDE_WIN = 8; private const val MIN_SIDE_STEPS = 3
        private const val MODE_NONE = 0; private const val MODE_A = 1
        private const val MODE_B_SYM = 2; private const val MODE_B_WORLD_LAT = 3
        private const val AP_KEEP = 0.90; private const val AP_ALPHA = 0.10; private const val MIN_AP_EPS = 1e-6
        private const val MA_EN_WR1 = -0.65; private const val MA_EX_WR1 = -0.50
        private const val MA_EN_WRMS = 0.15; private const val MA_EX_WRMS = 0.12
        private const val MA_EN_LR1 = -0.35; private const val MA_EX_LR1 = -0.20
        private const val MA_EN_CORR = 0.50; private const val MA_EX_CORR = 0.35
        private const val MA_EN_AP = 3.2; private const val MA_EX_AP = 2.5
        private const val MB_SYM_EN_WR1 = -0.65; private const val MB_SYM_EX_WR1 = -0.50
        private const val MB_SYM_EN_WRMS = 0.15; private const val MB_SYM_EX_WRMS = 0.12
        private const val MB_SYM_EN_WALT = 0.80; private const val MB_SYM_EX_WALT = 0.70
        private const val MB_SYM_EN_APK_ASYM = 0.22; private const val MB_SYM_EX_APK_ASYM = 0.26
        private const val MB_SYM_EN_AMP_ASYM = 0.15; private const val MB_SYM_EX_AMP_ASYM = 0.19
        private const val MB_SYM_EN_OFF_CPL = 0.085; private const val MB_SYM_EX_OFF_CPL = 0.115
        private const val MB_SYM_MIN_SIDE_COUNT = 4; private const val MB_SYM_ASYM_DENOM_FLOOR = 1.0
        private const val MB_SYM_MIN_MID_FLANK_MS = 80.0; private const val MB_SYM_MAX_MID_FLANK_MS = 360.0
        private const val MB_EN_LWR1 = -0.70; private const val MB_EX_LWR1 = -0.55
        private const val MB_EN_LWRMS = 0.35; private const val MB_EX_LWRMS = 0.30
        private const val MB_EN_ALT = 0.85; private const val MB_EX_ALT = 0.80
        private const val HALF = 0.5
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
    private val apkRing = OrderedDoubleRing(CONF_WIN)
    private val ampRing = OrderedDoubleRing(CONF_WIN)
    private val gctRing = OrderedDoubleRing(CONF_WIN)
    private val gctLeftRing = FixedRollingMean(SIDE_WIN)
    private val gctRightRing = FixedRollingMean(SIDE_WIN)
    private var leftCount = 0; private var rightCount = 0
    private var modeALatched = false
    private var modeBSymLatched = false; private var modeBWorldLatLatched = false
    private var activeMode = MODE_NONE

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
        val allowWorldLatFallback = isWorldYawReferenced && useRotVecAligned
        val worldLat = if (allowWorldLatFallback) meanRing(historyWorldLat, stance.icIdx, stance.toIdx) else 0.0

        val wDet = omegaUp - wRawRing.pushAndMean(omegaUp)
        val lDet = latBody - lRawRing.pushAndMean(latBody)
        val lwDet = worldLat - lwRawRing.pushAndMean(worldLat)
        pushConfidenceStep(wDet, lDet, lwDet, stance)
        if (wDetRing.size < MIN_CONF_STEPS) return null

        updateModeLatches(apNorm, allowWorldLatFallback)
        val newMode = resolveActiveMode()
        if (newMode != activeMode) { clearSideWindowsOnly(); activeMode = newMode }
        if (newMode == MODE_NONE) return null
        val isLeft = if (newMode == MODE_B_WORLD_LAT) lwDet < 0.0 else wDet > 0.0
        return pushSideGctAndComputeBalance(isLeft, selectGctForMode(newMode, stance))
    }

    private fun pushConfidenceStep(wDet: Double, lDet: Double, lwDet: Double, stance: Dsp.StanceDetectionResult) {
        wDetRing.push(wDet); lDetRing.push(lDet); lwDetRing.push(lwDet)
        val peakSafe = if (stance.peakMps2.isFinite()) stance.peakMps2 else 0.0
        val ampSafe = if (stance.amplitudeMps2.isFinite() && stance.amplitudeMps2 > 0.0) stance.amplitudeMps2 else 0.0
        apkRing.push(peakSafe); ampRing.push(ampSafe); gctRing.push(stance.gctMs)
    }

    /** Clears AP EMA, detrend/confidence rings, latches, and side windows (stream reset / gap / carriage exit). */
    fun resetStreamState() {
        apInit = false; apX = 0.0; apY = 0.0; apZ = 0.0
        clearConfidenceAndSideWindows()
    }

    /** Clears latches, detrend/confidence rings, and side GCT windows so resumption requires fresh warm-up. */
    fun clearConfidenceAndSideWindows() {
        modeALatched = false; modeBSymLatched = false; modeBWorldLatLatched = false; activeMode = MODE_NONE
        wRawRing.clear(); lRawRing.clear(); lwRawRing.clear()
        wDetRing.clear(); lDetRing.clear(); lwDetRing.clear()
        apkRing.clear(); ampRing.clear(); gctRing.clear()
        clearSideWindowsOnly()
    }
    internal fun isModeALatchedForTest(): Boolean = modeALatched
    internal fun isModeBLatchedForTest(): Boolean = modeBSymLatched || modeBWorldLatLatched
    internal fun isModeBSymLatchedForTest(): Boolean = modeBSymLatched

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

    private fun updateModeLatches(apNorm: Double, allowWorldLatFallback: Boolean) {
        modeALatched = evaluateModeALatch(apNorm)
        modeBSymLatched = !modeALatched && evaluateModeBSymLatch()
        modeBWorldLatLatched = !modeALatched && !modeBSymLatched &&
            allowWorldLatFallback && evaluateModeBWorldLatLatch()
    }

    private fun resolveActiveMode(): Int = when {
        modeALatched -> MODE_A
        modeBSymLatched -> MODE_B_SYM
        modeBWorldLatLatched -> MODE_B_WORLD_LAT
        else -> MODE_NONE
    }

    private fun selectGctForMode(mode: Int, stance: Dsp.StanceDetectionResult): Double {
        if (mode != MODE_B_SYM) return stance.gctMs
        val midFlank = stance.midFlankGctMs
        val midOk = midFlank.isFinite() && midFlank in MB_SYM_MIN_MID_FLANK_MS..MB_SYM_MAX_MID_FLANK_MS
        return if (midOk) midFlank else stance.gctMs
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

    @Suppress("ReturnCount")
    private fun evaluateModeBSymLatch(): Boolean {
        if (!isModeBSymYawOk()) return false
        var apkL = 0.0; var apkR = 0.0; var ampL = 0.0; var ampR = 0.0; var cntL = 0; var cntR = 0
        for (i in 0 until wDetRing.size) {
            if (wDetRing.getChronological(i) > 0.0) {
                apkL += apkRing.getChronological(i); ampL += ampRing.getChronological(i); cntL++
            } else {
                apkR += apkRing.getChronological(i); ampR += ampRing.getChronological(i); cntR++
            }
        }
        if (cntL < MB_SYM_MIN_SIDE_COUNT || cntR < MB_SYM_MIN_SIDE_COUNT) return false
        val meanAmpL = ampL / cntL; val meanAmpR = ampR / cntR
        val meanAmp = HALF * (meanAmpL + meanAmpR)
        if (!meanAmp.isFinite() || meanAmp < Dsp.MIN_STANCE_AMPLITUDE_MPS2) return false
        val meanApkL = apkL / cntL; val meanApkR = apkR / cntR
        val apkDenom = max(MB_SYM_ASYM_DENOM_FLOOR, abs(HALF * (meanApkL + meanApkR)))
        val apkAsym = abs(meanApkL - meanApkR) / apkDenom
        val ampAsym = abs(meanAmpL - meanAmpR) / max(MB_SYM_ASYM_DENOM_FLOOR, meanAmp)
        val offCpl = ampAsym * max(0.0, -OrderedDoubleRing.pearsonCorrelation(ampRing, gctRing))
        return isModeBSymAsymmetryOk(apkAsym, ampAsym, offCpl)
    }

    private fun isModeBSymYawOk(): Boolean {
        val wR1 = wDetRing.lag1Autocorrelation(); val wRms = wDetRing.centeredRms()
        val wAlt = wDetRing.signAlternationFraction()
        return if (modeBSymLatched) wR1 <= MB_SYM_EX_WR1 && wRms >= MB_SYM_EX_WRMS && wAlt >= MB_SYM_EX_WALT
        else wR1 <= MB_SYM_EN_WR1 && wRms >= MB_SYM_EN_WRMS && wAlt >= MB_SYM_EN_WALT
    }

    private fun isModeBSymAsymmetryOk(apkAsym: Double, ampAsym: Double, offCpl: Double): Boolean {
        if (!apkAsym.isFinite() || !ampAsym.isFinite() || !offCpl.isFinite()) return false
        return if (modeBSymLatched) {
            apkAsym <= MB_SYM_EX_APK_ASYM && ampAsym <= MB_SYM_EX_AMP_ASYM && offCpl <= MB_SYM_EX_OFF_CPL
        } else {
            apkAsym <= MB_SYM_EN_APK_ASYM && ampAsym <= MB_SYM_EN_AMP_ASYM && offCpl <= MB_SYM_EN_OFF_CPL
        }
    }

    private fun evaluateModeBWorldLatLatch(): Boolean {
        val lwR1 = lwDetRing.lag1Autocorrelation(); val lwRms = lwDetRing.centeredRms()
        val alt = lwDetRing.signAlternationFraction()
        return if (modeBWorldLatLatched) lwR1 <= MB_EX_LWR1 && lwRms >= MB_EX_LWRMS && alt >= MB_EX_ALT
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
