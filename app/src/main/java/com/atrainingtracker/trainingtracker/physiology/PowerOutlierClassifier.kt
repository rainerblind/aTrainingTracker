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

package com.atrainingtracker.trainingtracker.physiology

private const val DB_CODE_NONE = 0
private const val DB_CODE_AUTO_EXCLUDED_HARD = 1
private const val DB_CODE_USER_INCLUDED = 2
private const val DB_CODE_USER_DISMISSED_SOFT = 3
private const val DB_CODE_USER_EXCLUDED = 4

/**
 * Persistent workout-level power outlier & user-override state stored in `WorkoutSummaries.powerOutlierState`
 * (`REQ-DAT-053.7`, `ATT-10641`).
 */
enum class PowerOutlierState(val dbCode: Int) {
    /** Default state: no automatic exclusion and no explicit user override or dismissal. */
    NONE(DB_CODE_NONE),

    /** Automatically excluded from PRs & MMP due to a Tier 1 hard physiological violation. */
    AUTO_EXCLUDED_HARD(DB_CODE_AUTO_EXCLUDED_HARD),

    /** User explicitly included this workout (e.g. tapped "Include anyway" or toggled off); never auto-exclude. */
    USER_INCLUDED(DB_CODE_USER_INCLUDED),

    /** User explicitly dismissed the Tier 2 soft personal-baseline anomaly suggestion banner. */
    USER_DISMISSED_SOFT(DB_CODE_USER_DISMISSED_SOFT),

    /** User explicitly excluded this workout from PRs manually or via the Tier 2 banner. */
    USER_EXCLUDED(DB_CODE_USER_EXCLUDED);

    companion object {
        @JvmStatic
        fun fromDbCode(code: Int): PowerOutlierState =
            entries.firstOrNull { it.dbCode == code } ?: NONE
    }
}

/**
 * Specific Tier 1 hard physiological ceiling violations detected on a workout's power stream (`REQ-DAT-053.5`).
 */
enum class HardOutlierReason {
    PEAK_1M_EXCEEDED,
    PEAK_5M_EXCEEDED,
    PEAK_20M_EXCEEDED,
    AVG_POWER_EXCEEDED,
    RAW_SAMPLE_CONTAMINATION,
    EFFICIENCY_FACTOR_IMPOSSIBLE
}

/**
 * Inputs for Tier 1 hard physiological outlier classification (`REQ-DAT-053.5`).
 */
data class PowerOutlierInput @JvmOverloads constructor(
    val powerSamplesWatts: List<Double?> = emptyList(),
    val peak1mWatts: Double? = null,
    val peak5mWatts: Double? = null,
    val peak20mWatts: Double? = null,
    val activeDurationSec: Int = 0,
    val avgPowerWatts: Double? = null,
    val normalizedPowerWatts: Double? = null,
    val avgHrBpm: Double? = null,
    val precomputedPowerEf: Double? = null
)

/**
 * Outcome of Tier 1 hard physiological outlier classification (`REQ-DAT-053.5`).
 */
data class HardOutlierResult(
    val isHardOutlier: Boolean,
    val reasons: Set<HardOutlierReason> = emptySet(),
    val effectiveEfficiencyFactor: Double? = null,
    val aboveCeilingSampleCount: Int = 0,
    val nonZeroPowerSampleCount: Int = 0
)

/**
 * Outcome of Tier 2 soft personal-baseline anomaly evaluation (`REQ-DAT-053.6`).
 */
data class SoftAnomalyResult(
    val isSoftAnomaly: Boolean,
    val workoutEf: Double? = null,
    val baselineMedianEf: Double? = null,
    val baselineSampleCount: Int = 0
)

/**
 * Pure-JVM, stateless two-tier workout-level power outlier classifier (`REQ-DAT-053.5`, `REQ-DAT-053.6`, `ATT-10641`).
 *
 * - **Tier 1 (Hard Physiological Violation)**: Cascading workout taint auto-excluding all durations
 *   (including `5s`) without mutating raw power samples while keeping World-Tour/Olympic athletes
 *   and isolated ANT+ spikes (`< 5` samples or `<= 0.5%` above `2,500 W`) untainted.
 * - **Tier 2 (Soft Personal-Baseline Anomaly)**: Non-destructive suggestion when `workoutEf > 2.2 * medianEf`
 *   across `>= 5` other non-excluded qualifying power workouts (`duration >= 10 min`, `avgHr >= 100 bpm`).
 */
