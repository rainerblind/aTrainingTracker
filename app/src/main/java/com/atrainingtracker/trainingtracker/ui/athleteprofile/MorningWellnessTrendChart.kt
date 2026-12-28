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

@file:Suppress("MagicNumber")

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DARK_LUMINANCE_THRESHOLD = 0.5
private const val LEFT_PAD_DP = 40f
private const val RIGHT_PAD_DP = 10f
private const val TOP_PAD_DP = 4f
private const val LANE_HEADER_DP = 14f
private const val LANE_GAP_DP = 12f
private const val SLEEP_LANE_HEIGHT_DP = 92f
private const val RATINGS_LANE_HEIGHT_DP = 104f
private const val CONTEXT_LANE_HEIGHT_DP = 46f
private const val X_AXIS_HEIGHT_DP = 22f
private const val COMPACT_SLOT_THRESHOLD_DP = 14f
private const val RATING_MIN = 1f
private const val RATING_MAX = 5f
private const val RATING_SPAN = 4f
private const val SLEEP_TICK_STEP = 4
private const val ALCOHOL_ROW_HEIGHT_DP = 18f
private const val TAG_ROW_GAP_DP = 4f
private const val HALF = 0.5f
private const val TAG_KIND_SICK = 0
private const val TAG_KIND_INJURED = 1
private const val TAG_KIND_TRAVEL = 2
private const val TAG_KIND_REST = 3

private data class WellnessPlotLayout(
    val leftPad: Float,
    val plotW: Float,
    val slotW: Float
) {
    fun centerX(index: Int): Float = leftPad + slotW * (index + HALF)
}

private data class WellnessLaneBounds(
    val sleepTop: Float?,
    val sleepBottom: Float?,
    val ratingsTop: Float?,
    val ratingsBottom: Float?,
    val contextTop: Float?,
    val contextBottom: Float?,
    val xAxisTop: Float
)

private class WellnessDrawBuffers(
    val axisPaint: Paint,
    val laneHeaderPaint: Paint,
    val targetPaint: Paint,
    val alcoholPaint: Paint,
    val alcoholNormalTextPx: Float,
    val alcoholSelectedTextPx: Float,
    val xAxisDateFormatter: DateTimeFormatter
) {
    val reusablePath = Path()
    val cursorDashEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
    val targetDashEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f), 0f)
}

private data class WellnessCanvasStyle(
    val palette: TTColor.WellnessChartPalette,
    val surfaceColor: Color,
    val primaryColor: Color,
    val gridColor: Color,
    val labelColor: Color,
    val cursorColor: Color,
    val sleepLaneLabel: String,
    val ratingsLaneLabel: String,
    val tagsLaneLabel: String,
    val sleepAxisHoursIntFmt: String,
    val sleepAxisHoursDecimalFmt: String,
    val locale: Locale,
    val buffers: WellnessDrawBuffers
)

private enum class RatingMarkerShape {
    RING_CIRCLE,
    SOLID_CIRCLE,
    DIAMOND
}

private data class RatingSeriesRenderSpec(
    val color: Color,
    val shape: RatingMarkerShape,
    val valueSelector: (MorningWellnessDayPoint) -> Int?
)

/**
 * Computes total portrait height for [MorningWellnessTrendCanvas] based strictly on enabled lanes.
 */
internal fun calculateWellnessCanvasHeight(visibility: MorningWellnessVisibilityConfig): Dp {
    var totalDp = TOP_PAD_DP
    var laneCount = 0
    if (visibility.showSleepLane) {
        totalDp += LANE_HEADER_DP + SLEEP_LANE_HEIGHT_DP
        laneCount++
    }
    if (visibility.showRatingsLane) {
        if (laneCount > 0) totalDp += LANE_GAP_DP
        totalDp += LANE_HEADER_DP + RATINGS_LANE_HEIGHT_DP
        laneCount++
    }
    if (visibility.showContextLane) {
        if (laneCount > 0) totalDp += LANE_GAP_DP
        totalDp += LANE_HEADER_DP + CONTEXT_LANE_HEIGHT_DP
        laneCount++
    }
    return (totalDp + X_AXIS_HEIGHT_DP).dp
}

/**
 * Shared-axis 3-lane Canvas chart rendering Sleep Duration bars, Subjective Ratings (1–5) smooth
 * curves, and Context Tags & Quantified Alcohol strips with gesture-safe horizontal scrubbing
 * (`REQ-HRV-056.2`, `REQ-HRV-056.3`, `REQ-HRV-056.4`).
 */
