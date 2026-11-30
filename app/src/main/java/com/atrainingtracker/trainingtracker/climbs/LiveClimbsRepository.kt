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

package com.atrainingtracker.trainingtracker.climbs

import android.content.Context
import android.location.Location
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import com.atrainingtracker.trainingtracker.geo.PolylineProgressTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Repository orchestrating real-time detection, tracking, and telemetry for climbs (REQ-MAP-027).
 * Supports both Route Context (ordered climbs along active route) and Free Riding (any nearby climb).
 */
class LiveClimbsRepository private constructor(
    private val context: Context,
    private val banalRepository: BANALServiceRepository = BANALServiceRepository.getInstance(context),
    private val routesRepository: RoutesRepository = RoutesRepository.getInstance(context),
    private val climbsDb: ClimbsDatabaseManager = ClimbsDatabaseManager.getInstance(context),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {

    private val tuningDataStore: TuningPreferencesDataStore? = try {
        TuningPreferencesDataStore.getInstance(context)
    } catch (_: Throwable) {
        null
    }

    private val _activeLiveClimb = MutableStateFlow<LiveClimbData?>(null)
    val activeLiveClimb: StateFlow<LiveClimbData?> = _activeLiveClimb.asStateFlow()

    private val _allClimbs = MutableStateFlow<List<Climb>>(emptyList())
    val allClimbs: StateFlow<List<Climb>> = _allClimbs.asStateFlow()

    private val _allStoredClimbs = MutableStateFlow<List<Climb>>(emptyList())
    val allStoredClimbs: StateFlow<List<Climb>> = _allStoredClimbs.asStateFlow()

    private val refreshMutex = Mutex()
    private var activeClimbStartTimeMs: Long = 0L

    @Volatile
    private var hydratedClimbId: Long? = null

    @Volatile
    private var inFlightHydrationId: Long? = null

    init {
        // 1. Observe active navigated route changes to refresh climb list
        scope.launch {
            routesRepository.activeNavigatedRouteId.collect { activeRouteId ->
                refreshClimbs(activeRouteId)
            }
        }

        // 2. Observe location updates
        scope.launch {
            banalRepository.currentLocation.collect { location ->
                if (location != null) {
                    val bearing = banalRepository.currentBearing.value
                    updateTracking(location, bearing)
                }
            }
        }

        // 3. Observe climb categorization formula changes to dynamically re-categorize climbs (REQ-CLM-010.2)
        if (tuningDataStore != null) {
            scope.launch {
                try {
                    tuningDataStore.tuningConfigFlow
                        .map { it.climbScoringFormula }
                        .distinctUntilChanged()
                        .collect { formula ->
                            applyFormula(formula)
                        }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Ignore in headless / test environments
                }
            }
        }
    }

    /**
     * Dynamically re-categorizes stored and live climbs according to [formula] (REQ-CLM-010.2, REQ-STB-021.2).
     */
    fun applyFormula(formula: ClimbScoringFormula) {
        val oldStored = _allStoredClimbs.value
        val newStored = oldStored.withResolvedCategory(formula)
        _allStoredClimbs.value = newStored

        val oldAll = _allClimbs.value
        _allClimbs.value = if (oldAll === oldStored) {
            newStored
        } else {
            oldAll.withResolvedCategory(formula)
        }

        val active = _activeLiveClimb.value
        if (active != null) {
            val resolved = active.climb.resolveCategory(formula)
            if (resolved != active.climb.category) {
                setActiveLiveClimb(active.copy(climb = active.climb.copy(category = resolved)))
            }
        }
    }

    /**
     * Loads a single climb with full 1-Hz `pathPoints` fidelity from SQLite and resolves its
     * [ClimbCategory] against the active [ClimbScoringFormula] (`REQ-STB-028.3`, `ATT-9827`).
     */
    suspend fun getFullClimbById(id: Long): Climb? {
        val full = climbsDb.getClimbById(id) ?: return null
        val formula = currentFormula()
        val resolved = full.resolveCategory(formula)
        return if (resolved == full.category) full else full.copy(category = resolved)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun currentFormula(): ClimbScoringFormula = try {
        tuningDataStore?.getTuningConfig()?.climbScoringFormula ?: ClimbScoringFormula.FIETS
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        ClimbScoringFormula.FIETS
    }

    private fun setActiveLiveClimb(newValue: LiveClimbData?) {
        var clearedOrSwitched = false
        _activeLiveClimb.update { previous ->
            val previousId = previous?.climb?.id
            val nextId = newValue?.climb?.id
            clearedOrSwitched = (nextId == null || nextId != previousId)
            when {
                newValue == null -> null
                previous != null &&
                    previous.climb.id == newValue.climb.id &&
                    previous.climb.pathPoints.size > newValue.climb.pathPoints.size ->
                    newValue.copy(climb = previous.climb, lastSegmentIndex = null)
                else -> newValue
            }
        }
        if (clearedOrSwitched) {
            hydratedClimbId = null
            inFlightHydrationId = null
        }
    }

    private fun mergeHydratedClimb(current: LiveClimbData, fullClimb: Climb?): LiveClimbData = when {
        fullClimb != null && fullClimb.pathPoints.size > current.climb.pathPoints.size ->
            current.copy(climb = fullClimb, lastSegmentIndex = null)
        fullClimb != null && fullClimb.category != current.climb.category ->
            current.copy(climb = current.climb.copy(category = fullClimb.category))
        else -> current
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun maybeHydrateActiveClimb(climbId: Long) {
        if (hydratedClimbId == climbId || inFlightHydrationId == climbId) return
        inFlightHydrationId = climbId
        scope.launch {
            try {
                val fullClimb = getFullClimbById(climbId)
                var applied = false
                _activeLiveClimb.update { current ->
                    if (current == null || current.climb.id != climbId) {
                        applied = false
                        current
                    } else {
                        applied = true
                        mergeHydratedClimb(current, fullClimb)
                    }
                }
                if (applied) {
                    hydratedClimbId = climbId
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Retain bounded overview climb on transient DB error
            } finally {
                if (inFlightHydrationId == climbId) {
                    inFlightHydrationId = null
                }
            }
        }
    }

    /**
     * Refreshes the active candidate climbs list based on route context or all stored climbs.
     */
    suspend fun refreshClimbs() {
        refreshClimbs(routesRepository.activeNavigatedRouteId.value)
    }

    suspend fun refreshClimbs(activeRouteId: Long?) = refreshMutex.withLock {
        val formula = currentFormula()

        val stored = climbsDb.getAllClimbsOverview().withResolvedCategory(formula)
        val deduplicatedStored = ClimbDeduplicator.deduplicateForDisplay(stored)
        _allStoredClimbs.value = deduplicatedStored

        val list = if (activeRouteId != null) {
            climbsDb.getClimbsForRoute(activeRouteId).withResolvedCategory(formula)
        } else {
            deduplicatedStored
        }
        _allClimbs.value = list

        val active = _activeLiveClimb.value
        if (active != null) {
            if (list.none { it.id == active.climb.id }) {
                setActiveLiveClimb(null)
            } else {
                val resolved = active.climb.resolveCategory(formula)
                if (resolved != active.climb.category) {
                    setActiveLiveClimb(active.copy(climb = active.climb.copy(category = resolved)))
                }
            }
        }
    }

    private fun List<Climb>.withResolvedCategory(formula: ClimbScoringFormula): List<Climb> {
        var needsUpdate = false
        for (climb in this) {
            if (climb.resolveCategory(formula) != climb.category) {
                needsUpdate = true
                break
            }
        }
        if (!needsUpdate) return this
        return map { climb ->
            val resolved = climb.resolveCategory(formula)
            if (resolved == climb.category) climb else climb.copy(category = resolved)
        }
    }

    /**
     * Updates live climb tracking telemetry based on athlete's current [location] and optional [bearing].
     */
    fun updateTracking(location: LatLng, bearing: Double? = null) {
        val candidates = _allClimbs.value
        if (candidates.isEmpty()) {
            setActiveLiveClimb(null)
            return
        }

        val currentLive = _activeLiveClimb.value

        // If currently on a climb or finishing, continue tracking that climb
        if (currentLive != null && (currentLive.status == LiveClimbStatus.ON_CLIMB || currentLive.status == LiveClimbStatus.APPROACHING)) {
            val updated = evaluateClimbProgress(currentLive, location)
            setActiveLiveClimb(updated)
            if (updated != null && (updated.status == LiveClimbStatus.ON_CLIMB || updated.status == LiveClimbStatus.APPROACHING)) {
                maybeHydrateActiveClimb(updated.climb.id)
            }
            return
        }

        // If finished, hold for 5 seconds before clearing
        if (currentLive != null && currentLive.status == LiveClimbStatus.FINISHED) {
            if (System.currentTimeMillis() - activeClimbStartTimeMs > 5000L) {
                setActiveLiveClimb(null)
            } else {
                return
            }
        }

        // When stationary or indoors without a valid movement vector, do not match new approaching climbs
        if (bearing == null) {
            setActiveLiveClimb(null)
            return
        }

        // Otherwise scan candidates for approaching or starting climb
        val results = FloatArray(1)
        var bestCandidate: LiveClimbData? = null
        var minDistanceToStart = Double.MAX_VALUE

        val activeRouteId = routesRepository.activeNavigatedRouteId.value
        val totalRouteClimbs = if (activeRouteId != null) candidates.size else null

        for ((index, climb) in candidates.withIndex()) {
            Location.distanceBetween(location.latitude, location.longitude, climb.startLat, climb.startLng, results)
            val distToStart = results[0].toDouble()

            if (distToStart <= CLIMB_APPROACH_THRESHOLD_METERS) {
                // Check heading alignment to initial climb segment
                val initialBearing = if (climb.pathPoints.size >= 2) {
                    SphericalUtil.computeHeading(climb.pathPoints[0].latLng, climb.pathPoints[1].latLng)
                } else {
                    SphericalUtil.computeHeading(climb.startLatLng, climb.endLatLng)
                }

                val bearingDiff = getBearingDifference(bearing, initialBearing)
                if (bearingDiff <= 45.0) {
                    if (distToStart < minDistanceToStart) {
                        minDistanceToStart = distToStart
                        bestCandidate = LiveClimbData(
                            climb = climb,
                            status = if (distToStart <= CLIMB_START_GATE_THRESHOLD_METERS) LiveClimbStatus.ON_CLIMB else LiveClimbStatus.APPROACHING,
                            distanceToStart = if (distToStart <= CLIMB_START_GATE_THRESHOLD_METERS) 0.0 else distToStart,
                            distanceToSummit = climb.distanceMeters,
                            remainingElevationGain = climb.elevationGainMeters,
                            currentGradePercent = climb.avgGradePercent,
                            currentProgressFraction = 0f,
                            routeIndex = if (activeRouteId != null) index + 1 else null,
                            totalRouteClimbs = totalRouteClimbs,
                            lastSegmentIndex = if (distToStart <= CLIMB_START_GATE_THRESHOLD_METERS) 0 else null
                        )
                    }
                }
            }
        }

        if (bestCandidate != null) {
            if (bestCandidate.status == LiveClimbStatus.ON_CLIMB) {
                activeClimbStartTimeMs = System.currentTimeMillis()
            }
            setActiveLiveClimb(bestCandidate)
            maybeHydrateActiveClimb(bestCandidate.climb.id)
        } else {
            setActiveLiveClimb(null)
        }
    }

    private fun evaluateClimbProgress(
        current: LiveClimbData,
        location: LatLng
    ): LiveClimbData? {
        val climb = current.climb
        val results = FloatArray(1)

        // Check distance to summit
        Location.distanceBetween(location.latitude, location.longitude, climb.endLat, climb.endLng, results)
        val distToSummit = results[0].toDouble()

        if (distToSummit <= CLIMB_SUMMIT_GATE_THRESHOLD_METERS) {
            // Summit reached!
            activeClimbStartTimeMs = System.currentTimeMillis()
            return current.copy(
                status = LiveClimbStatus.FINISHED,
                distanceToSummit = 0.0,
                remainingElevationGain = 0.0,
                currentProgressFraction = 1.0f,
                lastSegmentIndex = null
            )
        }

        // Distance to start
        Location.distanceBetween(location.latitude, location.longitude, climb.startLat, climb.startLng, results)
        val distToStart = results[0].toDouble()

        // If approaching and now crosses start gate
        if (current.status == LiveClimbStatus.APPROACHING) {
            if (distToStart <= CLIMB_START_GATE_THRESHOLD_METERS) {
                activeClimbStartTimeMs = System.currentTimeMillis()
                return current.copy(
                    status = LiveClimbStatus.ON_CLIMB,
                    distanceToStart = 0.0,
                    lastSegmentIndex = 0
                )
            } else if (distToStart > CLIMB_APPROACH_THRESHOLD_METERS) {
                // Moved away
                return null
            }
            return current.copy(distanceToStart = distToStart)
        }

        // Currently ON_CLIMB: estimate progress and remaining ascent
        val path = climb.pathPoints
        if (path.isEmpty()) {
            val progress = ((climb.distanceMeters - distToSummit) / climb.distanceMeters).coerceIn(0.0, 1.0).toFloat()
            val remGain = (climb.elevationGainMeters * (1.0f - progress)).coerceAtLeast(0.0)
            return current.copy(
                distanceToSummit = distToSummit,
                remainingElevationGain = remGain,
                currentProgressFraction = progress
            )
        }

        // Fallback for single-point or empty path
        if (path.size < 2) {
            val p0 = path.firstOrNull() ?: return null
            Location.distanceBetween(location.latitude, location.longitude, p0.latLng.latitude, p0.latLng.longitude, results)
            if (results[0].toDouble() > CLIMB_OFF_ROUTE_THRESHOLD_METERS) {
                return null
            }
            return current.copy(
                distanceToSummit = climb.distanceMeters.coerceAtLeast(0.0),
                remainingElevationGain = 0.0,
                currentGradePercent = climb.avgGradePercent,
                currentProgressFraction = 0f
            )
        }

        // Project rider coordinate orthogonally onto polyline segments via unified engine (REQ-GEO-001, REQ-NAV-056)
        val projection = PolylineProgressTracker.projectLocation(
            path = path,
            location = location,
            lastSegmentIndex = current.lastSegmentIndex
        ) ?: return null

        // Off-climb check using perpendicular cross-track distance
        if (projection.crossTrackDistanceMeters > CLIMB_OFF_ROUTE_THRESHOLD_METERS) {
            return null
        }

        val completedDist = projection.alongTrackDistance
        val remainingDist = (climb.distanceMeters - completedDist).coerceAtLeast(0.0)
        val currentAlt = projection.interpolatedAltitude ?: path.first().altitude ?: 0.0
        val summitAlt = path.last().altitude ?: currentAlt
        val remainingGain = (summitAlt - currentAlt).coerceAtLeast(0.0)
        val progressFraction = (completedDist / climb.distanceMeters).coerceIn(0.0, 1.0).toFloat()
        val grade = projection.instantaneousGradePercent ?: climb.avgGradePercent

        return current.copy(
            distanceToSummit = remainingDist,
            remainingElevationGain = remainingGain,
            currentGradePercent = grade,
            currentProgressFraction = progressFraction,
            lastSegmentIndex = projection.segmentIndex
        )
    }

    private fun getBearingDifference(b1: Double, b2: Double): Double {
        return PolylineProgressTracker.getBearingDifference(b1, b2)
    }

    fun cancelScope() {
        scope.cancel()
    }

    companion object {
        const val CLIMB_APPROACH_THRESHOLD_METERS = 250.0
        const val CLIMB_START_GATE_THRESHOLD_METERS = 30.0
        const val CLIMB_SUMMIT_GATE_THRESHOLD_METERS = 35.0
        const val CLIMB_OFF_ROUTE_THRESHOLD_METERS = 100.0

        @Volatile
        private var instance: LiveClimbsRepository? = null

        fun getInstance(context: Context): LiveClimbsRepository {
            return instance ?: synchronized(this) {
                instance ?: LiveClimbsRepository(context.applicationContext).also { instance = it }
            }
        }

        fun resetForTesting(newInstance: LiveClimbsRepository? = null) {
            instance?.cancelScope()
            instance = newInstance
        }
    }
}
