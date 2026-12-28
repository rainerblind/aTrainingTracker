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
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng

private const val LANDSCAPE_CHART_WEIGHT = 0.72f
private const val LANDSCAPE_MARGINAL_WEIGHT = 0.28f
private const val MARGINAL_ZONE_TRACK_ALPHA = 0.18f
private const val MARGINAL_ZONE_FILL_ALPHA = 0.85f
private const val MARGINAL_ZONE_CORNER_RADIUS_DP = 3
private const val MARGINAL_TEXT_SHADOW_RADIUS = 4f
private const val MARGINAL_LABEL_MIN_HEIGHT_DP = 12
private const val MARGINAL_ZONE_TEXT_SCALE = 0.55f
private const val MARGINAL_ZONE_TEXT_MIN_PX = 16f
private const val MARGINAL_ZONE_TEXT_MAX_PX = 24f
private const val MARGINAL_BIN_TEXT_SCALE = 0.50f
private const val MARGINAL_BIN_TEXT_MIN_PX = 14f
private const val MARGINAL_BIN_TEXT_MAX_PX = 20f
private const val MARGINAL_TEXT_PADDING_X_DP = 4
private const val MARGINAL_TEXT_END_MARGIN_DP = 6
private const val FRESH_MODEL_CHIP_HEIGHT_DP = 28
private const val PREVIEW_ZONE_TOTAL_SEC = 1200L
private const val PREVIEW_Z1_SEC = 120L
private const val PREVIEW_Z2_SEC = 360L
private const val PREVIEW_Z3_SEC = 480L
private const val PREVIEW_Z4_SEC = 180L
private const val PREVIEW_Z5_SEC = 60L
private const val PREVIEW_Z1_PCT = 10f
private const val PREVIEW_Z2_PCT = 30f
private const val PREVIEW_Z3_PCT = 40f
private const val PREVIEW_Z4_PCT = 15f
private const val PREVIEW_Z5_PCT = 5f
private const val PREVIEW_HR_Z1_MIN = 100.0
private const val PREVIEW_HR_Z1_MAX = 120.0
private const val PREVIEW_HR_Z2_MAX = 140.0
private const val PREVIEW_HR_Z3_MAX = 160.0
private const val PREVIEW_HR_Z4_MAX = 180.0
private const val PREVIEW_HR_Z5_MAX = 200.0
private const val PREVIEW_HR_DATA_MIN = 95.0
private const val PREVIEW_HR_DATA_MAX = 205.0
private const val PREVIEW_ZONE_INDEX_3 = 3
private const val PREVIEW_ZONE_INDEX_4 = 4
private const val PREVIEW_ZONE_INDEX_5 = 5
private const val PREVIEW_SCRUB_DIST_400 = 400.0
private const val PREVIEW_SCRUB_DIST_500 = 500.0

/**
 * Optional test/diagnostic observer invoked whenever [TelemetryMetricGraph] or [ElevationProfile]
 * rebuilds its `Modifier.drawWithCache` curve geometry cache (`REQ-UI-2803.1`).
 */
internal val LocalTelemetryCurveCacheBuildListener = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Metric types supported by [TelemetryMetricGraph].
 * (REQ-UI-206 / ATT-1740)
 */
enum class TelemetryMetricType {
    HEART_RATE,
    SPEED,
    PACE,
    POWER,
    PEDAL_POWER_BALANCE,
    CADENCE,
    SLOPE,
    ALTITUDE,
    W_PRIME_BAL,
    HRV_DFA_A1,
    HRV_RMSSD,
    VERTICAL_OSCILLATION,
    GROUND_CONTACT_TIME,
    STEP_LENGTH,
    VERTICAL_RATIO,
    GROUND_CONTACT_BALANCE,
    TEMPERATURE
}

