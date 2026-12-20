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

import com.atrainingtracker.trainingtracker.routes.GeoUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-JVM post-workout wheel circumference estimator (`REQ-SEN-049.1`, `TST-SEN-049.1`, `ATT-10762`).
 *
 * Derives 3D arc length strictly from a GNSS-only in-memory [ExtendedRtsOdometrySmoother] pass
 * paired with cumulative wheel distance (`DISTANCE_m (<devName>)`), anchoring and closing contiguous
 * valid segments on fresh `dw > 0` ticks so internal BLE stalls/bursts cancel identically. Uses
 * MAD/IQR-scaled squared-Huber IRLS, Student-t 95% CI, and chronological stationarity gating.
 * Zero `android.*` dependencies.
 */
object PostWorkoutWheelCircumferenceEstimator {
    const val MIN_VALID_CIRCUMFERENCE_METERS = 0.5
    const val MAX_VALID_CIRCUMFERENCE_METERS = 4.0
    const val MIN_SPEED_MPS = 3.0
    const val MAX_PLAUSIBLE_SPEED_MPS = 45.0
    const val MAX_GNSS_ACCURACY_METERS = 15.0
    const val ACCURACY_WEIGHT_FLOOR_METERS = 3.0
    const val MAX_COURSE_RATE_DEG_PER_SEC = 12.0
    const val MIN_BLOCK_STRAIGHTNESS = 0.985
    const val MAX_SAMPLE_DT_SEC = 5.0
    const val MAX_PLAUSIBLE_WHEEL_STEP_METERS = 100.0
    const val MAX_STALL_TICKS = 6
    const val MIN_SEGMENT_DISTANCE_METERS = 60.0
    const val TARGET_BLOCK_DISTANCE_METERS = 250.0
    const val MIN_BLOCKS_FOR_HISTORY = 3
    const val MIN_QUALIFIED_DISTANCE_FOR_HISTORY_METERS = 600.0
    const val MAX_WEIGHTED_SCATTER_RATIO = 0.025
    const val MAX_REL_HALF_WIDTH_FOR_HISTORY = 0.015
    const val MAX_OLS_TREND_DRIFT_FOR_HISTORY = 0.010
    const val MAX_HALF_SPLIT_DRIFT_FOR_HISTORY = 0.0085
    const val MIN_BLOCKS_FOR_BASELINE = 4
    const val MIN_QUALIFIED_DISTANCE_FOR_BASELINE_METERS = 1_000.0
    const val MAX_REL_HALF_WIDTH_FOR_BASELINE = 0.006
    const val MAX_OLS_TREND_DRIFT_FOR_BASELINE = 0.005
    const val MAX_HALF_SPLIT_DRIFT_FOR_BASELINE = 0.004

    private const val HUBER_MAD_TO_SIGMA = 1.4826; private const val HUBER_SIGMA_FLOOR_RATIO = 0.003
    private const val HUBER_K_SIGMA = 2.0; private const val MEDIAN_HALF_SCALE = 0.5
    private const val MS_PER_SECOND = 1_000.0; private const val HALF_CIRCLE_DEG = 180.0
    private const val FULL_CIRCLE_DEG = 360.0; private const val HALF_CIRCLE_OFFSET_DEG = 540.0
    private const val MAX_STEP_ALT_SLOPE_RATIO = 0.5; private const val MAX_STEP_ALT_MARGIN_M = 5.0
    private const val INITIAL_BLOCK_SAMPLES = 48
    private const val WEIGHT_EPSILON = 1e-12; private const val Z_975 = 1.959963984540054
    private const val CF_DENOM_1 = 4.0; private const val CF_DENOM_2 = 96.0
    private const val CF_COEFF_5 = 5.0; private const val CF_COEFF_3 = 16.0; private const val CF_COEFF_1 = 3.0

    private val STUDENT_T_95_TWO_SIDED = doubleArrayOf(
        0.0, 12.706205, 4.302653, 3.182446, 2.776445, 2.570582, 2.446912, 2.364624, 2.306004,
        2.262157, 2.228139, 2.200985, 2.178813, 2.160369, 2.144787, 2.131450, 2.119905,
        2.109816, 2.100922, 2.093024, 2.085963, 2.079614, 2.073873, 2.068658, 2.063899,
        2.059539, 2.055529, 2.051831, 2.048407, 2.045230, 2.042272, 2.039513
    )

