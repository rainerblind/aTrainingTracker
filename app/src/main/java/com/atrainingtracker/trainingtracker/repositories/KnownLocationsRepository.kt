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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.database.ClusterKnownLocationsPort
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.routes.HomeLocationResolver
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable domain representation of a known workout start location.
 *
 * @param id Database primary key identifier.
 * @param name User-editable or reverse-geocoded location name.
 * @param altitude Reference altitude in meters.
 * @param radius Spatial geofence radius in meters (default 200m).
 * @param latLng Geodetic coordinate (latitude, longitude).
 * @param hitCount Visit frequency count.
 * @param isLocked True if altitude is protected from automated overwrite.
 * @param source Provenance of the reference altitude.
 */
data class KnownLocationItem(
    val id: Long,
    val name: String,
    val altitude: Double,
    val radius: Int,
    val latLng: LatLng,
    val hitCount: Int,
    val isLocked: Boolean,
    val source: ElevationSource,
    val isHome: Boolean = false
)

/**
 * Repository orchestrating access to known workout start locations.
 *
 * Invariants:
 * - Thread Confinement: All SQLite operations are strictly dispatched onto [KnownLocationsDB-Thread]
 *   to eliminate coroutine thread hopping and avoid deadlocks with Java synchronized blocks.
 * - Auto-Locking: Saving a manual altitude edit automatically persists [ElevationSource.MANUAL_USER]
 *   and sets is_locked = 1, ensuring the user is never burdened with manual lock toggling.
 * - Reactive State: Exposes reactive StateFlow of locations for Compose UI screens.
 *
 * Traceability: REQ-UI-165, REQ-DAT-007, REQ-DAT-014, TST-UI-117.
 */
