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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.ui.common.DateTimeUtils
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private const val CARD_CORNER_RADIUS_DP = 12
private const val INNER_CORNER_RADIUS_DP = 8
private const val CARD_PADDING_DP = 16
private const val CHART_SURFACE_PADDING_H_DP = 10
private const val CHART_SURFACE_PADDING_V_DP = 10
private const val PLOT_HEIGHT_DP = 132
private const val EMPTY_STATE_HEIGHT_DP = 120
private const val Y_AXIS_END_PADDING_DP = 8
private const val X_AXIS_TOP_SPACING_DP = 4
private const val X_AXIS_MIN_LABEL_GAP_DP = 8
private const val X_AXIS_TICK_MARK_LENGTH_DP = 3
private const val PLOT_HORIZONTAL_INSET_DP = 6
private const val GRID_STROKE_DP = 1
private const val SERIES_STROKE_DP = 3
private const val SERIES_DOT_RADIUS_DP = 4
private const val SINGLE_DOT_RADIUS_DP = 5
private const val LEGEND_DOT_SIZE_DP = 10
private const val LEGEND_DOT_SPACING_DP = 6
private const val LEGEND_ROW_SPACING_DP = 16
private const val LEGEND_VERTICAL_SPACING_DP = 4
private const val AXIS_LABEL_FONT_SP = 10
private const val AXIS_LABEL_LINE_HEIGHT_SP = 14
private const val CARD_BG_ALPHA = 0.5f
private const val EMPTY_BG_ALPHA = 0.6f
private const val GRID_LINE_ALPHA = 0.4f
private const val CENTER_X_FRACTION = 0.5f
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
private const val PREVIEW_DAY_MS = 86_400_000L
private const val PREVIEW_BASE_TS_MS = 1_762_000_000_000L
private const val PREVIEW_FRONT_MM_1 = 2138
private const val PREVIEW_FRONT_MM_2 = 2134
private const val PREVIEW_FRONT_MM_3 = 2129
private const val PREVIEW_FRONT_MM_4 = 2124
private const val PREVIEW_REAR_MM_1 = 2126
private const val PREVIEW_REAR_MM_2 = 2116
private const val PREVIEW_DAY_10 = 10L
private const val PREVIEW_DAY_15 = 15L
private const val PREVIEW_DAY_20 = 20L
private const val PREVIEW_DAY_30 = 30L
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

private data class ChartPlotBounds(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
}

