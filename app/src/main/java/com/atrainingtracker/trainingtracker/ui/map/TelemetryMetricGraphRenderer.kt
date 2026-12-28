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
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.State
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.abs

internal const val TELEMETRY_CHART_START_PADDING_DP = 50
internal const val TELEMETRY_CHART_PORTRAIT_END_PADDING_DP = 52
internal const val TELEMETRY_CHART_BOTTOM_PADDING_DP = 24
internal const val TELEMETRY_CHART_TOP_PADDING_DP = 8
internal const val TELEMETRY_CHART_HEIGHT_DP = 110

private const val PORTRAIT_STRIP_OFFSET_DP = 3
private const val PORTRAIT_STRIP_INSET_DP = 8
private const val PORTRAIT_STRIP_MIN_WIDTH_DP = 10
private const val ZONE_LABEL_MIN_HEIGHT_DP = 12
private const val GLYPH_ASCENT_FACTOR = 0.80f
private const val GLYPH_DESCENT_FACTOR = 0.12f
private const val MAX_NICE_TICK_COUNT = 4
private const val THRESHOLD_DASH_ALPHA = 0.35f
private const val BOUNDARY_GRID_ALPHA = 0.35f
private const val VERTICAL_GRID_ALPHA = 0.30f
private const val TOP_BASELINE_OFFSET_PX = 10f
private const val ZOOM_START_LABEL_THRESHOLD = 1.01f
private const val START_BOUNDARY_THRESHOLD_DP = 40
private const val END_BOUNDARY_EXTRA_DP = 16
private const val MIN_MILESTONE_SPACING_DP = 12
private const val HRV_GAP_FILL_ALPHA = 0.12f
private const val HRV_GAP_HATCH_ALPHA = 0.22f
private const val HRV_GAP_HATCH_SPACING_DP = 10
private const val CALIB_WINDOW_FILL_ALPHA = 0.08f
private const val DRIFT_POLY_FILL_ALPHA = 0.22f
private const val SINGLE_DOT_RADIUS_DP = 2.5f
private const val CURSOR_LINE_ALPHA = 0.85f
private const val CURSOR_LINE_WIDTH_DP = 1.5f
private const val CURSOR_HALO_ALPHA = 0.35f
private const val CURSOR_HALO_RADIUS_DP = 6
private const val CURSOR_DOT_RADIUS_DP = 3.5f
private const val X_LABEL_BOTTOM_OFFSET_DP = 4
private const val GUTTER_LEFT_DP = 2
private const val GUTTER_RIGHT_INSET_DP = 4
private const val LEFT_AXIS_LABEL_X_DP = 6
private const val MIN_LABEL_GAP_DP = 2

/**
 * Strongly-typed data & Y-axis domain state extracted from [TelemetryMetricGraph] so the
 * `drawWithCache` lambda depends on cohesive value objects instead of 43 loose `remember` keys
 * (`REQ-UI-2821.1` / `ATT-10238`).
 */
internal data class TelemetryChartDomainState(
    val isTrackless: Boolean,
    val isTimeDomain: Boolean,
    val totalSpan: Double,
    val visibleSpan: Double,
    val rawValues: List<Double?>,
    val dataMin: Double,
    val dataMax: Double,
    val visibleAverageValue: Double?,
    val canRenderFreshModelOverlay: Boolean,
    val freshHrTrajectory: List<Double?>,
    val hasPowerChannelForBalance: Boolean = false
)

/**
 * Strongly-typed visual styling, zone bands, gradient stops, and marginal histogram inputs.
 */
internal data class TelemetryChartStylingState(
    val accentColor: Color,
    val useZoneColoredCurve: Boolean,
    val zoneBands: List<TelemetryZoneBand>,
    val zoneStrokeStops: List<Pair<Float, Color>>,
    val zoneFillStops: List<Pair<Float, Color>>,
    val thresholdDashes: List<Double>,
    val nonZonedHistogram: List<LinearHistogramBin>
)

/**
 * Strongly-typed viewport, layout orientation, and overlay selection inputs.
 */
internal data class TelemetryChartViewportConfig(
    val startDist: Double,
    val zoomScale: Float,
    val isLandscape: Boolean,
    val currentLocale: Locale,
    val zoneDistribution: ZoneDistributionData?,
    val zoneDisplayMode: ZoneCardDisplayMode,
    val effectiveShowFreshModel: Boolean,
    val activeOverlaySeries: List<TelemetrySourceSeries>,
    val overlaySeries: List<TelemetrySourceSeries>
)

/**
 * Hoisted Android `Paint` and formatter instances reused across draw passes.
 */
internal data class TelemetryChartDrawPaints(
    val axisTextPaint: Paint,
    val averageLabelPaint: Paint,
    val zoneLabelPaint: Paint,
    val distanceFormatter: DistanceFormatter
)

