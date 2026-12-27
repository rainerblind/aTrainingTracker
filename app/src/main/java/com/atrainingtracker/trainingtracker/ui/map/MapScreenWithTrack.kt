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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.knownlocations.EditKnownLocationDialog
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlinx.coroutines.CancellationException

private const val DEFAULT_KNOWN_LOC_DELTA_DEG = 0.005
private const val MAP_MAX_LAT_DEG = 90.0
private const val MAP_HALF_CIRCLE_DEG = 180.0
private const val MAP_FULL_CIRCLE_DEG = 360.0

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
            restore = ::restoreMapPeekSelection
        )

        private fun restoreMapPeekSelection(saved: Any): MapPeekSelection? {
            val list = saved as? List<*>
            val tag = if (list != null && list.size == 2) list[0] as? String else null
            val id = if (tag != null) (list?.get(1) as? Number)?.toLong() else null
            return if (tag == null || id == null) {
                null
            } else {
                when (tag) {
                    TAG_SEGMENT -> Segment(id)
                    TAG_ROUTE -> Route(id)
                    TAG_CLUSTER -> Cluster(id)
                    TAG_LOCATION -> Location(id)
                    TAG_CLIMB -> Climb(id)
                    else -> null
                }
            }
        }
    }
}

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
    return if (isRicherMatch) requireNotNull(full) else selectedClimb
}

/**
 * Top-level Composable for Map with current track, live segments, routes, and favorite locations
 * (`REQ-UI-159`, `REQ-UI-180`).
 */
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

internal fun resolveKnownLocationById(
    viewModel: MapFragmentWithTrackViewModel,
    visibleLocations: List<KnownLocationItem>,
    locationId: Long
): KnownLocationItem? = visibleLocations.find { it.id == locationId }
    ?: runCatching {
        (viewModel.knownLocations.value as? List<*>)
            ?.filterIsInstance<KnownLocationItem>()
            ?.find { it.id == locationId }
    }.getOrNull()

