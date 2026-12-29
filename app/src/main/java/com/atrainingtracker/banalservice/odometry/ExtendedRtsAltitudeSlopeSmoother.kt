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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Smoothed vertical elevation and terrain slope point output by the Extended RTS backward pass
 * (REQ-FIL-017.2, TST-FIL-017.2, ATT-7750).
 *
 * @property timestampMs Timestamp in milliseconds.
 * @property altitudeM Smoothed zero-phase elevation in meters.
 * @property slopePercent Smoothed terrain slope grade in percent (e.g. 8.0 for +8%).
 * @property verticalSpeedMps Smoothed vertical speed in meters per second.
 * @property ascentM Cumulative ascent climb in meters.
 * @property descentM Cumulative descent drop in meters.
 */
data class SmoothedAltitudeSlopePoint(
    val timestampMs: Long,
    val altitudeM: Double,
    val slopePercent: Double,
    val verticalSpeedMps: Double,
    val ascentM: Double,
    val descentM: Double
)

/**
 * Raw altitude sample point ingested by [ExtendedRtsAltitudeSlopeSmoother].
 */
data class RawAltitudeSample(
    val timestampMs: Long,
    val rawAltitudeM: Double,
    val referenceAltitudeM: Double? = null,
    val smoothedSpeedMps: Double = 0.0,
    val isStandstill: Boolean = smoothedSpeedMps < 0.3,
    val carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
    val baroResetStep: Boolean = false,
    val isPauseGap: Boolean = false,
    val pauseDisplacementMeters: Double? = null,
    val referenceIsGps: Boolean = false,
    val referenceAccuracyMeters: Double? = null,
    val referenceIsKnownLocation: Boolean = false
)

/**
 * Post-workout Extended Rauch-Tung-Striebel (ERTS/RTS) backward smoother for kinematic altitude & slope
 * (REQ-FIL-017.2, ATT-7750).
 *
 * Reuses the coupled kinematic model $dh = g \cdot ds$ from ATT-6279, driven by smoothed horizontal
 * speeds $v_{k|N}$ from [ExtendedRtsOdometrySmoother].
 */
@Suppress("TooManyFunctions", "MagicNumber")
object ExtendedRtsAltitudeSlopeSmoother {

    const val STATE_DIM = 3 // [h, g, b_baro]
    const val MAX_ACTIVE_SAMPLE_GAP_MS = 5_000L
    const val ASCENT_DESCENT_HYSTERESIS_METERS = 2.0
    const val MAX_PHYSICAL_SLOPE = 0.35 // +/-35% grade clamp (REQ-FIL-023.3, REQ-FIL-033.1)
    const val LOW_SPEED_SLOPE_THRESHOLD_MPS = 1.2 // Low-speed slope damping ceiling (REQ-FIL-033.1)
    const val WALKING_SLOPE_REG_CEILING_MPS = 2.8 // Walking-speed slope curvature regularization ceiling (REQ-FIL-048.2)
    const val WALKING_SLOPE_QG_FLOOR = 0.04 // Minimum q_g scale at low walking speeds (REQ-FIL-048.2)
    const val DEFAULT_INITIAL_SLOPE_VAR = 0.0025 // (5% grade)^2 realistic flat-start prior (REQ-FIL-033.1)
    const val MAX_SLOPE_VARIANCE = 0.015 // Prevents unbounded p11 growth over long rides (REQ-FIL-033.1)
    const val STANDSTILL_SLOPE_GRACE_SEC = 2.0
    const val STANDSTILL_SLOPE_DECAY_TAU_SEC = 2.5
    const val BRAKING_DECEL_THRESHOLD_MPS2 = 0.25 // Deceleration threshold for low-speed braking protection (REQ-FIL-040.4)
    const val BRAKING_HOLD_DURATION_SEC = 4.0
    const val BRAKING_LOW_SPEED_CEILING_MPS = 2.5
    const val BRAKING_BARO_VAR_MULTIPLIER = 8.0
    const val BRAKING_BARO_VAR_NO_REF_MULTIPLIER = 4.0
    const val SAME_LOCATION_PAUSE_ALT_VAR = 0.25 // Tight prior variance on h(0) across same-location pause
    const val MAX_STATIONARY_PAUSE_DISPLACEMENT_M = 100.0 // Max GNSS displacement for same-location pause
    const val MAX_STATIONARY_PAUSE_REF_DIFF_M = 10.0 // Max DEM elevation diff for same-location pause
    const val MAX_STATIONARY_PAUSE_GPS_REF_DIFF_M = 25.0 // Max GPS elevation diff when stationary displacement <= 100 m
    const val SAME_LOCATION_REF_LOOKAHEAD_MS = 10_000L // Symmetric 10 s boundary window for pause DEM
    const val POST_PAUSE_DRIFT_WINDOW_MS = 180_000L // 180 s = 4*tau_qBias post-pause bias-drift window
    const val POST_PAUSE_DRIFT_ACTIVATION_M = 2.0 // Min 5-sample-median bias drift span for equilibration
    const val KNOWN_LOCATION_ANCHOR_VAR_M2 = 1.0 // High-confidence Known Location anchor variance m^2 (REQ-FIL-096.1)
    const val GPS_REF_BASE_VAR_M2 = 64.0 // Baseline GPS altitude variance floor m^2 (REQ-FIL-076.1)
    const val GPS_REF_DEFAULT_ACC_M = 8.0
    const val GPS_REF_MIN_ACC_M = 5.0
    const val GPS_REF_MAX_ACC_M = 50.0
    const val GPS_VDOP_SCALE = 1.5
    const val SAME_LOCATION_PRIOR_MAX_ALT_VAR_M2 = 9.0 // Max pre-pause alt variance eligible for forward pinning
    const val PAUSE_BIAS_WEATHER_DRIFT_VAR_PER_SEC = 1e-3 // Weather pressure bias drift m^2/s (~0.3 m^2 / 5 min)
    const val PAUSE_BIAS_MIN_VAR_M2 = 1e-3
    const val PAUSE_BIAS_MAX_VAR_M2 = 100.0
    const val PAUSE_BIAS_HUBER_K = 3.0

    private const val BRAKING_ACCEL_MIN_DT_SEC = 0.1
    private const val BRAKING_ACCEL_MAX_DT_SEC = 5.0
    private const val POST_PAUSE_Q_BIAS_COEFF = 0.015
    private const val POST_PAUSE_Q_BIAS_MAX = 1.5
    private const val POST_PAUSE_Q_BIAS_TAU_SEC = 45.0
    private const val POST_PAUSE_VAR_BARO_COEFF = 0.5
    private const val POST_PAUSE_VAR_BARO_MAX_EXTRA = 3.0
    private const val POST_PAUSE_VAR_BARO_TAU_SEC = 25.0
    private const val SAME_LOCATION_ANCHOR_MAX_DIFF_M = 1.5
    private const val ANCHOR_HYSTERESIS_EPSILON_M = 1e-6

    private const val DEFAULT_QH = 0.005       // Elevation random walk m^2 / s
    private const val DEFAULT_QG = 1e-4        // Spatial slope grade curvature per meter
    private const val DEFAULT_Q_BIAS = 1e-5    // Thermal/weather drift m^2 / s
    private const val BARO_RESET_Q_BIAS_IMPULSE = 1000.0 // Process-noise impulse on sustained barometer reset step (REQ-STB-025.4)
    internal const val BARO_RESET_STEP_MIN_M = 6.0
    private const val BARO_RESET_LOOKAHEAD_SAMPLES = 4
    private const val BARO_RESET_MIN_SUSTAINED_SAMPLES = 3
    private const val DEFAULT_VAR_DEM = 4.0    // Barometer-free DEM anchor variance m^2
    private const val BARO_EQUIPPED_VAR_DEM = 16.0 // Barometer-armed DEM anchor variance m^2 (REQ-FIL-048.2)
    private const val HUBER_K = 2.5
    internal const val STANDSTILL_SPEED_THRESHOLD_MPS = 0.3

    /**
     * Smoothly damps slope process noise and innovation gain below [LOW_SPEED_SLOPE_THRESHOLD_MPS]
     * (REQ-FIL-023.3, REQ-FIL-033.1), returning `0.0` for non-finite or standstill speeds.
     */
    internal fun lowSpeedSlopeGainFactor(speedMps: Double): Double {
        if (!speedMps.isFinite() || speedMps < STANDSTILL_SPEED_THRESHOLD_MPS) return 0.0
        if (speedMps >= LOW_SPEED_SLOPE_THRESHOLD_MPS) return 1.0
        val ratio = (speedMps - STANDSTILL_SPEED_THRESHOLD_MPS) /
            (LOW_SPEED_SLOPE_THRESHOLD_MPS - STANDSTILL_SPEED_THRESHOLD_MPS)
        return ratio * ratio
    }

    /**
     * Smoothly scales spatial slope curvature process noise (`q_g`) across the walking speed regime
     * `[0.3, 2.8] m/s` (`REQ-FIL-048.2`) so short-lived walking baro/DEM fluctuations average out over
     * `~20 m` while genuine sustained hiking climbs (`12%` at `1.2 m/s`) and cycling/running speeds
     * (`>= 2.8 m/s`) remain crisp on both barometer-equipped and barometer-free phones.
     */
    internal fun walkingSpeedSlopeProcessScale(speedMps: Double): Double {
        if (!speedMps.isFinite() || speedMps < STANDSTILL_SPEED_THRESHOLD_MPS) return 0.0
        if (speedMps >= WALKING_SLOPE_REG_CEILING_MPS) return 1.0
        val ratio = (speedMps - STANDSTILL_SPEED_THRESHOLD_MPS) /
            (WALKING_SLOPE_REG_CEILING_MPS - STANDSTILL_SPEED_THRESHOLD_MPS)
        return WALKING_SLOPE_QG_FLOOR + (1.0 - WALKING_SLOPE_QG_FLOOR) * ratio * ratio
    }