@Composable
fun MorningWellnessTrendCanvas(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    onSelectDayIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val style = rememberWellnessCanvasStyle()
    val dayCountState by rememberUpdatedState(series.days.size)
    val currentSelectedState by rememberUpdatedState(selectedDayIndex)
    val onSelectState by rememberUpdatedState(onSelectDayIndex)
    val canvasHeight = calculateWellnessCanvasHeight(series.visibility)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(canvasHeight)
            .testTag("wellness_trend_canvas")
            .pointerInput(series.timeRange, series.days.size) {
                detectWellnessHorizontalScrub(
                    touchSlop = touchSlop,
                    dayCountProvider = { dayCountState },
                    previousSelectedProvider = { currentSelectedState },
                    onSelectDay = { onSelectState(it) }
                )
            }
    ) {
        drawWellnessChart(series = series, selectedDayIndex = selectedDayIndex, style = style)
    }
}

@Composable
private fun rememberWellnessCanvasStyle(): WellnessCanvasStyle {
    val density = LocalDensity.current
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val isDarkTheme = TTColor.relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_LUMINANCE_THRESHOLD
    val palette = TTColor.resolveWellnessPalette(isDarkTheme)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val buffers = remember(density, locale, labelColor, palette.sleepTargetLine) {
        WellnessDrawBuffers(
            axisPaint = Paint().apply {
                isAntiAlias = true
                color = labelColor.toArgb()
                textSize = with(density) { 9.5f.sp.toPx() }
            },
            laneHeaderPaint = Paint().apply {
                isAntiAlias = true
                color = labelColor.toArgb()
                textSize = with(density) { 9.5f.sp.toPx() }
                isFakeBoldText = true
            },
            targetPaint = Paint().apply {
                isAntiAlias = true
                color = palette.sleepTargetLine.toArgb()
                textSize = with(density) { 9f.sp.toPx() }
            },
            alcoholPaint = Paint().apply {
                isAntiAlias = true
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            },
            alcoholNormalTextPx = with(density) { 9f.sp.toPx() },
            alcoholSelectedTextPx = with(density) { 9.5f.sp.toPx() },
            xAxisDateFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
        )
    }
    return WellnessCanvasStyle(
        palette = palette,
        surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        primaryColor = MaterialTheme.colorScheme.primary,
        gridColor = MaterialTheme.colorScheme.outlineVariant,
        labelColor = labelColor,
        cursorColor = MaterialTheme.colorScheme.onSurface,
        sleepLaneLabel = stringResource(R.string.wellness_lane_sleep),
        ratingsLaneLabel = stringResource(R.string.wellness_lane_ratings),
        tagsLaneLabel = stringResource(R.string.wellness_lane_tags),
        sleepAxisHoursIntFmt = stringResource(R.string.wellness_axis_hours_int_fmt),
        sleepAxisHoursDecimalFmt = stringResource(R.string.wellness_axis_hours_decimal_fmt),
        locale = locale,
        buffers = buffers
    )
}

private fun DrawScope.drawWellnessChart(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    style: WellnessCanvasStyle
) {
    if (series.days.isEmpty()) return
    val leftPad = LEFT_PAD_DP.dp.toPx()
    val rightPad = RIGHT_PAD_DP.dp.toPx()
    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val layout = WellnessPlotLayout(leftPad = leftPad, plotW = plotW, slotW = plotW / series.days.size.toFloat())
    val bounds = computeLaneBounds(series.visibility)

    drawSelectedColumnHighlight(selectedDayIndex, series.days.size, layout, bounds, style)
    if (bounds.sleepTop != null && bounds.sleepBottom != null) {
        drawSleepDurationLane(series, selectedDayIndex, layout, bounds.sleepTop, bounds.sleepBottom, style)
    }
    if (bounds.ratingsTop != null && bounds.ratingsBottom != null) {
        drawSubjectiveRatingsLane(series, selectedDayIndex, layout, bounds.ratingsTop, bounds.ratingsBottom, style)
    }
    if (bounds.contextTop != null && bounds.contextBottom != null) {
        drawContextTagsLane(series, selectedDayIndex, layout, bounds.contextTop, bounds.contextBottom, style)
    }
    drawSharedCalendarXAxis(series, layout, bounds.xAxisTop, style)
}

