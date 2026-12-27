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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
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
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbOnMapScreen
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterMarkerType
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterIdentityRow
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClusterMetadataBlock
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.clusters.buildClusterMemberLocationMarkers
import com.google.android.gms.maps.model.LatLngBounds
import com.atrainingtracker.trainingtracker.ui.clusters.resolveClusterMarkerDescriptors
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsUnitConversions
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDropdownSourceBlock
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.routes.RouteOnMapScreen
import com.atrainingtracker.trainingtracker.ui.segments.SegmentOnMapScreen
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng

private const val CLUSTER_HEATMAP_LOW_HIT_THRESHOLD = 5
private const val CLUSTER_HEATMAP_MED_HIT_THRESHOLD = 20
private const val CLUSTER_HEATMAP_LOW_OPACITY = 0.6
private const val CLUSTER_HEATMAP_MED_OPACITY = 0.8
private const val CLUSTER_LOADING_SCRIM_ALPHA = 0.2f
private const val CLUSTER_MEMBER_TRACK_ALPHA = 0.3f
private val MAP_CHROME_INSET = 16.dp
private val MAP_CHROME_BUTTON_SIZE = 44.dp
private val MAP_CHROME_SHADOW = 6.dp
private val MAP_CHROME_TONAL = 2.dp
private val MAP_CHROME_ICON_SIZE = 22.dp
private val LAYER_ROW_SPACING = 12.dp
private val LAYER_SWATCH_SIZE = 12.dp
private val KNOWN_LOC_SHEET_PADDING_H = 16.dp
private val KNOWN_LOC_SHEET_PADDING_TOP = 16.dp
private val KNOWN_LOC_SHEET_PADDING_BOTTOM = 12.dp
private val KNOWN_LOC_ROW_SPACING = 4.dp
private val KNOWN_LOC_EDIT_ICON_SIZE = 24.dp
private val KNOWN_LOC_METRICS_SPACING = 16.dp
private val KNOWN_LOC_ALT_ICON_SIZE = 18.dp
private val CLUSTER_HEADER_PADDING_H = 16.dp
private val CLUSTER_HEADER_PADDING_V = 8.dp
private val CLUSTER_HEADER_SPACER = 4.dp

@Composable
internal fun BoxScope.MapScreenNavigationButton(
    onMenuClick: (() -> Unit)?,
    onNavigateBack: (() -> Unit)?
) {
    if (onMenuClick == null && onNavigateBack == null) return
    val isBack = onNavigateBack != null && onMenuClick == null
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .statusBarsPadding()
            .padding(top = MAP_CHROME_INSET, start = MAP_CHROME_INSET)
    ) {
        Surface(
            onClick = { if (isBack) onNavigateBack() else onMenuClick?.invoke() },
            modifier = Modifier
                .size(MAP_CHROME_BUTTON_SIZE)
                .testTag("map_navigation_button"),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = MAP_CHROME_SHADOW,
            tonalElevation = MAP_CHROME_TONAL
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Menu,
                    contentDescription = if (isBack) {
                        stringResource(R.string.back)
                    } else {
                        stringResource(R.string.navigation_drawer_open)
                    },
                    modifier = Modifier.size(MAP_CHROME_ICON_SIZE),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.MapScreenLayersMenuButton(
    enabledLayers: Set<GeneralMapLayer>,
    resolvedRenderTheme: OfflineMapRenderTheme?,
    onSelectRenderTheme: (OfflineMapRenderTheme?) -> Unit,
    onToggleLayer: (GeneralMapLayer) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    var showLayersMenu by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(top = MAP_CHROME_INSET, end = MAP_CHROME_INSET)
    ) {
        Surface(
            onClick = { showLayersMenu = true },
            modifier = Modifier.size(MAP_CHROME_BUTTON_SIZE),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = MAP_CHROME_SHADOW,
            tonalElevation = MAP_CHROME_TONAL
        ) {
            Box(contentAlignment = Alignment.Center) {
                val anyLayerDisabled = enabledLayers.size < GeneralMapLayer.entries.size
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = stringResource(R.string.map_layers),
                    modifier = Modifier.size(MAP_CHROME_ICON_SIZE),
                    tint = if (anyLayerDisabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        MapScreenLayersDropdown(
            expanded = showLayersMenu,
            onDismiss = { showLayersMenu = false },
            enabledLayers = enabledLayers,
            resolvedRenderTheme = resolvedRenderTheme,
            onSelectRenderTheme = onSelectRenderTheme,
            onToggleLayer = onToggleLayer,
            onOpenOfflineMaps = onOpenOfflineMaps
        )
    }
}

@Composable
private fun MapScreenLayersDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    enabledLayers: Set<GeneralMapLayer>,
    resolvedRenderTheme: OfflineMapRenderTheme?,
    onSelectRenderTheme: (OfflineMapRenderTheme?) -> Unit,
    onToggleLayer: (GeneralMapLayer) -> Unit,
    onOpenOfflineMaps: (() -> Unit)?
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        OfflineMapDropdownSourceBlock(
            onDismissMenu = onDismiss,
            onOpenOfflineMapsOverride = onOpenOfflineMaps,
            showManageShortcut = false,
            selectedRenderTheme = resolvedRenderTheme,
            onSelectRenderTheme = onSelectRenderTheme
        )
        HorizontalDivider()
        GeneralMapLayer.entries.forEach { layer ->
            val (layerName, layerColor) = resolveGeneralMapLayerPresentation(layer)
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LAYER_ROW_SPACING)
                    ) {
                        Checkbox(checked = layer in enabledLayers, onCheckedChange = null)
                        Surface(
                            modifier = Modifier.size(LAYER_SWATCH_SIZE),
                            color = layerColor,
                            shape = RoundedCornerShape(2.dp)
                        ) {}
                        Text(text = layerName, style = MaterialTheme.typography.bodyMedium)
                    }
                },
                onClick = { onToggleLayer(layer) }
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
                    onDismiss()
                    onOpenOfflineMaps()
                }
            )
        }
    }
}

