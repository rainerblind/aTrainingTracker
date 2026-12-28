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

package com.atrainingtracker.trainingtracker.ui.equipment

import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

internal const val WHEEL_CENTER_X_FRACTION = 0.5f
private const val START_X_FRACTION = 0.0f
private const val END_X_FRACTION = 1.0f
private const val MIN_Y_INTERVALS = 2
private const val MAX_Y_INTERVALS = 3
private const val SINGLE_VALUE_Y_PAD_MM = 10
private const val MIN_Y_PAD_MM = 2
private const val Y_PAD_FRACTION = 0.08f
private const val DEFAULT_MIN_CIRCUMFERENCE_MM = 2050
private const val DEFAULT_MAX_CIRCUMFERENCE_MM = 2150
private const val FALLBACK_Y_STEP_UNIT_MM = 500
private const val MULTI_YEAR_SPAN_DAYS = 365L
private const val MULTI_YEAR_DATE_PATTERN = "MMM yy"
private const val MIN_TICKS_FOR_MID_CHECK = 3

private val NICE_Y_STEPS_MM = intArrayOf(5, 10, 20, 25, 50, 100, 200, 250, 500)

internal data class WheelChartYAxisTick(
    val valueMm: Int,
    val label: String
)

internal data class WheelChartYAxisSpec(
    val minMm: Int,
    val maxMm: Int,
    val ticksAscending: List<WheelChartYAxisTick>
) {
    val ticksDescending: List<WheelChartYAxisTick>
        get() = ticksAscending.asReversed()
}

internal data class WheelChartXAxisTick(
    val fraction: Float,
    val label: String
)

internal data class WheelChartPlotData(
    val frontRecords: List<WheelCircumferenceRecord>,
    val rearRecords: List<WheelCircumferenceRecord>,
    val unspecifiedRecords: List<WheelCircumferenceRecord>,
    val minTimestampMs: Long,
    val maxTimestampMs: Long,
    val yAxisSpec: WheelChartYAxisSpec,
    val xAxisTicks: List<WheelChartXAxisTick>
)

internal data class NormalizedWheelPoint(
    val xFraction: Float,
    val yFraction: Float
)

internal fun mapTimestampToXFraction(
    timestampMs: Long,
    minTimestampMs: Long,
    maxTimestampMs: Long
): Float {
    val spanMs = maxTimestampMs - minTimestampMs
    return if (spanMs <= 0L) {
        WHEEL_CENTER_X_FRACTION
    } else {
        ((timestampMs - minTimestampMs).toDouble() / spanMs.toDouble())
            .toFloat()
            .coerceIn(START_X_FRACTION, END_X_FRACTION)
    }
}

internal fun mapCircumferenceToYFraction(
    circumferenceMm: Int,
    minMm: Int,
    maxMm: Int
): Float {
    val spanMm = maxMm - minMm
    return if (spanMm <= 0) {
        WHEEL_CENTER_X_FRACTION
    } else {
        ((circumferenceMm - minMm).toFloat() / spanMm.toFloat())
            .coerceIn(START_X_FRACTION, END_X_FRACTION)
    }
}

internal fun normalizeWheelSeriesPoints(
    records: List<WheelCircumferenceRecord>,
    plotData: WheelChartPlotData
): List<NormalizedWheelPoint> = records.map { record ->
    NormalizedWheelPoint(
        xFraction = mapTimestampToXFraction(
            timestampMs = record.timestampMs,
            minTimestampMs = plotData.minTimestampMs,
            maxTimestampMs = plotData.maxTimestampMs
        ),
        yFraction = mapCircumferenceToYFraction(
            circumferenceMm = record.circumferenceMm,
            minMm = plotData.yAxisSpec.minMm,
            maxMm = plotData.yAxisSpec.maxMm
        )
    )
}

internal fun computeWheelChartYAxisSpec(
    circumferencesMm: List<Int>,
    unitMm: String = "mm"
): WheelChartYAxisSpec {
    val dataMin = circumferencesMm.minOrNull() ?: DEFAULT_MIN_CIRCUMFERENCE_MM
    val dataMax = circumferencesMm.maxOrNull() ?: DEFAULT_MAX_CIRCUMFERENCE_MM
    val dataSpan = (dataMax - dataMin).coerceAtLeast(0)
    val paddedMin: Int
    val paddedMax: Int
    if (dataSpan == 0) {
        paddedMin = dataMin - SINGLE_VALUE_Y_PAD_MM
        paddedMax = dataMax + SINGLE_VALUE_Y_PAD_MM
    } else {
        val padMm = max(MIN_Y_PAD_MM, (dataSpan * Y_PAD_FRACTION).roundToInt())
        paddedMin = dataMin - padMm
        paddedMax = dataMax + padMm
    }

    val (minTick, maxTick, step) = resolveNiceYBounds(paddedMin, paddedMax)
    val ticks = mutableListOf<WheelChartYAxisTick>()
    var current = minTick
    while (current <= maxTick) {
        ticks.add(WheelChartYAxisTick(valueMm = current, label = "$current $unitMm"))
        current += step
    }
    return WheelChartYAxisSpec(minMm = minTick, maxMm = maxTick, ticksAscending = ticks)
}

