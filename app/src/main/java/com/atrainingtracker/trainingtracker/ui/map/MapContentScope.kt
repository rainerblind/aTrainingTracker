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

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.TileProvider
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ZOOM_TIER_LOW = 10
private const val ZOOM_TIER_MEDIUM = 13
private const val ZOOM_TIER_HIGH = 15
private const val LOW_ZOOM_TRACK_ALPHA = 0.4f
private const val MEDIUM_ZOOM_TRACK_ALPHA = 0.6f
private const val HIGH_ZOOM_TRACK_ALPHA = 0.8f
private const val HIGH_ZOOM_MARKER_ALPHA = 0.2f
private const val LOW_ZOOM_HEATMAP_WEIGHT = 0.15
private const val MEDIUM_ZOOM_HEATMAP_WEIGHT = 0.3
private const val HIGH_ZOOM_HEATMAP_WEIGHT = 0.6
private const val DETAIL_ZOOM_HEATMAP_WEIGHT = 0.8
private const val DEFAULT_HEATMAP_START_INTENSITY = 0.2f

private const val HEATMAP_BASE_STROKE_PX = 4f
private const val HEATMAP_ZOOM_BASE = 10f
private const val HEATMAP_STROKE_SLOPE = 0.5f
private const val HEATMAP_MIN_STROKE_PX = 3.5f
private const val HEATMAP_MAX_STROKE_PX = 7.5f
private const val DEFAULT_HEATMAP_OPACITY = 0.8
private const val LOADING_TRACK_ALPHA_MULT = 2.5f
private const val LOADING_TRACK_MAX_ALPHA = 0.9f
private const val STANDARD_TRACK_ALPHA = 0.8f
private const val LAP_HIGHLIGHT_WIDTH = 10f
private const val LAP_HIGHLIGHT_Z_INDEX = 25f
private const val KNOWN_LOCATION_MARKER_ALPHA = 0.85f
private const val KNOWN_LOCATION_FILL_ALPHA = 0.15f
private const val KNOWN_LOCATION_STROKE_ALPHA = 0.5f
private const val KNOWN_LOCATION_STROKE_WIDTH = 2f
private const val CENTER_ANCHOR = 0.5f
private const val MAX_COVERAGE_SAMPLE_POINTS = 32
private const val MAX_SAMPLES_PER_COVERAGE_PATH = 8

/**
 * Defines the available operations for adding data layers to the [ATrainingTrackerMap].
 *
 * This DSL-style interface decouples the "what to draw" from the "how to draw", allowing
 * different screens (e.g., Live Tracking vs. Period Summaries) to share the same map engine.
 */
interface MapContentScope {
    fun path(
        path: MappablePath,
        alpha: Float = 1.0f,
        onPathClick: (Long) -> Unit = {}
    )

    fun tracks(tracks: List<MapTrack>)

    fun segments(
        segments: List<MapSegment>,
        activeLiveSegmentIds: Set<Long> = emptySet(),
        onSegmentClick: (Long) -> Unit = {}
    )

    fun routes(routes: List<MapRoute>, onRouteClick: (Long) -> Unit = {})

    fun clusters(clusters: List<MapCluster>, onClusterClick: (Long) -> Unit = {})

    fun contextualPaths(
        paths: List<MappablePath>,
        sameSportAlpha: Float = 0.5f,
        otherSportAlpha: Float = 0.2f
    )

    fun markers(markers: List<LocationMarker>)

    fun workoutPauses(
        pauses: List<WorkoutPause>,
        selectedPauseId: Long? = null,
        onPauseClick: (WorkoutPause) -> Unit = {}
    ) {}

    fun workoutPhotos(
        photoGroups: List<WorkoutPhotoMarkerGroup>,
        onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit = {}
    ) {
        // Default no-op for test doubles that do not inspect photo markers.
    }

    fun liveTrack(path: List<LatLng>)

    fun knownLocations(
        locations: List<KnownLocationItem>,
        onLocationClick: (Long) -> Unit = {}
    )