@Composable
private fun resolveGeneralMapLayerPresentation(layer: GeneralMapLayer): Pair<String, Color> = when (layer) {
    GeneralMapLayer.ROUTES -> Pair(stringResource(R.string.map_layer_routes), TTColor.RouteSelected)
    GeneralMapLayer.SEGMENTS -> Pair(stringResource(R.string.map_layer_segments), TTColor.StravaOrange)
    GeneralMapLayer.KNOWN_LOCATIONS -> Pair(
        stringResource(R.string.map_layer_locations),
        MaterialTheme.colorScheme.tertiary
    )
    GeneralMapLayer.TRACK -> Pair(stringResource(R.string.map_layer_track), TrackType.BEST.color)
    GeneralMapLayer.CLUSTERS -> Pair(stringResource(R.string.map_layer_clusters), TTColor.Cluster)
    GeneralMapLayer.CLIMBS -> Pair(
        stringResource(R.string.map_layer_climbs),
        getClimbCategoryColors(ClimbCategory.CAT_1).first
    )
}

@Composable
internal fun MapPeekSheetContent(
    selection: MapPeekSelection?,
    maxSheetHeight: Dp,
    uiState: MapFragmentUIState,
    viewModel: MapFragmentWithTrackViewModel,
    liveSegments: List<SegmentWithPath>,
    allRoutes: List<RouteWithPath>,
    allClusters: List<WorkoutCluster>,
    onHeaderHeightMeasured: (Dp) -> Unit,
    onEditLocation: (KnownLocationItem) -> Unit
) {
    if (selection == null || !selection.isSheetBacked) {
        Spacer(modifier = Modifier.height(1.dp))
        return
    }
    Box(modifier = Modifier.fillMaxWidth().height(maxSheetHeight)) {
        when (selection) {
            is MapPeekSelection.Cluster -> uiState.clusters.find { it.id == selection.id }?.let { selectedCluster ->
                ClusterOnMapSheet(
                    cluster = selectedCluster,
                    rawCluster = allClusters.find { it.id == selection.id },
                    onHeaderHeightMeasured = onHeaderHeightMeasured,
                    modifier = Modifier.fillMaxSize()
                )
            }
            is MapPeekSelection.Location -> resolveKnownLocationById(
                viewModel, uiState.knownLocations, selection.id
            )?.let { selectedLocation ->
                val isMetric = remember { TrainingApplication.getUnit() == MyUnits.METRIC }
                KnownLocationOnMapSheet(
                    location = selectedLocation,
                    isMetric = isMetric,
                    onEdit = { onEditLocation(selectedLocation) },
                    modifier = Modifier.fillMaxSize()
                )
            }
            is MapPeekSelection.Segment -> SegmentOnMapScreen(
                segmentSummary = liveSegments.find { it.summary.stravaId == selection.id }?.summary,
                segment = uiState.segments.find { it.stravaId == selection.id },
                modifier = Modifier.fillMaxSize(),
                useStatusBarsPadding = false,
                onHeaderHeightMeasured = onHeaderHeightMeasured
            )
            is MapPeekSelection.Route -> RouteOnMapScreen(
                route = uiState.routes.find { it.id == selection.id },
                routeSummary = allRoutes.find { it.summary.id == selection.id }?.summary,
                onToggleSelection = { viewModel.onToggleRoute(id = selection.id, selected = it) },
                modifier = Modifier.fillMaxSize(),
                useStatusBarsPadding = false,
                onHeaderHeightMeasured = onHeaderHeightMeasured
            )
            is MapPeekSelection.Climb -> uiState.climbs.find { it.id == selection.id }?.let { selectedClimb ->
                key(selection.id) {
                    val hydratedClimb by produceState(initialValue = selectedClimb, selection.id) {
                        value = hydrateClimbForDetailSafely(viewModel, selectedClimb)
                    }
                    ClimbOnMapScreen(
                        climb = hydratedClimb,
                        bSportType = uiState.bSportType,
                        modifier = Modifier.fillMaxSize(),
                        useStatusBarsPadding = false,
                        onHeaderHeightMeasured = onHeaderHeightMeasured
                    )
                }
            }
        }
    }
}

