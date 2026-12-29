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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure zoom-scaling, color-priority, viewport-culling, road-heading rotation, cockpit-aligned
 * top-down vehicle rendering, and bounded `O(1)` [BitmapDescriptor] caching for aftermarket radar
 * vehicle pass map icons (`REQ-RAD-006`, `REQ-TRK-073.5`, `ATT-8735`, `ATT-9812`).
 */

/**
 * Minimum Google Maps zoom level at which radar car/truck pass icons are displayed.
 * Below this zoom threshold, overview routes with 1,000+ passes stay completely uncluttered
 * (`0` radar markers emitted).
 */
const val RADAR_MARKER_MIN_VISIBLE_ZOOM = 14.5f

/** Default fallback zoom when [MarkerLayer] is invoked without an explicit camera zoom. */
const val RADAR_MARKER_DEFAULT_ZOOM = 16.0f

/** Relative closing speed threshold for Amber/Orange moderate closing speed (`25.2 km/h`). */
const val RADAR_MODERATE_CLOSING_SPEED_MPS = 7.0

/** Relative closing speed threshold for Red high closing speed (`54.0 km/h`, matching `FAST_APPROACHING`). */
const val RADAR_HIGH_CLOSING_SPEED_MPS = 15.0

/**
 * Quantized top-down car icon heights (in dp) per discrete visible zoom bucket (`ATT-9812`, ~2x
 * larger than `ATT-8735` for comfortable real-map legibility and tap ergonomics):
 * - Bucket 0 (`14.5..15.5`): `16 dp`
 * - Bucket 1 (`15.5..16.5`): `20 dp`
 * - Bucket 2 (`16.5..17.5`): `24 dp`
 * - Bucket 3 (`17.5..18.5`): `30 dp`
 * - Bucket 4 (`>= 18.5`): `36 dp`
 */
val RADAR_ZOOM_BUCKET_SIZES_DP: IntArray = intArrayOf(16, 20, 24, 30, 36)

/** Total number of quantized visible zoom buckets (`5` -> max `20` car bitmaps / `40` car+truck bitmaps). */
val RADAR_ZOOM_BUCKET_COUNT: Int = RADAR_ZOOM_BUCKET_SIZES_DP.size

/** Viewport expansion fraction on each side to eliminate edge pop-in during panning. */
const val RADAR_VIEWPORT_CULL_MARGIN_FRACTION = 0.25

/**
 * Defensive upper bound when `visibleBounds == null` transiently before map layout completes,
 * preventing 1,000+ unculled `Marker` composables from flooding Google Maps on Frame 0.
 */
const val MAX_UNCULLED_RADAR_MARKERS = 200

private const val FULL_CIRCLE_DEG = 360f
private const val Z_INDEX_LOW_SPEED = 60f
private const val Z_INDEX_MODERATE_SPEED = 61f
private const val Z_INDEX_HIGH_SPEED = 62f
private const val Z_INDEX_CLOSE_PASS = 63f
private const val VIEWPORT_SPAN_OVERSIZE_RATIO = 2.5
private const val INITIAL_CULLED_CAPACITY = 64

// Proportional top-down dimensions aligned with cockpit RadarTopDownVehicleMarker (52x84 car, 60x114 truck)
private const val CAR_WIDTH_TO_HEIGHT_RATIO = 0.64f
private const val TRUCK_LENGTH_TO_CAR_RATIO = 1.30f
private const val TRUCK_WIDTH_TO_CAR_RATIO = 0.70f
private const val MIN_ICON_WIDTH_DP = 10
private const val MIN_ICON_HEIGHT_DP = 14
private const val MIN_BITMAP_WIDTH_PX = 12
private const val MIN_BITMAP_HEIGHT_PX = 16

// Bearing & local track tangent constants
private const val METERS_PER_DEGREE_LAT = 111_320.0
private const val MIN_BEARING_CHORD_METERS = 1.0
private const val MIN_DISTINCT_POINT_METERS = 0.5
private const val STABLE_TANGENT_DISTANCE_METERS = 5.0
private const val MAX_RECENT_GPS_WINDOW = 12
private const val MAX_LOOKAHEAD_SAMPLES = 12

// Top-down dual-contrast rim & vehicle anatomy proportions (front pointing UP / 0 deg North)
private const val DARK_OUTLINE_WIDTH_FRACTION = 0.14f
private const val MIN_DARK_OUTLINE_PX = 2.4f
private const val WHITE_HALO_WIDTH_FRACTION = 0.075f
private const val MIN_WHITE_HALO_PX = 1.3f

private const val CAR_BODY_LEFT = 0.17f
private const val CAR_BODY_RIGHT = 0.83f
private const val CAR_BODY_TOP = 0.065f
private const val CAR_BODY_BOTTOM = 0.935f
private const val CAR_CORNER_RADIUS_FRACTION = 0.28f
private const val CAR_FRONT_TIRE_START = 0.18f
private const val CAR_FRONT_TIRE_END = 0.33f
private const val CAR_REAR_TIRE_START = 0.67f
private const val CAR_REAR_TIRE_END = 0.82f
private const val CAR_MIRROR_TOP = 0.30f
private const val CAR_HOOD_INSET = 0.20f
private const val CAR_HOOD_TOP = 0.115f
private const val CAR_HOOD_BOTTOM = 0.225f
private const val CAR_HOOD_CORNER = 0.12f
private const val CAR_WINDSHIELD_TOP_INSET = 0.12f
private const val CAR_WINDSHIELD_BOTTOM_INSET = 0.20f
private const val CAR_WINDSHIELD_TOP = 0.25f
private const val CAR_WINDSHIELD_BOTTOM = 0.42f
private const val CAR_SIDE_WIN_INSET = 0.10f
private const val CAR_SIDE_WIN_WIDTH = 0.09f
private const val CAR_SIDE_WIN_TOP = 0.44f
private const val CAR_SIDE_WIN_BOTTOM = 0.66f
private const val CAR_SIDE_WIN_CORNER = 0.4f
private const val CAR_ROOF_INSET = 0.22f
private const val CAR_ROOF_TOP = 0.44f
private const val CAR_ROOF_BOTTOM = 0.66f
private const val CAR_ROOF_CORNER = 0.10f
private const val CAR_REAR_WIN_TOP_INSET = 0.21f
private const val CAR_REAR_WIN_BOTTOM_INSET = 0.15f
private const val CAR_REAR_WIN_TOP = 0.68f
private const val CAR_REAR_WIN_BOTTOM = 0.79f
private const val CAR_HEADLIGHT_Y = 0.088f
private const val CAR_TAILLIGHT_Y = 0.875f
private const val CAR_LAMP_HEIGHT = 0.038f

