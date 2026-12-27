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

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.helpers.combineWorkoutAndShare
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.components.core.GlobalTelemetryZoomToolbarDefaults
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneDivider
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneMath
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

private const val MAX_HEADER_CAPTURE_FRAMES = 4

internal data class MapDetailDerivedMetrics(
    val isTrackless: Boolean,
    val isElevationTimeDomain: Boolean,
    val isTelemetryTimeDomain: Boolean,
    val effectiveElevationDomain: ProfileXAxisDomain,
    val activeTelemetryDomain: ProfileXAxisDomain,
    val elevationTotalSpan: Double,
    val telemetryTotalSpan: Double,
    val totalSpan: Double,
    val hasTelemetryGraphs: Boolean,
    val hasActivityCarriageBar: Boolean,
    val carriageBarDomain: ProfileXAxisDomain,
    val carriageBarTotalSpan: Double,
    val hasZoomToolbar: Boolean,
    val hasScrollableContent: Boolean,
    val hasLowerSection: Boolean
)

private fun resolveDomainSpanPair(
    domain: ProfileXAxisDomain,
    path: List<PathPoint>?
): Pair<ProfileXAxisDomain, Double> {
    val effective = if (ProfileDomainMath.isEffectiveTimeDomain(domain, path)) {
        ProfileXAxisDomain.TIME
    } else {
        ProfileXAxisDomain.DISTANCE
    }
    return effective to ProfileDomainMath.calculateTotalSpan(effective, path)
}

private fun resolveHasActivityCarriageBar(
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    hasPath: Boolean
): Boolean = displayOptions.showActivityCarriageBar &&
    hasPath &&
    analyticsOptions.activityCarriageTimeline?.segments?.isNotEmpty() == true

private fun computeMapDetailDerivedMetrics(
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    tuningConfig: TuningConfig,
    hasMetadata: Boolean,
    hasAnalytics: Boolean,
    hasCustomLower: Boolean
): MapDetailDerivedMetrics {
    val isTrackless = ProfileDomainMath.isTracklessWorkout(activeScrubPath)
    val (effectiveElevationDomain, elevationTotalSpan) = resolveDomainSpanPair(
        tuningConfig.elevationXAxisDomain,
        activeScrubPath
    )
    val (activeTelemetryDomain, telemetryTotalSpan) = resolveDomainSpanPair(
        tuningConfig.telemetryXAxisDomain,
        activeScrubPath
    )
    val useElevDomain = displayOptions.showElevationProfile
    val hasTelemetryGraphs = displayOptions.showZoomControls &&
        displayOptions.showTelemetryCharts &&
        hasAnyTelemetryChartSeries(path = activeScrubPath, tuningConfig = tuningConfig)
    val hasPath = !activeScrubPath.isNullOrEmpty()
    val hasActivityCarriageBar = resolveHasActivityCarriageBar(displayOptions, analyticsOptions, hasPath)
    val hasAnyChartBand = useElevDomain || hasTelemetryGraphs || hasActivityCarriageBar
    val hasExtraLower = hasMetadata || hasAnalytics || hasCustomLower
    val primaryDomain = if (useElevDomain) effectiveElevationDomain else activeTelemetryDomain
    val primarySpan = if (useElevDomain) elevationTotalSpan else telemetryTotalSpan

    return MapDetailDerivedMetrics(
        isTrackless = isTrackless,
        isElevationTimeDomain = effectiveElevationDomain == ProfileXAxisDomain.TIME,
        isTelemetryTimeDomain = activeTelemetryDomain == ProfileXAxisDomain.TIME,
        effectiveElevationDomain = effectiveElevationDomain,
        activeTelemetryDomain = activeTelemetryDomain,
        elevationTotalSpan = elevationTotalSpan,
        telemetryTotalSpan = telemetryTotalSpan,
        totalSpan = primarySpan,
        hasTelemetryGraphs = hasTelemetryGraphs,
        hasActivityCarriageBar = hasActivityCarriageBar,
        carriageBarDomain = primaryDomain,
        carriageBarTotalSpan = primarySpan,
        hasZoomToolbar = displayOptions.showZoomControls && hasAnyChartBand && hasPath,
        hasScrollableContent = hasExtraLower || hasTelemetryGraphs,
        hasLowerSection = (hasAnyChartBand && hasPath) || hasExtraLower
    )
}

