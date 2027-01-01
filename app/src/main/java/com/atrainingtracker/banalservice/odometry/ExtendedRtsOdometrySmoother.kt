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

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Smoothed odometry state point output by the Extended Rauch-Tung-Striebel (ERTS/RTS) backward pass
 * (REQ-FIL-017.1, TST-FIL-017.1, ATT-7750).
 *
 * @property timestampMs Timestamp in milliseconds.
 * @property eastMeters Smoothed East displacement in meters from reference origin.
 * @property northMeters Smoothed North displacement in meters from reference origin.
 * @property speedMps Smoothed horizontal speed in meters per second.
 * @property headingRad Smoothed ENU heading angle in radians (0 = East, PI/2 = North).
 * @property gyroBiasRadPerSec Smoothed vertical gyroscope bias in radians per second.
 * @property latitude Smoothed WGS-84 latitude in degrees.
 * @property longitude Smoothed WGS-84 longitude in degrees.
 * @property bearingDeg Smoothed course-over-ground bearing in degrees (0 = North, clockwise).
 * @property deltaDistanceMeters Smoothed horizontal distance increment since previous step.
 */
data class SmoothedOdometryPoint(
    val timestampMs: Long,
    val eastMeters: Double,
    val northMeters: Double,
    val speedMps: Double,
    val headingRad: Double,
    val gyroBiasRadPerSec: Double,
    val latitude: Double,
    val longitude: Double,
    val bearingDeg: Double,
    val deltaDistanceMeters: Double
)

/**
 * Raw trajectory sample point ingested by [ExtendedRtsOdometrySmoother] for forward replay.
 */
data class RawOdometrySample(
    val timestampMs: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedMps: Double? = null,
    val bearingDeg: Double? = null,
    val accuracyMeters: Double? = null,
    val worldYawRateRadPerSec: Double? = null,
    val wheelSpeedMps: Double? = null,
    val carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
    val isPauseGap: Boolean = false,
    val wheelDistanceM: Double? = null,
    val wheelStoppedConfirmed: Boolean = false,
    val footPodSpeedMps: Double? = null,
    val footPodStoppedConfirmed: Boolean = false,
    val footPodCadenceSpm: Double? = null,
    val footPodDistanceM: Double? = null
) {
    /**
     * Checks whether this sample contains a physically valid, non-Null-Island GNSS position fix (REQ-FIL-019.1).
     */
    fun hasValidGnssFix(): Boolean = ExtendedRtsOdometrySmoother.hasValidGnssFix(latitude, longitude)
}

/**
 * Post-workout Extended Rauch-Tung-Striebel (ERTS/RTS) backward smoother for 5-state unicycle odometry
 * (REQ-FIL-017.1, ATT-7750).
 *
 * Reuses the exact 5-state unicycle model $[E, N, v, \psi, b_{\omega_z}]^T$ from ATT-131.
 * Pure Kotlin implementation: zero external linear algebra dependencies, < 50ms for 14,400 samples.
 */
@Suppress("TooManyFunctions", "MagicNumber")
object ExtendedRtsOdometrySmoother {

    const val STATE_DIM = 5
    const val EARTH_RADIUS_METERS = 6371000.0
    const val MAX_ACTIVE_SAMPLE_GAP_MS = 5_000L
    const val WHEEL_SPEED_VARIANCE_MPS2 = 0.05 // Matches live ATT Fused calibrated wheel variance (REQ-FIL-076.2)
    const val FOOT_POD_SPEED_VARIANCE_MPS2 = 0.08 // Matches live flat calibrated foot-pod variance (REQ-FIL-086.1, .3)
    private const val ISOLATED_WHEEL_SPIKE_VARIANCE_MPS2 = 25.0 // Damping for uncorroborated 1-tick wheel slip spikes
    private const val MIN_CHORD_DISPLACEMENT_METERS = 5.0
    private const val MIN_RUNNING_HEADING_SPEED_MPS = 0.8
    private const val MIN_BEARING_HEADING_SPEED_MPS = 1.2
    private const val ONE_HZ_REPLAY_MIN_DT_SEC = 0.5
    private const val MAX_ONE_HZ_YAW_RATE_RADPS = 0.35
    private const val YAW_RATE_WINDOW_MAX_GAP_MS = 3_000L
    private const val STATIONARY_SPEED_THRESHOLD_MPS = 0.05
    private const val SUSTAINED_DISMOUNT_MIN_SAMPLES = 4
    private const val SUSTAINED_DISMOUNT_MIN_SPAN_MS = 3_000L
    private const val GLITCH_NEIGHBOR_HALF_WIDTH = 3
    private const val GLITCH_NEIGHBOR_MAX_GAP_MS = 5_000L
    private const val GLITCH_IMMEDIATE_MAX_GAP_MS = 2_500L
    private const val GLITCH_MIN_MOVING_SPEED_MPS = 0.25
    private const val DISCONTINUITY_MAX_DT_GNSS_SEC = 5.0
    private const val TRANSITION_ENVELOPE_HALF_WIDTH = 5
    private const val TRANSITION_ENVELOPE_MAX_GAP_MS = 6_000L
    private const val SPEED_ENVELOPE_HALF_WIDTH = 4
    private const val SPEED_ENVELOPE_MAX_GAP_MS = 5_000L
    private const val MAX_DOPPLER_GNSS_ACCURACY_METERS = 50.0 // Live ReplayConfig.gnssMaxAccuracyM (REQ-FIL-077.1)
    private const val MAX_TRAJECTORY_SPEED_RATIO = 1.5
    private const val RECONCILIATION_DEADBAND_RATIO = 0.01
    private const val MAX_BRIDGED_CANOPY_GAP_MS = 60_000L

    private fun validAccuracy(s: RawOdometrySample): Double? = s.accuracyMeters?.takeIf { it.isFinite() && it > 0.0 }

    private fun isGnssSpeedTrusted(s: RawOdometrySample): Boolean =
        validAccuracy(s).let { it == null || it <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS }

    private fun isDopplerSpeedTrusted(s: RawOdometrySample): Boolean {
        val acc = validAccuracy(s) ?: return true
        return acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS ||
            (acc <= MAX_DOPPLER_GNSS_ACCURACY_METERS &&
                (s.carriageMode.isRunningMode() || s.carriageMode.isCyclingMode()))
    }

    private fun isPrefixRest(s: RawOdometrySample, stat: Boolean, acc: Double?, lim: Double): Boolean {
        val wMove = s.wheelSpeedMps?.let { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS } == true
        val pMove = s.footPodSpeedMps?.let { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS } == true
        val extStop = s.wheelStoppedConfirmed || s.footPodStoppedConfirmed
        val rest = !(wMove || pMove) && (s.carriageMode == PhoneCarriageMode.STATIONARY || extStop)
        val poor = acc == null || acc > lim
        return stat || (rest && poor)
    }
    private fun isCleanFix(s: RawOdometrySample, a: Double?, l: Double) = a != null && a <= l && s.hasValidGnssFix()

    private fun resolveCleanStartSeedIdx(samples: List<RawOdometrySample>, mask: BooleanArray, firstIdx: Int): Int {
        if (firstIdx < 0) return -1
        val lim = UnicycleOdometryEkf.COLD_START_POOR_ACCURACY_METERS
        val s0 = samples[firstIdx]; val fAcc = validAccuracy(s0); var seedIdx = firstIdx
        val scan = !isCleanFix(s0, fAcc, lim) && isPrefixRest(s0, mask[firstIdx], fAcc, lim)
        var i = if (scan) firstIdx + 1 else samples.size
        while (i < samples.size) {
            val s = samples[i]; val acc = validAccuracy(s); val clean = isCleanFix(s, acc, lim)
            if (clean && mask[i]) seedIdx = i
            i = if (!clean && isPrefixRest(s, mask[i], acc, lim)) i + 1 else samples.size
        }
        for (k in 0 until if (seedIdx > firstIdx) seedIdx else 0) {
            if (isPrefixRest(samples[k], mask[k], validAccuracy(samples[k]), lim)) mask[k] = true
        }
        return seedIdx
    }

    private fun isMovingExternalSpeed(sample: RawOdometrySample): Boolean =
        sample.wheelSpeedMps?.let { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS } == true ||
            sample.footPodSpeedMps?.let { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS } == true

