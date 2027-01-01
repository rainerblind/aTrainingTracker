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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Metric display mode for longitudinal HRV trend evaluation (`REQ-PER-033.2`).
 */
enum class HrvTrendMetricMode {
    LN_RMSSD,
    RMSSD
}

/**
 * Single plotted day in the longitudinal HRV trend series (`REQ-PER-033.2`).
 *
 * @property dateIso Calendar date in `YYYY-MM-DD` format.
 * @property timestampMs Timestamp epoch milliseconds of the measurement.
 * @property rawValue Metric value for this day (`ln(rMSSD)` or `rMSSD ms`).
 * @property mu7d 7-day rolling average of daily values (`null` if < 3 readings in `[D-6, D]`).
 * @property swcLower Lower 60-day Smallest Worthwhile Change boundary (`null` if < 14 readings in `[D-59, D]`).
 * @property swcUpper Upper 60-day Smallest Worthwhile Change boundary (`null` if < 14 readings in `[D-59, D]`).
 * @property status Autonomic readiness classification on this day.
 * @property trainingLoad Daily training load (TSS/ATL) for this day, if available.
 * @property restingHrBpm Morning resting heart rate in bpm for this day, if recorded (`REQ-HRV-057`).
 */
data class HrvTrendPoint(
    val dateIso: String,
    val timestampMs: Long,
    val rawValue: Double?,
    val mu7d: Double?,
    val swcLower: Double?,
    val swcUpper: Double?,
    val status: ReadinessStatus,
    val trainingLoad: Double? = null,
    val epochDay: Long = try { LocalDate.parse(dateIso).toEpochDay() } catch (_: Exception) { 0L },
    val notes: String? = null,
    val contextTags: String? = null,
    val restingHrBpm: Int? = null
)

/**
 * Encapsulates the complete processed time series for a posture and isolated sensor modality
 * (`REQ-PER-033.1`, `REQ-PER-033.2`, `REQ-HRV-049.4`, `REQ-HRV-057`).
 */
data class HrvTrendSeries(
    val posture: HrvPosture,
    val metricMode: HrvTrendMetricMode,
    val points: List<HrvTrendPoint>,
    val availablePostures: List<HrvPosture>,
    val yMin: Double,
    val yMax: Double,
    val maxTrainingLoad: Double,
    val sensorModality: HrvSensorModality = HrvSensorModality.ECG,
    val availableModalities: List<HrvSensorModality> = listOf(sensorModality),
    val seriesByModality: Map<HrvSensorModality, HrvTrendSeries> = emptyMap()
) {
    /** True when at least one plotted day carries a positive morning resting HR (`REQ-HRV-057`). */
    val hasRestingHr: Boolean
        get() = points.any { (it.restingHrBpm ?: 0) > 0 }
}

/**
 * Immutable X-axis coordinate geometry for `HrvReadinessTrendCanvas` (`REQ-PER-033.3`, `REQ-PER-033.6`).
 *
 * Maps morning HRV measurements to integer calendar epoch days (`D`) and daily training-load bars
 * to the physiologically chronological half-day offset (`D + 0.5`, centered between Day `D` morning
 * HRV and Day `D + 1` morning HRV). When [showTrainingLoad] is active and the final plotted day
 * carries training load, reserves trailing domain and pixel clearance so the rightmost bar at
 * `D_last + 0.5` never clips outside `[plotLeft, plotLeft + plotWidth]`.
 */
data class HrvTrendXAxisGeometry(
    val plotLeft: Float,
    val plotWidth: Float,
    val innerLeft: Float,
    val innerWidth: Float,
    val domainMinEpoch: Double,
    val domainMaxEpoch: Double,
    val barWidthPx: Float,
    val showTrainingLoad: Boolean
) {
    val plotRight: Float get() = plotLeft + plotWidth
    val domainSpanDays: Double get() = (domainMaxEpoch - domainMinEpoch).coerceAtLeast(1.0)

    /** Maps any continuous calendar epoch coordinate (e.g. `D` or `D + 0.5`) to canvas X pixels. */
    fun epochToX(epochCoord: Double): Float {
        val frac = ((epochCoord - domainMinEpoch) / domainSpanDays).toFloat()
        return innerLeft + innerWidth * frac
    }

    /** Canvas X coordinate for Day [epochDay]'s morning HRV measurement (`x = D`). */
    fun hrvPointX(epochDay: Long): Float = epochToX(epochDay.toDouble())

    /** Canvas X center coordinate for Day [epochDay]'s training-load bar (`x = D + 0.5`). */
    fun trainingLoadCenterX(epochDay: Long): Float =
        epochToX(epochDay.toDouble() + HrvReadinessTrendMath.TRAINING_LOAD_HALF_DAY_OFFSET)

    /** Left pixel boundary of Day [epochDay]'s training-load bar. */
    fun trainingLoadBarLeftX(epochDay: Long): Float =
        trainingLoadCenterX(epochDay) - barWidthPx * HrvReadinessTrendMath.HALF_BAR_FACTOR

    /** Right pixel boundary of Day [epochDay]'s training-load bar. */
    fun trainingLoadBarRightX(epochDay: Long): Float =
        trainingLoadCenterX(epochDay) + barWidthPx * HrvReadinessTrendMath.HALF_BAR_FACTOR

    /** Inverse mapping from canvas X pixels to continuous calendar epoch coordinate. */
    fun xToEpoch(x: Float): Double {
        val clampedX = x.coerceIn(innerLeft, innerLeft + innerWidth)
        val frac = if (innerWidth > 0f) ((clampedX - innerLeft) / innerWidth).toDouble() else 0.0
        return domainMinEpoch + frac * domainSpanDays
    }
}

