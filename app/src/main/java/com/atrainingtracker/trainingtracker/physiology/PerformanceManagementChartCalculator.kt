package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.BSportType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.max

/**
 * Pure calculation unit for longitudinal Training Load (`hrTSS`, Session-RPE, 4-tier load resolution)
 * and Performance Management Chart (`CTL`/`ATL`/`TSB`/`ACWR`/Ramp Rate) (`REQ-UI-401`, `REQ-WKO-039`,
 * `REQ-WKO-047`, `REQ-GEO-004.3`, `ATT-10231`).
 */
internal object PerformanceManagementChartCalculator {

    private const val TSB_FRESH_THRESHOLD = 5.0
    private const val TSB_NEUTRAL_THRESHOLD = -10.0
    private const val TSB_OPTIMAL_THRESHOLD = -30.0

    private const val ACWR_UNDER_TRAINING_MAX = 0.80
    private const val ACWR_SWEET_SPOT_MAX = 1.30
    private const val ACWR_CAUTION_MAX = 1.50

    private const val MIN_VALID_HR_REST = 20.0
    private const val MAX_VALID_HR_REST = 130.0
    private const val MIN_HR_RESERVE_SPAN = 20.0
    private const val FALLBACK_HR_RESERVE_SPAN = 60.0
    private const val SECONDS_PER_MINUTE = 60.0
    private const val SECONDS_PER_HOUR = 3600.0
    private const val MINUTES_PER_HOUR = 60.0
    private const val TRIMP_EXP_COEFFICIENT = 1.92
    private const val TSS_PERCENT_SCALE = 100.0

    private const val MIN_RPE = 1
    private const val MAX_RPE = 10
    private const val MAX_PMC_HISTORY_DAYS = 3650L
    private const val RAMP_RATE_WINDOW_DAYS = 7

    private val RPE_TSS_PER_HOUR = doubleArrayOf(
        0.0,
        20.0,
        30.0,
        40.0,
        50.0,
        60.0,
        70.0,
        80.0,
        100.0,
        120.0,
        140.0
    )

    fun classifyTsbZone(tsb: Double): TsbReadinessZone = when {
        tsb >= TSB_FRESH_THRESHOLD -> TsbReadinessZone.FRESH_RACE_READY
        tsb >= TSB_NEUTRAL_THRESHOLD -> TsbReadinessZone.NEUTRAL
        tsb >= TSB_OPTIMAL_THRESHOLD -> TsbReadinessZone.OPTIMAL_OVERLOAD
        else -> TsbReadinessZone.HIGH_FATIGUE_RISK
    }

    fun classifyAcwrZone(acwr: Double?): AcwrZone? {
        if (acwr == null || !acwr.isFinite() || acwr < 0.0) return null
        return when {
            acwr < ACWR_UNDER_TRAINING_MAX -> AcwrZone.UNDER_TRAINING
            acwr <= ACWR_SWEET_SPOT_MAX -> AcwrZone.SWEET_SPOT
            acwr <= ACWR_CAUTION_MAX -> AcwrZone.HIGH_LOAD_CAUTION
            else -> AcwrZone.DANGER_ZONE
        }
    }

    private data class HrRange(val hrRest: Double, val hrMax: Double) {
        val span: Double get() = hrMax - hrRest
    }

    fun calculateHrTss(
        activeTimeSeconds: Double,
        avgHrBpm: Double,
        hrRestBpm: Double = PowerPhysiologyCalculator.DEFAULT_HR_REST_BPM,
        hrMaxBpm: Double = PowerPhysiologyCalculator.DEFAULT_HR_MAX_BPM,
        lthrBpm: Double? = null
    ): Double? {
        val inputsValid = activeTimeSeconds.isFinite() && activeTimeSeconds > 0.0 &&
            avgHrBpm.isFinite() && avgHrBpm > 0.0
        if (!inputsValid) return null

        val range = resolveSafeHrRange(hrRestBpm, hrMaxBpm)
        return if (range.span <= 0.0) {
            null
        } else {
            val hrr = ((avgHrBpm - range.hrRest) / range.span).coerceIn(0.0, 1.0)
            if (hrr <= 0.0) {
                0.0
            } else {
                val durationMinutes = activeTimeSeconds / SECONDS_PER_MINUTE
                val trimpNumerator = durationMinutes * hrr * exp(TRIMP_EXP_COEFFICIENT * hrr)
                val thresholdHrr = resolveThresholdHrr(lthrBpm, range)
                val trimpThreshold1h = MINUTES_PER_HOUR * thresholdHrr * exp(TRIMP_EXP_COEFFICIENT * thresholdHrr)
                TSS_PERCENT_SCALE * (trimpNumerator / trimpThreshold1h)
            }
        }
    }

