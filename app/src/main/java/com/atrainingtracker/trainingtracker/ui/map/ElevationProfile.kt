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

import android.content.res.Configuration
import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

private const val AXIS_TEXT_SIZE_PX = 32f
private const val MARKER_DASH_LENGTH_PX = 10f
private const val LANDSCAPE_CANVAS_WEIGHT = 0.72f
private const val LANDSCAPE_HISTOGRAM_WEIGHT = 0.28f
private val ZOOM_BADGE_TOP_PADDING = 24.dp
private val ZOOM_NO_BADGE_TOP_PADDING = 8.dp
private val COMPACT_TOP_PADDING = 16.dp
private val FIXED_BOTTOM_PADDING = 18.dp
private val DEFAULT_BOTTOM_PADDING = 24.dp
private val BADGE_CLEARANCE_TEXT_SIZE = 10.sp
private val CANVAS_START_PADDING = 50.dp
private val CANVAS_ALIGNED_END_PADDING = 52.dp
private val CANVAS_DEFAULT_END_PADDING = 25.dp
private val LANDSCAPE_ROW_SPACING = 4.dp
private val SCRUB_BADGE_TOP_PADDING = 4.dp
private val LEGEND_TOP_PADDING = 2.dp
private val LEGEND_LANDSCAPE_END_PADDING = 4.dp
private val LEGEND_PORTRAIT_END_PADDING = 8.dp

@Composable
fun ElevationProfile(
    encodedAltitudes: String,
    encodedDistances: String,
    currentDistance: Double? = null,
    minAltitudeOverride: Double? = null,
    maxAltitudeOverride: Double? = null,
    onDistanceSelected: (Double?) -> Unit = {},
    showZoomControls: Boolean = false,
    xAxisDomain: ProfileXAxisDomain = ProfileXAxisDomain.DISTANCE,
    bSportType: BSportType = BSportType.BIKE,
    onPointSelected: ((PathPoint?) -> Unit)? = null,
    zoomScale: Float = 1.0f,
    startDist: Double = 0.0,
    onZoomChanged: ((zoomScale: Float, startDist: Double) -> Unit)? = null,
    isPanMode: Boolean = false,
    showScrubbingBadge: Boolean = true,
    climbs: List<Climb> = emptyList(),
    smoothingSigma: Double? = null,
    fillParentHeight: Boolean = false,
    climbGradientShading: Boolean = false,
    segmentColorProvider: ((Double) -> Color)? = null,
    fixedHeight: Dp? = null,
    showEmptyState: Boolean = false,
    alignWithTelemetryCharts: Boolean = false,
    overlaySeries: List<TelemetrySourceSeries> = emptyList(),
    enabledOverlayIds: Set<String> = emptySet(),
    onToggleOverlay: ((String) -> Unit)? = null,
    clearSelectionOnDragEnd: Boolean = true,
    headerTitle: String? = null,
    modifier: Modifier = Modifier
) {
    val decodedData = remember(encodedAltitudes, encodedDistances) {
        val alts = NumericalEncodingUtils.decodeDoubles(encodedAltitudes)
        val dists = NumericalEncodingUtils.decodeDoubles(encodedDistances)
        dists.zip(alts) { dist, alt ->
            PathPoint(distance = dist, altitude = alt, latLng = LatLng(0.0, 0.0))
        }
    }

    ElevationProfile(
        pathPoints = decodedData,
        currentDistance = currentDistance,
        minAltitudeOverride = minAltitudeOverride,
        maxAltitudeOverride = maxAltitudeOverride,
        onDistanceSelected = onDistanceSelected,
        showZoomControls = showZoomControls,
        xAxisDomain = xAxisDomain,
        bSportType = bSportType,
        onPointSelected = onPointSelected,
        zoomScale = zoomScale,
        startDist = startDist,
        onZoomChanged = onZoomChanged,
        isPanMode = isPanMode,
        showScrubbingBadge = showScrubbingBadge,
        climbs = climbs,
        smoothingSigma = smoothingSigma,
        fillParentHeight = fillParentHeight,
        climbGradientShading = climbGradientShading,
        segmentColorProvider = segmentColorProvider,
        fixedHeight = fixedHeight,
        showEmptyState = showEmptyState,
        alignWithTelemetryCharts = alignWithTelemetryCharts,
        overlaySeries = overlaySeries,
        enabledOverlayIds = enabledOverlayIds,
        onToggleOverlay = onToggleOverlay,
        clearSelectionOnDragEnd = clearSelectionOnDragEnd,
        headerTitle = headerTitle,
        modifier = modifier
    )
}