/**
 * Complete non-scrub configuration for [TelemetryMetricGraph]'s `Modifier.drawWithCache` pass.
 * Scrubbing `currentDistance` is intentionally excluded and read strictly via `State<Double?>`
 * inside `onDrawBehind` (`REQ-UI-2803.2`).
 */
internal data class TelemetryChartDrawConfig(
    val spec: MetricChartSpec,
    val context: MetricChartContext,
    val domain: TelemetryChartDomainState,
    val styling: TelemetryChartStylingState,
    val viewport: TelemetryChartViewportConfig,
    val paints: TelemetryChartDrawPaints,
    val colorScheme: ColorScheme,
    val curveCacheBuildListener: (() -> Unit)?
)

private data class TelemetryPlotGeometry(
    val startPaddingPx: Float,
    val endPaddingPx: Float,
    val topPaddingPx: Float,
    val bottomPaddingPx: Float,
    val rawChartWidthPx: Float,
    val chartWidthPx: Float,
    val chartHeightPx: Float,
    val baselineY: Float
)

/**
 * Builds the `Modifier.drawWithCache` closure for [TelemetryMetricGraph] using cohesive
 * [TelemetryChartDrawConfig] and reading [currentDistanceState] strictly inside `onDrawBehind`.
 */
internal fun buildTelemetryChartDrawCache(
    pathPoints: List<PathPoint>,
    config: TelemetryChartDrawConfig,
    currentDistanceState: State<Double?>
): CacheDrawScope.() -> DrawResult = {
    val geom = resolvePlotGeometry(config.viewport.isLandscape)
    val valueToY: (Double) -> Float = { v ->
        TelemetryZoneMath.mapTelemetryValueToY(
            v, config.domain.dataMin, config.domain.dataMax, geom.topPaddingPx, geom.chartHeightPx,
            config.spec.isInvertedYAxis
        )
    }
    val cachedCurves = buildCachedGeometryForDrawConfig(pathPoints, config, geom, density)
    config.curveCacheBuildListener?.invoke()

    onDrawBehind {
        drawZoneBandsLayer(geom, config, valueToY)
        drawPortraitMarginalStripLayer(geom, config, valueToY)
        val fallbackNiceTicks = drawReferenceGuidelinesLayer(geom, config, cachedCurves, valueToY)
        drawYAxisLabelsLayer(geom, config, fallbackNiceTicks, valueToY)
        drawBoundaryAndXAxisLayer(geom, config)
        drawCachedCurvesLayer(geom, config, cachedCurves)
        drawAverageLineIfVisible(geom, config, cachedCurves, valueToY)
        drawScrubbingCursorLayer(geom, config, pathPoints, cachedCurves, currentDistanceState.value, valueToY)
    }
}

private fun buildCachedGeometryForDrawConfig(
    pathPoints: List<PathPoint>,
    config: TelemetryChartDrawConfig,
    geom: TelemetryPlotGeometry,
    densityPxPerDp: Float
): CachedTelemetryCurveGeometry = buildCachedTelemetryCurveGeometry(
    pathPoints = pathPoints,
    rawValues = config.domain.rawValues,
    metricType = config.spec.metricType,
    isTimeDomain = config.domain.isTimeDomain,
    startDist = config.viewport.startDist,
    visibleSpan = config.domain.visibleSpan,
    dataMin = config.domain.dataMin,
    dataMax = config.domain.dataMax,
    startPaddingPx = geom.startPaddingPx,
    topPaddingPx = geom.topPaddingPx,
    chartWidthPx = geom.chartWidthPx,
    chartHeightPx = geom.chartHeightPx,
    densityPxPerDp = densityPxPerDp,
    accentColor = config.styling.accentColor,
    useZoneColoredCurve = config.styling.useZoneColoredCurve,
    zoneStrokeStops = config.styling.zoneStrokeStops,
    zoneFillStops = config.styling.zoneFillStops,
    effectiveHrThresholds = config.context.hrThresholds,
    effectivePowerThresholds = config.context.powerThresholds,
    dfaA1ThresholdT1 = config.context.dfaA1ThresholdT1,
    dfaA1ThresholdT2 = config.context.dfaA1ThresholdT2,
    isDarkSurface = config.context.isDarkSurface,
    canRenderFreshModelOverlay = config.domain.canRenderFreshModelOverlay,
    effectiveShowFreshModel = config.viewport.effectiveShowFreshModel,
    freshHrTrajectory = config.domain.freshHrTrajectory,
    activeOverlaySeries = config.viewport.activeOverlaySeries,
    allOverlaySeries = config.viewport.overlaySeries,
    unit = config.context.unit,
    paceCeilingMinKm = config.context.paceCeilingMinKm
)

