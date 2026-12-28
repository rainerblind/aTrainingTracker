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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.util.Locale
import kotlin.math.abs

private const val CHART_GRID_ALPHA = 0.45f
private const val CHART_AREA_FILL_ALPHA = 0.25f
private const val CHART_CURSOR_ALPHA = 0.70f
private const val CHART_LEFT_PAD_DP = 48
private const val CHART_RIGHT_PAD_DP = 14
private const val CHART_TOP_PAD_DP = 16
private const val CHART_BOTTOM_PAD_DP = 24
private const val CHART_GRID_STEPS = 2
private const val CHART_Y_LABEL_TEXT_SP = 10
private const val CHART_Y_LABEL_X_DP = 4
private const val CHART_Y_LABEL_BASELINE_OFFSET_DP = 4
private const val CHART_X_LABEL_BOTTOM_INSET_DP = 4
private const val CHART_STROKE_DP = 2.5f
private const val CHART_POINT_RADIUS_DP = 4
private const val CHART_SCRUB_RADIUS_DP = 5.5f
private const val CHART_GRID_STROKE_DP = 1
private const val CHART_CURSOR_STROKE_DP = 1.5f
private const val CHART_CURSOR_DASH_ON_PX = 6f
private const val CHART_CURSOR_DASH_OFF_PX = 4f
private const val CHART_MIN_SPAN = 1e-3
private const val CHART_Y_PAD_FRACTION = 0.15
private const val CHART_FLAT_PAD_W_PER_KG = 0.25
private const val CHART_FLAT_PAD_WEIGHT_OR_W_PRIME = 2.0
private const val CHART_FLAT_PAD_HR = 3.0
private const val CHART_FLAT_PAD_POWER = 10.0
private const val CHART_HALF = 0.5f
private const val CHART_LONG_SPAN_DAYS = 60L
private const val CHART_LONG_SPAN_TICKS = 3
private const val CHART_SHORT_SPAN_TICKS = 2
private const val CHART_TICK_MIN_GAP_DP = 10
private const val CHART_TOOLTIP_TOP_OFFSET_DP = 3
private const val MILLIS_PER_DAY = 86_400_000L

private data class TimeSeriesDomain(
    val yMin: Double,
    val yMax: Double,
    val yRange: Double,
    val minTs: Long,
    val maxTs: Long,
    val tsSpan: Long
)

private class TimeSeriesDrawBuffers {
    val fillPath = Path()
    val strokePath = Path()
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(CHART_CURSOR_DASH_ON_PX, CHART_CURSOR_DASH_OFF_PX), 0f)
}

internal fun computeTimeSeriesXAxisTicks(
    minTs: Long,
    maxTs: Long,
    pointCount: Int,
    plotW: Float,
    sampleLabelW: Float,
    minGapPx: Float,
    locale: Locale
): List<Pair<Float, String>> {
    if (pointCount <= 1 || maxTs <= minTs) {
        return listOf(CHART_HALF to AthleteMetricsPlotMath.formatShortDate(minTs, locale))
    }
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    val desiredSteps = if (tsSpan > CHART_LONG_SPAN_DAYS * MILLIS_PER_DAY) {
        CHART_LONG_SPAN_TICKS
    } else {
        CHART_SHORT_SPAN_TICKS
    }
    val maxFittingSteps = (plotW / (sampleLabelW + minGapPx)).toInt().coerceAtLeast(1)
    val tickSteps = minOf(desiredSteps, maxFittingSteps)
    return (0..tickSteps).map { k ->
        val frac = k.toFloat() / tickSteps.toFloat()
        val tickTs = minTs + (tsSpan * frac).toLong()
        frac to AthleteMetricsPlotMath.formatShortDate(tickTs, locale)
    }
}

internal fun findNearestMetricPlotPoint(
    touchX: Float,
    leftPad: Float,
    plotW: Float,
    points: List<MetricPlotPoint>
): MetricPlotPoint? {
    if (points.isEmpty() || plotW <= 0f) return null
    val minTs = points.first().timestampMs
    val maxTs = points.last().timestampMs
    val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    return if (points.size == 1 || tsSpan <= 1L) {
        points.first()
    } else {
        val frac = ((touchX.coerceIn(leftPad, leftPad + plotW) - leftPad) / plotW).coerceIn(0f, 1f)
        val targetTs = minTs + (frac * tsSpan).toLong()
        points.minByOrNull { abs(it.timestampMs - targetTs) }
    }
}

