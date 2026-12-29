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

package com.atrainingtracker.banalservice.devices.radar

import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Result of projecting a 2D radar target into the rider's breadcrumb road frame (`REQ-TRK-105.1`). */
data class RoadFrameProjection(
    val roadLateralMeters: Float,
    val yawRateRadPs: Double,
    val roadArcDistanceMeters: Float = Float.NaN
)

/** Rider turn / roundabout maneuver summary over a recent pose window (`REQ-CON-030.4.2`). */
data class RiderTurnSnapshot(val absHeadingDeltaRad: Double = 0.0, val absSustainedYawRateRadPs: Double = 0.0)

/**
 * Pure-JVM, leaf-locked ring buffer of recent timestamped ENU rider poses fed by `ATT-Fused`
 * (`REQ-TRK-105.1`, `ATT-10548`): `160`-slot spatial polyline (`>= 2.0 m`) + `64`-slot recent poses
 * (`>= 40 ms`, `< 8 KB` heap, zero 50-Hz hot-path allocations, strictly leaf [trailLock]).
 */
@Suppress("MagicNumber")
class RadarPoseTrailBuffer {
    companion object {
        const val BREADCRUMB_CAPACITY = 160; const val RECENT_POSE_CAPACITY = 64
        const val MIN_BREADCRUMB_SPACING_METERS = 2.0; const val MIN_TIP_SEGMENT_METERS = 0.1
        const val MIN_RECENT_POSE_INTERVAL_MS = 40L; const val DEFAULT_LATENCY_OFFSET_MS = 150L
        const val MAX_LATENCY_OFFSET_MS = 500L; const val MIN_PROJECTION_SPEED_MPS = 1.5
        const val MAX_POSE_STALENESS_MS = 1_500L; const val MAX_OUT_OF_ORDER_SKEW_MS = 2_000L
        const val MAX_POSE_GAP_MS = 5_000L; const val MAX_POSITION_JUMP_METERS = 50.0
        const val MAX_PROJECTED_LATERAL_METERS = 20.0; const val MAX_YAW_RATE_RADPS = 5.0
        private const val SEARCH_BACK_FACTOR = 0.30; private const val SEARCH_BACK_MIN_M = 12.0
        private const val SEARCH_BACK_MAX_M = 35.0; private const val SEARCH_FWD_FACTOR = 0.20
        private const val SEARCH_FWD_MIN_M = 10.0; private const val SEARCH_FWD_MAX_M = 25.0
        private const val MIN_SEGMENT_LEN_SQ = 1e-6; private const val MAX_BOUNDARY_OVERSHOOT_METERS = 0.5
        const val TANGENT_CHORD_STEP_METERS = 4.0; const val MIN_TANGENT_SPAN_METERS = 2.0
        const val MIN_CHORD_DISPLACEMENT_METERS = 0.5; const val MAX_CHORD_TURN_RAD = PI / 2.0
        private const val MIN_CURVATURE_EXTRAP_RAD = 0.015; private const val FULL_CURVATURE_EXTRAP_RAD = 0.035
        private const val MIN_SHARP_CURVE_BEND_RAD = 0.045; private const val FULL_SHARP_CURVE_BEND_RAD = 0.105
        const val STEER_EXCURSION_DEADBAND_RAD = 0.035; const val STEER_EXCURSION_TAU_SEC = 0.50
        const val DEFAULT_TURN_WINDOW_MS = 2_000L; const val MIN_TURN_WINDOW_SPAN_MS = 300L
        val POST_TURN_HEADING_DIVERGENCE_RAD: Double = Math.toRadians(35.0)
        const val POST_TURN_DIVERGENT_LATERAL_MIN_M = 3.0
        const val MAX_PROJECTION_EXPANSION_LATERAL_M = 5.0
        const val MAX_PROJECTION_EXPANSION_DELTA_M = 3.0
        private const val MIN_ARC_DENOM_METERS = 1e-9

        /** Zero-safe minmod limiter: `0.0` on opposing signs, else smaller magnitude with common sign. */
        internal fun minmod(a: Double, b: Double): Double = when {
            !a.isFinite() || !b.isFinite() || a * b <= 0.0 -> 0.0
            a > 0.0 -> min(a, b)
            else -> -min(-a, -b)
        }

        /** Combines interpolated yaw rate with deadband-gated steering excursion (`REQ-TRK-105.1`, zero-safe sign). */
        internal fun computeEffectiveYawRate(
            poseYawRateRadPs: Double, poseHeadingRad: Double, frameHeadingRad: Double
        ): Double {
            val finite = poseYawRateRadPs.isFinite() && poseHeadingRad.isFinite() && frameHeadingRad.isFinite()
            if (!finite) return 0.0
            val steerDelta = abs(UnicycleOdometryEkf.normalizeAngle(poseHeadingRad - frameHeadingRad))
            val steerOmega = (steerDelta - STEER_EXCURSION_DEADBAND_RAD).coerceAtLeast(0.0) / STEER_EXCURSION_TAU_SEC
            val mag = max(abs(poseYawRateRadPs), steerOmega).coerceAtMost(MAX_YAW_RATE_RADPS)
            return if (poseYawRateRadPs < 0.0) -mag else mag
        }
    }