/**
 * Unified layout for screen-level map details (Aftermath, Routes, Segments, Climbs, Clusters).
 * Manages the standard layout (Header + Map + Profile + Telemetry), shared interaction state,
 * dynamic draggable viewport resizing (`REQ-UI-223`), dynamic peek baseline self-measurement
 * (`REQ-UI-221`), and pure-Compose snapshot capture (`REQ-REV-015`, `REQ-UI-2803.2`, `REQ-UI-2822`).
 */
@Composable
fun MapDetailLayout(
    bSportType: BSportType,
    zoomFocus: MapZoomFocus,
    activeScrubPath: List<PathPoint>?,
    header: @Composable () -> Unit,
    mapContent: MapContentScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    displayOptions: MapDetailDisplayOptions = MapDetailDisplayOptions(),
    analyticsOptions: MapDetailAnalyticsOptions = MapDetailAnalyticsOptions(),
    callbacks: MapDetailInteractionCallbacks = MapDetailInteractionCallbacks(),
    analyticsContent: (@Composable ColumnScope.() -> Unit)? = null,
    metadataContent: (@Composable ColumnScope.() -> Unit)? = null,
    topEndActions: (@Composable ColumnScope.() -> Unit)? = null,
    externalSnapshotTrigger: Boolean = false,
    customLowerContent: (@Composable MapDetailLowerContentScope.() -> Unit)? = null,
    lowerScrollState: ScrollState? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tuningDataStore = remember { TuningPreferencesDataStore.getInstance(context) }
    val tuningConfig by tuningDataStore.tuningConfigFlow.collectAsState(initial = TuningConfig())
    val state = rememberMapDetailRuntimeState(
        context, bSportType, activeScrubPath, displayOptions, analyticsOptions, callbacks, tuningConfig,
        externalSnapshotTrigger, metadataContent != null, analyticsContent != null, customLowerContent != null
    )
    val mapBox: @Composable (Modifier, Dp) -> Unit = { boxModifier, controlsTopOffsetDp ->
        MapDetailMapPaneHost(
            boxModifier, controlsTopOffsetDp, bSportType, zoomFocus, displayOptions, analyticsOptions, callbacks,
            activeScrubPath, state, scope, context, mapContent, overlay, topEndActions
        )
    }
    val lowerColumn: @Composable (Modifier) -> Unit = { colModifier ->
        MapDetailLowerColumn(
            colModifier, state.chrome.touchResetModifier, bSportType, activeScrubPath, displayOptions,
            analyticsOptions, callbacks, tuningConfig, state.env.derived, state.env.isLandscape,
            state.scrub.selectedDistance, state.scrub.updateSelectedDistance, state.scrub.profileZoomScale,
            state.scrub.viewportStartFraction, state.scrub.isPanMode, state.scrub.onViewportZoomChanged,
            state.env.hrThresholds, state.env.powerThresholds, state.env.altitudeOverlays.overlays,
            state.env.altitudeOverlays.enabledIds, state.env.altitudeOverlays.onToggle,
            state.share.layers.elevationLayer, state.share.layers.analyticsLayer, analyticsContent, customLowerContent
        )
    }
    MapDetailLayoutScaffold(
        modifier, bSportType, displayOptions, analyticsOptions, callbacks, externalSnapshotTrigger,
        state, header, metadataContent, mapBox, lowerColumn, lowerScrollState
    )
}

@Composable
private fun MapDetailMapPaneHost(
    boxModifier: Modifier,
    controlsTopOffsetDp: Dp,
    bSportType: BSportType,
    zoomFocus: MapZoomFocus,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    activeScrubPath: List<PathPoint>?,
    state: MapDetailRuntimeState,
    scope: kotlinx.coroutines.CoroutineScope,
    context: Context,
    mapContent: MapContentScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
    topEndActions: (@Composable ColumnScope.() -> Unit)?
) {
    MapDetailMapPane(
        modifier = boxModifier, controlsTopOffsetDp = controlsTopOffsetDp,
        bSportType = bSportType, zoomFocus = zoomFocus, displayOptions = displayOptions,
        analyticsOptions = analyticsOptions, callbacks = callbacks, noLocation = state.chrome.noLocation,
        selectedDistance = state.scrub.selectedDistance, activeScrubPath = activeScrubPath,
        activeScrubPoint = state.scrub.activeScrubPoint,
        readyToTakeMapSnapshot = state.share.readyToTakeMapSnapshot, isSharing = state.share.isSharing,
        onShareButtonClick = state.share.onShareButtonClick,
        onSnapshotReady = { mapBitmap ->
            scope.launch {
                dispatchMapDetailSnapshotShare(
                    context, state.share.layers.headerLayer, state.share.layers.elevationLayer,
                    state.share.layers.analyticsLayer, mapBitmap,
                    onFinish = {
                        state.share.onSharingFinished()
                        callbacks.onSnapshotComplete?.invoke()
                    }
                )
            }
        },
        onSnapshotError = {
            state.share.onSharingFinished()
            callbacks.onSnapshotComplete?.invoke()
            Toast.makeText(context, R.string.error_sharing_failed, Toast.LENGTH_SHORT).show()
        },
        mapContent = mapContent, overlay = overlay, topEndActions = topEndActions
    )
}