/**
 * High-performance continuous telemetry graph composable for Heart Rate, Speed/Pace, Cycling
 * Power, HRV, and Running Dynamics curves in Aftermath detailed inspection
 * (`REQ-UI-206`, `REQ-UI-2803`, `REQ-UI-2821`).
 *
 * Invariant: Horizontal paddings strictly match [ElevationProfile] (`start = 50.dp`, `end = 52.dp`
 * Portrait / `0.dp` Landscape, `bottom = 24.dp`), guaranteeing pixel-perfect vertical alignment of
 * horizontal axes and synchronized scrubbing markers across all stacked charts.
 */
@Composable
fun TelemetryMetricGraph(
    pathPoints: List<PathPoint>,
    metricType: TelemetryMetricType,
    currentDistance: Double?,
    onDistanceSelected: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    onPointSelected: (PathPoint?) -> Unit = {},
    xAxisDomain: ProfileXAxisDomain = ProfileXAxisDomain.DISTANCE,
    bSportType: BSportType = BSportType.UNKNOWN,
    zoomScale: Float = 1.0f,
    startDist: Double = 0.0,
    isPanMode: Boolean = false,
    onZoomChanged: ((Float, Double) -> Unit)? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    paceCeilingMinKm: Float = TuningPreferencesDefaults.DEFAULT_PACE_CEILING_MIN_KM,
    enableGestures: Boolean = true,
    zoneDistribution: ZoneDistributionData? = null,
    zoneDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
    cardioPowerDynamics: CardioPowerDynamicsRecord? = null,
    enableCardioPowerDynamics: Boolean = true,
    showFreshModelOverlay: Boolean? = null,
    onShowFreshModelOverlayChange: ((Boolean) -> Unit)? = null,
    dfaA1ThresholdT1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
    dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
    overlaySeries: List<TelemetrySourceSeries> = emptyList(),
    enabledOverlayIds: Set<String> = emptySet(),
    onToggleOverlay: ((String) -> Unit)? = null,
    clearSelectionOnDragEnd: Boolean = true,
    headerTitle: String? = null
) {
    if (pathPoints.isEmpty()) return

    var localShowFreshModel by rememberSaveable { mutableStateOf(false) }
    val effectiveShowFreshModel = showFreshModelOverlay ?: localShowFreshModel
    val overlayState = rememberTelemetryOverlaySelectionState(
        metricType, overlaySeries, enabledOverlayIds, onToggleOverlay
    )
    val drawConfig = rememberTelemetryChartDrawConfig(
        TelemetryChartAssemblyInput(
            pathPoints = pathPoints, metricType = metricType, xAxisDomain = xAxisDomain, bSportType = bSportType,
            zoomScale = zoomScale, startDist = startDist, hrZoneThresholds = hrZoneThresholds,
            powerZoneThresholds = powerZoneThresholds, paceCeilingMinKm = paceCeilingMinKm,
            zoneDistribution = zoneDistribution, zoneDisplayMode = zoneDisplayMode,
            cardioPowerDynamics = cardioPowerDynamics, enableCardioPowerDynamics = enableCardioPowerDynamics,
            effectiveShowFreshModel = effectiveShowFreshModel, dfaA1ThresholdT1 = dfaA1ThresholdT1,
            dfaA1ThresholdT2 = dfaA1ThresholdT2, overlaySeries = overlaySeries,
            activeOverlaySeries = overlayState.activeOverlaySeries
        )
    ) ?: return
    val currentDistanceState = rememberUpdatedState(currentDistance)
    val drawCacheBuilder = remember(drawConfig, pathPoints) {
        buildTelemetryChartDrawCache(pathPoints, drawConfig, currentDistanceState)
    }
    val canvasModifier = buildTelemetryCanvasModifier(
        drawConfig = drawConfig, pathPoints = pathPoints, enableGestures = enableGestures,
        isPanMode = isPanMode, zoomScale = zoomScale, startDist = startDist,
        onZoomChanged = onZoomChanged, onDistanceSelected = onDistanceSelected,
        onPointSelected = onPointSelected, clearSelectionOnDragEnd = clearSelectionOnDragEnd
    )

    TelemetryChartLayout(
        modifier = modifier, drawConfig = drawConfig, canvasModifier = canvasModifier,
        drawCacheBuilder = drawCacheBuilder, headerTitle = headerTitle, overlayState = overlayState,
        onToggleFreshModel = {
            val next = !effectiveShowFreshModel
            localShowFreshModel = next
            onShowFreshModelOverlayChange?.invoke(next)
        }
    )
}