    private data class InterpolatedPose(
        val eastM: Double, val northM: Double, val headingRad: Double,
        val speedMps: Double, val yawRateRadPs: Double, val carriageModeCode: Int, val arcLengthM: Double
    )

    private val trailLock = Any()
    private val crumbEast = DoubleArray(BREADCRUMB_CAPACITY)
    private val crumbNorth = DoubleArray(BREADCRUMB_CAPACITY)
    private val crumbArc = DoubleArray(BREADCRUMB_CAPACITY)
    private val scratchP1 = DoubleArray(2); private val scratchP2 = DoubleArray(2)
    private val scratchP4 = DoubleArray(2); private val scratchProjArc = DoubleArray(1)
    private var crumbHead: Int = 0
    private var crumbSize: Int = 0

    private val poseTs = LongArray(RECENT_POSE_CAPACITY)
    private val poseEast = DoubleArray(RECENT_POSE_CAPACITY)
    private val poseNorth = DoubleArray(RECENT_POSE_CAPACITY)
    private val poseHeading = DoubleArray(RECENT_POSE_CAPACITY)
    private val poseSpeed = DoubleArray(RECENT_POSE_CAPACITY)
    private val poseYawRate = DoubleArray(RECENT_POSE_CAPACITY)
    private val poseCarriageCode = IntArray(RECENT_POSE_CAPACITY)
    private val poseArc = DoubleArray(RECENT_POSE_CAPACITY)
    private var poseHead: Int = 0
    private var poseSize: Int = 0

    private var hasPose: Boolean = false
    private var latestTs: Long = 0L
    private var latestEast: Double = 0.0
    private var latestNorth: Double = 0.0
    private var latestHeading: Double = 0.0
    private var latestSpeed: Double = 0.0
    private var latestYawRate: Double = 0.0
    private var latestCarriageCode: Int = PhoneCarriageMode.UNKNOWN.code
    private var totalArcLengthM: Double = 0.0

    /**
     * Appends an EKF rider pose in local ENU (`REQ-TRK-105.1`); ignores small multi-stream skew (`<= 2 s`)
     * and auto-clears on rewinds (`> 2 s`), gaps (`> 5 s`), or ENU jumps (`> 50 m`).
     */
    fun recordPose(
        timestampMs: Long, eastM: Double, northM: Double, headingRad: Double,
        speedMps: Double, yawRateRadPs: Double, carriageMode: PhoneCarriageMode
    ) {
        if (!isFinitePose(eastM, northM, headingRad, speedMps, yawRateRadPs)) return
        val normalizedHeading = UnicycleOdometryEkf.normalizeAngle(headingRad)
        val safeSpeed = speedMps.coerceAtLeast(0.0)
        val safeYawRate = yawRateRadPs.coerceIn(-MAX_YAW_RATE_RADPS, MAX_YAW_RATE_RADPS)
        synchronized(trailLock) {
            if (hasPose) {
                val dtMs = timestampMs - latestTs
                if (dtMs < 0L) {
                    if (-dtMs <= MAX_OUT_OF_ORDER_SKEW_MS) return
                    clearLocked()
                } else if (dtMs > MAX_POSE_GAP_MS) {
                    clearLocked()
                }
            }
            if (hasPose) {
                val stepM = hypot(eastM - latestEast, northM - latestNorth)
                if (stepM > MAX_POSITION_JUMP_METERS) clearLocked() else totalArcLengthM += stepM
            }
            hasPose = true; latestTs = timestampMs; latestEast = eastM; latestNorth = northM
            latestHeading = normalizedHeading; latestSpeed = safeSpeed
            latestYawRate = safeYawRate; latestCarriageCode = carriageMode.code
            appendRecentPoseLocked()
            appendBreadcrumbIfMovedLocked(eastM, northM, totalArcLengthM)
        }
    }

