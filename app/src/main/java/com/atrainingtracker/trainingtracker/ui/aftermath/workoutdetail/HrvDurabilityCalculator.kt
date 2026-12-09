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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import com.atrainingtracker.trainingtracker.ui.map.PathPoint

/**
 * Status of autonomic durability evaluation (REQ-PER-038.3).
 */
enum class HrvDurabilityStatus {
    VALID,
    INSUFFICIENT_DURATION,
    INSUFFICIENT_MATCHED_DATA,
    NO_HRV_DATA
}

/**
 * Active workout duration regime used for autonomic durability evaluation (REQ-PER-038.1, ATT-10309).
 */
enum class HrvDurabilityRegime {
    NONE,
    MEDIUM_ENDURANCE,
    LONG_ENDURANCE
}

/**
 * Decoupling severity classification based on autonomic DFA alpha 1 decline (REQ-PER-038.3, ATT-10309).
 */
enum class HrvDurabilityDriftClass {
    STABLE,
    MODERATE_DRIFT,
    HIGH_DRIFT
}

/**
 * 15-minute slice of normalized DFA alpha 1 trajectory (REQ-PER-038.4).
 */
data class HrvDurabilitySlice(
    val sliceIndex: Int,
    val startMinute: Int,
    val endMinute: Int,
    val meanNormalizedAlpha1: Double?,
    val sampleCount: Int
)

/**
 * Result of post-workout autonomic durability and drift modeling (REQ-PER-038).
 */
data class HrvDurabilityResult(
    val status: HrvDurabilityStatus,
    val freshBaselineMean: Double?,
    val lateMean: Double?,
    val durabilityDriftPct: Double?,
    val referenceIntensity: Double?,
    val isPowerBased: Boolean,
    val freshMatchedSeconds: Long,
    val lateMatchedSeconds: Long,
    val slices: List<HrvDurabilitySlice>,
    val regime: HrvDurabilityRegime = HrvDurabilityRegime.NONE,
    val freshWindowStartMin: Int? = null,
    val freshWindowEndMin: Int? = null,
    val lateWindowStartMin: Int? = null,
    val lateWindowEndMin: Int? = null
)

/**
 * Models DFA a1 autonomic durability and drift across sustained endurance workouts (REQ-PER-038,
 * ATT-4970, ATT-10309).
 *
 * Supports two physiological duration regimes:
 * - **Long Endurance (`>= 70 min` / `>= 4,200 s`)**: Fresh baseline `15–45 min` (`900..2,700 s`)
 *   vs. late segment `> 60 min` (`> 3,600 s`), requiring `>= 10 min` (`600 s`) matched samples.
 * - **Medium Endurance (`40–70 min` / `2,400..4,199 s`)**: Excludes initial `10 min` warmup and
 *   compares fresh `10–25 min` (`600..1,500 s`) vs. non-overlapping final `15 min`
 *   `(workoutDurationSec - 900, workoutDurationSec]`, requiring `>= 5 min` (`300 s`) matched samples.
 */
object HrvDurabilityCalculator {

    // Long Endurance Regime (>= 70 min / >= 4,200 s) — preserved unchanged
    const val LONG_REGIME_MIN_DURATION_SEC = 4200L // 70 min
    const val FRESH_WINDOW_START_SEC = 900L // 15 min
    const val FRESH_WINDOW_END_SEC = 2700L // 45 min
    const val LATE_WINDOW_START_SEC = 3600L // 60 min
    const val MIN_MATCHED_DURATION_SEC = 600L // 10 min

    // Medium Endurance Regime (40–70 min / 2,400..4,199 s)
    const val MEDIUM_REGIME_MIN_DURATION_SEC = 2400L // 40 min
    const val MEDIUM_FRESH_WINDOW_START_SEC = 600L // 10 min
    const val MEDIUM_FRESH_WINDOW_END_SEC = 1500L // 25 min
    const val MEDIUM_LATE_WINDOW_DURATION_SEC = 900L // final 15 min
    const val MEDIUM_MIN_MATCHED_DURATION_SEC = 300L // 5 min

    // Shared artifact, iso-intensity, slice, and decoupling classification thresholds
    const val MAX_ARTIFACT_RATE = 5.0 // 5.0%
    const val ISO_INTENSITY_TOLERANCE = 0.10 // +/- 10%
    const val SLICE_DURATION_SEC = 900L // 15 min
    const val MODERATE_DRIFT_THRESHOLD_PCT = 10.0 // 10% decline
    const val HIGH_DRIFT_THRESHOLD_PCT = 20.0 // 20% decline

