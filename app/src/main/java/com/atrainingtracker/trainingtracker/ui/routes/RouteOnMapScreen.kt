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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.helpers.combineWorkoutAndShare
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.routes.RouteSegmentMatcher
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbCategoryChip
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbDetailSheet
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.atrainingtracker.trainingtracker.ui.map.ATrainingTrackerMap
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfile
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapDetailAnalyticsOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailDisplayOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailInteractionCallbacks
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.MappablePath
import com.atrainingtracker.trainingtracker.ui.map.buildValidatedLatLngBounds
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.LocalOpenOfflineMaps
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDownloadState
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapDropdownSourceBlock
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageResult
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageBanner
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineRouteCoverageChip
import com.atrainingtracker.trainingtracker.ui.map.offline.cancelOfflineMapDownloads
import com.atrainingtracker.trainingtracker.ui.map.offline.enqueueMissingOfflineMapRegions
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineCoverageEnvironment
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineRouteCoverage
import com.atrainingtracker.trainingtracker.ui.segments.SegmentDetailSheet
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

enum class RouteBreakdownTab {
    CLIMBS,
    SEGMENTS
}

/**
 * Filters background paths on [RouteOnMapScreen] (`REQ-UI-318`, `REQ-UI-319`, `ATT-10019`):
 * suppresses unmatched [MapSegment]s when the Segments layer is disabled or individually hidden,
 * while retaining the two-layer X-Ray z-index sandwich (`isDashed = true`) so overlapping
 * stretches render dashed and bare stretches render uniformly solid at contextual alpha.
 */
internal fun resolveRouteVisibleBackgroundPaths(
    backgroundPaths: List<MappablePath>,
    isSegmentsLayerEnabled: Boolean,
    hiddenSegmentIds: Set<Long>,
    matchedSegmentIds: Set<Long>
): List<MappablePath> = backgroundPaths.filter { path ->
    if (path is MapSegment) {
        isSegmentsLayerEnabled && path.stravaId !in hiddenSegmentIds && path.stravaId !in matchedSegmentIds
    } else {
        true
    }
}

@Composable
fun RouteOnMapScreen(
    route: MapRoute?,
    routeSummary: RouteSummary?,
    backgroundPaths: List<MappablePath> = emptyList(),
    allSegments: List<SegmentWithPath> = emptyList(),
    onToggleSelection: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
    useStatusBarsPadding: Boolean = true,
    showMap: Boolean = true,
    onHeaderHeightMeasured: ((Dp) -> Unit)? = null,
    matcherDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    val state = rememberRouteOnMapState(route, routeSummary, allSegments, matcherDispatcher)
    val startEndMarkers = rememberRouteEndpointMarkers(LocalContext.current, route)
    RouteOnMapScaffold(
        route = route,
        routeSummary = routeSummary,
        backgroundPaths = backgroundPaths,
        state = state,
        startEndMarkers = startEndMarkers,
        onToggleSelection = onToggleSelection,
        useStatusBarsPadding = useStatusBarsPadding,
        showMap = showMap,
        onHeaderHeightMeasured = onHeaderHeightMeasured,
        modifier = modifier
    )
    RouteOnMapDetailSheets(
        climbs = state.climbs,
        selectedClimb = state.selectedClimbForDetail,
        onDismissClimb = { state.selectedClimbForDetail = null },
        selectedSegment = state.selectedSegmentForDetail,
        onDismissSegment = { state.selectedSegmentForDetail = null },
        bSportType = state.bSportType
    )
}

