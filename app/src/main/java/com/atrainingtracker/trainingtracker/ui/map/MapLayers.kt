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

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Dot
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.PatternItem
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

/**
 * Resolved dual-layer polyline stroke styling for [MappablePathLayer] (`REQ-UI-319`, `ATT-10019`).
 *
 * - [basePattern]: Pattern for the background base polyline (`null` = continuous solid stroke;
 *   [MapVisualization.SEGMENT_INVERSE_DASH_PATTERN] for semi-transparent [MapSegment]s so bare
 *   stretches composite once at exact opacity `alpha` with zero double-darkening).
 * - [overlayPattern]: Pattern for the foreground overlay polyline (`null` omits the overlay layer).
 * - [hasSolidBase]: `true` when the base layer is rendered (solid or complementary inverse-dash).
 */
internal data class ResolvedPathStrokeStyle(
    val basePattern: List<PatternItem>?,
    val overlayPattern: List<PatternItem>?,
    val hasSolidBase: Boolean = true
) {
    /** Alias for [overlayPattern]. */
    val pattern: List<PatternItem>? get() = overlayPattern
}

/**
 * Pure stroke-style resolver implementing the two-layer X-Ray z-index sandwich for [MapSegment]s
 * with anti-double-darkening alpha handling (`REQ-UI-319`, `ATT-10019`):
 * - Opaque X-Ray [MapSegment] (`isDashed == true`, `alpha >= 1.0f`): solid base (`basePattern = null`)
 *   at [MapVisualization.SEGMENT_BASE_Z_INDEX] (`4.0f`) + dashed overlay
 *   [MapVisualization.SEGMENT_DASH_PATTERN] at [MapVisualization.SEGMENT_Z_INDEX] (`30.0f`).
 * - Semi-transparent contextual X-Ray [MapSegment] (`isDashed == true`, `alpha < 1.0f`):
 *   complementary inverse-dash base [MapVisualization.SEGMENT_INVERSE_DASH_PATTERN]
 *   (`[Gap(20f), Dash(15f)]`) at `4.0f` + dashed overlay `[Dash(20f), Gap(15f)]` at `30.0f`
 *   so disjoint dash intervals paint every bare pixel once at exact opacity `alpha` (zero
 *   double-darkening zebra banding), while any route/track/climb between `4.0f` and `30.0f`
 *   occludes the base layer so overlapping stretches appear dashed pixel-for-pixel.
 * - Non-segment paths (`MapRoute`, `MapTrack`, `MapCluster`) and solid-only segments
 *   (`isDashed == false`): solid base (`basePattern = null`) with overlay pattern applied only
 *   when `alpha >= 1.0f`.
 */
internal fun resolveMappablePathStrokeStyle(
    path: MappablePath,
    alpha: Float
): ResolvedPathStrokeStyle {
    val isXRaySegment = path is MapSegment && path.isDashed
    return if (isXRaySegment) {
        ResolvedPathStrokeStyle(
            basePattern = if (alpha < 1.0f) SEGMENT_INVERSE_DASH_PATTERN_SINGLETON else null,
            overlayPattern = path.pattern,
            hasSolidBase = true
        )
    } else {
        ResolvedPathStrokeStyle(
            basePattern = null,
            overlayPattern = if (alpha >= 1.0f) path.pattern else null,
            hasSolidBase = true
        )
    }
}

/**
 * Pure stroke-style resolver implementing the two-layer X-Ray z-index sandwich for climbs
 * with anti-double-darkening alpha handling (`REQ-UI-319`, `ATT-10078`):
 * - Opaque X-Ray climb (`isDashed == true`, `alpha >= 1.0f`): continuous solid base
 *   (`basePattern = null`) at [DEFAULT_CLIMB_BASE_Z_INDEX] (`4.5f`, strictly above
 *   `SEGMENT_BASE_Z_INDEX` `4.0f` and below all routes `>= 5.0f` / tracks `>= 10.0f` / clusters
 *   `12.0f`) + dashed overlay [CLIMB_DASH_PATTERN_SINGLETON] (`[Dash(20f), Gap(20f)]`) at
 *   [DEFAULT_CLIMB_Z_INDEX] (`28.0f`), combining seamlessly into a solid line on bare map
 *   terrain while exposing underlying routes/tracks pixel-for-pixel in every `20f` gap.
 * - Semi-transparent X-Ray climb (`isDashed == true`, `alpha < 1.0f`): complementary inverse-dash
 *   base [CLIMB_INVERSE_DASH_PATTERN_SINGLETON] (`[Gap(20f), Dash(20f)]`) at `4.5f` + dashed
 *   overlay `[Dash(20f), Gap(20f)]` at `28.0f` so every bare pixel paints once at exact opacity
 *   `alpha` with zero double-darkening.
 * - Explicit solid-only fallback (`isDashed == false`): single solid layer at `28.0f`.
 */