    /** Clears all stored poses and breadcrumbs (EKF reset, pause-resume, re-anchor, or shutdown). */
    fun clear() = synchronized(trailLock) { clearLocked() }

    /** Returns `|latestYawRate|` when fresh (`<= 1.5 s`), `BIKE_HANDLEBAR`, and `>= 1.5 m/s`; else `0.0`. */
    fun queryLatestEligibleYawRateAbs(nowMs: Long): Double = synchronized(trailLock) {
        val ageMs = nowMs - latestTs
        val fresh = hasPose && ageMs in -MAX_OUT_OF_ORDER_SKEW_MS..MAX_POSE_STALENESS_MS
        val eligible = fresh &&
            latestCarriageCode == PhoneCarriageMode.BIKE_HANDLEBAR.code &&
            latestSpeed >= MIN_PROJECTION_SPEED_MPS
        if (eligible) abs(latestYawRate) else 0.0
    }

    /** Queries net `|Δheading|` and signed mean `|yawRate|` over `windowMs` (`REQ-CON-030.4.2`). */
    @JvmOverloads
    fun queryRecentTurnSnapshot(nowMs: Long, windowMs: Long = DEFAULT_TURN_WINDOW_MS): RiderTurnSnapshot =
        synchronized(trailLock) {
            val ageMs = nowMs - latestTs
            val freshPose = hasPose && poseSize >= 2 && ageMs in -MAX_OUT_OF_ORDER_SKEW_MS..MAX_POSE_STALENESS_MS
            if (!freshPose || latestSpeed < MIN_PROJECTION_SPEED_MPS || windowMs <= 0L) {
                return@synchronized RiderTurnSnapshot()
            }
            val cutoffTs = latestTs - windowMs
            var oldestHeading = latestHeading; var oldestTs = latestTs
            var weightedYawSum = 0.0; var totalDtSec = 0.0
            var nextTs = latestTs; var nextYaw = latestYawRate; var nextHeading = latestHeading
            for (i in poseSize - 1 downTo 0) {
                val idx = (poseHead + i) % RECENT_POSE_CAPACITY
                val ts = poseTs[idx]; val yaw = poseYawRate[idx]; val h = poseHeading[idx]
                if (ts < nextTs) {
                    val segStart = max(ts, cutoffTs); val dtSec = (nextTs - segStart) / 1_000.0
                    val frac = ((segStart - ts).toDouble() / (nextTs - ts).toDouble()).coerceIn(0.0, 1.0)
                    val dh = UnicycleOdometryEkf.normalizeAngle(nextHeading - h)
                    oldestHeading = UnicycleOdometryEkf.normalizeAngle(h + frac * dh)
                    oldestTs = segStart; weightedYawSum += 0.5 * (yaw + frac * (nextYaw - yaw) + nextYaw) * dtSec
                    totalDtSec += dtSec; nextTs = ts; nextYaw = yaw; nextHeading = h
                }
                if (ts <= cutoffTs) break
            }
            if ((latestTs - oldestTs) < MIN_TURN_WINDOW_SPAN_MS || totalDtSec <= 0.0) {
                return@synchronized RiderTurnSnapshot()
            }
            val d = abs(UnicycleOdometryEkf.normalizeAngle(latestHeading - oldestHeading))
            val w = abs(weightedYawSum / totalDtSec)
            RiderTurnSnapshot(if (d.isFinite()) d else 0.0, if (w.isFinite()) w else 0.0)
        }

    /**
     * Projects a 2D radar target (`rangeMeters > 0`, `lateralOffsetMeters` negative = left, positive = right)
     * into ENU at `nowMs - latencyOffsetMs` and returns bounded signed cross-track distance (`REQ-TRK-105.1`).
     */
    @JvmOverloads
    fun projectTargetToRoadFrame(
        rangeMeters: Float, lateralOffsetMeters: Float, nowMs: Long,
        latencyOffsetMs: Long = DEFAULT_LATENCY_OFFSET_MS
    ): RoadFrameProjection? {
        val validInput = rangeMeters.isFinite() && lateralOffsetMeters.isFinite() && rangeMeters > 0f
        if (!validInput) return null
        val tauMs = latencyOffsetMs.coerceIn(0L, MAX_LATENCY_OFFSET_MS)
        return synchronized(trailLock) {
            projectTargetLocked(rangeMeters.toDouble(), lateralOffsetMeters.toDouble(), nowMs, tauMs)
        }
    }

