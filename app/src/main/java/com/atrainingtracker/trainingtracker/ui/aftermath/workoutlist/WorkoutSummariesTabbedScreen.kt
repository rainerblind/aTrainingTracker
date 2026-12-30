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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Activity
import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.migration.AutoImportManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.atrainingtracker.trainingtracker.ui.map.LocalSingleSourceNames
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRetrySyncCoordinator
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.PostWorkoutReliabilityBannerHost
import com.atrainingtracker.trainingtracker.ui.theme.getBatterySnackbarColors
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.atrainingtracker.trainingtracker.ui.aftermath.toWorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModelFactory
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import kotlinx.coroutines.launch

/**
 * Top-level Composable for the Workout Summaries tabbed interface (REQ-UI-159).
 */
@Composable
fun WorkoutSummariesTabbedScreen(
    viewModel: WorkoutSummariesViewModel = viewModel(),
    trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(),
    isPushed: Boolean = false,
    initialWorkoutId: Long? = null,
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null,
    isExternalModalActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val tuningDataStore = remember(context) { TuningPreferencesDataStore.getInstance(context) }
    val hasDismissedReliabilityPrompt: Boolean? by tuningDataStore.hasDismissedBackgroundReliabilityPromptFlow.collectAsState(initial = null)

    val isPlayAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE

    LaunchedEffect(Unit) {
        viewModel.loadWorkoutsIfNeeded()
        AutoImportManager.triggerSyncIfNeeded(context.applicationContext)
    }

    // 1. HOIST SCROLL STATES
    val pagerState = rememberPagerState(pageCount = { 4 })
    val allListState = rememberLazyListState()
    val bikeListState = rememberLazyListState()
    val runListState = rememberLazyListState()
    val otherListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Handle navigation to a specific workout (e.g. from notification)
    var targetFileNameProcessed by rememberSaveable { mutableStateOf<String?>(null) }

    // 1. Observe the workouts list from ViewModel
    val workouts by viewModel.workouts.collectAsStateWithLifecycle()

    LaunchedEffect(workouts) {
        val targetFileName = activity?.intent?.getStringExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME)
        if (targetFileName != null && targetFileName != targetFileNameProcessed && workouts.isNotEmpty()) {
            val workout = workouts.find { it.fileBaseName == targetFileName }
            if (workout != null) {
                targetFileNameProcessed = targetFileName

                val pageIndex = when (workout.bSportType) {
                    BSportType.BIKE -> 1
                    BSportType.RUN -> 2
                    BSportType.UNKNOWN -> 3
                    else -> 0
                }

                val listState = when (pageIndex) {
                    1 -> bikeListState
                    2 -> runListState
                    3 -> otherListState
                    else -> allListState
                }

                val filteredWorkouts = when (pageIndex) {
                    1 -> workouts.filter { it.bSportType == BSportType.BIKE }
                    2 -> workouts.filter { it.bSportType == BSportType.RUN }
                    3 -> workouts.filter { it.bSportType == BSportType.UNKNOWN }
                    else -> workouts
                }
                val itemIndex = filteredWorkouts.indexOfFirst { it.id == workout.id }

                if (itemIndex != -1) {
                    scope.launch {
                        pagerState.animateScrollToPage(pageIndex)
                        listState.animateScrollToItem(itemIndex)
                    }
                }
            }
        }
    }

    LaunchedEffect(workouts) {
        WorkoutNavigationEvents.navigateToWorkout.collect { targetWorkoutId ->
            if (targetWorkoutId != null && workouts.isNotEmpty()) {
                val workout = workouts.find { it.id == targetWorkoutId }
                if (workout != null) {
                    val pageIndex = when (workout.bSportType) {
                        BSportType.BIKE -> 1
                        BSportType.RUN -> 2
                        BSportType.UNKNOWN -> 3
                        else -> 0
                    }

                    val listState = when (pageIndex) {
                        1 -> bikeListState
                        2 -> runListState
                        3 -> otherListState
                        else -> allListState
                    }

                    val filteredWorkouts = when (pageIndex) {
                        1 -> workouts.filter { it.bSportType == BSportType.BIKE }
                        2 -> workouts.filter { it.bSportType == BSportType.RUN }
                        3 -> workouts.filter { it.bSportType == BSportType.UNKNOWN }
                        else -> workouts
                    }
                    val itemIndex = filteredWorkouts.indexOfFirst { it.id == workout.id }

                    if (itemIndex != -1) {
                        scope.launch {
                            pagerState.animateScrollToPage(pageIndex)
                            listState.animateScrollToItem(itemIndex)
                        }
                    }
                    WorkoutNavigationEvents.resetNavigateToWorkout()
                }
            }
        }
    }

    val sortOrder by viewModel.sortOrder.collectAsState()
    val isCompactView by viewModel.isCompactView.collectAsState()
    val workoutCardPreferences by viewModel.workoutCardPreferences.collectAsStateWithLifecycle()
    val workoutSectionsOrder by viewModel.workoutSectionsOrder.collectAsStateWithLifecycle()
    val filterCriteria by viewModel.filterCriteria.collectAsStateWithLifecycle()

    // Synchronize pager state when sport type filter is applied (ATT-6321, REQ-MAP-062.4)
    LaunchedEffect(filterCriteria.bSportType) {
        val targetPage = when (filterCriteria.bSportType) {
            BSportType.BIKE -> 1
            BSportType.RUN -> 2
            BSportType.UNKNOWN -> 3
            BSportType.CONFLICT, null -> null
        }
        if (targetPage != null && pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }
    val allWorkouts by viewModel.allWorkouts.collectAsStateWithLifecycle()
    val knownLocations by viewModel.knownLocations.collectAsStateWithLifecycle()
    val availableClusters by viewModel.availableClusters.collectAsStateWithLifecycle()
    val deletionProgress by viewModel.deletionProgress.observeAsState(DeletionProgress.Idle)

    // --- SNACKBAR FEEDBACK ---
    val snackbarHostState = remember { SnackbarHostState() }
    val saveRouteStatus by viewModel.saveRouteStatus.collectAsStateWithLifecycle()
    val successMsg = stringResource(R.string.route_saved_success)
    val errorMsg = stringResource(R.string.route_saved_failed)

    LaunchedEffect(saveRouteStatus) {
        saveRouteStatus?.let { success ->
            val message = if (success) successMsg else errorMsg
            snackbarHostState.showSnackbar(message)
            viewModel.resetSaveRouteStatus()
        }
    }

    var selectedWorkoutIdForDetails by rememberSaveable(initialWorkoutId) { mutableStateOf<Long?>(initialWorkoutId) }
    val initialNavEditWorkoutId = WorkoutNavigationEvents.navigateToEdit.replayCache
        .lastOrNull()
        ?.takeIf { it != -1L }
    var selectedWorkoutIdForEdit by rememberSaveable {
        mutableStateOf(initialNavEditWorkoutId)
    }
    var isPostTrackingEdit by rememberSaveable {
        mutableStateOf(initialNavEditWorkoutId != null)
    }
    var headerExpandCounter by rememberSaveable { mutableIntStateOf(0) }
    var autoShareSnapshotOnOpen by rememberSaveable { mutableStateOf(false) }
    var initialDetailSection by rememberSaveable { mutableStateOf<WorkoutDetailSectionType?>(null) }
    var hasWorkoutTabsModalActive by remember { mutableStateOf(false) }

    // Observe the event stream
    LaunchedEffect(Unit) {
        WorkoutNavigationEvents.navigateToEdit.collect { workoutId ->
            if (workoutId != null && workoutId != -1L) {
                selectedWorkoutIdForEdit = workoutId
                isPostTrackingEdit = true
            }
        }
    }

    val isBlockingModalActive = isBlockingWorkoutListModalActive(
        isExternalModalActive = isExternalModalActive,
        selectedWorkoutIdForEdit = selectedWorkoutIdForEdit,
        deletionProgress = deletionProgress,
        hasWorkoutTabsModalActive = hasWorkoutTabsModalActive
    )

    LowBatterySnackbarEffect(
        snackbarHostState = snackbarHostState,
        isBlockingModalActive = isBlockingModalActive,
        onViewSensors = {
            (activity as? MainActivityWithNavigation)?.navigateToDrawerItem(R.id.drawer_my_sensors)
        }
    )

    val selectedWorkoutForDetails = rememberResolvedWorkoutForDetails(
        selectedWorkoutIdForDetails = selectedWorkoutIdForDetails,
        workouts = workouts,
        allWorkouts = allWorkouts,
        viewModel = viewModel
    )

    // Process-death and configuration change restoration (REQ-UI-427.2)
    LaunchedEffect(selectedWorkoutIdForDetails, selectedWorkoutForDetails != null) {
        if (selectedWorkoutForDetails != null) {
            val alreadyLoaded = trackOnMapViewModel.uiState.value.loadedWorkoutId == selectedWorkoutIdForDetails
            if (!alreadyLoaded) {
                trackOnMapViewModel.loadAftermathData(selectedWorkoutForDetails)
            }
        }
    }

    // Reload detail telemetry/HR graph when deferred Polar retry sync commits (REQ-SET-119.2)
    val currentSelectedWorkoutForDetails by rememberUpdatedState(selectedWorkoutForDetails)
    LaunchedEffect(selectedWorkoutIdForDetails) {
        val activeId = selectedWorkoutIdForDetails ?: return@LaunchedEffect
        PolarRetrySyncCoordinator.completedWorkoutEvents.collect { completedWorkoutId ->
            if (completedWorkoutId == activeId) {
                currentSelectedWorkoutForDetails?.let { workout ->
                    trackOnMapViewModel.loadAftermathData(workout)
                }
            }
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            ) { data ->
                val visuals = data.visuals as? WorkoutNavigationEvents.BatterySnackbarVisuals
                if (visuals != null) {
                    val colors = getBatterySnackbarColors(visuals.severity)
                    Snackbar(
                        snackbarData = data,
                        containerColor = colors.containerColor,
                        contentColor = colors.contentColor,
                        actionColor = colors.actionColor
                    )
                } else {
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        actionColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets(0.dp)
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            if (selectedWorkoutForDetails != null) {
                val aftermathUIState by trackOnMapViewModel.uiState.collectAsStateWithLifecycle()
                val enabledTrackTypes by trackOnMapViewModel.enabledTrackTypes.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalSingleSourceNames provides aftermathUIState.singleSourceNames) {
                TrackOnMapScreen(
                    workoutData = selectedWorkoutForDetails,
                    tracks = aftermathUIState.tracks,
                    availableTrackTypes = aftermathUIState.availableTrackTypes,
                    segments = aftermathUIState.segments,
                    routes = aftermathUIState.routes,
                    markers = aftermathUIState.markers,
                    climbs = aftermathUIState.climbs,
                    knownLocations = aftermathUIState.knownLocations,
                    enabledTrackTypes = enabledTrackTypes,
                    onToggleTrackType = { trackOnMapViewModel.toggleTrackTypeEnabled(it) },
                    showTechnicalTracks = true,
                    onClusterClick = { clusterId -> WorkoutNavigationEvents.triggerCluster(clusterId) },
                    onEditWorkout = { id ->
                        isPostTrackingEdit = false
                        selectedWorkoutIdForEdit = id
                    },
                    hrZoneDistribution = aftermathUIState.hrZoneDistribution,
                    powerZoneDistribution = aftermathUIState.powerZoneDistribution,
                    gradeZoneDistribution = aftermathUIState.gradeZoneDistribution,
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
                    workoutMmpSnapshot = aftermathUIState.workoutMmpSnapshot,
                    athleteWeightKg = aftermathUIState.athleteWeightKg,
                    onToggleExcludeFromPrs = trackOnMapViewModel::toggleExcludeFromPrs,
                    onDismissSoftPowerAnomaly = trackOnMapViewModel::dismissSoftPowerAnomaly,
                    initialSection = initialDetailSection,
                    isAftermathLoading = aftermathUIState.isLoading,
                    initialAutoShareSnapshot = autoShareSnapshotOnOpen,
                    onSnapshotComplete = {
                        if (autoShareSnapshotOnOpen) {
                            selectedWorkoutIdForDetails = null
                            autoShareSnapshotOnOpen = false
                            initialDetailSection = null
                        }
                    },
                    modifier = Modifier
                )
                }

                // 4. Handle System Back Button
                BackHandler {
                    if (initialWorkoutId != null && isPushed && onBackClick != null) {
                        onBackClick()
                    } else {
                        selectedWorkoutIdForDetails = null
                        autoShareSnapshotOnOpen = false
                        initialDetailSection = null
                    }
                }
            } else {
                if (isPushed && onBackClick != null && selectedWorkoutIdForEdit == null) {
                    BackHandler {
                        onBackClick()
                    }
                }
                // 3. Render the Tabbed UI
                CompositionLocalProvider(
                    LocalWorkoutListModalReporter provides { hasWorkoutTabsModalActive = it }
                ) {
                WorkoutTabsScreen(
                    workouts = workouts,
                    pagerState = pagerState,
                    allListState = allListState,
                    bikeListState = bikeListState,
                    runListState = runListState,
                    otherListState = otherListState,
                    onMenuClick = if (isPushed) null else onMenuClick,
                    onBackClick = if (isPushed) onBackClick else null,
                    onExportWorkoutTo = { workoutId, fileFormat ->
                        viewModel.onExportWorkoutTo(workoutId, fileFormat)
                    },
                    onSaveAsRoute = { workoutData ->
                        viewModel.saveAsRoute(workoutData)
                    },
                    onDeleteConfirmed = { workoutId ->
                        viewModel.deleteWorkout(workoutId)
                    },
                    onEditWorkout = { workoutId ->
                        isPostTrackingEdit = false
                        selectedWorkoutIdForEdit = workoutId
                    },
                    onMapClick = { workoutData ->
                        selectedWorkoutIdForDetails = workoutData.id
                        initialDetailSection = null
                        autoShareSnapshotOnOpen = false
                        trackOnMapViewModel.loadAftermathData(workoutData)
                    },
                    onSectionClick = { workoutData, sectionType ->
                        selectedWorkoutIdForDetails = workoutData.id
                        initialDetailSection = sectionType.toWorkoutDetailSectionType()
                        autoShareSnapshotOnOpen = false
                        trackOnMapViewModel.loadAftermathData(workoutData)
                    },
                    onShareMapSnapshot = { workoutData ->
                        selectedWorkoutIdForDetails = workoutData.id
                        initialDetailSection = null
                        autoShareSnapshotOnOpen = true
                        trackOnMapViewModel.loadAftermathData(workoutData)
                    },
                    isPlayServiceAvailable = isPlayAvailable,
                    sortOrder = sortOrder,
                    onSortOrderChange = { viewModel.setSortOrder(it) },
                    scrollToTop = viewModel.shouldScrollToTop(sortOrder),
                    headerExpandTrigger = headerExpandCounter,
                    isCompactView = isCompactView,
                    onToggleCompactView = { viewModel.toggleCompactView() },
                    onDeleteOldWorkouts = { daysToKeep ->
                        viewModel.executeDeleteOldWorkouts(daysToKeep)
                    },
                    deletionProgress = deletionProgress,
                    filterCriteria = filterCriteria,
                    allWorkouts = allWorkouts,
                    onApplyFilterCriteria = { viewModel.setFilterCriteria(it) },
                    onClearAllFilters = { viewModel.clearFilterCriteria() },
                    onUpdateFilterCriteria = { viewModel.updateFilterCriteria(it) },
                    onClusterClick = { clusterId -> WorkoutNavigationEvents.triggerCluster(clusterId) },
                    onMarkFinished = { workoutId -> viewModel.markWorkoutFinished(workoutId) },
                    knownLocations = knownLocations,
                    availableClusters = availableClusters,
                    workoutCardPreferences = workoutCardPreferences,
                    workoutSectionsOrder = workoutSectionsOrder
                )
                }

                // Post-Workout Deferred Screen-Off Background Reliability Prompt (REQ-PRI-007 / ATT-9638)
                val finishedWorkoutCount = allWorkouts.count { it.finished }
                PostWorkoutReliabilityBannerHost(
                    finishedWorkoutCount = finishedWorkoutCount,
                    hasDismissedPrompt = hasDismissedReliabilityPrompt,
                    isExternalModalActive = isBlockingModalActive,
                    onDismissPersist = {
                        scope.launch {
                            tuningDataStore.setHasDismissedBackgroundReliabilityPrompt(true)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }

            val editWorkoutId = selectedWorkoutIdForEdit
            if (editWorkoutId != null) {
                key(editWorkoutId) {
                    val editStoreOwner = remember(editWorkoutId) {
                        object : ViewModelStoreOwner {
                            override val viewModelStore = ViewModelStore()
                        }
                    }
                    DisposableEffect(editStoreOwner) {
                        onDispose {
                            editStoreOwner.viewModelStore.clear()
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides editStoreOwner) {
                        val app = context.applicationContext as Application
                        val editViewModel: EditWorkoutViewModel = viewModel(
                            factory = EditWorkoutViewModelFactory(app, editWorkoutId)
                        )

                        EditWorkoutScreen(
                            viewModel = editViewModel,
                            onBack = {
                                val shouldScrollToTopAfterPostTrackingEdit =
                                    isPostTrackingEdit && sortOrder == WorkoutSortOrder.DATE
                                isPostTrackingEdit = false
                                selectedWorkoutIdForEdit = null
                                WorkoutNavigationEvents.reset()
                                if (shouldScrollToTopAfterPostTrackingEdit) {
                                    val activeListState = when (pagerState.currentPage) {
                                        1 -> bikeListState
                                        2 -> runListState
                                        3 -> otherListState
                                        else -> allListState
                                    }
                                    headerExpandCounter++
                                    scope.launch {
                                        activeListState.scrollToItem(0)
                                        if (activeListState !== allListState) {
                                            allListState.scrollToItem(0)
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Resolves [selectedWorkoutIdForDetails] from [workouts]/[allWorkouts] first and falls back to an
 * off-main-thread single-row lookup via [WorkoutSummariesViewModel.loadWorkoutByIdDirect] when the
 * workout list is still loading or does not yet contain the target ID (`REQ-SET-138.4`, `ATT-10997`).
 * Preserves in-place handoff without unmounting `TrackOnMapScreen` (`Coding Standards §5.9`).
 */
@Composable
private fun rememberResolvedWorkoutForDetails(
    selectedWorkoutIdForDetails: Long?,
    workouts: List<WorkoutData>,
    allWorkouts: List<WorkoutData>,
    viewModel: WorkoutSummariesViewModel
): WorkoutData? {
    val matchedFromList = selectedWorkoutIdForDetails?.let { id ->
        workouts.find { it.id == id } ?: allWorkouts.find { it.id == id }
    }
    val directLoadedWorkout by produceState<WorkoutData?>(
        initialValue = null,
        key1 = selectedWorkoutIdForDetails,
        key2 = matchedFromList != null
    ) {
        val id = selectedWorkoutIdForDetails
        value = if (id != null && matchedFromList == null) {
            runCatchingCancellable { viewModel.loadWorkoutByIdDirect(id) }.getOrNull()
        } else {
            null
        }
    }
    return matchedFromList ?: directLoadedWorkout?.takeIf { it.id == selectedWorkoutIdForDetails }
}