private fun CacheDrawScope.resolvePlotGeometry(isLandscape: Boolean): TelemetryPlotGeometry {
    val startPaddingPx = TELEMETRY_CHART_START_PADDING_DP.dp.toPx()
    val endPaddingPx = if (isLandscape) 0.dp.toPx() else TELEMETRY_CHART_PORTRAIT_END_PADDING_DP.dp.toPx()
    val bottomPaddingPx = TELEMETRY_CHART_BOTTOM_PADDING_DP.dp.toPx()
    val topPaddingPx = TELEMETRY_CHART_TOP_PADDING_DP.dp.toPx()
    val rawChartWidthPx = size.width - startPaddingPx - endPaddingPx
    val chartWidthPx = rawChartWidthPx.coerceAtLeast(1f)
    val chartHeightPx = (size.height - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)
    return TelemetryPlotGeometry(
        startPaddingPx = startPaddingPx,
        endPaddingPx = endPaddingPx,
        topPaddingPx = topPaddingPx,
        bottomPaddingPx = bottomPaddingPx,
        rawChartWidthPx = rawChartWidthPx,
        chartWidthPx = chartWidthPx,
        chartHeightPx = chartHeightPx,
        baselineY = topPaddingPx + chartHeightPx
    )
}

private fun DrawScope.drawZoneBandsLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    valueToY: (Double) -> Float
) {
    if (config.styling.zoneBands.isEmpty()) return
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val drawRightAxisLabels = config.viewport.zoneDistribution == null &&
        config.styling.nonZonedHistogram.isEmpty() &&
        !config.viewport.isLandscape
    val minLabelHeightPx = ZONE_LABEL_MIN_HEIGHT_DP.dp.toPx()
    val zoneLabelPaint = config.paints.zoneLabelPaint
    val rightAxisCenterX = geom.startPaddingPx + geom.chartWidthPx + (geom.endPaddingPx / 2f)

    for (band in config.styling.zoneBands) {
        val yTop = valueToY(band.maxVal)
        val yBottom = valueToY(band.minVal)
        val rectTop = minOf(yTop, yBottom)
        val rectHeight = abs(yTop - yBottom)
        drawRect(
            color = band.color.copy(alpha = TelemetryZoneMath.ZONE_BAND_ALPHA),
            topLeft = Offset(geom.startPaddingPx, rectTop),
            size = Size(geom.chartWidthPx, rectHeight)
        )
        val canRenderLabel = drawRightAxisLabels &&
            band.label.isNotEmpty() &&
            TelemetryZoneMath.shouldRenderZoneLabel(rectHeight, minLabelHeightPx)
        if (canRenderLabel) {
            val yCenter = rectTop + (rectHeight / 2f)
            val textBaseline = yCenter - ((zoneLabelPaint.descent() + zoneLabelPaint.ascent()) / 2f)
            nativeCanvas.drawText(band.label, rightAxisCenterX, textBaseline, zoneLabelPaint)
        }
    }
}

private fun DrawScope.drawPortraitMarginalStripLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    valueToY: (Double) -> Float
) {
    if (config.viewport.isLandscape) return
    val stripStartPx = geom.startPaddingPx + geom.chartWidthPx + PORTRAIT_STRIP_OFFSET_DP.dp.toPx()
    val stripWidthPx = (geom.endPaddingPx - PORTRAIT_STRIP_INSET_DP.dp.toPx())
        .coerceAtLeast(PORTRAIT_STRIP_MIN_WIDTH_DP.dp.toPx())

    val zoneDistribution = config.viewport.zoneDistribution
    if (zoneDistribution != null) {
        drawMarginalZoneDistribution(
            zoneDistribution = zoneDistribution,
            zoneDisplayMode = config.viewport.zoneDisplayMode,
            zoneBands = config.styling.zoneBands,
            dataMin = config.domain.dataMin,
            dataMax = config.domain.dataMax,
            style = MarginalZoneDistributionStyle(
                stripStartPx = stripStartPx,
                stripWidthPx = stripWidthPx,
                zoneTrackAlpha = MARGINAL_HISTOGRAM_BG_ALPHA,
                zoneFillAlpha = 1f,
                zoneCornerRadiusPx = 0f,
                histogramCornerRadiusPx = 0f,
                histogramForegroundAlpha = 1f,
                minHistogramBarHeightPx = 1f
            ),
            valueToY = valueToY
        )
    } else if (config.styling.nonZonedHistogram.isNotEmpty()) {
        drawMarginalHistogramBars(
            bins = config.styling.nonZonedHistogram,
            dataMin = config.domain.dataMin,
            dataMax = config.domain.dataMax,
            stripStartPx = stripStartPx,
            stripWidthPx = stripWidthPx,
            valueToY = valueToY,
            rangeMinOf = { it.rangeMin },
            rangeMaxOf = { it.rangeMax },
            durationSecOf = { it.durationSec },
            percentageOf = { it.percentage },
            colorOf = { it.color }
        )
    }
}

