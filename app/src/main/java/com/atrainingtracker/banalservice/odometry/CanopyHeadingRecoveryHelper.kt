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
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0/.
 */

package com.atrainingtracker.banalservice.odometry

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Two-tier canopy position/speed fallback decision for one GNSS epoch (`REQ-FIL-078.2`). */
data class CanopyFallbackDecision(
    val useFusedPosition: Boolean, val effLat: Double, val effLon: Double,
    val effAccuracyMeters: Double, val maxPositionAccuracyMeters: Double,
    val fallbackSpeedMps: Double, val fallbackSpeedVariance: Double, val isCanopyFallbackActive: Boolean
)

/** Measured-ENU pre-EKF canopy chord heading & Tier-2 speed estimate (`REQ-FIL-078.2`). */
data class CanopyChordResult(
    val seedHeadingRad: Double? = null, val seedHeadingVarRad2: Double = 0.0,
    val anchoredUpdateHeadingRad: Double? = null, val anchoredUpdateVarRad2: Double = 0.0,
    val canopySpeedMps: Double? = null, val canopySpeedVar: Double = 0.0
)

/**
 * Pure-Kotlin zero-allocation leaf-locked helper for post-stop/pocket-shift EKF heading unlock,
 * two-tier cadence-backed canopy fallback (`GNSS_FUSED` Tier 1 + relaxed raw GPS Tier 2), and
 * clean-sky / measured-ENU canopy chord-heading recovery (`REQ-FIL-078.1`, `REQ-FIL-078.2`).
 * Lock discipline: `@Synchronized` leaf lock; never invokes EKF, classifier, or host callbacks.
 */
