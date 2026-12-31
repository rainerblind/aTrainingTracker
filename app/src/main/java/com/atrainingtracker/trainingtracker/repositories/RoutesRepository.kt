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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbDetector
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.ClusterRoutesPort
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaRoute
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaStream
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Repository responsible for managing Route data.
 * Bridges the UI and the RoutesDatabaseManager.
 */
class RoutesRepository internal constructor(
    private val context: Context,
    private val routesDb: RoutesDatabaseManager,
    private val climbsDb: ClimbsDatabaseManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val httpClient: OkHttpClient = AppHttpClient.shared,
    private val stravaApiBaseUrl: String = STRAVA_API_BASE_URL,
    private val knownLocationsRepoProvider: () -> KnownLocationsRepository? = {
        KnownLocationsRepository.getInstance(context)
    }
) {
    internal constructor(
        context: Context,
        routesDb: RoutesDatabaseManager
    ) : this(
        context,
        routesDb,
        ClimbsDatabaseManager.getInstance(context.applicationContext),
        Dispatchers.IO
    )

    private constructor(context: Context) : this(
        context.applicationContext,
        RoutesDatabaseManager.getInstance(context.applicationContext),
        ClimbsDatabaseManager.getInstance(context.applicationContext),
        Dispatchers.IO
    )

    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        runCatching { Log.e(TAG, "Uncaught exception in RoutesRepository scope", throwable) }
    }

    @androidx.annotation.VisibleForTesting
    internal val repositoryScope = CoroutineScope(SupervisorJob() + ioDispatcher + scopeExceptionHandler)
    private val syncMutex = Mutex()
    private val refreshMutex = Mutex()

    // StateFlow for the UI to observe the list of routes
    private val _allRoutes = MutableStateFlow<List<RouteWithPath>>(emptyList())
    val allRoutes: StateFlow<List<RouteWithPath>> = _allRoutes.asStateFlow()

    // StateFlow to track active route synchronization (ATT-1230)
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    // StateFlow to track actively navigated route ID (REQ-MAP-023 / ATT-1841)
    private val _activeNavigatedRouteId = MutableStateFlow<Long?>(null)
    val activeNavigatedRouteId: StateFlow<Long?> = _activeNavigatedRouteId.asStateFlow()

    // StateFlow to track whether the active route was selected automatically (ATT-3326)
    private val _isRouteAutoSelected = MutableStateFlow(false)
    val isRouteAutoSelected: StateFlow<Boolean> = _isRouteAutoSelected.asStateFlow()

    /**
     * Sets or clears the actively navigated route.
     * When set, this route is visually highlighted with high prominence and directional chevrons.
     * [isAutoSelected] indicates whether the route was bound automatically (e.g. at a trail fork).
     */
    fun setActiveNavigatedRoute(routeId: Long?, isAutoSelected: Boolean = false) {
        _activeNavigatedRouteId.value = routeId
        _isRouteAutoSelected.value = if (routeId != null) isAutoSelected else false
    }

    init {
        // Sequence startup TTL pruning, initial load, and Strava auto-sync strictly off caller/Main thread
        repositoryScope.launch {
            try {
                val prunedOnInit = routesDb.pruneExpiredStravaRoutes()
                if (prunedOnInit > 0) {
                    reconcileKnownLocationsSafely()
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Failed to prune expired Strava routes during init", e)
            }
            try {
                refreshRoutesInternal()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.w(TAG, "Failed initial route load during init", e)
            }
            val hasStravaToken = try {
                TrainingApplication.getStravaAccessToken() != null
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                false
            }
            if (hasStravaToken) {
                val hasStravaRoutes = try {
                    routesDb.getAllRouteSummaries().any { it.source == RouteSource.STRAVA }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    true
                }
                if (!hasStravaRoutes) {
                    try {
                        syncRoutesFromStrava()
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
                        Log.w(TAG, "Failed initial Strava routes auto-sync", e)
                    }
                }
            }
        }

        // Auto-refresh climbs when formula changes (REQ-CLM-010.2); drop(1) avoids redundant startup double-load
        repositoryScope.launch {
            try {
                TuningPreferencesDataStore.getInstance(context).tuningConfigFlow
                    .map { it.climbScoringFormula }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect {
                        try {
                            refreshRoutesInternal()
                        } catch (e: Exception) {
                            e.rethrowIfCancellation()
                            runCatching { Log.w(TAG, "Failed to refresh routes after climb formula change", e) }
                        }
                    }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                // Ignore in headless / test environments
            }
        }
    }

    private suspend fun resolveClimbScoringFormula(): ClimbScoringFormula = try {
        TuningPreferencesDataStore.getInstance(context).getTuningConfig().climbScoringFormula
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        ClimbScoringFormula.FIETS
    }

    /**
     * Enriches a route with its climbs from ClimbsDatabaseManager, falling back
     * to on-the-fly detection via ClimbDetector if no climbs are stored (REQ-UI-274).
     */
    private suspend fun enrichRouteWithClimbs(
        route: RouteWithPath,
        formula: ClimbScoringFormula
    ): RouteWithPath {
        var climbs = climbsDb.getClimbsForRoute(route.summary.id)
        if (climbs.isEmpty() && route.path.size >= 2) {
            val detected = ClimbDetector.detectClimbs(route.path, routeId = route.summary.id)
            if (detected.isNotEmpty()) {
                climbsDb.insertClimbsWithDeduplicationBatch(detected)
                climbs = detected
            }
        }
        val resolved = climbs.map { it.copy(category = it.resolveCategory(formula)) }
        return route.copy(climbs = resolved)
    }

    private suspend fun refreshRoutesInternal() = refreshMutex.withLock {
        withContext(ioDispatcher) {
            val formula = resolveClimbScoringFormula()
            val routes = routesDb.getAllRoutes()
            val enriched = routes.map { enrichRouteWithClimbs(it, formula) }
            _allRoutes.value = enriched
        }
    }

    /**
     * Refreshes routes asynchronously from the database, serialized via [refreshMutex] (REQ-STB-044.4, REQ-STB-063.1).
     */
    @Suppress("TooGenericExceptionCaught")
    fun refreshRoutes() {
        repositoryScope.launch {
            try {
                refreshRoutesInternal()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w(TAG, "Failed to refresh routes", e) }
            }
        }
    }

    /**
     * Fetches the full high-resolution path with distance and altitude for a specific route.
     */
    suspend fun getRoutePath(routeId: Long): List<PathPoint> = withContext(ioDispatcher) {
        routesDb.getRoutePath(routeId)
    }

    /**
     * Fetches a route by its linked cluster ID.
     */
    suspend fun getRouteByClusterId(clusterId: Long): RouteWithPath? = withContext(ioDispatcher) {
        val route = routesDb.getRouteByClusterId(clusterId) ?: return@withContext null
        enrichRouteWithClimbs(route, resolveClimbScoringFormula())
    }

    /**
     * Fetches a route by its database ID.
     */
    suspend fun getRouteById(routeId: Long): RouteWithPath? = withContext(ioDispatcher) {
        val route = routesDb.getRouteById(routeId) ?: return@withContext null
        enrichRouteWithClimbs(route, resolveClimbScoringFormula())
    }

    /**
     * Duplicates a cached Strava route into an athlete-owned local GPX route.
     */
    suspend fun duplicateRouteAsLocal(routeId: Long): Long = withContext(ioDispatcher) {
        val newId = routesDb.duplicateRouteAsLocal(routeId)
        if (newId != -1L) {
            refreshRoutesInternal()
        }
        newId
    }

    /**
     * Executes manual or periodic TTL pruning of expired cached Strava routes off the caller thread (REQ-STB-044.4).
     */
    suspend fun pruneExpiredRoutes(maxAgeMs: Long = DEFAULT_STRAVA_TTL_MS): Int = withContext(ioDispatcher) {
        val pruned = routesDb.pruneExpiredStravaRoutes(maxAgeMs)
        if (pruned > 0) {
            reconcileKnownLocationsSafely()
            refreshRoutesInternal()
        }
        pruned
    }

    /**
     * Inserts a new route (from GPX/TCX import or API) and refreshes the flow.
     */
    suspend fun insertRoute(
        summary: RouteSummary,
        path: List<PathPoint>,
        waypoints: List<RouteWaypoint> = emptyList()
    ): Long = withContext(ioDispatcher) {
        val newId = routesDb.insertRoute(summary, path, waypoints)
        if (newId == -1L) {
            return@withContext -1L
        }

        // Seed the cluster database (SCRUM-207)
        val routeWithPath = RouteWithPath(summary.copy(id = newId), path, waypoints)
        val clusterId = WorkoutClusterEngine.getInstance(context)
            .learnFromRoute(routeWithPath)

        // Store the persistent link (SCRUM-207 refinement)
        if (clusterId != -1L) {
            routesDb.updateRouteSummary(summary.copy(id = newId, clusterId = clusterId))
        }

        // Detect and persist climbs (ATT-1281 / REQ-MAP-027 / REQ-STB-044.3)
        try {
            val detectedClimbs = ClimbDetector.detectClimbs(path, routeId = newId)
            if (detectedClimbs.isNotEmpty()) {
                climbsDb.insertClimbsWithDeduplicationBatch(detectedClimbs)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to extract climbs for route $newId", e)
        }

        refreshRoutesInternal()
        newId
    }

    /**
     * Retrieves all waypoints for a specific route ID.
     */
    suspend fun getWaypointsForRoute(routeId: Long): List<RouteWaypoint> = withContext(ioDispatcher) {
        routesDb.getWaypointsForRoute(routeId)
    }

    /**
     * Retrieves all climbs for a specific route ID (REQ-MAP-027, REQ-UI-274).
     */
    suspend fun getClimbsForRoute(routeId: Long): List<Climb> = withContext(ioDispatcher) {
        val formula = resolveClimbScoringFormula()
        var climbs = climbsDb.getClimbsForRoute(routeId)
        if (climbs.isEmpty()) {
            val path = routesDb.getRoutePath(routeId)
            if (path.size >= 2) {
                val detected = ClimbDetector.detectClimbs(path, routeId = routeId)
                if (detected.isNotEmpty()) {
                    climbsDb.insertClimbsWithDeduplicationBatch(detected)
                    climbs = detected
                }
            }
        }
        climbs.map { it.copy(category = it.resolveCategory(formula)) }
    }

    /**
     * Updates the metadata (name, description, sport type) of an existing route in SQLite and
     * updates [_allRoutes] in-place without reloading `route_points` geometries (REQ-GEO-003, ATT-8133).
     *
     * @param summary The updated RouteSummary object.
     */
    suspend fun updateRouteSummary(summary: RouteSummary) {
        // 1. Persist route metadata and linked cluster name off the caller/Main thread (REQ-PER-040.4, REQ-GEO-003)
        withContext(ioDispatcher) {
            routesDb.updateRouteSummary(summary)
            if (summary.clusterId != -1L) {
                WorkoutClusterEngine.getInstance(context)
                    .syncRouteNameChange(summary.clusterId, summary.name)
            }
        }

        // 2. Patch _allRoutes in-place so existing path/waypoints/climbs are preserved without SQLite reload.
        // Reset matched flag inside each CAS attempt so retries never observe stale state.
        var patchedInPlace = false
        _allRoutes.update { currentRoutes ->
            var matched = false
            val updated = currentRoutes.map { route ->
                if (route.summary.id == summary.id) {
                    matched = true
                    route.copy(summary = summary)
                } else {
                    route
                }
            }
            patchedInPlace = matched
            if (matched) updated else currentRoutes
        }

        // 3. Propagate route-synced cluster rename to WorkoutClusterRepository in-memory observers
        if (summary.clusterId != -1L) {
            try {
                WorkoutClusterRepository.getInstance(context)
                    .onRouteSyncedClusterRename(summary.clusterId)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w(TAG, "Failed to propagate route-synced cluster rename", e) }
            }
        }

        // 4. Reload from DB whenever the updated route was not present in memory
        if (!patchedInPlace) {
            refreshRoutes()
        }
    }

    /**
     * Lightweight cluster-to-route rename sync: updates only `routes.name` via
     * [RoutesDatabaseManager.updateRouteNameByClusterId] and patches [_allRoutes] in-place
     * without reading `route_points` or invoking [WorkoutClusterEngine.syncRouteNameChange]
     * (REQ-PER-040.4, REQ-GEO-003, ATT-8133).
     */
    suspend fun syncClusterNameChange(clusterId: Long, newName: String) {
        val trimmedName = newName.trim()
        if (clusterId == -1L || trimmedName.isEmpty()) return
        withContext(ioDispatcher) {
            routesDb.updateRouteNameByClusterId(clusterId, trimmedName)
        }
        _allRoutes.update { currentRoutes ->
            var changed = false
            val updated = currentRoutes.map { route ->
                if (route.summary.clusterId == clusterId && route.summary.name != trimmedName) {
                    changed = true
                    route.copy(summary = route.summary.copy(name = trimmedName))
                } else {
                    route
                }
            }
            if (changed) updated else currentRoutes
        }
    }

    /**
     * Toggles the visibility/selection of a route on the map.
     */
    suspend fun toggleRouteSelection(routeId: Long, isSelected: Boolean) = withContext(ioDispatcher) {
        routesDb.setRouteSelected(routeId, isSelected)
        refreshRoutesInternal()
    }

    /**
     * Atomically updates selection state for multiple routes in one database transaction and one flow refresh
     * (REQ-MAP-088.4).
     */
    suspend fun setRoutesSelected(routeIds: Collection<Long>, isSelected: Boolean) {
        if (routeIds.isEmpty()) return
        withContext(ioDispatcher) {
            routesDb.setRoutesSelected(routeIds, isSelected)
            refreshRoutesInternal()
        }
    }

    /**
     * Deletes a route, cleans up associated climbs, clears active navigation if matching,
     * reconciles orphaned known start locations (`REQ-DAT-016.3`), and refreshes flows.
     */
    suspend fun deleteRoute(routeId: Long) = withContext(ioDispatcher) {
        val deleted = routesDb.deleteRoute(routeId)
        try {
            climbsDb.deleteClimbsForRoute(routeId)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to delete climbs for route $routeId", e)
        }
        if (_activeNavigatedRouteId.compareAndSet(routeId, null)) {
            _isRouteAutoSelected.value = false
        }
        if (deleted > 0) {
            reconcileKnownLocationsSafely()
        }
        refreshRoutesInternal()
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun reconcileKnownLocationsSafely() {
        try {
            knownLocationsRepoProvider()?.reconcileHitCounts()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Failed to reconcile known locations after route deletion", e) }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private class TokenHolder(
        var token: String,
        var hasRefreshedOn401: Boolean = false
    )

    /**
     * Asynchronously triggers synchronization of routes from Strava (REQ-STB-063.1).
     */
    @Suppress("TooGenericExceptionCaught")
    fun syncRoutesFromStravaAsync(onComplete: ((Boolean) -> Unit)? = null) {
        repositoryScope.launch {
            val result = try {
                syncRoutesFromStrava()
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.e(TAG, "Failed to sync routes from Strava", e) }
                false
            }
            try {
                onComplete?.invoke(result)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { Log.w(TAG, "Failed in syncRoutesFromStravaAsync completion callback", e) }
            }
        }
    }

    /**
     * Synchronizes starred routes from Strava across all pages (REQ-STB-044.2).
     * Protected by [syncMutex] to prevent race conditions during concurrent sync triggers (ATT-1078).
     * @return true if synchronization succeeded, false otherwise.
     */
    suspend fun syncRoutesFromStrava(): Boolean = syncMutex.withLock {
        _isSyncing.value = true
        try {
            withContext(ioDispatcher) {
                val accessToken = StravaHelper.getRefreshedAccessToken()
                if (accessToken.isNullOrEmpty()) {
                    Log.e(TAG, "Strava Access Token is null or empty")
                    return@withContext false
                }
                val tokenHolder = TokenHolder(accessToken)

                var athleteId = TrainingApplication.getStravaAthleteId()
                if (athleteId == 0) {
                    Log.i(TAG, "Strava Athlete ID is not set. Fetching authenticated athlete...")
                    athleteId = fetchAuthenticatedAthleteId(tokenHolder)
                    if (athleteId == 0) {
                        Log.e(TAG, "Strava Athlete ID could not be resolved")
                        return@withContext false
                    }
                    TrainingApplication.setStravaAthleteId(athleteId)
                }

                // 1. Paginate all routes from Strava before any orphan pruning
                val fetched = fetchAllStravaRoutes(athleteId, tokenHolder) ?: return@withContext false
                val (stravaRoutes, paginationComplete) = fetched

                // 2. Identify which routes are already in the DB
                val activeExtIds = stravaRoutes.map { it.idStr }.toSet()
                val existingRoutesByExtId = routesDb.getAllRouteSummaries()
                    .filter { it.source == RouteSource.STRAVA && it.externalId.isNotBlank() }
                    .associateBy { it.externalId }

                for (stravaRoute in stravaRoutes) {
                    val existing = existingRoutesByExtId[stravaRoute.idStr]
                    if (existing != null) {
                        routesDb.updateRouteSyncedAt(existing.id, System.currentTimeMillis())
                    } else {
                        importNewStravaRoute(stravaRoute, tokenHolder)
                    }
                }

                // 4b. Prune orphan Strava routes strictly when pagination completed cleanly
                if (paginationComplete) {
                    val prunedOrphans = routesDb.pruneOrphanStravaRoutes(activeExtIds)
                    if (prunedOrphans > 0) {
                        reconcileKnownLocationsSafely()
                    }
                } else {
                    Log.w(TAG, "Strava route pagination hit safety cap ($MAX_STRAVA_ROUTE_PAGES pages); skipping prune")
                }

                // 5. Update timestamp & notify observers (deterministic ISO Locale.ROOT, REQ-ARC-011.2)
                val timestamp = LocalDateTime.now().format(STRAVA_SYNC_TIMESTAMP_FORMATTER)
                TrainingApplication.setLastUpdateTimeOfStravaRoutes(timestamp)

                refreshRoutesInternal()
                true
            }
        } finally {
            _isSyncing.value = false
        }
    }

    private fun executeStravaGet(url: String, tokenHolder: TokenHolder): String? {
        var responseBody: String? = null
        var shouldRetry = false
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${tokenHolder.token}")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                responseBody = response.body.string()
            } else if (response.code == HTTP_UNAUTHORIZED && !tokenHolder.hasRefreshedOn401) {
                tokenHolder.hasRefreshedOn401 = true
                val refreshed = StravaHelper.getRefreshedAccessToken()
                if (!refreshed.isNullOrEmpty() && refreshed != tokenHolder.token) {
                    tokenHolder.token = refreshed
                    shouldRetry = true
                } else {
                    Log.e(TAG, "Strava request returned 401 without a new refreshed token: $url")
                }
            } else {
                Log.e(TAG, "Failed Strava GET (${response.code}): $url")
            }
        }
        if (!shouldRetry) return responseBody

        val retryRequest = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${tokenHolder.token}")
            .build()
        return httpClient.newCall(retryRequest).execute().use { retryResponse ->
            if (!retryResponse.isSuccessful) {
                Log.e(TAG, "Failed Strava GET retry (${retryResponse.code}): $url")
                null
            } else {
                retryResponse.body.string()
            }
        }
    }

    private fun fetchAllStravaRoutes(
        athleteId: Int,
        tokenHolder: TokenHolder
    ): Pair<List<StravaRoute>, Boolean>? {
        val seen = LinkedHashMap<String, StravaRoute>()
        var paginationComplete = false
        var failed = false
        var page = 1

        while (page <= MAX_STRAVA_ROUTE_PAGES && !failed && !paginationComplete) {
            val pageRoutes = fetchStravaRoutesPage(athleteId, page, tokenHolder)
            if (pageRoutes == null) {
                failed = true
            } else {
                for (route in pageRoutes) {
                    seen.putIfAbsent(route.idStr, route)
                }
                if (pageRoutes.size < STRAVA_ROUTES_PER_PAGE) {
                    paginationComplete = true
                }
            }
            page++
        }
        return if (failed) null else (seen.values.toList() to paginationComplete)
    }

    private fun fetchStravaRoutesPage(
        athleteId: Int,
        page: Int,
        tokenHolder: TokenHolder
    ): List<StravaRoute>? {
        val url = "$stravaApiBaseUrl/athletes/$athleteId/routes?per_page=$STRAVA_ROUTES_PER_PAGE&page=$page"
        return try {
            val body = executeStravaGet(url, tokenHolder)
            body?.let { json.decodeFromString<List<StravaRoute>>(it) }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error fetching/decoding Strava routes page $page", e)
            null
        }
    }

    private suspend fun importNewStravaRoute(stravaRoute: StravaRoute, tokenHolder: TokenHolder) {
        val sportType = when (stravaRoute.type) {
            1 -> BSportType.BIKE
            2 -> BSportType.RUN
            else -> BSportType.UNKNOWN
        }

        val pathPoints = fetchRouteStreams(stravaRoute.id, tokenHolder)
            ?: decodeStravaPolylineFallback(stravaRoute.map.polyline ?: stravaRoute.map.summaryPolyline)
        if (pathPoints.isEmpty()) return

        val summary = RouteSummary(
            id = 0,
            externalId = stravaRoute.idStr,
            name = stravaRoute.name,
            description = stravaRoute.description ?: "",
            isSelected = false,
            distance = stravaRoute.distance,
            elevationGain = stravaRoute.elevationGain,
            bSportType = sportType,
            source = RouteSource.STRAVA,
            syncedAt = System.currentTimeMillis()
        )

        val newId = routesDb.insertRoute(summary, pathPoints)
        if (newId == -1L) {
            Log.w(TAG, "Failed to insert Strava route ${stravaRoute.idStr}; skipping cluster and climb persistence")
            return
        }

        val clusterId = WorkoutClusterEngine.getInstance(context)
            .learnFromRoute(RouteWithPath(summary.copy(id = newId), pathPoints))
        if (clusterId != -1L) {
            routesDb.updateRouteSummary(summary.copy(id = newId, clusterId = clusterId))
        }

        try {
            val detectedClimbs = ClimbDetector.detectClimbs(pathPoints, routeId = newId)
            if (detectedClimbs.isNotEmpty()) {
                climbsDb.insertClimbsWithDeduplicationBatch(detectedClimbs)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.w(TAG, "Failed to extract climbs for Strava route $newId", e)
        }
    }

    private fun decodeStravaPolylineFallback(polyline: String?): List<PathPoint> {
        val decodedPoints = if (polyline.isNullOrEmpty()) {
            emptyList()
        } else {
            runCatching { PolyUtil.decode(polyline) }
                .onFailure { Log.w(TAG, "Failed to decode Strava route polyline", it) }
                .getOrDefault(emptyList())
        }
        val validPoints = decodedPoints.filter { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
        var accumulatedDistance = 0.0
        return validPoints.mapIndexed { index, latLng ->
            if (index > 0) {
                val prev = validPoints[index - 1]
                accumulatedDistance += GeoUtils.haversineDistanceMeters(
                    prev.latitude, prev.longitude, latLng.latitude, latLng.longitude
                )
            }
            PathPoint(accumulatedDistance, latLng, null)
        }
    }

    @kotlinx.serialization.Serializable
    private data class StravaAthleteProfile(val id: Int = 0)

    /**
     * Resolves authenticated athlete ID if not yet cached.
     */
    private fun fetchAuthenticatedAthleteId(tokenHolder: TokenHolder): Int {
        val url = "$stravaApiBaseUrl/athlete"
        return try {
            val body = executeStravaGet(url, tokenHolder) ?: return 0
            val athlete = json.decodeFromString<StravaAthleteProfile>(body)
            athlete.id
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error resolving authenticated athlete ID", e)
            0
        }
    }

    /**
     * Fetches the detailed stream for a Strava route (latlng, altitude, distance) reusing [tokenHolder].
     */
    private suspend fun fetchRouteStreams(
        routeId: Long,
        tokenHolder: TokenHolder
    ): List<PathPoint>? = withContext(ioDispatcher) {
        val url = "$stravaApiBaseUrl/routes/$routeId/streams?keys=latlng,distance,altitude"
        val responseBody = try {
            executeStravaGet(url, tokenHolder)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Exception fetching route streams", e)
            null
        } ?: return@withContext null

        val streams = try {
            json.decodeFromString<List<StravaStream>>(responseBody)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error decoding route stream JSON", e)
            return@withContext null
        }

        parseStravaRouteStreams(streams)
    }

    @androidx.annotation.VisibleForTesting
    fun cancelScope() {
        repositoryScope.cancel()
    }

    internal fun getAllRoutesFromDb(): List<RouteWithPath> = routesDb.getAllRoutes()
    internal fun updateRouteSummarySync(summary: RouteSummary) = routesDb.updateRouteSummary(summary)
    internal fun reassignClusterRoutes(sourceId: Long, targetId: Long) =
        routesDb.reassignClusterRoutes(sourceId, targetId)

    internal fun runInTransaction(block: () -> Unit) {
        routesDb.runInTransaction(block)
    }

    companion object {
        private val TAG = RoutesRepository::class.java.simpleName
        internal const val STRAVA_API_BASE_URL = "https://www.strava.com/api/v3"
        internal const val STRAVA_ROUTES_PER_PAGE = 100
        internal const val MAX_STRAVA_ROUTE_PAGES = 50
        private const val HTTP_UNAUTHORIZED = 401
        private const val DEFAULT_STRAVA_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        internal val STRAVA_SYNC_TIMESTAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

        @Volatile
        private var instance: RoutesRepository? = null

        fun getInstance(context: Context): RoutesRepository {
            return instance ?: synchronized(this) {
                instance ?: RoutesRepository(context.applicationContext).also { instance = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: RoutesRepository? = null) {
            val previous = synchronized(this) {
                val old = instance
                instance = newInstance
                old
            }
            if (newInstance != null) {
                ClusterPersistencePorts.registerRoutesPortProvider {
                    object : ClusterRoutesPort {
                        override fun getAllRoutesFromDb() = newInstance.getAllRoutesFromDb()
                        override fun updateRouteSummarySync(summary: RouteSummary) =
                            newInstance.updateRouteSummarySync(summary)
                        override fun reassignClusterRoutes(sourceId: Long, targetId: Long) =
                            newInstance.reassignClusterRoutes(sourceId, targetId)
                        override fun runInTransaction(block: () -> Unit) = newInstance.runInTransaction(block)
                    }
                }
            } else {
                ClusterPersistencePorts.registerRoutesPortProvider(null)
            }
            if (previous != null && previous !== newInstance) {
                runCatching { previous.repositoryScope.cancel() }
            }
        }

        private fun JsonElement.safeFiniteDoubleOrNull(): Double? =
            (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }

        private fun parseValidLatLng(element: JsonElement): LatLng? {
            val coords = (element as? JsonArray)?.takeIf { it.size >= 2 }
            val lat = coords?.get(0)?.safeFiniteDoubleOrNull()
            val lng = coords?.get(1)?.safeFiniteDoubleOrNull()
            return if (lat != null && lng != null && GeoUtils.isValidGpsCoordinate(lat, lng)) {
                LatLng(lat, lng)
            } else {
                null
            }
        }

        /**
         * Safely parses Strava route streams into valid [PathPoint]s, skipping malformed JSON elements,
         * non-finite values, and Null-Island coordinates while preserving `null` altitude (REQ-STB-044.3).
         */
        internal fun parseStravaRouteStreams(streams: List<StravaStream>): List<PathPoint>? {
            val latLngStream = streams.find { it.type == "latlng" } ?: return null
            val distanceStream = streams.find { it.type == "distance" }
            val altitudeStream = streams.find { it.type == "altitude" }

            val pathPoints = ArrayList<PathPoint>(latLngStream.data.size)
            var prevValidLatLng: LatLng? = null
            var lastDistance = 0.0

            for (i in 0 until latLngStream.data.size) {
                val currentLatLng = parseValidLatLng(latLngStream.data[i]) ?: continue

                val rawDist = distanceStream?.data?.getOrNull(i)?.safeFiniteDoubleOrNull()?.takeIf { it >= 0.0 }
                val dist = when {
                    rawDist != null -> maxOf(lastDistance, rawDist)
                    prevValidLatLng != null -> lastDistance + GeoUtils.haversineDistanceMeters(
                        prevValidLatLng.latitude, prevValidLatLng.longitude,
                        currentLatLng.latitude, currentLatLng.longitude
                    )
                    else -> lastDistance
                }
                lastDistance = dist
                prevValidLatLng = currentLatLng

                val alt = altitudeStream?.data?.getOrNull(i)?.safeFiniteDoubleOrNull()
                pathPoints.add(PathPoint(dist, currentLatLng, alt))
            }

            return pathPoints.takeIf { it.isNotEmpty() }
        }
    }
}
