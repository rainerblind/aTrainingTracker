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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.map.ChartGestureDisambiguator
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5
private const val CANVAS_LEFT_TEXT_BASE_DP = 26f
private const val CANVAS_LEFT_GAP_DP = 4
private const val CANVAS_RIGHT_PAD_DP = 8
private const val CANVAS_RIGHT_RHR_TEXT_BASE_DP = 24f
private const val CANVAS_RIGHT_RHR_GAP_DP = 5
private const val CANVAS_MIN_FONT_SCALE = 1.0f
private const val CANVAS_MAX_FONT_SCALE = 1.5f
private const val CANVAS_TOP_PAD_DP = 16
private const val CANVAS_TOP_PAD_WITH_RHR_DP = 28
private const val CANVAS_BOTTOM_PAD_DP = 26
private const val PLOT_HORIZONTAL_EDGE_PAD_DP = 6
private const val Y_AXIS_LABEL_END_GAP_DP = 4
private const val Y_AXIS_LABEL_BASELINE_OFFSET_DP = 3.5f
private const val Y_AXIS_MIN_LABEL_RIGHT_DP = 4
private const val RHR_AXIS_SPINE_ALPHA = 0.45f
private const val RHR_AXIS_TICK_LENGTH_DP = 3
private const val RHR_AXIS_LABEL_START_GAP_DP = 5
private const val RHR_AXIS_UNIT_RIGHT_EDGE_PAD_DP = 2
private const val RHR_AXIS_UNIT_OFFSET_ABOVE_TOP_DP = 16
private const val RHR_AXIS_UNIT_MIN_BASELINE_DP = 11
private const val RHR_AXIS_UNIT_TEXT_SP = 9
private const val RHR_LINE_STROKE_DP = 1.8f
private const val RHR_DASH_ON_PX = 10f
private const val RHR_DASH_OFF_PX = 6f
private const val RHR_RING_RADIUS_DP = 3.2f
private const val RHR_RING_STROKE_DP = 1.8f
private const val RHR_ACTIVE_HALO_RADIUS_DP = 6f
private const val RHR_ACTIVE_HALO_ALPHA = 0.28f
private const val GRID_COLOR_ALPHA = 0.45f
private const val SWC_CORRIDOR_FILL_ALPHA = 0.15f
private const val SWC_CORRIDOR_BORDER_ALPHA = 0.60f
private const val SWC_DASH_ON_PX = 8f
private const val SWC_DASH_OFF_PX = 6f
private const val SWC_STROKE_DP = 1.2f
private const val ROLLING_LINE_STROKE_DP = 2.5f
private const val SCATTER_HALO_ALPHA = 0.35f
private const val SCATTER_HALO_RADIUS_DP = 5f
private const val SCATTER_CORE_RADIUS_DP = 3f
private const val LOAD_BAR_MIN_WIDTH_DP = 3
private const val LOAD_BAR_MAX_WIDTH_DP = 14
private const val LOAD_BAR_MIN_HEIGHT_DP = 2
private const val LOAD_BAR_CORNER_RADIUS_DP = 2
private const val LOAD_BAR_MAX_HEIGHT_FRACTION = 0.45f
private const val LOAD_BAR_ALPHA = 0.30f
private const val LOAD_BAR_ACTIVE_ALPHA = 0.65f
private const val LOAD_BAR_ACTIVE_STROKE_ALPHA = 0.90f
private const val LOAD_BAR_ACTIVE_STROKE_DP = 1.2f
private const val X_AXIS_TICK_LENGTH_DP = 4
private const val X_AXIS_TICK_STROKE_DP = 1
private const val X_AXIS_LABEL_BASELINE_OFFSET_DP = 18
private const val X_AXIS_LABEL_MIN_GAP_DP = 4
private const val X_AXIS_LABEL_EDGE_PAD_DP = 2
private const val X_AXIS_LABEL_LEFT_OVERHANG_DP = 10
private const val X_AXIS_TARGET_TICK_COUNT = 4
private const val X_AXIS_CENTER_FACTOR = 0.5f
private const val ISO_DATE_MIN_LENGTH = 10
private const val ISO_MONTH_DAY_START_INDEX = 5
private const val AXIS_TEXT_SP = 10
private const val TOOLTIP_TEXT_SP = 10
private const val TOOLTIP_LINE_HEIGHT_SP = 13
private const val TOOLTIP_PAD_H_DP = 6
private const val TOOLTIP_FIRST_BASELINE_OFFSET_DP = 4
private const val TOOLTIP_TOP_ASCENT_DP = 12
private const val TOOLTIP_BOTTOM_PAD_DP = 4
private const val TOOLTIP_CORNER_RADIUS_DP = 4
private const val CURSOR_ALPHA = 0.70f
private const val CURSOR_STROKE_DP = 1.5f
private const val CURSOR_DASH_ON_PX = 6f
private const val CURSOR_DASH_OFF_PX = 4f
private const val MIN_Y_SPAN = 0.01