@Composable
fun ElevationProfile(
    pathPoints: List<PathPoint>,
    currentDistance: Double?,
    minAltitudeOverride: Double? = null,
    maxAltitudeOverride: Double? = null,
    onDistanceSelected: (Double?) -> Unit = {},
    showZoomControls: Boolean = false,
    xAxisDomain: ProfileXAxisDomain = ProfileXAxisDomain.DISTANCE,
    bSportType: BSportType = BSportType.BIKE,
    onPointSelected: ((PathPoint?) -> Unit)? = null,
    zoomScale: Float = 1.0f,
    startDist: Double = 0.0,
    onZoomChanged: ((zoomScale: Float, startDist: Double) -> Unit)? = null,
    isPanMode: Boolean = false,
    showScrubbingBadge: Boolean = true,
    modifier: Modifier = Modifier,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    climbs: List<Climb> = emptyList(),
    smoothingSigma: Double? = null,
    fillParentHeight: Boolean = false,
    climbGradientShading: Boolean = false,
    segmentColorProvider: ((Double) -> Color)? = null,
    fixedHeight: Dp? = null,
    showEmptyState: Boolean = false,
    alignWithTelemetryCharts: Boolean = false,
    overlaySeries: List<TelemetrySourceSeries> = emptyList(),
    enabledOverlayIds: Set<String> = emptySet(),
    onToggleOverlay: ((String) -> Unit)? = null,
    clearSelectionOnDragEnd: Boolean = true,
    headerTitle: String? = null
) {
    val isPreSanitizeTimeDomain = remember(xAxisDomain, pathPoints) {
        val isTrulyTrackless = ProfileDomainMath.isTracklessWorkout(pathPoints) &&
            pathPoints.none { it.distance > 0.0 }
        isTrulyTrackless || (
            xAxisDomain == ProfileXAxisDomain.TIME &&
                ProfileDomainMath.isEffectiveTimeDomain(xAxisDomain, pathPoints)
            )
    }
    val sanitizedPathPoints = remember(pathPoints, isPreSanitizeTimeDomain) {
        if (pathPoints.size < 2) {
            emptyList()
        } else if (isPreSanitizeTimeDomain) {
            ElevationProfilePathSanitizer.sanitizeMonotonicTimePathPoints(pathPoints)
        } else {
            ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints(pathPoints)
        }
    }
    if (sanitizedPathPoints.size < 2) {
        if (showEmptyState) {
            ElevationProfileEmptyState(
                fixedHeight = fixedHeight,
                fillMaxContainerHeight = fillParentHeight,
                modifier = modifier
            )
        }
        return
    }

    ElevationProfileContent(
        sanitizedPathPoints = sanitizedPathPoints, isPreSanitizeTimeDomain = isPreSanitizeTimeDomain,
        currentDistance = currentDistance, minAltitudeOverride = minAltitudeOverride,
        maxAltitudeOverride = maxAltitudeOverride, onDistanceSelected = onDistanceSelected,
        showZoomControls = showZoomControls, xAxisDomain = xAxisDomain, bSportType = bSportType,
        onPointSelected = onPointSelected, zoomScale = zoomScale, startDist = startDist,
        onZoomChanged = onZoomChanged, isPanMode = isPanMode, showScrubbingBadge = showScrubbingBadge,
        modifier = modifier, hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        climbs = climbs, smoothingSigma = smoothingSigma, fillParentHeight = fillParentHeight,
        climbGradientShading = climbGradientShading, segmentColorProvider = segmentColorProvider,
        fixedHeight = fixedHeight, alignWithTelemetryCharts = alignWithTelemetryCharts,
        overlaySeries = overlaySeries, enabledOverlayIds = enabledOverlayIds,
        onToggleOverlay = onToggleOverlay, clearSelectionOnDragEnd = clearSelectionOnDragEnd,
        headerTitle = headerTitle
    )
}