    /**
     * Clamps dimensionless terrain slope grade `g = dh/ds` to physical bounds `[-MAX_PHYSICAL_SLOPE, +MAX_PHYSICAL_SLOPE]`
     * (`±35%`), sanitizing non-finite values to `0.0` (REQ-FIL-033.1).
     */
    internal fun clampPhysicalSlope(rawSlope: Double): Double {
        if (!rawSlope.isFinite()) return 0.0
        return rawSlope.coerceIn(-MAX_PHYSICAL_SLOPE, MAX_PHYSICAL_SLOPE)
    }

    internal fun referenceVarianceM2(sample: RawAltitudeSample, hasBaroData: Boolean): Double = when {
        sample.referenceIsKnownLocation -> KNOWN_LOCATION_ANCHOR_VAR_M2
        !sample.referenceIsGps -> if (hasBaroData) BARO_EQUIPPED_VAR_DEM else DEFAULT_VAR_DEM
        else -> {
            val acc = sample.referenceAccuracyMeters?.takeIf { it.isFinite() && it > 0.0 } ?: GPS_REF_DEFAULT_ACC_M
            val vSigma = GPS_VDOP_SCALE * acc.coerceIn(GPS_REF_MIN_ACC_M, GPS_REF_MAX_ACC_M)
            max(GPS_REF_BASE_VAR_M2, vSigma * vSigma)
        }
    }

    /**
     * Overflow-safe check for whether two consecutive altitude sample timestamps span a pause gap
     * (`dt > 5 s`, REQ-FIL-045.3).
     */
    internal fun isTimestampPauseGap(prevTimestampMs: Long, currTimestampMs: Long): Boolean {
        return currTimestampMs > prevTimestampMs &&
            prevTimestampMs <= Long.MAX_VALUE - MAX_ACTIVE_SAMPLE_GAP_MS &&
            currTimestampMs > prevTimestampMs + MAX_ACTIVE_SAMPLE_GAP_MS
    }

    /**
     * Executes forward-backward ERTS pass over raw altitude samples driven by smoothed speeds,
     * partitioning independent contiguous active segments across every pause boundary
     * (REQ-FIL-017.2, REQ-FIL-033.1, REQ-FIL-033.3, REQ-FIL-045.3).
     */
    fun smooth(samples: List<RawAltitudeSample>): List<SmoothedAltitudeSlopePoint> {
        val n = samples.size
        if (n == 0) return emptyList()
        val globalFallbackAlt = samples.firstNotNullOfOrNull { s ->
            s.referenceAltitudeM?.takeIf(Double::isFinite) ?: s.rawAltitudeM.takeIf(Double::isFinite)
        } ?: 0.0
        val segments = ArrayList<AltitudeSegmentResult>()
        var segStart = 0
        var prior = SegmentContinuityPrior(
            false, globalFallbackAlt, Double.POSITIVE_INFINITY, Double.NaN,
            Double.NaN, false, false, Double.NaN
        )
        var runningAscent = 0.0
        var runningDescent = 0.0
        while (segStart < n) {
            var segEnd = segStart + 1
            while (segEnd < n) {
                val curr = samples[segEnd]
                val prev = samples[segEnd - 1]
                if (curr.isPauseGap || isTimestampPauseGap(prev.timestampMs, curr.timestampMs)) break
                segEnd++
            }
            val segResult = smoothContiguousSegment(
                samples.subList(segStart, segEnd), prior, runningAscent, runningDescent
            )
            segments.add(segResult)
            prior = SegmentContinuityPrior(
                true, segResult.endAltitudeM, segResult.endAltVarM2, segResult.endBaroBiasM,
                segResult.endRefAltM, segResult.endRefIsGps, segResult.hasNonGpsAnchor, segResult.endAnchorAltM
            )
            runningAscent = segResult.endAscentM
            runningDescent = segResult.endDescentM
            segStart = segEnd
        }
        propagateBaroBiasBackwardAcrossPauses(segments)
        return ArrayList<SmoothedAltitudeSlopePoint>(n).apply { for (seg in segments) addAll(seg.points) }
    }

    private fun isSameLocationPauseSegment(
        samples: List<RawAltitudeSample>,
        hasBaroData: Boolean,
        hasReference: Boolean,
        prior: SegmentContinuityPrior
    ): Boolean = isSameLocationPauseSegmentImpl(samples, hasBaroData, hasReference, prior)

    /**
     * Non-causal trouser-pocket compression-wave variance inflation for `BIKE_FRONT_POCKET` rows
     * (`REQ-FIL-096.2`, `ATT-10751`): partitions across both barometer reset steps and urban DEM
     * cliffs (`|dRef| > 3 m && |dRef - dBaro| > 3 m && |dBaro| < |dRef|`) and requires BOTH a
     * `rawBaro - refSmooth` deviation from the `±90 s` partition median AND a same-sign genuine
     * barometer excursion relative to the timestamp-anchored `±[20, 60] s` pre/post baro chord.
     */
    internal fun computePocketWaveExtraVarM2(
        samples: List<RawAltitudeSample>,
        directResetSteps: Set<Int> = emptySet()
    ): DoubleArray = computeBaroDemAnomalyScalesImpl(samples, directResetSteps).pocketExtraVarM2

    /**
     * Non-causally estimates post-pause barometer-vs-reference bias drift span (m) strictly within
     * [POST_PAUSE_DRIFT_WINDOW_MS] (`180 s`) via 5-sample sliding median over paired `dBaro - dRef`
     * on non-GPS (DEM) reference samples (`!sample.referenceIsGps`, `REQ-FIL-093.1`), excluding
     * urban DEM cliffs (`REQ-FIL-048.2`) and isolating barometer resets (`REQ-STB-025.4`,
     * `REQ-FIL-060.2`).
     */
    internal fun computePostPauseBaroBiasDriftM(
        samples: List<RawAltitudeSample>,
        directResetSteps: Set<Int> = emptySet()
    ): Double {
        if (samples.size < POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW) return 0.0
        val segStartTsMs = samples.first().timestampMs
        val cumulativeDrift = ArrayList<Double>(samples.size)
        var lastRef = Double.NaN
        var lastBaro = Double.NaN
        var runningBiasDrift = 0.0
        var sawResetSinceLastPair = false

        var k = 0
        while (k < samples.size && !exceedsWindowMs(segStartTsMs, samples[k].timestampMs, POST_PAUSE_DRIFT_WINDOW_MS)) {
            val s = samples[k]
            if (k > 0 && (s.baroResetStep || directResetSteps.contains(k))) {
                sawResetSinceLastPair = true
                lastRef = Double.NaN
                lastBaro = Double.NaN
            }
            val ref = s.referenceAltitudeM?.takeIf { it.isFinite() && !s.referenceIsGps }
            if (ref != null && s.rawAltitudeM.isFinite()) {
                val resetOrFirst = sawResetSinceLastPair || !lastRef.isFinite() || !lastBaro.isFinite()
                if (resetOrFirst) {
                    sawResetSinceLastPair = false
                } else {
                    runningBiasDrift += pairedBiasDeltaM(ref - lastRef, s.rawAltitudeM - lastBaro)
                }
                lastRef = ref
                lastBaro = s.rawAltitudeM
                cumulativeDrift.add(runningBiasDrift)
            }
            k++
        }
        return slidingMedianSpan(cumulativeDrift)
    }

