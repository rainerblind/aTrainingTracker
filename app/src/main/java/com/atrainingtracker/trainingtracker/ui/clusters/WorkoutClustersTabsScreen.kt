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
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterActionButton
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.util.MigrationStatus
import kotlinx.coroutines.launch

private const val DISABLED_ALPHA = 0.38f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutClustersTabsScreen(
    viewModel: WorkoutClustersViewModel,
    pagerState: PagerState,
    allListState: LazyListState,
    bikeListState: LazyListState,
    runListState: LazyListState,
    otherListState: LazyListState,
    unclusteredListState: LazyListState,
    onClusterClick: (WorkoutCluster) -> Unit,
    onWorkoutClick: (WorkoutData) -> Unit,
    onHitCountClick: (WorkoutCluster) -> Unit,
    onAddClick: () -> Unit,
    onDeleteRequest: (WorkoutCluster) -> Unit,
    migrationStatus: MigrationStatus? = null,
    onNavigateToAdvancedSettings: () -> Unit = {},
    onMergeRequest: (WorkoutCluster) -> Unit = {},
    onMenuClick: (() -> Unit)? = null,
    onBackClick: (() -> Unit)? = null
) {
    val uiData = collectWorkoutClustersTabsData(viewModel)
    var showFilterBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    WorkoutClustersTabsDialogs(
        showInfoDialog, { showInfoDialog = false }, { showInfoDialog = false; onNavigateToAdvancedSettings() },
        showFilterBottomSheet, { showFilterBottomSheet = false }, uiData.filterCriteria,
        uiData.availableEquipment, uiData.knownLocations,
        { viewModel.setFilterCriteria(it) }, { viewModel.clearFilterCriteria() }
    )
    val tabs = rememberClusterTabs()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val (headerHeightDp, connection) = rememberClusterTabsHeaderConnection(uiData.filterCriteria.isNotEmpty)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.nestedScroll(connection)) {
            WorkoutClustersPagerContent(
                tabs, pagerState, allListState, bikeListState, runListState, otherListState, unclusteredListState,
                uiData.sortedClustersBySport, uiData.unclusteredWorkouts, uiData.filterCriteria, viewModel,
                connection.appBarOffset, headerHeightDp, density,
                onClusterClick, onWorkoutClick, onDeleteRequest, onHitCountClick, onMergeRequest
            )
            migrationStatus?.let { status ->
                MigrationProgressBanner(status = status, headerHeightDp = headerHeightDp)
            }
            WorkoutClustersCollapsingHeader(
                tabs, pagerState, connection.appBarOffset, uiData.sortOrder, uiData.isLocationAvailable,
                uiData.filterCriteria, onBackClick, onMenuClick, { showInfoDialog = true },
                { viewModel.setSortOrder(it) }, { showFilterBottomSheet = true },
                { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                { viewModel.updateFilterCriteria(it) }, { viewModel.clearFilterCriteria() }
            )
            FloatingActionButton(
                onClick = onAddClick,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).navigationBarsPadding()
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.text_new))
            }
        }
    }
}

private data class WorkoutClustersTabsUiData(
    val sortedClustersBySport: Map<BSportType?, List<WorkoutCluster>>,
    val unclusteredWorkouts: List<WorkoutData>,
    val filterCriteria: ClusterFilterCriteria,
    val availableEquipment: List<String>,
    val sortOrder: ClusterSortOrder,
    val isLocationAvailable: Boolean,
    val knownLocations: List<KnownLocationItem>
)

