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
 * (`ATT-10360`, `REQ-FIL-080.1`, `ATT-10483`, `ATT-10621`, `REQ-FIL-089.1`).
 *
 * Magnetometer-free multi-mode Schmitt-gated architecture:
 * - **Mode A**: Rear/high-AP midline pelvic yaw `omega_Up` + AP->ML coherence (`0.12`-rel stance).
 * - **Mode B-Sym**: Centered front waist-belt pelvic yaw + bilateral impact symmetry (`0.30`-rel `midFlankGctMs`).
 * - **Mode B-Comp**: Off-center front waist-belt Euler roll lever-arm compensation (`|k| in [0.02, 0.14] m` via
 *   [WaistBeltLeverArmCompensator]), cross-validated against causal 1-step `dtAfterMs` via `crossBiasEma`
 *   (`<= 1.15/1.35%`), emitting `0.5 * (bal(compZeroCrossMs) + bal(dtAfterMs))` attributed to `prevCompIsLeft`.
 * - **Mode B-WorldLat**: No-gyro fallback (`!modeA && !modeBSym && !modeBComp && isWorldYawReferenced`).
 */
internal class SmartphoneGroundContactBalanceEstimator {

    companion object {
        private const val DETREND_WIN = 8; private const val CONF_WIN = 20; private const val MIN_CONF_STEPS = 16
        private const val SIDE_WIN = 8; private const val MIN_SIDE_STEPS = 3; private const val MODE_NONE = 0
        private const val MODE_A = 1; private const val MODE_B_SYM = 2; private const val MODE_B_WORLD_LAT = 3
        private const val MODE_B_COMP = 4; private const val MB_COMP_MAX_CONSECUTIVE_MISSES = 8
        private const val AP_KEEP = 0.90; private const val AP_ALPHA = 0.10; private const val MIN_AP_EPS = 1e-6
        private const val MA_EN_WR1 = -0.65; private const val MA_EX_WR1 = -0.50; private const val MA_EN_WRMS = 0.15
        private const val MA_EX_WRMS = 0.12; private const val MA_EN_LR1 = -0.35; private const val MA_EX_LR1 = -0.20
        private const val MA_EN_CORR = 0.50; private const val MA_EX_CORR = 0.35; private const val MA_EN_AP = 3.2
        private const val MA_EX_AP = 2.5
        private const val MB_SYM_EN_WR1 = -0.65; private const val MB_SYM_EX_WR1 = -0.50
        private const val MB_SYM_EN_WRMS = 0.15; private const val MB_SYM_EX_WRMS = 0.12
        private const val MB_SYM_EN_WALT = 0.80; private const val MB_SYM_EX_WALT = 0.70
        private const val MB_SYM_EN_APK_ASYM = 0.22; private const val MB_SYM_EX_APK_ASYM = 0.26
        private const val MB_SYM_EN_AMP_ASYM = 0.15; private const val MB_SYM_EX_AMP_ASYM = 0.19
        private const val MB_SYM_EN_OFF_CPL = 0.085; private const val MB_SYM_EX_OFF_CPL = 0.115
        private const val MB_SYM_MIN_SIDE_COUNT = 4; private const val MB_SYM_ASYM_DENOM_FLOOR = 1.0
        private const val MB_SYM_MIN_MID_FLANK_MS = 80.0; private const val MB_SYM_MAX_MID_FLANK_MS = 360.0
        private const val MB_COMP_MIN_UPDATES = 16; private const val MB_COMP_MIN_CROSS_BIAS_STEPS = 30
        private const val MB_COMP_MIN_LEVER_ARM_M = 0.02; private const val MB_COMP_EMA_ALPHA_FLOOR = 0.006
        private const val MB_COMP_EN_APK_ASYM = 0.42; private const val MB_COMP_EX_APK_ASYM = 0.46
        private const val MB_COMP_EN_AMP_ASYM = 0.34; private const val MB_COMP_EX_AMP_ASYM = 0.38
        private const val MB_COMP_EN_CROSS_BIAS = 1.15; private const val MB_COMP_EX_CROSS_BIAS = 1.35
        private const val MB_COMP_MIN_DT_AFTER_MS = 240.0; private const val MB_COMP_MAX_DT_AFTER_MS = 900.0
        private const val MB_EN_LWR1 = -0.70; private const val MB_EX_LWR1 = -0.55; private const val MB_EN_LWRMS = 0.35
        private const val MB_EX_LWRMS = 0.30; private const val MB_EN_ALT = 0.85; private const val MB_EX_ALT = 0.80
        private const val HALF = 0.5; private const val MIN_BAL_PCT = 40.0; private const val MAX_BAL_PCT = 60.0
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
    private var apInit = false; private var apX = 0.0; private var apY = 0.0; private var apZ = 0.0
    private val wRawRing = OrderedDoubleRing(DETREND_WIN); private val lRawRing = OrderedDoubleRing(DETREND_WIN)
    private val lwRawRing = OrderedDoubleRing(DETREND_WIN); private val wDetRing = OrderedDoubleRing(CONF_WIN)
    private val lDetRing = OrderedDoubleRing(CONF_WIN); private val lwDetRing = OrderedDoubleRing(CONF_WIN)
    private val apkRing = OrderedDoubleRing(CONF_WIN); private val ampRing = OrderedDoubleRing(CONF_WIN)
    private val gctRing = OrderedDoubleRing(CONF_WIN)
    private val leverArmCompensator = WaistBeltLeverArmCompensator()
    private val compResult = WaistBeltLeverArmCompensator.CompensatedStanceResult()
    private val compWdRing = OrderedDoubleRing(CONF_WIN); private val compApkRing = OrderedDoubleRing(CONF_WIN)
    private val compAmpRing = OrderedDoubleRing(CONF_WIN); private val compW00Ring = OrderedDoubleRing(CONF_WIN)
    private val compStepAfterRing = OrderedDoubleRing(CONF_WIN)
    private var prevCompValid = false; private var prevCompTsMs = Long.MIN_VALUE
    private var prevCompWDet = 0.0; private var prevCompApk = 0.0
    private var prevCompAmp = 0.0; private var prevCompW00 = 0.0
    private var crossBiasEma = 0.0; private var crossBiasCount = 0; private var compPairMissCount = 0
    private val gctLeftRing = FixedRollingMean(SIDE_WIN); private val gctRightRing = FixedRollingMean(SIDE_WIN)
    private val stepAfterLeftRing = FixedRollingMean(SIDE_WIN)
    private val stepAfterRightRing = FixedRollingMean(SIDE_WIN)
    private var leftCount = 0; private var rightCount = 0; private var modeALatched = false
    private var modeBSymLatched = false; private var modeBCompLatched = false; private var modeBWorldLatLatched = false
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
        } else { clearTravelHeading(); clearConfidenceAndSideWindows() }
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
        hasRotDiffOmega = false; rotDiffOmega.fill(0.0); lastRotDiffTsMs = Long.MIN_VALUE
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
            val dx = ax - gx; val dy = ay - gy; val dz = az - gz; val dUp = dx * ux + dy * uy + dz * uz
            historyHorizX[slot] = dx - dUp * ux; historyHorizY[slot] = dy - dUp * uy
            historyHorizZ[slot] = dz - dUp * uz; historyOmegaUp[slot] = ox * ux + oy * uy + oz * uz
            leverArmCompensator.recordGridSample(slot, ox, oy, oz, ux, uy, uz, validGravity = true)
        } else {
            historyHorizX[slot] = 0.0; historyHorizY[slot] = 0.0; historyHorizZ[slot] = 0.0; historyOmegaUp[slot] = 0.0
            leverArmCompensator.recordGridSample(slot, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, validGravity = false)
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
        gx: Double, gy: Double, gz: Double, useRotVecAligned: Boolean,
        historyStanceMps2: DoubleArray? = null, totalPushed: Int = 0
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

        val pairIsLeft = prevCompWDet > 0.0; val pairW00 = prevCompW00
        val pairDtAfterMs = updateCompensatedStancePair(
            stanceTsMs, stance.peakIdx, wDet, ux, uy, uz, historyStanceMps2, totalPushed
        )
        val pairValid = pairDtAfterMs.isFinite()
        if (wDetRing.size < MIN_CONF_STEPS) return null

        updateModeLatches(apNorm, allowWorldLatFallback, pairValid)
        val newMode = resolveActiveMode()
        if (newMode != activeMode) { clearSideWindowsOnly(); activeMode = newMode }
        if (newMode == MODE_NONE) return null
        if (newMode == MODE_B_COMP) {
            return pushModeBCompBalance(pairValid, pairIsLeft, pairW00, pairDtAfterMs)
        }
        val isLeft = if (newMode == MODE_B_WORLD_LAT) lwDet < 0.0 else wDet > 0.0
        return pushSideGctAndComputeBalance(isLeft, selectGctForMode(newMode, stance))
    }

    @Suppress("LongParameterList")
    private fun updateCompensatedStancePair(
        stanceTsMs: Long, peakIdx: Int, wDet: Double,
        ux: Double, uy: Double, uz: Double, historyStanceMps2: DoubleArray?, totalPushed: Int
    ): Double {
        val side = if (wDet > 0.0) 1 else -1
        val compOk = historyStanceMps2 != null &&
            leverArmCompensator.onStance(peakIdx, side, ux, uy, uz, historyStanceMps2, totalPushed, compResult)
        var dtAfterMs = Double.NaN
        if (compOk && prevCompValid && (wDet > 0.0) != (prevCompWDet > 0.0)) {
            val dMs = (stanceTsMs - prevCompTsMs).toDouble()
            if (dMs in MB_COMP_MIN_DT_AFTER_MS..MB_COMP_MAX_DT_AFTER_MS) {
                dtAfterMs = dMs; compPairMissCount = 0
                compWdRing.push(prevCompWDet); compApkRing.push(prevCompApk); compAmpRing.push(prevCompAmp)
                compW00Ring.push(prevCompW00); compStepAfterRing.push(dMs)
            }
        }
        if (!dtAfterMs.isFinite() && compWdRing.size > 0 && ++compPairMissCount >= MB_COMP_MAX_CONSECUTIVE_MISSES) {
            clearCompPairRings()
        }
        if (compOk) {
            prevCompValid = true; prevCompTsMs = stanceTsMs; prevCompWDet = wDet
            prevCompApk = compResult.compPeakMps2; prevCompAmp = compResult.compAmpMps2
            prevCompW00 = compResult.compZeroCrossMs
        } else prevCompValid = false
        return dtAfterMs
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

    /** Clears latches, detrend/confidence rings, compensator, and side GCT windows so resumption needs warm-up. */
    fun clearConfidenceAndSideWindows() {
        modeALatched = false; modeBSymLatched = false; modeBCompLatched = false
        modeBWorldLatLatched = false; activeMode = MODE_NONE
        wRawRing.clear(); lRawRing.clear(); lwRawRing.clear()
        wDetRing.clear(); lDetRing.clear(); lwDetRing.clear()
        apkRing.clear(); ampRing.clear(); gctRing.clear()
        leverArmCompensator.clear(); compResult.clear(); clearCompPairRings()
        prevCompValid = false; prevCompTsMs = Long.MIN_VALUE
        prevCompWDet = 0.0; prevCompApk = 0.0; prevCompAmp = 0.0; prevCompW00 = 0.0
        crossBiasEma = 0.0; crossBiasCount = 0; clearSideWindowsOnly()
    }
    internal fun isModeALatchedForTest(): Boolean = modeALatched
    internal fun isModeBLatchedForTest(): Boolean = modeBSymLatched || modeBCompLatched || modeBWorldLatLatched
    internal fun isModeBSymLatchedForTest(): Boolean = modeBSymLatched
    internal fun isModeBCompLatchedForTest(): Boolean = modeBCompLatched

    private fun anchorPrevRot(nqx: Double, nqy: Double, nqz: Double, nqw: Double, tsMs: Long) {
        prevQx = nqx; prevQy = nqy; prevQz = nqz; prevQw = nqw; prevRotTsMs = tsMs; hasPrevRotQ = true
    }

    private fun updateApEma(icIdx: Int, peakIdx: Int, toIdx: Int) {
        val dx = meanRing(historyHorizX, peakIdx, toIdx) - meanRing(historyHorizX, icIdx, peakIdx)
        val dy = meanRing(historyHorizY, peakIdx, toIdx) - meanRing(historyHorizY, icIdx, peakIdx)
        val dz = meanRing(historyHorizZ, peakIdx, toIdx) - meanRing(historyHorizZ, icIdx, peakIdx)
        if (!apInit) { apInit = true; apX = dx; apY = dy; apZ = dz } else {
            apX = AP_KEEP * apX + AP_ALPHA * dx; apY = AP_KEEP * apY + AP_ALPHA * dy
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

    private fun updateModeLatches(apNorm: Double, allowWorldLatFallback: Boolean, pairValid: Boolean) {
        modeALatched = evaluateModeALatch(apNorm)
        modeBSymLatched = !modeALatched && evaluateModeBSymLatch()
        val compGateOk = evaluateModeBCompLatch(pairValid)
        modeBCompLatched = !modeALatched && !modeBSymLatched && compGateOk
        val gyroModeActive = modeALatched || modeBSymLatched || modeBCompLatched
        modeBWorldLatLatched = !gyroModeActive && allowWorldLatFallback && evaluateModeBWorldLatLatch()
    }

    private fun resolveActiveMode(): Int = when {
        modeALatched -> MODE_A
        modeBSymLatched -> MODE_B_SYM
        modeBCompLatched -> MODE_B_COMP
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
        if (!isPelvicYawOk(modeBSymLatched)) return false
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

    @Suppress("ReturnCount")
    private fun evaluateModeBCompLatch(pairValid: Boolean): Boolean {
        if (compWdRing.size < MIN_CONF_STEPS) return false
        var apkL = 0.0; var apkR = 0.0; var ampL = 0.0; var ampR = 0.0
        var w0L = 0.0; var w0R = 0.0; var t0L = 0.0; var t0R = 0.0
        var cntL = 0; var cntR = 0
        for (i in 0 until compWdRing.size) {
            if (compWdRing.getChronological(i) > 0.0) {
                apkL += compApkRing.getChronological(i); ampL += compAmpRing.getChronological(i)
                w0L += compW00Ring.getChronological(i); t0L += compStepAfterRing.getChronological(i); cntL++
            } else {
                apkR += compApkRing.getChronological(i); ampR += compAmpRing.getChronological(i)
                w0R += compW00Ring.getChronological(i); t0R += compStepAfterRing.getChronological(i); cntR++
            }
        }
        if (cntL < MB_SYM_MIN_SIDE_COUNT || cntR < MB_SYM_MIN_SIDE_COUNT) return false
        val meanAmpL = ampL / cntL; val meanAmpR = ampR / cntR
        val meanAmp = HALF * (meanAmpL + meanAmpR)
        if (!meanAmp.isFinite() || meanAmp < Dsp.MIN_STANCE_AMPLITUDE_MPS2) return false
        val wDenom = w0L / cntL + w0R / cntR; val tDenom = t0L / cntL + t0R / cntR
        val wOk = wDenom.isFinite() && wDenom > 0.0; val tOk = tDenom.isFinite() && tDenom > 0.0
        if (!wOk || !tOk) return false
        updateCrossBiasEma(FULL_PCT * (w0L / cntL) / wDenom - FULL_PCT * (t0L / cntL) / tDenom, pairValid)
        if (!isPelvicYawOk(modeBCompLatched)) return false
        val meanApkL = apkL / cntL; val meanApkR = apkR / cntR
        val compApkAsym = abs(meanApkL - meanApkR) / max(MB_SYM_ASYM_DENOM_FLOOR, abs(HALF * (meanApkL + meanApkR)))
        val compAmpAsym = abs(meanAmpL - meanAmpR) / max(MB_SYM_ASYM_DENOM_FLOOR, meanAmp)
        return isModeBCompMetricsOk(compApkAsym, compAmpAsym)
    }

    private fun updateCrossBiasEma(diff: Double, pairValid: Boolean) {
        if (!pairValid || !diff.isFinite()) return
        val alpha = max(MB_COMP_EMA_ALPHA_FLOOR, 1.0 / (crossBiasCount + 1))
        crossBiasEma = if (crossBiasCount == 0) diff else (1.0 - alpha) * crossBiasEma + alpha * diff
        crossBiasCount++
    }

    private fun isModeBCompMetricsOk(compApkAsym: Double, compAmpAsym: Double): Boolean {
        if (!compApkAsym.isFinite() || !compAmpAsym.isFinite() || !crossBiasEma.isFinite()) return false
        return if (modeBCompLatched) {
            compApkAsym <= MB_COMP_EX_APK_ASYM && compAmpAsym <= MB_COMP_EX_AMP_ASYM &&
                abs(crossBiasEma) <= MB_COMP_EX_CROSS_BIAS
        } else {
            val warmed = leverArmCompensator.currentUpdateCount() >= MB_COMP_MIN_UPDATES &&
                crossBiasCount >= MB_COMP_MIN_CROSS_BIAS_STEPS
            val leverOk = leverArmCompensator.currentLeverArmMeters() >= MB_COMP_MIN_LEVER_ARM_M
            val asymOk = compApkAsym <= MB_COMP_EN_APK_ASYM && compAmpAsym <= MB_COMP_EN_AMP_ASYM &&
                abs(crossBiasEma) <= MB_COMP_EN_CROSS_BIAS
            warmed && leverOk && asymOk
        }
    }

    private fun isPelvicYawOk(latched: Boolean): Boolean {
        val wR1 = wDetRing.lag1Autocorrelation(); val wRms = wDetRing.centeredRms()
        val wAlt = wDetRing.signAlternationFraction()
        return if (latched) wR1 <= MB_SYM_EX_WR1 && wRms >= MB_SYM_EX_WRMS && wAlt >= MB_SYM_EX_WALT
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

    private fun pushModeBCompBalance(
        pairValid: Boolean, pairIsLeft: Boolean, pairW00: Double, pairDtAfterMs: Double
    ): Double? {
        if (pairValid) {
            if (pairIsLeft) {
                gctLeftRing.pushAndAverage(pairW00); stepAfterLeftRing.pushAndAverage(pairDtAfterMs)
                if (leftCount < SIDE_WIN) leftCount++
            } else {
                gctRightRing.pushAndAverage(pairW00); stepAfterRightRing.pushAndAverage(pairDtAfterMs)
                if (rightCount < SIDE_WIN) rightCount++
            }
        }
        if (leftCount < MIN_SIDE_STEPS || rightCount < MIN_SIDE_STEPS) return null
        val mL = gctLeftRing.currentMean(); val denomGct = mL + gctRightRing.currentMean()
        val tL = stepAfterLeftRing.currentMean(); val denomStep = tL + stepAfterRightRing.currentMean()
        val gctOk = denomGct.isFinite() && denomGct > 0.0; val stepOk = denomStep.isFinite() && denomStep > 0.0
        return if (!gctOk || !stepOk) null else {
            val pct = (HALF * (FULL_PCT * mL / denomGct + FULL_PCT * tL / denomStep)).coerceIn(MIN_BAL_PCT, MAX_BAL_PCT)
            (pct * ROUND_SCALE).roundToInt() / ROUND_SCALE
        }
    }

    private fun pushSideGctAndComputeBalance(isLeft: Boolean, gctMs: Double): Double? {
        if (isLeft) { gctLeftRing.pushAndAverage(gctMs); if (leftCount < SIDE_WIN) leftCount++ }
        else { gctRightRing.pushAndAverage(gctMs); if (rightCount < SIDE_WIN) rightCount++ }
        if (leftCount < MIN_SIDE_STEPS || rightCount < MIN_SIDE_STEPS) return null
        val mL = gctLeftRing.currentMean(); val denom = mL + gctRightRing.currentMean()
        return if (!denom.isFinite() || denom <= 0.0) null else {
            ((FULL_PCT * mL / denom).coerceIn(MIN_BAL_PCT, MAX_BAL_PCT) * ROUND_SCALE).roundToInt() / ROUND_SCALE
        }
    }

    private fun clearCompPairRings() {
        compWdRing.clear(); compApkRing.clear(); compAmpRing.clear()
        compW00Ring.clear(); compStepAfterRing.clear(); compPairMissCount = 0
    }

    private fun clearSideWindowsOnly() {
        gctLeftRing.clear(); gctRightRing.clear(); stepAfterLeftRing.clear(); stepAfterRightRing.clear()
        leftCount = 0; rightCount = 0
    }

    private fun meanRing(ring: DoubleArray, fromIdx: Int, toIdx: Int): Double {
        var sum = 0.0; var c = 0
        for (i in fromIdx..toIdx) { sum += ring[i % Dsp.HISTORY_CAPACITY]; c++ }
        return if (c > 0) sum / c else 0.0
    }
}
