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
import android.location.Location
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.CameraPositionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val BOUNDS_FIT_PADDING_DP = 40
private const val EXPLICIT_BOUNDS_ANIM_MS = 600
private const val LOCAL_PROXIMITY_RADIUS_METERS = 1000.0

private const val FULL_CIRCLE_DEG_D = 360.0
private const val HALF_CIRCLE_DEG_D = 180.0
private const val FULL_CIRCLE_DEG_F = 360f
private const val HALF_CIRCLE_DEG_F = 180f
private const val MAX_FOLLOW_ME_ZOOM = 21.0f
private const val SAFE_VIEWPORT_DEFAULT_MARGIN = 0.2
private const val SAFE_VIEWPORT_MAX_MARGIN = 0.49
private const val SAFE_VIEWPORT_EPSILON = 1e-6

private const val MPS_TO_KMH = 3.6f
private const val CRUISING_SPEED_KMH = 20.0f
private const val LOG_ZOOM_DIVISOR = 2.0f
private const val EQUATOR_METERS_PER_DP_Z0 = 156543.03392
private const val PERCENT_DIVISOR = 100f
private const val LOOKAHEAD_SCREEN_FRACTION = 0.6f
private const val MAX_TILT_DEG_D = 70.0
private const val MAX_TILT_DEG_F = 70f
private const val MIN_TILT_COSINE_FACTOR = 0.34f
private const val BEARING_CONVERGENCE_DEG = 0.5f
private const val SPEED_CONVERGENCE_MPS = 0.05f
private const val ZOOM_HYSTERESIS_STEP = 0.10f
private const val ZOOM_CONVERGED_EPSILON = 0.01f
private const val FOLLOW_ME_STEP_DELAY_MS = 1000L
private const val FOLLOW_ME_ANIMATION_DURATION_MS = 400
private const val SCRUBBER_ANIMATION_DURATION_MS = 300

private val AUTO_FIT_ZOOM_FOCUSES = setOf(
    MapZoomFocus.TRACK_AND_MARKERS,
    MapZoomFocus.LOCAL_SEGMENTS,
    MapZoomFocus.LOCAL_ROUTES,
    MapZoomFocus.FIT_PRIMARY
)

/**
 * Manages automated bounds fitting when tracks, segments, or routes change.
 *
 * This controller ensures that the map camera is always focused on the most relevant data
 * while respecting the user's manual interactions. It features a "Snap and Lock" behavior
 * that fits the initial bounds once and then allows for manual exploration.
 */
@Composable
fun MapBoundsController(
    tracks: List<MapTrack>,
    markers: List<LocationMarker>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    zoomFocus: MapZoomFocus,
    initialBounds: LatLngBounds? = null,
    currentLocation: LatLng?,
    cameraPositionState: CameraPositionState,
    isMapLoaded: Boolean,
    context: Context,
    boundsFocusTrigger: Long = 0L,
    initialLocation: LatLng? = null,
    skipInitialAutoFit: Boolean = false
) {
    var lastFittedExplicitBounds by remember(zoomFocus) { mutableStateOf<LatLngBounds?>(null) }
    var lastTrigger by remember(zoomFocus) { mutableStateOf(0L) }
    var hasFittedInitialBounds by remember(zoomFocus, initialBounds != null, skipInitialAutoFit) {
        mutableStateOf(skipInitialAutoFit && zoomFocus != MapZoomFocus.EXPLICIT_BOUNDS)
    }

    LaunchedEffect(
        tracks, markers, segments, routes, isMapLoaded, hasFittedInitialBounds,
        initialBounds, boundsFocusTrigger, currentLocation, initialLocation
    ) {
        if (zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS && initialBounds != null) {
            val applied = applyExplicitBoundsFit(
                initialBounds = initialBounds,
                lastFittedExplicitBounds = lastFittedExplicitBounds,
                boundsFocusTrigger = boundsFocusTrigger,
                lastTrigger = lastTrigger,
                cameraPositionState = cameraPositionState,
                context = context
            )
            if (applied != null) {
                lastFittedExplicitBounds = applied
                lastTrigger = boundsFocusTrigger
                hasFittedInitialBounds = true
            }
            return@LaunchedEffect
        }

        if (hasFittedInitialBounds || !isMapLoaded || zoomFocus !in AUTO_FIT_ZOOM_FOCUSES) {
            return@LaunchedEffect
        }

        val userPos = currentLocation ?: initialLocation
        val fittedBounds = buildAutoFitBounds(zoomFocus, tracks, markers, segments, routes, userPos)
        if (fittedBounds != null) {
            val padding = (BOUNDS_FIT_PADDING_DP * context.resources.displayMetrics.density).toInt()
            runMapCameraEffectSafely {
                cameraPositionState.move(CameraUpdateFactory.newLatLngBounds(fittedBounds, padding))
                hasFittedInitialBounds = true
            }
        } else if (currentLocation != null && userPos != null &&
            GeoUtils.isValidGpsCoordinate(userPos.latitude, userPos.longitude)
        ) {
            cameraPositionState.move(
                CameraUpdateFactory.newLatLngZoom(userPos, MapInitialLocationResolver.DEFAULT_INITIAL_ZOOM)
            )
            hasFittedInitialBounds = true
        }
    }
}