    private fun isWheelStoppedGnssMoving(s: RawOdometrySample): Boolean {
        if (s.carriageMode == PhoneCarriageMode.STATIONARY) return false
        val wZero = s.wheelSpeedMps?.let { it.isFinite() && it <= STATIONARY_SPEED_THRESHOLD_MPS } == true
        val spd = s.speedMps?.takeIf { it.isFinite() }
        val stoppedAndTrusted = (s.wheelStoppedConfirmed || wZero) && isGnssSpeedTrusted(s)
        return stoppedAndTrusted && spd != null && spd > WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
    }
    private fun computeSustainedWheelDismountMask(
        samples: List<RawOdometrySample>,
        refLat: Double,
        refLon: Double
    ): BooleanArray {
        val n = samples.size
        val mask = BooleanArray(n) { samples[it].carriageMode == PhoneCarriageMode.WALKING_TRANSITION }
        var i = 0
        while (i < n) {
            if (!isWheelStoppedGnssMoving(samples[i])) { i++; continue }
            var j = i + 1; while (j < n && isWheelStoppedGnssMoving(samples[j])) j++
            val span = samples[j - 1].timestampMs - samples[i].timestampMs
            val sustained = j - i >= SUSTAINED_DISMOUNT_MIN_SAMPLES && span >= SUSTAINED_DISMOUNT_MIN_SPAN_MS
            val chordOk = sustained &&
                ErtsExternalDistanceConserver.hasCorroboratingDismountChord(samples, i, j, refLat, refLon)
            if (chordOk) {
                for (k in i until j) mask[k] = true
            }
            i = j
        }
        return mask
    }
    private fun isStationarySample(sample: RawOdometrySample, allowWheelDismount: Boolean = true): Boolean {
        if (isMovingExternalSpeed(sample)) return false
        val speed = sample.speedMps?.takeIf { it.isFinite() }; val gnssTrusted = isGnssSpeedTrusted(sample)
        val maxG = WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
        val gnssStopped = !gnssTrusted || speed == null || speed <= maxG
        val extStop = (sample.wheelStoppedConfirmed && (!allowWheelDismount || gnssStopped)) ||
            (sample.footPodStoppedConfirmed && gnssStopped)
        val cStat = !gnssTrusted || speed == null || speed <= 0.25
        val carriageStop = sample.carriageMode == PhoneCarriageMode.STATIONARY && cStat
        return extStop || carriageStop || (speed != null && speed <= STATIONARY_SPEED_THRESHOLD_MPS)
    }

    private fun sanitizeNonNegativeFinite(value: Double): Double = if (value.isFinite()) max(0.0, value) else 0.0

    private fun copyAndDecoupleVelocityPosition(
        src: Array<DoubleArray>,
        dst: Array<DoubleArray>,
        symmetric: Boolean
    ) {
        for (i in 0 until STATE_DIM) {
            System.arraycopy(src[i], 0, dst[i], 0, STATE_DIM)
        }
        dst[0][2] = 0.0
        dst[1][2] = 0.0
        if (symmetric) {
            for (i in 0 until STATE_DIM) {
                if (i != 2) {
                    dst[i][2] = 0.0
                    dst[2][i] = 0.0
                }
            }
        }
    }

    /**
     * Overflow-safe check for whether two consecutive sample timestamps span a pause gap (`dt > 5 s`, REQ-FIL-045.2).
     */
    internal fun isTimestampPauseGap(prevTimestampMs: Long, currTimestampMs: Long): Boolean {
        return currTimestampMs > prevTimestampMs &&
            prevTimestampMs <= Long.MAX_VALUE - MAX_ACTIVE_SAMPLE_GAP_MS &&
            currTimestampMs > prevTimestampMs + MAX_ACTIVE_SAMPLE_GAP_MS
    }

    /**
     * Checks whether the given coordinates represent a physically valid GNSS fix (REQ-FIL-019.2).
     *
     * Returns false if coordinates are null, NaN, out of geographic bounds ([-90, 90], [-180, 180]),
     * or at Null Island (0.0, 0.0) in the Gulf of Guinea.
     */
    fun hasValidGnssFix(lat: Double?, lon: Double?): Boolean {
        if (lat == null || lon == null) return false
        if (lat.isNaN() || lon.isNaN()) return false
        val inBounds = lat in -90.0..90.0 && lon in -180.0..180.0
        val notNullIsland = abs(lat) > 1e-6 || abs(lon) > 1e-6
        return inBounds && notNullIsland
    }

    /**
     * Runs backward RTS recursion on a recorded list of forward [OdometrySnapshot] points.
     *
     * Recursion:
     * $$C_k = P_{k|k} F_k^T (P_{k+1|k})^{-1}$$
     * $$x_{k|N} = x_{k|k} + C_k (x_{k+1|N} - x_{k+1|k})$$
     * $$P_{k|N} = P_{k|k} + C_k (P_{k+1|N} - P_{k+1|k}) C_k^T$$
     * with heading difference $\psi_{k+1|N} - \psi_{k+1|k}$ wrapped to $[-\pi, \pi)$.
     */
    @JvmOverloads
    fun smoothSnapshots(
        snapshots: List<OdometrySnapshot>, refLat: Double, refLon: Double,
        stationaryMask: BooleanArray? = null, discontinuityMask: BooleanArray? = null,
        maxSpeedEnvelope: DoubleArray? = null, pauseGapMask: BooleanArray? = null,
        wheelSpeedActiveMask: BooleanArray? = null, velocityDecoupled: Boolean = false
    ): List<SmoothedOdometryPoint> = smoothSnapshotsInternal(
        snapshots, refLat, refLon,
        RtsBackwardMasks(
            stationaryMask, discontinuityMask, maxSpeedEnvelope,
            pauseGapMask, wheelSpeedActiveMask, velocityDecoupled, gnssAnchored = null
        )
    )

    private fun smoothSnapshotsInternal(
        snapshots: List<OdometrySnapshot>, refLat: Double, refLon: Double, masks: RtsBackwardMasks
    ): List<SmoothedOdometryPoint> = when (val n = snapshots.size) {
        0 -> emptyList()
        1 -> listOf(buildSingleSnapshotPoint(snapshots[0], refLat, refLon, masks.stationary, masks.maxSpeedEnvelope))
        else -> {
            val smoothedStates = Array(n) { DoubleArray(STATE_DIM) }
            val smoothedCovs = Array(n) { Array(STATE_DIM) { DoubleArray(STATE_DIM) } }
            runBackwardRtsPass(snapshots, masks, smoothedStates, smoothedCovs)
            if (masks.velocityDecoupled && masks.gnssAnchored != null) {
                reconcileTrajectorySpeeds(snapshots, masks, smoothedStates)
            }
            ErtsExternalDistanceConserver.conserveExternalRuns(
                snapshots, masks.stationary, masks.discontinuity, masks.pauseGap,
                masks.externalConservation, smoothedStates
            )
            buildSmoothedPoints(snapshots, smoothedStates, refLat, refLon, masks.pauseGap)
        }
    }

    private class RtsBackwardMasks(
        val stationary: BooleanArray?, val discontinuity: BooleanArray?,
        val maxSpeedEnvelope: DoubleArray?, val pauseGap: BooleanArray?,
        val wheelActive: BooleanArray?, val velocityDecoupled: Boolean = false,
        val gnssAnchored: BooleanArray? = null,
        val externalConservation: ErtsExternalDistanceConserver.ExternalConservationInputs? = null
    )

    private class RtsBackwardScratch {
        val aug = Array(STATE_DIM) { DoubleArray(2 * STATE_DIM) }
        val invPNextPrior = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val pCurrPostWork = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val fNextWork = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val pNextPriorWork = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val fNextTransposed = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val pFt = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val ck = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val deltaX = DoubleArray(STATE_DIM); val cDeltaX = DoubleArray(STATE_DIM)
        val deltaCov = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val cDeltaCov = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val ckTransposed = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val cDeltaCovCt = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
    }

    private fun maskFlag(mask: BooleanArray?, idx: Int): Boolean = mask != null && idx in mask.indices && mask[idx]

    private fun isSnapshotPauseBoundary(snapshots: List<OdometrySnapshot>, pauseGapMask: BooleanArray?, idx: Int):
        Boolean = idx > 0 && (
            maskFlag(pauseGapMask, idx) ||
                isTimestampPauseGap(snapshots[idx - 1].timestampMs, snapshots[idx].timestampMs)
        )

    private fun clampSmoothedSpeed(rawSpeed: Double, isStationary: Boolean, maxSpeedEnvelope: DoubleArray?, idx: Int):
        Double {
        if (isStationary) return 0.0
        var speed = sanitizeNonNegativeFinite(rawSpeed)
        val envLimit = maxSpeedEnvelope?.getOrNull(idx)
        if (envLimit != null && envLimit.isFinite()) speed = min(speed, envLimit)
        return speed
    }