private const val TRUCK_TRAILER_LEFT = 0.15f
private const val TRUCK_TRAILER_RIGHT = 0.85f
private const val TRUCK_CAB_INSET_FRACTION = 0.06f
private const val TRUCK_CAB_TOP = 0.055f
private const val TRUCK_CAB_BOTTOM = 0.275f
private const val TRUCK_CAB_CORNER = 0.20f
private const val TRUCK_CAB_TIRE_START = 0.095f
private const val TRUCK_CAB_TIRE_END = 0.195f
private const val TRUCK_MIRROR_TOP = 0.11f
private const val TRUCK_REAR_TIRE_1_START = 0.68f
private const val TRUCK_REAR_TIRE_1_END = 0.775f
private const val TRUCK_REAR_TIRE_2_START = 0.80f
private const val TRUCK_REAR_TIRE_2_END = 0.895f
private const val TRUCK_HITCH_INSET = 0.24f
private const val TRUCK_HITCH_TOP = 0.245f
private const val TRUCK_HITCH_BOTTOM = 0.33f
private const val TRUCK_WINDSHIELD_TOP_INSET = 0.11f
private const val TRUCK_WINDSHIELD_BOTTOM_INSET = 0.16f
private const val TRUCK_WINDSHIELD_TOP = 0.105f
private const val TRUCK_WINDSHIELD_BOTTOM = 0.185f
private const val TRUCK_CAB_ROOF_INSET = 0.16f
private const val TRUCK_CAB_ROOF_TOP = 0.198f
private const val TRUCK_CAB_ROOF_BOTTOM = 0.255f
private const val TRUCK_CAB_ROOF_CORNER = 0.08f
private const val TRUCK_TRAILER_TOP = 0.315f
private const val TRUCK_TRAILER_BOTTOM = 0.945f
private const val TRUCK_TRAILER_CORNER = 0.10f
private const val TRUCK_CARGO_PANEL_INSET = 0.10f
private const val TRUCK_CARGO_PANEL_TOP = 0.05f
private const val TRUCK_CARGO_PANEL_BOTTOM = 0.90f
private const val TRUCK_CARGO_PANEL_CORNER = 0.05f
private const val TRUCK_RIB_INSET = 0.09f
private const val TRUCK_RIB_STROKE_FRACTION = 0.032f
private const val MIN_TRUCK_RIB_STROKE_PX = 1.0f
private const val TRUCK_HEADLIGHT_Y = 0.070f
private const val TRUCK_TAILLIGHT_Y = 0.898f
private const val TRUCK_LAMP_HEIGHT = 0.028f

private const val TIRE_WIDTH_FRACTION = 0.105f
private const val TIRE_CORNER_FRACTION = 0.38f
private const val TIRE_LEFT_OUTSET = 0.55f
private const val TIRE_RIGHT_OUTSET = 0.45f
private const val MIRROR_WIDTH_FRACTION = 0.105f
private const val MIRROR_HEIGHT_FRACTION = 0.042f
private const val MIRROR_CORNER_FRACTION = 0.45f
private const val MIRROR_LEFT_OUTSET = 0.72f
private const val MIRROR_RIGHT_OUTSET = 0.28f
private const val LAMP_WIDTH_FRACTION = 0.22f
private const val LAMP_INSET_FRACTION = 0.11f
private const val LAMP_CORNER_FRACTION = 0.5f
private const val TAILLIGHT_BEZEL_FRACTION = 0.024f
private const val MIN_TAILLIGHT_BEZEL_PX = 0.8f

private val TRUCK_RIB_FRACTIONS = floatArrayOf(0.22f, 0.42f, 0.62f, 0.80f)

/**
 * Width and height (in dp) for a rendered top-down radar pass map marker bitmap.
 */
data class RadarPassIconDimensionsDp(
    val widthDp: Int,
    val heightDp: Int
)

/**
 * Resolves the authoritative [RadarPassColorCategory] in strict hazard priority order (`REQ-RAD-006`):
 * 1. [RadarPassColorCategory.CLOSE_PASS] (Brown): `passingDistanceM != null && passingDistanceM < closePassThresholdM`
 * 2. [RadarPassColorCategory.HIGH_SPEED] (Red): relative closing speed `>= 15.0 m/s` (`54 km/h`)
 * 3. [RadarPassColorCategory.MODERATE_SPEED] (Amber/Orange): relative closing speed `>= 7.0 m/s` and `< 15.0 m/s`
 * 4. [RadarPassColorCategory.LOW_SPEED] (Green): relative closing speed `< 7.0 m/s` (or null)
 */