    private fun resolveSafeHrRange(hrRestBpm: Double, hrMaxBpm: Double): HrRange {
        val safeHrRest = if (hrRestBpm.isFinite() && hrRestBpm > MIN_VALID_HR_REST && hrRestBpm < MAX_VALID_HR_REST) {
            hrRestBpm
        } else {
            PowerPhysiologyCalculator.DEFAULT_HR_REST_BPM
        }
        val safeHrMax = if (hrMaxBpm.isFinite() && hrMaxBpm > safeHrRest + MIN_HR_RESERVE_SPAN) {
            hrMaxBpm
        } else {
            max(PowerPhysiologyCalculator.DEFAULT_HR_MAX_BPM, safeHrRest + FALLBACK_HR_RESERVE_SPAN)
        }
        return HrRange(safeHrRest, safeHrMax)
    }

    private fun resolveThresholdHrr(lthrBpm: Double?, range: HrRange): Double {
        val isLthrValid = lthrBpm != null && lthrBpm.isFinite() && lthrBpm > range.hrRest
        return if (isLthrValid && lthrBpm <= range.hrMax) {
            (lthrBpm - range.hrRest) / range.span
        } else {
            PowerPhysiologyCalculator.LTHR_HR_RESERVE_FRACTION
        }
    }

    fun resolveWorkoutTrainingLoadDetails(
        sample: WorkoutTrainingLoadSample,
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        lthrBpm: Double? = null
    ): ResolvedTrainingLoad? {
        val activeSec = sample.activeTimeSeconds.toDouble()
        val computedHrTss = computeValidHrTss(activeSec, sample.avgHrBpm, hrRestBpm, hrMaxBpm, lthrBpm)
        val powerLoad = resolveValidPowerLoad(sample, activeSec, ftpWatts)
        return when {
            powerLoad != null -> ResolvedTrainingLoad(powerLoad, TrainingLoadSource.POWER, computedHrTss)
            computedHrTss != null -> ResolvedTrainingLoad(computedHrTss, TrainingLoadSource.HR, null)
            else -> computeValidRpeLoad(sample.rpe, activeSec)?.let {
                ResolvedTrainingLoad(it, TrainingLoadSource.RPE, null)
            }
        }
    }