private data class ElevationOverlaySelectionState(
    val hasMultiSourceOverlays: Boolean,
    val effectiveEnabledOverlayIds: Set<String>,
    val handleToggleOverlay: (String) -> Unit,
    val effectiveSingleSourceName: String?,
    val activeOverlaySeries: List<TelemetrySourceSeries>
)

@Composable
private fun rememberElevationOverlaySelection(
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    onToggleOverlay: ((String) -> Unit)?
): ElevationOverlaySelectionState {
    var localEnabledOverlayIds by rememberSaveable(overlaySeries.map { it.columnName }) {
        mutableStateOf(enabledOverlayIds)
    }
    val effectiveEnabledOverlayIds = if (onToggleOverlay != null) enabledOverlayIds else localEnabledOverlayIds
    val handleToggleOverlay: (String) -> Unit = onToggleOverlay ?: { col ->
        localEnabledOverlayIds = if (col in localEnabledOverlayIds) {
            localEnabledOverlayIds - col
        } else {
            localEnabledOverlayIds + col
        }
    }
    val hasMultiSourceOverlays = overlaySeries.size >= 2
    val localSingleSourceNames = LocalSingleSourceNames.current
    val effectiveSingleSourceName = remember(localSingleSourceNames, overlaySeries) {
        resolveSingleSourceNameForMetric(TelemetryMetricType.ALTITUDE, localSingleSourceNames, overlaySeries)
    }
    val activeOverlaySeries = remember(overlaySeries, effectiveEnabledOverlayIds, hasMultiSourceOverlays) {
        if (hasMultiSourceOverlays) {
            overlaySeries.filter { it.columnName in effectiveEnabledOverlayIds }
        } else {
            emptyList()
        }
    }
    return ElevationOverlaySelectionState(
        hasMultiSourceOverlays = hasMultiSourceOverlays,
        effectiveEnabledOverlayIds = effectiveEnabledOverlayIds,
        handleToggleOverlay = handleToggleOverlay,
        effectiveSingleSourceName = effectiveSingleSourceName,
        activeOverlaySeries = activeOverlaySeries
    )
}

private data class ElevationZoomViewportState(
    val currentZoomScale: Float,
    val currentStartDist: Double,
    val updateZoom: (Float, Double) -> Unit
)

@Composable
private fun rememberElevationZoomViewportState(
    sanitizedPathPoints: List<PathPoint>,
    zoomScale: Float,
    startDist: Double,
    onZoomChanged: ((Float, Double) -> Unit)?
): ElevationZoomViewportState {
    val pathStartDist = sanitizedPathPoints.firstOrNull()?.distance ?: 0.0
    var internalZoomScale by remember(sanitizedPathPoints) { mutableFloatStateOf(1.0f) }
    var internalStartDist by remember(sanitizedPathPoints) { mutableDoubleStateOf(pathStartDist) }
    val currentZoomScale = if (onZoomChanged != null) zoomScale else internalZoomScale
    val currentStartDist = if (onZoomChanged != null) {
        if (startDist != 0.0 || pathStartDist == 0.0) startDist else pathStartDist
    } else {
        internalStartDist
    }
    val currentOnZoomChangedState by rememberUpdatedState(onZoomChanged)
    val updateZoom: (Float, Double) -> Unit = { newZoom, newStart ->
        val onZoom = currentOnZoomChangedState
        if (onZoom != null) {
            onZoom(newZoom, newStart)
        } else {
            internalZoomScale = newZoom
            internalStartDist = newStart
        }
    }
    return ElevationZoomViewportState(currentZoomScale, currentStartDist, updateZoom)
}