internal fun resolveClimbHighlightStrokeStyle(
    isDashed: Boolean,
    alpha: Float
): ResolvedPathStrokeStyle = if (isDashed) {
    ResolvedPathStrokeStyle(
        basePattern = if (alpha < 1.0f) CLIMB_INVERSE_DASH_PATTERN_SINGLETON else null,
        overlayPattern = CLIMB_DASH_PATTERN_SINGLETON,
        hasSolidBase = true
    )
} else {
    ResolvedPathStrokeStyle(
        basePattern = null,
        overlayPattern = null,
        hasSolidBase = true
    )
}

/**
 * Renders a climb span polyline using the two-layer X-Ray z-index sandwich (`REQ-UI-319`,
 * `ATT-10078`) via [XRayPolyline], keeping climbs 100% solid on bare map terrain while letting
 * underlying routes, tracks, and clusters remain clearly visible on overlapping stretches.
 */
@Composable
internal fun ClimbHighlightLayer(
    points: List<LatLng>,
    color: Color,
    width: Float,
    baseZIndex: Float,
    overlayZIndex: Float,
    isDashed: Boolean = true,
    clickable: Boolean = false,
    onClick: () -> Unit = {}
) {
    val strokeStyle = resolveClimbHighlightStrokeStyle(isDashed = isDashed, alpha = color.alpha)
    XRayPolyline(
        points = points,
        color = color,
        width = width,
        baseZIndex = if (isDashed) baseZIndex else overlayZIndex,
        overlayZIndex = overlayZIndex,
        basePattern = strokeStyle.basePattern,
        pattern = strokeStyle.overlayPattern,
        hasSolidBase = strokeStyle.hasSolidBase,
        jointType = JointType.ROUND,
        clickable = clickable,
        onClick = onClick
    )
}

/**
 * A unified layer that can render any MappablePath (Track, Route, or Segment).
 * It automatically applies the correct styling (Solid vs X-Ray) and
 * adds specialized decorations like segment arrows or start/finish markers.
 */
@Composable
fun MappablePathLayer(
    path: MappablePath,
    alpha: Float = 1.0f,
    currentZoom: Float = 0f,
    context: Context? = null,
    directionIcons: Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>? = null,
    visibleBounds: MapViewportBounds? = null,
    onPathClick: (Long) -> Unit = {}
) {
    // 1. Core Path Rendering (Two-layer X-Ray sandwich for segments; solid/X-Ray for routes & tracks)
    val strokeStyle = resolveMappablePathStrokeStyle(path, alpha)
    XRayPolyline(
        points = path.latLngs,
        color = path.color.copy(alpha = alpha),
        width = path.width,
        baseZIndex = path.zIndex,
        overlayZIndex = path.overlayZIndex ?: path.zIndex,
        basePattern = strokeStyle.basePattern,
        pattern = strokeStyle.overlayPattern,
        hasSolidBase = strokeStyle.hasSolidBase,
        clickable = true,
        onClick = { onPathClick(path.id) },
        overlayColor = (path.overlayColor ?: path.color).copy(alpha = alpha),
        overlayWidth = path.overlayWidth ?: path.width
    )

    // 2. Specialized Decorations (Segments only)
    if (path is MapSegment && context != null && directionIcons != null) {
        SegmentDecorations(
            segment = path,
            alpha = alpha,
            currentZoom = currentZoom,
            context = context,
            directionIcons = directionIcons,
            visibleBounds = visibleBounds
        )
    } else if (path is MapRoute && path.isActiveNavigation && directionIcons != null) {
        ActiveRouteDecorations(
            route = path,
            alpha = alpha,
            currentZoom = currentZoom,
            directionIcons = directionIcons,
            visibleBounds = visibleBounds
        )
    }

    // 3. Waypoint / POI Markers (REQ-MAP-026)
    if (path is MapRoute && path.waypoints.isNotEmpty()) {
        RouteWaypointsLayer(
            waypoints = path.waypoints,
            context = context,
            alpha = alpha
        )
    }
}