    private fun smoothContiguousSegment(
        samples: List<RawAltitudeSample>,
        prior: SegmentContinuityPrior,
        ascentOffset: Double,
        descentOffset: Double
    ): AltitudeSegmentResult {
        val fallbackInitialAlt = prior.fallbackInitialAlt
        val inheritedBaroBias = prior.inheritedBaroBias
        val n = samples.size
        if (n == 1) {
            val s0 = samples[0]
            val hasBaroSingle = s0.rawAltitudeM.isFinite()
            val hasRefSingle = s0.referenceAltitudeM?.isFinite() == true
            val alt = s0.referenceAltitudeM?.takeIf { it.isFinite() }
                ?: s0.rawAltitudeM.takeIf { it.isFinite() }?.let { raw ->
                    if (inheritedBaroBias.isFinite()) raw - inheritedBaroBias else raw
                }
                ?: fallbackInitialAlt
            val pt = SmoothedAltitudeSlopePoint(s0.timestampMs, alt, 0.0, 0.0, ascentOffset, descentOffset)
            val endRef = resolveTrailingSegmentReferenceWithSource(samples)
            val altVar = if (hasRefSingle) referenceVarianceM2(s0, hasBaroSingle) else 400.0
            val biasM = if (hasBaroSingle) s0.rawAltitudeM - alt else inheritedBaroBias
            val biasVar = if (hasBaroSingle && hasRefSingle) altVar else UNANCHORED_BIAS_VAR_M2
            val hasNonGpsSingle = hasRefSingle && !s0.referenceIsGps
            return AltitudeSegmentResult(
                points = listOf(pt), endAltitudeM = alt, startAltVarM2 = altVar,
                priorAltVarM2 = altVar, endAltVarM2 = altVar,
                startBiasM = biasM, startBiasVarM2 = biasVar, endBaroBiasM = biasM, endBiasVarM2 = biasVar,
                endRefAltM = endRef?.altitudeM ?: Double.NaN, endRefIsGps = endRef?.isGps ?: false,
                hasNonGpsAnchor = hasNonGpsSingle,
                endAnchorAltM = alt, endAscentM = ascentOffset, endDescentM = descentOffset,
                startTsMs = s0.timestampMs, endTsMs = s0.timestampMs, hasBaroData = hasBaroSingle,
                hasBaroResetStep = false, isSameLocationPause = false, postPauseEquilibrationActive = false
            )
        }

        // Determine sensor availability across samples (REQ-FIL-033.1, REQ-FIL-033.3, REQ-FIL-096.1)
        val hasBaroData = samples.any { it.rawAltitudeM.isFinite() }
        val hasNonGpsRef = samples.any { it.referenceAltitudeM?.isFinite() == true && !it.referenceIsGps }
        val hasAnyRef = samples.any { it.referenceAltitudeM?.isFinite() == true }
        val directResetSteps = if (hasBaroData) detectDirectBaroResetSteps(samples) else emptySet()
        val isSameLocationPause = isSameLocationPauseSegment(samples, hasBaroData, hasAnyRef, prior)
        val segHasNonGpsAnchor = hasNonGpsRef || (isSameLocationPause && prior.hasNonGpsAnchor)
        val suppressGpsRef = hasBaroData && segHasNonGpsAnchor
        val hasReference = samples.any { effectiveReferenceAltitude(it, suppressGpsRef) != null }
        val isAnchored = hasReference || segHasNonGpsAnchor
        val anomalyScales = if (hasBaroData && hasNonGpsRef) {
            computeBaroDemAnomalyScalesImpl(samples, directResetSteps)
        } else {
            BaroDemAnomalyScales(DoubleArray(n), DoubleArray(n) { 1.0 })
        }
        val pocketWaveExtraVar = anomalyScales.pocketExtraVarM2
        val demArtifactVarScale = anomalyScales.demVarScale
        val driftM = if (isSameLocationPause) computePostPauseBaroBiasDriftM(samples, directResetSteps) else 0.0
        val postPauseEquilibrationActive = driftM > POST_PAUSE_DRIFT_ACTIVATION_M
        val postPauseQBiasAmp = if (postPauseEquilibrationActive) {
            min(POST_PAUSE_Q_BIAS_MAX, POST_PAUSE_Q_BIAS_COEFF * driftM * driftM)
        } else 0.0
        val postPauseBaroVarExtra = if (postPauseEquilibrationActive) {
            min(POST_PAUSE_VAR_BARO_MAX_EXTRA, POST_PAUSE_VAR_BARO_COEFF * (driftM - POST_PAUSE_DRIFT_ACTIVATION_M))
        } else 0.0

        val x = DoubleArray(STATE_DIM)
        val p = Array(STATE_DIM) { DoubleArray(STATE_DIM) }
        val firstSample = samples.first()
        val hasInitialRef = effectiveReferenceAltitude(firstSample, suppressGpsRef) != null
        if (isSameLocationPause) {
            x[0] = fallbackInitialAlt
            x[1] = 0.0
            x[2] = if (firstSample.rawAltitudeM.isFinite()) firstSample.rawAltitudeM - fallbackInitialAlt
            else inheritedBaroBias.takeIf { it.isFinite() } ?: 0.0
            val carriedVar = max(MIN_SAME_LOCATION_ALT_VAR_M2, prior.prevEndAltVarM2)
            p[0][0] = if (postPauseEquilibrationActive) min(SAME_LOCATION_PAUSE_ALT_VAR, carriedVar) else carriedVar
            p[1][1] = DEFAULT_INITIAL_SLOPE_VAR
            p[2][2] = 400.0
        } else {
            if (!hasReference && hasBaroData && inheritedBaroBias.isFinite()) {
                val firstRawBaro = samples.first { it.rawAltitudeM.isFinite() }.rawAltitudeM
                x[0] = firstRawBaro - inheritedBaroBias
                x[1] = 0.0
                x[2] = inheritedBaroBias
            } else {
                val initialAlt = samples.firstNotNullOfOrNull { effectiveReferenceAltitude(it, suppressGpsRef) }
                    ?: samples.firstNotNullOfOrNull { it.rawAltitudeM.takeIf(Double::isFinite) }
                    ?: fallbackInitialAlt
                x[0] = initialAlt
                x[1] = 0.0
                // Seed initial QNH weather-pressure offset whenever the segment has a reference and tick 0 carries
                // finite baro so > 50 m ISA-to-MSL offsets never saturate Huber gating (REQ-FIL-048.2, REQ-FIL-077.2).
                val seedQnh = hasReference && firstSample.rawAltitudeM.isFinite()
                x[2] = if (seedQnh) firstSample.rawAltitudeM - initialAlt else 0.0
            }
            // Match tick-0 variance to source- and accuracy-weighted reference variance (REQ-FIL-048.2, REQ-FIL-076.1)
            p[0][0] = if (hasInitialRef) referenceVarianceM2(firstSample, hasBaroData) else 400.0
            p[1][1] = DEFAULT_INITIAL_SLOPE_VAR
            p[2][2] = if (hasReference) 400.0 else 1e-4
        }
        val priorAltVarM2 = p[0][0]

        val priors = ArrayList<DoubleArray>(n)
        val priorCovs = ArrayList<Array<DoubleArray>>(n)
        val jacobians = ArrayList<Array<DoubleArray>>(n)
        val posteriors = ArrayList<DoubleArray>(n)
        val postCovs = ArrayList<Array<DoubleArray>>(n)

        val isStandstillMask = BooleanArray(n) { k -> isSampleStandstill(samples[k]) }
        val nearStandstillTransition = computeNearStandstillTransitionMask(samples, isStandstillMask)
        val jitterTracker = AdaptiveBaroJitterTracker()

        val segStartTsMs = firstSample.timestampMs
        var lastTimeMs = segStartTsMs
        var standstillDurationSec = 0.0
        var prevSpeedMps = 0.0
        var brakingHoldSec = 0.0
        var hasSeenReference = hasInitialRef || isSameLocationPause
        var hasSeenBarometer = false
        val demCliffLatch = DemCliffLatch()

        for (k in 0 until n) {
            val sample = samples[k]
            val dtSec = if (k == 0) 1.0 else max(0.001, (sample.timestampMs - lastTimeMs) / 1000.0)
            lastTimeMs = sample.timestampMs

            val speedMps = if (sample.smoothedSpeedMps.isFinite() && sample.smoothedSpeedMps > 0.0) {
                sample.smoothedSpeedMps
            } else {
                0.0
            }
            val isStandstill = isStandstillMask[k]
            val deltaDist = if (isStandstill) 0.0 else max(0.0, speedMps * dtSec)
            val gainScale = if (isStandstill) 0.0 else lowSpeedSlopeGainFactor(speedMps)

            // Detect sustained braking deceleration without disturbing steady climbing or TST-FIL-033.1 (REQ-FIL-040.4)
            if (isStandstill) {
                brakingHoldSec = 0.0
            } else if (k > 0 &&
                dtSec in BRAKING_ACCEL_MIN_DT_SEC..BRAKING_ACCEL_MAX_DT_SEC &&
                prevSpeedMps >= STANDSTILL_SPEED_THRESHOLD_MPS
            ) {
                val accelMps2 = (speedMps - prevSpeedMps) / dtSec
                if (accelMps2 <= -BRAKING_DECEL_THRESHOLD_MPS2) {
                    brakingHoldSec = BRAKING_HOLD_DURATION_SEC
                } else if (brakingHoldSec > 0.0) {
                    brakingHoldSec = max(0.0, brakingHoldSec - dtSec)
                }
            } else if (brakingHoldSec > 0.0) {
                brakingHoldSec = max(0.0, brakingHoldSec - dtSec)
            }
            prevSpeedMps = speedMps

            val brakingGainScale = if (!isStandstill &&
                brakingHoldSec > 0.0 &&
                speedMps < BRAKING_LOW_SPEED_CEILING_MPS
            ) {
                val ratio = (speedMps / BRAKING_LOW_SPEED_CEILING_MPS).coerceIn(0.0, 1.0)
                ratio * ratio
            } else {
                1.0
            }
            val effectiveSlopeGainScale = gainScale * brakingGainScale

            // 1. Predict (exact linear transition matching saved jacobians[k])
            val elapsedSegSec = max(0.0, (sample.timestampMs - segStartTsMs) / 1000.0)
            val qBiasRate = if (postPauseEquilibrationActive) {
                DEFAULT_Q_BIAS + postPauseQBiasAmp * exp(-elapsedSegSec / POST_PAUSE_Q_BIAS_TAU_SEC)
            } else DEFAULT_Q_BIAS
            val postPauseBaroVarScale = if (postPauseEquilibrationActive) {
                1.0 + postPauseBaroVarExtra * exp(-elapsedSegSec / POST_PAUSE_VAR_BARO_TAU_SEC)
            } else 1.0
            val isBaroResetStep = k > 0 && sample.rawAltitudeM.isFinite() &&
                (sample.baroResetStep || directResetSteps.contains(k))
            var slopeTransition = 1.0
            if (k > 0) {
                if (isStandstill) {
                    // Standstill clamping (dh = 0) + contractive Ornstein-Uhlenbeck slope decay (REQ-FIL-033.1)
                    standstillDurationSec += dtSec
                    if (standstillDurationSec >= STANDSTILL_SLOPE_GRACE_SEC) {
                        slopeTransition = exp(-dtSec / STANDSTILL_SLOPE_DECAY_TAU_SEC)
                        x[1] *= slopeTransition
                        val targetSlopeVar = max(DEFAULT_INITIAL_SLOPE_VAR, p[1][1])
                        p[0][1] *= slopeTransition
                        p[1][0] = p[0][1]
                        p[1][2] *= slopeTransition
                        p[2][1] = p[1][2]
                        val alphaSq = slopeTransition * slopeTransition
                        p[1][1] = alphaSq * p[1][1] + (1.0 - alphaSq) * targetSlopeVar
                    }
                    p[2][2] += qBiasRate * dtSec
                } else {
                    standstillDurationSec = 0.0
                    x[0] += x[1] * deltaDist
                    val pocketQgScale = if (pocketWaveExtraVar[k] > 0.0) POCKET_WAVE_QG_SCALE else 1.0
                    val qgVal = DEFAULT_QG * deltaDist * effectiveSlopeGainScale *
                        walkingSpeedSlopeProcessScale(speedMps) * pocketQgScale
                    val qhVal = DEFAULT_QH * dtSec

                    val prevP11 = p[1][1]
                    val p00New = p[0][0] + 2.0 * deltaDist * p[0][1] + deltaDist * deltaDist * prevP11 + qhVal
                    val p01New = p[0][1] + deltaDist * prevP11
                    val p11New = min(MAX_SLOPE_VARIANCE, prevP11 + qgVal)
                    val p02New = p[0][2] + deltaDist * p[1][2]

                    p[0][0] = p00New
                    p[0][1] = p01New
                    p[1][0] = p01New
                    p[1][1] = p11New
                    p[0][2] = p02New
                    p[2][0] = p02New
                    p[2][2] += qBiasRate * dtSec
                }
                if (isBaroResetStep) {
                    // Sustained barometer calibration reset step: inject bias process-noise impulse
                    // before saving priorCovs[k] so forward update absorbs the jump into b_baro
                    // and backward RTS gain decouples h & slope across the reset (REQ-STB-025.4).
                    p[2][2] += BARO_RESET_Q_BIAS_IMPULSE
                }
            }

            // Save prior state & transition Jacobian
            val fMat = Array(STATE_DIM) { i ->
                DoubleArray(STATE_DIM) { j ->
                    when {
                        i == 1 && j == 1 -> slopeTransition
                        i == j -> 1.0
                        i == 0 && j == 1 && !isStandstill -> deltaDist
                        else -> 0.0
                    }
                }
            }
            priors.add(x.clone())
            priorCovs.add(Array(STATE_DIM) { i -> p[i].clone() })
            jacobians.add(fMat)

            // 2. Ingest Barometer (with carriage-mode-scaled variance, unanchored standstill protection,
            // pocket-extraction & cyclic jitter damping, and Joseph SPD covariance update; REQ-FIL-077.2)
            if (sample.rawAltitudeM.isFinite()) {
                val isInitialBaroLock = !hasSeenBarometer
                val zBaro = sample.rawAltitudeM
                val y = zBaro - (x[0] + x[2])
                val varBaro = sample.carriageMode.profile.ertsBaroVarianceM2 * postPauseBaroVarScale

                if (isStandstill) {
                    jitterTracker.reset()
                    if (hasSeenReference) {
                        hasSeenBarometer = true
                        val sBias = p[2][2] + varBaro
                        val kBias = p[2][2] / sBias
                        val yStep = if (isBaroResetStep || isInitialBaroLock) y else applyHuber(y, sBias)
                        x[2] += kBias * yStep
                        josephCovarianceUpdate3x3(
                            p = p,
                            kVec = doubleArrayOf(0.0, 0.0, kBias),
                            hVec = doubleArrayOf(0.0, 0.0, 1.0),
                            rVar = varBaro
                        )
                    }
                } else {
                    hasSeenBarometer = true
                    val brakingVarScale = when {
                        hasReference && brakingHoldSec > 0.0 -> BRAKING_BARO_VAR_MULTIPLIER
                        !hasReference && brakingHoldSec > 0.0 && speedMps < BRAKING_LOW_SPEED_CEILING_MPS ->
                            BRAKING_BARO_VAR_NO_REF_MULTIPLIER
                        else -> 1.0
                    }
                    val effectiveVarBaro = if (isInitialBaroLock) {
                        jitterTracker.reset(zBaro); varBaro * brakingVarScale
                    } else {
                        val jitterVar = if (isBaroResetStep) {
                            jitterTracker.reset(zBaro); 0.0
                        } else jitterTracker.update(zBaro, y)
                        val transScale = if (nearStandstillTransition[k]) STANDSTILL_TRANSITION_BARO_VAR_MULT else 1.0
                        varBaro * brakingVarScale * transScale + jitterVar + pocketWaveExtraVar[k]
                    }
                    val s = p[0][0] + 2.0 * p[0][2] + p[2][2] + effectiveVarBaro
                    val yH = if (isBaroResetStep || isInitialBaroLock) y else applyHuber(y, s)
                    val k0 = (p[0][0] + p[0][2]) / s
                    val k1 = if (isInitialBaroLock) 0.0 else ((p[1][0] + p[1][2]) / s) * effectiveSlopeGainScale
                    val k2 = (p[2][0] + p[2][2]) / s

                    x[0] += k0 * yH
                    x[1] = clampPhysicalSlope(x[1] + k1 * yH)
                    x[2] += k2 * yH

                    josephCovarianceUpdate3x3(
                        p = p,
                        kVec = doubleArrayOf(k0, k1, k2),
                        hVec = doubleArrayOf(1.0, 0.0, 1.0),
                        rVar = effectiveVarBaro
                    )
                }
            } else {
                jitterTracker.reset()
            }

            // 3. Ingest DEM/GPS reference anchor (decouple slope, enforce datum invariance k2 = -k0,
            // and step-gate genuine urban DEM cliffs/plateaus without vetoing flat DEM on baro spikes;
            // REQ-FIL-033.1/.3, REQ-FIL-048.2, REQ-FIL-096.2)
            val refAlt = effectiveReferenceAltitude(sample, suppressGpsRef)
            if (refAlt != null) {
                val baseVarDem = referenceVarianceM2(sample, hasBaroData)
                val stepScale = demCliffLatch.evaluateScale(
                    hasBaroData, hasSeenReference, isBaroResetStep, sample.timestampMs, refAlt, sample.rawAltitudeM
                )
                val varRef = baseVarDem * max(demArtifactVarScale[k], stepScale)

                val yRef = refAlt - x[0]
                val sRef = p[0][0] + varRef
                // On the very first delayed reference lock (Baro-before-Ref), absorb arbitrary QNH offset
                // without Huber truncation so > 50 m ISA-to-MSL offsets never leave a multi-second ramp (REQ-FIL-048.2).
                val yRefH = if (!hasSeenReference) yRef else applyHuber(yRef, sRef)
                hasSeenReference = true

                val k0 = p[0][0] / sRef
                val k1 = if (hasBaroData || isStandstill) 0.0 else (p[1][0] / sRef) * gainScale
                val k2 = if (hasBaroData) -k0 else p[2][0] / sRef

                x[0] += k0 * yRefH
                x[1] = clampPhysicalSlope(x[1] + k1 * yRefH)
                x[2] += k2 * yRefH

                josephCovarianceUpdate3x3(
                    p = p,
                    kVec = doubleArrayOf(k0, k1, k2),
                    hVec = doubleArrayOf(1.0, 0.0, 0.0),
                    rVar = varRef
                )
            }

            symmetrize3x3(p)
            posteriors.add(x.clone())
            postCovs.add(Array(STATE_DIM) { i -> p[i].clone() })
        }

        // Backward RTS Smoothing pass
        val smoothedStates = Array(n) { DoubleArray(STATE_DIM) }
        val smoothedCovs = Array(n) { Array(STATE_DIM) { DoubleArray(STATE_DIM) } }

        val lastIdx = n - 1
        for (i in 0 until STATE_DIM) {
            smoothedStates[lastIdx][i] = posteriors[lastIdx][i]
            for (j in 0 until STATE_DIM) {
                smoothedCovs[lastIdx][i][j] = postCovs[lastIdx][i][j]
            }
        }
        smoothedStates[lastIdx][1] = clampPhysicalSlope(smoothedStates[lastIdx][1])

        for (k in n - 2 downTo 0) {
            val pCurrPost = postCovs[k]
            val fNext = jacobians[k + 1]
            val pNextPrior = priorCovs[k + 1]

            val invPNextPrior = invert3x3(pNextPrior)
            val fNextT = transpose3x3(fNext)
            val pFt = matMul3x3(pCurrPost, fNextT)
            val ck = matMul3x3(pFt, invPNextPrior)

            val deltaX = DoubleArray(STATE_DIM) { i ->
                smoothedStates[k + 1][i] - priors[k + 1][i]
            }

            val cDeltaX = matVecMul3x3(ck, deltaX)
            for (i in 0 until STATE_DIM) {
                smoothedStates[k][i] = posteriors[k][i] + cDeltaX[i]
            }
            smoothedStates[k][1] = clampPhysicalSlope(smoothedStates[k][1])

            val deltaCov = matSub3x3(smoothedCovs[k + 1], pNextPrior)
            val cDeltaCov = matMul3x3(ck, deltaCov)
            val ckTransposed = transpose3x3(ck)
            val cDeltaCovCt = matMul3x3(cDeltaCov, ckTransposed)

            for (i in 0 until STATE_DIM) {
                for (j in 0 until STATE_DIM) {
                    smoothedCovs[k][i][j] = pCurrPost[i][j] + cDeltaCovCt[i][j]
                }
            }
            symmetrize3x3(smoothedCovs[k])
        }

        // Output points and compute metrics
        val result = ArrayList<SmoothedAltitudeSlopePoint>(n)
        var cumulativeAscent = ascentOffset
        var cumulativeDescent = descentOffset
        var previousAlt = Double.NaN
        var anchorAlt = Double.NaN

        for (k in 0 until n) {
            val state = smoothedStates[k]
            val alt = state[0]
            val grade = clampPhysicalSlope(state[1])
            val sample = samples[k]
            val speedMps = if (sample.smoothedSpeedMps.isFinite() && sample.smoothedSpeedMps > 0.0) {
                sample.smoothedSpeedMps
            } else {
                0.0
            }
            val isStandstill = sample.isStandstill ||
                speedMps < STANDSTILL_SPEED_THRESHOLD_MPS ||
                (sample.carriageMode == PhoneCarriageMode.STATIONARY && speedMps < 0.35)

            val slopePct = if (isStandstill) 0.0 else grade * 100.0

            val vertSpeedMps = if (k == 0 || isStandstill) {
                0.0
            } else {
                val dt = (sample.timestampMs - samples[k - 1].timestampMs) / 1000.0
                if (dt > 0.0) {
                    val rawVz = (alt - previousAlt) / dt
                    max(-3.0, min(3.0, rawVz))
                } else {
                    0.0
                }
            }

            if (k == 0) {
                val carryOk = isSameLocationPause && !isStandstill && prior.prevEndAnchorAltM.isFinite()
                anchorAlt = if (carryOk && abs(alt - fallbackInitialAlt) <= SAME_LOCATION_ANCHOR_MAX_DIFF_M) {
                    val maxOffset = ASCENT_DESCENT_HYSTERESIS_METERS - ANCHOR_HYSTERESIS_EPSILON_M
                    prior.prevEndAnchorAltM.coerceIn(alt - maxOffset, alt + maxOffset)
                } else alt
            } else if (isStandstill || anchorAlt.isNaN()) {
                anchorAlt = alt
            } else {
                val deltaFromAnchor = alt - anchorAlt
                if (deltaFromAnchor >= ASCENT_DESCENT_HYSTERESIS_METERS) {
                    cumulativeAscent += deltaFromAnchor
                    anchorAlt = alt
                } else if (deltaFromAnchor <= -ASCENT_DESCENT_HYSTERESIS_METERS) {
                    cumulativeDescent += -deltaFromAnchor
                    anchorAlt = alt
                }
            }
            previousAlt = alt

            result.add(
                SmoothedAltitudeSlopePoint(
                    timestampMs = sample.timestampMs,
                    altitudeM = alt,
                    slopePercent = slopePct,
                    verticalSpeedMps = vertSpeedMps,
                    ascentM = cumulativeAscent,
                    descentM = cumulativeDescent
                )
            )
        }

        val endAlt = result.last().altitudeM.takeIf { it.isFinite() } ?: fallbackInitialAlt
        val startBias = if (hasBaroData && smoothedStates.first()[2].isFinite()) {
            smoothedStates.first()[2]
        } else inheritedBaroBias
        val endBias = if (hasBaroData && smoothedStates.last()[2].isFinite()) {
            smoothedStates.last()[2]
        } else inheritedBaroBias
        // Use max(P_h, P_b) so standstill hVec=[0,0,1] P_b collapse never hides high datum variance P_h (REQ-FIL-076.1)
        val startBiasVar = if (hasBaroData && isAnchored) {
            max(smoothedCovs.first()[0][0], smoothedCovs.first()[2][2])
        } else UNANCHORED_BIAS_VAR_M2
        val endBiasVar = if (hasBaroData && isAnchored) {
            max(smoothedCovs.last()[0][0], smoothedCovs.last()[2][2])
        } else UNANCHORED_BIAS_VAR_M2
        val startAltVar = if (isAnchored) smoothedCovs.first()[0][0] else 400.0
        val endAltVar = if (isAnchored) smoothedCovs.last()[0][0] else 400.0
        val hasResetStep = directResetSteps.isNotEmpty() || samples.any { it.baroResetStep }
        val endRef = resolveTrailingSegmentReferenceWithSource(samples)
        return AltitudeSegmentResult(
            points = result, endAltitudeM = endAlt, startAltVarM2 = startAltVar,
            priorAltVarM2 = priorAltVarM2, endAltVarM2 = endAltVar,
            startBiasM = startBias, startBiasVarM2 = startBiasVar, endBaroBiasM = endBias, endBiasVarM2 = endBiasVar,
            endRefAltM = endRef?.altitudeM ?: Double.NaN, endRefIsGps = endRef?.isGps ?: false,
            hasNonGpsAnchor = segHasNonGpsAnchor,
            endAnchorAltM = anchorAlt.takeIf { it.isFinite() } ?: endAlt,
            endAscentM = cumulativeAscent, endDescentM = cumulativeDescent,
            startTsMs = samples.first().timestampMs, endTsMs = samples.last().timestampMs,
            hasBaroData = hasBaroData, hasBaroResetStep = hasResetStep,
            isSameLocationPause = isSameLocationPause, postPauseEquilibrationActive = postPauseEquilibrationActive
        )
    }