object PowerOutlierClassifier {

    /** Sustained 1-minute absolute human power ceiling in Watts (`> 1,200 W`). */
    const val HARD_CEILING_1M_WATTS: Double = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_1M_WATTS

    /** Sustained 5-minute absolute human power ceiling in Watts (`> 700 W`). */
    const val HARD_CEILING_5M_WATTS: Double = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_5M_WATTS

    /** Sustained 20-minute absolute human power ceiling in Watts (`> 600 W`). */
    const val HARD_CEILING_20M_WATTS: Double = PowerPhysiologyCalculator.MAX_PLAUSIBLE_PR_20M_WATTS

    /** Sustained workout average power ceiling in Watts for active duration `>= 10 min` (`> 600 W`). */
    const val HARD_CEILING_AVG_POWER_WATTS: Double = 600.0

    /** Raw sample power ceiling in Watts (`2,500 W`). */
    const val RAW_SAMPLE_CEILING_WATTS: Double = PowerPhysiologyCalculator.MAX_PLAUSIBLE_POWER_WATTS

    /** Minimum raw samples strictly exceeding [RAW_SAMPLE_CEILING_WATTS] required for contamination taint. */
    const val MIN_CONTAMINATED_SAMPLE_COUNT: Int = 5

    /** Minimum strict fraction (`> 0.5%`) of non-zero power samples above `2,500 W` for contamination taint. */
    const val MIN_CONTAMINATED_SAMPLE_RATIO: Double = 0.005

    /** Minimum active duration in seconds (`10 min`) for average-power and Efficiency Factor checks. */
    const val MIN_QUALIFYING_DURATION_SEC: Int = 600

    /** Minimum valid average Heart Rate in bpm (`100 bpm`) for Efficiency Factor checks. */
    const val MIN_QUALIFYING_AVG_HR_BPM: Double = 100.0

    /** Absolute physiological Efficiency Factor ceiling in `W/bpm` (`> 5.0 W/bpm`). */
    const val HARD_CEILING_EF_W_PER_BPM: Double = 5.0

    /** Minimum other non-excluded qualifying power workouts required for Tier 2 personal baseline. */
    const val MIN_SOFT_BASELINE_WORKOUTS: Int = 5

    /** Tier 2 soft anomaly multiplier over athlete's historical median EF (`> 2.2 * median_EF`). */
    const val SOFT_ANOMALY_MEDIAN_MULTIPLIER: Double = 2.2

    private data class SampleScanSummary(
        val nonZeroCount: Int,
        val aboveCeilingCount: Int,
        val plausibleAvgWatts: Double?,
        val hasAnyValidPowerSample: Boolean,
        val hasSustainedContamination: Boolean
    )

    /**
     * Classifies [input] against all Tier 1 hard physiological violation rules (`REQ-DAT-053.5`).
     */
    @JvmStatic
    fun classifyHardOutlier(input: PowerOutlierInput): HardOutlierResult {
        val scan = scanPowerSamples(input.powerSamplesWatts)
        val reasons = LinkedHashSet<HardOutlierReason>()
        if (scan.hasSustainedContamination) {
            reasons.add(HardOutlierReason.RAW_SAMPLE_CONTAMINATION)
        }
        collectPeakCeilingReasons(input, reasons)

        val useSampleDerivedMetrics = scan.hasAnyValidPowerSample && !scan.hasSustainedContamination
        val effectiveAvgPower = if (useSampleDerivedMetrics) {
            scan.plausibleAvgWatts
        } else {
            input.avgPowerWatts?.takeIf(::isPositiveFinite) ?: scan.plausibleAvgWatts
        }
        val qualifiesDuration = input.activeDurationSec >= MIN_QUALIFYING_DURATION_SEC
        if (qualifiesDuration && isFiniteExceeding(effectiveAvgPower, HARD_CEILING_AVG_POWER_WATTS)) {
            reasons.add(HardOutlierReason.AVG_POWER_EXCEEDED)
        }

        val plausibleNp = if (useSampleDerivedMetrics) {
            computePlausibleNormalizedPower(input.powerSamplesWatts)
        } else {
            null
        }
        val effectiveEf = resolveEffectivePowerEf(
            qualifiesDuration = qualifiesDuration,
            avgHrBpm = input.avgHrBpm,
            plausibleNp = plausibleNp,
            fallbackNp = if (useSampleDerivedMetrics) null else input.normalizedPowerWatts,
            effectiveAvgPower = effectiveAvgPower,
            precomputedEf = if (useSampleDerivedMetrics) null else input.precomputedPowerEf
        )
        if (effectiveEf != null && effectiveEf > HARD_CEILING_EF_W_PER_BPM) {
            reasons.add(HardOutlierReason.EFFICIENCY_FACTOR_IMPOSSIBLE)
        }

        return HardOutlierResult(
            isHardOutlier = reasons.isNotEmpty(),
            reasons = reasons,
            effectiveEfficiencyFactor = effectiveEf,
            aboveCeilingSampleCount = scan.aboveCeilingCount,
            nonZeroPowerSampleCount = scan.nonZeroCount
        )
    }