/**
 * Resolves the theme-adaptive WCAG 2.1 AA Heart Rate accent color for the Morning Resting HR
 * overlay line, hollow ring dots, right-hand `bpm` Y-axis ticks, and inline legend swatch
 * (`REQ-HRV-057`).
 */
internal fun resolveHrvRestingHrAccentColor(surfaceColor: Color): Color {
    val isDarkSurface = TTColor.relativeLuminance(surfaceColor) < DARK_SURFACE_LUMINANCE_THRESHOLD
    return if (isDarkSurface) TTColor.HrvRestingHrAccentDark else TTColor.HrvRestingHrAccentLight
}

/**
 * Resolves left-side canvas padding in dp (scaled gently for accessibility font scales > 1.0x)
 * so both Canvas drawing and `pointerInput` hit-testing share identical horizontal plot bounds
 * while reclaiming wasted left whitespace (`REQ-HRV-057`, `ATT-10072`).
 */
internal fun resolveHrvCanvasLeftPadDp(fontScale: Float = CANVAS_MIN_FONT_SCALE): Int {
    val scale = fontScale.coerceIn(CANVAS_MIN_FONT_SCALE, CANVAS_MAX_FONT_SCALE)
    return ceil(CANVAS_LEFT_TEXT_BASE_DP * scale).toInt() + CANVAS_LEFT_GAP_DP
}

/**
 * Resolves right-side canvas padding in dp (scaled gently for accessibility font scales > 1.0x
 * when the secondary `bpm` Y-axis is active) so both Canvas drawing and `pointerInput` hit-testing
 * share identical horizontal plot bounds (`REQ-HRV-057`, `ATT-10072`).
 */
internal fun resolveHrvCanvasRightPadDp(
    showRestingHr: Boolean,
    hasRestingHr: Boolean,
    fontScale: Float = CANVAS_MIN_FONT_SCALE
): Int {
    if (!showRestingHr || !hasRestingHr) return CANVAS_RIGHT_PAD_DP
    val scale = fontScale.coerceIn(CANVAS_MIN_FONT_SCALE, CANVAS_MAX_FONT_SCALE)
    return ceil(CANVAS_RIGHT_RHR_TEXT_BASE_DP * scale).toInt() + CANVAS_RIGHT_RHR_GAP_DP
}

/**
 * Pure Canvas renderer for the longitudinal HRV readiness trend (`REQ-PER-033`, `REQ-HRV-057`, `TST-PER-041`).
 *
 * Implements touch scrubbing with slope disambiguation (`ChartGestureDisambiguator`),
 * Rule 48 outlier-resilient Y-clamping, unique nice-step left HRV and optional right `bpm` RHR
 * Y-axis ticks, Day `D` morning RHR dashed line + hollow ring markers, subtle horizontal plot
 * padding for sparse windows, explicit X/Y scale labels, and Rule 69 bottom-anchored rounded
 * load bars centered at half-day offset `D + 0.5` between consecutive morning HRV points.
 */
@Composable
fun HrvReadinessTrendCanvas(
    series: HrvTrendSeries,
    showTrainingLoad: Boolean,
    modifier: Modifier = Modifier,
    showRestingHr: Boolean = false
) {
    val context = LocalContext.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val rhrUnitLabel = stringResource(R.string.hrv_readiness_rhr_axis_unit)
    var scrubbedPoint by remember(series.posture, series.sensorModality, series.metricMode) {
        mutableStateOf<HrvTrendPoint?>(null)
    }

    val currentPointsState by rememberUpdatedState(series.points)
    val currentShowTrainingLoad by rememberUpdatedState(showTrainingLoad)
    val currentShowRestingHr by rememberUpdatedState(showRestingHr)
    val currentHasRestingHr by rememberUpdatedState(series.hasRestingHr)
    val palette = rememberHrvCanvasPalette()

    Canvas(
        modifier = modifier
            .testTag("hrv_readiness_trend_canvas")
            .hrvTrendScrubGesture(
                gestureKey = Triple(series.posture, series.sensorModality, series.metricMode),
                touchSlop = touchSlop,
                pointsProvider = { currentPointsState },
                showTrainingLoadProvider = { currentShowTrainingLoad },
                showRestingHrProvider = { currentShowRestingHr },
                hasRestingHrProvider = { currentHasRestingHr },
                onScrubPointChanged = { scrubbedPoint = it }
            )
    ) {
        drawHrvTrendPlot(
            series = series,
            showTrainingLoad = showTrainingLoad,
            showRestingHr = showRestingHr,
            rhrUnitLabel = rhrUnitLabel,
            activeScrub = scrubbedPoint,
            palette = palette,
            context = context
        )
    }
}