/**
 * Single Y-axis tick value and locale-formatted label (`REQ-PER-033.6`).
 */
data class HrvTrendYAxisTick(
    val value: Double,
    val label: String
)

/**
 * Pixel-clamped Saturday–Sunday weekend background shading span aligned to [HrvTrendXAxisGeometry]
 * (`REQ-HRV-057`, `ATT-10072`).
 *
 * @property startEpochDay Epoch day of Saturday (`00:00`) beginning the weekend.
 * @property endEpochDay Epoch day of Monday (`00:00`, i.e., `startEpochDay + 2`) ending the weekend.
 * @property leftX Left canvas X coordinate clamped strictly within `[plotLeft, plotRight]`.
 * @property rightX Right canvas X coordinate clamped strictly within `[plotLeft, plotRight]`.
 */
data class HrvWeekendBand(
    val startEpochDay: Long,
    val endEpochDay: Long,
    val leftX: Float,
    val rightX: Float
)

private const val DAYS_PER_WEEK = 7L
private const val WEEKEND_SPAN_DAYS = 2L

/**
 * Computes all Saturday–Sunday (`[Sat, Mon)`) weekend shading bands overlapping the chart's
 * active domain `(domainMinEpoch, domainMaxEpoch)`, mapped via [HrvTrendXAxisGeometry.epochToX]
 * and clamped strictly to `[plotLeft, plotRight]` (`REQ-HRV-057`, `ATT-10072`).
 */
internal fun computeHrvWeekendBands(geometry: HrvTrendXAxisGeometry): List<HrvWeekendBand> {
    if (geometry.plotWidth <= 0f || geometry.innerWidth <= 0f || geometry.domainMaxEpoch <= geometry.domainMinEpoch) {
        return emptyList()
    }
    val domainStartDay = floor(geometry.domainMinEpoch).toLong()
    val startDow = LocalDate.ofEpochDay(domainStartDay).dayOfWeek
    val firstSaturday = if (startDow == DayOfWeek.SUNDAY) {
        domainStartDay - 1L
    } else {
        domainStartDay + (DayOfWeek.SATURDAY.value - startDow.value).toLong()
    }

    val bands = mutableListOf<HrvWeekendBand>()
    var saturday = firstSaturday
    while (saturday.toDouble() < geometry.domainMaxEpoch) {
        val monday = saturday + WEEKEND_SPAN_DAYS
        if (monday.toDouble() > geometry.domainMinEpoch) {
            val leftX = geometry.epochToX(saturday.toDouble()).coerceIn(geometry.plotLeft, geometry.plotRight)
            val rightX = geometry.epochToX(monday.toDouble()).coerceIn(geometry.plotLeft, geometry.plotRight)
            if (rightX > leftX) {
                bands.add(
                    HrvWeekendBand(
                        startEpochDay = saturday,
                        endEpochDay = monday,
                        leftX = leftX,
                        rightX = rightX
                    )
                )
            }
        }
        saturday += DAYS_PER_WEEK
    }
    return bands
}

/**
 * Nice-step Y-axis specification enclosing `[series.yMin, series.yMax]` with strictly unique
 * locale-formatted tick labels (`REQ-PER-033.6`).
 */
data class HrvTrendYAxisSpec(
    val yMin: Double,
    val yMax: Double,
    val step: Double,
    val decimalPlaces: Int,
    val ticks: List<HrvTrendYAxisTick>
)

/**
 * Pure Kotlin calculation engine for longitudinal HRV trend lines, rolling 7d averages,
 * 60d Smallest Worthwhile Change (SWC) normal corridors, nice-step Y-axis scaling, and
 * Rule 48 outlier-resilient Y-clamping (`REQ-PER-033`, `TST-PER-041`).
 */
object HrvReadinessTrendMath {

    const val MIN_7D_DAYS = HrvReadinessCalculator.MIN_7D_DAYS
    const val MIN_60D_DAYS = HrvReadinessCalculator.MIN_60D_DAYS
    const val MAX_VALID_ARTIFACT_RATE_PCT = HrvReadinessCalculator.MAX_VALID_ARTIFACT_RATE_PCT
    const val TRAINING_LOAD_HALF_DAY_OFFSET = 0.5
    internal const val HALF_BAR_FACTOR = 0.5f

    private const val SINGLE_DAY_WITH_LOAD_START_OFFSET = 0.25
    private const val SINGLE_DAY_WITH_LOAD_END_OFFSET = 0.75
    private const val SINGLE_DAY_CENTER_OFFSET = 0.5
    private const val TRAINING_LOAD_BAR_WIDTH_RATIO = 0.55f
    private const val DEFAULT_MIN_BAR_WIDTH_PX = 3f
    private const val DEFAULT_MAX_BAR_WIDTH_PX = 14f
    private const val DEFAULT_HORIZONTAL_PLOT_PADDING_PX = 12f
    private const val SPARSE_POINT_THRESHOLD = 3
    private const val SPARSE_HORIZONTAL_PADDING_FRACTION = 0.08f
    private const val MAX_HORIZONTAL_PADDING_FRACTION = 0.15f