private fun resolveMetricDomain(
    finitePoints: List<MetricPlotPoint>,
    metricType: PlotMetricType
): TimeSeriesDomain {
    val minValRaw = finitePoints.minOf { it.value }
    val maxValRaw = finitePoints.maxOf { it.value }
    val rawSpan = maxValRaw - minValRaw
    val pad = if (rawSpan < CHART_MIN_SPAN) {
        when (metricType) {
            PlotMetricType.POWER_TO_WEIGHT -> CHART_FLAT_PAD_W_PER_KG
            PlotMetricType.WEIGHT, PlotMetricType.W_PRIME -> CHART_FLAT_PAD_WEIGHT_OR_W_PRIME
            PlotMetricType.HR_REST,
            PlotMetricType.HR_MAX_RUN,
            PlotMetricType.HR_MAX_BIKE,
            PlotMetricType.LTHR_RUN,
            PlotMetricType.LTHR_BIKE -> CHART_FLAT_PAD_HR
            PlotMetricType.FTP, PlotMetricType.CP -> CHART_FLAT_PAD_POWER
        }
    } else {
        rawSpan * CHART_Y_PAD_FRACTION
    }
    val yMin = (minValRaw - pad).coerceAtLeast(0.0)
    val yMax = maxValRaw + pad
    val minTs = finitePoints.first().timestampMs
    val maxTs = finitePoints.last().timestampMs
    return TimeSeriesDomain(
        yMin = yMin,
        yMax = yMax,
        yRange = (yMax - yMin).coerceAtLeast(CHART_MIN_SPAN),
        minTs = minTs,
        maxTs = maxTs,
        tsSpan = (maxTs - minTs).coerceAtLeast(1L)
    )
}

private fun formatTimeSeriesAxisValue(
    value: Double,
    metricType: PlotMetricType,
    locale: Locale
): String = when (metricType) {
    PlotMetricType.WEIGHT, PlotMetricType.W_PRIME ->
        if (value.isFinite()) {
            String.format(locale, "%.1f", value)
        } else {
            AthleteMetricsPlotMath.NON_FINITE_FALLBACK
        }
    PlotMetricType.HR_REST,
    PlotMetricType.HR_MAX_RUN,
    PlotMetricType.HR_MAX_BIKE,
    PlotMetricType.LTHR_RUN,
    PlotMetricType.LTHR_BIKE,
    PlotMetricType.FTP,
    PlotMetricType.CP ->
        AthleteMetricsPlotMath.safeRoundToIntOrNull(value)?.toString()
            ?: AthleteMetricsPlotMath.NON_FINITE_FALLBACK
    PlotMetricType.POWER_TO_WEIGHT ->
        if (value.isFinite()) {
            String.format(locale, "%.2f", value)
        } else {
            AthleteMetricsPlotMath.NON_FINITE_FALLBACK
        }
}

/**
 * Compose Canvas time-series chart rendering gridlines, Y-axis value labels, intermediate X-axis
 * date ticks (`§2.6`), connecting line path, data markers, and interactive horizontal touch scrubbing
 * (`REQ-UI-391.4`, `REQ-UI-391.5`, `REQ-UI-2826.2`).
 */