private fun resolveNiceYBounds(paddedMin: Int, paddedMax: Int): Triple<Int, Int, Int> {
    for (candidateStep in NICE_Y_STEPS_MM) {
        val low = floorToStep(paddedMin, candidateStep)
        val high = ceilToStep(paddedMax, candidateStep)
        val intervals = (high - low) / candidateStep
        if (intervals in MIN_Y_INTERVALS..MAX_Y_INTERVALS) {
            return Triple(low, high, candidateStep)
        }
    }
    val rawSpan = (paddedMax - paddedMin).coerceAtLeast(1)
    val fallbackStep = max(
        FALLBACK_Y_STEP_UNIT_MM,
        ceilDiv(rawSpan, MAX_Y_INTERVALS * FALLBACK_Y_STEP_UNIT_MM) * FALLBACK_Y_STEP_UNIT_MM
    )
    val low = floorToStep(paddedMin, fallbackStep)
    val high = max(ceilToStep(paddedMax, fallbackStep), low + MIN_Y_INTERVALS * fallbackStep)
    return Triple(low, high, fallbackStep)
}

private fun floorToStep(value: Int, step: Int): Int = Math.floorDiv(value, step) * step

private fun ceilToStep(value: Int, step: Int): Int =
    Math.floorDiv(value + step - 1, step) * step

private fun ceilDiv(numerator: Int, denominator: Int): Int =
    (numerator + denominator - 1) / denominator

internal fun computeWheelChartXAxisTicks(
    minTimestampMs: Long,
    maxTimestampMs: Long,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<WheelChartXAxisTick> {
    val startDate = Instant.ofEpochMilli(minTimestampMs).atZone(zoneId).toLocalDate()
    val endDate = Instant.ofEpochMilli(maxTimestampMs).atZone(zoneId).toLocalDate()
    val spanDays = ChronoUnit.DAYS.between(startDate, endDate).coerceAtLeast(0L)
    val pattern = if (spanDays >= MULTI_YEAR_SPAN_DAYS) {
        MULTI_YEAR_DATE_PATTERN
    } else {
        DateTimeUtils.resolveDateRangePattern(locale)
    }
    val formatter = DateTimeFormatter.ofPattern(pattern, locale)
    val startLabel = startDate.format(formatter)
    val endLabel = endDate.format(formatter)
    return if (minTimestampMs >= maxTimestampMs || startDate == endDate || startLabel == endLabel) {
        listOf(WheelChartXAxisTick(WHEEL_CENTER_X_FRACTION, startLabel))
    } else {
        val midTimestampMs = minTimestampMs + (maxTimestampMs - minTimestampMs) / 2L
        val midLabel = Instant.ofEpochMilli(midTimestampMs).atZone(zoneId).toLocalDate().format(formatter)
        buildList {
            add(WheelChartXAxisTick(START_X_FRACTION, startLabel))
            if (midLabel != startLabel && midLabel != endLabel) {
                add(WheelChartXAxisTick(WHEEL_CENTER_X_FRACTION, midLabel))
            }
            add(WheelChartXAxisTick(END_X_FRACTION, endLabel))
        }
    }
}

internal fun buildWheelChartPlotData(
    historyRecords: List<WheelCircumferenceRecord>,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    unitMm: String = "mm"
): WheelChartPlotData {
    val frontRecords = historyRecords
        .filter { it.wheelPosition == WheelPosition.FRONT }
        .sortedBy { it.timestampMs }
    val rearRecords = historyRecords
        .filter { it.wheelPosition == WheelPosition.REAR }
        .sortedBy { it.timestampMs }
    val unspecifiedRecords = historyRecords
        .filter { it.wheelPosition == WheelPosition.UNSPECIFIED }
        .sortedBy { it.timestampMs }
    val minTimestampMs = historyRecords.minOf { it.timestampMs }
    val maxTimestampMs = historyRecords.maxOf { it.timestampMs }
    val yAxisSpec = computeWheelChartYAxisSpec(historyRecords.map { it.circumferenceMm }, unitMm = unitMm)
    val xAxisTicks = computeWheelChartXAxisTicks(minTimestampMs, maxTimestampMs, locale, zoneId)
    return WheelChartPlotData(
        frontRecords = frontRecords,
        rearRecords = rearRecords,
        unspecifiedRecords = unspecifiedRecords,
        minTimestampMs = minTimestampMs,
        maxTimestampMs = maxTimestampMs,
        yAxisSpec = yAxisSpec,
        xAxisTicks = xAxisTicks
    )
}

internal fun resolveVisibleXAxisTicks(
    ticks: List<WheelChartXAxisTick>,
    availableWidthPx: Float,
    minGapPx: Float,
    measureLabelWidthPx: (String) -> Float
): List<WheelChartXAxisTick> {
    if (ticks.size < MIN_TICKS_FOR_MID_CHECK || availableWidthPx <= 0f) return ticks
    val startTick = ticks.first()
    val midTick = ticks[1]
    val endTick = ticks.last()
    val startW = measureLabelWidthPx(startTick.label)
    val midW = measureLabelWidthPx(midTick.label)
    val endW = measureLabelWidthPx(endTick.label)
    val midLeft = availableWidthPx * WHEEL_CENTER_X_FRACTION - midW * WHEEL_CENTER_X_FRACTION
    val midRight = availableWidthPx * WHEEL_CENTER_X_FRACTION + midW * WHEEL_CENTER_X_FRACTION
    val fitsMid = startW + minGapPx <= midLeft && midRight + minGapPx <= availableWidthPx - endW
    return if (fitsMid) ticks else listOf(startTick, endTick)
}
