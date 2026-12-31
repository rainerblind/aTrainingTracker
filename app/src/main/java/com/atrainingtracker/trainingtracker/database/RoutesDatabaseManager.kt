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


import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.database.mapRows
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.TrackingSQLiteOpenHelper
import android.util.Log
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.util.safeEnumValueOf
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil


data class RouteSummary(
    val id: Long,
    val externalId: String,
    val name: String,
    val description: String,
    val isSelected: Boolean,
    val distance: Double,
    val elevationGain: Double,
    val bSportType: BSportType,
    val source: RouteSource,
    val clusterId: Long = -1L,
    val minLat: Double? = null,
    val minLng: Double? = null,
    val maxLat: Double? = null,
    val maxLng: Double? = null,
    val syncedAt: Long = 0L
)

enum class RouteSource(
    val displayNameResId: Int
) {
    STRAVA(R.string.Strava),
    LOCAL_GPX(R.string.GPX),
    WORKOUT(R.string.route_source_workout);

    companion object {
        /**
         * Safe helper to convert a string (from DB) back to the enum.
         * Useful when reading from the 'source' column.
         */
        fun fromString(value: String?): RouteSource {
            return entries.find { it.name == value } ?: LOCAL_GPX
        }
    }
}

data class RouteWithPath(
    val summary: RouteSummary,
    val path: List<PathPoint>,
    val waypoints: List<RouteWaypoint> = emptyList(),
    val climbs: List<Climb> = emptyList(),
    val latLngs: List<LatLng> = path.map { it.latLng }
)


class RoutesDatabaseManager private constructor(context: Context) {

    private val dbHelper = RoutesDbHelper(context)
    @Volatile
    private var mDatabase: SQLiteDatabase? = null

    /**
     * Returns a writable database instance and ensures it remains open.
     * Re-opens if closed (e.g., by a backup process) to prevent IllegalStateException (ATT-289).
     */
    fun getDatabase(): SQLiteDatabase {
        val db = mDatabase
        if (db != null && db.isOpen) {
            return db
        }
        return synchronized(this) {
            val db2 = mDatabase
            if (db2 != null && db2.isOpen) {
                db2
            } else {
                // If the database was closed, ensure the helper clears its reference
                if (mDatabase != null) {
                    dbHelper.close()
                }
                dbHelper.writableDatabase.also { mDatabase = it }
            }
        }
    }

    /**
     * Executes [block] inside a single SQLite transaction on `Routes.db`, committing on normal
     * completion and rolling back automatically on exception (`REQ-ARC-011.2`, `coding_standards.md` §2.5).
     */
    fun <T> runInTransaction(block: () -> T): T = getDatabase().inTransaction { block() }

    companion object {
        private const val BATCH_SELECT_CHUNK_SIZE = 500

        @Volatile
        private var instance: RoutesDatabaseManager? = null

        /**
         * Thread-safe Singleton access
         */
        @JvmStatic
        fun getInstance(context: Context): RoutesDatabaseManager {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: RoutesDatabaseManager(appContext).also {
                    instance = it
                }
            }
        }