    /**
     * Detects sustained barometric reset/calibration step discontinuities directly on un-slewed
     * [RawAltitudeSample.rawAltitudeM] series (e.g. crash recovery barometer offset jump) while
     * ignoring transient `<= 2` sample pocket spikes (`REQ-TRK-057.1`) and genuine climbs
     * (`REQ-FIL-033.2`, `REQ-STB-025.4`).
     */
    internal fun detectDirectBaroResetSteps(samples: List<RawAltitudeSample>): Set<Int> {
        val validIndices = samples.indices.filter { samples[it].rawAltitudeM.isFinite() }
        if (validIndices.size < BARO_RESET_MIN_SUSTAINED_SAMPLES + 1) return emptySet()

        val steps = mutableSetOf<Int>()
        for (pos in 1 until validIndices.size) {
            val prevIdx = validIndices[pos - 1]
            val currIdx = validIndices[pos]
            val dtSec = max(1.0, (samples[currIdx].timestampMs - samples[prevIdx].timestampMs) / 1000.0)
            val vPrev = samples[prevIdx].smoothedSpeedMps.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val vCurr = samples[currIdx].smoothedSpeedMps.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val refSpeed = max(max(vPrev, vCurr), 2.0)
            val thresholdM = max(BARO_RESET_STEP_MIN_M, MAX_PHYSICAL_SLOPE * refSpeed * min(dtSec, 15.0) + 3.0)

            val jump = samples[currIdx].rawAltitudeM - samples[prevIdx].rawAltitudeM
            if (abs(jump) < thresholdM) continue

            val preStart = max(0, pos - 5)
            val preVals = (preStart until pos).map { samples[validIndices[it]].rawAltitudeM }.sorted()
            val preMedian = (preVals[(preVals.size - 1) / 2] + preVals[preVals.size / 2]) / 2.0
            val preStableCount = preVals.count { abs(it - preMedian) <= 0.5 * thresholdM }
            if (preStableCount < min(3, preVals.size) || abs(samples[prevIdx].rawAltitudeM - preMedian) > 0.5 * thresholdM) {
                continue
            }

            val postEnd = min(validIndices.size, pos + BARO_RESET_LOOKAHEAD_SAMPLES)
            if (postEnd - pos < BARO_RESET_MIN_SUSTAINED_SAMPLES) continue
            val postVals = (pos until postEnd).map { samples[validIndices[it]].rawAltitudeM }
            val sortedPost = postVals.sorted()
            val postMedian = (sortedPost[(sortedPost.size - 1) / 2] + sortedPost[sortedPost.size / 2]) / 2.0
            val stepOffset = postMedian - preMedian

            val sustainedCount = postVals.count { v ->
                (v - preMedian) * stepOffset > 0.0 && abs(v - preMedian) >= 0.5 * abs(stepOffset)
            }
            if (abs(stepOffset) >= thresholdM && stepOffset * jump > 0.0 && sustainedCount >= BARO_RESET_MIN_SUSTAINED_SAMPLES) {
                steps.add(currIdx)
            }
        }
        return steps
    }