    fun lapHighlight(
        path: List<LatLng>,
        color: Color? = null
    )

    fun climbs(
        climbs: List<Climb>,
        onClimbClick: ((Long) -> Unit)? = null
    )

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
        steppedZoom < ZOOM_TIER_LOW -> ZoomAdaptiveStyling(
            trackAlpha = LOW_ZOOM_TRACK_ALPHA,
            markerAlphaMult = 0.0f,
            heatmapWeight = LOW_ZOOM_HEATMAP_WEIGHT,
            heatmapStartIntensity = DEFAULT_HEATMAP_START_INTENSITY
        )
        steppedZoom < ZOOM_TIER_MEDIUM -> ZoomAdaptiveStyling(
            trackAlpha = MEDIUM_ZOOM_TRACK_ALPHA,
            markerAlphaMult = 0.0f,
            heatmapWeight = MEDIUM_ZOOM_HEATMAP_WEIGHT,
            heatmapStartIntensity = DEFAULT_HEATMAP_START_INTENSITY
        )
        steppedZoom <= ZOOM_TIER_HIGH -> ZoomAdaptiveStyling(
            trackAlpha = HIGH_ZOOM_TRACK_ALPHA,
            markerAlphaMult = HIGH_ZOOM_MARKER_ALPHA,
            heatmapWeight = HIGH_ZOOM_HEATMAP_WEIGHT,
            heatmapStartIntensity = DEFAULT_HEATMAP_START_INTENSITY
        )
        else -> ZoomAdaptiveStyling(
            trackAlpha = 1.0f,
            markerAlphaMult = 1.0f,
            heatmapWeight = DETAIL_ZOOM_HEATMAP_WEIGHT,
            heatmapStartIntensity = DEFAULT_HEATMAP_START_INTENSITY
        )
    }
}

/**
 * Returns `true` when [path] should be rendered for the current [visibleBounds] (`REQ-STB-028.2`).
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
 */
