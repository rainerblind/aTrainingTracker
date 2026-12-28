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

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil

private const val TRACK_Z_INDEX_BEST = 2f
private const val TRACK_Z_INDEX_ATT_FUSED = 3f
private const val TRACK_Z_INDEX_FUSED = 4f
private const val TRACK_Z_INDEX_GPS = 5f
private const val TRACK_SECONDARY_ALPHA = 0.8f
private const val TRACK_SECONDARY_WIDTH_SCALE = 0.7f
private const val FULL_WORLD_LONGITUDE_DEG = 360.0
private const val MAX_WORLD_LATITUDE_DEG = 90.0
private const val CENTER_MARKER_ANCHOR = 0.5f
private const val CLUSTER_CACHE_INITIAL_CAPACITY = 16
private const val CLUSTER_CACHE_LOAD_FACTOR = 0.75f

enum class TrackType(
    val color: Color,
    val zIndex: Float,
    val sourceSuffix: String?
) {
    BEST(Color.Blue, TRACK_Z_INDEX_BEST, null),
    GPS(Color.Green, TRACK_Z_INDEX_GPS, "GPS"),
    FUSED(Color.Yellow, TRACK_Z_INDEX_FUSED, "Google Fused"),
    ATT_FUSED(Color.Magenta, TRACK_Z_INDEX_ATT_FUSED, "ATT Fused");

    /**
     * Returns the canonical database column name for Latitude for this specific source
     * (`REQ-MAP-011`, `TrackerService.java:2740`).
     */
    val latitudeColumn: String
        get() = when {
            this == ATT_FUSED -> "${SensorType.LATITUDE.name}_att_fused"
            sourceSuffix != null -> "${SensorType.LATITUDE.name} ($sourceSuffix)"
            else -> SensorType.LATITUDE.name
        }

    /**
     * Returns the canonical database column name for Longitude for this specific source
     * (`REQ-MAP-011`, `TrackerService.java:2740`).
     */
    val longitudeColumn: String
        get() = when {
            this == ATT_FUSED -> "${SensorType.LONGITUDE.name}_att_fused"
            sourceSuffix != null -> "${SensorType.LONGITUDE.name} ($sourceSuffix)"
            else -> SensorType.LONGITUDE.name
        }
}


/**
 * Theme-aware configuration for map visuals.
 */
data class MapStyle(
    val userLocationZIndex: Float = 100f,
    val trackWidth: Float = 10f,
    val trackBaseZIndex: Float = 10f,
    val trackOverlayZIndex: Float = 50f,
    val trackDotGap: Float = 15f,
    val routeWidth: Float = 10f,
    val routeBaseZIndex: Float = 20f,
    val routeOverlayZIndex: Float = 22f,
    val routeActiveNavigationWidth: Float = 26f,
    val routeActiveBaseZIndex: Float = 24f,
    val routeActiveOverlayZIndex: Float = 26f,
    val routeActiveDashLength: Float = 30f,
    val routeActiveGapLength: Float = 15f,
    val routeUnselectedZIndex: Float = 5f,
    val routeUnselectedWidth: Float = 6f,
    val routeUnselectedAlpha: Float = 0.3f,
    val routeDashLength: Float = 15f,
    val routeGapLength: Float = 15f,
    val segmentWidth: Float = 10f,
    val segmentBaseZIndex: Float = 4f,
    val segmentZIndex: Float = 30f,
    val segmentDashLength: Float = 20f,
    val segmentGapLength: Float = 15f,
    val segmentUnselectedAlpha: Float = 0.3f,
    val climbWidth: Float = DEFAULT_CLIMB_WIDTH,
    val climbBaseZIndex: Float = DEFAULT_CLIMB_BASE_Z_INDEX,
    val climbZIndex: Float = DEFAULT_CLIMB_Z_INDEX,
    val climbDashLength: Float = DEFAULT_CLIMB_DASH_LENGTH,
    val climbGapLength: Float = DEFAULT_CLIMB_GAP_LENGTH,
    val clusterWidth: Float = 10f,
    val clusterZIndex: Float = 12f,
    val isDark: Boolean = false,
    val useMutedStyle: Boolean = false
)

val LocalMapStyle = androidx.compose.runtime.staticCompositionLocalOf { MapStyle() }

