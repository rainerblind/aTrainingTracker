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

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteConnectionConfig
import com.atrainingtracker.database.inTransaction
import com.google.android.gms.maps.model.LatLng
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Dependency-inversion port bridging `WorkoutClusterEngine` in `database/` to cluster CRUD,
 * transactions, and reactive refresh notifications without importing `repositories/WorkoutClusterRepository`
 * (`REQ-DAT-055.1`, `ATT-10139`).
 */
interface ClusterStoragePort {
    fun getAllClustersSync(): List<WorkoutCluster>
    fun getClusterByIdSync(id: Long): WorkoutCluster?
    fun getClusterByName(name: String): WorkoutCluster?
    fun insertCluster(cluster: WorkoutCluster): Long
    fun updateClusterSync(cluster: WorkoutCluster)
    fun deleteClusterSync(id: Long)
    fun deleteAllClustersSync()
    fun deleteClusterRowInTransaction(id: Long) = deleteClusterSync(id)
    fun deleteAllClustersInTransaction() = deleteAllClustersSync()
    fun isNameTaken(name: String, excludeId: Long = -1L): Boolean
    fun <T> runInTransaction(block: () -> T): T
    fun getWorkoutExtremaValue(workoutId: Long, sensorType: SensorType, extremaType: ExtremaType): Double?
    fun refreshClustersAsync()
}

/**
 * Dependency-inversion port bridging `WorkoutClusterEngine` to sport-type lookups without
 * importing `repositories/SportTypesRepository` or calling `SportTypeDatabaseManager.getInstance`
 * directly inside `WorkoutClusterEngine` (`REQ-DAT-041.1`, `REQ-DAT-055.1`).
 */
interface ClusterSportTypePort {
    fun getBSportType(sportId: Long): BSportType
}

/**
 * Dependency-inversion port bridging `WorkoutClusterEngine` to known-location lookups and anchor
 * seeding without importing `repositories/KnownLocationsRepository` or calling
 * `KnownLocationsDatabaseManager.getInstance` directly (`REQ-DAT-041.1`, `REQ-DAT-055.1`).
 */
interface ClusterKnownLocationsPort {
    fun getMyLocation(latLng: LatLng): KnownLocationsDatabaseManager.MyLocation?
    fun recordWorkoutStart(latLng: LatLng, altitude: Double? = null)
}

/**
 * Dependency-inversion port bridging cluster migration and merge operations to routes storage
 * without importing `repositories/RoutesRepository` (`REQ-DAT-041.1`, `REQ-DAT-055.1`).
 */
interface ClusterRoutesPort {
    fun getAllRoutesFromDb(): List<RouteWithPath>
    fun updateRouteSummarySync(summary: RouteSummary): Int
    fun reassignClusterRoutes(sourceId: Long, targetId: Long): Int
    fun clearClusterLink(clusterId: Long): Int = reassignClusterRoutes(clusterId, -1L)
    fun getRouteIdsForCluster(clusterId: Long): List<Long> =
        getAllRoutesFromDb().filter { it.summary.clusterId == clusterId }.map { it.summary.id }
    fun reassignRoutesToCluster(routeIds: List<Long>, targetId: Long): Int {
        if (routeIds.isEmpty()) return 0
        val idSet = routeIds.toHashSet()
        var updated = 0
        for (route in getAllRoutesFromDb()) {
            if (route.summary.id in idSet) {
                updated += updateRouteSummarySync(route.summary.copy(clusterId = targetId))
            }
        }
        return updated
    }
    fun getAllClusteredRouteLinks(): Map<Long, Long> =
        getAllRoutesFromDb().filter { it.summary.clusterId > 0L }.associate { it.summary.id to it.summary.clusterId }
    fun clearAllClusterLinks(): Int =
        reassignRoutesToCluster(getAllClusteredRouteLinks().keys.toList(), -1L)
    fun restoreRouteClusterLinks(links: Map<Long, Long>): Int {
        if (links.isEmpty()) return 0
        var restored = 0
        for ((clusterId, entries) in links.entries.groupBy { it.value }) {
            restored += reassignRoutesToCluster(entries.map { it.key }, clusterId)
        }
        return restored
    }
    fun runInTransaction(block: () -> Unit)
}

/**
 * Default direct-SQLite [ClusterStoragePort] backed by [WorkoutClusterDatabaseManager] and
 * [WorkoutSummariesDatabaseManager].
 */
internal class DirectSqliteClusterStoragePort(context: Context) : ClusterStoragePort {
    private val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context
    private val clusterDb get() = WorkoutClusterDatabaseManager.getInstance(appContext)
    private val summariesDb get() = WorkoutSummariesDatabaseManager.getInstance(appContext)

    override fun getAllClustersSync(): List<WorkoutCluster> = clusterDb.getAllClusters()
    override fun getClusterByIdSync(id: Long): WorkoutCluster? = clusterDb.getClusterById(id)
    override fun getClusterByName(name: String): WorkoutCluster? = clusterDb.getClusterByName(name)
    override fun insertCluster(cluster: WorkoutCluster): Long = clusterDb.insertCluster(cluster)
    override fun updateClusterSync(cluster: WorkoutCluster) = clusterDb.updateCluster(cluster)
    override fun deleteClusterRowInTransaction(id: Long) = clusterDb.deleteCluster(id)
    override fun deleteAllClustersInTransaction() = clusterDb.deleteAllClusters()

    override fun deleteClusterSync(id: Long) {
        ClusterCrossDbDeleteHelper.deleteClusterReferencingFirst(appContext, clusterDb, id)
    }

