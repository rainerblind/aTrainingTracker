package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import java.time.ZoneId

/**
 * Canonical, stateless, pure-Kotlin domain facade for cycling & running power/cardiovascular
 * physiology metrics (`REQ-UI-399`, `REQ-UI-400`, `REQ-MIG-039`, `REQ-UI-401`, `REQ-GEO-004.3`,
 * Rule 36 — Single Source of Truth & DRY).
 *
 * Delegates cohesive subdomains to [WPrimeAndAerobicEfficiencyCalculator], [MmpPeakPowerCalculator],
 * and [PerformanceManagementChartCalculator] while preserving 100% `@JvmStatic`/`@JvmOverloads`
 * binary and source compatibility for Java and Kotlin callers.
 */
object PowerPhysiologyCalculator {

    /** Default Anaerobic Work Capacity ($W'$) in kilojoules when unconfigured by the athlete. */
    const val DEFAULT_W_PRIME_KJ: Float = 20.0f

    /** Default Anaerobic Work Capacity ($W'$) in Joules when unconfigured by the athlete. */
    const val DEFAULT_W_PRIME_JOULES: Double = 20_000.0

    /** Threshold percentage ($10.0\%$) below which an "Empty Tank" anaerobic depletion warning is raised. */
    const val EMPTY_TANK_WARNING_THRESHOLD_PCT: Double = 10.0

    /**
     * Threshold percentage ($5.0\%$) at or above which Aerobic Decoupling indicates significant drift (`REQ-UI-400.1`).
     */
    const val AEROBIC_DECOUPLING_DRIFT_THRESHOLD_PCT: Double = 5.0

    /** Rolling window size in seconds ($30\text{ s}$) for Dr. Andrew Coggan's Normalized Power (NP) algorithm. */
    const val NP_ROLLING_WINDOW_SECONDS: Int = 30

    /** Maximum physiologically plausible cycling power sample in Watts (spike rejection ceiling, `REQ-DAT-052.1`). */
    const val MAX_PLAUSIBLE_POWER_WATTS: Double = 2500.0

    /** Duration-dependent upper physiological PR ceilings in Watts (`REQ-DAT-053.1`, `ATT-9817`). */
    const val MAX_PLAUSIBLE_PR_5S_WATTS: Double = 2500.0
    const val MAX_PLAUSIBLE_PR_1M_WATTS: Double = 1200.0
    const val MAX_PLAUSIBLE_PR_5M_WATTS: Double = 700.0
    const val MAX_PLAUSIBLE_PR_20M_WATTS: Double = 600.0

    /** Maximum contiguous timestamp gap in seconds before splitting MMP integration segments (`REQ-DAT-052.1`). */
    const val DEFAULT_MMP_MAX_GAP_SECONDS: Long = 15L

    private const val MMP_WINDOW_5S: Int = 5
    private const val MMP_WINDOW_1M: Int = 60
    private const val MMP_WINDOW_5M: Int = 300
    private const val MMP_WINDOW_20M: Int = 1200

    /** Canonical Mean Maximal Power (MMP) benchmark durations persisted in `ExtremumValues` (`REQ-DAT-052.1`). */
    @JvmField
    val MMP_BENCHMARK_WINDOWS: List<Pair<SensorType, Int>> = listOf(
        SensorType.POWER_PEAK_5S to MMP_WINDOW_5S,
        SensorType.POWER_PEAK_1M to MMP_WINDOW_1M,
        SensorType.POWER_PEAK_5M to MMP_WINDOW_5M,
        SensorType.POWER_PEAK_20M to MMP_WINDOW_20M
    )

    /** Chronic Training Load (Fitness) EWMA time constant $\tau_{\text{CTL}} = 42.0$ days (`REQ-UI-401.1`). */
    const val CTL_TAU_DAYS: Double = 42.0

    /** Acute Training Load (Fatigue) EWMA time constant $\tau_{\text{ATL}} = 7.0$ days (`REQ-UI-401.1`). */
    const val ATL_TAU_DAYS: Double = 7.0

    /** Standard Gabbett/Williams chronic EWMA time constant $\tau_{\text{C28}} = 28.0$ days (`REQ-WKO-039.1`). */
    const val CHRONIC_ACWR_TAU_DAYS: Double = 28.0

