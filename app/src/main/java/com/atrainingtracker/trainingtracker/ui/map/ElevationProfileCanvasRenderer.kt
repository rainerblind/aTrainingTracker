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

package com.atrainingtracker.trainingtracker.ui.map

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import java.util.Locale

private const val AXIS_LABEL_OFFSET_X = 10f
private const val X_AXIS_LABEL_OFFSET_Y = 45f
private const val TICK_LENGTH_PX = 10f
private const val INITIAL_LAST_Y_SENTINEL = -1000f
private const val ZOOM_ACTIVE_EPSILON = 1.01f
private val TICK_MIN_SPACING = 24.dp
private val TICK_BOUNDARY_CLEARANCE = 10.dp
private val CLIMB_PILL_PADDING_H = 6.dp
private val CLIMB_PILL_PADDING_V = 2.dp
private val CLIMB_PILL_CORNER_RADIUS = 4.dp
private val CLIMB_STEM_OFFSET = 8.dp
private val CLIMB_SAFETY_MARGIN = 2.dp
private val CLIMB_SPAN_BASELINE_OFFSET = 2.dp
private val CLIMB_SPAN_STROKE_WIDTH = 4.dp
private val SCRUB_LABEL_TOP_OFFSET = 4.dp
private val SCRUB_OUTER_DOT_RADIUS = 5.dp
private val SCRUB_INNER_DOT_RADIUS = 3.dp
private val PORTRAIT_HISTOGRAM_WIDTH = 52.dp
private val PORTRAIT_HISTOGRAM_STRIP_START = 3.dp
private val PORTRAIT_HISTOGRAM_STRIP_INSET = 8.dp
private val PORTRAIT_HISTOGRAM_MIN_WIDTH = 10.dp

internal data class ElevationDrawRenderContext(
    val cachedData: CachedProfileData,
    val cachedCurve: CachedElevationCurveGeometry,
    val isTimeDomain: Boolean,
    val currentStartDist: Double,
    val visibleSpan: Double,
    val currentZoomScale: Float,
    val unit: MyUnits,
    val currentLocale: Locale,
    val showZoomControls: Boolean,
    val effectiveTopPadding: Dp,
    val cachedClimbs: List<CachedClimbDrawData>,
    val climbBadgePaints: Map<ClimbCategory, CachedClimbBadgePaints>,
    val climbCategoryLabels: Map<ClimbCategory, String>,
    val activeOverlaySeries: List<TelemetrySourceSeries>,
    val allOverlaySeries: List<TelemetrySourceSeries>,
    val colorScheme: ColorScheme,
    val textPaint: Paint,
    val highlightPaint: Paint,
    val altitudeFormatter: AltitudeFormatter,
    val distanceFormatter: DistanceFormatter,
    val markerDashEffect: PathEffect
)

internal fun DrawScope.drawElevationProfileScene(
    ctx: ElevationDrawRenderContext,
    sanitizedPathPoints: List<PathPoint>,
    currentDistance: Double?
) {
    val width = size.width
    val height = size.height
    drawElevationAxesAndBadges(ctx, width, height)
    clipRect(left = 0f, top = 0f, right = width, bottom = height) {
        for (run in ctx.cachedCurve.runs) {
            drawPath(run.fillPath, run.color.copy(alpha = TTAlpha.Disabled))
        }
        for (run in ctx.cachedCurve.runs) {
            drawPath(run.strokePath, run.color, style = ctx.cachedCurve.stroke)
        }
        if (!ctx.isTimeDomain && ctx.cachedClimbs.isNotEmpty()) {
            drawElevationClimbSpanBars(ctx, width, height)
        }
        for (overlayCurve in ctx.cachedCurve.overlayCurves) {
            drawPath(
                path = overlayCurve.path,
                color = overlayCurve.color,
                style = overlayCurve.stroke
            )
        }
    }
    if (currentDistance != null) {
        drawElevationScrubIndicator(ctx, sanitizedPathPoints, currentDistance, width, height)
    }
}

