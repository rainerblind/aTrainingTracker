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

package com.atrainingtracker.trainingtracker.ui.map

import android.util.Log
import androidx.activity.compose.BackHandler
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterMarkerType
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterIdentityRow
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterMetadataBlock
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbOnMapScreen
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.knownlocations.EditKnownLocationDialog
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsUnitConversions
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDropdownSourceBlock
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.routes.RouteOnMapScreen
import com.atrainingtracker.trainingtracker.ui.segments.SegmentOnMapScreen
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds

/**
 * Type-safe mutually exclusive selection state for map overlays and peek sheets (`REQ-UI-2790.2`, `REQ-UI-2794`).
 */
sealed interface MapPeekSelection {
    val id: Long
    val isSheetBacked: Boolean get() = true

    data class Segment(override val id: Long) : MapPeekSelection
    data class Route(override val id: Long) : MapPeekSelection
    data class Cluster(override val id: Long) : MapPeekSelection
    data class Location(override val id: Long) : MapPeekSelection
    data class Climb(override val id: Long) : MapPeekSelection

    companion object {
        private const val TAG_SEGMENT = "segment"
        private const val TAG_ROUTE = "route"
        private const val TAG_CLUSTER = "cluster"
        private const val TAG_LOCATION = "location"
        private const val TAG_CLIMB = "climb"

        /**
         * Lossless Compose [Saver] preserving [MapPeekSelection] across configuration changes and process death.
         */
        val Saver: Saver<MapPeekSelection?, Any> = Saver(
            save = { selection ->
                when (selection) {
                    null -> null
                    is Segment -> listOf(TAG_SEGMENT, selection.id)
                    is Route -> listOf(TAG_ROUTE, selection.id)
                    is Cluster -> listOf(TAG_CLUSTER, selection.id)
                    is Location -> listOf(TAG_LOCATION, selection.id)
                    is Climb -> listOf(TAG_CLIMB, selection.id)
                }
            },
            restore = { saved ->
                val list = saved as? List<*> ?: return@Saver null
                if (list.size != 2) return@Saver null
                val tag = list[0] as? String ?: return@Saver null
                val id = (list[1] as? Number)?.toLong() ?: return@Saver null
                when (tag) {
                    TAG_SEGMENT -> Segment(id)
                    TAG_ROUTE -> Route(id)
                    TAG_CLUSTER -> Cluster(id)
                    TAG_LOCATION -> Location(id)
                    TAG_CLIMB -> Climb(id)
                    else -> null
                }
            }
        )
    }
}

/**
 * Top-level Composable for Map with current track, live segments, routes, and favorite locations (REQ-UI-159, REQ-UI-180).
 */
/**
 * Safely hydrates a selected overview [Climb] to full 1-Hz geometry for `ClimbOnMapScreen`
 * (`REQ-STB-028.3`, `ATT-9827`). Rethrows [CancellationException] and falls back to [selectedClimb]
 * on transient DB failures or empty/mismatched results.
 */
