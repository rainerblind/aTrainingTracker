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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.map.ATrainingTrackerMap
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.ResolvedFullscreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseCalloutCard
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMarkerGroup
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Full-screen edge-to-edge workout map modal (`REQ-MAP-069.1`, `REQ-MAP-069.2`, `REQ-MAP-069.3`).
 *
 * Hosted inside a separate edge-to-edge [Dialog] window so the underlying `WorkoutDetailTabbedContent`
 * retains its `HorizontalPager` tab/scroll state (`Rule 47`) and two Android `SurfaceView` map surfaces
 * never Z-fight. Always renders with Workout Details' base-map resolution (`TERRAIN` in light mode,
 * dark-styled `NORMAL` in dark/AMOLED mode) and spatial overlays, exposing a streamlined track-source
 * layers sheet strictly when optional technical tracks (`GPS`, `Google Fused`, `ATT Fused`) exist.
 */
@Composable
fun FullScreenWorkoutMapDialog(
    bSportType: BSportType,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    lapSegment: List<LatLng>,
    onClose: () -> Unit,
    sportTypeId: Long? = null,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    activeScrubPath: List<PathPoint>? = null,
    selectedDistance: Double? = null,
    activeScrubPoint: PathPoint? = null,
    onSelectedDistanceChange: ((Double?) -> Unit)? = null,
    minAltitudeOverride: Double? = null,
    maxAltitudeOverride: Double? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    hrZoneDistribution: ZoneDistributionData? = null,
    powerZoneDistribution: ZoneDistributionData? = null,
    tuningConfig: TuningConfig = TuningConfig(),
    initialScrubberCollapsed: Boolean = false,
    pauses: List<WorkoutPause> = emptyList(),
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    photos: List<WorkoutPhotoEntry> = emptyList(),
    workoutStartTimeS: Long = 0L,
    workoutDurationSec: Long = 0L,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null,
    onDeletePhoto: ((WorkoutPhotoEntry) -> Unit)? = null,
    onSharePhotoOverlay: ((WorkoutPhotoEntry) -> Unit)? = null,
    bottomOverlay: @Composable BoxScope.() -> Unit = {}
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        val isDark = MaterialTheme.colorScheme.surface.luminance() < FULLSCREEN_DARK_SURFACE_LUMINANCE_THRESHOLD
        LaunchedEffect(dialogView, isDark) {
            val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                WindowCompat.getInsetsController(dialogWindow, dialogView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
        }
        FullScreenWorkoutMapContent(
            bSportType = bSportType, tracks = tracks, availableTrackTypes = availableTrackTypes,
            enabledTrackTypes = enabledTrackTypes, onToggleTrackType = onToggleTrackType,
            showTechnicalTracks = showTechnicalTracks, segments = segments, routes = routes,
            markers = markers, lapSegment = lapSegment, onClose = onClose,
            sportTypeId = sportTypeId, renderThemeOverride = renderThemeOverride,
            activeScrubPath = activeScrubPath, selectedDistance = selectedDistance,
            activeScrubPoint = activeScrubPoint, onSelectedDistanceChange = onSelectedDistanceChange,
            minAltitudeOverride = minAltitudeOverride, maxAltitudeOverride = maxAltitudeOverride,
            hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
            hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
            tuningConfig = tuningConfig, initialScrubberCollapsed = initialScrubberCollapsed,
            pauses = pauses, showPauses = showPauses, onTogglePauses = onTogglePauses,
            photos = photos, workoutStartTimeS = workoutStartTimeS, workoutDurationSec = workoutDurationSec,
            showPhotos = showPhotos, onTogglePhotos = onTogglePhotos,
            onDeletePhoto = onDeletePhoto, onSharePhotoOverlay = onSharePhotoOverlay,
            bottomOverlay = bottomOverlay
        )
    }
}

/**
 * Pure full-screen workout map layout hosting the map canvas, floating Close (`X`) button,
 * conditional floating Layers button & [WorkoutMapLayersSheet] (shown strictly when optional
 * technical track sources are available), system Back handling, collapsible metric scrubber panel
 * (`REQ-MAP-070`), and optional [bottomOverlay] slot (`REQ-MAP-069`).
 */
