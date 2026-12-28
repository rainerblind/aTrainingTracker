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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

private const val FP_PLOT_HEIGHT_DP = 132
private const val FP_EMPTY_HEIGHT_DP = 112
private const val FP_AXIS_FONT_SP = 10
private const val FP_AXIS_LINE_HEIGHT_SP = 14
private const val FP_BASELINE_VALUE = 1.0
private const val FP_MIN_HALF_SPAN = 0.010
private const val FP_Y_PAD_FRACTION = 0.12
private const val FP_DEFAULT_STEP = 0.050
private val FP_NICE_STEPS = doubleArrayOf(0.005, 0.010, 0.020, 0.025, 0.050, 0.100, 0.200)

internal data class FootPodChartYAxisTick(val value: Double, val label: String)
internal data class FootPodChartYAxisSpec(
    val minFactor: Double,
    val maxFactor: Double,
    val ticksAscending: List<FootPodChartYAxisTick>
) {
    val ticksDescending: List<FootPodChartYAxisTick> get() = ticksAscending.asReversed()
}
internal data class FootPodChartPlotData(
    val sortedRecords: List<FootPodCalibrationRecord>,
    val latestRecord: FootPodCalibrationRecord,
    val minTimestampMs: Long,
    val maxTimestampMs: Long,
    val yAxisSpec: FootPodChartYAxisSpec,
    val xAxisTicks: List<WheelChartXAxisTick>
)

private const val FP_SPAN_EPSILON = 1e-9
private const val FP_MID_FRACTION = 0.5f
private const val FP_PERCENT_SCALE = 100.0
private const val FP_MIN_TICK_COUNT = 2
private const val FP_MAX_TICK_COUNT = 4
private const val FP_LEGEND_DASH_ON = 6f
private const val FP_LEGEND_DASH_OFF = 4f
private const val FP_BASELINE_DASH_ON = 10f
private const val FP_BASELINE_DASH_OFF = 8f
private const val FP_SINGLE_POINT_RADIUS_DP = 5f
private const val FP_MULTI_POINT_RADIUS_DP = 4f

internal fun mapFactorToYFraction(factor: Double, minFactor: Double, maxFactor: Double): Float {
    val span = maxFactor - minFactor
    return if (span <= FP_SPAN_EPSILON) FP_MID_FRACTION else ((factor - minFactor) / span).toFloat().coerceIn(0f, 1f)
}

internal fun formatFootPodDeltaPercent(factor: Double, locale: Locale = Locale.getDefault()): String =
    String.format(locale, "%+.1f%%", (factor - FP_BASELINE_VALUE) * FP_PERCENT_SCALE)

internal fun computeFootPodChartYAxisSpec(
    factors: List<Double>,
    locale: Locale = Locale.getDefault()
): FootPodChartYAxisSpec {
    val dataMin = min(factors.minOrNull() ?: FP_BASELINE_VALUE, FP_BASELINE_VALUE)
    val dataMax = max(factors.maxOrNull() ?: FP_BASELINE_VALUE, FP_BASELINE_VALUE)
    val pad = max(FP_MIN_HALF_SPAN, (dataMax - dataMin).coerceAtLeast(0.0) * FP_Y_PAD_FRACTION)
    val paddedMin = dataMin - pad
    val paddedMax = dataMax + pad

    var chosenLow = floor(paddedMin / FP_DEFAULT_STEP) * FP_DEFAULT_STEP
    var chosenHigh = ceil(paddedMax / FP_DEFAULT_STEP) * FP_DEFAULT_STEP
    var chosenStep = FP_DEFAULT_STEP
    for (step in FP_NICE_STEPS) {
        val low = floor(paddedMin / step) * step
        val high = ceil(paddedMax / step) * step
        if (round((high - low) / step).toInt() in FP_MIN_TICK_COUNT..FP_MAX_TICK_COUNT) {
            chosenLow = low; chosenHigh = high; chosenStep = step; break
        }
    }
    val tickCount = round((chosenHigh - chosenLow) / chosenStep).toInt().coerceAtLeast(2)
    val ticks = (0..tickCount).map { idx ->
        val v = chosenLow + idx * chosenStep
        FootPodChartYAxisTick(value = v, label = String.format(locale, "%.3f", v))
    }
    return FootPodChartYAxisSpec(chosenLow, chosenLow + tickCount * chosenStep, ticks)
}