    private fun projectTargetLocked(d: Double, x: Double, nowMs: Long, tauMs: Long): RoadFrameProjection? {
        val ageMs = nowMs - latestTs
        val trailFresh = hasPose && crumbSize > 0 && ageMs in -MAX_OUT_OF_ORDER_SKEW_MS..MAX_POSE_STALENESS_MS
        val pose = (if (trailFresh) interpolatePoseLocked(nowMs - tauMs) else null) ?: return null
        val eligible = pose.carriageModeCode == PhoneCarriageMode.BIKE_HANDLEBAR.code &&
            pose.speedMps >= MIN_PROJECTION_SPEED_MPS
        return if (eligible) projectEligibleTargetLocked(pose, d, x) else null
    }

    private fun projectEligibleTargetLocked(pose: InterpolatedPose, d: Double, x: Double): RoadFrameProjection? {
        val dEuclid = hypot(d, x)
        val hasEnoughTrail = pose.arcLengthM - crumbArc[crumbHead] >= dEuclid
        val frameHeadingRad = resolveRearFrameHeadingLocked(pose)
        val cosH = cos(frameHeadingRad); val sinH = sin(frameHeadingRad)
        val targetE = pose.eastM - d * cosH + x * sinH
        val targetN = pose.northM - d * sinH - x * cosH
        val signedLateral = (if (hasEnoughTrail && targetE.isFinite() && targetN.isFinite()) {
            computeBoundedSignedCrossTrackLocked(targetE, targetN, pose.arcLengthM, dEuclid, frameHeadingRad, x)
        } else null) ?: return null
        val effectiveYaw = computeEffectiveYawRate(pose.yawRateRadPs, pose.headingRad, frameHeadingRad)
        val projArc = scratchProjArc[0]
        val roadArcDistM = if (projArc.isFinite()) {
            (pose.arcLengthM - projArc).coerceAtLeast(0.0).toFloat()
        } else {
            Float.NaN
        }
        return if (signedLateral.isFinite() && abs(signedLateral) <= MAX_PROJECTED_LATERAL_METERS) {
            RoadFrameProjection(
                roadLateralMeters = signedLateral.toFloat(),
                yawRateRadPs = effectiveYaw,
                roadArcDistanceMeters = roadArcDistM
            )
        } else null
    }

    /** Derives rear-frame trail-tangent boresight at latency-compensated [pose] tip (`REQ-TRK-105.1`). */
    private fun resolveRearFrameHeadingLocked(pose: InterpolatedPose): Double {
        val span = pose.arcLengthM - crumbArc[crumbHead]
        val resolved = when {
            !span.isFinite() || span < MIN_TANGENT_SPAN_METERS -> pose.headingRad
            span >= 2.0 * TANGENT_CHORD_STEP_METERS ->
                resolveOsculatingHeadingLocked(pose, span >= 4.0 * TANGENT_CHORD_STEP_METERS)
            else -> chordHeadingOrNaN(crumbEast[crumbHead], crumbNorth[crumbHead], pose.eastM, pose.northM)
        }
        return if (resolved.isFinite()) resolved else pose.headingRad
    }

    private fun resolveOsculatingHeadingLocked(pose: InterpolatedPose, allowMultiScale: Boolean): Double {
        val l = TANGENT_CHORD_STEP_METERS
        val ok12 = sampleTrailPointAtArcLocked(pose.arcLengthM - l, pose, scratchP1) &&
            sampleTrailPointAtArcLocked(pose.arcLengthM - 2.0 * l, pose, scratchP2)
        val p1 = if (ok12) chordHeadingOrNaN(scratchP1[0], scratchP1[1], pose.eastM, pose.northM) else Double.NaN
        val p2 = if (ok12) chordHeadingOrNaN(scratchP2[0], scratchP2[1], scratchP1[0], scratchP1[1]) else Double.NaN
        val dpsiShort = normalizedDiffOrNaN(p1, p2)
        if (!dpsiShort.isFinite() || abs(dpsiShort) > MAX_CHORD_TURN_RAD) return pose.headingRad
        val hOsc = UnicycleOdometryEkf.normalizeAngle(p1 + 0.5 * dpsiShort)
        return if (allowMultiScale) refineMultiScaleHeadingLocked(pose, p1, dpsiShort, hOsc) else hOsc
    }

