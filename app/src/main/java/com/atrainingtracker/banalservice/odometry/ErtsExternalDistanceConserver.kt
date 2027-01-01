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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.odometry

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Pure-JVM post-workout ERTS external hardware distance conservation, GNSS-chord dismount
 * verification, and cold-start zero-displacement Doppler burst gating (`REQ-FIL-095.2`/`.4`).
 */
internal object ErtsExternalDistanceConserver {
    private const val SOURCE_NONE = 0; private const val SOURCE_WHEEL = 1; private const val SOURCE_FOOTPOD = 2
    private const val MIN_CONSERVED_RUN_M = 2.0; private const val MIN_RTS_DELTA_M = 1e-6
    private const val MIN_RATIO = 0.75; private const val MAX_RATIO = 1.25; private const val DEADBAND_RATIO = 0.001
    private const val MAX_WHEEL_STEP_MPS = 35.0; private const val MAX_FOOTPOD_STEP_MPS = 15.0
    private const val MAX_STOP_RESIDUAL_M = 3.5; private const val MAX_SPEED_MPS = 100.0
    private const val SPEED_IDX = 2; private const val MS_PER_SEC = 1_000.0
    private const val MIN_DISMOUNT_CHORD_M = 3.5; private const val DISMOUNT_CHORD_FACTOR = 0.5
    private const val MAX_DISMOUNT_ACC_M = 50.0; private const val COLD_START_MAX_MS = 30_000L
    private const val COLD_START_MAX_SPREAD_M = 4.0; private const val COLD_START_MIN_DOPPLER_M = 6.0
    private const val COLD_START_SPREAD_FACTOR = 2.5; private const val COLD_START_MIN_FIXES = 2
    internal const val OPEN_SKY_TRAJECTORY_GUARD_MAX_ACC_M = 10.0
    private const val MIN_TRAJECTORY_GUARD_SPAN_M = 100.0
    private const val MAX_FOOTPOD_TRAJECTORY_DIVERGENCE_RATIO = 0.008
    private const val COLD_START_MAX_ACC_M = 25.0; private const val MOVING_EXT_SPEED_MPS = 0.05

    internal data class ExternalConservationInputs(
        val wheelActive: BooleanArray, val wheelStopped: BooleanArray, val wheelIsolatedSpike: BooleanArray,
        val wheelDistancesM: DoubleArray?, val footPodActive: BooleanArray, val footPodStopped: BooleanArray,
        val footPodDistancesM: DoubleArray?, val openSkyAnchored: BooleanArray? = null
    )