    private fun buildSingleSnapshotPoint(
        s0: OdometrySnapshot, refLat: Double, refLon: Double, stationaryMask: BooleanArray?, env: DoubleArray?
    ): SmoothedOdometryPoint {
        val x0 = s0.statePosterior
        val (lat, lon) = enuToLatLng(x0[0], x0[1], refLat, refLon)
        val speed0 = clampSmoothedSpeed(x0[2], maskFlag(stationaryMask, 0), env, 0)
        return SmoothedOdometryPoint(
            timestampMs = s0.timestampMs, eastMeters = x0[0], northMeters = x0[1], speedMps = speed0,
            headingRad = x0[3], gyroBiasRadPerSec = x0[4], latitude = lat, longitude = lon,
            bearingDeg = headingToBearingDeg(x0[3]), deltaDistanceMeters = 0.0
        )
    }

    private fun copyStateAndCov(
        srcState: DoubleArray, srcCov: Array<DoubleArray>, dstState: DoubleArray, dstCov: Array<DoubleArray>
    ) {
        for (i in 0 until STATE_DIM) {
            dstState[i] = srcState[i]
            for (j in 0 until STATE_DIM) dstCov[i][j] = srcCov[i][j]
        }
    }

    private class RtsBackwardContext(
        val snapshots: List<OdometrySnapshot>, val masks: RtsBackwardMasks,
        val smoothedStates: Array<DoubleArray>, val smoothedCovs: Array<Array<DoubleArray>>,
        val scratch: RtsBackwardScratch
    )

    private fun isBoundaryDecoupled(masks: RtsBackwardMasks, k: Int): Boolean {
        val stat = maskFlag(masks.stationary, k) || maskFlag(masks.stationary, k + 1)
        val disc = maskFlag(masks.discontinuity, k) || maskFlag(masks.discontinuity, k + 1)
        val wheel = maskFlag(masks.wheelActive, k) || maskFlag(masks.wheelActive, k + 1)
        return stat || disc || wheel
    }

    private fun runBackwardRtsPass(
        snapshots: List<OdometrySnapshot>,
        masks: RtsBackwardMasks,
        smoothedStates: Array<DoubleArray>,
        smoothedCovs: Array<Array<DoubleArray>>
    ) {
        val lastIdx = snapshots.lastIndex
        copyStateAndCov(
            snapshots[lastIdx].statePosterior, snapshots[lastIdx].covariancePosterior,
            smoothedStates[lastIdx], smoothedCovs[lastIdx]
        )
        smoothedStates[lastIdx][2] = clampSmoothedSpeed(
            smoothedStates[lastIdx][2], maskFlag(masks.stationary, lastIdx), masks.maxSpeedEnvelope, lastIdx
        )
        val ctx = RtsBackwardContext(snapshots, masks, smoothedStates, smoothedCovs, RtsBackwardScratch())
        for (k in snapshots.size - 2 downTo 0) {
            val curr = snapshots[k]
            val currStationary = maskFlag(masks.stationary, k)
            if (isSnapshotPauseBoundary(snapshots, masks.pauseGap, k + 1)) {
                copyStateAndCov(curr.statePosterior, curr.covariancePosterior, smoothedStates[k], smoothedCovs[k])
                smoothedStates[k][3] = UnicycleOdometryEkf.normalizeAngle(smoothedStates[k][3])
                smoothedStates[k][2] = clampSmoothedSpeed(
                    smoothedStates[k][2], currStationary, masks.maxSpeedEnvelope, k
                )
            } else {
                stepBackwardRts(k, currStationary, ctx)
            }
        }
    }

    private fun stepBackwardRts(k: Int, currStationary: Boolean, ctx: RtsBackwardContext) {
        val curr = ctx.snapshots[k]
        val next = ctx.snapshots[k + 1]
        val s = ctx.scratch
        val decoupled = isBoundaryDecoupled(ctx.masks, k)
        val pCurrPost = if (decoupled) {
            copyAndDecoupleVelocityPosition(curr.covariancePosterior, s.pCurrPostWork, symmetric = true)
            s.pCurrPostWork
        } else curr.covariancePosterior
        val fNext = if (decoupled) {
            copyAndDecoupleVelocityPosition(next.transitionJacobian, s.fNextWork, symmetric = false)
            s.fNextWork
        } else next.transitionJacobian
        val pNextPrior = if (decoupled) {
            copyAndDecoupleVelocityPosition(next.covariancePrior, s.pNextPriorWork, symmetric = true)
            s.pNextPriorWork
        } else next.covariancePrior

        invert5x5(pNextPrior, s.invPNextPrior, s.aug)
        transpose5x5(fNext, s.fNextTransposed)
        matMul5x5(pCurrPost, s.fNextTransposed, s.pFt)
        matMul5x5(s.pFt, s.invPNextPrior, s.ck)
        for (i in 0 until STATE_DIM) s.deltaX[i] = ctx.smoothedStates[k + 1][i] - next.statePrior[i]
        s.deltaX[3] = UnicycleOdometryEkf.normalizeAngle(s.deltaX[3])
        matVecMul5x5(s.ck, s.deltaX, s.cDeltaX)
        for (i in 0 until STATE_DIM) ctx.smoothedStates[k][i] = curr.statePosterior[i] + s.cDeltaX[i]
        if (ctx.masks.velocityDecoupled && !decoupled) {
            val pNextVV = next.covariancePrior[2][2]
            val cVV = if (pNextVV > 1e-12) (curr.covariancePosterior[2][2] / pNextVV).coerceIn(0.0, 1.0) else 0.0
            ctx.smoothedStates[k][2] = curr.statePosterior[2] + cVV * s.deltaX[2]
        }
        if (currStationary && maskFlag(ctx.masks.stationary, k + 1)) {
            ctx.smoothedStates[k][0] = ctx.smoothedStates[k + 1][0]
            ctx.smoothedStates[k][1] = ctx.smoothedStates[k + 1][1]
        }
        ctx.smoothedStates[k][3] = UnicycleOdometryEkf.normalizeAngle(ctx.smoothedStates[k][3])
        ctx.smoothedStates[k][2] = clampSmoothedSpeed(
            ctx.smoothedStates[k][2], currStationary, ctx.masks.maxSpeedEnvelope, k
        )
        updateSmoothedCovariance(k, pCurrPost, pNextPrior, ctx)
    }

    private fun updateSmoothedCovariance(
        k: Int, pCurrPost: Array<DoubleArray>, pNextPrior: Array<DoubleArray>, ctx: RtsBackwardContext
    ) {
        val s = ctx.scratch
        matSub5x5(ctx.smoothedCovs[k + 1], pNextPrior, s.deltaCov)
        matMul5x5(s.ck, s.deltaCov, s.cDeltaCov); transpose5x5(s.ck, s.ckTransposed)
        matMul5x5(s.cDeltaCov, s.ckTransposed, s.cDeltaCovCt)
        for (i in 0 until STATE_DIM) {
            for (j in 0 until STATE_DIM) ctx.smoothedCovs[k][i][j] = pCurrPost[i][j] + s.cDeltaCovCt[i][j]
        }
        symmetrize5x5(ctx.smoothedCovs[k])
    }

    private fun isCanopyBlocked(stat: BooleanArray, disc: BooleanArray, wheel: BooleanArray, idx: Int): Boolean =
        stat[idx] || disc[idx] || wheel[idx]
    private fun isCanopySpanValid(leftTs: Long, rightTs: Long): Boolean {
        val noOverflow = leftTs > Long.MAX_VALUE - MAX_BRIDGED_CANOPY_GAP_MS
        return rightTs > leftTs && (noOverflow || rightTs <= leftTs + MAX_BRIDGED_CANOPY_GAP_MS)
    }
    private fun isCanopyInteriorEligible(sample: RawOdometrySample, gatedSpeed: Double, blocked: Boolean): Boolean {
        val movingSport = sample.carriageMode.isRunningMode() || sample.carriageMode.isCyclingMode()
        return !blocked && movingSport && gatedSpeed.isFinite() && isDopplerSpeedTrusted(sample)
    }
    private fun hasValidCanopyBrackets(
        samples: List<RawOdometrySample>, stat: BooleanArray, disc: BooleanArray, wheel: BooleanArray,
        left: Int, right: Int
    ): Boolean {
        if (left < 0 || right >= samples.size) return false
        val clear = !isCanopyBlocked(stat, disc, wheel, left) && !isCanopyBlocked(stat, disc, wheel, right)
        return clear && isCanopySpanValid(samples[left].timestampMs, samples[right].timestampMs)
    }