    private fun refineMultiScaleHeadingLocked(
        pose: InterpolatedPose, p1: Double, dpsiShort: Double, hOsc: Double
    ): Double {
        val farArc = pose.arcLengthM - 4.0 * TANGENT_CHORD_STEP_METERS
        if (!sampleTrailPointAtArcLocked(farArc, pose, scratchP4)) return hOsc
        val pMid = chordHeadingOrNaN(scratchP2[0], scratchP2[1], pose.eastM, pose.northM)
        val pBack = chordHeadingOrNaN(scratchP4[0], scratchP4[1], scratchP2[0], scratchP2[1])
        val pLong = chordHeadingOrNaN(scratchP4[0], scratchP4[1], pose.eastM, pose.northM)
        val dpsiLong = normalizedDiffOrNaN(pMid, pBack)
        return if (pLong.isFinite() && dpsiLong.isFinite() && abs(dpsiLong) <= MAX_CHORD_TURN_RAD) {
            blendMultiScaleTangent(p1, pLong, dpsiShort, dpsiLong, hOsc)
        } else hOsc
    }

    private fun normalizedDiffOrNaN(a: Double, b: Double): Double =
        if (a.isFinite() && b.isFinite()) UnicycleOdometryEkf.normalizeAngle(a - b) else Double.NaN

    private fun blendMultiScaleTangent(
        p1: Double, pLong: Double, dpsiShort: Double, dpsiLong: Double, hOsc: Double
    ): Double {
        val kRaw = minmod(dpsiLong, 2.0 * dpsiShort)
        val kGate = ((abs(kRaw) - MIN_CURVATURE_EXTRAP_RAD) / (FULL_CURVATURE_EXTRAP_RAD - MIN_CURVATURE_EXTRAP_RAD))
            .coerceIn(0.0, 1.0)
        val hBase = UnicycleOdometryEkf.normalizeAngle(pLong + kGate * kRaw)
        val bend = abs(UnicycleOdometryEkf.normalizeAngle(p1 - pLong))
        val w = ((bend - MIN_SHARP_CURVE_BEND_RAD) / (FULL_SHARP_CURVE_BEND_RAD - MIN_SHARP_CURVE_BEND_RAD))
            .coerceIn(0.0, 1.0)
        return UnicycleOdometryEkf.normalizeAngle(hBase + w * UnicycleOdometryEkf.normalizeAngle(hOsc - hBase))
    }

    private fun sampleTrailPointAtArcLocked(targetArcM: Double, pose: InterpolatedPose, outXY: DoubleArray): Boolean {
        if (!isValidTrailArcTargetLocked(targetArcM, pose)) return false
        var hiE = pose.eastM; var hiN = pose.northM; var hiArc = pose.arcLengthM
        var found = false; var i = crumbSize - 1
        while (i >= 0 && !found) {
            val idx = (crumbHead + i) % BREADCRUMB_CAPACITY; val arcI = crumbArc[idx]
            if (arcI < pose.arcLengthM) {
                if (arcI <= targetArcM) { found = writeBracketPoint(idx, hiE, hiN, hiArc, targetArcM, outXY); i = 0 }
                else { hiE = crumbEast[idx]; hiN = crumbNorth[idx]; hiArc = arcI }
            }
            i--
        }
        return found
    }

    private fun isValidTrailArcTargetLocked(targetArcM: Double, pose: InterpolatedPose): Boolean =
        crumbSize > 0 && targetArcM.isFinite() && pose.arcLengthM.isFinite() &&
            crumbArc[crumbHead].isFinite() && targetArcM >= crumbArc[crumbHead] && targetArcM <= pose.arcLengthM

    @Suppress("LongParameterList")
    private fun writeBracketPoint(
        idx: Int, hiE: Double, hiN: Double, hiArc: Double, targetArcM: Double, outXY: DoubleArray
    ): Boolean {
        val arcI = crumbArc[idx]; val denom = hiArc - arcI
        val frac = if (denom > MIN_ARC_DENOM_METERS) ((targetArcM - arcI) / denom).coerceIn(0.0, 1.0) else 0.0
        val e = crumbEast[idx] + frac * (hiE - crumbEast[idx]); val n = crumbNorth[idx] + frac * (hiN - crumbNorth[idx])
        val ok = e.isFinite() && n.isFinite()
        if (ok) { outXY[0] = e; outXY[1] = n }
        return ok
    }

