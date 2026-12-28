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
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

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
private const val PREVIEW_ID_3 = 3L
private const val PREVIEW_ID_4 = 4L
private const val PREVIEW_ID_5 = 5L
private const val PREVIEW_ID_6 = 6L

private data class ChartPlotBounds(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
}

/**
 * Historical time-series chart rendering Front, Rear, and optional Unspecified wheel circumferences
 * over a shared chronological X-axis with `mm` Y-axis labels and localized date X-axis ticks
 * (`REQ-SEN-030.4`, `REQ-SEN-033.3`, `REQ-SEN-038.4`, `REQ-UI-2827.2`).
 *
 * Includes baseline pump reset action with confirmation dialog (`§1.4`) and zero-clipping
 * rendering across Light, Dark, AMOLED, and `360 dp` stress-locale viewports (`Rule 8.5`).
 */
@Composable
fun WheelCircumferenceHistoryChart(
    historyRecords: List<WheelCircumferenceRecord>,
    onResetBaseline: () -> Unit,
    modifier: Modifier = Modifier,
    emptyStateText: String = stringResource(R.string.equipment_tpms_no_history)
) {
    val hasUnspecified = remember(historyRecords) {
        historyRecords.any { it.wheelPosition == WheelPosition.UNSPECIFIED }
    }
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
            WheelChartBodySection(
                historyRecords = historyRecords,
                locale = locale,
                chartPalette = chartPalette,
                emptyStateText = emptyStateText
            )
            Spacer(modifier = Modifier.height(16.dp))
            WheelChartResetBaselineButton(onResetBaseline = onResetBaseline)
        }
    }
}

@Composable
private fun WheelChartBodySection(
    historyRecords: List<WheelCircumferenceRecord>,
    locale: Locale,
    chartPalette: TTColor.WheelCircumferenceChartPalette,
    emptyStateText: String
) {
    if (historyRecords.isEmpty()) {
        WheelChartEmptyState(emptyStateText = emptyStateText)
    } else {
        val unitMm = stringResource(R.string.equipment_unit_mm)
        val plotData = remember(historyRecords, locale, unitMm) {
            buildWheelChartPlotData(historyRecords = historyRecords, locale = locale, unitMm = unitMm)
        }
        WheelChartPlotCard(plotData = plotData, chartPalette = chartPalette)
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

@Composable
private fun WheelChartCanvas(
    plotData: WheelChartPlotData,
    visibleXTicks: List<WheelChartXAxisTick>,
    chartPalette: TTColor.WheelCircumferenceChartPalette,
    outlineColor: Color,
    axisLabelStyle: TextStyle
) {
    val density = LocalDensity.current
    val frontPoints = remember(plotData) {
        normalizeWheelSeriesPoints(plotData.frontRecords, plotData)
    }
    val rearPoints = remember(plotData) {
        normalizeWheelSeriesPoints(plotData.rearRecords, plotData)
    }
    val unspecifiedPoints = remember(plotData) {
        normalizeWheelSeriesPoints(plotData.unspecifiedRecords, plotData)
    }
    val reusablePath = remember { Path() }
    val seriesStroke = remember(density) {
        Stroke(
            width = with(density) { SERIES_STROKE_DP.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    }
    val gridColor = remember(outlineColor) { outlineColor.copy(alpha = GRID_LINE_ALPHA) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(PLOT_HEIGHT_DP.dp)
            .testTag("wheel_circumference_plot_canvas")
    ) {
        val horizontalInsetPx = PLOT_HORIZONTAL_INSET_DP.dp.toPx()
        val verticalInsetPx = (axisLabelStyle.lineHeight.toPx() * WHEEL_CENTER_X_FRACTION)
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
            gridColor = gridColor
        )
        drawChronologicalSeries(frontPoints, chartPalette.front, bounds, reusablePath, seriesStroke)
        drawChronologicalSeries(rearPoints, chartPalette.rear, bounds, reusablePath, seriesStroke)
        drawChronologicalSeries(
            unspecifiedPoints,
            chartPalette.unspecified,
            bounds,
            reusablePath,
            seriesStroke
        )
    }
}

private fun DrawScope.drawHorizontalGridAndTicks(
    bounds: ChartPlotBounds,
    yTickCount: Int,
    visibleXTicks: List<WheelChartXAxisTick>,
    gridColor: Color
) {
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
    normalizedPoints: List<NormalizedWheelPoint>,
    seriesColor: Color,
    bounds: ChartPlotBounds,
    reusablePath: Path,
    seriesStroke: Stroke
) {
    if (normalizedPoints.isEmpty()) return

    if (normalizedPoints.size == 1) {
        val pt = normalizedPoints.first()
        drawCircle(
            color = seriesColor,
            radius = SINGLE_DOT_RADIUS_DP.dp.toPx(),
            center = Offset(
                x = bounds.left + pt.xFraction * bounds.width,
                y = bounds.bottom - pt.yFraction * bounds.height
            )
        )
        return
    }

    reusablePath.reset()
    normalizedPoints.forEachIndexed { idx, pt ->
        val px = bounds.left + pt.xFraction * bounds.width
        val py = bounds.bottom - pt.yFraction * bounds.height
        if (idx == 0) reusablePath.moveTo(px, py) else reusablePath.lineTo(px, py)
    }
    drawPath(path = reusablePath, color = seriesColor, style = seriesStroke)
    val dotRadiusPx = SERIES_DOT_RADIUS_DP.dp.toPx()
    normalizedPoints.forEach { pt ->
        drawCircle(
            color = seriesColor,
            radius = dotRadiusPx,
            center = Offset(
                x = bounds.left + pt.xFraction * bounds.width,
                y = bounds.bottom - pt.yFraction * bounds.height
            )
        )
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
    WheelCircumferenceRecord(1L, 1L, PREVIEW_BASE_TS_MS, WheelPosition.FRONT, PREVIEW_FRONT_MM_1),
    WheelCircumferenceRecord(2L, 1L, PREVIEW_BASE_TS_MS, WheelPosition.REAR, PREVIEW_REAR_MM_1),
    WheelCircumferenceRecord(
        PREVIEW_ID_3,
        1L,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_10 * PREVIEW_DAY_MS,
        WheelPosition.FRONT,
        PREVIEW_FRONT_MM_2
    ),
    WheelCircumferenceRecord(
        PREVIEW_ID_4,
        1L,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_15 * PREVIEW_DAY_MS,
        WheelPosition.REAR,
        PREVIEW_REAR_MM_2
    ),
    WheelCircumferenceRecord(
        PREVIEW_ID_5,
        1L,
        PREVIEW_BASE_TS_MS + PREVIEW_DAY_20 * PREVIEW_DAY_MS,
        WheelPosition.FRONT,
        PREVIEW_FRONT_MM_3
    ),
    WheelCircumferenceRecord(
        PREVIEW_ID_6,
        1L,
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