    /** Extends reconciliation across bounded (`<= 60 s`) bracketed running/cycling canopy gaps (`REQ-FIL-090.2`). */
    private fun expandBracketedCanopyAnchorMask(
        effectiveSamples: List<RawOdometrySample>, stationaryMask: BooleanArray, discontinuityMask: BooleanArray,
        wheelSpeedActiveMask: BooleanArray, gatedSpeeds: DoubleArray, gnssAnchoredMask: BooleanArray
    ): BooleanArray {
        val n = effectiveSamples.size; val expanded = gnssAnchoredMask.copyOf(); var idx = 0
        while (idx < n) {
            if (gnssAnchoredMask[idx]) { idx++; continue }
            val gStart = idx
            while (idx < n && !gnssAnchoredMask[idx]) idx++
            val gEnd = idx - 1
            val bracketOk = hasValidCanopyBrackets(
                effectiveSamples, stationaryMask, discontinuityMask, wheelSpeedActiveMask, gStart - 1, gEnd + 1
            )
            if (bracketOk && (gStart..gEnd).all { j ->
                    val blocked = isCanopyBlocked(stationaryMask, discontinuityMask, wheelSpeedActiveMask, j)
                    isCanopyInteriorEligible(effectiveSamples[j], gatedSpeeds[j], blocked)
                }
            ) {
                for (j in gStart..gEnd) expanded[j] = true
            }
        }
        return expanded
    }

    private fun isStepPairFlagged(mask: BooleanArray?, k: Int): Boolean = maskFlag(mask, k) || maskFlag(mask, k - 1)

    private fun isEligibleForTrajectoryReconciliation(
        snapshots: List<OdometrySnapshot>, masks: RtsBackwardMasks, k: Int
    ): Boolean {
        val anchored = maskFlag(masks.gnssAnchored, k) && maskFlag(masks.gnssAnchored, k - 1)
        val blocked = isSnapshotPauseBoundary(snapshots, masks.pauseGap, k) || isStepPairFlagged(masks.stationary, k)
        val discOrWheel = isStepPairFlagged(masks.discontinuity, k) || isStepPairFlagged(masks.wheelActive, k)
        return anchored && !blocked && !discOrWheel
    }

    private fun stepChordMeters(states: Array<DoubleArray>, k: Int): Double =
        hypot(states[k][0] - states[k - 1][0], states[k][1] - states[k - 1][1])

    private fun hasTrajectorySpeedDivergence(
        snapshots: List<OdometrySnapshot>, masks: RtsBackwardMasks, smoothedStates: Array<DoubleArray>
    ): Boolean {
        var chordSum = 0.0; var baseSum = 0.0
        for (k in 1 until snapshots.size) {
            val dt = (snapshots[k].timestampMs - snapshots[k - 1].timestampMs) / 1000.0
            if (dt > 0.0 && isEligibleForTrajectoryReconciliation(snapshots, masks, k)) {
                chordSum += stepChordMeters(smoothedStates, k)
                baseSum += sanitizeNonNegativeFinite(smoothedStates[k][2]) * dt
            }
        }
        return baseSum > 0.0 && abs(chordSum - baseSum) / baseSum > RECONCILIATION_DEADBAND_RATIO
    }

    /** Reconciles post-RTS non-wheel smoothed speed with `(E, N)` trajectory chord (`REQ-FIL-085.2`–`.3`). */
    private fun reconcileTrajectorySpeeds(
        snapshots: List<OdometrySnapshot>, masks: RtsBackwardMasks, smoothedStates: Array<DoubleArray>
    ) {
        if (!hasTrajectorySpeedDivergence(snapshots, masks, smoothedStates)) return
        for (k in 1 until snapshots.size) {
            val dt = (snapshots[k].timestampMs - snapshots[k - 1].timestampMs) / 1000.0
            if (dt > 0.0 && isEligibleForTrajectoryReconciliation(snapshots, masks, k)) {
                val chordSpeed = stepChordMeters(smoothedStates, k) / dt
                val upperBound = sanitizeNonNegativeFinite(smoothedStates[k][2]) * MAX_TRAJECTORY_SPEED_RATIO
                smoothedStates[k][2] = clampSmoothedSpeed(min(chordSpeed, upperBound), false, masks.maxSpeedEnvelope, k)
            }
        }
    }

    private fun buildSmoothedPoints(
        snapshots: List<OdometrySnapshot>,
        smoothedStates: Array<DoubleArray>,
        refLat: Double,
        refLon: Double,
        pauseGapMask: BooleanArray?
    ): List<SmoothedOdometryPoint> {
        val result = ArrayList<SmoothedOdometryPoint>(snapshots.size)
        for (k in snapshots.indices) {
            val xk = smoothedStates[k]
            val (lat, lon) = enuToLatLng(xk[0], xk[1], refLat, refLon)
            val deltaDist = if (k == 0 || isSnapshotPauseBoundary(snapshots, pauseGapMask, k)) {
                0.0
            } else {
                val dt = (snapshots[k].timestampMs - snapshots[k - 1].timestampMs) / 1000.0
                if (dt > 0.0) sanitizeNonNegativeFinite(xk[2] * dt) else 0.0
            }
            result.add(
                SmoothedOdometryPoint(
                    timestampMs = snapshots[k].timestampMs, eastMeters = xk[0], northMeters = xk[1],
                    speedMps = xk[2], headingRad = xk[3], gyroBiasRadPerSec = xk[4],
                    latitude = lat, longitude = lon, bearingDeg = headingToBearingDeg(xk[3]),
                    deltaDistanceMeters = deltaDist
                )
            )
        }
        return result
    }

    /**
     * Executes complete forward EKF replay followed by backward RTS smoothing on raw samples.
     *
     * When [initialHeadingRad] is omitted (`Double.NaN`), resolves initial heading from the first
     * valid GNSS movement chord (falling back to moving GNSS bearing, then North `PI / 2.0`)
     * instead of hardcoding North (REQ-FIL-025.1, ATT-8705).
     */
    @JvmOverloads
    fun smoothSamples(
        samples: List<RawOdometrySample>,
        initialHeadingRad: Double = Double.NaN
    ): List<SmoothedOdometryPoint> {
        // REQ-FIL-019.2: Select tangent-plane reference origin strictly from the first valid GNSS sample
        val firstValidIdx = samples.indexOfFirst { it.hasValidGnssFix() }
        if (firstValidIdx < 0) {
            return emptyList()
        }

        val firstValidFix = samples[firstValidIdx]
        val refLat = firstValidFix.latitude!!
        val refLon = firstValidFix.longitude!!
        val resolvedGlobalHeading = resolveInitialHeadingRad(
            samples = samples,
            firstValidIdx = firstValidIdx,
            refLat = refLat,
            refLon = refLon,
            explicitHeadingRad = initialHeadingRad
        )

        // REQ-FIL-045.2: Partition contiguous active segments at every pause boundary (isPauseGap or dt > 5 s)
        val result = ArrayList<SmoothedOdometryPoint>(samples.size)
        var segStart = 0
        var fallbackEast = 0.0
        var fallbackNorth = 0.0
        var fallbackHeadingRad = resolvedGlobalHeading

        while (segStart < samples.size) {
            var segEnd = segStart + 1
            while (segEnd < samples.size) {
                val curr = samples[segEnd]
                val prev = samples[segEnd - 1]
                if (curr.isPauseGap || isTimestampPauseGap(prev.timestampMs, curr.timestampMs)) {
                    break
                }
                segEnd++
            }

            val segment = samples.subList(segStart, segEnd)
            val segSmoothed = smoothContiguousSegment(
                samples = segment,
                refLat = refLat,
                refLon = refLon,
                fallbackEast = fallbackEast,
                fallbackNorth = fallbackNorth,
                fallbackHeadingRad = fallbackHeadingRad,
                explicitInitialHeadingRad = if (segStart == 0) initialHeadingRad else Double.NaN
            )
            result.addAll(segSmoothed)
            val lastPt = segSmoothed.lastOrNull()
            if (lastPt != null) {
                if (lastPt.eastMeters.isFinite() && lastPt.northMeters.isFinite()) {
                    fallbackEast = lastPt.eastMeters
                    fallbackNorth = lastPt.northMeters
                }
                if (lastPt.headingRad.isFinite()) {
                    fallbackHeadingRad = lastPt.headingRad
                }
            }
            segStart = segEnd
        }

        return result
    }