private fun DrawScope.drawReferenceGuidelinesLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    cachedCurves: CachedTelemetryCurveGeometry,
    valueToY: (Double) -> Float
): List<Double> {
    val axisTextPaint = config.paints.axisTextPaint
    val glyphAscent = maxOf(axisTextPaint.ascent(), -axisTextPaint.textSize * GLYPH_ASCENT_FACTOR)
    val glyphDescent = minOf(axisTextPaint.descent(), axisTextPaint.textSize * GLYPH_DESCENT_FACTOR)
    val labelSlotPx = (glyphDescent - glyphAscent + MIN_LABEL_GAP_DP.dp.toPx()).coerceAtLeast(1f)
    val needsUnzonedTicks = config.spec.supportsUnzonedNiceTicks && !config.spec.hasConfiguredZones(config.context)
    val fallbackNiceTicks = if (needsUnzonedTicks) {
        val maxTickCount = ((geom.chartHeightPx / labelSlotPx).toInt() - 1).coerceIn(1, MAX_NICE_TICK_COUNT)
        TelemetryZoneMath.calculateNiceIntermediateTicks(
            metricType = config.spec.metricType,
            dataMin = config.domain.dataMin,
            dataMax = config.domain.dataMax,
            maxTickCount = maxTickCount
        )
    } else {
        emptyList()
    }

    val linesToDraw = if (config.styling.thresholdDashes.isNotEmpty()) {
        config.styling.thresholdDashes.map { MetricReferenceLine(value = it, alpha = THRESHOLD_DASH_ALPHA) }
    } else {
        config.spec.computeFallbackReferenceLines(
            dataMin = config.domain.dataMin,
            dataMax = config.domain.dataMax,
            fallbackNiceTicks = fallbackNiceTicks,
            context = config.context
        )
    }

    val plotEndX = geom.startPaddingPx + geom.chartWidthPx
    for (line in linesToDraw) {
        val y = valueToY(line.value)
        drawLine(
            color = config.colorScheme.outlineVariant.copy(alpha = line.alpha),
            start = Offset(geom.startPaddingPx, y),
            end = Offset(plotEndX, y),
            strokeWidth = 1f,
            pathEffect = cachedCurves.thresholdDashEffect
        )
    }
    return fallbackNiceTicks
}

private fun DrawScope.drawYAxisLabelsLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    fallbackNiceTicks: List<Double>,
    valueToY: (Double) -> Float
) {
    val axisTextPaint = config.paints.axisTextPaint
    val averageLabelPaint = config.paints.averageLabelPaint
    val glyphAscent = maxOf(axisTextPaint.ascent(), -axisTextPaint.textSize * GLYPH_ASCENT_FACTOR)
    val glyphDescent = minOf(axisTextPaint.descent(), axisTextPaint.textSize * GLYPH_DESCENT_FACTOR)
    val minLabelGapPx = MIN_LABEL_GAP_DP.dp.toPx()
    val topBaselineY = maxOf(geom.topPaddingPx + TOP_BASELINE_OFFSET_PX, -axisTextPaint.ascent() + 2f)
    val bottomBaselineY = geom.baselineY
    val candidates = buildYAxisLabelCandidates(
        config = config,
        fallbackNiceTicks = fallbackNiceTicks,
        topBaselineY = topBaselineY,
        bottomBaselineY = bottomBaselineY,
        valueToY = valueToY
    )
    val placedLabels = resolveTelemetryYAxisLabels(
        candidates = candidates,
        ascent = glyphAscent,
        descent = glyphDescent,
        minVerticalGapPx = minLabelGapPx
    )
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val gutterLeftPx = GUTTER_LEFT_DP.dp.toPx()
    val gutterRightPx = (geom.startPaddingPx - GUTTER_RIGHT_INSET_DP.dp.toPx()).coerceAtLeast(gutterLeftPx)
    val maxGutterWidthPx = (gutterRightPx - gutterLeftPx).coerceAtLeast(1f)
    val leftAxisX = LEFT_AXIS_LABEL_X_DP.dp.toPx()

    for (placed in placedLabels) {
        if (placed.alignment == TelemetryYAxisLabelAlignment.RIGHT_GUTTER) {
            averageLabelPaint.textSize = axisTextPaint.textSize
            val rawWidth = averageLabelPaint.measureText(placed.text)
            averageLabelPaint.textSize = computeFittedGutterTextSize(
                baseTextSizePx = axisTextPaint.textSize,
                measuredTextWidthPx = rawWidth,
                maxGutterWidthPx = maxGutterWidthPx
            )
            val labelX = computeRightAlignedGutterX(
                textWidthPx = averageLabelPaint.measureText(placed.text),
                gutterLeftPx = gutterLeftPx,
                gutterRightPx = gutterRightPx
            )
            nativeCanvas.drawText(placed.text, labelX, placed.baselineY, averageLabelPaint)
        } else {
            nativeCanvas.drawText(placed.text, leftAxisX, placed.baselineY, axisTextPaint)
        }
    }
}