    override fun deleteAllClustersSync() {
        ClusterCrossDbDeleteHelper.deleteAllClustersReferencingFirst(appContext, clusterDb)
    }
    override fun isNameTaken(name: String, excludeId: Long): Boolean = clusterDb.isNameTaken(name, excludeId)

    override fun <T> runInTransaction(block: () -> T): T =
        clusterDb.getDatabase().inTransaction { block() }

    override fun getWorkoutExtremaValue(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType
    ): Double? = summariesDb.getExtremaValue(workoutId, sensorType, extremaType)

    override fun refreshClustersAsync() {
        ClusterPersistencePorts.notifyClustersRefreshRequested(appContext)
    }
}

internal class DirectSqliteClusterSportTypePort(context: Context) : ClusterSportTypePort {
    private val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context

    override fun getBSportType(sportId: Long): BSportType =
        SportTypeDatabaseManager.getInstance(appContext).getBSportType(sportId)
}

internal class DirectSqliteClusterKnownLocationsPort(context: Context) : ClusterKnownLocationsPort {
    private val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context

    override fun getMyLocation(latLng: LatLng): KnownLocationsDatabaseManager.MyLocation? =
        KnownLocationsDatabaseManager.getInstance(appContext).getMyLocation(latLng)

    override fun recordWorkoutStart(latLng: LatLng, altitude: Double?) {
        KnownLocationsDatabaseManager.getInstance(appContext).recordWorkoutStart(latLng, altitude)
    }
}

internal class DirectSqliteClusterRoutesPort(context: Context) : ClusterRoutesPort {
    private val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context
    private val routesDb get() = RoutesDatabaseManager.getInstance(appContext)

    override fun getAllRoutesFromDb(): List<RouteWithPath> = routesDb.getAllRoutes()
    override fun updateRouteSummarySync(summary: RouteSummary) = routesDb.updateRouteSummary(summary)
    override fun reassignClusterRoutes(sourceId: Long, targetId: Long) =
        routesDb.reassignClusterRoutes(sourceId, targetId)
    override fun clearClusterLink(clusterId: Long) = routesDb.clearClusterLink(clusterId)
    override fun getRouteIdsForCluster(clusterId: Long): List<Long> =
        routesDb.getRouteIdsForCluster(clusterId)
    override fun reassignRoutesToCluster(routeIds: List<Long>, targetId: Long): Int =
        routesDb.reassignRoutesToCluster(routeIds, targetId)
    override fun getAllClusteredRouteLinks(): Map<Long, Long> =
        routesDb.getAllClusteredRouteLinks()
    override fun clearAllClusterLinks(): Int = routesDb.clearAllClusterLinks()
    override fun restoreRouteClusterLinks(links: Map<Long, Long>): Int =
        routesDb.restoreRouteClusterLinks(links)

    override fun runInTransaction(block: () -> Unit) {
        routesDb.getDatabase().inTransaction { block() }
    }
}

/**
 * Registry allowing repository implementations (`WorkoutClusterRepository`, `SportTypesRepository`,
 * `KnownLocationsRepository`, `RoutesRepository`) to register persistence ports without upward
 * imports in `database/` (`REQ-DAT-041.1`, `REQ-DAT-055.1`, `ATT-10139`).
 */
object ClusterPersistencePorts {

    fun interface RefreshListener {
        fun onRefreshClustersRequested(context: Context)
    }

    @Volatile
    private var storagePortProvider: ((Context) -> ClusterStoragePort)? = null

    @Volatile
    private var sportTypePortProvider: ((Context) -> ClusterSportTypePort)? = null

    @Volatile
    private var knownLocationsPortProvider: ((Context) -> ClusterKnownLocationsPort)? = null

    @Volatile
    private var routesPortProvider: ((Context) -> ClusterRoutesPort)? = null

    private val refreshListeners = CopyOnWriteArrayList<RefreshListener>()

    fun registerStoragePortProvider(provider: ((Context) -> ClusterStoragePort)?) {
        storagePortProvider = provider
    }

    fun registerSportTypePortProvider(provider: ((Context) -> ClusterSportTypePort)?) {
        sportTypePortProvider = provider
    }

    fun registerKnownLocationsPortProvider(provider: ((Context) -> ClusterKnownLocationsPort)?) {
        knownLocationsPortProvider = provider
    }

    fun registerRoutesPortProvider(provider: ((Context) -> ClusterRoutesPort)?) {
        routesPortProvider = provider
    }

    fun registerRefreshListener(listener: RefreshListener) {
        if (!refreshListeners.contains(listener)) {
            refreshListeners.add(listener)
        }
    }

    fun resolveStoragePort(context: Context): ClusterStoragePort =
        storagePortProvider?.invoke(context) ?: DirectSqliteClusterStoragePort(context)

    fun resolveSportTypePort(context: Context): ClusterSportTypePort =
        sportTypePortProvider?.invoke(context) ?: DirectSqliteClusterSportTypePort(context)

    fun resolveKnownLocationsPort(context: Context): ClusterKnownLocationsPort =
        knownLocationsPortProvider?.invoke(context) ?: DirectSqliteClusterKnownLocationsPort(context)

    fun resolveRoutesPort(context: Context): ClusterRoutesPort =
        routesPortProvider?.invoke(context) ?: DirectSqliteClusterRoutesPort(context)

    fun notifyClustersRefreshRequested(context: Context) {
        for (listener in refreshListeners) {
            try {
                listener.onRefreshClustersRequested(context)
            } catch (_: RuntimeException) {
                // Isolate observer failures
            }
        }
    }
}