@Suppress("LongMethod")
@Composable
fun AthleteMetricTimeSeriesChart(
    points: List<MetricPlotPoint>,
    metricType: PlotMetricType,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    val finitePoints = remember(points) { points.filter { it.value.isFinite() } }
    if (finitePoints.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.athlete_profile_empty_chart),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = CHART_GRID_ALPHA)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val cursorColor = MaterialTheme.colorScheme.onSurface

    val domain = remember(finitePoints, metricType) { resolveMetricDomain(finitePoints, metricType) }
    val yAxisLabels = remember(domain, metricType, currentLocale) {
        (0..CHART_GRID_STEPS).map { i ->
            val frac = i.toFloat() / CHART_GRID_STEPS.toFloat()
            frac to formatTimeSeriesAxisValue(domain.yMin + frac * domain.yRange, metricType, currentLocale)
        }
    }
    val textPaint = remember(density, labelColor) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = with(density) { CHART_Y_LABEL_TEXT_SP.sp.toPx() }
        }
    }
    val tooltipPaint = remember(density, labelColor) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = with(density) { CHART_Y_LABEL_TEXT_SP.sp.toPx() }
            isFakeBoldText = true
        }
    }
    val buffers = remember { TimeSeriesDrawBuffers() }
    val scrubUnitSuffix = resolveTimeSeriesUnitSuffix(metricType, isImperial)

    var scrubbedPoint by remember { mutableStateOf<MetricPlotPoint?>(null) }
    LaunchedEffect(metricType, finitePoints) { scrubbedPoint = null }

    val latestPoints by rememberUpdatedState(finitePoints)
    val latestTouchSlop by rememberUpdatedState(touchSlop)

    val scrubModifier = Modifier.timeSeriesScrubInput(
        getPoints = { latestPoints },
        getTouchSlop = { latestTouchSlop },
        onScrubChange = { scrubbedPoint = it }
    )

    Canvas(
        modifier = modifier
            .testTag("athlete_metric_time_series_canvas")
            .then(scrubModifier)
    ) {
        val leftPad = CHART_LEFT_PAD_DP.dp.toPx()
        val rightPad = CHART_RIGHT_PAD_DP.dp.toPx()
        val topPad = CHART_TOP_PAD_DP.dp.toPx()
        val bottomPad = CHART_BOTTOM_PAD_DP.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        drawTimeSeriesGridAndYAxis(yAxisLabels, leftPad, topPad, plotW, plotH, gridColor, textPaint)
        val canvasPoints = mapTimeSeriesCanvasPoints(finitePoints, domain, leftPad, topPad, plotW, plotH)
        drawTimeSeriesCurveAndMarkers(canvasPoints, topPad, plotH, lineColor, buffers)
        drawTimeSeriesXAxisTicks(
            domain = domain,
            pointCount = finitePoints.size,
            leftPad = leftPad,
            plotW = plotW,
            textPaint = textPaint,
            locale = currentLocale
        )
        scrubbedPoint?.let { active ->
            drawTimeSeriesScrubOverlay(
                active = active,
                domain = domain,
                singlePoint = finitePoints.size == 1,
                metricType = metricType,
                unitSuffix = scrubUnitSuffix,
                leftPad = leftPad,
                topPad = topPad,
                plotW = plotW,
                plotH = plotH,
                cursorColor = cursorColor,
                highlightColor = lineColor,
                tooltipPaint = tooltipPaint,
                dashEffect = buffers.dashEffect,
                locale = currentLocale
            )
        }
    }
}

private fun Modifier.timeSeriesScrubInput(
    getPoints: () -> List<MetricPlotPoint>,
    getTouchSlop: () -> Float,
    onScrubChange: (MetricPlotPoint?) -> Unit
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var isDragging = false
        var isVertical = false
        val leftPadPx = CHART_LEFT_PAD_DP.dp.toPx()
        val plotWPx = (size.width - leftPadPx - CHART_RIGHT_PAD_DP.dp.toPx()).coerceAtLeast(1f)
        onScrubChange(findNearestMetricPlotPoint(down.position.x, leftPadPx, plotWPx, getPoints()))
        while (true) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                onScrubChange(null)
                break
            }
            if (pressed.size == 1) {
                val pointer = pressed[0]
                val dx = pointer.position.x - down.position.x
                val dy = pointer.position.y - down.position.y
                if (!isDragging && !isVertical) {
                    val slop = getTouchSlop()
                    if (ChartGestureDisambiguator.isDominantVertical(dx, dy, slop)) {
                        isVertical = true
                        onScrubChange(null)
                    } else if (ChartGestureDisambiguator.isDominantHorizontal(dx, dy, slop)) {
                        isDragging = true
                    }
                }
                if (isDragging) {
                    pointer.consume()
                    onScrubChange(findNearestMetricPlotPoint(pointer.position.x, leftPadPx, plotWPx, getPoints()))
                }
            }
        }
    }
}

