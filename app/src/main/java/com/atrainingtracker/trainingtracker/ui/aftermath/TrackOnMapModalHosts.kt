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

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterSelectionDialog
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.CreateLapOnMapSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.MoveLapBoundaryOnMapSheet
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutShareBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun TrackOnMapModalHost(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    showMap: Boolean
) {
    val uiState = bundle.uiState
    val photoState = bundle.photoState
    val prefs = bundle.prefs
    val coroutineScope = bundle.coroutineScope
    if (uiState.dialogStates.showTabsConfigSheetState.value) {
        WorkoutDetailTabsConfigSheetHost(
            activeTabsConfig = prefs.activeTabsConfig,
            initialSelectedTabId = uiState.dialogStates.tabsConfigInitialTabIdState.value,
            onSaveTabsConfig = onSaveTabsConfig,
            preferenceManager = prefs.preferenceManager,
            coroutineScope = coroutineScope,
            onDismiss = {
                uiState.dialogStates.showTabsConfigSheetState.value = false
                uiState.dialogStates.tabsConfigInitialTabIdState.value = null
            }
        )
    }
    if (uiState.dialogStates.showFullscreenMapState.value && showMap && uiState.hasGpsTrack) {
        TrackOnMapFullscreenDialogHost(
            workoutData = workoutData, bundle = bundle, tracks = tracks,
            availableTrackTypes = availableTrackTypes, enabledTrackTypes = enabledTrackTypes,
            onToggleTrackType = onToggleTrackType, showTechnicalTracks = showTechnicalTracks,
            segments = segments, routes = routes, markers = markers,
            hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
            hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
            sessionRenderThemeOverride = bundle.sessionRenderThemeOverrideState.value
        )
    }
    photoState.activeSharePhoto?.let { sharePhoto ->
        WorkoutShareBottomSheet(
            workoutData = workoutData,
            onDismissRequest = { photoState.onSelectSharePhoto(null) },
            onSelectMapSnapshot = { photoState.onSelectSharePhoto(null) },
            initialPhotoUri = sharePhoto.uri,
            attachedPhotos = photoState.loadedPhotos.map { it.uri }
        )
    }
    if (uiState.dialogStates.showClusterSelectionDialogState.value) {
        TrackOnMapClusterSelectionDialogHost(uiState = uiState, coroutineScope = coroutineScope)
    }
    TrackOnMapLapSheetsHost(workoutData = workoutData, uiState = uiState, coroutineScope = coroutineScope)
}

@Composable
private fun TrackOnMapFullscreenDialogHost(
    workoutData: WorkoutData,
    bundle: TrackOnMapScreenBundle,
    tracks: List<MapTrack>,
    availableTrackTypes: Set<TrackType>,
    enabledTrackTypes: Set<TrackType>,
    onToggleTrackType: (TrackType) -> Unit,
    showTechnicalTracks: Boolean,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    markers: List<LocationMarker>,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?,
    hrZoneDistribution: ZoneDistributionData?,
    powerZoneDistribution: ZoneDistributionData?,
    sessionRenderThemeOverride: OfflineMapRenderTheme? = null
) {
    val uiState = bundle.uiState
    val pauseState = bundle.pauseState
    val photoState = bundle.photoState
    val prefs = bundle.prefs
    FullScreenWorkoutMapDialog(
        bSportType = workoutData.bSportType, tracks = tracks, availableTrackTypes = availableTrackTypes,
        enabledTrackTypes = enabledTrackTypes, onToggleTrackType = onToggleTrackType,
        showTechnicalTracks = showTechnicalTracks, segments = segments, routes = routes, markers = markers,
        lapSegment = uiState.lapSegment,
        onClose = {
            uiState.dialogStates.sharedScrubDistanceState.value =
                uiState.dialogStates.fullscreenScrubDistanceState.value
            uiState.dialogStates.showFullscreenMapState.value = false
        },
        sportTypeId = workoutData.sportId,
        renderThemeOverride = sessionRenderThemeOverride,
        activeScrubPath = uiState.activeScrubPath,
        selectedDistance = uiState.dialogStates.fullscreenScrubDistanceState.value,
        onSelectedDistanceChange = { uiState.dialogStates.fullscreenScrubDistanceState.value = it },
        minAltitudeOverride = workoutData.minAltitude, maxAltitudeOverride = workoutData.maxAltitude,
        hrZoneThresholds = hrZoneThresholds, powerZoneThresholds = powerZoneThresholds,
        hrZoneDistribution = hrZoneDistribution, powerZoneDistribution = powerZoneDistribution,
        tuningConfig = prefs.tuningConfig, pauses = pauseState.mappablePauses,
        showPauses = pauseState.showPausesLayer, onTogglePauses = pauseState.onTogglePausesLayer,
        photos = photoState.loadedPhotos, workoutStartTimeS = workoutData.startTimeS,
        workoutDurationSec = workoutData.totalTimeSec, showPhotos = photoState.showPhotosLayer,
        onTogglePhotos = photoState.onTogglePhotosLayer, onDeletePhoto = photoState.onDeletePhoto,
        onSharePhotoOverlay = { shared ->
            uiState.dialogStates.showFullscreenMapState.value = false
            photoState.onSelectSharePhoto(shared)
        }
    )
}