    private fun applyHuber(y: Double, s: Double): Double {
        val std = sqrt(max(1e-9, s))
        val normRes = abs(y) / std
        return if (normRes <= HUBER_K) {
            y
        } else {
            val sign = if (y >= 0.0) 1.0 else -1.0
            sign * HUBER_K * std
        }
    }

    /**
     * Exact symmetric positive-definite 3x3 Joseph-form covariance update
     * $P^+ = (I - K H) P^- (I - K H)^T + K R K^T$, safe for damped or zeroed suboptimal gains
     * (REQ-FIL-033.1, REQ-FIL-033.3).
     */
    internal fun josephCovarianceUpdate3x3(
        p: Array<DoubleArray>,
        kVec: DoubleArray,
        hVec: DoubleArray,
        rVar: Double
    ) {
        val a = Array(STATE_DIM) { i ->
            DoubleArray(STATE_DIM) { j ->
                (if (i == j) 1.0 else 0.0) - kVec[i] * hVec[j]
            }
        }
        val ap = matMul3x3(a, p)
        val aT = transpose3x3(a)
        val apAt = matMul3x3(ap, aT)
        for (i in 0 until STATE_DIM) {
            for (j in 0 until STATE_DIM) {
                p[i][j] = apAt[i][j] + rVar * kVec[i] * kVec[j]
            }
        }
        p[0][0] = max(1e-6, p[0][0])
        p[1][1] = max(1e-8, p[1][1])
        p[2][2] = max(1e-6, p[2][2])
        symmetrize3x3(p)
    }

    /**
     * Exact analytical 3x3 matrix inversion via cofactor formula.
     */
    fun invert3x3(m: Array<DoubleArray>): Array<DoubleArray> {
        val a00 = m[0][0]
        val a01 = m[0][1]
        val a02 = m[0][2]
        val a10 = m[1][0]
        val a11 = m[1][1]
        val a12 = m[1][2]
        val a20 = m[2][0]
        val a21 = m[2][1]
        val a22 = m[2][2]

        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20

        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-12) {
            // Tikhonov diagonal regularization for near-singular matrices
            return invert3x3(Array(3) { i ->
                DoubleArray(3) { j -> if (i == j) m[i][j] + 1e-6 else m[i][j] }
            })
        }

        val invDet = 1.0 / det
        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)

        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10

        return arrayOf(
            doubleArrayOf(c00 * invDet, c10 * invDet, c20 * invDet),
            doubleArrayOf(c01 * invDet, c11 * invDet, c21 * invDet),
            doubleArrayOf(c02 * invDet, c12 * invDet, c22 * invDet)
        )
    }

    fun matMul3x3(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(3) { DoubleArray(3) }
        for (i in 0 until 3) {
            for (k in 0 until 3) {
                val aik = a[i][k]
                if (abs(aik) > 1e-15) {
                    for (j in 0 until 3) {
                        res[i][j] += aik * b[k][j]
                    }
                }
            }
        }
        return res
    }

    fun matVecMul3x3(a: Array<DoubleArray>, v: DoubleArray): DoubleArray {
        val res = DoubleArray(3)
        for (i in 0 until 3) {
            res[i] = a[i][0] * v[0] + a[i][1] * v[1] + a[i][2] * v[2]
        }
        return res
    }

    fun matSub3x3(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(3) { DoubleArray(3) }
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                res[i][j] = a[i][j] - b[i][j]
            }
        }
        return res
    }

    fun transpose3x3(a: Array<DoubleArray>): Array<DoubleArray> {
        val res = Array(3) { DoubleArray(3) }
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                res[i][j] = a[j][i]
            }
        }
        return res
    }

    fun symmetrize3x3(a: Array<DoubleArray>) {
        for (i in 0 until 3) {
            for (j in i + 1 until 3) {
                val avg = 0.5 * (a[i][j] + a[j][i])
                a[i][j] = avg
                a[j][i] = avg
            }
        }
    }
}

private const val UNANCHORED_BIAS_VAR_M2 = 1e4
private const val POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW = 5
private const val DEM_STEP_GATE_THRESHOLD_M = 3.0
private const val MS_PER_SECOND = 1000.0
private const val BIAS_EPSILON = 1e-9
private const val MIN_BIAS_VAR_FLOOR_M2 = 1e-6
private const val SAME_LOCATION_DATUM_SHIFT_EPSILON_M = 1e-6
private const val MIN_SAME_LOCATION_ALT_VAR_M2 = 1e-4

private data class BoundaryReference(val altitudeM: Double, val isGps: Boolean)