    private const val SECONDS_PER_MINUTE = 60L
    private const val DEFAULT_STEP_SEC = 5.0
    private const val DEFAULT_STEP_SEC_LONG = 5L
    private const val MIN_STEP_SEC = 1.0
    private const val MIN_SPEED_MPS = 0.5
    private const val PERCENT_SCALE = 100.0

    private data class InternalSample(
        val timeSec: Long,
        val intensity: Double,
        val alpha1: Double,
        val artifactRate: Double
    )

    private data class RegimeSpec(
        val regime: HrvDurabilityRegime,
        val freshStartSec: Long,
        val freshEndSec: Long,
        val lateStartSec: Long,
        val lateEndSec: Long?,
        val minMatchedSec: Long,
        val sliceOriginSec: Long,
        val freshStartMin: Int,
        val freshEndMin: Int,
        val lateStartMin: Int,
        val lateEndMin: Int?
    )

    /**
     * Classifies autonomic decoupling severity from signed [durabilityDriftPct]
     * (`Stable < 10%` decline, `Moderate Drift 10–20%`, `High Drift > 20%`).
     */
    fun classifyDrift(durabilityDriftPct: Double): HrvDurabilityDriftClass {
        val declinePct = -durabilityDriftPct
        return when {
            declinePct > HIGH_DRIFT_THRESHOLD_PCT -> HrvDurabilityDriftClass.HIGH_DRIFT
            declinePct >= MODERATE_DRIFT_THRESHOLD_PCT -> HrvDurabilityDriftClass.MODERATE_DRIFT
            else -> HrvDurabilityDriftClass.STABLE
        }
    }

    /**
     * Calculates autonomic durability drift and 15-minute slice trajectory from post-workout trackpoints.
     */
    @Suppress("ReturnCount")
    fun calculateDurability(points: List<PathPoint>): HrvDurabilityResult {
        val emptyResult = emptyDurabilityResult()
        if (points.isEmpty()) return emptyResult

        val hasTimestamps = points.size >= 2 && points.any { it.timeSec > 0L }
        val stepSec = resolveStepSeconds(points, hasTimestamps)
        val isPowerBased = points.any { it.power != null && it.power > 0 }
        val workoutDurationSec = resolveWorkoutDurationSec(points, hasTimestamps)

        val allValid = extractValidSamples(points, hasTimestamps, isPowerBased)
        if (allValid.isEmpty()) {
            val status = if (points.any { it.hrvDfaA1 != null }) {
                HrvDurabilityStatus.INSUFFICIENT_DURATION
            } else {
                HrvDurabilityStatus.NO_HRV_DATA
            }
            return emptyResult.copy(status = status, isPowerBased = isPowerBased)
        }

        val spec = resolveRegimeSpec(workoutDurationSec)
            ?: return emptyResult.copy(
                status = HrvDurabilityStatus.INSUFFICIENT_DURATION,
                isPowerBased = isPowerBased
            )

        return evaluateRegime(allValid, spec, stepSec, isPowerBased)
    }

    private fun resolveWorkoutDurationSec(points: List<PathPoint>, hasTimestamps: Boolean): Long =
        if (hasTimestamps) points.maxOf { it.timeSec } else (points.size - 1) * DEFAULT_STEP_SEC_LONG