    private fun chordHeadingOrNaN(fromE: Double, fromN: Double, toE: Double, toN: Double): Double {
        val dE = toE - fromE; val dN = toN - fromN; val lenSq = dE * dE + dN * dN
        val minSq = MIN_CHORD_DISPLACEMENT_METERS * MIN_CHORD_DISPLACEMENT_METERS
        return if (dE.isFinite() && dN.isFinite() && lenSq >= minSq) atan2(dN, dE) else Double.NaN
    }

    internal fun breadcrumbCountForTest(): Int = synchronized(trailLock) { crumbSize }
    internal fun recentPoseCountForTest(): Int = synchronized(trailLock) { poseSize }
    internal fun totalArcLengthForTest(): Double = synchronized(trailLock) { totalArcLengthM }

    private fun clearLocked() {
        crumbHead = 0; crumbSize = 0; poseHead = 0; poseSize = 0
        hasPose = false; latestTs = 0L; latestEast = 0.0; latestNorth = 0.0
        latestHeading = 0.0; latestSpeed = 0.0; latestYawRate = 0.0
        latestCarriageCode = PhoneCarriageMode.UNKNOWN.code; totalArcLengthM = 0.0
    }

    private fun appendRecentPoseLocked() {
        var shouldAppend = true
        if (poseSize > 0) {
            val tailIdx = (poseHead + poseSize - 1) % RECENT_POSE_CAPACITY
            val dt = latestTs - poseTs[tailIdx]
            if (dt == 0L) { writeLatestToRecentPoseSlotLocked(tailIdx); shouldAppend = false }
            else if (dt < MIN_RECENT_POSE_INTERVAL_MS) shouldAppend = false
        }
        if (shouldAppend) {
            val insertIdx = if (poseSize < RECENT_POSE_CAPACITY) {
                (poseHead + poseSize++) % RECENT_POSE_CAPACITY
            } else {
                poseHead.also { poseHead = (poseHead + 1) % RECENT_POSE_CAPACITY }
            }
            writeLatestToRecentPoseSlotLocked(insertIdx)
        }
    }

    private fun writeLatestToRecentPoseSlotLocked(idx: Int) {
        poseTs[idx] = latestTs; poseEast[idx] = latestEast; poseNorth[idx] = latestNorth
        poseHeading[idx] = latestHeading; poseSpeed[idx] = latestSpeed; poseYawRate[idx] = latestYawRate
        poseCarriageCode[idx] = latestCarriageCode; poseArc[idx] = totalArcLengthM
    }

    private fun appendBreadcrumbIfMovedLocked(eastM: Double, northM: Double, arcLengthM: Double) {
        if (crumbSize > 0) {
            val tailIdx = (crumbHead + crumbSize - 1) % BREADCRUMB_CAPACITY
            if (hypot(eastM - crumbEast[tailIdx], northM - crumbNorth[tailIdx]) < MIN_BREADCRUMB_SPACING_METERS) return
        }
        val insertIdx = if (crumbSize < BREADCRUMB_CAPACITY) {
            (crumbHead + crumbSize++) % BREADCRUMB_CAPACITY
        } else {
            crumbHead.also { crumbHead = (crumbHead + 1) % BREADCRUMB_CAPACITY }
        }
        crumbEast[insertIdx] = eastM; crumbNorth[insertIdx] = northM; crumbArc[insertIdx] = arcLengthM
    }

    private fun interpolatePoseLocked(queryTs: Long): InterpolatedPose? {
        if (poseSize == 0) return null
        val lastIdx = (poseHead + poseSize - 1) % RECENT_POSE_CAPACITY
        val lastRingTs = poseTs[lastIdx]
        val firstTs = poseTs[poseHead]
        return when {
            queryTs >= latestTs -> InterpolatedPose(
                latestEast, latestNorth, latestHeading, latestSpeed, latestYawRate, latestCarriageCode, totalArcLengthM
            )
            queryTs >= lastRingTs && latestTs > lastRingTs -> lerpFromRingToLatestLocked(
                lastIdx, (queryTs - lastRingTs).toDouble() / (latestTs - lastRingTs).toDouble()
            )
            queryTs <= firstTs -> if (firstTs - queryTs > MAX_POSE_STALENESS_MS) null else InterpolatedPose(
                poseEast[poseHead], poseNorth[poseHead], poseHeading[poseHead], poseSpeed[poseHead],
                poseYawRate[poseHead], poseCarriageCode[poseHead], poseArc[poseHead]
            )
            else -> interpolateRingBracketLocked(queryTs)
        }
    }