private data class AltitudeSegmentResult(
    val points: List<SmoothedAltitudeSlopePoint>,
    val endAltitudeM: Double,
    val startAltVarM2: Double,
    val priorAltVarM2: Double,
    val endAltVarM2: Double,
    val startBiasM: Double, val startBiasVarM2: Double,
    val endBaroBiasM: Double, val endBiasVarM2: Double,
    val endRefAltM: Double, val endRefIsGps: Boolean,
    val hasNonGpsAnchor: Boolean, val endAnchorAltM: Double,
    val endAscentM: Double, val endDescentM: Double,
    val startTsMs: Long, val endTsMs: Long,
    val hasBaroData: Boolean, val hasBaroResetStep: Boolean,
    val isSameLocationPause: Boolean, val postPauseEquilibrationActive: Boolean
)

private data class SegmentContinuityPrior(
    val hasPriorSegment: Boolean,
    val fallbackInitialAlt: Double,
    val prevEndAltVarM2: Double,
    val inheritedBaroBias: Double,
    val prevEndRefAltM: Double,
    val prevEndRefIsGps: Boolean,
    val hasNonGpsAnchor: Boolean,
    val prevEndAnchorAltM: Double
)

private fun isBackwardBiasCouplingEligible(curr: AltitudeSegmentResult, next: AltitudeSegmentResult): Boolean {
    val flagsOk = curr.hasBaroData && next.hasBaroData &&
        !curr.hasBaroResetStep && !next.isSameLocationPause && !next.postPauseEquilibrationActive
    val varsOk = curr.endBaroBiasM.isFinite() && next.startBiasM.isFinite() &&
        curr.endBiasVarM2.isFinite() && next.startBiasVarM2.isFinite() &&
        next.startBiasVarM2 < UNANCHORED_BIAS_VAR_M2
    return flagsOk && varsOk
}

private fun applyBackwardBiasStep(curr: AltitudeSegmentResult, next: AltitudeSegmentResult): AltitudeSegmentResult {
    val dtPauseSec = if (next.startTsMs > curr.endTsMs) (next.startTsMs - curr.endTsMs) / MS_PER_SECOND else 0.0
    val qPause = (dtPauseSec * ExtendedRtsAltitudeSlopeSmoother.PAUSE_BIAS_WEATHER_DRIFT_VAR_PER_SEC).coerceIn(
        ExtendedRtsAltitudeSlopeSmoother.PAUSE_BIAS_MIN_VAR_M2,
        ExtendedRtsAltitudeSlopeSmoother.PAUSE_BIAS_MAX_VAR_M2
    )
    val yBias = next.startBiasM - curr.endBaroBiasM
    val sBase = curr.endBiasVarM2 + qPause + next.startBiasVarM2
    var updated = curr
    if (sBase.isFinite() && sBase >= BIAS_EPSILON) {
        val mahal = abs(yBias) / sqrt(sBase)
        val huberK = ExtendedRtsAltitudeSlopeSmoother.PAUSE_BIAS_HUBER_K
        val qEff = if (mahal > huberK) {
            val scale = mahal / huberK
            qPause + sBase * (scale * scale - 1.0)
        } else qPause
        val kBias = (curr.endBiasVarM2 / (curr.endBiasVarM2 + qEff + next.startBiasVarM2)).coerceIn(0.0, 1.0)
        val deltaBias = kBias * yBias
        if (deltaBias.isFinite()) {
            val shifted = if (abs(deltaBias) > BIAS_EPSILON) {
                curr.points.map { it.copy(altitudeM = it.altitudeM - deltaBias) }
            } else curr.points
            val newStartBias = if (curr.startBiasM.isFinite()) curr.startBiasM + deltaBias else curr.startBiasM
            val newStartVar = if (curr.startBiasVarM2.isFinite()) {
                max(MIN_BIAS_VAR_FLOOR_M2, (1.0 - kBias) * curr.startBiasVarM2)
            } else curr.startBiasVarM2
            val newEndVar = max(MIN_BIAS_VAR_FLOOR_M2, (1.0 - kBias) * curr.endBiasVarM2)
            updated = curr.copy(
                points = shifted, endAltitudeM = curr.endAltitudeM - deltaBias,
                startBiasM = newStartBias, startBiasVarM2 = newStartVar,
                endBaroBiasM = curr.endBaroBiasM + deltaBias, endBiasVarM2 = newEndVar
            )
        }
    }
    return updated
}

private fun isSameLocationDatumCouplingEligible(curr: AltitudeSegmentResult, next: AltitudeSegmentResult): Boolean {
    val flagsOk = next.isSameLocationPause && !next.postPauseEquilibrationActive &&
        curr.hasBaroData && next.hasBaroData && !next.hasBaroResetStep
    val varsOk = curr.endAltVarM2.isFinite() && next.priorAltVarM2.isFinite() &&
        next.priorAltVarM2 > MIN_BIAS_VAR_FLOOR_M2 && next.points.isNotEmpty()
    return flagsOk && varsOk
}

private fun applySameLocationDatumRtsStep(
    curr: AltitudeSegmentResult,
    next: AltitudeSegmentResult
): AltitudeSegmentResult {
    val deltaH = next.points.first().altitudeM - curr.endAltitudeM
    val gain = (curr.endAltVarM2 / next.priorAltVarM2).coerceIn(0.0, 1.0)
    val shift = gain * deltaH
    var updated = curr
    if (deltaH.isFinite() && shift.isFinite()) {
        val shifted = if (abs(shift) > SAME_LOCATION_DATUM_SHIFT_EPSILON_M) {
            curr.points.map { it.copy(altitudeM = it.altitudeM + shift) }
        } else curr.points
        val newStartBias = if (curr.startBiasM.isFinite()) curr.startBiasM - shift else curr.startBiasM
        val newEndBias = if (curr.endBaroBiasM.isFinite()) curr.endBaroBiasM - shift else curr.endBaroBiasM
        val varDelta = if (next.startAltVarM2.isFinite()) {
            gain * gain * (next.startAltVarM2 - next.priorAltVarM2)
        } else 0.0
        val newEndAltVar = max(MIN_SAME_LOCATION_ALT_VAR_M2, curr.endAltVarM2 + varDelta)
        val newStartAltVar = if (curr.startAltVarM2.isFinite()) {
            max(MIN_SAME_LOCATION_ALT_VAR_M2, curr.startAltVarM2 + varDelta)
        } else curr.startAltVarM2
        updated = curr.copy(
            points = shifted, endAltitudeM = curr.endAltitudeM + shift,
            startAltVarM2 = newStartAltVar, endAltVarM2 = newEndAltVar,
            startBiasM = newStartBias, endBaroBiasM = newEndBias
        )
    }
    return updated
}

/**
 * Propagates converged barometric bias backward across pause gaps via Huber-gated scalar RTS (`REQ-FIL-076.1`)
 * and propagates same-location pause elevation datum updates bidirectionally across non-equilibrating
 * same-location segments (`REQ-FIL-093.1`), translating uncertain pre-pause segments rigidly onto the
 * converged datum while preserving slope, `verticalSpeedMps`, ascent/descent, weather shifts
 * (`TST-FIL-045.3`), and DEM pause equilibration (`REQ-FIL-060`).
 */
private fun propagateBaroBiasBackwardAcrossPauses(segments: MutableList<AltitudeSegmentResult>) {
    for (m in segments.size - 2 downTo 0) {
        val curr = segments[m]
        val next = segments[m + 1]
        if (isBackwardBiasCouplingEligible(curr, next)) {
            segments[m] = applyBackwardBiasStep(curr, next)
        } else if (isSameLocationDatumCouplingEligible(curr, next)) {
            segments[m] = applySameLocationDatumRtsStep(curr, next)
        }
    }
}

private fun exceedsWindowMs(earlierTsMs: Long, laterTsMs: Long, windowMs: Long): Boolean =
    laterTsMs > earlierTsMs && earlierTsMs <= Long.MAX_VALUE - windowMs && laterTsMs > earlierTsMs + windowMs

private fun effectiveReferenceAltitude(sample: RawAltitudeSample, suppressGpsRef: Boolean): Double? =
    sample.referenceAltitudeM?.takeIf { it.isFinite() && (!suppressGpsRef || !sample.referenceIsGps) }

private const val DEM_CLIFF_HOLD_MS = 60_000L

private class DemCliffLatch {
    private var lastRef = Double.NaN; private var lastBaro = Double.NaN
    private var active = false; private var startTsMs = 0L
    private var baseRef = Double.NaN; private var baseBaro = Double.NaN

    private fun evalActive(tsMs: Long, refAlt: Double, rawBaro: Double): Double {
        val expired = exceedsWindowMs(startTsMs, tsMs, DEM_CLIFF_HOLD_MS)
        val disc = abs((refAlt - baseRef) - (rawBaro - baseBaro))
        if (expired || disc <= DEM_STEP_GATE_THRESHOLD_M) { active = false; return 1.0 }
        return 1.0 + disc * disc
    }

    private fun tryTrigger(tsMs: Long, refAlt: Double, rawBaro: Double): Double {
        val valid = lastRef.isFinite() && lastBaro.isFinite()
        val dRef = if (valid) refAlt - lastRef else 0.0
        val dBaro = if (valid) rawBaro - lastBaro else 0.0
        return if (valid && isDemCliffTransition(dRef, dBaro)) {
            val disc = abs(dRef - dBaro)
            active = true; startTsMs = tsMs; baseRef = lastRef; baseBaro = lastBaro
            1.0 + disc * disc
        } else 1.0
    }

    fun evaluateScale(
        hasBaro: Boolean, hasSeenRef: Boolean, isReset: Boolean, tsMs: Long, refAlt: Double, rawBaro: Double
    ): Double {
        val baroReady = hasBaro && !isReset && rawBaro.isFinite()
        if (!baroReady) active = false
        val scale = if (!baroReady || !hasSeenRef) 1.0
        else if (active) evalActive(tsMs, refAlt, rawBaro)
        else tryTrigger(tsMs, refAlt, rawBaro)
        if (!active) { lastRef = refAlt; lastBaro = if (rawBaro.isFinite()) rawBaro else Double.NaN }
        return scale
    }
}