    private fun smoothContiguousSegment(
        samples: List<RawOdometrySample>,
        refLat: Double,
        refLon: Double,
        fallbackEast: Double,
        fallbackNorth: Double,
        fallbackHeadingRad: Double,
        explicitInitialHeadingRad: Double
    ): List<SmoothedOdometryPoint> {
        val filteredYawRates = computeFilteredYawRates(samples)
        val segTs = LongArray(samples.size) { samples[it].timestampMs }
        val segRawWheel = DoubleArray(samples.size) { samples[it].wheelSpeedMps ?: Double.NaN }
        val segGnss = DoubleArray(samples.size) { samples[it].speedMps ?: Double.NaN }
        val hasWheelDist = samples.any { it.wheelDistanceM?.isFinite() == true }
        val segWheelDist = if (hasWheelDist) {
            DoubleArray(samples.size) { samples[it].wheelDistanceM ?: Double.NaN }
        } else null
        val wheelSan = WheelSpeedFreshnessTracker.sanitizeErtsWheelSpeeds(segTs, segRawWheel, segWheelDist, segGnss)
        val hasFootPod = samples.any { it.footPodSpeedMps != null }
        val hasFootPodDist = samples.any { it.footPodDistanceM?.isFinite() == true }
        val segPodDist = if (hasFootPodDist) {
            DoubleArray(samples.size) { samples[it].footPodDistanceM ?: Double.NaN }
        } else null
        val podSan = if (hasFootPod) {
            val segRawPod = DoubleArray(samples.size) { samples[it].footPodSpeedMps ?: Double.NaN }
            val segPodCad = if (samples.any { it.footPodCadenceSpm?.isFinite() == true }) {
                DoubleArray(samples.size) { samples[it].footPodCadenceSpm ?: Double.NaN }
            } else null
            FootPodSpeedFreshnessTracker.sanitizeErtsFootPodSeries(segTs, segRawPod, segPodDist, segPodCad, segGnss)
        } else null
        val effectiveSamples = samples.mapIndexed { i, s ->
            val sanW = wheelSan.sanitizedSpeeds[i].takeIf { it.isFinite() }
            val wStopped = s.wheelStoppedConfirmed || wheelSan.confirmedStoppedMask[i]
            val sanP = if (podSan != null) podSan.sanitizedSpeeds[i].takeIf { it.isFinite() } else s.footPodSpeedMps
            val pStopped = s.footPodStoppedConfirmed || (podSan?.confirmedStoppedMask?.get(i) == true)
            val wheelSame = sanW == s.wheelSpeedMps && wStopped == s.wheelStoppedConfirmed
            val podSame = sanP == s.footPodSpeedMps && pStopped == s.footPodStoppedConfirmed
            if (wheelSame && podSame) {
                s
            } else {
                s.copy(
                    wheelSpeedMps = sanW, wheelStoppedConfirmed = wStopped,
                    footPodSpeedMps = sanP, footPodStoppedConfirmed = pStopped
                )
            }
        }

        val sustainedDismountMask = computeSustainedWheelDismountMask(effectiveSamples, refLat, refLon)
        val stationaryMask = BooleanArray(effectiveSamples.size) { i ->
            isStationarySample(effectiveSamples[i], allowWheelDismount = sustainedDismountMask[i])
        }
        ErtsExternalDistanceConserver.clampZeroDisplacementColdStartDopplerBursts(
            effectiveSamples, stationaryMask, refLat, refLon
        )
        val gatedSpeeds = preGateIsolatedSpeedGlitches(effectiveSamples, stationaryMask)
        val hasDirectSpeed = effectiveSamples.indices.any { i ->
            !stationaryMask[i] && (
                effectiveSamples[i].wheelSpeedMps?.isFinite() == true ||
                    effectiveSamples[i].footPodSpeedMps?.isFinite() == true ||
                    (gatedSpeeds[i].isFinite() && isDopplerSpeedTrusted(effectiveSamples[i]))
                )
        }
        val discontinuityMask = BooleanArray(samples.size)
        val wheelSpeedActiveMask = BooleanArray(samples.size)
        val wheelOnlyActiveMask = BooleanArray(samples.size)
        val wheelStoppedMask = BooleanArray(samples.size)
        val wheelIsolatedSpikeMask = BooleanArray(samples.size)
        val footPodOnlyActiveMask = BooleanArray(samples.size)
        val footPodStoppedMask = BooleanArray(samples.size)
        val gnssAnchoredMask = BooleanArray(samples.size)
        val openSkyAnchoredMask = BooleanArray(samples.size)

        val segFirstValidIdx = samples.indexOfFirst { it.hasValidGnssFix() }
        val initSeedIdx = resolveCleanStartSeedIdx(effectiveSamples, stationaryMask, segFirstValidIdx)
        val initEast: Double
        val initNorth: Double
        val initPosStdDev: Double
        val resolvedInitialHeading: Double
        if (initSeedIdx >= 0) {
            val seedFix = samples[initSeedIdx]
            val (e, n) = latLngToEnu(seedFix.latitude!!, seedFix.longitude!!, refLat, refLon)
            initEast = e; initNorth = n
            val seedAcc = seedFix.accuracyMeters?.takeIf { it.isFinite() && it > 0.0 }
            initPosStdDev = if (seedAcc != null && seedAcc > UnicycleOdometryEkf.COLD_START_POOR_ACCURACY_METERS) {
                max(5.0, min(seedAcc, 35.0))
            } else 5.0
            resolvedInitialHeading = resolveInitialHeadingRad(
                samples, initSeedIdx, refLat, refLon, explicitInitialHeadingRad
            )
        } else {
            initEast = fallbackEast; initNorth = fallbackNorth; initPosStdDev = 5.0
            resolvedInitialHeading = if (explicitInitialHeadingRad.isFinite()) {
                UnicycleOdometryEkf.normalizeAngle(explicitInitialHeadingRad)
            } else fallbackHeadingRad
        }

        // Initialize forward EKF (disable internal snapshotList copies since smoothSamples records its own)
        val initialGatedSpeed = gatedSpeeds.firstOrNull()
            ?.takeIf { it.isFinite() && isDopplerSpeedTrusted(effectiveSamples[0]) }
            ?: effectiveSamples.firstOrNull()?.wheelSpeedMps?.takeIf { it.isFinite() }
            ?: effectiveSamples.firstOrNull()?.footPodSpeedMps?.takeIf { it.isFinite() }
            ?: 0.0
        val ekf = UnicycleOdometryEkf(
            initialEast = initEast,
            initialNorth = initNorth,
            initialSpeed = if (stationaryMask[0]) 0.0 else sanitizeNonNegativeFinite(initialGatedSpeed),
            initialHeadingRad = resolvedInitialHeading,
            initialPositionStdDev = initPosStdDev,
            recordSnapshots = false
        )

        val snapshots = ArrayList<OdometrySnapshot>(samples.size)

        var lastTimeMs = samples.first().timestampMs
        var hasChordAnchor = false
        var chordAnchorEast = 0.0
        var chordAnchorNorth = 0.0
        var chordAnchorTimeMs = 0L
        var hasLastValidGnss = false
        var lastValidGnssEast = 0.0
        var lastValidGnssNorth = 0.0
        var lastValidGnssTsMs = 0L

        for (i in samples.indices) {
            val sample = samples[i]
            val dtSec = if (i == 0) 1.0 else max(0.001, (sample.timestampMs - lastTimeMs) / 1000.0)
            lastTimeMs = sample.timestampMs
            val isStationary = stationaryMask[i]

            // 1. Predict step with 1-Hz snapshot yaw-rate anti-aliasing (REQ-FIL-025.2, REQ-FIL-070.3)
            val validSpeed = gatedSpeeds[i].takeIf { it.isFinite() }
            val effSample = effectiveSamples[i]
            val rawSanWheel = effSample.wheelSpeedMps?.takeIf { it.isFinite() }
            val dismountOverride = !isStationary && sustainedDismountMask[i] && isGnssSpeedTrusted(effSample) && (
                effSample.wheelStoppedConfirmed ||
                    (rawSanWheel != null && rawSanWheel <= STATIONARY_SPEED_THRESHOLD_MPS &&
                        validSpeed != null && validSpeed > WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS)
                )
            val validWheelSpeed = if (dismountOverride) null else rawSanWheel
            val rawSanPod = if (validWheelSpeed != null) null else effSample.footPodSpeedMps?.takeIf { it.isFinite() }
            val podZeroVeto = !isStationary && isGnssSpeedTrusted(effSample) && (
                effSample.footPodStoppedConfirmed ||
                    (rawSanPod != null && rawSanPod <= STATIONARY_SPEED_THRESHOLD_MPS &&
                        validSpeed != null && validSpeed > FootPodSpeedFreshnessTracker.FAULT_VETO_MIN_GNSS_SPEED_MPS)
                )
            val validFootPodSpeed = if (podZeroVeto) null else rawSanPod
            val wheelActive = !isStationary && validWheelSpeed != null &&
                validWheelSpeed > STATIONARY_SPEED_THRESHOLD_MPS
            val footPodActive = !isStationary && validFootPodSpeed != null &&
                validFootPodSpeed > STATIONARY_SPEED_THRESHOLD_MPS
            wheelSpeedActiveMask[i] = wheelActive || footPodActive
            wheelOnlyActiveMask[i] = wheelActive
            wheelStoppedMask[i] = effSample.wheelStoppedConfirmed
            footPodOnlyActiveMask[i] = footPodActive
            footPodStoppedMask[i] = effSample.footPodStoppedConfirmed
            val useAntiAliasedYaw = dtSec >= ONE_HZ_REPLAY_MIN_DT_SEC && validWheelSpeed == null
            val rawYawRate = sample.worldYawRateRadPerSec?.takeIf { it.isFinite() } ?: 0.0
            val yawRate = if (useAntiAliasedYaw) filteredYawRates[i] else rawYawRate
            val acc = validAccuracy(sample) ?: 10.0
            val hasTrustedGnss = sample.hasValidGnssFix() && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
            val modeProfile = sample.carriageMode.profile
            val gyroNoiseScale = if (useAntiAliasedYaw && hasTrustedGnss) modeProfile.ertsGyroNoiseScale else 1.0

            ekf.predict(dtSec, yawRate, sample.timestampMs, gyroNoiseScale, isStationary = isStationary)

            // Capture prior state and transition Jacobian right after predict
            val priorState = DoubleArray(STATE_DIM) { j ->
                when (j) {
                    0 -> ekf.eastMeters
                    1 -> ekf.northMeters
                    2 -> ekf.speedMps
                    3 -> ekf.headingRad
                    else -> ekf.gyroBiasRadPerSec
                }
            }
            val priorCov = ekf.getCovarianceCopy()
            val transJac = ekf.getTransitionJacobianCopy()

            val enuCoords = if (sample.hasValidGnssFix()) {
                latLngToEnu(sample.latitude!!, sample.longitude!!, refLat, refLon)
            } else {
                null
            }

            // Detect dt_gnss-normalized teleport/unpin step discontinuities using pre-gated speed (REQ-FIL-036.3)
            var isDiscontinuity = false
            if (hasTrustedGnss && enuCoords != null) {
                if (hasLastValidGnss && !isStationary) {
                    val dtGnssSec = (sample.timestampMs - lastValidGnssTsMs) / 1000.0
                    if (dtGnssSec > 0.0 && dtGnssSec <= DISCONTINUITY_MAX_DT_GNSS_SEC) {
                        val stepDist = hypot(enuCoords.first - lastValidGnssEast, enuCoords.second - lastValidGnssNorth)
                        val localSpeedRef = validWheelSpeed ?: validFootPodSpeed ?: validSpeed ?: ekf.speedMps
                        val rapidTeleport = (stepDist / dtGnssSec) > max(6.0, localSpeedRef * 2.2 + 2.5)
                        val postStandstillJump = i > 0 && stationaryMask[i - 1] &&
                            stepDist > max(5.0, localSpeedRef * dtGnssSec * 2.0 + 2.0)
                        if (rapidTeleport || postStandstillJump) {
                            isDiscontinuity = true
                        }
                    }
                }
                lastValidGnssEast = enuCoords.first
                lastValidGnssNorth = enuCoords.second
                lastValidGnssTsMs = sample.timestampMs
                hasLastValidGnss = true
            }
            discontinuityMask[i] = isDiscontinuity

            if (isStationary || isDiscontinuity) {
                transJac[0][2] = 0.0
                transJac[1][2] = 0.0
                priorCov[0][2] = 0.0
                priorCov[2][0] = 0.0
                priorCov[1][2] = 0.0
                priorCov[2][1] = 0.0
            }

            // 2. Anchor heading from GNSS displacement chord before position update so position
            //    cross-covariance never drives speed x[2] negative (REQ-FIL-025.1, REQ-FIL-025.2)
            if (!isStationary && enuCoords != null && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS) {
                val (eastM, northM) = enuCoords
                if (!hasChordAnchor || isDiscontinuity) {
                    hasChordAnchor = true
                    chordAnchorEast = eastM
                    chordAnchorNorth = northM
                    chordAnchorTimeMs = sample.timestampMs
                } else {
                    val dE = eastM - chordAnchorEast
                    val dN = northM - chordAnchorNorth
                    val chordDist = hypot(dE, dN)
                    val dtChord = (sample.timestampMs - chordAnchorTimeMs) / 1000.0
                    if (chordDist >= MIN_CHORD_DISPLACEMENT_METERS && dtChord > 0.0) {
                        val chordSpeed = chordDist / dtChord
                        if (chordSpeed >= MIN_RUNNING_HEADING_SPEED_MPS) {
                            val chordHeadingRad = atan2(dN, dE)
                            val angularSigma = atan2(acc, chordDist)
                            val chordVar = (angularSigma * angularSigma).coerceIn(0.01, 0.25)
                            ekf.updateOfflineHeading(chordHeadingRad, chordVar, sample.timestampMs)
                        }
                        chordAnchorEast = eastM
                        chordAnchorNorth = northM
                        chordAnchorTimeMs = sample.timestampMs
                    }
                }
            }

            // 3. Apply ZUPT / speed BEFORE GNSS position update (REQ-FIL-036.3, REQ-FIL-076.2)
            val trustedDopplerSpeed = validSpeed?.takeIf { isDopplerSpeedTrusted(effSample) }
            if (isStationary) {
                ekf.applyZeroVelocityUpdate(sample.timestampMs)
            } else {
                validWheelSpeed?.let { ws ->
                    val isSpike = isIsolatedWheelSpeedSpike(effectiveSamples, stationaryMask, i, ws)
                    wheelIsolatedSpikeMask[i] = isSpike
                    val wVar = if (isSpike) ISOLATED_WHEEL_SPIKE_VARIANCE_MPS2 else WHEEL_SPEED_VARIANCE_MPS2
                    ekf.updateSpeed(ws, wVar, sample.timestampMs)
                } ?: validFootPodSpeed?.let { ps ->
                    ekf.updateSpeed(ps, FOOT_POD_SPEED_VARIANCE_MPS2, sample.timestampMs)
                } ?: trustedDopplerSpeed?.let { s ->
                    val sVar = AttFusedColdStartHelper.calibratedDopplerSpeedVariance(acc)
                    ekf.updateSpeed(s, sVar, sample.timestampMs)
                }
            }
            val skipPoorPrefix = i < initSeedIdx && initSeedIdx > segFirstValidIdx &&
                isStationary && acc > UnicycleOdometryEkf.COLD_START_POOR_ACCURACY_METERS
            val gnssAccepted = if (enuCoords != null && !skipPoorPrefix) {
                ekf.updateGnssPosition(
                    eastMeters = enuCoords.first,
                    northMeters = enuCoords.second,
                    accuracyMeters = acc,
                    timestampMs = sample.timestampMs,
                    isStationary = isStationary,
                    decoupleVelocity = isDiscontinuity || wheelActive || footPodActive || hasDirectSpeed
                )
            } else {
                false
            }
            gnssAnchoredMask[i] = gnssAccepted && hasTrustedGnss
            openSkyAnchoredMask[i] = gnssAnchoredMask[i] &&
                acc <= ErtsExternalDistanceConserver.OPEN_SKY_TRAJECTORY_GUARD_MAX_ACC_M
            if (!isStationary && !isDiscontinuity) {
                // 4. Doppler / running-pace GNSS bearing heading update
                if (trustedDopplerSpeed != null && sample.bearingDeg != null && sample.bearingDeg.isFinite()) {
                    val enuHeadingRad = UnicycleOdometryEkf.normalizeAngle(Math.toRadians(90.0 - sample.bearingDeg))
                    if (trustedDopplerSpeed > UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS) {
                        ekf.updateDopplerHeading(enuHeadingRad, Math.toRadians(5.0) * Math.toRadians(5.0), sample.timestampMs)
                    } else if (trustedDopplerSpeed >= MIN_BEARING_HEADING_SPEED_MPS && hasTrustedGnss) {
                        val speedRatio = UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS / trustedDopplerSpeed
                        val bearingVar = (0.04 * speedRatio * speedRatio).coerceIn(0.04, 0.40)
                        ekf.updateOfflineHeading(enuHeadingRad, bearingVar, sample.timestampMs)
                    }
                }
            }

            // Capture posterior state and covariance after measurement updates
            val postState = DoubleArray(STATE_DIM) { j ->
                when (j) {
                    0 -> ekf.eastMeters
                    1 -> ekf.northMeters
                    2 -> ekf.speedMps
                    3 -> ekf.headingRad
                    else -> ekf.gyroBiasRadPerSec
                }
            }
            val postCov = ekf.getCovarianceCopy()

            snapshots.add(
                OdometrySnapshot(
                    timestampMs = sample.timestampMs,
                    dtSec = dtSec,
                    statePrior = priorState,
                    covariancePrior = priorCov,
                    transitionJacobian = transJac,
                    statePosterior = postState,
                    covariancePosterior = postCov
                )
            )
        }

        val maxSpeedEnvelope = computeTransitionSpeedEnvelope(
            effectiveSamples, stationaryMask, discontinuityMask, gatedSpeeds
        )
        val reconcileAnchorMask = expandBracketedCanopyAnchorMask(
            effectiveSamples, stationaryMask, discontinuityMask, wheelSpeedActiveMask, gatedSpeeds, gnssAnchoredMask
        )
        val externalConservation = if (segWheelDist != null || segPodDist != null || hasFootPod) {
            ErtsExternalDistanceConserver.ExternalConservationInputs(
                wheelOnlyActiveMask, wheelStoppedMask, wheelIsolatedSpikeMask, segWheelDist,
                footPodOnlyActiveMask, footPodStoppedMask, segPodDist, openSkyAnchoredMask
            )
        } else null
        return smoothSnapshotsInternal(
            snapshots, refLat, refLon,
            RtsBackwardMasks(
                stationaryMask, discontinuityMask, maxSpeedEnvelope,
                pauseGap = null, wheelActive = wheelSpeedActiveMask,
                velocityDecoupled = hasDirectSpeed, gnssAnchored = reconcileAnchorMask,
                externalConservation = externalConservation
            )
        )
    }