private const val DEFAULT_SEGMENT_DASH_LENGTH = 20f
private const val DEFAULT_SEGMENT_GAP_LENGTH = 15f
internal const val DEFAULT_CLIMB_WIDTH = 10f
internal const val DEFAULT_CLIMB_BASE_Z_INDEX = 4.5f
internal const val DEFAULT_CLIMB_Z_INDEX = 28.0f
internal const val DEFAULT_CLIMB_DASH_LENGTH = 20f
internal const val DEFAULT_CLIMB_GAP_LENGTH = 20f

/**
 * Referentially stable complementary inverse-dash pattern (`[Gap(20f), Dash(15f)]`) for
 * semi-transparent [MapSegment] background layers (`REQ-UI-319`, `ATT-10019`), eliminating
 * alpha double-darkening on bare stretches without referencing deprecated [MapVisualization].
 */
internal val SEGMENT_INVERSE_DASH_PATTERN_SINGLETON: List<com.google.android.gms.maps.model.PatternItem> = listOf(
    com.google.android.gms.maps.model.Gap(DEFAULT_SEGMENT_DASH_LENGTH),
    com.google.android.gms.maps.model.Dash(DEFAULT_SEGMENT_GAP_LENGTH)
)

/**
 * Referentially stable foreground dash pattern (`[Dash(20f), Gap(20f)]`, period `40f`) for
 * two-layer X-Ray climb overlays (`REQ-UI-319`, `ATT-10078`). The `40f` period beats cleanly
 * against [MapVisualization.SEGMENT_DASH_PATTERN] (`35f`, LCM `280f`) so Route + Climb + Segment
 * triple overlaps keep all three layers simultaneously distinguishable.
 */
internal val CLIMB_DASH_PATTERN_SINGLETON: List<com.google.android.gms.maps.model.PatternItem> = listOf(
    com.google.android.gms.maps.model.Dash(DEFAULT_CLIMB_DASH_LENGTH),
    com.google.android.gms.maps.model.Gap(DEFAULT_CLIMB_GAP_LENGTH)
)

/**
 * Referentially stable complementary inverse-dash pattern (`[Gap(20f), Dash(20f)]`) for
 * semi-transparent two-layer X-Ray climb background layers (`REQ-UI-319`, `ATT-10078`),
 * guaranteeing disjoint XOR pixel coverage with zero alpha double-darkening on bare terrain.
 */
internal val CLIMB_INVERSE_DASH_PATTERN_SINGLETON: List<com.google.android.gms.maps.model.PatternItem> = listOf(
    com.google.android.gms.maps.model.Gap(DEFAULT_CLIMB_DASH_LENGTH),
    com.google.android.gms.maps.model.Dash(DEFAULT_CLIMB_GAP_LENGTH)
)

@Deprecated("Use LocalMapStyle.current instead", replaceWith = ReplaceWith("LocalMapStyle.current"))
object MapVisualization {
    const val USER_LOCATION_Z_INDEX = 100.0f
    const val TRACK_WIDTH = 10f
    const val TRACK_BASE_Z_INDEX = 10.0f
    const val TRACK_OVERLAY_Z_INDEX = 50.0f
    const val TRACK_DOT_GAP = 15f
    const val ROUTE_WIDTH = 10f
    const val ROUTE_BASE_Z_INDEX = 20.0f
    const val ROUTE_OVERLAY_Z_INDEX = 22.0f
    const val ROUTE_ACTIVE_NAVIGATION_WIDTH = 26f
    const val ROUTE_ACTIVE_BASE_Z_INDEX = 24.0f
    const val ROUTE_ACTIVE_OVERLAY_Z_INDEX = 26.0f
    const val ROUTE_ACTIVE_DASH_LENGTH = 30f
    const val ROUTE_ACTIVE_GAP_LENGTH = 15f
    const val ROUTE_ACTIVE_OVERLAY_WIDTH = 8f
    const val ROUTE_UNSELECTED_Z_INDEX = 5.0f
    const val ROUTE_UNSELECTED_WIDTH = 6f
    const val ROUTE_UNSELECTED_ALPHA = TTAlpha.Disabled
    const val ROUTE_DASH_LENGTH = 15f
    const val ROUTE_GAP_LENGTH = 15f
    const val SEGMENT_WIDTH = 10f
    const val SEGMENT_BASE_Z_INDEX = 4.0f
    const val SEGMENT_Z_INDEX = 30.0f
    const val SEGMENT_DASH_LENGTH = 20f
    const val SEGMENT_GAP_LENGTH = 15f
    const val SEGMENT_UNSELECTED_ALPHA = TTAlpha.Disabled
    const val CLIMB_WIDTH = DEFAULT_CLIMB_WIDTH
    const val CLIMB_BASE_Z_INDEX = DEFAULT_CLIMB_BASE_Z_INDEX
    const val CLIMB_Z_INDEX = DEFAULT_CLIMB_Z_INDEX
    const val CLIMB_DASH_LENGTH = DEFAULT_CLIMB_DASH_LENGTH
    const val CLIMB_GAP_LENGTH = DEFAULT_CLIMB_GAP_LENGTH
    const val CLUSTER_WIDTH = 10f
    const val CLUSTER_Z_INDEX = 12.0f