fun resolveRadarPassColorCategory(
    approachSpeedMps: Double?,
    passingDistanceM: Double?,
    closePassThresholdM: Float
): RadarPassColorCategory {
    if (passingDistanceM != null && passingDistanceM < closePassThresholdM.toDouble()) {
        return RadarPassColorCategory.CLOSE_PASS
    }
    val speed = approachSpeedMps ?: 0.0
    return when {
        speed >= RADAR_HIGH_CLOSING_SPEED_MPS -> RadarPassColorCategory.HIGH_SPEED
        speed >= RADAR_MODERATE_CLOSING_SPEED_MPS -> RadarPassColorCategory.MODERATE_SPEED
        else -> RadarPassColorCategory.LOW_SPEED
    }
}

/**
 * Resolves the centralized [TTColor] token for [category] (`ThemeColorCentralizationAuditTest`).
 */
fun resolveRadarPassColor(category: RadarPassColorCategory): Color = when (category) {
    RadarPassColorCategory.CLOSE_PASS -> TTColor.RadarClosePassBrown
    RadarPassColorCategory.HIGH_SPEED -> TTColor.RadarThreatRed
    RadarPassColorCategory.MODERATE_SPEED -> TTColor.RadarThreatAmber
    RadarPassColorCategory.LOW_SPEED -> TTColor.RadarClearGreen
}

/**
 * Resolves z-index so higher-urgency radar passes (Brown close passes, Red fast approaches)
 * always render cleanly above lower-urgency passes and above the route polyline (`zIndex <= 52f`).
 */
fun resolveRadarPassZIndex(category: RadarPassColorCategory): Float = when (category) {
    RadarPassColorCategory.LOW_SPEED -> Z_INDEX_LOW_SPEED
    RadarPassColorCategory.MODERATE_SPEED -> Z_INDEX_MODERATE_SPEED
    RadarPassColorCategory.HIGH_SPEED -> Z_INDEX_HIGH_SPEED
    RadarPassColorCategory.CLOSE_PASS -> Z_INDEX_CLOSE_PASS
}

/**
 * Maps [currentZoom] to a quantized zoom bucket index in `0 until RADAR_ZOOM_BUCKET_COUNT`,
 * or `null` when zoomed out below [RADAR_MARKER_MIN_VISIBLE_ZOOM] (hiding all radar icons).
 */
fun resolveRadarPassZoomBucket(currentZoom: Float): Int? {
    if (!currentZoom.isFinite() || currentZoom < RADAR_MARKER_MIN_VISIBLE_ZOOM) return null
    val bucket = floor((currentZoom - RADAR_MARKER_MIN_VISIBLE_ZOOM).toDouble()).toInt()
    return bucket.coerceIn(0, RADAR_ZOOM_BUCKET_COUNT - 1)
}

/**
 * Returns the target top-down car icon height in dp for a quantized [zoomBucket] (`0..4`).
 */
fun resolveRadarPassIconSizeDp(zoomBucket: Int): Int {
    val clamped = zoomBucket.coerceIn(0, RADAR_ZOOM_BUCKET_SIZES_DP.lastIndex)
    return RADAR_ZOOM_BUCKET_SIZES_DP[clamped]
}

/**
 * Resolves proportional top-down bitmap dimensions (width x height in dp) for a car or articulated
 * truck at reference [sizeDp], matching `RadarTopDownVehicleMarker` aspect ratios (`ATT-9812`).
 */
fun resolveRadarPassIconDimensionsDp(sizeDp: Int, isLargeVehicle: Boolean): RadarPassIconDimensionsDp {
    val safeSize = sizeDp.coerceAtLeast(MIN_ICON_HEIGHT_DP)
    return if (isLargeVehicle) {
        RadarPassIconDimensionsDp(
            widthDp = (safeSize * TRUCK_WIDTH_TO_CAR_RATIO).roundToInt().coerceAtLeast(MIN_ICON_WIDTH_DP),
            heightDp = (safeSize * TRUCK_LENGTH_TO_CAR_RATIO).roundToInt().coerceAtLeast(MIN_ICON_HEIGHT_DP)
        )
    } else {
        RadarPassIconDimensionsDp(
            widthDp = (safeSize * CAR_WIDTH_TO_HEIGHT_RATIO).roundToInt().coerceAtLeast(MIN_ICON_WIDTH_DP),
            heightDp = safeSize
        )
    }
}

/**
 * Normalizes a compass bearing in degrees to `[0f, 360f)`, returning `0f` for non-finite values.
 */
