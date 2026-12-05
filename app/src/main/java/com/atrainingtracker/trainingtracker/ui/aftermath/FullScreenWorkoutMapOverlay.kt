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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.ATrainingTrackerMap
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.FullScreenScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.ResolvedFullscreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseCalloutCard
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPauseMapTestTags
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapTestTags
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMarkerGroup
import com.atrainingtracker.trainingtracker.ui.map.groupColocatedWorkoutPhotos
import com.atrainingtracker.trainingtracker.ui.map.resolveAvailableScrubberMetrics
import com.atrainingtracker.trainingtracker.ui.map.resolveDefaultScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.resolveFullscreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.map.resolveOptionalTechnicalTrackTypes
import com.atrainingtracker.trainingtracker.ui.map.resolvePhotoInterpolationTrack
import com.atrainingtracker.trainingtracker.ui.map.resolveWorkoutPhotoLocations
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Deterministic semantics test tags for full-screen workout map mode and its optional technical
 * track-source layers sheet (`REQ-MAP-069`).
 */
internal object FullScreenWorkoutMapTestTags {
    const val ROOT = "fullscreen_workout_map_root"
    const val CLOSE_BUTTON = "fullscreen_workout_map_close_button"
    const val LAYERS_BUTTON = "fullscreen_workout_map_layers_button"
    const val LAYERS_SHEET = "fullscreen_workout_map_layers_sheet"
    fun technicalTrackRow(type: TrackType): String = "fullscreen_map_tech_track_${type.name}"
}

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
        // Inherit host MaterialTheme CompositionLocals (including AMOLED/dark surface tokens)
        // directly without re-wrapping ATrainingTrackerTheme, and sync system-bar icon contrast
        // strictly on the Dialog's own window.
        val dialogView = LocalView.current
        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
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
    val layerState = rememberFullScreenLayerUiState(
        availableTrackTypes, enabledTrackTypes, showTechnicalTracks, tracks, activeScrubPath,
        pauses, showPauses, onTogglePauses, photos, workoutStartTimeS, workoutDurationSec,
        showPhotos, onTogglePhotos, initialShowLayersSheet, initialSelectedPause, initialSelectedPhotoGroup
    )
    val scrubState = rememberFullScreenScrubberState(
        activeScrubPath, selectedDistance, activeScrubPoint,
        onSelectedDistanceChange, tuningConfig, initialScrubberCollapsed
    )
    val resolvedContent = rememberFullScreenResolvedContent(
        tracks, segments, routes, markers, lapSegment, enabledTrackTypes, showTechnicalTracks
    )
    FullScreenBackHandler(layerState = layerState, onClose = onClose)
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .testTag(FullScreenWorkoutMapTestTags.ROOT)
    ) {
        FullScreenMapCanvasSlot(
            bSportType, resolvedContent, activeScrubPath, scrubState, showPauses, showPhotos,
            layerState, sportTypeId = sportTypeId, renderThemeOverride = renderThemeOverride,
            mapSlot = mapSlot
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
            bSportType, activeScrubPath, scrubState, resolvedContent.climbs,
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
    FullScreenModalOverlays(
        layerState = layerState, enabledTrackTypes = enabledTrackTypes,
        onToggleTrackType = onToggleTrackType, showPauses = showPauses,
        onTogglePauses = onTogglePauses, showPhotos = showPhotos,
        onTogglePhotos = onTogglePhotos, onDeletePhoto = onDeletePhoto,
        onSharePhotoOverlay = onSharePhotoOverlay
    )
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

private data class FullScreenLayerUiState(
    val optionalTechnicalTrackTypes: List<TrackType>,
    val mappablePauses: List<WorkoutPause>,
    val hasMappablePauses: Boolean,
    val photoGroups: List<WorkoutPhotoMarkerGroup>,
    val hasMappablePhotos: Boolean,
    val hasLayerOptions: Boolean,
    val showLayersSheet: Boolean,
    val setShowLayersSheet: (Boolean) -> Unit,
    val selectedPause: WorkoutPause?,
    val setSelectedPause: (WorkoutPause?) -> Unit,
    val selectedPhotoGroup: WorkoutPhotoMarkerGroup?,
    val setSelectedPhotoGroup: (WorkoutPhotoMarkerGroup?) -> Unit,
    val hasActiveOverride: Boolean
)

@Composable
private fun rememberFullScreenLayerUiState(
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    showTechnicalTracks: Boolean,
    tracks: List<MapTrack>,
    activeScrubPath: List<PathPoint>?,
    pauses: List<WorkoutPause>,
    showPauses: Boolean,
    onTogglePauses: (() -> Unit)?,
    photos: List<WorkoutPhotoEntry>,
    workoutStartTimeS: Long,
    workoutDurationSec: Long,
    showPhotos: Boolean,
    onTogglePhotos: (() -> Unit)?,
    initialShowLayersSheet: Boolean,
    initialSelectedPause: WorkoutPause?,
    initialSelectedPhotoGroup: WorkoutPhotoMarkerGroup?
): FullScreenLayerUiState {
    val optionalTechnicalTrackTypes = remember(availableTrackTypes, showTechnicalTracks) {
        resolveOptionalTechnicalTrackTypes(availableTrackTypes, showTechnicalTracks)
    }
    val mappablePauses = remember(pauses) { pauses.filter { it.hasValidLocation } }
    val hasMappablePauses = mappablePauses.isNotEmpty() && onTogglePauses != null
    val photoGroups = rememberResolvedPhotoGroups(
        photos = photos,
        tracks = tracks,
        activeScrubPath = activeScrubPath,
        workoutStartTimeS = workoutStartTimeS,
        workoutDurationSec = workoutDurationSec
    )
    val hasMappablePhotos = photoGroups.isNotEmpty() && onTogglePhotos != null
    val hasLayerOptions = optionalTechnicalTrackTypes.isNotEmpty() || hasMappablePauses || hasMappablePhotos
    var showLayersSheet by rememberSaveable { mutableStateOf(initialShowLayersSheet && hasLayerOptions) }
    LaunchedEffect(hasLayerOptions) { if (!hasLayerOptions && showLayersSheet) showLayersSheet = false }
    var selectedPause by remember { mutableStateOf(initialSelectedPause) }
    LaunchedEffect(showPauses, mappablePauses) { if (!showPauses || mappablePauses.isEmpty()) selectedPause = null }
    var selectedPhotoGroup by remember { mutableStateOf(initialSelectedPhotoGroup) }
    LaunchedEffect(showPhotos, photoGroups) { if (!showPhotos || photoGroups.isEmpty()) selectedPhotoGroup = null }
    val hasActiveOverride = computeHasActiveLayerOverride(
        optionalTechnicalTrackTypes = optionalTechnicalTrackTypes,
        enabledTrackTypes = enabledTrackTypes,
        hasMappablePauses = hasMappablePauses,
        showPauses = showPauses,
        hasMappablePhotos = hasMappablePhotos,
        showPhotos = showPhotos
    )
    return FullScreenLayerUiState(
        optionalTechnicalTrackTypes = optionalTechnicalTrackTypes,
        mappablePauses = mappablePauses,
        hasMappablePauses = hasMappablePauses,
        photoGroups = photoGroups,
        hasMappablePhotos = hasMappablePhotos,
        hasLayerOptions = hasLayerOptions,
        showLayersSheet = showLayersSheet,
        setShowLayersSheet = { showLayersSheet = it },
        selectedPause = selectedPause,
        setSelectedPause = { selectedPause = it },
        selectedPhotoGroup = selectedPhotoGroup,
        setSelectedPhotoGroup = { selectedPhotoGroup = it },
        hasActiveOverride = hasActiveOverride
    )
}

@Composable
private fun rememberResolvedPhotoGroups(
    photos: List<WorkoutPhotoEntry>,
    tracks: List<MapTrack>,
    activeScrubPath: List<PathPoint>?,
    workoutStartTimeS: Long,
    workoutDurationSec: Long
): List<WorkoutPhotoMarkerGroup> = remember(photos, tracks, activeScrubPath, workoutStartTimeS, workoutDurationSec) {
    val interpolationTrack = resolvePhotoInterpolationTrack(tracks, activeScrubPath)
    val resolved = resolveWorkoutPhotoLocations(
        photos = photos,
        trackPoints = interpolationTrack,
        workoutStartTimeS = workoutStartTimeS,
        workoutDurationSec = workoutDurationSec
    )
    groupColocatedWorkoutPhotos(resolved)
}

private fun computeHasActiveLayerOverride(
    optionalTechnicalTrackTypes: List<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    hasMappablePauses: Boolean,
    showPauses: Boolean,
    hasMappablePhotos: Boolean,
    showPhotos: Boolean
): Boolean {
    val hasTechOverride = optionalTechnicalTrackTypes.any { it in enabledTrackTypes }
    val hasPauseOverride = hasMappablePauses && !showPauses
    val hasPhotoOverride = hasMappablePhotos && !showPhotos
    return hasTechOverride || hasPauseOverride || hasPhotoOverride
}

private data class FullScreenScrubberState(
    val availableMetrics: List<FullScreenScrubberMetric>,
    val effectiveMetric: FullScreenScrubberMetric?,
    val onSelectMetric: (FullScreenScrubberMetric) -> Unit,
    val isCollapsed: Boolean,
    val onCollapsedChange: (Boolean) -> Unit,
    val effectiveSelectedDistance: Double?,
    val handleDistanceSelected: (Double?) -> Unit,
    val resolvedScrubPoint: PathPoint?,
    val scrubberDockHeightDp: androidx.compose.ui.unit.Dp,
    val onDockHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit,
    val effectiveMapBottomPadding: androidx.compose.ui.unit.Dp
)

@Composable
private fun rememberFullScreenScrubberState(
    activeScrubPath: List<PathPoint>?,
    selectedDistance: Double?,
    activeScrubPoint: PathPoint?,
    onSelectedDistanceChange: ((Double?) -> Unit)?,
    tuningConfig: TuningConfig,
    initialScrubberCollapsed: Boolean
): FullScreenScrubberState {
    var localSelectedDistance by rememberSaveable { mutableStateOf(selectedDistance) }
    LaunchedEffect(selectedDistance) {
        if (onSelectedDistanceChange == null) localSelectedDistance = selectedDistance
    }
    val effectiveSelectedDistance = if (onSelectedDistanceChange != null) selectedDistance else localSelectedDistance
    val availableMetrics = remember(activeScrubPath, tuningConfig.enableCriticalPowerModel) {
        resolveAvailableScrubberMetrics(activeScrubPath, tuningConfig.enableCriticalPowerModel)
    }
    var userSelectedMetric by rememberSaveable { mutableStateOf<FullScreenScrubberMetric?>(null) }
    val effectiveMetric = remember(userSelectedMetric, availableMetrics) {
        userSelectedMetric?.takeIf { it in availableMetrics } ?: resolveDefaultScrubberMetric(availableMetrics)
    }
    var isCollapsed by rememberSaveable { mutableStateOf(initialScrubberCollapsed) }
    var scrubberDockHeightDp by remember { mutableStateOf(0.dp) }
    val resolvedScrubPoint = remember(activeScrubPoint, effectiveSelectedDistance, activeScrubPath) {
        resolveScrubPoint(activeScrubPoint, selectedDistance, effectiveSelectedDistance, activeScrubPath)
    }
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveMapBottomPadding = if (availableMetrics.isNotEmpty()) {
        navBarBottomPadding + scrubberDockHeightDp
    } else {
        navBarBottomPadding
    }
    return FullScreenScrubberState(
        availableMetrics = availableMetrics,
        effectiveMetric = effectiveMetric,
        onSelectMetric = { userSelectedMetric = it },
        isCollapsed = isCollapsed,
        onCollapsedChange = { isCollapsed = it },
        effectiveSelectedDistance = effectiveSelectedDistance,
        handleDistanceSelected = onSelectedDistanceChange ?: { localSelectedDistance = it },
        resolvedScrubPoint = resolvedScrubPoint,
        scrubberDockHeightDp = scrubberDockHeightDp,
        onDockHeightChanged = { if (it != scrubberDockHeightDp) scrubberDockHeightDp = it },
        effectiveMapBottomPadding = effectiveMapBottomPadding
    )
}

private fun resolveScrubPoint(
    activeScrubPoint: PathPoint?,
    selectedDistance: Double?,
    effectiveSelectedDistance: Double?,
    activeScrubPath: List<PathPoint>?
): PathPoint? = when {
    activeScrubPoint != null && effectiveSelectedDistance == selectedDistance -> activeScrubPoint
    effectiveSelectedDistance != null && !activeScrubPath.isNullOrEmpty() -> TelemetryMetricUtils.findNearestPoint(
        points = activeScrubPath, targetValue = effectiveSelectedDistance, isTimeDomain = false
    )
    else -> null
}

@Composable
private fun rememberFullScreenResolvedContent(
    tracks: List<MapTrack>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    lapSegment: List<LatLng>,
    enabledTrackTypes: Set<TrackType>,
    showTechnicalTracks: Boolean
): ResolvedFullscreenWorkoutMapContent {
    val lapStartMarkerTitle = stringResource(R.string.marker_lap_start)
    val lapEndMarkerTitle = stringResource(R.string.marker_lap_end)
    return remember(
        tracks, segments, routes, markers, lapSegment,
        lapStartMarkerTitle, lapEndMarkerTitle, enabledTrackTypes, showTechnicalTracks
    ) {
        resolveFullscreenWorkoutMapContent(
            tracks = tracks, segments = segments, routes = routes, markers = markers,
            lapSegment = lapSegment, lapStartMarkerTitle = lapStartMarkerTitle,
            lapEndMarkerTitle = lapEndMarkerTitle, enabledTrackTypes = enabledTrackTypes,
            showTechnicalTracks = showTechnicalTracks
        )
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
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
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
    climbs: List<com.atrainingtracker.trainingtracker.climbs.Climb>,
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
    bottomPadding: androidx.compose.ui.unit.Dp,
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

/**
 * Streamlined modal bottom sheet toggling available technical track sources, Workout Detail
 * pause markers, and Full-Screen Workout map photo thumbnail markers
 * (`REQ-MAP-069.3`, `REQ-WKO-042.4`, `REQ-MAP-079.1`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutMapLayersSheet(
    optionalTrackTypes: List<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    onDismiss: () -> Unit,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    hasMappablePhotos: Boolean = false,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null
) {
    AppModalBottomSheet(
        title = stringResource(R.string.track_layers),
        icon = Icons.Default.Layers,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        scrollable = true,
        modifier = Modifier.testTag(FullScreenWorkoutMapTestTags.LAYERS_SHEET)
    ) {
        WorkoutMapLayersSheetBody(
            optionalTrackTypes = optionalTrackTypes,
            enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType,
            hasMappablePauses = hasMappablePauses,
            showPauses = showPauses,
            onTogglePauses = onTogglePauses,
            hasMappablePhotos = hasMappablePhotos,
            showPhotos = showPhotos,
            onTogglePhotos = onTogglePhotos
        )
    }
}

/**
 * Content column of [WorkoutMapLayersSheet], factored cleanly for both [AppModalBottomSheet] and
 * Light/Dark Compose preview inspection.
 */
@Composable
internal fun WorkoutMapLayersSheetBody(
    optionalTrackTypes: List<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    modifier: Modifier = Modifier,
    hasMappablePauses: Boolean = false,
    showPauses: Boolean = true,
    onTogglePauses: (() -> Unit)? = null,
    hasMappablePhotos: Boolean = false,
    showPhotos: Boolean = true,
    onTogglePhotos: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasMappablePhotos && onTogglePhotos != null) {
            WorkoutMapPhotoLayerToggleRow(
                checked = showPhotos,
                onToggle = onTogglePhotos
            )
        }
        if (hasMappablePauses && onTogglePauses != null) {
            WorkoutMapPauseLayerToggleRow(
                checked = showPauses,
                onToggle = onTogglePauses
            )
        }
        optionalTrackTypes.forEach { trackType ->
            WorkoutMapLayerToggleRow(
                label = getTechnicalTrackTypeLabel(trackType),
                swatchColor = trackType.color,
                checked = trackType in enabledTrackTypes,
                onToggle = { onToggleTrackType(trackType) },
                testTag = FullScreenWorkoutMapTestTags.technicalTrackRow(trackType)
            )
        }
    }
}

@Composable
private fun WorkoutMapPhotoLayerToggleRow(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.PhotoCamera,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.workout_map_layer_photos),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun WorkoutMapPauseLayerToggleRow(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(WorkoutPauseMapTestTags.FULLSCREEN_LAYER_ROW),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.PauseCircleOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.workout_map_layer_pauses),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun WorkoutMapLayerToggleRow(
    label: String,
    swatchColor: Color,
    checked: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(12.dp),
            color = swatchColor,
            shape = RoundedCornerShape(2.dp)
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Checkbox(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun getTechnicalTrackTypeLabel(type: TrackType): String = when (type) {
    TrackType.BEST -> stringResource(R.string.track_type_best)
    TrackType.GPS -> stringResource(R.string.track_type_gps)
    TrackType.FUSED -> stringResource(R.string.track_type_fused)
    TrackType.ATT_FUSED -> stringResource(R.string.track_type_att_fused)
}

@Preview(name = "Layers Sheet Light", showBackground = true)
@Preview(name = "Layers Sheet Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WorkoutMapLayersSheetBodyPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            WorkoutMapLayersSheetBody(
                optionalTrackTypes = listOf(TrackType.GPS, TrackType.FUSED, TrackType.ATT_FUSED),
                enabledTrackTypes = setOf(TrackType.BEST, TrackType.GPS),
                onToggleTrackType = {},
                hasMappablePauses = true,
                showPauses = true,
                onTogglePauses = {},
                hasMappablePhotos = true,
                showPhotos = true,
                onTogglePhotos = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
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