    /** Synchronized post-workout sample aligned with GNSS-only ERTS odometry. */
    data class Sample(
        val timestampMs: Long, val smoothedLat: Double, val smoothedLon: Double,
        val smoothedAltitudeM: Double?, val smoothedBearingDeg: Double, val rawAccuracyM: Double?,
        val hasValidRawGnssFix: Boolean, val isPauseBoundary: Boolean, val cumulativeWheelDistanceM: Double?
    )

    /** Qualified anchored segment block emitted in chronological order. */
    data class CalibrationBlock(
        val circumferenceMeters: Double, val distanceMeters: Double, val meanAccuracyMeters: Double, val weight: Double
    )

    /** Immutable calibration outcome and diagnostic metrics. */
    data class CalibrationResult(
        val circumferenceMeters: Double?, val isConverged: Boolean, val isBaselineEligible: Boolean,
        val blockCount: Int, val effectiveBlockCount: Double, val totalQualifiedDistanceMeters: Double,
        val weightedRelativeScatter: Double, val relativeHalfWidth: Double, val olsTrendDriftRatio: Double,
        val halfSplitDriftRatio: Double, val rejectionReason: String?
    )

    private class SegmentAccumulator(private val nominalCalibrationMeters: Double) {
        val blocks = mutableListOf<CalibrationBlock>()
        private val freshRevs = ArrayList<Double>(INITIAL_BLOCK_SAMPLES)
        private val freshDists = ArrayList<Double>(INITIAL_BLOCK_SAMPLES)
        var anchorWheelDist: Double? = null
        var anchorLat = Double.NaN; var anchorLon = Double.NaN
        var lastFreshLat = Double.NaN; var lastFreshLon = Double.NaN
        var lastFreshWheelDist = 0.0; var lastFreshDist3d = 0.0; var lastFreshAccDist = 0.0
        var accDist3d = 0.0; var accAccDist = 0.0; var stallTicks = 0

        fun startAt(wheelDist: Double, lat: Double, lon: Double) {
            anchorWheelDist = wheelDist; anchorLat = lat; anchorLon = lon
            lastFreshWheelDist = wheelDist; lastFreshLat = lat; lastFreshLon = lon
            lastFreshDist3d = 0.0; lastFreshAccDist = 0.0
            accDist3d = 0.0; accAccDist = 0.0; stallTicks = 0
            freshRevs.clear(); freshDists.clear()
            freshRevs.add(0.0); freshDists.add(0.0)
        }

        fun flushAndClear() {
            val anchor = anchorWheelDist
            if (anchor != null && lastFreshDist3d >= MIN_SEGMENT_DISTANCE_METERS) {
                val chord = GeoUtils.haversineDistanceMeters(anchorLat, anchorLon, lastFreshLat, lastFreshLon)
                if (chord.isFinite() && chord / lastFreshDist3d >= MIN_BLOCK_STRAIGHTNESS) {
                    emitBlock(lastFreshDist3d, lastFreshWheelDist - anchor, lastFreshAccDist)
                }
            }
            anchorWheelDist = null; lastFreshWheelDist = 0.0; lastFreshDist3d = 0.0
            lastFreshAccDist = 0.0; accDist3d = 0.0; accAccDist = 0.0; stallTicks = 0
            freshRevs.clear(); freshDists.clear()
        }

        fun ingestValidStep(ds3d: Double, dw: Double, wheelDist: Double, rawAcc: Double, lat: Double, lon: Double) {
            val anchor = anchorWheelDist
            if (anchor == null) {
                if (dw > 0.0) startAt(wheelDist, lat, lon)
                return
            }
            accDist3d += ds3d; accAccDist += ds3d * rawAcc
            if (dw == 0.0) {
                if (++stallTicks > MAX_STALL_TICKS) flushAndClear()
            } else {
                stallTicks = 0; lastFreshWheelDist = wheelDist; lastFreshLat = lat; lastFreshLon = lon
                lastFreshDist3d = accDist3d; lastFreshAccDist = accAccDist
                freshRevs.add((wheelDist - anchor) / nominalCalibrationMeters)
                freshDists.add(accDist3d)
                if (accDist3d >= TARGET_BLOCK_DISTANCE_METERS) {
                    flushAndClear(); startAt(wheelDist, lat, lon)
                }
            }
        }

