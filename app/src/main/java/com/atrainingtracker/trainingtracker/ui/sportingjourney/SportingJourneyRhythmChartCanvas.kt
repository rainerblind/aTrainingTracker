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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.Month
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val RHYTHM_CANVAS_HEIGHT_DP = 196
private const val RHYTHM_LEFT_PAD_DP = 56
private const val RHYTHM_RIGHT_PAD_DP = 10
private const val RHYTHM_TOP_PAD_DP = 28
private const val RHYTHM_BOTTOM_PAD_DP = 24
private const val RHYTHM_BAR_TOP_RADIUS_DP = 4
private const val RHYTHM_MAX_BAR_WIDTH_DP = 32
private const val RHYTHM_BAR_FILL_RATIO = 0.68f
private const val RHYTHM_BAR_ALPHA = 0.50f
private const val RHYTHM_DIMMED_BAR_ALPHA = 0.30f
private const val RHYTHM_TRACK_ALPHA = 0.40f
private const val RHYTHM_GRID_ALPHA = 0.45f
private const val RHYTHM_DASH_ON_PX = 6f
private const val RHYTHM_DASH_OFF_PX = 6f
private const val RHYTHM_GUIDE_STROKE_DP = 1
private const val RHYTHM_TOOLTIP_PAD_H_DP = 6
private const val RHYTHM_TOOLTIP_PAD_V_DP = 2
private const val RHYTHM_TOOLTIP_RADIUS_DP = 6
private const val RHYTHM_TOOLTIP_GAP_DP = 4
private const val RHYTHM_METERS_PER_KM = 1000.0
private const val RHYTHM_MAX_YEAR_LABELS = 5
private const val RHYTHM_YEAR_FULL_DISPLAY_THRESHOLD = 6
private const val RHYTHM_Y_LABEL_GAP_DP = 6
private const val RHYTHM_X_LABEL_GAP_DP = 6
private const val RHYTHM_HALF_DIVISOR = 2.0
private const val RHYTHM_HALF_FLOAT = 0.5f
private const val RHYTHM_MAX_NORM_FRAC = 0.9999f
private const val RHYTHM_WHOLE_EPSILON = 1e-6
private const val RHYTHM_MONTHS_COUNT = 12
private const val RHYTHM_WORKOUT_MIN_EVEN = 2
private const val RHYTHM_WORKOUT_SMALL_MAX = 10.0
private const val RHYTHM_WORKOUT_ODD_TWENTY_FIVE = 25
private const val RHYTHM_WORKOUT_PROMOTED_THIRTY = 30.0

private data class RhythmPlotBounds(
    val leftPad: Float,
    val rightPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float,
    val baselineY: Float
)

private data class RhythmDrawSpec(
    val buckets: List<SportingRhythmBucket>,
    val valueFractions: List<Float>,
    val xLabelIndices: Set<Int>,
    val yTickValues: List<Double>,
    val metric: SportingRhythmMetric,
    val peakIndex: Int?,
    val selectedIndex: Int?,
    val selectedTooltipLabel: String?,
    val isImperial: Boolean,
    val locale: Locale,
    val palette: TTColor.SportingJourneyPalette,
    val selectedOutlineColor: Color,
    val textMeasurer: TextMeasurer,
    val axisLabelStyle: TextStyle,
    val tooltipTextStyle: TextStyle,
    val dashEffect: PathEffect,
    val tooltipStroke: Stroke,
    val reusableBarPath: Path
)

@Composable
internal fun RhythmBarChartCanvas(
    series: SportingRhythmSeries,
    metric: SportingRhythmMetric,
    peakIndex: Int?,
    selectedIndex: Int?,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onSelectIndex: (Int?) -> Unit
) {
    val drawSpec = rememberRhythmDrawSpec(
        series = series,
        metric = metric,
        peakIndex = peakIndex,
        selectedIndex = selectedIndex,
        isImperial = isImperial,
        locale = locale,
        palette = palette
    )
    val bucketCountState = rememberUpdatedState(series.buckets.size)
    val selectedState = rememberUpdatedState(selectedIndex)
    val onSelectState = rememberUpdatedState(onSelectIndex)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(RHYTHM_CANVAS_HEIGHT_DP.dp)
            .testTag("sporting_journey_rhythm_canvas")
            .rhythmChartGestures(bucketCountState, selectedState, onSelectState)
    ) {
        drawRhythmChart(drawSpec)
    }
}