    @Suppress("ReturnCount")
    private fun evaluateRegime(
        allValid: List<InternalSample>,
        spec: RegimeSpec,
        stepSec: Double,
        isPowerBased: Boolean
    ): HrvDurabilityResult {
        val freshSamples = allValid.filter { it.timeSec in spec.freshStartSec..spec.freshEndSec }
        if (freshSamples.isEmpty()) {
            return spec.toResult(
                status = HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA,
                isPowerBased = isPowerBased
            )
        }

        val refIntensity = computeMedian(freshSamples.map { it.intensity })
        if (!refIntensity.isFinite() || refIntensity <= 0.0) {
            return spec.toResult(
                status = HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA,
                isPowerBased = isPowerBased
            )
        }

        val minIntensity = refIntensity * (1.0 - ISO_INTENSITY_TOLERANCE)
        val maxIntensity = refIntensity * (1.0 + ISO_INTENSITY_TOLERANCE)

        val freshMatched = freshSamples.filter { it.intensity in minIntensity..maxIntensity }
        val freshMatchedSec = (freshMatched.size * stepSec).toLong()
        val lateMatched = selectLateSamples(allValid, spec).filter { it.intensity in minIntensity..maxIntensity }
        val lateMatchedSec = (lateMatched.size * stepSec).toLong()
        val slices = computeSlices(allValid, spec.sliceOriginSec, minIntensity, maxIntensity, refIntensity)

        if (freshMatchedSec < spec.minMatchedSec || lateMatchedSec < spec.minMatchedSec) {
            return spec.toResult(
                status = HrvDurabilityStatus.INSUFFICIENT_MATCHED_DATA,
                referenceIntensity = refIntensity,
                isPowerBased = isPowerBased,
                freshMatchedSeconds = freshMatchedSec,
                lateMatchedSeconds = lateMatchedSec,
                slices = slices
            )
        }

        val freshBaselineNormMean = freshMatched.map { it.alpha1 * (it.intensity / refIntensity) }.average()
        val lateNormMean = lateMatched.map { it.alpha1 * (it.intensity / refIntensity) }.average()
        val driftPct = ((lateNormMean - freshBaselineNormMean) / freshBaselineNormMean) * PERCENT_SCALE

        return spec.toResult(
            status = HrvDurabilityStatus.VALID,
            freshBaselineMean = freshBaselineNormMean,
            lateMean = lateNormMean,
            durabilityDriftPct = driftPct,
            referenceIntensity = refIntensity,
            isPowerBased = isPowerBased,
            freshMatchedSeconds = freshMatchedSec,
            lateMatchedSeconds = lateMatchedSec,
            slices = slices
        )
    }

    private fun selectLateSamples(
        allValid: List<InternalSample>,
        spec: RegimeSpec
    ): List<InternalSample> {
        val lateEnd = spec.lateEndSec
        return allValid.filter { sample ->
            if (lateEnd == null) {
                sample.timeSec > spec.lateStartSec
            } else {
                sample.timeSec > spec.lateStartSec && sample.timeSec <= lateEnd
            }
        }
    }

    private fun emptyDurabilityResult() = HrvDurabilityResult(
        status = HrvDurabilityStatus.NO_HRV_DATA,
        freshBaselineMean = null,
        lateMean = null,
        durabilityDriftPct = null,
        referenceIntensity = null,
        isPowerBased = true,
        freshMatchedSeconds = 0L,
        lateMatchedSeconds = 0L,
        slices = emptyList(),
        regime = HrvDurabilityRegime.NONE
    )

    private fun resolveStepSeconds(points: List<PathPoint>, hasTimestamps: Boolean): Double {
        if (!hasTimestamps || points.size < 2) return DEFAULT_STEP_SEC
        val totalSpan = points.last().timeSec - points.first().timeSec
        return if (totalSpan > 0L) {
            (totalSpan.toDouble() / (points.size - 1)).coerceIn(MIN_STEP_SEC, DEFAULT_STEP_SEC)
        } else {
            DEFAULT_STEP_SEC
        }
    }

    private fun extractValidSamples(
        points: List<PathPoint>,
        hasTimestamps: Boolean,
        isPowerBased: Boolean
    ): List<InternalSample> {
        val allValid = ArrayList<InternalSample>(points.size)
        for (i in points.indices) {
            val pt = points[i]
            val tSec = if (hasTimestamps) pt.timeSec else i * DEFAULT_STEP_SEC_LONG
            val a1 = pt.hrvDfaA1
            val art = pt.hrvArtifactRate ?: 0.0
            if (isValidAlpha1Sample(a1, art)) {
                val intensityVal = extractIntensity(pt, isPowerBased)
                if (intensityVal != null && a1 != null) {
                    allValid.add(InternalSample(tSec, intensityVal, a1, art))
                }
            }
        }
        return allValid
    }

    private fun isValidAlpha1Sample(alpha1: Double?, artifactRate: Double): Boolean =
        alpha1 != null && alpha1.isFinite() && alpha1 > 0.0 && artifactRate <= MAX_ARTIFACT_RATE

    private fun extractIntensity(pt: PathPoint, isPowerBased: Boolean): Double? =
        if (isPowerBased) {
            pt.power?.toDouble()?.takeIf { it > 0.0 }
        } else {
            pt.speedMps?.takeIf { it.isFinite() && it > MIN_SPEED_MPS }
        }

