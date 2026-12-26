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

package com.atrainingtracker.trainingtracker.ui.routes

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterActionButton
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants
import com.atrainingtracker.trainingtracker.ui.util.CollapsingAppBarNestedScrollConnection
import kotlinx.coroutines.launch
import kotlin.collections.sort

@Composable
fun RouteTabbedScreen(
    routesWithPath: List<RouteWithPath>,
    pagerState: PagerState,
    allSportsListState: LazyListState,
    bikeListState: LazyListState,
    runListState: LazyListState,
    otherListState: LazyListState,
    onMapClick: (Long) -> Unit,
    onHeaderClick: (Long) -> Unit,
    onToggleSelection: (Long, Boolean) -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onDuplicateAsLocal: (Long) -> Unit = {},
    onImportClick: () -> Unit,
    onSyncStravaClick: () -> Unit,
    isSyncing: Boolean,
    sortOrder: RouteSortOrder,
    onSortOrderChange: (RouteSortOrder) -> Unit,
    scrollToTop: Boolean,
    isLocationAvailable: Boolean,
    filterCriteria: RouteFilterCriteria = RouteFilterCriteria(),
    onApplyFilterCriteria: (RouteFilterCriteria) -> Unit = {},
    onClearAllFilters: () -> Unit = {},
    onUpdateFilterCriteria: ((RouteFilterCriteria) -> RouteFilterCriteria) -> Unit = {},
    onMenuClick: (() -> Unit)? = null,
    onToggleBatchSelection: ((List<Long>, Boolean) -> Unit)? = null
) {
    val tabs = rememberRouteSportTabs()
    val scope = rememberCoroutineScope()
    var showFilterBottomSheet by rememberSaveable { mutableStateOf(false) }
    if (showFilterBottomSheet) {
        RouteFilterBottomSheet(
            criteria = filterCriteria, onApplyCriteria = onApplyFilterCriteria,
            onClearAll = onClearAllFilters, onDismissRequest = { showFilterBottomSheet = false }
        )
    }
    val currentTabSport = tabs[pagerState.currentPage].second
    val routesInCurrentTab = remember(routesWithPath, currentTabSport) {
        if (currentTabSport == null) {
            routesWithPath
        } else {
            routesWithPath.filter { it.summary.bSportType == currentTabSport }
        }
    }
    val (appBarMaxHeightPx, connection) = rememberRouteAppBarConnection(filterCriteria.isNotEmpty)
    LaunchedEffect(scrollToTop, sortOrder) {
        if (scrollToTop) {
            listOf(allSportsListState, bikeListState, runListState, otherListState).forEach { it.scrollToItem(0) }
        }
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.nestedScroll(connection)) {
            RouteTabsPager(
                tabs, routesWithPath, pagerState, allSportsListState, bikeListState, runListState, otherListState,
                onMapClick, onHeaderClick, onToggleSelection, onDeleteConfirmed, onDuplicateAsLocal,
                connection.appBarOffset, appBarMaxHeightPx.toFloat(), filterCriteria.isNotEmpty
            )
            RouteTabbedCollapsingHeader(
                tabs, pagerState, routesInCurrentTab, connection.appBarOffset, isSyncing, sortOrder,
                isLocationAvailable, filterCriteria, onMenuClick, onToggleSelection, onToggleBatchSelection,
                onImportClick, onSyncStravaClick, onSortOrderChange, { showFilterBottomSheet = true },
                { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                onUpdateFilterCriteria, onClearAllFilters
            )
        }
    }
}

@Composable
private fun rememberRouteAppBarConnection(isFilterActive: Boolean): Pair<Int, CollapsingAppBarNestedScrollConnection> {
    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val chipsRowHeight = if (isFilterActive) 40.dp else 0.dp
    val appBarMaxHeightPx = with(density) {
        (statusBarHeight + LayoutConstants.COMPACT_HEADER_CONTENT_HEIGHT + chipsRowHeight).roundToPx()
    }
    val connection = remember(appBarMaxHeightPx) { CollapsingAppBarNestedScrollConnection(appBarMaxHeightPx) }
    return appBarMaxHeightPx to connection
}

@Composable
private fun rememberRouteSportTabs(): List<Pair<String, BSportType?>> = listOf(
    stringResource(R.string.sport_type_tab_all) to null,
    stringResource(R.string.sport_type_tab_bike) to BSportType.BIKE,
    stringResource(R.string.sport_type_tab_run) to BSportType.RUN,
    stringResource(R.string.sport_type_tab_unknown) to BSportType.UNKNOWN
)