@Composable
private fun rememberRhythmDrawSpec(
    series: SportingRhythmSeries,
    metric: SportingRhythmMetric,
    peakIndex: Int?,
    selectedIndex: Int?,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
): RhythmDrawSpec {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val displayValues = remember(series, metric, isImperial) {
        series.buckets.map { toDisplayMetricValue(it, metric, isImperial) }
    }
    val axisMax = remember(displayValues, metric) {
        computeRhythmAxisMax(displayValues.maxOrNull() ?: 0.0, metric)
    }
    val valueFractions = remember(displayValues, axisMax) {
        displayValues.map { value ->
            val rawFrac = if (axisMax.isFinite() && axisMax > 0.0 && value.isFinite()) value / axisMax else 0.0
            if (rawFrac.isFinite()) rawFrac.toFloat().coerceIn(0f, 1f) else 0f
        }
    }
    val xLabelIndices = remember(series.buckets) { resolveVisibleXLabelIndices(series.buckets) }
    val yTickValues = remember(axisMax) { listOf(0.0, axisMax / RHYTHM_HALF_DIVISOR, axisMax) }
    val dashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(RHYTHM_DASH_ON_PX, RHYTHM_DASH_OFF_PX), 0f)
    }
    val tooltipStroke = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }
    val reusableBarPath = remember { Path() }
    val selectedTooltipLabel = selectedIndex
        ?.let { series.buckets.getOrNull(it) }
        ?.let { formatRhythmMetricPrimary(it, metric, isImperial, locale) }

    return RhythmDrawSpec(
        buckets = series.buckets,
        valueFractions = valueFractions,
        xLabelIndices = xLabelIndices,
        yTickValues = yTickValues,
        metric = metric,
        peakIndex = peakIndex,
        selectedIndex = selectedIndex,
        selectedTooltipLabel = selectedTooltipLabel,
        isImperial = isImperial,
        locale = locale,
        palette = palette,
        selectedOutlineColor = MaterialTheme.colorScheme.onSurface,
        textMeasurer = textMeasurer,
        axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        tooltipTextStyle = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum",
            color = palette.onAccentContainer
        ),
        dashEffect = dashEffect,
        tooltipStroke = tooltipStroke,
        reusableBarPath = reusableBarPath
    )
}

private fun Modifier.rhythmChartGestures(
    bucketCountState: State<Int>,
    selectedState: State<Int?>,
    onSelectState: State<(Int?) -> Unit>
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val touchSlop = viewConfiguration.touchSlop
        val leftPad = RHYTHM_LEFT_PAD_DP.dp.toPx()
        val rightPad = RHYTHM_RIGHT_PAD_DP.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        var isScrubbing = false
        var isVertical = false
        var lastX = down.position.x
        var lastY = down.position.y

        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                val isTap = !isVertical &&
                    !isScrubbing &&
                    ChartGestureDisambiguator.isSubSlop(lastX - down.position.x, lastY - down.position.y, touchSlop)
                if (isTap) {
                    val idx = resolveBarIndexForX(down.position.x, leftPad, plotW, bucketCountState.value)
                    onSelectState.value(if (idx == selectedState.value) null else idx)
                }
                break
            }
            val pointer = pressed[0]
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
                onSelectState.value(resolveBarIndexForX(lastX, leftPad, plotW, bucketCountState.value))
            }
        }
    }
}

