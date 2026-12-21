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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
    val tabs = listOf(
        stringResource(R.string.workout_summaries_tab_all),
        stringResource(R.string.workout_summaries_tab_bike),
        stringResource(R.string.workout_summaries_tab_run),
        stringResource(R.string.workout_summaries_tab_other)
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(scrollToTop, sortOrder) {
        if (scrollToTop) {
            allListState.scrollToItem(0)
            bikeListState.scrollToItem(0)
            runListState.scrollToItem(0)
            otherListState.scrollToItem(0)
        }
    }

    var showFilterBottomSheet by rememberSaveable { mutableStateOf(false) }

    val activeBSportType = when (pagerState.currentPage) {
        1 -> BSportType.BIKE
        2 -> BSportType.RUN
        3 -> BSportType.UNKNOWN
        else -> null
    }

    if (showFilterBottomSheet) {
        WorkoutFilterBottomSheet(
            criteria = filterCriteria,
            allWorkouts = allWorkouts,
            onApplyCriteria = onApplyFilterCriteria,
            onClearAll = onClearAllFilters,
            onDismissRequest = { showFilterBottomSheet = false },
            activeBSportType = activeBSportType,
            knownLocations = knownLocations
        )
    }

    // Dynamic content height of the collapsible header (excluding status bar, added by CollapsingTabHeaderScaffold)
    val chipsRowHeight = if (filterCriteria.isNotEmpty) 40.dp else 0.dp
    val headerContentHeight = LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT + chipsRowHeight

    var workoutIdToDelete by remember { mutableLongStateOf(-1L) }
    val workoutToDelete = remember(workoutIdToDelete, workouts) {
        workouts.find { it.id == workoutIdToDelete }
    }

    if (workoutToDelete != null) {
        WorkoutDeleteDialog(
            workout = workoutToDelete,
            onConfirm = onDeleteConfirmed,
            onDismiss = { workoutIdToDelete = -1L }
        )
    }

    var showDeleteOldWorkoutsDialog by rememberSaveable { mutableStateOf(false) }
    var daysToConfirmDelete by rememberSaveable { mutableStateOf<Int?>(null) }

    if (showDeleteOldWorkoutsDialog) {
        DeleteOldWorkoutsDialog(
            onConfirm = { daysToKeep ->
                showDeleteOldWorkoutsDialog = false
                daysToConfirmDelete = daysToKeep
            },
            onDismiss = { showDeleteOldWorkoutsDialog = false }
        )
    }

    daysToConfirmDelete?.let { days ->
        com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog(
            title = stringResource(R.string.deleteOldWorkouts),
            message = stringResource(R.string.really_delete_old_workouts_format, days),
            onConfirm = {
                onDeleteOldWorkouts(days)
                daysToConfirmDelete = null
            },
            onDismiss = { daysToConfirmDelete = null }
        )
    }

    WorkoutDeletionProgressDialog(progress = deletionProgress)

    val reportInternalModal = LocalWorkoutListModalReporter.current
    val hasDeleteModal = workoutToDelete != null ||
        showDeleteOldWorkoutsDialog ||
        daysToConfirmDelete != null
    val hasInternalModal = showFilterBottomSheet ||
        hasDeleteModal ||
        deletionProgress !is DeletionProgress.Idle
    LaunchedEffect(hasInternalModal, reportInternalModal) {
        reportInternalModal(hasInternalModal)
    }
    DisposableEffect(reportInternalModal) {
        onDispose { reportInternalModal(false) }
    }

    // Shared collapsible tab-header container (ATT-10029): includes statusBarHeight in appBarMaxHeightPx
    // with no pinned status-bar scrim, sliding the entire primaryContainer header away transparently on scroll.
    CollapsingTabHeaderScaffold(
        headerContentHeight = headerContentHeight,
        expandHeaderKey = pagerState.currentPage,
        header = {
            // --- Heading Row with Sort Button ---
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
                    onDeleteOldWorkoutsClicked = { showDeleteOldWorkoutsDialog = true },
                    onFilterClicked = { showFilterBottomSheet = true },
                    isFilterActive = filterCriteria.isNotEmpty,
                    activeFilterCount = filterCriteria.activeFilterCount,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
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

            // Active Filter Chips Strip (ATT-128)
            if (filterCriteria.isNotEmpty) {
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
        }
    ) { headerState ->
        // THE CONTENT (Full screen)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = true,
            verticalAlignment = Alignment.Top
        ) { pageIndex ->
            val filteredWorkouts = when (pageIndex) {
                1 -> workouts.filter { it.bSportType == BSportType.BIKE }
                2 -> workouts.filter { it.bSportType == BSportType.RUN }
                3 -> workouts.filter { it.bSportType == BSportType.UNKNOWN }
                else -> workouts
            }
            val scrollState = when (pageIndex) {
                1 -> bikeListState
                2 -> runListState
                3 -> otherListState
                else -> allListState
            }

            WorkoutList(
                scrollState = scrollState,
                workouts = filteredWorkouts,
                isPlayServiceAvailable = isPlayServiceAvailable,
                onExportWorkout = onExportWorkoutTo,
                onSaveAsRoute = onSaveAsRoute,
                onDeleteRequest = { id -> workoutIdToDelete = id },
                onEditWorkout = onEditWorkout,
                onMapClick = onMapClick,
                onSectionClick = onSectionClick,
                onShareMapSnapshot = onShareMapSnapshot,
                isCompactView = isCompactView,
                // Use a Spacer or contentPadding that reacts to the offset
                appBarOffsetPx = headerState.appBarOffsetPx,
                headerHeightPx = headerState.appBarMaxHeightPx.toFloat(),
                onClusterClick = onClusterClick,
                onMarkFinished = onMarkFinished,
                workoutCardPreferences = workoutCardPreferences,
                workoutSectionsOrder = workoutSectionsOrder
            )
        }
    }
}