@Composable
private fun RouteTabsPager(
    tabs: List<Pair<String, BSportType?>>,
    routesWithPath: List<RouteWithPath>,
    pagerState: PagerState,
    allSportsListState: LazyListState,
    bikeListState: LazyListState,
    runListState: LazyListState,
    otherListState: LazyListState,
    onMapClick: (Long) -> Unit,
    onHeaderClick: (Long) -> Unit,
    onToggleSelection: (Long, Boolean) -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onDuplicateAsLocal: (Long) -> Unit,
    appBarOffsetPx: Int,
    headerHeightPx: Float,
    isFilterActive: Boolean
) {
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = true,
        verticalAlignment = Alignment.Top
    ) { pageIndex ->
        val currentSport = tabs[pageIndex].second
        val listState = when (currentSport) {
            BSportType.BIKE -> bikeListState
            BSportType.RUN -> runListState
            BSportType.UNKNOWN -> otherListState
            else -> allSportsListState
        }
        val baseFiltered = remember(routesWithPath, currentSport) {
            if (currentSport == null) {
                routesWithPath
            } else {
                routesWithPath.filter { it.summary.bSportType == currentSport }
            }
        }
        RouteList(
            routes = baseFiltered,
            bSportType = currentSport,
            scrollState = listState,
            onMapClick = onMapClick,
            onHeaderClick = onHeaderClick,
            onToggleSelection = onToggleSelection,
            onDeleteConfirmed = onDeleteConfirmed,
            onDuplicateAsLocal = onDuplicateAsLocal,
            appBarOffsetPx = appBarOffsetPx,
            headerHeightPx = headerHeightPx,
            isFilterActive = isFilterActive
        )
    }
}

@Composable
private fun RouteTabbedCollapsingHeader(
    tabs: List<Pair<String, BSportType?>>,
    pagerState: PagerState,
    routesInCurrentTab: List<RouteWithPath>,
    appBarOffset: Int,
    isSyncing: Boolean,
    sortOrder: RouteSortOrder,
    isLocationAvailable: Boolean,
    filterCriteria: RouteFilterCriteria,
    onMenuClick: (() -> Unit)?,
    onToggleSelection: (Long, Boolean) -> Unit,
    onToggleBatchSelection: ((List<Long>, Boolean) -> Unit)?,
    onImportClick: () -> Unit,
    onSyncStravaClick: () -> Unit,
    onSortOrderChange: (RouteSortOrder) -> Unit,
    onOpenFilter: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onUpdateFilterCriteria: ((RouteFilterCriteria) -> RouteFilterCriteria) -> Unit,
    onClearAllFilters: () -> Unit
) {
    Surface(
        modifier = Modifier.offset { IntOffset(0, appBarOffset) },
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column {
            RouteTabbedTitleBar(
                routesInCurrentTab = routesInCurrentTab,
                isSyncing = isSyncing,
                sortOrder = sortOrder,
                isLocationAvailable = isLocationAvailable,
                filterCriteria = filterCriteria,
                onMenuClick = onMenuClick,
                onToggleSelection = onToggleSelection,
                onToggleBatchSelection = onToggleBatchSelection,
                onImportClick = onImportClick,
                onSyncStravaClick = onSyncStravaClick,
                onSortOrderChange = onSortOrderChange,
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
                RouteActiveFilterChipsStrip(
                    filterCriteria = filterCriteria,
                    onUpdateFilterCriteria = onUpdateFilterCriteria,
                    onClearAllFilters = onClearAllFilters
                )
            }
        }
    }
}

@Composable
private fun RouteTabbedTitleBar(
    routesInCurrentTab: List<RouteWithPath>,
    isSyncing: Boolean,
    sortOrder: RouteSortOrder,
    isLocationAvailable: Boolean,
    filterCriteria: RouteFilterCriteria,
    onMenuClick: (() -> Unit)?,
    onToggleSelection: (Long, Boolean) -> Unit,
    onToggleBatchSelection: ((List<Long>, Boolean) -> Unit)?,
    onImportClick: () -> Unit,
    onSyncStravaClick: () -> Unit,
    onSortOrderChange: (RouteSortOrder) -> Unit,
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
                    text = stringResource(R.string.routes),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            RouteTabbedTitleActions(
                routesInCurrentTab = routesInCurrentTab,
                isSyncing = isSyncing,
                sortOrder = sortOrder,
                isLocationAvailable = isLocationAvailable,
                filterCriteria = filterCriteria,
                onToggleSelection = onToggleSelection,
                onToggleBatchSelection = onToggleBatchSelection,
                onImportClick = onImportClick,
                onSyncStravaClick = onSyncStravaClick,
                onSortOrderChange = onSortOrderChange,
                onOpenFilter = onOpenFilter
            )
        }
    }
}