internal fun buildFootPodChartPlotData(
    historyRecords: List<FootPodCalibrationRecord>,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault()
): FootPodChartPlotData {
    val sorted = historyRecords.sortedBy { it.timestampMs }
    val minTs = sorted.first().timestampMs
    val maxTs = sorted.last().timestampMs
    return FootPodChartPlotData(
        sortedRecords = sorted,
        latestRecord = sorted.last(),
        minTimestampMs = minTs,
        maxTimestampMs = maxTs,
        yAxisSpec = computeFootPodChartYAxisSpec(sorted.map { it.calibrationFactor }, locale),
        xAxisTicks = computeWheelChartXAxisTicks(minTs, maxTs, locale, zoneId)
    )
}

/**
 * Historical time-series chart rendering Foot Pod calibration factor convergence over time with
 * dashed `1.000` baseline, current factor + `%` delta, source markers, `%.3f` Y-axis, and
 * non-overlapping localized X-axis date ticks (`REQ-SEN-044.5`).
 */
@Composable
fun FootPodCalibrationHistoryChart(
    historyRecords: List<FootPodCalibrationRecord>,
    modifier: Modifier = Modifier,
    emptyStateText: String = stringResource(R.string.footpod_history_empty)
) {
    val chartPalette = TTColor.footPodCalibrationChartPalette()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    Card(
        modifier = modifier.fillMaxWidth().testTag("footpod_calibration_history_chart"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.footpod_history_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (historyRecords.isEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FootPodChartEmptyState(emptyStateText = emptyStateText)
            } else {
                val plotData = remember(historyRecords, locale) { buildFootPodChartPlotData(historyRecords, locale) }
                val latestFactorStr = remember(plotData.latestRecord.calibrationFactor, locale) {
                    String.format(locale, "%.3f", plotData.latestRecord.calibrationFactor)
                }
                val latestDeltaStr = remember(plotData.latestRecord.calibrationFactor, locale) {
                    formatFootPodDeltaPercent(plotData.latestRecord.calibrationFactor, locale)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.footpod_current_factor_format, latestFactorStr, latestDeltaStr),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("footpod_chart_current_factor")
                )
                Spacer(modifier = Modifier.height(8.dp))
                FootPodChartLegendRow(records = plotData.sortedRecords, chartPalette = chartPalette)
                Spacer(modifier = Modifier.height(10.dp))
                FootPodChartPlotCard(plotData = plotData, chartPalette = chartPalette)
            }
        }
    }
}