@Composable
private fun rememberHrvCanvasPalette(): HrvCanvasPalette {
    val colorScheme = MaterialTheme.colorScheme
    val cardSurfaceColor = colorScheme.surfaceContainerLowest
    val rhrAccentColor = resolveHrvRestingHrAccentColor(colorScheme.surface)
    return HrvCanvasPalette(
        weekendBandColor = TTColor.resolveChartWeekendBandColor(colorScheme),
        gridColor = colorScheme.outlineVariant.copy(alpha = GRID_COLOR_ALPHA),
        labelColor = colorScheme.onSurfaceVariant,
        swcCorridorColor = TTColor.ReadinessOptimal.copy(alpha = SWC_CORRIDOR_FILL_ALPHA),
        swcBoundaryColor = TTColor.ReadinessOptimal.copy(alpha = SWC_CORRIDOR_BORDER_ALPHA),
        trainingLoad = TrainingLoadBarPalette(
            barColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ALPHA),
            activeBarColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ACTIVE_ALPHA),
            activeStrokeColor = TTColor.PmcAtlMagenta.copy(alpha = LOAD_BAR_ACTIVE_STROKE_ALPHA)
        ),
        rhrAccentColor = rhrAccentColor,
        rhrDotFillColor = cardSurfaceColor,
        cursorColor = colorScheme.onSurface,
        tooltipBgColor = colorScheme.inverseSurface,
        tooltipTextColor = colorScheme.inverseOnSurface
    )
}

private fun Modifier.hrvTrendScrubGesture(
    gestureKey: Any,
    touchSlop: Float,
    pointsProvider: () -> List<HrvTrendPoint>,
    showTrainingLoadProvider: () -> Boolean,
    showRestingHrProvider: () -> Boolean,
    hasRestingHrProvider: () -> Boolean,
    onScrubPointChanged: (HrvTrendPoint?) -> Unit
): Modifier = pointerInput(gestureKey) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var isDragging = false
        var isVerticalScrolling = false

        val leftPad = resolveHrvCanvasLeftPadDp(fontScale).dp.toPx()
        val minBarW = LOAD_BAR_MIN_WIDTH_DP.dp.toPx()
        val maxBarW = LOAD_BAR_MAX_WIDTH_DP.dp.toPx()
        val horizEdgePadPx = PLOT_HORIZONTAL_EDGE_PAD_DP.dp.toPx()

        fun resolveNearest(touchX: Float): HrvTrendPoint? {
            val pts = pointsProvider()
            val rightPad = resolveHrvCanvasRightPadDp(
                showRestingHr = showRestingHrProvider(),
                hasRestingHr = hasRestingHrProvider(),
                fontScale = fontScale
            ).dp.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
                points = pts,
                plotLeft = leftPad,
                plotWidth = plotW,
                showTrainingLoad = showTrainingLoadProvider(),
                minBarWidthPx = minBarW,
                maxBarWidthPx = maxBarW,
                horizontalPlotPaddingPx = horizEdgePadPx
            )
            return HrvReadinessTrendMath.findNearestPoint(touchX = touchX, geometry = geometry, points = pts)
        }

        resolveNearest(down.position.x)?.let(onScrubPointChanged)
        while (true) {
            val pressed = awaitPointerEvent().changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                onScrubPointChanged(null)
                break
            }
            if (pressed.size == 1) {
                val pointer = pressed[0]
                val diffX = pointer.position.x - down.position.x
                val diffY = pointer.position.y - down.position.y
                if (!isDragging && !isVerticalScrolling) {
                    if (ChartGestureDisambiguator.isDominantVertical(diffX, diffY, touchSlop)) {
                        isVerticalScrolling = true
                        onScrubPointChanged(null)
                    } else if (ChartGestureDisambiguator.isDominantHorizontal(diffX, diffY, touchSlop)) {
                        isDragging = true
                    }
                }
                if (isDragging) {
                    pointer.consume()
                    onScrubPointChanged(resolveNearest(pointer.position.x))
                }
            }
        }
    }
}

private data class HrvPlotBounds(
    val leftPad: Float,
    val topPad: Float,
    val plotW: Float,
    val plotH: Float
)