private fun buildYAxisLabelCandidates(
    config: TelemetryChartDrawConfig,
    fallbackNiceTicks: List<Double>,
    topBaselineY: Float,
    bottomBaselineY: Float,
    valueToY: (Double) -> Float
): List<TelemetryYAxisLabelCandidate> {
    val metricType = config.spec.metricType
    val locale = config.viewport.currentLocale
    val topAxisValue = if (config.spec.isInvertedYAxis) config.domain.dataMin else config.domain.dataMax
    val bottomAxisValue = if (config.spec.isInvertedYAxis) config.domain.dataMax else config.domain.dataMin
    val intermediateAxisValues = if (config.spec.supportsIntermediateAxisLabels) {
        config.styling.thresholdDashes.ifEmpty { fallbackNiceTicks }
    } else {
        emptyList()
    }
    return buildList {
        buildAverageYAxisCandidate(config, topBaselineY, bottomBaselineY, valueToY)?.let(::add)
        addAll(buildThresholdYAxisCandidates(config, intermediateAxisValues, topBaselineY, bottomBaselineY, valueToY))
        add(
            TelemetryYAxisLabelCandidate(
                id = "top",
                text = TelemetryMetricUtils.formatYAxisValue(topAxisValue, metricType, locale),
                baselineY = topBaselineY,
                priority = Y_AXIS_PRIORITY_EXTREMA,
                alignment = TelemetryYAxisLabelAlignment.LEFT_GUTTER
            )
        )
        add(
            TelemetryYAxisLabelCandidate(
                id = "bottom",
                text = TelemetryMetricUtils.formatYAxisValue(bottomAxisValue, metricType, locale),
                baselineY = bottomBaselineY,
                priority = Y_AXIS_PRIORITY_EXTREMA,
                alignment = TelemetryYAxisLabelAlignment.LEFT_GUTTER
            )
        )
    }
}

private fun buildAverageYAxisCandidate(
    config: TelemetryChartDrawConfig,
    topBaselineY: Float,
    bottomBaselineY: Float,
    valueToY: (Double) -> Float
): TelemetryYAxisLabelCandidate? {
    val avg = config.domain.visibleAverageValue ?: return null
    val avgLabel = TelemetryMetricUtils.formatAverageYAxisLabel(
        value = avg,
        metricType = config.spec.metricType,
        locale = config.viewport.currentLocale
    )
    val axisTextPaint = config.paints.axisTextPaint
    return if (avgLabel.isEmpty()) {
        null
    } else {
        TelemetryYAxisLabelCandidate(
            id = "avg",
            text = avgLabel,
            baselineY = computeCenteredYAxisBaseline(
                anchorY = valueToY(avg),
                ascent = axisTextPaint.ascent(),
                descent = axisTextPaint.descent(),
                minBaselineY = topBaselineY,
                maxBaselineY = bottomBaselineY
            ),
            priority = Y_AXIS_PRIORITY_AVERAGE,
            alignment = TelemetryYAxisLabelAlignment.RIGHT_GUTTER
        )
    }
}

private fun buildThresholdYAxisCandidates(
    config: TelemetryChartDrawConfig,
    intermediateAxisValues: List<Double>,
    topBaselineY: Float,
    bottomBaselineY: Float,
    valueToY: (Double) -> Float
): List<TelemetryYAxisLabelCandidate> {
    val metricType = config.spec.metricType
    val locale = config.viewport.currentLocale
    val axisTextPaint = config.paints.axisTextPaint
    return intermediateAxisValues.mapIndexed { idx, axisVal ->
        TelemetryYAxisLabelCandidate(
            id = "threshold_$idx",
            text = TelemetryMetricUtils.formatYAxisValue(axisVal, metricType, locale),
            baselineY = computeCenteredYAxisBaseline(
                anchorY = valueToY(axisVal),
                ascent = axisTextPaint.ascent(),
                descent = axisTextPaint.descent(),
                minBaselineY = topBaselineY,
                maxBaselineY = bottomBaselineY
            ),
            priority = Y_AXIS_PRIORITY_THRESHOLD,
            alignment = TelemetryYAxisLabelAlignment.LEFT_GUTTER
        )
    }
}