private fun DrawScope.drawElevationAxesAndBadges(
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    drawIntoCanvas { canvas ->
        val nativeCanvas = canvas.nativeCanvas
        drawElevationEndpointLabels(nativeCanvas, ctx, width, height)
        drawElevationXAxisTicks(nativeCanvas, ctx, width, height)
        drawElevationYAxisGrid(nativeCanvas, ctx, width, height)
        if (!ctx.isTimeDomain && ctx.cachedClimbs.isNotEmpty()) {
            drawElevationClimbSummitBadges(nativeCanvas, ctx, width, height)
        }
    }
}

private fun DrawScope.drawElevationEndpointLabels(
    nativeCanvas: android.graphics.Canvas,
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    val minAltLabel = ctx.altitudeFormatter.format_with_units(ctx.cachedData.minAlt)
    val maxAltLabel = ctx.altitudeFormatter.format_with_units(ctx.cachedData.maxAlt)
    val minAltWidth = ctx.highlightPaint.measureText(minAltLabel)
    val maxAltWidth = ctx.highlightPaint.measureText(maxAltLabel)
    nativeCanvas.drawText(minAltLabel, -minAltWidth - AXIS_LABEL_OFFSET_X, height, ctx.highlightPaint)
    nativeCanvas.drawText(
        maxAltLabel,
        -maxAltWidth - AXIS_LABEL_OFFSET_X,
        ctx.highlightPaint.textSize,
        ctx.highlightPaint
    )

    val endVal = ctx.currentStartDist + ctx.visibleSpan
    val endLabel = if (ctx.isTimeDomain) {
        ElevationProfileZoomMath.formatTimeTick(endVal.toLong())
    } else {
        ctx.distanceFormatter.format_with_units(endVal)
    }
    val endLabelWidth = ctx.highlightPaint.measureText(endLabel)
    nativeCanvas.drawText(endLabel, width - endLabelWidth, height + X_AXIS_LABEL_OFFSET_Y, ctx.highlightPaint)
}

private fun DrawScope.drawElevationXAxisTicks(
    nativeCanvas: android.graphics.Canvas,
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    val endVal = ctx.currentStartDist + ctx.visibleSpan
    val endLabel = formatElevationAxisValue(ctx, endVal)
    val endLabelWidth = ctx.highlightPaint.measureText(endLabel)
    val minSpacingPx = TICK_MIN_SPACING.toPx()
    val boundaryClearancePx = TICK_BOUNDARY_CLEARANCE.toPx()
    val isZoomedOrSliced = ctx.currentZoomScale > ZOOM_ACTIVE_EPSILON || ctx.currentStartDist > 1.0
    val startLabelWidth = if (isZoomedOrSliced) {
        val startLabel = formatElevationAxisValue(ctx, ctx.currentStartDist)
        nativeCanvas.drawText(startLabel, 0f, height + X_AXIS_LABEL_OFFSET_Y, ctx.highlightPaint)
        ctx.highlightPaint.measureText(startLabel)
    } else {
        0f
    }

    val startClearanceThreshold = if (isZoomedOrSliced) startLabelWidth + boundaryClearancePx else boundaryClearancePx
    val endClearanceThreshold = width - endLabelWidth - boundaryClearancePx
    val initialLastDrawnRightX = if (isZoomedOrSliced) startLabelWidth else -1f
    val xAxisStep = resolveElevationXAxisStep(ctx, width, minSpacingPx)

    drawXAxisTicks(
        startValue = ctx.currentStartDist,
        visibleSpan = ctx.visibleSpan,
        step = xAxisStep,
        plotStartX = 0f,
        plotWidth = width,
        paint = ctx.textPaint,
        labelY = height + X_AXIS_LABEL_OFFSET_Y,
        initialLastDrawnRightX = initialLastDrawnRightX,
        formatLabel = { value ->
            if (ctx.isTimeDomain) {
                ElevationProfileZoomMath.formatTimeTick(value.toLong())
            } else {
                formatElevationDistanceTickLabel(value, ctx.visibleSpan, ctx.unit, ctx.currentLocale)
            }
        },
        shouldRenderLabel = { labelLeft, labelRight, lastDrawnRightX ->
            ElevationProfileZoomMath.shouldRenderTickLabel(
                labelLeft = labelLeft, labelRight = labelRight, lastDrawnRightX = lastDrawnRightX,
                startClearanceThreshold = startClearanceThreshold,
                endClearanceThreshold = endClearanceThreshold, minSpacing = minSpacingPx
            )
        },
        onLabelRendered = { x, label, labelLeft, labelY ->
            nativeCanvas.drawLine(x, height, x, height - TICK_LENGTH_PX, ctx.textPaint)
            nativeCanvas.drawText(label, labelLeft, labelY, ctx.textPaint)
        }
    )
}