    /**
     * Pre-gates isolated 1-tick geometric speed glitches against nearby non-stationary neighbors
     * (`>= 2` moving neighbors within `±3` epochs / `5 s`) without clipping genuine launches
     * (`0, 0, 2.0, 2.2`) or multi-second sprint accelerations (`2.0 -> 3.5 -> 5.0 -> 6.0 m/s`,
     * REQ-FIL-036.3).
     */
    private fun preGateIsolatedSpeedGlitches(
        samples: List<RawOdometrySample>,
        stationaryMask: BooleanArray
    ): DoubleArray {
        val n = samples.size
        val gated = DoubleArray(n) { i ->
            samples[i].speedMps?.takeIf { it.isFinite() } ?: Double.NaN
        }
        val scratch = DoubleArray(2 * GLITCH_NEIGHBOR_HALF_WIDTH)
        for (i in 0 until n) {
            if (stationaryMask[i]) continue
            if (samples[i].wheelSpeedMps?.let { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS } == true) continue
            val s = gated[i]
            if (!s.isFinite() || s <= STATIONARY_SPEED_THRESHOLD_MPS) continue

            val centerTs = samples[i].timestampMs
            var count = 0
            val lo = max(0, i - GLITCH_NEIGHBOR_HALF_WIDTH)
            val hi = min(n - 1, i + GLITCH_NEIGHBOR_HALF_WIDTH)
            for (j in lo..hi) {
                if (j == i || stationaryMask[j]) continue
                if (abs(samples[j].timestampMs - centerTs) > GLITCH_NEIGHBOR_MAX_GAP_MS) continue
                val nj = samples[j].speedMps?.takeIf { it.isFinite() && it > GLITCH_MIN_MOVING_SPEED_MPS } ?: continue
                scratch[count++] = nj
            }
            if (count < 2) continue

            // Insertion sort tiny scratch[0 until count]
            for (a in 1 until count) {
                val key = scratch[a]
                var b = a - 1
                while (b >= 0 && scratch[b] > key) {
                    scratch[b + 1] = scratch[b]
                    b--
                }
                scratch[b + 1] = key
            }
            val localMedian = if (count % 2 == 1) {
                scratch[count / 2]
            } else {
                0.5 * (scratch[count / 2 - 1] + scratch[count / 2])
            }
            val spikeThreshold = max(2.0 * localMedian, localMedian + 2.5)
            if (s <= spikeThreshold) continue

            val prevMoving = if (i > 0 && !stationaryMask[i - 1] &&
                abs(centerTs - samples[i - 1].timestampMs) <= GLITCH_IMMEDIATE_MAX_GAP_MS
            ) {
                samples[i - 1].speedMps?.takeIf { it.isFinite() }
            } else {
                null
            }
            val nextMoving = if (i + 1 < n && !stationaryMask[i + 1] &&
                abs(samples[i + 1].timestampMs - centerTs) <= GLITCH_IMMEDIATE_MAX_GAP_MS
            ) {
                samples[i + 1].speedMps?.takeIf { it.isFinite() }
            } else {
                null
            }
            val corroboratedByImmediateNeighbor = (prevMoving != null && prevMoving >= 0.75 * s) ||
                (nextMoving != null && nextMoving >= 0.75 * s)
            if (!corroboratedByImmediateNeighbor) {
                gated[i] = localMedian
            }
        }
        return gated
    }