private suspend fun applyExplicitBoundsFit(
    initialBounds: LatLngBounds,
    lastFittedExplicitBounds: LatLngBounds?,
    boundsFocusTrigger: Long,
    lastTrigger: Long,
    cameraPositionState: CameraPositionState,
    context: Context
): LatLngBounds? {
    val validExplicitBounds = validateBounds(initialBounds)
    val needsRefit = validExplicitBounds != null && (
        validExplicitBounds != lastFittedExplicitBounds ||
            (boundsFocusTrigger > 0L && boundsFocusTrigger != lastTrigger)
        )
    return if (needsRefit) {
        val bounds = requireNotNull(validExplicitBounds)
        val padding = (BOUNDS_FIT_PADDING_DP * context.resources.displayMetrics.density).toInt()
        val applied = runMapCameraEffectSafely {
            val update = CameraUpdateFactory.newLatLngBounds(bounds, padding)
            if (lastFittedExplicitBounds == null) {
                cameraPositionState.move(update)
            } else {
                cameraPositionState.animate(update, EXPLICIT_BOUNDS_ANIM_MS)
            }
        }
        if (applied) bounds else null
    } else {
        null
    }
}

private class BoundsAccumulator {
    val builder = LatLngBounds.Builder()
    var hasPoints = false

    fun includeValidPoint(latLng: LatLng) {
        if (GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)) {
            builder.include(latLng)
            hasPoints = true
        }
    }

    fun includePathOrBounds(
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?,
        path: List<PathPoint>
    ) {
        val sw = if (minLat != null && minLng != null) LatLng(minLat, minLng) else null
        val ne = if (maxLat != null && maxLng != null) LatLng(maxLat, maxLng) else null
        if (sw == null || ne == null) {
            path.forEach { includeValidPoint(it.latLng) }
        } else if (GeoUtils.isValidGpsCoordinate(sw.latitude, sw.longitude) &&
            GeoUtils.isValidGpsCoordinate(ne.latitude, ne.longitude) && sw.latitude <= ne.latitude
        ) {
            builder.include(sw)
            builder.include(ne)
            hasPoints = true
        }
    }

    fun includeLocalPaths(paths: List<List<PathPoint>>, userPos: LatLng?) {
        paths.forEach { path ->
            val first = path.firstOrNull {
                GeoUtils.isValidGpsCoordinate(it.latLng.latitude, it.latLng.longitude)
            }
            if (first != null && isWithinLocalProximity(userPos, first.latLng)) {
                path.forEach { includeValidPoint(it.latLng) }
            }
        }
    }
}

