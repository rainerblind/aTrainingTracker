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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.atrainingtracker.trainingtracker.ui.map.LocalSingleSourceNames
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.toWorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModelFactory
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutList
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutListActions
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesViewModel
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.map.toMapTrack

/**
 * Top-level Composable for Workout Clusters tabbed list, detail heatmap, and management (REQ-UI-159).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutClustersScreen(
    viewModel: WorkoutClustersViewModel = viewModel(),
    summariesViewModel: WorkoutSummariesViewModel = viewModel(),
    trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(),
    initialClusterId: Long? = null,
    isPushed: Boolean = false,
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null,
    onBackToNav: (() -> Unit)? = null,
    onNavigateToAdvancedSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        summariesViewModel.loadWorkoutsIfNeeded()
    }

    val selectedCluster by viewModel.selectedCluster.collectAsState()
    val allClusters by viewModel.allClusters.collectAsStateWithLifecycle()
    val currentClusterWorkouts by viewModel.clusterWorkouts.collectAsStateWithLifecycle()
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    var viewingWorkoutsForCluster by remember { mutableStateOf<WorkoutCluster?>(null) }
    var inspectedWorkout by remember { mutableStateOf<WorkoutData?>(null) }
    var editedWorkoutId by rememberSaveable { mutableStateOf<Long?>(null) }
    var autoShareSnapshotOnOpen by remember { mutableStateOf(false) }
    var initialDetailSection by rememberSaveable { mutableStateOf<WorkoutDetailSectionType?>(null) }

    val allWorkouts by summariesViewModel.workouts.collectAsStateWithLifecycle()

    LaunchedEffect(allWorkouts, currentClusterWorkouts, inspectedWorkout?.id) {
        val currentId = inspectedWorkout?.id ?: return@LaunchedEffect
        val updated = currentClusterWorkouts.find { it.id == currentId }
            ?: allWorkouts.find { it.id == currentId }
        if (updated != null && updated != inspectedWorkout) {
            inspectedWorkout = updated
        }
    }

    LaunchedEffect(allClusters, viewingWorkoutsForCluster?.id) {
        val activeId = viewingWorkoutsForCluster?.id ?: return@LaunchedEffect
        val updated = allClusters.find { it.id == activeId }
        if (updated == null) {
            viewingWorkoutsForCluster = null
        } else if (updated != viewingWorkoutsForCluster) {
            viewingWorkoutsForCluster = updated
        }
    }

    var isAdding by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState { 5 }
    val allListState = rememberLazyListState()
    val bikeListState = rememberLazyListState()
    val runListState = rememberLazyListState()
    val otherListState = rememberLazyListState()
    val unclusteredListState = rememberLazyListState()

    var clusterToDelete by remember { mutableStateOf<WorkoutCluster?>(null) }

    val targetClusterId = remember(initialClusterId) { initialClusterId?.takeIf { it > 0 } }
    LaunchedEffect(targetClusterId) {
        if (targetClusterId != null) {
            viewModel.selectClusterById(targetClusterId)
        }
    }

    when {
        isAdding -> {
            BackHandler { isAdding = false }
            ManualClusterScreen(
                viewModel = viewModel,
                onBack = { isAdding = false }
            )
        }
        inspectedWorkout != null -> {
            val workout = inspectedWorkout!!
            var workoutToCluster by remember { mutableStateOf<WorkoutData?>(null) }

            val aftermathUIState by trackOnMapViewModel.uiState.collectAsStateWithLifecycle()
            val enabledTrackTypes by trackOnMapViewModel.enabledTrackTypes.collectAsStateWithLifecycle()

            LaunchedEffect(workout.id) {
                viewModel.selectWorkoutForPeek(workout.id)
                trackOnMapViewModel.loadAftermathData(workout)
            }

            BackHandler {
                viewModel.clearPeekSelection()
                inspectedWorkout = null
                autoShareSnapshotOnOpen = false
                initialDetailSection = null
            }

            val initialTrack = remember(workout) { workout.toMapTrack() }

            CompositionLocalProvider(LocalSingleSourceNames provides aftermathUIState.singleSourceNames) {
            TrackOnMapScreen(
                workoutData = workout,
                tracks = aftermathUIState.tracks.ifEmpty { listOf(initialTrack) },
                availableTrackTypes = aftermathUIState.availableTrackTypes,
                segments = aftermathUIState.segments,
                routes = aftermathUIState.routes,
                markers = aftermathUIState.markers,
                climbs = aftermathUIState.climbs,
                knownLocations = aftermathUIState.knownLocations,
                enabledTrackTypes = enabledTrackTypes,
                onToggleTrackType = { trackOnMapViewModel.toggleTrackTypeEnabled(it) },
                showTechnicalTracks = true,
                initialAutoShareSnapshot = autoShareSnapshotOnOpen,
                onSnapshotComplete = {
                    if (autoShareSnapshotOnOpen) {
                        viewModel.clearPeekSelection()
                        inspectedWorkout = null
                        autoShareSnapshotOnOpen = false
                        initialDetailSection = null
                    }
                },
                onClusterClick = { clusterId ->
                    viewModel.selectClusterById(clusterId)
                    inspectedWorkout = null
                    initialDetailSection = null
                },
                onChangeCluster = { workoutToCluster = workout },
                onEditWorkout = { id -> editedWorkoutId = id },
                hrZoneDistribution = aftermathUIState.hrZoneDistribution,
                powerZoneDistribution = aftermathUIState.powerZoneDistribution,
                gradeZoneDistribution = aftermathUIState.gradeZoneDistribution,
                workoutMmpSnapshot = aftermathUIState.workoutMmpSnapshot,
                athleteWeightKg = aftermathUIState.athleteWeightKg,
                onToggleExcludeFromPrs = trackOnMapViewModel::toggleExcludeFromPrs,
                onDismissSoftPowerAnomaly = trackOnMapViewModel::dismissSoftPowerAnomaly,
                hrZoneThresholds = aftermathUIState.hrThresholds,
                powerZoneThresholds = aftermathUIState.powerThresholds,
                recentSessions = aftermathUIState.recentSessions,
                isSmoothedStream = aftermathUIState.isSmoothedHrvStream,
                onUpdateFtp = { trackOnMapViewModel.updateFtp(it) },
                onUpdatePowerThresholds = { ftp, lt1 -> trackOnMapViewModel.updateFtp(ftp, lt1PowerWatts = lt1) },
                onUpdateHrZones = { t1, t2 -> trackOnMapViewModel.updateHrZones(t1, t2) },
                telemetryPath = aftermathUIState.telemetryPath,
                hrvTelemetryPath = aftermathUIState.hrvTelemetryPath,
                hrvDurabilityResult = aftermathUIState.hrvDurabilityResult,
                multiSensorOverlays = aftermathUIState.multiSensorOverlays,
                activityCarriageTimeline = aftermathUIState.activityCarriageTimeline,
                initialSection = initialDetailSection,
                isAftermathLoading = aftermathUIState.isLoading
            )
            }

            if (workoutToCluster != null) {
                val targetWorkout = workoutToCluster!!
                val candidates by produceState<List<Pair<WorkoutCluster, Double>>?>(
                    initialValue = null,
                    key1 = targetWorkout
                ) {
                    value = viewModel.loadCandidateClustersForWorkout(targetWorkout)
                }
                WorkoutClusterSelectionDialog(
                    title = stringResource(R.string.cluster_move_workout_title),
                    candidates = candidates.orEmpty(),
                    isLoadingCandidates = candidates == null,
                    onSelect = { target ->
                        viewModel.moveWorkout(targetWorkout, target.id)
                        workoutToCluster = null
                        inspectedWorkout = null
                        viewModel.clearPeekSelection()
                    },
                    onDismiss = { workoutToCluster = null },
                    sportNameResolver = { sportMetadataById[it]?.sportName.orEmpty() },
                    bSportTypeResolver = { sportMetadataById[it]?.bSportType ?: BSportType.UNKNOWN },
                    onCreateNew = if (targetWorkout.startLatLng != null && targetWorkout.endLatLng != null) {
                        {
                            viewModel.createNewClusterFromWorkout(targetWorkout)
                            workoutToCluster = null
                            inspectedWorkout = null
                            viewModel.clearPeekSelection()
                        }
                    } else null,
                    onUnassign = if (targetWorkout.clusterId > 0) {
                        {
                            viewModel.unassignWorkout(targetWorkout)
                            workoutToCluster = null
                            inspectedWorkout = null
                            viewModel.clearPeekSelection()
                        }
                    } else null
                )
            }
        }
        viewingWorkoutsForCluster != null -> {
            val cluster = viewingWorkoutsForCluster!!
            val isCompactView by summariesViewModel.isCompactView.collectAsStateWithLifecycle()
            val workoutCardPreferences by summariesViewModel.workoutCardPreferences.collectAsStateWithLifecycle()
            val workoutSectionsOrder by summariesViewModel.workoutSectionsOrder.collectAsStateWithLifecycle()
            val sortOrder by summariesViewModel.sortOrder.collectAsStateWithLifecycle()

            BackHandler { viewingWorkoutsForCluster = null }

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(cluster.name) },
                        navigationIcon = {
                            IconButton(onClick = { viewingWorkoutsForCluster = null }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                        },
                        actions = {
                            WorkoutListActions(
                                isCompactView = isCompactView,
                                onToggleCompactView = { summariesViewModel.toggleCompactView() },
                                sortOrder = sortOrder,
                                onSortOrderChange = { summariesViewModel.setSortOrder(it) }
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            ) { padding ->
                val clusterWorkoutsFlow = remember(cluster.id) {
                    summariesViewModel.getFilteredWorkouts(clusterId = cluster.id)
                }
                val clusterWorkouts by clusterWorkoutsFlow.collectAsStateWithLifecycle(
                    initialValue = emptyList<WorkoutData>()
                )
                val isPlayAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE

                Box(modifier = Modifier.padding(padding)) {
                    WorkoutList(
                        scrollState = rememberLazyListState(),
                        workouts = clusterWorkouts,
                        isPlayServiceAvailable = isPlayAvailable,
                        onExportWorkout = { id, format -> summariesViewModel.onExportWorkoutTo(id, format) },
                        onSaveAsRoute = { data -> summariesViewModel.saveAsRoute(data) },
                        onDeleteRequest = { id -> summariesViewModel.deleteWorkout(id) },
                        onEditWorkout = { id -> editedWorkoutId = id },
                        onMapClick = { data ->
                            inspectedWorkout = data
                            initialDetailSection = null
                            autoShareSnapshotOnOpen = false
                        },
                        onSectionClick = { data, sectionType ->
                            inspectedWorkout = data
                            initialDetailSection = sectionType.toWorkoutDetailSectionType()
                            autoShareSnapshotOnOpen = false
                        },
                        onShareMapSnapshot = { data ->
                            inspectedWorkout = data
                            initialDetailSection = null
                            autoShareSnapshotOnOpen = true
                        },
                        isCompactView = isCompactView,
                        appBarOffsetPx = 0,
                        headerHeightPx = 0f,
                        onClusterClick = { viewingWorkoutsForCluster = null },
                        onMarkFinished = { workoutId -> summariesViewModel.markWorkoutFinished(workoutId) },
                        workoutCardPreferences = workoutCardPreferences,
                        workoutSectionsOrder = workoutSectionsOrder
                    )
                }
            }
        }
        selectedCluster != null -> {
            val isDirectNavigation = targetClusterId != null
            BackHandler {
                if (isDirectNavigation) {
                    onBackToNav?.invoke() ?: viewModel.selectCluster(null)
                } else {
                    viewModel.selectCluster(null)
                }
            }
            WorkoutClusterHeatmapScreen(
                cluster = selectedCluster!!,
                viewModel = viewModel,
                onBack = {
                    if (isDirectNavigation) {
                        onBackToNav?.invoke() ?: viewModel.selectCluster(null)
                    } else {
                        viewModel.selectCluster(null)
                    }
                },
                onHitCountClick = { viewingWorkoutsForCluster = it },
                onEditWorkout = { id -> editedWorkoutId = id },
                trackOnMapViewModel = trackOnMapViewModel
            )
        }
        else -> {
            if (isPushed && onBackClick != null) {
                BackHandler {
                    onBackClick()
                }
            }
            var workoutToCluster by remember { mutableStateOf<WorkoutData?>(null) }
            var clusterToMerge by remember { mutableStateOf<WorkoutCluster?>(null) }
            var pendingMergePair by remember { mutableStateOf<Pair<WorkoutCluster, WorkoutCluster>?>(null) }
            val migrationStatus by viewModel.migrationStatus.collectAsStateWithLifecycle()

            WorkoutClustersTabsScreen(
                viewModel = viewModel,
                pagerState = pagerState,
                allListState = allListState,
                bikeListState = bikeListState,
                runListState = runListState,
                otherListState = otherListState,
                unclusteredListState = unclusteredListState,
                onClusterClick = { viewModel.selectCluster(it) },
                onWorkoutClick = { inspectedWorkout = it },
                onHitCountClick = { viewingWorkoutsForCluster = it },
                onAddClick = { isAdding = true },
                onDeleteRequest = { clusterToDelete = it },
                migrationStatus = migrationStatus,
                onNavigateToAdvancedSettings = onNavigateToAdvancedSettings,
                onMergeRequest = { clusterToMerge = it },
                onMenuClick = if (isPushed) null else onMenuClick,
                onBackClick = if (isPushed) onBackClick else null
            )

            if (clusterToMerge != null && pendingMergePair == null) {
                val source = clusterToMerge!!
                val candidates by produceState<List<Pair<WorkoutCluster, Double>>?>(
                    initialValue = null,
                    key1 = source
                ) {
                    value = viewModel.loadCandidateClustersForCluster(source)
                }
                WorkoutClusterSelectionDialog(
                    title = stringResource(R.string.cluster_menu_merge),
                    candidates = candidates.orEmpty(),
                    isLoadingCandidates = candidates == null,
                    onSelect = { target ->
                        pendingMergePair = source to target
                    },
                    onDismiss = { clusterToMerge = null },
                    sportNameResolver = { sportMetadataById[it]?.sportName.orEmpty() },
                    bSportTypeResolver = { sportMetadataById[it]?.bSportType ?: BSportType.UNKNOWN }
                )
            }

            if (pendingMergePair != null) {
                val (source, target) = pendingMergePair!!
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = {
                        pendingMergePair = null
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    title = { Text(stringResource(R.string.cluster_merge_dialog_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.cluster_merge_dialog_message,
                                source.name,
                                source.hitCount,
                                target.name
                            )
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                viewModel.mergeClusters(source, target)
                                pendingMergePair = null
                            }
                        ) {
                            Text(stringResource(R.string.cluster_merge_action))
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                pendingMergePair = null
                            }
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                )
            }

            if (workoutToCluster != null) {
                val targetWorkout = workoutToCluster!!
                val candidates by produceState<List<Pair<WorkoutCluster, Double>>?>(
                    initialValue = null,
                    key1 = targetWorkout
                ) {
                    value = viewModel.loadCandidateClustersForWorkout(targetWorkout)
                }
                WorkoutClusterSelectionDialog(
                    title = stringResource(R.string.cluster_move_workout_title),
                    candidates = candidates.orEmpty(),
                    isLoadingCandidates = candidates == null,
                    onSelect = { target ->
                        viewModel.moveWorkout(targetWorkout, target.id)
                        if (inspectedWorkout?.id == targetWorkout.id) {
                            inspectedWorkout = inspectedWorkout?.copy(
                                clusterId = target.id,
                                clusterName = target.name
                            )
                        }
                        workoutToCluster = null
                    },
                    onDismiss = { workoutToCluster = null },
                    sportNameResolver = { sportMetadataById[it]?.sportName.orEmpty() },
                    bSportTypeResolver = { sportMetadataById[it]?.bSportType ?: BSportType.UNKNOWN },
                    onCreateNew = if (targetWorkout.startLatLng != null && targetWorkout.endLatLng != null) {
                        {
                            viewModel.createNewClusterFromWorkout(targetWorkout)
                            workoutToCluster = null
                        }
                    } else null,
                    onUnassign = if (targetWorkout.clusterId > 0) {
                        {
                            viewModel.unassignWorkout(targetWorkout)
                            if (inspectedWorkout?.id == targetWorkout.id) {
                                inspectedWorkout = inspectedWorkout?.copy(
                                    clusterId = -1L,
                                    clusterName = null
                                )
                            }
                            workoutToCluster = null
                        }
                    } else null
                )
            }
        }
    }

    if (editedWorkoutId != null) {
        val app = context.applicationContext as Application
        val editViewModel: EditWorkoutViewModel = viewModel(
            key = "edit_workout_$editedWorkoutId",
            factory = EditWorkoutViewModelFactory(app, editedWorkoutId!!)
        )

        EditWorkoutScreen(
            viewModel = editViewModel,
            onBack = {
                val id = editedWorkoutId
                editedWorkoutId = null
                if (id != null) {
                    val updated = WorkoutRepository.getInstance(context).allWorkouts.value.find { it.id == id }
                    if (updated != null && inspectedWorkout?.id == id) {
                        inspectedWorkout = updated
                    }
                    if (viewModel.peekedWorkoutDataWithTrack.value?.workoutData?.id == id) {
                        viewModel.selectWorkoutForPeek(id)
                    }
                }
            }
        )
    }

    if (clusterToDelete != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { clusterToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.cluster_delete_title)) },
            text = { Text(stringResource(R.string.cluster_delete_message)) },
            confirmButton = {
                AppDialogActions.DestructiveConfirmButton(
                    onClick = {
                        viewModel.deleteCluster(clusterToDelete!!)
                        clusterToDelete = null
                    },
                    text = stringResource(R.string.delete)
                )
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { clusterToDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