@Suppress("TooGenericExceptionCaught")
internal suspend fun hydrateClimbForDetailSafely(
    viewModel: MapFragmentWithTrackViewModel,
    selectedClimb: Climb
): Climb {
    val full = try {
        viewModel.loadFullClimb(selectedClimb.id)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        runCatching { Log.w("MapScreenWithTrack", "Failed to hydrate climb ${selectedClimb.id}", e) }
        null
    }
    val isRicherMatch = full != null &&
        full.id == selectedClimb.id &&
        full.pathPoints.size > selectedClimb.pathPoints.size
    return if (isRicherMatch) full!! else selectedClimb
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreenWithTrack(
    viewModel: MapFragmentWithTrackViewModel = viewModel(),
    targetLocationId: Long? = null,
    modifier: Modifier = Modifier,
    onMenuClick: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onOpenOfflineMaps: (() -> Unit)? = null
) {
    MapScreenWithTrackContent(
        viewModel = viewModel,
        targetLocationId = targetLocationId,
        modifier = modifier,
        onMenuClick = onMenuClick,
        onNavigateBack = onNavigateBack,
        onOpenOfflineMaps = onOpenOfflineMaps
    )
}

private fun resolveKnownLocationById(
    viewModel: MapFragmentWithTrackViewModel,
    visibleLocations: List<KnownLocationItem>,
    locationId: Long
): KnownLocationItem? = visibleLocations.find { it.id == locationId }
    ?: runCatching {
        (viewModel.knownLocations.value as? List<*>)
            ?.filterIsInstance<KnownLocationItem>()
            ?.find { it.id == locationId }
    }.getOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapScreenWithTrackContent(
    viewModel: MapFragmentWithTrackViewModel,
    targetLocationId: Long? = null,
    modifier: Modifier = Modifier,
    onMenuClick: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onOpenOfflineMaps: (() -> Unit)? = null,
    initialPeekSelection: MapPeekSelection? = targetLocationId?.takeIf { it > 0 }?.let { MapPeekSelection.Location(it) },
    scaffoldStateOverride: BottomSheetScaffoldState? = null,
    onStateObserved: ((peekSelection: MapPeekSelection?, sheetValue: SheetValue, measuredHeaderHeight: Dp?) -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val liveSegments by viewModel.liveSegments.collectAsStateWithLifecycle()
    val allRoutes by viewModel.allRoutes.collectAsStateWithLifecycle()
    val allClusters by viewModel.allClusters.collectAsStateWithLifecycle()
    val enabledLayers by viewModel.enabledLayers.collectAsStateWithLifecycle()

    // Mutually exclusive selection of the segment/route/location/cluster/climb currently being inspected (REQ-UI-2790.2, REQ-UI-2794)
    var peekSelection by rememberSaveable(stateSaver = MapPeekSelection.Saver) {
        mutableStateOf(initialPeekSelection)
    }
    var sessionRenderThemeOverride by rememberSaveable {
        mutableStateOf<OfflineMapRenderTheme?>(null)
    }
    var hadPeekSelection by remember { mutableStateOf(false) }
    var themeReSyncTrigger by remember { mutableIntStateOf(0) }
    val resolvedRenderTheme = rememberResolvedOfflineRenderTheme(
        sportTypeId = uiState.activeSportTypeId,
        bSportType = uiState.bSportType,
        sessionOverride = sessionRenderThemeOverride
    )
    var editingLocation by remember { mutableStateOf<KnownLocationItem?>(null) }
    var previewRadius by remember { mutableStateOf<Int?>(null) }

    var measuredHeaderHeight by remember(peekSelection) { mutableStateOf<Dp?>(null) }

    LaunchedEffect(targetLocationId) {
        if (targetLocationId != null && targetLocationId > 0) {
            peekSelection = MapPeekSelection.Location(targetLocationId)
        }
    }

    val activeFocusedLocationId = (peekSelection as? MapPeekSelection.Location)?.id
        ?: targetLocationId?.takeIf { it > 0L }

    LaunchedEffect(activeFocusedLocationId) {
        viewModel.setFocusedLocationId(activeFocusedLocationId)
    }

    val scaffoldState = scaffoldStateOverride ?: rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(
            skipHiddenState = false,
            confirmValueChange = { targetValue ->
                if (peekSelection is MapPeekSelection.Location && targetValue == SheetValue.Expanded) {
                    false
                } else {
                    true
                }
            }
        )
    )

    // Effect: When a user clicks a new sheet-backed overlay, ensure the sheet is at least "Partially Expanded" (Peeked)
    LaunchedEffect(peekSelection) {
        if (peekSelection?.isSheetBacked == true) {
            hadPeekSelection = true
            scaffoldState.bottomSheetState.partialExpand()
        } else {
            if (hadPeekSelection) {
                themeReSyncTrigger++
                hadPeekSelection = false
            }
            scaffoldState.bottomSheetState.hide()
        }
    }

    // Effect: When dynamic measurement completes for the active sheet, re-align the resting offset flush to the navigation bar (REQ-UI-221, ATT-1645)
    LaunchedEffect(peekSelection, measuredHeaderHeight) {
        if (peekSelection?.isSheetBacked == true && measuredHeaderHeight != null) {
            if (scaffoldState.bottomSheetState.currentValue == SheetValue.PartiallyExpanded ||
                scaffoldState.bottomSheetState.targetValue == SheetValue.PartiallyExpanded) {
                scaffoldState.bottomSheetState.partialExpand()
            }
        }
    }

    // Effect: Clear peekSelection when the user manually swipes/hides the bottom sheet to Hidden (REQ-UI-2794)
    LaunchedEffect(scaffoldState.bottomSheetState) {
        var previousValue = scaffoldState.bottomSheetState.currentValue
        snapshotFlow { scaffoldState.bottomSheetState.currentValue }.collect { current ->
            if (previousValue != SheetValue.Hidden &&
                current == SheetValue.Hidden &&
                scaffoldState.bottomSheetState.targetValue == SheetValue.Hidden &&
                peekSelection != null
            ) {
                peekSelection = null
            }
            previousValue = current
        }
    }

    if (onStateObserved != null) {
        LaunchedEffect(peekSelection, scaffoldState.bottomSheetState.currentValue, measuredHeaderHeight) {
            onStateObserved(peekSelection, scaffoldState.bottomSheetState.currentValue, measuredHeaderHeight)
        }
    }

    val initialBounds = remember(targetLocationId, uiState.knownLocations) {
        if (targetLocationId != null && targetLocationId > 0) {
            val loc = resolveKnownLocationById(viewModel, uiState.knownLocations, targetLocationId)
            loc?.let { resolveKnownLocationInitialBounds(it.latLng) }
        } else null
    }

    val displayLocations = remember(uiState.knownLocations, editingLocation, previewRadius) {
        val editing = editingLocation
        val radius = previewRadius
        if (editing != null && radius != null) {
            uiState.knownLocations.map { loc ->
                if (loc.id == editing.id) loc.copy(radius = radius) else loc
            }
        } else {
            uiState.knownLocations
        }
    }

    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val maxSheetHeight = maxHeight - statusBarHeight

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetSwipeEnabled = peekSelection !is MapPeekSelection.Location,
            sheetShape = BottomSheetDesign.SheetShape,
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetShadowElevation = BottomSheetDesign.SheetShadowElevation,
            sheetTonalElevation = BottomSheetDesign.SheetTonalElevation,
            sheetPeekHeight = when (val selection = peekSelection) {
                is MapPeekSelection.Segment -> {
                    val base = measuredHeaderHeight ?: BottomSheetDesign.PeekHeightSegment
                    base + navBarHeight
                }
                is MapPeekSelection.Route -> {
                    val routeSummary = allRoutes.find { it.summary.id == selection.id }?.summary
                    val defaultPeek = if (routeSummary?.description.isNullOrEmpty()) {
                        BottomSheetDesign.PeekHeightRoute
                    } else {
                        BottomSheetDesign.PeekHeightRouteWithDescription
                    }
                    val base = measuredHeaderHeight ?: defaultPeek
                    base + navBarHeight
                }
                is MapPeekSelection.Location -> BottomSheetDesign.PeekHeightKnownLocation + navBarHeight
                is MapPeekSelection.Cluster -> {
                    val base = measuredHeaderHeight ?: BottomSheetDesign.PeekHeightWorkout
                    base + navBarHeight
                }
                is MapPeekSelection.Climb -> {
                    if (uiState.climbs.any { it.id == selection.id }) {
                        val base = measuredHeaderHeight ?: BottomSheetDesign.PeekHeightClimb
                        base + navBarHeight
                    } else {
                        0.dp
                    }
                }
                null -> 0.dp
            },
            sheetDragHandle = null,
            sheetContent = {
                val selection = peekSelection
                if (selection != null && selection.isSheetBacked) {
                    Box(modifier = Modifier.fillMaxWidth().height(maxSheetHeight)) {
                        when (selection) {
                            is MapPeekSelection.Cluster -> {
                                val selectedCluster =
                                    uiState.clusters.find { it.id == selection.id }

                                if (selectedCluster != null) {
                                    val rawCluster = allClusters.find { it.id == selection.id }
                                    ClusterOnMapSheet(
                                        cluster = selectedCluster,
                                        rawCluster = rawCluster,
                                        onHeaderHeightMeasured = { measuredHeaderHeight = it },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            is MapPeekSelection.Location -> {
                                val selectedLocation = resolveKnownLocationById(
                                    viewModel = viewModel,
                                    visibleLocations = uiState.knownLocations,
                                    locationId = selection.id
                                )

                                if (selectedLocation != null) {
                                    val isMetric = remember { TrainingApplication.getUnit() == MyUnits.METRIC }
                                    KnownLocationOnMapSheet(
                                        location = selectedLocation,
                                        isMetric = isMetric,
                                        onEdit = { editingLocation = selectedLocation },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            is MapPeekSelection.Segment -> {
                                val selectedSegment =
                                    uiState.segments.find { it.stravaId == selection.id }

                                SegmentOnMapScreen(
                                    segmentSummary = liveSegments.find { it.summary.stravaId == selection.id }?.summary,
                                    segment = selectedSegment,
                                    modifier = Modifier.fillMaxSize(),
                                    useStatusBarsPadding = false,
                                    onHeaderHeightMeasured = { measuredHeaderHeight = it }
                                )
                            }
                            is MapPeekSelection.Route -> {
                                val selectedRoute =
                                    uiState.routes.find { it.id == selection.id }

                                RouteOnMapScreen(
                                    route = selectedRoute,
                                    routeSummary = allRoutes.find { it.summary.id == selection.id }?.summary,
                                    onToggleSelection = {
                                        viewModel.onToggleRoute(
                                            id = selection.id,
                                            selected = it
                                        )
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    useStatusBarsPadding = false,
                                    onHeaderHeightMeasured = { measuredHeaderHeight = it }
                                )
                            }
                            is MapPeekSelection.Climb -> {
                                val selectedClimb =
                                    uiState.climbs.find { it.id == selection.id }

                                if (selectedClimb != null) {
                                    key(selection.id) {
                                        // REQ-STB-028.3: Hydrate full 1-Hz climb geometry lazily for
                                        // detail polyline, scrubber, and exact min/max altitude extrema.
                                        val hydratedClimb by produceState(
                                            initialValue = selectedClimb,
                                            selection.id
                                        ) {
                                            value = hydrateClimbForDetailSafely(viewModel, selectedClimb)
                                        }
                                        ClimbOnMapScreen(
                                            climb = hydratedClimb,
                                            bSportType = uiState.bSportType,
                                            modifier = Modifier.fillMaxSize(),
                                            useStatusBarsPadding = false,
                                            onHeaderHeightMeasured = { measuredHeaderHeight = it }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(1.dp))
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                ATrainingTrackerMap(
                    zoomFocus = if (initialBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.LOCAL_SEGMENTS,
                    initialBounds = initialBounds,
                    bSportType = uiState.bSportType,
                    sportTypeId = uiState.activeSportTypeId,
                    currentLocationFlow = viewModel.currentLocation,
                    renderThemeOverride = sessionRenderThemeOverride,
                    themeReSyncTrigger = themeReSyncTrigger,
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                    onMapClick = { peekSelection = null },
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (GeneralMapLayer.KNOWN_LOCATIONS in enabledLayers) {
                        knownLocations(displayLocations, onLocationClick = { id ->
                            peekSelection = MapPeekSelection.Location(id)
                        })
                    } else if (activeFocusedLocationId != null) {
                        val focusedOnly = displayLocations.filter { it.id == activeFocusedLocationId }
                        if (focusedOnly.isNotEmpty()) {
                            knownLocations(focusedOnly, onLocationClick = { id ->
                                peekSelection = MapPeekSelection.Location(id)
                            })
                        }
                    }
                    if (GeneralMapLayer.SEGMENTS in enabledLayers) {
                        segments(uiState.segments, onSegmentClick = { id ->
                            peekSelection = MapPeekSelection.Segment(id)
                        })
                    }
                    if (GeneralMapLayer.ROUTES in enabledLayers) {
                        routes(uiState.routes, onRouteClick = { id ->
                            peekSelection = MapPeekSelection.Route(id)
                        })
                    }
                    if (GeneralMapLayer.CLUSTERS in enabledLayers) {
                        clusters(uiState.clusters, onClusterClick = { id ->
                            peekSelection = MapPeekSelection.Cluster(id)
                        })
                    }
                    if (GeneralMapLayer.CLIMBS in enabledLayers) {
                        climbs(uiState.climbs, onClimbClick = { id ->
                            peekSelection = MapPeekSelection.Climb(id)
                        })
                    }
                    if (GeneralMapLayer.TRACK in enabledLayers) {
                        markers(uiState.markers)
                        liveTrack(uiState.currentTrack)
                    }
                }

                // Top-Start Navigation Button (REQ-MAP-059.4)
                if (onMenuClick != null || onNavigateBack != null) {
                    val isBack = onNavigateBack != null && onMenuClick == null
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(top = 16.dp, start = 16.dp)
                    ) {
                        Surface(
                            onClick = {
                                if (isBack) onNavigateBack() else onMenuClick?.invoke()
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("map_navigation_button"),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                            shadowElevation = 6.dp,
                            tonalElevation = 2.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Menu,
                                    contentDescription = if (isBack) stringResource(R.string.back) else stringResource(R.string.navigation_drawer_open),
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Floating Layers Button & DropdownMenu (REQ-UI-322)
                var showLayersMenu by remember { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 16.dp, end = 16.dp)
                ) {
                    Surface(
                        onClick = { showLayersMenu = true },
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                        shadowElevation = 6.dp,
                        tonalElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val anyLayerDisabled = enabledLayers.size < GeneralMapLayer.entries.size
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = stringResource(R.string.map_layers),
                                modifier = Modifier.size(22.dp),
                                tint = if (anyLayerDisabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showLayersMenu,
                        onDismissRequest = { showLayersMenu = false }
                    ) {
                        OfflineMapDropdownSourceBlock(
                            onDismissMenu = { showLayersMenu = false },
                            onOpenOfflineMapsOverride = onOpenOfflineMaps,
                            showManageShortcut = false,
                            selectedRenderTheme = resolvedRenderTheme,
                            onSelectRenderTheme = { sessionRenderThemeOverride = it }
                        )
                        HorizontalDivider()
                        GeneralMapLayer.entries.forEach { layer ->
                            val (layerName, layerColor) = when (layer) {
                                GeneralMapLayer.ROUTES -> Pair(
                                    stringResource(R.string.map_layer_routes),
                                    TTColor.RouteSelected
                                )
                                GeneralMapLayer.SEGMENTS -> Pair(
                                    stringResource(R.string.map_layer_segments),
                                    TTColor.StravaOrange
                                )
                                GeneralMapLayer.KNOWN_LOCATIONS -> Pair(
                                    stringResource(R.string.map_layer_locations),
                                    MaterialTheme.colorScheme.tertiary
                                )
                                GeneralMapLayer.TRACK -> Pair(
                                    stringResource(R.string.map_layer_track),
                                    TrackType.BEST.color
                                )
                                GeneralMapLayer.CLUSTERS -> Pair(
                                    stringResource(R.string.map_layer_clusters),
                                    TTColor.Cluster
                                )
                                GeneralMapLayer.CLIMBS -> Pair(
                                    stringResource(R.string.map_layer_climbs),
                                    getClimbCategoryColors(ClimbCategory.CAT_1).first
                                )
                            }

                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Checkbox(
                                            checked = layer in enabledLayers,
                                            onCheckedChange = null
                                        )
                                        Surface(
                                            modifier = Modifier.size(12.dp),
                                            color = layerColor,
                                            shape = RoundedCornerShape(2.dp)
                                        ) {}
                                        Text(
                                            text = layerName,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                },
                                onClick = {
                                    viewModel.toggleLayer(layer)
                                }
                            )
                        }
                        if (onOpenOfflineMaps != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                modifier = Modifier.testTag("map_layers_offline_maps_shortcut"),
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Map,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                text = {
                                    Text(
                                        text = stringResource(R.string.offline_maps_menu_shortcut),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                onClick = {
                                    showLayersMenu = false
                                    onOpenOfflineMaps()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Modal Edit Bottom Sheet
    editingLocation?.let { loc ->
        val isMetric = remember { TrainingApplication.getUnit() == MyUnits.METRIC }
        EditKnownLocationDialog(
            location = loc,
            isMetric = isMetric,
            showMap = false,
            onRadiusChange = { newRadius ->
                previewRadius = newRadius
            },
            onConfirm = { id, name, altitude, radius, source ->
                viewModel.updateKnownLocation(id, name, altitude, radius, source)
                previewRadius = null
                editingLocation = null
            },
            onDismiss = {
                previewRadius = null
                editingLocation = null
            }
        )
    }

    // Handle system back button to close the peek
    BackHandler(enabled = peekSelection != null) {
        peekSelection = null
    }
}

/**
 * Bottom sheet peek layout for favorite locations (Lieblingsorte) on the central map.
 * Formatted identically to the list entry in [KnownLocationsScreen], with an Edit icon (REQ-UI-180).
 */
@Composable
fun KnownLocationOnMapSheet(
    location: KnownLocationItem,
    isMetric: Boolean,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = location.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.Edit),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Prominent Altitude Metric
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ascent),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = KnownLocationsUnitConversions.formatAltitude(location.altitude, isMetric),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Number of Starts
                Text(
                    text = pluralStringResource(R.plurals.known_locations_starts, location.hitCount, location.hitCount),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Bottom sheet peek layout for favorite route clusters (Lieblingsstrecken) on the central map (REQ-UI-322).
 */
@Composable
fun ClusterOnMapSheet(
    cluster: MapCluster,
    rawCluster: WorkoutCluster? = null,
    clustersViewModel: WorkoutClustersViewModel = viewModel(),
    onHeaderHeightMeasured: ((Dp) -> Unit)? = null,
    onHitCountClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resolvedCluster = remember(cluster, rawCluster) {
        rawCluster ?: WorkoutCluster(
            id = cluster.id,
            name = cluster.name,
            probableSportId = 0L,
            startLat = cluster.latLngs.firstOrNull()?.latitude ?: 0.0,
            startLng = cluster.latLngs.firstOrNull()?.longitude ?: 0.0,
            endLat = cluster.latLngs.lastOrNull()?.latitude ?: 0.0,
            endLng = cluster.latLngs.lastOrNull()?.longitude ?: 0.0,
            maxDispLat = cluster.latLngs.lastOrNull()?.latitude ?: 0.0,
            maxDispLng = cluster.latLngs.lastOrNull()?.longitude ?: 0.0,
            refDistance = cluster.refDistance,
            hitCount = cluster.hitCount,
            bSportType = cluster.bSportType
        )
    }

    LaunchedEffect(resolvedCluster.id) {
        clustersViewModel.selectCluster(resolvedCluster)
    }

    val linkedRoute by clustersViewModel.linkedRoute.collectAsStateWithLifecycle()
    val mapState by clustersViewModel.mapState.collectAsStateWithLifecycle()
    val enabledMarkerTypes by clustersViewModel.enabledMarkerTypes.collectAsStateWithLifecycle()

    val clusterBounds = remember(resolvedCluster, cluster.latLngs) {
        resolveClusterMapBounds(
            minLat = resolvedCluster.minLat,
            minLng = resolvedCluster.minLng,
            maxLat = resolvedCluster.maxLat,
            maxLng = resolvedCluster.maxLng,
            latLngs = cluster.latLngs
        )
    }

    val startLabel = stringResource(R.string.start)
    val endLabel = stringResource(R.string.end)
    val isPointToPoint = remember(resolvedCluster) { resolvedCluster.isPointToPoint }
    val apexLabel = if (isPointToPoint) stringResource(R.string.route_apex) else stringResource(R.string.max_line_distance)
    val minAltLabel = stringResource(R.string.marker_min_altitude)
    val maxAltLabel = stringResource(R.string.marker_max_altitude)

    val fingerprintMarkers = remember(
        resolvedCluster,
        enabledMarkerTypes,
        startLabel,
        endLabel,
        apexLabel,
        minAltLabel,
        maxAltLabel
    ) {
        val list = mutableListOf<LocationMarker>()

        if (enabledMarkerTypes.contains(ClusterMarkerType.START) &&
            GeoUtils.isValidGpsCoordinate(resolvedCluster.startLat, resolvedCluster.startLng)
        ) {
            list.add(
                LocationMarker(
                    position = LatLng(resolvedCluster.startLat, resolvedCluster.startLng),
                    iconResId = R.drawable.control_start,
                    title = startLabel,
                    iconDescriptor = createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint),
                    draggable = false
                )
            )
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.END) &&
            GeoUtils.isValidGpsCoordinate(resolvedCluster.endLat, resolvedCluster.endLng)
        ) {
            list.add(
                LocationMarker(
                    position = LatLng(resolvedCluster.endLat, resolvedCluster.endLng),
                    iconResId = R.drawable.control_stop,
                    title = endLabel,
                    iconDescriptor = createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint),
                    draggable = false
                )
            )
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.DISTANCE) &&
            GeoUtils.isValidGpsCoordinate(resolvedCluster.maxDispLat, resolvedCluster.maxDispLng)
        ) {
            list.add(
                LocationMarker(
                    position = LatLng(resolvedCluster.maxDispLat, resolvedCluster.maxDispLng),
                    iconResId = R.drawable.ic_distance,
                    title = apexLabel,
                    iconDescriptor = createSensorMarker(context, R.drawable.ic_distance, TTColor.ApexPoint),
                    draggable = false
                )
            )
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.ALTITUDE_MIN)) {
            resolvedCluster.minAltLatLng
                ?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
                ?.let { minAltPos ->
                list.add(
                    LocationMarker(
                        position = minAltPos,
                        iconResId = R.drawable.ic_altitude_min,
                        title = minAltLabel,
                        iconDescriptor = createSensorMarker(context, R.drawable.ic_altitude_min, TTColor.MinAltitude),
                        draggable = false
                    )
                )
            }
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.ALTITUDE_MAX)) {
            resolvedCluster.maxAltLatLng
                ?.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
                ?.let { maxAltPos ->
                list.add(
                    LocationMarker(
                        position = maxAltPos,
                        iconResId = R.drawable.ic_altitude_max,
                        title = maxAltLabel,
                        iconDescriptor = createSensorMarker(context, R.drawable.ic_altitude_max, TTColor.MaxAltitude),
                        draggable = false
                    )
                )
            }
        }

        list
    }

    val filteredMemberMarkers = remember(mapState.memberMarkers, enabledMarkerTypes) {
        mapState.memberMarkers
            .filter { enabledMarkerTypes.contains(it.markerType) }
            .map { marker ->
                val color = when (marker.markerType) {
                    ClusterMarkerType.START -> TTColor.StartPoint
                    ClusterMarkerType.END -> TTColor.EndPoint
                    ClusterMarkerType.DISTANCE -> TTColor.ApexPoint
                    ClusterMarkerType.ALTITUDE_MIN -> TTColor.MinAltitude
                    ClusterMarkerType.ALTITUDE_MAX -> TTColor.MaxAltitude
                }
                LocationMarker(
                    position = marker.pos,
                    iconResId = marker.iconResId,
                    title = marker.title,
                    iconDescriptor = createSensorMarker(context, marker.iconResId, color, Color.White),
                    alpha = 0.5f
                )
            }
    }

    val heatmapOpacity = when {
        resolvedCluster.hitCount <= 5 -> 0.6
        resolvedCluster.hitCount <= 20 -> 0.8
        else -> 1.0
    }

    MapDetailLayout(
        bSportType = resolvedCluster.bSportType,
        zoomFocus = if (clusterBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        initialBounds = clusterBounds,
        activeScrubPath = null,
        showMap = true,
        useStatusBarsPadding = false,
        showElevationProfile = false,
        showZoomControls = false,
        showTelemetryCharts = false,
        onHeaderHeightMeasured = onHeaderHeightMeasured,
        header = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                WorkoutClusterIdentityRow(
                    cluster = resolvedCluster,
                    viewModel = clustersViewModel,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                WorkoutClusterMetadataBlock(
                    cluster = resolvedCluster,
                    viewModel = clustersViewModel,
                    modifier = Modifier.fillMaxWidth(),
                    includeSpacer = false,
                    onHitCountClick = onHitCountClick
                )
            }
        },
        overlay = {
            if (mapState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        mapContent = {
            heatmap(
                allPaths = mapState.heatmapPaths,
                opacity = heatmapOpacity,
                colorLut = ThermalColorLut.CLASSIC_BLUE,
                normalizeCorridors = false,
                useClassicStepIntensity = true
            )

            linkedRoute?.let { route ->
                path(route.toMapRoute().copy(isSelected = true), alpha = 1.0f)
            }

            mapState.tracks.forEach { track ->
                path(track, alpha = 0.3f)
            }

            markers(filteredMemberMarkers)
            markers(fingerprintMarkers)
        },
        modifier = modifier
    )
}

private const val DEFAULT_KNOWN_LOC_DELTA_DEG = 0.005
private const val MAP_MAX_LAT_DEG = 90.0
private const val MAP_HALF_CIRCLE_DEG = 180.0
private const val MAP_FULL_CIRCLE_DEG = 360.0

internal fun resolveKnownLocationInitialBounds(
    latLng: LatLng,
    delta: Double = DEFAULT_KNOWN_LOC_DELTA_DEG
): LatLngBounds? {
    if (!GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)) return null
    val safeDelta = if (delta.isFinite() && delta > 0.0) delta else DEFAULT_KNOWN_LOC_DELTA_DEG
    val swLat = (latLng.latitude - safeDelta).coerceIn(-MAP_MAX_LAT_DEG, MAP_MAX_LAT_DEG)
    val neLat = (latLng.latitude + safeDelta).coerceIn(swLat, MAP_MAX_LAT_DEG)
    val swLng = (((latLng.longitude - safeDelta) + MAP_HALF_CIRCLE_DEG) % MAP_FULL_CIRCLE_DEG +
        MAP_FULL_CIRCLE_DEG) % MAP_FULL_CIRCLE_DEG - MAP_HALF_CIRCLE_DEG
    val neLng = (((latLng.longitude + safeDelta) + MAP_HALF_CIRCLE_DEG) % MAP_FULL_CIRCLE_DEG +
        MAP_FULL_CIRCLE_DEG) % MAP_FULL_CIRCLE_DEG - MAP_HALF_CIRCLE_DEG
    return LatLngBounds(LatLng(swLat, swLng), LatLng(neLat, neLng))
}

internal fun resolveClusterMapBounds(
    minLat: Double?,
    minLng: Double?,
    maxLat: Double?,
    maxLng: Double?,
    latLngs: List<LatLng>
): LatLngBounds? = buildValidatedBounds(minLat = minLat, minLng = minLng, maxLat = maxLat, maxLng = maxLng)
    ?: run {
        val builder = LatLngBounds.builder()
        var validCount = 0
        latLngs.forEach { pt ->
            if (GeoUtils.isValidGpsCoordinate(pt.latitude, pt.longitude)) {
                builder.include(pt)
                validCount++
            }
        }
        if (validCount == 0) null else runCatching { builder.build() }.getOrNull()
    }