private class MapDetailSnapshotLayers(
    val headerLayer: GraphicsLayer,
    val elevationLayer: GraphicsLayer,
    val analyticsLayer: GraphicsLayer
)

private class MapDetailShareState(
    val layers: MapDetailSnapshotLayers,
    val isSharing: Boolean,
    val readyToTakeMapSnapshot: Boolean,
    val showShareModeSheet: Boolean,
    val onShareButtonClick: () -> Unit,
    val onDismissShareSheet: () -> Unit,
    val onSelectMapSnapshot: () -> Unit,
    val onSharingFinished: () -> Unit
)

private class MapDetailScrubViewportState(
    val selectedDistance: Double?,
    val updateSelectedDistance: (Double?) -> Unit,
    val profileZoomScale: Float,
    val viewportStartFraction: Double,
    val isPanMode: Boolean,
    val onViewportZoomChanged: (Float, Double) -> Unit,
    val onTogglePanMode: () -> Unit,
    val activeScrubPoint: PathPoint?,
    val activeScrubAltitude: Double?
)

private class MapDetailAltitudeOverlayState(
    val overlays: List<TelemetrySourceSeries>,
    val enabledIds: Set<String>,
    val activeOverlays: List<TelemetrySourceSeries>,
    val onToggle: (String) -> Unit
)

private class MapDetailDisplayEnv(
    val derived: MapDetailDerivedMetrics,
    val isLandscape: Boolean,
    val currentLocale: Locale,
    val unit: com.atrainingtracker.trainingtracker.MyUnits,
    val altitudeFormatter: AltitudeFormatter,
    val altitudeOverlays: MapDetailAltitudeOverlayState,
    val hrThresholds: HeartRateZoneThresholds?,
    val powerThresholds: PowerZoneThresholds?
)

private class MapDetailHeaderChromeState(
    val splitFraction: Float,
    val onSplitFractionChange: (Float) -> Unit,
    val noLocation: MutableStateFlow<LatLng?>,
    val connection: CollapsingAppBarNestedScrollConnection,
    val headerHeightPx: Int,
    val onHeaderHeightPxChange: (Int) -> Unit,
    val touchResetModifier: Modifier
)

private class MapDetailRuntimeState(
    val share: MapDetailShareState,
    val scrub: MapDetailScrubViewportState,
    val env: MapDetailDisplayEnv,
    val chrome: MapDetailHeaderChromeState
)

@Composable
private fun rememberMapDetailRuntimeState(
    context: Context,
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    tuningConfig: TuningConfig,
    externalSnapshotTrigger: Boolean,
    hasMetadata: Boolean,
    hasAnalytics: Boolean,
    hasCustomLower: Boolean
): MapDetailRuntimeState {
    val share = rememberMapDetailShareState(
        externalSnapshotTrigger, displayOptions.showHeader, analyticsOptions.workoutData != null
    )
    val derived = computeMapDetailDerivedMetrics(
        activeScrubPath, displayOptions, analyticsOptions, tuningConfig, hasMetadata, hasAnalytics, hasCustomLower
    )
    val scrub = rememberMapDetailScrubViewportState(
        activeScrubPath, analyticsOptions.externalScrubDistance, derived.isTrackless, callbacks.onScrubDistanceChange
    )
    val env = rememberMapDetailDisplayEnv(context, bSportType, analyticsOptions, derived)
    val chrome = rememberMapDetailHeaderChromeState(callbacks.onInteractiveCanvasTouch)
    return MapDetailRuntimeState(share, scrub, env, chrome)
}