    val TRACK_BEST_PATTERN: List<com.google.android.gms.maps.model.PatternItem> = listOf(
        com.google.android.gms.maps.model.Dot(),
        com.google.android.gms.maps.model.Gap(TRACK_DOT_GAP)
    )
    val SEGMENT_DASH_PATTERN: List<com.google.android.gms.maps.model.PatternItem> = listOf(
        com.google.android.gms.maps.model.Dash(SEGMENT_DASH_LENGTH),
        com.google.android.gms.maps.model.Gap(SEGMENT_GAP_LENGTH)
    )
    val SEGMENT_INVERSE_DASH_PATTERN: List<com.google.android.gms.maps.model.PatternItem> =
        SEGMENT_INVERSE_DASH_PATTERN_SINGLETON
    val CLIMB_DASH_PATTERN: List<com.google.android.gms.maps.model.PatternItem> =
        CLIMB_DASH_PATTERN_SINGLETON
    val CLIMB_INVERSE_DASH_PATTERN: List<com.google.android.gms.maps.model.PatternItem> =
        CLIMB_INVERSE_DASH_PATTERN_SINGLETON
    val ROUTE_DASH_PATTERN: List<com.google.android.gms.maps.model.PatternItem> = listOf(
        com.google.android.gms.maps.model.Dash(ROUTE_DASH_LENGTH),
        com.google.android.gms.maps.model.Gap(ROUTE_GAP_LENGTH)
    )
}


/**
 * Semantic hazard/closing-speed color category for aftermarket radar vehicle pass map icons
 * (`REQ-RAD-006`, `REQ-TRK-073.5`, `ATT-8735`).
 *
 * Priority order: [CLOSE_PASS] (Brown) > [HIGH_SPEED] (Red) > [MODERATE_SPEED] (Amber) > [LOW_SPEED] (Green).
 */
enum class RadarPassColorCategory {
    LOW_SPEED,
    MODERATE_SPEED,
    HIGH_SPEED,
    CLOSE_PASS
}

/**
 * Lightweight immutable metadata attached to a radar vehicle pass [LocationMarker] for zoom-scaled,
 * viewport-culled, road-rotated top-down car/truck icon rendering (`REQ-RAD-006`, `ATT-8735`, `ATT-9812`).
 */
@Immutable
data class RadarPassMarkerData(
    val passIndex: Int = 0,
    val colorCategory: RadarPassColorCategory,
    val isLargeVehicle: Boolean = false,
    val approachSpeedMps: Double = 0.0,
    val passingDistanceM: Double? = null,
    val bearingDeg: Float = 0f
)

/**
 * Compose-stable geographic viewport bounding box used for viewport culling of high-density
 * map layers such as 1,000+ radar pass markers without breaking Compose Strong Skipping (`ATT-8735`).
 */