    private const val Y_AXIS_NARROW_LN_SPAN_THRESHOLD = 0.4
    private const val Y_AXIS_MIN_SPAN_LN = 0.04
    private const val Y_AXIS_MIN_SPAN_RMSSD = 1.0
    private const val Y_AXIS_MAX_INTERVALS = 5
    private const val Y_AXIS_TICK_EPSILON = 1e-9
    private const val Y_AXIS_STEP_MATCH_EPSILON = 1e-6
    private const val Y_AXIS_ZERO_EPSILON = 1e-12
    private const val Y_AXIS_MAX_DECIMALS = 3
    private const val TEN = 10.0
    private val Y_AXIS_LN_CANDIDATE_STEPS = doubleArrayOf(0.01, 0.02, 0.05, 0.1, 0.2, 0.25, 0.5, 1.0, 2.0, 5.0)
    private val Y_AXIS_RMSSD_CANDIDATE_STEPS = doubleArrayOf(
        0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 200.0, 500.0
    )
    private val Y_AXIS_RHR_CANDIDATE_STEPS = doubleArrayOf(1.0, 2.0, 5.0, 10.0, 20.0, 25.0, 50.0)
    private val DYNAMIC_STEP_MULTIPLIERS = doubleArrayOf(1.0, 2.0, 5.0, 10.0)
    private const val RHR_IQR_MIN_SAMPLE_COUNT = 4
    private const val RHR_IQR_MIN_BPM = 4.0
    private const val RHR_IQR_FENCE_FACTOR = 1.5
    private const val RHR_MIN_SPAN_BPM = 4.0
    private const val RHR_HALF_SPAN_FACTOR = 0.5
    private const val RHR_MIN_PAD_BPM = 1.0
    private const val RHR_SPAN_PAD_FRACTION = 0.12
    private const val RHR_QUARTILE_DIVISOR = 4
    private const val RHR_UPPER_QUARTILE_NUMERATOR = 3

    private fun HrvReadinessEntry.hasValidHrvMetrics(): Boolean =
        rmssdMs != null && rmssdMs > 0.0 && rmssdMs.isFinite() && lnRmssd != null && lnRmssd.isFinite()

    /**
     * Resolves all postures with valid readings and identifies the default posture
     * (the posture possessing the highest count of valid readings, defaulting to `SUPINE`).
     */
    fun resolveAvailablePostures(entries: List<HrvReadinessEntry>): Pair<HrvPosture, List<HrvPosture>> {
        val validEntries = entries.filter {
            (it.artifactRatePct == null || it.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT) &&
                it.hasValidHrvMetrics()
        }
        val countsByPosture = validEntries.groupBy { it.posture }
            .mapValues { it.value.size }

        val available = countsByPosture.keys.sortedBy { it.name }
        val defaultPosture = countsByPosture.maxByOrNull { it.value }?.key ?: HrvPosture.SUPINE
        return Pair(defaultPosture, available)
    }

    /**
     * Computes the processed [HrvTrendSeries] for the given [selectedPosture], [metricMode],
     * and isolated [selectedModality] (`REQ-PER-033`, `REQ-HRV-049.4`).
     *
     * Strictly isolates ECG chest-strap and optical PPI readings into separate cohorts so systematic
     * PPG-vs-ECG offsets never contaminate 7-day rolling averages or 60-day SWC baselines. When an
     * athlete has only optical PPI entries for the active posture, defaults automatically to
     * [HrvSensorModality.OPTICAL_PPI] so the chart is never empty.
     */
    fun calculateTrendSeries(
        entries: List<HrvReadinessEntry>,
        selectedPosture: HrvPosture,
        metricMode: HrvTrendMetricMode = HrvTrendMetricMode.LN_RMSSD,
        dailyTrainingLoads: Map<String, Double> = emptyMap(),
        selectedModality: HrvSensorModality? = null
    ): HrvTrendSeries {
        val (defaultPosture, availablePostures) = resolveAvailablePostures(entries)
        val activePosture = if (availablePostures.contains(selectedPosture)) {
            selectedPosture
        } else {
            availablePostures.firstOrNull() ?: defaultPosture
        }

        // 1. Filter by active posture, artifact gate, and valid positive finite HRV metrics
        val postureEntries = entries.filter {
            it.posture == activePosture &&
                (it.artifactRatePct == null || it.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT) &&
                it.hasValidHrvMetrics()
        }

        val countsByModality = postureEntries.groupBy { it.sensorModality }.mapValues { it.value.size }
        val availableModalities = listOf(HrvSensorModality.ECG, HrvSensorModality.OPTICAL_PPI)
            .filter { (countsByModality[it] ?: 0) > 0 }
        val defaultModality = when {
            availableModalities.isEmpty() -> HrvSensorModality.ECG
            availableModalities.size == 1 -> availableModalities.first()
            else -> countsByModality.maxWithOrNull(
                compareBy<Map.Entry<HrvSensorModality, Int>> { it.value }
                    .thenBy { if (it.key == HrvSensorModality.ECG) 1 else 0 }
            )?.key ?: HrvSensorModality.ECG
        }
        val activeModality = if (selectedModality != null && availableModalities.contains(selectedModality)) {
            selectedModality
        } else {
            defaultModality
        }

        val seriesByModality = LinkedHashMap<HrvSensorModality, HrvTrendSeries>()
        for (modality in availableModalities) {
            seriesByModality[modality] = computeSingleModalitySeries(
                cohortEntries = postureEntries.filter { it.sensorModality == modality },
                activePosture = activePosture,
                availablePostures = availablePostures,
                metricMode = metricMode,
                dailyTrainingLoads = dailyTrainingLoads,
                modality = modality,
                availableModalities = availableModalities
            )
        }

        val primary = seriesByModality[activeModality] ?: computeSingleModalitySeries(
            cohortEntries = emptyList(),
            activePosture = activePosture,
            availablePostures = availablePostures,
            metricMode = metricMode,
            dailyTrainingLoads = dailyTrainingLoads,
            modality = activeModality,
            availableModalities = availableModalities
        )

        return primary.copy(seriesByModality = seriesByModality)
    }