@Composable
private fun rememberMapDetailShareState(
    externalSnapshotTrigger: Boolean,
    showHeader: Boolean,
    hasWorkoutData: Boolean
): MapDetailShareState {
    val headerLayer = rememberGraphicsLayer()
    val elevationLayer = rememberGraphicsLayer()
    val analyticsLayer = rememberGraphicsLayer()
    var isSharing by remember { mutableStateOf(false) }
    var readyToTakeMapSnapshot by remember { mutableStateOf(false) }
    var showShareModeSheet by remember { mutableStateOf(false) }
    SyncSnapshotCaptureLifecycle(
        externalSnapshotTrigger, isSharing, showHeader, headerLayer,
        onStartSharing = { isSharing = true }, onReadyChange = { readyToTakeMapSnapshot = it }
    )
    return MapDetailShareState(
        MapDetailSnapshotLayers(headerLayer, elevationLayer, analyticsLayer),
        isSharing, readyToTakeMapSnapshot, showShareModeSheet,
        onShareButtonClick = {
            if (!isSharing) {
                if (hasWorkoutData) showShareModeSheet = true else isSharing = true
            }
        },
        onDismissShareSheet = { showShareModeSheet = false },
        onSelectMapSnapshot = { isSharing = true },
        onSharingFinished = { isSharing = false }
    )
}

@Composable
private fun rememberMapDetailScrubViewportState(
    activeScrubPath: List<PathPoint>?,
    externalScrubDistance: Double?,
    isTrackless: Boolean,
    onScrubDistanceChange: ((Double?) -> Unit)?
): MapDetailScrubViewportState {
    var selectedDistance by remember { mutableStateOf(externalScrubDistance) }
    LaunchedEffect(externalScrubDistance) { selectedDistance = externalScrubDistance }
    var profileZoomScale by remember(activeScrubPath) { mutableFloatStateOf(1.0f) }
    var viewportStartFraction by remember(activeScrubPath) { mutableDoubleStateOf(0.0) }
    var isPanMode by remember(activeScrubPath) { mutableStateOf(false) }
    val activeScrubPoint = rememberActiveScrubPoint(selectedDistance, activeScrubPath, isTrackless)
    val activeScrubAltitude = rememberActiveScrubAltitude(
        selectedDistance, activeScrubPath, isTrackless, activeScrubPoint
    )
    return MapDetailScrubViewportState(
        selectedDistance = selectedDistance,
        updateSelectedDistance = { next ->
            selectedDistance = next
            onScrubDistanceChange?.invoke(next)
        },
        profileZoomScale = profileZoomScale, viewportStartFraction = viewportStartFraction, isPanMode = isPanMode,
        onViewportZoomChanged = { z, frac ->
            profileZoomScale = z
            viewportStartFraction = frac
        },
        onTogglePanMode = { isPanMode = !isPanMode },
        activeScrubPoint = activeScrubPoint, activeScrubAltitude = activeScrubAltitude
    )
}

@Composable
private fun rememberMapDetailDisplayEnv(
    context: Context,
    bSportType: BSportType,
    analyticsOptions: MapDetailAnalyticsOptions,
    derived: MapDetailDerivedMetrics
): MapDetailDisplayEnv {
    val configuration = LocalConfiguration.current
    val altitudeOverlays = analyticsOptions.multiSensorOverlays[TelemetryMetricType.ALTITUDE].orEmpty()
    var enabledIds by rememberSaveable(altitudeOverlays.map { it.columnName }) { mutableStateOf(emptySet<String>()) }
    val activeOverlays = rememberActiveAltitudeOverlays(altitudeOverlays, enabledIds)
    val unit = remember { TrainingApplication.getUnit() }
    val locale = remember(configuration) {
        configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
    }
    return MapDetailDisplayEnv(
        derived = derived, isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
        currentLocale = locale, unit = unit, altitudeFormatter = remember(unit) { AltitudeFormatter() },
        altitudeOverlays = MapDetailAltitudeOverlayState(
            overlays = altitudeOverlays, enabledIds = enabledIds, activeOverlays = activeOverlays,
            onToggle = { col -> enabledIds = toggleSetItem(enabledIds, col) }
        ),
        hrThresholds = remember(analyticsOptions.hrZoneThresholds, bSportType, context) {
            analyticsOptions.hrZoneThresholds ?: TelemetryZoneMath.loadHeartRateThresholds(context, bSportType)
        },
        powerThresholds = remember(analyticsOptions.powerZoneThresholds, context) {
            analyticsOptions.powerZoneThresholds ?: TelemetryZoneMath.loadPowerThresholds(context)
        }
    )
}