@Immutable
data class MapViewportBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    val latSpan: Double
        get() = (north - south).coerceAtLeast(0.0)

    val lngSpan: Double
        get() = if (west <= east) (east - west) else (FULL_WORLD_LONGITUDE_DEG - (west - east))

    fun contains(point: LatLng): Boolean {
        if (point.latitude < south || point.latitude > north) return false
        return if (west <= east) {
            point.longitude >= west && point.longitude <= east
        } else {
            point.longitude >= west || point.longitude <= east
        }
    }

    fun containsBounds(other: MapViewportBounds): Boolean {
        if (other.south < south || other.north > north) return false
        return if (west <= east) {
            (west <= MIN_WORLD_LONGITUDE && east >= MAX_WORLD_LONGITUDE) ||
                (other.west <= other.east && other.west >= west && other.east <= east)
        } else {
            if (other.west > other.east) {
                other.west >= west && other.east <= east
            } else {
                (other.west >= west && other.east >= west) ||
                    (other.west <= east && other.east <= east)
            }
        }
    }

    fun expandBy(marginFraction: Double): MapViewportBounds {
        val factor = marginFraction.coerceAtLeast(0.0)
        val dLat = latSpan * factor
        val dLng = lngSpan * factor
        val expandedSouth = (south - dLat).coerceAtLeast(-MAX_WORLD_LATITUDE_DEG)
        val expandedNorth = (north + dLat).coerceAtMost(MAX_WORLD_LATITUDE_DEG)
        if (lngSpan + 2.0 * dLng >= FULL_WORLD_LONGITUDE_DEG) {
            return MapViewportBounds(expandedSouth, MIN_WORLD_LONGITUDE, expandedNorth, MAX_WORLD_LONGITUDE)
        }
        val rawWest = west - dLng
        val rawEast = east + dLng
        val expandedWest = if (rawWest < MIN_WORLD_LONGITUDE) rawWest + FULL_WORLD_LONGITUDE_DEG else rawWest
        val expandedEast = if (rawEast > MAX_WORLD_LONGITUDE) rawEast - FULL_WORLD_LONGITUDE_DEG else rawEast
        return MapViewportBounds(expandedSouth, expandedWest, expandedNorth, expandedEast)
    }

    /**
     * Returns `true` if this viewport intersects the given geographic bounding box, handling both
     * standard and antimeridian-crossing (`west > east`) bounds (`REQ-STB-028.2`, `ATT-9827`).
     */
    fun intersects(
        otherSouth: Double,
        otherWest: Double,
        otherNorth: Double,
        otherEast: Double
    ): Boolean = when {
        !areFiniteBounds(otherSouth, otherWest, otherNorth, otherEast) -> true
        otherNorth < south || otherSouth > north -> false
        else -> longitudesIntersect(west, east, otherWest, otherEast)
    }

    fun intersects(other: MapViewportBounds): Boolean =
        intersects(other.south, other.west, other.north, other.east)
}

internal const val NULL_ISLAND_EPSILON = 1e-5
private const val MIN_WORLD_LONGITUDE = -180.0
private const val MAX_WORLD_LONGITUDE = 180.0

private fun areFiniteBounds(south: Double, west: Double, north: Double, east: Double): Boolean =
    south.isFinite() && west.isFinite() && north.isFinite() && east.isFinite()

private fun longitudesIntersect(
    westA: Double,
    eastA: Double,
    westB: Double,
    eastB: Double
): Boolean {
    val spansWorldA = westA <= MIN_WORLD_LONGITUDE && eastA >= MAX_WORLD_LONGITUDE
    val spansWorldB = westB <= MIN_WORLD_LONGITUDE && eastB >= MAX_WORLD_LONGITUDE
    val crossesA = westA > eastA
    val crossesB = westB > eastB
    return when {
        spansWorldA || spansWorldB -> true
        !crossesA && !crossesB -> eastB >= westA && westB <= eastA
        crossesA && crossesB -> true
        crossesA -> eastB >= westA || westB <= eastA
        else -> eastA >= westB || westA <= eastB
    }
}

internal fun isNullIslandCoordinate(lat: Double, lng: Double): Boolean =
    kotlin.math.abs(lat) < NULL_ISLAND_EPSILON && kotlin.math.abs(lng) < NULL_ISLAND_EPSILON

private fun buildValidStoredBounds(
    south: Double?,
    west: Double?,
    north: Double?,
    east: Double?
): MapViewportBounds? =
    if (south != null && north != null) {
        buildValidStoredBoundsWithLat(south, west, north, east)
    } else {
        null
    }