    private fun computeSingleModalitySeries(
        cohortEntries: List<HrvReadinessEntry>,
        activePosture: HrvPosture,
        availablePostures: List<HrvPosture>,
        metricMode: HrvTrendMetricMode,
        dailyTrainingLoads: Map<String, Double>,
        modality: HrvSensorModality,
        availableModalities: List<HrvSensorModality>
    ): HrvTrendSeries {
        // 2. Daily deduplication: group by dateIso and pick primary
        val dailyMap = mutableMapOf<String, HrvReadinessEntry>()
        for ((date, dayEntries) in cohortEntries.groupBy { it.dateIso }) {
            val primary = dayEntries.sortedWith(
                compareByDescending<HrvReadinessEntry> { it.isPrimaryForDay }
                    .thenBy { it.timestampMs }
            ).first()
            dailyMap[date] = primary
        }

        val sortedHrvDates = dailyMap.keys.sorted()
        if (sortedHrvDates.isEmpty()) {
            return HrvTrendSeries(
                posture = activePosture,
                metricMode = metricMode,
                points = emptyList(),
                availablePostures = availablePostures,
                yMin = 0.0,
                yMax = 1.0,
                maxTrainingLoad = 0.0,
                sensorModality = modality,
                availableModalities = availableModalities
            )
        }

        val minHrvDate = sortedHrvDates.first()
        val maxHrvDate = sortedHrvDates.last()

        val allCandidateDates = (dailyMap.keys + dailyTrainingLoads.keys.filter {
            it in minHrvDate..maxHrvDate
        }).toSortedSet().toList()

        // 3. Compute rolling 7d average and 60d SWC corridor per day
        val points = mutableListOf<HrvTrendPoint>()
        var maxLoad = 0.0

        for (dateStr in allCandidateDates) {
            val targetDate = try {
                LocalDate.parse(dateStr)
            } catch (_: Exception) {
                continue
            }
            val dMinus6 = targetDate.minusDays(6)
            val dMinus59 = targetDate.minusDays(59)

            val window7dValues = mutableListOf<Double>()
            val window60dValues = mutableListOf<Double>()

            for ((dStr, entry) in dailyMap) {
                val d = try {
                    LocalDate.parse(dStr)
                } catch (_: Exception) {
                    continue
                }
                if (!d.isAfter(targetDate)) {
                    val value = (if (metricMode == HrvTrendMetricMode.LN_RMSSD) entry.lnRmssd else entry.rmssdMs) ?: 0.0
                    if (!d.isBefore(dMinus6)) {
                        window7dValues.add(value)
                    }
                    if (!d.isBefore(dMinus59)) {
                        window60dValues.add(value)
                    }
                }
            }

            val n7d = window7dValues.size
            val n60d = window60dValues.size

            val mu7d = if (n7d >= MIN_7D_DAYS) window7dValues.average() else null

            val swcLower: Double?
            val swcUpper: Double?
            val status: ReadinessStatus

            if (n60d >= MIN_60D_DAYS) {
                val mean60 = window60dValues.average()
                val sumSq = window60dValues.sumOf { (it - mean60) * (it - mean60) }
                val sampleSd = sqrt(sumSq / (n60d - 1))
                val swc = 0.5 * sampleSd
                val low = mean60 - swc
                val up = mean60 + swc
                swcLower = low
                swcUpper = up

                status = if (mu7d != null) {
                    when {
                        mu7d < low -> ReadinessStatus.FATIGUED_LOW
                        mu7d > up -> ReadinessStatus.ABOVE_NORMAL
                        else -> ReadinessStatus.OPTIMAL
                    }
                } else {
                    ReadinessStatus.CALIBRATING
                }
            } else {
                swcLower = null
                swcUpper = null
                status = ReadinessStatus.CALIBRATING
            }

            val dayEntry = dailyMap[dateStr]
            val rawVal = dayEntry?.let {
                if (metricMode == HrvTrendMetricMode.LN_RMSSD) it.lnRmssd else it.rmssdMs
            }
            val timestampMs = dayEntry?.timestampMs
                ?: (targetDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())

            val load = dailyTrainingLoads[dateStr]
            if (load != null && load > maxLoad) {
                maxLoad = load
            }

            points.add(
                HrvTrendPoint(
                    dateIso = dateStr,
                    timestampMs = timestampMs,
                    rawValue = rawVal,
                    mu7d = mu7d,
                    swcLower = swcLower,
                    swcUpper = swcUpper,
                    status = status,
                    trainingLoad = load,
                    epochDay = targetDate.toEpochDay(),
                    notes = dayEntry?.notes,
                    contextTags = dayEntry?.contextTags,
                    restingHrBpm = dayEntry?.restingHrBpm?.takeIf { it > 0 }
                )
            )
        }

        // 4. Calculate outlier-resilient Y-axis domain clamping (Rule 48 / ATT-4287)
        val (yMin, yMax) = computeOutlierResilientYDomain(points, metricMode)

        return HrvTrendSeries(
            posture = activePosture,
            metricMode = metricMode,
            points = points,
            availablePostures = availablePostures,
            yMin = yMin,
            yMax = yMax,
            maxTrainingLoad = maxLoad,
            sensorModality = modality,
            availableModalities = availableModalities
        )
    }