internal fun mapTimestampToXFraction(
    timestampMs: Long,
    minTimestampMs: Long,
    maxTimestampMs: Long
): Float {
    val spanMs = maxTimestampMs - minTimestampMs
    return if (spanMs <= 0L) {
        CENTER_X_FRACTION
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
        CENTER_X_FRACTION
    } else {
        ((circumferenceMm - minMm).toFloat() / spanMm.toFloat())
            .coerceIn(START_X_FRACTION, END_X_FRACTION)
    }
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
    (Math.floorDiv(value + step - 1, step)) * step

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
        listOf(WheelChartXAxisTick(CENTER_X_FRACTION, startLabel))
    } else {
        val midTimestampMs = minTimestampMs + (maxTimestampMs - minTimestampMs) / 2L
        val midLabel = Instant.ofEpochMilli(midTimestampMs).atZone(zoneId).toLocalDate().format(formatter)
        buildList {
            add(WheelChartXAxisTick(START_X_FRACTION, startLabel))
            if (midLabel != startLabel && midLabel != endLabel) {
                add(WheelChartXAxisTick(CENTER_X_FRACTION, midLabel))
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

/**
 * Historical time-series chart rendering Front, Rear, and optional Unspecified wheel circumferences
 * over a shared chronological X-axis with `mm` Y-axis labels and localized date X-axis ticks
 * (`REQ-SEN-030.4`, `REQ-SEN-033.3`, `REQ-SEN-038.4`, `ATT-7753`, `ATT-8422`, `ATT-9951`, `ATT-10036`).
 *
 * Includes baseline pump reset action ("Reifen gerade aufgepumpt (Baseline setzen)") and
 * zero-clipping rendering across Light, Dark, AMOLED, and `360 dp` stress-locale viewports (`Rule 8.5`).
 */
@Composable
fun WheelCircumferenceHistoryChart(
    historyRecords: List<WheelCircumferenceRecord>,
    onResetBaseline: () -> Unit,
    modifier: Modifier = Modifier,
    emptyStateText: String = stringResource(R.string.equipment_tpms_no_history)
) {
    val hasUnspecified = historyRecords.any { it.wheelPosition == WheelPosition.UNSPECIFIED }
    val chartPalette = TTColor.wheelCircumferenceChartPalette()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("wheel_circumference_history_chart"),
        shape = RoundedCornerShape(CARD_CORNER_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = CARD_BG_ALPHA)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CARD_PADDING_DP.dp)
        ) {
            Text(
                text = stringResource(R.string.equipment_tpms_history_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            WheelChartLegendRow(chartPalette = chartPalette, showUnspecified = hasUnspecified)

            Spacer(modifier = Modifier.height(12.dp))

            if (historyRecords.isEmpty()) {
                WheelChartEmptyState(emptyStateText = emptyStateText)
            } else {
                val unitMm = stringResource(R.string.equipment_unit_mm)
                val plotData = remember(historyRecords, locale, unitMm) {
                    buildWheelChartPlotData(historyRecords = historyRecords, locale = locale, unitMm = unitMm)
                }
                WheelChartPlotCard(plotData = plotData, chartPalette = chartPalette)
            }

            Spacer(modifier = Modifier.height(16.dp))

            WheelChartResetBaselineButton(onResetBaseline = onResetBaseline)
        }
    }
}

@Composable
private fun WheelChartLegendRow(
    chartPalette: TTColor.WheelCircumferenceChartPalette,
    showUnspecified: Boolean
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LEGEND_ROW_SPACING_DP.dp),
        verticalArrangement = Arrangement.spacedBy(LEGEND_VERTICAL_SPACING_DP.dp)
    ) {
        LegendItem(
            color = chartPalette.front,
            label = stringResource(R.string.equipment_tpms_front_legend)
        )
        LegendItem(
            color = chartPalette.rear,
            label = stringResource(R.string.equipment_tpms_rear_legend)
        )
        if (showUnspecified) {
            LegendItem(
                color = chartPalette.unspecified,
                label = stringResource(R.string.equipment_tpms_unspecified_legend)
            )
        }
    }
}

@Composable
private fun WheelChartEmptyState(emptyStateText: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(EMPTY_STATE_HEIGHT_DP.dp)
            .background(
                MaterialTheme.colorScheme.surface.copy(alpha = EMPTY_BG_ALPHA),
                shape = RoundedCornerShape(INNER_CORNER_RADIUS_DP.dp)
            )
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = emptyStateText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun WheelChartPlotCard(
    plotData: WheelChartPlotData,
    chartPalette: TTColor.WheelCircumferenceChartPalette
) {
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = AXIS_LABEL_FONT_SP.sp,
        lineHeight = AXIS_LABEL_LINE_HEIGHT_SP.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(INNER_CORNER_RADIUS_DP.dp)
            )
            .padding(horizontal = CHART_SURFACE_PADDING_H_DP.dp, vertical = CHART_SURFACE_PADDING_V_DP.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            WheelChartYAxisColumn(
                ticksDescending = plotData.yAxisSpec.ticksDescending,
                axisLabelStyle = axisLabelStyle,
                labelColor = labelColor
            )
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val plotWidthPx = with(density) { maxWidth.toPx() }
                val minGapPx = with(density) { X_AXIS_MIN_LABEL_GAP_DP.dp.toPx() }
                val visibleXTicks = remember(plotData.xAxisTicks, plotWidthPx, axisLabelStyle) {
                    resolveVisibleXAxisTicks(
                        ticks = plotData.xAxisTicks,
                        availableWidthPx = plotWidthPx,
                        minGapPx = minGapPx,
                        measureLabelWidthPx = { label ->
                            textMeasurer.measure(text = label, style = axisLabelStyle).size.width.toFloat()
                        }
                    )
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    WheelChartCanvas(
                        plotData = plotData,
                        visibleXTicks = visibleXTicks,
                        chartPalette = chartPalette,
                        outlineColor = outlineColor,
                        axisLabelStyle = axisLabelStyle
                    )
                    Spacer(modifier = Modifier.height(X_AXIS_TOP_SPACING_DP.dp))
                    WheelChartXAxisRow(
                        visibleTicks = visibleXTicks,
                        axisLabelStyle = axisLabelStyle,
                        labelColor = labelColor
                    )
                }
            }
        }
    }
}