/**
 * Specialized decorations for actively navigated routes: Directional chevrons along polyline.
 * (REQ-MAP-023 / ATT-1841)
 */
/**
 * Precomputed midpoint + bearing placement for route and segment direction chevrons (`REQ-STB-027.1`).
 */
internal data class DirectionArrowPlacement(
    val position: LatLng,
    val bearing: Float
)

/**
 * Pure geometry builder for route/segment direction arrows so Compose can `remember` placements
 * across recompositions instead of allocating `windowed()` lists and bearings every frame (`REQ-STB-027.1`).
 */
internal fun computeDirectionArrows(path: List<PathPoint>, step: Int): List<DirectionArrowPlacement> {
    if (path.size < 2 || step <= 0) return emptyList()
    val result = ArrayList<DirectionArrowPlacement>((path.size / step) + 1)
    var index = 0
    while (index + 1 < path.size) {
        val p1 = path[index].latLng
        val p2 = path[index + 1].latLng
        result.add(
            DirectionArrowPlacement(
                position = LatLng(
                    (p1.latitude + p2.latitude) / 2.0,
                    (p1.longitude + p2.longitude) / 2.0
                ),
                bearing = calculateBearing(p1, p2).toFloat()
            )
        )
        index += step
    }
    return result
}

/**
 * Precomputed orthogonal start and finish gate polylines for a Strava segment (`REQ-STB-027.1`).
 */
internal data class SegmentEndLines(
    val startPoint: LatLng,
    val endPoint: LatLng,
    val startLine: List<LatLng>,
    val endLine: List<LatLng>
)

/**
 * Pure geometry builder for segment start/finish orthogonal lines (`REQ-STB-027.1`).
 */
internal fun computeSegmentEndLines(path: List<PathPoint>): SegmentEndLines? {
    if (path.size < 6) return null
    val startPt = path[0].latLng
    val startNext = path[5].latLng
    val endPt = path.last().latLng
    val endPrev = path[path.size - 6].latLng
    return SegmentEndLines(
        startPoint = startPt,
        endPoint = endPt,
        startLine = calculateOrthogonalLine(startPt, startNext),
        endLine = calculateOrthogonalLine(endPt, endPrev)
    )
}

internal const val MAX_VISIBLE_DIRECTION_ARROWS_PER_PATH = 30

/**
 * Filters precomputed direction chevrons to [visibleBounds] and caps rendered markers per path to
 * [maxVisible] via uniform striding (`REQ-STB-028.2`, `ATT-9827`).
 */
internal fun filterVisibleDirectionArrows(
    arrows: List<DirectionArrowPlacement>,
    visibleBounds: MapViewportBounds?,
    maxVisible: Int = MAX_VISIBLE_DIRECTION_ARROWS_PER_PATH
): List<DirectionArrowPlacement> {
    val inBounds = when {
        arrows.isEmpty() || maxVisible <= 0 -> emptyList()
        visibleBounds == null -> arrows
        else -> arrows.filter { visibleBounds.contains(it.position) }
    }
    return if (inBounds.size <= maxVisible) {
        inBounds
    } else {
        val stride = kotlin.math.ceil(inBounds.size.toDouble() / maxVisible.toDouble()).toInt().coerceAtLeast(1)
        val thinned = ArrayList<DirectionArrowPlacement>(maxVisible)
        var index = 0
        while (index < inBounds.size && thinned.size < maxVisible) {
            thinned.add(inBounds[index])
            index += stride
        }
        thinned
    }
}