fun normalizeRadarPassBearingDeg(bearingDeg: Float): Float {
    if (!bearingDeg.isFinite()) return 0f
    val normalized = ((bearingDeg % FULL_CIRCLE_DEG) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
    return if (normalized == 0f || normalized >= FULL_CIRCLE_DEG) 0f else normalized
}

/**
 * Computes a deterministic local track heading in degrees clockwise from North (`[0f, 360f)`)
 * for a radar pass at [current] using optional adjacent GPS trackpoints [behind] and [ahead]
 * (`REQ-RAD-006`, `ATT-9812`).
 *
 * Prefers the centered secant chord `behind -> ahead` to suppress 1-Hz GPS jitter on curved roads,
 * falling back cleanly to `behind -> current`, `current -> ahead`, or `0f` if adjacent distinct
 * coordinates are unavailable (or coincide on a sharp U-turn).
 */
fun computeRadarPassBearingDeg(
    behind: LatLng?,
    current: LatLng,
    ahead: LatLng?
): Float {
    val rawBearing = when {
        behind != null && ahead != null && approxMetersBetween(behind, ahead) >= MIN_BEARING_CHORD_METERS ->
            calculateBearing(behind, ahead).toFloat()
        behind != null && approxMetersBetween(behind, current) >= MIN_DISTINCT_POINT_METERS ->
            calculateBearing(behind, current).toFloat()
        ahead != null && approxMetersBetween(current, ahead) >= MIN_DISTINCT_POINT_METERS ->
            calculateBearing(current, ahead).toFloat()
        else -> 0f
    }
    return normalizeRadarPassBearingDeg(rawBearing)
}

/**
 * Fast equirectangular distance approximation in meters for short GPS segments (`< 1 km`),
 * avoiding Android `Location.distanceBetween` dependencies in pure JVM tests.
 */
private fun approxMetersBetween(a: LatLng, b: LatLng): Double {
    val meanLatRad = Math.toRadians((a.latitude + b.latitude) / 2.0)
    val dLatM = (b.latitude - a.latitude) * METERS_PER_DEGREE_LAT
    val dLngM = (b.longitude - a.longitude) * METERS_PER_DEGREE_LAT * cos(meanLatRad)
    return hypot(dLatM, dLngM)
}

/**
 * Single-pass `O(1)`-memory tracker that resolves smooth road-aligned `bearingDeg` values for
 * streamed radar pass events in exact FIFO order (`REQ-RAD-006`, `ATT-9812`).
 */
internal class RadarPassBearingStreamTracker<T>(
    private val onResolved: (payload: T, bearingDeg: Float) -> Unit
) {
    private data class PendingPass<T>(
        val position: LatLng,
        val behind: LatLng?,
        val payload: T,
        var firstDistinctAhead: LatLng? = null,
        var resolvedAhead: LatLng? = null,
        var samplesSincePass: Int = 0
    )

    private val recentGps = ArrayDeque<LatLng>(MAX_RECENT_GPS_WINDOW)
    private val pendingPasses = ArrayDeque<PendingPass<T>>()

    /** Registers a valid GPS coordinate from the workout stream and resolves ready pending passes. */
    fun onGpsSample(point: LatLng) {
        for (pending in pendingPasses) {
            if (pending.resolvedAhead != null) continue
            pending.samplesSincePass++
            val dist = approxMetersBetween(pending.position, point)
            if (dist >= MIN_DISTINCT_POINT_METERS && pending.firstDistinctAhead == null) {
                pending.firstDistinctAhead = point
            }
            if (dist >= STABLE_TANGENT_DISTANCE_METERS || pending.samplesSincePass >= MAX_LOOKAHEAD_SAMPLES) {
                pending.resolvedAhead = if (dist >= MIN_DISTINCT_POINT_METERS) point else pending.firstDistinctAhead
            }
        }
        drainResolvedHead()
        appendRecentGps(point)
    }

    /** Enqueues a radar pass at [position] using the best prior GPS anchor already seen. */
    fun recordPass(position: LatLng, payload: T) {
        val behind = findBehindAnchor(position)
        pendingPasses.addLast(PendingPass(position = position, behind = behind, payload = payload))
    }

    /** Flushes any remaining tail passes at end-of-stream in exact FIFO order. */
    fun finish() {
        while (pendingPasses.isNotEmpty()) {
            val next = pendingPasses.removeFirst()
            val ahead = next.resolvedAhead ?: next.firstDistinctAhead
            val bearing = computeRadarPassBearingDeg(next.behind, next.position, ahead)
            onResolved(next.payload, bearing)
        }
    }

    private fun drainResolvedHead() {
        while (pendingPasses.isNotEmpty() && pendingPasses.first().resolvedAhead != null) {
            val ready = pendingPasses.removeFirst()
            val bearing = computeRadarPassBearingDeg(ready.behind, ready.position, ready.resolvedAhead)
            onResolved(ready.payload, bearing)
        }
    }

    private fun findBehindAnchor(position: LatLng): LatLng? {
        var nearestDistinct: LatLng? = null
        for (i in recentGps.lastIndex downTo 0) {
            val candidate = recentGps[i]
            val dist = approxMetersBetween(candidate, position)
            if (dist >= MIN_DISTINCT_POINT_METERS && nearestDistinct == null) {
                nearestDistinct = candidate
            }
            if (dist >= STABLE_TANGENT_DISTANCE_METERS) {
                return candidate
            }
        }
        return nearestDistinct
    }

    private fun appendRecentGps(point: LatLng) {
        val last = recentGps.lastOrNull()
        if (last != null && approxMetersBetween(last, point) < MIN_DISTINCT_POINT_METERS) {
            return
        }
        if (recentGps.size >= MAX_RECENT_GPS_WINDOW) {
            recentGps.removeFirst()
        }
        recentGps.addLast(point)
    }
}

/**
 * Hysteresis viewport bounds resolver (`ATT-8735`): retains [previousBuffered] across minor pans
 * while [currentVisible] remains inside the pre-expanded margin and within `2.5x` span ratio,
 * allowing Compose Strong Skipping to bypass redundant `MapContentScopeImpl.Render` passes during
 * smooth dragging while immediately tightening/updating bounds on large pans or zoom-ins.
 */
fun resolveBufferedViewportBounds(
    previousBuffered: MapViewportBounds?,
    currentVisible: MapViewportBounds?,
    marginFraction: Double = RADAR_VIEWPORT_CULL_MARGIN_FRACTION
): MapViewportBounds? = when {
    currentVisible == null -> previousBuffered
    previousBuffered == null -> currentVisible.expandBy(marginFraction)
    !previousBuffered.containsBounds(currentVisible) -> currentVisible.expandBy(marginFraction)
    previousBuffered.latSpan > currentVisible.latSpan * VIEWPORT_SPAN_OVERSIZE_RATIO ||
        previousBuffered.lngSpan > currentVisible.lngSpan * VIEWPORT_SPAN_OVERSIZE_RATIO ->
        currentVisible.expandBy(marginFraction)
    else -> previousBuffered
}

/**
 * Filters radar pass [markers] for rendering at [currentZoom] and optional [visibleBounds]:
 * - Returns `emptyList()` immediately when `currentZoom < RADAR_MARKER_MIN_VISIBLE_ZOOM` (`0` overview markers).
 * - When [visibleBounds] is provided, expands by [marginFraction] and retains strictly in-viewport passes.
 * - When [visibleBounds] is `null` (pre-layout), caps output at [MAX_UNCULLED_RADAR_MARKERS] to guarantee
 *   1,000+ pass workouts never flood Google Maps prior to projection initialization.
 */
fun cullRadarPassMarkers(
    markers: List<LocationMarker>,
    currentZoom: Float,
    visibleBounds: MapViewportBounds?,
    marginFraction: Double = RADAR_VIEWPORT_CULL_MARGIN_FRACTION
): List<LocationMarker> = when {
    markers.isEmpty() || resolveRadarPassZoomBucket(currentZoom) == null -> emptyList()
    visibleBounds == null -> if (markers.size <= MAX_UNCULLED_RADAR_MARKERS) markers else emptyList()
    else -> {
        val expanded = visibleBounds.expandBy(marginFraction)
        val result = ArrayList<LocationMarker>(minOf(markers.size, INITIAL_CULLED_CAPACITY))
        for (marker in markers) {
            if (expanded.contains(marker.position)) {
                result.add(marker)
            }
        }
        result
    }
}

/**
 * Renders a crisp, cockpit-aligned top-down overhead car (sedan) or articulated truck [Bitmap]
 * facing UP (`0 deg` North) with dual-contrast outer dark scrim + opaque white halo for Light,
 * Dark, and AMOLED map tiles (`REQ-RAD-006`, `ATT-8735`, `ATT-9812`).
 *
 * Rotation along the local road/track heading is performed on the GPU by Google Maps via
 * `Marker(flat = true, rotation = bearingDeg, anchor = Offset(0.5f, 0.5f))`, preserving the
 * strictly bounded `O(1)` [RadarPassMarkerIconCache] (`<= 40` total bitmaps).
 */
fun renderRadarPassMarkerBitmap(
    context: Context,
    colorCategory: RadarPassColorCategory,
    isLargeVehicle: Boolean,
    sizeDp: Int
): Bitmap {
    val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
    val dimsDp = resolveRadarPassIconDimensionsDp(sizeDp, isLargeVehicle)
    val widthPx = (dimsDp.widthDp * density).roundToInt().coerceAtLeast(MIN_BITMAP_WIDTH_PX)
    val heightPx = (dimsDp.heightDp * density).roundToInt().coerceAtLeast(MIN_BITMAP_HEIGHT_PX)
    val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val bodyColorArgb = resolveRadarPassColor(colorCategory).toArgb()

    if (isLargeVehicle) {
        drawTopDownTruckOnCanvas(canvas, widthPx.toFloat(), heightPx.toFloat(), bodyColorArgb)
    } else {
        drawTopDownCarOnCanvas(canvas, widthPx.toFloat(), heightPx.toFloat(), bodyColorArgb)
    }
    return bitmap
}

private fun drawTopDownCarOnCanvas(
    canvas: Canvas,
    w: Float,
    h: Float,
    bodyColorArgb: Int
) {
    val bodyLeft = w * CAR_BODY_LEFT
    val bodyRight = w * CAR_BODY_RIGHT
    val bodyWidth = bodyRight - bodyLeft
    val bodyRect = RectF(bodyLeft, h * CAR_BODY_TOP, bodyRight, h * CAR_BODY_BOTTOM)

    drawTopDownTirePair(canvas, w, h, bodyLeft, bodyRight, CAR_FRONT_TIRE_START, CAR_FRONT_TIRE_END)
    drawTopDownTirePair(canvas, w, h, bodyLeft, bodyRight, CAR_REAR_TIRE_START, CAR_REAR_TIRE_END)
    drawTopDownMirrors(canvas, w, h, bodyLeft, bodyRight, CAR_MIRROR_TOP)
    drawDualRimChassis(canvas, w, bodyRect, bodyWidth * CAR_CORNER_RADIUS_FRACTION, bodyColorArgb)
    drawCarCabinDetails(canvas, h, bodyLeft, bodyRight, bodyWidth)
    drawTopDownLamps(
        canvas = canvas,
        w = w,
        bodyLeft = bodyLeft,
        bodyWidth = bodyWidth,
        headY = h * CAR_HEADLIGHT_Y,
        tailY = h * CAR_TAILLIGHT_Y,
        lampHeight = h * CAR_LAMP_HEIGHT
    )
}

private fun drawCarCabinDetails(
    canvas: Canvas,
    h: Float,
    bodyLeft: Float,
    bodyRight: Float,
    bodyWidth: Float
) {
    val highlightPaint = fillPaint(TTColor.RadarTopDownRoofHighlight.toArgb())
    val glassPaint = fillPaint(TTColor.RadarTopDownWindshield.toArgb())

    // Subtle hood highlight bevel
    val hoodRect = RectF(
        bodyLeft + bodyWidth * CAR_HOOD_INSET,
        h * CAR_HOOD_TOP,
        bodyRight - bodyWidth * CAR_HOOD_INSET,
        h * CAR_HOOD_BOTTOM
    )
    canvas.drawRoundRect(hoodRect, bodyWidth * CAR_HOOD_CORNER, bodyWidth * CAR_HOOD_CORNER, highlightPaint)

    // Raked front windshield trapezoid (wider forward -> unmistakable heading)
    drawTrapezoid(
        canvas = canvas,
        bounds = RectF(bodyLeft, h * CAR_WINDSHIELD_TOP, bodyRight, h * CAR_WINDSHIELD_BOTTOM),
        topInset = bodyWidth * CAR_WINDSHIELD_TOP_INSET,
        bottomInset = bodyWidth * CAR_WINDSHIELD_BOTTOM_INSET,
        paint = glassPaint
    )

    // Left & right cabin side windows
    val sideW = bodyWidth * CAR_SIDE_WIN_WIDTH
    val sideR = sideW * CAR_SIDE_WIN_CORNER
    val sideTop = h * CAR_SIDE_WIN_TOP
    val sideBottom = h * CAR_SIDE_WIN_BOTTOM
    val leftSideWin = RectF(
        bodyLeft + bodyWidth * CAR_SIDE_WIN_INSET,
        sideTop,
        bodyLeft + bodyWidth * CAR_SIDE_WIN_INSET + sideW,
        sideBottom
    )
    val rightSideWin = RectF(
        bodyRight - bodyWidth * CAR_SIDE_WIN_INSET - sideW,
        sideTop,
        bodyRight - bodyWidth * CAR_SIDE_WIN_INSET,
        sideBottom
    )
    canvas.drawRoundRect(leftSideWin, sideR, sideR, glassPaint)
    canvas.drawRoundRect(rightSideWin, sideR, sideR, glassPaint)

    // Cabin roof panel highlight
    val roofRect = RectF(
        bodyLeft + bodyWidth * CAR_ROOF_INSET,
        h * CAR_ROOF_TOP,
        bodyRight - bodyWidth * CAR_ROOF_INSET,
        h * CAR_ROOF_BOTTOM
    )
    canvas.drawRoundRect(roofRect, bodyWidth * CAR_ROOF_CORNER, bodyWidth * CAR_ROOF_CORNER, highlightPaint)

    // Compact rear window trapezoid
    drawTrapezoid(
        canvas = canvas,
        bounds = RectF(bodyLeft, h * CAR_REAR_WIN_TOP, bodyRight, h * CAR_REAR_WIN_BOTTOM),
        topInset = bodyWidth * CAR_REAR_WIN_TOP_INSET,
        bottomInset = bodyWidth * CAR_REAR_WIN_BOTTOM_INSET,
        paint = glassPaint
    )
}

private fun drawTopDownTruckOnCanvas(
    canvas: Canvas,
    w: Float,
    h: Float,
    bodyColorArgb: Int
) {
    val trailerLeft = w * TRUCK_TRAILER_LEFT
    val trailerRight = w * TRUCK_TRAILER_RIGHT
    val trailerWidth = trailerRight - trailerLeft
    val cabInset = trailerWidth * TRUCK_CAB_INSET_FRACTION
    val cabLeft = trailerLeft + cabInset
    val cabRight = trailerRight - cabInset
    val cabWidth = cabRight - cabLeft

    // Steer tires + mirrors on tractor cab & tandem dual rear trailer tires
    drawTopDownTirePair(canvas, w, h, cabLeft, cabRight, TRUCK_CAB_TIRE_START, TRUCK_CAB_TIRE_END)
    drawTopDownMirrors(canvas, w, h, cabLeft, cabRight, TRUCK_MIRROR_TOP)
    drawTopDownTirePair(canvas, w, h, trailerLeft, trailerRight, TRUCK_REAR_TIRE_1_START, TRUCK_REAR_TIRE_1_END)
    drawTopDownTirePair(canvas, w, h, trailerLeft, trailerRight, TRUCK_REAR_TIRE_2_START, TRUCK_REAR_TIRE_2_END)

    // Fifth-wheel articulation hitch between tractor cab and cargo trailer
    canvas.drawRect(
        trailerLeft + trailerWidth * TRUCK_HITCH_INSET,
        h * TRUCK_HITCH_TOP,
        trailerRight - trailerWidth * TRUCK_HITCH_INSET,
        h * TRUCK_HITCH_BOTTOM,
        fillPaint(TTColor.RadarTopDownTire.toArgb())
    )

    drawTruckCabAndTrailerDetails(
        canvas = canvas,
        w = w,
        h = h,
        cabLeft = cabLeft,
        cabRight = cabRight,
        cabWidth = cabWidth,
        trailerLeft = trailerLeft,
        trailerRight = trailerRight,
        trailerWidth = trailerWidth,
        bodyColorArgb = bodyColorArgb
    )
    drawTopDownLamps(
        canvas = canvas,
        w = w,
        bodyLeft = cabLeft,
        bodyWidth = cabWidth,
        headY = h * TRUCK_HEADLIGHT_Y,
        tailY = h * TRUCK_TAILLIGHT_Y,
        lampHeight = h * TRUCK_LAMP_HEIGHT
    )
}

@Suppress("LongParameterList")
private fun drawTruckCabAndTrailerDetails(
    canvas: Canvas,
    w: Float,
    h: Float,
    cabLeft: Float,
    cabRight: Float,
    cabWidth: Float,
    trailerLeft: Float,
    trailerRight: Float,
    trailerWidth: Float,
    bodyColorArgb: Int
) {
    val highlightPaint = fillPaint(TTColor.RadarTopDownRoofHighlight.toArgb())
    val glassPaint = fillPaint(TTColor.RadarTopDownWindshield.toArgb())

    // Tractor cab (front / top)
    val cabRect = RectF(cabLeft, h * TRUCK_CAB_TOP, cabRight, h * TRUCK_CAB_BOTTOM)
    drawDualRimChassis(canvas, w, cabRect, cabWidth * TRUCK_CAB_CORNER, bodyColorArgb)
    drawTrapezoid(
        canvas = canvas,
        bounds = RectF(cabLeft, h * TRUCK_WINDSHIELD_TOP, cabRight, h * TRUCK_WINDSHIELD_BOTTOM),
        topInset = cabWidth * TRUCK_WINDSHIELD_TOP_INSET,
        bottomInset = cabWidth * TRUCK_WINDSHIELD_BOTTOM_INSET,
        paint = glassPaint
    )
    val cabRoofRect = RectF(
        cabLeft + cabWidth * TRUCK_CAB_ROOF_INSET,
        h * TRUCK_CAB_ROOF_TOP,
        cabRight - cabWidth * TRUCK_CAB_ROOF_INSET,
        h * TRUCK_CAB_ROOF_BOTTOM
    )
    val cabRoofRadius = cabWidth * TRUCK_CAB_ROOF_CORNER
    canvas.drawRoundRect(cabRoofRect, cabRoofRadius, cabRoofRadius, highlightPaint)

    // Long articulated cargo trailer (rear / bottom)
    val trailerTop = h * TRUCK_TRAILER_TOP
    val trailerBottom = h * TRUCK_TRAILER_BOTTOM
    val trailerHeight = trailerBottom - trailerTop
    val trailerRect = RectF(trailerLeft, trailerTop, trailerRight, trailerBottom)
    drawDualRimChassis(canvas, w, trailerRect, trailerWidth * TRUCK_TRAILER_CORNER, bodyColorArgb)

    val cargoPanelRect = RectF(
        trailerLeft + trailerWidth * TRUCK_CARGO_PANEL_INSET,
        trailerTop + trailerHeight * TRUCK_CARGO_PANEL_TOP,
        trailerRight - trailerWidth * TRUCK_CARGO_PANEL_INSET,
        trailerTop + trailerHeight * TRUCK_CARGO_PANEL_BOTTOM
    )
    canvas.drawRoundRect(
        cargoPanelRect,
        trailerWidth * TRUCK_CARGO_PANEL_CORNER,
        trailerWidth * TRUCK_CARGO_PANEL_CORNER,
        highlightPaint
    )

    val ribPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (w * TRUCK_RIB_STROKE_FRACTION).coerceAtLeast(MIN_TRUCK_RIB_STROKE_PX)
        color = TTColor.RadarTopDownTrailerRib.toArgb()
    }
    for (ribFrac in TRUCK_RIB_FRACTIONS) {
        val ribY = trailerTop + trailerHeight * ribFrac
        canvas.drawLine(
            trailerLeft + trailerWidth * TRUCK_RIB_INSET,
            ribY,
            trailerRight - trailerWidth * TRUCK_RIB_INSET,
            ribY,
            ribPaint
        )
    }
}

