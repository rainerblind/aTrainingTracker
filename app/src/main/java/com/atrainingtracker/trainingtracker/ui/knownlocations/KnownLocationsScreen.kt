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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import androidx.annotation.VisibleForTesting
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.common.filters.FilterActionButton
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.theme.LayoutConstants

private const val DISABLED_MENU_ALPHA = 0.38f
private const val EMPTY_ICON_ALPHA = 0.5f

/**
 * Streamlined single-perspective Jetpack Compose screen for managing known geographical workout start locations.
 *
 * Traceability: REQ-UI-165, REQ-UI-180, TST-UI-132.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("UnusedParameter")
@Composable
fun KnownLocationsScreen(
    viewModel: KnownLocationsViewModel,
    onMenuClick: () -> Unit = { },
    onShowOnMap: (Long) -> Unit = { },
    onShowWorkouts: (KnownLocationItem) -> Unit = { },
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit = { _, _ -> },
    onSelectCluster: (Long) -> Unit = { },
    onShowRoutes: (KnownLocationItem) -> Unit = { },
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var locationPendingDeletion by remember { mutableStateOf<KnownLocationItem?>(null) }
    var locationToMerge by remember { mutableStateOf<KnownLocationItem?>(null) }
    var pendingMergePair by remember { mutableStateOf<Pair<KnownLocationItem, KnownLocationItem>?>(null) }
    var showFilterSheet by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        KnownLocationsTopHeader(
            uiState = uiState,
            onMenuClick = onMenuClick,
            onOpenFilter = { showFilterSheet = true },
            onSortOrderSelected = { viewModel.setSortOrder(it) }
        )

        KnownLocationsFilterChipsBanner(uiState = uiState, viewModel = viewModel)

        KnownLocationsBodyWithFab(
            uiState = uiState,
            onEdit = { viewModel.openEditDialog(it, showMap = true) },
            onShowOnMap = { item -> onShowOnMap(item.id) },
            onShowWorkouts = onShowWorkouts,
            onShowWorkoutsForSport = onShowWorkoutsForSport,
            onShowRoutes = onShowRoutes,
            onMerge = { locationToMerge = it },
            onDelete = { locationPendingDeletion = it },
            onCreateClick = { viewModel.openCreateDialog() },
            modifier = Modifier.fillMaxSize().weight(1f)
        )
    }

    KnownLocationsDialogsHost(
        uiState = uiState,
        viewModel = viewModel,
        showFilterSheet = showFilterSheet,
        onDismissFilterSheet = { showFilterSheet = false },
        locationToMerge = locationToMerge,
        onSelectMergeTarget = { source, target -> pendingMergePair = Pair(source, target) },
        onDismissMergeSelection = { locationToMerge = null },
        pendingMergePair = pendingMergePair,
        onConfirmMerge = { source, target ->
            viewModel.mergeLocations(source, target)
            pendingMergePair = null
            locationToMerge = null
        },
        onDismissMergeConfirm = { pendingMergePair = null },
        locationPendingDeletion = locationPendingDeletion,
        onConfirmDelete = { id ->
            viewModel.deleteLocation(id)
            locationPendingDeletion = null
        },
        onDismissDelete = { locationPendingDeletion = null }
    )
}

@Composable
private fun KnownLocationsFilterChipsBanner(
    uiState: KnownLocationsUiState,
    viewModel: KnownLocationsViewModel
) {
    if (!uiState.filterCriteria.isNotEmpty) return
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        ActiveKnownLocationsFilterChipsRow(
            criteria = uiState.filterCriteria,
            onRemoveQuery = { viewModel.setSearchQuery("") },
            onRemoveMinStarts = { viewModel.setMinStarts(null) },
            onRemoveAlwaysShowManual = { viewModel.setAlwaysShowManualLocations(false) },
            onClearAll = { viewModel.clearFilters() }
        )
    }
}

@Composable
private fun KnownLocationsBodyWithFab(
    uiState: KnownLocationsUiState,
    onEdit: (KnownLocationItem) -> Unit,
    onShowOnMap: (KnownLocationItem) -> Unit,
    onShowWorkouts: (KnownLocationItem) -> Unit,
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit,
    onShowRoutes: (KnownLocationItem) -> Unit,
    onMerge: (KnownLocationItem) -> Unit,
    onDelete: (KnownLocationItem) -> Unit,
    onCreateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        KnownLocationsListContent(
            uiState = uiState,
            onEdit = onEdit,
            onShowOnMap = onShowOnMap,
            onShowWorkouts = onShowWorkouts,
            onShowWorkoutsForSport = onShowWorkoutsForSport,
            onShowRoutes = onShowRoutes,
            onMerge = onMerge,
            onDelete = onDelete,
            modifier = Modifier.fillMaxSize()
        )
        FloatingActionButton(
            onClick = onCreateClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .navigationBarsPadding()
                .testTag("known_locations_add_fab")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.known_locations_add_location)
            )
        }
    }
}

@Composable
private fun KnownLocationsTopHeader(
    uiState: KnownLocationsUiState,
    onMenuClick: () -> Unit,
    onOpenFilter: () -> Unit,
    onSortOrderSelected: (KnownLocationSortOrder) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onMenuClick) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = stringResource(R.string.navigation_drawer_open),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = stringResource(R.string.known_locations_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterActionButton(
                        onClick = onOpenFilter,
                        isFilterActive = uiState.filterCriteria.isNotEmpty,
                        activeFilterCount = uiState.filterCriteria.activeFilterCount,
                        modifier = Modifier.testTag("known_locations_filter_button")
                    )
                    KnownLocationsSortMenu(
                        selectedOrder = uiState.sortOrder,
                        isLocationAvailable = uiState.isLocationAvailable,
                        onSelectOrder = onSortOrderSelected
                    )
                }
            }
        }
    }
}

@Composable
private fun KnownLocationsSortMenu(
    selectedOrder: KnownLocationSortOrder,
    isLocationAvailable: Boolean,
    onSelectOrder: (KnownLocationSortOrder) -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { showSortMenu = true },
            modifier = Modifier.testTag("known_locations_sort_button")
        ) {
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
            KnownLocationSortOrder.entries.forEach { order ->
                val isDisabled = order == KnownLocationSortOrder.DISTANCE_TO_USER && !isLocationAvailable
                val itemColor = if (isDisabled) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_MENU_ALPHA)
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(order.labelResId),
                            color = itemColor
                        )
                    },
                    onClick = {
                        onSelectOrder(order)
                        showSortMenu = false
                    },
                    leadingIcon = {
                        if (selectedOrder == order) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = itemColor
                            )
                        }
                    },
                    enabled = !isDisabled,
                    modifier = Modifier.testTag("known_locations_sort_${order.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun KnownLocationsDialogsHost(
    uiState: KnownLocationsUiState,
    viewModel: KnownLocationsViewModel,
    showFilterSheet: Boolean,
    onDismissFilterSheet: () -> Unit,
    locationToMerge: KnownLocationItem?,
    onSelectMergeTarget: (KnownLocationItem, KnownLocationItem) -> Unit,
    onDismissMergeSelection: () -> Unit,
    pendingMergePair: Pair<KnownLocationItem, KnownLocationItem>?,
    onConfirmMerge: (KnownLocationItem, KnownLocationItem) -> Unit,
    onDismissMergeConfirm: () -> Unit,
    locationPendingDeletion: KnownLocationItem?,
    onConfirmDelete: (Long) -> Unit,
    onDismissDelete: () -> Unit
) {
    if (showFilterSheet) {
        KnownLocationsFilterBottomSheet(
            criteria = uiState.filterCriteria,
            configuredMinStarts = uiState.configuredMinStarts,
            onApplyCriteria = { viewModel.setFilterCriteria(it) },
            onClearAll = { viewModel.clearFilters() },
            onDismissRequest = onDismissFilterSheet
        )
    }

    uiState.selectedLocationForEdit?.let { itemToEdit ->
        EditKnownLocationDialog(
            location = itemToEdit,
            isMetric = uiState.isMetric,
            showMap = uiState.showMapInEditDialog,
            onConfirm = { id, name, altitude, radius, source, isHome ->
                if (id == 0L) {
                    val activeLatLng = viewModel.uiState.value.selectedLocationForEdit?.latLng ?: itemToEdit.latLng
                    viewModel.createLocation(name, altitude, radius, activeLatLng, source, isHome)
                } else {
                    viewModel.updateLocation(id, name, altitude, radius, source, isHome)
                }
            },
            onDismiss = { viewModel.dismissEditDialog() },
            onLocationSelected = viewModel::updateEditingCoordinates
        )
    }

    KnownLocationsMergeDialogs(
        uiState, viewModel, locationToMerge, onSelectMergeTarget, onDismissMergeSelection,
        pendingMergePair, onConfirmMerge, onDismissMergeConfirm
    )
    locationPendingDeletion?.let { itemToDelete ->
        DeleteConfirmationDialog(
            title = stringResource(R.string.delete),
            message = stringResource(R.string.really_delete_format, itemToDelete.name),
            onConfirm = { onConfirmDelete(itemToDelete.id) },
            onDismiss = onDismissDelete
        )
    }
}

@Composable
private fun KnownLocationsMergeDialogs(
    uiState: KnownLocationsUiState,
    viewModel: KnownLocationsViewModel,
    locationToMerge: KnownLocationItem?,
    onSelectMergeTarget: (KnownLocationItem, KnownLocationItem) -> Unit,
    onDismissMergeSelection: () -> Unit,
    pendingMergePair: Pair<KnownLocationItem, KnownLocationItem>?,
    onConfirmMerge: (KnownLocationItem, KnownLocationItem) -> Unit,
    onDismissMergeConfirm: () -> Unit
) {
    locationToMerge?.let { sourceItem ->
        val candidates by produceState<List<Pair<KnownLocationItem, Double>>?>(null, sourceItem, uiState.locations) {
            value = viewModel.loadCandidateLocationsForMerge(sourceItem)
        }
        KnownLocationMergeSelectionDialog(
            source = sourceItem,
            candidates = candidates.orEmpty(),
            onSelectTarget = { targetItem -> onSelectMergeTarget(sourceItem, targetItem) },
            onDismiss = onDismissMergeSelection,
            isLoadingCandidates = candidates == null
        )
    }
    pendingMergePair?.let { (source, target) ->
        KnownLocationMergeConfirmationDialog(
            source = source,
            target = target,
            onConfirm = { onConfirmMerge(source, target) },
            onDismiss = onDismissMergeConfirm
        )
    }
}

/** List Perspective: High-density location cards or empty state. */
@VisibleForTesting
@Composable
internal fun KnownLocationsListContent(
    uiState: KnownLocationsUiState,
    onEdit: (KnownLocationItem) -> Unit,
    onShowOnMap: (KnownLocationItem) -> Unit,
    onShowWorkouts: (KnownLocationItem) -> Unit = { },
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit = { _, _ -> },
    onShowRoutes: (KnownLocationItem) -> Unit = { },
    onMerge: (KnownLocationItem) -> Unit = { },
    onDelete: (KnownLocationItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val bottomNavPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    when {
        uiState.isLoading && uiState.locations.isEmpty() -> Box(
            modifier = modifier.fillMaxSize().padding(bottom = bottomNavPadding)
                .testTag("known_locations_loading_indicator"),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
        uiState.locations.isEmpty() -> KnownLocationsEmptyState(
            stringResource(R.string.known_locations_empty_title),
            stringResource(R.string.known_locations_empty_desc), bottomNavPadding, modifier
        )
        uiState.filteredLocations.isEmpty() -> KnownLocationsEmptyState(
            stringResource(R.string.filter_no_matching_locations), null, bottomNavPadding, modifier
        )
        else -> KnownLocationsLazyList(
            uiState, bottomNavPadding, onEdit, onShowOnMap, onShowWorkouts,
            onShowWorkoutsForSport, onShowRoutes, onMerge, onDelete, modifier
        )
    }
}

@Composable
private fun KnownLocationsLazyList(
    uiState: KnownLocationsUiState,
    bottomNavPadding: Dp,
    onEdit: (KnownLocationItem) -> Unit,
    onShowOnMap: (KnownLocationItem) -> Unit,
    onShowWorkouts: (KnownLocationItem) -> Unit,
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit,
    onShowRoutes: (KnownLocationItem) -> Unit,
    onMerge: (KnownLocationItem) -> Unit,
    onDelete: (KnownLocationItem) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("known_locations_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomNavPadding + 80.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = uiState.filteredLocations, key = { it.id }) { item ->
            KnownLocationCard(
                item = item,
                isMetric = uiState.isMetric,
                linkedClusters = uiState.clustersByLocationId[item.id] ?: emptyList(),
                startsCount = uiState.startsByLocationId[item.id] ?: item.hitCount,
                sportStarts = uiState.sportStartsByLocationId[item.id] ?: SportStartsCount(),
                onEdit = { onEdit(item) },
                onShowOnMap = { onShowOnMap(item) },
                onShowWorkouts = { onShowWorkouts(item) },
                onShowWorkoutsForSport = onShowWorkoutsForSport,
                onShowRoutes = { onShowRoutes(item) },
                onMerge = { onMerge(item) },
                onDelete = { onDelete(item) }
            )
        }
    }
}

@Composable
private fun KnownLocationsEmptyState(
    title: String,
    description: String?,
    bottomNavPadding: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp)
            .padding(bottom = bottomNavPadding),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = EMPTY_ICON_ALPHA)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (description != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
