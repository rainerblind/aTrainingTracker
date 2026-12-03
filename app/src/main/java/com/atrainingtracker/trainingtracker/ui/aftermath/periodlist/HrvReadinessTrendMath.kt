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
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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
    val contextTags: String? = null
)

/**
 * Encapsulates the complete processed time series for a posture and isolated sensor modality
 * (`REQ-PER-033.1`, `REQ-PER-033.2`, `REQ-HRV-049.4`).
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
)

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
 * Pure Kotlin calculation engine for longitudinal HRV trend lines, rolling 7d averages,
 * 60d Smallest Worthwhile Change (SWC) normal corridors, and Rule 48 outlier-resilient Y-clamping
 * (`REQ-PER-033`, `TST-PER-041`).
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

    /**
     * Resolves all postures with valid readings and identifies the default posture
     * (the posture possessing the highest count of valid readings, defaulting to `SUPINE`).
     */
    fun resolveAvailablePostures(entries: List<HrvReadinessEntry>): Pair<HrvPosture, List<HrvPosture>> {
        val validEntries = entries.filter {
            (it.artifactRatePct == null || it.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT) &&
                it.rmssdMs != null &&
                it.lnRmssd != null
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

        // 1. Filter by active posture, artifact gate, and non-null HRV metrics
        val postureEntries = entries.filter {
            it.posture == activePosture &&
                (it.artifactRatePct == null || it.artifactRatePct <= MAX_VALID_ARTIFACT_RATE_PCT) &&
                it.rmssdMs != null && it.lnRmssd != null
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
                    contextTags = dayEntry?.contextTags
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
     * Computes immutable X-axis coordinate geometry mapping morning HRV points to `D` and
     * daily training-load bars to `D + 0.5` (`REQ-PER-033.3`, `REQ-PER-033.6`).
     */
    fun computeXAxisGeometry(
        points: List<HrvTrendPoint>,
        plotLeft: Float,
        plotWidth: Float,
        showTrainingLoad: Boolean,
        minBarWidthPx: Float = DEFAULT_MIN_BAR_WIDTH_PX,
        maxBarWidthPx: Float = DEFAULT_MAX_BAR_WIDTH_PX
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
        val rawPxPerDay = safePlotWidth / spanDays.toFloat()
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
            halfBarPx = barWidthPx * HALF_BAR_FACTOR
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
        halfBarPx: Float
    ): Pair<Float, Float> {
        if (!showTrainingLoad) return Pair(0f, 0f)
        val minLoadEpoch = points.firstOrNull { (it.trainingLoad ?: 0.0) > 0.0 }?.epochDay
        val maxLoadEpoch = points.lastOrNull { (it.trainingLoad ?: 0.0) > 0.0 }?.epochDay

        val leftCheckWidth = if (maxLoadEpoch != null) {
            (plotWidth - halfBarPx).coerceAtLeast(1f)
        } else {
            plotWidth
        }
        val rawLeftInset = if (minLoadEpoch != null) {
            val leftMarginFrac = ((minLoadEpoch + TRAINING_LOAD_HALF_DAY_OFFSET - domainMin) / spanDays)
                .coerceAtLeast(0.0)
            if (halfBarPx > leftCheckWidth * leftMarginFrac) halfBarPx else 0f
        } else {
            0f
        }
        val rawRightInset = if (maxLoadEpoch != null) {
            val rightMarginFrac = ((domainMax - (maxLoadEpoch + TRAINING_LOAD_HALF_DAY_OFFSET)) / spanDays)
                .coerceAtLeast(0.0)
            if (halfBarPx > (plotWidth - rawLeftInset) * rightMarginFrac) halfBarPx else 0f
        } else {
            0f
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