    /**
     * Evaluates outlier-resilient Y-axis bounds (Rule 48 — `ATT-4287`).
     * Clamps extreme anomalous readings using IQR when N >= 4, ensuring the 60-day SWC corridor
     * and rolling trend line utilize the vertical canvas height optimally.
     */
    fun computeOutlierResilientYDomain(
        points: List<HrvTrendPoint>,
        metricMode: HrvTrendMetricMode
    ): Pair<Double, Double> {
        val rawValues = points.mapNotNull { it.rawValue }.sorted()
        if (rawValues.isEmpty()) {
            return if (metricMode == HrvTrendMetricMode.LN_RMSSD) Pair(2.0, 5.0) else Pair(10.0, 100.0)
        }

        val allValues = mutableListOf<Double>()
        allValues.addAll(rawValues)
        points.forEach { p ->
            p.mu7d?.let { allValues.add(it) }
            p.swcLower?.let { allValues.add(it) }
            p.swcUpper?.let { allValues.add(it) }
        }

        val minVal: Double
        val maxVal: Double

        if (rawValues.size >= 4) {
            val q1 = rawValues[rawValues.size / 4]
            val q3 = rawValues[(rawValues.size * 3) / 4]
            val iqr = (q3 - q1).coerceAtLeast(if (metricMode == HrvTrendMetricMode.LN_RMSSD) 0.1 else 5.0)
            val lowerFence = q1 - 1.5 * iqr
            val upperFence = q3 + 1.5 * iqr

            val boundedValues = allValues.filter { it in lowerFence..upperFence }
            minVal = (boundedValues.minOrNull() ?: rawValues.first()).coerceAtLeast(0.0)
            maxVal = (boundedValues.maxOrNull() ?: rawValues.last()).coerceAtLeast(minVal + 0.1)
        } else {
            minVal = (allValues.minOrNull() ?: 0.0).coerceAtLeast(0.0)
            maxVal = (allValues.maxOrNull() ?: (minVal + 1.0)).coerceAtLeast(minVal + 0.1)
        }

        val span = (maxVal - minVal).coerceAtLeast(if (metricMode == HrvTrendMetricMode.LN_RMSSD) 0.5 else 15.0)
        val pad = span * 0.12
        return Pair(max(0.0, minVal - pad), maxVal + pad)
    }

    /**
     * Computes clean nice-step Y-axis ticks and bounds enclosing `[rawMin, rawMax]` (`REQ-PER-033.6`).
     *
     * Uses 2 decimal places when `ln(rMSSD)` spans `< 0.4` (or whenever the chosen nice step has
     * hundredths such as `0.05` / `0.25`) and enforces a hard uniqueness post-condition so duplicate
     * formatted tick labels never occur across narrow or wide spans in any locale.
     */
    fun computeYAxisSpec(
        rawMin: Double,
        rawMax: Double,
        metricMode: HrvTrendMetricMode,
        locale: Locale = Locale.getDefault()
    ): HrvTrendYAxisSpec {
        val minAllowedSpan = if (metricMode == HrvTrendMetricMode.LN_RMSSD) {
            Y_AXIS_MIN_SPAN_LN
        } else {
            Y_AXIS_MIN_SPAN_RMSSD
        }
        val safeMin = min(rawMin, rawMax).coerceAtLeast(0.0)
        val safeMax = max(rawMin, rawMax).coerceAtLeast(safeMin + minAllowedSpan)
        val rawSpan = safeMax - safeMin

        val (step, minIndex, maxIndex) = resolveNiceYAxisStep(safeMin, safeMax, metricMode)
        val tickValues = (minIndex..maxIndex).map { idx ->
            val rawTick = idx * step
            if (abs(rawTick) < Y_AXIS_ZERO_EPSILON) 0.0 else rawTick
        }

        val decimals = resolveUniqueYAxisDecimals(
            tickValues = tickValues,
            step = step,
            rawSpan = rawSpan,
            metricMode = metricMode,
            locale = locale
        )
        val formatPattern = "%.${decimals}f"
        val ticks = tickValues.map { value ->
            HrvTrendYAxisTick(
                value = value,
                label = String.format(locale, formatPattern, value)
            )
        }

        return HrvTrendYAxisSpec(
            yMin = tickValues.first(),
            yMax = tickValues.last(),
            step = step,
            decimalPlaces = decimals,
            ticks = ticks
        )
    }

    /**
     * Computes an outlier-resilient secondary right-hand Y-axis specification for Morning Resting HR
     * (`restingHrBpm`) with strictly unique integer `bpm` ticks (`REQ-HRV-057`, `ATT-9910`, Rule 48).
     *
     * Returns `null` when [points] contains no positive `restingHrBpm` values.
     */
    fun computeRhrYAxisSpec(
        points: List<HrvTrendPoint>,
        locale: Locale = Locale.getDefault()
    ): HrvTrendYAxisSpec? {
        val rhrValues = points
            .mapNotNull { it.restingHrBpm?.takeIf { bpm -> bpm > 0 }?.toDouble() }
            .sorted()
        if (rhrValues.isEmpty()) return null

        val (rawMin, rawMax) = computeOutlierResilientRhrBounds(rhrValues)
        val rawSpan = rawMax - rawMin
        val paddedMin: Double
        val paddedMax: Double
        if (rawSpan < RHR_MIN_SPAN_BPM) {
            val mid = (rawMin + rawMax) * RHR_HALF_SPAN_FACTOR
            val halfMinSpan = RHR_MIN_SPAN_BPM * RHR_HALF_SPAN_FACTOR
            paddedMin = max(0.0, mid - halfMinSpan)
            paddedMax = max(paddedMin + RHR_MIN_SPAN_BPM, mid + halfMinSpan)
        } else {
            val pad = max(RHR_MIN_PAD_BPM, rawSpan * RHR_SPAN_PAD_FRACTION)
            paddedMin = max(0.0, rawMin - pad)
            paddedMax = rawMax + pad
        }

        val (step, minIndex, maxIndex) = resolveNiceIntegerRhrStep(paddedMin, paddedMax)
        val ticks = (minIndex..maxIndex).map { idx ->
            val intTick = round(idx * step).toInt()
            HrvTrendYAxisTick(
                value = intTick.toDouble(),
                label = String.format(locale, "%d", intTick)
            )
        }

        return HrvTrendYAxisSpec(
            yMin = ticks.first().value,
            yMax = ticks.last().value,
            step = step,
            decimalPlaces = 0,
            ticks = ticks
        )
    }