        private fun emitBlock(dist3d: Double, deltaWheelDist: Double, accDistSum: Double) {
            if (deltaWheelDist <= 0.0 || !dist3d.isFinite() || !deltaWheelDist.isFinite()) return
            val revs = deltaWheelDist / nominalCalibrationMeters; if (revs <= 0.0) return
            val circ = computeEivFreeSlope(freshRevs, freshDists) ?: (dist3d / revs)
            if (circ.isFinite() && circ in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS) {
                val meanAcc = max(ACCURACY_WEIGHT_FLOOR_METERS, accDistSum / dist3d)
                val w = dist3d / (meanAcc * meanAcc)
                if (w.isFinite() && w > 0.0) blocks.add(CalibrationBlock(circ, dist3d, meanAcc, w))
            }
        }
    }

    /** Estimates wheel circumference (m) from GNSS-only ERTS odometry & wheel distance (`REQ-SEN-049.1`). */
    @Suppress("ReturnCount")
    fun estimate(samples: List<Sample>, nominalCalibrationMeters: Double): CalibrationResult {
        val validCal = nominalCalibrationMeters.isFinite() &&
            nominalCalibrationMeters in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS
        if (!validCal) return rejectedResult(reason = "invalid_nominal_calibration")
        if (samples.size < 2) return rejectedResult(reason = "insufficient_samples")
        val blocks = extractQualifiedBlocks(samples, nominalCalibrationMeters)
        val totalDist = blocks.sumOf { it.distanceMeters }
        if (blocks.size < MIN_BLOCKS_FOR_HISTORY) {
            return rejectedResult(blockCount = blocks.size, qualifiedDist = totalDist, reason = "insufficient_blocks")
        }
        if (totalDist < MIN_QUALIFIED_DISTANCE_FOR_HISTORY_METERS) {
            return rejectedResult(blockCount = blocks.size, qualifiedDist = totalDist, reason = "insufficient_distance")
        }
        return aggregateBlocks(blocks, totalDist)
    }

    private fun extractQualifiedBlocks(
        samples: List<Sample>,
        nominalCalibrationMeters: Double
    ): List<CalibrationBlock> {
        val acc = SegmentAccumulator(nominalCalibrationMeters)
        var prev: Sample? = null
        for (sample in samples) {
            if (sample.isPauseBoundary) { acc.flushAndClear(); prev = null }
            val wheelDist = sample.cumulativeWheelDistanceM?.takeIf { it.isFinite() && it >= 0.0 }
            val validPose = GeoUtils.isValidGpsCoordinate(sample.smoothedLat, sample.smoothedLon) &&
                sample.smoothedBearingDeg.isFinite()
            if (wheelDist == null || !validPose) { acc.flushAndClear(); prev = null; continue }
            val prevSample = prev
            if (prevSample != null) processSampleStep(acc, prevSample, sample, wheelDist)
            prev = sample
        }
        acc.flushAndClear()
        return acc.blocks
    }

    private fun processSampleStep(acc: SegmentAccumulator, prevSample: Sample, sample: Sample, wheelDist: Double) {
        val prevWheel = prevSample.cumulativeWheelDistanceM ?: return
        val dtSec = (sample.timestampMs - prevSample.timestampMs) / MS_PER_SECOND
        val dw = wheelDist - prevWheel
        val timingOk = dtSec > 0.0 && dtSec <= MAX_SAMPLE_DT_SEC && dw in 0.0..MAX_PLAUSIBLE_WHEEL_STEP_METERS
        if (!timingOk) { acc.flushAndClear(); return }
        val ds3d = computeStepDistance3d(prevSample, sample)
        val speedMps = ds3d / dtSec
        val bearingDelta = abs(wrapBearingDeltaDeg(prevSample.smoothedBearingDeg, sample.smoothedBearingDeg))
        val motionOk = speedMps in MIN_SPEED_MPS..MAX_PLAUSIBLE_SPEED_MPS &&
            bearingDelta / dtSec <= MAX_COURSE_RATE_DEG_PER_SEC
        val rawAcc = validRawAccuracyOrNull(sample)
        if (motionOk && rawAcc != null) {
            acc.ingestValidStep(ds3d, dw, wheelDist, rawAcc, sample.smoothedLat, sample.smoothedLon)
        } else acc.flushAndClear()
    }

    private fun validRawAccuracyOrNull(sample: Sample): Double? = sample.rawAccuracyM?.takeIf {
        sample.hasValidRawGnssFix && it.isFinite() && it in 0.0..MAX_GNSS_ACCURACY_METERS
    }