@Composable
private fun ActiveRouteDecorations(
    route: MapRoute,
    alpha: Float,
    currentZoom: Float,
    directionIcons: Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>,
    visibleBounds: MapViewportBounds? = null
) {
    if (currentZoom > 13f && route.path.size >= 2) {
        val arrowIcon = when {
            currentZoom > 17f -> directionIcons.third
            currentZoom > 15.5f -> directionIcons.second
            else -> directionIcons.first
        }

        val step = when {
            currentZoom > 16f -> 10
            currentZoom > 14f -> 20
            else -> 40
        }

        val arrows = remember(route.path, step) { computeDirectionArrows(route.path, step) }
        val visibleArrows = remember(arrows, visibleBounds) {
            filterVisibleDirectionArrows(arrows, visibleBounds)
        }
        visibleArrows.forEach { arrow ->
            key(arrow.position) {
                Marker(
                    state = remember(arrow.position) { MarkerState(position = arrow.position) },
                    icon = arrowIcon,
                    rotation = arrow.bearing,
                    flat = true,
                    anchor = Offset(0.5f, 0.5f),
                    alpha = alpha,
                    zIndex = route.zIndex + 1.0f
                )
            }
        }
    }
}

/**
 * Specialized decorations for Strava segments: Arrows and Labels.
 */
@Composable
private fun SegmentDecorations(
    segment: MapSegment,
    alpha: Float,
    currentZoom: Float,
    context: Context,
    directionIcons: Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>,
    visibleBounds: MapViewportBounds? = null
) {
    val style = LocalMapStyle.current
    
    // 1. Direction Arrows
    if (currentZoom > 15f) {
        val arrowIcon = when {
            currentZoom > 17f -> directionIcons.third
            currentZoom > 15.5f -> directionIcons.second
            else -> directionIcons.first
        }

        val arrows = remember(segment.path) { computeDirectionArrows(segment.path, 20) }
        val visibleArrows = remember(arrows, visibleBounds) {
            filterVisibleDirectionArrows(arrows, visibleBounds)
        }
        visibleArrows.forEach { arrow ->
            key(arrow.position) {
                Marker(
                    state = remember(arrow.position) { MarkerState(position = arrow.position) },
                    icon = arrowIcon,
                    rotation = arrow.bearing,
                    flat = true,
                    anchor = Offset(0.5f, 0.5f),
                    alpha = alpha,
                    zIndex = style.segmentZIndex
                )
            }
        }
    }

    // 2. Start / Finish Lines and Labels
    val endLines = remember(segment.path) { computeSegmentEndLines(segment.path) }
    if (endLines != null) {
        Polyline(
            points = endLines.startLine,
            color = TTColor.StravaOrange.copy(alpha = alpha),
            width = style.segmentWidth,
            zIndex = style.segmentZIndex
        )
        Polyline(
            points = endLines.endLine,
            color = TTColor.StravaOrange.copy(alpha = alpha),
            width = style.segmentWidth,
            zIndex = style.segmentZIndex
        )

        if (currentZoom > 14f && segment.showStartAndFinishText) {
            SegmentStartFinishLabels(
                segment = segment,
                endLines = endLines,
                alpha = alpha,
                currentZoom = currentZoom,
                context = context,
                visibleBounds = visibleBounds
            )
        }
    }
}

@Composable
private fun SegmentStartFinishLabels(
    segment: MapSegment,
    endLines: SegmentEndLines,
    alpha: Float,
    currentZoom: Float,
    context: Context,
    visibleBounds: MapViewportBounds?
) {
    val textSize = when {
        currentZoom > 17f -> 22f
        currentZoom > 15f -> 18f
        else -> 14f
    }
    val sportIcon = if (segment.bSportType == BSportType.RUN) R.drawable.bsport_run else R.drawable.bsport_bike

    if (visibleBounds == null || visibleBounds.contains(endLines.startPoint)) {
        key(endLines.startPoint) {
            Marker(
                state = remember(endLines.startPoint) { MarkerState(position = endLines.startPoint) },
                icon = remember(segment.name, textSize) {
                    createTextMarkerBitmap(context, segment.name, "🚩", textSize, sportIcon)
                },
                anchor = Offset(0.5f, -0.2f),
                alpha = alpha
            )
        }
    }

    if (visibleBounds == null || visibleBounds.contains(endLines.endPoint)) {
        key(endLines.endPoint) {
            Marker(
                state = remember(endLines.endPoint) { MarkerState(position = endLines.endPoint) },
                icon = remember(segment.name, textSize) {
                    createTextMarkerBitmap(context, segment.name, "🏁", textSize, sportIcon)
                },
                anchor = Offset(0.5f, 1.2f),
                alpha = alpha
            )
        }
    }
}