private fun DrawScope.drawBoundaryAndXAxisLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig
) {
    val plotEndX = geom.startPaddingPx + geom.chartWidthPx
    val gridColor = config.colorScheme.outlineVariant.copy(alpha = BOUNDARY_GRID_ALPHA)
    drawLine(gridColor, Offset(geom.startPaddingPx, geom.topPaddingPx), Offset(plotEndX, geom.topPaddingPx), 1f)
    drawLine(gridColor, Offset(geom.startPaddingPx, geom.baselineY), Offset(plotEndX, geom.baselineY), 1f)

    val labelY = size.height - X_LABEL_BOTTOM_OFFSET_DP.dp.toPx()
    val (endLabelWidth, lastDrawnRightX) = drawXAxisBoundaryLabels(geom, config, plotEndX, labelY)
    val startBoundaryThreshold = geom.startPaddingPx + START_BOUNDARY_THRESHOLD_DP.dp.toPx()
    val endBoundaryThreshold = plotEndX - (endLabelWidth + END_BOUNDARY_EXTRA_DP.dp.toPx())
    val minMilestoneSpacing = MIN_MILESTONE_SPACING_DP.dp.toPx()
    val visibleSpan = config.domain.visibleSpan
    val isTimeDomain = config.domain.isTimeDomain
    val xAxisStep = if (isTimeDomain) {
        ElevationProfileZoomMath.calculateAdaptiveTimeStep(visibleSpan).toDouble()
    } else {
        ElevationProfileZoomMath.calculateAdaptiveDistanceStep(visibleSpan, config.context.unit).toDouble()
    }
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val axisTextPaint = config.paints.axisTextPaint
    val verticalGridColor = config.colorScheme.outlineVariant.copy(alpha = VERTICAL_GRID_ALPHA)

    drawXAxisTicks(
        startValue = config.viewport.startDist,
        visibleSpan = visibleSpan,
        step = xAxisStep,
        plotStartX = geom.startPaddingPx,
        plotWidth = geom.chartWidthPx,
        paint = axisTextPaint,
        labelY = labelY,
        initialLastDrawnRightX = lastDrawnRightX,
        formatLabel = { value ->
            if (isTimeDomain) {
                ElevationProfileZoomMath.formatTimeTick(value.toLong())
            } else {
                TelemetryMetricUtils.formatMilestoneLabel(value, visibleSpan, config.context.unit)
            }
        },
        shouldRenderLabel = { labelLeft, labelRight, prevRightX ->
            TelemetryMetricUtils.shouldRenderMilestoneLabel(
                labelLeft, labelRight, prevRightX, startBoundaryThreshold, endBoundaryThreshold, minMilestoneSpacing
            )
        },
        onTickInBounds = { tickX ->
            drawLine(verticalGridColor, Offset(tickX, geom.topPaddingPx), Offset(tickX, geom.baselineY), 1f)
        },
        onLabelRendered = { _, label, labelLeft, y -> nativeCanvas.drawText(label, labelLeft, y, axisTextPaint) }
    )
}

private fun DrawScope.drawXAxisBoundaryLabels(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    plotEndX: Float,
    labelY: Float
): Pair<Float, Float> {
    val nativeCanvas = drawContext.canvas.nativeCanvas
    val axisTextPaint = config.paints.axisTextPaint
    val startDist = config.viewport.startDist
    val visibleSpan = config.domain.visibleSpan
    val isTimeDomain = config.domain.isTimeDomain
    val endLabel = formatXAxisBoundary(startDist + visibleSpan, isTimeDomain, config.paints.distanceFormatter)
    val endLabelWidth = axisTextPaint.measureText(endLabel)
    nativeCanvas.drawText(endLabel, plotEndX - endLabelWidth, labelY, axisTextPaint)

    val lastDrawnRightX = if (config.viewport.zoomScale > ZOOM_START_LABEL_THRESHOLD) {
        val startLabel = formatXAxisBoundary(startDist, isTimeDomain, config.paints.distanceFormatter)
        nativeCanvas.drawText(startLabel, geom.startPaddingPx, labelY, axisTextPaint)
        geom.startPaddingPx + axisTextPaint.measureText(startLabel)
    } else {
        geom.startPaddingPx
    }
    return endLabelWidth to lastDrawnRightX
}

private fun formatXAxisBoundary(
    value: Double,
    isTimeDomain: Boolean,
    distanceFormatter: DistanceFormatter
): String = if (isTimeDomain) {
    ElevationProfileZoomMath.formatTimeTick(value.toLong())
} else {
    distanceFormatter.format_with_units(value)
}