@Composable
private fun buildTelemetryCanvasModifier(
    drawConfig: TelemetryChartDrawConfig,
    pathPoints: List<PathPoint>,
    enableGestures: Boolean = true,
    isPanMode: Boolean = false,
    zoomScale: Float = 1.0f,
    startDist: Double = 0.0,
    onZoomChanged: ((Float, Double) -> Unit)? = null,
    onDistanceSelected: (Double?) -> Unit = {},
    onPointSelected: (PathPoint?) -> Unit = {},
    clearSelectionOnDragEnd: Boolean = true
): Modifier = Modifier
    .fillMaxWidth()
    .height(TELEMETRY_CHART_HEIGHT_DP.dp)
    .telemetryChartGestures(
        enabled = enableGestures,
        totalSpan = drawConfig.domain.totalSpan,
        isTimeDomain = drawConfig.domain.isTimeDomain,
        isTrackless = drawConfig.domain.isTrackless,
        isPanMode = isPanMode,
        startPadding = TELEMETRY_CHART_START_PADDING_DP.dp,
        endPadding = if (drawConfig.viewport.isLandscape) 0.dp else TELEMETRY_CHART_PORTRAIT_END_PADDING_DP.dp,
        zoomScale = zoomScale,
        startDist = startDist,
        pathPoints = pathPoints,
        indexSemantics = ChartScrubIndexSemantics.NEAREST,
        onZoomChanged = onZoomChanged,
        onDistanceSelected = onDistanceSelected,
        onPointSelected = onPointSelected,
        clearSelectionOnDragEnd = clearSelectionOnDragEnd
    )

@Composable
private fun TelemetryChartLayout(
    modifier: Modifier,
    drawConfig: TelemetryChartDrawConfig,
    canvasModifier: Modifier,
    drawCacheBuilder: CacheDrawScope.() -> DrawResult,
    headerTitle: String?,
    overlayState: TelemetryOverlaySelectionState,
    onToggleFreshModel: () -> Unit
) {
    val metricType = drawConfig.spec.metricType
    val isLandscape = drawConfig.viewport.isLandscape

    Column(modifier = modifier.fillMaxWidth()) {
        TelemetryChartHeaderSection(drawConfig, headerTitle, overlayState)
        if (drawConfig.domain.canRenderFreshModelOverlay) {
            FreshHrModelToggleChipRow(
                selected = drawConfig.viewport.effectiveShowFreshModel,
                isLandscape = isLandscape,
                onClick = onToggleFreshModel
            )
        }
        val chartCanvas: @Composable () -> Unit = {
            Spacer(
                modifier = canvasModifier
                    .testTag("telemetry_chart_canvas_${metricType.name}")
                    .drawWithCache(drawCacheBuilder)
            )
        }
        if (isLandscape) {
            LandscapeChartWithMarginalPane(drawConfig = drawConfig, chartCanvas = chartCanvas)
        } else {
            Box(modifier = Modifier.fillMaxWidth()) { chartCanvas() }
        }
    }
}

@Composable
private fun TelemetryChartHeaderSection(
    drawConfig: TelemetryChartDrawConfig,
    headerTitle: String?,
    overlayState: TelemetryOverlaySelectionState
) {
    val metricType = drawConfig.spec.metricType
    val viewport = drawConfig.viewport
    val ctx = drawConfig.context
    val avoidZones = drawConfig.styling.useZoneColoredCurve

    when {
        headerTitle != null -> TelemetryChartTitleHeader(drawConfig, headerTitle, overlayState)
        overlayState.hasMultiSourceOverlays -> MultiSensorOverlayControls(
            metricType = metricType,
            overlaySeries = viewport.overlaySeries,
            enabledOverlayIds = overlayState.effectiveEnabledOverlayIds,
            activeOverlaySeries = viewport.activeOverlaySeries,
            onToggleOverlay = overlayState.onToggleOverlay,
            isLandscape = viewport.isLandscape,
            unit = ctx.unit,
            paceCeilingMinKm = ctx.paceCeilingMinKm,
            isDarkSurface = ctx.isDarkSurface,
            avoidZoneColors = avoidZones
        )
        overlayState.effectiveSingleSourceName != null -> SingleSourceAttributionRow(
            metricType = metricType,
            sourceName = overlayState.effectiveSingleSourceName,
            dotColor = drawConfig.styling.accentColor,
            isLandscape = viewport.isLandscape
        )
    }
}

