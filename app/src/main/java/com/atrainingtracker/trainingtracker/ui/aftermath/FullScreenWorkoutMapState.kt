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

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.map.FullScreenScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.ResolvedFullscreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricUtils
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMarkerGroup
import com.atrainingtracker.trainingtracker.ui.map.groupColocatedWorkoutPhotos
import com.atrainingtracker.trainingtracker.ui.map.resolveAvailableScrubberMetrics
import com.atrainingtracker.trainingtracker.ui.map.resolveDefaultScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.resolveFullscreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.map.resolveOptionalTechnicalTrackTypes
import com.atrainingtracker.trainingtracker.ui.map.resolvePhotoInterpolationTrack
import com.atrainingtracker.trainingtracker.ui.map.resolveWorkoutPhotoLocations
import com.google.android.gms.maps.model.LatLng

internal const val FULLSCREEN_DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

internal data class FullScreenWorkoutMapState(
    val layerState: FullScreenLayerUiState,
    val scrubState: FullScreenScrubberState,
    val resolvedContent: ResolvedFullscreenWorkoutMapContent
)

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

internal data class FullScreenLayerUiState(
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

internal data class FullScreenScrubberState(
    val availableMetrics: List<FullScreenScrubberMetric>,
    val effectiveMetric: FullScreenScrubberMetric?,
    val onSelectMetric: (FullScreenScrubberMetric) -> Unit,
    val isCollapsed: Boolean,
    val onCollapsedChange: (Boolean) -> Unit,
    val effectiveSelectedDistance: Double?,
    val handleDistanceSelected: (Double?) -> Unit,
    val resolvedScrubPoint: PathPoint?,
    val scrubberDockHeightDp: Dp,
    val onDockHeightChanged: (Dp) -> Unit,
    val effectiveMapBottomPadding: Dp
)

@Composable
internal fun rememberFullScreenWorkoutMapState(
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    lapSegment: List<LatLng>,
    activeScrubPath: List<PathPoint>?,
    selectedDistance: Double?,
    activeScrubPoint: PathPoint?,
    onSelectedDistanceChange: ((Double?) -> Unit)?,
    tuningConfig: TuningConfig,
    initialShowLayersSheet: Boolean,
    initialScrubberCollapsed: Boolean,
    pauses: List<WorkoutPause>,
    showPauses: Boolean,
    onTogglePauses: (() -> Unit)?,
    initialSelectedPause: WorkoutPause?,
    photos: List<WorkoutPhotoEntry>,
    workoutStartTimeS: Long,
    workoutDurationSec: Long,
    showPhotos: Boolean,
    onTogglePhotos: (() -> Unit)?,
    initialSelectedPhotoGroup: WorkoutPhotoMarkerGroup?
): FullScreenWorkoutMapState {
    val layerState = rememberFullScreenLayerUiState(
        availableTrackTypes = availableTrackTypes,
        enabledTrackTypes = enabledTrackTypes,
        showTechnicalTracks = showTechnicalTracks,
        tracks = tracks,
        activeScrubPath = activeScrubPath,
        pauses = pauses,
        showPauses = showPauses,
        onTogglePauses = onTogglePauses,
        photos = photos,
        workoutStartTimeS = workoutStartTimeS,
        workoutDurationSec = workoutDurationSec,
        showPhotos = showPhotos,
        onTogglePhotos = onTogglePhotos,
        initialShowLayersSheet = initialShowLayersSheet,
        initialSelectedPause = initialSelectedPause,
        initialSelectedPhotoGroup = initialSelectedPhotoGroup
    )
    val scrubState = rememberFullScreenScrubberState(
        activeScrubPath = activeScrubPath,
        selectedDistance = selectedDistance,
        activeScrubPoint = activeScrubPoint,
        onSelectedDistanceChange = onSelectedDistanceChange,
        tuningConfig = tuningConfig,
        initialScrubberCollapsed = initialScrubberCollapsed
    )
    val resolvedContent = rememberFullScreenResolvedContent(
        tracks = tracks,
        segments = segments,
        routes = routes,
        markers = markers,
        lapSegment = lapSegment,
        enabledTrackTypes = enabledTrackTypes,
        showTechnicalTracks = showTechnicalTracks
    )
    return FullScreenWorkoutMapState(layerState, scrubState, resolvedContent)
}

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
        photos, tracks, activeScrubPath, workoutStartTimeS, workoutDurationSec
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
        optionalTechnicalTrackTypes, enabledTrackTypes, hasMappablePauses, showPauses, hasMappablePhotos, showPhotos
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
    val availableMetrics = remember(activeScrubPath, tuningConfig) {
        resolveAvailableScrubberMetrics(activeScrubPath, tuningConfig)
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