    /**
     * Evaluates a workout that passed Tier 1 against the athlete's personal historical median EF
     * (`REQ-DAT-053.6`). Never auto-excludes; used strictly for non-destructive UI suggestions.
     */
    @JvmStatic
    fun evaluateSoftAnomaly(
        workoutEf: Double?,
        activeDurationSec: Int,
        avgHrBpm: Double?,
        historicalBaselineEfs: List<Double>
    ): SoftAnomalyResult {
        val validEf = workoutEf?.takeIf { isPositiveFinite(it) && it <= HARD_CEILING_EF_W_PER_BPM }
        val validHr = avgHrBpm?.takeIf { it.isFinite() && it >= MIN_QUALIFYING_AVG_HR_BPM }
        return if (validEf == null || validHr == null || activeDurationSec < MIN_QUALIFYING_DURATION_SEC) {
            SoftAnomalyResult(isSoftAnomaly = false, workoutEf = validEf)
        } else {
            val cleanedBaseline = historicalBaselineEfs
                .filter { isPositiveFinite(it) && it <= HARD_CEILING_EF_W_PER_BPM }
                .sorted()
            if (cleanedBaseline.size < MIN_SOFT_BASELINE_WORKOUTS) {
                SoftAnomalyResult(
                    isSoftAnomaly = false,
                    workoutEf = validEf,
                    baselineSampleCount = cleanedBaseline.size
                )
            } else {
                val medianEf = computeMedianSorted(cleanedBaseline)
                val isAnomaly = medianEf > 0.0 && validEf > SOFT_ANOMALY_MEDIAN_MULTIPLIER * medianEf
                SoftAnomalyResult(
                    isSoftAnomaly = isAnomaly,
                    workoutEf = validEf,
                    baselineMedianEf = medianEf,
                    baselineSampleCount = cleanedBaseline.size
                )
            }
        }
    }

    /**
     * Computes spike-safe Efficiency Factor (`W/bpm`) from raw power samples (`<= 2,500 W`) and [avgHrBpm],
     * falling back to [fallbackPowerWatts] when raw samples are absent (Gate 3 guardrail #6).
     */
    @JvmStatic
    @JvmOverloads
    fun computePlausiblePowerEf(
        powerSamplesWatts: List<Double?>,
        avgHrBpm: Double?,
        fallbackPowerWatts: Double? = null
    ): Double? {
        val validHr = avgHrBpm?.takeIf { it.isFinite() && it >= MIN_QUALIFYING_AVG_HR_BPM }
        val hasValidSample = hasAnyValidPowerSample(powerSamplesWatts)
        val effectivePower = if (validHr == null) {
            null
        } else if (hasValidSample) {
            computePlausibleNormalizedPower(powerSamplesWatts) ?: computePlausibleAveragePower(powerSamplesWatts)
        } else {
            fallbackPowerWatts?.takeIf(::isPositiveFinite)
        }
        return if (validHr != null && effectivePower != null) {
            PowerPhysiologyCalculator.calculateEfficiencyFactorPower(effectivePower, validHr)
        } else {
            null
        }
    }

    /**
     * Computes spike-safe Normalized Power strictly over plausible `[0.0, 2500.0] W` samples.
     */
    @JvmStatic
    fun computePlausibleNormalizedPower(powerSamplesWatts: List<Double?>): Double? {
        if (powerSamplesWatts.isEmpty()) return null
        val sanitized = ArrayList<Double?>(powerSamplesWatts.size)
        var hasPositive = false
        for (raw in powerSamplesWatts) {
            val valid = raw?.takeIf(::isPlausiblePowerSample)
            if (valid != null && valid > 0.0) hasPositive = true
            sanitized.add(valid)
        }
        return if (hasPositive) PowerPhysiologyCalculator.calculateNormalizedPower(sanitized) else null
    }