@Composable
private fun ElevationProfileContent(
    sanitizedPathPoints: List<PathPoint>,
    isPreSanitizeTimeDomain: Boolean,
    currentDistance: Double?,
    minAltitudeOverride: Double?,
    maxAltitudeOverride: Double?,
    onDistanceSelected: (Double?) -> Unit,
    showZoomControls: Boolean,
    xAxisDomain: ProfileXAxisDomain,
    bSportType: BSportType,
    onPointSelected: ((PathPoint?) -> Unit)?,
    zoomScale: Float,
    startDist: Double,
    onZoomChanged: ((zoomScale: Float, startDist: Double) -> Unit)?,
    isPanMode: Boolean,
    showScrubbingBadge: Boolean,
    modifier: Modifier,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    climbs: List<Climb>,
    smoothingSigma: Double?,
    fillParentHeight: Boolean,
    climbGradientShading: Boolean,
    segmentColorProvider: ((Double) -> Color)?,
    fixedHeight: Dp?,
    alignWithTelemetryCharts: Boolean,
    overlaySeries: List<TelemetrySourceSeries>,
    enabledOverlayIds: Set<String>,
    onToggleOverlay: ((String) -> Unit)?,
    clearSelectionOnDragEnd: Boolean,
    headerTitle: String?
) {
    val context = LocalContext.current
    val unit = TrainingApplication.getUnit()
    val tuningDataStore = remember(context) { TuningPreferencesDataStore.getInstance(context) }
    val tuningConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = TuningConfig())
    val effectiveSigma = smoothingSigma ?: tuningConfig.elevationSmoothingSigmaMeters.toDouble()
    var showLegend by remember { mutableStateOf(false) }

    val overlayState = rememberElevationOverlaySelection(overlaySeries, enabledOverlayIds, onToggleOverlay)
    val zoomState = rememberElevationZoomViewportState(sanitizedPathPoints, zoomScale, startDist, onZoomChanged)
    val cachedData = remember(
        sanitizedPathPoints, isPreSanitizeTimeDomain, unit, minAltitudeOverride, maxAltitudeOverride,
        effectiveSigma, climbGradientShading, segmentColorProvider, overlayState.activeOverlaySeries
    ) {
        buildCachedProfileData(
            CachedProfileBuildRequest(
                sanitizedPathPoints = sanitizedPathPoints,
                isPreSanitizeTimeDomain = isPreSanitizeTimeDomain,
                unit = unit,
                minAltitudeOverride = minAltitudeOverride,
                maxAltitudeOverride = maxAltitudeOverride,
                effectiveSigma = effectiveSigma,
                climbGradientShading = climbGradientShading,
                segmentColorProvider = segmentColorProvider,
                activeOverlaySeries = overlayState.activeOverlaySeries
            )
        )
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(modifier = modifier.fillMaxWidth()) {
        ElevationProfileHeader(
            headerTitle = headerTitle, isLandscape = isLandscape,
            hasMultiSourceOverlays = overlayState.hasMultiSourceOverlays, showZoomControls = showZoomControls,
            showLegend = showLegend, onToggleLegend = { showLegend = !showLegend },
            overlaySeries = overlaySeries, effectiveEnabledOverlayIds = overlayState.effectiveEnabledOverlayIds,
            activeOverlaySeries = overlayState.activeOverlaySeries, onToggleOverlay = overlayState.handleToggleOverlay,
            effectiveSingleSourceName = overlayState.effectiveSingleSourceName, unit = unit
        )
        Box(
            modifier = (if (fillParentHeight) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth())
                .testTag("elevation_profile_canvas_container")
        ) {
            ElevationProfilePlotArea(
                sanitizedPathPoints = sanitizedPathPoints, cachedData = cachedData,
                isPreSanitizeTimeDomain = isPreSanitizeTimeDomain, xAxisDomain = xAxisDomain,
                currentDistance = currentDistance, currentZoomScale = zoomState.currentZoomScale,
                currentStartDist = zoomState.currentStartDist, updateZoom = zoomState.updateZoom,
                onDistanceSelected = onDistanceSelected, onPointSelected = onPointSelected,
                showZoomControls = showZoomControls, showScrubbingBadge = showScrubbingBadge,
                showLegend = showLegend, isPanMode = isPanMode, isLandscape = isLandscape,
                bSportType = bSportType, unit = unit, currentLocale = configuration.locales[0],
                climbs = climbs, fixedHeight = fixedHeight, fillParentHeight = fillParentHeight,
                alignWithTelemetryCharts = alignWithTelemetryCharts, overlaySeries = overlaySeries,
                activeOverlaySeries = overlayState.activeOverlaySeries, hrZoneThresholds = hrZoneThresholds,
                powerZoneThresholds = powerZoneThresholds, clearSelectionOnDragEnd = clearSelectionOnDragEnd
            )
        }
    }
}