/**
 * Resolves high-contrast track polyline color based on dark mode state.
 *
 * Requirements: REQ-MAP-021
 * - Dark mode: High-contrast electric cyan (TTColor.DarkMapTrackCyan)
 * - Light mode: Classic Color.Blue
 */
fun resolveLiveTrackColor(isDark: Boolean): Color {
    return if (isDark) TTColor.DarkMapTrackCyan else Color.Blue
}

/**
 * Incremental decimator for live tracking polylines (REQ-TRK-042.2, ATT-4923).
 *
 * Adheres strictly to Rule 66 (Sec 1.10) as a plain holder object with zero Compose
 * MutableState writes during composition or within remember.
 *
 * Rather than re-running Douglas-Peucker over the entire historical head on every 1-Hz point
 * (O(N log N) CPU churn and shifting vertex chords), [IncrementalTrackDecimator] freezes
 * completed historical chunks (C = 200) once upon crossing chunk boundaries and caches
 * their simplified representation permanently.
 *
 * Preserves the unsimplified active tail (M = 200) at full 1-Hz fidelity.
 */
class IncrementalTrackDecimator(
    val tailCount: Int = 200,
    val chunkSize: Int = 200,
    val toleranceMeters: Double = 3.0
) {
    private val frozenHead = mutableListOf<LatLng>()
    private var frozenUntilIndex = 0

    fun reset() {
        frozenHead.clear()
        frozenUntilIndex = 0
    }

    fun decimate(path: List<LatLng>): List<LatLng> {
        if (path.isEmpty()) {
            reset()
            return emptyList()
        }

        // If track shrank or first coordinate changed (e.g. new workout session), reset cache
        if (path.size < frozenUntilIndex || (frozenHead.isNotEmpty() && path.first() != frozenHead.first())) {
            reset()
        }

        val eligibleCount = path.size - tailCount
        while (frozenUntilIndex + chunkSize <= eligibleCount) {
            val fromIndex = frozenUntilIndex
            val toIndex = frozenUntilIndex + chunkSize
            val rawChunk = path.subList(fromIndex, toIndex + 1)
            val simplified = PolyUtil.simplify(rawChunk, toleranceMeters)
            if (frozenHead.isEmpty()) {
                frozenHead.addAll(simplified)
            } else {
                if (simplified.size > 1) {
                    frozenHead.addAll(simplified.subList(1, simplified.size))
                }
            }
            frozenUntilIndex = toIndex
        }

        return if (frozenHead.isEmpty()) {
            path
        } else {
            if (frozenUntilIndex + 1 < path.size) {
                val tail = path.subList(frozenUntilIndex + 1, path.size)
                val result = ArrayList<LatLng>(frozenHead.size + tail.size)
                result.addAll(frozenHead)
                result.addAll(tail)
                result
            } else {
                ArrayList(frozenHead)
            }
        }
    }
}

/**
 * Bounds and downsamples a live tracking path to protect Maps Compose IPC serialization
 * and GPU vertex buffers from OOM memory exhaustion during multi-hour sessions (REQ-TRK-042.2, ATT-4863, ATT-4923).
 *
 * Preserves the most recent 200 points (~3–5 minutes of active movement) at 100% full-resolution
 * so immediate turns, forks, and chevrons remain crisp, while simplifying older history with
 * PolyUtil.simplify at a 3.0-meter tolerance threshold in frozen chunks.
 */
fun decimateLiveTrack(path: List<LatLng>): List<LatLng> {
    return IncrementalTrackDecimator().decimate(path)
}

/**
 * Renders the live session track as it is being recorded.
 */
