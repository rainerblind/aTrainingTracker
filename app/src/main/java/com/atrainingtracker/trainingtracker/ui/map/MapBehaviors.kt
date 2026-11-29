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
            val needsRefit = initialBounds != lastFittedExplicitBounds || (boundsFocusTrigger > 0L && boundsFocusTrigger != lastTrigger)
            if (needsRefit) {
                val padding = (40 * context.resources.displayMetrics.density).toInt()
                try {
                    val update = CameraUpdateFactory.newLatLngBounds(initialBounds, padding)
                    if (lastFittedExplicitBounds == null) {
                        cameraPositionState.move(update)
                    } else {
                        cameraPositionState.animate(update, 600)
                    }
                    lastFittedExplicitBounds = initialBounds
                    lastTrigger = boundsFocusTrigger
                    hasFittedInitialBounds = true
                    return@LaunchedEffect
                } catch (e: Exception) {
                    // Map layout may not have occurred yet; retry when isMapLoaded becomes true
                }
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
                if (userPos == null) return false
                val results = FloatArray(1)
                android.location.Location.distanceBetween(
                    userPos.latitude, userPos.longitude,
                    target.latitude, target.longitude,
                    results
                )
                return results[0] < maxDistanceMeters
            }

            when (zoomFocus) {
                MapZoomFocus.TRACK_AND_MARKERS, MapZoomFocus.FIT_PRIMARY -> {
                    // Optimized: Use persisted bounds where available
                    tracks.forEach { track ->
                        if (track.minLat != null && track.maxLat != null && track.minLng != null && track.maxLng != null) {
                            if (GeoUtils.isValidGpsCoordinate(track.minLat, track.minLng) &&
                                GeoUtils.isValidGpsCoordinate(track.maxLat, track.maxLng)
                            ) {
                                builder.include(LatLng(track.minLat, track.minLng))
                                builder.include(LatLng(track.maxLat, track.maxLng))
                                hasPoints = true
                            }
                        } else {
                            // Fallback for legacy
                            track.path.forEach { point ->
                                if (GeoUtils.isValidGpsCoordinate(point.latLng.latitude, point.latLng.longitude)) {
                                    builder.include(point.latLng)
                                    hasPoints = true
                                }
                            }
                        }
                    }
                    markers.forEach { marker ->
                        if (GeoUtils.isValidGpsCoordinate(marker.position.latitude, marker.position.longitude)) {
                            builder.include(marker.position)
                            hasPoints = true
                        }
                    }
                    
                    if (zoomFocus == MapZoomFocus.FIT_PRIMARY) {
                        segments.forEach { segment ->
                            if (segment.minLat != null && segment.maxLat != null && segment.minLng != null && segment.maxLng != null) {
                                builder.include(LatLng(segment.minLat, segment.minLng))
                                builder.include(LatLng(segment.maxLat, segment.maxLng))
                                hasPoints = true
                            } else {
                                segment.path.forEach { builder.include(it.latLng); hasPoints = true }
                            }
                        }
                        routes.forEach { route ->
                            if (route.minLat != null && route.maxLat != null && route.minLng != null && route.maxLng != null) {
                                builder.include(LatLng(route.minLat, route.minLng))
                                builder.include(LatLng(route.maxLat, route.maxLng))
                                hasPoints = true
                            } else {
                                route.path.forEach { builder.include(it.latLng); hasPoints = true }
                            }
                        }
                    }
                }
                MapZoomFocus.LOCAL_SEGMENTS -> {
                    segments.forEach { segment ->
                        val firstPoint = segment.path.firstOrNull()
                        if (firstPoint != null && isLocal(firstPoint.latLng)) {
                            hasPoints = true
                            segment.path.forEach { builder.include(it.latLng) }
                        }
                    }
                }
                MapZoomFocus.LOCAL_ROUTES -> {
                    routes.forEach { route ->
                        val firstPoint = route.path.firstOrNull()
                        if (firstPoint != null && isLocal(firstPoint.latLng)) {
                            hasPoints = true
                            route.path.forEach { builder.include(it.latLng) }
                        }
                    }
                }
                else -> {}
            }

            if (hasPoints) {
                val padding = (40 * context.resources.displayMetrics.density).toInt()
                try {
                    cameraPositionState.move(CameraUpdateFactory.newLatLngBounds(builder.build(), padding))
                    hasFittedInitialBounds = true
                } catch (e: Exception) {
                    // Silently fail if map not laid out
                }
            } else if (currentLocation != null && userPos != null) {
                cameraPositionState.move(CameraUpdateFactory.newLatLngZoom(userPos, MapInitialLocationResolver.DEFAULT_INITIAL_ZOOM))
                hasFittedInitialBounds = true
            }
        }
    }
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
    maxZoom: Float = 21.0f
): Float {
    if (!speedZoomEnabled) {
        return baseZoom.coerceIn(minZoom, maxZoom)
    }
    val speedKmh = (speedMps * 3.6f).coerceAtLeast(0.0f)
    if (speedKmh <= 20.0f) {
        val zoomSlope = (baseZoom - cruisingZoom) / 20.0f
        return (baseZoom - zoomSlope * speedKmh).coerceIn(minZoom, maxZoom)
    } else {
        val logScale = (baseZoom - cruisingZoom) / 2.0f
        val logDelta = logScale * (kotlin.math.ln(speedKmh / 20.0f) / kotlin.math.ln(2.0f))
        val rawZoom = cruisingZoom - logDelta
        return rawZoom.coerceIn(minZoom, maxZoom)
    }
}