private fun drawDualRimChassis(
    canvas: Canvas,
    canvasWidth: Float,
    bodyRect: RectF,
    cornerRadius: Float,
    bodyColorArgb: Int
) {
    // 1. Outer dark scrim hairline keeps white halo sharp on bright Light-mode roads
    val darkRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = (canvasWidth * DARK_OUTLINE_WIDTH_FRACTION).coerceAtLeast(MIN_DARK_OUTLINE_PX)
        strokeJoin = Paint.Join.ROUND
        color = TTColor.RadarFullScreenMarkerScrim.toArgb()
    }
    canvas.drawRoundRect(bodyRect, cornerRadius, cornerRadius, darkRimPaint)

    // 2. Opaque white halo pops cleanly against Dark & AMOLED map tiles and route polylines
    val whiteHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = (canvasWidth * WHITE_HALO_WIDTH_FRACTION).coerceAtLeast(MIN_WHITE_HALO_PX)
        strokeJoin = Paint.Join.ROUND
        color = TTColor.RadarMapIconOutlineLight.toArgb()
    }
    canvas.drawRoundRect(bodyRect, cornerRadius, cornerRadius, whiteHaloPaint)

    // 3. Solid semantic closing-speed / close-pass body fill without inner rim encroachment
    canvas.drawRoundRect(bodyRect, cornerRadius, cornerRadius, fillPaint(bodyColorArgb))
}