private fun buildValidStoredBoundsWithLat(
    south: Double,
    west: Double?,
    north: Double,
    east: Double?
): MapViewportBounds? =
    if (west != null && east != null && isValidBoundPair(south, west, north, east)) {
        MapViewportBounds(south = south, west = west, north = north, east = east)
    } else {
        null
    }

private fun isValidBoundPair(south: Double, west: Double, north: Double, east: Double): Boolean {
    val validOrder = areFiniteBounds(south, west, north, east) && south <= north
    return validOrder && !isNullIslandCoordinate(south, west) && !isNullIslandCoordinate(north, east)
}

/**
 * Resolves validated geographic bounds for viewport culling (`REQ-STB-028.2`, `ATT-5479`).
 * Uses O(1) precomputed `minLat..maxLng` when finite, ordered (`minLat <= maxLat`), and free of
 * Null-Island `(0.0, 0.0)` sentinels; otherwise falls back to scanning [MappablePath.latLngs].
 */
internal fun MappablePath.resolveViewportBounds(): MapViewportBounds? =
    buildValidStoredBounds(minLat, minLng, maxLat, maxLng) ?: computeViewportBoundsFromPoints(latLngs)

/**
 * Computes axis-aligned bounds from a polyline vertex list, skipping non-finite and Null-Island
 * `(0.0, 0.0)` coordinates (`REQ-STB-028.2`, `ATT-5479`).
 */
internal fun computeViewportBoundsFromPoints(points: List<LatLng>): MapViewportBounds? {
    var south = Double.POSITIVE_INFINITY
    var west = Double.POSITIVE_INFINITY
    var north = Double.NEGATIVE_INFINITY
    var east = Double.NEGATIVE_INFINITY
    var hasValidPoint = false
    for (pt in points) {
        val lat = pt.latitude
        val lng = pt.longitude
        if (!lat.isFinite() || !lng.isFinite() || isNullIslandCoordinate(lat, lng)) continue
        if (lat < south) south = lat
        if (lat > north) north = lat
        if (lng < west) west = lng
        if (lng > east) east = lng
        hasValidPoint = true
    }
    return if (hasValidPoint) MapViewportBounds(south, west, north, east) else null
}

/**
 * Converts a Google Maps [LatLngBounds] to a Compose-stable [MapViewportBounds].
 */
fun LatLngBounds.toMapViewportBounds(): MapViewportBounds = MapViewportBounds(
    south = southwest.latitude,
    west = southwest.longitude,
    north = northeast.latitude,
    east = northeast.longitude
)

data class LocationMarker(
    val position: LatLng,
    @DrawableRes val iconResId: Int,
    val title: String? = null,
    val rotation: Float = 0f,
    val flat: Boolean = false,
    val anchor: Offset = Offset(CENTER_MARKER_ANCHOR, CENTER_MARKER_ANCHOR),
    val iconDescriptor: BitmapDescriptor? = null,
    val draggable: Boolean = false,
    val onDragEnd: (LatLng) -> Unit = {},
    val alpha: Float = 1.0f,
    val onClick: () -> Boolean = { false },
    val radarPass: RadarPassMarkerData? = null,
    val isPhotoPin: Boolean = false
)

/**
 * Compatibility typealias pointing to canonical [com.atrainingtracker.trainingtracker.geo.PathPoint]
 * (REQ-UI-201, REQ-GEO-004.2 / ATT-10231).
 */
typealias PathPoint = com.atrainingtracker.trainingtracker.geo.PathPoint

/**
 * Individual telemetry charts eligible for persisted per-chart visibility toggles inside the
 * Workout Details `CHARTS` section (`REQ-PER-044.4`, `ATT-9355`, `REQ-REV-025`, `ATT-9969`). Stored in
 * DataStore as a negative-set (`hidden_telemetry_charts`) keyed by enum `.name`, keeping all charts
 * visible by default on upgrade and preserving backwards-compatibility across ordering refinements.
 */
enum class TelemetryChartKind {
    SPEED_PACE,
    SLOPE,
    CADENCE,
    POWER,
    PEDAL_POWER_BALANCE,
    HEART_RATE,
    W_PRIME_BAL,
    HRV_DFA_A1,
    HRV_RMSSD,
    VERTICAL_OSCILLATION,
    GROUND_CONTACT_TIME,
    STEP_LENGTH,
    VERTICAL_RATIO,
    GROUND_CONTACT_BALANCE,
    TEMPERATURE
}