@Composable
private fun WheelChartYAxisColumn(
    ticksDescending: List<WheelChartYAxisTick>,
    axisLabelStyle: TextStyle,
    labelColor: Color
) {
    Column(
        modifier = Modifier
            .height(PLOT_HEIGHT_DP.dp)
            .padding(end = Y_AXIS_END_PADDING_DP.dp)
            .testTag("wheel_circumference_y_axis"),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.End
    ) {
        ticksDescending.forEach { tick ->
            Text(
                text = tick.label,
                style = axisLabelStyle,
                color = labelColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

internal fun resolveVisibleXAxisTicks(
    ticks: List<WheelChartXAxisTick>,
    availableWidthPx: Float,
    minGapPx: Float,
    measureLabelWidthPx: (String) -> Float
): List<WheelChartXAxisTick> {
    if (ticks.size <= 2) return ticks
    val startTick = ticks.first()
    val midTick = ticks[1]
    val endTick = ticks.last()
    val startW = measureLabelWidthPx(startTick.label)
    val midW = measureLabelWidthPx(midTick.label)
    val endW = measureLabelWidthPx(endTick.label)
    val midLeft = availableWidthPx * CENTER_X_FRACTION - midW * CENTER_X_FRACTION
    val midRight = availableWidthPx * CENTER_X_FRACTION + midW * CENTER_X_FRACTION
    val fitsMid = startW + minGapPx <= midLeft && midRight + minGapPx <= availableWidthPx - endW
    return if (fitsMid) ticks else listOf(startTick, endTick)
}

@Composable
private fun WheelChartCanvas(
    plotData: WheelChartPlotData,
    visibleXTicks: List<WheelChartXAxisTick>,
    chartPalette: TTColor.WheelCircumferenceChartPalette,
    outlineColor: Color,
    axisLabelStyle: TextStyle
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(PLOT_HEIGHT_DP.dp)
            .testTag("wheel_circumference_plot_canvas")
    ) {
        val horizontalInsetPx = PLOT_HORIZONTAL_INSET_DP.dp.toPx()
        val verticalInsetPx = (axisLabelStyle.lineHeight.toPx() * CENTER_X_FRACTION)
            .coerceAtLeast((SINGLE_DOT_RADIUS_DP + 1).dp.toPx())
        val bounds = ChartPlotBounds(
            left = horizontalInsetPx,
            right = (size.width - horizontalInsetPx).coerceAtLeast(horizontalInsetPx + 1f),
            top = verticalInsetPx,
            bottom = (size.height - verticalInsetPx).coerceAtLeast(verticalInsetPx + 1f)
        )

        drawHorizontalGridAndTicks(
            bounds = bounds,
            yTickCount = plotData.yAxisSpec.ticksAscending.size,
            visibleXTicks = visibleXTicks,
            outlineColor = outlineColor
        )
        drawChronologicalSeries(
            records = plotData.frontRecords,
            seriesColor = chartPalette.front,
            plotData = plotData,
            bounds = bounds
        )
        drawChronologicalSeries(
            records = plotData.rearRecords,
            seriesColor = chartPalette.rear,
            plotData = plotData,
            bounds = bounds
        )
        drawChronologicalSeries(
            records = plotData.unspecifiedRecords,
            seriesColor = chartPalette.unspecified,
            plotData = plotData,
            bounds = bounds
        )
    }
}

private fun DrawScope.drawHorizontalGridAndTicks(
    bounds: ChartPlotBounds,
    yTickCount: Int,
    visibleXTicks: List<WheelChartXAxisTick>,
    outlineColor: Color
) {
    val gridColor = outlineColor.copy(alpha = GRID_LINE_ALPHA)
    val gridStrokePx = GRID_STROKE_DP.dp.toPx()
    val intervals = (yTickCount - 1).coerceAtLeast(1)
    for (i in 0..intervals) {
        val y = bounds.top + bounds.height * (i.toFloat() / intervals.toFloat())
        drawLine(
            color = gridColor,
            start = Offset(bounds.left, y),
            end = Offset(bounds.right, y),
            strokeWidth = gridStrokePx
        )
    }

    val tickLenPx = X_AXIS_TICK_MARK_LENGTH_DP.dp.toPx()
    val tickEndY = (bounds.bottom + tickLenPx).coerceAtMost(size.height)
    visibleXTicks.forEach { tick ->
        val x = bounds.left + tick.fraction * bounds.width
        drawLine(
            color = gridColor,
            start = Offset(x, bounds.bottom),
            end = Offset(x, tickEndY),
            strokeWidth = gridStrokePx
        )
    }
}

private fun DrawScope.drawChronologicalSeries(
    records: List<WheelCircumferenceRecord>,
    seriesColor: Color,
    plotData: WheelChartPlotData,
    bounds: ChartPlotBounds
) {
    if (records.isEmpty()) return

    val points = records.map { record ->
        val xFraction = mapTimestampToXFraction(
            timestampMs = record.timestampMs,
            minTimestampMs = plotData.minTimestampMs,
            maxTimestampMs = plotData.maxTimestampMs
        )
        val yFraction = mapCircumferenceToYFraction(
            circumferenceMm = record.circumferenceMm,
            minMm = plotData.yAxisSpec.minMm,
            maxMm = plotData.yAxisSpec.maxMm
        )
        Offset(
            x = bounds.left + xFraction * bounds.width,
            y = bounds.bottom - yFraction * bounds.height
        )
    }

    if (points.size == 1) {
        drawCircle(
            color = seriesColor,
            radius = SINGLE_DOT_RADIUS_DP.dp.toPx(),
            center = points.first()
        )
        return
    }

    val path = Path().apply {
        points.forEachIndexed { idx, pt ->
            if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
        }
    }
    drawPath(
        path = path,
        color = seriesColor,
        style = Stroke(
            width = SERIES_STROKE_DP.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
    val dotRadiusPx = SERIES_DOT_RADIUS_DP.dp.toPx()
    points.forEach { pt ->
        drawCircle(color = seriesColor, radius = dotRadiusPx, center = pt)
    }
}

@Composable
private fun WheelChartXAxisRow(
    visibleTicks: List<WheelChartXAxisTick>,
    axisLabelStyle: TextStyle,
    labelColor: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wheel_circumference_x_axis")
    ) {
        when (visibleTicks.size) {
            0 -> Unit
            1 -> XAxisTickLabel(
                label = visibleTicks.first().label,
                style = axisLabelStyle,
                color = labelColor,
                modifier = Modifier.align(Alignment.Center)
            )
            2 -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                XAxisTickLabel(visibleTicks.first().label, axisLabelStyle, labelColor)
                XAxisTickLabel(visibleTicks.last().label, axisLabelStyle, labelColor)
            }
            else -> {
                XAxisTickLabel(
                    label = visibleTicks.first().label,
                    style = axisLabelStyle,
                    color = labelColor,
                    modifier = Modifier.align(Alignment.CenterStart)
                )
                XAxisTickLabel(
                    label = visibleTicks[1].label,
                    style = axisLabelStyle,
                    color = labelColor,
                    modifier = Modifier.align(Alignment.Center)
                )
                XAxisTickLabel(
                    label = visibleTicks.last().label,
                    style = axisLabelStyle,
                    color = labelColor,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

@Composable
private fun XAxisTickLabel(
    label: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = label,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun WheelChartResetBaselineButton(onResetBaseline: () -> Unit) {
    var showResetConfirmation by remember { mutableStateOf(false) }

    Button(
        onClick = { showResetConfirmation = true },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wheel_circumference_reset_baseline_button"),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        shape = RoundedCornerShape(INNER_CORNER_RADIUS_DP.dp)
    ) {
        Text(
            text = stringResource(R.string.equipment_tpms_reset_baseline),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { showResetConfirmation = false },
            modifier = Modifier.testTag("wheel_circumference_reset_confirm_dialog"),
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.equipment_tpms_reset_baseline_confirm_title)) },
            text = { Text(stringResource(R.string.equipment_tpms_reset_baseline_confirm_message)) },
            confirmButton = {
                AppDialogActions.DestructiveConfirmButton(
                    onClick = {
                        showResetConfirmation = false
                        onResetBaseline()
                    },
                    modifier = Modifier.testTag("wheel_circumference_reset_confirm_button"),
                    text = stringResource(R.string.reset_defaults_dialog_confirm)
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirmation = false },
                    modifier = Modifier.testTag("wheel_circumference_reset_cancel_button")
                ) {
                    Text(
                        text = stringResource(R.string.Cancel),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun LegendItem(
    color: Color,
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(LEGEND_DOT_SIZE_DP.dp)
                .background(color, shape = CircleShape)
        )
        Spacer(modifier = Modifier.width(LEGEND_DOT_SPACING_DP.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun sampleWheelCircumferenceHistory(): List<WheelCircumferenceRecord> = listOf(
    WheelCircumferenceRecord(1, 1, PREVIEW_BASE_TS_MS, WheelPosition.FRONT, PREVIEW_FRONT_MM_1),
    WheelCircumferenceRecord(2, 1, PREVIEW_BASE_TS_MS, WheelPosition.REAR, PREVIEW_REAR_MM_1),
    WheelCircumferenceRecord(
        3,
        1,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_10 * PREVIEW_DAY_MS,
        WheelPosition.FRONT,
        PREVIEW_FRONT_MM_2
    ),
    WheelCircumferenceRecord(
        4,
        1,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_15 * PREVIEW_DAY_MS,
        WheelPosition.REAR,
        PREVIEW_REAR_MM_2
    ),
    WheelCircumferenceRecord(
        5,
        1,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_20 * PREVIEW_DAY_MS,
        WheelPosition.FRONT,
        PREVIEW_FRONT_MM_3
    ),
    WheelCircumferenceRecord(
        6,
        1,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_30 * PREVIEW_DAY_MS,
        WheelPosition.FRONT,
        PREVIEW_FRONT_MM_4
    )
)

@Preview(showBackground = true, name = "Wheel Circumference History Chart - Light")
@Composable
private fun PreviewWheelCircumferenceHistoryChartLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Box(modifier = Modifier.padding(CARD_PADDING_DP.dp)) {
            WheelCircumferenceHistoryChart(
                historyRecords = sampleWheelCircumferenceHistory(),
                onResetBaseline = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Wheel Circumference History Chart - Dark")
@Composable
private fun PreviewWheelCircumferenceHistoryChartDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Box(modifier = Modifier.padding(CARD_PADDING_DP.dp)) {
            WheelCircumferenceHistoryChart(
                historyRecords = sampleWheelCircumferenceHistory(),
                onResetBaseline = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Wheel Circumference History Chart - AMOLED")
@Composable
private fun PreviewWheelCircumferenceHistoryChartAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Box(modifier = Modifier.padding(CARD_PADDING_DP.dp)) {
            WheelCircumferenceHistoryChart(
                historyRecords = sampleWheelCircumferenceHistory(),
                onResetBaseline = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Wheel Circumference History Chart - Empty")
@Composable
private fun PreviewWheelCircumferenceHistoryChartEmpty() {
    ATrainingTrackerTheme(darkTheme = false) {
        Box(modifier = Modifier.padding(CARD_PADDING_DP.dp)) {
            WheelCircumferenceHistoryChart(
                historyRecords = emptyList(),
                onResetBaseline = {}
            )
        }
    }
}