    private fun computeOutlierResilientRhrBounds(sortedRhr: List<Double>): Pair<Double, Double> {
        if (sortedRhr.size < RHR_IQR_MIN_SAMPLE_COUNT) {
            return Pair(sortedRhr.first().coerceAtLeast(0.0), sortedRhr.last().coerceAtLeast(0.0))
        }
        val q1 = sortedRhr[sortedRhr.size / RHR_QUARTILE_DIVISOR]
        val q3 = sortedRhr[(sortedRhr.size * RHR_UPPER_QUARTILE_NUMERATOR) / RHR_QUARTILE_DIVISOR]
        val iqr = (q3 - q1).coerceAtLeast(RHR_IQR_MIN_BPM)
        val lowerFence = q1 - RHR_IQR_FENCE_FACTOR * iqr
        val upperFence = q3 + RHR_IQR_FENCE_FACTOR * iqr
        val bounded = sortedRhr.filter { it in lowerFence..upperFence }
        val minVal = (bounded.minOrNull() ?: sortedRhr.first()).coerceAtLeast(0.0)
        val maxVal = (bounded.maxOrNull() ?: sortedRhr.last()).coerceAtLeast(minVal)
        return Pair(minVal, maxVal)
    }

    private fun resolveNiceIntegerRhrStep(
        safeMin: Double,
        safeMax: Double
    ): Triple<Double, Int, Int> {
        val roughStep = ((safeMax - safeMin) / Y_AXIS_MAX_INTERVALS.toDouble()).coerceAtLeast(1.0)
        val magnitude = TEN.pow(floor(log10(roughStep)))
        val dynamicCandidates = DYNAMIC_STEP_MULTIPLIERS.map { max(1.0, round(it * magnitude)) }
        val allCandidates = (Y_AXIS_RHR_CANDIDATE_STEPS.asList() + dynamicCandidates).distinct().sorted()

        val chosen = allCandidates.firstNotNullOfOrNull { step ->
            val minIdx = floor(safeMin / step + Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(0)
            val maxIdx = ceil(safeMax / step - Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(minIdx + 1)
            if (maxIdx - minIdx <= Y_AXIS_MAX_INTERVALS) Triple(step, minIdx, maxIdx) else null
        }

        val fallbackStep = max(1.0, round(TEN * magnitude))
        return chosen ?: Triple(
            fallbackStep,
            floor(safeMin / fallbackStep + Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(0),
            ceil(safeMax / fallbackStep - Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(1)
        )
    }

    private fun resolveNiceYAxisStep(
        safeMin: Double,
        safeMax: Double,
        metricMode: HrvTrendMetricMode
    ): Triple<Double, Int, Int> {
        val candidates = if (metricMode == HrvTrendMetricMode.LN_RMSSD) {
            Y_AXIS_LN_CANDIDATE_STEPS
        } else {
            Y_AXIS_RMSSD_CANDIDATE_STEPS
        }
        val roughStep = (safeMax - safeMin) / Y_AXIS_MAX_INTERVALS.toDouble()
        val magnitude = TEN.pow(floor(log10(roughStep.coerceAtLeast(Y_AXIS_TICK_EPSILON))))
        val dynamicCandidates = DYNAMIC_STEP_MULTIPLIERS.map { it * magnitude }
        val allCandidates = candidates.asList() + dynamicCandidates

        val chosen = allCandidates.firstNotNullOfOrNull { step ->
            val minIdx = floor(safeMin / step + Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(0)
            val maxIdx = ceil(safeMax / step - Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(minIdx + 1)
            if (maxIdx - minIdx <= Y_AXIS_MAX_INTERVALS) Triple(step, minIdx, maxIdx) else null
        }

        val fallbackStep = TEN * magnitude
        return chosen ?: Triple(
            fallbackStep,
            floor(safeMin / fallbackStep + Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(0),
            ceil(safeMax / fallbackStep - Y_AXIS_TICK_EPSILON).toInt().coerceAtLeast(1)
        )
    }

    private fun resolveUniqueYAxisDecimals(
        tickValues: List<Double>,
        step: Double,
        rawSpan: Double,
        metricMode: HrvTrendMetricMode,
        locale: Locale
    ): Int {
        val stepDecimals = when {
            abs(step - round(step)) < Y_AXIS_STEP_MATCH_EPSILON -> 0
            abs(step * TEN - round(step * TEN)) < Y_AXIS_STEP_MATCH_EPSILON -> 1
            else -> 2
        }
        val modeMinDecimals = when {
            metricMode == HrvTrendMetricMode.LN_RMSSD && rawSpan < Y_AXIS_NARROW_LN_SPAN_THRESHOLD -> 2
            metricMode == HrvTrendMetricMode.LN_RMSSD -> 1
            else -> 0
        }
        var decimals = max(stepDecimals, modeMinDecimals)
        while (decimals < Y_AXIS_MAX_DECIMALS) {
            val pattern = "%.${decimals}f"
            val labels = tickValues.map { String.format(locale, pattern, it) }
            if (labels.distinct().size == labels.size) {
                break
            }
            decimals++
        }
        return decimals
    }

    /**
     * Computes immutable X-axis coordinate geometry mapping morning HRV points to `D` and
     * daily training-load bars to `D + 0.5` (`REQ-PER-033.3`, `REQ-PER-033.6`).
     *
     * Applies subtle horizontal edge padding for multi-day series (boosted gently for sparse
     * 2–3 day windows) so first/last data points do not hug the left/right plot edges while
     * preserving exact half-day `D + 0.5` bar centering and trailing bar clearance.
     */
    fun computeXAxisGeometry(
        points: List<HrvTrendPoint>,
        plotLeft: Float,
        plotWidth: Float,
        showTrainingLoad: Boolean,
        minBarWidthPx: Float = DEFAULT_MIN_BAR_WIDTH_PX,
        maxBarWidthPx: Float = DEFAULT_MAX_BAR_WIDTH_PX,
        horizontalPlotPaddingPx: Float = DEFAULT_HORIZONTAL_PLOT_PADDING_PX
    ): HrvTrendXAxisGeometry {
        val safePlotWidth = plotWidth.coerceAtLeast(1f)
        if (points.isEmpty()) {
            return HrvTrendXAxisGeometry(
                plotLeft = plotLeft,
                plotWidth = safePlotWidth,
                innerLeft = plotLeft,
                innerWidth = safePlotWidth,
                domainMinEpoch = 0.0,
                domainMaxEpoch = 1.0,
                barWidthPx = minBarWidthPx.coerceAtMost(safePlotWidth),
                showTrainingLoad = showTrainingLoad
            )
        }

        val (domainMin, domainMax) = resolveXAxisDomainBounds(points, showTrainingLoad)
        val spanDays = (domainMax - domainMin).coerceAtLeast(1.0)
        val baseEdgeInset = computeBaseHorizontalEdgeInset(
            points = points,
            plotWidth = safePlotWidth,
            horizontalPlotPaddingPx = horizontalPlotPaddingPx
        )
        val effectiveBaseWidth = (safePlotWidth - 2f * baseEdgeInset).coerceAtLeast(1f)
        val rawPxPerDay = effectiveBaseWidth / spanDays.toFloat()
        val effectiveMinBarW = minBarWidthPx.coerceAtMost(safePlotWidth)
        val effectiveMaxBarW = maxBarWidthPx.coerceAtLeast(effectiveMinBarW).coerceAtMost(safePlotWidth)
        val barWidthPx = (rawPxPerDay * TRAINING_LOAD_BAR_WIDTH_RATIO)
            .coerceIn(effectiveMinBarW, effectiveMaxBarW)
        val (leftInset, rightInset) = computeLoadBarEdgeInsets(
            points = points,
            showTrainingLoad = showTrainingLoad,
            domainMin = domainMin,
            domainMax = domainMax,
            spanDays = spanDays,
            plotWidth = safePlotWidth,
            halfBarPx = barWidthPx * HALF_BAR_FACTOR,
            baseEdgeInset = baseEdgeInset
        )

        return HrvTrendXAxisGeometry(
            plotLeft = plotLeft,
            plotWidth = safePlotWidth,
            innerLeft = plotLeft + leftInset,
            innerWidth = (safePlotWidth - leftInset - rightInset).coerceAtLeast(1f),
            domainMinEpoch = domainMin,
            domainMaxEpoch = domainMax,
            barWidthPx = barWidthPx,
            showTrainingLoad = showTrainingLoad
        )
    }

    private fun computeBaseHorizontalEdgeInset(
        points: List<HrvTrendPoint>,
        plotWidth: Float,
        horizontalPlotPaddingPx: Float
    ): Float {
        val minEpoch = points.first().epochDay
        val maxEpoch = points.last().epochDay
        if (maxEpoch == minEpoch) {
            return 0f
        }
        val distinctDays = points.map { it.epochDay }.distinct().size
        val sparseInset = if (distinctDays <= SPARSE_POINT_THRESHOLD) {
            plotWidth * SPARSE_HORIZONTAL_PADDING_FRACTION
        } else {
            0f
        }
        return max(horizontalPlotPaddingPx.coerceAtLeast(0f), sparseInset)
            .coerceAtMost(plotWidth * MAX_HORIZONTAL_PADDING_FRACTION)
    }

    private fun resolveXAxisDomainBounds(
        points: List<HrvTrendPoint>,
        showTrainingLoad: Boolean
    ): Pair<Double, Double> {
        val minEpoch = points.first().epochDay
        val maxEpoch = points.last().epochDay
        val hasLoadOnLastDay = showTrainingLoad && (points.last().trainingLoad ?: 0.0) > 0.0

        return if (maxEpoch == minEpoch) {
            if (hasLoadOnLastDay) {
                Pair(
                    minEpoch.toDouble() - SINGLE_DAY_WITH_LOAD_START_OFFSET,
                    minEpoch.toDouble() + SINGLE_DAY_WITH_LOAD_END_OFFSET
                )
            } else {
                Pair(
                    minEpoch.toDouble() - SINGLE_DAY_CENTER_OFFSET,
                    minEpoch.toDouble() + SINGLE_DAY_CENTER_OFFSET
                )
            }
        } else {
            val endEpoch = if (hasLoadOnLastDay) maxEpoch.toDouble() + 1.0 else maxEpoch.toDouble()
            Pair(minEpoch.toDouble(), endEpoch)
        }
    }

    private fun computeLoadBarEdgeInsets(
        points: List<HrvTrendPoint>,
        showTrainingLoad: Boolean,
        domainMin: Double,
        domainMax: Double,
        spanDays: Double,
        plotWidth: Float,
        halfBarPx: Float,
        baseEdgeInset: Float = 0f
    ): Pair<Float, Float> {
        if (!showTrainingLoad) {
            val maxEach = ((plotWidth - 1f) * HALF_BAR_FACTOR).coerceAtLeast(0f)
            val clampedBase = baseEdgeInset.coerceAtMost(maxEach)
            return Pair(clampedBase, clampedBase)
        }
        val minLoadEpoch = points.firstOrNull { (it.trainingLoad ?: 0.0) > 0.0 }?.epochDay
        val maxLoadEpoch = points.lastOrNull { (it.trainingLoad ?: 0.0) > 0.0 }?.epochDay

        val provisionalRight = if (maxLoadEpoch != null) max(baseEdgeInset, halfBarPx) else baseEdgeInset
        val leftCheckWidth = (plotWidth - baseEdgeInset - provisionalRight).coerceAtLeast(1f)
        val rawLeftInset = if (minLoadEpoch != null) {
            val leftMarginFrac = ((minLoadEpoch + TRAINING_LOAD_HALF_DAY_OFFSET - domainMin) / spanDays)
                .coerceAtLeast(0.0)
            if (halfBarPx > baseEdgeInset + leftCheckWidth * leftMarginFrac) {
                max(baseEdgeInset, halfBarPx)
            } else {
                baseEdgeInset
            }
        } else {
            baseEdgeInset
        }
        val rightCheckWidth = (plotWidth - rawLeftInset - baseEdgeInset).coerceAtLeast(1f)
        val rawRightInset = if (maxLoadEpoch != null) {
            val rightMarginFrac = ((domainMax - (maxLoadEpoch + TRAINING_LOAD_HALF_DAY_OFFSET)) / spanDays)
                .coerceAtLeast(0.0)
            if (halfBarPx > baseEdgeInset + rightCheckWidth * rightMarginFrac) {
                max(baseEdgeInset, halfBarPx)
            } else {
                baseEdgeInset
            }
        } else {
            baseEdgeInset
        }

        val maxTotalInset = (plotWidth - 1f).coerceAtLeast(0f)
        val totalInset = rawLeftInset + rawRightInset
        val scale = if (totalInset > maxTotalInset && totalInset > 0f) maxTotalInset / totalInset else 1f
        return Pair(rawLeftInset * scale, rawRightInset * scale)
    }

    /**
     * Resolves the nearest [HrvTrendPoint] from a touch X coordinate within the chart canvas using
     * calendar epoch days and optional feature-aware hit-testing for half-day-offset training-load
     * bars (`REQ-PER-033.3`, `REQ-PER-033.4`, `REQ-PER-033.6`).
     */
    fun findNearestPoint(
        touchX: Float,
        leftPad: Float,
        plotW: Float,
        points: List<HrvTrendPoint>,
        showTrainingLoad: Boolean = false
    ): HrvTrendPoint? {
        if (points.isEmpty() || plotW <= 0f) return null
        val geometry = computeXAxisGeometry(
            points = points,
            plotLeft = leftPad,
            plotWidth = plotW,
            showTrainingLoad = showTrainingLoad
        )
        return findNearestPoint(touchX, geometry, points)
    }

    /**
     * Resolves the nearest [HrvTrendPoint] against a precomputed [HrvTrendXAxisGeometry].
     *
     * When [HrvTrendXAxisGeometry.showTrainingLoad] is active, evaluates distance against both
     * Day `D`'s morning HRV anchor (`D`, when present) and its training-load bar (`D + 0.5`, when
     * positive) so scrubbing over Day `D`'s training-load bar unambiguously resolves to Day `D`.
     */
    fun findNearestPoint(
        touchX: Float,
        geometry: HrvTrendXAxisGeometry,
        points: List<HrvTrendPoint>
    ): HrvTrendPoint? {
        if (points.isEmpty() || geometry.plotWidth <= 0f) return null
        val targetEpoch = geometry.xToEpoch(touchX)
        return points.minByOrNull { point ->
            distanceToPointEpoch(point, targetEpoch, geometry.showTrainingLoad)
        }
    }

    /**
     * Resolves the horizontal cursor anchor X for [point] within [geometry]: morning HRV anchor
     * (`D`) when morning HRV is present, or the half-day-offset training-load center (`D + 0.5`)
     * for workout-only days when training load is visible.
     */
    fun scrubCursorX(point: HrvTrendPoint, geometry: HrvTrendXAxisGeometry): Float {
        val useLoadAnchor = point.rawValue == null &&
            geometry.showTrainingLoad &&
            (point.trainingLoad ?: 0.0) > 0.0
        return if (useLoadAnchor) {
            geometry.trainingLoadCenterX(point.epochDay)
        } else {
            geometry.hrvPointX(point.epochDay)
        }
    }

    private fun distanceToPointEpoch(
        point: HrvTrendPoint,
        targetEpoch: Double,
        showTrainingLoad: Boolean
    ): Double {
        val hrvEpoch = point.epochDay.toDouble()
        val hasVisibleLoad = showTrainingLoad && (point.trainingLoad ?: 0.0) > 0.0
        return when {
            !hasVisibleLoad -> abs(hrvEpoch - targetEpoch)
            point.rawValue != null -> min(
                abs(hrvEpoch - targetEpoch),
                abs(hrvEpoch + TRAINING_LOAD_HALF_DAY_OFFSET - targetEpoch)
            )
            else -> abs(hrvEpoch + TRAINING_LOAD_HALF_DAY_OFFSET - targetEpoch)
        }
    }
}