private data class ElevationPlotLayoutMetrics(
    val isTimeDomain: Boolean,
    val totalSpan: Double,
    val visibleSpan: Double,
    val bottomPadding: Dp,
    val effectiveTopPadding: Dp,
    val totalCanvasHeight: Dp,
    val endCanvasPadding: Dp
)

@Composable
private fun rememberElevationPlotLayoutMetrics(
    cachedData: CachedProfileData,
    isPreSanitizeTimeDomain: Boolean,
    xAxisDomain: ProfileXAxisDomain,
    currentZoomScale: Float,
    showZoomControls: Boolean,
    showScrubbingBadge: Boolean,
    isLandscape: Boolean,
    alignWithTelemetryCharts: Boolean,
    fixedHeight: Dp?,
    hasClimbs: Boolean
): ElevationPlotLayoutMetrics {
    val density = LocalDensity.current
    val effectiveXAxisDomain = if (isPreSanitizeTimeDomain) ProfileXAxisDomain.TIME else xAxisDomain
    val isTimeDomain = ProfileDomainMath.isEffectiveTimeDomain(
        effectiveXAxisDomain, totalDistance = cachedData.totalDist, totalTimeSec = cachedData.totalTimeSec
    )
    val totalSpan = ProfileDomainMath.calculateTotalSpan(
        effectiveXAxisDomain, totalDistance = cachedData.totalDist, totalTimeSec = cachedData.totalTimeSec
    )
    val visibleSpan = ElevationProfileZoomMath.calculateVisibleDistance(totalSpan, currentZoomScale)
    val topPadding = if (showZoomControls) {
        if (showScrubbingBadge) ZOOM_BADGE_TOP_PADDING else ZOOM_NO_BADGE_TOP_PADDING
    } else {
        COMPACT_TOP_PADDING
    }
    val bottomPadding = if (fixedHeight != null) FIXED_BOTTOM_PADDING else DEFAULT_BOTTOM_PADDING
    val badgeTextSizeDp = with(density) { BADGE_CLEARANCE_TEXT_SIZE.toDp() }
    val requiredClimbTopClearance = ElevationProfileZoomMath.calculateRequiredClimbTopClearance(
        badgeTextSizeDp = badgeTextSizeDp.value
    ).dp
    val effectiveTopPadding = ElevationProfileZoomMath.calculateEffectiveTopPadding(
        fixedHeightDp = fixedHeight?.value, baseTopPaddingDp = topPadding.value,
        bottomPaddingDp = bottomPadding.value, requiredClearanceDp = requiredClimbTopClearance.value,
        isTimeDomain = isTimeDomain, hasClimbs = hasClimbs
    ).dp
    val totalCanvasHeight = fixedHeight ?: (cachedData.adaptiveHeight - COMPACT_TOP_PADDING + effectiveTopPadding)
    val endCanvasPadding = when {
        isLandscape && showZoomControls -> 0.dp
        alignWithTelemetryCharts -> CANVAS_ALIGNED_END_PADDING
        else -> CANVAS_DEFAULT_END_PADDING
    }
    return ElevationPlotLayoutMetrics(
        isTimeDomain = isTimeDomain,
        totalSpan = totalSpan,
        visibleSpan = visibleSpan,
        bottomPadding = bottomPadding,
        effectiveTopPadding = effectiveTopPadding,
        totalCanvasHeight = totalCanvasHeight,
        endCanvasPadding = endCanvasPadding
    )
}