open class KnownLocationsRepository @VisibleForTesting constructor(
    private val context: Context,
    private val databaseManager: KnownLocationsDatabaseManager,
    private val elevationService: ElevationService = ElevationService.getInstance(),
    dbDispatcher: CoroutineDispatcher? = null,
    workoutSummariesDatabaseManager: WorkoutSummariesDatabaseManager? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    routesDatabaseManager: RoutesDatabaseManager? = null
) {
    @Volatile
    private var ownedDbThread: Thread? = null

    private val ownedDbExecutor: ExecutorService? = if (dbDispatcher == null) {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "KnownLocationsDB-Thread").apply {
                isDaemon = true
                ownedDbThread = this
            }
        }
    } else {
        null
    }

    @VisibleForTesting
    internal val ownedDbDispatcher: ExecutorCoroutineDispatcher? = ownedDbExecutor?.asCoroutineDispatcher()

    private val ownedDispatcherClosed = AtomicBoolean(false)

    private val effectiveDbDispatcher: CoroutineDispatcher = dbDispatcher ?: ownedDbDispatcher!!

    @Suppress("TooGenericExceptionCaught")
    private val summariesDbManager: WorkoutSummariesDatabaseManager? = workoutSummariesDatabaseManager ?: try {
        WorkoutSummariesDatabaseManager.getInstance(context)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        runCatching { Log.w(TAG, "WorkoutSummariesDatabaseManager unavailable during init", e) }
        null
    }

    @Suppress("TooGenericExceptionCaught")
    private val routesDbManager: RoutesDatabaseManager? = routesDatabaseManager ?: try {
        RoutesDatabaseManager.getInstance(context)
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        runCatching { Log.w(TAG, "RoutesDatabaseManager unavailable during init", e) }
        null
    }

    @VisibleForTesting
    internal val repositoryScope = CoroutineScope(SupervisorJob() + effectiveDbDispatcher)

    private val _locations = MutableStateFlow<List<KnownLocationItem>>(emptyList())
    open val locationsFlow: StateFlow<List<KnownLocationItem>> = _locations.asStateFlow()

    init {
        repositoryScope.launch {
            runInitialSync()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun runInitialSync() {
        try {
            reconcileHitCounts()
            loadLocations()
            healLegacyNames()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Initial known-locations synchronization failed", e) }
        }
    }

    /**
     * ATT-1734 / ATT-10487 / REQ-DAT-016: Reconciles hitCount for all known locations against
     * authoritative workout start records in SQLite and safely prunes non-manual, unlocked,
     * non-home 0-start orphans that do not anchor any stored Route.
     */
    open suspend fun reconcileHitCounts(): Int = withContext(effectiveDbDispatcher) {
        val reconciled = reconcileHitCountsInternal(pruneOrphans = true)
        if (reconciled > 0) {
            loadLocations()
        }
        reconciled
    }

    private fun reconcileHitCountsInternal(pruneOrphans: Boolean): Int {
        val startLocations = summariesDbManager?.let { db ->
            runCatchingCancellable { db.allWorkoutStartLocations }
                .onFailure { e ->
                    runCatching { Log.w(TAG, "WorkoutSummaries unavailable during reconciliation; skipping prune", e) }
                }
                .getOrNull()
        }
        if (startLocations == null) {
            return 0
        }
        val routeStartLocations = if (pruneOrphans) {
            routesDbManager?.let { db ->
                runCatchingCancellable { db.getAllRouteStartLocations() }
                    .onFailure { e ->
                        runCatching { Log.w(TAG, "Routes DB unavailable during reconciliation; skipping prune", e) }
                    }
                    .getOrNull()
            }
        } else {
            null
        }
        return if (routeStartLocations != null) {
            databaseManager.reconcileHitCountsWithWorkoutSummaries(startLocations, routeStartLocations)
        } else {
            databaseManager.reconcileHitCountsWithWorkoutSummaries(startLocations)
        }
    }

    /**
     * Reads all locations from the database on [effectiveDbDispatcher] and updates [locationsFlow].
     */
    open suspend fun loadLocations(): List<KnownLocationItem> = withContext(effectiveDbDispatcher) {
        val items = mapAllLocationItemsLocked()
        _locations.value = items
        items
    }

    /**
     * Atomically updates a location's name, altitude, and source.
     * When [source] is [ElevationSource.MANUAL_USER], [isLocked] is automatically set to true.
     */
    open suspend fun updateLocation(
        id: Long,
        name: String,
        altitude: Double,
        source: ElevationSource
    ) = updateLocation(id, name, altitude, source, source == ElevationSource.MANUAL_USER)

    open suspend fun updateLocation(
        id: Long,
        name: String,
        altitude: Double,
        source: ElevationSource,
        isLocked: Boolean
    ) = withContext(effectiveDbDispatcher) {
        databaseManager.updateLocation(id, name, altitude, source, isLocked)
        loadLocations()
    }

    /**
     * Atomically updates a location's name, altitude, radius, and source.
     * When [source] is [ElevationSource.MANUAL_USER], [isLocked] is automatically set to true.
     */
    open suspend fun updateLocation(
        id: Long,
        name: String,
        altitude: Double,
        radius: Int,
        source: ElevationSource
    ) = withContext(effectiveDbDispatcher) {
        val isLocked = (source == ElevationSource.MANUAL_USER)
        databaseManager.updateLocation(id, name, altitude, radius, source, isLocked)
        loadLocations()
    }

    /**
     * Manually adds a new known location, reconciles against existing workout starts, and refreshes
     * reactive state (`REQ-UI-470.3`, `REQ-DAT-016.6`, `ATT-10487`).
     */
    open suspend fun addLocation(
        name: String,
        altitude: Double,
        radius: Int,
        latLng: LatLng,
        source: ElevationSource = ElevationSource.MANUAL_USER,
        isHome: Boolean = false
    ): KnownLocationItem? = withContext(effectiveDbDispatcher) {
        val isLocked = (source == ElevationSource.MANUAL_USER)
        val created = databaseManager.addNewLocation(
            name, altitude, radius, latLng.latitude, latLng.longitude,
            com.atrainingtracker.trainingtracker.database.ExtremaType.START,
            isLocked, source, 0
        ) ?: return@withContext null
        if (isHome) {
            databaseManager.setHomeLocation(created.id)
        }
        reconcileHitCountsInternal(pruneOrphans = false)
        val items = loadLocations()
        items.firstOrNull { it.id == created.id } ?: toKnownLocationItem(created).copy(
            name = created.name ?: name,
            isHome = isHome
        )
    }

    /**
     * Deletes a location by id and refreshes reactive state.
     */
    open suspend fun deleteLocation(id: Long) = withContext(effectiveDbDispatcher) {
        databaseManager.deleteId(id)
        loadLocations()
    }

    /**
     * ATT-5889 / REQ-SET-095.5 / REQ-STB-044.1: Merges [source] into [target] on [effectiveDbDispatcher].
     * Guards against self-merge / invalid IDs, returns false on failure, and reconciles hit counts on success.
     */
    open suspend fun mergeLocations(
        source: KnownLocationItem,
        target: KnownLocationItem
    ): Boolean = withContext(effectiveDbDispatcher) {
        if (source.id == target.id || source.id <= 0L || target.id <= 0L) return@withContext false
        val geofence = KnownLocationsGeometryMath.calculateMergedGeofence(source, target)
        val newIsHome = target.isHome || source.isHome
        val (newAltitude, newIsLocked, newSource) = when {
            target.isLocked -> Triple(target.altitude, true, target.source)
            source.isLocked -> Triple(source.altitude, true, source.source)
            else -> Triple(target.altitude, false, target.source)
        }
        val merged = runCatchingCancellable {
            databaseManager.mergeLocations(
                target.id, source.id, geofence.center.latitude, geofence.center.longitude,
                geofence.radius, newAltitude, newIsLocked, newSource, newIsHome
            )
        }.onFailure { e ->
            Log.w(TAG, "Failed to merge location ${source.id} into ${target.id}", e)
        }.isSuccess
        if (!merged) return@withContext false
        reconcileHitCounts()
        loadLocations()
        true
    }

    /** Atomically sets the designated home location for return navigation (REQ-MAP-034). */
    open suspend fun setHomeLocation(id: Long) = withContext(effectiveDbDispatcher) {
        databaseManager.setHomeLocation(id)
        loadLocations()
    }

    /** Clears the designated home location across all saved locations (REQ-MAP-034). */
    open suspend fun clearHomeLocation() = withContext(effectiveDbDispatcher) {
        databaseManager.clearHomeLocation()
        loadLocations()
    }

    /** Queries Open-Meteo DEM elevation on [ioDispatcher] and commits on [effectiveDbDispatcher] (REQ-STB-044.1). */
    open suspend fun refreshDem(id: Long, latLng: LatLng): ElevationResult {
        val result = withContext(ioDispatcher) { elevationService.fetchElevation(latLng.latitude, latLng.longitude) }
        if (result !is ElevationResult.Success) return result

        val needsGeocoding = withContext(effectiveDbDispatcher) {
            val existing = databaseManager.getMyLocation(id)
            if (existing != null && !LocationNameResolver.isPlaceholderName(existing.name)) {
                databaseManager.updateLocation(
                    id, existing.name, result.elevationMeters, ElevationSource.INTERNET_DEM, false
                )
                loadLocations()
                false
            } else {
                existing != null
            }
        }
        if (needsGeocoding) {
            val resolvedName = withContext(ioDispatcher) {
                LocationNameResolver.resolveLocationName(context, latLng.latitude, latLng.longitude)
            }
            withContext(effectiveDbDispatcher) {
                val latest = databaseManager.getMyLocation(id) ?: return@withContext
                val finalName = if (!LocationNameResolver.isPlaceholderName(latest.name)) latest.name else resolvedName
                databaseManager.updateLocation(
                    id, finalName, result.elevationMeters, ElevationSource.INTERNET_DEM, false
                )
                loadLocations()
            }
        }
        return result
    }

    /** Upgrades placeholder names on [ioDispatcher] with TOCTOU re-check on [effectiveDbDispatcher] (REQ-STB-044.1). */
    open suspend fun healLegacyNames() {
        val candidates = withContext(effectiveDbDispatcher) {
            val rawLocations = runCatchingCancellable { databaseManager.allLocations }
                .onFailure { Log.w(TAG, "Failed to load locations for healing", it) }
                .getOrDefault(emptyList())
            rawLocations.filter { LocationNameResolver.isPlaceholderName(it.name) }
        }
        if (candidates.isEmpty()) return

        val resolvedUpdates = resolveLegacyNamesOffDb(candidates)
        if (resolvedUpdates.isEmpty()) return

        withContext(effectiveDbDispatcher) {
            var changed = false
            for ((locId, resolvedName) in resolvedUpdates) {
                runCatchingCancellable {
                    val latest = databaseManager.getMyLocation(locId)
                    if (latest != null && LocationNameResolver.isPlaceholderName(latest.name)) {
                        databaseManager.updateLocation(
                            latest.id, resolvedName, latest.altitude, latest.source, latest.isLocked
                        )
                        changed = true
                    }
                }.onFailure { Log.w(TAG, "Failed to update location name for healing", it) }
            }
            if (changed) loadLocations()
        }
    }

    private suspend fun resolveLegacyNamesOffDb(
        candidates: List<KnownLocationsDatabaseManager.MyLocation>
    ): List<Pair<Long, String>> = withContext(ioDispatcher) {
        buildList {
            for (loc in candidates) {
                val resolved = runCatchingCancellable {
                    LocationNameResolver.resolveLocationName(context, loc.latLng.latitude, loc.latLng.longitude)
                }.onFailure { Log.w(TAG, "Failed to resolve location name for healing", it) }.getOrNull()
                if (resolved != null && !LocationNameResolver.isPlaceholderName(resolved) && resolved != loc.name) {
                    add(loc.id to resolved)
                }
            }
        }
    }

    @VisibleForTesting
    fun cancelScopeForTesting() {
        runCatching { repositoryScope.cancel() }
        runCatching { if (ownedDispatcherClosed.compareAndSet(false, true)) ownedDbDispatcher?.close() }
    }

    private fun toKnownLocationItem(
        loc: KnownLocationsDatabaseManager.MyLocation,
        effectiveHomeId: Long? = null
    ): KnownLocationItem = KnownLocationItem(
        id = loc.id,
        name = loc.name ?: LocationNameResolver.formatFallback(context, loc.latLng.latitude, loc.latLng.longitude),
        altitude = loc.altitude,
        radius = loc.radius,
        latLng = loc.latLng,
        hitCount = loc.hitCount,
        isLocked = loc.isLocked,
        source = loc.source,
        isHome = if (effectiveHomeId != null) (loc.id == effectiveHomeId) else loc.isHome
    )

    private fun <T> runConfinedOnDbThread(block: () -> T): T {
        val executor = ownedDbExecutor
        if (executor == null || ownedDispatcherClosed.get() || Thread.currentThread() === ownedDbThread) {
            return block()
        }
        return try {
            executor.submit<T> { block() }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** Thread-confined domain lookup for a known location matching [latLng] (`REQ-ARC-011.2`). */
    open suspend fun getLocationByCoordinate(latLng: LatLng?): KnownLocationItem? =
        if (latLng == null) null else withContext(effectiveDbDispatcher) {
            databaseManager.getMyLocation(latLng)?.let { toKnownLocationItem(it) }
        }

    /** Thread-confined domain lookup for the designated home location (`REQ-ARC-011.2`). */
    open suspend fun getHomeLocation(): KnownLocationItem? = withContext(effectiveDbDispatcher) {
        databaseManager.homeLocation?.let { toKnownLocationItem(it) }
    }

    /** Thread-confined domain lookup for all known locations (`REQ-ARC-011.2`). */
    open suspend fun getAllLocationItems(): List<KnownLocationItem> = withContext(effectiveDbDispatcher) {
        mapAllLocationItemsLocked()
    }

    /** Thread-confined domain recording of a workout start coordinate (`REQ-ARC-011.2`). */
    open suspend fun recordWorkoutStartSuspended(latLng: LatLng?, altitude: Double? = null) =
        withContext(effectiveDbDispatcher) { databaseManager.recordWorkoutStart(latLng, altitude) }

    /** Synchronous thread-confined domain lookup for the designated home location (`REQ-ARC-011.2`). */
    open fun getHomeLocationItemBlocking(): KnownLocationItem? = runConfinedOnDbThread {
        databaseManager.homeLocation?.let { toKnownLocationItem(it) }
    }

    /** Synchronous thread-confined domain lookup for all known locations (`REQ-ARC-011.2`). */
    open fun getAllLocationItemsBlocking(): List<KnownLocationItem> = runConfinedOnDbThread {
        mapAllLocationItemsLocked()
    }

    private fun mapAllLocationItemsLocked(): List<KnownLocationItem> {
        val rawLocations = databaseManager.allLocations
        val effectiveHomeId = HomeLocationResolver.resolveHomeLocationId(rawLocations)
        return rawLocations.map { toKnownLocationItem(it, effectiveHomeId) }
    }

    @Deprecated("Use suspend getLocationByCoordinate(latLng)", ReplaceWith("getLocationByCoordinate(latLng)"))
    open fun getMyLocation(latLng: LatLng?): KnownLocationsDatabaseManager.MyLocation? =
        if (latLng != null) runConfinedOnDbThread { databaseManager.getMyLocation(latLng) } else null

    @Deprecated("Use suspend getHomeLocation() or getHomeLocationItemBlocking()", ReplaceWith("getHomeLocation()"))
    open val homeLocation: KnownLocationsDatabaseManager.MyLocation?
        get() = runConfinedOnDbThread { databaseManager.homeLocation }

    @Deprecated("Use suspend getAllLocationItems()", ReplaceWith("getAllLocationItems()"))
    open val allLocations: List<KnownLocationsDatabaseManager.MyLocation>
        get() = runConfinedOnDbThread { databaseManager.allLocations }

    open suspend fun upsertLocationByGeofence(
        latLng: LatLng, altitude: Double, name: String,
        extremaType: ExtremaType, source: ElevationSource, isLocked: Boolean
    ): KnownLocationsDatabaseManager.MyLocation? = withContext(effectiveDbDispatcher) {
        val res = databaseManager.upsertLocationByGeofence(latLng, altitude, name, extremaType, source, isLocked)
        if (res != null && source == ElevationSource.MANUAL_USER) reconcileHitCountsInternal(pruneOrphans = false)
        loadLocations()
        if (res != null) databaseManager.getMyLocation(res.id) ?: res else null
    }

    @Deprecated("Use suspend recordWorkoutStartSuspended", ReplaceWith("recordWorkoutStartSuspended(latLng, altitude)"))
    open fun recordWorkoutStart(latLng: LatLng?, altitude: Double? = null) {
        runConfinedOnDbThread { databaseManager.recordWorkoutStart(latLng, altitude) }
    }

    companion object {
        private const val TAG = "KnownLocationsRepo"
        /** Default geofence radius in meters (aligned with persistence schema default). */
        const val DEFAULT_RADIUS: Int = 200

        @Volatile
        private var INSTANCE: KnownLocationsRepository? = null

        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun getInstance(context: Context): KnownLocationsRepository {
            return INSTANCE ?: synchronized(this) {
                val safeContext = try {
                    context.applicationContext ?: context
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { Log.w(TAG, "applicationContext unavailable; falling back to caller context", e) }
                    context
                }
                INSTANCE ?: KnownLocationsRepository(
                    context = safeContext,
                    databaseManager = KnownLocationsDatabaseManager.getInstance(safeContext)
                ).also { INSTANCE = it }
            }
        }

        @VisibleForTesting
        fun resetForTesting(repository: KnownLocationsRepository? = null) {
            val previous = synchronized(this) {
                val old = INSTANCE
                INSTANCE = repository
                old
            }
            if (repository != null) {
                ClusterPersistencePorts.registerKnownLocationsPortProvider {
                    object : ClusterKnownLocationsPort {
                        @Suppress("DEPRECATION")
                        override fun getMyLocation(latLng: LatLng) = repository.getMyLocation(latLng)
                        @Suppress("DEPRECATION")
                        override fun recordWorkoutStart(latLng: LatLng, altitude: Double?) =
                            repository.recordWorkoutStart(latLng, altitude)
                    }
                }
            } else {
                ClusterPersistencePorts.registerKnownLocationsPortProvider(null)
            }
            if (previous != null && previous !== repository) {
                runCatching { previous.cancelScopeForTesting() }
            }
        }
    }
}

internal fun KnownLocationItem.toLegacyMyLocation() = KnownLocationsDatabaseManager.MyLocation(
    id, latLng.latitude, latLng.longitude, name, altitude, radius, hitCount, isLocked, source, isHome
)
