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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator

private const val MIN_Y_RANGE = 1e-3
private const val HALF = 0.5f
private const val LONG_SPAN_DAYS = 60L
private const val LONG_SPAN_TICK_STEPS = 3
private const val SHORT_SPAN_TICK_STEPS = 2
private const val CURSOR_LINE_ALPHA = 0.70f
private const val CURSOR_DASH_ON_PX = 6f
private const val CURSOR_DASH_OFF_PX = 4f

internal data class CardioTrendCanvasPalette(
    val pointColor: Color,
    val trendLineColor: Color,
    val gridColor: Color,
    val labelColor: Color,
    val cursorColor: Color,
    val scrubHighlightColor: Color
)

internal data class CardioTrendPlotLayout(
    val leftPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float,
    val yMin: Double,
    val yRange: Double,
    val minTs: Long,
    val maxTs: Long
) {
    val tsSpan: Long get() = (maxTs - minTs).coerceAtLeast(1L)

    fun xFor(timestampMs: Long, singlePoint: Boolean = false): Float =
        if (singlePoint || maxTs == minTs) {
            leftPad + plotW / 2f
        } else {
            leftPad + ((timestampMs - minTs).toDouble() / tsSpan.toDouble()).toFloat() * plotW
        }

    fun yFor(value: Double): Float {
        val normY = ((value - yMin) / yRange).toFloat().coerceIn(0f, 1f)
        return topPad + plotH * (1f - normY)
    }
}

internal fun DrawScope.buildCardioPlotLayout(
    points: List<CardioPlotPoint>,
    yDomain: Pair<Double, Double>,
    metric: CardioTrendMetric,
    textPaint: android.graphics.Paint
): CardioTrendPlotLayout {
    val yRange = (yDomain.second - yDomain.first).coerceAtLeast(MIN_Y_RANGE)
    val maxYLabelW = (0..2).maxOf { i ->
        val label = CardioPowerTrendsPlotMath.formatYAxisValue(yDomain.first + (i / 2.0) * yRange, metric)
        textPaint.measureText(label)
    }
    val leftPad = maxOf(54.dp.toPx(), maxYLabelW + 10.dp.toPx())
    return CardioTrendPlotLayout(
        leftPad = leftPad,
        topPad = 16.dp.toPx(),
        plotW = (size.width - leftPad - 14.dp.toPx()).coerceAtLeast(1f),
        plotH = (size.height - 16.dp.toPx() - 24.dp.toPx()).coerceAtLeast(1f),
        yMin = yDomain.first,
        yRange = yRange,
        minTs = points.first().timestampMs,
        maxTs = points.last().timestampMs
    )
}