@Composable
private fun FootPodChartLegendRow(
    records: List<FootPodCalibrationRecord>,
    chartPalette: TTColor.FootPodCalibrationChartPalette
) {
    val hasOnline = records.any { it.source == FootPodCalibrationSource.ONLINE_GNSS }
    val hasPost = records.any { it.source == FootPodCalibrationSource.POST_WORKOUT_ERTS }
    val hasManual = records.any {
        it.source == FootPodCalibrationSource.MANUAL_OVERRIDE || it.source == FootPodCalibrationSource.MANUAL_RESET
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().testTag("footpod_chart_legend"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FootPodDashedLegendItem(
            chartPalette.baselineReference, stringResource(R.string.footpod_baseline_reference_label)
        )
        if (hasOnline) {
            FootPodDotLegendItem(chartPalette.onlinePoint, stringResource(R.string.footpod_source_online_gnss))
        }
        if (hasPost) {
            FootPodDotLegendItem(
                chartPalette.postWorkoutPoint, stringResource(R.string.footpod_source_post_workout_erts)
            )
        }
        if (hasManual) {
            FootPodDotLegendItem(chartPalette.manualPoint, stringResource(R.string.footpod_source_manual_override))
        }
    }
}

@Composable
private fun FootPodDotLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(9.dp).background(color = color, shape = CircleShape))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FootPodDashedLegendItem(color: Color, label: String) {
    val dashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(FP_LEGEND_DASH_ON, FP_LEGEND_DASH_OFF), 0f)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(width = 14.dp, height = 6.dp)) {
            drawLine(
                color = color, start = Offset(0f, size.height / 2f), end = Offset(size.width, size.height / 2f),
                strokeWidth = 2.dp.toPx(),
                pathEffect = dashEffect
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FootPodChartEmptyState(emptyStateText: String) {
    Box(
        modifier = Modifier.fillMaxWidth().height(FP_EMPTY_HEIGHT_DP.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(12.dp).testTag("footpod_chart_empty_state"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = emptyStateText, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FootPodChartPlotCard(
    plotData: FootPodChartPlotData,
    chartPalette: TTColor.FootPodCalibrationChartPalette
) {
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val axisStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = FP_AXIS_FONT_SP.sp, lineHeight = FP_AXIS_LINE_HEIGHT_SP.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    Column(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.height(FP_PLOT_HEIGHT_DP.dp).padding(end = 8.dp).testTag("footpod_chart_y_axis"),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                plotData.yAxisSpec.ticksDescending.forEach { tick ->
                    Text(text = tick.label, style = axisStyle, color = labelColor, maxLines = 1, softWrap = false)
                }
            }
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val plotWidthPx = with(density) { maxWidth.toPx() }
                val minGapPx = with(density) { 8.dp.toPx() }
                val visibleXTicks = remember(plotData.xAxisTicks, plotWidthPx, axisStyle) {
                    resolveVisibleXAxisTicks(plotData.xAxisTicks, plotWidthPx, minGapPx) { label ->
                        textMeasurer.measure(text = label, style = axisStyle).size.width.toFloat()
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    FootPodChartCanvas(plotData, chartPalette, outlineColor)
                    Spacer(modifier = Modifier.height(4.dp))
                    FootPodChartXAxisRow(visibleXTicks, axisStyle, labelColor)
                }
            }
        }
    }
}

private data class NormalizedFootPodPoint(
    val xFrac: Float,
    val yFrac: Float,
    val source: FootPodCalibrationSource
)

private data class FootPodCanvasDrawSpec(
    val normalizedPoints: List<NormalizedFootPodPoint>,
    val tickYFractions: List<Float>,
    val baselineYFrac: Float,
    val chartPalette: TTColor.FootPodCalibrationChartPalette,
    val gridColor: Color,
    val baselineDashEffect: PathEffect,
    val seriesPath: Path,
    val seriesStroke: Stroke
)

@Composable
private fun FootPodChartCanvas(
    plotData: FootPodChartPlotData,
    chartPalette: TTColor.FootPodCalibrationChartPalette,
    outlineColor: Color
) {
    val density = LocalDensity.current
    val baselineDashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(FP_BASELINE_DASH_ON, FP_BASELINE_DASH_OFF), 0f)
    }
    val seriesPath = remember { Path() }
    val seriesStroke = remember(density) {
        Stroke(width = with(density) { 2.5f.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val gridColor = remember(outlineColor) { outlineColor.copy(alpha = 0.35f) }
    val normalizedPoints = remember(plotData) {
        val ySpec = plotData.yAxisSpec
        plotData.sortedRecords.map { rec ->
            NormalizedFootPodPoint(
                xFrac = mapTimestampToXFraction(rec.timestampMs, plotData.minTimestampMs, plotData.maxTimestampMs),
                yFrac = mapFactorToYFraction(rec.calibrationFactor, ySpec.minFactor, ySpec.maxFactor),
                source = rec.source
            )
        }
    }
    val tickYFractions = remember(plotData.yAxisSpec) {
        val ySpec = plotData.yAxisSpec
        ySpec.ticksAscending.map { mapFactorToYFraction(it.value, ySpec.minFactor, ySpec.maxFactor) }
    }
    val baselineYFrac = remember(plotData.yAxisSpec) {
        mapFactorToYFraction(FP_BASELINE_VALUE, plotData.yAxisSpec.minFactor, plotData.yAxisSpec.maxFactor)
    }
    val drawSpec = FootPodCanvasDrawSpec(
        normalizedPoints, tickYFractions, baselineYFrac, chartPalette,
        gridColor, baselineDashEffect, seriesPath, seriesStroke
    )

    Canvas(modifier = Modifier.fillMaxWidth().height(FP_PLOT_HEIGHT_DP.dp).testTag("footpod_chart_canvas")) {
        drawFootPodCalibrationChart(drawSpec)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFootPodCalibrationChart(
    spec: FootPodCanvasDrawSpec
) {
    val left = 6.dp.toPx()
    val right = (size.width - left).coerceAtLeast(left + 1f)
    val top = 6.dp.toPx()
    val bottom = (size.height - top).coerceAtLeast(top + 1f)
    val plotW = (right - left).coerceAtLeast(1f)
    val plotH = (bottom - top).coerceAtLeast(1f)
    val gridStrokePx = 1.dp.toPx()

    for (yFrac in spec.tickYFractions) {
        val y = bottom - yFrac * plotH
        drawLine(spec.gridColor, Offset(left, y), Offset(right, y), gridStrokePx)
    }
    val baseY = bottom - spec.baselineYFrac * plotH
    drawLine(
        color = spec.chartPalette.baselineReference,
        start = Offset(left, baseY),
        end = Offset(right, baseY),
        strokeWidth = 1.5f.dp.toPx(),
        pathEffect = spec.baselineDashEffect
    )
    if (spec.normalizedPoints.size >= 2) {
        spec.seriesPath.reset()
        spec.seriesPath.moveTo(
            left + spec.normalizedPoints.first().xFrac * plotW,
            bottom - spec.normalizedPoints.first().yFrac * plotH
        )
        for (i in 1 until spec.normalizedPoints.size) {
            spec.seriesPath.lineTo(
                left + spec.normalizedPoints[i].xFrac * plotW,
                bottom - spec.normalizedPoints[i].yFrac * plotH
            )
        }
        drawPath(spec.seriesPath, spec.chartPalette.seriesLine, style = spec.seriesStroke)
    }
    val r = (if (spec.normalizedPoints.size == 1) FP_SINGLE_POINT_RADIUS_DP else FP_MULTI_POINT_RADIUS_DP).dp.toPx()
    for (pt in spec.normalizedPoints) {
        val c = when (pt.source) {
            FootPodCalibrationSource.ONLINE_GNSS -> spec.chartPalette.onlinePoint
            FootPodCalibrationSource.POST_WORKOUT_ERTS -> spec.chartPalette.postWorkoutPoint
            FootPodCalibrationSource.MANUAL_OVERRIDE,
            FootPodCalibrationSource.MANUAL_RESET -> spec.chartPalette.manualPoint
        }
        drawCircle(color = c, radius = r, center = Offset(left + pt.xFrac * plotW, bottom - pt.yFrac * plotH))
    }
}

@Composable
private fun FootPodChartXAxisRow(visibleTicks: List<WheelChartXAxisTick>, axisStyle: TextStyle, labelColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag("footpod_chart_x_axis"),
        horizontalArrangement = if (visibleTicks.size == 1) Arrangement.Center else Arrangement.SpaceBetween
    ) {
        visibleTicks.forEach { tick ->
            Text(
                text = tick.label, style = axisStyle, color = labelColor,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val PreviewFootPodRecords = listOf(
    FootPodCalibrationRecord(1, 1, 10, 1_762_000_000_000L, 1.000, FootPodCalibrationSource.MANUAL_RESET),
    FootPodCalibrationRecord(2, 1, 10, 1_762_432_000_000L, 1.018, FootPodCalibrationSource.ONLINE_GNSS, 101L),
    FootPodCalibrationRecord(3, 1, 10, 1_763_036_800_000L, 1.024, FootPodCalibrationSource.POST_WORKOUT_ERTS, 102L),
    FootPodCalibrationRecord(4, 1, 10, 1_763_814_400_000L, 1.027, FootPodCalibrationSource.POST_WORKOUT_ERTS, 103L)
)

@Preview(showBackground = true, name = "Foot Pod Chart - Light")
@Composable
private fun PreviewFootPodChartLight() = ATrainingTrackerTheme(darkTheme = false) {
    FootPodCalibrationHistoryChart(PreviewFootPodRecords)
}

@Preview(showBackground = true, name = "Foot Pod Chart - Dark")
@Composable
private fun PreviewFootPodChartDark() = ATrainingTrackerTheme(darkTheme = true, amoled = false) {
    FootPodCalibrationHistoryChart(PreviewFootPodRecords)
}

@Preview(showBackground = true, name = "Foot Pod Chart - AMOLED")
@Composable
private fun PreviewFootPodChartAmoled() = ATrainingTrackerTheme(darkTheme = true, amoled = true) {
    FootPodCalibrationHistoryChart(PreviewFootPodRecords)
}

@Preview(showBackground = true, name = "Foot Pod Chart - Empty")
@Composable
private fun PreviewFootPodChartEmpty() = ATrainingTrackerTheme(darkTheme = false) {
    FootPodCalibrationHistoryChart(emptyList())
}
