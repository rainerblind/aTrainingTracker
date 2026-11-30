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
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaRoute
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaStream
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import okhttp3.Request

/**
 * Repository responsible for managing Route data.
 * Bridges the UI and the RoutesDatabaseManager.
 */
class RoutesRepository internal constructor(
    private val context: Context,
    private val routesDb: RoutesDatabaseManager,
    private val climbsDb: ClimbsDatabaseManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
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

    private val repositoryScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val syncMutex = Mutex()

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
        // Prune any expired cached Strava routes on initialization (Section 6.2 compliance)
        routesDb.pruneExpiredStravaRoutes()
        // Initial load of route summaries from the database
        refreshRoutes()

        // Auto-sync Strava routes if user is connected and cache has no Strava routes
        if (TrainingApplication.getStravaAccessToken() != null) {
            repositoryScope.launch {
                val hasStravaRoutes = routesDb.getAllRouteSummaries().any { it.source == RouteSource.STRAVA }
                if (!hasStravaRoutes) {
                    syncRoutesFromStrava()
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
                        refreshRoutes()
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Ignore in headless / test environments
            }
        }
    }

    /**
     * Enriches a route with its climbs from ClimbsDatabaseManager, falling back
     * to on-the-fly detection via ClimbDetector if no climbs are stored (REQ-UI-274).
     */
    private suspend fun enrichRouteWithClimbs(route: RouteWithPath): RouteWithPath {
        val formula = try {
            TuningPreferencesDataStore.getInstance(context).getTuningConfig().climbScoringFormula
        } catch (_: Throwable) {
            ClimbScoringFormula.FIETS
        }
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

    /**
     * Refreshes both flows from the database.
     * This is called automatically after any DB modification.
     */
    fun refreshRoutes() {
        repositoryScope.launch {
            // Fetch summaries for the list view and enrich with climbs (REQ-UI-274)
            val routes = routesDb.getAllRoutes()
            val enriched = routes.map { enrichRouteWithClimbs(it) }
            _allRoutes.value = enriched
        }
    }

    /**
     * Fetches the full high-resolution path with distance and altitude for a specific route.
     */
    suspend fun getRoutePath(routeId: Long): List<PathPoint> = withContext(Dispatchers.IO) {
        routesDb.getRoutePath(routeId)
    }

    /**
     * Fetches a route by its linked cluster ID.
     */
    suspend fun getRouteByClusterId(clusterId: Long): RouteWithPath? = withContext(Dispatchers.IO) {
        routesDb.getRouteByClusterId(clusterId)?.let { enrichRouteWithClimbs(it) }
    }

    /**
     * Fetches a route by its database ID.
     */
    suspend fun getRouteById(routeId: Long): RouteWithPath? = withContext(Dispatchers.IO) {
        routesDb.getRouteById(routeId)?.let { enrichRouteWithClimbs(it) }
    }

    /**
     * Duplicates a cached Strava route into an athlete-owned local GPX route.
     */
    suspend fun duplicateRouteAsLocal(routeId: Long): Long = withContext(Dispatchers.IO) {
        val newId = routesDb.duplicateRouteAsLocal(routeId)
        if (newId != -1L) {
            refreshRoutes()
        }
        newId
    }

    /**
     * Executes manual or periodic TTL pruning of expired cached Strava routes.
     */
    fun pruneExpiredRoutes(maxAgeMs: Long = 7 * 24 * 60 * 60 * 1000L): Int {
        val pruned = routesDb.pruneExpiredStravaRoutes(maxAgeMs)
        if (pruned > 0) {
            refreshRoutes()
        }
        return pruned
    }

    /**
     * Inserts a new route (from GPX/TCX import or API) and refreshes the flow.
     */
    suspend fun insertRoute(
        summary: RouteSummary,
        path: List<PathPoint>,
        waypoints: List<RouteWaypoint> = emptyList()
    ): Long = withContext(Dispatchers.IO) {
        val newId = routesDb.insertRoute(summary, path, waypoints)
        
        // Seed the cluster database (SCRUM-207)
        val routeWithPath = RouteWithPath(summary.copy(id = newId), path, waypoints)
        val clusterId = WorkoutClusterEngine.getInstance(context)
            .learnFromRoute(routeWithPath)

        // Store the persistent link (SCRUM-207 refinement)
        if (clusterId != -1L) {
            routesDb.updateRouteSummary(summary.copy(id = newId, clusterId = clusterId))
        }

        // Detect and persist climbs (ATT-1281 / REQ-MAP-027)
        try {
            val detectedClimbs = ClimbDetector.detectClimbs(path, routeId = newId)
            if (detectedClimbs.isNotEmpty()) {
                ClimbsDatabaseManager.getInstance(context).insertClimbsWithDeduplicationBatch(detectedClimbs)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to extract climbs for route $newId", e)
        }

        refreshRoutes() // Notify observers that a new route is available
        newId
    }

    /**
     * Retrieves all waypoints for a specific route ID.
     */
    suspend fun getWaypointsForRoute(routeId: Long): List<RouteWaypoint> = withContext(Dispatchers.IO) {
        routesDb.getWaypointsForRoute(routeId)
    }

    /**
     * Retrieves all climbs for a specific route ID (REQ-MAP-027, REQ-UI-274).
     */
    suspend fun getClimbsForRoute(routeId: Long): List<Climb> = withContext(Dispatchers.IO) {
        val formula = try {
            TuningPreferencesDataStore.getInstance(context).getTuningConfig().climbScoringFormula
        } catch (_: Throwable) {
            ClimbScoringFormula.FIETS
        }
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
            @Suppress("TooGenericExceptionCaught")
            try {
                WorkoutClusterRepository.getInstance(context)
                    .onRouteSyncedClusterRename(summary.clusterId)
            } catch (t: Throwable) {
                runCatching { Log.w(TAG, "Failed to propagate route-synced cluster rename", t) }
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
    suspend fun toggleRouteSelection(routeId: Long, isSelected: Boolean) = withContext(Dispatchers.IO) {
        routesDb.setRouteSelected(routeId, isSelected)
        refreshRoutes() // Refresh so the UI shows the new "Selected" state
    }

    /**
     * Deletes a route and updates the list.
     */
    suspend fun deleteRoute(routeId: Long) = withContext(Dispatchers.IO) {
        routesDb.deleteRoute(routeId)
        refreshRoutes()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /**
     * Asynchronously triggers synchronization of routes from Strava.
     */
    fun syncRoutesFromStravaAsync(onComplete: ((Boolean) -> Unit)? = null) {
        repositoryScope.launch {
            val result = syncRoutesFromStrava()
            onComplete?.invoke(result)
        }
    }

    /**
     * Synchronizes starred routes from Strava.
     * Protected by [syncMutex] to prevent race conditions during concurrent sync triggers (ATT-1078).
     * @return true if synchronization succeeded, false otherwise.
     */
    suspend fun syncRoutesFromStrava(): Boolean = syncMutex.withLock {
        _isSyncing.value = true
        try {
            withContext(Dispatchers.IO) {
                val accessToken = StravaHelper.getRefreshedAccessToken()
                if (accessToken.isNullOrEmpty()) {
                    Log.e(TAG, "Strava Access Token is null or empty")
                    return@withContext false
                }

                var athleteId = TrainingApplication.getStravaAthleteId()
                if (athleteId == 0) {
                    Log.i(TAG, "Strava Athlete ID is not set. Fetching authenticated athlete...")
                    athleteId = fetchAuthenticatedAthleteId(accessToken)
                    if (athleteId == 0) {
                        Log.e(TAG, "Strava Athlete ID could not be resolved")
                        return@withContext false
                    }
                    TrainingApplication.setStravaAthleteId(athleteId)
                }

                // 1. Fetch all routes from Strava
                // Strava API: GET /athletes/{id}/routes
                val url = "https://www.strava.com/api/v3/athletes/$athleteId/routes?per_page=100"

                val client = AppHttpClient.shared
                val request = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $accessToken")
                    .build()

                val routesResponse = try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            Log.e(TAG, "Failed to fetch Strava routes: ${response.code}")
                            return@withContext false
                        }
                        response.body?.string() ?: "[]"
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Exception fetching Strava routes", e)
                    return@withContext false
                }

                val stravaRoutes = try {
                    json.decodeFromString<List<StravaRoute>>(routesResponse)
                } catch (e: Exception) {
                    Log.e(TAG, "Error decoding Strava routes JSON", e)
                    return@withContext false
                }

                // 2. Identify which routes are already in the DB
                val activeExtIds = stravaRoutes.map { it.idStr }.toSet()
                val existingRoutes = routesDb.getAllRouteSummaries()
                val existingRoutesByExtId = existingRoutes
                    .filter { it.source == RouteSource.STRAVA && it.externalId.isNotBlank() }
                    .associateBy { it.externalId }

                for (stravaRoute in stravaRoutes) {
                    val existing = existingRoutesByExtId[stravaRoute.idStr]
                    if (existing != null) {
                        // Route already imported: refresh its synced_at timestamp to extend cache validity
                        routesDb.updateRouteSyncedAt(existing.id, System.currentTimeMillis())
                        continue
                    }

                    // 3. Transform StravaRoute to RouteSummary & Path
                    val sportType = when (stravaRoute.type) {
                        1 -> BSportType.BIKE
                        2 -> BSportType.RUN
                        else -> BSportType.UNKNOWN
                    }

                    // TRY TO GET DETAILED STREAM FIRST
                    val pathPoints = fetchRouteStreams(stravaRoute.id) ?: run {
                        // Fallback to polyline if stream fails
                        val polyline = stravaRoute.map.polyline ?: stravaRoute.map.summaryPolyline
                        if (polyline == null) return@run emptyList<PathPoint>()
                        
                        val decodedPoints = PolyUtil.decode(polyline)
                        var accumulatedDistance = 0.0
                        decodedPoints.mapIndexed { index, latLng ->
                            if (index > 0) {
                                val results = FloatArray(1)
                                android.location.Location.distanceBetween(
                                    decodedPoints[index - 1].latitude, decodedPoints[index - 1].longitude,
                                    latLng.latitude, latLng.longitude,
                                    results
                                )
                                accumulatedDistance += results[0]
                            }
                            PathPoint(accumulatedDistance, latLng, 0.0)
                        }
                    }

                    if (pathPoints.isEmpty()) continue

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

                    // 4. Insert into DB
                    val newId = routesDb.insertRoute(summary, pathPoints)
                    
                    // Seed the cluster database (SCRUM-207)
                    val clusterId = WorkoutClusterEngine.getInstance(context)
                        .learnFromRoute(RouteWithPath(summary.copy(id = newId), pathPoints))

                    // Store the persistent link
                    if (clusterId != -1L) {
                        routesDb.updateRouteSummary(summary.copy(id = newId, clusterId = clusterId))
                    }

                    // Detect and persist climbs for Strava route (ATT-1281 / REQ-MAP-027)
                    try {
                        val detectedClimbs = ClimbDetector.detectClimbs(pathPoints, routeId = newId)
                        if (detectedClimbs.isNotEmpty()) {
                            ClimbsDatabaseManager.getInstance(context).insertClimbsWithDeduplicationBatch(detectedClimbs)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to extract climbs for Strava route $newId", e)
                    }
                }

                // 4b. Prune orphan Strava routes that were deleted or unstarred on Strava
                routesDb.pruneOrphanStravaRoutes(activeExtIds)

                // 5. Update timestamp & notify observers
                val timestamp = java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
                TrainingApplication.setLastUpdateTimeOfStravaRoutes(timestamp)

                refreshRoutes()
                true
            }
        } finally {
            _isSyncing.value = false
        }
    }

    @kotlinx.serialization.Serializable
    private data class StravaAthleteProfile(val id: Int = 0)

    /**
     * Resolves authenticated athlete ID if not yet cached.
     */
    private fun fetchAuthenticatedAthleteId(accessToken: String): Int {
        val client = AppHttpClient.shared
        val request = Request.Builder()
            .url("https://www.strava.com/api/v3/athlete")
            .addHeader("Authorization", "Bearer $accessToken")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return 0
                val body = response.body?.string() ?: return 0
                val athlete = json.decodeFromString<StravaAthleteProfile>(body)
                athlete.id
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving authenticated athlete ID", e)
            0
        }
    }

    /**
     * Fetches the detailed stream for a Strava route (latlng, altitude, distance).
     */
    private suspend fun fetchRouteStreams(routeId: Long): List<PathPoint>? = withContext(Dispatchers.IO) {
        val accessToken = StravaHelper.getRefreshedAccessToken() ?: return@withContext null
        val url = "https://www.strava.com/api/v3/routes/$routeId/streams?keys=latlng,distance,altitude"

        val client = AppHttpClient.shared
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $accessToken")
            .build()

        val responseBody = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "Error fetching route streams: ${response.code}")
                    return@withContext null
                }
                response.body?.string()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception fetching route streams", e)
            null
        } ?: return@withContext null

        val streams = try {
            json.decodeFromString<List<StravaStream>>(responseBody)
        } catch (e: Exception) {
            Log.e(TAG, "Error decoding route stream JSON", e)
            return@withContext null
        }

        if (streams.isEmpty()) return@withContext null

        val latLngStream = streams.find { it.type == "latlng" } ?: return@withContext null
        val distanceStream = streams.find { it.type == "distance" }
        val altitudeStream = streams.find { it.type == "altitude" }

        val size = latLngStream.data.size
        val pathPoints = mutableListOf<PathPoint>()

        for (i in 0 until size) {
            val coords = latLngStream.data[i].jsonArray
            val lat = coords[0].jsonPrimitive.double
            val lng = coords[1].jsonPrimitive.double
            
            val dist = distanceStream?.data?.getOrNull(i)?.jsonPrimitive?.double ?: 0.0
            val alt = altitudeStream?.data?.getOrNull(i)?.jsonPrimitive?.double ?: 0.0
            
            pathPoints.add(PathPoint(dist, LatLng(lat, lng), alt))
        }

        return@withContext pathPoints
    }

    @androidx.annotation.VisibleForTesting
    fun cancelScope() {
        repositoryScope.cancel()
    }

    fun getAllRoutesFromDb(): List<RouteWithPath> = routesDb.getAllRoutes()
    fun updateRouteSummarySync(summary: RouteSummary) = routesDb.updateRouteSummary(summary)
    fun reassignClusterRoutes(sourceId: Long, targetId: Long) = routesDb.reassignClusterRoutes(sourceId, targetId)

    fun runInTransaction(block: () -> Unit) {
        val db = routesDb.getDatabase()
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private val TAG = RoutesRepository::class.java.simpleName

        @Volatile
        private var instance: RoutesRepository? = null

        fun getInstance(context: Context): RoutesRepository {
            return instance ?: synchronized(this) {
                instance ?: RoutesRepository(context.applicationContext).also { instance = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: RoutesRepository? = null) {
            instance?.repositoryScope?.cancel()
            instance = newInstance
        }
    }
}