private fun buildAutoFitBounds(
    zoomFocus: MapZoomFocus,
    tracks: List<MapTrack>,
    markers: List<LocationMarker>,
    segments: List<MapSegment>,
    routes: List<MapRoute>,
    userPos: LatLng?
): LatLngBounds? {
    val acc = BoundsAccumulator()
    when (zoomFocus) {
        MapZoomFocus.TRACK_AND_MARKERS, MapZoomFocus.FIT_PRIMARY -> {
            tracks.forEach { acc.includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
            markers.forEach { acc.includeValidPoint(it.position) }
            if (zoomFocus == MapZoomFocus.FIT_PRIMARY) {
                segments.forEach { acc.includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
                routes.forEach { acc.includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
            }
        }
        MapZoomFocus.LOCAL_SEGMENTS -> acc.includeLocalPaths(segments.map { it.path }, userPos)
        MapZoomFocus.LOCAL_ROUTES -> acc.includeLocalPaths(routes.map { it.path }, userPos)
        else -> Unit
    }
    return if (acc.hasPoints) acc.builder.build() else null
}

private fun isWithinLocalProximity(userPos: LatLng?, target: LatLng): Boolean {
    val origin = userPos?.takeIf {
        GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) &&
            GeoUtils.isValidGpsCoordinate(target.latitude, target.longitude)
    } ?: return false
    val results = FloatArray(1)
    Location.distanceBetween(origin.latitude, origin.longitude, target.latitude, target.longitude, results)
    return results[0].isFinite() && results[0] < LOCAL_PROXIMITY_RADIUS_METERS
}

internal inline fun runMapCameraEffectSafely(
    logTag: String? = null,
    errorMessage: String = "",
    block: () -> Unit
): Boolean = runCatching(block).fold(
    onSuccess = { true },
    onFailure = { error ->
        if (error is CancellationException) throw error
        if (logTag != null) Log.e(logTag, errorMessage, error)
        false
    }
)

internal fun normalizeFollowMeBearingDegrees(deg: Float): Float {
    if (!deg.isFinite()) return 0f
    val wrapped = (((deg.toDouble() % FULL_CIRCLE_DEG_D) + FULL_CIRCLE_DEG_D) % FULL_CIRCLE_DEG_D).toFloat()
    return if (wrapped >= FULL_CIRCLE_DEG_F || !wrapped.isFinite()) 0f else wrapped
}

internal fun wrapAngleDeltaDegrees(delta: Float): Float {
    if (!delta.isFinite()) return 0f
    val raw = (((delta.toDouble() + HALF_CIRCLE_DEG_D) % FULL_CIRCLE_DEG_D) + FULL_CIRCLE_DEG_D) %
        FULL_CIRCLE_DEG_D - HALF_CIRCLE_DEG_D
    val wrapped = if (raw == -HALF_CIRCLE_DEG_D && delta > 0f) HALF_CIRCLE_DEG_D else raw
    return wrapped.toFloat().coerceIn(-HALF_CIRCLE_DEG_F, HALF_CIRCLE_DEG_F)
}

/**
 * Calculates the target camera zoom level for Follow-Me tracking mode based on speed and tuning preferences
 * (REQ-MAP-042 / REQ-MAP-050).
 */
fun calculateFollowMeTargetZoom(
    speedMps: Float,
    baseZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
    speedZoomEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
    cruisingZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
    minZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM,
    maxZoom: Float = MAX_FOLLOW_ME_ZOOM
): Float {
    val d = TuningPreferencesDefaults
    val rawMin = if (minZoom.isFinite()) minZoom else d.DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM
    val rawMax = if (maxZoom.isFinite()) maxZoom else MAX_FOLLOW_ME_ZOOM
    val loZoom = minOf(rawMin, rawMax)
    val hiZoom = maxOf(rawMin, rawMax)
    val safeBase = (if (baseZoom.isFinite()) baseZoom else d.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM)
        .coerceIn(loZoom, hiZoom)
    val safeCruising = (if (cruisingZoom.isFinite()) cruisingZoom else d.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM)
        .coerceIn(loZoom, hiZoom)
    if (!speedZoomEnabled || !speedMps.isFinite()) return safeBase
    val speedKmh = (speedMps * MPS_TO_KMH).coerceAtLeast(0.0f)
    val rawZoom = when {
        !speedKmh.isFinite() -> loZoom
        speedKmh <= CRUISING_SPEED_KMH -> safeBase - ((safeBase - safeCruising) / CRUISING_SPEED_KMH) * speedKmh
        else -> safeCruising - ((safeBase - safeCruising) / LOG_ZOOM_DIVISOR) *
            (kotlin.math.ln(speedKmh / CRUISING_SPEED_KMH) / kotlin.math.ln(LOG_ZOOM_DIVISOR))
    }
    return if (rawZoom.isFinite()) rawZoom.coerceIn(loZoom, hiZoom) else safeBase
}

private fun canProjectFollowMeTarget(
    loc: LatLng,
    bearing: Float,
    zoom: Float,
    lookaheadPct: Float,
    viewportHeightDp: Float
): Boolean {
    val finitePose = loc.latitude.isFinite() && loc.longitude.isFinite() && bearing.isFinite()
    val finiteView = zoom.isFinite() && lookaheadPct.isFinite() && viewportHeightDp.isFinite()
    return finitePose && finiteView && lookaheadPct > 0f && viewportHeightDp > 0f
}

/**
 * Calculates the forward lookahead camera target coordinate in follow-me mode (REQ-MAP-046 / REQ-MAP-048 / Rule 33).
 */
fun calculateFollowMeCameraTarget(
    currentLocation: LatLng,
    bearing: Float,
    zoom: Float,
    lookaheadPaddingPercent: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
    viewportHeightDp: Float = 0f,
    tiltAngle: Float = 0f
): LatLng {
    if (!canProjectFollowMeTarget(currentLocation, bearing, zoom, lookaheadPaddingPercent, viewportHeightDp)) {
        return currentLocation
    }
    val latRad = Math.toRadians(currentLocation.latitude)
    val metersPerDp = (EQUATOR_METERS_PER_DP_Z0 * Math.cos(latRad) / Math.pow(2.0, zoom.toDouble())).toFloat()
    val offsetFraction = (lookaheadPaddingPercent / PERCENT_DIVISOR) * LOOKAHEAD_SCREEN_FRACTION
    val clampedTilt = if (tiltAngle.isFinite()) tiltAngle.toDouble().coerceIn(0.0, MAX_TILT_DEG_D) else 0.0
    val tiltFactor = Math.cos(Math.toRadians(clampedTilt)).toFloat().coerceAtLeast(MIN_TILT_COSINE_FACTOR)
    val offsetMeters = (viewportHeightDp * offsetFraction * metersPerDp) / tiltFactor
    val projected = if (offsetMeters.isFinite() && offsetMeters > 0f) {
        SphericalUtil.computeOffset(
            currentLocation,
            offsetMeters.toDouble(),
            normalizeFollowMeBearingDegrees(bearing).toDouble()
        )
    } else {
        null
    }
    return projected?.takeIf { it.latitude.isFinite() && it.longitude.isFinite() } ?: currentLocation
}

private fun sanitizeSmoothingAlpha(value: Float, defaultVal: Float, minVal: Float, maxVal: Float): Float =
    (if (value.isFinite()) value else defaultVal).coerceIn(minVal, maxVal)

/**
 * Immutable single-step result for Follow-Me exponential smoothing and zoom hysteresis (REQ-MAP-052.2 / ATT-3775).
 */
data class FollowMeSmoothingStep(
    val filteredSpeed: Float,
    val filteredBearing: Float,
    val activeZoom: Float,
    val effectiveZoom: Float,
    val isConverged: Boolean
)

/**
 * Pure, deterministic Follow-Me smoothing step (REQ-MAP-049 / REQ-MAP-050 / REQ-MAP-052.2 / ATT-3775).
 */
fun stepFollowMeSmoothing(
    currentFilteredSpeed: Float,
    currentFilteredBearing: Float,
    currentActiveZoom: Float,
    targetSpeed: Float,
    targetBearing: Float,
    baseZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
    speedZoomEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
    cruisingZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
    minZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM,
    maxZoom: Float = MAX_FOLLOW_ME_ZOOM,
    speedSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
    bearingSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA
): FollowMeSmoothingStep {
    val d = TuningPreferencesDefaults
    val bAlpha = sanitizeSmoothingAlpha(
        bearingSmoothingAlpha, d.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
        d.MIN_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA, d.MAX_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA
    )
    val safeCurBearing = normalizeFollowMeBearingDegrees(currentFilteredBearing)
    val normTargetBearing = if (targetBearing.isFinite()) {
        normalizeFollowMeBearingDegrees(targetBearing)
    } else {
        safeCurBearing
    }
    val diff = wrapAngleDeltaDegrees(normTargetBearing - safeCurBearing)
    val nextBearing = if (kotlin.math.abs(diff) < BEARING_CONVERGENCE_DEG) {
        normTargetBearing
    } else {
        normalizeFollowMeBearingDegrees(safeCurBearing + bAlpha * diff)
    }
    val bearingConverged = kotlin.math.abs(
        wrapAngleDeltaDegrees(normTargetBearing - nextBearing)
    ) < BEARING_CONVERGENCE_DEG

    val sAlpha = sanitizeSmoothingAlpha(
        speedSmoothingAlpha, d.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        d.MIN_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA, d.MAX_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA
    )
    val safeCurSpeed = currentFilteredSpeed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val sanitizedTargetSpeed = targetSpeed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: safeCurSpeed
    val steppedSpeed = (safeCurSpeed + sAlpha * (sanitizedTargetSpeed - safeCurSpeed))
        .takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: sanitizedTargetSpeed
    val speedConverged = kotlin.math.abs(sanitizedTargetSpeed - steppedSpeed) < SPEED_CONVERGENCE_MPS
    val nextFilteredSpeed = if (speedConverged) sanitizedTargetSpeed else steppedSpeed

    val targetZoom = calculateFollowMeTargetZoom(
        nextFilteredSpeed, baseZoom, speedZoomEnabled, cruisingZoom, minZoom, maxZoom
    )
    val safeCurrentZoom = currentActiveZoom.takeIf { it.isFinite() } ?: targetZoom
    val zoomDelta = kotlin.math.abs(targetZoom - safeCurrentZoom)
    val nextActiveZoom = if (zoomDelta >= ZOOM_HYSTERESIS_STEP ||
        (speedConverged && zoomDelta >= ZOOM_CONVERGED_EPSILON)
    ) {
        targetZoom
    } else {
        safeCurrentZoom
    }

    return FollowMeSmoothingStep(
        filteredSpeed = nextFilteredSpeed,
        filteredBearing = if (bearingConverged) normTargetBearing else nextBearing,
        activeZoom = nextActiveZoom,
        effectiveZoom = nextActiveZoom,
        isConverged = speedConverged && bearingConverged
    )
}

internal suspend fun applyFollowMeCameraUpdate(
    cameraPositionState: CameraPositionState,
    cameraPosition: CameraPosition,
    animate: Boolean
) {
    val update = CameraUpdateFactory.newCameraPosition(cameraPosition)
    if (animate) {
        cameraPositionState.animate(update, FOLLOW_ME_ANIMATION_DURATION_MS)
    } else {
        cameraPositionState.move(update)
    }
}

private fun resolveInitialFollowMeZoom(
    restoredCameraState: SavedMapCameraState?,
    speed: Float,
    baseZoom: Float,
    speedZoomEnabled: Boolean,
    cruisingZoom: Float
): Float = restoredCameraState?.cameraPosition?.zoom?.takeIf { it.isFinite() && it > 0f }
    ?: calculateFollowMeTargetZoom(
        speedMps = speed,
        baseZoom = baseZoom,
        speedZoomEnabled = speedZoomEnabled,
        cruisingZoom = cruisingZoom
    )

private fun isRestoredFollowMeMatch(
    restoredCameraState: SavedMapCameraState?,
    currentLocation: LatLng?,
    bearing: Float,
    speed: Float
): Boolean = restoredCameraState?.matchesFollowMeInputs(currentLocation, bearing, speed) == true

private fun buildFollowMeCameraPosition(
    validLocation: LatLng,
    filteredBearing: Float,
    effectiveZoom: Float,
    lookaheadPaddingPercent: Float,
    viewportHeightDp: Float,
    tiltAngle: Float
): CameraPosition {
    val effectiveTilt = tiltAngle.takeIf { it.isFinite() }?.coerceIn(0f, MAX_TILT_DEG_F) ?: 0f
    val cameraTarget = calculateFollowMeCameraTarget(
        validLocation,
        filteredBearing,
        effectiveZoom,
        lookaheadPaddingPercent,
        viewportHeightDp,
        effectiveTilt
    )
    return CameraPosition.builder()
        .target(cameraTarget)
        .bearing(filteredBearing)
        .zoom(effectiveZoom)
        .tilt(effectiveTilt)
        .build()
}

/**
 * Manages the "Follow Me" camera behavior with smoothed bearing, speed-dependent zoom, and tilt
 * (REQ-MAP-042 / REQ-MAP-046 / REQ-MAP-048 / REQ-MAP-052 / REQ-STB-032 / ATT-3775 / ATT-9907).
 * Returns the smoothed bearing for use in the user location marker.
 */
@Composable
fun followMeController(
    zoomFocus: MapZoomFocus,
    bearing: Float,
    speed: Float,
    currentLocation: LatLng?,
    cameraPositionState: CameraPositionState,
    baseZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
    speedZoomEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
    cruisingZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
    tiltAngle: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE,
    lookaheadPaddingPercent: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
    viewportHeightDp: Float = 0f,
    speedSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
    bearingSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
    restoredCameraState: SavedMapCameraState? = null
): Float {
    val initialActiveZoom = remember(restoredCameraState) {
        resolveInitialFollowMeZoom(restoredCameraState, speed, baseZoom, speedZoomEnabled, cruisingZoom)
    }
    var filteredBearing by remember {
        mutableFloatStateOf(normalizeFollowMeBearingDegrees(restoredCameraState?.cameraPosition?.bearing ?: bearing))
    }
    var filteredSpeed by remember {
        val rawSpeed = restoredCameraState?.lastFollowMeSpeed ?: speed
        mutableFloatStateOf(if (rawSpeed.isFinite()) rawSpeed.coerceAtLeast(0f) else 0f)
    }
    var activeZoom by remember { mutableFloatStateOf(initialActiveZoom) }
    var previousZoomFocus by remember { mutableStateOf(zoomFocus) }
    var hasAppliedInitialCamera by remember {
        mutableStateOf(isRestoredFollowMeMatch(restoredCameraState, currentLocation, bearing, speed))
    }
    var skipRestoredSnapshotMatch by remember { mutableStateOf(hasAppliedInitialCamera) }

    LaunchedEffect(zoomFocus) {
        if (previousZoomFocus != MapZoomFocus.FOLLOW_ME && zoomFocus == MapZoomFocus.FOLLOW_ME) {
            if (bearing.isFinite()) filteredBearing = normalizeFollowMeBearingDegrees(bearing)
            if (speed.isFinite()) filteredSpeed = speed.coerceAtLeast(0f)
            activeZoom = calculateFollowMeTargetZoom(
                speedMps = 0f, baseZoom = baseZoom, speedZoomEnabled = false, cruisingZoom = cruisingZoom
            )
            skipRestoredSnapshotMatch = false
        }
        previousZoomFocus = zoomFocus
    }

    LaunchedEffect(
        zoomFocus, currentLocation, bearing, speed, baseZoom, speedZoomEnabled,
        cruisingZoom, tiltAngle, lookaheadPaddingPercent, viewportHeightDp,
        speedSmoothingAlpha, bearingSmoothingAlpha
    ) {
        val shouldSkip = skipRestoredSnapshotMatch &&
            isRestoredFollowMeMatch(restoredCameraState, currentLocation, bearing, speed)
        val validLocation = currentLocation
        if (!shouldRunFollowMeStep(zoomFocus, validLocation, shouldSkip) || validLocation == null) {
            return@LaunchedEffect
        }
        skipRestoredSnapshotMatch = false
        val target = FollowMeLoopTarget(
            speed, bearing, baseZoom, speedZoomEnabled, cruisingZoom, speedSmoothingAlpha, bearingSmoothingAlpha
        )
        val viewport = FollowMeCameraViewport(validLocation, lookaheadPaddingPercent, viewportHeightDp, tiltAngle)
        val state = FollowMeMutableState(filteredSpeed, filteredBearing, activeZoom, hasAppliedInitialCamera)
        runFollowMeSmoothingLoop(cameraPositionState, target, viewport, state) { updated ->
            filteredSpeed = updated.speed
            filteredBearing = updated.bearing
            activeZoom = updated.activeZoom
            hasAppliedInitialCamera = updated.cameraApplied
        }
    }

    return filteredBearing
}

private class FollowMeLoopTarget(
    val speed: Float,
    val bearing: Float,
    val baseZoom: Float,
    val speedZoomEnabled: Boolean,
    val cruisingZoom: Float,
    val speedAlpha: Float,
    val bearingAlpha: Float
)

private class FollowMeCameraViewport(
    val location: LatLng,
    val lookaheadPaddingPercent: Float,
    val viewportHeightDp: Float,
    val tiltAngle: Float
)

private class FollowMeMutableState(
    var speed: Float,
    var bearing: Float,
    var activeZoom: Float,
    var cameraApplied: Boolean
)

private suspend fun runFollowMeSmoothingLoop(
    cameraPositionState: CameraPositionState,
    target: FollowMeLoopTarget,
    viewport: FollowMeCameraViewport,
    state: FollowMeMutableState,
    onStateUpdated: (FollowMeMutableState) -> Unit
) {
    do {
        val step = stepFollowMeSmoothing(
            state.speed, state.bearing, state.activeZoom, target.speed, target.bearing,
            target.baseZoom, target.speedZoomEnabled, target.cruisingZoom,
            speedSmoothingAlpha = target.speedAlpha, bearingSmoothingAlpha = target.bearingAlpha
        )
        state.speed = step.filteredSpeed
        state.bearing = step.filteredBearing
        state.activeZoom = step.activeZoom
        val cameraPos = buildFollowMeCameraPosition(
            viewport.location, state.bearing, step.effectiveZoom,
            viewport.lookaheadPaddingPercent, viewport.viewportHeightDp, viewport.tiltAngle
        )
        runMapCameraEffectSafely("FollowMeController", "Error updating camera position") {
            applyFollowMeCameraUpdate(cameraPositionState, cameraPos, state.cameraApplied)
            state.cameraApplied = true
        }
        onStateUpdated(state)
        if (!step.isConverged) delay(FOLLOW_ME_STEP_DELAY_MS)
    } while (!step.isConverged)
}

private fun shouldRunFollowMeStep(
    zoomFocus: MapZoomFocus,
    currentLocation: LatLng?,
    shouldSkip: Boolean
): Boolean = zoomFocus == MapZoomFocus.FOLLOW_ME &&
    !shouldSkip &&
    currentLocation != null &&
    GeoUtils.isValidGpsCoordinate(currentLocation.latitude, currentLocation.longitude)

private fun isBoundsFinite(bounds: LatLngBounds): Boolean {
    val sw = bounds.southwest
    val ne = bounds.northeast
    return sw.latitude.isFinite() && sw.longitude.isFinite() &&
        ne.latitude.isFinite() && ne.longitude.isFinite()
}

internal fun isPointWithinSafeViewport(
    point: LatLng,
    visibleBounds: LatLngBounds,
    marginFraction: Double = SAFE_VIEWPORT_DEFAULT_MARGIN
): Boolean {
    if (!GeoUtils.isValidGpsCoordinate(point.latitude, point.longitude) || !isBoundsFinite(visibleBounds)) {
        return true
    }
    val sw = visibleBounds.southwest
    val ne = visibleBounds.northeast
    val safeMargin = if (marginFraction.isFinite()) {
        marginFraction.coerceIn(0.0, SAFE_VIEWPORT_MAX_MARGIN)
    } else {
        SAFE_VIEWPORT_DEFAULT_MARGIN
    }
    val latSpan = ne.latitude - sw.latitude
    val latPadding = latSpan * safeMargin
    val inLat = latSpan.isFinite() && latSpan >= 0.0 &&
        point.latitude in (sw.latitude + latPadding)..(ne.latitude - latPadding)
    val lngSpan = if (ne.longitude >= sw.longitude) {
        ne.longitude - sw.longitude
    } else {
        (FULL_CIRCLE_DEG_D - sw.longitude) + ne.longitude
    }
    val inLng = if (!lngSpan.isFinite() || lngSpan <= 0.0) {
        kotlin.math.abs(point.longitude - sw.longitude) < SAFE_VIEWPORT_EPSILON
    } else {
        val lngPadding = lngSpan * safeMargin
        val offset = (((point.longitude - sw.longitude) % FULL_CIRCLE_DEG_D) + FULL_CIRCLE_DEG_D) % FULL_CIRCLE_DEG_D
        offset in lngPadding..(lngSpan - lngPadding)
    }
    return inLat && inLng
}

/**
 * Manages auto-centering the map on the distance scrubber with a safety margin.
 * Supports direct [activeScrubPoint] propagation as well as fallback to [selectedDistance] (REQ-MAP-032 / ATT-2340).
 */
@Composable
fun ScrubberController(
    selectedDistance: Double?,
    activePath: List<PathPoint>,
    cameraPositionState: CameraPositionState,
    activeScrubPoint: PathPoint? = null
) {
    LaunchedEffect(selectedDistance, activeScrubPoint, activePath) {
        val scrubPoint = activeScrubPoint ?: selectedDistance?.let { targetDist ->
            TelemetryMetricUtils.findNearestPoint(activePath, targetDist, isTimeDomain = false)
                ?: activePath.find { it.distance >= targetDist }
        }

        scrubPoint?.let { point ->
            if (GeoUtils.isValidGpsCoordinate(point.latLng.latitude, point.latLng.longitude)) {
                val projection = cameraPositionState.projection
                val bounds = projection?.visibleRegion?.latLngBounds

                if (bounds != null && !isPointWithinSafeViewport(point.latLng, bounds)) {
                    cameraPositionState.animate(
                        CameraUpdateFactory.newLatLng(point.latLng),
                        SCRUBBER_ANIMATION_DURATION_MS
                    )
                }
            }
        }
    }
}