private suspend fun PointerInputScope.detectWellnessHorizontalScrub(
    touchSlop: Float,
    dayCountProvider: () -> Int,
    previousSelectedProvider: () -> Int?,
    onSelectDay: (Int) -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val leftPad = LEFT_PAD_DP.dp.toPx()
        val plotW = (size.width - leftPad - RIGHT_PAD_DP.dp.toPx()).coerceAtLeast(1f)
        val prevIndex = previousSelectedProvider()
        var isHorizontalDrag = false
        var isVerticalScroll = false

        MorningWellnessTrendProjector.findSlotIndexForX(down.position.x, leftPad, plotW, dayCountProvider())
            ?.let(onSelectDay)

        while (true) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size == 1) {
                val pointer = pressed[0]
                val diffX = pointer.position.x - down.position.x
                val diffY = pointer.position.y - down.position.y
                if (!isHorizontalDrag && !isVerticalScroll) {
                    if (ChartGestureDisambiguator.isDominantVertical(diffX, diffY, touchSlop)) {
                        isVerticalScroll = true
                        if (prevIndex != null) onSelectDay(prevIndex)
                    } else if (ChartGestureDisambiguator.isDominantHorizontal(diffX, diffY, touchSlop)) {
                        isHorizontalDrag = true
                    }
                }
                if (isHorizontalDrag) {
                    pointer.consume()
                    MorningWellnessTrendProjector.findSlotIndexForX(
                        pointer.position.x,
                        leftPad,
                        plotW,
                        dayCountProvider()
                    )?.let(onSelectDay)
                }
            }
        }
    }
}

private fun DrawScope.computeLaneBounds(visibility: MorningWellnessVisibilityConfig): WellnessLaneBounds {
    var cursorY = TOP_PAD_DP.dp.toPx()
    var sleepTop: Float? = null
    var sleepBottom: Float? = null
    var ratingsTop: Float? = null
    var ratingsBottom: Float? = null
    var contextTop: Float? = null
    var contextBottom: Float? = null
    val headerPx = LANE_HEADER_DP.dp.toPx()
    val gapPx = LANE_GAP_DP.dp.toPx()

    if (visibility.showSleepLane) {
        sleepTop = cursorY + headerPx
        sleepBottom = sleepTop + SLEEP_LANE_HEIGHT_DP.dp.toPx()
        cursorY = sleepBottom + gapPx
    }
    if (visibility.showRatingsLane) {
        ratingsTop = cursorY + headerPx
        ratingsBottom = ratingsTop + RATINGS_LANE_HEIGHT_DP.dp.toPx()
        cursorY = ratingsBottom + gapPx
    }
    if (visibility.showContextLane) {
        contextTop = cursorY + headerPx
        contextBottom = contextTop + CONTEXT_LANE_HEIGHT_DP.dp.toPx()
        cursorY = contextBottom
    }
    return WellnessLaneBounds(
        sleepTop = sleepTop,
        sleepBottom = sleepBottom,
        ratingsTop = ratingsTop,
        ratingsBottom = ratingsBottom,
        contextTop = contextTop,
        contextBottom = contextBottom,
        xAxisTop = contextBottom ?: ratingsBottom ?: sleepBottom ?: cursorY
    )
}

private fun DrawScope.drawSelectedColumnHighlight(
    selectedIndex: Int?,
    dayCount: Int,
    layout: WellnessPlotLayout,
    bounds: WellnessLaneBounds,
    style: WellnessCanvasStyle
) {
    val topY = bounds.sleepTop ?: bounds.ratingsTop ?: bounds.contextTop
    val bottomY = bounds.contextBottom ?: bounds.ratingsBottom ?: bounds.sleepBottom
    val validIndex = selectedIndex?.takeIf { it in 0 until dayCount }
    if (validIndex == null || topY == null || bottomY == null) return
    val slotLeft = layout.leftPad + validIndex * layout.slotW
    val centerX = layout.centerX(validIndex)

    drawRect(
        color = style.primaryColor.copy(alpha = 0.11f),
        topLeft = Offset(slotLeft, topY),
        size = Size(layout.slotW, (bottomY - topY).coerceAtLeast(1f))
    )
    drawLine(
        color = style.cursorColor.copy(alpha = 0.60f),
        start = Offset(centerX, topY),
        end = Offset(centerX, bottomY),
        strokeWidth = 1.dp.toPx(),
        pathEffect = style.buffers.cursorDashEffect
    )
}