    private fun isIsolatedWheelSpeedSpike(
        samples: List<RawOdometrySample>,
        stationaryMask: BooleanArray,
        idx: Int,
        ws: Double
    ): Boolean {
        var spike = false
        val hasMovingNeighbors = idx > 0 && idx < samples.lastIndex && !stationaryMask[idx - 1]
        if (hasMovingNeighbors && !stationaryMask[idx + 1]) {
            val centerTs = samples[idx].timestampMs
            val prev = samples[idx - 1]
            val next = samples[idx + 1]
            val gapsOk = abs(centerTs - prev.timestampMs) <= GLITCH_IMMEDIATE_MAX_GAP_MS &&
                abs(next.timestampMs - centerTs) <= GLITCH_IMMEDIATE_MAX_GAP_MS
            val prevW = prev.wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
            val nextW = next.wheelSpeedMps?.takeIf { it.isFinite() && it >= 0.0 }
            if (gapsOk && prevW != null && nextW != null) {
                val ref = max(prevW, nextW)
                spike = ws > max(1.8 * ref, ref + 2.5)
            }
        }
        return spike
    }

    private fun computeTransitionSpeedEnvelope(
        samples: List<RawOdometrySample>,
        stationaryMask: BooleanArray,
        discontinuityMask: BooleanArray,
        gatedSpeeds: DoubleArray
    ): DoubleArray {
        val n = samples.size
        val envelope = DoubleArray(n) { Double.POSITIVE_INFINITY }
        for (i in 0 until n) {
            if (stationaryMask[i]) continue
            val centerTs = samples[i].timestampMs
            var nearTransition = false
            val tLo = max(0, i - TRANSITION_ENVELOPE_HALF_WIDTH)
            val tHi = min(n - 1, i + TRANSITION_ENVELOPE_HALF_WIDTH)
            for (j in tLo..tHi) {
                if (abs(samples[j].timestampMs - centerTs) > TRANSITION_ENVELOPE_MAX_GAP_MS) continue
                if (discontinuityMask[j] || (j > 0 && stationaryMask[j] != stationaryMask[j - 1])) {
                    nearTransition = true
                    break
                }
            }
            if (!nearTransition) continue

            var localMax = Double.NEGATIVE_INFINITY
            val sLo = max(0, i - SPEED_ENVELOPE_HALF_WIDTH)
            val sHi = min(n - 1, i + SPEED_ENVELOPE_HALF_WIDTH)
            for (m in sLo..sHi) {
                if (stationaryMask[m]) continue
                if (abs(samples[m].timestampMs - centerTs) > SPEED_ENVELOPE_MAX_GAP_MS) continue
                val spd = samples[m].wheelSpeedMps?.takeIf { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS }
                    ?: samples[m].footPodSpeedMps?.takeIf { it.isFinite() && it > STATIONARY_SPEED_THRESHOLD_MPS }
                    ?: gatedSpeeds[m].takeIf { it.isFinite() && it >= 0.0 }
                    ?: continue
                if (spd > localMax) localMax = spd
            }
            if (localMax.isFinite() && localMax >= 0.0) {
                envelope[i] = localMax * 1.25 + 0.5
            }
        }
        return envelope
    }

