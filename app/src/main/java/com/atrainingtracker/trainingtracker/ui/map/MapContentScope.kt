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
 */

package com.atrainingtracker.trainingtracker.ui.map

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberUpdatedMarkerState
import androidx.compose.ui.graphics.Color
import com.google.maps.android.compose.Polyline
import androidx.compose.material3.MaterialTheme
import com.google.android.gms.maps.model.TileProvider
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Defines the available operations for adding data layers to the [ATrainingTrackerMap].
 *
 * This DSL-style interface decouples the "what to draw" from the "how to draw", allowing
 * different screens (e.g., Live Tracking vs. Period Summaries) to share the same map engine.
 */
interface MapContentScope {
    /**
     * Renders a generic mappable path (Track, Route, or Segment) with a specific alpha.
     */
    fun path(
        path: MappablePath,
        alpha: Float = 1.0f,
        onPathClick: (Long) -> Unit = {}
    )

    /**
     * Renders a list of producción tracks, typically used for workout history.
     */
    fun tracks(tracks: List<MapTrack>)

    /**
     * Renders Strava segments with optional highlighting for active live segments.
     */
    fun segments(segments: List<MapSegment>, activeLiveSegmentIds: Set<Long> = emptySet(), onSegmentClick: (Long) -> Unit = {})

    /**
     * Renders planned routes with standardized selected/unselected styling.
     */
    fun routes(routes: List<MapRoute>, onRouteClick: (Long) -> Unit = {})

    /**
     * Renders favorite route clusters (Lieblingsstrecken) with distinct styling and optional click callback.
     */
    fun clusters(clusters: List<MapCluster>, onClusterClick: (Long) -> Unit = {})
    
    /**
     * Renders background context paths (e.g., other routes in the area) using tiered alpha.
     * @param sameSportAlpha Opacity for paths matching the current activity type (default 0.5).
     * @param otherSportAlpha Opacity for paths of a different activity type (default 0.2).
     */
    fun contextualPaths(
        paths: List<MappablePath>,
        sameSportAlpha: Float = 0.5f,
        otherSportAlpha: Float = 0.2f
    )

    /**
     * Renders a collection of technical [LocationMarker] objects (Start, End, Apex).
     */
    fun markers(markers: List<LocationMarker>)

    /**
     * Renders compact duration pill markers for completed workout pauses strictly on Workout
     * Detail maps (`REQ-WKO-042.4`).
     */
    fun workoutPauses(
        pauses: List<WorkoutPause>,
        selectedPauseId: Long? = null,
        onPauseClick: (WorkoutPause) -> Unit = {}
    ) {}

    /**
     * Renders framed photo thumbnail markers strictly on the Full-Screen Workout map
     * (`REQ-MAP-079`, `ATT-9905`).
     */
    fun workoutPhotos(
        photoGroups: List<WorkoutPhotoMarkerGroup>,
        onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit = {}
    ) {
        // Default no-op for test doubles that do not inspect photo markers.
    }

    /**
     * Renders a high-frequency live track, typically used during active recording.
     */
    fun liveTrack(path: List<LatLng>)

    /**
     * Renders athlete's favorite start locations (Lieblingsorte) with heart-pin markers and geofence overlays.
     */
    fun knownLocations(
        locations: List<KnownLocationItem>,
        onLocationClick: (Long) -> Unit = {}
    )

    /**
     * Renders a prominent highlighted polyline for a selected lap segment. (REQ-UI-204 / ATT-1392)
     */
    fun lapHighlight(
        path: List<LatLng>,
        color: Color? = null
    )

    /**
     * Renders climb highlights along a route or track color-coded by climb category (REQ-UI-298 / ATT-2509).
     * Optionally accepts [onClimbClick] callback to handle user taps on a climb (REQ-MAP-064.4).
     */
    fun climbs(
        climbs: List<Climb>,
        onClimbClick: ((Long) -> Unit)? = null
    )

    /**
     * Renders a density-based heatmap using a Cyan -> Indigo sequential gradient.
     *
     * Implementation: Uses [HeatmapTileProvider] and offloads point densification/thinning
     * to a background thread to prevent UI jank.
     *
     * @param opacity The overall transparency of the heatmap layer.
     * @param radius The blur radius of each point in pixels.
     * @param maxPoints A technical budget to prevent OOM. If exceeded, the data will be thinned.
     */
    fun heatmap(
        allPaths: List<List<LatLng>>, 
        opacity: Double = 0.8, 
        radius: Int? = null,
        densifyInterval: Double? = null,
        maxPoints: Int? = null,
        maxCorridorPassCount: Int? = null,
        colorLut: ThermalColorLut = ThermalColorLut.DEFAULT,
        isMiniMap: Boolean = false,
        normalizeCorridors: Boolean = false,
        useClassicStepIntensity: Boolean = false
    )