private fun DrawScope.drawSleepDurationLane(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    layout: WellnessPlotLayout,
    topY: Float,
    bottomY: Float,
    style: WellnessCanvasStyle
) {
    val laneH = (bottomY - topY).coerceAtLeast(1f)
    val maxH = series.sleepMaxHours.coerceAtLeast(1f)
    val axisPaint = style.buffers.axisPaint
    val headerPaint = style.buffers.laneHeaderPaint

    drawContext.canvas.nativeCanvas.drawText(style.sleepLaneLabel, layout.leftPad, topY - 4.dp.toPx(), headerPaint)

    for (hour in buildSleepAxisTicks(maxH.toInt())) {
        val y = bottomY - laneH * (hour.toFloat() / maxH).coerceIn(0f, 1f)
        drawLine(
            color = style.gridColor.copy(alpha = 0.45f),
            start = Offset(layout.leftPad, y),
            end = Offset(layout.leftPad + layout.plotW, y),
            strokeWidth = 1.dp.toPx()
        )
        val hourLabel = String.format(style.locale, style.sleepAxisHoursIntFmt, hour)
        drawContext.canvas.nativeCanvas.drawText(hourLabel, 2.dp.toPx(), y + 3.dp.toPx(), axisPaint)
    }

    drawSleepBars(
        series = series,
        selectedDayIndex = selectedDayIndex,
        layout = layout,
        bottomY = bottomY,
        laneH = laneH,
        maxH = maxH,
        barColor = style.palette.sleepBar,
        barPath = style.buffers.reusablePath
    )
    drawSleepTargetLine(series.sleepTargetHours, maxH, layout, bottomY, laneH, style)
}

private fun DrawScope.drawSleepTargetLine(
    targetHours: Float,
    maxHours: Float,
    layout: WellnessPlotLayout,
    bottomY: Float,
    laneH: Float,
    style: WellnessCanvasStyle
) {
    val targetY = bottomY - laneH * (targetHours / maxHours).coerceIn(0f, 1f)
    drawLine(
        color = style.palette.sleepTargetLine.copy(alpha = 0.72f),
        start = Offset(layout.leftPad, targetY),
        end = Offset(layout.leftPad + layout.plotW, targetY),
        strokeWidth = 1.2.dp.toPx(),
        pathEffect = style.buffers.targetDashEffect
    )
    val targetPaint = style.buffers.targetPaint
    val targetLabel = String.format(style.locale, style.sleepAxisHoursDecimalFmt, targetHours)
    val textW = targetPaint.measureText(targetLabel)
    val textH = targetPaint.descent() - targetPaint.ascent()
    val padH = 3.dp.toPx()
    val padV = 1.dp.toPx()
    val labelX = layout.leftPad + layout.plotW - textW - padH - 1.dp.toPx()
    val baselineY = targetY - 3.dp.toPx()
    drawRoundRect(
        color = style.surfaceColor.copy(alpha = 0.88f),
        topLeft = Offset(labelX - padH, baselineY + targetPaint.ascent() - padV),
        size = Size(textW + padH * 2f, textH + padV * 2f),
        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
    )
    drawContext.canvas.nativeCanvas.drawText(targetLabel, labelX, baselineY, targetPaint)
}

@Suppress("LongParameterList")
private fun DrawScope.drawSleepBars(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    layout: WellnessPlotLayout,
    bottomY: Float,
    laneH: Float,
    maxH: Float,
    barColor: Color,
    barPath: Path
) {
    val barW = (layout.slotW * 0.62f).coerceIn(4.dp.toPx(), 20.dp.toPx())
    val topRadiusPx = if (series.timeRange == WellnessTimeRange.WEEKS_4) 2.dp.toPx() else 3.dp.toPx()

    series.days.forEachIndexed { idx, day ->
        val sleepH = day.sleepDurationHours ?: return@forEachIndexed
        val barH = (laneH * (sleepH / maxH).coerceIn(0f, 1f)).coerceAtLeast(2.dp.toPx())
        val barLeft = layout.centerX(idx) - barW * HALF
        val barTop = bottomY - barH
        val alpha = if (idx == selectedDayIndex) 1f else 0.86f
        barPath.reset()
        barPath.addRoundRect(
            RoundRect(
                rect = Rect(barLeft, barTop, barLeft + barW, bottomY),
                topLeft = CornerRadius(topRadiusPx, topRadiusPx),
                topRight = CornerRadius(topRadiusPx, topRadiusPx),
                bottomLeft = CornerRadius.Zero,
                bottomRight = CornerRadius.Zero
            )
        )
        drawPath(path = barPath, color = barColor.copy(alpha = alpha))
    }
}

