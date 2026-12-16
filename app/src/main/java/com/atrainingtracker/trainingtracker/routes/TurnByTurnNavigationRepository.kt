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
import android.util.Log
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Central repository managing turn-by-turn navigation orchestration, auditory alerts,
 * and real-time route progress tracking (REQ-MAP-028 / ATT-1450).
 */
class TurnByTurnNavigationRepository internal constructor(
    private val context: Context,
    private val routesRepository: RoutesRepository,
    private val banalRepository: BANALServiceRepository,
    private val tuningDataStore: TuningPreferencesDataStore,
    private val audioAlertManager: NavigationAudioAlertManager,
    private val navigationEngine: TurnByTurnNavigationEngine = TurnByTurnNavigationEngine(),
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + createExceptionHandler()
    )
) {
    private data class NavigationTransition(
        val prev: TurnNavigationState,
        val curr: TurnNavigationState,
        val config: TuningConfig,
        val shouldAutoClear: Boolean
    )

    val navigationState: StateFlow<TurnNavigationState> = navigationEngine.navigationState

    private val stateLock = Any()
    private val exceptionHandler = createExceptionHandler()
    private val collectorJob = SupervisorJob(scope.coroutineContext[Job])
    private val collectorScope = CoroutineScope(
        scope.coroutineContext + collectorJob + exceptionHandler
    )

    private var previousState = TurnNavigationState()
    private var activeConfig = TuningConfig()

    init {
        // 1. Observe tuning configuration (REQ-MAP-028.5)
        collectorScope.launch {
            tuningDataStore.tuningConfigFlow.collect { config ->
                synchronized(stateLock) {
                    activeConfig = config
                }
            }
        }

        // 2. Observe active route selection (REQ-MAP-028.5)
        collectorScope.launch {
            combine(
                routesRepository.activeNavigatedRouteId,
                routesRepository.allRoutes
            ) { activeId, allRoutes ->
                allRoutes.find { it.summary.id == activeId }
            }.collect { activeRoute ->
                synchronized(stateLock) {
                    navigationEngine.setActiveRoute(activeRoute)
                    previousState = navigationEngine.navigationState.value
                }
            }
        }

        // 3. Observe athlete location updates (REQ-MAP-028.5, REQ-STB-034.3)
        collectorScope.launch {
            banalRepository.currentLocation.collect { latLng ->
                if (latLng != null) {
                    val transition = synchronized(stateLock) {
                        val configSnapshot = activeConfig
                        val prev = previousState
                        val newState = navigationEngine.onLocationChanged(latLng, configSnapshot)
                        val shouldAutoClear =
                            newState.isOffRoute && routesRepository.isRouteAutoSelected.value
                        previousState = if (shouldAutoClear) TurnNavigationState() else newState
                        NavigationTransition(prev, newState, configSnapshot, shouldAutoClear)
                    }
                    // Audio Binder IPC & external repo writes execute strictly outside stateLock.
                    dispatchAlertsIfTriggered(transition.prev, transition.curr, transition.config)
                    if (transition.shouldAutoClear) {
                        routesRepository.setActiveNavigatedRoute(null)
                    }
                }
            }
        }
    }

    private fun hasCueTransitioned(prev: TurnNavigationState, curr: TurnNavigationState): Boolean {
        val currCue = curr.upcomingCue
        val prevCue = prev.upcomingCue
        return currCue != null && (
            prevCue == null ||
                prevCue.id != currCue.id ||
                prevCue.distanceFromStart != currCue.distanceFromStart
            )
    }

    private fun dispatchAlertsIfTriggered(
        prev: TurnNavigationState,
        curr: TurnNavigationState,
        config: TuningConfig
    ) {
        if (!config.turnAudioAlertsEnabled) return
        val cueChanged = hasCueTransitioned(prev, curr)
        if (curr.isApproaching && (!prev.isApproaching || cueChanged)) {
            audioAlertManager.playApproachAlert()
        }
        if (curr.isTurnNow && (!prev.isTurnNow || cueChanged)) {
            audioAlertManager.playTurnNowAlert()
        }
        if (!prev.isOffRoute && curr.isOffRoute) {
            audioAlertManager.playOffRouteAlert()
        }
        if (prev.isOffRoute && !curr.isOffRoute) {
            audioAlertManager.playBackOnRouteAlert()
        }
    }

    /**
     * Cancels coroutine jobs and releases audio hardware.
     */
    fun release() {
        collectorJob.cancel()
        scope.cancel()
        audioAlertManager.release()
    }

    companion object {
        private const val TAG = "TurnByTurnNavRepo"

        private fun createExceptionHandler(): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                runCatching { Log.e(TAG, "Unhandled navigation collector error", throwable) }
            }

        @Volatile
        private var instance: TurnByTurnNavigationRepository? = null

        fun getInstance(context: Context): TurnByTurnNavigationRepository {
            return instance ?: synchronized(this) {
                instance ?: TurnByTurnNavigationRepository(
                    context = context.applicationContext,
                    routesRepository = RoutesRepository.getInstance(context.applicationContext),
                    banalRepository = BANALServiceRepository.getInstance(context.applicationContext),
                    tuningDataStore = TuningPreferencesDataStore.getInstance(context.applicationContext),
                    audioAlertManager = NavigationAudioAlertManager()
                ).also { instance = it }
            }
        }

        fun resetForTesting(newInstance: TurnByTurnNavigationRepository? = null) {
            instance?.release()
            instance = newInstance
        }
    }
}