private fun DrawScope.computeHrvPlotBounds(showRestingHr: Boolean, showRhrAxis: Boolean): HrvPlotBounds {
    val leftPad = resolveHrvCanvasLeftPadDp(fontScale).dp.toPx()
    val rightPad = resolveHrvCanvasRightPadDp(showRestingHr, showRhrAxis, fontScale).dp.toPx()
    val topPad = (if (showRhrAxis) CANVAS_TOP_PAD_WITH_RHR_DP else CANVAS_TOP_PAD_DP).dp.toPx()
    val bottomPad = CANVAS_BOTTOM_PAD_DP.dp.toPx()
    return HrvPlotBounds(
        leftPad = leftPad,
        topPad = topPad,
        plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f),
        plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    )
}

private fun DrawScope.drawHrvTrendPlot(
    series: HrvTrendSeries,
    showTrainingLoad: Boolean,
    showRestingHr: Boolean,
    rhrUnitLabel: String,
    activeScrub: HrvTrendPoint?,
    palette: HrvCanvasPalette,
    context: android.content.Context
) {
    val points = series.points
    val locale = Locale.getDefault()
    val rhrAxisSpec = if (showRestingHr) HrvReadinessTrendMath.computeRhrYAxisSpec(points, locale) else null
    val showRhrAxis = rhrAxisSpec != null
    val bounds = computeHrvPlotBounds(showRestingHr, showRhrAxis)

    val yAxisSpec = HrvReadinessTrendMath.computeYAxisSpec(series.yMin, series.yMax, series.metricMode, locale)
    val ySpan = (yAxisSpec.yMax - yAxisSpec.yMin).coerceAtLeast(MIN_Y_SPAN)
    fun valueToY(v: Double): Float {
        val norm = ((v - yAxisSpec.yMin) / ySpan).coerceIn(0.0, 1.0).toFloat()
        return bounds.topPad + bounds.plotH * (1f - norm)
    }

    val geometry = HrvReadinessTrendMath.computeXAxisGeometry(
        points = points,
        plotLeft = bounds.leftPad,
        plotWidth = bounds.plotW,
        showTrainingLoad = showTrainingLoad,
        minBarWidthPx = LOAD_BAR_MIN_WIDTH_DP.dp.toPx(),
        maxBarWidthPx = LOAD_BAR_MAX_WIDTH_DP.dp.toPx(),
        horizontalPlotPaddingPx = PLOT_HORIZONTAL_EDGE_PAD_DP.dp.toPx()
    )
    val axisTextPaint = Paint().apply {
        isAntiAlias = true
        color = palette.labelColor.toArgb()
        textSize = AXIS_TEXT_SP.sp.toPx()
    }

    drawWeekendShadingBands(geometry, bounds, palette.weekendBandColor)
    drawLeftHrvYAxis(yAxisSpec, bounds.leftPad, bounds.plotW, palette.gridColor, axisTextPaint, ::valueToY)
    if (showTrainingLoad && series.maxTrainingLoad > 0.0) {
        drawTrainingLoadBars(
            points, series.maxTrainingLoad, geometry, bounds, activeScrub?.epochDay, palette.trainingLoad
        )
    }
    drawSwcCorridor(points, geometry, palette.swcCorridorColor, palette.swcBoundaryColor, ::valueToY)
    drawRollingHrvLine(points, geometry, ::valueToY)
    drawDailyHrvScatter(points, geometry, ::valueToY)
    if (rhrAxisSpec != null) {
        drawRestingHrSection(rhrAxisSpec, points, geometry, bounds, rhrUnitLabel, activeScrub?.epochDay, palette)
    }
    drawXAxisDateTicks(points, geometry, bounds, palette.gridColor, axisTextPaint, locale)
    if (activeScrub != null) {
        drawHrvTrendScrubOverlay(
            activeScrub = activeScrub,
            geometry = geometry,
            bounds = bounds,
            palette = palette,
            scrubContext = HrvScrubOverlayContext(
                metricMode = series.metricMode,
                showTrainingLoad = showTrainingLoad,
                showRhrAxis = showRhrAxis,
                locale = locale,
                context = context
            )
        )
    }
}

private data class HrvScrubOverlayContext(
    val metricMode: HrvTrendMetricMode,
    val showTrainingLoad: Boolean,
    val showRhrAxis: Boolean,
    val locale: Locale,
    val context: android.content.Context
)

private fun DrawScope.drawHrvTrendScrubOverlay(
    activeScrub: HrvTrendPoint,
    geometry: HrvTrendXAxisGeometry,
    bounds: HrvPlotBounds,
    palette: HrvCanvasPalette,
    scrubContext: HrvScrubOverlayContext
) {
    val tooltipLines = formatHrvTrendTooltipLines(
        point = activeScrub,
        metricMode = scrubContext.metricMode,
        locale = scrubContext.locale,
        context = scrubContext.context,
        showTrainingLoad = scrubContext.showTrainingLoad,
        showRestingHr = scrubContext.showRhrAxis
    )
    drawScrubCursorAndTooltip(
        cursorX = HrvReadinessTrendMath.scrubCursorX(activeScrub, geometry),
        bounds = bounds,
        tooltipLines = tooltipLines,
        palette = palette
    )
}