private fun DrawScope.drawSubjectiveRatingsLane(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    layout: WellnessPlotLayout,
    topY: Float,
    bottomY: Float,
    style: WellnessCanvasStyle
) {
    val laneH = (bottomY - topY).coerceAtLeast(1f)
    val axisPaint = style.buffers.axisPaint
    val headerPaint = style.buffers.laneHeaderPaint

    drawContext.canvas.nativeCanvas.drawText(style.ratingsLaneLabel, layout.leftPad, topY - 4.dp.toPx(), headerPaint)

    for (level in 1..RATING_MAX.toInt()) {
        val y = bottomY - laneH * ((level.toFloat() - RATING_MIN) / RATING_SPAN)
        val isMajor = level == 1 || level == 3 || level == RATING_MAX.toInt()
        drawLine(
            color = style.gridColor.copy(alpha = if (isMajor) 0.45f else 0.22f),
            start = Offset(layout.leftPad, y),
            end = Offset(layout.leftPad + layout.plotW, y),
            strokeWidth = if (isMajor) 1.dp.toPx() else 0.7.dp.toPx()
        )
        if (isMajor) {
            drawContext.canvas.nativeCanvas.drawText(level.toString(), 10.dp.toPx(), y + 3.dp.toPx(), axisPaint)
        }
    }

    val specs = buildActiveRatingSpecs(series.visibility, style.palette)
    for (spec in specs) {
        drawRatingMetricSeries(
            series = series,
            spec = spec,
            selectedDayIndex = selectedDayIndex,
            layout = layout,
            bottomY = bottomY,
            laneH = laneH,
            surfaceColor = style.surfaceColor,
            reusablePath = style.buffers.reusablePath
        )
    }
}

