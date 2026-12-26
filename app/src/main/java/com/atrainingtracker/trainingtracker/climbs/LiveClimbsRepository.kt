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
import android.os.Build
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.geo.PolylineProgressTracker
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.SphericalUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/**
 * Repository orchestrating real-time detection, tracking, and telemetry for climbs
 * (`REQ-MAP-027`, `REQ-CLM-008`, `REQ-CLM-012`).
 */
class LiveClimbsRepository @VisibleForTesting internal constructor(
    private val context: Context,
    private val banalRepository: BANALServiceRepository = BANALServiceRepository.getInstance(context),
    private val routesRepository: RoutesRepository = RoutesRepository.getInstance(context),
    private val climbsDb: ClimbsDatabaseManager = ClimbsDatabaseManager.getInstance(context),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val elapsedRealtimeMsProvider: () -> Long = defaultElapsedRealtimeMsProvider
) {

    @VisibleForTesting
    internal constructor(
        context: Context,
        banalRepository: BANALServiceRepository,
        routesRepository: RoutesRepository,
        climbsDb: ClimbsDatabaseManager,
        scope: CoroutineScope
    ) : this(context, banalRepository, routesRepository, climbsDb, scope, defaultElapsedRealtimeMsProvider)

    private data class CandidateClimbsSnapshot(val routeId: Long?, val climbs: List<Climb>)

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private val tuningDataStore: TuningPreferencesDataStore? = try {
        TuningPreferencesDataStore.getInstance(context)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        null
    }

    private val _activeLiveClimb = MutableStateFlow<LiveClimbData?>(null)
    val activeLiveClimb: StateFlow<LiveClimbData?> = _activeLiveClimb.asStateFlow()

    private val _allClimbs = MutableStateFlow<List<Climb>>(emptyList())
    val allClimbs: StateFlow<List<Climb>> = _allClimbs.asStateFlow()

    private val _allStoredClimbs = MutableStateFlow<List<Climb>>(emptyList())
    val allStoredClimbs: StateFlow<List<Climb>> = _allStoredClimbs.asStateFlow()

    private val _candidateSnapshot = MutableStateFlow(CandidateClimbsSnapshot(routeId = null, climbs = emptyList()))
    private val refreshMutex = Mutex()

    @Volatile private var activeFormula: ClimbScoringFormula = ClimbScoringFormula.FIETS
    @Volatile private var activeClimbStartElapsedMs: Long? = null
    @Volatile private var finishedHoldStartElapsedMs: Long? = null
    @Volatile private var hydratedClimbId: Long? = null
    @Volatile private var inFlightHydrationId: Long? = null

    init {
        scope.launch {
            routesRepository.activeNavigatedRouteId.collect { activeRouteId -> refreshClimbs(activeRouteId) }
        }
        scope.launch {
            banalRepository.currentLocation.collect { location ->
                if (location != null) updateTracking(location, banalRepository.currentBearing.value)
            }
        }
        if (tuningDataStore != null) {
            scope.launch {
                @Suppress("TooGenericExceptionCaught", "SwallowedException")
                try {
                    tuningDataStore.tuningConfigFlow
                        .map { it.climbScoringFormula }
                        .distinctUntilChanged()
                        .collect { formula -> applyFormula(formula) }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                }
            }
        }
    }

    /**
     * Dynamically re-categorizes stored, candidate, and live climbs according to [formula],
     * serialized against [refreshClimbs] via [refreshMutex] (`REQ-CLM-010.2`, `REQ-CLM-012.5`).
     */
    suspend fun applyFormula(formula: ClimbScoringFormula) = refreshMutex.withLock {
        activeFormula = formula
        val oldStored = _allStoredClimbs.value
        val newStored = oldStored.withResolvedCategory(formula)
        _allStoredClimbs.value = newStored

        val oldSnapshot = _candidateSnapshot.value
        val newCandidates = if (oldSnapshot.routeId == null && oldSnapshot.climbs === oldStored) {
            newStored
        } else {
            oldSnapshot.climbs.withResolvedCategory(formula)
        }
        _candidateSnapshot.value = oldSnapshot.copy(climbs = newCandidates)
        _allClimbs.value = newCandidates
        _activeLiveClimb.update { current -> current?.withResolvedCategory(formula) }
    }

    /**
     * Loads a single climb with full 1-Hz `pathPoints` fidelity from SQLite and resolves its
     * [ClimbCategory] against the active [ClimbScoringFormula] (`REQ-STB-028.3`, `ATT-9827`).
     */
    suspend fun getFullClimbById(id: Long): Climb? {
        val full = climbsDb.getClimbById(id) ?: return null
        val resolved = full.resolveCategory(currentFormula())
        return if (resolved == full.category) full else full.copy(category = resolved)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun currentFormula(): ClimbScoringFormula = try {
        tuningDataStore?.getTuningConfig()?.climbScoringFormula ?: activeFormula
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        activeFormula
    }

    private fun setActiveLiveClimb(newValue: LiveClimbData?) {
        var clearedOrSwitched = false
        _activeLiveClimb.update { previous ->
            val nextId = newValue?.climb?.id
            clearedOrSwitched = (nextId == null || nextId != previous?.climb?.id)
            val formula = activeFormula
            when {
                newValue == null -> null
                previous != null && previous.climb.id == newValue.climb.id &&
                    previous.climb.pathPoints.size > newValue.climb.pathPoints.size -> {
                    val resolved = previous.climb.resolveCategory(formula)
                    val hydrated = if (resolved == previous.climb.category) {
                        previous.climb
                    } else {
                        previous.climb.copy(category = resolved)
                    }
                    newValue.copy(climb = hydrated, lastSegmentIndex = null)
                }
                else -> newValue.withResolvedCategory(formula)
            }
        }
        if (clearedOrSwitched) {
            hydratedClimbId = null
            inFlightHydrationId = null
            if (newValue == null || newValue.status != LiveClimbStatus.FINISHED) finishedHoldStartElapsedMs = null
            if (newValue == null) activeClimbStartElapsedMs = null
        }
    }

    private fun mergeHydratedClimb(current: LiveClimbData, fullClimb: Climb?): LiveClimbData {
        val formula = activeFormula
        if (fullClimb == null) return current.withResolvedCategory(formula)
        val resolved = fullClimb.resolveCategory(formula)
        val resolvedFull = if (resolved == fullClimb.category) fullClimb else fullClimb.copy(category = resolved)
        return when {
            resolvedFull.pathPoints.size > current.climb.pathPoints.size ->
                current.copy(climb = resolvedFull, lastSegmentIndex = null)
            resolvedFull.category != current.climb.category ->
                current.copy(climb = current.climb.copy(category = resolvedFull.category))
            else -> current
        }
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
                if (applied) hydratedClimbId = climbId
            } catch (e: Exception) {
                e.rethrowIfCancellation()
            } finally {
                if (inFlightHydrationId == climbId) inFlightHydrationId = null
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
        activeFormula = formula

        val stored = climbsDb.getAllClimbsOverview().withResolvedCategory(formula)
        val deduplicatedStored = ClimbDeduplicator.deduplicateForDisplay(stored)
        _allStoredClimbs.value = deduplicatedStored

        val list = if (activeRouteId != null) {
            climbsDb.getClimbsForRoute(activeRouteId).withResolvedCategory(formula)
        } else {
            deduplicatedStored
        }
        _candidateSnapshot.value = CandidateClimbsSnapshot(routeId = activeRouteId, climbs = list)
        _allClimbs.value = list

        var cleared = false
        _activeLiveClimb.update { current ->
            cleared = false
            when {
                current == null -> null
                list.none { it.id == current.climb.id } -> {
                    cleared = true
                    null
                }
                else -> current.withResolvedCategory(formula)
            }
        }
        if (cleared) {
            hydratedClimbId = null
            inFlightHydrationId = null
            finishedHoldStartElapsedMs = null
            activeClimbStartElapsedMs = null
        }
    }

    private fun LiveClimbData.withResolvedCategory(formula: ClimbScoringFormula): LiveClimbData {
        val resolved = climb.resolveCategory(formula)
        return if (resolved == climb.category) this else copy(climb = climb.copy(category = resolved))
    }

    private fun List<Climb>.withResolvedCategory(formula: ClimbScoringFormula): List<Climb> {
        if (none { it.resolveCategory(formula) != it.category }) return this
        return map { climb ->
            val resolved = climb.resolveCategory(formula)
            if (resolved == climb.category) climb else climb.copy(category = resolved)
        }
    }

    /**
     * Updates live climb tracking telemetry based on athlete's current [location] and optional [bearing].
     */
    fun updateTracking(location: LatLng, bearing: Double? = null) {
        if (!isValidLocation(location)) return

        val snapshot = _candidateSnapshot.value
        val currentLive = _activeLiveClimb.value
        val handledActive = when {
            snapshot.climbs.isEmpty() -> {
                setActiveLiveClimb(null)
                true
            }
            currentLive != null && isActiveStatus(currentLive.status) -> {
                updateActiveClimb(currentLive, location)
                true
            }
            else -> isHoldingFinishedClimb(currentLive)
        }
        if (!handledActive) {
            selectBestCandidateClimb(location, bearing, snapshot)
        }
    }

    private fun isActiveStatus(status: LiveClimbStatus): Boolean =
        status == LiveClimbStatus.ON_CLIMB || status == LiveClimbStatus.APPROACHING

    private fun updateActiveClimb(currentLive: LiveClimbData, location: LatLng) {
        val updated = evaluateClimbProgress(currentLive, location)
        setActiveLiveClimb(updated)
        if (updated != null && isActiveStatus(updated.status)) {
            maybeHydrateActiveClimb(updated.climb.id)
        }
    }

    private fun isHoldingFinishedClimb(currentLive: LiveClimbData?): Boolean {
        if (currentLive == null || currentLive.status != LiveClimbStatus.FINISHED) return false
        val holdStart = finishedHoldStartElapsedMs
        val expired = holdStart == null || elapsedRealtimeMsProvider() - holdStart >= FINISHED_HOLD_DURATION_MS
        if (expired) {
            finishedHoldStartElapsedMs = null
            setActiveLiveClimb(null)
        }
        return !expired
    }

    private fun selectBestCandidateClimb(
        location: LatLng,
        bearing: Double?,
        snapshot: CandidateClimbsSnapshot
    ) {
        val validBearing = bearing?.takeIf { it.isFinite() }
        val bestCandidate = validBearing?.let { findBestCandidateClimb(location, it, snapshot) }
        if (bestCandidate != null) {
            if (bestCandidate.status == LiveClimbStatus.ON_CLIMB) {
                activeClimbStartElapsedMs = elapsedRealtimeMsProvider()
            }
            setActiveLiveClimb(bestCandidate)
            maybeHydrateActiveClimb(bestCandidate.climb.id)
        } else {
            setActiveLiveClimb(null)
        }
    }

    private fun findBestCandidateClimb(
        location: LatLng,
        bearing: Double,
        snapshot: CandidateClimbsSnapshot
    ): LiveClimbData? {
        val activeRouteId = snapshot.routeId
        val totalRouteClimbs = if (activeRouteId != null) snapshot.climbs.size else null
        val results = FloatArray(1)
        var bestCandidate: LiveClimbData? = null
        var minDistanceToStart = Double.MAX_VALUE

        for ((index, climb) in snapshot.climbs.withIndex()) {
            val distToStart = measureDistanceMeters(location, climb.startLat, climb.startLng, results)
            if (distToStart == null || distToStart > CLIMB_APPROACH_THRESHOLD_METERS) continue
            if (isAlignedWithClimbStart(climb, bearing) && distToStart < minDistanceToStart) {
                minDistanceToStart = distToStart
                bestCandidate = buildCandidateClimb(climb, distToStart, index, activeRouteId, totalRouteClimbs)
            }
        }
        return bestCandidate
    }

    private fun measureDistanceMeters(loc: LatLng, targetLat: Double, targetLng: Double, results: FloatArray): Double? {
        Location.distanceBetween(loc.latitude, loc.longitude, targetLat, targetLng, results)
        return results[0].toDouble().takeIf { it.isFinite() }
    }

    private fun isAlignedWithClimbStart(climb: Climb, bearing: Double): Boolean {
        val initialBearing = if (climb.pathPoints.size >= 2) {
            SphericalUtil.computeHeading(climb.pathPoints[0].latLng, climb.pathPoints[1].latLng)
        } else {
            SphericalUtil.computeHeading(climb.startLatLng, climb.endLatLng)
        }
        if (!initialBearing.isFinite()) return false
        val diff = getBearingDifference(bearing, initialBearing)
        return diff.isFinite() && diff <= MAX_APPROACH_BEARING_DIFF_DEG
    }

    private fun buildCandidateClimb(
        climb: Climb,
        distToStart: Double,
        index: Int,
        activeRouteId: Long?,
        totalRouteClimbs: Int?
    ): LiveClimbData {
        val started = distToStart <= CLIMB_START_GATE_THRESHOLD_METERS
        return LiveClimbData(
            climb = climb,
            status = if (started) LiveClimbStatus.ON_CLIMB else LiveClimbStatus.APPROACHING,
            distanceToStart = if (started) 0.0 else distToStart,
            distanceToSummit = safeNonNegative(climb.distanceMeters),
            remainingElevationGain = safeNonNegative(climb.elevationGainMeters),
            currentGradePercent = safeFinite(climb.avgGradePercent),
            currentProgressFraction = 0f,
            routeIndex = if (activeRouteId != null) index + 1 else null,
            totalRouteClimbs = totalRouteClimbs,
            lastSegmentIndex = if (started) 0 else null
        )
    }

    private fun evaluateClimbProgress(current: LiveClimbData, location: LatLng): LiveClimbData? {
        val results = FloatArray(1)
        // Evaluate APPROACHING strictly before summit completion (REQ-CLM-012.4)
        return if (current.status == LiveClimbStatus.APPROACHING) {
            evaluateApproachingProgress(current, location, results)
        } else {
            evaluateOnClimbProgress(current, location, results)
        }
    }

    private fun evaluateOnClimbProgress(
        current: LiveClimbData,
        location: LatLng,
        results: FloatArray
    ): LiveClimbData? {
        val climb = current.climb
        val distToSummit = measureDistanceMeters(location, climb.endLat, climb.endLng, results)
        val path = climb.pathPoints
        val finished = distToSummit != null && distToSummit <= CLIMB_SUMMIT_GATE_THRESHOLD_METERS
        return when {
            finished -> {
                finishedHoldStartElapsedMs = elapsedRealtimeMsProvider()
                current.copy(
                    status = LiveClimbStatus.FINISHED, distanceToSummit = 0.0,
                    remainingElevationGain = 0.0, currentProgressFraction = 1.0f, lastSegmentIndex = null
                )
            }
            path.isEmpty() -> evaluateEmptyPathProgress(current, distToSummit ?: Double.NaN)
            path.size < 2 -> evaluateSinglePointPathProgress(current, path.first(), location, results)
            else -> evaluatePolylineProgress(current, path, location)
        }
    }

    private fun evaluateApproachingProgress(
        current: LiveClimbData,
        location: LatLng,
        results: FloatArray
    ): LiveClimbData? {
        val climb = current.climb
        val distToStart = measureDistanceMeters(location, climb.startLat, climb.startLng, results) ?: return current
        return when {
            distToStart <= CLIMB_START_GATE_THRESHOLD_METERS -> {
                activeClimbStartElapsedMs = elapsedRealtimeMsProvider()
                current.copy(status = LiveClimbStatus.ON_CLIMB, distanceToStart = 0.0, lastSegmentIndex = 0)
            }
            distToStart > CLIMB_APPROACH_THRESHOLD_METERS -> null
            else -> current.copy(distanceToStart = distToStart)
        }
    }

    private fun evaluateEmptyPathProgress(current: LiveClimbData, distToSummit: Double): LiveClimbData {
        val climb = current.climb
        val safeTotalDist = safeNonNegative(climb.distanceMeters)
        val safeDistToSummit = safeNonNegative(distToSummit)
        val progress = safeProgressFraction(safeTotalDist - safeDistToSummit, safeTotalDist)
        val remGain = safeNonNegative(safeNonNegative(climb.elevationGainMeters) * (1.0 - progress.toDouble()))
        return current.copy(
            distanceToSummit = safeDistToSummit,
            remainingElevationGain = remGain,
            currentProgressFraction = progress
        )
    }

    private fun evaluateSinglePointPathProgress(
        current: LiveClimbData,
        anchor: PathPoint,
        location: LatLng,
        results: FloatArray
    ): LiveClimbData? {
        val dist = measureDistanceMeters(location, anchor.latLng.latitude, anchor.latLng.longitude, results)
        if (dist == null || dist > CLIMB_OFF_ROUTE_THRESHOLD_METERS) return null
        return current.copy(
            distanceToSummit = safeNonNegative(current.climb.distanceMeters),
            remainingElevationGain = 0.0,
            currentGradePercent = safeFinite(current.climb.avgGradePercent),
            currentProgressFraction = 0f
        )
    }

    private fun evaluatePolylineProgress(
        current: LiveClimbData,
        path: List<PathPoint>,
        location: LatLng
    ): LiveClimbData? {
        val climb = current.climb
        val projection = PolylineProgressTracker.projectLocation(
            path = path,
            location = location,
            lastSegmentIndex = current.lastSegmentIndex
        )
        val isOnClimb = projection != null &&
            projection.crossTrackDistanceMeters.isFinite() &&
            projection.crossTrackDistanceMeters <= CLIMB_OFF_ROUTE_THRESHOLD_METERS
        if (!isOnClimb) return null

        val safeTotalDist = safeNonNegative(climb.distanceMeters)
        val completedDist = safeNonNegative(projection.alongTrackDistance)
        val remainingDist = safeNonNegative(safeTotalDist - completedDist)
        val currentAlt = projection.interpolatedAltitude?.takeIf { it.isFinite() }
            ?: path.first().altitude?.takeIf { it.isFinite() }
            ?: 0.0
        val summitAlt = path.last().altitude?.takeIf { it.isFinite() } ?: currentAlt
        val remainingGain = safeNonNegative(summitAlt - currentAlt)
        val progressFraction = safeProgressFraction(completedDist, safeTotalDist)
        val grade = projection.instantaneousGradePercent?.takeIf { it.isFinite() } ?: safeFinite(climb.avgGradePercent)

        return current.copy(
            distanceToSummit = remainingDist,
            remainingElevationGain = remainingGain,
            currentGradePercent = grade,
            currentProgressFraction = progressFraction,
            lastSegmentIndex = projection.segmentIndex
        )
    }

    private fun getBearingDifference(b1: Double, b2: Double): Double =
        PolylineProgressTracker.getBearingDifference(b1, b2)

    fun cancelScope() {
        scope.cancel()
    }

    companion object {
        const val CLIMB_APPROACH_THRESHOLD_METERS = 250.0
        const val CLIMB_START_GATE_THRESHOLD_METERS = 30.0
        const val CLIMB_SUMMIT_GATE_THRESHOLD_METERS = 35.0
        const val CLIMB_OFF_ROUTE_THRESHOLD_METERS = 100.0
        internal const val FINISHED_HOLD_DURATION_MS = 5_000L

        private const val MAX_APPROACH_BEARING_DIFF_DEG = 45.0
        private const val MIN_LATITUDE = -90.0
        private const val MAX_LATITUDE = 90.0
        private const val MIN_LONGITUDE = -180.0
        private const val MAX_LONGITUDE = 180.0
        private const val NULL_ISLAND_EPSILON = 1e-5
        private const val NANOS_PER_MS = 1_000_000L

        internal val defaultElapsedRealtimeMsProvider: () -> Long = {
            if (Build.VERSION.SDK_INT != 0) SystemClock.elapsedRealtime() else System.nanoTime() / NANOS_PER_MS
        }

        internal fun isValidLocation(location: LatLng): Boolean {
            val lat = location.latitude
            val lng = location.longitude
            val finiteAndInRange = lat.isFinite() && lng.isFinite() &&
                lat in MIN_LATITUDE..MAX_LATITUDE && lng in MIN_LONGITUDE..MAX_LONGITUDE
            val isNullIsland = abs(lat) < NULL_ISLAND_EPSILON && abs(lng) < NULL_ISLAND_EPSILON
            return finiteAndInRange && !isNullIsland
        }

        internal fun safeProgressFraction(completedMeters: Double, totalMeters: Double): Float =
            if (!totalMeters.isFinite() || totalMeters <= 0.0 || !completedMeters.isFinite()) {
                0f
            } else {
                (completedMeters / totalMeters).coerceIn(0.0, 1.0).toFloat()
            }

        private fun safeNonNegative(value: Double): Double = if (value.isFinite() && value > 0.0) value else 0.0
        private fun safeFinite(value: Double, fallback: Double = 0.0): Double =
            if (value.isFinite()) value else fallback

        @Volatile private var instance: LiveClimbsRepository? = null

        fun getInstance(context: Context): LiveClimbsRepository =
            instance ?: synchronized(this) {
                instance ?: LiveClimbsRepository(context.applicationContext).also { instance = it }
            }

        fun resetForTesting(newInstance: LiveClimbsRepository? = null) {
            instance?.cancelScope()
            instance = newInstance
        }
    }
}