@Composable
private fun rememberMapDetailHeaderChromeState(
    onInteractiveCanvasTouch: ((Boolean) -> Unit)?
): MapDetailHeaderChromeState {
    var splitFraction by rememberSaveable { mutableFloatStateOf(SplitPaneMath.DEFAULT_SPLIT_FRACTION) }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    return MapDetailHeaderChromeState(
        splitFraction = splitFraction, onSplitFractionChange = { splitFraction = it },
        noLocation = remember { MutableStateFlow<LatLng?>(null) },
        connection = remember { CollapsingAppBarNestedScrollConnection(0) },
        headerHeightPx = headerHeightPx, onHeaderHeightPxChange = { headerHeightPx = it },
        touchResetModifier = remember(onInteractiveCanvasTouch) {
            Modifier.resetInteractiveCanvasTouchOnPress(onInteractiveCanvasTouch)
        }
    )
}

@Composable
private fun rememberActiveAltitudeOverlays(
    altitudeOverlays: List<TelemetrySourceSeries>,
    enabledIds: Set<String>
): List<TelemetrySourceSeries> = remember(altitudeOverlays, enabledIds) {
    if (altitudeOverlays.size >= 2) altitudeOverlays.filter { it.columnName in enabledIds } else emptyList()
}

@Composable
private fun rememberActiveScrubAltitude(
    selectedDistance: Double?,
    activeScrubPath: List<PathPoint>?,
    isTrackless: Boolean,
    activeScrubPoint: PathPoint?
): Double? = remember(selectedDistance, activeScrubPath, isTrackless, activeScrubPoint) {
    if (selectedDistance != null && !activeScrubPath.isNullOrEmpty() && activeScrubPoint != null) {
        interpolateScrubAltitude(selectedDistance, activeScrubPath, isTrackless)
    } else {
        null
    }
}

private fun toggleSetItem(current: Set<String>, key: String): Set<String> =
    if (key in current) current - key else current + key

@Composable
private fun rememberActiveScrubPoint(
    selectedDistance: Double?,
    activeScrubPath: List<PathPoint>?,
    isTrackless: Boolean
): PathPoint? = remember(selectedDistance, activeScrubPath, isTrackless) {
    if (selectedDistance != null && !activeScrubPath.isNullOrEmpty()) {
        TelemetryMetricUtils.findNearestPoint(activeScrubPath, selectedDistance, isTimeDomain = isTrackless)
            ?: TelemetryMetricUtils.findNearestPoint(activeScrubPath, selectedDistance, isTimeDomain = true)
    } else {
        null
    }
}