private fun buildActiveRatingSpecs(
    visibility: MorningWellnessVisibilityConfig,
    palette: TTColor.WellnessChartPalette
): List<RatingSeriesRenderSpec> = buildList {
    if (visibility.showSleepDurationAndQuality) {
        add(RatingSeriesRenderSpec(palette.sleepQuality, RatingMarkerShape.RING_CIRCLE) { it.sleepQuality1To5 })
    }
    if (visibility.showMorningEnergy) {
        add(RatingSeriesRenderSpec(palette.morningFeeling, RatingMarkerShape.SOLID_CIRCLE) { it.morningEnergy1To5 })
    }
    if (visibility.showMuscleSoreness) {
        add(RatingSeriesRenderSpec(palette.muscleSoreness, RatingMarkerShape.DIAMOND) { it.muscleFeel1To5 })
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawRatingMetricSeries(
    series: MorningWellnessTrendSeries,
    spec: RatingSeriesRenderSpec,
    selectedDayIndex: Int?,
    layout: WellnessPlotLayout,
    bottomY: Float,
    laneH: Float,
    surfaceColor: Color,
    reusablePath: Path
) {
    val indexedPoints = ArrayList<Pair<Int, Offset>>()
    series.days.forEachIndexed { idx, day ->
        val score = spec.valueSelector(day) ?: return@forEachIndexed
        val frac = ((score.toFloat() - RATING_MIN) / RATING_SPAN).coerceIn(0f, 1f)
        indexedPoints.add(idx to Offset(layout.centerX(idx), bottomY - laneH * frac))
    }
    if (indexedPoints.isEmpty()) return

    val isCompact = series.timeRange == WellnessTimeRange.WEEKS_4
    val strokeW = if (isCompact) 1.8.dp.toPx() else 2.2.dp.toPx()
    drawSmoothGappedPath(indexedPoints = indexedPoints, color = spec.color, strokeWidth = strokeW, path = reusablePath)

    val baseRadius = if (isCompact) 2.5.dp.toPx() else 3.4.dp.toPx()
    for ((idx, pt) in indexedPoints) {
        val isSelected = idx == selectedDayIndex
        val r = if (isSelected) baseRadius + 1.4.dp.toPx() else baseRadius
        if (isSelected) {
            drawCircle(color = spec.color.copy(alpha = 0.28f), radius = r + 3.dp.toPx(), center = pt)
        }
        drawRatingMarker(
            center = pt,
            radius = r,
            color = spec.color,
            surfaceColor = surfaceColor,
            shape = spec.shape,
            diamondPath = reusablePath
        )
    }
}

private fun DrawScope.drawSmoothGappedPath(
    indexedPoints: List<Pair<Int, Offset>>,
    color: Color,
    strokeWidth: Float,
    path: Path
) {
    path.reset()
    var prevIdx = -2
    var prevPt: Offset? = null
    for ((idx, pt) in indexedPoints) {
        val previous = prevPt
        if (previous == null || idx != prevIdx + 1) {
            path.moveTo(pt.x, pt.y)
        } else {
            val midX = (previous.x + pt.x) * HALF
            path.cubicTo(midX, previous.y, midX, pt.y, pt.x, pt.y)
        }
        prevIdx = idx
        prevPt = pt
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawRatingMarker(
    center: Offset,
    radius: Float,
    color: Color,
    surfaceColor: Color,
    shape: RatingMarkerShape,
    diamondPath: Path
) {
    when (shape) {
        RatingMarkerShape.SOLID_CIRCLE -> {
            drawCircle(color = surfaceColor, radius = radius + 1.dp.toPx(), center = center)
            drawCircle(color = color, radius = radius, center = center)
        }
        RatingMarkerShape.RING_CIRCLE -> {
            drawCircle(color = surfaceColor, radius = radius + 0.8.dp.toPx(), center = center)
            drawCircle(color = color, radius = radius, center = center, style = Stroke(width = 1.8.dp.toPx()))
        }
        RatingMarkerShape.DIAMOND -> {
            val d = radius * 1.15f
            diamondPath.reset()
            diamondPath.moveTo(center.x, center.y - d)
            diamondPath.lineTo(center.x + d, center.y)
            diamondPath.lineTo(center.x, center.y + d)
            diamondPath.lineTo(center.x - d, center.y)
            diamondPath.close()
            drawPath(path = diamondPath, color = color)
            drawPath(path = diamondPath, color = surfaceColor, style = Stroke(width = 0.8.dp.toPx()))
        }
    }
}

private fun DrawScope.drawContextTagsLane(
    series: MorningWellnessTrendSeries,
    selectedDayIndex: Int?,
    layout: WellnessPlotLayout,
    topY: Float,
    bottomY: Float,
    style: WellnessCanvasStyle
) {
    val headerPaint = style.buffers.laneHeaderPaint
    drawContext.canvas.nativeCanvas.drawText(style.tagsLaneLabel, layout.leftPad, topY - 4.dp.toPx(), headerPaint)
    drawLine(
        color = style.gridColor.copy(alpha = 0.45f),
        start = Offset(layout.leftPad, topY),
        end = Offset(layout.leftPad + layout.plotW, topY),
        strokeWidth = 0.8.dp.toPx()
    )
    drawLine(
        color = style.gridColor.copy(alpha = 0.45f),
        start = Offset(layout.leftPad, bottomY),
        end = Offset(layout.leftPad + layout.plotW, bottomY),
        strokeWidth = 0.8.dp.toPx()
    )

    val isCompact = layout.slotW < COMPACT_SLOT_THRESHOLD_DP.dp.toPx()
    val alcoholTop = topY + 3.dp.toPx()
    val alcoholH = ALCOHOL_ROW_HEIGHT_DP.dp.toPx()
    val iconTop = alcoholTop + alcoholH + TAG_ROW_GAP_DP.dp.toPx()
    val iconBottom = (bottomY - 2.dp.toPx()).coerceAtLeast(iconTop + 8.dp.toPx())

    series.days.forEachIndexed { idx, day ->
        val cx = layout.centerX(idx)
        if (day.hasAlcohol) {
            drawAlcoholIndicator(
                day = day,
                cx = cx,
                slotW = layout.slotW,
                rowTopToHeight = alcoholTop to alcoholH,
                isCompact = isCompact,
                isSelected = idx == selectedDayIndex,
                palette = style.palette,
                buffers = style.buffers
            )
        }
        drawContextIcons(
            day = day,
            cx = cx,
            slotW = layout.slotW,
            rowTop = iconTop,
            rowBottom = iconBottom,
            isCompact = isCompact,
            palette = style.palette,
            reusablePath = style.buffers.reusablePath
        )
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawAlcoholIndicator(
    day: MorningWellnessDayPoint,
    cx: Float,
    slotW: Float,
    rowTopToHeight: Pair<Float, Float>,
    isCompact: Boolean,
    isSelected: Boolean,
    palette: TTColor.WellnessChartPalette,
    buffers: WellnessDrawBuffers
) {
    val (rowTop, rowHeight) = rowTopToHeight
    val (bgColor, textColor) = when (day.alcoholIntensity) {
        AlcoholIntensity.HIGH -> palette.alcoholHigh to palette.alcoholHighText
        AlcoholIntensity.MODERATE -> palette.alcoholModerate to palette.alcoholModerateText
        AlcoholIntensity.MILD, null -> palette.alcoholMild to palette.alcoholMildText
    }
    if (isCompact) {
        val barW = (slotW * 0.72f).coerceIn(4.dp.toPx(), 9.dp.toPx())
        val heightFrac = when {
            day.alcoholPortions == null || day.alcoholPortions <= 1 -> 0.45f
            day.alcoholPortions == 2 -> 0.65f
            day.alcoholPortions == 3 -> 0.82f
            else -> 1.0f
        }
        val barH = (rowHeight * heightFrac).coerceAtLeast(4.dp.toPx())
        drawRoundRect(
            color = bgColor,
            topLeft = Offset(cx - barW * HALF, rowTop + rowHeight - barH),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
    } else {
        val pillW = (slotW * 0.80f).coerceIn(13.dp.toPx(), 26.dp.toPx())
        val pillH = rowHeight - 2.dp.toPx()
        val pillTop = rowTop + 1.dp.toPx()
        drawRoundRect(
            color = bgColor,
            topLeft = Offset(cx - pillW * HALF, pillTop),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        val label = day.alcoholBadgeLabel ?: return
        val textPaint = buffers.alcoholPaint
        textPaint.color = textColor.toArgb()
        textPaint.textSize = if (isSelected) buffers.alcoholSelectedTextPx else buffers.alcoholNormalTextPx
        val baseline = pillTop + pillH * HALF - (textPaint.descent() + textPaint.ascent()) * HALF
        drawContext.canvas.nativeCanvas.drawText(label, cx, baseline, textPaint)
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawContextIcons(
    day: MorningWellnessDayPoint,
    cx: Float,
    slotW: Float,
    rowTop: Float,
    rowBottom: Float,
    isCompact: Boolean,
    palette: TTColor.WellnessChartPalette,
    reusablePath: Path
) {
    val activeTags = buildList {
        if (day.hasSick) add(TAG_KIND_SICK to palette.tagSick)
        if (day.hasInjured) add(TAG_KIND_INJURED to palette.tagInjured)
        if (day.hasTravel) add(TAG_KIND_TRAVEL to palette.tagTravel)
        if (day.hasRest) add(TAG_KIND_REST to palette.tagRest)
    }
    if (activeTags.isEmpty()) return

    val rowHeight = (rowBottom - rowTop).coerceAtLeast(6.dp.toPx())
    val midY = rowTop + rowHeight * HALF
    if (isCompact) {
        drawCompactTagDots(activeTags, cx, slotW, midY, rowHeight)
    } else {
        val glyphSize = (slotW / activeTags.size.coerceAtLeast(1) * 0.72f).coerceIn(6.dp.toPx(), 10.dp.toPx())
        val spacing = (glyphSize + 2.dp.toPx()).coerceAtMost(slotW / activeTags.size)
        val startX = cx - (activeTags.size - 1) * spacing * HALF
        activeTags.forEachIndexed { idx, (kind, color) ->
            drawTagGlyph(
                kind = kind,
                center = Offset(startX + idx * spacing, midY),
                size = glyphSize,
                color = color,
                travelPath = reusablePath
            )
        }
    }
}

private fun DrawScope.drawCompactTagDots(
    activeTags: List<Pair<Int, Color>>,
    cx: Float,
    slotW: Float,
    midY: Float,
    rowHeight: Float
) {
    if (activeTags.size <= 3) {
        val dotRadius = 2.dp.toPx()
        val pitch = (rowHeight / 3f).coerceAtLeast(4.5.dp.toPx())
        val startY = midY - (activeTags.size - 1) * pitch * HALF
        activeTags.forEachIndexed { idx, (_, color) ->
            drawCircle(color = color, radius = dotRadius, center = Offset(cx, startY + idx * pitch))
        }
    } else {
        val dotRadius = 1.7.dp.toPx()
        val colOffset = (slotW * 0.24f).coerceIn(2.2.dp.toPx(), 3.2.dp.toPx())
        val rowOffset = (rowHeight * 0.25f).coerceIn(2.4.dp.toPx(), 4.dp.toPx())
        val positions = listOf(
            Offset(cx - colOffset, midY - rowOffset),
            Offset(cx + colOffset, midY - rowOffset),
            Offset(cx - colOffset, midY + rowOffset),
            Offset(cx + colOffset, midY + rowOffset)
        )
        activeTags.forEachIndexed { idx, (_, color) ->
            drawCircle(color = color, radius = dotRadius, center = positions[idx])
        }
    }
}

private fun DrawScope.drawTagGlyph(kind: Int, center: Offset, size: Float, color: Color, travelPath: Path) {
    val r = size * HALF
    when (kind) {
        TAG_KIND_SICK -> {
            val stroke = (size * 0.28f).coerceAtLeast(1.4.dp.toPx())
            drawLine(color, Offset(center.x - r, center.y), Offset(center.x + r, center.y), stroke, StrokeCap.Round)
            drawLine(color, Offset(center.x, center.y - r), Offset(center.x, center.y + r), stroke, StrokeCap.Round)
        }
        TAG_KIND_INJURED -> {
            val diag = r * 0.78f
            val bandStroke = (size * 0.34f).coerceAtLeast(1.8.dp.toPx())
            val crossStroke = (size * 0.20f).coerceAtLeast(1.1.dp.toPx())
            drawLine(
                color = color,
                start = Offset(center.x - diag, center.y + diag),
                end = Offset(center.x + diag, center.y - diag),
                strokeWidth = bandStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = color,
                start = Offset(center.x - diag * 0.55f, center.y - diag * 0.55f),
                end = Offset(center.x + diag * 0.55f, center.y + diag * 0.55f),
                strokeWidth = crossStroke,
                cap = StrokeCap.Round
            )
        }
        TAG_KIND_TRAVEL -> {
            travelPath.reset()
            travelPath.moveTo(center.x + r, center.y)
            travelPath.lineTo(center.x - r, center.y - r * 0.85f)
            travelPath.lineTo(center.x - r * 0.35f, center.y)
            travelPath.lineTo(center.x - r, center.y + r * 0.85f)
            travelPath.close()
            drawPath(path = travelPath, color = color)
        }
        else -> {
            val barW = (size * 0.28f).coerceAtLeast(1.4.dp.toPx())
            val gap = r * 0.42f
            val halfH = r * 0.85f
            drawLine(
                color = color,
                start = Offset(center.x - gap, center.y - halfH),
                end = Offset(center.x - gap, center.y + halfH),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
            drawLine(
                color = color,
                start = Offset(center.x + gap, center.y - halfH),
                end = Offset(center.x + gap, center.y + halfH),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawSharedCalendarXAxis(
    series: MorningWellnessTrendSeries,
    layout: WellnessPlotLayout,
    axisTopY: Float,
    style: WellnessCanvasStyle
) {
    val tickIndices = MorningWellnessTrendProjector.resolveXAxisTickIndices(series.timeRange, series.days.size)
    val axisPaint = style.buffers.axisPaint
    val formatter = style.buffers.xAxisDateFormatter
    val baselineY = axisTopY + 15.dp.toPx()

    for (idx in tickIndices) {
        val day = series.days.getOrNull(idx) ?: continue
        val label = runCatching { LocalDate.parse(day.dateIso).format(formatter) }.getOrDefault(day.dateIso)
        val textW = axisPaint.measureText(label)
        val maxX = (layout.leftPad + layout.plotW - textW).coerceAtLeast(layout.leftPad)
        val drawX = (layout.centerX(idx) - textW * HALF).coerceIn(layout.leftPad, maxX)
        drawContext.canvas.nativeCanvas.drawText(label, drawX, baselineY, axisPaint)
    }
}

private fun buildSleepAxisTicks(maxHours: Int): List<Int> = buildList {
    var h = 0
    while (h < maxHours) {
        add(h)
        h += SLEEP_TICK_STEP
    }
    if (lastOrNull() != maxHours) add(maxHours)
}