@Composable
private fun resolveTimeSeriesUnitSuffix(metricType: PlotMetricType, isImperial: Boolean): String = when (metricType) {
    PlotMetricType.WEIGHT -> AthleteMetricsPlotMath.weightUnitLabel(isImperial)
    PlotMetricType.HR_REST,
    PlotMetricType.HR_MAX_RUN,
    PlotMetricType.HR_MAX_BIKE,
    PlotMetricType.LTHR_RUN,
    PlotMetricType.LTHR_BIKE -> stringResource(R.string.hrv_readiness_rhr_axis_unit)
    PlotMetricType.FTP, PlotMetricType.CP -> stringResource(R.string.unit_watt)
    PlotMetricType.W_PRIME -> stringResource(R.string.athlete_profile_unit_kj)
    PlotMetricType.POWER_TO_WEIGHT -> stringResource(R.string.athlete_profile_metric_w_per_kg)
}

private fun DrawScope.drawTimeSeriesGridAndYAxis(
    yAxisLabels: List<Pair<Float, String>>,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float,
    gridColor: Color,
    textPaint: android.graphics.Paint
) {
    val labelX = CHART_Y_LABEL_X_DP.dp.toPx()
    val baselineOffset = CHART_Y_LABEL_BASELINE_OFFSET_DP.dp.toPx()
    val strokePx = CHART_GRID_STROKE_DP.dp.toPx()
    for ((frac, label) in yAxisLabels) {
        val y = topPad + plotH * (1f - frac)
        drawLine(
            color = gridColor,
            start = Offset(leftPad, y),
            end = Offset(leftPad + plotW, y),
            strokeWidth = strokePx
        )
        drawContext.canvas.nativeCanvas.drawText(label, labelX, y + baselineOffset, textPaint)
    }
}

private fun mapTimeSeriesCanvasPoints(
    finitePoints: List<MetricPlotPoint>,
    domain: TimeSeriesDomain,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float
): List<Offset> = finitePoints.map { pt ->
    val x = if (finitePoints.size == 1 || domain.maxTs == domain.minTs) {
        leftPad + plotW * CHART_HALF
    } else {
        leftPad + ((pt.timestampMs - domain.minTs).toDouble() / domain.tsSpan.toDouble()).toFloat() * plotW
    }
    val normY = ((pt.value - domain.yMin) / domain.yRange).toFloat().coerceIn(0f, 1f)
    Offset(x, topPad + plotH * (1f - normY))
}

private fun DrawScope.drawTimeSeriesCurveAndMarkers(
    canvasPoints: List<Offset>,
    topPad: Float,
    plotH: Float,
    lineColor: Color,
    buffers: TimeSeriesDrawBuffers
) {
    if (canvasPoints.size >= 2) {
        buffers.fillPath.reset()
        buffers.fillPath.moveTo(canvasPoints.first().x, topPad + plotH)
        canvasPoints.forEach { buffers.fillPath.lineTo(it.x, it.y) }
        buffers.fillPath.lineTo(canvasPoints.last().x, topPad + plotH)
        buffers.fillPath.close()
        drawPath(
            path = buffers.fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = CHART_AREA_FILL_ALPHA), Color.Transparent),
                startY = topPad,
                endY = topPad + plotH
            )
        )

        buffers.strokePath.reset()
        buffers.strokePath.moveTo(canvasPoints.first().x, canvasPoints.first().y)
        for (i in 1 until canvasPoints.size) {
            buffers.strokePath.lineTo(canvasPoints[i].x, canvasPoints[i].y)
        }
        drawPath(
            path = buffers.strokePath,
            color = lineColor,
            style = Stroke(
                width = CHART_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }

    val radiusPx = CHART_POINT_RADIUS_DP.dp.toPx()
    canvasPoints.forEach { offset ->
        drawCircle(color = lineColor, radius = radiusPx, center = offset)
    }
}