    /**
     * Weekly CTL ramp rate threshold ($+8.0\text{ CTL/week}$) above which aggressive build is flagged (`REQ-UI-401.1`).
     */
    const val AGGRESSIVE_RAMP_RATE_THRESHOLD: Double = 8.0

    /** Minimum 28-day Chronic Load ($C_{28} \ge 20.0$) required before evaluating active ACWR (`REQ-WKO-039.1`). */
    const val MIN_CHRONIC_LOAD_FOR_ACWR: Double = 20.0

    /** Minimum 28-day Chronic Load ($C_{28} > 0.5$) required to compute un-gated [PmcDailyPoint.rawAcwr]. */
    const val MIN_CHRONIC_LOAD_FOR_RAW_ACWR: Double = 0.5

    /** Default Resting Heart Rate ($60\text{ bpm}$) used for $\text{hrTSS}$ fallback when unconfigured. */
    const val DEFAULT_HR_REST_BPM: Double = 60.0

    /** Default Maximum Heart Rate ($190\text{ bpm}$) used for $\text{hrTSS}$ fallback when unconfigured. */
    const val DEFAULT_HR_MAX_BPM: Double = 190.0

    /** Standard Heart Rate Reserve fraction at Lactate Threshold ($HR_{r,\text{thr}} = 0.85$). */
    const val LTHR_HR_RESERVE_FRACTION: Double = 0.85

    private const val TSS_DENOMINATOR_SECONDS_FACTOR: Double = 36.0
    private const val JOULES_PER_KJ: Double = 1000.0

    @JvmStatic
    fun maxPlausiblePrWatts(durationSec: Int): Double =
        MmpPeakPowerCalculator.maxPlausiblePrWatts(durationSec)

    @JvmStatic
    fun isPlausiblePrPower(durationSec: Int, watts: Double): Boolean =
        MmpPeakPowerCalculator.isPlausiblePrPower(durationSec, watts)

    @JvmStatic
    fun estimateCpAndWPrime(
        p1Watts: Double,
        t1Seconds: Int,
        p2Watts: Double,
        t2Seconds: Int
    ): CpWPrimeEstimate? =
        WPrimeAndAerobicEfficiencyCalculator.estimateCpAndWPrime(p1Watts, t1Seconds, p2Watts, t2Seconds)

    @JvmStatic
    fun calculateSkibaTauSeconds(powerWatts: Double, cpWatts: Double): Double =
        WPrimeAndAerobicEfficiencyCalculator.calculateSkibaTauSeconds(powerWatts, cpWatts)

    @JvmStatic
    @JvmOverloads
    fun stepWPrimeBalanceJoules(
        prevWPrimeBalJoules: Double,
        powerWatts: Double,
        cpWatts: Double,
        wPrimeJoules: Double,
        deltaTimeSec: Double = 1.0
    ): Double = WPrimeAndAerobicEfficiencyCalculator.stepWPrimeBalanceJoules(
        prevWPrimeBalJoules = prevWPrimeBalJoules,
        powerWatts = powerWatts,
        cpWatts = cpWatts,
        wPrimeJoules = wPrimeJoules,
        deltaTimeSec = deltaTimeSec
    )

    @JvmStatic
    fun calculateWPrimeBalancePct(wPrimeBal: Double, wPrimeTotal: Double): Double? =
        WPrimeAndAerobicEfficiencyCalculator.calculateWPrimeBalancePct(wPrimeBal, wPrimeTotal)

    @JvmStatic
    @JvmOverloads
    fun computeWPrimeBalanceSeries(
        powerSamplesWatts: List<Double?>,
        cpWatts: Double,
        wPrimeKj: Double,
        sampleIntervalSec: Double = 1.0
    ): WPrimeSummaryResult = WPrimeAndAerobicEfficiencyCalculator.computeWPrimeBalanceSeries(
        powerSamplesWatts = powerSamplesWatts,
        cpWatts = cpWatts,
        wPrimeKj = wPrimeKj,
        sampleIntervalSec = sampleIntervalSec
    )

    @JvmStatic
    @JvmOverloads
    fun calculateNormalizedPower(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double = 1.0
    ): Double? = WPrimeAndAerobicEfficiencyCalculator.calculateNormalizedPower(
        powerSamplesWatts = powerSamplesWatts,
        sampleIntervalSec = sampleIntervalSec
    )