@Composable
private fun RouteTabbedTitleActions(
    routesInCurrentTab: List<RouteWithPath>,
    isSyncing: Boolean,
    sortOrder: RouteSortOrder,
    isLocationAvailable: Boolean,
    filterCriteria: RouteFilterCriteria,
    onToggleSelection: (Long, Boolean) -> Unit,
    onToggleBatchSelection: ((List<Long>, Boolean) -> Unit)?,
    onImportClick: () -> Unit,
    onSyncStravaClick: () -> Unit,
    onSortOrderChange: (RouteSortOrder) -> Unit,
    onOpenFilter: () -> Unit
) {
    val isAllSelected = routesInCurrentTab.isNotEmpty() && routesInCurrentTab.all { it.summary.isSelected }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (routesInCurrentTab.isNotEmpty()) {
            RouteSelectAllSwitch(
                isAllSelected = isAllSelected,
                onCheckedChange = { checked ->
                    if (onToggleBatchSelection != null) {
                        onToggleBatchSelection(routesInCurrentTab.map { it.summary.id }, checked)
                    } else {
                        routesInCurrentTab.forEach { onToggleSelection(it.summary.id, checked) }
                    }
                }
            )
        }
        RouteImportDropdownButton(
            isSyncing = isSyncing,
            onImportClick = onImportClick,
            onSyncStravaClick = onSyncStravaClick
        )
        if (isSyncing) {
            CircularProgressIndicator(
                modifier = Modifier.padding(horizontal = 8.dp).size(24.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        RouteSortDropdownButton(
            sortOrder = sortOrder,
            isLocationAvailable = isLocationAvailable,
            onSortOrderChange = onSortOrderChange
        )
        FilterActionButton(
            onClick = onOpenFilter,
            isFilterActive = filterCriteria.isNotEmpty,
            activeFilterCount = filterCriteria.activeFilterCount,
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

private const val SELECT_ALL_SWITCH_SCALE = 0.75f
private const val DISABLED_SORT_ALPHA = 0.38f

@Composable
private fun RouteSelectAllSwitch(isAllSelected: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        modifier = Modifier.scale(SELECT_ALL_SWITCH_SCALE).padding(end = 8.dp),
        checked = isAllSelected,
        onCheckedChange = onCheckedChange,
        thumbContent = if (isAllSelected) {
            { Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.padding(2.dp)) }
        } else {
            null
        }
    )
}

@Composable
private fun RouteImportDropdownButton(
    isSyncing: Boolean,
    onImportClick: () -> Unit,
    onSyncStravaClick: () -> Unit
) {
    var showImportMenu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showImportMenu = true }) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.route_import),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        DropdownMenu(
            expanded = showImportMenu,
            onDismissRequest = { showImportMenu = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.GPX)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                },
                onClick = { showImportMenu = false; onImportClick() }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.Strava)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.logo_square_strava),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = Color.Unspecified
                    )
                },
                enabled = !isSyncing,
                onClick = { showImportMenu = false; onSyncStravaClick() }
            )
        }
    }
}

@Composable
private fun RouteSortDropdownButton(
    sortOrder: RouteSortOrder,
    isLocationAvailable: Boolean,
    onSortOrderChange: (RouteSortOrder) -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showSortMenu = true }) {
            Icon(
                imageVector = Icons.Default.Sort,
                contentDescription = stringResource(R.string.sort),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        DropdownMenu(
            containerColor = MaterialTheme.colorScheme.surface,
            expanded = showSortMenu,
            onDismissRequest = { showSortMenu = false }
        ) {
            RouteSortOrder.entries.forEach { order ->
                val disabled = order == RouteSortOrder.DISTANCE_TO_USER && !isLocationAvailable
                val itemColor = if (disabled) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_SORT_ALPHA)
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                DropdownMenuItem(
                    text = { Text(text = stringResource(order.labelResId), color = itemColor) },
                    onClick = { onSortOrderChange(order); showSortMenu = false },
                    leadingIcon = {
                        if (sortOrder == order) Icon(Icons.Default.Check, contentDescription = null, tint = itemColor)
                    },
                    enabled = !disabled
                )
            }
        }
    }
}

@Composable
private fun RouteActiveFilterChipsStrip(
    filterCriteria: RouteFilterCriteria,
    onUpdateFilterCriteria: ((RouteFilterCriteria) -> RouteFilterCriteria) -> Unit,
    onClearAllFilters: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        ActiveRouteFilterChipsRow(
            criteria = filterCriteria,
            onRemoveQuery = { onUpdateFilterCriteria { it.copy(query = "") } },
            onRemoveSource = { onUpdateFilterCriteria { it.copy(source = null) } },
            onRemoveSelected = { onUpdateFilterCriteria { it.copy(isSelected = null) } },
            onRemoveDistanceRange = {
                onUpdateFilterCriteria { it.copy(minDistanceMeters = null, maxDistanceMeters = null) }
            },
            onRemoveElevationRange = {
                onUpdateFilterCriteria { it.copy(minElevationGainMeters = null, maxElevationGainMeters = null) }
            },
            onClearAll = onClearAllFilters
        )
    }
}