private fun DrawScope.drawCachedCurvesLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    cachedCurves: CachedTelemetryCurveGeometry
) {
    clipRect(
        left = geom.startPaddingPx,
        top = geom.topPaddingPx,
        right = geom.startPaddingPx + geom.chartWidthPx,
        bottom = geom.baselineY
    ) {
        if (config.spec.isHrvMetric && cachedCurves.gapIntervals.isNotEmpty()) {
            drawHrvArtifactGaps(geom, config.colorScheme, cachedCurves.gapIntervals)
        }
        val dotRadiusPx = SINGLE_DOT_RADIUS_DP.dp.toPx()
        for (dot in cachedCurves.singleDots) {
            drawCircle(color = dot.color, radius = dotRadiusPx, center = dot.center)
        }
        for (idx in cachedCurves.fillPaths.indices) {
            drawPath(path = cachedCurves.fillPaths[idx], brush = cachedCurves.fillBrush)
            val strokeBrush = cachedCurves.strokeBrush
            if (strokeBrush != null) {
                drawPath(
                    path = cachedCurves.strokePaths[idx],
                    brush = strokeBrush,
                    style = cachedCurves.curveStroke
                )
            } else {
                drawPath(
                    path = cachedCurves.strokePaths[idx],
                    color = config.styling.accentColor,
                    style = cachedCurves.curveStroke
                )
            }
        }
        drawFreshModelAndOverlayCurves(geom, cachedCurves)
    }
}

private fun DrawScope.drawHrvArtifactGaps(
    geom: TelemetryPlotGeometry,
    colorScheme: ColorScheme,
    gapIntervals: List<TelemetryGapInterval>
) {
    val plotEndX = geom.startPaddingPx + geom.chartWidthPx
    val hatchSpacing = HRV_GAP_HATCH_SPACING_DP.dp.toPx()
    val hatchStrokePx = 1.dp.toPx()
    val fillColor = colorScheme.outlineVariant.copy(alpha = HRV_GAP_FILL_ALPHA)
    val hatchColor = colorScheme.onSurfaceVariant.copy(alpha = HRV_GAP_HATCH_ALPHA)

    for (gap in gapIntervals) {
        val gLeft = maxOf(geom.startPaddingPx, minOf(gap.startX, gap.endX))
        val gRight = minOf(plotEndX, maxOf(gap.startX, gap.endX))
        if (gRight > gLeft) {
            clipRect(left = gLeft, top = geom.topPaddingPx, right = gRight, bottom = geom.baselineY) {
                drawRect(
                    color = fillColor,
                    topLeft = Offset(gLeft, geom.topPaddingPx),
                    size = Size(gRight - gLeft, geom.chartHeightPx)
                )
                var hatchX = gLeft - geom.chartHeightPx
                while (hatchX < gRight + geom.chartHeightPx) {
                    drawLine(
                        color = hatchColor,
                        start = Offset(hatchX, geom.baselineY),
                        end = Offset(hatchX + geom.chartHeightPx, geom.topPaddingPx),
                        strokeWidth = hatchStrokePx
                    )
                    hatchX += hatchSpacing
                }
            }
        }
    }
}

private fun DrawScope.drawFreshModelAndOverlayCurves(
    geom: TelemetryPlotGeometry,
    cachedCurves: CachedTelemetryCurveGeometry
) {
    cachedCurves.calibWindowBounds?.let { (leftX, rightX) ->
        drawRect(
            color = TTColor.Zone2.copy(alpha = CALIB_WINDOW_FILL_ALPHA),
            topLeft = Offset(leftX, geom.topPaddingPx),
            size = Size(rightX - leftX, geom.chartHeightPx)
        )
    }
    for (driftPoly in cachedCurves.driftPolygons) {
        drawPath(driftPoly, color = TTColor.Zone4.copy(alpha = DRIFT_POLY_FILL_ALPHA))
    }
    val freshPath = cachedCurves.freshModelPath
    val freshStroke = cachedCurves.freshModelStroke
    if (freshPath != null && freshStroke != null) {
        drawPath(path = freshPath, color = TTColor.Zone2, style = freshStroke)
    }
    for (overlayCurve in cachedCurves.overlayCurves) {
        drawPath(path = overlayCurve.path, color = overlayCurve.color, style = overlayCurve.stroke)
    }
}

private fun DrawScope.drawAverageLineIfVisible(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    cachedCurves: CachedTelemetryCurveGeometry,
    valueToY: (Double) -> Float
) {
    val visibleAverage = config.domain.visibleAverageValue
    if (visibleAverage != null && geom.rawChartWidthPx > 0f) {
        drawAverageReferenceLine(
            avgY = valueToY(visibleAverage),
            plotStartX = geom.startPaddingPx,
            plotWidth = geom.rawChartWidthPx,
            color = config.colorScheme.onSurfaceVariant,
            pathEffect = cachedCurves.averageDotEffect
        )
    }
}