    @JvmStatic
    fun calculateEfficiencyFactorPower(normalizedPowerWatts: Double, avgHeartRateBpm: Double): Double? =
        WPrimeAndAerobicEfficiencyCalculator.calculateEfficiencyFactorPower(normalizedPowerWatts, avgHeartRateBpm)

    @JvmStatic
    fun calculateEfficiencyFactorSpeed(avgSpeedMps: Double, avgHeartRateBpm: Double): Double? =
        WPrimeAndAerobicEfficiencyCalculator.calculateEfficiencyFactorSpeed(avgSpeedMps, avgHeartRateBpm)

    @JvmStatic
    fun calculateAerobicDecouplingFromEf(efFirstHalf: Double, efSecondHalf: Double): Double? =
        WPrimeAndAerobicEfficiencyCalculator.calculateAerobicDecouplingFromEf(efFirstHalf, efSecondHalf)

    @JvmStatic
    @JvmOverloads
    fun computeAerobicEfficiencyAndDecoupling(
        powerSamplesWatts: List<Double?>,
        speedSamplesMps: List<Double?>,
        hrSamplesBpm: List<Double?>,
        bSportType: BSportType = BSportType.UNKNOWN
    ): AerobicEfficiencyResult = WPrimeAndAerobicEfficiencyCalculator.computeAerobicEfficiencyAndDecoupling(
        powerSamplesWatts = powerSamplesWatts,
        speedSamplesMps = speedSamplesMps,
        hrSamplesBpm = hrSamplesBpm,
        bSportType = bSportType
    )

