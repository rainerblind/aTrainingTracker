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

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates in-ride fork-in-the-road decision alerts and autonomous route snapping.
 * Conforms to REQ-MAP-031, REQ-MAP-038, REQ-MAP-041, and REQ-MAP-086.3.
 */
class ForkNavigationRepository internal constructor(
    private val routesRepository: RoutesRepository,
    private val banalRepository: BANALServiceRepository? = null,
    private val tuningPreferencesDataStore: TuningPreferencesDataStore? = null,
    private val clockProvider: () -> Long = ClockDevice::getMonotonicTimeMs,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + createExceptionHandler()
    )
) {
    private val stateLock = Any()
    private val _forkDecisionState = MutableStateFlow<ForkDecisionState?>(null)
    val forkDecisionState: StateFlow<ForkDecisionState?> = _forkDecisionState.asStateFlow()
    @Volatile
    @VisibleForTesting
    var autoFollowUniqueRouteEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED
    private var dismissedForkCoordinate: LatLng? = null
    private var dismissedForkRouteIds: Set<Long> = emptySet()
    private var lastSearchTimeMs: Long = Long.MIN_VALUE
    private var lastSearchPos: LatLng? = null
    private var previousTrackNonEmpty: Boolean? = null
    private val isFullyWired: Boolean get() = banalRepository != null && tuningPreferencesDataStore != null

    init {
        tuningPreferencesDataStore?.let { ds ->
            scope.launch {
                ds.tuningConfigFlow.collect { autoFollowUniqueRouteEnabled = it.autoFollowUniqueRouteEnabled }
            }
        }
        banalRepository?.let { banal ->
            scope.launch {
                banal.currentTrack.collect { track ->
                    val isNonEmpty = track.isNotEmpty()
                    val prev = synchronized(stateLock) {
                        previousTrackNonEmpty.also { previousTrackNonEmpty = isNonEmpty }
                    }
                    if (prev == true && !isNonEmpty) {
                        resetSession()
                    } else if (prev == false && isNonEmpty) {
                        clearDismissalOnly()
                    }
                }
            }
            scope.launch {
                banal.currentLocation.collect { latLng ->
                    if (latLng != null) {
                        onLocationChanged(
                            currentPos = latLng,
                            recentHistory = extractRecentHistoryWindow(banal.currentTrack.value),
                            activeSportType = banal.bSportType.value
                        )
                    }
                }
            }
        }
    }

    /**
     * Evaluates candidates, proximity alerts, and autonomous binding on location updates,
     * throttling quiescent tracking with a monotonic clock (REQ-MAP-038, REQ-MAP-086.3).
     */
    fun onLocationChanged(
        currentPos: LatLng,
        recentHistory: List<LatLng>? = null,
        activeSportType: BSportType? = null,
        currentTimeMs: Long = clockProvider()
    ) {
        if (!currentPos.latitude.isFinite() || !currentPos.longitude.isFinite()) return
        val selectedRoutes = if (routesRepository.activeNavigatedRouteId.value == null) {
            routesRepository.allRoutes.value.filter { it.summary.isSelected }
        } else {
            emptyList()
        }
        if (selectedRoutes.size < 2) clearActiveAlertAndDismissal()
        else evaluateSelectedRoutes(selectedRoutes, currentPos, recentHistory, activeSportType, currentTimeMs)
    }

    private fun evaluateSelectedRoutes(
        selectedRoutes: List<RouteWithPath>,
        currentPos: LatLng,
        recentHistory: List<LatLng>?,
        activeSportType: BSportType?,
        currentTimeMs: Long
    ) {
        val activeState = checkThrottleAndSnapshotActiveState(currentPos, currentTimeMs)
        if (activeState === THROTTLED_SENTINEL) return
        val currentAlert = activeState as? ForkDecisionState
        val candidates = ForkRouteMatcher.findCandidateRoutes(
            allRoutes = selectedRoutes,
            currentPos = currentPos,
            recentHistory = recentHistory,
            activeSportType = activeSportType,
            requireSelected = true
        )
        if (currentAlert == null || !handleActiveForkProgress(currentAlert, candidates, currentPos)) {
            applyDetectedForkState(RouteDivergenceDetector.detectDivergence(candidates, currentPos))
        }
    }

    /** Manually binds a route choice selected by the athlete and clears alert & dismissal state. */
    fun selectRouteManually(routeId: Long) {
        clearActiveAlertAndDismissal()
        routesRepository.setActiveNavigatedRoute(routeId, isAutoSelected = false)
    }

    /** Dismisses only the currently active fork card without latching permanently (REQ-MAP-086.3). */
    fun dismissPrompt() {
        synchronized(stateLock) {
            val active = _forkDecisionState.value
            if (active != null) {
                dismissedForkCoordinate = active.divergenceCoordinate
                dismissedForkRouteIds = active.branches.map { it.routeId }.toSet()
            }
            _forkDecisionState.value = null
        }
    }

    /** Resets per-session dismissal, throttling, and active alert state at workout boundaries. */
    fun resetSession() {
        synchronized(stateLock) {
            dismissedForkCoordinate = null
            dismissedForkRouteIds = emptySet()
            lastSearchTimeMs = Long.MIN_VALUE
            lastSearchPos = null
            _forkDecisionState.value = null
        }
    }

    @VisibleForTesting
    fun cancelScope() = scope.cancel()

    private fun clearDismissalOnly() = synchronized(stateLock) {
        dismissedForkCoordinate = null
        dismissedForkRouteIds = emptySet()
    }

    private fun clearActiveAlertAndDismissal() = synchronized(stateLock) {
        dismissedForkCoordinate = null
        dismissedForkRouteIds = emptySet()
        if (_forkDecisionState.value != null) _forkDecisionState.value = null
    }

    private fun checkThrottleAndSnapshotActiveState(
        currentPos: LatLng,
        currentTimeMs: Long
    ): Any? = synchronized(stateLock) {
        val activeState = _forkDecisionState.value
        val prevPos = lastSearchPos
        if (activeState == null && prevPos != null && lastSearchTimeMs != Long.MIN_VALUE) {
            val elapsedMs = currentTimeMs - lastSearchTimeMs
            val distMoved = GeoUtils.haversineDistanceMeters(
                prevPos.latitude, prevPos.longitude, currentPos.latitude, currentPos.longitude
            )
            if (elapsedMs in 0L until QUIESCENT_THROTTLE_INTERVAL_MS &&
                distMoved < QUIESCENT_THROTTLE_DISTANCE_METERS
            ) {
                return@synchronized THROTTLED_SENTINEL
            }
        }
        lastSearchTimeMs = currentTimeMs
        lastSearchPos = currentPos
        activeState
    }

    private fun handleActiveForkProgress(
        activeState: ForkDecisionState,
        candidates: List<RouteWithPath>,
        currentPos: LatLng
    ): Boolean {
        val chosenRoute = findUniquelyChosenBranch(activeState, candidates, currentPos)
        if (chosenRoute != null) {
            clearActiveAlertAndDismissal()
            if (autoFollowUniqueRouteEnabled) {
                routesRepository.setActiveNavigatedRoute(chosenRoute.summary.id, isAutoSelected = true)
            }
            return true
        }
        val allDeviated = candidates.isNotEmpty() && candidates.all { route ->
            ForkRouteMatcher.projectOntoPolyline(currentPos, route.path).crossTrackDistanceMeters >
                AUTO_BIND_MIN_CROSS_TRACK_ALTERNATIVE_METERS
        }
        if (allDeviated) clearActiveAlertAndDismissal()
        return allDeviated
    }

    private fun findUniquelyChosenBranch(
        activeState: ForkDecisionState,
        candidates: List<RouteWithPath>,
        currentPos: LatLng
    ): RouteWithPath? {
        val chosenRoute = candidates.firstOrNull { route ->
            val proj = ForkRouteMatcher.projectOntoPolyline(currentPos, route.path)
            val forkProj = ForkRouteMatcher.projectOntoPolyline(activeState.divergenceCoordinate, route.path)
            (proj.alongTrackDistance - forkProj.alongTrackDistance) >= AUTO_BIND_MIN_DISTANCE_PAST_FORK_METERS &&
                proj.crossTrackDistanceMeters < AUTO_BIND_MAX_CROSS_TRACK_CHOSEN_METERS
        } ?: return null

        val otherCandidates = candidates.filter { it.summary.id != chosenRoute.summary.id }
        val alternativesFar = otherCandidates.isEmpty() || otherCandidates.all { other ->
            ForkRouteMatcher.projectOntoPolyline(currentPos, other.path).crossTrackDistanceMeters >
                AUTO_BIND_MIN_CROSS_TRACK_ALTERNATIVE_METERS
        }
        return if (alternativesFar) chosenRoute else null
    }

    private fun applyDetectedForkState(detected: ForkDecisionState?) = synchronized(stateLock) {
        if (detected == null || !isSameDismissedForkLocked(detected)) {
            dismissedForkCoordinate = null
            dismissedForkRouteIds = emptySet()
            _forkDecisionState.value = detected
        } else _forkDecisionState.value = null
    }

    private fun isSameDismissedForkLocked(detected: ForkDecisionState): Boolean {
        val dismissedCoord = dismissedForkCoordinate ?: return false
        val dist = if (detected.branches.map { it.routeId }.toSet() == dismissedForkRouteIds) {
            GeoUtils.haversineDistanceMeters(
                dismissedCoord.latitude, dismissedCoord.longitude,
                detected.divergenceCoordinate.latitude, detected.divergenceCoordinate.longitude
            )
        } else Double.NaN
        return dist.isFinite() && dist <= FORK_IDENTITY_TOLERANCE_METERS
    }

    companion object {
        private const val TAG = "ForkNavigationRepo"
        private val THROTTLED_SENTINEL = Any()
        const val AUTO_BIND_MIN_DISTANCE_PAST_FORK_METERS = 50.0
        const val AUTO_BIND_MAX_CROSS_TRACK_CHOSEN_METERS = 25.0
        const val AUTO_BIND_MIN_CROSS_TRACK_ALTERNATIVE_METERS = 50.0
        const val QUIESCENT_THROTTLE_INTERVAL_MS = 3000L
        const val QUIESCENT_THROTTLE_DISTANCE_METERS = 20.0
        const val FORK_IDENTITY_TOLERANCE_METERS = 100.0
        const val RECENT_HISTORY_WINDOW_METERS = 350.0
        const val RECENT_HISTORY_MAX_POINTS = 60
        @Volatile
        private var instance: ForkNavigationRepository? = null

        private fun createExceptionHandler(): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (Build.VERSION.SDK_INT != 0) Log.e(TAG, "Uncaught coroutine exception", throwable)
            }

        /** Extracts a bounded trailing outbound window (~350 m, max 60 pts) for mid-ride join safety. */
        @VisibleForTesting
        internal fun extractRecentHistoryWindow(track: List<LatLng>): List<LatLng>? {
            if (track.isEmpty()) return null
            var accumulated = 0.0
            var startIdx = track.lastIndex
            var count = 1
            while (startIdx > 0 && count < RECENT_HISTORY_MAX_POINTS && accumulated < RECENT_HISTORY_WINDOW_METERS) {
                val curr = track[startIdx]
                val prev = track[startIdx - 1]
                val step = GeoUtils.haversineDistanceMeters(
                    prev.latitude, prev.longitude, curr.latitude, curr.longitude
                )
                if (step.isFinite() && step > 0.0) accumulated += step
                startIdx--
                count++
            }
            return track.subList(startIdx, track.size).toList()
        }

        fun getInstance(context: Context): ForkNavigationRepository {
            val existing = instance
            if (existing != null && existing.isFullyWired) return existing
            return synchronized(this) {
                val current = instance
                if (current != null && current.isFullyWired) current else {
                    current?.cancelScope()
                    val appContext = context.applicationContext
                    ForkNavigationRepository(
                        routesRepository = RoutesRepository.getInstance(appContext),
                        banalRepository = BANALServiceRepository.getInstance(appContext),
                        tuningPreferencesDataStore = TuningPreferencesDataStore.getInstance(appContext)
                    ).also { instance = it }
                }
            }
        }

        /** Returns existing singleton if wired, or an uncached instance without poisoning singleton cache. */
        fun getInstance(routesRepository: RoutesRepository): ForkNavigationRepository =
            instance ?: ForkNavigationRepository(routesRepository)

        @VisibleForTesting
        fun resetForTesting(newInstance: ForkNavigationRepository? = null) = synchronized(this) {
            instance?.cancelScope()
            instance = newInstance
        }
    }
}
