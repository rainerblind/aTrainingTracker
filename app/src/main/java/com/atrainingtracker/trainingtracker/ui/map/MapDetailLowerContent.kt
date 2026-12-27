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

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.GlobalTelemetryZoomToolbarDefaults
import com.atrainingtracker.trainingtracker.ui.components.core.MinimumDragHandle
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneMath
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val METADATA_HEADER_RESERVE = 60.dp
private val METADATA_MIN_MAX_HEIGHT = 100.dp
private val ELEVATION_ZOOM_TOP_PADDING = 4.dp

@Composable
internal fun MapDetailHeaderAndMetadataChrome(
    displayOptions: MapDetailDisplayOptions,
    connection: CollapsingAppBarNestedScrollConnection,
    headerHeightPx: Int,
    onHeaderHeightChanged: (Int) -> Unit,
    headerLayer: GraphicsLayer,
    header: @Composable () -> Unit,
    metadataContent: (@Composable ColumnScope.() -> Unit)?,
    screenHeightPx: Int,
    hasZoomToolbar: Boolean
) {
    val density = LocalDensity.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f)
            .offset { IntOffset(0, connection.appBarOffset) }
            .onGloballyPositioned { coordinates ->
                val measured = coordinates.size.height
                if (measured != headerHeightPx) {
                    onHeaderHeightChanged(measured)
                }
            }
    ) {
        if (displayOptions.isBottomSheet) {
            MinimumDragHandle()
        }
        if (displayOptions.showHeader) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = if (displayOptions.isBottomSheet) BottomSheetDesign.SheetShape else RectangleShape,
                modifier = if (displayOptions.useStatusBarsPadding) Modifier.statusBarsPadding() else Modifier
            ) {
                Box(
                    modifier = Modifier.drawWithContent {
                        headerLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(headerLayer)
                    }
                ) {
                    header()
                }
            }
        }
        metadataContent?.let { mContent ->
            MapDetailMetadataChrome(
                density = density,
                screenHeightPx = screenHeightPx,
                hasZoomToolbar = hasZoomToolbar,
                metadataContent = mContent
            )
        }
    }
}

@Composable
private fun MapDetailMetadataChrome(
    density: androidx.compose.ui.unit.Density,
    screenHeightPx: Int,
    hasZoomToolbar: Boolean,
    metadataContent: @Composable ColumnScope.() -> Unit
) {
    val toolbarDp = if (hasZoomToolbar) GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT else 0.dp
    val minRequiredViewportPx = with(density) {
        (SplitPaneMath.MIN_MAP_HEIGHT +
            SplitPaneMath.DIVIDER_TOUCH_HEIGHT +
            toolbarDp +
            SplitPaneMath.MIN_LOWER_HEIGHT).roundToPx()
    }
    val reservePx = with(density) { METADATA_HEADER_RESERVE.roundToPx() }
    val minMaxPx = with(density) { METADATA_MIN_MAX_HEIGHT.roundToPx() }
    val maxMetadataHeightDp = with(density) {
        (screenHeightPx - minRequiredViewportPx - reservePx).coerceAtLeast(minMaxPx).toDp()
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxMetadataHeightDp)
                .verticalScroll(rememberScrollState()),
            content = metadataContent
        )
    }
}

