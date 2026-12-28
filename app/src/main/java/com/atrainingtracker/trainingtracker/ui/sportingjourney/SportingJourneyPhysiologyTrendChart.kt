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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.Month
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.roundToInt

private const val PHYS_CANVAS_HEIGHT_DP = 168
private const val PHYS_LEFT_PAD_DP = 52
private const val PHYS_RIGHT_PAD_DP = 12
private const val PHYS_TOP_PAD_DP = 14
private const val PHYS_BOTTOM_PAD_DP = 24
private const val PHYS_STROKE_WIDTH_DP = 2.5f
private const val PHYS_DOT_RADIUS_DP = 3.5f
private const val PHYS_SELECTED_DOT_RADIUS_DP = 5.5f
private const val PHYS_GRID_ALPHA = 0.45f
private const val PHYS_FILL_TOP_ALPHA = 0.22f
private const val PHYS_FILL_BOTTOM_ALPHA = 0.02f
private const val PHYS_DASH_PX = 6f
private const val PHYS_LABEL_GAP_DP = 6
private const val PHYS_MAX_X_LABELS = 5
private const val PHYS_READOUT_MAX_LINES = 2
private const val PHYS_HALF = 0.5
private const val PHYS_MIN_POINTS_FOR_TREND = 2
private const val PHYS_MIN_AXIS_SPAN = 1e-6

private val PHYS_TICK_FRACTIONS = floatArrayOf(0f, PHYS_HALF.toFloat(), 1f)

private class PhysiologyDrawCache {
    val linePath = Path()
    val fillPath = Path()
    var cachedBrushKeyColor: Color = Color.Unspecified
    var cachedStartY: Float = Float.NaN
    var cachedEndY: Float = Float.NaN
    var cachedFillBrush: Brush? = null

    fun resolveFillBrush(lineColor: Color, fillColors: List<Color>, startY: Float, endY: Float): Brush {
        val existing = cachedFillBrush
        val sameGeometry = cachedStartY == startY && cachedEndY == endY
        if (existing != null && cachedBrushKeyColor == lineColor && sameGeometry) {
            return existing
        }
        val created = Brush.verticalGradient(colors = fillColors, startY = startY, endY = endY)
        cachedBrushKeyColor = lineColor
        cachedStartY = startY
        cachedEndY = endY
        cachedFillBrush = created
        return created
    }
}

private data class NormalizedTrendPoint(
    val xFrac: Float,
    val yFrac: Float,
    val bucketLabel: String
)

private data class PhysiologyTrendDrawSpec(
    val normalizedPoints: List<NormalizedTrendPoint>,
    val bounds: PhysiologyYAxisBounds,
    val metric: PhysiologyTrendMetric,
    val locale: Locale,
    val lineColor: Color,
    val fillColors: List<Color>,
    val gridColor: Color,
    val selectedIndex: Int?,
    val surfaceColor: Color,
    val textMeasurer: TextMeasurer,
    val axisLabelStyle: TextStyle,
    val dashEffect: PathEffect,
    val lineStroke: Stroke,
    val drawCache: PhysiologyDrawCache
)

@Composable
internal fun PhysiologyTrendCanvas(
    points: List<PhysiologyTrendPoint>,
    displayValues: List<Double>,
    bounds: PhysiologyYAxisBounds,
    metric: PhysiologyTrendMetric,
    locale: Locale,
    lineColor: Color,
    palette: TTColor.SportingJourneyPalette,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit
) {
    val drawSpec = rememberPhysiologyTrendDrawSpec(
        points = points,
        displayValues = displayValues,
        bounds = bounds,
        metric = metric,
        locale = locale,
        lineColor = lineColor,
        palette = palette,
        selectedIndex = selectedIndex
    )
    val latestPointCountState = rememberUpdatedState(points.size)
    val latestOnSelectState = rememberUpdatedState(onSelectIndex)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(PHYS_CANVAS_HEIGHT_DP.dp)
            .testTag("sporting_journey_physiology_canvas")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val leftPx = PHYS_LEFT_PAD_DP.dp.toPx()
                    val rightPx = PHYS_RIGHT_PAD_DP.dp.toPx()
                    val plotW = (size.width - leftPx - rightPx).coerceAtLeast(1f)
                    handleTrendPointerGesture(
                        leftPx = leftPx,
                        plotW = plotW,
                        pointCountState = latestPointCountState,
                        onSelectState = latestOnSelectState
                    )
                }
            }
    ) {
        drawPhysiologyTrendChart(drawSpec)
    }
}