@Composable
private fun TelemetryChartTitleHeader(
    drawConfig: TelemetryChartDrawConfig,
    headerTitle: String,
    overlayState: TelemetryOverlaySelectionState
) {
    val metricType = drawConfig.spec.metricType
    val viewport = drawConfig.viewport
    val ctx = drawConfig.context
    val avoidZones = drawConfig.styling.useZoneColoredCurve

    ChartHeaderRow(
        title = headerTitle,
        isLandscape = viewport.isLandscape,
        hasTrailingActions = overlayState.hasMultiSourceOverlays,
        rowTestTag = "telemetry_chart_header_row_${metricType.name}",
        titleTestTag = "telemetry_chart_header_title_${metricType.name}",
        singleSourceAttribution = overlayState.effectiveSingleSourceName?.let { source ->
            { SingleSourceAttributionPill(metricType, source, drawConfig.styling.accentColor) }
        }
    ) {
        if (overlayState.hasMultiSourceOverlays) {
            MultiSensorOverlayLayersButton(
                metricType = metricType,
                overlaySeries = viewport.overlaySeries,
                enabledOverlayIds = overlayState.effectiveEnabledOverlayIds,
                activeOverlaySeries = viewport.activeOverlaySeries,
                onToggleOverlay = overlayState.onToggleOverlay,
                unit = ctx.unit,
                paceCeilingMinKm = ctx.paceCeilingMinKm,
                isDarkSurface = ctx.isDarkSurface,
                avoidZoneColors = avoidZones
            )
        }
    }
    if (overlayState.hasMultiSourceOverlays && viewport.activeOverlaySeries.isNotEmpty()) {
        MultiSensorMeanLegendRow(
            metricType = metricType,
            overlaySeries = viewport.overlaySeries,
            activeOverlaySeries = viewport.activeOverlaySeries,
            unit = ctx.unit,
            paceCeilingMinKm = ctx.paceCeilingMinKm,
            isDarkSurface = ctx.isDarkSurface,
            avoidZoneColors = avoidZones,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = if (viewport.isLandscape) 4.dp else 16.dp, bottom = 2.dp)
        )
    }
}

@Composable
private fun FreshHrModelToggleChipRow(
    selected: Boolean,
    isLandscape: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = if (isLandscape) 4.dp else 16.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.End
    ) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = {
                Text(
                    text = stringResource(R.string.cardio_power_fresh_model_chip),
                    style = MaterialTheme.typography.labelSmall
                )
            },
            modifier = Modifier
                .height(FRESH_MODEL_CHIP_HEIGHT_DP.dp)
                .testTag("fresh_hr_model_toggle_chip")
        )
    }
}

@Composable
private fun LandscapeChartWithMarginalPane(
    drawConfig: TelemetryChartDrawConfig,
    chartCanvas: @Composable () -> Unit
) {
    val viewport = drawConfig.viewport
    val domain = drawConfig.domain
    val styling = drawConfig.styling
    val metricType = drawConfig.spec.metricType

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(LANDSCAPE_CHART_WEIGHT)) { chartCanvas() }
        val marginalModifier = Modifier
            .weight(LANDSCAPE_MARGINAL_WEIGHT)
            .height(TELEMETRY_CHART_HEIGHT_DP.dp)
        when {
            viewport.zoneDistribution != null -> AlignedMarginalZoneDistribution(
                zoneDistribution = viewport.zoneDistribution,
                zoneDisplayMode = viewport.zoneDisplayMode,
                zoneBands = styling.zoneBands,
                dataMin = domain.dataMin,
                dataMax = domain.dataMax,
                metricType = metricType,
                thresholdDashes = styling.thresholdDashes,
                modifier = marginalModifier
            )
            styling.nonZonedHistogram.isNotEmpty() -> AlignedMarginalLinearDistribution(
                bins = styling.nonZonedHistogram,
                dataMin = domain.dataMin,
                dataMax = domain.dataMax,
                metricType = metricType,
                modifier = marginalModifier
            )
            else -> Spacer(modifier = Modifier.weight(LANDSCAPE_MARGINAL_WEIGHT))
        }
    }
}