    /**
     * Computes Intensity Factor ($\text{IF} = \text{NP} / \text{FTP}$) (`REQ-MIG-039.1`, `REQ-TRK-020`).
     */
    @JvmStatic
    fun calculateIntensityFactor(normalizedPowerWatts: Double, ftpWatts: Double): Double? {
        val valid = normalizedPowerWatts.isFinite() && ftpWatts.isFinite() &&
            normalizedPowerWatts > 0.0 && ftpWatts > 0.0
        if (!valid) return null
        return (normalizedPowerWatts / ftpWatts).takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Computes Training Stress Score ($\text{TSS}$) (`REQ-MIG-039.1`, `REQ-TRK-021`).
     */
    @JvmStatic
    fun calculateTss(
        activeTimeSeconds: Double,
        normalizedPowerWatts: Double,
        intensityFactor: Double,
        ftpWatts: Double
    ): Double? {
        val valid = activeTimeSeconds.isFinite() && normalizedPowerWatts.isFinite() &&
            intensityFactor.isFinite() && ftpWatts.isFinite() &&
            activeTimeSeconds > 0.0 && normalizedPowerWatts > 0.0 &&
            intensityFactor > 0.0 && ftpWatts > 0.0
        if (!valid) return null
        val tss = (activeTimeSeconds * normalizedPowerWatts * intensityFactor) /
            (ftpWatts * TSS_DENOMINATOR_SECONDS_FACTOR)
        return tss.takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * Computes Mechanical Work in kilojoules (`REQ-MIG-039.1`, `REQ-TRK-021`).
     */
    @JvmStatic
    @JvmOverloads
    fun calculateWorkKj(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double = 1.0
    ): Double? {
        if (powerSamplesWatts.isEmpty() || !sampleIntervalSec.isFinite() || sampleIntervalSec <= 0.0) {
            return null
        }
        var totalJoules = 0.0
        var hasPositive = false
        for (p in powerSamplesWatts) {
            if (p != null && p.isFinite() && p >= 0.0) {
                if (p > 0.0) hasPositive = true
                totalJoules += p * sampleIntervalSec
            }
        }
        return if (!hasPositive || totalJoules <= 0.0) {
            null
        } else {
            (totalJoules / JOULES_PER_KJ).takeIf { it.isFinite() && it > 0.0 }
        }
    }

    /**
     * Computes Power-to-Weight ratio ($\text{W/kg} = P / m_{\text{kg}}$) (`REQ-MIG-039.1`, `REQ-TRK-019`).
     */
    @JvmStatic
    fun calculatePowerToWeight(powerWatts: Double, weightKg: Double): Double? {
        val valid = powerWatts.isFinite() && weightKg.isFinite() && powerWatts >= 0.0 && weightKg > 0.0
        if (!valid) return null
        return (powerWatts / weightKg).takeIf { it.isFinite() }
    }

    /**
     * Computes Variability Index ($\text{VI} = \text{NP} / \text{Avg\_Power}$) (`REQ-MIG-039.1`, `ATT-3858`).
     */
    @JvmStatic
    fun calculateVariabilityIndex(normalizedPowerWatts: Double, avgPowerWatts: Double): Double? {
        val valid = normalizedPowerWatts.isFinite() && avgPowerWatts.isFinite() &&
            normalizedPowerWatts > 0.0 && avgPowerWatts > 0.0
        if (!valid) return null
        return (normalizedPowerWatts / avgPowerWatts).takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Evaluates a workout's recorded power sample stream (with optional FIT session-level fallback seeds)
     * and computes session-level power training metrics (`REQ-MIG-039.1`, `ATT-3860`, `ATT-3858`).
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun computePowerTrainingMetrics(
        powerSamplesWatts: List<Double?>,
        activeTimeSeconds: Int = 0,
        ftpWatts: Double? = null,
        athleteWeightKg: Double? = null,
        sampleIntervalSec: Double = 1.0,
        fallbackNpWatts: Double? = null,
        fallbackIf: Double? = null,
        fallbackTss: Double? = null,
        fallbackWorkKj: Double? = null
    ): PowerTrainingMetricsResult {
        val validSamples = powerSamplesWatts.mapNotNull { p ->
            if (p != null && p.isFinite() && p >= 0.0) p else null
        }
        val hasPositiveSample = validSamples.any { it > 0.0 }
        val avgPower = if (hasPositiveSample) validSamples.average() else null
        val maxPower = if (hasPositiveSample) validSamples.maxOrNull() else null
        val npWatts = calculateNormalizedPower(powerSamplesWatts, sampleIntervalSec)
            ?: positiveOrNull(fallbackNpWatts)
        val effectiveFtp = positiveOrNull(ftpWatts)
        val ifVal = resolveIntensityFactor(npWatts, effectiveFtp, fallbackIf)
        val effectiveDurationSec = resolveEffectiveDurationSec(
            activeTimeSeconds,
            hasPositiveSample,
            validSamples.size,
            sampleIntervalSec
        )
        val tssVal = resolveTss(effectiveDurationSec, npWatts, ifVal, effectiveFtp, fallbackTss)
        val workKjVal = if (hasPositiveSample) {
            calculateWorkKj(validSamples, sampleIntervalSec)
        } else {
            positiveOrNull(fallbackWorkKj)
        }
        val effectiveWeightKg = positiveOrNull(athleteWeightKg)

        return PowerTrainingMetricsResult(
            normalizedPowerWatts = npWatts,
            avgPowerWatts = avgPower,
            maxPowerWatts = maxPower,
            variabilityIndex = computeOptionalVariabilityIndex(npWatts, avgPower),
            intensityFactor = ifVal,
            tss = tssVal,
            workKj = workKjVal,
            avgPowerToWeight = computeWPerKg(avgPower, effectiveWeightKg),
            maxPowerToWeight = computeWPerKg(maxPower, effectiveWeightKg),
            npPowerToWeight = computeWPerKg(npWatts, effectiveWeightKg)
        )
    }

    private fun resolveIntensityFactor(
        npWatts: Double?,
        effectiveFtp: Double?,
        fallbackIf: Double?
    ): Double? = if (npWatts != null && effectiveFtp != null) {
        calculateIntensityFactor(npWatts, effectiveFtp)
    } else {
        positiveOrNull(fallbackIf)
    }

    private fun resolveTss(
        effectiveDurationSec: Double,
        npWatts: Double?,
        ifVal: Double?,
        effectiveFtp: Double?,
        fallbackTss: Double?
    ): Double? {
        val hasLoadInputs = effectiveDurationSec > 0.0 && npWatts != null
        val hasTargetInputs = ifVal != null && effectiveFtp != null
        return if (hasLoadInputs && hasTargetInputs) {
            calculateTss(effectiveDurationSec, npWatts, ifVal, effectiveFtp)
        } else {
            positiveOrNull(fallbackTss)
        }
    }

    private fun computeOptionalVariabilityIndex(npWatts: Double?, avgPower: Double?): Double? =
        if (npWatts != null && avgPower != null) calculateVariabilityIndex(npWatts, avgPower) else null

    private fun positiveOrNull(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0.0 }

    private fun computeWPerKg(power: Double?, weightKg: Double?): Double? =
        if (power != null && power > 0.0 && weightKg != null) calculatePowerToWeight(power, weightKg) else null

    private fun resolveEffectiveDurationSec(
        activeTimeSeconds: Int,
        hasPositiveSample: Boolean,
        sampleCount: Int,
        sampleIntervalSec: Double
    ): Double = when {
        activeTimeSeconds > 0 -> activeTimeSeconds.toDouble()
        hasPositiveSample && sampleIntervalSec > 0.0 -> sampleCount * sampleIntervalSec
        else -> 0.0
    }

    @JvmStatic
    @JvmOverloads
    fun computeMmpPeakPowers(
        powerSamplesWatts: List<Double?>,
        sampleIntervalSec: Double = 1.0,
        timestampsSec: List<Long?> = emptyList(),
        maxGapSec: Long = DEFAULT_MMP_MAX_GAP_SECONDS
    ): Map<SensorType, Double> = MmpPeakPowerCalculator.computeMmpPeakPowers(
        powerSamplesWatts = powerSamplesWatts,
        sampleIntervalSec = sampleIntervalSec,
        timestampsSec = timestampsSec,
        maxGapSec = maxGapSec
    )

    @JvmStatic
    fun classifyTsbZone(tsb: Double): TsbReadinessZone =
        PerformanceManagementChartCalculator.classifyTsbZone(tsb)

    @JvmStatic
    fun classifyAcwrZone(acwr: Double?): AcwrZone? =
        PerformanceManagementChartCalculator.classifyAcwrZone(acwr)

    @JvmStatic
    @JvmOverloads
    fun calculateHrTss(
        activeTimeSeconds: Double,
        avgHrBpm: Double,
        hrRestBpm: Double = DEFAULT_HR_REST_BPM,
        hrMaxBpm: Double = DEFAULT_HR_MAX_BPM,
        lthrBpm: Double? = null
    ): Double? = PerformanceManagementChartCalculator.calculateHrTss(
        activeTimeSeconds = activeTimeSeconds,
        avgHrBpm = avgHrBpm,
        hrRestBpm = hrRestBpm,
        hrMaxBpm = hrMaxBpm,
        lthrBpm = lthrBpm
    )

    @JvmStatic
    @JvmOverloads
    fun resolveWorkoutTrainingLoadDetails(
        sample: WorkoutTrainingLoadSample,
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        lthrBpm: Double? = null
    ): ResolvedTrainingLoad? = PerformanceManagementChartCalculator.resolveWorkoutTrainingLoadDetails(
        sample = sample,
        ftpWatts = ftpWatts,
        hrRestBpm = hrRestBpm,
        hrMaxBpm = hrMaxBpm,
        lthrBpm = lthrBpm
    )

    @JvmStatic
    @JvmOverloads
    fun resolveWorkoutTrainingLoad(
        sample: WorkoutTrainingLoadSample,
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        lthrBpm: Double? = null
    ): Double = PerformanceManagementChartCalculator.resolveWorkoutTrainingLoad(
        sample = sample,
        ftpWatts = ftpWatts,
        hrRestBpm = hrRestBpm,
        hrMaxBpm = hrMaxBpm,
        lthrBpm = lthrBpm
    )

    @JvmStatic
    fun calculateRpeTss(rpe: Int, activeTimeSeconds: Double): Double =
        PerformanceManagementChartCalculator.calculateRpeTss(rpe, activeTimeSeconds)

    @JvmStatic
    fun calculateSessionRpe(rpe: Int, activeTimeSeconds: Double): Double =
        PerformanceManagementChartCalculator.calculateSessionRpe(rpe, activeTimeSeconds)

    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun computePerformanceManagementChart(
        workoutSamples: List<WorkoutTrainingLoadSample>,
        nowMs: Long = System.currentTimeMillis(),
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        thresholdResolver: ((BSportType, Long) -> WorkoutThresholds?)? = null
    ): PmcSummaryResult = PerformanceManagementChartCalculator.computePerformanceManagementChart(
        workoutSamples = workoutSamples,
        nowMs = nowMs,
        ftpWatts = ftpWatts,
        hrRestBpm = hrRestBpm,
        hrMaxBpm = hrMaxBpm,
        zoneId = zoneId,
        thresholdResolver = thresholdResolver
    )
}