@Composable
private fun rememberPhysiologyTrendDrawSpec(
    points: List<PhysiologyTrendPoint>,
    displayValues: List<Double>,
    bounds: PhysiologyYAxisBounds,
    metric: PhysiologyTrendMetric,
    locale: Locale,
    lineColor: Color,
    palette: TTColor.SportingJourneyPalette,
    selectedIndex: Int?
): PhysiologyTrendDrawSpec {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val gridColor = remember(palette.cardBorder) { palette.cardBorder.copy(alpha = PHYS_GRID_ALPHA) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(PHYS_DASH_PX, PHYS_DASH_PX), 0f) }
    val lineStroke = remember(density) {
        Stroke(
            width = with(density) { PHYS_STROKE_WIDTH_DP.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    }
    val fillColors = remember(lineColor) {
        listOf(lineColor.copy(alpha = PHYS_FILL_TOP_ALPHA), lineColor.copy(alpha = PHYS_FILL_BOTTOM_ALPHA))
    }
    val drawCache = remember { PhysiologyDrawCache() }
    val normalizedPoints = remember(points, displayValues, bounds, locale) {
        normalizePhysiologyTrendPoints(points, displayValues, bounds, locale)
    }
    return PhysiologyTrendDrawSpec(
        normalizedPoints = normalizedPoints,
        bounds = bounds,
        metric = metric,
        locale = locale,
        lineColor = lineColor,
        fillColors = fillColors,
        gridColor = gridColor,
        selectedIndex = selectedIndex,
        surfaceColor = palette.cardSurface,
        textMeasurer = textMeasurer,
        axisLabelStyle = axisLabelStyle,
        dashEffect = dashEffect,
        lineStroke = lineStroke,
        drawCache = drawCache
    )
}

private fun normalizePhysiologyTrendPoints(
    points: List<PhysiologyTrendPoint>,
    displayValues: List<Double>,
    bounds: PhysiologyYAxisBounds,
    locale: Locale
): List<NormalizedTrendPoint> {
    val safeMin = if (bounds.minValue.isFinite()) bounds.minValue else 0.0
    val safeMax = (if (bounds.maxValue.isFinite()) bounds.maxValue else safeMin + 1.0)
        .coerceAtLeast(safeMin)
    val span = (safeMax - safeMin).coerceAtLeast(PHYS_MIN_AXIS_SPAN)
    return points.mapIndexed { index, pt ->
        val xFrac = if (points.size <= 1) {
            PHYS_HALF.toFloat()
        } else {
            index.toFloat() / (points.size - 1).toFloat()
        }
        val value = displayValues.getOrElse(index) { pt.value }
        val clampedVal = if (value.isFinite()) value.coerceIn(safeMin, safeMax) else safeMin
        val rawNorm = (clampedVal - safeMin) / span
        val yFrac = if (rawNorm.isFinite()) rawNorm.toFloat().coerceIn(0f, 1f) else 0f
        NormalizedTrendPoint(xFrac = xFrac, yFrac = yFrac, bucketLabel = formatBucketLabel(pt, locale))
    }
}

private suspend fun AwaitPointerEventScope.handleTrendPointerGesture(
    leftPx: Float,
    plotW: Float,
    pointCountState: State<Int>,
    onSelectState: State<(Int?) -> Unit>
) {
    val down = awaitFirstDown(requireUnconsumed = false)
    val touchSlop = viewConfiguration.touchSlop
    var lastX = down.position.x
    var lastY = down.position.y
    var isScrubbing = false
    var isVertical = false
    var tracking = true
    while (tracking) {
        val pointer = awaitPointerEvent().changes.firstOrNull { it.pressed }
        if (pointer == null) {
            if (!isVertical && !isScrubbing &&
                ChartGestureDisambiguator.isSubSlop(lastX - down.position.x, lastY - down.position.y, touchSlop)
            ) {
                onSelectState.value(resolveNearestPointIndex(down.position.x, leftPx, plotW, pointCountState.value))
            }
            tracking = false
            continue
        }
        lastX = pointer.position.x
        lastY = pointer.position.y
        val dx = lastX - down.position.x
        val dy = lastY - down.position.y
        if (!isScrubbing && !isVertical) {
            isVertical = ChartGestureDisambiguator.isDominantVertical(dx, dy, touchSlop)
            isScrubbing = !isVertical && ChartGestureDisambiguator.isDominantHorizontal(dx, dy, touchSlop)
        }
        if (isScrubbing) {
            pointer.consume()
            onSelectState.value(resolveNearestPointIndex(lastX, leftPx, plotW, pointCountState.value))
        }
    }
}

private fun DrawScope.drawPhysiologyTrendChart(spec: PhysiologyTrendDrawSpec) {
    val leftPad = PHYS_LEFT_PAD_DP.dp.toPx()
    val rightPad = PHYS_RIGHT_PAD_DP.dp.toPx()
    val topPad = PHYS_TOP_PAD_DP.dp.toPx()
    val bottomPad = PHYS_BOTTOM_PAD_DP.dp.toPx()
    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val baselineY = topPad + plotH
    val safeMin = if (spec.bounds.minValue.isFinite()) spec.bounds.minValue else 0.0
    val safeMax = (if (spec.bounds.maxValue.isFinite()) spec.bounds.maxValue else safeMin + 1.0)
        .coerceAtLeast(safeMin)
    val span = (safeMax - safeMin).coerceAtLeast(PHYS_MIN_AXIS_SPAN)

    drawYAxisGridAndLabels(spec, leftPad, topPad, plotW, plotH, safeMin, span)
    drawTrendAreaAndLine(spec, leftPad, plotW, plotH, baselineY)
    drawTrendPoints(spec, leftPad, plotW, plotH, baselineY)
    drawXAxisLabels(spec, leftPad, plotW, baselineY)
}

private fun DrawScope.drawYAxisGridAndLabels(
    spec: PhysiologyTrendDrawSpec,
    leftPad: Float,
    topPad: Float,
    plotW: Float,
    plotH: Float,
    minVal: Double,
    span: Double
) {
    val gapPx = PHYS_LABEL_GAP_DP.dp.toPx()
    for (frac in PHYS_TICK_FRACTIONS) {
        val y = topPad + (1f - frac) * plotH
        drawLine(
            color = spec.gridColor,
            start = Offset(leftPad, y),
            end = Offset(leftPad + plotW, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = if (frac > 0f) spec.dashEffect else null
        )
        val tickValue = minVal + span * frac.toDouble()
        val label = formatAxisTickValue(tickValue, spec.metric, spec.locale)
        val measured = spec.textMeasurer.measure(label, spec.axisLabelStyle)
        val xPos = (leftPad - gapPx - measured.size.width).coerceAtLeast(0f)
        val maxY = (size.height - measured.size.height).coerceAtLeast(0f)
        val yPos = (y - measured.size.height / 2f).coerceIn(0f, maxY)
        drawText(measured, topLeft = Offset(xPos, yPos))
    }
}

private fun DrawScope.drawTrendAreaAndLine(
    spec: PhysiologyTrendDrawSpec,
    leftPad: Float,
    plotW: Float,
    plotH: Float,
    baselineY: Float
) {
    val pts = spec.normalizedPoints
    if (pts.size < PHYS_MIN_POINTS_FOR_TREND) return
    val linePath = spec.drawCache.linePath
    val fillPath = spec.drawCache.fillPath
    linePath.reset()
    fillPath.reset()
    var minY = Float.POSITIVE_INFINITY
    val firstX = leftPad + pts.first().xFrac * plotW
    val firstY = baselineY - pts.first().yFrac * plotH
    linePath.moveTo(firstX, firstY)
    minY = minOf(minY, firstY)
    var lastX = firstX
    for (i in 1 until pts.size) {
        val px = leftPad + pts[i].xFrac * plotW
        val py = baselineY - pts[i].yFrac * plotH
        linePath.lineTo(px, py)
        minY = minOf(minY, py)
        lastX = px
    }
    fillPath.addPath(linePath)
    fillPath.lineTo(lastX, baselineY)
    fillPath.lineTo(firstX, baselineY)
    fillPath.close()

    val fillBrush = spec.drawCache.resolveFillBrush(spec.lineColor, spec.fillColors, minY, baselineY)
    drawPath(path = fillPath, brush = fillBrush)
    drawPath(path = linePath, color = spec.lineColor, style = spec.lineStroke)
}

private fun DrawScope.drawTrendPoints(
    spec: PhysiologyTrendDrawSpec,
    leftPad: Float,
    plotW: Float,
    plotH: Float,
    baselineY: Float
) {
    val dotR = PHYS_DOT_RADIUS_DP.dp.toPx()
    val selR = PHYS_SELECTED_DOT_RADIUS_DP.dp.toPx()
    val haloPad = 1.5.dp.toPx()
    spec.normalizedPoints.forEachIndexed { idx, pt ->
        val center = Offset(leftPad + pt.xFrac * plotW, baselineY - pt.yFrac * plotH)
        val r = if (idx == spec.selectedIndex) selR else dotR
        drawCircle(color = spec.surfaceColor, radius = r + haloPad, center = center)
        drawCircle(color = spec.lineColor, radius = r, center = center)
    }
}

private fun DrawScope.drawXAxisLabels(
    spec: PhysiologyTrendDrawSpec,
    leftPad: Float,
    plotW: Float,
    baselineY: Float
) {
    val pts = spec.normalizedPoints
    if (pts.isEmpty()) return
    val step = if (pts.size <= PHYS_MAX_X_LABELS) {
        1
    } else {
        ((pts.size - 1) / (PHYS_MAX_X_LABELS - 1)).coerceAtLeast(1)
    }
    val labelY = baselineY + PHYS_LABEL_GAP_DP.dp.toPx()
    val minGapPx = 4.dp.toPx()
    var lastRightEdge = Float.NEGATIVE_INFINITY
    pts.indices.forEach { idx ->
        val isEndpoint = idx == 0 || idx == pts.lastIndex
        if (!isEndpoint && idx % step != 0) return@forEach
        val measured = spec.textMeasurer.measure(pts[idx].bucketLabel, spec.axisLabelStyle)
        val pointX = leftPad + pts[idx].xFrac * plotW
        val idealX = pointX - measured.size.width / 2f
        val clampedX = idealX.coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
        if (clampedX >= lastRightEdge + minGapPx) {
            drawText(measured, topLeft = Offset(clampedX, labelY))
            lastRightEdge = clampedX + measured.size.width
        }
    }
}

@Composable
internal fun PhysiologyTrendReadout(
    points: List<PhysiologyTrendPoint>,
    selectedIndex: Int?,
    metric: PhysiologyTrendMetric,
    isPowerEf: Boolean,
    isImperial: Boolean,
    locale: Locale
) {
    val text = if (selectedIndex != null && selectedIndex in points.indices) {
        val point = points[selectedIndex]
        val bucketText = formatBucketLabel(point, locale)
        val formattedVal = when (metric) {
            PhysiologyTrendMetric.AEROBIC_EFFICIENCY ->
                formatLocalizedEfValue(point.value, isPowerEf, isImperial, locale)
            PhysiologyTrendMetric.HRV_RMSSD ->
                if (point.value.isFinite()) {
                    stringResource(
                        R.string.sporting_journey_unit_ms_fmt,
                        String.format(locale, "%.0f", point.value)
                    )
                } else {
                    "--"
                }
            PhysiologyTrendMetric.HEART_RATE ->
                if (point.value.isFinite()) {
                    stringResource(
                        R.string.sporting_journey_unit_bpm_fmt,
                        point.value.roundToInt().toString()
                    )
                } else {
                    "--"
                }
        }
        stringResource(R.string.sporting_journey_physiology_trend_readout, bucketText, formattedVal, point.sampleCount)
    } else {
        stringResource(R.string.sporting_journey_physiology_trend_tap_hint)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFeatureSettings = "tnum",
            hyphens = Hyphens.Auto,
            lineBreak = LineBreak.Paragraph
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = PHYS_READOUT_MAX_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("sporting_journey_physiology_trend_readout")
    )
}

private fun resolveNearestPointIndex(
    touchX: Float,
    leftPad: Float,
    plotW: Float,
    count: Int
): Int? = when {
    count <= 0 -> null
    count == 1 -> 0
    else -> {
        val frac = ((touchX - leftPad) / plotW).coerceIn(0f, 1f)
        (frac * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }
}

private fun formatBucketLabel(point: PhysiologyTrendPoint, locale: Locale): String = if (point.isMonthly) {
    val month = Month.of(point.bucketKey.coerceIn(1, Month.DECEMBER.value))
    month.getDisplayName(JavaTextStyle.SHORT, locale).trimEnd('.')
} else {
    point.bucketKey.toString()
}

private fun formatAxisTickValue(
    value: Double,
    metric: PhysiologyTrendMetric,
    locale: Locale
): String {
    val safeVal = if (value.isFinite()) value else 0.0
    return when (metric) {
        PhysiologyTrendMetric.AEROBIC_EFFICIENCY -> String.format(locale, "%.2f", safeVal)
        PhysiologyTrendMetric.HRV_RMSSD, PhysiologyTrendMetric.HEART_RATE -> String.format(locale, "%.0f", safeVal)
    }
}