@Suppress("MagicNumber", "ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
class CanopyHeadingRecoveryHelper {

    companion object {
        const val MIN_CADENCE_STRIDES_PER_MIN = 65.0; const val MIN_CONSECUTIVE_DEGRADED_FIXES = 3
        const val MAX_FUSED_FALLBACK_AGE_MS = 2_500L; const val MAX_FUSED_FALLBACK_LEAD_MS = 500L
        const val MAX_FUSED_FALLBACK_ACCURACY_M = 10.0
        const val BLACKOUT_MAX_FUSED_FALLBACK_ACCURACY_M = UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
        const val MIN_FUSED_EFFECTIVE_ACCURACY_M = 12.0; const val FUSED_ACCURACY_SCALE = 2.0
        const val FUSED_SPEED_VARIANCE = 1.0
        const val CANOPY_RELAXED_MAX_ACCURACY_M = UnicycleOdometryEkf.CANOPY_RELAXED_MAX_ACCURACY_METERS

        const val ROTVEC_SHIFT_MIN_DEG = 60.0; const val ROTVEC_SHIFT_DEBOUNCE_MS = 3_000L
        const val ROTVEC_MIN_SAMPLE_INTERVAL_MS = 500L; const val ROTVEC_MAX_GAP_MS = 3_000L
        private const val ROTVEC_RING_CAPACITY = 8
        private const val ROTVEC_WIN1_MIN_MS = 800L; private const val ROTVEC_WIN1_MAX_MS = 1_500L
        private const val ROTVEC_WIN1_TARGET_MS = 1_000L; private const val ROTVEC_WIN2_MIN_MS = 1_700L
        private const val ROTVEC_WIN2_MAX_MS = 2_600L; private const val ROTVEC_WIN2_TARGET_MS = 2_000L

        const val CANOPY_CHORD_WINDOW_MS = 12_000L; const val CANOPY_CHORD_MAX_STEP_GAP_MS = 5_000L
        const val CANOPY_CHORD_MIN_SAMPLES = 3; const val CANOPY_CHORD_MIN_DT_SEC = 3.0
        const val CANOPY_CHORD_MIN_NET_DIST_M = 10.0; const val CANOPY_CHORD_MIN_STRAIGHTNESS = 0.70
        const val CANOPY_CHORD_MIN_SPEED_MPS = 0.8; const val CANOPY_CHORD_MAX_SPEED_MPS = 8.0
        const val WALKING_CANOPY_CHORD_MIN_SPEED_MPS = 0.40; const val BLACKOUT_RAW_GNSS_SILENCE_MS = 3_000L
        const val CANOPY_SEED_HEADING_VAR_RAD2 = 0.25; private const val CANOPY_CHORD_RING_CAPACITY = 16
        private const val CANOPY_HEADING_MIN_VAR_RAD2 = 0.08; private const val CANOPY_HEADING_MAX_VAR_RAD2 = 0.50
        private const val CANOPY_ACCURACY_CAP_M = 25.0; private const val CANOPY_MIN_SPEED_VAR = 1.0
        private const val CANOPY_SPEED_SIGMA_SCALE = 0.25

        const val MAX_CLEAN_CHORD_ACCURACY_M = 15.0; private const val MAX_CLEAN_CHORD_AGE_SEC = 12.0
        private const val MIN_CLEAN_CHORD_DIST_M = 5.0; private const val MIN_CLEAN_CHORD_DT_SEC = 1.0
        private val EMPTY_CHORD = CanopyChordResult()
    }

    private var lastObservedMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    private var pendingPostShiftHeadingUnlock = false; private var lastShiftTriggerMs = Long.MIN_VALUE
    private val rvTs = LongArray(ROTVEC_RING_CAPACITY)
    private val rvX = DoubleArray(ROTVEC_RING_CAPACITY); private val rvY = DoubleArray(ROTVEC_RING_CAPACITY)
    private val rvZ = DoubleArray(ROTVEC_RING_CAPACITY); private val rvW = DoubleArray(ROTVEC_RING_CAPACITY)
    private var rvHead = 0; private var rvSize = 0
    private var hasFusedFix = false; private var fusedLat = Double.NaN; private var fusedLon = Double.NaN
    private var fusedSpeedMps = Double.NaN; private var fusedAccM = Double.NaN; private var fusedTsMs = Long.MIN_VALUE
    private var lastConsumedBlackoutFusedTsMs = Long.MIN_VALUE
    private var consecutiveDegradedRawFixes = 0
    private val chTs = LongArray(CANOPY_CHORD_RING_CAPACITY)
    private val chE = DoubleArray(CANOPY_CHORD_RING_CAPACITY); private val chN = DoubleArray(CANOPY_CHORD_RING_CAPACITY)
    private var chHead = 0; private var chSize = 0
    private var cleanChordEastM = Double.NaN; private var cleanChordNorthM = Double.NaN; private var cleanChordTsMs = 0L

    /** Atomically tracks mode transitions and returns `true` when heading covariance should unlock. */
    @Synchronized
    fun observeCarriageMode(newMode: PhoneCarriageMode): Boolean {
        val prev = lastObservedMode; lastObservedMode = newMode
        val activeLocomotion = newMode.isRunningMode() || newMode.isCyclingMode()
        val fromStopOrWalk = prev == PhoneCarriageMode.STATIONARY || prev == PhoneCarriageMode.WALKING_TRANSITION
        if (activeLocomotion && (fromStopOrWalk || pendingPostShiftHeadingUnlock)) {
            pendingPostShiftHeadingUnlock = false; clearChordRingsLocked(); return true
        }
        return false
    }

    /** Tracks 3/4-element `ROTVEC` quaternions for sustained `>= 60°` pocket shifts (`REQ-FIL-078.1`). */
    @Synchronized
    fun recordRotationVectorAndCheckShift(
        rotationVector: FloatArray, mode: PhoneCarriageMode, timestampMs: Long
    ): Boolean {
        if (!isShiftEligibleMode(mode)) { clearRotVecRingLocked(); return false }
        if (rotationVector.size < 3) return false
        val qx = rotationVector[0].toDouble()
        val qy = rotationVector[1].toDouble()
        val qz = rotationVector[2].toDouble()
        if (!qx.isFinite() || !qy.isFinite() || !qz.isFinite()) return false
        val qw = if (rotationVector.size >= 4 && rotationVector[3].isFinite()) rotationVector[3].toDouble()
        else sqrt(max(0.0, 1.0 - (qx * qx + qy * qy + qz * qz)))
        val normSq = qx * qx + qy * qy + qz * qz + qw * qw
        if (!normSq.isFinite() || normSq <= 1e-12) return false
        val inv = 1.0 / sqrt(normSq)
        val nx = qx * inv; val ny = qy * inv; val nz = qz * inv; val nw = qw * inv
        if (rvSize > 0) {
            val lastTs = rvTs[ringSlot(rvHead, rvSize - 1, ROTVEC_RING_CAPACITY)]
            if (timestampMs <= lastTs || (timestampMs - lastTs) > ROTVEC_MAX_GAP_MS) clearRotVecRingLocked()
            else if ((timestampMs - lastTs) < ROTVEC_MIN_SAMPLE_INTERVAL_MS) return false
        }
        appendRotVecLocked(timestampMs, nx, ny, nz, nw)
        val debounced = lastShiftTriggerMs != Long.MIN_VALUE &&
            (timestampMs - lastShiftTriggerMs) < ROTVEC_SHIFT_DEBOUNCE_MS
        if (debounced) return false
        val s1 = findWindowSlotLocked(timestampMs, ROTVEC_WIN1_MIN_MS, ROTVEC_WIN1_MAX_MS, ROTVEC_WIN1_TARGET_MS)
        val s2 = findWindowSlotLocked(timestampMs, ROTVEC_WIN2_MIN_MS, ROTVEC_WIN2_MAX_MS, ROTVEC_WIN2_TARGET_MS)
        if (s1 < 0 || s2 < 0) return false
        val a1 = quatAngleDeg(nx, ny, nz, nw, rvX[s1], rvY[s1], rvZ[s1], rvW[s1])
        val a2 = quatAngleDeg(nx, ny, nz, nw, rvX[s2], rvY[s2], rvZ[s2], rvW[s2])
        if (a1 < ROTVEC_SHIFT_MIN_DEG || a2 < ROTVEC_SHIFT_MIN_DEG) return false
        lastShiftTriggerMs = timestampMs
        return if (mode == PhoneCarriageMode.STATIONARY || mode == PhoneCarriageMode.WALKING_TRANSITION) {
            pendingPostShiftHeadingUnlock = true; false
        } else {
            clearChordRingsLocked(); true
        }
    }

    /** Records latest auxiliary `GNSS_FUSED` fix (resolved via non-clamping monotonic clock). */
    @Synchronized
    fun recordFallbackFusedFix(
        lat: Double, lon: Double, speedMps: Double, accuracyMeters: Double, timestampMs: Long
    ) {
        if (!lat.isFinite() || !lon.isFinite()) return
        if (!accuracyMeters.isFinite() || accuracyMeters <= 0.0) return
        if (hasFusedFix && timestampMs < fusedTsMs) return
        hasFusedFix = true; fusedLat = lat; fusedLon = lon; fusedAccM = accuracyMeters; fusedTsMs = timestampMs
        fusedSpeedMps = if (speedMps.isFinite() && speedMps >= 0.0) speedMps else Double.NaN
    }

    /** Resolves two-tier canopy fallback (`GNSS_FUSED` Tier 1 -> relaxed raw GPS Tier 2). */
    @Synchronized
    fun evaluateCanopyFallback(
        rawLat: Double, rawLon: Double, rawAccuracyMeters: Double, timestampMs: Long,
        isStationary: Boolean, isStationaryByClassifier: Boolean, isIndoorMode: Boolean,
        isWheelStationary: Boolean, isAccelAtRest: Boolean, activeMode: PhoneCarriageMode,
        imuCadenceStridesPerMin: Double, hasActiveRunFootstrike: Boolean,
        hasActivePocketWalking: Boolean = false
    ): CanopyFallbackDecision {
        val defaultMax = UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
        if (isStationary || isStationaryByClassifier || isIndoorMode) {
            consecutiveDegradedRawFixes = 0; clearChordRingsLocked()
            return passThrough(rawLat, rawLon, rawAccuracyMeters, defaultMax)
        }
        if (!rawAccuracyMeters.isFinite() || rawAccuracyMeters <= defaultMax) {
            consecutiveDegradedRawFixes = 0
            return passThrough(rawLat, rawLon, rawAccuracyMeters, defaultMax)
        }
        consecutiveDegradedRawFixes++
        val cadenceBacked = isCanopyCadenceBacked(
            activeMode, imuCadenceStridesPerMin, hasActiveRunFootstrike, hasActivePocketWalking
        )
        val blocked = isWheelStationary || isAccelAtRest
        if (!cadenceBacked || blocked || consecutiveDegradedRawFixes < MIN_CONSECUTIVE_DEGRADED_FIXES) {
            return passThrough(rawLat, rawLon, rawAccuracyMeters, defaultMax)
        }
        val fusedAgeMs = if (hasFusedFix && fusedTsMs != Long.MIN_VALUE) timestampMs - fusedTsMs else Long.MAX_VALUE
        val freshFused = hasFusedFix && fusedAgeMs in -MAX_FUSED_FALLBACK_LEAD_MS..MAX_FUSED_FALLBACK_AGE_MS
        if (freshFused && fusedAccM in 0.0001..MAX_FUSED_FALLBACK_ACCURACY_M) {
            val effAcc = max(MIN_FUSED_EFFECTIVE_ACCURACY_M, fusedAccM * FUSED_ACCURACY_SCALE)
                .coerceAtMost(defaultMax)
            return CanopyFallbackDecision(
                true, fusedLat, fusedLon, effAcc, defaultMax, fusedSpeedMps, FUSED_SPEED_VARIANCE, true
            )
        }
        return if (rawAccuracyMeters <= CANOPY_RELAXED_MAX_ACCURACY_M) {
            CanopyFallbackDecision(
                false, rawLat, rawLon, rawAccuracyMeters,
                CANOPY_RELAXED_MAX_ACCURACY_M, Double.NaN, Double.NaN, true
            )
        } else passThrough(rawLat, rawLon, rawAccuracyMeters, defaultMax)
    }

    @Synchronized
    fun consumeBlackoutFallbackFusedFix(
        tsMs: Long, lastRawGnssTsMs: Long, isStationary: Boolean, isIndoorMode: Boolean,
        isWheelStationary: Boolean, isAccelAtRest: Boolean, activeMode: PhoneCarriageMode,
        hasActivePocketWalking: Boolean
    ): CanopyFallbackDecision? {
        val blocked = isStationary || isIndoorMode
        if (blocked || isWheelStationary || isAccelAtRest) return null
        if (activeMode != PhoneCarriageMode.WALKING_TRANSITION || !hasActivePocketWalking) return null
        if (!hasFusedFix || fusedTsMs == Long.MIN_VALUE || fusedTsMs <= lastConsumedBlackoutFusedTsMs) return null
        val rawSilent = lastRawGnssTsMs != Long.MIN_VALUE && tsMs >= lastRawGnssTsMs &&
            (tsMs - lastRawGnssTsMs) >= BLACKOUT_RAW_GNSS_SILENCE_MS
        val fusedAgeMs = tsMs - fusedTsMs
        if (!rawSilent || fusedAccM !in 0.0001..BLACKOUT_MAX_FUSED_FALLBACK_ACCURACY_M ||
            fusedAgeMs !in -MAX_FUSED_FALLBACK_LEAD_MS..MAX_FUSED_FALLBACK_AGE_MS
        ) return null
        lastConsumedBlackoutFusedTsMs = fusedTsMs
        val maxAcc = UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
        val effAcc = max(MIN_FUSED_EFFECTIVE_ACCURACY_M, fusedAccM * FUSED_ACCURACY_SCALE).coerceAtMost(maxAcc)
        return CanopyFallbackDecision(
            true, fusedLat, fusedLon, effAcc, maxAcc, fusedSpeedMps, FUSED_SPEED_VARIANCE, true
        )
    }

    /** Ingests measured ENU `(effEastM, effNorthM)` BEFORE `runEkfLocationStep()` for canopy chord heading/speed. */
    @Synchronized
    fun recordMeasuredEnuAndEvaluateCanopyChord(
        effEastM: Double, effNorthM: Double, effAccuracyMeters: Double, timestampMs: Long,
        isCanopyActive: Boolean, isStationary: Boolean, isIndoorMode: Boolean,
        hasAnchoredHeading: Boolean, useFusedPosition: Boolean, hasBaselineEst: Boolean, wheelSuppresses6B: Boolean,
        minChordSpeedMps: Double = CANOPY_CHORD_MIN_SPEED_MPS
    ): CanopyChordResult {
        if (isStationary || isIndoorMode) { clearCanopyChordLocked(); return EMPTY_CHORD }
        if (!isCanopyActive || !isValidCanopyEnu(effEastM, effNorthM, effAccuracyMeters)) return EMPTY_CHORD
        if (chSize > 0) {
            val lastTs = chTs[ringSlot(chHead, chSize - 1, CANOPY_CHORD_RING_CAPACITY)]
            if (timestampMs <= lastTs || (timestampMs - lastTs) > CANOPY_CHORD_MAX_STEP_GAP_MS) clearCanopyChordLocked()
        }
        appendCanopyChordLocked(timestampMs, effEastM, effNorthM)
        val cutoff = timestampMs - CANOPY_CHORD_WINDOW_MS
        while (chSize > 1 && chTs[chHead] < cutoff) { chHead = (chHead + 1) % CANOPY_CHORD_RING_CAPACITY; chSize-- }
        if (chSize < CANOPY_CHORD_MIN_SAMPLES) return EMPTY_CHORD
        val dtSec = (timestampMs - chTs[chHead]) / 1000.0; if (dtSec < CANOPY_CHORD_MIN_DT_SEC) return EMPTY_CHORD
        val dE = effEastM - chE[chHead]; val dN = effNorthM - chN[chHead]
        val netDist = hypot(dE, dN); val pathDist = computeCanopyChordPathDistLocked()
        val straightness = if (pathDist > 1e-6) netDist / pathDist else 0.0; val speed = netDist / dtSec
        val minDist = if (minChordSpeedMps < CANOPY_CHORD_MIN_SPEED_MPS) 6.0 else CANOPY_CHORD_MIN_NET_DIST_M
        if (netDist < minDist || straightness < CANOPY_CHORD_MIN_STRAIGHTNESS || speed < minChordSpeedMps) {
            return EMPTY_CHORD
        }
        val headingRad = atan2(dN, dE); val cappedAcc = min(effAccuracyMeters, CANOPY_ACCURACY_CAP_M)
        val angSigma = atan2(cappedAcc, netDist)
        val updateVar = (angSigma * angSigma).coerceIn(CANOPY_HEADING_MIN_VAR_RAD2, CANOPY_HEADING_MAX_VAR_RAD2)
        val emitTier2Spd = !useFusedPosition && !hasBaselineEst && !wheelSuppresses6B
        val spdOut = if (emitTier2Spd) speed.coerceAtMost(CANOPY_CHORD_MAX_SPEED_MPS) else null
        val spdVar = if (emitTier2Spd) {
            max(CANOPY_MIN_SPEED_VAR, ((cappedAcc * CANOPY_SPEED_SIGMA_SCALE) / dtSec).let { it * it })
        } else 0.0
        retainLatestTwoCanopyChordLocked()
        return CanopyChordResult(
            if (!hasAnchoredHeading) headingRad else null, CANOPY_SEED_HEADING_VAR_RAD2,
            if (hasAnchoredHeading) headingRad else null, updateVar, spdOut, spdVar
        )
    }

    /** Evaluates clean-sky (`<= 15 m`) running/walking chord heading (post-step). */
    @Synchronized
    fun evaluateCleanSkyChord(
        eastM: Double, northM: Double, timestampMs: Long, profile: CarriageFilterProfile
    ): Double? {
        if (!cleanChordEastM.isFinite() || !cleanChordNorthM.isFinite() || cleanChordTsMs <= 0L) {
            updateCleanSkyChordAnchorLocked(eastM, northM, timestampMs); return null
        }
        val dE = eastM - cleanChordEastM; val dN = northM - cleanChordNorthM
        val dist = hypot(dE, dN); val dtSec = (timestampMs - cleanChordTsMs) / 1000.0
        if (dtSec <= 0.0 || dtSec > MAX_CLEAN_CHORD_AGE_SEC) {
            updateCleanSkyChordAnchorLocked(eastM, northM, timestampMs); return null
        }
        if (dist >= MIN_CLEAN_CHORD_DIST_M && dtSec >= MIN_CLEAN_CHORD_DT_SEC) {
            updateCleanSkyChordAnchorLocked(eastM, northM, timestampMs)
            return if ((dist / dtSec) >= profile.minChordHeadingSpeedMps) atan2(dN, dE) else null
        }
        return null
    }

    @Synchronized
    fun updateCleanSkyChordAnchor(eastM: Double, northM: Double, timestampMs: Long) =
        updateCleanSkyChordAnchorLocked(eastM, northM, timestampMs)

    @Synchronized fun clearCleanSkyChordAnchor() = clearCleanSkyChordLocked()
    @Synchronized fun clearChordAnchor() = clearChordRingsLocked()
    @Synchronized
    fun reset() {
        lastObservedMode = PhoneCarriageMode.UNKNOWN
        pendingPostShiftHeadingUnlock = false; lastShiftTriggerMs = Long.MIN_VALUE
        clearRotVecRingLocked(); hasFusedFix = false; fusedLat = Double.NaN; fusedLon = Double.NaN
        fusedSpeedMps = Double.NaN; fusedAccM = Double.NaN; fusedTsMs = Long.MIN_VALUE
        lastConsumedBlackoutFusedTsMs = Long.MIN_VALUE; consecutiveDegradedRawFixes = 0; clearChordRingsLocked()
    }

    private fun isCanopyCadenceBacked(
        m: PhoneCarriageMode, cad: Double, foot: Boolean, pocketWalk: Boolean
    ): Boolean = (m.isRunningMode() && ((cad.isFinite() && cad >= MIN_CADENCE_STRIDES_PER_MIN) || foot)) ||
        (m == PhoneCarriageMode.WALKING_TRANSITION && pocketWalk)
    private fun isValidCanopyEnu(e: Double, n: Double, acc: Double): Boolean =
        e.isFinite() && n.isFinite() && acc.isFinite() && acc in 0.0001..CANOPY_RELAXED_MAX_ACCURACY_M
    private fun isShiftEligibleMode(m: PhoneCarriageMode): Boolean = m == PhoneCarriageMode.STATIONARY ||
        m == PhoneCarriageMode.WALKING_TRANSITION || m == PhoneCarriageMode.BIKE_HANDLEBAR ||
        m == PhoneCarriageMode.BIKE_JERSEY_BACK || m == PhoneCarriageMode.RUN_WAIST_HIP
    private fun passThrough(lat: Double, lon: Double, acc: Double, maxAcc: Double) =
        CanopyFallbackDecision(false, lat, lon, acc, maxAcc, Double.NaN, Double.NaN, false)
    private fun appendRotVecLocked(ts: Long, x: Double, y: Double, z: Double, w: Double) {
        val s = if (rvSize < ROTVEC_RING_CAPACITY) ringSlot(rvHead, rvSize, ROTVEC_RING_CAPACITY).also { rvSize++ }
        else rvHead.also { rvHead = (rvHead + 1) % ROTVEC_RING_CAPACITY }
        rvTs[s] = ts; rvX[s] = x; rvY[s] = y; rvZ[s] = z; rvW[s] = w
    }
    private fun findWindowSlotLocked(nowMs: Long, minMs: Long, maxMs: Long, targetMs: Long): Int {
        var bestSlot = -1; var bestErr = Long.MAX_VALUE
        for (i in 0 until rvSize - 1) {
            val s = ringSlot(rvHead, i, ROTVEC_RING_CAPACITY); val dt = nowMs - rvTs[s]
            if (dt in minMs..maxMs) { val err = abs(dt - targetMs); if (err < bestErr) { bestErr = err; bestSlot = s } }
        }
        return bestSlot
    }
    private fun quatAngleDeg(
        x1: Double, y1: Double, z1: Double, w1: Double, x2: Double, y2: Double, z2: Double, w2: Double
    ): Double = Math.toDegrees(2.0 * acos(abs(x1 * x2 + y1 * y2 + z1 * z2 + w1 * w2).coerceIn(0.0, 1.0)))
    private fun appendCanopyChordLocked(ts: Long, e: Double, n: Double) {
        val s = if (chSize < CANOPY_CHORD_RING_CAPACITY) {
            ringSlot(chHead, chSize, CANOPY_CHORD_RING_CAPACITY).also { chSize++ }
        } else chHead.also { chHead = (chHead + 1) % CANOPY_CHORD_RING_CAPACITY }
        chTs[s] = ts; chE[s] = e; chN[s] = n
    }
    private fun computeCanopyChordPathDistLocked(): Double {
        var d = 0.0
        for (i in 1 until chSize) {
            val p = ringSlot(chHead, i - 1, CANOPY_CHORD_RING_CAPACITY)
            val c = ringSlot(chHead, i, CANOPY_CHORD_RING_CAPACITY)
            d += hypot(chE[c] - chE[p], chN[c] - chN[p])
        }
        return d
    }
    private fun retainLatestTwoCanopyChordLocked() {
        while (chSize > 2) { chHead = (chHead + 1) % CANOPY_CHORD_RING_CAPACITY; chSize-- }
    }
    private fun updateCleanSkyChordAnchorLocked(e: Double, n: Double, ts: Long) {
        cleanChordEastM = e; cleanChordNorthM = n; cleanChordTsMs = ts
    }
    private fun clearRotVecRingLocked() { rvHead = 0; rvSize = 0 }
    private fun clearCanopyChordLocked() { chHead = 0; chSize = 0 }
    private fun clearCleanSkyChordLocked() {
        cleanChordEastM = Double.NaN; cleanChordNorthM = Double.NaN; cleanChordTsMs = 0L
    }
    private fun clearChordRingsLocked() { clearCanopyChordLocked(); clearCleanSkyChordLocked() }
    private fun ringSlot(head: Int, index: Int, cap: Int): Int = (head + index) % cap
}