@Composable
fun LiveTrackLayer(path: List<LatLng>) {
    if (path.isEmpty()) return
    val style = LocalMapStyle.current
    val trackColor = resolveLiveTrackColor(style.isDark)
    val livePattern = remember(style.trackDotGap) { listOf(Dot(), Gap(style.trackDotGap)) }
    val decimator = remember { IncrementalTrackDecimator() }
    val displayPath = remember(path.size) { decimator.decimate(path) }

    XRayPolyline(
        points = displayPath,
        color = trackColor,
        width = style.trackWidth,
        baseZIndex = style.trackBaseZIndex,
        overlayZIndex = style.trackOverlayZIndex,
        pattern = livePattern,
        jointType = JointType.ROUND
    )
}

/**
 * Computes a collision-free Compose slot key for a standard [LocationMarker] (`ATT-8735`).
 * Non-draggable markers include [LocationMarker.position] + [index] so markers with identical
 * titles never collide; draggable markers omit position so `MarkerState` survives active drags.
 */
internal fun resolveStandardMarkerIdentityKey(markerData: LocationMarker, index: Int): Any =
    if (markerData.draggable) {
        listOf(markerData.title, markerData.iconResId, true, index)
    } else {
        listOf(markerData.title, markerData.iconResId, false, markerData.position, index)
    }

/**
 * Renders static sensor markers (Start, End, Lap, etc.) and delegates radar vehicle pass
 * markers (`marker.radarPass != null`) to the zoom-scaled, viewport-culled [RadarPassMarkerLayer]
 * (`REQ-RAD-006`, `ATT-8735`).
 */
@Composable
fun MarkerLayer(
    markers: List<LocationMarker>,
    primaryColor: Color,
    context: Context,
    currentZoom: Float = RADAR_MARKER_DEFAULT_ZOOM,
    visibleBounds: MapViewportBounds? = null
) {
    val (radarMarkers, standardMarkers) = remember(markers) {
        markers.partition { it.radarPass != null }
    }

    standardMarkers.forEachIndexed { index, markerData ->
        val markerKey = resolveStandardMarkerIdentityKey(markerData, index)
        key(markerKey) {
            val icon = markerData.iconDescriptor ?: remember(markerData.iconResId, primaryColor) {
                val color = when (markerData.iconResId) {
                    R.drawable.control_start -> TTColor.StartPoint
                    R.drawable.control_stop -> TTColor.EndPoint
                    R.drawable.ic_distance -> TTColor.ApexPoint
                    else -> primaryColor
                }
                createSensorMarker(context, markerData.iconResId, color, Color.White)
            }
            val markerState = remember(markerKey) {
                MarkerState(position = markerData.position)
            }
            val haptic = LocalHapticFeedback.current

            // Sync marker position with external state changes (e.g. Cancel)
            // IMPORTANT: Only sync if not dragging, to avoid snapping back during movement
            LaunchedEffect(markerData.position) {
                if (!markerState.isDragging && markerState.position != markerData.position) {
                    markerState.position = markerData.position
                }
            }

            // Haptic feedback when dragging starts
            LaunchedEffect(markerState.isDragging) {
                if (markerState.isDragging) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }

            Marker(
                state = markerState,
                icon = icon,
                title = markerData.title,
                rotation = markerData.rotation,
                flat = markerData.flat,
                anchor = markerData.anchor,
                draggable = markerData.draggable,
                alpha = markerData.alpha,
                onClick = { markerData.onClick() }
            )

            // Notify the caller when dragging stops
            val currentOnDragEnd by rememberUpdatedState(markerData.onDragEnd)
            LaunchedEffect(markerState) {
                var wasDragging = false
                snapshotFlow { markerState.isDragging }
                    .collect { isDragging ->
                        if (wasDragging && !isDragging) {
                            currentOnDragEnd(markerState.position)
                        }
                        wasDragging = isDragging
                    }
            }
        }
    }

    if (radarMarkers.isNotEmpty()) {
        RadarPassMarkerLayer(
            radarMarkers = radarMarkers,
            currentZoom = currentZoom,
            visibleBounds = visibleBounds,
            context = context
        )
    }
}