    private fun scanPowerSamples(powerSamplesWatts: List<Double?>): SampleScanSummary {
        var nonZeroCount = 0
        var aboveCeilingCount = 0
        var plausibleSum = 0.0
        var plausibleCount = 0
        var hasPositivePlausible = false

        for (raw in powerSamplesWatts) {
            if (raw == null || !raw.isFinite() || raw < 0.0) continue
            if (raw > 0.0) nonZeroCount++
            if (raw > RAW_SAMPLE_CEILING_WATTS) {
                aboveCeilingCount++
            } else {
                plausibleSum += raw
                plausibleCount++
                if (raw > 0.0) hasPositivePlausible = true
            }
        }

        val hasSustainedContamination = aboveCeilingCount >= MIN_CONTAMINATED_SAMPLE_COUNT &&
            nonZeroCount > 0 &&
            (aboveCeilingCount.toDouble() / nonZeroCount.toDouble()) > MIN_CONTAMINATED_SAMPLE_RATIO
        val plausibleAvg = if (hasPositivePlausible && plausibleCount > 0) {
            plausibleSum / plausibleCount.toDouble()
        } else {
            null
        }
        val hasAnyValid = plausibleCount > 0 || aboveCeilingCount > 0
        return SampleScanSummary(nonZeroCount, aboveCeilingCount, plausibleAvg, hasAnyValid, hasSustainedContamination)
    }

    private fun hasAnyValidPowerSample(powerSamplesWatts: List<Double?>): Boolean =
        powerSamplesWatts.any { it != null && it.isFinite() && it >= 0.0 }

    private fun collectPeakCeilingReasons(
        input: PowerOutlierInput,
        reasons: MutableSet<HardOutlierReason>
    ) {
        if (isFiniteExceeding(input.peak1mWatts, HARD_CEILING_1M_WATTS)) {
            reasons.add(HardOutlierReason.PEAK_1M_EXCEEDED)
        }
        if (isFiniteExceeding(input.peak5mWatts, HARD_CEILING_5M_WATTS)) {
            reasons.add(HardOutlierReason.PEAK_5M_EXCEEDED)
        }
        if (isFiniteExceeding(input.peak20mWatts, HARD_CEILING_20M_WATTS)) {
            reasons.add(HardOutlierReason.PEAK_20M_EXCEEDED)
        }
    }

    private fun computePlausibleAveragePower(powerSamplesWatts: List<Double?>): Double? {
        var sum = 0.0
        var count = 0
        var hasPositive = false
        for (raw in powerSamplesWatts) {
            if (raw != null && isPlausiblePowerSample(raw)) {
                sum += raw
                count++
                if (raw > 0.0) hasPositive = true
            }
        }
        return if (hasPositive && count > 0) sum / count.toDouble() else null
    }

    private fun resolveEffectivePowerEf(
        qualifiesDuration: Boolean,
        avgHrBpm: Double?,
        plausibleNp: Double?,
        fallbackNp: Double?,
        effectiveAvgPower: Double?,
        precomputedEf: Double?
    ): Double? {
        val validHr = if (qualifiesDuration) {
            avgHrBpm?.takeIf { it.isFinite() && it >= MIN_QUALIFYING_AVG_HR_BPM }
        } else {
            null
        }
        val effectivePower = plausibleNp
            ?: fallbackNp?.takeIf(::isPositiveFinite)
            ?: effectiveAvgPower?.takeIf(::isPositiveFinite)
        return if (validHr == null) {
            null
        } else {
            effectivePower?.let { PowerPhysiologyCalculator.calculateEfficiencyFactorPower(it, validHr) }
                ?: precomputedEf?.takeIf(::isPositiveFinite)
        }
    }

    private fun computeMedianSorted(sorted: List<Double>): Double {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private fun isPositiveFinite(value: Double): Boolean = value.isFinite() && value > 0.0

    private fun isPlausiblePowerSample(value: Double): Boolean =
        value.isFinite() && value >= 0.0 && value <= RAW_SAMPLE_CEILING_WATTS

    private fun isFiniteExceeding(value: Double?, ceiling: Double): Boolean =
        value != null && value.isFinite() && value > ceiling
}