@Composable
internal fun FullScreenWorkoutMapContent(
    bSportType: BSportType,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    lapSegment: List<LatLng>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    sportTypeId: Long? = null,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    activeScrubPath: List<PathPoint>? = null,
    selectedDistance: Double? = null,
    activeScrubPoint: PathPoint? = null,
    onSelectedDistanceChange: ((Double?) -> Unit)? = null,
    minAltitudeOverride: Double? = null,
    maxAltitudeOverride: Double? = null,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    hrZoneDistribution: ZoneDistributionData? = null,
    powerZoneDistribution: ZoneDistributionData? = null,
    tuningConfig: TuningConfig = TuningConfig(),
    initialShowLayersSheet: Boolean = false,
    initialScrubberCollapsed: Boolean = false,
    pauses: List<WorkoutPause> = emptyList(),
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    initialSelectedPause: WorkoutPause? = null,
    photos: List<WorkoutPhotoEntry> = emptyList(),
    workoutStartTimeS: Long = 0L,
    workoutDurationSec: Long = 0L,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null,
    onDeletePhoto: ((WorkoutPhotoEntry) -> Unit)? = null,
    onSharePhotoOverlay: ((WorkoutPhotoEntry) -> Unit)? = null,
    initialSelectedPhotoGroup: WorkoutPhotoMarkerGroup? = null,
    bottomOverlay: @Composable BoxScope.() -> Unit = {},
    mapSlot: (@Composable (
        modifier: Modifier,
        baseMapType: WorkoutBaseMapType,
        resolvedContent: ResolvedFullscreenWorkoutMapContent,
        mapContentBlock: MapContentScope.() -> Unit
    ) -> Unit)? = null
) {
    val state = rememberFullScreenWorkoutMapState(
        tracks, availableTrackTypes, enabledTrackTypes, showTechnicalTracks,
        segments, routes, markers, lapSegment,
        activeScrubPath, selectedDistance, activeScrubPoint, onSelectedDistanceChange,
        tuningConfig, initialShowLayersSheet, initialScrubberCollapsed,
        pauses, showPauses, onTogglePauses, initialSelectedPause,
        photos, workoutStartTimeS, workoutDurationSec, showPhotos, onTogglePhotos, initialSelectedPhotoGroup
    )
    FullScreenBackHandler(layerState = state.layerState, onClose = onClose)
    FullScreenWorkoutMapSurface(
        bSportType = bSportType, state = state, activeScrubPath = activeScrubPath,
        minAltitudeOverride = minAltitudeOverride, maxAltitudeOverride = maxAltitudeOverride,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        tuningConfig = tuningConfig, showPauses = showPauses, showPhotos = showPhotos,
        sportTypeId = sportTypeId, renderThemeOverride = renderThemeOverride,
        onClose = onClose, bottomOverlay = bottomOverlay, mapSlot = mapSlot, modifier = modifier
    )
    FullScreenModalOverlays(
        layerState = state.layerState, enabledTrackTypes = enabledTrackTypes,
        onToggleTrackType = onToggleTrackType, showPauses = showPauses,
        onTogglePauses = onTogglePauses, showPhotos = showPhotos,
        onTogglePhotos = onTogglePhotos, onDeletePhoto = onDeletePhoto,
        onSharePhotoOverlay = onSharePhotoOverlay
    )
}

@Composable
private fun FullScreenWorkoutMapSurface(
    bSportType: BSportType,
    state: FullScreenWorkoutMapState,
    activeScrubPath: List<PathPoint>?,
    minAltitudeOverride: Double?,
    maxAltitudeOverride: Double?,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    tuningConfig: TuningConfig,
    showPauses: Boolean,
    showPhotos: Boolean,
    sportTypeId: Long?,
    renderThemeOverride: OfflineMapRenderTheme?,
    onClose: () -> Unit,
    bottomOverlay: @Composable BoxScope.() -> Unit,
    mapSlot: (@Composable (
        modifier: Modifier,
        baseMapType: WorkoutBaseMapType,
        resolvedContent: ResolvedFullscreenWorkoutMapContent,
        mapContentBlock: MapContentScope.() -> Unit
    ) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val layerState = state.layerState
    val scrubState = state.scrubState
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .testTag(FullScreenWorkoutMapTestTags.ROOT)
    ) {
        FullScreenMapCanvasSlot(
            bSportType, state.resolvedContent, activeScrubPath, scrubState, showPauses, showPhotos,
            layerState, sportTypeId = sportTypeId, renderThemeOverride = renderThemeOverride, mapSlot = mapSlot
        )
        FullScreenCloseActionButton(onClose = onClose, modifier = Modifier.align(Alignment.TopStart).zIndex(1f))
        if (layerState.hasLayerOptions) {
            FullScreenLayersActionButton(
                hasActiveOverride = layerState.hasActiveOverride,
                onClick = { layerState.setShowLayersSheet(true) },
                modifier = Modifier.align(Alignment.TopEnd).zIndex(1f)
            )
        }
        FullScreenScrubberSection(
            bSportType, activeScrubPath, scrubState, state.resolvedContent.climbs,
            minAltitudeOverride, maxAltitudeOverride, hrZoneThresholds, powerZoneThresholds,
            hrZoneDistribution, powerZoneDistribution, tuningConfig,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(1f)
        )
        FullScreenPauseCalloutOverlay(
            selectedPause = if (showPauses) layerState.selectedPause else null,
            bottomPadding = scrubState.effectiveMapBottomPadding + 12.dp,
            onDismiss = { layerState.setSelectedPause(null) },
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(2f)
        )
        bottomOverlay()
    }
}