@Composable
private fun MapDetailLayoutScaffold(
    modifier: Modifier,
    bSportType: BSportType,
    displayOptions: MapDetailDisplayOptions,
    analyticsOptions: MapDetailAnalyticsOptions,
    callbacks: MapDetailInteractionCallbacks,
    externalSnapshotTrigger: Boolean,
    state: MapDetailRuntimeState,
    header: @Composable () -> Unit,
    metadataContent: (@Composable ColumnScope.() -> Unit)?,
    mapBox: @Composable (Modifier, Dp) -> Unit,
    lowerColumn: @Composable (Modifier) -> Unit,
    lowerScrollState: ScrollState?
) {
    val rootHasFillSize = displayOptions.showMap || state.env.derived.hasScrollableContent
    val scrubbingOverlay: @Composable BoxScope.() -> Unit = {
        MapDetailOptionalScrubbingOverlay(bSportType, displayOptions, callbacks, state)
    }
    val surfaceBgModifier = if (!displayOptions.useStatusBarsPadding) {
        Modifier.background(MaterialTheme.colorScheme.surface)
    } else {
        Modifier
    }
    BoxWithConstraints(
        modifier = modifier
            .then(if (rootHasFillSize) Modifier.fillMaxSize() else Modifier.wrapContentHeight())
            .then(surfaceBgModifier)
            .then(if (rootHasFillSize) Modifier.nestedScroll(state.chrome.connection) else Modifier)
    ) {
        val density = LocalDensity.current
        val currentTopPaddingPx = (state.chrome.headerHeightPx + state.chrome.connection.appBarOffset).coerceAtLeast(0)
        val statusBarHeightPx = if (displayOptions.useStatusBarsPadding) WindowInsets.statusBars.getTop(density) else 0
        val floatingControlsTopOffsetPx = MapDetailViewportMath.calculateFloatingControlsTopOffsetPx(
            displayOptions.useStatusBarsPadding, statusBarHeightPx, currentTopPaddingPx
        )
        if (!displayOptions.showHeader && (state.share.isSharing || externalSnapshotTrigger)) {
            MapDetailHeaderSnapshotSlot(headerLayer = state.share.layers.headerLayer, header = header)
        }
        MapDetailHeaderAndMetadataChrome(
            displayOptions = displayOptions, connection = state.chrome.connection,
            headerHeightPx = state.chrome.headerHeightPx,
            onHeaderHeightChanged = { measured ->
                state.chrome.onHeaderHeightPxChange(measured)
                state.chrome.connection.appBarMaxHeight = measured
                if (!displayOptions.useStatusBarsPadding) {
                    callbacks.onHeaderHeightMeasured?.invoke(with(density) { measured.toDp() })
                }
            },
            headerLayer = state.share.layers.headerLayer, header = header, metadataContent = metadataContent,
            screenHeightPx = constraints.maxHeight, hasZoomToolbar = state.env.derived.hasZoomToolbar
        )
        MapDetailMainViewport(
            showMap = displayOptions.showMap, hasLowerSection = state.env.derived.hasLowerSection,
            hasScrollableContent = state.env.derived.hasScrollableContent,
            hasZoomToolbar = state.env.derived.hasZoomToolbar, isLandscape = state.env.isLandscape,
            currentTopPaddingDp = with(density) { currentTopPaddingPx.toDp() },
            floatingControlsTopOffsetDp = with(density) { floatingControlsTopOffsetPx.toDp() },
            splitFraction = state.chrome.splitFraction, onSplitFractionChange = state.chrome.onSplitFractionChange,
            toolbarZoomState = buildToolbarZoomState(state), touchResetModifier = state.chrome.touchResetModifier,
            mapBox = mapBox, lowerColumn = lowerColumn, scrubbingOverlay = scrubbingOverlay,
            lowerScrollState = lowerScrollState,
            onLowerScrollViewportPositioned = callbacks.onLowerScrollViewportPositioned
        )
    }
    analyticsOptions.workoutData?.takeIf { state.share.showShareModeSheet }?.let { workoutData ->
        MapDetailShareBottomSheetHost(workoutData, state.share.onDismissShareSheet, state.share.onSelectMapSnapshot)
    }
}

private fun buildToolbarZoomState(state: MapDetailRuntimeState): MapDetailZoomState = MapDetailZoomState(
    zoomScale = state.scrub.profileZoomScale,
    startDist = MapDetailViewportMath.fractionToDomain(
        state.scrub.viewportStartFraction, state.env.derived.totalSpan, state.scrub.profileZoomScale
    ),
    totalSpan = state.env.derived.totalSpan,
    isPanMode = state.scrub.isPanMode,
    onZoomChanged = { z, s ->
        state.scrub.onViewportZoomChanged(z, MapDetailViewportMath.domainToFraction(s, state.env.derived.totalSpan, z))
    },
    onPanModeToggle = state.scrub.onTogglePanMode
)

@Composable
private fun BoxScope.MapDetailOptionalScrubbingOverlay(
    bSportType: BSportType,
    displayOptions: MapDetailDisplayOptions,
    callbacks: MapDetailInteractionCallbacks,
    state: MapDetailRuntimeState
) {
    val dist = state.scrub.selectedDistance
    if (displayOptions.showZoomControls && dist != null && state.scrub.activeScrubPoint != null) {
        MapDetailScrubbingOverlay(
            selectedDistance = dist, activeScrubPoint = state.scrub.activeScrubPoint,
            activeScrubAltitude = state.scrub.activeScrubAltitude, bSportType = bSportType,
            unit = state.env.unit, showElevationProfile = displayOptions.showElevationProfile,
            isElevationTimeDomain = state.env.derived.isElevationTimeDomain,
            isTelemetryTimeDomain = state.env.derived.isTelemetryTimeDomain,
            activeAltitudeOverlays = state.env.altitudeOverlays.activeOverlays,
            altitudeFormatter = state.env.altitudeFormatter,
            currentLocale = state.env.currentLocale, hrThresholds = state.env.hrThresholds,
            powerThresholds = state.env.powerThresholds, onCreateLapClick = callbacks.onCreateLapClick
        )
    }
}