@Composable
private fun collectWorkoutClustersTabsData(viewModel: WorkoutClustersViewModel): WorkoutClustersTabsUiData {
    val clusters by viewModel.allClusters.collectAsStateWithLifecycle()
    val unclusteredWorkouts by viewModel.unclusteredWorkouts.collectAsStateWithLifecycle()
    val filterCriteria by viewModel.filterCriteria.collectAsStateWithLifecycle()
    val availableEquipment by viewModel.availableEquipment.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val currentLocation by viewModel.currentLocation.collectAsStateWithLifecycle()
    val isLocationAvailable by viewModel.isLocationAvailable.collectAsStateWithLifecycle()
    val knownLocations by viewModel.knownLocations.collectAsStateWithLifecycle()
    val clusterStats by viewModel.clusterStats.collectAsStateWithLifecycle()
    val linkedEquipmentBySport by viewModel.linkedEquipmentBySport.collectAsStateWithLifecycle()
    val sortedClustersBySport = remember(
        clusters, filterCriteria, sortOrder, currentLocation, clusterStats, linkedEquipmentBySport
    ) {
        buildSortedClustersBySport(
            clusters = clusters,
            filterCriteria = filterCriteria,
            sortOrder = sortOrder,
            currentLocation = currentLocation,
            clusterStats = clusterStats,
            linkedEquipmentBySport = linkedEquipmentBySport,
            sortFn = viewModel::sortClusters
        )
    }
    return WorkoutClustersTabsUiData(
        sortedClustersBySport = sortedClustersBySport,
        unclusteredWorkouts = unclusteredWorkouts,
        filterCriteria = filterCriteria,
        availableEquipment = availableEquipment,
        sortOrder = sortOrder,
        isLocationAvailable = isLocationAvailable,
        knownLocations = knownLocations
    )
}

@Composable
private fun rememberClusterTabsHeaderConnection(
    isFilterActive: Boolean
): Pair<Dp, CollapsingAppBarNestedScrollConnection> {
    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerHeightDp = statusBarHeight + LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT +
        if (isFilterActive) 40.dp else 0.dp
    val headerHeightPx = with(density) { headerHeightDp.roundToPx() }
    val connection = remember(headerHeightPx) { CollapsingAppBarNestedScrollConnection(headerHeightPx) }
    return headerHeightDp to connection
}

@Composable
private fun WorkoutClustersTabsDialogs(
    showInfoDialog: Boolean,
    onDismissInfo: () -> Unit,
    onNavigateToAdvancedSettings: () -> Unit,
    showFilterBottomSheet: Boolean,
    onDismissFilter: () -> Unit,
    filterCriteria: ClusterFilterCriteria,
    availableEquipment: List<String>,
    knownLocations: List<KnownLocationItem>,
    onApplyCriteria: (ClusterFilterCriteria) -> Unit,
    onClearAll: () -> Unit
) {
    if (showInfoDialog) {
        ClusterInfoDialog(
            onDismissRequest = onDismissInfo,
            onNavigateToAdvancedSettings = onNavigateToAdvancedSettings
        )
    }
    if (showFilterBottomSheet) {
        ClusterFilterBottomSheet(
            criteria = filterCriteria,
            availableEquipment = availableEquipment,
            onApplyCriteria = onApplyCriteria,
            onClearAll = onClearAll,
            onDismissRequest = onDismissFilter,
            knownLocations = knownLocations
        )
    }
}

@Composable
private fun rememberClusterTabs(): List<Pair<String, BSportType?>> = listOf(
    stringResource(R.string.sport_type_tab_all) to null,
    stringResource(R.string.sport_type_tab_bike) to BSportType.BIKE,
    stringResource(R.string.sport_type_tab_run) to BSportType.RUN,
    stringResource(R.string.sport_type_tab_unknown) to BSportType.UNKNOWN,
    stringResource(R.string.unclustered) to null
)

private fun buildSortedClustersBySport(
    clusters: List<WorkoutCluster>,
    filterCriteria: ClusterFilterCriteria,
    sortOrder: ClusterSortOrder,
    currentLocation: com.google.android.gms.maps.model.LatLng?,
    clusterStats: Map<Long, com.atrainingtracker.trainingtracker.database.WorkoutClusterStats>,
    linkedEquipmentBySport: Map<Long, Set<String>>,
    sortFn: (List<WorkoutCluster>, ClusterSortOrder, com.google.android.gms.maps.model.LatLng?) -> List<WorkoutCluster>
): Map<BSportType?, List<WorkoutCluster>> {
    val filteredAll = if (filterCriteria.isEmpty) {
        clusters
    } else {
        clusters.filter { cluster ->
            val linkedEquipment = linkedEquipmentBySport[cluster.probableSportId] ?: emptySet()
            val elevation = clusterStats[cluster.id]?.avgAscentMeters?.toDouble() ?: 0.0
            filterCriteria.matches(cluster, linkedEquipment, elevation)
        }
    }
    val sortedAll = sortFn(filteredAll, sortOrder, currentLocation)
    return mapOf(
        null to sortedAll,
        BSportType.BIKE to sortedAll.filter { it.bSportType == BSportType.BIKE },
        BSportType.RUN to sortedAll.filter { it.bSportType == BSportType.RUN },
        BSportType.UNKNOWN to sortedAll.filter { it.bSportType == BSportType.UNKNOWN }
    )
}