/**
 * Bottom sheet peek layout for favorite locations (Lieblingsorte) on the central map.
 * Formatted identically to the list entry in `KnownLocationsScreen`, with an Edit icon (`REQ-UI-180`).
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
            .padding(
                start = KNOWN_LOC_SHEET_PADDING_H,
                end = KNOWN_LOC_SHEET_PADDING_H,
                top = KNOWN_LOC_SHEET_PADDING_TOP,
                bottom = KNOWN_LOC_SHEET_PADDING_BOTTOM
            ),
        verticalArrangement = Arrangement.spacedBy(KNOWN_LOC_ROW_SPACING)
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
            IconButton(onClick = onEdit, modifier = Modifier.size(KNOWN_LOC_EDIT_ICON_SIZE)) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.Edit),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        KnownLocationMetricsRow(location = location, isMetric = isMetric)
    }
}

@Composable
private fun KnownLocationMetricsRow(
    location: KnownLocationItem,
    isMetric: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KNOWN_LOC_METRICS_SPACING)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KNOWN_LOC_ROW_SPACING)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_ascent),
                contentDescription = null,
                modifier = Modifier.size(KNOWN_LOC_ALT_ICON_SIZE),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = KnownLocationsUnitConversions.formatAltitude(location.altitude, isMetric),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = pluralStringResource(R.plurals.known_locations_starts, location.hitCount, location.hitCount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

private data class ClusterFingerprintLabels(
    val start: String,
    val end: String,
    val apex: String,
    val minAlt: String,
    val maxAlt: String
)

private fun buildClusterFingerprintMarkers(
    cluster: WorkoutCluster,
    enabledMarkerTypes: Set<ClusterMarkerType>,
    descriptors: Map<ClusterMarkerType, BitmapDescriptor?>,
    labels: ClusterFingerprintLabels
): List<LocationMarker> = buildList {
    fun addIfEnabled(type: ClusterMarkerType, latLng: LatLng?, iconResId: Int, title: String) {
        if (type in enabledMarkerTypes &&
            latLng != null &&
            GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)
        ) {
            add(
                LocationMarker(
                    position = latLng,
                    iconResId = iconResId,
                    title = title,
                    iconDescriptor = descriptors[type],
                    draggable = false
                )
            )
        }
    }
    addIfEnabled(
        ClusterMarkerType.START, LatLng(cluster.startLat, cluster.startLng), R.drawable.control_start, labels.start
    )
    addIfEnabled(ClusterMarkerType.END, LatLng(cluster.endLat, cluster.endLng), R.drawable.control_stop, labels.end)
    addIfEnabled(
        ClusterMarkerType.DISTANCE,
        LatLng(cluster.maxDispLat, cluster.maxDispLng),
        R.drawable.ic_distance,
        labels.apex
    )
    addIfEnabled(ClusterMarkerType.ALTITUDE_MIN, cluster.minAltLatLng, R.drawable.ic_altitude_min, labels.minAlt)
    addIfEnabled(ClusterMarkerType.ALTITUDE_MAX, cluster.maxAltLatLng, R.drawable.ic_altitude_max, labels.maxAlt)
}

private fun resolveWorkoutClusterFallback(cluster: MapCluster, rawCluster: WorkoutCluster?): WorkoutCluster =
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

private fun resolveClusterHeatmapOpacity(hitCount: Int): Double = when {
    hitCount <= CLUSTER_HEATMAP_LOW_HIT_THRESHOLD -> CLUSTER_HEATMAP_LOW_OPACITY
    hitCount <= CLUSTER_HEATMAP_MED_HIT_THRESHOLD -> CLUSTER_HEATMAP_MED_OPACITY
    else -> 1.0
}

/**
 * Bottom sheet peek layout for favorite route clusters (Lieblingsstrecken) on the central map (`REQ-UI-322`).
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
    val resolvedCluster = remember(cluster, rawCluster) { resolveWorkoutClusterFallback(cluster, rawCluster) }
    LaunchedEffect(resolvedCluster.id) { clustersViewModel.selectCluster(resolvedCluster) }

    val linkedRoute by clustersViewModel.linkedRoute.collectAsStateWithLifecycle()
    val mapState by clustersViewModel.mapState.collectAsStateWithLifecycle()
    val enabledMarkerTypes by clustersViewModel.enabledMarkerTypes.collectAsStateWithLifecycle()
    val isGoogleMapsReady = !LocalInspectionMode.current &&
        rememberGoogleMapsReadinessState() == MapsReadinessState.READY
    val markerDescriptorsByType = remember(context, enabledMarkerTypes, isGoogleMapsReady) {
        resolveClusterMarkerDescriptors(context, enabledMarkerTypes, isGoogleMapsReady)
    }
    val clusterBounds = remember(resolvedCluster, cluster.latLngs) {
        resolveClusterMapBounds(
            resolvedCluster.minLat, resolvedCluster.minLng,
            resolvedCluster.maxLat, resolvedCluster.maxLng, cluster.latLngs
        )
    }
    val labels = ClusterFingerprintLabels(
        start = stringResource(R.string.start),
        end = stringResource(R.string.end),
        apex = stringResource(
            if (resolvedCluster.isPointToPoint) R.string.route_apex else R.string.max_line_distance
        ),
        minAlt = stringResource(R.string.marker_min_altitude),
        maxAlt = stringResource(R.string.marker_max_altitude)
    )
    val fingerprintMarkers = remember(resolvedCluster, enabledMarkerTypes, markerDescriptorsByType, labels) {
        buildClusterFingerprintMarkers(resolvedCluster, enabledMarkerTypes, markerDescriptorsByType, labels)
    }
    val filteredMemberMarkers = remember(mapState.memberMarkers, enabledMarkerTypes, markerDescriptorsByType) {
        buildClusterMemberLocationMarkers(mapState.memberMarkers, enabledMarkerTypes, markerDescriptorsByType)
    }

    ClusterOnMapDetailHost(
        resolvedCluster = resolvedCluster,
        clusterBounds = clusterBounds,
        clustersViewModel = clustersViewModel,
        linkedRoute = linkedRoute,
        mapState = mapState,
        fingerprintMarkers = fingerprintMarkers,
        filteredMemberMarkers = filteredMemberMarkers,
        onHeaderHeightMeasured = onHeaderHeightMeasured,
        onHitCountClick = onHitCountClick,
        modifier = modifier
    )
}

@Composable
private fun ClusterOnMapDetailHost(
    resolvedCluster: WorkoutCluster,
    clusterBounds: LatLngBounds?,
    clustersViewModel: WorkoutClustersViewModel,
    linkedRoute: RouteWithPath?,
    mapState: com.atrainingtracker.trainingtracker.ui.clusters.ClusterMapState,
    fingerprintMarkers: List<LocationMarker>,
    filteredMemberMarkers: List<LocationMarker>,
    onHeaderHeightMeasured: ((Dp) -> Unit)?,
    onHitCountClick: (() -> Unit)?,
    modifier: Modifier
) {
    MapDetailLayout(
        bSportType = resolvedCluster.bSportType,
        zoomFocus = if (clusterBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        activeScrubPath = null,
        displayOptions = MapDetailDisplayOptions(
            useStatusBarsPadding = false, showMap = true, showElevationProfile = false,
            showZoomControls = false, showTelemetryCharts = false
        ),
        analyticsOptions = MapDetailAnalyticsOptions(initialBounds = clusterBounds),
        callbacks = MapDetailInteractionCallbacks(onHeaderHeightMeasured = onHeaderHeightMeasured),
        header = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CLUSTER_HEADER_PADDING_H, vertical = CLUSTER_HEADER_PADDING_V)
            ) {
                WorkoutClusterIdentityRow(resolvedCluster, clustersViewModel, Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(CLUSTER_HEADER_SPACER))
                WorkoutClusterMetadataBlock(
                    cluster = resolvedCluster, viewModel = clustersViewModel,
                    modifier = Modifier.fillMaxWidth(), includeSpacer = false, onHitCountClick = onHitCountClick
                )
            }
        },
        overlay = {
            if (mapState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = CLUSTER_LOADING_SCRIM_ALPHA)),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator(color = MaterialTheme.colorScheme.primary) }
            }
        },
        mapContent = {
            heatmap(
                allPaths = mapState.heatmapPaths,
                opacity = resolveClusterHeatmapOpacity(resolvedCluster.hitCount),
                colorLut = ThermalColorLut.CLASSIC_BLUE,
                normalizeCorridors = false,
                useClassicStepIntensity = true
            )
            linkedRoute?.let { route -> path(route.toMapRoute().copy(isSelected = true), alpha = 1.0f) }
            mapState.tracks.forEach { track -> path(track, alpha = CLUSTER_MEMBER_TRACK_ALPHA) }
            markers(filteredMemberMarkers)
            markers(fingerprintMarkers)
        },
        modifier = modifier
    )
}
