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

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM Layer 2 lateral stabilizer combining optional Layer 1 breadcrumb road-frame projection
 * ([RadarPoseTrailBuffer]) with a per-`targetId` range- and yaw-adaptive 1D Kalman filter and
 * symmetric Schmitt [LaneState] hysteresis (`REQ-TRK-105.2`, `ATT-10548`).
 *
 * Invariants:
 * - Never relies on BLE V2 `lateralSpeedMps` (`0x80` sentinel on RearVue 820 hardware).
 * - Leaves targets without finite `lateralOffsetMeters` (e.g., BLE V1) unmodified.
 * - Initializes Frame 1 directly to the first measurement so zero cold-start delay is introduced.
 * - Acquires strictly its own leaf [lock] before reading [poseTrailBuffer] (acyclic lock DAG).
 */
@Suppress("MagicNumber")
class RadarLateralStabilizer @JvmOverloads constructor(
    private val poseTrailBuffer: RadarPoseTrailBuffer = RadarPoseTrailStore.buffer,
    initialLatencyOffsetMs: Long = RadarPoseTrailBuffer.DEFAULT_LATENCY_OFFSET_MS
) {

    companion object {
        const val PROCESS_NOISE_Q: Double = 0.25
        const val SIGMA_0_METERS: Double = 0.30
        const val SIGMA_THETA_RAD: Double = 0.045
        const val C_OMEGA_SEC2: Double = 0.50
        const val SLEW_CLOSE_RANGE_METERS: Double = 15.0
        const val SLEW_FAR_RANGE_METERS: Double = 40.0
        const val MAX_LATERAL_SLEW_CLOSE_MPS: Double = 2.0
        const val MAX_LATERAL_SLEW_FAR_MPS: Double = 0.70
        const val MIN_DT_SEC: Double = 0.02
        const val MAX_DT_SEC: Double = 1.0
        const val MAX_INITIAL_VARIANCE_M2: Double = 4.0
        const val STALE_TRACK_TIMEOUT_MS: Long = 2_000L
        const val MAX_BACKWARD_CLOCK_MS: Long = 2_000L
        const val RANGE_JUMP_RESET_METERS: Float = 25.0f

        const val IN_LANE_RAW_CUTOFF_M: Float = 1.0f
        const val PASSING_LANE_RAW_CUTOFF_M: Float = 2.2f
        const val IN_LANE_EXIT_M: Float = 1.20f
        const val IN_LANE_ENTER_M: Float = 0.80f
        const val PASSING_LANE_ENTER_M: Float = 2.40f
        const val PASSING_LANE_EXIT_M: Float = 2.00f

        const val PASSING_CORRIDOR_LATERAL_M: Double = 4.0
        const val OFF_AXIS_FULL_EUCLID_LATERAL_M: Double = 6.0
        const val OFF_AXIS_EXIT_MIN_LATERAL_M: Double = 5.0
        val OFF_AXIS_EXIT_MIN_AZIMUTH_RAD: Double = Math.toRadians(50.0)
        const val OFF_AXIS_EXIT_SLEW_MPS: Double = 12.0
        const val OFF_AXIS_EUCLID_NON_CLOSING_TOL_M: Double = 0.5
        const val OFF_AXIS_LAT_OUTWARD_TOL_M: Double = 0.1
        const val OFF_AXIS_RANGE_CORRECTION_EPS_M: Float = 0.5f
        val ACTIVE_TURN_HEADING_DELTA_RAD: Double = Math.toRadians(25.0)
        const val ACTIVE_TURN_YAW_RATE_RADPS: Double = 0.25

        /**
         * Preserves true target separation across sharp rider turns (`REQ-TRK-105.2`, `ATT-10652`):
         * keeps straight-road passing-lane overtakes and passed-target tails (`|rawLat| <= 4.0 m`)
         * tracking smoothly to and past `0 m`, blends to Euclidean `hypot(rawRange, rawLat)` across
         * `|rawLat| in [4.0, 6.0 m]` for all finite `rawRangeMeters` (including signed `<= 0 m` on
         * `>= 90°` turns), and uses `roadArcDistanceMeters` on positive non-diverging projections.
         */
        @JvmStatic
        @JvmOverloads
        fun computeTrueDisplayRange(
            rawRangeMeters: Float,
            rawLateralMeters: Float,
            roadArcDistanceMeters: Float = Float.NaN,
            isDivergingTurnExit: Boolean = false
        ): Float {
            if (!rawRangeMeters.isFinite() || !rawLateralMeters.isFinite()) {
                return rawRangeMeters
            }
            val rawD = rawRangeMeters.toDouble()
            val absLat = abs(rawLateralMeters.toDouble())
            val dEuclid = hypot(rawD, absLat)
            val span = OFF_AXIS_FULL_EUCLID_LATERAL_M - PASSING_CORRIDOR_LATERAL_M
            val blend = ((absLat - PASSING_CORRIDOR_LATERAL_M) / span).coerceIn(0.0, 1.0)
            val euclidBlended = rawD + blend * (dEuclid - rawD)
            val useRoadArc = rawRangeMeters > 0f && !isDivergingTurnExit &&
                roadArcDistanceMeters.isFinite() && roadArcDistanceMeters >= 0f
            val resolved = if (useRoadArc) max(roadArcDistanceMeters.toDouble(), euclidBlended) else euclidBlended
            return if (resolved.isFinite()) resolved.toFloat() else rawRangeMeters
        }

        /**
         * Computes adaptive measurement noise variance:
         * `R(d, omega) = sigma_0^2 + (d * sigma_theta)^2 + c_omega * (omega * d)^2`.
         */
        @JvmStatic
        fun computeMeasurementVariance(rangeMeters: Double, absYawRateRadPs: Double): Double {
            val safeD = if (rangeMeters.isFinite()) rangeMeters.coerceAtLeast(0.0) else 0.0
            val safeOmega = if (absYawRateRadPs.isFinite()) abs(absYawRateRadPs) else 0.0
            val angTerm = safeD * SIGMA_THETA_RAD
            val yawTerm = safeOmega * safeD
            return SIGMA_0_METERS * SIGMA_0_METERS + angTerm * angTerm + C_OMEGA_SEC2 * yawTerm * yawTerm
        }

        /**
         * Computes the range-adaptive lateral slew-rate ceiling (`m/s`, `REQ-TRK-105.2`, `ATT-10715`):
         * `2.0 m/s` at `<= 15 m` linearly ramping to `0.70 m/s` at `>= 40 m` (conservative `0.70 m/s`
         * on non-finite range inputs).
         */
        @JvmStatic
        fun computeMaxLateralSlewMps(rangeMeters: Double): Double {
            if (!rangeMeters.isFinite()) return MAX_LATERAL_SLEW_FAR_MPS
            val span = SLEW_FAR_RANGE_METERS - SLEW_CLOSE_RANGE_METERS
            val frac = ((rangeMeters - SLEW_CLOSE_RANGE_METERS) / span).coerceIn(0.0, 1.0)
            return MAX_LATERAL_SLEW_CLOSE_MPS + frac * (MAX_LATERAL_SLEW_FAR_MPS - MAX_LATERAL_SLEW_CLOSE_MPS)
        }

        /** Classifies initial Frame-1 [LaneState] using canonical `1.0 m` / `2.2 m` cutoffs. */
        @JvmStatic
        fun classifyInitialLaneState(absLateralMeters: Float): LaneState {
            if (!absLateralMeters.isFinite()) return LaneState.UNKNOWN
            return when {
                absLateralMeters < IN_LANE_RAW_CUTOFF_M -> LaneState.IN_RIDER_LANE
                absLateralMeters <= PASSING_LANE_RAW_CUTOFF_M -> LaneState.CHANGING_LANE
                else -> LaneState.PASSING_LANE
            }
        }

        /**
         * Advances [LaneState] with symmetric Schmitt hysteresis (`0.80/1.20 m` and `2.00/2.40 m`),
         * including direct multi-band transitions (`IN_RIDER_LANE <-> PASSING_LANE`) without staging
         * an extra frame in `CHANGING_LANE`.
         */
        @JvmStatic
        fun stepLaneStateHysteresis(previous: LaneState, absLateralMeters: Float): LaneState {
            if (!absLateralMeters.isFinite()) return previous
            return when (previous) {
                LaneState.UNKNOWN -> classifyInitialLaneState(absLateralMeters)
                LaneState.IN_RIDER_LANE -> when {
                    absLateralMeters > PASSING_LANE_ENTER_M -> LaneState.PASSING_LANE
                    absLateralMeters > IN_LANE_EXIT_M -> LaneState.CHANGING_LANE
                    else -> LaneState.IN_RIDER_LANE
                }
                LaneState.CHANGING_LANE -> when {
                    absLateralMeters > PASSING_LANE_ENTER_M -> LaneState.PASSING_LANE
                    absLateralMeters < IN_LANE_ENTER_M -> LaneState.IN_RIDER_LANE
                    else -> LaneState.CHANGING_LANE
                }
                LaneState.PASSING_LANE -> when {
                    absLateralMeters < IN_LANE_ENTER_M -> LaneState.IN_RIDER_LANE
                    absLateralMeters < PASSING_LANE_EXIT_M -> LaneState.CHANGING_LANE
                    else -> LaneState.PASSING_LANE
                }
            }
        }
    }

    private class TrackFilterState(
        var xHat: Double,
        var varianceP: Double,
        var lastRangeMeters: Float,
        var lastDisplayRangeMeters: Float,
        var minEuclidRangeMeters: Double,
        var lastAbsRawLateralMeters: Double,
        var lastTimestampMs: Long,
        var laneState: LaneState
    )

    private data class StepContext(
        val z: Double,
        val rVar: Double,
        val rawLat: Float,
        val rangeM: Float,
        val displayRangeM: Float,
        val dEuclid: Double,
        val nowMs: Long,
        val isDivergingExit: Boolean
    )

    private val lock = Any()
    private val tracks = HashMap<Int, TrackFilterState>()

    @Volatile
    private var latencyOffsetMs: Long =
        initialLatencyOffsetMs.coerceIn(0L, RadarPoseTrailBuffer.MAX_LATENCY_OFFSET_MS)

    /** Returns the configured radar DSP + BLE latency compensation offset in milliseconds (`0..500 ms`). */
    fun getLatencyOffsetMs(): Long = latencyOffsetMs

    /** Sets the configurable radar DSP + BLE latency compensation offset, clamped to `0..500 ms`. */
    fun setLatencyOffsetMs(offsetMs: Long) {
        latencyOffsetMs = offsetMs.coerceIn(0L, RadarPoseTrailBuffer.MAX_LATENCY_OFFSET_MS)
    }

    /**
     * Stabilizes lateral offset and [LaneState] across an incoming multi-target BLE V2 frame.
     *
     * Targets with null or non-finite `lateralOffsetMeters` are passed through unchanged.
     */
    fun stabilizeTargets(targets: List<RadarTarget>, nowMs: Long): List<RadarTarget> {
        synchronized(lock) {
            pruneStaleTracksLocked(nowMs)
            if (targets.isEmpty()) return targets

            val currentTauMs = latencyOffsetMs
            val result = ArrayList<RadarTarget>(targets.size)
            for (target in targets) {
                result.add(stabilizeSingleTargetLocked(target, nowMs, currentTauMs))
            }
            return result
        }
    }

    /** Clears all per-target filter states (on disconnect, V1 fallback, watchdog, or session reset). */
    fun reset() {
        synchronized(lock) {
            tracks.clear()
        }
    }

    internal fun activeTrackCountForTest(): Int = synchronized(lock) { tracks.size }

    private fun pruneStaleTracksLocked(nowMs: Long) {
        val it = tracks.entries.iterator()
        while (it.hasNext()) {
            val state = it.next().value
            val dtMs = nowMs - state.lastTimestampMs
            if (dtMs > STALE_TRACK_TIMEOUT_MS || dtMs < -MAX_BACKWARD_CLOCK_MS) {
                it.remove()
            }
        }
    }

    private fun stabilizeSingleTargetLocked(
        target: RadarTarget,
        nowMs: Long,
        currentTauMs: Long
    ): RadarTarget {
        val rawLat = target.lateralOffsetMeters
        val rangeM = target.rangeMeters
        return when {
            rawLat == null -> target
            !rawLat.isFinite() || !rangeM.isFinite() ->
                target.copy(lateralOffsetMeters = null, laneState = LaneState.UNKNOWN)
            else -> updateTargetFilterLocked(target, rawLat, rangeM, nowMs, currentTauMs)
        }
    }

    private fun updateTargetFilterLocked(
        target: RadarTarget,
        rawLat: Float,
        rangeM: Float,
        nowMs: Long,
        currentTauMs: Long
    ): RadarTarget {
        val projection = poseTrailBuffer.projectTargetToRoadFrame(rangeM, rawLat, nowMs, currentTauMs)
        val omegaAbs = projection?.yawRateRadPs?.let { abs(it) }
            ?: poseTrailBuffer.queryLatestEligibleYawRateAbs(nowMs)
        val dEuclid = hypot(rangeM.toDouble(), abs(rawLat.toDouble()))
        val existing = tracks[target.targetId]
        val isReusedJump = existing != null && abs(rangeM - existing.lastRangeMeters) > RANGE_JUMP_RESET_METERS
        val priorTrack = if (isReusedJump) null else existing
        val isDivergingExit = isDivergingOffAxisTurnExitLocked(
            rangeM = rangeM,
            rawLat = rawLat,
            dEuclid = dEuclid,
            omegaAbs = omegaAbs,
            nowMs = nowMs,
            existing = priorTrack
        )
        val displayRangeM = computeTrueDisplayRange(
            rawRangeMeters = rangeM,
            rawLateralMeters = rawLat,
            roadArcDistanceMeters = projection?.roadArcDistanceMeters ?: Float.NaN,
            isDivergingTurnExit = isDivergingExit
        )
        val z = if (isDivergingExit) {
            rawLat.toDouble()
        } else {
            projection?.roadLateralMeters?.toDouble() ?: rawLat.toDouble()
        }
        val rVar = computeMeasurementVariance(rangeM.toDouble(), if (isDivergingExit) 0.0 else omegaAbs)
        val prevDisplayRangeM = priorTrack?.lastDisplayRangeMeters ?: displayRangeM
        val prevTimestampMs = priorTrack?.lastTimestampMs ?: nowMs
        val updatedState = advanceTrackStateLocked(
            targetId = target.targetId,
            priorTrack = priorTrack,
            ctx = StepContext(z, rVar, rawLat, rangeM, displayRangeM, dEuclid, nowMs, isDivergingExit)
        )
        val finalLat = updatedState.xHat.toFloat().let { if (it.isFinite()) it else rawLat }
        val finalSpeed = resolveStabilizedApproachSpeed(
            rawSpeedMps = target.approachSpeedMps,
            rawRangeM = rangeM,
            displayRangeM = displayRangeM,
            prevDisplayRangeM = prevDisplayRangeM,
            dtSec = ((nowMs - prevTimestampMs) / 1000.0).coerceIn(MIN_DT_SEC, MAX_DT_SEC),
            hasPriorFrame = priorTrack != null,
            isDivergingExit = isDivergingExit
        )
        return target.copy(
            rangeMeters = displayRangeM,
            approachSpeedMps = finalSpeed,
            lateralOffsetMeters = finalLat,
            laneState = updatedState.laneState
        )
    }

    private fun advanceTrackStateLocked(
        targetId: Int,
        priorTrack: TrackFilterState?,
        ctx: StepContext
    ): TrackFilterState = if (priorTrack == null) {
        TrackFilterState(
            xHat = ctx.z,
            varianceP = min(ctx.rVar, MAX_INITIAL_VARIANCE_M2),
            lastRangeMeters = ctx.rangeM,
            lastDisplayRangeMeters = ctx.displayRangeM,
            minEuclidRangeMeters = ctx.dEuclid,
            lastAbsRawLateralMeters = abs(ctx.rawLat.toDouble()),
            lastTimestampMs = ctx.nowMs,
            laneState = classifyInitialLaneState(abs(ctx.z).toFloat())
        ).also { tracks[targetId] = it }
    } else {
        applyKalmanStep(priorTrack, ctx)
    }

    @Suppress("LongParameterList")
    private fun isDivergingOffAxisTurnExitLocked(
        rangeM: Float,
        rawLat: Float,
        dEuclid: Double,
        omegaAbs: Double,
        nowMs: Long,
        existing: TrackFilterState?
    ): Boolean {
        val absRawLat = abs(rawLat.toDouble())
        val absAzimuthRad = atan2(absRawLat, max(0.0, rangeM.toDouble()))
        val wideOffAxis = absRawLat >= OFF_AXIS_EXIT_MIN_LATERAL_M &&
            absAzimuthRad >= OFF_AXIS_EXIT_MIN_AZIMUTH_RAD
        if (!wideOffAxis) return false
        val turnSnap = poseTrailBuffer.queryRecentTurnSnapshot(nowMs)
        val activeTurn = omegaAbs >= ACTIVE_TURN_YAW_RATE_RADPS ||
            turnSnap.absHeadingDeltaRad >= ACTIVE_TURN_HEADING_DELTA_RAD ||
            turnSnap.absSustainedYawRateRadPs >= ACTIVE_TURN_YAW_RATE_RADPS
        return if (existing == null) {
            activeTurn
        } else {
            val nonClosing = dEuclid >= existing.minEuclidRangeMeters - OFF_AXIS_EUCLID_NON_CLOSING_TOL_M
            val outwardLat = absRawLat >= existing.lastAbsRawLateralMeters - OFF_AXIS_LAT_OUTWARD_TOL_M
            (nonClosing || activeTurn) && outwardLat
        }
    }

    @Suppress("LongParameterList")
    private fun resolveStabilizedApproachSpeed(
        rawSpeedMps: Float,
        rawRangeM: Float,
        displayRangeM: Float,
        prevDisplayRangeM: Float,
        dtSec: Double,
        hasPriorFrame: Boolean,
        isDivergingExit: Boolean
    ): Float {
        val offAxisAdjusted = isDivergingExit || displayRangeM > rawRangeM + OFF_AXIS_RANGE_CORRECTION_EPS_M
        val validPositiveSpeed = rawSpeedMps.isFinite() && rawSpeedMps > 0f
        if (!hasPriorFrame || !offAxisAdjusted || !validPositiveSpeed) return rawSpeedMps
        val trueClosing = ((prevDisplayRangeM - displayRangeM) / dtSec).coerceAtLeast(0.0).toFloat()
        return if (trueClosing.isFinite()) min(rawSpeedMps, trueClosing) else rawSpeedMps
    }

    private fun applyKalmanStep(state: TrackFilterState, ctx: StepContext): TrackFilterState {
        val dtSec = ((ctx.nowMs - state.lastTimestampMs) / 1000.0).coerceIn(MIN_DT_SEC, MAX_DT_SEC)
        val pPred = state.varianceP + PROCESS_NOISE_Q * dtSec
        val kGain = pPred / (pPred + ctx.rVar)
        val rawNextX = state.xHat + kGain * (ctx.z - state.xHat)
        val absRawLat = abs(ctx.rawLat.toDouble())
        val inwardCurveRecovery = !ctx.isDivergingExit &&
            abs(state.xHat) > OFF_AXIS_EXIT_MIN_LATERAL_M &&
            absRawLat <= IN_LANE_RAW_CUTOFF_M &&
            ctx.rangeM <= SLEW_CLOSE_RANGE_METERS
        val slewCapMps = if (ctx.isDivergingExit) {
            OFF_AXIS_EXIT_SLEW_MPS
        } else {
            computeMaxLateralSlewMps(ctx.rangeM.toDouble())
        }
        val nextX = if (inwardCurveRecovery) {
            ctx.z
        } else {
            val maxStep = slewCapMps * dtSec
            state.xHat + (rawNextX - state.xHat).coerceIn(-maxStep, maxStep)
        }
        val nextP = (1.0 - kGain) * pPred
        if (nextX.isFinite() && nextP.isFinite() && nextP >= 0.0) {
            state.xHat = nextX
            state.varianceP = nextP
            state.laneState = stepLaneStateHysteresis(state.laneState, abs(nextX).toFloat())
        } else {
            state.xHat = ctx.rawLat.toDouble()
            state.varianceP = min(ctx.rVar, MAX_INITIAL_VARIANCE_M2)
            state.laneState = classifyInitialLaneState(abs(ctx.rawLat))
        }
        state.lastRangeMeters = ctx.rangeM
        state.lastDisplayRangeMeters = ctx.displayRangeM
        state.minEuclidRangeMeters = min(state.minEuclidRangeMeters, ctx.dEuclid)
        state.lastAbsRawLateralMeters = absRawLat
        state.lastTimestampMs = ctx.nowMs
        return state
    }
}