private fun drawTopDownTirePair(
    canvas: Canvas,
    w: Float,
    h: Float,
    bodyLeft: Float,
    bodyRight: Float,
    startFraction: Float,
    endFraction: Float
) {
    val tirePaint = fillPaint(TTColor.RadarTopDownTire.toArgb())
    val tireW = w * TIRE_WIDTH_FRACTION
    val tireR = tireW * TIRE_CORNER_FRACTION
    val top = h * startFraction
    val bottom = h * endFraction
    val leftTireX = bodyLeft - tireW * TIRE_LEFT_OUTSET
    val rightTireX = bodyRight - tireW * TIRE_RIGHT_OUTSET
    canvas.drawRoundRect(RectF(leftTireX, top, leftTireX + tireW, bottom), tireR, tireR, tirePaint)
    canvas.drawRoundRect(RectF(rightTireX, top, rightTireX + tireW, bottom), tireR, tireR, tirePaint)
}

private fun drawTopDownMirrors(
    canvas: Canvas,
    w: Float,
    h: Float,
    bodyLeft: Float,
    bodyRight: Float,
    topFraction: Float
) {
    val mirrorPaint = fillPaint(TTColor.RadarFullScreenMarkerScrim.toArgb())
    val mirrorW = w * MIRROR_WIDTH_FRACTION
    val mirrorH = h * MIRROR_HEIGHT_FRACTION
    val mirrorR = mirrorH * MIRROR_CORNER_FRACTION
    val top = h * topFraction
    val leftX = bodyLeft - mirrorW * MIRROR_LEFT_OUTSET
    val rightX = bodyRight - mirrorW * MIRROR_RIGHT_OUTSET
    canvas.drawRoundRect(RectF(leftX, top, leftX + mirrorW, top + mirrorH), mirrorR, mirrorR, mirrorPaint)
    canvas.drawRoundRect(RectF(rightX, top, rightX + mirrorW, top + mirrorH), mirrorR, mirrorR, mirrorPaint)
}

