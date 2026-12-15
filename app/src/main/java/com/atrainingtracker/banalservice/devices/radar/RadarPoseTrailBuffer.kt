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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Result of projecting a 2D radar target into the rider's breadcrumb road frame (`REQ-TRK-105.1`). */
data class RoadFrameProjection(val roadLateralMeters: Float, val yawRateRadPs: Double)

/**
 * Pure-JVM, leaf-locked ring buffer of recent timestamped ENU rider poses fed by `ATT-Fused`
 * (`REQ-TRK-105.1`, `ATT-10548`): `160`-slot spatial polyline (`>= 2.0 m`) + `64`-slot recent poses
 * (`>= 40 ms`, `< 8 KB` heap, zero 50-Hz hot-path allocations, strictly leaf [trailLock]).
 */
@Suppress("MagicNumber")
class RadarPoseTrailBuffer {
    companion object {
        const val BREADCRUMB_CAPACITY: Int = 160
        const val RECENT_POSE_CAPACITY: Int = 64
        const val MIN_BREADCRUMB_SPACING_METERS: Double = 2.0
        const val MIN_TIP_SEGMENT_METERS: Double = 0.1
        const val MIN_RECENT_POSE_INTERVAL_MS: Long = 40L
        const val DEFAULT_LATENCY_OFFSET_MS: Long = 150L
        const val MAX_LATENCY_OFFSET_MS: Long = 500L
        const val MIN_PROJECTION_SPEED_MPS: Double = 1.5
        const val MAX_POSE_STALENESS_MS: Long = 1_500L
        const val MAX_OUT_OF_ORDER_SKEW_MS: Long = 2_000L
        const val MAX_POSE_GAP_MS: Long = 5_000L
        const val MAX_POSITION_JUMP_METERS: Double = 50.0
        const val MAX_PROJECTED_LATERAL_METERS: Double = 20.0
        const val MAX_YAW_RATE_RADPS: Double = 5.0
        private const val SEARCH_BACK_FACTOR: Double = 0.30
        private const val SEARCH_BACK_MIN_M: Double = 12.0
        private const val SEARCH_BACK_MAX_M: Double = 35.0
        private const val SEARCH_FWD_FACTOR: Double = 0.20
        private const val SEARCH_FWD_MIN_M: Double = 10.0
        private const val SEARCH_FWD_MAX_M: Double = 25.0
        private const val MIN_SEGMENT_LEN_SQ: Double = 1e-6
        private const val MAX_BOUNDARY_OVERSHOOT_METERS: Double = 0.5
    }

    private data class InterpolatedPose(
        val eastM: Double, val northM: Double, val headingRad: Double,
        val speedMps: Double, val yawRateRadPs: Double, val carriageModeCode: Int, val arcLengthM: Double
    )

    private val trailLock = Any()
    private val crumbEast = DoubleArray(BREADCRUMB_CAPACITY)
    private val crumbNorth = DoubleArray(BREADCRUMB_CAPACITY)
    private val crumbArc = DoubleArray(BREADCRUMB_CAPACITY)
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
        val cosH = cos(pose.headingRad); val sinH = sin(pose.headingRad)
        val targetE = pose.eastM - d * cosH + x * sinH
        val targetN = pose.northM - d * sinH - x * cosH
        val signedLateral = (if (hasEnoughTrail && targetE.isFinite() && targetN.isFinite()) {
            computeBoundedSignedCrossTrackLocked(targetE, targetN, pose.arcLengthM, dEuclid)
        } else null) ?: return null
        return if (signedLateral.isFinite() && abs(signedLateral) <= MAX_PROJECTED_LATERAL_METERS) {
            RoadFrameProjection(roadLateralMeters = signedLateral.toFloat(), yawRateRadPs = pose.yawRateRadPs)
        } else null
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

    private fun computeBoundedSignedCrossTrackLocked(
        targetE: Double, targetN: Double, riderArcM: Double, dEuclid: Double
    ): Double? {
        val sTarget = riderArcM - dEuclid
        val sMin = sTarget - (SEARCH_BACK_FACTOR * dEuclid).coerceIn(SEARCH_BACK_MIN_M, SEARCH_BACK_MAX_M)
        val sMax = sTarget + (SEARCH_FWD_FACTOR * dEuclid).coerceIn(SEARCH_FWD_MIN_M, SEARCH_FWD_MAX_M)
        var bestDistSq = Double.POSITIVE_INFINITY
        var bestSigned = Double.NaN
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
        return resolveBoundedResult(bestSigned, bestDistSq, bestEvalIdx, evalCount, bestRawS, bestSegLen)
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