/**
 * High-scalability map layer for 1,000+ radar vehicle pass icons (`REQ-RAD-006`, `ATT-8735`, `ATT-9812`):
 * - Emits `0` markers when zoomed out below [RADAR_MARKER_MIN_VISIBLE_ZOOM].
 * - Culls active markers to [visibleBounds] (plus margin) when zoomed in.
 * - Shares `O(1)` cached top-down `BitmapDescriptor`s keyed by `(colorCategory, isLargeVehicle, zoomBucket)`.
 * - Rotates each flat marker on the GPU along local road/track heading (`flat = true, rotation = bearingDeg`).
 * - Keys markers stably by `(passIndex, lat, lng)` with zero drag-coroutine overhead.
 */
@Composable
internal fun RadarPassMarkerLayer(
    radarMarkers: List<LocationMarker>,
    currentZoom: Float,
    visibleBounds: MapViewportBounds?,
    context: Context
) {
    val zoomBucket = resolveRadarPassZoomBucket(currentZoom) ?: return
    val visibleMarkers = remember(radarMarkers, zoomBucket, visibleBounds) {
        cullRadarPassMarkers(
            markers = radarMarkers,
            currentZoom = currentZoom,
            visibleBounds = visibleBounds,
            marginFraction = 0.10
        )
    }
    if (visibleMarkers.isEmpty()) return

    visibleMarkers.forEach { markerData ->
        val radarPass = markerData.radarPass ?: return@forEach
        key(radarPass.passIndex, markerData.position.latitude, markerData.position.longitude, markerData.title) {
            val icon = markerData.iconDescriptor ?: remember(
                radarPass.colorCategory,
                radarPass.isLargeVehicle,
                zoomBucket,
                context
            ) {
                RadarPassMarkerIconCache.getOrCreate(
                    context = context,
                    colorCategory = radarPass.colorCategory,
                    isLargeVehicle = radarPass.isLargeVehicle,
                    zoomBucket = zoomBucket
                )
            }
            val markerState = remember(
                radarPass.passIndex,
                markerData.position.latitude,
                markerData.position.longitude
            ) {
                MarkerState(position = markerData.position)
            }
            val bearingDeg = normalizeRadarPassBearingDeg(
                if (radarPass.bearingDeg != 0f) radarPass.bearingDeg else markerData.rotation
            )
            Marker(
                state = markerState,
                icon = icon,
                title = markerData.title,
                rotation = bearingDeg,
                flat = true,
                anchor = Offset(0.5f, 0.5f),
                alpha = markerData.alpha,
                zIndex = resolveRadarPassZIndex(radarPass.colorCategory),
                onClick = { markerData.onClick() }
            )
        }
    }
}

/**
 * Renders a specialized marker on the map indicating the athlete's position during profile scrubbing.
 * Supports direct [activeScrubPoint] propagation as well as fallback to [selectedDistance] (REQ-MAP-032 / ATT-2340).
 */
@Composable
fun ScrubMarkerLayer(
    selectedDistance: Double?,
    activePath: List<PathPoint>,
    scrubIconLeft: BitmapDescriptor?,
    scrubIconRight: BitmapDescriptor?,
    activeScrubPoint: PathPoint? = null
) {
    val point = activeScrubPoint ?: selectedDistance?.let { targetDist ->
        TelemetryMetricUtils.findNearestPoint(activePath, targetDist, isTimeDomain = false)
            ?: activePath.find { it.distance >= targetDist }
    }

    if (point != null && (point.latLng.latitude != 0.0 || point.latLng.longitude != 0.0)) {
        val index = activePath.indexOf(point).let { idx ->
            if (idx != -1) idx else activePath.indexOfFirst { it.distance >= point.distance }
        }

        val isWestbound = if (index != -1) {
            val nextSignificantPoint = activePath.drop(index + 1).firstOrNull {
                it.latLng.longitude != point.latLng.longitude
            }
            if (nextSignificantPoint != null) {
                nextSignificantPoint.latLng.longitude < point.latLng.longitude
            } else {
                val prevSignificantPoint = activePath.take(index).lastOrNull {
                    it.latLng.longitude != point.latLng.longitude
                }
                if (prevSignificantPoint != null) {
                    point.latLng.longitude < prevSignificantPoint.latLng.longitude
                } else {
                    false
                }
            }
        } else false

        Marker(
            state = remember(point.latLng) { MarkerState(position = point.latLng) },
            icon = if (isWestbound) scrubIconLeft else scrubIconRight,
            zIndex = 5.0f,
            flat = true
        )
    }
}