@Composable
private fun RouteOnMapScaffold(
    route: MapRoute?,
    routeSummary: RouteSummary?,
    backgroundPaths: List<MappablePath>,
    state: RouteOnMapScreenState,
    startEndMarkers: List<LocationMarker>,
    onToggleSelection: ((Boolean) -> Unit)?,
    useStatusBarsPadding: Boolean,
    showMap: Boolean,
    onHeaderHeightMeasured: ((Dp) -> Unit)?,
    modifier: Modifier
) {
    val renderState = RouteMapRenderState(
        route = route, visibleClimbs = state.visibleClimbs, matchedSegments = state.matchedSegments,
        matchedSegmentIds = state.matchedSegmentIds, backgroundPaths = backgroundPaths,
        enabledOverlayLayers = state.enabledOverlayLayers, hiddenSegmentIds = state.hiddenSegmentIds,
        highlightedSegmentId = state.highlightedSegmentId, startEndMarkers = startEndMarkers
    )
    MapDetailLayout(
        bSportType = state.bSportType,
        zoomFocus = if (state.routeBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        activeScrubPath = route?.path,
        header = {
            RouteOnMapHeader(
                routeSummary = routeSummary, climbs = state.climbs, onToggleSelection = onToggleSelection,
                offlineCoverage = state.offlineCoverage, coverageBannerDismissed = state.coverageBannerDismissed,
                onDismissCoverageBanner = { state.coverageBannerDismissed = true },
                downloadsByRegionId = state.downloadsByRegionId
            )
        },
        mapContent = { renderRouteOnMapContent(renderState, onSelectSegment = state::onToggleSegmentHighlight) },
        overlay = {},
        modifier = modifier,
        displayOptions = MapDetailDisplayOptions(
            useStatusBarsPadding = useStatusBarsPadding,
            showMap = showMap,
            renderThemeOverride = state.sessionRenderThemeOverride
        ),
        analyticsOptions = MapDetailAnalyticsOptions(
            initialBounds = state.routeBounds,
            climbs = state.climbs,
            externalScrubDistance = state.externalScrubDistance
        ),
        callbacks = MapDetailInteractionCallbacks(onHeaderHeightMeasured = onHeaderHeightMeasured),
        analyticsContent = buildRouteOnMapAnalyticsLambda(state),
        topEndActions = {
            RouteLayersActionButton(
                hasClimbs = state.climbs.isNotEmpty(),
                hasSegments = state.matchedSegments.isNotEmpty() || backgroundPaths.any { it is MapSegment },
                hasWaypoints = route?.waypoints?.isNotEmpty() == true,
                enabledOverlayLayers = state.enabledOverlayLayers,
                onToggleLayer = state::toggleOverlayLayer,
                selectedRenderTheme = state.resolvedRenderTheme,
                onSelectRenderTheme = { state.sessionRenderThemeOverride = it }
            )
        }
    )
}

@Stable
private data class RouteOnMapScreenState(
    val bSportType: BSportType,
    val climbs: List<Climb>,
    val routeBounds: com.google.android.gms.maps.model.LatLngBounds?,
    val offlineCoverage: OfflineRouteCoverageResult?,
    val downloadsByRegionId: Map<String, OfflineMapDownloadState>,
    val resolvedRenderTheme: OfflineMapRenderTheme?,
    val matchedSegments: List<MatchedRouteSegment>,
    val matchedSegmentIds: Set<Long>,
    val visibleClimbs: List<Climb>,
    private val selectedBreakdownTabState: MutableState<RouteBreakdownTab>,
    private val selectedClimbState: MutableState<Climb?>,
    private val selectedSegmentState: MutableState<MatchedRouteSegment?>,
    private val highlightedSegmentIdState: MutableState<Long?>,
    private val externalScrubDistanceState: MutableState<Double?>,
    private val enabledOverlayLayersState: MutableState<Set<RouteOverlayLayer>>,
    private val hiddenClimbIdsState: MutableState<Set<Long>>,
    private val hiddenSegmentIdsState: MutableState<Set<Long>>,
    private val coverageBannerDismissedState: MutableState<Boolean>,
    private val sessionRenderThemeOverrideState: MutableState<OfflineMapRenderTheme?>
) {
    var selectedBreakdownTab by selectedBreakdownTabState
    var selectedClimbForDetail by selectedClimbState
    var selectedSegmentForDetail by selectedSegmentState
    var highlightedSegmentId by highlightedSegmentIdState
    var externalScrubDistance by externalScrubDistanceState
    var enabledOverlayLayers by enabledOverlayLayersState
    var hiddenClimbIds by hiddenClimbIdsState
    var hiddenSegmentIds by hiddenSegmentIdsState
    var coverageBannerDismissed by coverageBannerDismissedState
    var sessionRenderThemeOverride by sessionRenderThemeOverrideState

    fun toggleOverlayLayer(layer: RouteOverlayLayer) {
        enabledOverlayLayers = if (layer in enabledOverlayLayers) {
            enabledOverlayLayers - layer
        } else {
            enabledOverlayLayers + layer
        }
    }

    fun toggleClimbVisibility(id: Long) {
        hiddenClimbIds = if (id in hiddenClimbIds) hiddenClimbIds - id else hiddenClimbIds + id
    }

    fun toggleSegmentVisibility(id: Long) {
        hiddenSegmentIds = if (id in hiddenSegmentIds) hiddenSegmentIds - id else hiddenSegmentIds + id
    }

    fun onSegmentDetailClick(matched: MatchedRouteSegment) {
        selectedSegmentForDetail = matched
        highlightedSegmentId = matched.segment.summary.stravaId
        externalScrubDistance = matched.startDistanceMeters
    }

    fun onToggleSegmentHighlight(id: Long, startDist: Double?) {
        highlightedSegmentId = if (highlightedSegmentId == id) null else id
        if (highlightedSegmentId != null && startDist != null) {
            externalScrubDistance = startDist
        }
    }
}

@Composable
private fun rememberRouteOnMapState(
    route: MapRoute?,
    routeSummary: RouteSummary?,
    allSegments: List<SegmentWithPath>,
    matcherDispatcher: CoroutineDispatcher = Dispatchers.Default
): RouteOnMapScreenState {
    val bSportType = route?.bSportType ?: routeSummary?.bSportType ?: BSportType.UNKNOWN
    val climbs = route?.climbs ?: emptyList()
    val routeCoverageKey = routeSummary?.id ?: route?.id ?: -1L
    val coverageEnv = rememberOfflineCoverageEnvironment()
    val offlineCoverage = rememberOfflineRouteCoverage(
        routeId = routeCoverageKey, path = route?.path ?: emptyList(),
        minLat = routeSummary?.minLat ?: route?.minLat, minLng = routeSummary?.minLng ?: route?.minLng,
        maxLat = routeSummary?.maxLat ?: route?.maxLat, maxLng = routeSummary?.maxLng ?: route?.maxLng,
        coverageEnv = coverageEnv
    )
    val sessionOverride = rememberSaveable(routeCoverageKey) { mutableStateOf<OfflineMapRenderTheme?>(null) }
    val enabledLayers = rememberSaveable { mutableStateOf(RouteOverlayLayer.entries.toSet()) }
    val hiddenClimbs = rememberSaveable { mutableStateOf(emptySet<Long>()) }
    val matchedSegments by rememberMatchedRouteSegments(route?.path, allSegments, bSportType, matcherDispatcher)
    return RouteOnMapScreenState(
        bSportType = bSportType,
        climbs = climbs,
        routeBounds = remember(routeSummary) { computeExplicitRouteBounds(routeSummary) },
        offlineCoverage = offlineCoverage,
        downloadsByRegionId = coverageEnv.downloadsByRegionId,
        resolvedRenderTheme = rememberResolvedOfflineRenderTheme(
            sportTypeId = null,
            bSportType = bSportType,
            sessionOverride = sessionOverride.value
        ),
        matchedSegments = matchedSegments,
        matchedSegmentIds = remember(matchedSegments) { matchedSegments.map { it.segment.summary.stravaId }.toSet() },
        visibleClimbs = remember(climbs, enabledLayers.value, hiddenClimbs.value) {
            filterVisibleRouteClimbs(climbs, enabledLayers.value, hiddenClimbs.value)
        },
        selectedBreakdownTabState = rememberSaveable { mutableStateOf(RouteBreakdownTab.CLIMBS) },
        selectedClimbState = remember { mutableStateOf(null) },
        selectedSegmentState = remember { mutableStateOf(null) },
        highlightedSegmentIdState = remember { mutableStateOf(null) },
        externalScrubDistanceState = remember { mutableStateOf(null) },
        enabledOverlayLayersState = enabledLayers,
        hiddenClimbIdsState = hiddenClimbs,
        hiddenSegmentIdsState = rememberSaveable { mutableStateOf(emptySet()) },
        coverageBannerDismissedState = rememberSaveable(routeCoverageKey) { mutableStateOf(false) },
        sessionRenderThemeOverrideState = sessionOverride
    )
}

@Composable
internal fun rememberMatchedRouteSegments(
    path: List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>?,
    allSegments: List<SegmentWithPath>,
    bSportType: BSportType,
    matcherDispatcher: CoroutineDispatcher = Dispatchers.Default
): State<List<MatchedRouteSegment>> = produceState(
    initialValue = emptyList(), path, allSegments, bSportType, matcherDispatcher
) {
    value = if (!path.isNullOrEmpty() && allSegments.isNotEmpty()) {
        RouteSegmentMatcher.matchSegments(path, allSegments, bSportType, dispatcher = matcherDispatcher)
    } else emptyList()
}

private fun buildRouteOnMapAnalyticsLambda(
    state: RouteOnMapScreenState
): (@Composable ColumnScope.() -> Unit)? = if (state.climbs.isNotEmpty() || state.matchedSegments.isNotEmpty()) {
    {
        RouteOnMapAnalyticsBreakdown(
            climbs = state.climbs,
            matchedSegments = state.matchedSegments,
            selectedTab = state.selectedBreakdownTab,
            onSelectTab = { state.selectedBreakdownTab = it },
            hiddenClimbIds = state.hiddenClimbIds,
            onToggleClimbVisibility = state::toggleClimbVisibility,
            onClimbClick = { state.selectedClimbForDetail = it },
            hiddenSegmentIds = state.hiddenSegmentIds,
            onToggleSegmentVisibility = state::toggleSegmentVisibility,
            onSegmentClick = state::onSegmentDetailClick
        )
    }
} else {
    null
}

internal fun computeExplicitRouteBounds(
    routeSummary: RouteSummary?
): com.google.android.gms.maps.model.LatLngBounds? = buildValidatedLatLngBounds(
    minLat = routeSummary?.minLat,
    minLng = routeSummary?.minLng,
    maxLat = routeSummary?.maxLat,
    maxLng = routeSummary?.maxLng
)

private fun filterVisibleRouteClimbs(
    climbs: List<Climb>,
    enabledOverlayLayers: Set<RouteOverlayLayer>,
    hiddenClimbIds: Set<Long>
): List<Climb> {
    if (RouteOverlayLayer.CLIMBS !in enabledOverlayLayers) return emptyList()
    return climbs.filterIndexed { index, climb ->
        val climbKey = if (climb.id != 0L) climb.id else (index + 1).toLong()
        climbKey !in hiddenClimbIds
    }
}

@Composable
private fun rememberRouteEndpointMarkers(
    context: android.content.Context,
    route: MapRoute?
): List<LocationMarker> {
    val path = route?.path.orEmpty()
    val startMarker = remember(path.firstOrNull()) {
        path.firstOrNull()?.let { createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint) }
    }
    val endMarker = remember(path.lastOrNull()) {
        path.lastOrNull()?.let { createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint) }
    }
    val startTitle = stringResource(R.string.marker_start)
    val endTitle = stringResource(R.string.marker_end)
    return if (path.isNotEmpty() && startMarker != null && endMarker != null) {
        listOf(
            LocationMarker(path.first().latLng, R.drawable.control_start, startTitle, iconDescriptor = startMarker),
            LocationMarker(path.last().latLng, R.drawable.control_stop, endTitle, iconDescriptor = endMarker)
        )
    } else {
        emptyList()
    }
}

