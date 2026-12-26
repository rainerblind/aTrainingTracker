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

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.GpxImportActivity
import com.atrainingtracker.trainingtracker.ui.map.toMapRoute
import com.atrainingtracker.trainingtracker.ui.map.toMapSegment
import kotlinx.coroutines.launch

/**
 * Top-level Composable for Routes tabbed list, detail map view, and editing (REQ-UI-159, REQ-UI-423).
 *
 * Renders [RouteTabbedScreen] continuously in composition when not inspecting a route on full-screen map,
 * and overlays [EditRouteScreen] modal bottom sheet alongside it to prevent horizontal tab bar scroll jumping
 * and collapsing app bar offset loss upon sheet dismissal (Rule 47 / REQ-UI-423).
 */
@Composable
fun RoutesScreen(
    viewModel: RoutesViewModel = viewModel(),
    onMenuClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = context.applicationContext

    var pendingBatchUris by rememberSaveable { mutableStateOf<ArrayList<Uri>?>(null) }

    val gpxPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (uris.size == 1) {
            val intent = Intent(context, GpxImportActivity::class.java).apply {
                data = uris.first()
            }
            context.startActivity(intent)
        } else {
            pendingBatchUris = ArrayList(uris)
        }
    }

    val routes by viewModel.routes.collectAsStateWithLifecycle()
    val allSegments by viewModel.segments.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val filterCriteria by viewModel.filterCriteria.collectAsStateWithLifecycle()
    val isLocationAvailable by viewModel.isLocationAvailable.collectAsStateWithLifecycle()
    val isSyncingStrava by viewModel.isSyncingStrava.collectAsStateWithLifecycle()
    val syncStravaStatus by viewModel.syncStravaStatus.collectAsStateWithLifecycle()
    val activeNavigatedRouteId by viewModel.activeNavigatedRouteId.collectAsStateWithLifecycle()
    val batchImportProgress by viewModel.batchImportProgress.collectAsStateWithLifecycle()
    val batchImportResult by viewModel.batchImportResult.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val successMsg = stringResource(R.string.strava_sync_success)
    val errorMsg = stringResource(R.string.strava_sync_failed)
    val routeSavedAsLocalMsg = stringResource(R.string.route_saved_as_local)

    LaunchedEffect(syncStravaStatus) {
        syncStravaStatus?.let { success ->
            val message = if (success) successMsg else errorMsg
            snackbarHostState.showSnackbar(message)
            viewModel.resetSyncStravaStatus()
        }
    }

    LaunchedEffect(batchImportResult) {
        batchImportResult?.let { result ->
            val message = when {
                result.failedCount == 0 -> appContext.getString(R.string.routes_import_success, result.importedCount)
                result.importedCount > 0 -> appContext.getString(
                    R.string.routes_import_partial, result.importedCount, result.failedCount
                )
                else -> appContext.getString(R.string.routes_import_all_failed)
            }
            snackbarHostState.showSnackbar(message)
            viewModel.clearBatchImportResult()
        }
    }

    if (batchImportProgress != null) {
        val progress = batchImportProgress!!
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(
                            R.string.routes_import_progress,
                            progress.current,
                            progress.total
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    val pagerState = rememberPagerState(pageCount = { 4 })
    val allSportsListState = rememberLazyListState()
    val bikeListState = rememberLazyListState()
    val runListState = rememberLazyListState()
    val otherListState = rememberLazyListState()

    var selectedRouteIdForDetails by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedRouteIdForEdit by rememberSaveable { mutableStateOf<Long?>(null) }

    val selectedRoute = selectedRouteIdForDetails?.let { id -> routes.find { it.summary.id == id } }
    LaunchedEffect(selectedRouteIdForDetails, selectedRoute) {
        if (selectedRouteIdForDetails != null && selectedRoute == null) {
            selectedRouteIdForDetails = null
        }
    }

    val routeToEdit = selectedRouteIdForEdit?.let { id -> routes.find { it.summary.id == id } }
    LaunchedEffect(selectedRouteIdForEdit, routeToEdit) {
        if (selectedRouteIdForEdit != null && routeToEdit == null) {
            selectedRouteIdForEdit = null
        }
    }

    BackHandler(enabled = selectedRouteIdForDetails != null) {
        selectedRouteIdForDetails = null
    }
    BackHandler(enabled = selectedRouteIdForDetails == null && selectedRouteIdForEdit != null) {
        selectedRouteIdForEdit = null
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    actionColor = MaterialTheme.colorScheme.primary
                )
            }
        },
        contentWindowInsets = WindowInsets(0.dp)
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            if (selectedRoute != null) {
                val backgroundPaths = remember(selectedRoute, allSegments) {
                    allSegments
                        .filter { it.summary.bSportType == selectedRoute.summary.bSportType }
                        .map { it.toMapSegment(showStartAndFinishText = false) }
                }

                val isActivelyNavigating = selectedRoute.summary.id == activeNavigatedRouteId
                RouteOnMapScreen(
                    route = selectedRoute.toMapRoute(isActiveNavigation = isActivelyNavigating),
                    routeSummary = selectedRoute.summary,
                    backgroundPaths = backgroundPaths,
                    allSegments = allSegments,
                    modifier = Modifier,
                    onToggleSelection = { isSelected ->
                        viewModel.toggleRouteSelection(
                            selectedRoute.summary.id,
                            isSelected
                        )
                    }
                )
            } else {
                RouteTabbedScreen(
                    routesWithPath = routes,
                    pagerState = pagerState,
                    allSportsListState = allSportsListState,
                    bikeListState = bikeListState,
                    runListState = runListState,
                    otherListState = otherListState,
                    onMapClick = { id ->
                        selectedRouteIdForDetails = id
                    },
                    onHeaderClick = { id ->
                        selectedRouteIdForEdit = id
                    },
                    onToggleSelection = { id, isSelected ->
                        viewModel.toggleRouteSelection(id, isSelected)
                    },
                    onToggleBatchSelection = { ids, isSelected ->
                        viewModel.setRoutesSelected(ids, isSelected)
                    },
                    onDeleteConfirmed = { id ->
                        viewModel.deleteRoute(id)
                    },
                    onDuplicateAsLocal = { id ->
                        viewModel.duplicateRouteAsLocal(id) { success ->
                            if (success) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(routeSavedAsLocalMsg)
                                }
                            }
                        }
                    },
                    onImportClick = { gpxPickerLauncher.launch("*/*") },
                    onSyncStravaClick = { viewModel.syncStravaRoutes() },
                    isSyncing = isSyncingStrava,
                    sortOrder = sortOrder,
                    onSortOrderChange = { viewModel.setSortOrder(it) },
                    scrollToTop = viewModel.shouldScrollToTop(sortOrder),
                    isLocationAvailable = isLocationAvailable,
                    filterCriteria = filterCriteria,
                    onApplyFilterCriteria = { viewModel.setFilterCriteria(it) },
                    onClearAllFilters = { viewModel.clearFilterCriteria() },
                    onUpdateFilterCriteria = { viewModel.updateFilterCriteria(it) },
                    onMenuClick = onMenuClick
                )

                if (routeToEdit != null) {
                    EditRouteScreen(
                        routeSummary = routeToEdit.summary,
                        onSave = {
                            viewModel.updateRoute(it)
                            selectedRouteIdForEdit = null
                        },
                        onCancel = {
                            selectedRouteIdForEdit = null
                        }
                    )
                }

                pendingBatchUris?.let { uris ->
                    BatchImportSportTypeDialog(
                        routeCount = uris.size,
                        onConfirm = { mode, selectedSport ->
                            when (mode) {
                                BatchSportMode.ALL -> {
                                    viewModel.importRoutesBatch(uris, selectedSport)
                                }
                                BatchSportMode.INDIVIDUAL -> {
                                    val intent = Intent(context, GpxImportActivity::class.java).apply {
                                        action = Intent.ACTION_SEND_MULTIPLE
                                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                        putExtra(GpxImportActivity.EXTRA_INDIVIDUAL_MODE, true)
                                    }
                                    context.startActivity(intent)
                                }
                            }
                            pendingBatchUris = null
                        },
                        onDismiss = {
                            pendingBatchUris = null
                        }
                    )
                }
            }
        }
    }
}
