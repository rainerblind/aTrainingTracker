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

import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.offline.LocalOpenOfflineMaps
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageBanner
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageChecker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageChip
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageResult
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageStatus
import com.atrainingtracker.trainingtracker.ui.map.offline.enqueueMissingOfflineMapRegions
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineCoverageEnvironment
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign

/**
 * Modal Bottom Sheet presenting the Quick Route Selector (REQ-MAP-024, REQ-UI-280, REQ-UI-282 / ATT-2459, ATT-2462).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSelectorModalBottomSheet(
    viewModel: RouteSelectorViewModel,
    onDismiss: () -> Unit,
    onRouteSelected: (Long) -> Unit = {},
    isMidRide: Boolean = false,
    onTakeMeHome: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = BottomSheetDesign.SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        RouteSelectorContent(
            viewModel = viewModel,
            onRouteSelected = { routeId ->
                onRouteSelected(routeId)
                onDismiss()
            },
            isMidRide = isMidRide,
            onTakeMeHome = onTakeMeHome?.let { action ->
                {
                    action()
                    onDismiss()
                }
            }
        )
    }
}

/**
 * Bottom Sheet content for Quick Route Selector and Route Auto Detection (REQ-MAP-024, REQ-UI-280, REQ-UI-282 / ATT-2459, ATT-2462).
 */
@Composable
fun RouteSelectorContent(
    viewModel: RouteSelectorViewModel,
    onRouteSelected: (Long) -> Unit,
    isMidRide: Boolean = false,
    onTakeMeHome: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val openOfflineMaps = LocalOpenOfflineMaps.current
    val coverageEnv = rememberOfflineCoverageEnvironment()
    var enqueuedRegionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dismissedBannerRouteId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        // Header
        Text(
            text = stringResource(id = R.string.route_select_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        // Pre-ride offline coverage warning for active route when incomplete (REQ-MAP-074.3)
        val activeRoute = uiState.activeRoute
        val installedMaps = coverageEnv.installedMaps
        if (activeRoute != null && coverageEnv.shouldCheck && installedMaps != null &&
            dismissedBannerRouteId != activeRoute.summary.id
        ) {
            val activeCoverage = remember(activeRoute.summary.id, activeRoute.path, installedMaps) {
                OfflineRouteCoverageChecker.evaluateRoute(activeRoute, installedMaps)
            }
            if (activeCoverage.needsDownload) {
                OfflineRouteCoverageBanner(
                    coverage = activeCoverage,
                    enqueuedRegionIds = enqueuedRegionIds,
                    onDownloadRegions = { regions ->
                        val started = enqueueMissingOfflineMapRegions(context, regions)
                        if (started.isNotEmpty()) {
                            enqueuedRegionIds = enqueuedRegionIds + started
                        } else {
                            openOfflineMaps?.invoke()
                        }
                    },
                    onOpenOfflineMaps = openOfflineMaps,
                    onDismiss = { dismissedBannerRouteId = activeRoute.summary.id },
                    compact = true,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
        }

        // Mid-Ride Heimweg Card (REQ-UI-282 / ATT-2462)
        if (isMidRide && onTakeMeHome != null) {
            MidRideHeimwegCard(
                onTakeMeHome = onTakeMeHome,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        // Route List or Empty State
        if (uiState.routes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val emptyTitle = if (uiState.totalRouteCount == 0) {
                        stringResource(id = R.string.route_empty_title)
                    } else {
                        stringResource(id = uiState.contextEmptyHintRes)
                    }
                    Text(
                        text = emptyTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(id = R.string.route_empty_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(uiState.routes, key = { it.summary.id }) { route ->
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
                    RouteCard(
                        route = route,
                        isActive = route.summary.id == uiState.activeRoute?.summary?.id,
                        onClick = {
                            viewModel.selectRoute(route.summary.id)
                            onRouteSelected(route.summary.id)
                        },
                        onClearRoute = {
                            viewModel.stopRoute()
                        },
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
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ActiveRouteBanner(
    route: RouteWithPath,
    onStopRoute: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = route.summary.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatDistanceAndElevation(route.summary.distance, route.summary.elevationGain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onStopRoute,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(id = R.string.route_action_clear))
            }
        }
    }
}

@Composable
fun RouteCard(
    route: RouteWithPath,
    isActive: Boolean,
    onClick: () -> Unit,
    onClearRoute: (() -> Unit)? = null,
    offlineCoverage: OfflineRouteCoverageResult? = null,
    isCoverageDownloadQueued: Boolean = false,
    onDownloadMissingMaps: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = route.summary.bSportType.iconResId),
                contentDescription = stringResource(id = route.summary.bSportType.stringResId),
                modifier = Modifier.size(24.dp),
                tint = Color.Unspecified
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = route.summary.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatDistanceAndElevation(route.summary.distance, route.summary.elevationGain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (offlineCoverage != null && offlineCoverage.status != OfflineRouteCoverageStatus.UNKNOWN) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OfflineRouteCoverageChip(
                        coverage = offlineCoverage,
                        isQueued = isCoverageDownloadQueued,
                        onMissingClick = onDownloadMissingMaps
                    )
                }
            }
            if (isActive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "ACTIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 10.sp
                        )
                    }
                    if (onClearRoute != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = onClearRoute,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(id = R.string.route_action_clear),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}


private fun formatDistanceAndElevation(distanceMeters: Double, elevationMeters: Double): String {
    val dist = DistanceFormatter().format_with_units(distanceMeters)
    val ele = AltitudeFormatter().format_with_units(elevationMeters)
    return "$dist  •  +$ele"
}

/**
 * Mid-ride quick action card offering return navigation ("Take Me Home")
 * when opening the route selector during an active or paused workout (REQ-UI-282 / ATT-2462).
 */
@Composable
fun MidRideHeimwegCard(
    onTakeMeHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onTakeMeHome),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, TTColor.RouteSelected.copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TTColor.RouteSelected.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Home,
                    contentDescription = null,
                    tint = TTColor.RouteSelected,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.take_me_home_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(id = R.string.take_me_home_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

