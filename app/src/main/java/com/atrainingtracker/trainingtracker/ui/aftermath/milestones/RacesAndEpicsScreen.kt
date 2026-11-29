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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRetrySyncCoordinator
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModelFactory
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * Top-level stateful Composable destination for the **Races & Epics** showcase (`REQ-REV-019`, `ATT-9023`).
 *
 * Hosts the dual-tabbed showcase ([MilestoneTab.RACES] and [MilestoneTab.EPICS]), full
 * [TrackOnMapScreen] workout detail drill-down, and [EditWorkoutScreen] overlay.
 */
@Composable
fun RacesAndEpicsScreen(
    viewModel: RacesAndEpicsViewModel = viewModel(),
    trackOnMapViewModel: TrackOnMapAftermathViewModel = viewModel(),
    onMenuClick: (() -> Unit)? = null,
    racesHeaderExtensionSlot: (@Composable () -> Unit)? = null,
    racesSubViewContent: (@Composable (RacesSubView, List<WorkoutData>, MilestoneAggregateStats) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isPlayAvailable = rememberGoogleMapsReadinessState() != MapsReadinessState.UNAVAILABLE

    LaunchedEffect(Unit) {
        viewModel.loadWorkoutsIfNeeded()
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val racesSubView by viewModel.racesSubView.collectAsStateWithLifecycle()

    var selectedWorkoutIdForDetails by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedWorkoutIdForEdit by rememberSaveable { mutableStateOf<Long?>(null) }

    val selectedWorkoutForDetails = remember(selectedWorkoutIdForDetails, uiState.raceWorkouts, uiState.epicWorkouts) {
        selectedWorkoutIdForDetails?.let { id ->
            uiState.raceWorkouts.find { it.id == id } ?: uiState.epicWorkouts.find { it.id == id }
        }
    }

    // Restore TrackOnMapScreen telemetry across configuration changes / process death
    LaunchedEffect(selectedWorkoutIdForDetails, selectedWorkoutForDetails != null) {
        if (selectedWorkoutForDetails != null) {
            val alreadyLoaded = trackOnMapViewModel.uiState.value.loadedWorkoutId == selectedWorkoutIdForDetails
            if (!alreadyLoaded) {
                trackOnMapViewModel.loadAftermathData(selectedWorkoutForDetails)
            }
        }
    }

    // Reload detail telemetry when deferred Polar retry sync commits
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

    Box(modifier = modifier.fillMaxSize()) {
        if (selectedWorkoutForDetails != null) {
            val aftermathUIState by trackOnMapViewModel.uiState.collectAsStateWithLifecycle()
            val enabledTrackTypes by trackOnMapViewModel.enabledTrackTypes.collectAsStateWithLifecycle()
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
                onEditWorkout = { id -> selectedWorkoutIdForEdit = id },
                hrZoneDistribution = aftermathUIState.hrZoneDistribution,
                powerZoneDistribution = aftermathUIState.powerZoneDistribution,
                gradeZoneDistribution = aftermathUIState.gradeZoneDistribution,
                workoutMmpSnapshot = aftermathUIState.workoutMmpSnapshot,
                athleteWeightKg = aftermathUIState.athleteWeightKg,
                onToggleExcludeFromPrs = trackOnMapViewModel::toggleExcludeFromPrs,
                hrZoneThresholds = aftermathUIState.hrThresholds,
                powerZoneThresholds = aftermathUIState.powerThresholds,
                recentSessions = aftermathUIState.recentSessions,
                isSmoothedStream = aftermathUIState.isSmoothedHrvStream,
                onUpdateFtp = { trackOnMapViewModel.updateFtp(it) },
                onUpdatePowerThresholds = { ftp, lt1 -> trackOnMapViewModel.updateFtp(ftp, lt1PowerWatts = lt1) },
                onUpdateHrZones = { t1, t2 -> trackOnMapViewModel.updateHrZones(t1, t2) },
                telemetryPath = aftermathUIState.telemetryPath,
                multiSensorOverlays = aftermathUIState.multiSensorOverlays,
                activityCarriageTimeline = aftermathUIState.activityCarriageTimeline,
                initialSection = null,
                isAftermathLoading = aftermathUIState.isLoading,
                initialAutoShareSnapshot = false,
                onSnapshotComplete = {},
                modifier = Modifier.fillMaxSize()
            )

            BackHandler {
                selectedWorkoutIdForDetails = null
                viewModel.refreshRaceResults()
                viewModel.refreshMilestonePhotos(force = true)
            }
        } else {
            RacesAndEpicsContent(
                uiState = uiState,
                isPlayServiceAvailable = isPlayAvailable,
                initialTab = selectedTab,
                racesSubView = racesSubView,
                onTabSelected = { viewModel.selectTab(it) },
                onRacesSubViewSelected = { viewModel.selectRacesSubView(it) },
                onWorkoutClick = { workout ->
                    selectedWorkoutIdForDetails = workout.id
                    trackOnMapViewModel.loadAftermathData(workout)
                },
                onWorkoutClickById = { workoutId ->
                    val target = uiState.raceWorkouts.find { it.id == workoutId }
                        ?: uiState.epicWorkouts.find { it.id == workoutId }
                    if (target != null) {
                        selectedWorkoutIdForDetails = target.id
                        trackOnMapViewModel.loadAftermathData(target)
                    }
                },
                onMenuClick = onMenuClick,
                racesHeaderExtensionSlot = racesHeaderExtensionSlot,
                racesSubViewContent = racesSubViewContent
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
                            selectedWorkoutIdForEdit = null
                            viewModel.refreshRaceResults()
                            viewModel.refreshMilestonePhotos(force = true)
                            WorkoutNavigationEvents.reset()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Stateless, testable dual-tabbed Races & Epics showcase layout (`REQ-REV-019.1`, `REQ-REV-019.2`).
 *
 * Follows `docs/design_guidelines.md §5.1` (`LayoutConstants.HEADER_TITLE_ROW_HEIGHT` + Material 3
 * [PrimaryTabRow] + [CollapsingAppBarNestedScrollConnection]) and keeps `beyondViewportPageCount = 0`
 * per `docs/architecture.md §4.9`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RacesAndEpicsContent(
    uiState: RacesAndEpicsUiState,
    isPlayServiceAvailable: Boolean,
    onWorkoutClick: (WorkoutData) -> Unit,
    modifier: Modifier = Modifier,
    initialTab: MilestoneTab = MilestoneTab.RACES,
    racesSubView: RacesSubView = RacesSubView.LIST,
    onTabSelected: (MilestoneTab) -> Unit = {},
    onRacesSubViewSelected: (RacesSubView) -> Unit = {},
    onWorkoutClickById: (Long) -> Unit = { id ->
        val target = uiState.raceWorkouts.find { it.id == id }
            ?: uiState.epicWorkouts.find { it.id == id }
        if (target != null) onWorkoutClick(target)
    },
    onMenuClick: (() -> Unit)? = null,
    racesHeaderExtensionSlot: (@Composable () -> Unit)? = null,
    racesSubViewContent: (@Composable (RacesSubView, List<WorkoutData>, MilestoneAggregateStats) -> Unit)? = null
) {
    val pagerState = rememberPagerState(
        initialPage = initialTab.ordinal,
        pageCount = { MilestoneTab.entries.size }
    )
    val racesListState = rememberLazyListState()
    val raceHistoryListState = rememberLazyListState()
    val epicsListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    LaunchedEffect(pagerState.currentPage) {
        onTabSelected(MilestoneTab.entries[pagerState.currentPage])
    }

    val headerContentHeightDp = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT
    val appBarMaxHeightPx = with(density) { headerContentHeightDp.roundToPx() }
    val connection = remember(appBarMaxHeightPx) {
        CollapsingAppBarNestedScrollConnection(appBarMaxHeightPx)
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag(MilestoneTestTags.SCREEN)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned opaque status-bar scrim so collapsed scrolling content never collides with system bar icons
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
            ) {}

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .nestedScroll(connection)
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Top
                ) { pageIndex ->
                    when (MilestoneTab.entries[pageIndex]) {
                        MilestoneTab.RACES -> RacesTabContent(
                            races = uiState.raceWorkouts,
                            raceResults = uiState.raceResults,
                            stats = uiState.raceStats,
                            raceOfficialStats = uiState.raceOfficialStats,
                            workoutPhotos = uiState.workoutPhotos,
                            listState = racesListState,
                            historyListState = raceHistoryListState,
                            headerHeightDp = headerContentHeightDp,
                            isPlayServiceAvailable = isPlayServiceAvailable,
                            onWorkoutClick = onWorkoutClick,
                            onWorkoutClickById = onWorkoutClickById,
                            racesSubView = racesSubView,
                            onRacesSubViewSelected = onRacesSubViewSelected,
                            racesHeaderExtensionSlot = racesHeaderExtensionSlot,
                            racesSubViewContent = racesSubViewContent
                        )
                        MilestoneTab.EPICS -> EpicsTabContent(
                            epics = uiState.epicWorkouts,
                            stats = uiState.epicStats,
                            workoutPhotos = uiState.workoutPhotos,
                            listState = epicsListState,
                            headerHeightDp = headerContentHeightDp,
                            isPlayServiceAvailable = isPlayServiceAvailable,
                            onWorkoutClick = onWorkoutClick
                        )
                    }
                }

                // Collapsing Header matching WorkoutTabsScreen (Design Guidelines §5.1)
                Surface(
                    modifier = Modifier.offset { IntOffset(0, connection.appBarOffset) },
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                                .padding(start = 4.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onMenuClick != null) {
                                IconButton(onClick = onMenuClick) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = stringResource(R.string.navigation_drawer_open),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.drawer_races_epics),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 4.dp)
                            )
                        }

                        PrimaryTabRow(
                            selectedTabIndex = pagerState.currentPage,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            divider = {}
                        ) {
                            Tab(
                                selected = pagerState.currentPage == MilestoneTab.RACES.ordinal,
                                onClick = { scope.launch { pagerState.animateScrollToPage(MilestoneTab.RACES.ordinal) } },
                                modifier = Modifier.testTag(MilestoneTestTags.TAB_RACES),
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.EmojiEvents,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.milestones_tab_races),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            )
                            Tab(
                                selected = pagerState.currentPage == MilestoneTab.EPICS.ordinal,
                                onClick = { scope.launch { pagerState.animateScrollToPage(MilestoneTab.EPICS.ordinal) } },
                                modifier = Modifier.testTag(MilestoneTestTags.TAB_EPICS),
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.milestones_tab_epics),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Races tab composable (`REQ-REV-019.2`, `REQ-REV-020.1`, `ATT-9023`, `ATT-9027`).
 *
 * Mounts [RacesSubViewSwitcher] (*List* | *History & Trends*) by default inside
 * [racesHeaderExtensionSlot] (while honoring custom slot overrides in callers/tests) and renders
 * [RaceHistoryEvaluationContent] when [RacesSubView.HISTORY] is active.
 */
@Composable
fun RacesTabContent(
    races: List<WorkoutData>,
    stats: MilestoneAggregateStats,
    listState: LazyListState,
    headerHeightDp: Dp,
    isPlayServiceAvailable: Boolean,
    onWorkoutClick: (WorkoutData) -> Unit,
    modifier: Modifier = Modifier,
    raceResults: List<RaceResult> = emptyList(),
    raceOfficialStats: RaceHallOfFameOfficialStats = RaceHallOfFameOfficialStats(),
    workoutPhotos: Map<Long, List<WorkoutPhotoEntry>> = emptyMap(),
    historyListState: LazyListState = rememberLazyListState(),
    onWorkoutClickById: (Long) -> Unit = { id ->
        races.find { it.id == id }?.let(onWorkoutClick)
    },
    racesSubView: RacesSubView = RacesSubView.LIST,
    onRacesSubViewSelected: (RacesSubView) -> Unit = {},
    racesHeaderExtensionSlot: (@Composable () -> Unit)? = null,
    racesSubViewContent: (@Composable (RacesSubView, List<WorkoutData>, MilestoneAggregateStats) -> Unit)? = null
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val raceResultsByWorkoutId = remember(raceResults) {
        buildMap(raceResults.size) {
            for (result in raceResults) {
                val wid = result.workoutId
                if (wid != null) put(wid, result)
            }
        }
    }
    val effectiveOfficialStats = remember(races, raceResults, raceOfficialStats) {
        if (raceOfficialStats.officialResultsCount > 0 || raceResults.isEmpty()) {
            raceOfficialStats
        } else {
            calculateRaceHallOfFameOfficialStats(races, raceResults)
        }
    }
    val effectiveHeaderSlot: @Composable () -> Unit = racesHeaderExtensionSlot ?: {
        RacesSubViewSwitcher(
            selected = racesSubView,
            onSelect = onRacesSubViewSelected
        )
    }

    if (racesSubView != RacesSubView.LIST) {
        if (racesSubViewContent != null) {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(top = headerHeightDp, bottom = navBarBottom)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
                ) {
                    effectiveHeaderSlot()
                }
                racesSubViewContent(racesSubView, races, stats)
            }
        } else {
            RaceHistoryEvaluationContent(
                raceResults = raceResults,
                workouts = races,
                onOpenWorkout = onWorkoutClickById,
                listState = historyListState,
                topContentPadding = headerHeightDp + 12.dp,
                bottomContentPadding = navBarBottom + 24.dp,
                headerExtensionSlot = effectiveHeaderSlot,
                modifier = modifier
            )
        }
        return
    }

    if (races.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(top = headerHeightDp, bottom = navBarBottom)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            ) {
                effectiveHeaderSlot()
            }
            MilestoneEmptyState(
                tab = MilestoneTab.RACES,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = headerHeightDp + 12.dp,
            bottom = navBarBottom + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "races_extension_slot") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            ) {
                effectiveHeaderSlot()
            }
        }
        item(key = "races_hall_of_fame") {
            MilestoneHallOfFameCard(
                tab = MilestoneTab.RACES,
                stats = stats,
                officialStats = effectiveOfficialStats
            )
        }
        items(items = races, key = { it.id }) { workout ->
            MilestoneWorkoutCard(
                workout = workout,
                tab = MilestoneTab.RACES,
                isPlayServiceAvailable = isPlayServiceAvailable,
                onClick = { onWorkoutClick(workout) },
                raceResult = raceResultsByWorkoutId[workout.id],
                photos = workoutPhotos[workout.id].orEmpty()
            )
        }
        item(key = "races_bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/**
 * Dedicated Epic Workouts tab composable (`REQ-REV-019.2`, `REQ-REV-019.6`, `ATT-9023`, `ATT-9843`).
 */
@Composable
fun EpicsTabContent(
    epics: List<WorkoutData>,
    stats: MilestoneAggregateStats,
    listState: LazyListState,
    headerHeightDp: Dp,
    isPlayServiceAvailable: Boolean,
    onWorkoutClick: (WorkoutData) -> Unit,
    modifier: Modifier = Modifier,
    workoutPhotos: Map<Long, List<WorkoutPhotoEntry>> = emptyMap()
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    if (epics.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(top = headerHeightDp, bottom = navBarBottom)
        ) {
            MilestoneEmptyState(tab = MilestoneTab.EPICS)
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = headerHeightDp + 12.dp,
            bottom = navBarBottom + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "epics_hall_of_fame") {
            MilestoneHallOfFameCard(
                tab = MilestoneTab.EPICS,
                stats = stats
            )
        }
        items(items = epics, key = { it.id }) { workout ->
            MilestoneWorkoutCard(
                workout = workout,
                tab = MilestoneTab.EPICS,
                isPlayServiceAvailable = isPlayServiceAvailable,
                onClick = { onWorkoutClick(workout) },
                photos = workoutPhotos[workout.id].orEmpty()
            )
        }
        item(key = "epics_bottom_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Preview(name = "Races & Epics Screen Light", showBackground = true)
@Preview(name = "Races & Epics Screen Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRacesAndEpicsContent() {
    val sampleRace = WorkoutData(
        id = 1L,
        finished = true,
        fileBaseName = "preview_race",
        workoutName = "City Marathon",
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1_760_000_000L,
        formattedDate = "20.10.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 20, 9, 0),
        equipmentName = "Race Shoes",
        equipmentId = 1L,
        commute = false,
        trainer = false,
        race = true,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 42_195.0,
        maxDisplacement = 14_000.0,
        activeTimeSec = 10_920L,
        totalTimeSec = 10_920L,
        avgSpeedMps = 3.864,
        ascentMeters = 210L,
        descentMeters = 210L,
        minAltitude = 40.0,
        maxAltitude = 95.0,
        description = "Even pacing through 30 km, strong crowd energy down the finishing straight.",
        goal = "Sub 3:05",
        method = null,
        stravaSportName = "Run"
    )
    ATrainingTrackerTheme {
        RacesAndEpicsContent(
            uiState = RacesAndEpicsUiState(
                raceWorkouts = listOf(sampleRace),
                epicWorkouts = emptyList(),
                raceStats = calculateMilestoneAggregateStats(listOf(sampleRace)),
                epicStats = MilestoneAggregateStats()
            ),
            isPlayServiceAvailable = false,
            onWorkoutClick = {},
            onMenuClick = {}
        )
    }
}