    private data class AggregateMetrics(
        val blockCount: Int, val nEff: Double, val totalDist: Double, val mean: Double,
        val scatter: Double, val relHalfWidth: Double, val olsDrift: Double, val halfDrift: Double
    )

    @Suppress("ReturnCount")
    private fun aggregateBlocks(blocks: List<CalibrationBlock>, totalDist: Double): CalibrationResult {
        val n = blocks.size
        val effWeights = computeHuberEffectiveWeights(blocks)
        var sumW = 0.0; var sumW2 = 0.0; var sumWC = 0.0
        for (i in 0 until n) {
            val w = effWeights[i]; sumW += w; sumW2 += w * w; sumWC += w * blocks[i].circumferenceMeters
        }
        val denom = if (sumW > WEIGHT_EPSILON) sumW - (sumW2 / sumW) else 0.0
        if (sumW <= WEIGHT_EPSILON || denom <= WEIGHT_EPSILON) {
            return rejectedResult(blockCount = n, qualifiedDist = totalDist, reason = "degenerate_weights")
        }
        val mean = sumWC / sumW
        if (!mean.isFinite() || mean !in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS) {
            return rejectedResult(blockCount = n, qualifiedDist = totalDist, reason = "out_of_range_circumference")
        }
        var weightedSumSq = 0.0
        for (i in 0 until n) {
            val diff = blocks[i].circumferenceMeters - mean; weightedSumSq += effWeights[i] * diff * diff
        }
        val nEff = (sumW * sumW) / sumW2
        val sampleVar = max(0.0, weightedSumSq / denom)
        val scatter = sqrt(sampleVar) / mean
        val seMean = sqrt(sampleVar * (sumW2 / (sumW * sumW)))
        val relHalfWidth = (studentTCrit95(max(1, (nEff - 1.0).roundToInt())) * seMean) / mean
        val (olsDrift, halfDrift) = computeChronologicalDrifts(blocks, effWeights, sumW, mean)
        return buildConvergenceResult(
            AggregateMetrics(n, nEff, totalDist, mean, scatter, relHalfWidth, olsDrift, halfDrift)
        )
    }

    private fun buildConvergenceResult(m: AggregateMetrics): CalibrationResult {
        val rejection = when {
            m.scatter > MAX_WEIGHTED_SCATTER_RATIO -> "high_scatter"
            !m.relHalfWidth.isFinite() || m.relHalfWidth > MAX_REL_HALF_WIDTH_FOR_HISTORY -> "wide_ci"
            m.olsDrift > MAX_OLS_TREND_DRIFT_FOR_HISTORY || m.halfDrift > MAX_HALF_SPLIT_DRIFT_FOR_HISTORY ->
                "non_stationary_drift"
            else -> null
        }
        val converged = rejection == null
        val baselineEligible = converged && isBaselineEligible(m)
        return CalibrationResult(
            if (converged) m.mean else null, converged, baselineEligible, m.blockCount, m.nEff,
            m.totalDist, m.scatter, m.relHalfWidth, m.olsDrift, m.halfDrift, rejection
        )
    }

    private fun isBaselineEligible(m: AggregateMetrics): Boolean {
        val volOk = m.blockCount >= MIN_BLOCKS_FOR_BASELINE && m.totalDist >= MIN_QUALIFIED_DISTANCE_FOR_BASELINE_METERS
        val statOk = m.olsDrift <= MAX_OLS_TREND_DRIFT_FOR_BASELINE && m.halfDrift <= MAX_HALF_SPLIT_DRIFT_FOR_BASELINE
        return volOk && m.relHalfWidth <= MAX_REL_HALF_WIDTH_FOR_BASELINE && statOk
    }

    private fun computeHuberEffectiveWeights(blocks: List<CalibrationBlock>): DoubleArray {
        val n = blocks.size; val weights = DoubleArray(n) { blocks[it].weight }
        val sorted = DoubleArray(n) { blocks[it].circumferenceMeters }.apply { sort() }
        val median = computeSortedMedian(sorted)
        val absDevs = DoubleArray(n) { abs(blocks[it].circumferenceMeters - median) }.apply { sort() }
        val k = HUBER_K_SIGMA * max(HUBER_MAD_TO_SIGMA * computeSortedMedian(absDevs), HUBER_SIGMA_FLOOR_RATIO * median)
        for (i in 0 until n) {
            val r = abs(blocks[i].circumferenceMeters - median)
            if (r > k) { val ratio = k / r; weights[i] *= ratio * ratio }
        }
        return weights
    }