@Composable
private fun WorkoutDetailTabsConfigSheetHost(
    activeTabsConfig: List<WorkoutDetailTabConfig>,
    initialSelectedTabId: String?,
    onSaveTabsConfig: ((List<WorkoutDetailTabConfig>) -> Unit)?,
    preferenceManager: MyPreferenceManager,
    coroutineScope: CoroutineScope,
    onDismiss: () -> Unit
) {
    WorkoutDetailTabsConfigSheet(
        tabs = activeTabsConfig,
        initialSelectedTabId = initialSelectedTabId,
        onTabsChange = { updated ->
            val validated = WorkoutDetailTabConfig.validateConfigs(updated)
            if (onSaveTabsConfig != null) {
                onSaveTabsConfig(validated)
            } else {
                coroutineScope.launch { preferenceManager.setWorkoutDetailTabs(validated) }
            }
        },
        onResetDefaults = {
            if (onSaveTabsConfig != null) {
                onSaveTabsConfig(WorkoutDetailTabConfig.DEFAULT_TABS)
            } else {
                coroutineScope.launch { preferenceManager.resetWorkoutDetailTabs() }
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun TrackOnMapClusterSelectionDialogHost(
    uiState: TrackOnMapUiState,
    coroutineScope: CoroutineScope
) {
    val dialogs = uiState.dialogStates
    val targetWorkout = uiState.effectiveWorkoutData
    val clusterRepository = uiState.clusterRepository
    val canCreateNewCluster = clusterRepository.hasSpatialFingerprint(targetWorkout)
    WorkoutClusterSelectionDialog(
        title = stringResource(R.string.cluster_move_workout_title),
        candidates = dialogs.clusterCandidates,
        onSelect = { target ->
            dialogs.showClusterSelectionDialogState.value = false
            dialogs.clusterOverrideState.value = target.id to target.name
            coroutineScope.launch { clusterRepository.moveOrAssignWorkoutToCluster(targetWorkout, target.id) }
        },
        onDismiss = { dialogs.showClusterSelectionDialogState.value = false },
        sportNameResolver = { clusterRepository.getSportName(it) },
        bSportTypeResolver = { clusterRepository.getBSportType(it) },
        onCreateNew = if (canCreateNewCluster) {
            {
                dialogs.showClusterSelectionDialogState.value = false
                coroutineScope.launch {
                    val (newId, newName) = clusterRepository.createNewClusterFromWorkout(targetWorkout)
                    if (newId > 0L) dialogs.clusterOverrideState.value = newId to newName
                }
            }
        } else {
            null
        },
        onUnassign = if (targetWorkout.clusterId > 0) {
            {
                dialogs.showClusterSelectionDialogState.value = false
                dialogs.clusterOverrideState.value = -1L to null
                coroutineScope.launch { clusterRepository.unassignWorkoutFromCluster(targetWorkout.id) }
            }
        } else {
            null
        }
    )
}

@Composable
private fun TrackOnMapLapSheetsHost(
    workoutData: WorkoutData,
    uiState: TrackOnMapUiState,
    coroutineScope: CoroutineScope
) {
    val dialogs = uiState.dialogStates
    val repository = uiState.repository
    if (dialogs.showCreateLapSheetState.value) {
        CreateLapOnMapSheet(
            workoutId = workoutData.id, bSportType = workoutData.bSportType, sportTypeId = workoutData.sportId,
            initialSampleIndex = dialogs.candidateSplitIndexState.value, existingLaps = workoutData.laps,
            repository = repository, onDismiss = { dialogs.showCreateLapSheetState.value = false },
            onSplitConfirmed = { splitIndex ->
                coroutineScope.launch {
                    repository.splitLapAtSample(workoutData.id, splitIndex)
                    dialogs.showCreateLapSheetState.value = false
                }
            }
        )
    }
    if (dialogs.showMoveBoundarySheetState.value) {
        MoveLapBoundaryOnMapSheet(
            workoutId = workoutData.id, boundaryLapNr = dialogs.moveBoundaryLapNrState.longValue,
            bSportType = workoutData.bSportType, sportTypeId = workoutData.sportId, existingLaps = workoutData.laps,
            repository = repository, onDismiss = { dialogs.showMoveBoundarySheetState.value = false },
            onBoundaryMoved = { boundaryLapNr, newIndex ->
                coroutineScope.launch {
                    repository.moveLapBoundary(workoutData.id, boundaryLapNr, newIndex)
                    dialogs.showMoveBoundarySheetState.value = false
                }
            }
        )
    }
    dialogs.activeEditingLapState.value?.let { lap ->
        LapEditBottomSheet(
            workoutData = workoutData, initialLapNr = lap.lapNr,
            isPlayServiceAvailable = uiState.isPlayServiceAvailable,
            onDismissRequest = { dialogs.activeEditingLapState.value = null },
            onSaveLap = { lapNr, name, description ->
                coroutineScope.launch { repository.updateLapDetails(workoutData.id, lapNr, name, description) }
            },
            onMoveBoundaryClick = { boundaryLapNr ->
                dialogs.activeEditingLapState.value = null
                dialogs.moveBoundaryLapNrState.longValue = boundaryLapNr
                dialogs.showMoveBoundarySheetState.value = true
            },
            onDeleteLapClick = { boundaryLapNr ->
                coroutineScope.launch {
                    repository.deleteLap(workoutData.id, boundaryLapNr)
                    dialogs.activeEditingLapState.value = null
                }
            }
        )
    }
}