/**
 * Aligned marginal linear histogram distribution pane for landscape mode telemetry and elevation
 * graphs (`REQ-UI-446`).
 */
@Composable
fun AlignedMarginalLinearDistribution(
    bins: List<LinearHistogramBin>,
    dataMin: Double,
    dataMax: Double,
    metricType: TelemetryMetricType? = null,
    modifier: Modifier = Modifier,
    topPadding: Dp = TELEMETRY_CHART_TOP_PADDING_DP.dp,
    bottomPadding: Dp = TELEMETRY_CHART_BOTTOM_PADDING_DP.dp
) {
    if (bins.isEmpty()) return
    val colorScheme = MaterialTheme.colorScheme

    Canvas(modifier = modifier.fillMaxWidth().height(TELEMETRY_CHART_HEIGHT_DP.dp)) {
        val topPaddingPx = topPadding.toPx()
        val chartHeightPx = (size.height - topPaddingPx - bottomPadding.toPx()).coerceAtLeast(1f)
        val isInvertedYAxis = TelemetryZoneMath.isInvertedTelemetryYAxis(metricType)
        val valueToY: (Double) -> Float = { v ->
            TelemetryZoneMath.mapTelemetryValueToY(v, dataMin, dataMax, topPaddingPx, chartHeightPx, isInvertedYAxis)
        }
        drawMarginalHistogramBars(
            bins = bins,
            dataMin = dataMin,
            dataMax = dataMax,
            stripStartPx = 0f,
            stripWidthPx = size.width,
            valueToY = valueToY,
            rangeMinOf = { it.rangeMin },
            rangeMaxOf = { it.rangeMax },
            durationSecOf = { it.durationSec },
            percentageOf = { it.percentage },
            colorOf = { it.color },
            cornerRadiusPx = 2.dp.toPx(),
            foregroundAlpha = MARGINAL_ZONE_FILL_ALPHA
        )
        drawMarginalPaneBoundaryLines(topPaddingPx, chartHeightPx, size.width, colorScheme.outlineVariant)
    }
}

/**
 * Aligned marginal zone distribution pane for landscape mode telemetry graphs (`REQ-UI-431` /
 * `ATT-2145`, unified with Portrait inline rendering via [drawMarginalZoneDistribution] in
 * `ATT-10238`).
 */