private fun resolvePeekSheetHeight(
    selection: MapPeekSelection?,
    measuredHeaderHeight: Dp?,
    allRoutes: List<RouteWithPath>,
    uiState: MapFragmentUIState,
    navBarHeight: Dp
): Dp = when (selection) {
    is MapPeekSelection.Segment -> (measuredHeaderHeight ?: BottomSheetDesign.PeekHeightSegment) + navBarHeight
    is MapPeekSelection.Route -> {
        val routeSummary = allRoutes.find { it.summary.id == selection.id }?.summary
        val defaultPeek = if (routeSummary?.description.isNullOrEmpty()) {
            BottomSheetDesign.PeekHeightRoute
        } else {
            BottomSheetDesign.PeekHeightRouteWithDescription
        }
        (measuredHeaderHeight ?: defaultPeek) + navBarHeight
    }
    is MapPeekSelection.Location -> BottomSheetDesign.PeekHeightKnownLocation + navBarHeight
    is MapPeekSelection.Cluster -> (measuredHeaderHeight ?: BottomSheetDesign.PeekHeightWorkout) + navBarHeight
    is MapPeekSelection.Climb -> if (uiState.climbs.any { it.id == selection.id }) {
        (measuredHeaderHeight ?: BottomSheetDesign.PeekHeightClimb) + navBarHeight
    } else {
        0.dp
    }
    null -> 0.dp
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapScreenWithTrackContent(
    viewModel: MapFragmentWithTrackViewModel,
    targetLocationId: Long? = null,
    modifier: Modifier = Modifier,
    onMenuClick: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onOpenOfflineMaps: (() -> Unit)? = null,
    initialPeekSelection: MapPeekSelection? =
        targetLocationId?.takeIf { it > 0 }?.let { MapPeekSelection.Location(it) },
    scaffoldStateOverride: BottomSheetScaffoldState? = null,
    onStateObserved: ((MapPeekSelection?, SheetValue, Dp?) -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val liveSegments by viewModel.liveSegments.collectAsStateWithLifecycle()
    val allRoutes by viewModel.allRoutes.collectAsStateWithLifecycle()
    val allClusters by viewModel.allClusters.collectAsStateWithLifecycle()
    val enabledLayers by viewModel.enabledLayers.collectAsStateWithLifecycle()

    var peekSelection by rememberSaveable(stateSaver = MapPeekSelection.Saver) {
        mutableStateOf(initialPeekSelection)
    }
    var sessionRenderThemeOverride by rememberSaveable { mutableStateOf<OfflineMapRenderTheme?>(null) }
    var themeReSyncTrigger by remember { mutableIntStateOf(0) }
    val resolvedRenderTheme = rememberResolvedOfflineRenderTheme(
        uiState.activeSportTypeId, uiState.bSportType, sessionOverride = sessionRenderThemeOverride
    )
    var editingLocation by remember { mutableStateOf<KnownLocationItem?>(null) }
    var previewRadius by remember { mutableStateOf<Int?>(null) }
    var measuredHeaderHeight by remember(peekSelection) { mutableStateOf<Dp?>(null) }

    val activeFocusedLocationId = rememberSyncedFocusedLocationId(
        viewModel, targetLocationId, peekSelection, onPeekSelectionChange = { peekSelection = it }
    )
    val scaffoldState = scaffoldStateOverride ?: rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(
            skipHiddenState = false,
            confirmValueChange = { targetValue ->
                !(peekSelection is MapPeekSelection.Location && targetValue == SheetValue.Expanded)
            }
        )
    )
    SyncMapPeekBottomSheetEffects(
        scaffoldState, peekSelection, measuredHeaderHeight,
        onThemeReSync = { themeReSyncTrigger++ }, onClearSelection = { peekSelection = null },
        onStateObserved = onStateObserved
    )

    MapScreenWithTrackScaffold(
        modifier = modifier, scaffoldState = scaffoldState, peekSelection = peekSelection,
        measuredHeaderHeight = measuredHeaderHeight, onHeaderHeightMeasured = { measuredHeaderHeight = it },
        uiState = uiState, viewModel = viewModel, liveSegments = liveSegments, allRoutes = allRoutes,
        allClusters = allClusters, enabledLayers = enabledLayers,
        displayLocations = rememberPreviewAdjustedLocations(uiState.knownLocations, editingLocation, previewRadius),
        activeFocusedLocationId = activeFocusedLocationId,
        initialBounds = rememberTargetLocationBounds(viewModel, targetLocationId, uiState.knownLocations),
        sessionRenderThemeOverride = sessionRenderThemeOverride, resolvedRenderTheme = resolvedRenderTheme,
        themeReSyncTrigger = themeReSyncTrigger, onSelectPeek = { peekSelection = it },
        onEditLocation = { editingLocation = it }, onMenuClick = onMenuClick, onNavigateBack = onNavigateBack,
        onSelectRenderTheme = { sessionRenderThemeOverride = it }, onOpenOfflineMaps = onOpenOfflineMaps
    )
    editingLocation?.let { loc ->
        MapScreenEditLocationDialogHost(
            location = loc,
            viewModel = viewModel,
            onRadiusChange = { previewRadius = it },
            onFinished = {
                previewRadius = null
                editingLocation = null
            }
        )
    }
    BackHandler(enabled = peekSelection != null) { peekSelection = null }
}

@Composable
private fun MapScreenEditLocationDialogHost(
    location: KnownLocationItem,
    viewModel: MapFragmentWithTrackViewModel,
    onRadiusChange: (Int) -> Unit,
    onFinished: () -> Unit
) {
    val isMetric = remember { TrainingApplication.getUnit() == MyUnits.METRIC }
    EditKnownLocationDialog(
        location = location,
        isMetric = isMetric,
        showMap = false,
        onRadiusChange = onRadiusChange,
        onConfirm = { id, name, altitude, radius, source ->
            viewModel.updateKnownLocation(id, name, altitude, radius, source)
            onFinished()
        },
        onDismiss = onFinished
    )
}

@Composable
private fun rememberSyncedFocusedLocationId(
    viewModel: MapFragmentWithTrackViewModel,
    targetLocationId: Long?,
    peekSelection: MapPeekSelection?,
    onPeekSelectionChange: (MapPeekSelection) -> Unit
): Long? {
    LaunchedEffect(targetLocationId) {
        if (targetLocationId != null && targetLocationId > 0) {
            onPeekSelectionChange(MapPeekSelection.Location(targetLocationId))
        }
    }
    val activeFocusedLocationId = (peekSelection as? MapPeekSelection.Location)?.id
        ?: targetLocationId?.takeIf { it > 0L }
    LaunchedEffect(activeFocusedLocationId) {
        viewModel.setFocusedLocationId(activeFocusedLocationId)
    }
    return activeFocusedLocationId
}

@Composable
private fun rememberTargetLocationBounds(
    viewModel: MapFragmentWithTrackViewModel,
    targetLocationId: Long?,
    knownLocations: List<KnownLocationItem>
): LatLngBounds? = remember(targetLocationId, knownLocations) {
    targetLocationId?.takeIf { it > 0 }?.let { id ->
        resolveKnownLocationById(viewModel, knownLocations, id)?.let { resolveKnownLocationInitialBounds(it.latLng) }
    }
}

@Composable
private fun rememberPreviewAdjustedLocations(
    knownLocations: List<KnownLocationItem>,
    editingLocation: KnownLocationItem?,
    previewRadius: Int?
): List<KnownLocationItem> = remember(knownLocations, editingLocation, previewRadius) {
    if (editingLocation != null && previewRadius != null) {
        knownLocations.map { loc -> if (loc.id == editingLocation.id) loc.copy(radius = previewRadius) else loc }
    } else {
        knownLocations
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapScreenWithTrackScaffold(
    modifier: Modifier,
    scaffoldState: BottomSheetScaffoldState,
    peekSelection: MapPeekSelection?,
    measuredHeaderHeight: Dp?,
    onHeaderHeightMeasured: (Dp) -> Unit,
    uiState: MapFragmentUIState,
    viewModel: MapFragmentWithTrackViewModel,
    liveSegments: List<SegmentWithPath>,
    allRoutes: List<RouteWithPath>,
    allClusters: List<WorkoutCluster>,
    enabledLayers: Set<GeneralMapLayer>,
    displayLocations: List<KnownLocationItem>,
    activeFocusedLocationId: Long?,
    initialBounds: LatLngBounds?,
    sessionRenderThemeOverride: OfflineMapRenderTheme?,
    resolvedRenderTheme: OfflineMapRenderTheme?,
    themeReSyncTrigger: Int,
    onSelectPeek: (MapPeekSelection?) -> Unit,
    onEditLocation: (KnownLocationItem) -> Unit,
    onMenuClick: (() -> Unit)?,
    onNavigateBack: (() -> Unit)?,
    onSelectRenderTheme: (OfflineMapRenderTheme?) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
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
            sheetPeekHeight = resolvePeekSheetHeight(
                peekSelection, measuredHeaderHeight, allRoutes, uiState, navBarHeight
            ),
            sheetDragHandle = null,
            sheetContent = {
                MapPeekSheetContent(
                    selection = peekSelection, maxSheetHeight = maxSheetHeight, uiState = uiState,
                    viewModel = viewModel, liveSegments = liveSegments, allRoutes = allRoutes,
                    allClusters = allClusters, onHeaderHeightMeasured = onHeaderHeightMeasured,
                    onEditLocation = onEditLocation
                )
            }
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                val mapFocus = if (initialBounds != null) {
                    MapZoomFocus.EXPLICIT_BOUNDS
                } else {
                    MapZoomFocus.LOCAL_SEGMENTS
                }
                ATrainingTrackerMap(
                    zoomFocus = mapFocus, initialBounds = initialBounds, bSportType = uiState.bSportType,
                    sportTypeId = uiState.activeSportTypeId, currentLocationFlow = viewModel.currentLocation,
                    renderThemeOverride = sessionRenderThemeOverride, themeReSyncTrigger = themeReSyncTrigger,
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                    onMapClick = { onSelectPeek(null) }, modifier = Modifier.fillMaxSize()
                ) {
                    renderGeneralMapLayers(
                        enabledLayers = enabledLayers, displayLocations = displayLocations,
                        activeFocusedLocationId = activeFocusedLocationId,
                        uiState = uiState, onSelectPeek = onSelectPeek
                    )
                }
                MapScreenNavigationButton(onMenuClick = onMenuClick, onNavigateBack = onNavigateBack)
                MapScreenLayersMenuButton(
                    enabledLayers = enabledLayers, resolvedRenderTheme = resolvedRenderTheme,
                    onSelectRenderTheme = onSelectRenderTheme, onToggleLayer = viewModel::toggleLayer,
                    onOpenOfflineMaps = onOpenOfflineMaps
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncMapPeekBottomSheetEffects(
    scaffoldState: BottomSheetScaffoldState,
    peekSelection: MapPeekSelection?,
    measuredHeaderHeight: Dp?,
    onThemeReSync: () -> Unit,
    onClearSelection: () -> Unit,
    onStateObserved: ((MapPeekSelection?, SheetValue, Dp?) -> Unit)?
) {
    var hadPeekSelection by remember { mutableStateOf(false) }
    val latestPeekSelection by rememberUpdatedState(peekSelection)
    val latestOnThemeReSync by rememberUpdatedState(onThemeReSync)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)

    LaunchedEffect(peekSelection) {
        if (peekSelection?.isSheetBacked == true) {
            hadPeekSelection = true
            scaffoldState.bottomSheetState.partialExpand()
        } else {
            if (hadPeekSelection) {
                latestOnThemeReSync()
                hadPeekSelection = false
            }
            scaffoldState.bottomSheetState.hide()
        }
    }

    LaunchedEffect(peekSelection, measuredHeaderHeight) {
        val isPartiallyExpanded = scaffoldState.bottomSheetState.currentValue == SheetValue.PartiallyExpanded ||
            scaffoldState.bottomSheetState.targetValue == SheetValue.PartiallyExpanded
        if (peekSelection?.isSheetBacked == true && measuredHeaderHeight != null && isPartiallyExpanded) {
            scaffoldState.bottomSheetState.partialExpand()
        }
    }

    LaunchedEffect(scaffoldState.bottomSheetState) {
        var previousValue = scaffoldState.bottomSheetState.currentValue
        snapshotFlow { scaffoldState.bottomSheetState.currentValue }.collect { current ->
            val becameHidden = previousValue != SheetValue.Hidden &&
                current == SheetValue.Hidden &&
                scaffoldState.bottomSheetState.targetValue == SheetValue.Hidden
            if (becameHidden && latestPeekSelection != null) {
                latestOnClearSelection()
            }
            previousValue = current
        }
    }

    if (onStateObserved != null) {
        LaunchedEffect(peekSelection, scaffoldState.bottomSheetState.currentValue, measuredHeaderHeight) {
            onStateObserved(peekSelection, scaffoldState.bottomSheetState.currentValue, measuredHeaderHeight)
        }
    }
}

private fun MapContentScope.renderGeneralMapLayers(
    enabledLayers: Set<GeneralMapLayer>,
    displayLocations: List<KnownLocationItem>,
    activeFocusedLocationId: Long?,
    uiState: MapFragmentUIState,
    onSelectPeek: (MapPeekSelection) -> Unit
) {
    if (GeneralMapLayer.KNOWN_LOCATIONS in enabledLayers) {
        knownLocations(displayLocations, onLocationClick = { onSelectPeek(MapPeekSelection.Location(it)) })
    } else if (activeFocusedLocationId != null) {
        val focusedOnly = displayLocations.filter { it.id == activeFocusedLocationId }
        if (focusedOnly.isNotEmpty()) {
            knownLocations(focusedOnly, onLocationClick = { onSelectPeek(MapPeekSelection.Location(it)) })
        }
    }
    if (GeneralMapLayer.SEGMENTS in enabledLayers) {
        segments(uiState.segments, onSegmentClick = { onSelectPeek(MapPeekSelection.Segment(it)) })
    }
    if (GeneralMapLayer.ROUTES in enabledLayers) {
        routes(uiState.routes, onRouteClick = { onSelectPeek(MapPeekSelection.Route(it)) })
    }
    if (GeneralMapLayer.CLUSTERS in enabledLayers) {
        clusters(uiState.clusters, onClusterClick = { onSelectPeek(MapPeekSelection.Cluster(it)) })
    }
    if (GeneralMapLayer.CLIMBS in enabledLayers) {
        climbs(uiState.climbs, onClimbClick = { onSelectPeek(MapPeekSelection.Climb(it)) })
    }
    if (GeneralMapLayer.TRACK in enabledLayers) {
        markers(uiState.markers)
        liveTrack(uiState.currentTrack)
    }
}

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
