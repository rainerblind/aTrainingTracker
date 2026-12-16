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
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates return navigation, "Take Me Home" destination resolution,
 * corridor snapping, and dynamic elevation-aware ETA calculation
 * (REQ-MAP-029, REQ-MAP-039, REQ-MAP-086.1).
 */
class ReturnNavigationRepository internal constructor(
    private val context: Context,
    private val routesRepository: RoutesRepository,
    private val banalRepository: BANALServiceRepository,
    private val knownLocationsManager: KnownLocationsDatabaseManager =
        KnownLocationsDatabaseManager.getInstance(context),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + computationDispatcher + createExceptionHandler()
    )
) {

    private val stateLock = Any()

    private val _navigationState = MutableStateFlow(ReturnNavigationState())
    val navigationState: StateFlow<ReturnNavigationState> = _navigationState.asStateFlow()

    private var isTakeMeHomeMode: Boolean = false
    private var isReverseReturn: Boolean = false
    private var isDismissed: Boolean = false
    private var stateGeneration: Long = 0L

    private var cachedHomeDestination: HomeDestination? = null
    private var currentActiveRoute: RouteWithPath? = null
    private var allSavedRoutes: List<RouteWithPath> = emptyList()

    private data class NavigationSnapshot(
        val generation: Long,
        val takeMeHomeMode: Boolean,
        val reverseReturn: Boolean,
        val homeDestination: HomeDestination?,
        val activeRoute: RouteWithPath?,
        val savedRoutes: List<RouteWithPath>
    )

    init {
        scope.launch(computationDispatcher) {
            combine(
                routesRepository.activeNavigatedRouteId,
                routesRepository.allRoutes
            ) { activeId, allRoutes ->
                Pair(allRoutes, allRoutes.find { it.summary.id == activeId })
            }.collect { (allRoutes, activeRoute) ->
                val generation = synchronized(stateLock) {
                    allSavedRoutes = allRoutes
                    currentActiveRoute = activeRoute
                    if (activeRoute == null) isReverseReturn = false
                    stateGeneration
                }
                recalculateNavigationMetrics(expectedGeneration = generation)
            }
        }
        scope.launch(computationDispatcher) {
            banalRepository.currentLocation.collect { latLng ->
                if (latLng != null) {
                    val generation = synchronized(stateLock) { stateGeneration }
                    recalculateNavigationMetrics(currentLocation = latLng, expectedGeneration = generation)
                }
            }
        }
    }

    /** Activates "Take Me Home" asynchronously off Main, loading Home on [ioDispatcher]. */
    fun startTakeMeHome() {
        val generation = synchronized(stateLock) {
            isTakeMeHomeMode = true
            isDismissed = false
            ++stateGeneration
        }
        scope.launch(computationDispatcher) {
            val resolvedHome = loadHomeDestinationOffMain()
            val shouldRecalculate = synchronized(stateLock) {
                if (stateGeneration != generation || !isTakeMeHomeMode) {
                    false
                } else {
                    cachedHomeDestination = resolvedHome
                    true
                }
            }
            if (shouldRecalculate) recalculateNavigationMetrics(expectedGeneration = generation)
        }
    }

    /** Deactivates "Take Me Home" mode and resets lifecycle state atomically (REQ-MAP-039). */
    fun stopTakeMeHome() {
        synchronized(stateLock) {
            isTakeMeHomeMode = false
            isReverseReturn = false
            isDismissed = false
            stateGeneration++
            _navigationState.value = ReturnNavigationState(isActive = false)
        }
    }

    /** Toggles or sets reverse return along the currently navigated route off Main. */
    fun setReverseReturn(reverse: Boolean) {
        val generation = synchronized(stateLock) {
            isReverseReturn = reverse
            ++stateGeneration
        }
        scope.launch(computationDispatcher) {
            recalculateNavigationMetrics(expectedGeneration = generation)
        }
    }

    /** Dismisses the HUD banner for the current tracking session without cancelling return mode. */
    fun dismissHud() {
        synchronized(stateLock) {
            isDismissed = true
            _navigationState.value = _navigationState.value.copy(isDismissed = true)
        }
    }

    /** Restores the HUD banner visibility. */
    fun restoreHud() {
        synchronized(stateLock) {
            isDismissed = false
            _navigationState.value = _navigationState.value.copy(isDismissed = false)
        }
    }

    private suspend fun recalculateNavigationMetrics(
        currentLocation: LatLng? = banalRepository.currentLocation.value,
        expectedGeneration: Long? = null
    ) {
        val snapshot = synchronized(stateLock) {
            NavigationSnapshot(
                generation = stateGeneration,
                takeMeHomeMode = isTakeMeHomeMode,
                reverseReturn = isReverseReturn,
                homeDestination = cachedHomeDestination,
                activeRoute = currentActiveRoute,
                savedRoutes = allSavedRoutes
            )
        }
        if (expectedGeneration != null && snapshot.generation != expectedGeneration) return

        // Short-circuit inactive mode BEFORE any lazy home-location SQLite lookup (REQ-MAP-039, REQ-MAP-086.1)
        if (!snapshot.takeMeHomeMode || currentLocation == null) {
            publishStateIfCurrent(snapshot.generation, ReturnNavigationState(isActive = false))
        } else {
            val resolvedHome = snapshot.homeDestination ?: loadHomeDestinationOffMain().also { loaded ->
                synchronized(stateLock) {
                    if (stateGeneration == snapshot.generation && isTakeMeHomeMode) {
                        cachedHomeDestination = loaded
                    }
                }
            }
            val activeRoute = snapshot.activeRoute?.takeIf { it.path.isNotEmpty() }
            val liveAltitude = banalRepository.currentAltitude.value?.takeIf { it.isFinite() }
            val snap = ReturnCorridorSnapper.snapToCorridor(
                currentLat = currentLocation.latitude,
                currentLng = currentLocation.longitude,
                currentAltitude = liveAltitude,
                activeRoute = activeRoute,
                homeDestination = resolvedHome,
                savedRoutes = snapshot.savedRoutes,
                forceReverseReturn = snapshot.reverseReturn,
                context = context
            )
            if (snap == null) {
                publishStateIfCurrent(snapshot.generation, ReturnNavigationState(isActive = false))
            } else {
                val eta = ElevationAwareEtaCalculator.calculateEta(
                    remainingDistanceMeters = snap.remainingDistanceMeters,
                    remainingClimbMeters = snap.remainingClimbMeters,
                    currentSpeedMps = banalRepository.currentSpeed.value,
                    sportType = banalRepository.bSportType.value,
                    context = context
                )
                publishActiveStateIfCurrent(snapshot.generation, snap, eta)
            }
        }
    }

    private fun publishStateIfCurrent(expectedGeneration: Long, state: ReturnNavigationState) {
        synchronized(stateLock) {
            if (stateGeneration == expectedGeneration) _navigationState.value = state
        }
    }

    private fun publishActiveStateIfCurrent(expectedGeneration: Long, snap: CorridorSnapResult, eta: EtaResult) {
        synchronized(stateLock) {
            if (stateGeneration != expectedGeneration || !isTakeMeHomeMode) return
            _navigationState.value = ReturnNavigationState(
                isActive = true,
                destinationName = snap.destinationName,
                isHomeDestination = snap.isHomeDestination,
                remainingDistanceMeters = snap.remainingDistanceMeters,
                remainingElevationGainMeters = snap.remainingClimbMeters,
                durationSeconds = eta.durationSeconds,
                formattedDuration = eta.formattedDuration,
                formattedClockTime = eta.formattedClockTime,
                isReverseReturn = snap.isReverseReturn,
                isTakeMeHomeMode = isTakeMeHomeMode,
                snappedRouteId = snap.snappedRouteId,
                isDismissed = isDismissed
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadHomeDestinationOffMain(): HomeDestination? = withContext(ioDispatcher) {
        try {
            HomeLocationResolver.resolveHomeLocation(knownLocationsManager)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            if (Build.VERSION.SDK_INT != 0) Log.w(TAG, "Failed to resolve home location: ${e.message}")
            null
        }
    }

    fun release() {
        scope.cancel()
    }

    companion object {
        private const val TAG = "ReturnNavigationRepo"

        @Volatile
        private var instance: ReturnNavigationRepository? = null

        private fun createExceptionHandler(): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (Build.VERSION.SDK_INT != 0) {
                    Log.e(TAG, "Uncaught coroutine exception in ReturnNavigationRepository", throwable)
                }
            }

        fun getInstance(context: Context): ReturnNavigationRepository {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext
                instance ?: ReturnNavigationRepository(
                    context = appContext,
                    routesRepository = RoutesRepository.getInstance(appContext),
                    banalRepository = BANALServiceRepository.getInstance(appContext)
                ).also { instance = it }
            }
        }

        fun resetForTesting(newInstance: ReturnNavigationRepository? = null) {
            synchronized(this) {
                instance?.release()
                instance = newInstance
            }
        }
    }
}