/**
 * Shared helper to render a dual-polyline with a patterned overlay for high visibility.
 *
 * Supports an optional [basePattern] (used by semi-transparent [MapSegment]s with
 * [SEGMENT_INVERSE_DASH_PATTERN_SINGLETON] and semi-transparent climbs with
 * [CLIMB_INVERSE_DASH_PATTERN_SINGLETON] to eliminate alpha double-darkening) and
 * propagates [clickable] to both base and overlay polylines so segments and climbs remain
 * tappable when sandwiched around routes or tracks (`REQ-UI-319`, `ATT-10019`, `ATT-10078`).
 */
@Composable
internal fun XRayPolyline(
    points: List<LatLng>,
    color: Color,
    width: Float,
    baseZIndex: Float,
    overlayZIndex: Float,
    basePattern: List<PatternItem>? = null,
    pattern: List<PatternItem>? = null,
    hasSolidBase: Boolean = true,
    jointType: Int = JointType.DEFAULT,
    clickable: Boolean = false,
    onClick: () -> Unit = {},
    overlayColor: Color = color,
    overlayWidth: Float = width
) {
    // 1. Base Layer (solid for opaque paths; complementary inverse-dash for semi-transparent segments)
    if (hasSolidBase) {
        Polyline(
            points = points,
            color = color,
            width = width,
            zIndex = baseZIndex,
            pattern = basePattern,
            clickable = clickable,
            onClick = { if (clickable) onClick() },
            jointType = jointType
        )
    }

    // 2. Patterned Overlay
    if (pattern != null) {
        Polyline(
            points = points,
            color = overlayColor,
            width = overlayWidth,
            zIndex = overlayZIndex,
            pattern = pattern,
            jointType = jointType,
            clickable = clickable,
            onClick = { if (clickable) onClick() }
        )
    }
}

/**
 * Renders route waypoints / POIs as interactive map markers (REQ-MAP-026).
 *
 * Requirements:
 * - Markers are rendered above both base and overlay polylines (zIndex >= 50f).
 * - Displays vector icon associated with [RouteWaypoint.type.iconResId].
 * - Supports configurable [markerSizeDp] defaulting to [DEFAULT_WAYPOINT_MARKER_SIZE_DP] (22 dp) (REQ-MAP-037).
 * - Supports clicking on a waypoint marker to trigger [onWaypointClick].
 */
@Composable
fun RouteWaypointsLayer(
    waypoints: List<RouteWaypoint>,
    context: Context? = null,
    alpha: Float = 1.0f,
    markerSizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP,
    onWaypointClick: (RouteWaypoint) -> Unit = {}
) {
    if (waypoints.isEmpty()) return

    waypoints.forEach { waypoint ->
        val iconDescriptor = remember(waypoint.type, context, markerSizeDp) {
            context?.let { ctx ->
                createWaypointBadgeMarker(ctx, waypoint.type, markerSizeDp)
            }
        }

        val snippetText = remember(waypoint.description, waypoint.altitude) {
            val altText = if (waypoint.altitude > 0.0) "${waypoint.altitude.toInt()} m" else null
            when {
                waypoint.description.isNotBlank() && altText != null -> "${waypoint.description} • $altText"
                waypoint.description.isNotBlank() -> waypoint.description
                else -> altText
            }
        }

        Marker(
            state = remember(waypoint.id, waypoint.latLng) { MarkerState(position = waypoint.latLng) },
            title = waypoint.name,
            snippet = snippetText,
            icon = iconDescriptor,
            alpha = alpha,
            zIndex = 50.0f,
            onClick = {
                onWaypointClick(waypoint)
                false // Allow Google Maps to display native InfoWindow
            }
        )
    }
}
