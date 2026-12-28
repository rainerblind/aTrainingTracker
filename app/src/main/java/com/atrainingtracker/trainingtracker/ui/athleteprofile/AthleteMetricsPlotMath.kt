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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Selectable metrics in the Athlete Profile time-series plot (`REQ-UI-391.4`, `REQ-UI-399.1`).
 */
enum class PlotMetricType {
    WEIGHT,
    HR_REST,
    FTP,
    CP,
    W_PRIME,
    POWER_TO_WEIGHT,
    HR_MAX_RUN,
    HR_MAX_BIKE,
    LTHR_RUN,
    LTHR_BIKE
}

/**
 * Selectable time ranges in the Athlete Profile time-series plot (`REQ-UI-391.4`).
 *
 * @property days Rolling window duration in days, or `null` for `ALL`.
 */
private const val DAYS_ONE_MONTH = 30
private const val DAYS_THREE_MONTHS = 90
private const val DAYS_SIX_MONTHS = 180
private const val DAYS_ONE_YEAR = 365

enum class MetricsTimeRange(val days: Int?) {
    ONE_MONTH(DAYS_ONE_MONTH),
    THREE_MONTHS(DAYS_THREE_MONTHS),
    SIX_MONTHS(DAYS_SIX_MONTHS),
    ONE_YEAR(DAYS_ONE_YEAR),
    ALL(null)
}

/**
 * Single point in a chronological time-series plot (`timestampMs` ascending).
 */
data class MetricPlotPoint(
    val timestampMs: Long,
    val value: Double
)

/**
 * Clean rounded Y-axis bounds and ordered tick values for the PMC multi-curve chart (`REQ-UI-2791.4`).
 */
data class PmcYAxisScale(
    val yMin: Float,
    val yMax: Float,
    val ticks: List<Float>
)

/**
 * Pure math and canonical formatting utilities for Athlete Profile time-series plots and derived
 * `W/kg` (`REQ-UI-391.4`, `REQ-UI-399.1`).
 */
object AthleteMetricsPlotMath {

    const val NON_FINITE_FALLBACK = "—"
    private const val MILLIS_PER_DAY = 86_400_000L
    private const val MIN_ACWR_Y_RANGE = 0.1f
    private const val PMC_DEFAULT_STEP = 5f
    private const val PMC_DEFAULT_MAX = 10f
    private const val PMC_TARGET_INTERVALS = 4f
    private const val PMC_MAX_TICKS = 6
    private const val PMC_STEP_NUDGE_FACTOR = 1.01f
    private const val PMC_TICK_EPSILON = 1e-4f
    private const val PMC_BASE_TEN = 10.0
    private val NICE_PMC_STEP_MULTIPLIERS = floatArrayOf(1f, 1.5f, 2f, 2.5f, 5f, 10f)
    private val DEFAULT_PMC_SCALE = PmcYAxisScale(0f, PMC_DEFAULT_MAX, listOf(0f, PMC_DEFAULT_STEP, PMC_DEFAULT_MAX))

    /**
     * Rounds a finite [Double] to [Int], returning `null` for `NaN`/`Infinity` (`REQ-UI-2825.2`).
     */
    fun safeRoundToIntOrNull(value: Double): Int? = if (value.isFinite()) value.roundToInt() else null