    private fun computeChronologicalDrifts(
        blocks: List<CalibrationBlock>,
        weights: DoubleArray,
        sumW: Double,
        mean: Double
    ): Pair<Double, Double> {
        val n = blocks.size; val half = n / 2
        var sumWk = 0.0; var sumW1 = 0.0; var sumWC1 = 0.0; var sumW2 = 0.0; var sumWC2 = 0.0
        for (k in 0 until n) {
            val w = weights[k]; val c = blocks[k].circumferenceMeters
            sumWk += w * k
            if (k < half) { sumW1 += w; sumWC1 += w * c } else { sumW2 += w; sumWC2 += w * c }
        }
        val kBar = sumWk / sumW
        var cov = 0.0; var varK = 0.0
        for (k in 0 until n) {
            val dk = k - kBar; val w = weights[k]
            cov += w * dk * (blocks[k].circumferenceMeters - mean); varK += w * dk * dk
        }
        val olsDrift = if (varK > WEIGHT_EPSILON) abs((cov / varK) * (n - 1)) / mean else 0.0
        val halfDrift = if (sumW1 > WEIGHT_EPSILON && sumW2 > WEIGHT_EPSILON) {
            abs((sumWC2 / sumW2) - (sumWC1 / sumW1)) / mean
        } else 0.0
        return olsDrift to halfDrift
    }

    /** Regresses noisy BLE revolutions on smooth ERTS distance (`Var(d) / Cov(d, r)`) to avoid EIV bias. */
    private fun computeEivFreeSlope(revs: List<Double>, dists: List<Double>): Double? {
        val n = revs.size; if (n < 2 || n != dists.size) return null
        var sr = 0.0; var sd = 0.0; for (i in 0 until n) { sr += revs[i]; sd += dists[i] }
        val mr = sr / n; val md = sd / n; var cov = 0.0; var vd = 0.0
        for (i in 0 until n) { val dd = dists[i] - md; cov += dd * (revs[i] - mr); vd += dd * dd }
        return if (cov > WEIGHT_EPSILON && vd > WEIGHT_EPSILON) vd / cov else null
    }

    private fun computeStepDistance3d(prev: Sample, curr: Sample): Double {
        val ds2d = GeoUtils.haversineDistanceMeters(
            prev.smoothedLat, prev.smoothedLon, curr.smoothedLat, curr.smoothedLon
        )
        val altPrev = prev.smoothedAltitudeM; val altCurr = curr.smoothedAltitudeM
        val dh = if (altPrev != null && altCurr != null) abs(altCurr - altPrev) else Double.NaN
        return if (dh.isFinite() && dh <= ds2d * MAX_STEP_ALT_SLOPE_RATIO + MAX_STEP_ALT_MARGIN_M) {
            sqrt(ds2d * ds2d + dh * dh)
        } else ds2d
    }

    private fun wrapBearingDeltaDeg(prevDeg: Double, currDeg: Double): Double =
        ((currDeg - prevDeg) % FULL_CIRCLE_DEG + HALF_CIRCLE_OFFSET_DEG) % FULL_CIRCLE_DEG - HALF_CIRCLE_DEG

    private fun computeSortedMedian(sorted: DoubleArray): Double =
        if (sorted.size % 2 == 1) sorted[sorted.size / 2]
        else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) * MEDIAN_HALF_SCALE

    private fun studentTCrit95(df: Int): Double {
        if (df in 1 until STUDENT_T_95_TWO_SIDED.size) return STUDENT_T_95_TWO_SIDED[df]
        val d = df.toDouble(); val z2 = Z_975 * Z_975; val z3 = z2 * Z_975; val z5 = z3 * z2
        return Z_975 + (z3 + Z_975) / (CF_DENOM_1 * d) +
            (CF_COEFF_5 * z5 + CF_COEFF_3 * z3 + CF_COEFF_1 * Z_975) / (CF_DENOM_2 * d * d)
    }

    private fun rejectedResult(blockCount: Int = 0, qualifiedDist: Double = 0.0, reason: String) = CalibrationResult(
        null, false, false, blockCount, 0.0, qualifiedDist, Double.NaN, Double.NaN, Double.NaN, Double.NaN, reason
    )
}