/**
 * Single telemetry sample for a named per-device source stream (REQ-PER-042.1).
 */
data class TelemetrySourcePoint(
    val distance: Double,
    val timeSec: Long,
    val value: Double
)

/**
 * Named per-device telemetry overlay stream with pre-decimation session mean (REQ-PER-042.1).
 */
data class TelemetrySourceSeries(
    val metricType: TelemetryMetricType,
    val sourceName: String,
    val columnName: String,
    val points: List<TelemetrySourcePoint>,
    val meanValue: Double
)

/**
 * Base interface for anything that can be drawn as a path on the map.
 */
@Stable
interface MappablePath {
    val id: Long
    val bSportType: BSportType
    val path: List<PathPoint>
    val latLngs: List<LatLng>
    val minLat: Double? get() = null
    val minLng: Double? get() = null
    val maxLat: Double? get() = null
    val maxLng: Double? get() = null
    val color: Color
    val width: Float
    val zIndex: Float
    val overlayZIndex: Float?
    val overlayColor: Color? get() = null
    val overlayWidth: Float? get() = null
    val pattern: List<com.google.android.gms.maps.model.PatternItem>?
    val onClick: ((Long) -> Unit)?
}

/**
 * Encapsulates a single track polyline with its metadata.
 */
@Immutable
data class MapTrack(
    override val id: Long,
    val type: TrackType,
    override val bSportType: BSportType,
    override val path: List<PathPoint>,
    override val minLat: Double? = null,
    override val minLng: Double? = null,
    override val maxLat: Double? = null,
    override val maxLng: Double? = null,
    val isVisible: Boolean = true,
    override val onClick: ((Long) -> Unit)? = null,
    override val latLngs: List<LatLng> = path.map { it.latLng }
) : MappablePath
{
    override val zIndex: Float get() = MapVisualization.TRACK_BASE_Z_INDEX + type.zIndex
    override val color: Color
        get() = if (type == TrackType.BEST) type.color else type.color.copy(alpha = TRACK_SECONDARY_ALPHA)
    override val width: Float
        get() = if (type == TrackType.BEST) {
            MapVisualization.TRACK_WIDTH
        } else {
            MapVisualization.TRACK_WIDTH * TRACK_SECONDARY_WIDTH_SCALE
        }
    
    override val overlayZIndex: Float get() = MapVisualization.TRACK_OVERLAY_Z_INDEX + type.zIndex
    override val pattern: List<com.google.android.gms.maps.model.PatternItem>?
        get() = if (type == TrackType.BEST) {
            MapVisualization.TRACK_BEST_PATTERN
        } else null
}

@Immutable
data class MapSegment(
    val stravaId: Long,
    val name: String,
    override val bSportType: BSportType,
    override val path: List<PathPoint>,
    override val minLat: Double? = null,
    override val minLng: Double? = null,
    override val maxLat: Double? = null,
    override val maxLng: Double? = null,
    val showStartAndFinishText: Boolean = true,
    val isDashed: Boolean = true,
    override val onClick: ((Long) -> Unit)? = null,
    override val latLngs: List<LatLng> = path.map { it.latLng }
) : MappablePath {
    override val id: Long get() = stravaId
    override val color: Color get() = TTColor.StravaOrange
    override val width: Float get() = MapVisualization.SEGMENT_WIDTH
    override val zIndex: Float
        get() = if (isDashed) MapVisualization.SEGMENT_BASE_Z_INDEX else MapVisualization.SEGMENT_Z_INDEX
    override val overlayZIndex: Float?
        get() = if (isDashed) MapVisualization.SEGMENT_Z_INDEX else null
    override val pattern: List<com.google.android.gms.maps.model.PatternItem>?
        get() = if (isDashed) {
            MapVisualization.SEGMENT_DASH_PATTERN
        } else null
}