    /**
     * Computes the chronological derived Power-to-Weight (`W/kg`) time series from raw [entries].
     *
     * At every distinct timestamp $t$ where either `WEIGHT_KG` or `FTP_WATTS` was recorded,
     * resolves the effective active FTP $F(t)$ and active Weight $W(t)$ at time $t$ and emits
     * `MetricPlotPoint(t, F(t) / W(t))` in `Double` precision whenever both $F(t) > 0$ and $W(t) > 0$.
     */
    fun computeDerivedPowerToWeightSeries(entries: List<AthleteMetricEntry>): List<MetricPlotPoint> {
        val relevant = entries
            .filter { it.metricType == AthleteMetricType.WEIGHT_KG || it.metricType == AthleteMetricType.FTP_WATTS }
            .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })

        if (relevant.isEmpty()) return emptyList()

        val pointsByTimestamp = LinkedHashMap<Long, MetricPlotPoint>()
        var activeWeightKg: Double? = null
        var activeFtpWatts: Double? = null

        for (entry in relevant) {
            when (entry.metricType) {
                AthleteMetricType.WEIGHT_KG ->
                    if (entry.value.isFinite() && entry.value > 0.0) activeWeightKg = entry.value
                AthleteMetricType.FTP_WATTS ->
                    if (entry.value.isFinite() && entry.value > 0.0) activeFtpWatts = entry.value
                else -> Unit
            }
            val w = activeWeightKg?.takeIf { it > 0.0 }
            val f = activeFtpWatts?.takeIf { it > 0.0 }
            if (w != null && f != null) {
                val ratio = f / w
                if (ratio.isFinite()) {
                    pointsByTimestamp[entry.timestampMs] = MetricPlotPoint(
                        timestampMs = entry.timestampMs,
                        value = ratio
                    )
                }
            }
        }
        return pointsByTimestamp.values.toList()
    }

    /**
     * Computes the current derived Power-to-Weight (`W/kg`) from the latest FTP and latest Weight,
     * or returns `null` if either baseline is missing, non-finite, or non-positive.
     */
    fun computeCurrentPowerToWeight(latestFtpWatts: Double?, latestWeightKg: Double?): Double? {
        val validFtp = latestFtpWatts?.takeIf { it.isFinite() && it > 0.0 }
        val validWeight = latestWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        return if (validFtp != null && validWeight != null) {
            (validFtp / validWeight).takeIf { it.isFinite() }
        } else {
            null
        }
    }

    /**
     * Filters and converts the chronological time series for [metricType] within [timeRange] relative to [nowMs].
     *
     * When [isImperial] is `true` and [metricType] is [PlotMetricType.WEIGHT], converts values from `kg` to `lbs`
     * using [SettingsDataStore.LBS_PER_KG].
     */
    @Suppress("LongMethod")
    fun filterAndConvertSeries(
        entries: List<AthleteMetricEntry>,
        metricType: PlotMetricType,
        timeRange: MetricsTimeRange,
        nowMs: Long,
        isImperial: Boolean = false
    ): List<MetricPlotPoint> {
        val rawSeries: List<MetricPlotPoint> = when (metricType) {
            PlotMetricType.WEIGHT -> {
                entries
                    .filter { it.metricType == AthleteMetricType.WEIGHT_KG }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map {
                        val displayVal = if (isImperial) {
                            it.value * SettingsDataStore.LBS_PER_KG
                        } else {
                            it.value
                        }
                        MetricPlotPoint(it.timestampMs, displayVal)
                    }
            }
            PlotMetricType.HR_REST -> {
                entries
                    .filter { it.metricType == AthleteMetricType.HR_REST_BPM }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.FTP -> {
                entries
                    .filter { it.metricType == AthleteMetricType.FTP_WATTS }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.CP -> {
                entries
                    .filter { it.metricType == AthleteMetricType.CP_WATTS }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.W_PRIME -> {
                entries
                    .filter { it.metricType == AthleteMetricType.W_PRIME_KJ }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.HR_MAX_RUN -> {
                entries
                    .filter { it.metricType == AthleteMetricType.HR_MAX_RUN_BPM }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.HR_MAX_BIKE -> {
                entries
                    .filter { it.metricType == AthleteMetricType.HR_MAX_BIKE_BPM }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.LTHR_RUN -> {
                entries
                    .filter { it.metricType == AthleteMetricType.LTHR_RUN_BPM }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.LTHR_BIKE -> {
                entries
                    .filter { it.metricType == AthleteMetricType.LTHR_BIKE_BPM }
                    .sortedWith(compareBy<AthleteMetricEntry> { it.timestampMs }.thenBy { it.id })
                    .map { MetricPlotPoint(it.timestampMs, it.value) }
            }
            PlotMetricType.POWER_TO_WEIGHT -> computeDerivedPowerToWeightSeries(entries)
        }

        val cutoffMs = timeRange.days?.let { nowMs - it.toLong() * MILLIS_PER_DAY }
        return if (cutoffMs != null) {
            rawSeries.filter { it.timestampMs >= cutoffMs }
        } else {
            rawSeries
        }
    }

    /**
     * Formats a canonical weight in `kg` for display (`%.1f kg` or `%.1f lbs`).
     */
    fun formatWeightValue(weightKg: Double, isImperial: Boolean, locale: Locale = Locale.getDefault()): String {
        val displayVal = if (isImperial) weightKg * SettingsDataStore.LBS_PER_KG else weightKg
        return if (weightKg.isFinite() && displayVal.isFinite()) {
            String.format(locale, "%.1f", displayVal)
        } else {
            NON_FINITE_FALLBACK
        }
    }

    /**
     * Returns the display unit string for weight (`"lbs"` or `"kg"`).
     */
    fun weightUnitLabel(isImperial: Boolean): String = if (isImperial) "lbs" else "kg"

    /**
     * Formats Resting Heart Rate in integer `bpm`.
     */
    fun formatHrRestValue(bpm: Double): String =
        safeRoundToIntOrNull(bpm)?.toString() ?: NON_FINITE_FALLBACK

    /**
     * Formats Functional Threshold Power or Critical Power in integer `W`.
     */
    fun formatFtpValue(watts: Double): String =
        safeRoundToIntOrNull(watts)?.toString() ?: NON_FINITE_FALLBACK

    /**
     * Formats Critical Power in integer `W`.
     */
    fun formatCpValue(watts: Double): String =
        safeRoundToIntOrNull(watts)?.toString() ?: NON_FINITE_FALLBACK

    /**
     * Formats Anaerobic Work Capacity ($W'$) in `kJ` (`%.1f`).
     */
    fun formatWPrimeValue(wPrimeKj: Double, locale: Locale = Locale.getDefault()): String =
        if (wPrimeKj.isFinite()) String.format(locale, "%.1f", wPrimeKj) else NON_FINITE_FALLBACK

    /**
     * Formats derived Power-to-Weight (`W/kg`) to 2 decimal places (`%.2f`) per `REQ-TRK-019` and `REQ-UI-391.4`.
     */
    fun formatPowerToWeightValue(wPerKg: Double, locale: Locale = Locale.getDefault()): String =
        if (wPerKg.isFinite()) String.format(locale, "%.2f", wPerKg) else NON_FINITE_FALLBACK

    private val cachedDateFormats = ThreadLocal<MutableMap<String, DateFormat>>()

    private fun resolveDateFormat(style: Int, locale: Locale): DateFormat {
        val key = "$style|${locale.toLanguageTag()}|${TimeZone.getDefault().id}"
        val cache = cachedDateFormats.get() ?: mutableMapOf<String, DateFormat>().also {
            cachedDateFormats.set(it)
        }
        return cache.getOrPut(key) { DateFormat.getDateInstance(style, locale) }
    }

    /**
     * Formats a timestamp in milliseconds using a thread-local cached
     * `DateFormat.getDateInstance(DateFormat.MEDIUM, locale)` keyed by style, locale, and timezone
     * (`REQ-UI-2826.2`, `REQ-STB-021.4`).
     */
    fun formatMediumDate(timestampMs: Long, locale: Locale = Locale.getDefault()): String =
        resolveDateFormat(DateFormat.MEDIUM, locale).format(Date(timestampMs))

    /**
     * Formats a timestamp in milliseconds using a thread-local cached
     * `DateFormat.getDateInstance(DateFormat.SHORT, locale)` keyed by style, locale, and timezone
     * (`REQ-UI-2826.2`, `REQ-STB-021.4`).
     */
    fun formatShortDate(timestampMs: Long, locale: Locale = Locale.getDefault()): String =
        resolveDateFormat(DateFormat.SHORT, locale).format(Date(timestampMs))

    /**
     * Filters [PmcDailyPoint] series by [timeRange] relative to [nowMs] (`REQ-UI-401.3`).
     */
    fun filterPmcPointsByTimeRange(
        points: List<com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint>,
        timeRange: MetricsTimeRange,
        nowMs: Long
    ): List<com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint> {
        val cutoffMs = timeRange.days?.let { nowMs - it.toLong() * MILLIS_PER_DAY }
        return if (cutoffMs != null) {
            points.filter { it.dayStartTimestampMs >= cutoffMs }
        } else {
            points
        }
    }

    /**
     * Computes clean human-readable rounded Y-axis bounds and ordered tick values for the PMC
     * multi-curve chart (`REQ-UI-2791.4`, `ATT-9357`).
     *
     * Picks nice step intervals (`5, 10, 15, 20, 25, 50, 100, ...` scaled by powers of 10),
     * guarantees `0f` is explicitly included as a single labeled tick whenever the data spans
     * or touches zero, and keeps tick density clean (`3..6` ticks for typical ranges).
     */
    @Suppress("CyclomaticComplexMethod")
    fun computePmcYAxisScale(rawMin: Float, rawMax: Float): PmcYAxisScale {
        val minInput = minOf(rawMin, rawMax)
        val maxInput = maxOf(rawMin, rawMax)
        val nonFinite = !rawMin.isFinite() || !rawMax.isFinite()
        val allZero = minInput == 0f && maxInput == 0f
        if (nonFinite || allZero) {
            return DEFAULT_PMC_SCALE
        }

        val spansZero = minInput <= 0f && maxInput >= 0f
        val touchesNearZero = minInput >= 0f && minInput <= PMC_DEFAULT_STEP
        val spansOrTouchesZero = spansZero || touchesNearZero
        var domainMin = if (spansOrTouchesZero) minOf(minInput, 0f) else minInput
        var domainMax = if (spansOrTouchesZero) maxOf(maxInput, 0f) else maxInput

        if (domainMax - domainMin < 1f) {
            val shiftedMin = domainMin - PMC_DEFAULT_STEP
            domainMin = if (domainMin >= 0f) shiftedMin.coerceAtLeast(0f) else shiftedMin
            domainMax += PMC_DEFAULT_STEP
        }

        val span = (domainMax - domainMin).coerceAtLeast(PMC_DEFAULT_MAX)
        var step = nextNicePmcStep(span / PMC_TARGET_INTERVALS)
        var yMin = (floor((domainMin / step).toDouble()) * step).toFloat()
        var yMax = (ceil((domainMax / step).toDouble()) * step).toFloat()
        if (yMax <= yMin) yMax = yMin + step * 2f

        while (((yMax - yMin) / step).roundToInt() + 1 > PMC_MAX_TICKS) {
            step = nextNicePmcStep(step * PMC_STEP_NUDGE_FACTOR)
            yMin = (floor((domainMin / step).toDouble()) * step).toFloat()
            yMax = (ceil((domainMax / step).toDouble()) * step).toFloat()
            if (yMax <= yMin) yMax = yMin + step * 2f
        }

        val rawIntervals = ((yMax - yMin) / step).roundToInt()
        if (rawIntervals < 2) {
            if (yMax <= 0f) yMin = yMax - step * 2f else yMax = yMin + step * 2f
        }

        val tickIntervals = ((yMax - yMin) / step).roundToInt().coerceAtLeast(2)
        val ticks = ArrayList<Float>(tickIntervals + 1)
        for (i in 0..tickIntervals) {
            val rawTick = yMin + i * step
            val cleanTick = if (abs(rawTick) < PMC_TICK_EPSILON) 0f else rawTick
            if (ticks.isEmpty() || cleanTick > ticks.last() + PMC_TICK_EPSILON) {
                ticks.add(cleanTick)
            }
        }
        return PmcYAxisScale(yMin = ticks.first(), yMax = ticks.last(), ticks = ticks)
    }

    /** Fixed ACWR trend chart Y-axis lower bound (`REQ-UI-2814.1`). */
    const val ACWR_CHART_Y_MIN: Float = 0.0f

    /** Fixed outlier-clamped ACWR trend chart Y-axis upper bound (`REQ-UI-2814.1`). */
    const val ACWR_CHART_Y_MAX: Float = 2.2f

    /** Canonical ACWR trend chart Y-axis tick values (`0.8, 1.3, 1.5, 2.0`, `REQ-UI-2814.1`). */
    val ACWR_CHART_Y_TICKS: List<Float> = listOf(0.8f, 1.3f, 1.5f, 2.0f)

    /**
     * Convenience overload computing [PmcYAxisScale] directly across CTL, ATL, TSB,
     * and optionally 28-day chronic load in [points].
     */
    fun computePmcYAxisScale(
        points: List<com.atrainingtracker.trainingtracker.physiology.PmcDailyPoint>,
        includeChronic28d: Boolean = false
    ): PmcYAxisScale {
        if (points.isEmpty()) return DEFAULT_PMC_SCALE
        val minVal = points.minOf { pt ->
            val baseMin = minOf(pt.ctl, pt.atl, pt.tsb)
            if (includeChronic28d) minOf(baseMin, pt.chronicLoad28d) else baseMin
        }.toFloat()
        val maxVal = points.maxOf { pt ->
            val baseMax = maxOf(pt.ctl, pt.atl, pt.tsb)
            if (includeChronic28d) maxOf(baseMax, pt.chronicLoad28d) else baseMax
        }.toFloat()
        return computePmcYAxisScale(minVal, maxVal)
    }

    /**
     * Maps an ACWR scalar value onto a vertical Canvas pixel coordinate inside `[topPad, topPad + plotH]`,
     * clamping extreme building-base spikes (`> 2.2`) to the top edge (`REQ-UI-2814.1`).
     */
    fun computeAcwrPlotY(
        acwrValue: Double,
        topPad: Float,
        plotH: Float,
        yMin: Float = ACWR_CHART_Y_MIN,
        yMax: Float = ACWR_CHART_Y_MAX
    ): Float {
        val safePlotH = plotH.coerceAtLeast(1f)
        val range = (yMax - yMin).coerceAtLeast(MIN_ACWR_Y_RANGE)
        val clamped = if (acwrValue.isFinite()) acwrValue.toFloat().coerceIn(yMin, yMax) else yMin
        val norm = ((clamped - yMin) / range).coerceIn(0f, 1f)
        return topPad + safePlotH * (1f - norm)
    }

    private fun nextNicePmcStep(targetStep: Float): Float {
        val safeTarget = targetStep.coerceAtLeast(PMC_DEFAULT_STEP)
        val exponent = floor(log10(safeTarget.toDouble())).toInt()
        val magnitude = PMC_BASE_TEN.pow(exponent.toDouble()).toFloat()
        for (mult in NICE_PMC_STEP_MULTIPLIERS) {
            val candidate = mult * magnitude
            if (candidate >= safeTarget - PMC_TICK_EPSILON && candidate >= PMC_DEFAULT_STEP) {
                return candidate
            }
        }
        return (PMC_DEFAULT_MAX * magnitude).coerceAtLeast(PMC_DEFAULT_STEP)
    }

    /**
     * Computes the vertical pixel coordinate of the `y = 0` baseline for the PMC CTL area fill,
     * clamped strictly into `[topPad, topPad + plotH]` (`REQ-UI-2791.3`, `ATT-9357`).
     *
     * Returns `topPad + plotH` when `yMin >= 0f`, an interior coordinate when `yMin < 0f < yMax`,
     * and `topPad` when `yMax <= 0f`.
     */
    fun computePmcZeroBaselineY(
        yMin: Float,
        yMax: Float,
        topPad: Float,
        plotH: Float
    ): Float {
        val safePlotH = plotH.coerceAtLeast(1f)
        val yRange = (yMax - yMin).coerceAtLeast(1f)
        val zeroNorm = ((0f - yMin) / yRange).coerceIn(0f, 1f)
        return (topPad + safePlotH * (1f - zeroNorm)).coerceIn(topPad, topPad + safePlotH)
    }
}

