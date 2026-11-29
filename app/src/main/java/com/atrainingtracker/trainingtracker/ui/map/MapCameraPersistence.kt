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

import androidx.compose.runtime.Immutable
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlin.math.abs
import kotlin.math.min

private const val COORD_MATCH_EPSILON = 1e-6
private const val TELEMETRY_MATCH_EPSILON = 0.01f
private const val FULL_CIRCLE_DEGREES = 360f
private const val MAX_FOLLOW_ME_TILT_DEGREES = 70f

/**
 * Per-tab camera snapshot preserved across inactive-tab [CleanupMapView] teardowns (`REQ-STB-032`, `ATT-9907`).
 */
@Immutable
data class SavedMapCameraState(
    val cameraPosition: CameraPosition,
    val lastFollowMeLocation: LatLng? = null,
    val lastFollowMeBearing: Float? = null,
    val lastFollowMeSpeed: Float? = null
) {
    /**
     * Returns `true` when [location], [bearing], and [speed] match the Follow-Me inputs active at capture time.
     */
    fun matchesFollowMeInputs(location: LatLng?, bearing: Float, speed: Float): Boolean {
        val prevLoc = lastFollowMeLocation
        val prevBearing = lastFollowMeBearing
        val prevSpeed = lastFollowMeSpeed
        return if (location == null || prevLoc == null) {
            false
        } else if (prevBearing == null || prevSpeed == null) {
            false
        } else {
            val latMatches = abs(location.latitude - prevLoc.latitude) <= COORD_MATCH_EPSILON
            val lngMatches = abs(location.longitude - prevLoc.longitude) <= COORD_MATCH_EPSILON
            val rawBearingDiff = abs(normalizeBearingDegrees(bearing) - normalizeBearingDegrees(prevBearing))
            val bearingDiff = min(rawBearingDiff, FULL_CIRCLE_DEGREES - rawBearingDiff)
            val speedMatches = speed.isFinite() && abs(speed - prevSpeed) <= TELEMETRY_MATCH_EPSILON
            latMatches && lngMatches && bearingDiff <= TELEMETRY_MATCH_EPSILON && speedMatches
        }
    }
}

internal fun normalizeBearingDegrees(bearing: Float): Float =
    if (!bearing.isFinite()) 0f else ((bearing % FULL_CIRCLE_DEGREES) + FULL_CIRCLE_DEGREES) % FULL_CIRCLE_DEGREES

/**
 * Validates [position] so premature teardowns never overwrite a valid saved camera with `(0, 0) zoom 0`.
 */
fun isPersistableCameraPosition(position: CameraPosition?): Boolean =
    position != null &&
        position.zoom.isFinite() &&
        position.zoom > 0f &&
        position.tilt.isFinite() &&
        position.bearing.isFinite() &&
        MapInitialLocationResolver.isValidCoordinate(position.target)

/**
 * Resolves the Frame-0 initial [CameraPosition] for `rememberCameraPositionState` and [GoogleMapOptions.camera]
 * (`REQ-STB-032.2`, `ATT-9907`).
 */
@Suppress("LongParameterList")
fun resolveInitialCameraPosition(
    zoomFocus: MapZoomFocus,
    initialBounds: LatLngBounds?,
    initialLocation: LatLng,
    currentLocation: LatLng?,
    userBearing: Float = 0f,
    userSpeed: Float = 0f,
    savedCameraState: SavedMapCameraState? = null,
    baseZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM,
    speedZoomEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED,
    cruisingZoom: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM,
    tiltAngle: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE
): CameraPosition? = when {
    initialBounds != null && zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS -> null
    savedCameraState != null && isPersistableCameraPosition(savedCameraState.cameraPosition) ->
        resolveRestoredCameraPosition(zoomFocus, savedCameraState, currentLocation, userBearing, userSpeed)
    initialBounds == null -> resolveFreshInitialCameraPosition(
        zoomFocus, initialLocation, currentLocation, userBearing, userSpeed,
        baseZoom, speedZoomEnabled, cruisingZoom, tiltAngle
    )
    else -> null
}

private fun resolveRestoredCameraPosition(
    zoomFocus: MapZoomFocus,
    savedCameraState: SavedMapCameraState,
    currentLocation: LatLng?,
    userBearing: Float,
    userSpeed: Float
): CameraPosition {
    val hasMovedLiveFix = zoomFocus == MapZoomFocus.FOLLOW_ME &&
        currentLocation != null &&
        MapInitialLocationResolver.isValidCoordinate(currentLocation) &&
        !savedCameraState.matchesFollowMeInputs(currentLocation, userBearing, userSpeed)
    return if (hasMovedLiveFix) {
        CameraPosition.Builder()
            .target(currentLocation)
            .zoom(savedCameraState.cameraPosition.zoom)
            .tilt(savedCameraState.cameraPosition.tilt)
            .bearing(normalizeBearingDegrees(userBearing))
            .build()
    } else {
        savedCameraState.cameraPosition
    }
}

@Suppress("LongParameterList")
private fun resolveFreshInitialCameraPosition(
    zoomFocus: MapZoomFocus,
    initialLocation: LatLng,
    currentLocation: LatLng?,
    userBearing: Float,
    userSpeed: Float,
    baseZoom: Float,
    speedZoomEnabled: Boolean,
    cruisingZoom: Float,
    tiltAngle: Float
): CameraPosition {
    val hasLiveFix = currentLocation != null && MapInitialLocationResolver.isValidCoordinate(currentLocation)
    return if (zoomFocus == MapZoomFocus.FOLLOW_ME && hasLiveFix) {
        val followZoom = calculateFollowMeTargetZoom(
            speedMps = userSpeed,
            baseZoom = baseZoom,
            speedZoomEnabled = speedZoomEnabled,
            cruisingZoom = cruisingZoom
        )
        CameraPosition.Builder()
            .target(currentLocation)
            .zoom(followZoom)
            .tilt(tiltAngle.coerceIn(0f, MAX_FOLLOW_ME_TILT_DEGREES))
            .bearing(normalizeBearingDegrees(userBearing))
            .build()
    } else {
        CameraPosition.fromLatLngZoom(initialLocation, MapInitialLocationResolver.DEFAULT_INITIAL_ZOOM)
    }
}

/**
 * Builds [GoogleMapOptions] pre-seeded with [initialCameraPosition] so native [CleanupMapView]
 * renders at the exact target viewport on Frame 0 (`REQ-STB-032.2`, `ATT-9907`).
 */
fun createInitialGoogleMapOptions(initialCameraPosition: CameraPosition?): GoogleMapOptions =
    GoogleMapOptions().apply {
        if (initialCameraPosition != null) camera(initialCameraPosition)
    }