private fun isPauseBoundaryRefAligned(
    initialRef: BoundaryReference, prior: SegmentContinuityPrior, dispKnownWithinMax: Boolean
): Boolean {
    val allowGpsTol = dispKnownWithinMax && (initialRef.isGps || prior.prevEndRefIsGps)
    val maxDiff = if (allowGpsTol) ExtendedRtsAltitudeSlopeSmoother.MAX_STATIONARY_PAUSE_GPS_REF_DIFF_M
    else ExtendedRtsAltitudeSlopeSmoother.MAX_STATIONARY_PAUSE_REF_DIFF_M
    val prevOk = !prior.prevEndRefAltM.isFinite() || abs(initialRef.altitudeM - prior.prevEndRefAltM) <= maxDiff
    return abs(initialRef.altitudeM - prior.fallbackInitialAlt) <= maxDiff && prevOk
}

private fun isSameLocationPauseSegmentImpl(
    samples: List<RawAltitudeSample>, hasBaroData: Boolean, hasReference: Boolean, prior: SegmentContinuityPrior
): Boolean {
    val priorReady = prior.hasPriorSegment && hasBaroData && hasReference &&
        prior.fallbackInitialAlt.isFinite() && prior.prevEndAltVarM2.isFinite() &&
        prior.prevEndAltVarM2 <= ExtendedRtsAltitudeSlopeSmoother.SAME_LOCATION_PRIOR_MAX_ALT_VAR_M2
    if (!priorReady) return false
    val pauseDispM = samples.first().pauseDisplacementMeters?.takeIf { it.isFinite() && it >= 0.0 }
    val maxDisp = ExtendedRtsAltitudeSlopeSmoother.MAX_STATIONARY_PAUSE_DISPLACEMENT_M
    val dispOk = pauseDispM == null || pauseDispM <= maxDisp
    val dispKnownWithinMax = pauseDispM != null && pauseDispM <= maxDisp
    val initialRef = resolveInitialSegmentReferenceWithSource(samples)
    val refOk = if (initialRef != null) isPauseBoundaryRefAligned(initialRef, prior, dispKnownWithinMax)
    else dispKnownWithinMax
    return dispOk && refOk
}

private fun resolveBoundaryReferenceWithSource(samples: List<RawAltitudeSample>, fromEnd: Boolean): BoundaryReference? {
    val ordered = if (fromEnd) samples.asReversed() else samples
    val anchorTs = ordered.firstOrNull()?.timestampMs ?: return null
    val win = ExtendedRtsAltitudeSlopeSmoother.SAME_LOCATION_REF_LOOKAHEAD_MS
    var nonGps: BoundaryReference? = null
    var gpsFallback: BoundaryReference? = null
    for (s in ordered) {
        if (!isWithinWindowMs(s.timestampMs, anchorTs, win)) break
        val ref = s.referenceAltitudeM?.takeIf(Double::isFinite)
        if (ref != null && !s.referenceIsGps && nonGps == null) nonGps = BoundaryReference(ref, false)
        else if (ref != null && gpsFallback == null) gpsFallback = BoundaryReference(ref, true)
    }
    return nonGps ?: gpsFallback
}

private fun resolveInitialSegmentReferenceWithSource(samples: List<RawAltitudeSample>): BoundaryReference? =
    resolveBoundaryReferenceWithSource(samples, fromEnd = false)

private fun resolveTrailingSegmentReferenceWithSource(samples: List<RawAltitudeSample>): BoundaryReference? =
    resolveBoundaryReferenceWithSource(samples, fromEnd = true)

private const val POCKET_WAVE_WINDOW_MS = 90_000L
private const val POCKET_WAVE_LOCAL_DEM_WINDOW_MS = 15_000L
private const val POCKET_WAVE_BARO_INNER_MS = 20_000L
private const val POCKET_WAVE_BARO_OUTER_MS = 60_000L
private const val POCKET_WAVE_DEM_SMOOTH_MAX_M = 3.0
private const val POCKET_WAVE_MIN_BASELINE_SAMPLES = 5
private const val POCKET_WAVE_THRESHOLD_M = 1.5
private const val POCKET_WAVE_VAR_SCALE = 25.0
private const val MAX_POCKET_WAVE_VAR_M2 = 400.0
private const val POCKET_WAVE_QG_SCALE = 0.15
private const val DEM_ARTIFACT_BARO_RATIO_MAX = 0.25

private class BaroDemAnomalyScales(val pocketExtraVarM2: DoubleArray, val demVarScale: DoubleArray)

@Suppress("MagicNumber")
private fun medianOfDoubleList(vals: List<Double>): Double {
    val s = vals.sorted(); val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else 0.5 * (s[m - 1] + s[m])
}

@Suppress("MagicNumber")
private fun medianOfLongList(vals: List<Long>): Long {
    val s = vals.sorted(); val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else s[m - 1] + (s[m] - s[m - 1]) / 2L
}

private fun isWithinWindowMs(t1: Long, t2: Long, windowMs: Long): Boolean =
    if (t2 >= t1) !exceedsWindowMs(t1, t2, windowMs) else !exceedsWindowMs(t2, t1, windowMs)

private fun isDemCliffTransition(dRef: Double, dBaro: Double): Boolean =
    abs(dRef) > DEM_STEP_GATE_THRESHOLD_M &&
        abs(dRef - dBaro) > DEM_STEP_GATE_THRESHOLD_M && abs(dBaro) < abs(dRef)

private fun partitionByResetsAndDemCliffs(samples: List<RawAltitudeSample>, directResetSteps: Set<Int>): IntArray {
    val parts = IntArray(samples.size)
    var partId = 0; var lastRef = Double.NaN; var lastBaro = Double.NaN
    for (k in samples.indices) {
        val s = samples[k]
        val isReset = k > 0 && (s.baroResetStep || directResetSteps.contains(k))
        val ref = s.referenceAltitudeM?.takeIf { it.isFinite() && !s.referenceIsGps }
        val isCliff = !isReset && ref != null && s.rawAltitudeM.isFinite() &&
            lastRef.isFinite() && lastBaro.isFinite() &&
            isDemCliffTransition(ref - lastRef, s.rawAltitudeM - lastBaro)
        if (isReset || isCliff) { partId++; lastRef = Double.NaN; lastBaro = Double.NaN }
        parts[k] = partId
        if (ref != null && s.rawAltitudeM.isFinite()) { lastRef = ref; lastBaro = s.rawAltitudeM }
    }
    return parts
}

private fun findSmoothDemNeighbor(
    samples: List<RawAltitudeSample>, parts: IntArray, smooth: DoubleArray, idx: Int, step: Int
): Int {
    val pId = parts[idx]; val tsI = samples[idx].timestampMs; var j = idx + step
    while (j in samples.indices && parts[j] == pId &&
        isWithinWindowMs(samples[j].timestampMs, tsI, POCKET_WAVE_LOCAL_DEM_WINDOW_MS)
    ) {
        if (smooth[j].isFinite()) return j
        j += step
    }
    return -1
}

private fun collectLocalDemNeighbors(
    samples: List<RawAltitudeSample>, parts: IntArray, rawDem: DoubleArray, idx: Int, out: MutableList<Double>
) {
    out.clear(); val pId = parts[idx]; val tsI = samples[idx].timestampMs; var j = idx
    val win = POCKET_WAVE_LOCAL_DEM_WINDOW_MS
    while (j >= 0 && parts[j] == pId && isWithinWindowMs(samples[j].timestampMs, tsI, win)) {
        if (rawDem[j].isFinite()) out.add(rawDem[j])
        j--
    }
    j = idx + 1
    while (j < samples.size && parts[j] == pId &&
        isWithinWindowMs(tsI, samples[j].timestampMs, POCKET_WAVE_LOCAL_DEM_WINDOW_MS)
    ) {
        if (rawDem[j].isFinite()) out.add(rawDem[j])
        j++
    }
}

private fun interpolatePocketDemGaps(samples: List<RawAltitudeSample>, parts: IntArray, smooth: DoubleArray) {
    for (i in samples.indices) {
        if (!smooth[i].isFinite() && samples[i].carriageMode == PhoneCarriageMode.BIKE_FRONT_POCKET) {
            val prev = findSmoothDemNeighbor(samples, parts, smooth, i, -1)
            val next = findSmoothDemNeighbor(samples, parts, smooth, i, 1)
            if (prev >= 0 && next >= 0 && samples[next].timestampMs > samples[prev].timestampMs) {
                val alpha = (samples[i].timestampMs - samples[prev].timestampMs).toDouble() /
                    (samples[next].timestampMs - samples[prev].timestampMs).toDouble()
                smooth[i] = smooth[prev] + alpha * (smooth[next] - smooth[prev])
            }
        }
    }
}

private fun buildSmoothDemRefs(samples: List<RawAltitudeSample>, parts: IntArray): DoubleArray {
    val n = samples.size
    val rawDem = DoubleArray(n) { i ->
        samples[i].referenceAltitudeM?.takeIf { it.isFinite() && !samples[i].referenceIsGps } ?: Double.NaN
    }
    val smooth = DoubleArray(n) { Double.NaN }; val nbrs = ArrayList<Double>()
    for (i in 0 until n) if (rawDem[i].isFinite()) {
        collectLocalDemNeighbors(samples, parts, rawDem, i, nbrs)
        if (nbrs.size >= 2 && abs(rawDem[i] - medianOfDoubleList(nbrs)) <= POCKET_WAVE_DEM_SMOOTH_MAX_M) {
            smooth[i] = rawDem[i]
        }
    }
    interpolatePocketDemGaps(samples, parts, smooth)
    return smooth
}

private fun collectBaroBand(
    samples: List<RawAltitudeSample>, parts: IntArray, idx: Int, step: Int,
    valsOut: MutableList<Double>, tsOut: MutableList<Long>
) {
    val pId = parts[idx]; val tsK = samples[idx].timestampMs; var j = idx + step
    while (j in samples.indices && parts[j] == pId) {
        val tJ = samples[j].timestampMs
        val earlier = if (step < 0) tJ else tsK; val later = if (step < 0) tsK else tJ
        if (exceedsWindowMs(earlier, later, POCKET_WAVE_BARO_OUTER_MS)) break
        val inBand = later >= earlier && exceedsWindowMs(earlier, later, POCKET_WAVE_BARO_INNER_MS - 1L)
        if (inBand && samples[j].rawAltitudeM.isFinite()) { valsOut.add(samples[j].rawAltitudeM); tsOut.add(tJ) }
        j += step
    }
}