internal fun Modifier.cardioTrendScrubInput(
    getPoints: () -> List<CardioPlotPoint>,
    getTouchSlop: () -> Float,
    getLeftPadPx: () -> Float?,
    onScrubChange: (CardioPlotPoint?) -> Unit
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var isDragging = false
        var isVerticalScrolling = false

        val leftPad = getLeftPadPx() ?: 54.dp.toPx()
        val plotW = (size.width - leftPad - 14.dp.toPx()).coerceAtLeast(1f)
        CardioPowerTrendsPlotMath.findNearestPoint(down.position.x, leftPad, plotW, getPoints())
            ?.let(onScrubChange)

        while (true) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                onScrubChange(null)
                break
            }
            if (pressed.size == 1) {
                val pointer = pressed[0]
                val diffX = pointer.position.x - down.position.x
                val diffY = pointer.position.y - down.position.y
                if (!isDragging && !isVerticalScrolling) {
                    val slop = getTouchSlop()
                    if (ChartGestureDisambiguator.isDominantVertical(diffX, diffY, slop)) {
                        isVerticalScrolling = true
                        onScrubChange(null)
                    } else if (ChartGestureDisambiguator.isDominantHorizontal(diffX, diffY, slop)) {
                        isDragging = true
                    }
                }
                if (isDragging) {
                    pointer.consume()
                    onScrubChange(
                        CardioPowerTrendsPlotMath.findNearestPoint(pointer.position.x, leftPad, plotW, getPoints())
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawCardioGridAndYAxis(
    layout: CardioTrendPlotLayout,
    metric: CardioTrendMetric,
    gridColor: Color,
    textPaint: android.graphics.Paint
) {
    val gridSteps = 2
    for (i in 0..gridSteps) {
        val frac = i.toFloat() / gridSteps.toFloat()
        val y = layout.topPad + layout.plotH * (1f - frac)
        drawLine(
            color = gridColor,
            start = Offset(layout.leftPad, y),
            end = Offset(layout.leftPad + layout.plotW, y),
            strokeWidth = 1.dp.toPx()
        )
        val label = CardioPowerTrendsPlotMath.formatYAxisValue(layout.yMin + frac * layout.yRange, metric)
        drawContext.canvas.nativeCanvas.drawText(label, 4.dp.toPx(), y + 4.dp.toPx(), textPaint)
    }
}

internal fun DrawScope.drawCardioScatterPoints(
    layout: CardioTrendPlotLayout,
    points: List<CardioPlotPoint>,
    pointColor: Color
) {
    val singlePoint = points.size == 1
    val radius = 3.5.dp.toPx()
    points.forEach { pt ->
        drawCircle(
            color = pointColor,
            radius = radius,
            center = Offset(layout.xFor(pt.timestampMs, singlePoint), layout.yFor(pt.value))
        )
    }
}

internal fun DrawScope.drawCardioRollingCurve(
    layout: CardioTrendPlotLayout,
    rollingPoints: List<CardioPlotPoint>,
    trendLineColor: Color
) {
    if (rollingPoints.size < 2) return
    val canvasTrendPoints = rollingPoints.map { pt ->
        Offset(layout.xFor(pt.timestampMs), layout.yFor(pt.value))
    }
    val strokePath = Path().apply {
        moveTo(canvasTrendPoints.first().x, canvasTrendPoints.first().y)
        for (i in 1 until canvasTrendPoints.size) {
            lineTo(canvasTrendPoints[i].x, canvasTrendPoints[i].y)
        }
    }
    drawPath(
        path = strokePath,
        color = trendLineColor,
        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

internal fun DrawScope.drawCardioXAxisTicks(
    layout: CardioTrendPlotLayout,
    pointCount: Int,
    textPaint: android.graphics.Paint
) {
    val yBaseline = size.height - 4.dp.toPx()
    if (pointCount == 1 || layout.minTs == layout.maxTs) {
        val dateStr = CardioPowerTrendsPlotMath.formatAxisDate(layout.minTs, layout.tsSpan)
        val w = textPaint.measureText(dateStr)
        val drawX = (layout.leftPad + layout.plotW * HALF - w * HALF).coerceAtLeast(layout.leftPad)
        drawContext.canvas.nativeCanvas.drawText(dateStr, drawX, yBaseline, textPaint)
        return
    }
    val desiredSteps = if (layout.tsSpan > LONG_SPAN_DAYS * CardioPowerTrendsPlotMath.MILLIS_PER_DAY) {
        LONG_SPAN_TICK_STEPS
    } else {
        SHORT_SPAN_TICK_STEPS
    }
    val sampleLabelW = maxOf(
        textPaint.measureText(CardioPowerTrendsPlotMath.formatAxisDate(layout.minTs, layout.tsSpan)),
        textPaint.measureText(CardioPowerTrendsPlotMath.formatAxisDate(layout.maxTs, layout.tsSpan))
    )
    val maxFittingSteps = (layout.plotW / (sampleLabelW + 10.dp.toPx())).toInt().coerceAtLeast(1)
    val tickSteps = minOf(desiredSteps, maxFittingSteps)
    for (k in 0..tickSteps) {
        val frac = k.toFloat() / tickSteps.toFloat()
        val tickTs = layout.minTs + (layout.tsSpan * frac).toLong()
        val x = layout.leftPad + frac * layout.plotW
        val dateStr = CardioPowerTrendsPlotMath.formatAxisDate(tickTs, layout.tsSpan)
        val w = textPaint.measureText(dateStr)
        val maxDrawX = (layout.leftPad + layout.plotW - w).coerceAtLeast(layout.leftPad)
        val drawX = (x - w * HALF).coerceIn(layout.leftPad, maxDrawX)
        drawContext.canvas.nativeCanvas.drawText(dateStr, drawX, yBaseline, textPaint)
    }
}

internal fun DrawScope.drawCardioScrubTooltip(
    layout: CardioTrendPlotLayout,
    activeScrub: CardioPlotPoint,
    metric: CardioTrendMetric,
    palette: CardioTrendCanvasPalette
) {
    val cursorX = layout.xFor(activeScrub.timestampMs)
    val cursorY = layout.yFor(activeScrub.value)
    drawLine(
        color = palette.cursorColor.copy(alpha = CURSOR_LINE_ALPHA),
        start = Offset(cursorX, layout.topPad),
        end = Offset(cursorX, layout.topPad + layout.plotH),
        strokeWidth = 1.5.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(CURSOR_DASH_ON_PX, CURSOR_DASH_OFF_PX), 0f)
    )
    drawCircle(color = palette.scrubHighlightColor, radius = 5.dp.toPx(), center = Offset(cursorX, cursorY))

    val dateStr = CardioPowerTrendsPlotMath.formatAxisDate(activeScrub.timestampMs, layout.tsSpan)
    val valStr = CardioPowerTrendsPlotMath.formatYAxisValue(activeScrub.value, metric)
    val tooltipText = "$dateStr: $valStr"
    val tooltipPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        color = palette.labelColor.toArgb()
        textSize = 10.sp.toPx()
        isFakeBoldText = true
    }
    val tooltipW = tooltipPaint.measureText(tooltipText)
    val maxTooltipX = (layout.leftPad + layout.plotW - tooltipW).coerceAtLeast(layout.leftPad)
    val tooltipX = (cursorX - tooltipW * HALF).coerceIn(layout.leftPad, maxTooltipX)
    drawContext.canvas.nativeCanvas.drawText(tooltipText, tooltipX, layout.topPad - 3.dp.toPx(), tooltipPaint)
}