@Composable
private fun rememberElevationDrawCacheBuilder(
    sanitizedPathPoints: List<PathPoint>,
    cachedData: CachedProfileData,
    layout: ElevationPlotLayoutMetrics,
    currentDistance: Double?,
    currentZoomScale: Float,
    currentStartDist: Double,
    showZoomControls: Boolean,
    unit: MyUnits,
    currentLocale: Locale,
    climbs: List<Climb>,
    overlaySeries: List<TelemetrySourceSeries>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    altitudeFormatter: AltitudeFormatter,
    distanceFormatter: DistanceFormatter
): CacheDrawScope.() -> DrawResult {
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val textPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = AXIS_TEXT_SIZE_PX
            isAntiAlias = true
        }
    }
    val highlightPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurface.toArgb()
            textSize = AXIS_TEXT_SIZE_PX
            isAntiAlias = true
            isFakeBoldText = true
        }
    }
    val cachedClimbs = remember(climbs) { precomputeClimbDrawData(climbs) }
    val climbBadgePaints = remember(density, colorScheme) { buildClimbBadgePaintCache(density) }
    val markerDashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(MARKER_DASH_LENGTH_PX, MARKER_DASH_LENGTH_PX))
    }
    val climbCategoryLabels = remember {
        ClimbCategory.entries.associateWith { getClimbCategoryColors(it).third }
    }.mapValues { (_, stringRes) -> stringResource(stringRes) }
    val currentDistanceState = rememberUpdatedState(currentDistance)
    val curveCacheBuildListener = LocalTelemetryCurveCacheBuildListener.current

    return remember(
        sanitizedPathPoints, cachedData, layout.isTimeDomain, currentStartDist, layout.visibleSpan,
        currentZoomScale, unit, currentLocale, showZoomControls, layout.effectiveTopPadding, cachedClimbs,
        climbBadgePaints, climbCategoryLabels, activeOverlaySeries, overlaySeries, colorScheme,
        textPaint, highlightPaint, altitudeFormatter, distanceFormatter, markerDashEffect, curveCacheBuildListener
    ) {
        {
            val cachedCurve = buildCachedElevationCurveGeometry(
                cachedData.segments, layout.isTimeDomain, currentStartDist, layout.visibleSpan,
                cachedData.minAlt, cachedData.altRange, size.width, size.height, density.density,
                activeOverlaySeries, overlaySeries
            )
            curveCacheBuildListener?.invoke()
            val renderCtx = ElevationDrawRenderContext(
                cachedData, cachedCurve, layout.isTimeDomain, currentStartDist, layout.visibleSpan,
                currentZoomScale, unit, currentLocale, showZoomControls, layout.effectiveTopPadding,
                cachedClimbs, climbBadgePaints, climbCategoryLabels, activeOverlaySeries, overlaySeries,
                colorScheme, textPaint, highlightPaint, altitudeFormatter, distanceFormatter, markerDashEffect
            )
            onDrawBehind { drawElevationProfileScene(renderCtx, sanitizedPathPoints, currentDistanceState.value) }
        }
    }
}