@Composable
private fun RouteOnMapHeader(
    routeSummary: RouteSummary?,
    climbs: List<Climb>,
    onToggleSelection: ((Boolean) -> Unit)?,
    offlineCoverage: OfflineRouteCoverageResult?,
    coverageBannerDismissed: Boolean,
    onDismissCoverageBanner: () -> Unit,
    downloadsByRegionId: Map<String, OfflineMapDownloadState>
) {
    val context = LocalContext.current
    val openOfflineMaps = LocalOpenOfflineMaps.current
    Column(modifier = Modifier.fillMaxWidth()) {
        routeSummary?.let {
            RouteSummaryHeader(
                summary = it,
                modifier = Modifier.fillMaxWidth(),
                climbs = climbs,
                onToggleSelection = onToggleSelection ?: {},
                showSwitch = onToggleSelection != null
            )
        }
        if (offlineCoverage == null) return
        if (offlineCoverage.isFullyCovered) {
            OfflineRouteCoverageChip(
                coverage = offlineCoverage,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
            )
        } else if (offlineCoverage.needsDownload && !coverageBannerDismissed) {
            OfflineRouteCoverageBanner(
                coverage = offlineCoverage,
                downloadStates = downloadsByRegionId,
                onDownloadRegions = { regions ->
                    if (enqueueMissingOfflineMapRegions(context, regions).isEmpty()) openOfflineMaps?.invoke()
                },
                onCancelDownload = { regionIds -> cancelOfflineMapDownloads(context, regionIds) },
                onOpenOfflineMaps = openOfflineMaps,
                onDismiss = onDismissCoverageBanner,
                compact = true,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun RouteOnMapAnalyticsBreakdown(
    climbs: List<Climb>,
    matchedSegments: List<MatchedRouteSegment>,
    selectedTab: RouteBreakdownTab,
    onSelectTab: (RouteBreakdownTab) -> Unit,
    hiddenClimbIds: Set<Long>,
    onToggleClimbVisibility: (Long) -> Unit,
    onClimbClick: (Climb) -> Unit,
    hiddenSegmentIds: Set<Long>,
    onToggleSegmentVisibility: (Long) -> Unit,
    onSegmentClick: (MatchedRouteSegment) -> Unit
) {
    val hasDualTabs = climbs.isNotEmpty() && matchedSegments.isNotEmpty()
    if (hasDualTabs) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == RouteBreakdownTab.CLIMBS,
                onClick = { onSelectTab(RouteBreakdownTab.CLIMBS) },
                label = { Text(stringResource(R.string.routes_climbs_section_title, climbs.size)) }
            )
            FilterChip(
                selected = selectedTab == RouteBreakdownTab.SEGMENTS,
                onClick = { onSelectTab(RouteBreakdownTab.SEGMENTS) },
                label = { Text(stringResource(R.string.routes_segments_tab_title, matchedSegments.size)) }
            )
        }
    }
    val showClimbs = if (hasDualTabs) selectedTab == RouteBreakdownTab.CLIMBS else climbs.isNotEmpty()
    if (showClimbs) {
        RouteClimbsBreakdownSection(
            climbs = climbs,
            hiddenClimbIds = hiddenClimbIds,
            showHeader = !hasDualTabs,
            onToggleClimbVisibility = onToggleClimbVisibility,
            onClimbClick = onClimbClick
        )
    } else {
        RouteSegmentsBreakdownSection(
            segments = matchedSegments,
            hiddenSegmentIds = hiddenSegmentIds,
            showHeader = !hasDualTabs,
            onToggleSegmentVisibility = onToggleSegmentVisibility,
            onSegmentClick = onSegmentClick
        )
    }
}

private data class RouteMapRenderState(
    val route: MapRoute?,
    val visibleClimbs: List<Climb>,
    val matchedSegments: List<MatchedRouteSegment>,
    val matchedSegmentIds: Set<Long>,
    val backgroundPaths: List<MappablePath>,
    val enabledOverlayLayers: Set<RouteOverlayLayer>,
    val hiddenSegmentIds: Set<Long>,
    val highlightedSegmentId: Long?,
    val startEndMarkers: List<LocationMarker>
)

private fun com.atrainingtracker.trainingtracker.ui.map.MapContentScope.renderRouteOnMapContent(
    state: RouteMapRenderState,
    onSelectSegment: (Long, Double?) -> Unit
) {
    if (state.route != null) {
        val routeToRender = if (RouteOverlayLayer.WAYPOINTS in state.enabledOverlayLayers) {
            state.route
        } else {
            state.route.copy(waypoints = emptyList())
        }
        routes(listOf(routeToRender))
        if (state.visibleClimbs.isNotEmpty()) climbs(state.visibleClimbs)
        renderMatchedRouteSegments(
            matchedSegments = state.matchedSegments,
            enabledOverlayLayers = state.enabledOverlayLayers,
            hiddenSegmentIds = state.hiddenSegmentIds,
            highlightedSegmentId = state.highlightedSegmentId,
            onSelectSegment = onSelectSegment
        )
        if (state.startEndMarkers.isNotEmpty()) markers(state.startEndMarkers)
    }
    val visibleBackgroundPaths = resolveRouteVisibleBackgroundPaths(
        backgroundPaths = state.backgroundPaths,
        isSegmentsLayerEnabled = RouteOverlayLayer.SEGMENTS in state.enabledOverlayLayers,
        hiddenSegmentIds = state.hiddenSegmentIds,
        matchedSegmentIds = state.matchedSegmentIds
    )
    if (visibleBackgroundPaths.isNotEmpty()) {
        contextualPaths(visibleBackgroundPaths, sameSportAlpha = TTAlpha.Medium)
    }
}

private fun com.atrainingtracker.trainingtracker.ui.map.MapContentScope.renderMatchedRouteSegments(
    matchedSegments: List<MatchedRouteSegment>,
    enabledOverlayLayers: Set<RouteOverlayLayer>,
    hiddenSegmentIds: Set<Long>,
    highlightedSegmentId: Long?,
    onSelectSegment: (Long, Double?) -> Unit
) {
    if (RouteOverlayLayer.SEGMENTS !in enabledOverlayLayers || matchedSegments.isEmpty()) return
    val visibleSegments = matchedSegments.filter { it.segment.summary.stravaId !in hiddenSegmentIds }
    if (visibleSegments.isEmpty()) return
    val segmentPaths = visibleSegments.map { matched ->
        val summary = matched.segment.summary
        MapSegment(
            stravaId = summary.stravaId,
            name = summary.name,
            bSportType = summary.bSportType,
            path = matched.segment.path,
            minLat = summary.minLat,
            minLng = summary.minLng,
            maxLat = summary.maxLat,
            maxLng = summary.maxLng,
            isDashed = true,
            onClick = { id -> onSelectSegment(id, matched.startDistanceMeters) }
        )
    }
    segments(
        segments = segmentPaths,
        activeLiveSegmentIds = highlightedSegmentId?.let { setOf(it) } ?: emptySet(),
        onSegmentClick = { id ->
            val startDist = matchedSegments.find { it.segment.summary.stravaId == id }?.startDistanceMeters
            onSelectSegment(id, startDist)
        }
    )
}

@Composable
private fun RouteLayersActionButton(
    hasClimbs: Boolean,
    hasSegments: Boolean,
    hasWaypoints: Boolean,
    enabledOverlayLayers: Set<RouteOverlayLayer>,
    onToggleLayer: (RouteOverlayLayer) -> Unit,
    selectedRenderTheme: OfflineMapRenderTheme?,
    onSelectRenderTheme: (OfflineMapRenderTheme) -> Unit
) {
    var showLayersMenu by remember { mutableStateOf(false) }
    val hasAnyOverlays = hasClimbs || hasSegments || hasWaypoints
    val anyLayerDisabled = hasAnyOverlays && enabledOverlayLayers.size < RouteOverlayLayer.entries.size
    Box {
        Surface(
            onClick = { showLayersMenu = true },
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = stringResource(R.string.route_layers),
                    modifier = Modifier.size(22.dp),
                    tint = if (anyLayerDisabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
        DropdownMenu(expanded = showLayersMenu, onDismissRequest = { showLayersMenu = false }) {
            OfflineMapDropdownSourceBlock(
                onDismissMenu = { showLayersMenu = false },
                showManageShortcut = true,
                selectedRenderTheme = selectedRenderTheme,
                onSelectRenderTheme = onSelectRenderTheme
            )
            if (hasAnyOverlays) {
                HorizontalDivider()
                RouteOverlayLayer.entries.forEach { layer ->
                    RouteOverlayLayerMenuItem(
                        layer = layer,
                        isAvailable = when (layer) {
                            RouteOverlayLayer.CLIMBS -> hasClimbs
                            RouteOverlayLayer.SEGMENTS -> hasSegments
                            RouteOverlayLayer.WAYPOINTS -> hasWaypoints
                        },
                        isChecked = layer in enabledOverlayLayers,
                        onToggle = { onToggleLayer(layer) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RouteOverlayLayerMenuItem(
    layer: RouteOverlayLayer,
    isAvailable: Boolean,
    isChecked: Boolean,
    onToggle: () -> Unit
) {
    val (layerName, layerColor) = when (layer) {
        RouteOverlayLayer.CLIMBS ->
            stringResource(R.string.route_layer_climbs) to getClimbCategoryColors(ClimbCategory.CAT_1).first
        RouteOverlayLayer.SEGMENTS ->
            stringResource(R.string.route_layer_segments) to TTColor.StravaOrange
        RouteOverlayLayer.WAYPOINTS ->
            stringResource(R.string.route_layer_waypoints) to MaterialTheme.colorScheme.tertiary
    }
    DropdownMenuItem(
        enabled = isAvailable,
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.alpha(if (isAvailable) TTAlpha.High else TTAlpha.Disabled)
            ) {
                Checkbox(checked = isChecked, onCheckedChange = null, enabled = isAvailable)
                Surface(modifier = Modifier.size(12.dp), color = layerColor, shape = RoundedCornerShape(2.dp)) {}
                Text(text = layerName, style = MaterialTheme.typography.bodyMedium)
            }
        },
        onClick = onToggle
    )
}

@Composable
private fun RouteOnMapDetailSheets(
    climbs: List<Climb>,
    selectedClimb: Climb?,
    onDismissClimb: () -> Unit,
    selectedSegment: MatchedRouteSegment?,
    onDismissSegment: () -> Unit,
    bSportType: BSportType
) {
    selectedClimb?.let { climb ->
        val climbIndex = climbs.indexOf(climb).takeIf { it >= 0 }?.let { it + 1 }
        ClimbDetailSheet(
            climb = climb,
            routeIndex = climbIndex,
            totalRouteClimbs = climbs.size,
            bSportType = bSportType,
            onDismiss = onDismissClimb
        )
    }
    selectedSegment?.let { matched ->
        SegmentDetailSheet(matchedSegment = matched, onDismiss = onDismissSegment)
    }
}

@Composable
fun RouteClimbsBreakdownSection(
    climbs: List<Climb>,
    modifier: Modifier = Modifier,
    hiddenClimbIds: Set<Long> = emptySet(),
    onToggleClimbVisibility: ((Long) -> Unit)? = null,
    onClimbClick: ((Climb) -> Unit)? = null,
    showHeader: Boolean = true
) {
    val formatters = com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter.current
    val currentLocale = LocalConfiguration.current.locales[0]

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showHeader) {
            Text(
                text = stringResource(R.string.routes_climbs_section_title, climbs.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        climbs.forEachIndexed { index, climb ->
            ElevatedCard(
                onClick = { onClimbClick?.invoke(climb) },
                enabled = onClimbClick != null,
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ClimbCategoryChip(category = climb.category)
                            val climbTitle = stringResource(R.string.climb_title)
                            val climbDisplayName = if (climb.name.isBlank()) {
                                stringResource(R.string.climb_route_counter, index + 1, climbs.size)
                            } else {
                                climb.resolveDisplayTitle(
                                    climbTitlePrefix = climbTitle,
                                    distanceFormatter = formatters.distance,
                                    gradeFormatter = formatters.grade,
                                    locale = currentLocale
                                )
                            }
                            Text(
                                text = climbDisplayName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (onToggleClimbVisibility != null) {
                            val climbKey = if (climb.id != 0L) climb.id else (index + 1).toLong()
                            val isHidden = climbKey in hiddenClimbIds
                            IconButton(
                                onClick = { onToggleClimbVisibility(climbKey) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isHidden) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = stringResource(
                                        if (isHidden) R.string.route_item_show else R.string.route_item_hide
                                    ),
                                    tint = if (isHidden) {
                                        MaterialTheme.colorScheme.outline
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // Metrics Row: Start at km, Length, Elevation gain, Avg grade
                    val startDistMeters = climb.pathPoints.firstOrNull()?.distance ?: 0.0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.routes_climb_start_at,
                                formatters.distance.format_with_units(startDistMeters)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "▲ +${formatters.altitude.format_with_units(climb.elevationGainMeters)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.routes_climb_avg_grade, climb.avgGradePercent),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