@Composable
private fun SyncSnapshotCaptureLifecycle(
    externalSnapshotTrigger: Boolean,
    isSharing: Boolean,
    showHeader: Boolean,
    headerLayer: GraphicsLayer,
    onStartSharing: () -> Unit,
    onReadyChange: (Boolean) -> Unit
) {
    LaunchedEffect(externalSnapshotTrigger) {
        if (externalSnapshotTrigger && !isSharing) {
            onStartSharing()
        }
    }
    LaunchedEffect(isSharing, showHeader) {
        if (!isSharing) {
            onReadyChange(false)
        } else {
            if (!showHeader) {
                var attempts = 0
                while (headerLayer.size.width <= 0 && attempts < MAX_HEADER_CAPTURE_FRAMES) {
                    withFrameNanos { }
                    attempts++
                }
            }
            withFrameNanos { }
            onReadyChange(true)
        }
    }
}

private suspend fun dispatchMapDetailSnapshotShare(
    context: Context,
    headerLayer: GraphicsLayer,
    elevationLayer: GraphicsLayer,
    analyticsLayer: GraphicsLayer,
    mapBitmap: Bitmap,
    onFinish: () -> Unit
) {
    executeSnapshotCaptureAndShare(
        captureHeader = { headerLayer.captureBitmapOrNull() },
        captureElevation = { elevationLayer.captureBitmapOrNull() },
        captureAnalytics = { analyticsLayer.captureBitmapOrNull() },
        mapBitmap = mapBitmap,
        shareAction = { hBmp, mBmp, eBmp, aBmp ->
            combineWorkoutAndShare(context, hBmp, mBmp, eBmp, aBmp)
        },
        onError = { t ->
            if (t !is CancellationException) {
                Log.e("MapDetailLayout", "Failed to capture or share workout snapshot", t)
                Toast.makeText(context, R.string.error_sharing_failed, Toast.LENGTH_SHORT).show()
            }
        },
        onFinally = onFinish
    )
}

private suspend fun GraphicsLayer.captureBitmapOrNull(): Bitmap? =
    if (size.width > 0 && size.height > 0) toImageBitmap().asAndroidBitmap() else null