    private fun lerpFromRingToLatestLocked(idxA: Int, frac: Double): InterpolatedPose = lerpPose(
        poseEast[idxA], poseNorth[idxA], poseHeading[idxA], poseSpeed[idxA], poseYawRate[idxA], poseArc[idxA],
        latestEast, latestNorth, latestHeading, latestSpeed, latestYawRate, latestCarriageCode, totalArcLengthM, frac
    )

    private fun interpolateRingBracketLocked(queryTs: Long): InterpolatedPose? {
        var result: InterpolatedPose? = null
        var i = poseSize - 2
        while (i >= 0 && result == null) {
            val idxA = (poseHead + i) % RECENT_POSE_CAPACITY
            val tsA = poseTs[idxA]
            if (tsA <= queryTs) {
                val idxB = (poseHead + i + 1) % RECENT_POSE_CAPACITY
                val frac = ((queryTs - tsA).toDouble() / (poseTs[idxB] - tsA).coerceAtLeast(1L)).coerceIn(0.0, 1.0)
                result = lerpPose(
                    poseEast[idxA], poseNorth[idxA], poseHeading[idxA], poseSpeed[idxA], poseYawRate[idxA],
                    poseArc[idxA], poseEast[idxB], poseNorth[idxB], poseHeading[idxB], poseSpeed[idxB],
                    poseYawRate[idxB], poseCarriageCode[idxB], poseArc[idxB], frac
                )
            }
            i--
        }
        return result
    }

    @Suppress("LongParameterList")
    private fun lerpPose(
        eA: Double, nA: Double, hA: Double, vA: Double, wA: Double, arcA: Double,
        eB: Double, nB: Double, hB: Double, vB: Double, wB: Double, modeB: Int, arcB: Double, frac: Double
    ): InterpolatedPose = InterpolatedPose(
        eastM = eA + frac * (eB - eA),
        northM = nA + frac * (nB - nA),
        headingRad = UnicycleOdometryEkf.normalizeAngle(hA + frac * UnicycleOdometryEkf.normalizeAngle(hB - hA)),
        speedMps = vA + frac * (vB - vA),
        yawRateRadPs = wA + frac * (wB - wA),
        carriageModeCode = modeB,
        arcLengthM = arcA + frac * (arcB - arcA)
    )

    @Suppress("LongParameterList")
    private fun computeBoundedSignedCrossTrackLocked(
        targetE: Double, targetN: Double, riderArcM: Double, dEuclid: Double,
        frameHeadingRad: Double, rawLat: Double
    ): Double? {
        val sTarget = riderArcM - dEuclid
        val sMin = sTarget - (SEARCH_BACK_FACTOR * dEuclid).coerceIn(SEARCH_BACK_MIN_M, SEARCH_BACK_MAX_M)
        val sMax = sTarget + (SEARCH_FWD_FACTOR * dEuclid).coerceIn(SEARCH_FWD_MIN_M, SEARCH_FWD_MAX_M)
        var bestDistSq = Double.POSITIVE_INFINITY
        var bestSigned = Double.NaN; var bestSegHeading = Double.NaN; var bestProjArc = Double.NaN
        var evalCount = 0; var bestEvalIdx = -1; var bestRawS = 0.0; var bestSegLen = 0.0

        fun evaluateSegment(aE: Double, aN: Double, arcA: Double, bE: Double, bN: Double, arcB: Double) {
            if (arcB < sMin || arcA > sMax) return
            val dx = bE - aE; val dy = bN - aN; val lenSq = dx * dx + dy * dy
            if (lenSq < MIN_SEGMENT_LEN_SQ) return
            val evalIdx = evalCount++
            val rawS = ((targetE - aE) * dx + (targetN - aN) * dy) / lenSq
            val s = rawS.coerceIn(0.0, 1.0)
            val deltaE = targetE - (aE + s * dx); val deltaN = targetN - (aN + s * dy)
            val distSq = deltaE * deltaE + deltaN * deltaN
            if (distSq < bestDistSq) {
                val segLen = sqrt(lenSq); val invLen = 1.0 / segLen
                bestDistSq = distSq; bestEvalIdx = evalIdx; bestRawS = rawS; bestSegLen = segLen
                val signedPerp = deltaE * (dy * invLen) - deltaN * (dx * invLen)
                bestSigned = signedSegmentOffset(s, signedPerp, distSq)
                bestSegHeading = atan2(dy, dx)
                bestProjArc = arcA + s * (arcB - arcA)
            }
        }

        for (i in 0 until crumbSize - 1) {
            val idxA = (crumbHead + i) % BREADCRUMB_CAPACITY
            val idxB = (crumbHead + i + 1) % BREADCRUMB_CAPACITY
            evaluateSegment(
                crumbEast[idxA], crumbNorth[idxA], crumbArc[idxA], crumbEast[idxB], crumbNorth[idxB], crumbArc[idxB]
            )
        }
        val lastIdx = (crumbHead + crumbSize - 1) % BREADCRUMB_CAPACITY
        if (hypot(latestEast - crumbEast[lastIdx], latestNorth - crumbNorth[lastIdx]) >= MIN_TIP_SEGMENT_METERS) {
            evaluateSegment(
                crumbEast[lastIdx], crumbNorth[lastIdx], crumbArc[lastIdx], latestEast, latestNorth, totalArcLengthM
            )
        }
        val bounded = resolveBoundedResult(bestSigned, bestDistSq, bestEvalIdx, evalCount, bestRawS, bestSegLen)
        val divergent = bounded != null &&
            isDivergentPostTurnProjection(bounded, bestSegHeading, frameHeadingRad, rawLat)
        scratchProjArc[0] = if (bounded != null && !divergent) bestProjArc else Double.NaN
        return if (bounded != null && !divergent) bounded else null
    }