@Composable
internal fun MapDetailLowerColumn(
    colModifier: Modifier,
    touchResetModifier: Modifier,
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    tuningConfig: TuningConfig,
    derived: MapDetailDerivedMetrics,
    isLandscape: Boolean,
    selectedDistance: Double?,
    updateSelectedDistance: (Double?) -> Unit,
    profileZoomScale: Float,
    viewportStartFraction: Double,
    isPanMode: Boolean,
    onViewportZoomChanged: (Float, Double) -> Unit,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?,
    altitudeOverlays: List<TelemetrySourceSeries>,
    enabledAltitudeOverlayIds: Set<String>,
    onToggleAltitudeOverlay: (String) -> Unit,
    elevationLayer: GraphicsLayer,
    analyticsLayer: GraphicsLayer,
    analyticsContent: (@Composable ColumnScope.() -> Unit)?,
    customLowerContent: (@Composable MapDetailLowerContentScope.() -> Unit)?
) {
    val lowerContentScope = rememberMapDetailLowerContentScope(
        bSportType = bSportType,
        activeScrubPath = activeScrubPath,
        displayOptions = displayOptions,
        analyticsOptions = analyticsOptions,
        callbacks = callbacks,
        tuningConfig = tuningConfig,
        derived = derived,
        isLandscape = isLandscape,
        selectedDistance = selectedDistance,
        updateSelectedDistance = updateSelectedDistance,
        profileZoomScale = profileZoomScale,
        viewportStartFraction = viewportStartFraction,
        isPanMode = isPanMode,
        onViewportZoomChanged = onViewportZoomChanged,
        hrThresholds = hrThresholds,
        powerThresholds = powerThresholds,
        altitudeOverlays = altitudeOverlays,
        enabledAltitudeOverlayIds = enabledAltitudeOverlayIds,
        onToggleAltitudeOverlay = onToggleAltitudeOverlay
    )

    Column(modifier = colModifier.then(touchResetModifier)) {
        if (customLowerContent != null) {
            RecordedSurfaceSection(layer = elevationLayer, applyNavBarsPadding = true) {
                lowerContentScope.customLowerContent()
            }
        } else {
            val showChartsBand = displayOptions.showElevationProfile ||
                derived.hasTelemetryGraphs ||
                derived.hasActivityCarriageBar
            if (showChartsBand && activeScrubPath != null) {
                RecordedSurfaceSection(layer = elevationLayer, applyNavBarsPadding = analyticsContent == null) {
                    lowerContentScope.ActivityCarriageBarSection(Modifier)
                    lowerContentScope.ElevationProfileSection(Modifier, !derived.hasActivityCarriageBar)
                    lowerContentScope.TelemetryChartsSection(
                        Modifier,
                        !displayOptions.showElevationProfile && !derived.hasActivityCarriageBar
                    )
                }
            } else if (analyticsContent == null && !displayOptions.useStatusBarsPadding) {
                Spacer(modifier = Modifier.navigationBarsPadding())
            }
            analyticsContent?.let { content ->
                RecordedSurfaceSection(layer = analyticsLayer, applyNavBarsPadding = true) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun rememberMapDetailLowerContentScope(
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    tuningConfig: TuningConfig,
    derived: MapDetailDerivedMetrics,
    isLandscape: Boolean,
    selectedDistance: Double?,
    updateSelectedDistance: (Double?) -> Unit,
    profileZoomScale: Float,
    viewportStartFraction: Double,
    isPanMode: Boolean,
    onViewportZoomChanged: (Float, Double) -> Unit,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?,
    altitudeOverlays: List<TelemetrySourceSeries>,
    enabledAltitudeOverlayIds: Set<String>,
    onToggleAltitudeOverlay: (String) -> Unit
): MapDetailLowerContentScope = object : MapDetailLowerContentScope {
    @Composable
    override fun ActivityCarriageBarSection(modifier: Modifier) {
        MapDetailActivityCarriageSection(
            sectionModifier = modifier, activeScrubPath = activeScrubPath,
            displayOptions = displayOptions, analyticsOptions = analyticsOptions,
            callbacks = callbacks, derived = derived, isLandscape = isLandscape,
            selectedDistance = selectedDistance, updateSelectedDistance = updateSelectedDistance,
            profileZoomScale = profileZoomScale, viewportStartFraction = viewportStartFraction,
            isPanMode = isPanMode, onViewportZoomChanged = onViewportZoomChanged
        )
    }

    @Composable
    override fun ElevationProfileSection(modifier: Modifier, applyLandscapeToolbarTopPadding: Boolean) {
        MapDetailElevationSection(
            sectionModifier = modifier, applyLandscapeToolbarTopPadding = applyLandscapeToolbarTopPadding,
            bSportType = bSportType, activeScrubPath = activeScrubPath, displayOptions = displayOptions,
            analyticsOptions = analyticsOptions, callbacks = callbacks, derived = derived,
            isLandscape = isLandscape, selectedDistance = selectedDistance,
            updateSelectedDistance = updateSelectedDistance, profileZoomScale = profileZoomScale,
            viewportStartFraction = viewportStartFraction, isPanMode = isPanMode,
            onViewportZoomChanged = onViewportZoomChanged, hrThresholds = hrThresholds,
            powerThresholds = powerThresholds, altitudeOverlays = altitudeOverlays,
            enabledAltitudeOverlayIds = enabledAltitudeOverlayIds, onToggleAltitudeOverlay = onToggleAltitudeOverlay
        )
    }

    @Composable
    override fun TelemetryChartsSection(modifier: Modifier, applyLandscapeToolbarTopPadding: Boolean) {
        MapDetailTelemetryChartsSection(
            sectionModifier = modifier, applyLandscapeToolbarTopPadding = applyLandscapeToolbarTopPadding,
            bSportType = bSportType, activeScrubPath = activeScrubPath, displayOptions = displayOptions,
            analyticsOptions = analyticsOptions, callbacks = callbacks, tuningConfig = tuningConfig,
            derived = derived, isLandscape = isLandscape, selectedDistance = selectedDistance,
            updateSelectedDistance = updateSelectedDistance, profileZoomScale = profileZoomScale,
            viewportStartFraction = viewportStartFraction, isPanMode = isPanMode,
            onViewportZoomChanged = onViewportZoomChanged, hrThresholds = hrThresholds,
            powerThresholds = powerThresholds
        )
    }
}

@Composable
private fun MapDetailActivityCarriageSection(
    sectionModifier: Modifier,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    derived: MapDetailDerivedMetrics,
    isLandscape: Boolean,
    selectedDistance: Double?,
    updateSelectedDistance: (Double?) -> Unit,
    profileZoomScale: Float,
    viewportStartFraction: Double,
    isPanMode: Boolean,
    onViewportZoomChanged: (Float, Double) -> Unit
) {
    val timeline = analyticsOptions.activityCarriageTimeline
    if (!derived.hasActivityCarriageBar || timeline == null || activeScrubPath == null) return
    val density = LocalDensity.current
    val alignHistogram = displayOptions.showElevationHistogram || displayOptions.showTelemetryCharts
    ActivityCarriageSyncBar(
        timeline = timeline,
        pathPoints = activeScrubPath,
        currentDistance = selectedDistance,
        onDistanceSelected = updateSelectedDistance,
        xAxisDomain = derived.carriageBarDomain,
        zoomScale = profileZoomScale,
        startDist = MapDetailViewportMath.fractionToDomain(
            viewportStartFraction,
            derived.carriageBarTotalSpan,
            profileZoomScale
        ),
        onZoomChanged = { z, s ->
            onViewportZoomChanged(z, MapDetailViewportMath.domainToFraction(s, derived.carriageBarTotalSpan, z))
        },
        isPanMode = isPanMode,
        alignWithTelemetryCharts = alignHistogram,
        modifier = sectionModifier
            .fillMaxWidth()
            .testTag("workout_detail_section_ACTIVITY_CARRIAGE_BAR")
            .chartInteractiveTouchDetector(
                density = density,
                isLandscape = isLandscape,
                alignWithHistogram = alignHistogram,
                onInteractiveCanvasTouch = callbacks.onInteractiveCanvasTouch
            )
    )
}

@Composable
private fun MapDetailElevationSection(
    sectionModifier: Modifier,
    applyLandscapeToolbarTopPadding: Boolean,
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    derived: MapDetailDerivedMetrics,
    isLandscape: Boolean,
    selectedDistance: Double?,
    updateSelectedDistance: (Double?) -> Unit,
    profileZoomScale: Float,
    viewportStartFraction: Double,
    isPanMode: Boolean,
    onViewportZoomChanged: (Float, Double) -> Unit,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?,
    altitudeOverlays: List<TelemetrySourceSeries>,
    enabledAltitudeOverlayIds: Set<String>,
    onToggleAltitudeOverlay: (String) -> Unit
) {
    if (!displayOptions.showElevationProfile || activeScrubPath == null) return
    val density = LocalDensity.current
    val topPadMod = if (derived.hasZoomToolbar && isLandscape && applyLandscapeToolbarTopPadding) {
        Modifier.padding(top = GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT)
    } else {
        Modifier
    }
    Column(
        modifier = sectionModifier
            .fillMaxWidth()
            .testTag("workout_detail_section_ELEVATION")
            .then(topPadMod)
    ) {
        ElevationProfile(
            pathPoints = activeScrubPath,
            currentDistance = selectedDistance,
            minAltitudeOverride = analyticsOptions.minAltitudeOverride,
            maxAltitudeOverride = analyticsOptions.maxAltitudeOverride,
            onDistanceSelected = updateSelectedDistance,
            showZoomControls = displayOptions.showZoomControls,
            xAxisDomain = derived.effectiveElevationDomain,
            bSportType = bSportType,
            zoomScale = profileZoomScale,
            startDist = MapDetailViewportMath.fractionToDomain(
                viewportStartFraction,
                derived.elevationTotalSpan,
                profileZoomScale
            ),
            onZoomChanged = { z, s ->
                onViewportZoomChanged(z, MapDetailViewportMath.domainToFraction(s, derived.elevationTotalSpan, z))
            },
            isPanMode = isPanMode,
            showScrubbingBadge = false,
            hrZoneThresholds = hrThresholds,
            powerZoneThresholds = powerThresholds,
            climbs = analyticsOptions.climbs,
            alignWithTelemetryCharts = displayOptions.showElevationHistogram,
            overlaySeries = altitudeOverlays,
            enabledOverlayIds = enabledAltitudeOverlayIds,
            onToggleOverlay = onToggleAltitudeOverlay,
            headerTitle = if (displayOptions.showZoomControls) {
                stringResource(R.string.graph_heading_elevation)
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (displayOptions.showZoomControls) ELEVATION_ZOOM_TOP_PADDING else 0.dp)
                .chartInteractiveTouchDetector(
                    density = density,
                    isLandscape = isLandscape,
                    alignWithHistogram = displayOptions.showElevationHistogram,
                    onInteractiveCanvasTouch = callbacks.onInteractiveCanvasTouch
                )
        )
    }
}

@Composable
private fun MapDetailTelemetryChartsSection(
    sectionModifier: Modifier,
    applyLandscapeToolbarTopPadding: Boolean,
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    tuningConfig: TuningConfig,
    derived: MapDetailDerivedMetrics,
    isLandscape: Boolean,
    selectedDistance: Double?,
    updateSelectedDistance: (Double?) -> Unit,
    profileZoomScale: Float,
    viewportStartFraction: Double,
    isPanMode: Boolean,
    onViewportZoomChanged: (Float, Double) -> Unit,
    hrThresholds: HeartRateZoneThresholds?,
    powerThresholds: PowerZoneThresholds?
) {
    if (!displayOptions.showZoomControls || !displayOptions.showTelemetryCharts || activeScrubPath == null) return
    val density = LocalDensity.current
    val topPadMod = if (derived.hasZoomToolbar && isLandscape && applyLandscapeToolbarTopPadding) {
        Modifier.padding(top = GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT)
    } else {
        Modifier
    }
    TelemetryChartStack(
        path = activeScrubPath,
        bSportType = bSportType,
        tuningConfig = tuningConfig,
        selectedDistance = selectedDistance,
        onDistanceSelected = updateSelectedDistance,
        activeTelemetryDomain = derived.activeTelemetryDomain,
        isTrackless = derived.isTrackless,
        zoomScale = profileZoomScale,
        startDist = MapDetailViewportMath.fractionToDomain(
            viewportStartFraction,
            derived.telemetryTotalSpan,
            profileZoomScale
        ),
        isPanMode = isPanMode,
        onZoomChanged = { z, s ->
            onViewportZoomChanged(z, MapDetailViewportMath.domainToFraction(s, derived.telemetryTotalSpan, z))
        },
        modifier = sectionModifier
            .testTag("workout_detail_section_CHARTS")
            .then(topPadMod),
        chartModifier = Modifier
            .fillMaxWidth()
            .chartInteractiveTouchDetector(
                density = density,
                isLandscape = isLandscape,
                alignWithHistogram = true,
                onInteractiveCanvasTouch = callbacks.onInteractiveCanvasTouch
            ),
        hiddenCharts = analyticsOptions.hiddenCharts,
        onToggleChartVisibility = callbacks.onToggleChartVisibility,
        chartOrder = analyticsOptions.chartOrder,
        onChartOrderChange = callbacks.onChartOrderChange,
        onResetChartOrder = callbacks.onResetChartOrder,
        hrThresholds = hrThresholds,
        powerThresholds = powerThresholds,
        hrZoneDistribution = analyticsOptions.hrZoneDistribution,
        powerZoneDistribution = analyticsOptions.powerZoneDistribution,
        hrZoneDisplayMode = analyticsOptions.hrZoneDisplayMode,
        powerZoneDisplayMode = analyticsOptions.powerZoneDisplayMode,
        cardioPowerDynamics = analyticsOptions.workoutData?.cardioPowerDynamics,
        multiSensorOverlays = analyticsOptions.multiSensorOverlays
    )
}

@Composable
internal fun RecordedSurfaceSection(
    layer: GraphicsLayer,
    applyNavBarsPadding: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (applyNavBarsPadding) Modifier.navigationBarsPadding() else Modifier)
    ) {
        Box(
            modifier = Modifier.drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
internal fun MapDetailShareBottomSheetHost(
    workoutData: WorkoutData,
    onDismiss: () -> Unit,
    onSelectMapSnapshot: () -> Unit
) {
    val context = LocalContext.current
    val attachedPhotos by produceState<List<Uri>>(initialValue = emptyList(), workoutData.id) {
        value = withContext(Dispatchers.IO) {
            val app = context.applicationContext as? Application ?: return@withContext emptyList()
            WorkoutRepository.getInstance(app)
                .getWorkoutPhotos(workoutData.id)
                .map { it.uri }
        }
    }
    WorkoutShareBottomSheet(
        workoutData = workoutData,
        onDismissRequest = onDismiss,
        onSelectMapSnapshot = onSelectMapSnapshot,
        attachedPhotos = attachedPhotos
    )
}