private fun DrawScope.drawRhythmChart(spec: RhythmDrawSpec) {
    if (spec.buckets.isEmpty()) return
    val leftPad = RHYTHM_LEFT_PAD_DP.dp.toPx()
    val rightPad = RHYTHM_RIGHT_PAD_DP.dp.toPx()
    val topPad = RHYTHM_TOP_PAD_DP.dp.toPx()
    val bottomPad = RHYTHM_BOTTOM_PAD_DP.dp.toPx()
    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val bounds = RhythmPlotBounds(
        leftPad = leftPad,
        rightPad = rightPad,
        topPad = topPad,
        plotW = plotW,
        plotH = plotH,
        baselineY = topPad + plotH
    )

    drawRhythmGridAndYAxis(bounds, spec)
    val slotWidth = plotW / spec.buckets.size.toFloat()
    drawRhythmBarsAndXAxis(bounds, slotWidth, spec)

    val selIdx = spec.selectedIndex
    val tooltipLabel = spec.selectedTooltipLabel
    if (selIdx != null && tooltipLabel != null && selIdx in spec.buckets.indices) {
        val centerX = leftPad + slotWidth * (selIdx + RHYTHM_HALF_FLOAT)
        drawSelectedTooltipPill(bounds, centerX, tooltipLabel, spec)
    }
}

private fun DrawScope.drawRhythmBarsAndXAxis(
    bounds: RhythmPlotBounds,
    slotWidth: Float,
    spec: RhythmDrawSpec
) {
    val barWidth = (slotWidth * RHYTHM_BAR_FILL_RATIO).coerceAtMost(RHYTHM_MAX_BAR_WIDTH_DP.dp.toPx())
    val topRadiusPx = RHYTHM_BAR_TOP_RADIUS_DP.dp.toPx()
    val trackColor = spec.palette.progressTrack.copy(alpha = RHYTHM_TRACK_ALPHA)
    val guideColor = spec.selectedOutlineColor.copy(alpha = RHYTHM_GRID_ALPHA)
    val guideStrokePx = RHYTHM_GUIDE_STROKE_DP.dp.toPx()
    val xLabelGapPx = RHYTHM_X_LABEL_GAP_DP.dp.toPx()

    spec.buckets.forEachIndexed { idx, bucket ->
        val centerX = bounds.leftPad + slotWidth * (idx + RHYTHM_HALF_FLOAT)
        val barLeft = centerX - barWidth / 2f
        val barHeight = (bounds.plotH * spec.valueFractions[idx]).coerceAtLeast(0f)

        drawRoundedTopBar(
            path = spec.reusableBarPath,
            left = barLeft,
            top = bounds.topPad,
            width = barWidth,
            height = bounds.plotH,
            topRadius = topRadiusPx,
            color = trackColor
        )

        if (barHeight > 0f) {
            val isSelected = idx == spec.selectedIndex
            drawRoundedTopBar(
                path = spec.reusableBarPath,
                left = barLeft,
                top = bounds.baselineY - barHeight,
                width = barWidth,
                height = barHeight,
                topRadius = topRadiusPx.coerceAtMost(barHeight),
                color = resolveBarFillColor(idx, spec)
            )
            if (isSelected) {
                drawLine(
                    color = guideColor,
                    start = Offset(centerX, bounds.topPad),
                    end = Offset(centerX, bounds.baselineY - barHeight),
                    strokeWidth = guideStrokePx
                )
            }
        }

        if (idx in spec.xLabelIndices) {
            val xLabel = formatBucketAxisLabel(bucket, spec.locale)
            val layout = spec.textMeasurer.measure(text = xLabel, style = spec.axisLabelStyle)
            val maxX = (size.width - bounds.rightPad - layout.size.width).coerceAtLeast(bounds.leftPad)
            val clampedX = (centerX - layout.size.width / 2f).coerceIn(bounds.leftPad, maxX)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(clampedX, bounds.baselineY + xLabelGapPx)
            )
        }
    }
}

private fun resolveBarFillColor(idx: Int, spec: RhythmDrawSpec): Color = when {
    idx == spec.selectedIndex -> spec.palette.accent
    spec.selectedIndex != null -> spec.palette.circadianAccent.copy(alpha = RHYTHM_DIMMED_BAR_ALPHA)
    idx == spec.peakIndex -> spec.palette.accent
    else -> spec.palette.circadianAccent.copy(alpha = RHYTHM_BAR_ALPHA)
}

