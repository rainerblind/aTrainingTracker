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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.core.CollapsingTabHeaderScaffold
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import kotlinx.coroutines.launch

/**
 * The main container for the Aftermath section, organizing summaries into tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutTabsScreen(
    workouts: List<WorkoutData>,
    pagerState: PagerState,
    allListState: LazyListState,
    bikeListState: LazyListState,
    runListState: LazyListState,
    otherListState: LazyListState,
    isPlayServiceAvailable: Boolean,
    onExportWorkoutTo: (Long, FileFormat) -> Unit,
    onSaveAsRoute: (WorkoutData) -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onEditWorkout: (Long) -> Unit,
    onMapClick: (WorkoutData) -> Unit,
    onSectionClick: ((WorkoutData, WorkoutSectionType) -> Unit)? = null,
    onShareMapSnapshot: ((WorkoutData) -> Unit)? = null,
    sortOrder: WorkoutSortOrder,
    onSortOrderChange: (WorkoutSortOrder) -> Unit,
    scrollToTop: Boolean,
    headerExpandTrigger: Int = 0,
    isCompactView: Boolean,
    onToggleCompactView: () -> Unit,
    onDeleteOldWorkouts: (Int) -> Unit,
    deletionProgress: DeletionProgress = DeletionProgress.Idle,
    filterCriteria: WorkoutFilterCriteria = WorkoutFilterCriteria(),
    allWorkouts: List<WorkoutData> = workouts,
    onApplyFilterCriteria: (WorkoutFilterCriteria) -> Unit = {},
    onClearAllFilters: () -> Unit = {},
    onUpdateFilterCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit = {},
    onClusterClick: ((Long) -> Unit)? = null,
    onMarkFinished: (Long) -> Unit = {},
    knownLocations: List<KnownLocationItem> = emptyList(),
    availableClusters: List<WorkoutCluster> = emptyList(),
    workoutCardPreferences: WorkoutCardSectionPreferences = WorkoutCardSectionPreferences(),
    workoutSectionsOrder: List<WorkoutSectionType> = WorkoutSectionType.DEFAULT_ORDER,
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null
) {
    val bikeWorkouts = remember(workouts) { workouts.filter { it.bSportType == BSportType.BIKE } }
    val runWorkouts = remember(workouts) { workouts.filter { it.bSportType == BSportType.RUN } }
    val otherWorkouts = remember(workouts) { workouts.filter { it.bSportType == BSportType.UNKNOWN } }
    val listSet = WorkoutTabsListSet(
        all = workouts, bike = bikeWorkouts, run = runWorkouts, other = otherWorkouts,
        allState = allListState, bikeState = bikeListState, runState = runListState, otherState = otherListState
    )
    WorkoutTabsScrollEffects(listSet = listSet, sortOrder = sortOrder, scrollToTop = scrollToTop)

    val modalState = rememberWorkoutTabsModalState()
    WorkoutTabsModalHost(
        workouts = workouts, allWorkouts = allWorkouts, currentPage = pagerState.currentPage,
        filterCriteria = filterCriteria, knownLocations = knownLocations, deletionProgress = deletionProgress,
        modalState = modalState, onApplyFilterCriteria = onApplyFilterCriteria,
        onClearAllFilters = onClearAllFilters, onDeleteConfirmed = onDeleteConfirmed,
        onDeleteOldWorkouts = onDeleteOldWorkouts
    )

    val headerConfig = WorkoutTabsHeaderConfig(
        allWorkouts = allWorkouts, isCompactView = isCompactView, onToggleCompactView = onToggleCompactView,
        sortOrder = sortOrder, onSortOrderChange = onSortOrderChange,
        onDeleteOldWorkoutsClicked = { modalState.showDeleteOldWorkoutsDialog = true },
        onFilterClicked = { modalState.showFilterBottomSheet = true }, filterCriteria = filterCriteria,
        onUpdateFilterCriteria = onUpdateFilterCriteria, onClearAllFilters = onClearAllFilters,
        onMenuClick = onMenuClick, onBackClick = onBackClick
    )
    val cardConfig = WorkoutTabsCardConfig(
        isPlayServiceAvailable = isPlayServiceAvailable, onExportWorkoutTo = onExportWorkoutTo,
        onSaveAsRoute = onSaveAsRoute, onDeleteRequest = { id -> modalState.workoutIdToDelete = id },
        onEditWorkout = onEditWorkout, onMapClick = onMapClick, onSectionClick = onSectionClick,
        onShareMapSnapshot = onShareMapSnapshot, isCompactView = isCompactView,
        onClusterClick = onClusterClick, onMarkFinished = onMarkFinished,
        workoutCardPreferences = workoutCardPreferences, workoutSectionsOrder = workoutSectionsOrder
    )
    WorkoutTabsScaffold(
        pagerState = pagerState, headerExpandTrigger = headerExpandTrigger,
        listSet = listSet, headerConfig = headerConfig, cardConfig = cardConfig
    )
}

private class WorkoutTabsModalState(
    showFilterState: MutableState<Boolean>,
    deleteIdState: MutableState<Long>,
    showDeleteOldState: MutableState<Boolean>
) {
    var showFilterBottomSheet by showFilterState
    var workoutIdToDelete by deleteIdState
    var showDeleteOldWorkoutsDialog by showDeleteOldState
}

@Composable
private fun rememberWorkoutTabsModalState(): WorkoutTabsModalState {
    val showFilterState = rememberSaveable { mutableStateOf(false) }
    val deleteIdState = remember { mutableLongStateOf(-1L) }
    val showDeleteOldState = rememberSaveable { mutableStateOf(false) }
    return remember(showFilterState, deleteIdState, showDeleteOldState) {
        WorkoutTabsModalState(showFilterState, deleteIdState, showDeleteOldState)
    }
}

private const val TAB_BIKE_INDEX = 1
private const val TAB_RUN_INDEX = 2
private const val TAB_OTHER_INDEX = 3

private data class WorkoutTabsListSet(
    val all: List<WorkoutData>,
    val bike: List<WorkoutData>,
    val run: List<WorkoutData>,
    val other: List<WorkoutData>,
    val allState: LazyListState,
    val bikeState: LazyListState,
    val runState: LazyListState,
    val otherState: LazyListState
)

private data class WorkoutTabsHeaderConfig(
    val allWorkouts: List<WorkoutData>,
    val isCompactView: Boolean,
    val onToggleCompactView: () -> Unit,
    val sortOrder: WorkoutSortOrder,
    val onSortOrderChange: (WorkoutSortOrder) -> Unit,
    val onDeleteOldWorkoutsClicked: () -> Unit,
    val onFilterClicked: () -> Unit,
    val filterCriteria: WorkoutFilterCriteria,
    val onUpdateFilterCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit,
    val onClearAllFilters: () -> Unit,
    val onMenuClick: (() -> Unit)?,
    val onBackClick: (() -> Unit)?
)

private data class WorkoutTabsCardConfig(
    val isPlayServiceAvailable: Boolean,
    val onExportWorkoutTo: (Long, FileFormat) -> Unit,
    val onSaveAsRoute: (WorkoutData) -> Unit,
    val onDeleteRequest: (Long) -> Unit,
    val onEditWorkout: (Long) -> Unit,
    val onMapClick: (WorkoutData) -> Unit,
    val onSectionClick: ((WorkoutData, WorkoutSectionType) -> Unit)?,
    val onShareMapSnapshot: ((WorkoutData) -> Unit)?,
    val isCompactView: Boolean,
    val onClusterClick: ((Long) -> Unit)?,
    val onMarkFinished: (Long) -> Unit,
    val workoutCardPreferences: WorkoutCardSectionPreferences,
    val workoutSectionsOrder: List<WorkoutSectionType>
)

@Composable
private fun WorkoutTabsScrollEffects(
    listSet: WorkoutTabsListSet,
    sortOrder: WorkoutSortOrder,
    scrollToTop: Boolean
) {
    LaunchedEffect(scrollToTop, sortOrder) {
        if (scrollToTop) {
            listSet.allState.scrollToItem(0)
            listSet.bikeState.scrollToItem(0)
            listSet.runState.scrollToItem(0)
            listSet.otherState.scrollToItem(0)
        }
    }

    PreserveTopOnPrependEffect(listState = listSet.allState, workouts = listSet.all, sortOrder = sortOrder)
    PreserveTopOnPrependEffect(listState = listSet.bikeState, workouts = listSet.bike, sortOrder = sortOrder)
    PreserveTopOnPrependEffect(listState = listSet.runState, workouts = listSet.run, sortOrder = sortOrder)
    PreserveTopOnPrependEffect(listState = listSet.otherState, workouts = listSet.other, sortOrder = sortOrder)
}

@Composable
private fun WorkoutTabsScaffold(
    pagerState: PagerState,
    headerExpandTrigger: Int,
    listSet: WorkoutTabsListSet,
    headerConfig: WorkoutTabsHeaderConfig,
    cardConfig: WorkoutTabsCardConfig
) {
    val tabs = listOf(
        stringResource(R.string.workout_summaries_tab_all),
        stringResource(R.string.workout_summaries_tab_bike),
        stringResource(R.string.workout_summaries_tab_run),
        stringResource(R.string.workout_summaries_tab_other)
    )
    val chipsRowHeight = if (headerConfig.filterCriteria.isNotEmpty) 40.dp else 0.dp
    val headerContentHeight = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT + chipsRowHeight

    // Shared collapsible tab-header container (ATT-10029): includes statusBarHeight in appBarMaxHeightPx
    // with no pinned status-bar scrim, sliding the entire primaryContainer header away transparently on scroll.
    CollapsingTabHeaderScaffold(
        headerContentHeight = headerContentHeight,
        expandHeaderKey = pagerState.currentPage to headerExpandTrigger,
        header = {
            WorkoutTabsHeader(
                tabs = tabs,
                pagerState = pagerState,
                allWorkouts = headerConfig.allWorkouts,
                isCompactView = headerConfig.isCompactView,
                onToggleCompactView = headerConfig.onToggleCompactView,
                sortOrder = headerConfig.sortOrder,
                onSortOrderChange = headerConfig.onSortOrderChange,
                onDeleteOldWorkoutsClicked = headerConfig.onDeleteOldWorkoutsClicked,
                onFilterClicked = headerConfig.onFilterClicked,
                filterCriteria = headerConfig.filterCriteria,
                onUpdateFilterCriteria = headerConfig.onUpdateFilterCriteria,
                onClearAllFilters = headerConfig.onClearAllFilters,
                onMenuClick = headerConfig.onMenuClick,
                onBackClick = headerConfig.onBackClick
            )
        }
    ) { headerState ->
        WorkoutTabsPager(
            pagerState = pagerState,
            listSet = listSet,
            cardConfig = cardConfig,
            appBarOffsetPx = headerState.appBarOffsetPx,
            headerHeightPx = headerState.appBarMaxHeightPx.toFloat()
        )
    }
}

@Composable
private fun WorkoutTabsModalHost(
    workouts: List<WorkoutData>,
    allWorkouts: List<WorkoutData>,
    currentPage: Int,
    filterCriteria: WorkoutFilterCriteria,
    knownLocations: List<KnownLocationItem>,
    deletionProgress: DeletionProgress,
    modalState: WorkoutTabsModalState,
    onApplyFilterCriteria: (WorkoutFilterCriteria) -> Unit,
    onClearAllFilters: () -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onDeleteOldWorkouts: (Int) -> Unit
) {
    val activeBSportType = when (currentPage) {
        TAB_BIKE_INDEX -> BSportType.BIKE
        TAB_RUN_INDEX -> BSportType.RUN
        TAB_OTHER_INDEX -> BSportType.UNKNOWN
        else -> null
    }

    if (modalState.showFilterBottomSheet) {
        WorkoutFilterBottomSheet(
            criteria = filterCriteria,
            allWorkouts = allWorkouts,
            onApplyCriteria = onApplyFilterCriteria,
            onClearAll = onClearAllFilters,
            onDismissRequest = { modalState.showFilterBottomSheet = false },
            activeBSportType = activeBSportType,
            knownLocations = knownLocations
        )
    }

    val workoutToDelete = remember(modalState.workoutIdToDelete, workouts) {
        workouts.find { it.id == modalState.workoutIdToDelete }
    }
    var daysToConfirmDelete by rememberSaveable { mutableStateOf<Int?>(null) }

    WorkoutTabsDeleteDialogs(
        workoutToDelete = workoutToDelete,
        onClearDeleteTarget = { modalState.workoutIdToDelete = -1L },
        onDeleteConfirmed = onDeleteConfirmed,
        showDeleteOldWorkoutsDialog = modalState.showDeleteOldWorkoutsDialog,
        onDismissDeleteOldWorkouts = { modalState.showDeleteOldWorkoutsDialog = false },
        daysToConfirmDelete = daysToConfirmDelete,
        onDaysToConfirmChange = { daysToConfirmDelete = it },
        onDeleteOldWorkouts = onDeleteOldWorkouts,
        deletionProgress = deletionProgress
    )

    val reportInternalModal = LocalWorkoutListModalReporter.current
    val hasDeleteModal = workoutToDelete != null ||
        modalState.showDeleteOldWorkoutsDialog ||
        daysToConfirmDelete != null
    val hasInternalModal = modalState.showFilterBottomSheet ||
        hasDeleteModal ||
        deletionProgress !is DeletionProgress.Idle
    LaunchedEffect(hasInternalModal, reportInternalModal) {
        reportInternalModal(hasInternalModal)
    }
    DisposableEffect(reportInternalModal) {
        onDispose { reportInternalModal(false) }
    }
}

@Composable
private fun WorkoutTabsDeleteDialogs(
    workoutToDelete: WorkoutData?,
    onClearDeleteTarget: () -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    showDeleteOldWorkoutsDialog: Boolean,
    onDismissDeleteOldWorkouts: () -> Unit,
    daysToConfirmDelete: Int?,
    onDaysToConfirmChange: (Int?) -> Unit,
    onDeleteOldWorkouts: (Int) -> Unit,
    deletionProgress: DeletionProgress
) {
    if (workoutToDelete != null) {
        WorkoutDeleteDialog(
            workout = workoutToDelete,
            onConfirm = onDeleteConfirmed,
            onDismiss = onClearDeleteTarget
        )
    }

    if (showDeleteOldWorkoutsDialog) {
        DeleteOldWorkoutsDialog(
            onConfirm = { daysToKeep ->
                onDismissDeleteOldWorkouts()
                onDaysToConfirmChange(daysToKeep)
            },
            onDismiss = onDismissDeleteOldWorkouts
        )
    }

    daysToConfirmDelete?.let { days ->
        com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog(
            title = stringResource(R.string.deleteOldWorkouts),
            message = stringResource(R.string.really_delete_old_workouts_format, days),
            onConfirm = {
                onDeleteOldWorkouts(days)
                onDaysToConfirmChange(null)
            },
            onDismiss = { onDaysToConfirmChange(null) }
        )
    }

    WorkoutDeletionProgressDialog(progress = deletionProgress)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutTabsHeader(
    tabs: List<String>,
    pagerState: PagerState,
    allWorkouts: List<WorkoutData>,
    isCompactView: Boolean,
    onToggleCompactView: () -> Unit,
    sortOrder: WorkoutSortOrder,
    onSortOrderChange: (WorkoutSortOrder) -> Unit,
    onDeleteOldWorkoutsClicked: () -> Unit,
    onFilterClicked: () -> Unit,
    filterCriteria: WorkoutFilterCriteria,
    onUpdateFilterCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit,
    onClearAllFilters: () -> Unit,
    onMenuClick: (() -> Unit)?,
    onBackClick: (() -> Unit)?
) {
    val scope = rememberCoroutineScope()
    WorkoutTabsTitleRow(
        isCompactView = isCompactView,
        onToggleCompactView = onToggleCompactView,
        sortOrder = sortOrder,
        onSortOrderChange = onSortOrderChange,
        onDeleteOldWorkoutsClicked = onDeleteOldWorkoutsClicked,
        onFilterClicked = onFilterClicked,
        filterCriteria = filterCriteria,
        onMenuClick = onMenuClick,
        onBackClick = onBackClick
    )
    PrimaryScrollableTabRow(
        selectedTabIndex = pagerState.currentPage,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        divider = {}
    ) {
        tabs.forEachIndexed { index, title ->
            Tab(
                selected = pagerState.currentPage == index,
                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                text = { Text(text = title) }
            )
        }
    }
    if (filterCriteria.isNotEmpty) {
        WorkoutTabsActiveFiltersStrip(
            filterCriteria = filterCriteria,
            allWorkouts = allWorkouts,
            onUpdateFilterCriteria = onUpdateFilterCriteria,
            onClearAllFilters = onClearAllFilters
        )
    }
}

@Composable
private fun WorkoutTabsTitleRow(
    isCompactView: Boolean,
    onToggleCompactView: () -> Unit,
    sortOrder: WorkoutSortOrder,
    onSortOrderChange: (WorkoutSortOrder) -> Unit,
    onDeleteOldWorkoutsClicked: () -> Unit,
    onFilterClicked: () -> Unit,
    filterCriteria: WorkoutFilterCriteria,
    onMenuClick: (() -> Unit)?,
    onBackClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (onBackClick != null) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            } else if (onMenuClick != null) {
                IconButton(onClick = onMenuClick) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.navigation_drawer_open),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Text(
                text = stringResource(R.string.tab_workouts),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        WorkoutListActions(
            isCompactView = isCompactView,
            onToggleCompactView = onToggleCompactView,
            sortOrder = sortOrder,
            onSortOrderChange = onSortOrderChange,
            onDeleteOldWorkoutsClicked = onDeleteOldWorkoutsClicked,
            onFilterClicked = onFilterClicked,
            isFilterActive = filterCriteria.isNotEmpty,
            activeFilterCount = filterCriteria.activeFilterCount,
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun WorkoutTabsActiveFiltersStrip(
    filterCriteria: WorkoutFilterCriteria,
    allWorkouts: List<WorkoutData>,
    onUpdateFilterCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit,
    onClearAllFilters: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        val sportName = remember(filterCriteria.sportTypeId, allWorkouts) {
            filterCriteria.sportTypeId?.let { id ->
                allWorkouts.find { it.sportId == id }?.sportName
            }
        }
        val equipName = remember(filterCriteria.equipmentId, allWorkouts) {
            filterCriteria.equipmentId?.let { id ->
                allWorkouts.find { it.equipmentId == id }?.equipmentName
            }
        }
        ActiveFilterChipsRow(
            criteria = filterCriteria,
            onUpdateCriteria = onUpdateFilterCriteria,
            onClearAll = onClearAllFilters,
            sportName = sportName,
            equipmentName = equipName
        )
    }
}

@Composable
private fun WorkoutTabsPager(
    pagerState: PagerState,
    listSet: WorkoutTabsListSet,
    cardConfig: WorkoutTabsCardConfig,
    appBarOffsetPx: Int,
    headerHeightPx: Float
) {
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = true,
        verticalAlignment = Alignment.Top
    ) { pageIndex ->
        val filteredWorkouts = when (pageIndex) {
            TAB_BIKE_INDEX -> listSet.bike
            TAB_RUN_INDEX -> listSet.run
            TAB_OTHER_INDEX -> listSet.other
            else -> listSet.all
        }
        val scrollState = when (pageIndex) {
            TAB_BIKE_INDEX -> listSet.bikeState
            TAB_RUN_INDEX -> listSet.runState
            TAB_OTHER_INDEX -> listSet.otherState
            else -> listSet.allState
        }

        WorkoutList(
            scrollState = scrollState,
            workouts = filteredWorkouts,
            isPlayServiceAvailable = cardConfig.isPlayServiceAvailable,
            onExportWorkout = cardConfig.onExportWorkoutTo,
            onSaveAsRoute = cardConfig.onSaveAsRoute,
            onDeleteRequest = cardConfig.onDeleteRequest,
            onEditWorkout = cardConfig.onEditWorkout,
            onMapClick = cardConfig.onMapClick,
            onSectionClick = cardConfig.onSectionClick,
            onShareMapSnapshot = cardConfig.onShareMapSnapshot,
            isCompactView = cardConfig.isCompactView,
            appBarOffsetPx = appBarOffsetPx,
            headerHeightPx = headerHeightPx,
            onClusterClick = cardConfig.onClusterClick,
            onMarkFinished = cardConfig.onMarkFinished,
            workoutCardPreferences = cardConfig.workoutCardPreferences,
            workoutSectionsOrder = cardConfig.workoutSectionsOrder
        )
    }
}

private class TopWorkoutTracker(var topId: Long? = null)

/**
 * Keeps [listState] anchored at index 0 under [WorkoutSortOrder.DATE] when a newer workout is
 * prepended while the viewport is at the top of the list (preventing Compose's key-anchored
 * scroll restoration from shifting index 0 -> 1, ATT-10871 / REQ-WKO-046.1).
 */