    private fun resolveRegimeSpec(workoutDurationSec: Long): RegimeSpec? {
        if (workoutDurationSec < MEDIUM_REGIME_MIN_DURATION_SEC) return null
        return if (workoutDurationSec >= LONG_REGIME_MIN_DURATION_SEC) {
            RegimeSpec(
                regime = HrvDurabilityRegime.LONG_ENDURANCE,
                freshStartSec = FRESH_WINDOW_START_SEC,
                freshEndSec = FRESH_WINDOW_END_SEC,
                lateStartSec = LATE_WINDOW_START_SEC,
                lateEndSec = null,
                minMatchedSec = MIN_MATCHED_DURATION_SEC,
                sliceOriginSec = FRESH_WINDOW_START_SEC,
                freshStartMin = (FRESH_WINDOW_START_SEC / SECONDS_PER_MINUTE).toInt(),
                freshEndMin = (FRESH_WINDOW_END_SEC / SECONDS_PER_MINUTE).toInt(),
                lateStartMin = (LATE_WINDOW_START_SEC / SECONDS_PER_MINUTE).toInt(),
                lateEndMin = null
            )
        } else {
            val lateStartSec = workoutDurationSec - MEDIUM_LATE_WINDOW_DURATION_SEC
            RegimeSpec(
                regime = HrvDurabilityRegime.MEDIUM_ENDURANCE,
                freshStartSec = MEDIUM_FRESH_WINDOW_START_SEC,
                freshEndSec = MEDIUM_FRESH_WINDOW_END_SEC,
                lateStartSec = lateStartSec,
                lateEndSec = workoutDurationSec,
                minMatchedSec = MEDIUM_MIN_MATCHED_DURATION_SEC,
                sliceOriginSec = 0L,
                freshStartMin = (MEDIUM_FRESH_WINDOW_START_SEC / SECONDS_PER_MINUTE).toInt(),
                freshEndMin = (MEDIUM_FRESH_WINDOW_END_SEC / SECONDS_PER_MINUTE).toInt(),
                lateStartMin = (lateStartSec / SECONDS_PER_MINUTE).toInt(),
                lateEndMin = (workoutDurationSec / SECONDS_PER_MINUTE).toInt()
            )
        }
    }

    private fun computeMedian(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private fun computeSlices(
        allValid: List<InternalSample>,
        sliceOriginSec: Long,
        minIntensity: Double,
        maxIntensity: Double,
        refIntensity: Double
    ): List<HrvDurabilitySlice> {
        val maxTimeSec = allValid.maxOf { it.timeSec }
        val slices = mutableListOf<HrvDurabilitySlice>()
        var sliceIdx = 0
        var sliceStartSec = sliceOriginSec

        while (sliceStartSec < maxTimeSec) {
            val sliceEndSec = sliceStartSec + SLICE_DURATION_SEC
            val startMin = (sliceStartSec / SECONDS_PER_MINUTE).toInt()
            val endMin = (sliceEndSec / SECONDS_PER_MINUTE).toInt()

            val inSliceMatched = allValid.filter {
                it.timeSec >= sliceStartSec && it.timeSec < sliceEndSec && it.intensity in minIntensity..maxIntensity
            }
            val meanNorm = if (inSliceMatched.isNotEmpty()) {
                inSliceMatched.map { it.alpha1 * (it.intensity / refIntensity) }.average()
            } else {
                null
            }
            slices.add(HrvDurabilitySlice(sliceIdx, startMin, endMin, meanNorm, inSliceMatched.size))
            sliceIdx++
            sliceStartSec = sliceEndSec
        }
        return slices
    }

    private fun RegimeSpec.toResult(
        status: HrvDurabilityStatus,
        freshBaselineMean: Double? = null,
        lateMean: Double? = null,
        durabilityDriftPct: Double? = null,
        referenceIntensity: Double? = null,
        isPowerBased: Boolean = true,
        freshMatchedSeconds: Long = 0L,
        lateMatchedSeconds: Long = 0L,
        slices: List<HrvDurabilitySlice> = emptyList()
    ) = HrvDurabilityResult(
        status = status,
        freshBaselineMean = freshBaselineMean,
        lateMean = lateMean,
        durabilityDriftPct = durabilityDriftPct,
        referenceIntensity = referenceIntensity,
        isPowerBased = isPowerBased,
        freshMatchedSeconds = freshMatchedSeconds,
        lateMatchedSeconds = lateMatchedSeconds,
        slices = slices,
        regime = regime,
        freshWindowStartMin = freshStartMin,
        freshWindowEndMin = freshEndMin,
        lateWindowStartMin = lateStartMin,
        lateWindowEndMin = lateEndMin
    )
}