private fun DrawScope.drawRhythmGridAndYAxis(bounds: RhythmPlotBounds, spec: RhythmDrawSpec) {
    val gridColor = spec.palette.cardBorder.copy(alpha = RHYTHM_GRID_ALPHA)
    val yGap = RHYTHM_Y_LABEL_GAP_DP.dp.toPx()

    spec.yTickValues.forEachIndexed { idx, value ->
        val y = bounds.topPad + bounds.plotH * (1f - idx / 2f)
        drawLine(
            color = gridColor,
            start = Offset(bounds.leftPad, y),
            end = Offset(bounds.leftPad + bounds.plotW, y),
            strokeWidth = 1f,
            pathEffect = if (idx == 0) null else spec.dashEffect
        )
        val tickLabel = formatYAxisTick(
            value = value,
            isTop = idx == 2,
            metric = spec.metric,
            isImperial = spec.isImperial,
            locale = spec.locale
        )
        val layout = spec.textMeasurer.measure(text = tickLabel, style = spec.axisLabelStyle)
        val labelX = (bounds.leftPad - yGap - layout.size.width).coerceAtLeast(0f)
        val maxY = (size.height - layout.size.height).coerceAtLeast(0f)
        val labelY = (y - layout.size.height / 2f).coerceIn(0f, maxY)
        drawText(textLayoutResult = layout, topLeft = Offset(labelX, labelY))
    }
}

private fun DrawScope.drawRoundedTopBar(
    path: Path,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    topRadius: Float,
    color: Color
) {
    path.reset()
    path.addRoundRect(
        RoundRect(
            rect = Rect(left, top, left + width, top + height),
            topLeft = CornerRadius(topRadius, topRadius),
            topRight = CornerRadius(topRadius, topRadius),
            bottomRight = CornerRadius.Zero,
            bottomLeft = CornerRadius.Zero
        )
    )
    drawPath(path = path, color = color)
}

private fun DrawScope.drawSelectedTooltipPill(
    bounds: RhythmPlotBounds,
    centerX: Float,
    text: String,
    spec: RhythmDrawSpec
) {
    val layout = spec.textMeasurer.measure(text = text, style = spec.tooltipTextStyle)
    val padH = RHYTHM_TOOLTIP_PAD_H_DP.dp.toPx()
    val padV = RHYTHM_TOOLTIP_PAD_V_DP.dp.toPx()
    val pillW = layout.size.width + padH * 2f
    val pillH = layout.size.height + padV * 2f
    val rightBound = size.width - bounds.rightPad
    val maxPillX = (rightBound - pillW).coerceAtLeast(bounds.leftPad)
    val pillX = (centerX - pillW / 2f).coerceIn(bounds.leftPad, maxPillX)
    val pillY = (bounds.topPad - pillH - RHYTHM_TOOLTIP_GAP_DP.dp.toPx()).coerceAtLeast(0f)
    val radius = CornerRadius(RHYTHM_TOOLTIP_RADIUS_DP.dp.toPx(), RHYTHM_TOOLTIP_RADIUS_DP.dp.toPx())

    drawRoundRect(
        color = spec.palette.accentContainer,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = radius
    )
    drawRoundRect(
        color = spec.palette.accent,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = radius,
        style = spec.tooltipStroke
    )
    drawText(textLayoutResult = layout, topLeft = Offset(pillX + padH, pillY + padV))
}

internal fun computeRhythmAxisMax(rawMax: Double, metric: SportingRhythmMetric): Double = when {
    metric != SportingRhythmMetric.WORKOUTS -> SportingJourneyCalculator.computeNiceAxisMax(rawMax)
    !rawMax.isFinite() || rawMax <= 0.0 -> RHYTHM_WORKOUT_MIN_EVEN.toDouble()
    rawMax <= RHYTHM_WORKOUT_SMALL_MAX -> {
        val ceiled = ceil(rawMax).toInt().coerceAtLeast(RHYTHM_WORKOUT_MIN_EVEN)
        (if (ceiled % 2 == 0) ceiled else ceiled + 1).toDouble()
    }
    else -> {
        val intNice = ceil(SportingJourneyCalculator.computeNiceAxisMax(rawMax))
            .toInt()
            .coerceAtLeast(RHYTHM_WORKOUT_MIN_EVEN)
        when {
            intNice == RHYTHM_WORKOUT_ODD_TWENTY_FIVE -> RHYTHM_WORKOUT_PROMOTED_THIRTY
            intNice % 2 == 0 -> intNice.toDouble()
            else -> (intNice + 1).toDouble()
        }
    }
}