private fun DrawScope.drawScrubbingCursorLayer(
    geom: TelemetryPlotGeometry,
    config: TelemetryChartDrawConfig,
    pathPoints: List<PathPoint>,
    cachedCurves: CachedTelemetryCurveGeometry,
    activeScrubDistance: Double?,
    valueToY: (Double) -> Float
) {
    if (activeScrubDistance == null) return
    val cursorDistSpan = resolveScrubCursorSpan(
        pathPoints = pathPoints,
        activeScrubDistance = activeScrubDistance,
        isTimeDomain = config.domain.isTimeDomain,
        isTrackless = config.domain.isTrackless
    )
    val inBounds = cursorDistSpan in 0.0..config.domain.totalSpan &&
        cursorDistSpan in config.viewport.startDist..(config.viewport.startDist + config.domain.visibleSpan)
    if (!inBounds) return

    val plotEndX = geom.startPaddingPx + geom.chartWidthPx
    val cursorX = (
        geom.startPaddingPx + ElevationProfileZoomMath.distanceToCanvasX(
            cursorDistSpan, config.viewport.startDist, config.domain.visibleSpan, geom.chartWidthPx
        )
        ).coerceIn(geom.startPaddingPx, plotEndX)

    drawLine(
        color = config.colorScheme.onSurfaceVariant.copy(alpha = CURSOR_LINE_ALPHA),
        start = Offset(cursorX, geom.topPaddingPx),
        end = Offset(cursorX, geom.baselineY),
        strokeWidth = CURSOR_LINE_WIDTH_DP.dp.toPx(),
        pathEffect = cachedCurves.cursorDashEffect
    )
    drawPrimaryScrubMarker(config, pathPoints, activeScrubDistance, cursorX, valueToY)
    if (config.viewport.activeOverlaySeries.isNotEmpty()) {
        drawMultiSensorOverlayScrubDots(
            overlaySeries = config.viewport.activeOverlaySeries,
            allOverlaySeries = config.viewport.overlaySeries,
            targetValue = cursorDistSpan,
            isTimeDomain = config.domain.isTimeDomain,
            cursorX = cursorX,
            metricType = config.spec.metricType,
            valueToY = valueToY,
            unit = config.context.unit,
            paceCeilingMinKm = config.context.paceCeilingMinKm,
            isDarkSurface = config.context.isDarkSurface,
            avoidZoneColors = config.styling.useZoneColoredCurve
        )
    }
}

private fun resolveScrubCursorSpan(
    pathPoints: List<PathPoint>,
    activeScrubDistance: Double,
    isTimeDomain: Boolean,
    isTrackless: Boolean
): Double = if (isTimeDomain && !isTrackless) {
    val nearestPt = TelemetryMetricUtils.findNearestPoint(
        points = pathPoints,
        targetValue = activeScrubDistance,
        isTimeDomain = false
    )
    (nearestPt?.timeSec ?: 0L).toDouble()
} else {
    activeScrubDistance
}

private fun DrawScope.drawPrimaryScrubMarker(
    config: TelemetryChartDrawConfig,
    pathPoints: List<PathPoint>,
    activeScrubDistance: Double,
    cursorX: Float,
    valueToY: (Double) -> Float
) {
    val nearestPoint = TelemetryMetricUtils.findNearestPoint(
        points = pathPoints,
        targetValue = activeScrubDistance,
        isTimeDomain = config.domain.isTrackless && config.domain.isTimeDomain
    ) ?: return
    val metricVal = TelemetryMetricUtils.extractMetricValue(
        point = nearestPoint,
        metricType = config.spec.metricType,
        unit = config.context.unit,
        paceCeilingMinKm = config.context.paceCeilingMinKm,
        hasPowerChannel = config.domain.hasPowerChannelForBalance
    ) ?: return
    val cursorY = valueToY(metricVal)
    val cursorColor = TelemetryZoneMath.resolveMetricZoneStrokeColor(
        metricType = config.spec.metricType,
        value = metricVal,
        hrThresholds = config.context.hrThresholds,
        powerThresholds = config.context.powerThresholds,
        dfaA1ThresholdT1 = config.context.dfaA1ThresholdT1,
        dfaA1ThresholdT2 = config.context.dfaA1ThresholdT2,
        isDarkSurface = config.context.isDarkSurface,
        unit = config.context.unit,
        hasCustomColorOverride = config.context.hasCustomColorOverride
    ) ?: config.styling.accentColor

    drawCircle(
        color = cursorColor.copy(alpha = CURSOR_HALO_ALPHA),
        radius = CURSOR_HALO_RADIUS_DP.dp.toPx(),
        center = Offset(cursorX, cursorY)
    )
    drawCircle(
        color = cursorColor,
        radius = CURSOR_DOT_RADIUS_DP.dp.toPx(),
        center = Offset(cursorX, cursorY)
    )
}
