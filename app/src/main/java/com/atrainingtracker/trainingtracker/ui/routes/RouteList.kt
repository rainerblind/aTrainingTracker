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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.core.FastScrollableBox
import com.atrainingtracker.trainingtracker.ui.map.offline.LocalOpenOfflineMaps
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageChecker
import com.atrainingtracker.trainingtracker.ui.map.offline.enqueueMissingOfflineMapRegions
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineCoverageEnvironment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Route
import androidx.compose.ui.platform.LocalContext

@Composable
fun RouteList(
    routes: List<RouteWithPath>,
    bSportType: BSportType?,
    scrollState: LazyListState,
    onToggleSelection: (Long, Boolean) -> Unit,
    onMapClick: (Long) -> Unit,
    onHeaderClick: (Long) -> Unit,
    onDeleteConfirmed: (Long) -> Unit,
    onDuplicateAsLocal: (Long) -> Unit = {},
    appBarOffsetPx: Int,
    headerHeightPx: Float,
    isFilterActive: Boolean = false
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val openOfflineMaps = LocalOpenOfflineMaps.current
    val coverageEnv = rememberOfflineCoverageEnvironment()
    var enqueuedRegionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // val topPadding = with(density) { (headerHeightPx + appBarOffsetPx).toDp() }
    val topPadding = with(density) { (headerHeightPx + appBarOffsetPx).toDp() }
    val bottomPadding = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

    if (routes.isEmpty()) {
        EmptyStatePlaceholder(
            modifier = Modifier.padding(top = topPadding),
            icon = Icons.Default.Route,
            message = if (isFilterActive) {
                stringResource(R.string.filter_no_matching_routes)
            } else if (bSportType != null) {
                stringResource(R.string.no_routes_available, bSportType.getName(context))
            } else {
                stringResource(R.string.absolutely_no_routes_available)
            },
            hint = if (isFilterActive) "" else stringResource(R.string.routes_import_hint)
        )
    }
    else {
        val installedMaps = coverageEnv.installedMaps
        FastScrollableBox(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            topPadding = topPadding,
            bottomPadding = bottomPadding
        ) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    // Calculation: The initial header height (px) + the current offset (px)
                    // convert the final result to Dp.
                    top = topPadding + 8.dp,
                    bottom = bottomPadding + 16.dp,
                    start = 8.dp,
                    end = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    routes,
                    key = { route -> route.summary.id }
                ) { route ->
                    val routeCoverage = if (coverageEnv.shouldCheck && installedMaps != null) {
                        remember(route.summary.id, route.path, installedMaps) {
                            OfflineRouteCoverageChecker.evaluateRoute(route, installedMaps)
                        }
                    } else {
                        null
                    }
                    val isRouteQueued = routeCoverage != null &&
                        routeCoverage.missingRegions.isNotEmpty() &&
                        routeCoverage.missingRegions.all { it.id in enqueuedRegionIds }
                    RouteItem(
                        summary = route.summary,
                        pathPoints = route.path,
                        onToggleSelection = onToggleSelection,
                        // onDelete = { onDelete(route.summary.id) },
                        onMapClick = onMapClick,
                        onHeaderClick = onHeaderClick,
                        onDeleteConfirmed = onDeleteConfirmed,
                        onDuplicateAsLocal = onDuplicateAsLocal,
                        waypoints = route.waypoints,
                        offlineCoverage = routeCoverage,
                        isCoverageDownloadQueued = isRouteQueued,
                        onDownloadMissingMaps = routeCoverage?.takeIf { it.needsDownload }?.let { cov ->
                            {
                                if (cov.missingRegions.isNotEmpty()) {
                                    val started = enqueueMissingOfflineMapRegions(context, cov.missingRegions)
                                    if (started.isNotEmpty()) {
                                        enqueuedRegionIds = enqueuedRegionIds + started
                                    } else {
                                        openOfflineMaps?.invoke()
                                    }
                                } else {
                                    openOfflineMaps?.invoke()
                                }
                            }
                        },
                        modifier = Modifier
                    )
                }
            }
        }
    }
}