private fun formatElevationAxisValue(ctx: ElevationDrawRenderContext, value: Double): String =
    if (ctx.isTimeDomain) {
        ElevationProfileZoomMath.formatTimeTick(value.toLong())
    } else {
        ctx.distanceFormatter.format_with_units(value)
    }

private fun resolveElevationXAxisStep(
    ctx: ElevationDrawRenderContext,
    width: Float,
    minSpacingPx: Float
): Double = if (ctx.isTimeDomain) {
    ElevationProfileZoomMath.calculateAdaptiveTimeStep(ctx.visibleSpan).toDouble()
} else {
    val sampleTickWidth = ctx.textPaint.measureText("88")
    ElevationProfileZoomMath.resolveReadableDistanceStep(
        visibleDist = ctx.visibleSpan,
        unit = ctx.unit,
        plotWidthPx = width,
        minTickPitchPx = minSpacingPx + sampleTickWidth
    )
}

private fun DrawScope.drawElevationYAxisGrid(
    nativeCanvas: android.graphics.Canvas,
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    var lastY = INITIAL_LAST_Y_SENTINEL
    val gridAltitudes = computeElevationGridAltitudes(
        ctx.cachedData.minAlt,
        ctx.cachedData.maxAlt,
        ctx.cachedData.altStep
    )
    for (currentA in gridAltitudes) {
        val y = height - ((currentA - ctx.cachedData.minAlt) / ctx.cachedData.altRange).toFloat() * height
        if (ElevationProfileZoomMath.shouldRenderYTickLabel(
                y = y,
                canvasHeight = height,
                maxLabelBaselineY = ctx.highlightPaint.textSize,
                lastY = lastY,
                textSize = ctx.textPaint.textSize
            )
        ) {
            nativeCanvas.drawLine(-TICK_LENGTH_PX, y, 0f, y, ctx.textPaint)
            drawLine(
                ctx.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Ghost),
                Offset(0f, y),
                Offset(width, y),
                1.dp.toPx()
            )
            val altText = ctx.altitudeFormatter.format(currentA)
            val altWidth = ctx.textPaint.measureText(altText)
            nativeCanvas.drawText(altText, -altWidth - AXIS_LABEL_OFFSET_X, y + TICK_LENGTH_PX, ctx.textPaint)
            lastY = y
        }
    }
}

