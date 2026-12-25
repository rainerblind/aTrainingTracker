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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfile
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDownloadState
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageChip
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageResult
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageStatus
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng

@Composable
fun RouteItem(
    summary: RouteSummary,
    pathPoints: List<PathPoint>,
    onMapClick: (Long) -> Unit,
    onHeaderClick: (Long) -> Unit,
    onToggleSelection: (Long, Boolean) -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onDuplicateAsLocal: (Long) -> Unit = {},
    waypoints: List<RouteWaypoint> = emptyList(),
    offlineCoverage: OfflineRouteCoverageResult? = null,
    isCoverageDownloadQueued: Boolean = false,
    coverageDownloadStates: Map<String, OfflineMapDownloadState> = emptyMap(),
    onDownloadMissingMaps: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    var confirmDeletion by remember { mutableStateOf(false) }

    Box {
        MappableListItem(
            modifier = modifier,
            onClick = { onMapClick(summary.id) }
        ) {
            RouteItemCardContent(
                summary = summary,
                pathPoints = pathPoints,
                waypoints = waypoints,
                offlineCoverage = offlineCoverage,
                isCoverageDownloadQueued = isCoverageDownloadQueued,
                coverageDownloadStates = coverageDownloadStates,
                onMapClick = { onMapClick(summary.id) },
                onHeaderClick = { onHeaderClick(summary.id) },
                onToggleSelection = { onToggleSelection(summary.id, it) },
                onLongClickHeader = { showContextMenu = true },
                onDownloadMissingMaps = onDownloadMissingMaps
            )
        }

        RouteItemContextMenu(
            source = summary.source,
            expanded = showContextMenu,
            onDismiss = { showContextMenu = false },
            onDuplicateAsLocal = {
                showContextMenu = false
                onDuplicateAsLocal(summary.id)
            },
            onRequestDelete = {
                showContextMenu = false
                confirmDeletion = true
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }

    if (confirmDeletion) {
        DeleteConfirmationDialog(
            title = stringResource(R.string.delete),
            message = stringResource(R.string.really_delete_format, summary.name),
            onConfirm = { onDeleteConfirmed(summary.id) },
            onDismiss = { confirmDeletion = false }
        )
    }
}

@Composable
private fun RouteItemCardContent(
    summary: RouteSummary,
    pathPoints: List<PathPoint>,
    waypoints: List<RouteWaypoint>,
    offlineCoverage: OfflineRouteCoverageResult?,
    isCoverageDownloadQueued: Boolean,
    coverageDownloadStates: Map<String, OfflineMapDownloadState>,
    onMapClick: () -> Unit,
    onHeaderClick: () -> Unit,
    onToggleSelection: (Boolean) -> Unit,
    onLongClickHeader: () -> Unit,
    onDownloadMissingMaps: (() -> Unit)?
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        RouteSummaryHeader(
            summary = summary,
            onToggleSelection = onToggleSelection,
            onEditClick = onHeaderClick,
            switchScale = 0.6f,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onMapClick,
                    onLongClick = onLongClickHeader
                )
        )
        if (offlineCoverage != null && offlineCoverage.status != OfflineRouteCoverageStatus.UNKNOWN) {
            OfflineRouteCoverageChip(
                coverage = offlineCoverage,
                downloadStates = coverageDownloadStates,
                isQueued = isCoverageDownloadQueued,
                onMissingClick = onDownloadMissingMaps,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
            )
        }
        RouteItemPreviewContent(
            summary = summary,
            pathPoints = pathPoints,
            waypoints = waypoints,
            onMapClick = onMapClick
        )
    }
}

@Composable
private fun RouteItemPreviewContent(
    summary: RouteSummary,
    pathPoints: List<PathPoint>,
    waypoints: List<RouteWaypoint>,
    onMapClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    ) {
        PathPreviewMap(
            path = MapRoute(
                id = summary.id,
                name = summary.name,
                isSelected = summary.isSelected,
                bSportType = summary.bSportType,
                path = pathPoints,
                waypoints = waypoints
            ),
            modifier = Modifier.fillMaxSize(),
            start = pathPoints.firstOrNull()?.latLng,
            end = pathPoints.lastOrNull()?.latLng,
            targetBounds = null,
            onMapClick = onMapClick,
            bSportType = summary.bSportType
        )
    }

    // 3. BOTTOM: Elevation Profile (REQ-UI-494.3: suppress on zero-elevation routes)
    val hasElevationData = remember(pathPoints, summary.elevationGain) {
        hasValidElevationData(pathPoints, summary.elevationGain)
    }
    if (hasElevationData) {
        ElevationProfile(
            pathPoints = pathPoints,
            currentDistance = null, // No seeker in list view
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onMapClick)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun RouteItemContextMenu(
    source: RouteSource,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDuplicateAsLocal: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            if (source == RouteSource.STRAVA) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.save_as_local_route)) },
                    onClick = onDuplicateAsLocal,
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                onClick = onRequestDelete,
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
            )
        }
    }
}

@Preview(showBackground = true, name = "Selected Route")
@Composable
private fun PreviewSelectedRoute() {
    val mockSummary = RouteSummary(
            id = 1,
            externalId = "sample_1",
            name = "Sunday Morning Forest Ride",
            description = "Long Epic Stage 1",
            distance = 45200.0, // 45.2 km
            elevationGain = 850.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.STRAVA,
            isSelected = true
        )

    Box(modifier = Modifier.padding(8.dp)) {
        RouteItem(
            summary = mockSummary,
            pathPoints = emptyList(),
            onMapClick = {},
            onHeaderClick = {},
            onToggleSelection = { _, _ -> },
            onDeleteConfirmed = {}
        )
    }
}

@Preview(showBackground = true, name = "Unselected Route")
@Composable
private fun PreviewUnselectedRoute() {
    val mockSummary = RouteSummary(
            id = 2,
            externalId = "sample_2",
            name = "City Park Loop",
        description = "",
            distance = 5400.0, // 5.4 km
            elevationGain = 25.0,
            bSportType = BSportType.RUN,
            source = RouteSource.LOCAL_GPX,
            isSelected = false
        )

    Box(modifier = Modifier.padding(8.dp)) {
        RouteItem(
            summary = mockSummary,
            pathPoints = emptyList(),
            onMapClick = {},
            onHeaderClick = {},
            onToggleSelection = {} as (Long, Boolean) -> Unit,
            onDeleteConfirmed = {}
        )
    }
}

/**
 * Evaluates whether a route has authentic elevation data to render [ElevationProfile]
 * without displaying a synthetic flat vertical span (REQ-UI-494.3 / ATT-5845).
 */
fun hasValidElevationData(pathPoints: List<PathPoint>, elevationGain: Double): Boolean {
    return pathPoints.any { it.altitude != null && !it.altitude.isNaN() && Math.abs(it.altitude) > 1e-3 } ||
        elevationGain > 0.0
}