private fun drawTopDownLamps(
    canvas: Canvas,
    w: Float,
    bodyLeft: Float,
    bodyWidth: Float,
    headY: Float,
    tailY: Float,
    lampHeight: Float
) {
    val lampW = bodyWidth * LAMP_WIDTH_FRACTION
    val inset = bodyWidth * LAMP_INSET_FRACTION
    val lampR = lampHeight * LAMP_CORNER_FRACTION
    val leftLampX = bodyLeft + inset
    val rightLampX = bodyLeft + bodyWidth - inset - lampW

    // Front headlights (top / North)
    val headPaint = fillPaint(TTColor.RadarTopDownHeadlight.toArgb())
    canvas.drawRoundRect(RectF(leftLampX, headY, leftLampX + lampW, headY + lampHeight), lampR, lampR, headPaint)
    canvas.drawRoundRect(RectF(rightLampX, headY, rightLampX + lampW, headY + lampHeight), lampR, lampR, headPaint)

    // Rear taillights (bottom / South) with dark bezel so lamps stay visible on Red chassis
    val bezelPad = (w * TAILLIGHT_BEZEL_FRACTION).coerceAtLeast(MIN_TAILLIGHT_BEZEL_PX)
    val bezelPaint = fillPaint(TTColor.RadarFullScreenMarkerScrim.toArgb())
    val tailPaint = fillPaint(TTColor.RadarTopDownTaillight.toArgb())
    for (lampX in floatArrayOf(leftLampX, rightLampX)) {
        canvas.drawRoundRect(
            RectF(lampX - bezelPad, tailY - bezelPad, lampX + lampW + bezelPad, tailY + lampHeight + bezelPad),
            lampR,
            lampR,
            bezelPaint
        )
        canvas.drawRoundRect(RectF(lampX, tailY, lampX + lampW, tailY + lampHeight), lampR, lampR, tailPaint)
    }
}