@Immutable
data class MapRoute(
    override val id: Long,
    val name: String,
    val isSelected: Boolean,
    override val bSportType: BSportType,
    override val path: List<PathPoint>,
    override val minLat: Double? = null,
    override val minLng: Double? = null,
    override val maxLat: Double? = null,
    override val maxLng: Double? = null,
    val isActiveNavigation: Boolean = false,
    val waypoints: List<RouteWaypoint> = emptyList(),
    val climbs: List<Climb> = emptyList(),
    override val onClick: ((Long) -> Unit)? = null,
    override val latLngs: List<LatLng> = path.map { it.latLng }
) : MappablePath {
    override val color: Color get() = when {
        isActiveNavigation -> TTColor.RouteActiveNavigation
        isSelected -> TTColor.RouteSelected
        else -> TTColor.RouteUnselected
    }
    override val width: Float get() = when {
        isActiveNavigation -> MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH
        isSelected -> MapVisualization.ROUTE_WIDTH
        else -> MapVisualization.ROUTE_UNSELECTED_WIDTH
    }
    override val zIndex: Float get() = when {
        isActiveNavigation -> MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX
        isSelected -> MapVisualization.ROUTE_BASE_Z_INDEX
        else -> MapVisualization.ROUTE_UNSELECTED_Z_INDEX
    }

    override val overlayZIndex: Float get() = if (isActiveNavigation) {
        MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX
    } else {
        MapVisualization.ROUTE_OVERLAY_Z_INDEX
    }
    override val overlayColor: Color get() = if (isActiveNavigation) {
        TTColor.RouteActiveNavigationOverlay
    } else {
        color
    }
    override val overlayWidth: Float get() = if (isActiveNavigation) {
        MapVisualization.ROUTE_ACTIVE_OVERLAY_WIDTH
    } else {
        width
    }
    override val pattern: List<com.google.android.gms.maps.model.PatternItem>?
        get() = if (isActiveNavigation) {
            null
        } else {
            MapVisualization.ROUTE_DASH_PATTERN
        }
}

/**
 * Encapsulates a recurring favorite route cluster (Lieblingsstrecke) polyline with its metadata.
 * Implements [MappablePath] with referential latLngs memoization (REQ-UI-322, REQ-MAP-051).
 */
@Immutable
data class MapCluster(
    override val id: Long,
    val name: String,
    override val bSportType: BSportType,
    val hitCount: Int,
    val refDistance: Double,
    val stats: WorkoutClusterStats? = null,
    override val path: List<PathPoint> = emptyList(),
    override val minLat: Double? = null,
    override val minLng: Double? = null,
    override val maxLat: Double? = null,
    override val maxLng: Double? = null,
    override val onClick: ((Long) -> Unit)? = null,
    override val latLngs: List<LatLng> = emptyList()
) : MappablePath {
    override val color: Color get() = TTColor.Cluster
    override val width: Float get() = MapVisualization.CLUSTER_WIDTH
    override val zIndex: Float get() = MapVisualization.CLUSTER_Z_INDEX
    override val overlayZIndex: Float? get() = null
    override val pattern: List<com.google.android.gms.maps.model.PatternItem>? get() = null
}

internal object ClusterLatLngCache {
    internal const val MAX_ENTRIES = 128