@Composable
private fun FullScreenModalOverlays(
    layerState: FullScreenLayerUiState,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showPauses: Boolean,
    onTogglePauses: (() -> Unit)?,
    showPhotos: Boolean,
    onTogglePhotos: (() -> Unit)?,
    onDeletePhoto: ((WorkoutPhotoEntry) -> Unit)?,
    onSharePhotoOverlay: ((WorkoutPhotoEntry) -> Unit)?
) {
    if (layerState.showLayersSheet && layerState.hasLayerOptions) {
        WorkoutMapLayersSheet(
            optionalTrackTypes = layerState.optionalTechnicalTrackTypes,
            enabledTrackTypes = enabledTrackTypes, onToggleTrackType = onToggleTrackType,
            hasMappablePauses = layerState.hasMappablePauses, showPauses = showPauses,
            onTogglePauses = onTogglePauses, hasMappablePhotos = layerState.hasMappablePhotos,
            showPhotos = showPhotos, onTogglePhotos = onTogglePhotos,
            onDismiss = { layerState.setShowLayersSheet(false) }
        )
    }
    val activePhotoGroup = if (showPhotos) layerState.selectedPhotoGroup else null
    if (activePhotoGroup != null) {
        WorkoutPhotoPreviewBottomSheet(
            photo = activePhotoGroup.primaryPhoto,
            photos = activePhotoGroup.photos,
            initialIndex = 0,
            onDismissRequest = { layerState.setSelectedPhotoGroup(null) },
            onDeletePhoto = { deleted ->
                layerState.setSelectedPhotoGroup(null)
                onDeletePhoto?.invoke(deleted)
            },
            onShareOverlay = { shared ->
                layerState.setSelectedPhotoGroup(null)
                onSharePhotoOverlay?.invoke(shared)
            }
        )
    }
}

@Composable
private fun FullScreenBackHandler(
    layerState: FullScreenLayerUiState,
    onClose: () -> Unit
) {
    BackHandler(enabled = true) {
        when {
            layerState.selectedPhotoGroup != null -> layerState.setSelectedPhotoGroup(null)
            layerState.showLayersSheet && layerState.hasLayerOptions -> layerState.setShowLayersSheet(false)
            layerState.selectedPause != null -> layerState.setSelectedPause(null)
            else -> onClose()
        }
    }
}

@Composable
private fun FullScreenMapCanvasSlot(
    bSportType: BSportType,
    resolvedContent: ResolvedFullscreenWorkoutMapContent,
    activeScrubPath: List<PathPoint>?,
    scrubState: FullScreenScrubberState,
    showPauses: Boolean,
    showPhotos: Boolean,
    layerState: FullScreenLayerUiState,
    sportTypeId: Long? = null,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    mapSlot: (@Composable (
        modifier: Modifier,
        baseMapType: WorkoutBaseMapType,
        resolvedContent: ResolvedFullscreenWorkoutMapContent,
        mapContentBlock: MapContentScope.() -> Unit
    ) -> Unit)?
) {
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < FULLSCREEN_DARK_SURFACE_LUMINANCE_THRESHOLD
    val effectiveBaseMapType = WorkoutBaseMapType.defaultForTheme(isDarkTheme)
    val mapContentBlock: MapContentScope.() -> Unit = {
        renderFullScreenMapLayers(resolvedContent, showPauses, showPhotos, layerState)
    }
    if (mapSlot != null) {
        mapSlot(Modifier.fillMaxSize(), effectiveBaseMapType, resolvedContent, mapContentBlock)
    } else {
        val noLocation = remember { MutableStateFlow<LatLng?>(null) }
        ATrainingTrackerMap(
            zoomFocus = MapZoomFocus.FIT_PRIMARY,
            bSportType = bSportType,
            sportTypeId = sportTypeId,
            currentLocationFlow = noLocation,
            selectedDistance = scrubState.effectiveSelectedDistance,
            activeScrubPath = activeScrubPath,
            activeScrubPoint = scrubState.resolvedScrubPoint,
            renderThemeOverride = renderThemeOverride,
            contentPadding = PaddingValues(bottom = scrubState.effectiveMapBottomPadding),
            onMapClick = {
                if (layerState.selectedPause != null) layerState.setSelectedPause(null)
            },
            modifier = Modifier.fillMaxSize(),
            content = mapContentBlock
        )
    }
}