internal fun findRhythmPeakIndex(
    buckets: List<SportingRhythmBucket>,
    metric: SportingRhythmMetric
): Int? {
    var bestIdx: Int? = null
    var bestVal = 0.0
    buckets.forEachIndexed { idx, bucket ->
        val value = bucket.metricValue(metric)
        if (value > bestVal) {
            bestVal = value
            bestIdx = idx
        }
    }
    return bestIdx
}

internal fun resolveBarIndexForX(x: Float, leftPad: Float, plotWidth: Float, count: Int): Int? {
    if (count <= 0 || plotWidth <= 0f) return null
    val norm = ((x - leftPad) / plotWidth).coerceIn(0f, RHYTHM_MAX_NORM_FRAC)
    return (norm * count).toInt().coerceIn(0, count - 1)
}

internal fun resolveVisibleXLabelIndices(buckets: List<SportingRhythmBucket>): Set<Int> {
    if (buckets.isEmpty()) return emptySet()
    val showAll = buckets.first().isMonthly || buckets.size <= RHYTHM_YEAR_FULL_DISPLAY_THRESHOLD
    return if (showAll) {
        buckets.indices.toSet()
    } else {
        val denom = (RHYTHM_MAX_YEAR_LABELS - 1).toDouble()
        val step = ceil((buckets.size - 1).toDouble() / denom).toInt().coerceAtLeast(1)
        val indices = mutableSetOf(0, buckets.lastIndex)
        var i = step
        while (i < buckets.lastIndex) {
            if (buckets.lastIndex - i >= step) {
                indices.add(i)
            }
            i += step
        }
        indices
    }
}

private fun toDisplayMetricValue(
    bucket: SportingRhythmBucket,
    metric: SportingRhythmMetric,
    isImperial: Boolean
): Double = when (metric) {
    SportingRhythmMetric.DISTANCE -> DistanceFormatter.metersToUserUnit(
        meters = bucket.distanceKm * RHYTHM_METERS_PER_KM,
        unit = if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC
    )
    SportingRhythmMetric.HOURS -> bucket.activeHours.takeIf { it.isFinite() } ?: 0.0
    SportingRhythmMetric.WORKOUTS -> bucket.workoutCount.toDouble()
}

internal fun formatYAxisTick(
    value: Double,
    isTop: Boolean,
    metric: SportingRhythmMetric,
    isImperial: Boolean,
    locale: Locale
): String {
    val safeValue = if (value.isFinite()) value else 0.0
    val roundedInt = safeValue.roundToInt()
    val isWhole = abs(safeValue - roundedInt.toDouble()) < RHYTHM_WHOLE_EPSILON ||
        metric == SportingRhythmMetric.WORKOUTS
    val num = if (isWhole) {
        String.format(locale, "%.0f", roundedInt.toDouble())
    } else {
        String.format(locale, "%.1f", safeValue)
    }
    if (!isTop) return num
    val unit = when (metric) {
        SportingRhythmMetric.DISTANCE -> DistanceFormatter.shortUnitSuffix(
            if (isImperial) MyUnits.IMPERIAL else MyUnits.METRIC
        )
        SportingRhythmMetric.HOURS -> "h"
        SportingRhythmMetric.WORKOUTS -> ""
    }
    return if (unit.isEmpty()) num else "$num$unit"
}

internal fun formatBucketAxisLabel(bucket: SportingRhythmBucket, locale: Locale): String =
    if (bucket.isMonthly && bucket.key in 1..RHYTHM_MONTHS_COUNT) {
        Month.of(bucket.key).getDisplayName(JavaTextStyle.NARROW, locale)
    } else {
        bucket.key.toString()
    }

internal fun formatBucketFullLabel(bucket: SportingRhythmBucket, locale: Locale): String =
    if (bucket.isMonthly && bucket.key in 1..RHYTHM_MONTHS_COUNT) {
        Month.of(bucket.key).getDisplayName(JavaTextStyle.SHORT, locale)
    } else {
        bucket.key.toString()
    }