    private val cache = object : LinkedHashMap<String, List<LatLng>>(
        CLUSTER_CACHE_INITIAL_CAPACITY,
        CLUSTER_CACHE_LOAD_FACTOR,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<LatLng>>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun getOrPut(key: String, decoder: (String) -> List<LatLng>): List<LatLng> {
        cache[key]?.let { return it }
        val decoded = decoder(key)
        if (decoded.isNotEmpty()) {
            cache[key] = decoded
        }
        return decoded
    }

    @Synchronized
    fun clear() {
        cache.clear()
    }

    @androidx.annotation.VisibleForTesting
    @Synchronized
    fun size(): Int = cache.size
}

internal fun clearClusterLatLngCache() {
    ClusterLatLngCache.clear()
}

/**
 * Extension function to convert a [WorkoutCluster] into a Map-ready Cluster ([MapCluster]).
 * Decodes the representative polyline (authoritative routePolyline or first previewPath)
 * with referential coordinate memoization per REQ-MAP-051.2 and bounded LRU eviction (REQ-STB-053.3).
 */
fun WorkoutCluster.toMapCluster(
    cache: java.util.concurrent.ConcurrentMap<String, List<LatLng>>? = null,
    stats: WorkoutClusterStats? = null
): MapCluster? {
    val repPolyline = this.routePolyline?.takeIf { it.isNotEmpty() } ?: this.previewPaths.firstOrNull() ?: return null
    val decodeSafe: (String) -> List<LatLng> = { poly ->
        runCatching { PolyUtil.decode(poly) }.getOrDefault(emptyList())
    }
    val latLngList = if (cache != null) {
        cache.computeIfAbsent(repPolyline, decodeSafe)
    } else {
        ClusterLatLngCache.getOrPut(repPolyline, decodeSafe)
    }
    return if (latLngList.isEmpty()) null else MapCluster(
        id = this.id,
        name = this.name,
        bSportType = this.bSportType,
        hitCount = this.hitCount,
        refDistance = this.refDistance,
        stats = stats,
        minLat = this.minLat,
        minLng = this.minLng,
        maxLat = this.maxLat,
        maxLng = this.maxLng,
        latLngs = latLngList
    )
}
/**
 * Extension function to convert a Database Route (RouteWithPath)
 * into a Map-ready Route (MapRoute).
 */
fun RouteWithPath.toMapRoute(isActiveNavigation: Boolean = false): MapRoute {
    return MapRoute(
        id = this.summary.id,
        name = this.summary.name,
        isSelected = this.summary.isSelected,
        path = this.path,
        bSportType = this.summary.bSportType,
        minLat = this.summary.minLat,
        minLng = this.summary.minLng,
        maxLat = this.summary.maxLat,
        maxLng = this.summary.maxLng,
        isActiveNavigation = isActiveNavigation,
        waypoints = this.waypoints,
        climbs = this.climbs,
        latLngs = this.latLngs
    )
}

/**
 * Extension function to convert a Database Segment (SegmentWithPath)
 * into a Map-ready Segment (MapSegment).
 */
fun SegmentWithPath.toMapSegment(
    showStartAndFinishText: Boolean = true,
    isDashed: Boolean = true
): MapSegment {
    return MapSegment(
        stravaId = this.summary.stravaId,
        name = this.summary.name,
        bSportType = this.summary.bSportType,
        path = this.path,
        minLat = this.summary.minLat,
        minLng = this.summary.minLng,
        maxLat = this.summary.maxLat,
        maxLng = this.summary.maxLng,
        showStartAndFinishText = showStartAndFinishText,
        isDashed = isDashed,
        latLngs = this.latLngs
    )
}

enum class MapZoomFocus {
    TRACK_AND_MARKERS,
    LOCAL_SEGMENTS,
    LOCAL_ROUTES,
    FOLLOW_ME,
    FIT_PRIMARY,
    EXPLICIT_BOUNDS
}

/**
 * Extension function to convert [WorkoutData] into a Map-ready Track.
 * Decodes the polyline and associated delta-encoded altitude and distance streams
 * to produce full-fidelity [PathPoint] samples.
 */
fun WorkoutData.toMapTrack(): MapTrack {
    if (this.mapPolyline.isEmpty()) {
        return MapTrack(
            id = this.id,
            type = TrackType.BEST,
            bSportType = this.bSportType,
            path = emptyList(),
            minLat = this.minLat,
            minLng = this.minLng,
            maxLat = this.maxLat,
            maxLng = this.maxLng
        )
    }

    val decoded = runCatching { PolyUtil.decode(this.mapPolyline) }.getOrDefault(emptyList())
    val alts = if (this.encodedAltitudes.isNotEmpty()) {
        runCatching { NumericalEncodingUtils.decodeDoubles(this.encodedAltitudes) }.getOrDefault(emptyList())
    } else {
        emptyList()
    }
    val dists = if (this.encodedDistances.isNotEmpty()) {
        runCatching { NumericalEncodingUtils.decodeDoubles(this.encodedDistances) }.getOrDefault(emptyList())
    } else {
        emptyList()
    }

    val pathPoints = decoded.mapIndexed { index, latLng ->
        PathPoint(
            distance = dists.getOrElse(index) { 0.0 },
            latLng = latLng,
            altitude = alts.getOrNull(index)
        )
    }

    return MapTrack(
        id = this.id,
        type = TrackType.BEST,
        bSportType = this.bSportType,
        path = pathPoints,
        minLat = this.minLat,
        minLng = this.minLng,
        maxLat = this.maxLat,
        maxLng = this.maxLng
    )
}