@Suppress("MagicNumber")
private fun computeBaroChordAnchor(samples: List<RawAltitudeSample>, parts: IntArray, idx: Int): Double {
    val preVals = ArrayList<Double>(); val preTs = ArrayList<Long>()
    val postVals = ArrayList<Double>(); val postTs = ArrayList<Long>()
    collectBaroBand(samples, parts, idx, -1, preVals, preTs)
    collectBaroBand(samples, parts, idx, 1, postVals, postTs)
    return when {
        preVals.isNotEmpty() && postVals.isNotEmpty() -> {
            val preMed = medianOfDoubleList(preVals); val postMed = medianOfDoubleList(postVals)
            val tPre = medianOfLongList(preTs); val tPost = medianOfLongList(postTs)
            if (tPost > tPre) {
                val alpha = (samples[idx].timestampMs - tPre).toDouble() / (tPost - tPre).toDouble()
                preMed + alpha * (postMed - preMed)
            } else 0.5 * (preMed + postMed)
        }
        preVals.isNotEmpty() -> medianOfDoubleList(preVals)
        postVals.isNotEmpty() -> medianOfDoubleList(postVals)
        else -> Double.NaN
    }
}

private fun collectPartitionWindowDiffs(
    samples: List<RawAltitudeSample>, parts: IntArray, diffs: DoubleArray, k: Int, winVals: MutableList<Double>
) {
    val pId = parts[k]; val tsK = samples[k].timestampMs; winVals.clear(); var j = k
    while (j >= 0 && parts[j] == pId && !exceedsWindowMs(samples[j].timestampMs, tsK, POCKET_WAVE_WINDOW_MS)) {
        if (diffs[j].isFinite()) winVals.add(diffs[j])
        j--
    }
    j = k + 1
    val win = POCKET_WAVE_WINDOW_MS
    while (j < samples.size && parts[j] == pId && !exceedsWindowMs(tsK, samples[j].timestampMs, win)) {
        if (diffs[j].isFinite()) winVals.add(diffs[j])
        j++
    }
}

private fun applyBaroDemAnomaly(
    diffAnom: Double, baroDelta: Double, k: Int, pocketOut: DoubleArray, demScaleOut: DoubleArray
) {
    val absDiff = abs(diffAnom); val absBaro = abs(baroDelta)
    val pocketAnomM = if (diffAnom * baroDelta > 0.0) min(absDiff, absBaro) else 0.0
    if (pocketAnomM > POCKET_WAVE_THRESHOLD_M) {
        val excess = pocketAnomM - POCKET_WAVE_THRESHOLD_M
        pocketOut[k] = min(MAX_POCKET_WAVE_VAR_M2, POCKET_WAVE_VAR_SCALE * excess * excess)
    } else if (absDiff > DEM_STEP_GATE_THRESHOLD_M && absBaro <= absDiff * DEM_ARTIFACT_BARO_RATIO_MAX) {
        val excess = absDiff - DEM_STEP_GATE_THRESHOLD_M
        demScaleOut[k] = 1.0 + excess * excess
    }
}

private fun evalBaroDemAnomalyAt(
    samples: List<RawAltitudeSample>, parts: IntArray, diffs: DoubleArray, k: Int,
    winVals: MutableList<Double>, pocketOut: DoubleArray, demScaleOut: DoubleArray
) {
    collectPartitionWindowDiffs(samples, parts, diffs, k, winVals)
    if (winVals.size < POCKET_WAVE_MIN_BASELINE_SAMPLES) return
    val diffAnom = diffs[k] - medianOfDoubleList(winVals)
    val baroChord = if (abs(diffAnom) > POCKET_WAVE_THRESHOLD_M) computeBaroChordAnchor(samples, parts, k)
    else Double.NaN
    if (baroChord.isFinite()) {
        applyBaroDemAnomaly(diffAnom, samples[k].rawAltitudeM - baroChord, k, pocketOut, demScaleOut)
    }
}

private fun computeBaroDemAnomalyScalesImpl(
    samples: List<RawAltitudeSample>, directResetSteps: Set<Int>
): BaroDemAnomalyScales {
    val n = samples.size; val extra = DoubleArray(n); val demScale = DoubleArray(n) { 1.0 }
    val hasPocket = samples.any { it.carriageMode == PhoneCarriageMode.BIKE_FRONT_POCKET }
    if (n < POCKET_WAVE_MIN_BASELINE_SAMPLES || !hasPocket) return BaroDemAnomalyScales(extra, demScale)
    val parts = partitionByResetsAndDemCliffs(samples, directResetSteps)
    val smoothDem = buildSmoothDemRefs(samples, parts)
    val diffs = DoubleArray(n) { i ->
        val raw = samples[i].rawAltitudeM
        if (raw.isFinite() && smoothDem[i].isFinite()) raw - smoothDem[i] else Double.NaN
    }
    val winVals = ArrayList<Double>()
    for (k in 0 until n) if (samples[k].carriageMode == PhoneCarriageMode.BIKE_FRONT_POCKET && diffs[k].isFinite()) {
        evalBaroDemAnomalyAt(samples, parts, diffs, k, winVals, extra, demScale)
    }
    return BaroDemAnomalyScales(extra, demScale)
}

private fun pairedBiasDeltaM(dRef: Double, dBaro: Double): Double {
    val isDemCliff = abs(dRef) > DEM_STEP_GATE_THRESHOLD_M &&
        abs(dRef - dBaro) > DEM_STEP_GATE_THRESHOLD_M && abs(dBaro) < abs(dRef)
    return if (isDemCliff) 0.0 else dBaro - dRef
}

private fun slidingMedianSpan(values: List<Double>): Double {
    if (values.size < POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW) return 0.0
    var minMedian = Double.POSITIVE_INFINITY
    var maxMedian = Double.NEGATIVE_INFINITY
    val win = DoubleArray(POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW)
    for (i in 0..(values.size - POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW)) {
        for (j in win.indices) win[j] = values[i + j]
        win.sort()
        val median = win[POST_PAUSE_BIAS_DRIFT_MEDIAN_WINDOW / 2]
        minMedian = min(minMedian, median)
        maxMedian = max(maxMedian, median)
    }
    return max(0.0, maxMedian - minMedian)
}

private const val STANDSTILL_TRANSITION_GUARD_MS = 10_000L
private const val STANDSTILL_TRANSITION_BARO_VAR_MULT = 12.0
private const val MAX_ADAPTIVE_VAR_BARO = 25.0
private const val JITTER_D2_THRESHOLD_M = 0.20
private const val JITTER_RESIDUAL_NOISE_FLOOR_M = 0.15
private const val JITTER_ATTACK_ALPHA = 0.35
private const val JITTER_DECAY_ALPHA = 0.10

@Suppress("MagicNumber")
private class AdaptiveBaroJitterTracker {
    private var lastAlt = Double.NaN; private var lastDelta = 0.0
    private var hasDelta = false; private var lastRes = Double.NaN; private var varM2 = 0.0
    fun reset(baroAltM: Double = Double.NaN) {
        lastAlt = baroAltM; lastDelta = 0.0; hasDelta = false; lastRes = Double.NaN; varM2 = 0.0
    }
    fun update(baroAltM: Double, residual: Double): Double {
        if (!lastAlt.isFinite()) { lastAlt = baroAltM; lastRes = residual; return varM2 }
        val dz = baroAltM - lastAlt
        if (hasDelta) updateVariance(dz, residual)
        lastDelta = dz; hasDelta = true; lastAlt = baroAltM; lastRes = residual
        return varM2
    }
    private fun updateVariance(dz: Double, residual: Double) {
        val d2 = dz - lastDelta
        val stepRev = dz * lastDelta < 0.0 && abs(d2) > JITTER_D2_THRESHOLD_M
        val resRev = lastRes.isFinite() && residual * lastRes < 0.0 &&
            abs(residual - lastRes) > JITTER_RESIDUAL_NOISE_FLOOR_M && abs(d2) > JITTER_D2_THRESHOLD_M
        if (stepRev || resRev) {
            val amp = max(abs(d2) * 0.5, abs(residual))
            val target = min(MAX_ADAPTIVE_VAR_BARO, max(8.0, 20.0 * amp * amp))
            varM2 += JITTER_ATTACK_ALPHA * (target - varM2)
        } else {
            val decayed = varM2 * (1.0 - JITTER_DECAY_ALPHA)
            varM2 = if (decayed < 1e-4) 0.0 else decayed
        }
    }
}

@Suppress("MagicNumber")
private fun isSampleStandstill(sample: RawAltitudeSample): Boolean {
    val v = sample.smoothedSpeedMps.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    return sample.isStandstill || v < ExtendedRtsAltitudeSlopeSmoother.STANDSTILL_SPEED_THRESHOLD_MPS ||
        (sample.carriageMode == PhoneCarriageMode.STATIONARY && v < 0.35)
}

private fun computeNearStandstillTransitionMask(
    samples: List<RawAltitudeSample>,
    isStandstillMask: BooleanArray
): BooleanArray {
    val n = samples.size; val mask = BooleanArray(n)
    var hasLast = false; var lastTs = 0L; var hasNext = false; var nextTs = 0L
    for (k in 0 until n) {
        val ts = samples[k].timestampMs
        if (isStandstillMask[k]) { hasLast = true; lastTs = ts } else if (
            hasLast && ts >= lastTs && !exceedsWindowMs(lastTs, ts, STANDSTILL_TRANSITION_GUARD_MS)
        ) mask[k] = true
    }
    for (k in n - 1 downTo 0) {
        val ts = samples[k].timestampMs
        if (isStandstillMask[k]) { hasNext = true; nextTs = ts } else if (
            hasNext && nextTs >= ts && !exceedsWindowMs(ts, nextTs, STANDSTILL_TRANSITION_GUARD_MS)
        ) mask[k] = true
    }
    return mask
}