private fun DrawScope.drawRestingHrSection(
    rhrAxisSpec: HrvTrendYAxisSpec,
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    bounds: HrvPlotBounds,
    rhrUnitLabel: String,
    activeEpochDay: Long?,
    palette: HrvCanvasPalette
) {
    val rhrSpan = (rhrAxisSpec.yMax - rhrAxisSpec.yMin).coerceAtLeast(MIN_Y_SPAN)
    fun rhrValueToY(bpm: Double): Float {
        val norm = ((bpm - rhrAxisSpec.yMin) / rhrSpan).coerceIn(0.0, 1.0).toFloat()
        return bounds.topPad + bounds.plotH * (1f - norm)
    }
    drawRightRhrYAxis(
        rhrAxisSpec = rhrAxisSpec,
        plotRight = bounds.leftPad + bounds.plotW,
        topPad = bounds.topPad,
        plotH = bounds.plotH,
        unitLabel = rhrUnitLabel,
        rhrColor = palette.rhrAccentColor,
        rhrValueToY = ::rhrValueToY
    )
    drawRestingHrOverlay(
        points = points,
        geometry = geometry,
        activeEpochDay = activeEpochDay,
        rhrColor = palette.rhrAccentColor,
        dotFillColor = palette.rhrDotFillColor,
        rhrValueToY = ::rhrValueToY
    )
}

private data class TrainingLoadBarPalette(
    val barColor: Color,
    val activeBarColor: Color,
    val activeStrokeColor: Color
)

private data class HrvCanvasPalette(
    val weekendBandColor: Color,
    val gridColor: Color,
    val labelColor: Color,
    val swcCorridorColor: Color,
    val swcBoundaryColor: Color,
    val trainingLoad: TrainingLoadBarPalette,
    val rhrAccentColor: Color,
    val rhrDotFillColor: Color,
    val cursorColor: Color,
    val tooltipBgColor: Color,
    val tooltipTextColor: Color
)

private fun DrawScope.drawWeekendShadingBands(
    geometry: HrvTrendXAxisGeometry,
    bounds: HrvPlotBounds,
    bandColor: Color
) {
    val bands = computeHrvWeekendBands(geometry)
    bands.forEach { band ->
        val bandWidth = (band.rightX - band.leftX).coerceAtLeast(0f)
        if (bandWidth > 0f) {
            drawRect(
                color = bandColor,
                topLeft = Offset(band.leftX, bounds.topPad),
                size = Size(bandWidth, bounds.plotH)
            )
        }
    }
}

private fun readinessStatusColor(status: ReadinessStatus): Color = when (status) {
    ReadinessStatus.OPTIMAL -> TTColor.ReadinessOptimal
    ReadinessStatus.FATIGUED_LOW -> TTColor.ReadinessFatigued
    ReadinessStatus.ABOVE_NORMAL -> TTColor.ReadinessElevated
    ReadinessStatus.CALIBRATING -> TTColor.ReadinessCalibrating
}

private fun DrawScope.drawLeftHrvYAxis(
    yAxisSpec: HrvTrendYAxisSpec,
    leftPad: Float,
    plotW: Float,
    gridColor: Color,
    baseTextPaint: Paint,
    valueToY: (Double) -> Float
) {
    val yAxisTextPaint = Paint(baseTextPaint).apply {
        textAlign = Paint.Align.RIGHT
    }
    val yLabelRightX = (leftPad - Y_AXIS_LABEL_END_GAP_DP.dp.toPx()).coerceAtLeast(Y_AXIS_MIN_LABEL_RIGHT_DP.dp.toPx())
    val yLabelBaselineOffsetPx = Y_AXIS_LABEL_BASELINE_OFFSET_DP.dp.toPx()

    yAxisSpec.ticks.forEach { tick ->
        val y = valueToY(tick.value)
        drawLine(
            color = gridColor,
            start = Offset(leftPad, y),
            end = Offset(leftPad + plotW, y),
            strokeWidth = 1.dp.toPx()
        )
        drawContext.canvas.nativeCanvas.drawText(
            tick.label,
            yLabelRightX,
            y + yLabelBaselineOffsetPx,
            yAxisTextPaint
        )
    }
}