private fun DrawScope.drawTimeSeriesXAxisTicks(
    domain: TimeSeriesDomain,
    pointCount: Int,
    leftPad: Float,
    plotW: Float,
    textPaint: android.graphics.Paint,
    locale: Locale
) {
    val sampleW = maxOf(
        textPaint.measureText(AthleteMetricsPlotMath.formatShortDate(domain.minTs, locale)),
        textPaint.measureText(AthleteMetricsPlotMath.formatShortDate(domain.maxTs, locale))
    )
    val ticks = computeTimeSeriesXAxisTicks(
        minTs = domain.minTs,
        maxTs = domain.maxTs,
        pointCount = pointCount,
        plotW = plotW,
        sampleLabelW = sampleW,
        minGapPx = CHART_TICK_MIN_GAP_DP.dp.toPx(),
        locale = locale
    )
    val yBaseline = size.height - CHART_X_LABEL_BOTTOM_INSET_DP.dp.toPx()
    for ((frac, label) in ticks) {
        val w = textPaint.measureText(label)
        val maxX = (leftPad + plotW - w).coerceAtLeast(leftPad)
        val x = (leftPad + frac * plotW - w * CHART_HALF).coerceIn(leftPad, maxX)
        drawContext.canvas.nativeCanvas.drawText(label, x, yBaseline, textPaint)
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawTimeSeriesScrubOverlay(
    active: MetricPlotPoint,
    domain: TimeSeriesDomain,
    singlePoint: Boolean,
    metricType: PlotMetricType,
    unitSuffix: String,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float,
    cursorColor: Color,
    highlightColor: Color,
    tooltipPaint: android.graphics.Paint,
    dashEffect: PathEffect,
    locale: Locale
) {
    val x = if (singlePoint || domain.maxTs == domain.minTs) {
        leftPad + plotW * CHART_HALF
    } else {
        leftPad + ((active.timestampMs - domain.minTs).toDouble() / domain.tsSpan.toDouble()).toFloat() * plotW
    }
    val normY = ((active.value - domain.yMin) / domain.yRange).toFloat().coerceIn(0f, 1f)
    val y = topPad + plotH * (1f - normY)

    drawLine(
        color = cursorColor.copy(alpha = CHART_CURSOR_ALPHA),
        start = Offset(x, topPad),
        end = Offset(x, topPad + plotH),
        strokeWidth = CHART_CURSOR_STROKE_DP.dp.toPx(),
        pathEffect = dashEffect
    )
    drawCircle(color = highlightColor, radius = CHART_SCRUB_RADIUS_DP.dp.toPx(), center = Offset(x, y))

    val dateStr = AthleteMetricsPlotMath.formatShortDate(active.timestampMs, locale)
    val valStr = formatTimeSeriesAxisValue(active.value, metricType, locale)
    val tooltip = "$dateStr: $valStr $unitSuffix"
    val tooltipW = tooltipPaint.measureText(tooltip)
    val maxTooltipX = (leftPad + plotW - tooltipW).coerceAtLeast(leftPad)
    val tooltipX = (x - tooltipW * CHART_HALF).coerceIn(leftPad, maxTooltipX)
    drawContext.canvas.nativeCanvas.drawText(
        tooltip,
        tooltipX,
        topPad - CHART_TOOLTIP_TOP_OFFSET_DP.dp.toPx(),
        tooltipPaint
    )
}

@Preview(showBackground = true, name = "Metric Chart - Empty Light")
@Composable
private fun AthleteMetricTimeSeriesChartEmptyLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            AthleteMetricTimeSeriesChart(
                points = emptyList(),
                metricType = PlotMetricType.WEIGHT,
                isImperial = false,
                modifier = Modifier.fillMaxWidth().height(190.dp).padding(12.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Metric Chart - Empty Dark AMOLED")
@Composable
private fun AthleteMetricTimeSeriesChartEmptyDarkAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            AthleteMetricTimeSeriesChart(
                points = emptyList(),
                metricType = PlotMetricType.FTP,
                isImperial = false,
                modifier = Modifier.fillMaxWidth().height(190.dp).padding(12.dp)
            )
        }
    }
}