    private fun computeValidHrTss(
        activeSec: Double,
        avgHr: Double?,
        hrRestBpm: Double?,
        hrMaxBpm: Double?,
        lthrBpm: Double?
    ): Double? {
        val validHr = avgHr?.takeIf { activeSec > 0.0 && it.isFinite() && it > 0.0 } ?: return null
        return calculateHrTss(
            activeTimeSeconds = activeSec,
            avgHrBpm = validHr,
            hrRestBpm = hrRestBpm ?: PowerPhysiologyCalculator.DEFAULT_HR_REST_BPM,
            hrMaxBpm = hrMaxBpm ?: PowerPhysiologyCalculator.DEFAULT_HR_MAX_BPM,
            lthrBpm = lthrBpm
        )?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun resolveValidPowerLoad(
        sample: WorkoutTrainingLoadSample,
        activeSec: Double,
        ftpWatts: Double?
    ): Double? = sample.powerTss?.takeIf { it.isFinite() && it > 0.0 }
        ?: ftpWatts?.takeIf { activeSec > 0.0 && it.isFinite() && it > 0.0 }?.let { effectiveFtp ->
            val effectivePower = sample.normalizedPowerWatts?.takeIf { it.isFinite() && it > 0.0 }
                ?: sample.avgPowerWatts?.takeIf { it.isFinite() && it > 0.0 }
            effectivePower?.let { power ->
                PowerPhysiologyCalculator.calculateIntensityFactor(power, effectiveFtp)?.let { ifVal ->
                    PowerPhysiologyCalculator.calculateTss(activeSec, power, ifVal, effectiveFtp)
                        ?.takeIf { it.isFinite() && it > 0.0 }
                }
            }
        }

    private fun computeValidRpeLoad(rpe: Int?, activeSec: Double): Double? {
        val validRpe = rpe?.takeIf { activeSec > 0.0 && it in MIN_RPE..MAX_RPE } ?: return null
        return calculateRpeTss(validRpe, activeSec).takeIf { it.isFinite() && it > 0.0 }
    }

    fun resolveWorkoutTrainingLoad(
        sample: WorkoutTrainingLoadSample,
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        lthrBpm: Double? = null
    ): Double = resolveWorkoutTrainingLoadDetails(
        sample = sample,
        ftpWatts = ftpWatts,
        hrRestBpm = hrRestBpm,
        hrMaxBpm = hrMaxBpm,
        lthrBpm = lthrBpm
    )?.primaryLoad ?: 0.0

    fun calculateRpeTss(rpe: Int, activeTimeSeconds: Double): Double {
        if (rpe !in MIN_RPE..MAX_RPE || !activeTimeSeconds.isFinite() || activeTimeSeconds <= 0.0) return 0.0
        return RPE_TSS_PER_HOUR[rpe] * (activeTimeSeconds / SECONDS_PER_HOUR)
    }

    fun calculateSessionRpe(rpe: Int, activeTimeSeconds: Double): Double {
        if (rpe !in MIN_RPE..MAX_RPE || !activeTimeSeconds.isFinite() || activeTimeSeconds <= 0.0) return 0.0
        return rpe * (activeTimeSeconds / SECONDS_PER_MINUTE)
    }

    @Suppress("LongParameterList")
    fun computePerformanceManagementChart(
        workoutSamples: List<WorkoutTrainingLoadSample>,
        nowMs: Long = System.currentTimeMillis(),
        ftpWatts: Double? = null,
        hrRestBpm: Double? = null,
        hrMaxBpm: Double? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        thresholdResolver: ((BSportType, Long) -> WorkoutThresholds?)? = null
    ): PmcSummaryResult {
        val aggregated = if (workoutSamples.isEmpty()) {
            null
        } else {
            aggregateDailyLoads(
                workoutSamples,
                ftpWatts,
                hrRestBpm,
                hrMaxBpm,
                zoneId,
                thresholdResolver
            )
        } ?: return PmcSummaryResult()

        val nowDayIndex = max(
            aggregated.maxSampleDayIndex,
            Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().toEpochDay()
        )
        val totalDays = (nowDayIndex - aggregated.minDayIndex + 1L).coerceAtMost(MAX_PMC_HISTORY_DAYS).toInt()
        val startDayIndex = nowDayIndex - totalDays + 1L
        val points = buildPmcSeries(aggregated.dailyLoads, startDayIndex, totalDays, zoneId)
        val latest = points.last()

        return PmcSummaryResult(
            dailyPoints = points,
            currentCtl = latest.ctl,
            currentAtl = latest.atl,
            currentTsb = latest.tsb,
            currentAcwr = latest.acwr,
            currentRampRate7d = latest.rampRate7d,
            currentTsbZone = latest.tsbZone,
            currentAcwrZone = latest.acwrZone,
            isAggressiveRampUp = latest.isAggressiveRampUp,
            currentChronicLoad28d = latest.chronicLoad28d
        )
    }

    private data class DailyLoadAggregation(
        val dailyLoads: Map<Long, Double>,
        val minDayIndex: Long,
        val maxSampleDayIndex: Long
    )

    @Suppress("LongParameterList")
    private fun aggregateDailyLoads(
        workoutSamples: List<WorkoutTrainingLoadSample>,
        ftpWatts: Double?,
        hrRestBpm: Double?,
        hrMaxBpm: Double?,
        zoneId: ZoneId,
        thresholdResolver: ((BSportType, Long) -> WorkoutThresholds?)?
    ): DailyLoadAggregation? {
        val dailyLoads = HashMap<Long, Double>()
        var minDayIndex = Long.MAX_VALUE
        var maxSampleDayIndex = Long.MIN_VALUE

        for (sample in workoutSamples) {
            if (sample.timestampMs <= 0L) continue
            val resolved = thresholdResolver?.invoke(sample.bSportType, sample.timestampMs)
            val load = resolveWorkoutTrainingLoad(
                sample = sample,
                ftpWatts = resolved?.ftpWatts ?: ftpWatts,
                hrRestBpm = resolved?.hrRestBpm ?: hrRestBpm,
                hrMaxBpm = resolved?.hrMaxBpm ?: hrMaxBpm,
                lthrBpm = resolved?.lthrBpm
            )
            if (load > 0.0) {
                val dayIdx = Instant.ofEpochMilli(sample.timestampMs).atZone(zoneId).toLocalDate().toEpochDay()
                dailyLoads[dayIdx] = (dailyLoads[dayIdx] ?: 0.0) + load
                if (dayIdx < minDayIndex) minDayIndex = dayIdx
                if (dayIdx > maxSampleDayIndex) maxSampleDayIndex = dayIdx
            }
        }

        return if (dailyLoads.isEmpty() || minDayIndex == Long.MAX_VALUE) {
            null
        } else {
            DailyLoadAggregation(dailyLoads, minDayIndex, maxSampleDayIndex)
        }
    }

    private fun buildPmcSeries(
        dailyLoads: Map<Long, Double>,
        startDayIndex: Long,
        totalDays: Int,
        zoneId: ZoneId
    ): List<PmcDailyPoint> {
        val points = ArrayList<PmcDailyPoint>(totalDays)
        var prevCtl = 0.0
        var prevAtl = 0.0
        var prevChronic28d = 0.0

        for (i in 0 until totalDays) {
            val dayIdx = startDayIndex + i.toLong()
            val tss = dailyLoads[dayIdx] ?: 0.0
            val tsb = prevCtl - prevAtl
            val ctl = prevCtl + (tss - prevCtl) / PowerPhysiologyCalculator.CTL_TAU_DAYS
            val atl = prevAtl + (tss - prevAtl) / PowerPhysiologyCalculator.ATL_TAU_DAYS
            val chronicLoad28d = prevChronic28d + (tss - prevChronic28d) /
                PowerPhysiologyCalculator.CHRONIC_ACWR_TAU_DAYS
            val rawAcwr = if (chronicLoad28d > PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_RAW_ACWR) {
                atl / chronicLoad28d
            } else {
                null
            }
            val acwr = if (chronicLoad28d >= PowerPhysiologyCalculator.MIN_CHRONIC_LOAD_FOR_ACWR) {
                atl / chronicLoad28d
            } else {
                null
            }
            val ctl7DaysAgo = if (i >= RAMP_RATE_WINDOW_DAYS) points[i - RAMP_RATE_WINDOW_DAYS].ctl else 0.0
            val rampRate7d = ctl - ctl7DaysAgo

            points.add(
                PmcDailyPoint(
                    dayEpochIndex = dayIdx,
                    dayStartTimestampMs = LocalDate.ofEpochDay(dayIdx).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    dailyTss = tss,
                    ctl = ctl,
                    atl = atl,
                    tsb = tsb,
                    acwr = acwr,
                    rampRate7d = rampRate7d,
                    tsbZone = classifyTsbZone(tsb),
                    acwrZone = acwr?.let { classifyAcwrZone(it) },
                    isAggressiveRampUp = rampRate7d > PowerPhysiologyCalculator.AGGRESSIVE_RAMP_RATE_THRESHOLD,
                    chronicLoad28d = chronicLoad28d,
                    rawAcwr = rawAcwr
                )
            )

            prevCtl = ctl
            prevAtl = atl
            prevChronic28d = chronicLoad28d
        }
        return points
    }
}