@Composable
private fun WorkoutClustersPagerContent(
    tabs: List<Pair<String, BSportType?>>,
    pagerState: PagerState,
    allListState: LazyListState,
    bikeListState: LazyListState,
    runListState: LazyListState,
    otherListState: LazyListState,
    unclusteredListState: LazyListState,
    sortedClustersBySport: Map<BSportType?, List<WorkoutCluster>>,
    unclusteredWorkouts: List<WorkoutData>,
    filterCriteria: ClusterFilterCriteria,
    viewModel: WorkoutClustersViewModel,
    appBarOffsetPx: Int,
    headerHeightDp: Dp,
    density: androidx.compose.ui.unit.Density,
    onClusterClick: (WorkoutCluster) -> Unit,
    onWorkoutClick: (WorkoutData) -> Unit,
    onDeleteRequest: (WorkoutCluster) -> Unit,
    onHitCountClick: (WorkoutCluster) -> Unit,
    onMergeRequest: (WorkoutCluster) -> Unit
) {
    val unclusteredIndex = tabs.size - 1
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = true,
        verticalAlignment = Alignment.Top
    ) { pageIndex ->
        val isUnclusteredTab = pageIndex == unclusteredIndex
        val currentSport = tabs[pageIndex].second
        val listState = when {
            isUnclusteredTab -> unclusteredListState
            currentSport == BSportType.BIKE -> bikeListState
            currentSport == BSportType.RUN -> runListState
            currentSport == BSportType.UNKNOWN -> otherListState
            else -> allListState
        }
        if (isUnclusteredTab) {
            UnclusteredWorkoutsList(
                workouts = unclusteredWorkouts,
                viewModel = viewModel,
                onWorkoutClick = onWorkoutClick,
                scrollState = listState,
                appBarOffsetPx = appBarOffsetPx,
                headerHeightDp = headerHeightDp,
                density = density,
                emptyMessage = stringResource(R.string.no_unclustered_workouts)
            )
        } else {
            val emptyMessage = when {
                filterCriteria.isNotEmpty -> stringResource(R.string.filter_no_matching_clusters)
                currentSport == null -> stringResource(R.string.absolutely_no_clusters_available)
                else -> stringResource(R.string.no_clusters_available, tabs[pageIndex].first)
            }
            WorkoutClustersList(
                clusters = sortedClustersBySport[currentSport].orEmpty(),
                viewModel = viewModel,
                onClusterClick = onClusterClick,
                onDeleteRequest = onDeleteRequest,
                onHitCountClick = onHitCountClick,
                scrollState = listState,
                appBarOffsetPx = appBarOffsetPx,
                headerHeightDp = headerHeightDp,
                density = density,
                emptyMessage = emptyMessage,
                onMergeRequest = onMergeRequest
            )
        }
    }
}