    /**
     * Internal implementation of the rendering loop. Called by [ATrainingTrackerMap].
     *
     * @param contentRevision Monotonic revision returned by [MapContentScopeImpl.collect] so
     *   Compose Strong Skipping always recomposes layer updates even at constant [currentZoom]
     *   and constant scope instance identity (`REQ-UI-2793`).
     * @param visibleBounds Optional hysteresis-buffered visible viewport bounds used to cull
     *   high-density radar pass markers when zoomed in (`REQ-RAD-006`, `ATT-8735`).
     */
    @Composable
    fun Render(
        currentZoom: Float,
        contentRevision: Long = 0L,
        visibleBounds: MapViewportBounds? = null
    )
}

/**
 * Zoom-adaptive layer styling parameters resolved from discrete map zoom levels (REQ-MAP-016).
 */
internal data class ZoomAdaptiveStyling(
    val trackAlpha: Float,
    val markerAlphaMult: Float,
    val heatmapWeight: Double,
    val heatmapStartIntensity: Float,
    val heatmapMaxIntensity: Double? = null
)

/**
 * Resolves deterministic zoom-adaptive styling weights and marker culling multipliers
 * for [MapContentScopeImpl.Render] (REQ-MAP-016, TST-MAP-010).
 */
@VisibleForTesting
internal fun resolveZoomAdaptiveStyling(currentZoom: Float): ZoomAdaptiveStyling {
    val steppedZoom = currentZoom.toInt().toFloat()
    return when {
        steppedZoom < 10 -> ZoomAdaptiveStyling(
            trackAlpha = 0.4f,
            markerAlphaMult = 0.0f,
            heatmapWeight = 0.15,
            heatmapStartIntensity = 0.2f
        )
        steppedZoom < 13 -> ZoomAdaptiveStyling(
            trackAlpha = 0.6f,
            markerAlphaMult = 0.0f,
            heatmapWeight = 0.3,
            heatmapStartIntensity = 0.2f
        )
        steppedZoom <= 15 -> ZoomAdaptiveStyling(
            trackAlpha = 0.8f,
            markerAlphaMult = 0.2f,
            heatmapWeight = 0.6,
            heatmapStartIntensity = 0.2f
        )
        else -> ZoomAdaptiveStyling(
            trackAlpha = 1.0f,
            markerAlphaMult = 1.0f,
            heatmapWeight = 0.8,
            heatmapStartIntensity = 0.2f
        )
    }
}

/**
 * Returns `true` when [path] should be rendered for the current [visibleBounds] (`REQ-STB-028.2`).
 * Always renders when [visibleBounds] is `null`, when [path] is the actively navigated [MapRoute],
 * or when bounds cannot be resolved (safe fallback).
 */
@VisibleForTesting
internal fun shouldRenderPathInViewport(
    path: MappablePath,
    visibleBounds: MapViewportBounds?
): Boolean = when {
    visibleBounds == null -> true
    path is MapRoute && path.isActiveNavigation -> true
    else -> path.resolveViewportBounds()?.let { visibleBounds.intersects(it) } ?: true
}

/**
 * Returns `true` when a climb highlight polyline intersects [visibleBounds] (`REQ-STB-028.2`).
 */
@VisibleForTesting
internal fun shouldRenderClimbHighlightInViewport(
    path: List<LatLng>,
    visibleBounds: MapViewportBounds?
): Boolean = if (visibleBounds == null) {
    true
} else {
    computeViewportBoundsFromPoints(path)?.let { visibleBounds.intersects(it) } ?: true
}

/**
 * Concrete implementation of the map content orchestration logic.
 *
 * This class handles the complex blending schedule that makes the map "zoom-adaptive":
 * - **Low Zoom**: Heatmaps are broad and tracks are muted. Markers are culled for clarity.
 * - **High Zoom**: Heatmaps recede into a density shadow, and tracks become fully opaque.
 */