@Composable
fun AlignedMarginalZoneDistribution(
    zoneDistribution: ZoneDistributionData,
    zoneDisplayMode: ZoneCardDisplayMode,
    zoneBands: List<TelemetryZoneBand>,
    dataMin: Double,
    dataMax: Double,
    metricType: TelemetryMetricType,
    modifier: Modifier = Modifier,
    thresholdDashes: List<Double> = emptyList(),
    topPadding: Dp = TELEMETRY_CHART_TOP_PADDING_DP.dp,
    bottomPadding: Dp = TELEMETRY_CHART_BOTTOM_PADDING_DP.dp
) {
    val colorScheme = MaterialTheme.colorScheme
    val timeFormatter = remember { TimeFormatter() }
    val textPaint = remember(colorScheme) { createMarginalOverlayTextPaint() }

    Canvas(modifier = modifier.fillMaxWidth().height(TELEMETRY_CHART_HEIGHT_DP.dp)) {
        val topPaddingPx = topPadding.toPx()
        val chartHeightPx = (size.height - topPaddingPx - bottomPadding.toPx()).coerceAtLeast(1f)
        val isInvertedYAxis = TelemetryZoneMath.isInvertedTelemetryYAxis(metricType)
        val valueToY: (Double) -> Float = { v ->
            TelemetryZoneMath.mapTelemetryValueToY(v, dataMin, dataMax, topPaddingPx, chartHeightPx, isInvertedYAxis)
        }
        val minTextHeightPx = MARGINAL_LABEL_MIN_HEIGHT_DP.dp.toPx()
        val textPaddingXPx = MARGINAL_TEXT_PADDING_X_DP.dp.toPx()
        val maxTextWidthPx = size.width - MARGINAL_TEXT_END_MARGIN_DP.dp.toPx()

        drawMarginalZoneDistribution(
            zoneDistribution = zoneDistribution,
            zoneDisplayMode = zoneDisplayMode,
            zoneBands = zoneBands,
            dataMin = dataMin,
            dataMax = dataMax,
            style = MarginalZoneDistributionStyle(
                stripStartPx = 0f,
                stripWidthPx = size.width,
                zoneTrackAlpha = MARGINAL_ZONE_TRACK_ALPHA,
                zoneFillAlpha = MARGINAL_ZONE_FILL_ALPHA,
                zoneCornerRadiusPx = MARGINAL_ZONE_CORNER_RADIUS_DP.dp.toPx(),
                histogramCornerRadiusPx = 2.dp.toPx(),
                histogramForegroundAlpha = MARGINAL_ZONE_FILL_ALPHA,
                minHistogramBarHeightPx = 1f
            ),
            valueToY = valueToY,
            onZoneBandDrawn = { entry, rectTop, rectHeight ->
                if (rectHeight >= minTextHeightPx) {
                    val label = resolveZoneBarLabel(entry, timeFormatter, textPaint, rectHeight, maxTextWidthPx)
                    drawCenteredMarginalLabel(label, rectTop, rectHeight, textPaddingXPx, textPaint)
                }
            },
            onHistogramBinDrawn = { bin, rectTop, rectHeight ->
                if (rectHeight >= minTextHeightPx && bin.durationSec > 0L) {
                    textPaint.textSize = (rectHeight * MARGINAL_BIN_TEXT_SCALE)
                        .coerceIn(MARGINAL_BIN_TEXT_MIN_PX, MARGINAL_BIN_TEXT_MAX_PX)
                    val pctText = "${bin.percentage.toInt()}%"
                    drawCenteredMarginalLabel(pctText, rectTop, rectHeight, textPaddingXPx, textPaint)
                }
            }
        )
        drawMarginalPaneBoundaryLines(
            topPaddingPx, chartHeightPx, size.width, colorScheme.outlineVariant, thresholdDashes, valueToY
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCenteredMarginalLabel(
    text: String,
    rectTop: Float,
    rectHeight: Float,
    paddingXPx: Float,
    textPaint: Paint
) {
    val baseline = rectTop + (rectHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
    drawContext.canvas.nativeCanvas.drawText(text, paddingXPx, baseline, textPaint)
}

private fun createMarginalOverlayTextPaint(): Paint = Paint().apply {
    color = android.graphics.Color.WHITE
    isAntiAlias = true
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    setShadowLayer(MARGINAL_TEXT_SHADOW_RADIUS, 0f, 1f, android.graphics.Color.BLACK)
}

private fun resolveZoneBarLabel(
    entry: ZoneTimeEntry,
    timeFormatter: TimeFormatter,
    textPaint: Paint,
    rectHeight: Float,
    maxTextWidthPx: Float
): String {
    textPaint.textSize = (rectHeight * MARGINAL_ZONE_TEXT_SCALE)
        .coerceIn(MARGINAL_ZONE_TEXT_MIN_PX, MARGINAL_ZONE_TEXT_MAX_PX)
    val zoneLabel = "Z${entry.zoneIndex}"
    val pctLabel = "${entry.percentage.toInt()}%"
    val durLabel = timeFormatter.format_with_units(entry.durationSec)
    val fullText = "$zoneLabel  $pctLabel  $durLabel"
    return when {
        textPaint.measureText(fullText) <= maxTextWidthPx -> fullText
        textPaint.measureText("$zoneLabel $pctLabel") <= maxTextWidthPx -> "$zoneLabel $pctLabel"
        else -> zoneLabel
    }
}

private fun previewMarginalZoneEntries(): List<ZoneTimeEntry> = listOf(
    ZoneTimeEntry(1, 0, PREVIEW_Z1_SEC, PREVIEW_Z1_PCT, TTColor.Zone1),
    ZoneTimeEntry(2, 0, PREVIEW_Z2_SEC, PREVIEW_Z2_PCT, TTColor.Zone2),
    ZoneTimeEntry(PREVIEW_ZONE_INDEX_3, 0, PREVIEW_Z3_SEC, PREVIEW_Z3_PCT, TTColor.Zone3),
    ZoneTimeEntry(PREVIEW_ZONE_INDEX_4, 0, PREVIEW_Z4_SEC, PREVIEW_Z4_PCT, TTColor.Zone4),
    ZoneTimeEntry(PREVIEW_ZONE_INDEX_5, 0, PREVIEW_Z5_SEC, PREVIEW_Z5_PCT, TTColor.Zone5)
)

private fun previewMarginalZoneBands(): List<TelemetryZoneBand> = listOf(
    TelemetryZoneBand(1, PREVIEW_HR_Z1_MIN, PREVIEW_HR_Z1_MAX, TTColor.Zone1, "Z1"),
    TelemetryZoneBand(2, PREVIEW_HR_Z1_MAX, PREVIEW_HR_Z2_MAX, TTColor.Zone2, "Z2"),
    TelemetryZoneBand(PREVIEW_ZONE_INDEX_3, PREVIEW_HR_Z2_MAX, PREVIEW_HR_Z3_MAX, TTColor.Zone3, "Z3"),
    TelemetryZoneBand(PREVIEW_ZONE_INDEX_4, PREVIEW_HR_Z3_MAX, PREVIEW_HR_Z4_MAX, TTColor.Zone4, "Z4"),
    TelemetryZoneBand(PREVIEW_ZONE_INDEX_5, PREVIEW_HR_Z4_MAX, PREVIEW_HR_Z5_MAX, TTColor.Zone5, "Z5")
)

private val PREVIEW_ORIGIN = LatLng(0.0, 0.0)
private val PREVIEW_HR_POINTS = listOf(
    PathPoint(distance = 0.0, latLng = PREVIEW_ORIGIN, timeSec = 0L, hr = 132),
    PathPoint(distance = 500.0, latLng = PREVIEW_ORIGIN, timeSec = 150L, hr = 154),
    PathPoint(distance = 1000.0, latLng = PREVIEW_ORIGIN, timeSec = 300L, hr = 172),
    PathPoint(distance = 1500.0, latLng = PREVIEW_ORIGIN, timeSec = 450L, hr = 162)
)
private val PREVIEW_PACE_POINTS = listOf(
    PathPoint(distance = 0.0, latLng = PREVIEW_ORIGIN, timeSec = 0L, speedMps = 3.2),
    PathPoint(distance = 500.0, latLng = PREVIEW_ORIGIN, timeSec = 155L, speedMps = 3.5),
    PathPoint(distance = 1000.0, latLng = PREVIEW_ORIGIN, timeSec = 305L, speedMps = 2.9),
    PathPoint(distance = 1500.0, latLng = PREVIEW_ORIGIN, timeSec = 470L, speedMps = 3.4)
)
private val PREVIEW_DFA_POINTS = listOf(
    PathPoint(distance = 0.0, latLng = PREVIEW_ORIGIN, timeSec = 0L, hrvDfaA1 = 1.08),
    PathPoint(distance = 200.0, latLng = PREVIEW_ORIGIN, timeSec = 60L, hrvDfaA1 = 0.68),
    PathPoint(distance = 400.0, latLng = PREVIEW_ORIGIN, timeSec = 120L, hrvDfaA1 = 0.36)
)
private val PREVIEW_VO_POINTS = listOf(
    PathPoint(distance = 0.0, latLng = PREVIEW_ORIGIN, timeSec = 0L, verticalOscillationCm = 7.4),
    PathPoint(distance = 500.0, latLng = PREVIEW_ORIGIN, timeSec = 150L, verticalOscillationCm = 8.6),
    PathPoint(distance = 1000.0, latLng = PREVIEW_ORIGIN, timeSec = 300L, verticalOscillationCm = 9.8),
    PathPoint(distance = 1500.0, latLng = PREVIEW_ORIGIN, timeSec = 450L, verticalOscillationCm = 8.1)
)

@Preview(name = "Aligned Marginal Zone Distribution - Light", widthDp = 220, heightDp = 120, showBackground = true)
@Composable
private fun AlignedMarginalZoneDistributionLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        AlignedMarginalZoneDistribution(
            zoneDistribution = ZoneDistributionData(PREVIEW_ZONE_TOTAL_SEC, previewMarginalZoneEntries()),
            zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
            zoneBands = previewMarginalZoneBands(),
            dataMin = PREVIEW_HR_DATA_MIN,
            dataMax = PREVIEW_HR_DATA_MAX,
            metricType = TelemetryMetricType.HEART_RATE
        )
    }
}

@Preview(name = "Aligned Marginal Zone Distribution - Dark", widthDp = 220, heightDp = 120, showBackground = true)
@Composable
private fun AlignedMarginalZoneDistributionDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        AlignedMarginalZoneDistribution(
            zoneDistribution = ZoneDistributionData(PREVIEW_ZONE_TOTAL_SEC, previewMarginalZoneEntries()),
            zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
            zoneBands = previewMarginalZoneBands(),
            dataMin = PREVIEW_HR_DATA_MIN,
            dataMax = PREVIEW_HR_DATA_MAX,
            metricType = TelemetryMetricType.HEART_RATE
        )
    }
}