private fun DrawScope.drawRightRhrYAxis(
    rhrAxisSpec: HrvTrendYAxisSpec,
    plotRight: Float,
    topPad: Float,
    plotH: Float,
    unitLabel: String,
    rhrColor: Color,
    rhrValueToY: (Double) -> Float
) {
    val tickLenPx = RHR_AXIS_TICK_LENGTH_DP.dp.toPx()
    val labelStartX = plotRight + RHR_AXIS_LABEL_START_GAP_DP.dp.toPx()
    val baselineOffsetPx = Y_AXIS_LABEL_BASELINE_OFFSET_DP.dp.toPx()

    drawLine(
        color = rhrColor.copy(alpha = RHR_AXIS_SPINE_ALPHA),
        start = Offset(plotRight, topPad),
        end = Offset(plotRight, topPad + plotH),
        strokeWidth = 1.dp.toPx()
    )

    val rhrTickPaint = Paint().apply {
        isAntiAlias = true
        color = rhrColor.toArgb()
        textSize = AXIS_TEXT_SP.sp.toPx()
        textAlign = Paint.Align.LEFT
    }
    val rhrUnitPaint = Paint(rhrTickPaint).apply {
        textSize = RHR_AXIS_UNIT_TEXT_SP.sp.toPx()
        isFakeBoldText = true
    }

    val unitBaselineY = max(
        RHR_AXIS_UNIT_MIN_BASELINE_DP.dp.toPx(),
        topPad - RHR_AXIS_UNIT_OFFSET_ABOVE_TOP_DP.dp.toPx()
    )
    val unitWidthPx = rhrUnitPaint.measureText(unitLabel)
    val maxUnitX = (size.width - unitWidthPx - RHR_AXIS_UNIT_RIGHT_EDGE_PAD_DP.dp.toPx()).coerceAtLeast(plotRight)
    val unitX = labelStartX.coerceAtMost(maxUnitX)
    drawContext.canvas.nativeCanvas.drawText(unitLabel, unitX, unitBaselineY, rhrUnitPaint)

    rhrAxisSpec.ticks.forEach { tick ->
        val y = rhrValueToY(tick.value)
        drawLine(
            color = rhrColor.copy(alpha = RHR_AXIS_SPINE_ALPHA),
            start = Offset(plotRight, y),
            end = Offset(plotRight + tickLenPx, y),
            strokeWidth = 1.dp.toPx()
        )
        drawContext.canvas.nativeCanvas.drawText(
            tick.label,
            labelStartX,
            y + baselineOffsetPx,
            rhrTickPaint
        )
    }
}

private fun DrawScope.drawRestingHrOverlay(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    activeEpochDay: Long?,
    rhrColor: Color,
    dotFillColor: Color,
    rhrValueToY: (Double) -> Float
) {
    val rhrPoints = points.mapNotNull { point ->
        val bpm = point.restingHrBpm?.takeIf { it > 0 } ?: return@mapNotNull null
        Pair(point, Offset(geometry.hrvPointX(point.epochDay), rhrValueToY(bpm.toDouble())))
    }
    if (rhrPoints.isEmpty()) return

    if (rhrPoints.size >= 2) {
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(RHR_DASH_ON_PX, RHR_DASH_OFF_PX), 0f)
        val rhrPath = Path().apply {
            moveTo(rhrPoints.first().second.x, rhrPoints.first().second.y)
            for (idx in 1 until rhrPoints.size) {
                lineTo(rhrPoints[idx].second.x, rhrPoints[idx].second.y)
            }
        }
        drawPath(
            path = rhrPath,
            color = rhrColor,
            style = Stroke(
                width = RHR_LINE_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = dashEffect
            )
        )
    }

    val ringRadiusPx = RHR_RING_RADIUS_DP.dp.toPx()
    val ringStrokePx = RHR_RING_STROKE_DP.dp.toPx()
    val activeHaloPx = RHR_ACTIVE_HALO_RADIUS_DP.dp.toPx()

    rhrPoints.forEach { (point, center) ->
        if (activeEpochDay != null && point.epochDay == activeEpochDay) {
            drawCircle(
                color = rhrColor.copy(alpha = RHR_ACTIVE_HALO_ALPHA),
                radius = activeHaloPx,
                center = center
            )
        }
        drawCircle(color = dotFillColor, radius = ringRadiusPx, center = center)
        drawCircle(
            color = rhrColor,
            radius = ringRadiusPx,
            center = center,
            style = Stroke(width = ringStrokePx)
        )
    }
}