/**
 * Calculates the forward lookahead camera target coordinate in follow-me mode (REQ-MAP-046 / REQ-MAP-048 / Rule 33).
 *
 * Rather than shifting the viewport via competing GoogleMap content padding (which conflicts with
 * CameraPosition.builder().target(currentLocation) during camera animations), this function projects
 * the camera focal center ahead of the athlete along [bearing] so the athlete is anchored stably
 * in the lower portion of the screen without oscillation or jitter.
 *
 * Compensates for 3D perspective pitch tilt foreshortening so that slider adjustments from 10% to 50%
 * produce visually distinct, proportional changes in the athlete's screen position across all tilt angles.
 */
fun calculateFollowMeCameraTarget(
    currentLocation: LatLng,
    bearing: Float,
    zoom: Float,
    lookaheadPaddingPercent: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT,
    viewportHeightDp: Float = 0f,
    tiltAngle: Float = 0f
): LatLng {
    if (lookaheadPaddingPercent <= 0f || viewportHeightDp <= 0f) {
        return currentLocation
    }
    val latRad = Math.toRadians(currentLocation.latitude)
    val metersPerDp = (156543.03392 * Math.cos(latRad) / Math.pow(2.0, zoom.toDouble())).toFloat()
    val offsetFraction = (lookaheadPaddingPercent / 100f) * 0.6f
    val clampedTilt = tiltAngle.toDouble().coerceIn(0.0, 70.0)
    val tiltFactor = Math.cos(Math.toRadians(clampedTilt)).toFloat().coerceAtLeast(0.34f)
    val offsetMeters = (viewportHeightDp * offsetFraction * metersPerDp) / tiltFactor
    return SphericalUtil.computeOffset(currentLocation, offsetMeters.toDouble(), bearing.toDouble())
}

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
 * Pure, deterministic step function for Follow-Me camera smoothing (REQ-MAP-049 / REQ-MAP-050 / REQ-MAP-052.2 / ATT-3775).
 *
 * Steps [currentFilteredBearing] along the shortest angular arc in [-180, 180] and [currentFilteredSpeed]
 * via exponential moving average, snapping directly to [targetBearing] / [targetSpeed] once within the
 * convergence tolerance (`< 0.5 deg` for bearing, `< 0.05 m/s` for speed) so steady-state inputs converge
 * completely without stalling inside the `0.10f` zoom hysteresis deadband.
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
    maxZoom: Float = 21.0f,
    speedSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
    bearingSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA
): FollowMeSmoothingStep {
    val bAlpha = bearingSmoothingAlpha.coerceIn(
        TuningPreferencesDefaults.MIN_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA,
        TuningPreferencesDefaults.MAX_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA
    )
    val normalizedTargetBearing = ((targetBearing % 360f) + 360f) % 360f
    var diff = normalizedTargetBearing - currentFilteredBearing
    while (diff < -180f) diff += 360f
    while (diff > 180f) diff -= 360f

    val nextFilteredBearing = if (kotlin.math.abs(diff) < 0.5f) {
        normalizedTargetBearing
    } else {
        ((currentFilteredBearing + bAlpha * diff) % 360f + 360f) % 360f
    }
    var remainingBearingDiff = normalizedTargetBearing - nextFilteredBearing
    while (remainingBearingDiff < -180f) remainingBearingDiff += 360f
    while (remainingBearingDiff > 180f) remainingBearingDiff -= 360f
    val bearingConverged = kotlin.math.abs(remainingBearingDiff) < 0.5f

    val sAlpha = speedSmoothingAlpha.coerceIn(
        TuningPreferencesDefaults.MIN_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA,
        TuningPreferencesDefaults.MAX_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA
    )
    val sanitizedTargetSpeed = targetSpeed.coerceAtLeast(0f)
    val steppedSpeed = currentFilteredSpeed + sAlpha * (sanitizedTargetSpeed - currentFilteredSpeed)
    val speedConverged = kotlin.math.abs(sanitizedTargetSpeed - steppedSpeed) < 0.05f
    val nextFilteredSpeed = if (speedConverged) sanitizedTargetSpeed else steppedSpeed

    val targetZoom = calculateFollowMeTargetZoom(
        speedMps = nextFilteredSpeed,
        baseZoom = baseZoom,
        speedZoomEnabled = speedZoomEnabled,
        cruisingZoom = cruisingZoom,
        minZoom = minZoom,
        maxZoom = maxZoom
    )
    val zoomDelta = kotlin.math.abs(targetZoom - currentActiveZoom)
    val nextActiveZoom = if (zoomDelta >= 0.10f || (speedConverged && zoomDelta >= 0.01f)) {
        targetZoom
    } else {
        currentActiveZoom
    }

    return FollowMeSmoothingStep(
        filteredSpeed = nextFilteredSpeed,
        filteredBearing = if (bearingConverged) normalizedTargetBearing else nextFilteredBearing,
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
    var filteredBearing by remember { mutableFloatStateOf(restoredCameraState?.cameraPosition?.bearing ?: bearing) }
    var filteredSpeed by remember { mutableFloatStateOf(restoredCameraState?.lastFollowMeSpeed ?: speed) }
    var activeZoom by remember { mutableFloatStateOf(initialActiveZoom) }
    var previousZoomFocus by remember { mutableStateOf(zoomFocus) }
    var hasAppliedInitialCamera by remember {
        mutableStateOf(isRestoredFollowMeMatch(restoredCameraState, currentLocation, bearing, speed))
    }
    var skipRestoredSnapshotMatch by remember { mutableStateOf(hasAppliedInitialCamera) }

    LaunchedEffect(zoomFocus) {
        if (previousZoomFocus != MapZoomFocus.FOLLOW_ME && zoomFocus == MapZoomFocus.FOLLOW_ME) {
            filteredBearing = bearing
            filteredSpeed = speed
            activeZoom = baseZoom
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
        if (zoomFocus == MapZoomFocus.FOLLOW_ME && currentLocation != null && !shouldSkip) {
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
                val effectiveTilt = tiltAngle.coerceIn(0f, 70f)
                val cameraTarget = calculateFollowMeCameraTarget(
                    currentLocation = currentLocation,
                    bearing = filteredBearing,
                    zoom = step.effectiveZoom,
                    lookaheadPaddingPercent = lookaheadPaddingPercent,
                    viewportHeightDp = viewportHeightDp,
                    tiltAngle = effectiveTilt
                )
                val targetCameraPosition = CameraPosition.builder()
                    .target(cameraTarget)
                    .bearing(filteredBearing)
                    .zoom(step.effectiveZoom)
                    .tilt(effectiveTilt)
                    .build()
                try {
                    applyFollowMeCameraUpdate(cameraPositionState, targetCameraPosition, hasAppliedInitialCamera)
                    hasAppliedInitialCamera = true
                } catch (e: Exception) {
                    Log.e("FollowMeController", "Error updating camera position", e)
                }

                if (!step.isConverged) kotlinx.coroutines.delay(1000L)
            } while (!step.isConverged)
        }
    }

    return filteredBearing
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
            if (point.latLng.latitude != 0.0 || point.latLng.longitude != 0.0) {
                val projection = cameraPositionState.projection
                val bounds = projection?.visibleRegion?.latLngBounds

                if (bounds != null) {
                    val latPadding = (bounds.northeast.latitude - bounds.southwest.latitude) * 0.2
                    val lngPadding = (bounds.northeast.longitude - bounds.southwest.longitude) * 0.2

                    val safeBounds = LatLngBounds(
                        LatLng(bounds.southwest.latitude + latPadding, bounds.southwest.longitude + lngPadding),
                        LatLng(bounds.northeast.latitude - latPadding, bounds.northeast.longitude - lngPadding)
                    )

                    if (!safeBounds.contains(point.latLng)) {
                        cameraPositionState.animate(
                            CameraUpdateFactory.newLatLng(point.latLng),
                            300
                        )
                    }
                }
            }
        }
    }
}