@Preview(name = "DFA alpha 1 Inverted Y-Axis - Light", widthDp = 360, heightDp = 120, showBackground = true)
@Composable
private fun TelemetryMetricGraphDfaA1InvertedPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        TelemetryMetricGraph(
            pathPoints = PREVIEW_DFA_POINTS,
            metricType = TelemetryMetricType.HRV_DFA_A1,
            currentDistance = PREVIEW_SCRUB_DIST_400,
            onDistanceSelected = {},
            enableGestures = false
        )
    }
}

@Preview(name = "Heart Rate Average Reference Line - Light", widthDp = 360, heightDp = 120, showBackground = true)
@Composable
private fun TelemetryMetricGraphAverageReferenceLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        TelemetryMetricGraph(
            pathPoints = PREVIEW_HR_POINTS,
            metricType = TelemetryMetricType.HEART_RATE,
            currentDistance = null,
            onDistanceSelected = {},
            enableGestures = false
        )
    }
}

@Preview(name = "Pace Average Reference Line - Dark", widthDp = 360, heightDp = 120, showBackground = true)
@Composable
private fun TelemetryMetricGraphAverageReferenceDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        TelemetryMetricGraph(
            pathPoints = PREVIEW_PACE_POINTS,
            metricType = TelemetryMetricType.PACE,
            currentDistance = null,
            onDistanceSelected = {},
            enableGestures = false
        )
    }
}

@Preview(name = "Vertical Oscillation Form Bands - Light", widthDp = 360, heightDp = 140, showBackground = true)
@Composable
private fun TelemetryMetricGraphVerticalOscillationLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        TelemetryMetricGraph(
            pathPoints = PREVIEW_VO_POINTS,
            metricType = TelemetryMetricType.VERTICAL_OSCILLATION,
            currentDistance = PREVIEW_SCRUB_DIST_500,
            onDistanceSelected = {},
            enableGestures = false,
            headerTitle = "Vertical Oscillation: 8.6 cm"
        )
    }
}
