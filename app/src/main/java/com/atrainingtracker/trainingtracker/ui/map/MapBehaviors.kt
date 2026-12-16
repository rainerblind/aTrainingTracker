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
import android.util.Log
import androidx.compose.runtime.*
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.CameraPositionState
import kotlinx.coroutines.CancellationException

/**
 * Manages automated bounds fitting when tracks, segments, or routes change.
 *
 * This controller ensures that the map camera is always focused on the most relevant data
 * while respecting the user's manual interactions. It features a "Snap and Lock" behavior
 * that fits the initial bounds once and then allows for manual exploration.
 *
 * @param zoomFocus The desired camera strategy (e.g., center on user vs. fit all markers).
 * @param initialBounds Explicit boundaries to snap to immediately (bypassing auto-calculation).
 * @param currentLocation The user's current GPS location, used for proximity filtering.
 * @param initialLocation Fallback anchor location when [currentLocation] is null (REQ-MAP-060.2).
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
    // Flag to ensure we only fit the bounds once per session/focus change.
    // ATT-440 & ATT-1151: Track explicit bounds and trigger to allow dynamic region switching and refitting.
    var lastFittedExplicitBounds by remember(zoomFocus) { mutableStateOf<LatLngBounds?>(null) }
    var lastTrigger by remember(zoomFocus) { mutableStateOf(0L) }
    var hasFittedInitialBounds by remember(zoomFocus, initialBounds != null, skipInitialAutoFit) {
        mutableStateOf(skipInitialAutoFit && zoomFocus != MapZoomFocus.EXPLICIT_BOUNDS)
    }

    LaunchedEffect(tracks, markers, segments, routes, isMapLoaded, hasFittedInitialBounds, initialBounds, boundsFocusTrigger, currentLocation, initialLocation) {
        // --- ATT-352 & ATT-1151: Explicit bounds camera fitting & dynamic region switching ---
        if (zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS && initialBounds != null) {
            val validExplicitBounds = validateBounds(initialBounds)
            if (validExplicitBounds == null) return@LaunchedEffect
            val needsRefit = validExplicitBounds != lastFittedExplicitBounds ||
                (boundsFocusTrigger > 0L && boundsFocusTrigger != lastTrigger)
            if (needsRefit) {
                val padding = (40 * context.resources.displayMetrics.density).toInt()
                val applied = runMapCameraEffectSafely {
                    val update = CameraUpdateFactory.newLatLngBounds(validExplicitBounds, padding)
                    if (lastFittedExplicitBounds == null) {
                        cameraPositionState.move(update)
                    } else {
                        cameraPositionState.animate(update, 600)
                    }
                    lastFittedExplicitBounds = validExplicitBounds
                    lastTrigger = boundsFocusTrigger
                    hasFittedInitialBounds = true
                }
                if (applied) return@LaunchedEffect
            } else {
                return@LaunchedEffect
            }
        }

        if (hasFittedInitialBounds) return@LaunchedEffect
        
        if (!isMapLoaded) return@LaunchedEffect

        if (zoomFocus == MapZoomFocus.TRACK_AND_MARKERS || 
            zoomFocus == MapZoomFocus.LOCAL_SEGMENTS || 
            zoomFocus == MapZoomFocus.LOCAL_ROUTES ||
            zoomFocus == MapZoomFocus.FIT_PRIMARY) {
            
            val userPos = currentLocation ?: initialLocation
            val builder = LatLngBounds.Builder()
            var hasPoints = false
            val maxDistanceMeters = 1000.0

            fun isLocal(target: LatLng): Boolean {
                if (userPos == null ||
                    !GeoUtils.isValidGpsCoordinate(userPos.latitude, userPos.longitude) ||
                    !GeoUtils.isValidGpsCoordinate(target.latitude, target.longitude)
                ) return false
                val results = FloatArray(1)
                android.location.Location.distanceBetween(
                    userPos.latitude, userPos.longitude,
                    target.latitude, target.longitude,
                    results
                )
                return results[0].isFinite() && results[0] < maxDistanceMeters
            }

            fun includeValidPoint(latLng: LatLng) {
                if (GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)) {
                    builder.include(latLng)
                    hasPoints = true
                }
            }
            fun includePathOrBounds(
                minLat: Double?, minLng: Double?, maxLat: Double?, maxLng: Double?, path: List<PathPoint>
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
            fun includeLocalPaths(paths: List<List<PathPoint>>) {
                paths.forEach { path ->
                    val first = path.firstOrNull {
                        GeoUtils.isValidGpsCoordinate(it.latLng.latitude, it.latLng.longitude)
                    }
                    if (first != null && isLocal(first.latLng)) path.forEach { includeValidPoint(it.latLng) }
                }
            }

            when (zoomFocus) {
                MapZoomFocus.TRACK_AND_MARKERS, MapZoomFocus.FIT_PRIMARY -> {
                    tracks.forEach { includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
                    markers.forEach { includeValidPoint(it.position) }
                    if (zoomFocus == MapZoomFocus.FIT_PRIMARY) {
                        segments.forEach { includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
                        routes.forEach { includePathOrBounds(it.minLat, it.minLng, it.maxLat, it.maxLng, it.path) }
                    }
                }
                MapZoomFocus.LOCAL_SEGMENTS -> includeLocalPaths(segments.map { it.path })
                MapZoomFocus.LOCAL_ROUTES -> includeLocalPaths(routes.map { it.path })
                else -> {}
            }

            if (hasPoints) {
                val padding = (40 * context.resources.displayMetrics.density).toInt()
                runMapCameraEffectSafely {
                    cameraPositionState.move(CameraUpdateFactory.newLatLngBounds(builder.build(), padding))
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
}

internal inline fun runMapCameraEffectSafely(
    logTag: String? = null,
    errorMessage: String = "",
    block: () -> Unit
): Boolean {
    return try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (logTag != null) Log.e(logTag, errorMessage, e)
        false
    }
}

private const val FULL_CIRCLE_DEG_D = 360.0
private const val HALF_CIRCLE_DEG_D = 180.0
private const val FULL_CIRCLE_DEG_F = 360f
private const val HALF_CIRCLE_DEG_F = 180f
private const val MAX_FOLLOW_ME_ZOOM = 21.0f
private const val SAFE_VIEWPORT_DEFAULT_MARGIN = 0.2
private const val SAFE_VIEWPORT_MAX_MARGIN = 0.49
private const val SAFE_VIEWPORT_EPSILON = 1e-6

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
 * Calculates the target camera zoom level for Follow-Me tracking mode based on speed and tuning preferences (REQ-MAP-042 / REQ-MAP-050).
 * Converts speed from m/s to km/h and scales linearly between [baseZoom] at 0 km/h and [cruisingZoom] at 20 km/h.
 * Above 20 km/h, applies smooth base-2 logarithmic scaling per REQ-MAP-050, clamped at [minZoom].
 * When [speedZoomEnabled] is false, locks the camera firmly to [baseZoom].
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
    val speedKmh = (speedMps * 3.6f).coerceAtLeast(0.0f)
    val rawZoom = when {
        !speedKmh.isFinite() -> loZoom
        speedKmh <= 20.0f -> safeBase - ((safeBase - safeCruising) / 20.0f) * speedKmh
        else -> safeCruising - ((safeBase - safeCruising) / 2.0f) *
            (kotlin.math.ln(speedKmh / 20.0f) / kotlin.math.ln(2.0f))
    }
    return if (rawZoom.isFinite()) rawZoom.coerceIn(loZoom, hiZoom) else safeBase
}

private fun canProjectFollowMeTarget(
    loc: LatLng, bearing: Float, zoom: Float, lookaheadPct: Float, viewportHeightDp: Float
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
    val metersPerDp = (156543.03392 * Math.cos(latRad) / Math.pow(2.0, zoom.toDouble())).toFloat()
    val offsetFraction = (lookaheadPaddingPercent / 100f) * 0.6f
    val clampedTilt = if (tiltAngle.isFinite()) tiltAngle.toDouble().coerceIn(0.0, 70.0) else 0.0
    val tiltFactor = Math.cos(Math.toRadians(clampedTilt)).toFloat().coerceAtLeast(0.34f)
    val offsetMeters = (viewportHeightDp * offsetFraction * metersPerDp) / tiltFactor
    val projected = if (offsetMeters.isFinite() && offsetMeters > 0f) {
        SphericalUtil.computeOffset(
            currentLocation,
            offsetMeters.toDouble(),
            normalizeFollowMeBearingDegrees(bearing).toDouble()
        )
    } else null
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
    } else safeCurBearing
    val diff = wrapAngleDeltaDegrees(normTargetBearing - safeCurBearing)
    val nextBearing = if (kotlin.math.abs(diff) < 0.5f) normTargetBearing
    else normalizeFollowMeBearingDegrees(safeCurBearing + bAlpha * diff)
    val bearingConverged = kotlin.math.abs(wrapAngleDeltaDegrees(normTargetBearing - nextBearing)) < 0.5f

    val sAlpha = sanitizeSmoothingAlpha(
        speedSmoothingAlpha, d.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        d.MIN_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA, d.MAX_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA
    )
    val safeCurSpeed = currentFilteredSpeed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val sanitizedTargetSpeed = targetSpeed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: safeCurSpeed
    val steppedSpeed = (safeCurSpeed + sAlpha * (sanitizedTargetSpeed - safeCurSpeed))
        .takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: sanitizedTargetSpeed
    val speedConverged = kotlin.math.abs(sanitizedTargetSpeed - steppedSpeed) < 0.05f
    val nextFilteredSpeed = if (speedConverged) sanitizedTargetSpeed else steppedSpeed

    val targetZoom = calculateFollowMeTargetZoom(
        nextFilteredSpeed, baseZoom, speedZoomEnabled, cruisingZoom, minZoom, maxZoom
    )
    val safeCurrentZoom = currentActiveZoom.takeIf { it.isFinite() } ?: targetZoom
    val zoomDelta = kotlin.math.abs(targetZoom - safeCurrentZoom)
    val nextActiveZoom = if (zoomDelta >= 0.10f || (speedConverged && zoomDelta >= 0.01f)) targetZoom
    else safeCurrentZoom

    return FollowMeSmoothingStep(
        filteredSpeed = nextFilteredSpeed,
        filteredBearing = if (bearingConverged) normTargetBearing else nextBearing,
        activeZoom = nextActiveZoom,
        effectiveZoom = nextActiveZoom,
        isConverged = speedConverged && bearingConverged
    )
}

private const val FOLLOW_ME_ANIMATION_DURATION_MS = 400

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
                speedMps = 0f,
                baseZoom = baseZoom,
                speedZoomEnabled = false,
                cruisingZoom = cruisingZoom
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
        if (shouldRunFollowMeStep(zoomFocus, currentLocation, shouldSkip)) {
            val validLocation = currentLocation ?: return@LaunchedEffect
            skipRestoredSnapshotMatch = false
            do {
                val step = stepFollowMeSmoothing(
                    currentFilteredSpeed = filteredSpeed,
                    currentFilteredBearing = filteredBearing,
                    currentActiveZoom = activeZoom,
                    targetSpeed = speed,
                    targetBearing = bearing,
                    baseZoom = baseZoom,
                    speedZoomEnabled = speedZoomEnabled,
                    cruisingZoom = cruisingZoom,
                    speedSmoothingAlpha = speedSmoothingAlpha,
                    bearingSmoothingAlpha = bearingSmoothingAlpha
                )
                filteredSpeed = step.filteredSpeed
                filteredBearing = step.filteredBearing
                activeZoom = step.activeZoom
                val effectiveTilt = tiltAngle.takeIf { it.isFinite() }?.coerceIn(0f, 70f) ?: 0f
                val cameraTarget = calculateFollowMeCameraTarget(
                    validLocation, filteredBearing, step.effectiveZoom,
                    lookaheadPaddingPercent, viewportHeightDp, effectiveTilt
                )
                val targetCameraPosition = CameraPosition.builder()
                    .target(cameraTarget)
                    .bearing(filteredBearing)
                    .zoom(step.effectiveZoom)
                    .tilt(effectiveTilt)
                    .build()
                runMapCameraEffectSafely("FollowMeController", "Error updating camera position") {
                    applyFollowMeCameraUpdate(cameraPositionState, targetCameraPosition, hasAppliedInitialCamera)
                    hasAppliedInitialCamera = true
                }

                if (!step.isConverged) kotlinx.coroutines.delay(1000L)
            } while (!step.isConverged)
        }
    }

    return filteredBearing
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
    } else SAFE_VIEWPORT_DEFAULT_MARGIN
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
                        300
                    )
                }
            }
        }
    }
}