private fun DrawScope.drawElevationClimbSummitBadges(
    nativeCanvas: android.graphics.Canvas,
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    val pillPaddingH = CLIMB_PILL_PADDING_H.toPx()
    val pillPaddingV = CLIMB_PILL_PADDING_V.toPx()
    val pillCornerRadius = CLIMB_PILL_CORNER_RADIUS.toPx()
    val stemOffsetPx = CLIMB_STEM_OFFSET.toPx()
    val effectiveTopPaddingPx = ctx.effectiveTopPadding.toPx()
    val safetyMarginPx = CLIMB_SAFETY_MARGIN.toPx()
    val endDist = ctx.currentStartDist + ctx.visibleSpan

    ctx.cachedClimbs.forEach { climbData ->
        val summitDist = climbData.summitDistance
        val paints = ctx.climbBadgePaints[climbData.category]
        if (summitDist != null && paints != null && summitDist in ctx.currentStartDist..endDist) {
            val summitAlt = climbData.summitAltitude ?: ctx.cachedData.minAlt
            val summitX = ElevationProfileZoomMath.distanceToCanvasX(
                summitDist, ctx.currentStartDist, ctx.visibleSpan, width
            )
            val summitY = height - (((summitAlt - ctx.cachedData.minAlt) / ctx.cachedData.altRange).toFloat() * height)
            val badgeText = ctx.climbCategoryLabels[climbData.category].orEmpty()
            val textWidth = paints.badgePaint.measureText(badgeText)
            val pillHeight = paints.badgePaint.textSize + pillPaddingV * 2
            val pillWidth = textWidth + pillPaddingH * 2
            val unconstrainedPillTop = summitY - stemOffsetPx - pillHeight
            val pillTop = ElevationProfileZoomMath.calculateClampedPillTop(
                unconstrainedPillTop = unconstrainedPillTop,
                effectiveTopPaddingPx = effectiveTopPaddingPx,
                safetyMarginPx = safetyMarginPx
            )
            val pillBottom = pillTop + pillHeight
            val pillLeft = ElevationProfileZoomMath.calculateClampedPillLeft(
                summitXPx = summitX,
                pillWidthPx = pillWidth,
                canvasWidthPx = width,
                safetyMarginPx = safetyMarginPx
            )
            val pillRight = pillLeft + pillWidth

            nativeCanvas.drawLine(summitX, summitY, summitX, pillBottom, paints.stemPaint)
            nativeCanvas.drawRoundRect(
                pillLeft, pillTop, pillRight, pillBottom, pillCornerRadius, pillCornerRadius, paints.bgPaint
            )
            val textY = pillBottom - pillPaddingV - paints.badgePaint.descent()
            nativeCanvas.drawText(badgeText, (pillLeft + pillRight) / 2f, textY, paints.badgePaint)
        }
    }
}