@Composable
private fun BoxScope.ElevationProfilePlotArea(
    sanitizedPathPoints: List<PathPoint>,
    cachedData: CachedProfileData,
    isPreSanitizeTimeDomain: Boolean,
    xAxisDomain: ProfileXAxisDomain,
    currentDistance: Double?,
    currentZoomScale: Float,
    currentStartDist: Double,
    updateZoom: (Float, Double) -> Unit,
    onDistanceSelected: (Double?) -> Unit,
    onPointSelected: ((PathPoint?) -> Unit)?,
    showZoomControls: Boolean,
    showScrubbingBadge: Boolean,
    showLegend: Boolean,
    isPanMode: Boolean,
    isLandscape: Boolean,
    bSportType: BSportType,
    unit: MyUnits,
    currentLocale: Locale,
    climbs: List<Climb>,
    fixedHeight: Dp?,
    fillParentHeight: Boolean,
    alignWithTelemetryCharts: Boolean,
    overlaySeries: List<TelemetrySourceSeries>,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    clearSelectionOnDragEnd: Boolean
) {
    val altitudeFormatter = remember(unit) { AltitudeFormatter() }
    val distanceFormatter = remember(unit) { DistanceFormatter() }
    val layout = rememberElevationPlotLayoutMetrics(
        cachedData, isPreSanitizeTimeDomain, xAxisDomain, currentZoomScale, showZoomControls,
        showScrubbingBadge, isLandscape, alignWithTelemetryCharts, fixedHeight, climbs.isNotEmpty()
    )
    val altitudeHistogram = remember(
        sanitizedPathPoints, cachedData.minAlt, cachedData.maxAlt, alignWithTelemetryCharts
    ) {
        computeElevationMarginalHistogram(
            sanitizedPathPoints, cachedData.minAlt, cachedData.maxAlt, alignWithTelemetryCharts
        )
    }
    val elevationDrawCacheBuilder = rememberElevationDrawCacheBuilder(
        sanitizedPathPoints, cachedData, layout, currentDistance, currentZoomScale, currentStartDist,
        showZoomControls, unit, currentLocale, climbs, overlaySeries, activeOverlaySeries,
        altitudeFormatter, distanceFormatter
    )
    val baseCanvasModifier = if (fillParentHeight) {
        Modifier.fillMaxWidth().defaultMinSize(minHeight = layout.totalCanvasHeight).fillMaxHeight()
    } else {
        Modifier.fillMaxWidth().height(layout.totalCanvasHeight)
    }
    val canvasModifier = baseCanvasModifier.telemetryChartGestures(
        enabled = showZoomControls, totalSpan = layout.totalSpan, isTimeDomain = layout.isTimeDomain,
        isTrackless = false, isPanMode = isPanMode, startPadding = CANVAS_START_PADDING,
        endPadding = layout.endCanvasPadding, zoomScale = currentZoomScale, startDist = currentStartDist,
        pathPoints = sanitizedPathPoints, indexSemantics = ChartScrubIndexSemantics.FLOOR,
        onZoomChanged = updateZoom, onDistanceSelected = onDistanceSelected,
        onPointSelected = onPointSelected, clearSelectionOnDragEnd = clearSelectionOnDragEnd
    )
    val profileCanvas: @Composable () -> Unit = {
        Spacer(
            modifier = canvasModifier
                .padding(
                    bottom = layout.bottomPadding, start = CANVAS_START_PADDING,
                    end = layout.endCanvasPadding, top = layout.effectiveTopPadding
                )
                .drawWithCache(elevationDrawCacheBuilder)
        )
    }

    ElevationProfileCanvasAndHistogramLayout(
        isLandscape, showZoomControls, alignWithTelemetryCharts, altitudeHistogram, cachedData, layout, profileCanvas
    )
    if (showZoomControls && showScrubbingBadge && currentDistance != null) {
        ElevationInlineScrubBadge(
            sanitizedPathPoints, currentDistance, layout.isTimeDomain, xAxisDomain, bSportType,
            unit, currentLocale, altitudeFormatter, activeOverlaySeries, hrZoneThresholds, powerZoneThresholds
        )
    }
    if (showZoomControls && showLegend) {
        val legendEndPad = if (isLandscape) LEGEND_LANDSCAPE_END_PADDING else LEGEND_PORTRAIT_END_PADDING
        GradeLegend(modifier = Modifier.align(Alignment.TopEnd).padding(top = LEGEND_TOP_PADDING, end = legendEndPad))
    }
}