internal class MapContentScopeImpl(
    private val zoomFocus: MapZoomFocus,
    private val primaryColor: Color,
    private val context: Context,
    private val directionIcons: Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>,
    private val bSportType: BSportType
) : MapContentScope {

    private data class PathData(val path: MappablePath, val alpha: Float, val onClick: (Long) -> Unit)

    // Plain MutableList per Rule 66: mutated synchronously in collect() during composition.
    private val trackData = mutableListOf<PathData>()
    private val segmentData = mutableListOf<PathData>()
    private val routeData = mutableListOf<PathData>()
    private val clusterData = mutableListOf<PathData>()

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

    /**
     * Extracts a bounded list of representative coordinates (`<= 32`) from the collected primary
     * layers for offline `.map` bounding-box coverage evaluation (`REQ-MAP-071.5`).
     *
     * Uses `O(1)` strided polyline sampling (or path min/max bounds when `latLngs` is empty) and
     * falls back to contextual paths only when no primary geometry is present.
     */
    internal fun extractCoverageTargetPoints(): List<LatLng> {
        val result = ArrayList<LatLng>(MAX_COVERAGE_SAMPLE_POINTS)
        appendPathDataSamples(trackData, result)
        appendPathDataSamples(segmentData, result)
        appendPathDataSamples(routeData, result)
        appendPathDataSamples(clusterData, result)
        appendPointLayerSamples(result)
        appendPolylineLayerSamples(result)
        if (result.isEmpty()) {
            for (data in contextualPaths) {
                if (result.size >= MAX_COVERAGE_SAMPLE_POINTS) break
                appendMappablePathSamples(data.path, result)
            }
        }
        return result
    }

    private fun appendPathDataSamples(items: List<PathData>, out: MutableList<LatLng>) {
        for (item in items) {
            if (out.size >= MAX_COVERAGE_SAMPLE_POINTS) return
            appendMappablePathSamples(item.path, out)
        }
    }

    private fun appendMappablePathSamples(path: MappablePath, out: MutableList<LatLng>) {
        if (path.latLngs.isNotEmpty()) {
            appendStridedSamples(path.latLngs, out, MAX_SAMPLES_PER_COVERAGE_PATH)
        } else {
            val sw = path.minLat?.let { lat -> path.minLng?.let { lng -> LatLng(lat, lng) } }
            val ne = path.maxLat?.let { lat -> path.maxLng?.let { lng -> LatLng(lat, lng) } }
            if (sw != null && ne != null) {
                if (out.size < MAX_COVERAGE_SAMPLE_POINTS) out.add(sw)
                if (out.size < MAX_COVERAGE_SAMPLE_POINTS) out.add(ne)
            }
        }
    }

    private fun <T> appendPointsUpToCap(items: List<T>, out: MutableList<LatLng>, extract: (T) -> LatLng?) {
        for (item in items) {
            if (out.size >= MAX_COVERAGE_SAMPLE_POINTS) break
            extract(item)?.let(out::add)
        }
    }

    private fun appendPointLayerSamples(out: MutableList<LatLng>) {
        appendPointsUpToCap(markers, out) { it.position }
        appendPointsUpToCap(locationData, out) { it.location.latLng }
        appendPointsUpToCap(pauseLayerData?.pauses.orEmpty(), out) { pause ->
            val lat = pause.latitude
            val lon = pause.longitude
            if (pause.hasValidLocation && lat != null && lon != null) LatLng(lat, lon) else null
        }
        appendPointsUpToCap(photoLayerData?.photoGroups.orEmpty(), out) { it.position }
    }

    private fun appendPolylinesUpToCap(paths: List<List<LatLng>>, out: MutableList<LatLng>, maxPerPath: Int) {
        for (path in paths) {
            if (out.size >= MAX_COVERAGE_SAMPLE_POINTS) break
            appendStridedSamples(path, out, maxPerPath)
        }
    }

    private fun appendPolylineLayerSamples(out: MutableList<LatLng>) {
        appendPolylinesUpToCap(climbHighlights.map { it.path }, out, MAX_SAMPLES_PER_COVERAGE_PATH)
        appendPolylinesUpToCap(currentTracks, out, MAX_SAMPLES_PER_COVERAGE_PATH)
        appendPolylinesUpToCap(lapHighlights.map { it.path }, out, MAX_SAMPLES_PER_COVERAGE_PATH)
        for (heatmap in heatmaps) {
            appendPolylinesUpToCap(heatmap.allPaths, out, 2)
        }
    }

    private fun appendStridedSamples(points: List<LatLng>, out: MutableList<LatLng>, maxPerPath: Int) {
        val remaining = MAX_COVERAGE_SAMPLE_POINTS - out.size
        val limit = minOf(maxPerPath, remaining)
        when {
            points.isEmpty() || limit <= 0 -> Unit
            points.size <= limit -> out.addAll(points)
            limit == 1 -> out.add(points.first())
            else -> {
                val lastIndex = points.lastIndex
                for (i in 0 until limit) {
                    val idx = ((i.toLong() * lastIndex) / (limit - 1)).toInt()
                    out.add(points[idx])
                }
            }
        }
    }

    @Composable
    override fun Render(
        currentZoom: Float,
        contentRevision: Long,
        visibleBounds: MapViewportBounds?
    ) {
        if (contentRevision < 0L) return
        onRenderPass?.invoke(contentRevision)
        val steppedZoom = remember(currentZoom) { currentZoom.toInt().toFloat() }
        val zoomStyling = remember(steppedZoom) { resolveZoomAdaptiveStyling(steppedZoom) }

        val providers = rememberHeatmapProviders(steppedZoom)
        val anyHeatmapLoading = providers.any { it == null }

        RenderPathLayers(currentZoom, visibleBounds, zoomStyling.trackAlpha, anyHeatmapLoading)
        RenderMarkerLayers(currentZoom, visibleBounds, zoomStyling.markerAlphaMult)
        RenderOverlayLayers(visibleBounds, providers)
    }

    @Composable
    private fun rememberHeatmapProviders(steppedZoom: Float): List<TileProvider?> =
        heatmaps.map { data ->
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
                value = withContext(Dispatchers.Default) { buildHeatmapProvider(data, steppedZoom) }
            }
            provider
        }

    private fun buildHeatmapProvider(data: HeatmapData, steppedZoom: Float): TileProvider? {
        if (data.allPaths.isEmpty()) return null
        val zoomExcess = (steppedZoom - HEATMAP_ZOOM_BASE).coerceAtLeast(0f)
        val strokeWidth = (HEATMAP_BASE_STROKE_PX + zoomExcess * HEATMAP_STROKE_SLOPE)
            .coerceIn(HEATMAP_MIN_STROKE_PX, HEATMAP_MAX_STROKE_PX)
        val maxPasses = when {
            data.maxCorridorPassCount != null -> data.maxCorridorPassCount
            data.normalizeCorridors ->
                PolylineHeatmapTileProvider.estimateMaxCorridorPassCount(data.allPaths)
            else -> null
        }
        val effectiveLut = if (
            data.colorLut === ThermalColorLut.CLASSIC_BLUE &&
            data.opacity != DEFAULT_HEATMAP_OPACITY
        ) {
            ThermalColorLut(opacity = data.opacity, stops = ThermalColorLut.CLASSIC_BLUE_STOPS)
        } else {
            data.colorLut
        }
        val useClassic = data.useClassicStepIntensity ||
            (data.colorLut === ThermalColorLut.CLASSIC_BLUE)
        return PolylineHeatmapTileProvider(
            allPaths = data.allPaths,
            opacity = data.opacity,
            strokeWidthPx = strokeWidth,
            colorLut = effectiveLut,
            maxCorridorPassCount = maxPasses,
            isMiniMap = data.isMiniMap,
            useClassicStepIntensity = useClassic
        )
    }

    @Composable
    private fun RenderPathLayers(
        currentZoom: Float,
        visibleBounds: MapViewportBounds?,
        trackAlpha: Float,
        anyHeatmapLoading: Boolean
    ) {
        RenderContextualAndSegmentLayers(currentZoom, visibleBounds)
        RenderRouteTrackClusterLayers(currentZoom, visibleBounds, trackAlpha, anyHeatmapLoading)
    }

    @Composable
    private fun RenderContextualAndSegmentLayers(
        currentZoom: Float,
        visibleBounds: MapViewportBounds?
    ) {
        contextualPaths.forEach { data ->
            key(data.path.id) {
                MappablePathLayer(
                    path = data.path,
                    alpha = data.alpha,
                    currentZoom = currentZoom,
                    context = context,
                    directionIcons = directionIcons
                )
            }
        }
        segmentData.forEach { data ->
            if (shouldRenderPathInViewport(data.path, visibleBounds)) {
                key(data.path.id) {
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
    }

    @Composable
    private fun RenderRouteTrackClusterLayers(
        currentZoom: Float,
        visibleBounds: MapViewportBounds?,
        trackAlpha: Float,
        anyHeatmapLoading: Boolean
    ) {
        routeData.forEach { data ->
            if (shouldRenderPathInViewport(data.path, visibleBounds)) {
                key(data.path.id) {
                    val style = LocalMapStyle.current
                    val route = data.path as MapRoute
                    val highlightRoute = route.isActiveNavigation ||
                        zoomFocus != MapZoomFocus.FOLLOW_ME ||
                        (route.isSelected && route.bSportType == bSportType)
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
        trackData.forEach { data ->
            key(data.path.id) {
                val effectiveAlpha = if (anyHeatmapLoading && heatmaps.isNotEmpty()) {
                    (data.alpha * LOADING_TRACK_ALPHA_MULT).coerceAtMost(LOADING_TRACK_MAX_ALPHA)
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
        clusterData.forEach { data ->
            key(data.path.id) {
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
    }

    @Composable
    private fun RenderMarkerLayers(
        currentZoom: Float,
        visibleBounds: MapViewportBounds?,
        markerAlphaMult: Float
    ) {
        if (markers.isNotEmpty()) {
            val adjustedMarkers = markers.map { marker ->
                if (marker.radarPass == null && marker.alpha < 1.0f) {
                    marker.copy(alpha = marker.alpha * markerAlphaMult)
                } else {
                    marker
                }
            }
            MarkerLayer(
                markers = adjustedMarkers,
                primaryColor = primaryColor,
                context = context,
                currentZoom = currentZoom,
                visibleBounds = visibleBounds
            )
        }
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
        photoLayerData?.let { data ->
            if (data.photoGroups.isNotEmpty()) {
                WorkoutPhotoMarkerLayer(
                    photoGroups = data.photoGroups,
                    onPhotoGroupClick = data.onPhotoGroupClick,
                    context = context
                )
            }
        }
    }

    @Composable
    private fun RenderOverlayLayers(
        visibleBounds: MapViewportBounds?,
        providers: List<TileProvider?>
    ) {
        currentTracks.forEach { path -> LiveTrackLayer(path) }
        lapHighlights.forEach { highlight ->
            Polyline(
                points = highlight.path,
                color = highlight.color ?: MaterialTheme.colorScheme.primary,
                width = LAP_HIGHLIGHT_WIDTH,
                zIndex = LAP_HIGHLIGHT_Z_INDEX
            )
        }
        climbHighlights.forEach { highlight ->
            if (shouldRenderClimbHighlightInViewport(highlight.path, visibleBounds)) {
                key(highlight.climbId ?: highlight) {
                    ClimbHighlightLayer(
                        points = highlight.path,
                        color = highlight.color,
                        width = highlight.width,
                        baseZIndex = highlight.baseZIndex,
                        overlayZIndex = highlight.zIndex,
                        isDashed = highlight.isDashed,
                        clickable = highlight.onClick != null,
                        onClick = { highlight.climbId?.let { id -> highlight.onClick?.invoke(id) } }
                    )
                }
            }
        }
        providers.forEach { provider -> provider?.let { TileOverlay(tileProvider = it) } }
        locationData.forEach { data ->
            val loc = data.location
            val markerBitmap = remember(loc.id, primaryColor) {
                createCenteredHeartGlyphMarker(context, primaryColor, Color.White, alpha = KNOWN_LOCATION_MARKER_ALPHA)
            }
            Circle(
                center = loc.latLng,
                radius = loc.radius.toDouble(),
                fillColor = primaryColor.copy(alpha = KNOWN_LOCATION_FILL_ALPHA),
                strokeColor = primaryColor.copy(alpha = KNOWN_LOCATION_STROKE_ALPHA),
                strokeWidth = KNOWN_LOCATION_STROKE_WIDTH
            )
            Marker(
                state = rememberUpdatedMarkerState(position = loc.latLng),
                title = loc.name,
                icon = markerBitmap,
                anchor = Offset(CENTER_ANCHOR, CENTER_ANCHOR),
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
            else -> Unit
        }
    }

    override fun tracks(tracks: List<MapTrack>) {
        tracks.filter { it.isVisible }.forEach { track ->
            val alpha = if (track.type == TrackType.BEST) 1.0f else STANDARD_TRACK_ALPHA
            this.trackData.add(PathData(track, alpha, track.onClick ?: {}))
        }
    }

    override fun segments(
        segments: List<MapSegment>,
        activeLiveSegmentIds: Set<Long>,
        onSegmentClick: (Long) -> Unit
    ) {
        segments.forEach { segment -> this.segmentData.add(PathData(segment, 1.0f, onSegmentClick)) }
    }

    override fun routes(routes: List<MapRoute>, onRouteClick: (Long) -> Unit) {
        routes.forEach { route -> this.routeData.add(PathData(route, 1.0f, onRouteClick)) }
    }

    override fun clusters(clusters: List<MapCluster>, onClusterClick: (Long) -> Unit) {
        clusters.forEach { cluster -> this.clusterData.add(PathData(cluster, 1.0f, onClusterClick)) }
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
        locations.forEach { location -> this.locationData.add(LocationData(location, onLocationClick)) }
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