@Composable
private fun MigrationProgressBanner(
    status: MigrationStatus,
    headerHeightDp: Dp
) {
    Surface(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .padding(top = headerHeightDp + 16.dp)
            .fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = status.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            status.phases.forEachIndexed { index, phase ->
                if (index > 0) Spacer(modifier = Modifier.height(16.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            progress = { phase.progress },
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.migration_phase_label, phase.id, phase.message),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (phase.progress < 1.0f) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                    LinearProgressIndicator(
                        progress = { phase.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = if (phase.progress >= 1.0f) {
                            MaterialTheme.colorScheme.outline
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutClustersCollapsingHeader(
    tabs: List<Pair<String, BSportType?>>,
    pagerState: PagerState,
    appBarOffset: Int,
    sortOrder: ClusterSortOrder,
    isLocationAvailable: Boolean,
    filterCriteria: ClusterFilterCriteria,
    onBackClick: (() -> Unit)?,
    onMenuClick: (() -> Unit)?,
    onShowInfo: () -> Unit,
    onSelectSortOrder: (ClusterSortOrder) -> Unit,
    onOpenFilter: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onUpdateFilterCriteria: ((ClusterFilterCriteria) -> ClusterFilterCriteria) -> Unit,
    onClearFilters: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().offset { IntOffset(0, appBarOffset) },
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column {
            WorkoutClustersHeaderTitleBar(
                sortOrder = sortOrder,
                isLocationAvailable = isLocationAvailable,
                filterCriteria = filterCriteria,
                onBackClick = onBackClick,
                onMenuClick = onMenuClick,
                onShowInfo = onShowInfo,
                onSelectSortOrder = onSelectSortOrder,
                onOpenFilter = onOpenFilter
            )
            PrimaryScrollableTabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                divider = {}
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { onSelectTab(index) },
                        text = { Text(text = tab.first) }
                    )
                }
            }
            if (filterCriteria.isNotEmpty) {
                WorkoutClustersActiveFiltersBar(
                    filterCriteria = filterCriteria,
                    onUpdateFilterCriteria = onUpdateFilterCriteria,
                    onClearFilters = onClearFilters
                )
            }
        }
    }
}

@Composable
private fun WorkoutClustersHeaderTitleBar(
    sortOrder: ClusterSortOrder,
    isLocationAvailable: Boolean,
    filterCriteria: ClusterFilterCriteria,
    onBackClick: (() -> Unit)?,
    onMenuClick: (() -> Unit)?,
    onShowInfo: () -> Unit,
    onSelectSortOrder: (ClusterSortOrder) -> Unit,
    onOpenFilter: () -> Unit
) {
    Column(modifier = Modifier.statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(LayoutConstants.HEADER_TITLE_ROW_HEIGHT)
                .padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                WorkoutClustersHeaderNavIcon(onBackClick = onBackClick, onMenuClick = onMenuClick)
                Text(
                    text = stringResource(R.string.my_locations),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onShowInfo) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.cluster_info_title),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                ClusterSortMenuButton(
                    sortOrder = sortOrder,
                    isLocationAvailable = isLocationAvailable,
                    onSelectSortOrder = onSelectSortOrder
                )
                FilterActionButton(
                    onClick = onOpenFilter,
                    isFilterActive = filterCriteria.isNotEmpty,
                    activeFilterCount = filterCriteria.activeFilterCount,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun WorkoutClustersHeaderNavIcon(
    onBackClick: (() -> Unit)?,
    onMenuClick: (() -> Unit)?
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
}

@Composable
private fun ClusterSortMenuButton(
    sortOrder: ClusterSortOrder,
    isLocationAvailable: Boolean,
    onSelectSortOrder: (ClusterSortOrder) -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showSortMenu = true }) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.sort),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        DropdownMenu(
            containerColor = MaterialTheme.colorScheme.surface,
            expanded = showSortMenu,
            onDismissRequest = { showSortMenu = false }
        ) {
            ClusterSortOrder.entries.forEach { order ->
                val isDisabled = order == ClusterSortOrder.DISTANCE_TO_USER && !isLocationAvailable
                val itemColor = if (isDisabled) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                DropdownMenuItem(
                    text = { Text(text = stringResource(order.labelResId), color = itemColor) },
                    onClick = { onSelectSortOrder(order); showSortMenu = false },
                    leadingIcon = {
                        if (sortOrder == order) Icon(Icons.Default.Check, contentDescription = null, tint = itemColor)
                    },
                    enabled = !isDisabled
                )
            }
        }
    }
}

@Composable
private fun WorkoutClustersActiveFiltersBar(
    filterCriteria: ClusterFilterCriteria,
    onUpdateFilterCriteria: ((ClusterFilterCriteria) -> ClusterFilterCriteria) -> Unit,
    onClearFilters: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        ActiveClusterFilterChipsRow(
            criteria = filterCriteria,
            onRemoveQuery = { onUpdateFilterCriteria { it.copy(query = "") } },
            onRemoveEquipment = { onUpdateFilterCriteria { it.copy(equipmentName = null) } },
            onRemoveDistanceRange = {
                onUpdateFilterCriteria { it.copy(minDistanceMeters = null, maxDistanceMeters = null) }
            },
            onRemoveElevationRange = {
                onUpdateFilterCriteria { it.copy(minElevationGainMeters = null, maxElevationGainMeters = null) }
            },
            onRemoveMinHitCount = { onUpdateFilterCriteria { it.copy(minHitCount = null) } },
            onRemoveStartLocation = {
                onUpdateFilterCriteria {
                    it.copy(
                        startLocationName = null,
                        startLocationLat = null,
                        startLocationLng = null,
                        startLocationRadiusM = null
                    )
                }
            },
            onClearAll = onClearFilters
        )
    }
}