private fun DrawScope.drawElevationClimbSpanBars(
    ctx: ElevationDrawRenderContext,
    width: Float,
    height: Float
) {
    val baselineY = height - CLIMB_SPAN_BASELINE_OFFSET.toPx()
    val climbStrokePx = CLIMB_SPAN_STROKE_WIDTH.toPx()
    val endDist = ctx.currentStartDist + ctx.visibleSpan

    for (climbData in ctx.cachedClimbs) {
        val cStart = climbData.startDistance
        val cEnd = climbData.endDistance
        if (cStart == null || cEnd == null || !isClimbSpanVisible(cStart, cEnd, ctx.currentStartDist, endDist)) {
            continue
        }
        val x1 = ElevationProfileZoomMath.distanceToCanvasX(
            cStart, ctx.currentStartDist, ctx.visibleSpan, width
        ).coerceIn(0f, width)
        val x2 = ElevationProfileZoomMath.distanceToCanvasX(
            cEnd, ctx.currentStartDist, ctx.visibleSpan, width
        ).coerceIn(0f, width)
        if (x2 > x1) {
            drawLine(
                color = climbData.bgColor,
                start = Offset(x1, baselineY),
                end = Offset(x2, baselineY),
                strokeWidth = climbStrokePx,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun isClimbSpanVisible(cStart: Double, cEnd: Double, windowStart: Double, windowEnd: Double): Boolean =
    cEnd >= windowStart && cStart <= windowEnd

private fun DrawScope.drawElevationScrubIndicator(
    ctx: ElevationDrawRenderContext,
    sanitizedPathPoints: List<PathPoint>,
    dist: Double,
    width: Float,
    height: Float
) {
    val activeIndex = TelemetryChartSearch.findFloorIndex(sanitizedPathPoints, dist, isTimeDomain = false)
        .coerceAtLeast(0)
    val activePoint = sanitizedPathPoints.getOrNull(activeIndex) ?: sanitizedPathPoints.firstOrNull()
    val interAlt = interpolateElevationAtDistance(sanitizedPathPoints, activeIndex, dist)
    val markerVal = if (ctx.isTimeDomain) (activePoint?.timeSec?.toDouble() ?: 0.0) else dist
    if (markerVal !in ctx.currentStartDist..(ctx.currentStartDist + ctx.visibleSpan)) return

    val markerAlt = interAlt ?: ctx.cachedData.minAlt
    val markerX = ElevationProfileZoomMath.distanceToCanvasX(markerVal, ctx.currentStartDist, ctx.visibleSpan, width)
    val markerY = height - (((markerAlt - ctx.cachedData.minAlt) / ctx.cachedData.altRange).toFloat() * height)

    drawLine(
        color = ctx.colorScheme.primary,
        start = Offset(markerX, 0f),
        end = Offset(markerX, height),
        strokeWidth = 1.dp.toPx(),
        pathEffect = ctx.markerDashEffect
    )
    if (!ctx.showZoomControls) {
        drawIntoCanvas { canvas ->
            val altStr = if (interAlt != null) ctx.altitudeFormatter.format_with_units(interAlt) else "--"
            val combinedLabel = "${ctx.distanceFormatter.format_with_units(dist)} | $altStr"
            val lWidth = ctx.highlightPaint.measureText(combinedLabel)
            canvas.nativeCanvas.drawText(
                combinedLabel,
                (markerX - lWidth / 2f).coerceIn(0f, (width - lWidth).coerceAtLeast(0f)),
                -SCRUB_LABEL_TOP_OFFSET.toPx(),
                ctx.highlightPaint
            )
        }
    }
    drawCircle(ctx.colorScheme.onSurface, SCRUB_OUTER_DOT_RADIUS.toPx(), Offset(markerX, markerY))
    drawCircle(ctx.colorScheme.primary, SCRUB_INNER_DOT_RADIUS.toPx(), Offset(markerX, markerY))
    if (ctx.activeOverlaySeries.isNotEmpty()) {
        drawElevationOverlayScrubDots(
            activeOverlaySeries = ctx.activeOverlaySeries,
            allOverlaySeries = ctx.allOverlaySeries,
            targetValue = markerVal,
            isTimeDomain = ctx.isTimeDomain,
            markerX = markerX,
            minAlt = ctx.cachedData.minAlt,
            altRange = ctx.cachedData.altRange,
            height = height
        )
    }
}

internal fun interpolateElevationAtDistance(
    sanitizedPathPoints: List<PathPoint>,
    activeIndex: Int,
    distance: Double
): Double? {
    val pLeft = sanitizedPathPoints[activeIndex]
    val pRight = sanitizedPathPoints.getOrNull(activeIndex + 1)
    val leftAlt = pLeft.altitude
    val rightAlt = pRight?.altitude
    val hasValidSpan = pRight != null && pRight.distance > pLeft.distance
    return if (hasValidSpan && leftAlt != null && rightAlt != null) {
        leftAlt + ((distance - pLeft.distance) / (pRight.distance - pLeft.distance)) * (rightAlt - leftAlt)
    } else {
        leftAlt ?: rightAlt
    }
}

@Composable
internal fun BoxScope.ElevationPortraitMarginalHistogram(
    altitudeHistogram: List<LinearHistogramBin>,
    minAlt: Double,
    maxAlt: Double,
    totalCanvasHeight: Dp,
    effectiveTopPadding: Dp,
    bottomPadding: Dp
) {
    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .width(PORTRAIT_HISTOGRAM_WIDTH)
            .height(totalCanvasHeight)
            .padding(top = effectiveTopPadding, bottom = bottomPadding)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stripStartPx = PORTRAIT_HISTOGRAM_STRIP_START.toPx()
            val stripWidthPx = (size.width - PORTRAIT_HISTOGRAM_STRIP_INSET.toPx())
                .coerceAtLeast(PORTRAIT_HISTOGRAM_MIN_WIDTH.toPx())
            val chartHeightPx = size.height
            val valRange = (maxAlt - minAlt).coerceAtLeast(1.0)
            fun valueToY(alt: Double): Float {
                val ratio = ((alt - minAlt) / valRange).coerceIn(0.0, 1.0)
                return ((1.0 - ratio) * chartHeightPx).toFloat()
            }
            drawMarginalHistogramBars(
                bins = altitudeHistogram,
                dataMin = minAlt,
                dataMax = maxAlt,
                stripStartPx = stripStartPx,
                stripWidthPx = stripWidthPx,
                valueToY = ::valueToY,
                rangeMinOf = { it.rangeMin },
                rangeMaxOf = { it.rangeMax },
                durationSecOf = { it.durationSec },
                percentageOf = { it.percentage },
                colorOf = { it.color }
            )
        }
    }
}