        @JvmStatic
        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: RoutesDatabaseManager? = null) {
            val previous = synchronized(this) {
                instance.also { instance = newInstance }
            }
            if (previous != null && previous !== newInstance) {
                previous.mDatabase = null
                runCatching { previous.dbHelper.close() }
            }
        }
    }

    /**
     * Inserts a new route into the database, optionally persisting waypoints.
     */
    fun insertRoute(
        summary: RouteSummary,
        path: List<PathPoint>,
        waypoints: List<RouteWaypoint> = emptyList()
    ): Long {
        return getDatabase().inTransaction { db ->
            // 1. Calculate Bounds if missing (ATT-352, REQ-DAT-047.4)
            var minLat = summary.minLat; var maxLat = summary.maxLat
            var minLng = summary.minLng; var maxLng = summary.maxLng

            if (minLat == null && path.isNotEmpty()) {
                val bounds = StreamSummaryCalculator.computeBounds(path.map { it.latLng })
                if (bounds != null) {
                    minLat = bounds.minLat
                    maxLat = bounds.maxLat
                    minLng = bounds.minLng
                    maxLng = bounds.maxLng
                }
            }

            // 2. Insert Summary
            val values = ContentValues().apply {
                put(RouteContract.COLUMN_EXTERNAL_ID, summary.externalId)
                put(RouteContract.COLUMN_NAME, summary.name)
                put(RouteContract.COLUMN_DESCRIPTION, summary.description)
                put(RouteContract.COLUMN_DISTANCE, summary.distance)
                put(RouteContract.COLUMN_ELEVATION_GAIN, summary.elevationGain)
                put(RouteContract.COLUMN_SPORT_TYPE, summary.bSportType.name)
                put(RouteContract.COLUMN_SOURCE, summary.source.name)
                put(RouteContract.COLUMN_CLUSTER_ID, summary.clusterId)
                put(RouteContract.COLUMN_BOUND_MIN_LAT, minLat)
                put(RouteContract.COLUMN_BOUND_MIN_LNG, minLng)
                put(RouteContract.COLUMN_BOUND_MAX_LAT, maxLat)
                put(RouteContract.COLUMN_BOUND_MAX_LNG, maxLng)
                put(RouteContract.COLUMN_SYNCED_AT, if (summary.syncedAt > 0L) summary.syncedAt else System.currentTimeMillis())
            }
            // 2. Check for existing route with same externalId and source to prevent duplicates (ATT-1078)
            var existingId: Long = -1L
            val duplicateIds = mutableListOf<Long>()
            if (!summary.externalId.isNullOrBlank()) {
                db.query(
                    RouteContract.TABLE_ROUTES,
                    arrayOf(RouteContract.COLUMN_ID),
                    "${RouteContract.COLUMN_EXTERNAL_ID} = ? AND ${RouteContract.COLUMN_SOURCE} = ?",
                    arrayOf(summary.externalId, summary.source.name),
                    null,
                    null,
                    "${RouteContract.COLUMN_ID} ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ID))
                        if (existingId == -1L) {
                            existingId = id
                        } else {
                            duplicateIds.add(id)
                        }
                    }
                }
            }

            // Prune any legacy duplicate rows if found
            for (dupId in duplicateIds) {
                db.delete(RouteContract.TABLE_ROUTE_WAYPOINTS, "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?", arrayOf(dupId.toString()))
                db.delete(RouteContract.TABLE_ROUTE_POINTS, "${RouteContract.COLUMN_ROUTE_ID_FK} = ?", arrayOf(dupId.toString()))
                db.delete(RouteContract.TABLE_ROUTES, "${RouteContract.COLUMN_ID} = ?", arrayOf(dupId.toString()))
            }

            val routeId: Long
            if (existingId != -1L) {
                db.update(
                    RouteContract.TABLE_ROUTES,
                    values,
                    "${RouteContract.COLUMN_ID} = ?",
                    arrayOf(existingId.toString())
                )
                db.delete(
                    RouteContract.TABLE_ROUTE_POINTS,
                    "${RouteContract.COLUMN_ROUTE_ID_FK} = ?",
                    arrayOf(existingId.toString())
                )
                db.delete(
                    RouteContract.TABLE_ROUTE_WAYPOINTS,
                    "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?",
                    arrayOf(existingId.toString())
                )
                routeId = existingId
            } else {
                routeId = db.insert(RouteContract.TABLE_ROUTES, null, values)
                if (routeId == -1L) {
                    throw android.database.sqlite.SQLiteException("Failed to insert route '${summary.name}'")
                }
            }

            insertRoutePointsInternal(db, routeId, path)
            insertWaypointsInternal(db, routeId, waypoints)
            routeId
        }
    }

    private fun insertRoutePointsInternal(db: SQLiteDatabase, routeId: Long, path: List<PathPoint>) {
        path.forEach { point ->
            val pValues = ContentValues().apply {
                put(RouteContract.COLUMN_ROUTE_ID_FK, routeId)
                put(RouteContract.COLUMN_LAT, point.latLng.latitude)
                put(RouteContract.COLUMN_LNG, point.latLng.longitude)
                put(RouteContract.COLUMN_DIST_FROM_START, point.distance)
                put(RouteContract.COLUMN_ALTITUDE, point.altitude)
            }
            if (db.insert(RouteContract.TABLE_ROUTE_POINTS, null, pValues) == -1L) {
                throw android.database.sqlite.SQLiteException("Failed to insert route point for routeId=$routeId")
            }
        }
    }

    /**
     * Inserts a list of waypoints for a given route ID.
     */
    fun insertWaypoints(routeId: Long, waypoints: List<RouteWaypoint>) {
        if (waypoints.isEmpty()) return
        getDatabase().inTransaction { db ->
            insertWaypointsInternal(db, routeId, waypoints)
        }
    }

    private fun insertWaypointsInternal(db: SQLiteDatabase, routeId: Long, waypoints: List<RouteWaypoint>) {
        waypoints.forEach { wpt ->
            val pValues = ContentValues().apply {
                put(RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK, routeId)
                put(RouteContract.COLUMN_WAYPOINT_NAME, wpt.name)
                put(RouteContract.COLUMN_WAYPOINT_DESCRIPTION, wpt.description)
                put(RouteContract.COLUMN_WAYPOINT_LAT, wpt.latLng.latitude)
                put(RouteContract.COLUMN_WAYPOINT_LNG, wpt.latLng.longitude)
                put(RouteContract.COLUMN_WAYPOINT_ELEVATION, wpt.altitude)
                put(RouteContract.COLUMN_WAYPOINT_DIST_FROM_START, wpt.distanceFromStart)
                put(RouteContract.COLUMN_WAYPOINT_TYPE, wpt.type.name)
            }
            if (db.insert(RouteContract.TABLE_ROUTE_WAYPOINTS, null, pValues) == -1L) {
                throw android.database.sqlite.SQLiteException(
                    "Failed to insert route waypoint for routeId=$routeId"
                )
            }
        }
    }

    /**
     * Retrieves all waypoints for a specific route ID, ordered by distance along route.
     */
    fun getWaypointsForRoute(routeId: Long): List<RouteWaypoint> {
        val db = getDatabase()
        db.query(
            RouteContract.TABLE_ROUTE_WAYPOINTS,
            null,
            "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?",
            arrayOf(routeId.toString()),
            null,
            null,
            "${RouteContract.COLUMN_WAYPOINT_DIST_FROM_START} ASC, ${RouteContract.COLUMN_WAYPOINT_ID} ASC"
        ).use { cursor ->
            return mapCursorToRouteWaypoints(cursor)
        }
    }

    /**
     * Deletes all waypoints for a specific route ID.
     */
    fun deleteWaypointsForRoute(routeId: Long): Int {
        val db = getDatabase()
        return db.delete(
            RouteContract.TABLE_ROUTE_WAYPOINTS,
            "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?",
            arrayOf(routeId.toString())
        )
    }

    /**
     * Updates the metadata of an existing route (Name, Description, SportType).
     * @return The number of rows affected.
     */
    fun updateRouteSummary(summary: RouteSummary): Int {
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_NAME, summary.name)
            put(RouteContract.COLUMN_DESCRIPTION, summary.description)
            put(RouteContract.COLUMN_SPORT_TYPE, summary.bSportType.name)
            put(RouteContract.COLUMN_CLUSTER_ID, summary.clusterId)
            put(RouteContract.COLUMN_BOUND_MIN_LAT, summary.minLat)
            put(RouteContract.COLUMN_BOUND_MIN_LNG, summary.minLng)
            put(RouteContract.COLUMN_BOUND_MAX_LAT, summary.maxLat)
            put(RouteContract.COLUMN_BOUND_MAX_LNG, summary.maxLng)
        }

        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_ID} = ?",
            arrayOf(summary.id.toString())
        )
    }

    /**
     * Lightweight metadata-only rename for any route linked to [clusterId] (REQ-GEO-003, ATT-8133).
     * Updates only `routes.name` without loading or rewriting `route_points` or `route_waypoints`.
     */
    fun updateRouteNameByClusterId(clusterId: Long, newName: String): Int {
        if (clusterId == -1L || newName.isBlank()) return 0
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_NAME, newName)
        }
        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_CLUSTER_ID} = ? AND ${RouteContract.COLUMN_NAME} != ?",
            arrayOf(clusterId.toString(), newName)
        )
    }

    /**
     * Retrieves all route summaries without loading heavy path points or waypoint geometries (REQ-DAT-034, ATT-4008).
     * Eliminates N+1 query amplification for metadata-only consumers.
     */
    fun getAllRouteSummaries(): List<RouteSummary> {
        val db = getDatabase()
        db.query(
            RouteContract.TABLE_ROUTES,
            null,
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            return mapCursorToRouteSummaries(cursor)
        }
    }

    /**
     * Returns the initial start coordinate (`MIN(id)` in `route_points`) for every stored route
     * in `Routes.db` without loading full path geometries (`REQ-DAT-016.3`, `ATT-10487`).
     */
    fun getAllRouteStartLocations(): List<LatLng> {
        val db = getDatabase()
        val sql = """
            SELECT rp.${RouteContract.COLUMN_LAT}, rp.${RouteContract.COLUMN_LNG}
            FROM ${RouteContract.TABLE_ROUTE_POINTS} rp
            INNER JOIN (
                SELECT rp2.${RouteContract.COLUMN_ROUTE_ID_FK}, MIN(rp2.${RouteContract.COLUMN_POINT_ID}) AS min_id
                FROM ${RouteContract.TABLE_ROUTE_POINTS} rp2
                INNER JOIN ${RouteContract.TABLE_ROUTES} r
                    ON r.${RouteContract.COLUMN_ID} = rp2.${RouteContract.COLUMN_ROUTE_ID_FK}
                GROUP BY rp2.${RouteContract.COLUMN_ROUTE_ID_FK}
            ) first_pts
                ON rp.${RouteContract.COLUMN_ROUTE_ID_FK} = first_pts.${RouteContract.COLUMN_ROUTE_ID_FK}
                AND rp.${RouteContract.COLUMN_POINT_ID} = first_pts.min_id
            WHERE rp.${RouteContract.COLUMN_LAT} IS NOT NULL
                AND rp.${RouteContract.COLUMN_LNG} IS NOT NULL
            ORDER BY rp.${RouteContract.COLUMN_ROUTE_ID_FK} ASC
        """.trimIndent()
        val starts = ArrayList<LatLng>()
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.isNull(0) || cursor.isNull(1)) continue
                val lat = cursor.getDouble(0)
                val lng = cursor.getDouble(1)
                if (lat.isFinite() && lng.isFinite()) {
                    starts.add(LatLng(lat, lng))
                }
            }
        }
        return starts
    }

    /**
     * Retrieves all routes with their full coordinate path and waypoints.
     * Uses batched queries for path points and waypoints to eliminate N+1 query amplification (REQ-DAT-034, ATT-4008).
     */
    fun getAllRoutes(): List<RouteWithPath> {
        val summaries = getAllRouteSummaries()
        if (summaries.isEmpty()) return emptyList()

        val db = getDatabase()
        val pathPointsByRoute = mutableMapOf<Long, MutableList<PathPoint>>()
        db.query(
            RouteContract.TABLE_ROUTE_POINTS,
            null,
            null,
            null,
            null,
            null,
            "${RouteContract.COLUMN_ROUTE_ID_FK} ASC, ${RouteContract.COLUMN_POINT_ID} ASC"
        ).use { cursor ->
            val indices = PathPointIndices(cursor)
            val routeIdIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ROUTE_ID_FK)
            while (cursor.moveToNext()) {
                val routeId = cursor.getLong(routeIdIdx)
                val point = mapCursorToPathPoint(cursor, indices)
                pathPointsByRoute.getOrPut(routeId) { mutableListOf() }.add(point)
            }
        }

        val waypointsByRoute = mutableMapOf<Long, MutableList<RouteWaypoint>>()
        db.query(
            RouteContract.TABLE_ROUTE_WAYPOINTS,
            null,
            null,
            null,
            null,
            null,
            "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} ASC, ${RouteContract.COLUMN_WAYPOINT_ID} ASC"
        ).use { cursor ->
            val indices = WaypointIndices(cursor)
            while (cursor.moveToNext()) {
                val routeId = cursor.getLong(indices.routeIdIdx)
                val waypoint = mapCursorToRouteWaypoint(cursor, indices)
                waypointsByRoute.getOrPut(routeId) { mutableListOf() }.add(waypoint)
            }
        }

        return summaries.map { summary ->
            RouteWithPath(
                summary = summary,
                path = pathPointsByRoute[summary.id] ?: emptyList(),
                waypoints = waypointsByRoute[summary.id] ?: emptyList()
            )
        }
    }


    /**
     * Retrieves a route by its database ID.
     */
    fun getRouteById(routeId: Long): RouteWithPath? {
        val db = getDatabase()
        db.query(
            RouteContract.TABLE_ROUTES,
            null,
            "${RouteContract.COLUMN_ID} = ?",
            arrayOf(routeId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val routeSummary = mapCursorToRouteSummary(cursor)
                val pathPoints = getRoutePath(routeSummary.id)
                val waypoints = getWaypointsForRoute(routeSummary.id)
                return RouteWithPath(routeSummary, pathPoints, waypoints)
            }
        }
        return null
    }

    /**
     * Updates the synced_at timestamp of an existing route.
     */
    fun updateRouteSyncedAt(routeId: Long, timestamp: Long): Int {
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_SYNCED_AT, timestamp)
        }
        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_ID} = ?",
            arrayOf(routeId.toString())
        )
    }

    /**
     * Prunes cached Strava routes that have not been refreshed within [maxAgeMs] (default 7 days).
     * Routes with RouteSource.LOCAL_GPX or WORKOUT are never pruned.
     */
    fun pruneExpiredStravaRoutes(maxAgeMs: Long = 7 * 24 * 60 * 60 * 1000L): Int {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        return getDatabase().inTransaction { db ->
            val selection = "${RouteContract.COLUMN_SOURCE} = ? AND ${RouteContract.COLUMN_SYNCED_AT} > 0 AND ${RouteContract.COLUMN_SYNCED_AT} < ?"
            val selectionArgs = arrayOf(RouteSource.STRAVA.name, cutoff.toString())

            val expiredIds = db.query(
                RouteContract.TABLE_ROUTES,
                arrayOf(RouteContract.COLUMN_ID),
                selection,
                selectionArgs,
                null, null, null
            ).mapRows { cursor ->
                cursor.getLong(cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ID))
            }

            for (id in expiredIds) {
                db.delete(RouteContract.TABLE_ROUTE_WAYPOINTS, "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?", arrayOf(id.toString()))
                db.delete(RouteContract.TABLE_ROUTE_POINTS, "${RouteContract.COLUMN_ROUTE_ID_FK} = ?", arrayOf(id.toString()))
                db.delete(RouteContract.TABLE_ROUTES, "${RouteContract.COLUMN_ID} = ?", arrayOf(id.toString()))
            }

            expiredIds.size
        }
    }

    /**
     * Prunes local Strava routes whose externalId is not present in [activeStravaIds]
     * (e.g. unstarred or deleted on Strava).
     */
    fun pruneOrphanStravaRoutes(activeStravaIds: Set<String>): Int {
        return getDatabase().inTransaction { db ->
            val orphanIds = mutableListOf<Long>()
            db.query(
                RouteContract.TABLE_ROUTES,
                arrayOf(RouteContract.COLUMN_ID, RouteContract.COLUMN_EXTERNAL_ID),
                "${RouteContract.COLUMN_SOURCE} = ?",
                arrayOf(RouteSource.STRAVA.name),
                null, null, null
            ).use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ID)
                val extIdIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_EXTERNAL_ID)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val extId = cursor.getString(extIdIdx)
                    if (extId.isNullOrEmpty() || !activeStravaIds.contains(extId)) {
                        orphanIds.add(id)
                    }
                }
            }

            for (id in orphanIds) {
                db.delete(RouteContract.TABLE_ROUTE_WAYPOINTS, "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?", arrayOf(id.toString()))
                db.delete(RouteContract.TABLE_ROUTE_POINTS, "${RouteContract.COLUMN_ROUTE_ID_FK} = ?", arrayOf(id.toString()))
                db.delete(RouteContract.TABLE_ROUTES, "${RouteContract.COLUMN_ID} = ?", arrayOf(id.toString()))
            }

            orphanIds.size
        }
    }

    /**
     * Duplicates an existing route into an athlete-owned local GPX route (RouteSource.LOCAL_GPX).
     * Clears externalId to decouple it from Strava synchronization and TTL eviction.
     */
    fun duplicateRouteAsLocal(routeId: Long): Long {
        val route = getRouteById(routeId) ?: return -1L
        val duplicatedSummary = route.summary.copy(
            id = 0L,
            externalId = "",
            name = "${route.summary.name} (Local)",
            source = RouteSource.LOCAL_GPX,
            syncedAt = 0L
        )
        return insertRoute(duplicatedSummary, route.path, route.waypoints)
    }

    /**
     * Returns the set of all distinct cluster IDs linked to at least one route in a single SQL query
     * (`REQ-STB-046.4`), eliminating N+1 `getRouteByClusterId` lookups during cluster refresh.
     */
    fun getLinkedClusterIds(): Set<Long> {
        val linked = HashSet<Long>()
        val db = getDatabase()
        db.query(
            true,
            RouteContract.TABLE_ROUTES,
            arrayOf(RouteContract.COLUMN_CLUSTER_ID),
            "${RouteContract.COLUMN_CLUSTER_ID} IS NOT NULL AND ${RouteContract.COLUMN_CLUSTER_ID} != -1",
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                if (!cursor.isNull(0)) {
                    linked.add(cursor.getLong(0))
                }
            }
        }
        return linked
    }

    /**
     * Batch-loads ordered route path points for [clusterIds] in chunked (`<= 500` args) SQL queries,
     * skipping waypoint tables (`REQ-STB-046.4`). When multiple routes share a cluster ID, the first
     * route encountered per cluster ID is selected consistently with [getRouteByClusterId].
     */
    fun getRoutePathsForClusterIds(clusterIds: Collection<Long>): Map<Long, List<PathPoint>> {
        val db = getDatabase()
        val routeIdToClusterId = loadFirstRouteIdPerCluster(db, clusterIds)
        if (routeIdToClusterId.isEmpty()) return emptyMap()
        return loadRoutePathsByRouteIds(db, routeIdToClusterId)
    }

    private fun loadFirstRouteIdPerCluster(
        db: SQLiteDatabase,
        clusterIds: Collection<Long>
    ): Map<Long, Long> {
        val routeIdToClusterId = LinkedHashMap<Long, Long>()
        val seenClusterIds = HashSet<Long>()
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(clusterIds)) {
            val placeholders = SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)
            val selection = "${RouteContract.COLUMN_CLUSTER_ID} IN ($placeholders)"
            db.query(
                RouteContract.TABLE_ROUTES,
                arrayOf(RouteContract.COLUMN_ID, RouteContract.COLUMN_CLUSTER_ID),
                selection,
                chunkArgs,
                null,
                null,
                null
            ).use { cursor ->
                collectFirstRouteIdPerCluster(cursor, seenClusterIds, routeIdToClusterId)
            }
        }
        return routeIdToClusterId
    }

    private fun collectFirstRouteIdPerCluster(
        cursor: android.database.Cursor,
        seenClusterIds: MutableSet<Long>,
        routeIdToClusterId: MutableMap<Long, Long>
    ) {
        while (cursor.moveToNext()) {
            val routeId = cursor.getLong(0)
            val clusterId = cursor.getLong(1)
            if (seenClusterIds.add(clusterId)) {
                routeIdToClusterId[routeId] = clusterId
            }
        }
    }

    private fun loadRoutePathsByRouteIds(
        db: SQLiteDatabase,
        routeIdToClusterId: Map<Long, Long>
    ): Map<Long, List<PathPoint>> {
        val pathsByCluster = LinkedHashMap<Long, MutableList<PathPoint>>(routeIdToClusterId.size)
        val projection = arrayOf(
            RouteContract.COLUMN_ROUTE_ID_FK,
            RouteContract.COLUMN_LAT,
            RouteContract.COLUMN_LNG,
            RouteContract.COLUMN_DIST_FROM_START,
            RouteContract.COLUMN_ALTITUDE
        )
        val orderBy = "${RouteContract.COLUMN_ROUTE_ID_FK} ASC, ${RouteContract.COLUMN_POINT_ID} ASC"
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(routeIdToClusterId.keys)) {
            val placeholders = SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)
            val selection = "${RouteContract.COLUMN_ROUTE_ID_FK} IN ($placeholders)"
            db.query(
                RouteContract.TABLE_ROUTE_POINTS,
                projection,
                selection,
                chunkArgs,
                null,
                null,
                orderBy
            ).use { cursor ->
                collectRoutePathPointsByCluster(cursor, routeIdToClusterId, pathsByCluster)
            }
        }
        return pathsByCluster
    }

    private fun collectRoutePathPointsByCluster(
        cursor: android.database.Cursor,
        routeIdToClusterId: Map<Long, Long>,
        pathsByCluster: MutableMap<Long, MutableList<PathPoint>>
    ) {
        val routeFkIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ROUTE_ID_FK)
        val indices = PathPointIndices(cursor)
        while (cursor.moveToNext()) {
            val clusterId = routeIdToClusterId[cursor.getLong(routeFkIdx)] ?: continue
            pathsByCluster.getOrPut(clusterId) { ArrayList() }.add(mapCursorToPathPoint(cursor, indices))
        }
    }

    /**
     * Retrieves a route linked to a specific cluster ID.
     */
    fun getRouteByClusterId(clusterId: Long): RouteWithPath? {
        val db = getDatabase()
        db.query(
            RouteContract.TABLE_ROUTES,
            null,
            "${RouteContract.COLUMN_CLUSTER_ID} = ?",
            arrayOf(clusterId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val routeSummary = mapCursorToRouteSummary(cursor)
                val pathPoints = getRoutePath(routeSummary.id)
                val waypoints = getWaypointsForRoute(routeSummary.id)
                return RouteWithPath(routeSummary, pathPoints, waypoints)
            }
        }
        return null
    }

    /**
     * Toggles whether a route is marked for detailed display on the map.
     */
    fun setRouteSelected(routeId: Long, isSelected: Boolean): Int {
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_IS_SELECTED, if (isSelected) 1 else 0)
        }
        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_ID} = ?",
            arrayOf(routeId.toString())
        )
    }

    /**
     * Atomically updates selection state for multiple routes within a single SQLite transaction
     * (chunked below SQLite's 999 bind-parameter ceiling; REQ-MAP-088.4).
     */
    fun setRoutesSelected(routeIds: Collection<Long>, isSelected: Boolean): Int {
        val uniqueIds = routeIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_IS_SELECTED, if (isSelected) 1 else 0)
        }
        var updatedRows = 0
        db.beginTransaction()
        try {
            for (chunk in uniqueIds.chunked(BATCH_SELECT_CHUNK_SIZE)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = chunk.map { it.toString() }.toTypedArray()
                updatedRows += db.update(
                    RouteContract.TABLE_ROUTES,
                    values,
                    "${RouteContract.COLUMN_ID} IN ($placeholders)",
                    args
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updatedRows
    }

    /**
     * Retrieves only the path points for a specific route ID.
     */
    fun getRoutePath(routeId: Long): List<PathPoint> {
        val db = getDatabase()
        db.query(
            RouteContract.TABLE_ROUTE_POINTS,
            null,
            "${RouteContract.COLUMN_ROUTE_ID_FK} = ?",
            arrayOf(routeId.toString()),
            null,
            null,
            "${RouteContract.COLUMN_POINT_ID} ASC" // Maintain sequence
        ).use { cursor ->
            return mapCursorToPathPoints(cursor)
        }
    }

    internal class WaypointIndices(cursor: android.database.Cursor) {
        val idIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_ID)
        val routeIdIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK)
        val nameIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_NAME)
        val descIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_DESCRIPTION)
        val latIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_LAT)
        val lngIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_LNG)
        val elevIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_ELEVATION)
        val distIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_DIST_FROM_START)
        val typeIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_WAYPOINT_TYPE)
    }

    internal class PathPointIndices(cursor: android.database.Cursor) {
        val latIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_LAT)
        val lngIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_LNG)
        val distIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_DIST_FROM_START)
        val altIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ALTITUDE)
    }

    internal class RouteSummaryIndices(cursor: android.database.Cursor) {
        val idIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ID)
        val extIdIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_EXTERNAL_ID)
        val nameIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_NAME)
        val descIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_DESCRIPTION)
        val isSelectedIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_IS_SELECTED)
        val distIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_DISTANCE)
        val elevIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_ELEVATION_GAIN)
        val sportIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_SPORT_TYPE)
        val sourceIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_SOURCE)
        val clusterIdIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_CLUSTER_ID)
        val minLatIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_BOUND_MIN_LAT)
        val minLngIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_BOUND_MIN_LNG)
        val maxLatIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_BOUND_MAX_LAT)
        val maxLngIdx = cursor.getColumnIndexOrThrow(RouteContract.COLUMN_BOUND_MAX_LNG)
        val syncedAtIdx = cursor.getColumnIndex(RouteContract.COLUMN_SYNCED_AT)
    }

    /**
     * Maps a single cursor row positioned at a waypoint record to a [RouteWaypoint].
     * Adheres to REQ-DAT-025: Does not advance or close the cursor.
     */
    fun mapCursorToRouteWaypoint(cursor: android.database.Cursor): RouteWaypoint {
        return mapCursorToRouteWaypoint(cursor, WaypointIndices(cursor))
    }

    internal fun mapCursorToRouteWaypoint(cursor: android.database.Cursor, indices: WaypointIndices): RouteWaypoint {
        val typeStr = cursor.getString(indices.typeIdx)
        val type = safeEnumValueOf(typeStr, WaypointType.GENERIC)
        return RouteWaypoint(
            id = cursor.getLong(indices.idIdx),
            routeId = cursor.getLong(indices.routeIdIdx),
            latLng = LatLng(cursor.getDouble(indices.latIdx), cursor.getDouble(indices.lngIdx)),
            altitude = if (cursor.isNull(indices.elevIdx)) 0.0 else cursor.getDouble(indices.elevIdx),
            name = cursor.getString(indices.nameIdx) ?: "",
            description = cursor.getString(indices.descIdx) ?: "",
            type = type,
            distanceFromStart = cursor.getDouble(indices.distIdx)
        )
    }

    /**
     * Maps an open cursor to a list of [RouteWaypoint] items using single-pass index caching.
     */
    fun mapCursorToRouteWaypoints(cursor: android.database.Cursor): List<RouteWaypoint> {
        val waypoints = mutableListOf<RouteWaypoint>()
        val indices = WaypointIndices(cursor)
        while (cursor.moveToNext()) {
            waypoints.add(mapCursorToRouteWaypoint(cursor, indices))
        }
        return waypoints
    }

    /**
     * Maps a single cursor row positioned at a path point record to a [PathPoint].
     * Adheres to REQ-DAT-025: Does not advance or close the cursor.
     */
    fun mapCursorToPathPoint(cursor: android.database.Cursor): PathPoint {
        return mapCursorToPathPoint(cursor, PathPointIndices(cursor))
    }

    internal fun mapCursorToPathPoint(cursor: android.database.Cursor, indices: PathPointIndices): PathPoint {
        return PathPoint(
            latLng = com.google.android.gms.maps.model.LatLng(
                cursor.getDouble(indices.latIdx),
                cursor.getDouble(indices.lngIdx)
            ),
            distance = cursor.getDouble(indices.distIdx),
            altitude = if (cursor.isNull(indices.altIdx)) null else cursor.getDouble(indices.altIdx)
        )
    }

    /**
     * Maps an open cursor to a list of [PathPoint] items using single-pass index caching.
     */
    fun mapCursorToPathPoints(cursor: android.database.Cursor): List<PathPoint> {
        val pathPoints = mutableListOf<PathPoint>()
        val indices = PathPointIndices(cursor)
        while (cursor.moveToNext()) {
            pathPoints.add(mapCursorToPathPoint(cursor, indices))
        }
        return pathPoints
    }

    /**
     * Helper to map a cursor row to a [RouteSummary] object.
     * Adheres to REQ-DAT-025: Does not advance or close the cursor.
     */
    internal fun mapCursorToRouteSummary(cursor: android.database.Cursor): RouteSummary {
        return mapCursorToRouteSummary(cursor, RouteSummaryIndices(cursor))
    }

    internal fun mapCursorToRouteSummary(cursor: android.database.Cursor, indices: RouteSummaryIndices): RouteSummary {
        val syncedAt = if (indices.syncedAtIdx != -1 && !cursor.isNull(indices.syncedAtIdx)) cursor.getLong(indices.syncedAtIdx) else 0L

        val sportString = cursor.getString(indices.sportIdx)
        val sportType = safeEnumValueOf(sportString, BSportType.UNKNOWN)

        return RouteSummary(
            id = cursor.getLong(indices.idIdx),
            externalId = cursor.getString(indices.extIdIdx) ?: "",
            name = cursor.getString(indices.nameIdx) ?: "Unknown Route",
            description = cursor.getString(indices.descIdx) ?: "",
            isSelected = cursor.getInt(indices.isSelectedIdx) == 1,
            distance = cursor.getDouble(indices.distIdx),
            elevationGain = cursor.getDouble(indices.elevIdx),
            bSportType = sportType,
            source = RouteSource.fromString(cursor.getString(indices.sourceIdx)),
            clusterId = if (indices.clusterIdIdx != -1 && !cursor.isNull(indices.clusterIdIdx)) {
                cursor.getLong(indices.clusterIdIdx)
            } else {
                -1L
            },
            minLat = if (cursor.isNull(indices.minLatIdx)) null else cursor.getDouble(indices.minLatIdx),
            minLng = if (cursor.isNull(indices.minLngIdx)) null else cursor.getDouble(indices.minLngIdx),
            maxLat = if (cursor.isNull(indices.maxLatIdx)) null else cursor.getDouble(indices.maxLatIdx),
            maxLng = if (cursor.isNull(indices.maxLngIdx)) null else cursor.getDouble(indices.maxLngIdx),
            syncedAt = syncedAt
        )
    }

    /**
     * Maps an open cursor to a list of [RouteSummary] items using single-pass index caching.
     */
    fun mapCursorToRouteSummaries(cursor: android.database.Cursor): List<RouteSummary> {
        val summaries = mutableListOf<RouteSummary>()
        val indices = RouteSummaryIndices(cursor)
        while (cursor.moveToNext()) {
            summaries.add(mapCursorToRouteSummary(cursor, indices))
        }
        return summaries
    }

    /**
     * Clears the cluster ID for any route linked to it (SCRUM-217).
     */
    fun clearClusterLink(clusterId: Long): Int {
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_CLUSTER_ID, -1L)
        }
        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_CLUSTER_ID} = ?",
            arrayOf(clusterId.toString())
        )
    }

    /**
     * Reassigns all routes linked to source cluster ID to target cluster ID (ATT-5666 / REQ-SET-089).
     */
    fun reassignClusterRoutes(sourceId: Long, targetId: Long): Int {
        val db = getDatabase()
        val values = ContentValues().apply {
            put(RouteContract.COLUMN_CLUSTER_ID, targetId)
        }
        return db.update(
            RouteContract.TABLE_ROUTES,
            values,
            "${RouteContract.COLUMN_CLUSTER_ID} = ?",
            arrayOf(sourceId.toString())
        )
    }

    /** Returns IDs of all routes currently linked to [clusterId] (`REQ-STB-066.1.1`). */
    fun getRouteIdsForCluster(clusterId: Long): List<Long> {
        val ids = mutableListOf<Long>()
        getDatabase().query(
            RouteContract.TABLE_ROUTES,
            arrayOf(RouteContract.COLUMN_ID),
            "${RouteContract.COLUMN_CLUSTER_ID} = ?",
            arrayOf(clusterId.toString()),
            null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0))
            }
        }
        return ids
    }

    /**
     * Returns `(routeId -> clusterId)` for all routes currently linked to a positive cluster ID
     * (`REQ-STB-066.1.1`).
     */
    fun getAllClusteredRouteLinks(): Map<Long, Long> {
        val links = LinkedHashMap<Long, Long>()
        val cCol = RouteContract.COLUMN_CLUSTER_ID
        getDatabase().query(
            RouteContract.TABLE_ROUTES,
            arrayOf(RouteContract.COLUMN_ID, cCol),
            "$cCol IS NOT NULL AND $cCol > 0",
            null, null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                links[cursor.getLong(0)] = cursor.getLong(1)
            }
        }
        return links
    }

    /** Clears `cluster_id` to `-1` for all clustered routes (`REQ-STB-066.1.1`). */
    fun clearAllClusterLinks(): Int {
        val cCol = RouteContract.COLUMN_CLUSTER_ID
        val values = ContentValues().apply { put(cCol, -1L) }
        return getDatabase().update(
            RouteContract.TABLE_ROUTES,
            values,
            "$cCol IS NOT NULL AND $cCol != -1",
            null
        )
    }

    /** Reassigns specific [routeIds] to [targetId] in `<= 500`-arg chunks (`REQ-STB-066.1.1`). */
    fun reassignRoutesToCluster(routeIds: List<Long>, targetId: Long): Int {
        if (routeIds.isEmpty()) return 0
        val db = getDatabase()
        val values = ContentValues().apply { put(RouteContract.COLUMN_CLUSTER_ID, targetId) }
        var updated = 0
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(routeIds)) {
            val placeholders = SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)
            updated += db.update(
                RouteContract.TABLE_ROUTES,
                values,
                "${RouteContract.COLUMN_ID} IN ($placeholders)",
                chunkArgs
            )
        }
        return updated
    }

    /** Restores exact `(routeId -> clusterId)` links after a failed downstream commit (`REQ-STB-066.1.1`). */
    fun restoreRouteClusterLinks(links: Map<Long, Long>): Int {
        if (links.isEmpty()) return 0
        var restored = 0
        for ((clusterId, entries) in links.entries.groupBy { it.value }) {
            restored += reassignRoutesToCluster(entries.map { it.key }, clusterId)
        }
        return restored
    }

    /**
     * Deletes a route by its internal database ID.
     */
    fun deleteRoute(routeId: Long): Int {
        val db = getDatabase()
        return db.inTransaction {
            db.delete(
                RouteContract.TABLE_ROUTE_WAYPOINTS,
                "${RouteContract.COLUMN_WAYPOINT_ROUTE_ID_FK} = ?",
                arrayOf(routeId.toString())
            )
            db.delete(
                RouteContract.TABLE_ROUTES,
                "${RouteContract.COLUMN_ID} = ?",
                arrayOf(routeId.toString())
            )
        }
    }

    /**
     * Deletes all routes originating from a specific source (e.g. RouteSource.STRAVA).
     * Due to FOREIGN KEY CASCADE on route_points, all track coordinates are automatically deleted (REQ-EXT-009).
     */
    fun deleteRoutesBySource(source: RouteSource): Int {
        val db = getDatabase()
        return db.delete(
            RouteContract.TABLE_ROUTES,
            "${RouteContract.COLUMN_SOURCE} = ?",
            arrayOf(source.name)
        )
    }


    object RouteContract {

        /**
         * Step size for the encoded polyline string.
         * 1 means every point, 20 means every 20th point.
         */
        const val ENCODING_STEP_SIZE = 20


        const val TABLE_ROUTES = "routes"
        const val COLUMN_ID = "id"
        const val COLUMN_EXTERNAL_ID = "external_id"
        const val COLUMN_NAME = "name"
        const val COLUMN_DESCRIPTION = "description"
        const val COLUMN_DISTANCE = "distance"
        const val COLUMN_ELEVATION_GAIN = "elevation_gain"
        const val COLUMN_SPORT_TYPE = "sport_type"
        const val COLUMN_SOURCE = "source"
        const val COLUMN_IS_SELECTED = "is_selected"
        const val COLUMN_CLUSTER_ID = "cluster_id"
        const val COLUMN_BOUND_MIN_LAT = "bound_min_lat"
        const val COLUMN_BOUND_MIN_LNG = "bound_min_lng"
        const val COLUMN_BOUND_MAX_LAT = "bound_max_lat"
        const val COLUMN_BOUND_MAX_LNG = "bound_max_lng"
        const val COLUMN_SYNCED_AT = "synced_at"

        const val TABLE_ROUTE_POINTS = "route_points"
        const val COLUMN_POINT_ID = "id"
        const val COLUMN_ROUTE_ID_FK = "route_id"
        const val COLUMN_LAT = "lat"
        const val COLUMN_LNG = "lng"
        const val COLUMN_DIST_FROM_START = "distance_from_start"
        const val COLUMN_ALTITUDE = "elevation"

        const val TABLE_ROUTE_WAYPOINTS = "route_waypoints"
        const val COLUMN_WAYPOINT_ID = "id"
        const val COLUMN_WAYPOINT_ROUTE_ID_FK = "route_id"
        const val COLUMN_WAYPOINT_NAME = "name"
        const val COLUMN_WAYPOINT_DESCRIPTION = "description"
        const val COLUMN_WAYPOINT_LAT = "lat"
        const val COLUMN_WAYPOINT_LNG = "lng"
        const val COLUMN_WAYPOINT_ELEVATION = "elevation"
        const val COLUMN_WAYPOINT_DIST_FROM_START = "distance_from_start"
        const val COLUMN_WAYPOINT_TYPE = "type"

        const val CREATE_TABLE_ROUTES = """
        CREATE TABLE IF NOT EXISTS $TABLE_ROUTES (
            $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
            $COLUMN_EXTERNAL_ID TEXT,
            $COLUMN_NAME TEXT,
            $COLUMN_DESCRIPTION TEXT,
            $COLUMN_DISTANCE REAL,
            $COLUMN_ELEVATION_GAIN REAL,
            $COLUMN_SPORT_TYPE TEXT,
            $COLUMN_SOURCE TEXT,
            $COLUMN_IS_SELECTED INTEGER,
            $COLUMN_CLUSTER_ID INTEGER DEFAULT -1,
            $COLUMN_BOUND_MIN_LAT REAL,
            $COLUMN_BOUND_MIN_LNG REAL,
            $COLUMN_BOUND_MAX_LAT REAL,
            $COLUMN_BOUND_MAX_LNG REAL,
            $COLUMN_SYNCED_AT INTEGER DEFAULT 0
        );
    """

        const val CREATE_TABLE_ROUTE_POINTS = """
        CREATE TABLE IF NOT EXISTS $TABLE_ROUTE_POINTS (
            $COLUMN_POINT_ID INTEGER PRIMARY KEY AUTOINCREMENT,
            $COLUMN_ROUTE_ID_FK INTEGER,
            $COLUMN_LAT REAL,
            $COLUMN_LNG REAL,
            $COLUMN_DIST_FROM_START REAL,
            $COLUMN_ALTITUDE REAL,
            FOREIGN KEY($COLUMN_ROUTE_ID_FK) REFERENCES $TABLE_ROUTES($COLUMN_ID) ON DELETE CASCADE
        );
    """

        const val CREATE_TABLE_ROUTE_WAYPOINTS = """
        CREATE TABLE IF NOT EXISTS $TABLE_ROUTE_WAYPOINTS (
            $COLUMN_WAYPOINT_ID INTEGER PRIMARY KEY AUTOINCREMENT,
            $COLUMN_WAYPOINT_ROUTE_ID_FK INTEGER,
            $COLUMN_WAYPOINT_NAME TEXT,
            $COLUMN_WAYPOINT_DESCRIPTION TEXT,
            $COLUMN_WAYPOINT_LAT REAL,
            $COLUMN_WAYPOINT_LNG REAL,
            $COLUMN_WAYPOINT_ELEVATION REAL,
            $COLUMN_WAYPOINT_DIST_FROM_START REAL,
            $COLUMN_WAYPOINT_TYPE TEXT,
            FOREIGN KEY($COLUMN_WAYPOINT_ROUTE_ID_FK) REFERENCES $TABLE_ROUTES($COLUMN_ID) ON DELETE CASCADE
        );
    """

        const val CREATE_INDEX_ROUTE_WAYPOINTS = """
        CREATE INDEX IF NOT EXISTS idx_route_waypoints_route_id ON $TABLE_ROUTE_WAYPOINTS ($COLUMN_WAYPOINT_ROUTE_ID_FK);
    """

        const val CREATE_INDEX_ROUTE_POINTS = """
        CREATE INDEX IF NOT EXISTS idx_route_points_route_id ON $TABLE_ROUTE_POINTS ($COLUMN_ROUTE_ID_FK);
    """
    }

    class RoutesDbHelper(context: Context) : TrackingSQLiteOpenHelper(
        context,
        DB_NAME,
        null,
        DB_VERSION
    ) {

        companion object {
            const val DB_NAME = "Routes.db"
            // const val DB_VERSION = 2 // Storing BSportType as String.
            // const val DB_VERSION = 3    // No more storing the polyline.
            // const val DB_VERSION = 5    // Added the description
            // const val DB_VERSION = 7    // Added spatial bounds (ATT-352)
            // const val DB_VERSION = 8    // Added synced_at for 7-day TTL cache retention (ATT-1177)
            // const val DB_VERSION = 9    // Ensure valid synced_at timestamp for existing Strava routes
            // const val DB_VERSION = 10   // Added route_waypoints table (REQ-MAP-026, ATT-58)
            const val DB_VERSION = 11   // Added idx_route_points_route_id on route_points(route_id_fk) (REQ-DAT-034, ATT-4008)
            private const val VERSION_INCOMPATIBLE_CUTOFF = 3
            private const val VERSION_CLUSTER_ID = 6

            private const val TAG = "RoutesDbHelper"
            private val DEBUG = TrainingApplication.getDebug(true)

        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(RouteContract.CREATE_TABLE_ROUTES)
            db.execSQL(RouteContract.CREATE_TABLE_ROUTE_POINTS)
            db.execSQL(RouteContract.CREATE_INDEX_ROUTE_POINTS)
            db.execSQL(RouteContract.CREATE_TABLE_ROUTE_WAYPOINTS)
            db.execSQL(RouteContract.CREATE_INDEX_ROUTE_WAYPOINTS)
        }

        override fun onOpen(db: SQLiteDatabase) {
            super.onOpen(db)
            // Enable Foreign Keys for ON DELETE CASCADE
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            Log.i(TAG, "Upgrading Routes database from $oldVersion to $newVersion")

            if (oldVersion < VERSION_INCOMPATIBLE_CUTOFF) {
                db.execSQL("DROP TABLE IF EXISTS ${RouteContract.TABLE_ROUTE_WAYPOINTS}")
                db.execSQL("DROP TABLE IF EXISTS ${RouteContract.TABLE_ROUTE_POINTS}")
                db.execSQL("DROP TABLE IF EXISTS ${RouteContract.TABLE_ROUTES}")
                onCreate(db)
                return
            }

            if (oldVersion < 5) {
                SqliteSchemaUtils.addColumnIfNotExists(
                    db, RouteContract.TABLE_ROUTES, RouteContract.COLUMN_DESCRIPTION, "TEXT"
                )
                db.execSQL(RouteContract.CREATE_TABLE_ROUTE_POINTS)
            }

            if (oldVersion < VERSION_CLUSTER_ID) {
                SqliteSchemaUtils.addColumnIfNotExists(
                    db, RouteContract.TABLE_ROUTES, RouteContract.COLUMN_CLUSTER_ID, "INTEGER", "-1"
                )
            }

            if (oldVersion < 7) {
                addBoundsColumns(db)
                migrateRouteBounds(db)
            }

            if (oldVersion < 8) {
                Log.i(TAG, "Upgrading Routes DB to Version 8 (Adding synced_at timestamp)")
                SqliteSchemaUtils.addColumnIfNotExists(
                    db, RouteContract.TABLE_ROUTES, RouteContract.COLUMN_SYNCED_AT, "INTEGER", "0"
                )
            }

            if (oldVersion < 9) {
                Log.i(TAG, "Upgrading Routes DB to Version 9 (Ensuring valid synced_at timestamp for Strava routes)")
                val now = System.currentTimeMillis()
                db.execSQL(
                    "UPDATE ${RouteContract.TABLE_ROUTES} SET ${RouteContract.COLUMN_SYNCED_AT} = ? " +
                        "WHERE ${RouteContract.COLUMN_SOURCE} = ? " +
                        "AND (${RouteContract.COLUMN_SYNCED_AT} IS NULL OR ${RouteContract.COLUMN_SYNCED_AT} <= 0)",
                    arrayOf<Any>(now, RouteSource.STRAVA.name)
                )
            }

            if (oldVersion < 10) {
                Log.i(TAG, "Upgrading Routes DB to Version 10 (Adding route_waypoints table)")
                db.execSQL(RouteContract.CREATE_TABLE_ROUTE_WAYPOINTS)
                db.execSQL(RouteContract.CREATE_INDEX_ROUTE_WAYPOINTS)
            }

            if (oldVersion < 11) {
                Log.i(TAG, "Upgrading Routes DB to Version 11 (Adding idx_route_points_route_id)")
                db.execSQL(RouteContract.CREATE_INDEX_ROUTE_POINTS)
            }
        }

        private fun addBoundsColumns(db: SQLiteDatabase) {
            for (col in arrayOf(
                RouteContract.COLUMN_BOUND_MIN_LAT, RouteContract.COLUMN_BOUND_MIN_LNG,
                RouteContract.COLUMN_BOUND_MAX_LAT, RouteContract.COLUMN_BOUND_MAX_LNG
            )) {
                SqliteSchemaUtils.addColumnIfNotExists(db, RouteContract.TABLE_ROUTES, col, "REAL")
            }
        }

        private fun migrateRouteBounds(db: SQLiteDatabase) {
            Log.i(TAG, "Populating spatial bounds for routes via single-pass SQL aggregate...")
            val sql = "SELECT p.${RouteContract.COLUMN_ROUTE_ID_FK} AS route_id, " +
                "MIN(p.${RouteContract.COLUMN_LAT}) AS min_lat, MIN(p.${RouteContract.COLUMN_LNG}) AS min_lng, " +
                "MAX(p.${RouteContract.COLUMN_LAT}) AS max_lat, MAX(p.${RouteContract.COLUMN_LNG}) AS max_lng " +
                "FROM ${RouteContract.TABLE_ROUTE_POINTS} p " +
                "INNER JOIN ${RouteContract.TABLE_ROUTES} r " +
                "ON r.${RouteContract.COLUMN_ID} = p.${RouteContract.COLUMN_ROUTE_ID_FK} " +
                "WHERE r.${RouteContract.COLUMN_BOUND_MIN_LAT} IS NULL " +
                "AND p.${RouteContract.COLUMN_LAT} IS NOT NULL AND p.${RouteContract.COLUMN_LNG} IS NOT NULL " +
                "GROUP BY p.${RouteContract.COLUMN_ROUTE_ID_FK}"
            val boundsByRoute = mutableListOf<Pair<Long, StreamSummaryCalculator.GeoBounds>>()
            db.rawQuery(sql, null).use { cursor ->
                val routeIdIdx = cursor.getColumnIndexOrThrow("route_id")
                val minLatIdx = cursor.getColumnIndexOrThrow("min_lat")
                val minLngIdx = cursor.getColumnIndexOrThrow("min_lng")
                val maxLatIdx = cursor.getColumnIndexOrThrow("max_lat")
                val maxLngIdx = cursor.getColumnIndexOrThrow("max_lng")
                while (cursor.moveToNext()) {
                    boundsByRoute.add(
                        cursor.getLong(routeIdIdx) to StreamSummaryCalculator.GeoBounds(
                            minLat = cursor.getDouble(minLatIdx),
                            minLng = cursor.getDouble(minLngIdx),
                            maxLat = cursor.getDouble(maxLatIdx),
                            maxLng = cursor.getDouble(maxLngIdx)
                        )
                    )
                }
            }
            val cv = ContentValues()
            for ((routeId, bounds) in boundsByRoute) {
                cv.clear()
                cv.put(RouteContract.COLUMN_BOUND_MIN_LAT, bounds.minLat)
                cv.put(RouteContract.COLUMN_BOUND_MIN_LNG, bounds.minLng)
                cv.put(RouteContract.COLUMN_BOUND_MAX_LAT, bounds.maxLat)
                cv.put(RouteContract.COLUMN_BOUND_MAX_LNG, bounds.maxLng)
                db.update(
                    RouteContract.TABLE_ROUTES,
                    cv,
                    "${RouteContract.COLUMN_ID} = ?",
                    arrayOf(routeId.toString())
                )
            }
        }
    }
}