@Composable
private fun PreserveTopOnPrependEffect(
    listState: LazyListState,
    workouts: List<WorkoutData>,
    sortOrder: WorkoutSortOrder
) {
    val tracker = remember(listState) { TopWorkoutTracker() }
    val currentWorkouts by rememberUpdatedState(workouts)
    val currentTopId = workouts.firstOrNull()?.id

    LaunchedEffect(listState, currentTopId, sortOrder) {
        val prevTopId = tracker.topId
        tracker.topId = currentTopId
        val isCandidatePrepend = prevTopId != null && currentTopId != null && currentTopId != prevTopId
        if (sortOrder != WorkoutSortOrder.DATE || !isCandidatePrepend) {
            return@LaunchedEffect
        }
        val list = currentWorkouts
        val prevTopNewIndex = list.indexOfFirst { it.id == prevTopId }
        if (prevTopNewIndex <= 0) {
            return@LaunchedEffect
        }
        val isPreLayoutAtTop =
            listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset == 0
        val isPostLayoutShiftedToPrevTop =
            listState.firstVisibleItemIndex == prevTopNewIndex &&
                listState.firstVisibleItemScrollOffset == 0 &&
                listState.layoutInfo.visibleItemsInfo.any {
                    it.index == prevTopNewIndex && it.key == prevTopId
                }
        if (isPreLayoutAtTop || isPostLayoutShiftedToPrevTop) {
            listState.scrollToItem(0)
        }
    }
}