    private fun resolveInitialHeadingRad(
        samples: List<RawOdometrySample>,
        firstValidIdx: Int,
        refLat: Double,
        refLon: Double,
        explicitHeadingRad: Double
    ): Double {
        if (explicitHeadingRad.isFinite()) {
            return UnicycleOdometryEkf.normalizeAngle(explicitHeadingRad)
        }

        val firstFix = samples[firstValidIdx]
        val (firstEast, firstNorth) = latLngToEnu(firstFix.latitude!!, firstFix.longitude!!, refLat, refLon)
        val firstFixTimeMs = firstFix.timestampMs
        for (j in (firstValidIdx + 1) until samples.size) {
            val s = samples[j]
            if (!s.hasValidGnssFix()) continue
            val acc = s.accuracyMeters ?: 10.0
            if (acc > UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS) continue

            val (eastM, northM) = latLngToEnu(s.latitude!!, s.longitude!!, refLat, refLon)
            val dE = eastM - firstEast
            val dN = northM - firstNorth
            val dist = hypot(dE, dN)
            val dtSec = (s.timestampMs - firstFixTimeMs) / 1000.0
            if (dist >= MIN_CHORD_DISPLACEMENT_METERS && (dtSec <= 0.0 || dist / dtSec >= 0.4)) {
                return atan2(dN, dE)
            }
        }

        val movingBearing = samples.firstOrNull {
            it.bearingDeg != null && it.bearingDeg.isFinite() && (it.speedMps == null || it.speedMps >= 0.5)
        }?.bearingDeg
        if (movingBearing != null) {
            return UnicycleOdometryEkf.normalizeAngle(Math.toRadians(90.0 - movingBearing))
        }

        return PI / 2.0
    }

    private fun computeFilteredYawRates(samples: List<RawOdometrySample>): DoubleArray {
        val n = samples.size
        val filtered = DoubleArray(n)
        for (i in 0 until n) {
            val sample = samples[i]
            val halfWidth = sample.carriageMode.profile.ertsYawHalfWidthSamples.coerceIn(0, 3)
            val centerTs = sample.timestampMs
            var sum = 0.0
            var count = 0
            val lo = max(0, i - halfWidth)
            val hi = min(n - 1, i + halfWidth)
            for (j in lo..hi) {
                val yr = samples[j].worldYawRateRadPerSec ?: continue
                if (!yr.isFinite()) continue
                if (abs(samples[j].timestampMs - centerTs) <= YAW_RATE_WINDOW_MAX_GAP_MS) {
                    sum += yr
                    count++
                }
            }
            val meanRate = if (count > 0) sum / count else 0.0
            val yawCap = if (sample.carriageMode == PhoneCarriageMode.BIKE_HANDLEBAR) 1.5 else MAX_ONE_HZ_YAW_RATE_RADPS
            filtered[i] = meanRate.coerceIn(-yawCap, yawCap)
        }
        return filtered
    }

    fun enuToLatLng(eastM: Double, northM: Double, refLat: Double, refLon: Double): Pair<Double, Double> {
        val lat = refLat + Math.toDegrees(northM / EARTH_RADIUS_METERS)
        val cosRef = cos(Math.toRadians(refLat))
        val lon = if (abs(cosRef) > 1e-6) {
            refLon + Math.toDegrees(eastM / (EARTH_RADIUS_METERS * cosRef))
        } else {
            refLon
        }
        return Pair(lat, lon)
    }

    fun latLngToEnu(lat: Double, lon: Double, refLat: Double, refLon: Double): Pair<Double, Double> {
        val dLatRad = Math.toRadians(lat - refLat)
        val dLonRad = Math.toRadians(lon - refLon)
        val northMeters = dLatRad * EARTH_RADIUS_METERS
        val eastMeters = dLonRad * EARTH_RADIUS_METERS * cos(Math.toRadians(refLat))
        return Pair(eastMeters, northMeters)
    }

    fun headingToBearingDeg(headingRad: Double): Double {
        val deg = Math.toDegrees(PI / 2.0 - headingRad)
        var norm = deg % 360.0
        if (norm < 0.0) norm += 360.0
        return norm
    }

    /**
     * Pure Kotlin Gauss-Jordan 5x5 matrix inversion with partial pivoting.
     */
    fun invert5x5(m: Array<DoubleArray>): Array<DoubleArray> {
        val out = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val aug = Array(STATE_DIM) { DoubleArray(2 * STATE_DIM) }
        invert5x5(m, out, aug)
        return out
    }

    fun invert5x5(m: Array<DoubleArray>, out: Array<DoubleArray>, aug: Array<DoubleArray>) {
        val n = STATE_DIM
        for (i in 0 until n) {
            val mi = m[i]
            val augi = aug[i]
            for (j in 0 until n) {
                augi[j] = mi[j]
                augi[j + n] = if (i == j) 1.0 else 0.0
            }
        }

        for (col in 0 until n) {
            var maxRow = col
            var maxVal = abs(aug[col][col])
            for (row in col + 1 until n) {
                val v = abs(aug[row][col])
                if (v > maxVal) {
                    maxVal = v
                    maxRow = row
                }
            }

            if (maxVal < 1e-12) {
                // Tikhonov regularization for near-singular covariance blocks
                aug[col][col] += 1e-6
            }

            if (maxRow != col) {
                val temp = aug[col]
                aug[col] = aug[maxRow]
                aug[maxRow] = temp
            }

            val pivot = aug[col][col]
            val invPivot = 1.0 / pivot
            val augCol = aug[col]
            for (j in 0 until 2 * n) {
                augCol[j] *= invPivot
            }

            for (r in 0 until n) {
                if (r != col) {
                    val factor = aug[r][col]
                    if (abs(factor) > 1e-15) {
                        val augR = aug[r]
                        for (j in 0 until 2 * n) {
                            augR[j] -= factor * augCol[j]
                        }
                    }
                }
            }
        }

        for (i in 0 until n) {
            val augi = aug[i]
            val outi = out[i]
            for (j in 0 until n) {
                outi[j] = augi[j + n]
            }
        }
    }

    fun matMul5x5(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        matMul5x5(a, b, res)
        return res
    }

    fun matMul5x5(a: Array<DoubleArray>, b: Array<DoubleArray>, out: Array<DoubleArray>) {
        val n = STATE_DIM
        for (i in 0 until n) {
            val outi = out[i]
            for (j in 0 until n) {
                outi[j] = 0.0
            }
            for (k in 0 until n) {
                val aik = a[i][k]
                if (abs(aik) > 1e-15) {
                    val bk = b[k]
                    for (j in 0 until n) {
                        outi[j] += aik * bk[j]
                    }
                }
            }
        }
    }

    fun matVecMul5x5(a: Array<DoubleArray>, v: DoubleArray): DoubleArray {
        val res = DoubleArray(STATE_DIM)
        matVecMul5x5(a, v, res)
        return res
    }

    fun matVecMul5x5(a: Array<DoubleArray>, v: DoubleArray, out: DoubleArray) {
        val n = STATE_DIM
        for (i in 0 until n) {
            var sum = 0.0
            val ai = a[i]
            for (j in 0 until n) {
                sum += ai[j] * v[j]
            }
            out[i] = sum
        }
    }

    fun matSub5x5(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        matSub5x5(a, b, res)
        return res
    }

    fun matSub5x5(a: Array<DoubleArray>, b: Array<DoubleArray>, out: Array<DoubleArray>) {
        val n = STATE_DIM
        for (i in 0 until n) {
            val ai = a[i]
            val bi = b[i]
            val outi = out[i]
            for (j in 0 until n) {
                outi[j] = ai[j] - bi[j]
            }
        }
    }

    fun transpose5x5(a: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        transpose5x5(a, res)
        return res
    }

    fun transpose5x5(a: Array<DoubleArray>, out: Array<DoubleArray>) {
        val n = STATE_DIM
        for (i in 0 until n) {
            for (j in 0 until n) {
                out[i][j] = a[j][i]
            }
        }
    }

    fun symmetrize5x5(a: Array<DoubleArray>) {
        val n = STATE_DIM
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val avg = 0.5 * (a[i][j] + a[j][i])
                a[i][j] = avg
                a[j][i] = avg
            }
        }
    }
}
