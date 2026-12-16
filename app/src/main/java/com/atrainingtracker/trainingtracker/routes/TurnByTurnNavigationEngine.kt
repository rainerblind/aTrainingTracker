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

package com.atrainingtracker.trainingtracker.routes

import android.location.Location
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.PolylineProgressTracker
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Real-time navigation engine tracking athlete progress along an active route (REQ-MAP-028 / ATT-1450).
 *
 * Evaluates athlete GPS coordinates against the active route polyline to:
 * 1. Compute distance along route ($D_{\text{current}}$) and cross-track error ($D_{\text{cross}}$).
 * 2. Track approaching turn cues and countdown meters.
 * 3. Monitor corridor bounds to trigger off-route warnings and recoveries.
 */
class TurnByTurnNavigationEngine {

    companion object {
        private const val OFF_ROUTE_DEBOUNCE_FIXES = 3
        internal const val OFF_ROUTE_RECOVERY_RATIO = 0.6
        private const val CUE_PASS_OFFSET_METERS = 20.0
        private const val TURN_NOW_THRESHOLD_METERS = 25.0
    }

    private val _navigationState = MutableStateFlow(TurnNavigationState())
    val navigationState: StateFlow<TurnNavigationState> = _navigationState.asStateFlow()

    private var activeRoute: RouteWithPath? = null
    private var turnCues: List<TurnCue> = emptyList()
    private var lastSegmentIndex: Int? = null
    private var consecutiveOffRouteFixes: Int = 0
    private var isCurrentlyOffRoute: Boolean = false

    internal val currentSegmentIndex: Int?
        @Synchronized get() = lastSegmentIndex

    /**
     * Updates the currently active navigated route.
     * Extracts turn cues (or generates them geometrically) and resets state.
     */
    @Synchronized
    fun setActiveRoute(route: RouteWithPath?) {
        activeRoute = route
        lastSegmentIndex = null
        consecutiveOffRouteFixes = 0
        isCurrentlyOffRoute = false

        if (route == null || route.path.isEmpty()) {
            turnCues = emptyList()
            _navigationState.value = TurnNavigationState()
            return
        }

        turnCues = TurnCueDetector.extractOrDetectCues(route)
        _navigationState.value = TurnNavigationState(
            activeRouteId = route.summary.id,
            upcomingCue = turnCues.firstOrNull(),
            distanceToNextCueMeters = turnCues.firstOrNull()?.distanceFromStart ?: 0.0,
            totalCuesCount = turnCues.size
        )
    }

    /**
     * Evaluates athlete's current location against the route polyline.
     */
    @Synchronized
    fun onLocationChanged(
        location: Location,
        tuningConfig: TuningConfig = TuningConfig()
    ): TurnNavigationState {
        return onLocationChanged(location.latitude, location.longitude, tuningConfig)
    }

    @Synchronized
    fun onLocationChanged(
        latLng: LatLng,
        tuningConfig: TuningConfig = TuningConfig()
    ): TurnNavigationState {
        return onLocationChanged(latLng.latitude, latLng.longitude, tuningConfig)
    }

    @Synchronized
    fun onLocationChanged(
        locLat: Double,
        locLng: Double,
        tuningConfig: TuningConfig = TuningConfig()
    ): TurnNavigationState {
        val route = activeRoute ?: return TurnNavigationState()
        val path = route.path
        if (path.isEmpty()) return TurnNavigationState()
        if (!locLat.isFinite() || !locLng.isFinite()) return _navigationState.value

        val offRouteCorridorMeters = resolveCorridorThreshold(tuningConfig.offRouteCorridorThresholdMeters)
        val projection = PolylineProgressTracker.projectLocation(
            path = path,
            location = LatLng(locLat, locLng),
            lastSegmentIndex = if (isCurrentlyOffRoute) null else lastSegmentIndex,
            maxCorridorMeters = offRouteCorridorMeters
        ) ?: return _navigationState.value

        val currentDist = resolveCurrentDistance(path, projection.alongTrackDistance)
        val crossTrackDist = projection.crossTrackDistanceMeters.takeIf { it.isFinite() } ?: Double.MAX_VALUE
        updateOffRouteState(crossTrackDist, offRouteCorridorMeters, projection.segmentIndex)

        val remainingCues = turnCues.filter { it.distanceFromStart >= (currentDist - CUE_PASS_OFFSET_METERS) }
        val upcomingCue = remainingCues.firstOrNull()
        val distToCue = upcomingCue?.let { (it.distanceFromStart - currentDist).coerceAtLeast(0.0) } ?: 0.0
        val countdownThreshold = resolveCountdownThreshold(tuningConfig.turnCueCountdownDistanceMeters)

        val newState = TurnNavigationState(
            activeRouteId = route.summary.id,
            upcomingCue = upcomingCue,
            distanceToNextCueMeters = distToCue,
            isApproaching = upcomingCue != null && distToCue <= countdownThreshold,
            isTurnNow = upcomingCue != null && distToCue <= TURN_NOW_THRESHOLD_METERS,
            isOffRoute = isCurrentlyOffRoute,
            crossTrackDistanceMeters = crossTrackDist,
            passedCuesCount = turnCues.size - remainingCues.size,
            totalCuesCount = turnCues.size
        )

        _navigationState.value = newState
        return newState
    }

    private fun resolveCorridorThreshold(raw: Float): Double =
        if (raw.isFinite() && raw > 0f) raw.toDouble()
        else TuningPreferencesDefaults.OFF_ROUTE_CORRIDOR_THRESHOLD_METERS.toDouble()

    private fun resolveCountdownThreshold(raw: Float): Double =
        if (raw.isFinite() && raw >= 0f) raw.toDouble()
        else TuningPreferencesDefaults.TURN_CUE_COUNTDOWN_DISTANCE_METERS.toDouble()

    private fun resolveCurrentDistance(path: List<PathPoint>, alongTrackDistance: Double): Double {
        val originDist = path.first().distance.takeIf { it.isFinite() } ?: 0.0
        val safeTotalDist = path.last().distance.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val alongTrack = alongTrackDistance.takeIf { it.isFinite() } ?: 0.0
        val rawCurrentDist = originDist + alongTrack
        return if (rawCurrentDist.isFinite()) rawCurrentDist.coerceIn(0.0, safeTotalDist) else 0.0
    }

    private fun updateOffRouteState(crossTrackDist: Double, corridorMeters: Double, segmentIndex: Int) {
        if (crossTrackDist > corridorMeters) {
            consecutiveOffRouteFixes++
            if (consecutiveOffRouteFixes >= OFF_ROUTE_DEBOUNCE_FIXES) {
                isCurrentlyOffRoute = true
                lastSegmentIndex = null
            }
            return
        }
        consecutiveOffRouteFixes = 0
        if (!isCurrentlyOffRoute || crossTrackDist <= corridorMeters * OFF_ROUTE_RECOVERY_RATIO) {
            isCurrentlyOffRoute = false
            lastSegmentIndex = segmentIndex
        }
    }
}