    /** Conserves post-RTS speeds across wheel/foot-pod moving runs (`REQ-FIL-095.2`). */
    @Suppress("LongParameterList")
    internal fun conserveExternalRuns(
        snapshots: List<OdometrySnapshot>, stationaryMask: BooleanArray?, discontinuityMask: BooleanArray?,
        pauseGapMask: BooleanArray?, inputs: ExternalConservationInputs?, smoothedStates: Array<DoubleArray>
    ) {
        if (inputs == null || snapshots.size < 2) return
        val n = snapshots.size; var k = 1
        while (k < n) {
            val src = classifyStepSource(snapshots, stationaryMask, discontinuityMask, pauseGapMask, inputs, k)
            if (src == SOURCE_NONE) k++ else {
                var endK = k
                while (endK + 1 < n && classifyStepSource(
                        snapshots, stationaryMask, discontinuityMask, pauseGapMask, inputs, endK + 1
                    ) == src
                ) endK++
                scaleConservedRun(snapshots, discontinuityMask, pauseGapMask, inputs, smoothedStates, src, k, endK)
                k = endK + 1
            }
        }
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun classifyStepSource(
        snapshots: List<OdometrySnapshot>, stationaryMask: BooleanArray?, discontinuityMask: BooleanArray?,
        pauseGapMask: BooleanArray?, inputs: ExternalConservationInputs, k: Int
    ): Int {
        val disc = flagAt(discontinuityMask, k) || flagAt(discontinuityMask, k - 1)
        val blocked = disc || isPauseBoundary(snapshots, pauseGapMask, k) || flagAt(stationaryMask, k)
        val dtSec = if (blocked) 0.0 else stepDtSec(snapshots, k)
        return when {
            dtSec <= 0.0 -> SOURCE_NONE
            isEligibleWheelStep(inputs, k, dtSec) -> SOURCE_WHEEL
            isEligibleFootPodStep(inputs, k, dtSec) -> SOURCE_FOOTPOD
            else -> SOURCE_NONE
        }
    }

    private fun isEligibleWheelStep(inputs: ExternalConservationInputs, k: Int, dtSec: Double): Boolean {
        val dist = inputs.wheelDistancesM ?: return false
        val currOk = flagAt(inputs.wheelActive, k) && !flagAt(inputs.wheelIsolatedSpike, k)
        val prevOk = (flagAt(inputs.wheelActive, k - 1) || flagAt(inputs.wheelStopped, k - 1)) &&
            !flagAt(inputs.wheelIsolatedSpike, k - 1)
        return currOk && prevOk && isValidStepDelta(dist, k, MAX_WHEEL_STEP_MPS * dtSec)
    }

    private fun isEligibleFootPodStep(inputs: ExternalConservationInputs, k: Int, dtSec: Double): Boolean {
        val currOk = !flagAt(inputs.wheelActive, k) && flagAt(inputs.footPodActive, k)
        val prevOk = flagAt(inputs.footPodActive, k - 1) || flagAt(inputs.footPodStopped, k - 1)
        if (!currOk || !prevOk) return false
        val dist = inputs.footPodDistancesM
        return if (dist != null) {
            isValidStepDelta(dist, k, MAX_FOOTPOD_STEP_MPS * dtSec)
        } else {
            flagAt(inputs.openSkyAnchored, k) && flagAt(inputs.openSkyAnchored, k - 1)
        }
    }

    @Suppress("LongParameterList")
    private fun scaleConservedRun(
        snapshots: List<OdometrySnapshot>, discontinuityMask: BooleanArray?, pauseGapMask: BooleanArray?,
        inputs: ExternalConservationInputs, smoothedStates: Array<DoubleArray>,
        source: Int, startK: Int, endK: Int
    ) {
        if (source == SOURCE_FOOTPOD) {
            scaleFootPodConservedRun(snapshots, inputs, smoothedStates, startK, endK)
            return
        }
        val hwDist = inputs.wheelDistancesM ?: return
        var hwDelta = 0.0; var rtsDelta = 0.0
        for (k in startK..endK) {
            hwDelta += hwDist[k] - hwDist[k - 1]
            val spd = smoothedStates[k][SPEED_IDX]
            if (spd.isFinite() && spd > 0.0) rtsDelta += spd * stepDtSec(snapshots, k)
        }
        hwDelta += computeWheelStopResidual(snapshots, discontinuityMask, pauseGapMask, inputs, hwDist, endK)
        applyConservationRatio(smoothedStates, startK, endK, hwDelta, rtsDelta)
    }

    @Suppress("CyclomaticComplexMethod")
    private fun scaleFootPodConservedRun(
        snapshots: List<OdometrySnapshot>,
        inputs: ExternalConservationInputs,
        smoothedStates: Array<DoubleArray>,
        startK: Int,
        endK: Int
    ) {
        val hwDist = inputs.footPodDistancesM
        var hwOpenSky = 0.0
        var rtsOpenSky = 0.0
        var trajOpenSky = 0.0
        var hwUnanchored = 0.0
        var rtsUnanchored = 0.0
        for (k in startK..endK) {
            val openSkyStep = flagAt(inputs.openSkyAnchored, k) && flagAt(inputs.openSkyAnchored, k - 1)
            val hwStep = if (hwDist != null) hwDist[k] - hwDist[k - 1] else 0.0
            val spd = smoothedStates[k][SPEED_IDX]
            val rtsStep = if (spd.isFinite() && spd > 0.0) spd * stepDtSec(snapshots, k) else 0.0
            if (openSkyStep) {
                hwOpenSky += hwStep
                rtsOpenSky += rtsStep
                trajOpenSky += hypot(
                    smoothedStates[k][0] - smoothedStates[k - 1][0],
                    smoothedStates[k][1] - smoothedStates[k - 1][1]
                )
            } else {
                hwUnanchored += hwStep
                rtsUnanchored += rtsStep
            }
        }
        val hwTotal = hwOpenSky + hwUnanchored
        val rtsTotal = rtsOpenSky + rtsUnanchored
        if (trajOpenSky < MIN_TRAJECTORY_GUARD_SPAN_M) {
            if (hwDist != null) applyConservationRatio(smoothedStates, startK, endK, hwTotal, rtsTotal)
            return
        }
        val desiredOpenSky = if (hwDist != null) hwOpenSky else rtsOpenSky
        val lo = trajOpenSky * (1.0 - MAX_FOOTPOD_TRAJECTORY_DIVERGENCE_RATIO)
        val hi = trajOpenSky * (1.0 + MAX_FOOTPOD_TRAJECTORY_DIVERGENCE_RATIO)
        if (desiredOpenSky in lo..hi) {
            if (hwDist != null) applyConservationRatio(smoothedStates, startK, endK, hwTotal, rtsTotal)
            return
        }
        val clampedOpenSky = desiredOpenSky.coerceIn(lo, hi)
        applyPartitionedConservation(
            smoothedStates, inputs.openSkyAnchored, startK, endK, true, clampedOpenSky, rtsOpenSky
        )
        if (hwDist != null) {
            applyPartitionedConservation(
                smoothedStates, inputs.openSkyAnchored, startK, endK, false, hwUnanchored, rtsUnanchored
            )
        }
    }

    @Suppress("LongParameterList")
    private fun applyPartitionedConservation(
        smoothedStates: Array<DoubleArray>,
        openSkyAnchored: BooleanArray?,
        startK: Int,
        endK: Int,
        targetOpenSky: Boolean,
        targetDelta: Double,
        rtsDelta: Double
    ) {
        if (targetDelta < MIN_CONSERVED_RUN_M || rtsDelta <= MIN_RTS_DELTA_M) return
        val ratio = targetDelta / rtsDelta
        val valid = ratio.isFinite() && ratio in MIN_RATIO..MAX_RATIO
        if (!valid || abs(1.0 - ratio) <= DEADBAND_RATIO) return
        for (k in startK..endK) {
            val isOpenSky = flagAt(openSkyAnchored, k) && flagAt(openSkyAnchored, k - 1)
            if (isOpenSky == targetOpenSky) {
                val base = smoothedStates[k][SPEED_IDX].takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                smoothedStates[k][SPEED_IDX] = (base * ratio).coerceIn(0.0, MAX_SPEED_MPS)
            }
        }
    }

    private fun applyConservationRatio(
        smoothedStates: Array<DoubleArray>, startK: Int, endK: Int, hwDelta: Double, rtsDelta: Double
    ) {
        if (hwDelta < MIN_CONSERVED_RUN_M || rtsDelta <= MIN_RTS_DELTA_M) return
        val ratio = hwDelta / rtsDelta
        val valid = ratio.isFinite() && ratio in MIN_RATIO..MAX_RATIO
        if (valid && abs(1.0 - ratio) > DEADBAND_RATIO) {
            for (k in startK..endK) {
                val base = smoothedStates[k][SPEED_IDX].takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                smoothedStates[k][SPEED_IDX] = (base * ratio).coerceIn(0.0, MAX_SPEED_MPS)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun computeWheelStopResidual(
        snapshots: List<OdometrySnapshot>, discontinuityMask: BooleanArray?, pauseGapMask: BooleanArray?,
        inputs: ExternalConservationInputs, hwDist: DoubleArray, endK: Int
    ): Double {
        val nextK = endK + 1
        val idxOk = nextK < snapshots.size && nextK < hwDist.size
        val stepOk = idxOk && !isPauseBoundary(snapshots, pauseGapMask, nextK) && !flagAt(discontinuityMask, nextK)
        if (!stepOk || !flagAt(inputs.wheelStopped, nextK)) return 0.0
        val prevD = hwDist[endK]; val nextD = hwDist[nextK]
        val delta = if (prevD.isFinite() && nextD.isFinite()) nextD - prevD else -1.0
        return if (delta > 0.0 && delta <= MAX_STOP_RESIDUAL_M) delta else 0.0
    }

    /** Verifies corroborating horizontal GNSS chord displacement across `[startIdx, endExclusive)`. */
    internal fun hasCorroboratingDismountChord(
        samples: List<RawOdometrySample>, startIdx: Int, endExclusive: Int, refLat: Double, refLon: Double
    ): Boolean {
        if (startIdx !in samples.indices || endExclusive <= startIdx + 1 || endExclusive > samples.size) return false
        var firstE = Double.NaN; var firstN = Double.NaN; var lastE = Double.NaN; var lastN = Double.NaN; var nFix = 0
        for (k in startIdx until endExclusive) {
            val s = samples[k]
            if (isTrustedChordFix(s, MAX_DISMOUNT_ACC_M)) {
                val (e, n) = ExtendedRtsOdometrySmoother.latLngToEnu(s.latitude!!, s.longitude!!, refLat, refLon)
                if (nFix == 0) { firstE = e; firstN = n }
                lastE = e; lastN = n; nFix++
            }
        }
        val spanSec = max(0.0, (samples[endExclusive - 1].timestampMs - samples[startIdx].timestampMs) / MS_PER_SEC)
        val reqM = max(
            MIN_DISMOUNT_CHORD_M,
            DISMOUNT_CHORD_FACTOR * spanSec * WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
        )
        return nFix >= COLD_START_MIN_FIXES && hypot(lastE - firstE, lastN - firstN) >= reqM
    }

    /** Clamps longest leading `<= 30 s` `< 4.0 m` cold-start Doppler burst prefix (`REQ-FIL-095.4`). */
    internal fun clampZeroDisplacementColdStartDopplerBursts(
        samples: List<RawOdometrySample>, stationaryMask: BooleanArray, refLat: Double, refLon: Double
    ) {
        if (samples.size < COLD_START_MIN_FIXES) return
        val (prefixEnd, maxSpreadM) = findColdStartClusterPrefix(samples, refLat, refLon)
        if (prefixEnd < 1) return
        val dopplerM = integratePrefixDopplerM(samples, stationaryMask, prefixEnd)
        if (dopplerM > max(COLD_START_MIN_DOPPLER_M, COLD_START_SPREAD_FACTOR * maxSpreadM)) {
            for (k in 0..prefixEnd) stationaryMask[k] = true
        }
    }

    private fun findColdStartClusterPrefix(
        samples: List<RawOdometrySample>, refLat: Double, refLon: Double
    ): Pair<Int, Double> {
        val startTs = samples[0].timestampMs
        var anchorE = Double.NaN; var anchorN = Double.NaN
        var nFix = 0; var maxSpread = 0.0; var prefixEnd = -1; var k = 0; var keep = true
        while (k < samples.size && keep) {
            val s = samples[k]
            keep = s.timestampMs - startTs <= COLD_START_MAX_MS && !isMovingExternal(s)
            if (keep && isTrustedChordFix(s, COLD_START_MAX_ACC_M)) {
                val (e, n) = ExtendedRtsOdometrySmoother.latLngToEnu(s.latitude!!, s.longitude!!, refLat, refLon)
                if (nFix == 0) { anchorE = e; anchorN = n }
                val spread = hypot(e - anchorE, n - anchorN)
                keep = spread < COLD_START_MAX_SPREAD_M
                if (keep) { maxSpread = max(maxSpread, spread); nFix++ }
            }
            if (keep) { prefixEnd = k; k++ }
        }
        return (if (nFix >= COLD_START_MIN_FIXES) prefixEnd else -1) to maxSpread
    }

    private fun integratePrefixDopplerM(
        samples: List<RawOdometrySample>, stationaryMask: BooleanArray, prefixEnd: Int
    ): Double {
        var sumM = 0.0
        for (k in 1..prefixEnd) {
            val spd = if (!stationaryMask[k]) samples[k].speedMps else null
            if (spd != null && spd.isFinite() && spd > 0.0) {
                sumM += spd * max(0.0, (samples[k].timestampMs - samples[k - 1].timestampMs) / MS_PER_SEC)
            }
        }
        return sumM
    }

    private fun isMovingExternal(s: RawOdometrySample): Boolean =
        s.wheelSpeedMps?.let { it.isFinite() && it > MOVING_EXT_SPEED_MPS } == true ||
            s.footPodSpeedMps?.let { it.isFinite() && it > MOVING_EXT_SPEED_MPS } == true

    private fun isTrustedChordFix(s: RawOdometrySample, maxAccM: Double): Boolean =
        s.hasValidGnssFix() && (s.accuracyMeters?.takeIf { it.isFinite() && it > 0.0 }?.let { it <= maxAccM } ?: true)

    private fun isValidStepDelta(dist: DoubleArray, k: Int, maxDeltaM: Double): Boolean {
        if (k !in 1 until dist.size) return false
        val prev = dist[k - 1]; val curr = dist[k]
        val prevOk = prev.isFinite() && prev >= 0.0; val currOk = curr.isFinite() && curr >= 0.0
        return prevOk && currOk && (curr - prev) in 0.0..maxDeltaM
    }

    private fun stepDtSec(snapshots: List<OdometrySnapshot>, k: Int): Double =
        ((snapshots[k].timestampMs - snapshots[k - 1].timestampMs) / MS_PER_SEC).takeIf { it > 0.0 } ?: 0.0

    private fun isPauseBoundary(snapshots: List<OdometrySnapshot>, pauseGapMask: BooleanArray?, k: Int): Boolean =
        flagAt(pauseGapMask, k) ||
            ExtendedRtsOdometrySmoother.isTimestampPauseGap(snapshots[k - 1].timestampMs, snapshots[k].timestampMs)

    private fun flagAt(mask: BooleanArray?, idx: Int): Boolean = mask != null && idx in mask.indices && mask[idx]
}