internal class MapContentScopeImpl(
    private val zoomFocus: MapZoomFocus,
    private val primaryColor: androidx.compose.ui.graphics.Color,
    private val context: android.content.Context,
    private val directionIcons: Triple<com.google.android.gms.maps.model.BitmapDescriptor?, com.google.android.gms.maps.model.BitmapDescriptor?, com.google.android.gms.maps.model.BitmapDescriptor?>,
    private val bSportType: BSportType
) : MapContentScope {

    private data class PathData(val path: MappablePath, val alpha: Float, val onClick: (Long) -> Unit)
    
    // Internal containers with rich metadata (plain MutableList per Rule 66: mutated synchronously in collect() during composition)
    private val trackData = mutableListOf<PathData>()
    private val segmentData = mutableListOf<PathData>()
    private val routeData = mutableListOf<PathData>()
    private val clusterData = mutableListOf<PathData>()

    // Exposed for Bounds Controller
    val tracks: List<MapTrack> get() = trackData.map { it.path as MapTrack }
    val segments: List<MapSegment> get() = segmentData.map { it.path as MapSegment }
    val routes: List<MapRoute> get() = routeData.map { it.path as MapRoute }
    val clusters: List<MapCluster> get() = clusterData.map { it.path as MapCluster }
    
    val markers = mutableListOf<LocationMarker>()
    val currentTracks = mutableListOf<List<LatLng>>()

    internal data class HeatmapData(
        val allPaths: List<List<LatLng>>, 
        val opacity: Double, 
        val radius: Int?,
        val densifyInterval: Double?,
        val maxPoints: Int?,
        val maxCorridorPassCount: Int? = null,
        val colorLut: ThermalColorLut = ThermalColorLut.DEFAULT,
        val isMiniMap: Boolean = false,
        val normalizeCorridors: Boolean = false,
        val useClassicStepIntensity: Boolean = false
    )
    internal val heatmaps = mutableListOf<HeatmapData>()

    private data class ContextualPathData(val path: MappablePath, val alpha: Float)
    private val contextualPaths = mutableListOf<ContextualPathData>()

    private data class LocationData(val location: KnownLocationItem, val onClick: (Long) -> Unit)
    private val locationData = mutableListOf<LocationData>()

    private data class LapHighlightData(val path: List<LatLng>, val color: Color?)
    private val lapHighlights = mutableListOf<LapHighlightData>()

    internal data class ClimbHighlightData(
        val path: List<LatLng>,
        val color: Color,
        val baseZIndex: Float = DEFAULT_CLIMB_BASE_Z_INDEX,
        val zIndex: Float = DEFAULT_CLIMB_Z_INDEX,
        val width: Float = DEFAULT_CLIMB_WIDTH,
        val isDashed: Boolean = true,
        val climbId: Long? = null,
        val onClick: ((Long) -> Unit)? = null
    )
    internal val climbHighlights = mutableListOf<ClimbHighlightData>()

    private data class PauseLayerData(
        val pauses: List<WorkoutPause>,
        val selectedPauseId: Long?,
        val onPauseClick: (WorkoutPause) -> Unit
    )
    private var pauseLayerData: PauseLayerData? = null

    private data class PhotoLayerData(
        val photoGroups: List<WorkoutPhotoMarkerGroup>,
        val onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit
    )
    private var photoLayerData: PhotoLayerData? = null

    private var contentRevision: Long = 0L

    @VisibleForTesting
    internal var onRenderPass: ((Long) -> Unit)? = null

    fun collect(block: MapContentScope.() -> Unit): Long {
        trackData.clear()
        segmentData.clear()
        routeData.clear()
        clusterData.clear()
        markers.clear()
        currentTracks.clear()
        heatmaps.clear()
        contextualPaths.clear()
        locationData.clear()
        lapHighlights.clear()
        climbHighlights.clear()
        pauseLayerData = null
        photoLayerData = null
        this.apply(block)
        contentRevision += 1L
        return contentRevision
    }

    @Composable
    override fun Render(
        currentZoom: Float,
        contentRevision: Long,
        visibleBounds: MapViewportBounds?
    ) {
        // Explicit read of primitive contentRevision guarantees Compose Strong Skipping includes it
        // in $dirty so layer toggles & live track updates render immediately at constant zoom.
        if (contentRevision < 0L) return
        onRenderPass?.invoke(contentRevision)
        val steppedZoom = remember(currentZoom) { currentZoom.toInt().toFloat() }

        // ATT-500 Refinement: Calibrated zoom-dependent weights and intervals.
        // At low zoom (zoomed out), low weights (0.15-0.3) prevent the Gaussian blur from bloating sideways,
        // keeping the heatmap line tight, narrow, and crisp over the routes.
        val zoomStyling = remember(steppedZoom) { resolveZoomAdaptiveStyling(steppedZoom) }
        val trackAlpha = zoomStyling.trackAlpha
        val markerAlphaMult = zoomStyling.markerAlphaMult

        var anyHeatmapLoading = false
        val providers = heatmaps.map { data ->
            // Async generation of the heatmap provider to keep UI responsive.
            val provider by produceState<TileProvider?>(
                initialValue = null, 
                data.allPaths, 
                data.opacity, 
                steppedZoom,
                data.maxCorridorPassCount,
                data.colorLut,
                data.isMiniMap,
                data.normalizeCorridors,
                data.useClassicStepIntensity
            ) {
                value = withContext(Dispatchers.Default) {
                    if (data.allPaths.isEmpty()) null
                    else {
                        val strokeWidth = (4f + (steppedZoom - 10f).coerceAtLeast(0f) * 0.5f).coerceIn(3.5f, 7.5f)
                        val maxPasses = when {
                            data.maxCorridorPassCount != null -> data.maxCorridorPassCount
                            data.normalizeCorridors -> PolylineHeatmapTileProvider.estimateMaxCorridorPassCount(data.allPaths)
                            else -> null
                        }
                        val effectiveLut = if (data.colorLut === ThermalColorLut.CLASSIC_BLUE && data.opacity != 0.8) {
                            ThermalColorLut(opacity = data.opacity, stops = ThermalColorLut.CLASSIC_BLUE_STOPS)
                        } else {
                            data.colorLut
                        }
                        val useClassic = data.useClassicStepIntensity || (data.colorLut === ThermalColorLut.CLASSIC_BLUE)
                        PolylineHeatmapTileProvider(
                            allPaths = data.allPaths,
                            opacity = data.opacity,
                            strokeWidthPx = strokeWidth,
                            colorLut = effectiveLut,
                            maxCorridorPassCount = maxPasses,
                            isMiniMap = data.isMiniMap,
                            useClassicStepIntensity = useClassic
                        )
                    }
                }
            }
            if (provider == null) anyHeatmapLoading = true
            provider
        }

        // 1. Contextual Paths (Background)
        contextualPaths.forEach { data ->
            androidx.compose.runtime.key(data.path.id) {
                MappablePathLayer(
                    path = data.path,
                    alpha = data.alpha,
                    currentZoom = currentZoom,
                    context = context,
                    directionIcons = directionIcons
                )
            }
        }

        // 2. Segments (viewport-culled per REQ-STB-028.2)
        segmentData.forEach { data ->
            if (shouldRenderPathInViewport(data.path, visibleBounds)) {
                androidx.compose.runtime.key(data.path.id) {
                    MappablePathLayer(
                        path = data.path,
                        alpha = data.alpha,
                        currentZoom = currentZoom,
                        context = context,
                        directionIcons = directionIcons,
                        visibleBounds = visibleBounds,
                        onPathClick = data.onClick
                    )
                }
            }
        }

        // 3. Routes (non-active routes viewport-culled; active navigation route always kept per REQ-STB-028.2)
        routeData.forEach { data ->
            if (shouldRenderPathInViewport(data.path, visibleBounds)) {
                androidx.compose.runtime.key(data.path.id) {
                    val style = LocalMapStyle.current
                    val route = data.path as MapRoute
                    val highlightRoute = route.isActiveNavigation
                            || zoomFocus != MapZoomFocus.FOLLOW_ME 
                            || (route.isSelected && route.bSportType == bSportType)

                    MappablePathLayer(
                        path = route,
                        alpha = if (highlightRoute) data.alpha else style.routeUnselectedAlpha,
                        currentZoom = currentZoom,
                        context = context,
                        directionIcons = directionIcons,
                        visibleBounds = visibleBounds,
                        onPathClick = data.onClick
                    )
                }
            }
        }

        // 4. Tracks
        trackData.forEach { data ->
            androidx.compose.runtime.key(data.path.id) {
                // ATT-342 Refinement: Use dynamic trackAlpha for better blending as we zoom in.
                val effectiveAlpha = if (anyHeatmapLoading && heatmaps.isNotEmpty()) {
                    (data.alpha * 2.5f).coerceAtMost(0.9f)
                } else {
                    data.alpha * trackAlpha
                }

                MappablePathLayer(
                    path = data.path,
                    alpha = effectiveAlpha,
                    currentZoom = currentZoom,
                    context = context,
                    directionIcons = directionIcons,
                    onPathClick = data.onClick
                )
            }
        }

        // 4b. Clusters (Lieblingsstrecken)
        clusterData.forEach { data ->
            androidx.compose.runtime.key(data.path.id) {
                MappablePathLayer(
                    path = data.path,
                    alpha = data.alpha,
                    currentZoom = currentZoom,
                    context = context,
                    directionIcons = directionIcons,
                    onPathClick = data.onClick
                )
            }
        }

        // 5. Markers (Standard pins + zoom-scaled, viewport-culled radar pass icons per REQ-RAD-006 / ATT-8735)
        if (markers.isNotEmpty()) {
            // ATT-342 Refinement: Dynamically adjust member marker visibility (preserving full opacity on radar passes)
            val adjustedMarkers = markers.map { marker ->
                if (marker.radarPass == null && marker.alpha < 1.0f) {
                    marker.copy(alpha = marker.alpha * markerAlphaMult)
                } else marker
            }
            MarkerLayer(
                markers = adjustedMarkers,
                primaryColor = primaryColor,
                context = context,
                currentZoom = currentZoom,
                visibleBounds = visibleBounds
            )
        }

        // 5b. Workout Detail Pause Pill Markers (REQ-WKO-042.4 / ATT-9895)
        pauseLayerData?.let { data ->
            if (data.pauses.isNotEmpty()) {
                WorkoutPauseMarkerLayer(
                    pauses = data.pauses,
                    selectedPauseId = data.selectedPauseId,
                    onPauseClick = data.onPauseClick,
                    context = context
                )
            }
        }

        // 5c. Full-Screen Workout Map Photo Thumbnail Markers (REQ-MAP-079 / ATT-9905)
        photoLayerData?.let { data ->
            if (data.photoGroups.isNotEmpty()) {
                WorkoutPhotoMarkerLayer(
                    photoGroups = data.photoGroups,
                    onPhotoGroupClick = data.onPhotoGroupClick,
                    context = context
                )
            }
        }

        // 6. Live Tracks
        currentTracks.forEach { path ->
            LiveTrackLayer(path)
        }

        // 6b. Lap Segment Highlights (REQ-UI-204 / ATT-1392)
        lapHighlights.forEach { highlight ->
            Polyline(
                points = highlight.path,
                color = highlight.color ?: MaterialTheme.colorScheme.primary,
                width = 10f,
                zIndex = 25f
            )
        }

        // 6c. Climb Span Highlights (REQ-UI-298 / REQ-UI-319 / ATT-10078, viewport-culled per REQ-STB-028.2)
        climbHighlights.forEach { highlight ->
            if (shouldRenderClimbHighlightInViewport(highlight.path, visibleBounds)) {
                androidx.compose.runtime.key(highlight.climbId ?: highlight) {
                    ClimbHighlightLayer(
                        points = highlight.path,
                        color = highlight.color,
                        width = highlight.width,
                        baseZIndex = highlight.baseZIndex,
                        overlayZIndex = highlight.zIndex,
                        isDashed = highlight.isDashed,
                        clickable = highlight.onClick != null,
                        onClick = {
                            highlight.climbId?.let { id -> highlight.onClick?.invoke(id) }
                        }
                    )
                }
            }
        }

        // 7. Heatmaps
        providers.forEach { provider ->
            provider?.let {
                com.google.maps.android.compose.TileOverlay(tileProvider = it)
            }
        }

        // 8. Known Locations (Lieblingsorte)
        locationData.forEach { data ->
            val loc = data.location
            val markerBitmap = remember(loc.id, primaryColor) {
                createCenteredHeartGlyphMarker(context, primaryColor, Color.White, alpha = 0.85f)
            }

            Circle(
                center = loc.latLng,
                radius = loc.radius.toDouble(),
                fillColor = primaryColor.copy(alpha = 0.15f),
                strokeColor = primaryColor.copy(alpha = 0.5f),
                strokeWidth = 2f
            )

            Marker(
                state = rememberUpdatedMarkerState(position = loc.latLng),
                title = loc.name,
                icon = markerBitmap,
                anchor = Offset(0.5f, 0.5f),
                onClick = {
                    data.onClick(loc.id)
                    true
                }
            )
        }
    }

    override fun path(path: MappablePath, alpha: Float, onPathClick: (Long) -> Unit) {
        val data = PathData(path, alpha, onPathClick)
        when (path) {
            is MapTrack -> trackData.add(data)
            is MapSegment -> segmentData.add(data)
            is MapRoute -> routeData.add(data)
            is MapCluster -> clusterData.add(data)
            else -> {}
        }
    }

    override fun tracks(tracks: List<MapTrack>) {
        tracks.filter { it.isVisible }.forEach { track ->
            val alpha = if (track.type == TrackType.BEST) 1.0f else 0.8f
            this.trackData.add(PathData(track, alpha, track.onClick ?: {}))
        }
    }

    override fun segments(
        segments: List<MapSegment>,
        activeLiveSegmentIds: Set<Long>,
        onSegmentClick: (Long) -> Unit
    ) {
        segments.forEach { segment ->
            this.segmentData.add(PathData(segment, 1.0f, onSegmentClick))
        }
    }

    override fun routes(routes: List<MapRoute>, onRouteClick: (Long) -> Unit) {
        routes.forEach { route ->
            this.routeData.add(PathData(route, 1.0f, onRouteClick))
        }
    }

    override fun clusters(clusters: List<MapCluster>, onClusterClick: (Long) -> Unit) {
        clusters.forEach { cluster ->
            this.clusterData.add(PathData(cluster, 1.0f, onClusterClick))
        }
    }

    override fun contextualPaths(
        paths: List<MappablePath>,
        sameSportAlpha: Float,
        otherSportAlpha: Float
    ) {
        paths.forEach { path ->
            val alpha = if (path.bSportType == bSportType) sameSportAlpha else otherSportAlpha
            contextualPaths.add(ContextualPathData(path, alpha))
        }
    }

    override fun markers(markers: List<LocationMarker>) {
        this.markers.addAll(markers)
    }

    override fun workoutPauses(
        pauses: List<WorkoutPause>,
        selectedPauseId: Long?,
        onPauseClick: (WorkoutPause) -> Unit
    ) {
        if (pauses.isNotEmpty()) {
            this.pauseLayerData = PauseLayerData(pauses, selectedPauseId, onPauseClick)
        }
    }

    override fun workoutPhotos(
        photoGroups: List<WorkoutPhotoMarkerGroup>,
        onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit
    ) {
        if (photoGroups.isNotEmpty()) {
            this.photoLayerData = PhotoLayerData(photoGroups, onPhotoGroupClick)
        }
    }

    override fun liveTrack(path: List<LatLng>) {
        this.currentTracks.add(path)
    }

    override fun heatmap(
        allPaths: List<List<LatLng>>, 
        opacity: Double, 
        radius: Int?, 
        densifyInterval: Double?, 
        maxPoints: Int?,
        maxCorridorPassCount: Int?,
        colorLut: ThermalColorLut,
        isMiniMap: Boolean,
        normalizeCorridors: Boolean,
        useClassicStepIntensity: Boolean
    ) {
        this.heatmaps.add(
            HeatmapData(
                allPaths,
                opacity,
                radius,
                densifyInterval,
                maxPoints,
                maxCorridorPassCount,
                colorLut,
                isMiniMap,
                normalizeCorridors,
                useClassicStepIntensity
            )
        )
    }

    override fun knownLocations(locations: List<KnownLocationItem>, onLocationClick: (Long) -> Unit) {
        locations.forEach { location ->
            this.locationData.add(LocationData(location, onLocationClick))
        }
    }

    override fun lapHighlight(path: List<LatLng>, color: Color?) {
        if (path.isNotEmpty()) {
            this.lapHighlights.add(LapHighlightData(path, color))
        }
    }

    override fun climbs(climbs: List<Climb>, onClimbClick: ((Long) -> Unit)?) {
        climbs.forEach { climb ->
            val points = if (climb.pathPoints.isNotEmpty()) {
                climb.pathPoints.map { it.latLng }
            } else {
                listOf(climb.startLatLng, climb.endLatLng)
            }
            if (points.size >= 2) {
                val (color, _, _) = getClimbCategoryColors(climb.category)
                this.climbHighlights.add(
                    ClimbHighlightData(
                        path = points,
                        color = color,
                        climbId = climb.id,
                        onClick = onClimbClick
                    )
                )
            }
        }
    }
}