@Composable
private fun MapDetailMainViewport(
    showMap: Boolean,
    hasLowerSection: Boolean,
    hasScrollableContent: Boolean,
    hasZoomToolbar: Boolean,
    isLandscape: Boolean,
    currentTopPaddingDp: Dp,
    floatingControlsTopOffsetDp: Dp,
    splitFraction: Float,
    onSplitFractionChange: (Float) -> Unit,
    toolbarZoomState: MapDetailZoomState,
    touchResetModifier: Modifier,
    mapBox: @Composable (Modifier, Dp) -> Unit,
    lowerColumn: @Composable (Modifier) -> Unit,
    scrubbingOverlay: @Composable BoxScope.() -> Unit,
    lowerScrollState: ScrollState?,
    onLowerScrollViewportPositioned: ((Float) -> Unit)?
) {
    val viewportModifier = if (showMap || hasScrollableContent) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxWidth().wrapContentHeight()
    }
    Box(modifier = viewportModifier.padding(top = currentTopPaddingDp)) {
        when {
            showMap && hasLowerSection && hasScrollableContent -> MapDetailResizableSplitPane(
                hasZoomToolbar = hasZoomToolbar,
                isLandscape = isLandscape,
                floatingControlsTopOffsetDp = floatingControlsTopOffsetDp,
                splitFraction = splitFraction,
                onSplitFractionChange = onSplitFractionChange,
                toolbarZoomState = toolbarZoomState,
                touchResetModifier = touchResetModifier,
                mapBox = mapBox,
                lowerColumn = lowerColumn,
                scrubbingOverlay = scrubbingOverlay,
                lowerScrollState = lowerScrollState,
                onLowerScrollViewportPositioned = onLowerScrollViewportPositioned
            )
            showMap && hasLowerSection -> Column(modifier = Modifier.fillMaxSize()) {
                mapBox(
                    Modifier.weight(1f).heightIn(min = SplitPaneMath.MIN_MAP_HEIGHT).fillMaxWidth(),
                    floatingControlsTopOffsetDp
                )
                MapDetailLowerViewport(
                    scrollable = false,
                    hasZoomToolbar = hasZoomToolbar,
                    isLandscape = isLandscape,
                    zoomState = toolbarZoomState,
                    zoomToolbarTouchModifier = touchResetModifier,
                    lowerColumn = lowerColumn,
                    scrubbingOverlay = scrubbingOverlay,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            showMap -> mapBox(Modifier.fillMaxSize(), floatingControlsTopOffsetDp)
            hasLowerSection || hasScrollableContent -> MapDetailLowerViewport(
                scrollable = hasScrollableContent,
                hasZoomToolbar = hasZoomToolbar,
                isLandscape = isLandscape,
                zoomState = toolbarZoomState,
                zoomToolbarTouchModifier = touchResetModifier,
                lowerColumn = lowerColumn,
                scrubbingOverlay = scrubbingOverlay,
                modifier = if (hasScrollableContent) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                lowerScrollState = if (hasScrollableContent) lowerScrollState else null,
                onLowerScrollViewportPositioned = if (hasScrollableContent) onLowerScrollViewportPositioned else null
            )
        }
    }
}

@Composable
private fun MapDetailResizableSplitPane(
    hasZoomToolbar: Boolean,
    isLandscape: Boolean,
    floatingControlsTopOffsetDp: Dp,
    splitFraction: Float,
    onSplitFractionChange: (Float) -> Unit,
    toolbarZoomState: MapDetailZoomState,
    touchResetModifier: Modifier,
    mapBox: @Composable (Modifier, Dp) -> Unit,
    lowerColumn: @Composable (Modifier) -> Unit,
    scrubbingOverlay: @Composable BoxScope.() -> Unit,
    lowerScrollState: ScrollState?,
    onLowerScrollViewportPositioned: ((Float) -> Unit)?
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val totalHeightPx = constraints.maxHeight.toFloat()
        val dividerHeightPx = with(density) { SplitPaneMath.DIVIDER_TOUCH_HEIGHT.toPx() }
        val toolbarHeightPx = if (hasZoomToolbar) {
            with(density) { GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT.toPx() }
        } else {
            0f
        }
        val minMapHeightPx = with(density) { SplitPaneMath.MIN_MAP_HEIGHT.toPx() }
        val minLowerHeightPx = with(density) { SplitPaneMath.MIN_LOWER_HEIGHT.toPx() }
        val availableHeightPx = SplitPaneMath.calculateAvailableHeight(totalHeightPx, dividerHeightPx + toolbarHeightPx)
        val minFraction = SplitPaneMath.calculateMinFraction(minMapHeightPx, availableHeightPx)
        val maxFraction = SplitPaneMath.calculateMaxFraction(minLowerHeightPx, availableHeightPx, minFraction)

        Column(modifier = Modifier.fillMaxSize()) {
            mapBox(
                Modifier
                    .weight(splitFraction)
                    .heightIn(min = SplitPaneMath.MIN_MAP_HEIGHT)
                    .fillMaxWidth(),
                floatingControlsTopOffsetDp
            )
            SplitPaneDivider(
                onDelta = { delta ->
                    onSplitFractionChange(
                        SplitPaneMath.updateFraction(
                            currentFraction = splitFraction,
                            deltaPx = delta,
                            availableHeightPx = availableHeightPx,
                            minFraction = minFraction,
                            maxFraction = maxFraction
                        )
                    )
                },
                onReset = { onSplitFractionChange(SplitPaneMath.DEFAULT_SPLIT_FRACTION) },
                modifier = touchResetModifier
            )
            MapDetailLowerViewport(
                scrollable = true,
                hasZoomToolbar = hasZoomToolbar,
                isLandscape = isLandscape,
                zoomState = toolbarZoomState,
                zoomToolbarTouchModifier = touchResetModifier,
                lowerColumn = lowerColumn,
                scrubbingOverlay = scrubbingOverlay,
                modifier = Modifier
                    .weight(1f - splitFraction)
                    .fillMaxWidth(),
                lowerScrollState = lowerScrollState,
                onLowerScrollViewportPositioned = onLowerScrollViewportPositioned
            )
        }
    }
}