    /** Rejects perpendicular pre-turn matches & off-road expansions (`REQ-TRK-105.1`, `ATT-10715`). */
    private fun isDivergentPostTurnProjection(
        bestSigned: Double, bestSegHeading: Double, frameHeadingRad: Double, rawLat: Double
    ): Boolean {
        val absSigned = abs(bestSigned); val absRaw = abs(rawLat)
        val segHeadingDelta = if (bestSegHeading.isFinite()) {
            abs(UnicycleOdometryEkf.normalizeAngle(frameHeadingRad - bestSegHeading))
        } else 0.0
        val headingDivergent = segHeadingDelta >= POST_TURN_HEADING_DIVERGENCE_RAD &&
            absSigned > POST_TURN_DIVERGENT_LATERAL_MIN_M &&
            absSigned > absRaw
        val offRoadExpansion = absSigned > MAX_PROJECTION_EXPANSION_LATERAL_M &&
            absSigned > absRaw + MAX_PROJECTION_EXPANSION_DELTA_M
        return headingDivergent || offRoadExpansion
    }

    private fun signedSegmentOffset(s: Double, signedPerp: Double, distSq: Double): Double =
        if (s > 0.0 && s < 1.0) signedPerp else if (signedPerp >= 0.0) sqrt(distSq) else -sqrt(distSq)

    private fun resolveBoundedResult(
        bestSigned: Double, bestDistSq: Double, evalIdx: Int, count: Int, rawS: Double, segLen: Double
    ): Double? {
        val finite = count > 0 && bestDistSq.isFinite() && bestSigned.isFinite()
        val overshotStart = evalIdx == 0 && rawS < 0.0 && -rawS * segLen > MAX_BOUNDARY_OVERSHOOT_METERS
        val overshotEnd = evalIdx == count - 1 && rawS > 1.0 && (rawS - 1.0) * segLen > MAX_BOUNDARY_OVERSHOOT_METERS
        return if (finite && !overshotStart && !overshotEnd) bestSigned else null
    }

    private fun isFinitePose(
        eastM: Double, northM: Double, headingRad: Double, speedMps: Double, yawRateRadPs: Double
    ): Boolean = eastM.isFinite() && northM.isFinite() && headingRad.isFinite() &&
        speedMps.isFinite() && yawRateRadPs.isFinite()
}

/** Process-wide bridge connecting `AttFusedHorizontalController` ENU poses to live BLE V2 radar (`REQ-TRK-105`). */
object RadarPoseTrailStore {
    @JvmField val buffer: RadarPoseTrailBuffer = RadarPoseTrailBuffer()

    @JvmStatic
    fun recordPose(
        timestampMs: Long, eastM: Double, northM: Double, headingRad: Double,
        speedMps: Double, yawRateRadPs: Double, carriageMode: PhoneCarriageMode
    ) = buffer.recordPose(timestampMs, eastM, northM, headingRad, speedMps, yawRateRadPs, carriageMode)

    @JvmStatic fun clear() = buffer.clear()
}