private fun MapContentScope.renderFullScreenMapLayers(
    resolvedContent: ResolvedFullscreenWorkoutMapContent,
    showPauses: Boolean,
    showPhotos: Boolean,
    layerState: FullScreenLayerUiState
) {
    if (resolvedContent.tracks.isNotEmpty()) tracks(resolvedContent.tracks)
    if (resolvedContent.segments.isNotEmpty()) contextualPaths(resolvedContent.segments)
    if (resolvedContent.routes.isNotEmpty()) contextualPaths(resolvedContent.routes)
    if (resolvedContent.markers.isNotEmpty()) markers(resolvedContent.markers)
    if (resolvedContent.lapHighlight.isNotEmpty()) lapHighlight(resolvedContent.lapHighlight)
    if (showPauses && layerState.mappablePauses.isNotEmpty()) {
        workoutPauses(
            pauses = layerState.mappablePauses,
            selectedPauseId = layerState.selectedPause?.id,
            onPauseClick = { clicked ->
                val next = if (layerState.selectedPause?.id == clicked.id) null else clicked
                layerState.setSelectedPause(next)
            }
        )
    }
    if (showPhotos && layerState.photoGroups.isNotEmpty()) {
        workoutPhotos(
            photoGroups = layerState.photoGroups,
            onPhotoGroupClick = { clickedGroup ->
                layerState.setSelectedPause(null)
                layerState.setSelectedPhotoGroup(clickedGroup)
            }
        )
    }
}

@Composable
private fun FullScreenCloseActionButton(
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.statusBarsPadding().padding(top = 16.dp, start = 16.dp)) {
        Surface(
            onClick = onClose,
            modifier = Modifier.size(44.dp).testTag(FullScreenWorkoutMapTestTags.CLOSE_BUTTON),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.workout_map_close_fullscreen),
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun FullScreenLayersActionButton(
    hasActiveOverride: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.statusBarsPadding().padding(top = 16.dp, end = 16.dp)) {
        Surface(
            onClick = onClick,
            modifier = Modifier.size(44.dp).testTag(FullScreenWorkoutMapTestTags.LAYERS_BUTTON),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = stringResource(R.string.track_layers),
                    modifier = Modifier.size(22.dp),
                    tint = if (hasActiveOverride) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

@Composable
private fun FullScreenScrubberSection(
    bSportType: BSportType,
    activeScrubPath: List<PathPoint>?,
    scrubState: FullScreenScrubberState,
    climbs: List<Climb>,
    minAltitudeOverride: Double?,
    maxAltitudeOverride: Double?,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    tuningConfig: TuningConfig,
    modifier: Modifier = Modifier
) {
    val metric = scrubState.effectiveMetric ?: return
    if (activeScrubPath == null) return
    FullScreenWorkoutMapScrubberPanel(
        path = activeScrubPath, bSportType = bSportType, availableMetrics = scrubState.availableMetrics,
        selectedMetric = metric, onSelectMetric = scrubState.onSelectMetric,
        isCollapsed = scrubState.isCollapsed, onCollapsedChange = scrubState.onCollapsedChange,
        selectedDistance = scrubState.effectiveSelectedDistance, activeScrubPoint = scrubState.resolvedScrubPoint,
        onDistanceSelected = scrubState.handleDistanceSelected, minAltitudeOverride = minAltitudeOverride,
        maxAltitudeOverride = maxAltitudeOverride, climbs = climbs,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        tuningConfig = tuningConfig, onDockHeightChanged = scrubState.onDockHeightChanged,
        modifier = modifier
    )
}

@Composable
private fun FullScreenPauseCalloutOverlay(
    selectedPause: WorkoutPause?,
    bottomPadding: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selectedPause == null) return
    WorkoutPauseCalloutCard(
        pause = selectedPause,
        onDismiss = onDismiss,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomPadding)
    )
}

@Preview(name = "FullScreen Workout Map Light", showBackground = true)
@Preview(name = "FullScreen Workout Map Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FullScreenWorkoutMapContentPreview() {
    ATrainingTrackerTheme {
        FullScreenWorkoutMapContent(
            bSportType = BSportType.BIKE,
            tracks = emptyList(),
            availableTrackTypes = setOf(TrackType.BEST, TrackType.GPS, TrackType.FUSED, TrackType.ATT_FUSED),
            enabledTrackTypes = setOf(TrackType.BEST),
            onToggleTrackType = {},
            showTechnicalTracks = true,
            segments = emptyList(),
            routes = emptyList(),
            markers = emptyList(),
            lapSegment = emptyList(),
            onClose = {}
        )
    }
}