private fun drawTrapezoid(
    canvas: Canvas,
    bounds: RectF,
    topInset: Float,
    bottomInset: Float,
    paint: Paint
) {
    val path = Path().apply {
        moveTo(bounds.left + topInset, bounds.top)
        lineTo(bounds.right - topInset, bounds.top)
        lineTo(bounds.right - bottomInset, bounds.bottom)
        lineTo(bounds.left + bottomInset, bounds.bottom)
        close()
    }
    canvas.drawPath(path, paint)
}

private fun fillPaint(argb: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = argb
}

/**
 * Bounded cache key for shared radar pass map [BitmapDescriptor]s (`O(1)` total bitmaps).
 */
data class RadarPassIconCacheKey(
    val colorCategory: RadarPassColorCategory,
    val isLargeVehicle: Boolean,
    val zoomBucket: Int
)

/**
 * Strictly bounded `O(1)` shared [BitmapDescriptor] cache for radar pass map markers
 * (`REQ-RAD-006`, `ATT-8735`, `ATT-9812`).
 *
 * Bounded by `4 color categories x 2 vehicle shapes x 5 zoom buckets = 40` max entries (`20` for V1 car-only
 * rides) regardless of ride pass count or road headings (GPU rotation uses
 * `Marker(flat = true, rotation = bearingDeg)`). Automatically invalidates on display density changes.
 */
object RadarPassMarkerIconCache {

    /** Theoretical maximum cache cardinality (`4 x 2 x 5 = 40`). */
    val MAX_ENTRIES: Int = RadarPassColorCategory.entries.size * 2 * RADAR_ZOOM_BUCKET_COUNT

    private val cache = ConcurrentHashMap<RadarPassIconCacheKey, BitmapDescriptor>()
    @Volatile
    private var cachedDensityDpi: Int = -1

    /**
     * Returns the shared cached [BitmapDescriptor] for ([colorCategory], [isLargeVehicle], [zoomBucket]),
     * generating and caching it at most once per key for the active display density.
     */
    fun getOrCreate(
        context: Context,
        colorCategory: RadarPassColorCategory,
        isLargeVehicle: Boolean,
        zoomBucket: Int,
        descriptorFactory: (Bitmap) -> BitmapDescriptor? = ::saveBitmapDescriptorFactoryFromBitmap
    ): BitmapDescriptor? {
        val densityDpi = context.resources.displayMetrics.densityDpi
        if (cachedDensityDpi != densityDpi) {
            synchronized(this) {
                if (cachedDensityDpi != densityDpi) {
                    cache.clear()
                    cachedDensityDpi = densityDpi
                }
            }
        }
        val clampedBucket = zoomBucket.coerceIn(0, RADAR_ZOOM_BUCKET_COUNT - 1)
        val key = RadarPassIconCacheKey(colorCategory, isLargeVehicle, clampedBucket)
        synchronized(this) {
            if (cachedDensityDpi == densityDpi) {
                cache[key]?.let { return it }
            }
        }
        val sizeDp = resolveRadarPassIconSizeDp(clampedBucket)
        val bitmap = renderRadarPassMarkerBitmap(context, colorCategory, isLargeVehicle, sizeDp)
        val descriptor = try {
            descriptorFactory(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        return if (descriptor != null) {
            synchronized(this) {
                if (cachedDensityDpi == densityDpi) {
                    cache.putIfAbsent(key, descriptor) ?: descriptor
                } else {
                    descriptor
                }
            }
        } else {
            null
        }
    }

    /**
     * Evicts all cached radar pass marker [BitmapDescriptor] entries under memory pressure
     * (`REQ-STB-027.3`). Safe to call from any thread; entries regenerate lazily on next render.
     */
    fun clear() {
        synchronized(this) {
            cache.clear()
            cachedDensityDpi = -1
        }
    }

    @VisibleForTesting
    internal fun size(): Int = cache.size

    @VisibleForTesting
    internal fun clearForTesting() {
        clear()
    }
}