private fun DrawScope.drawSwcCorridor(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    corridorColor: Color,
    boundaryColor: Color,
    valueToY: (Double) -> Float
) {
    val corridorPoints = points.mapNotNull { p ->
        if (p.swcLower != null && p.swcUpper != null) {
            Triple(geometry.hrvPointX(p.epochDay), valueToY(p.swcLower), valueToY(p.swcUpper))
        } else {
            null
        }
    }
    if (corridorPoints.size < 2) return

    val corridorPath = Path().apply {
        moveTo(corridorPoints.first().first, corridorPoints.first().third)
        for (pt in corridorPoints) {
            lineTo(pt.first, pt.third)
        }
        for (k in corridorPoints.indices.reversed()) {
            val pt = corridorPoints[k]
            lineTo(pt.first, pt.second)
        }
        close()
    }
    drawPath(corridorPath, color = corridorColor)

    val upperPath = Path().apply {
        moveTo(corridorPoints.first().first, corridorPoints.first().third)
        for (pt in corridorPoints) lineTo(pt.first, pt.third)
    }
    val lowerPath = Path().apply {
        moveTo(corridorPoints.first().first, corridorPoints.first().second)
        for (pt in corridorPoints) lineTo(pt.first, pt.second)
    }
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(SWC_DASH_ON_PX, SWC_DASH_OFF_PX), 0f)
    val stroke = Stroke(width = SWC_STROKE_DP.dp.toPx(), pathEffect = dashEffect)
    drawPath(upperPath, color = boundaryColor, style = stroke)
    drawPath(lowerPath, color = boundaryColor, style = stroke)
}

private fun DrawScope.drawRollingHrvLine(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    valueToY: (Double) -> Float
) {
    val rollingPoints = points.mapNotNull { p ->
        p.mu7d?.let { Pair(p, Offset(geometry.hrvPointX(p.epochDay), valueToY(it))) }
    }
    if (rollingPoints.size < 2) return

    val strokePx = ROLLING_LINE_STROKE_DP.dp.toPx()
    for (k in 0 until rollingPoints.size - 1) {
        val (_, offset1) = rollingPoints[k]
        val (p2, offset2) = rollingPoints[k + 1]
        drawLine(
            color = readinessStatusColor(p2.status),
            start = offset1,
            end = offset2,
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawDailyHrvScatter(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    valueToY: (Double) -> Float
) {
    val haloRadiusPx = SCATTER_HALO_RADIUS_DP.dp.toPx()
    val coreRadiusPx = SCATTER_CORE_RADIUS_DP.dp.toPx()
    points.forEach { p ->
        val raw = p.rawValue ?: return@forEach
        val center = Offset(geometry.hrvPointX(p.epochDay), valueToY(raw))
        val ptColor = readinessStatusColor(p.status)
        drawCircle(color = ptColor.copy(alpha = SCATTER_HALO_ALPHA), radius = haloRadiusPx, center = center)
        drawCircle(color = ptColor, radius = coreRadiusPx, center = center)
    }
}

private fun DrawScope.drawTrainingLoadBars(
    points: List<HrvTrendPoint>,
    maxLoad: Double,
    geometry: HrvTrendXAxisGeometry,
    bounds: HrvPlotBounds,
    activeEpochDay: Long?,
    palette: TrainingLoadBarPalette
) {
    val cornerRadius = CornerRadius(LOAD_BAR_CORNER_RADIUS_DP.dp.toPx(), LOAD_BAR_CORNER_RADIUS_DP.dp.toPx())
    val minBarHeightPx = LOAD_BAR_MIN_HEIGHT_DP.dp.toPx()
    val axisBottomY = bounds.topPad + bounds.plotH
    val activeStrokePx = LOAD_BAR_ACTIVE_STROKE_DP.dp.toPx()

    points.forEach { p ->
        val load = p.trainingLoad
        if (load != null && load > 0.0) {
            val barH = (load / maxLoad * (bounds.plotH * LOAD_BAR_MAX_HEIGHT_FRACTION))
                .toFloat()
                .coerceAtLeast(minBarHeightPx)
            val barLeft = geometry.trainingLoadBarLeftX(p.epochDay)
            val barRight = geometry.trainingLoadBarRightX(p.epochDay)
            val barY = axisBottomY - barH
            val isHighlighted = activeEpochDay != null && p.epochDay == activeEpochDay

            val barPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(barLeft, barY, barRight, axisBottomY),
                        topLeft = cornerRadius,
                        topRight = cornerRadius,
                        bottomLeft = CornerRadius.Zero,
                        bottomRight = CornerRadius.Zero
                    )
                )
            }
            drawPath(barPath, color = if (isHighlighted) palette.activeBarColor else palette.barColor)
            if (isHighlighted) {
                drawPath(barPath, color = palette.activeStrokeColor, style = Stroke(width = activeStrokePx))
            }
        }
    }
}