@Composable
private fun BoxScope.ElevationProfileCanvasAndHistogramLayout(
    isLandscape: Boolean,
    showZoomControls: Boolean,
    alignWithTelemetryCharts: Boolean,
    altitudeHistogram: List<LinearHistogramBin>,
    cachedData: CachedProfileData,
    layout: ElevationPlotLayoutMetrics,
    profileCanvas: @Composable () -> Unit
) {
    if (isLandscape && showZoomControls) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LANDSCAPE_ROW_SPACING),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(LANDSCAPE_CANVAS_WEIGHT)) { profileCanvas() }
            if (alignWithTelemetryCharts && altitudeHistogram.isNotEmpty()) {
                AlignedMarginalLinearDistribution(
                    bins = altitudeHistogram,
                    dataMin = cachedData.minAlt,
                    dataMax = cachedData.maxAlt,
                    metricType = null,
                    topPadding = layout.effectiveTopPadding,
                    bottomPadding = layout.bottomPadding,
                    modifier = Modifier.weight(LANDSCAPE_HISTOGRAM_WEIGHT).height(layout.totalCanvasHeight)
                )
            } else {
                Spacer(modifier = Modifier.weight(LANDSCAPE_HISTOGRAM_WEIGHT))
            }
        }
    } else {
        profileCanvas()
        if (!isLandscape && alignWithTelemetryCharts && altitudeHistogram.isNotEmpty()) {
            ElevationPortraitMarginalHistogram(
                altitudeHistogram = altitudeHistogram,
                minAlt = cachedData.minAlt,
                maxAlt = cachedData.maxAlt,
                totalCanvasHeight = layout.totalCanvasHeight,
                effectiveTopPadding = layout.effectiveTopPadding,
                bottomPadding = layout.bottomPadding
            )
        }
    }
}

@Composable
private fun BoxScope.ElevationInlineScrubBadge(
    sanitizedPathPoints: List<PathPoint>,
    currentDistance: Double,
    isTimeDomain: Boolean,
    xAxisDomain: ProfileXAxisDomain,
    bSportType: BSportType,
    unit: MyUnits,
    currentLocale: Locale,
    altitudeFormatter: AltitudeFormatter,
    activeOverlaySeries: List<TelemetrySourceSeries>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?
) {
    val activeIndex = TelemetryChartSearch.findFloorIndex(sanitizedPathPoints, currentDistance, isTimeDomain = false)
        .coerceAtLeast(0)
    val activePoint = sanitizedPathPoints.getOrNull(activeIndex) ?: sanitizedPathPoints.firstOrNull() ?: return
    val interAlt = interpolateElevationAtDistance(sanitizedPathPoints, activeIndex, currentDistance)
    val overlayReadout = formatElevationOverlayScrubSummary(
        activeOverlaySeries = activeOverlaySeries,
        targetValue = if (isTimeDomain) activePoint.timeSec.toDouble() else currentDistance,
        isTimeDomain = isTimeDomain,
        unit = unit,
        altitudeFormatter = altitudeFormatter,
        locale = currentLocale
    )
    ScrubbingTelemetryBadge(
        point = activePoint,
        bSportType = bSportType,
        altitude = interAlt,
        unit = unit,
        xAxisDomain = xAxisDomain,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = SCRUB_BADGE_TOP_PADDING),
        hrZoneThresholds = hrZoneThresholds,
        powerZoneThresholds = powerZoneThresholds,
        overlayReadoutText = overlayReadout
    )
}