private fun DrawScope.drawXAxisDateTicks(
    points: List<HrvTrendPoint>,
    geometry: HrvTrendXAxisGeometry,
    bounds: HrvPlotBounds,
    tickColor: Color,
    textPaint: Paint,
    locale: Locale
) {
    val leftPad = bounds.leftPad
    val axisBottomY = bounds.topPad + bounds.plotH
    val dateStep = max(1, points.size / X_AXIS_TARGET_TICK_COUNT)
    val dateFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
    val tickLenPx = X_AXIS_TICK_LENGTH_DP.dp.toPx()
    val tickStrokePx = X_AXIS_TICK_STROKE_DP.dp.toPx()
    val labelBaselineY = axisBottomY + X_AXIS_LABEL_BASELINE_OFFSET_DP.dp.toPx()
    val minGapPx = X_AXIS_LABEL_MIN_GAP_DP.dp.toPx()
    val rightEdgePadPx = X_AXIS_LABEL_EDGE_PAD_DP.dp.toPx()
    val minLabelLeft = (leftPad - X_AXIS_LABEL_LEFT_OVERHANG_DP.dp.toPx()).coerceAtLeast(rightEdgePadPx)
    var lastLabelRight = Float.NEGATIVE_INFINITY

    for (i in points.indices step dateStep) {
        val p = points[i]
        val tickX = geometry.hrvPointX(p.epochDay)
        val shortDate = try {
            LocalDate.parse(p.dateIso).format(dateFormatter)
        } catch (_: Exception) {
            if (p.dateIso.length >= ISO_DATE_MIN_LENGTH) {
                p.dateIso.substring(ISO_MONTH_DAY_START_INDEX)
            } else {
                p.dateIso
            }
        }
        val textWidth = textPaint.measureText(shortDate)
        val maxLabelLeft = (size.width - textWidth - rightEdgePadPx).coerceAtLeast(minLabelLeft)
        val labelLeft = (tickX - textWidth * X_AXIS_CENTER_FACTOR).coerceIn(minLabelLeft, maxLabelLeft)
        if (labelLeft < lastLabelRight + minGapPx) {
            continue
        }

        drawLine(
            color = tickColor,
            start = Offset(tickX, axisBottomY),
            end = Offset(tickX, axisBottomY + tickLenPx),
            strokeWidth = tickStrokePx
        )
        drawContext.canvas.nativeCanvas.drawText(shortDate, labelLeft, labelBaselineY, textPaint)
        lastLabelRight = labelLeft + textWidth
    }
}

private fun DrawScope.drawScrubCursorAndTooltip(
    cursorX: Float,
    bounds: HrvPlotBounds,
    tooltipLines: List<String>,
    palette: HrvCanvasPalette
) {
    drawLine(
        color = palette.cursorColor.copy(alpha = CURSOR_ALPHA),
        start = Offset(cursorX, bounds.topPad),
        end = Offset(cursorX, bounds.topPad + bounds.plotH),
        strokeWidth = CURSOR_STROKE_DP.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(CURSOR_DASH_ON_PX, CURSOR_DASH_OFF_PX), 0f)
    )

    val tooltipPaint = Paint().apply {
        isAntiAlias = true
        color = palette.tooltipTextColor.toArgb()
        textSize = TOOLTIP_TEXT_SP.sp.toPx()
        isFakeBoldText = true
    }
    val bgPaint = Paint().apply {
        isAntiAlias = true
        color = palette.tooltipBgColor.toArgb()
    }

    val maxLineW = tooltipLines.maxOf { tooltipPaint.measureText(it) }
    val lineHeightPx = TOOLTIP_LINE_HEIGHT_SP.sp.toPx()
    val padH = TOOLTIP_PAD_H_DP.dp.toPx()
    val preferredMinTipX = bounds.leftPad + padH
    val preferredMaxTipX = (size.width - maxLineW - padH).coerceAtLeast(padH)
    val tipX = if (preferredMinTipX <= preferredMaxTipX) {
        (cursorX - maxLineW * X_AXIS_CENTER_FACTOR).coerceIn(preferredMinTipX, preferredMaxTipX)
    } else {
        preferredMaxTipX
    }
    val firstBaselineY = bounds.topPad + TOOLTIP_FIRST_BASELINE_OFFSET_DP.dp.toPx()
    val bottomY = firstBaselineY + (tooltipLines.size - 1) * lineHeightPx + TOOLTIP_BOTTOM_PAD_DP.dp.toPx()
    val cornerPx = TOOLTIP_CORNER_RADIUS_DP.dp.toPx()

    drawContext.canvas.nativeCanvas.drawRoundRect(
        tipX - padH,
        firstBaselineY - TOOLTIP_TOP_ASCENT_DP.dp.toPx(),
        tipX + maxLineW + padH,
        bottomY,
        cornerPx,
        cornerPx,
        bgPaint
    )

    tooltipLines.forEachIndexed { idx, line ->
        drawContext.canvas.nativeCanvas.drawText(
            line,
            tipX,
            firstBaselineY + idx * lineHeightPx,
            tooltipPaint
        )
    }
}
