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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.database.TrackingSQLiteOpenHelper
import android.provider.BaseColumns
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.segments.SegmentsDatabaseManager
import kotlin.math.roundToLong

/**
 * Quantized geographic coordinate entity for topographic Digital Elevation Model (DEM)
 * and route-elevation caching (REQ-SEN-025.2).
 */
data class ElevationCacheItem(
    val id: Long = 0L,
    val latE5: Int,
    val lonE5: Int,
    val altitude: Double,
    val source: String,
    val updatedAt: Long
) {
    companion object {
        fun fromCursor(cursor: Cursor): ElevationCacheItem {
            return ElevationCacheItem(
                id = cursor.getLong(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_ID)),
                latE5 = cursor.getInt(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_LAT_E5)),
                lonE5 = cursor.getInt(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_LON_E5)),
                altitude = cursor.getDouble(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_ALTITUDE)),
                source = cursor.getString(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_SOURCE)),
                updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow(ElevationCacheDbHelper.COLUMN_UPDATED_AT))
            )
        }

        fun fromCursorBatch(cursor: Cursor): List<ElevationCacheItem> {
            val list = mutableListOf<ElevationCacheItem>()
            while (cursor.moveToNext()) {
                list.add(fromCursor(cursor))
            }
            return list
        }

        fun toContentValues(item: ElevationCacheItem): ContentValues {
            val cv = ContentValues()
            if (item.id > 0) {
                cv.put(ElevationCacheDbHelper.COLUMN_ID, item.id)
            }
            cv.put(ElevationCacheDbHelper.COLUMN_LAT_E5, item.latE5)
            cv.put(ElevationCacheDbHelper.COLUMN_LON_E5, item.lonE5)
            cv.put(ElevationCacheDbHelper.COLUMN_ALTITUDE, item.altitude)
            cv.put(ElevationCacheDbHelper.COLUMN_SOURCE, item.source)
            cv.put(ElevationCacheDbHelper.COLUMN_UPDATED_AT, item.updatedAt)
            return cv
        }
    }
}

/**
 * SQLiteOpenHelper managing the standalone spatial elevation cache database `ElevationCache.db`.
 *
 * Traceability:
 * - REQ-SEN-025.2: Dedicated spatial database with quantized (lat_e5, lon_e5) index.
 * - Architecture Rule 62: Direct DB_VERSION reference in DatabaseSchemaRegistry.
 * - Architecture Rule 64: Schema parity between onCreate and future onUpgrade.
 */
class ElevationCacheDbHelper(context: Context) :
    TrackingSQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "ElevationCache.db"
        const val DB_VERSION = 1

        const val TABLE_ELEVATION_CACHE = "elevation_cache"
        const val COLUMN_ID = BaseColumns._ID
        const val COLUMN_LAT_E5 = "lat_e5"
        const val COLUMN_LON_E5 = "lon_e5"
        const val COLUMN_ALTITUDE = "altitude"
        const val COLUMN_SOURCE = "source"
        const val COLUMN_UPDATED_AT = "updated_at"

        const val CREATE_TABLE_ELEVATION_CACHE = """
            CREATE TABLE IF NOT EXISTS $TABLE_ELEVATION_CACHE (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_LAT_E5 INT NOT NULL,
                $COLUMN_LON_E5 INT NOT NULL,
                $COLUMN_ALTITUDE REAL NOT NULL,
                $COLUMN_SOURCE TEXT NOT NULL,
                $COLUMN_UPDATED_AT INT NOT NULL
            );
        """

        const val CREATE_INDEX_ELEV_CACHE_COORDS = """
            CREATE UNIQUE INDEX IF NOT EXISTS idx_elev_cache_coords 
            ON $TABLE_ELEVATION_CACHE ($COLUMN_LAT_E5, $COLUMN_LON_E5);
        """
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_TABLE_ELEVATION_CACHE)
        db.execSQL(CREATE_INDEX_ELEV_CACHE_COORDS)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // V1 Initial creation. Schema parity guaranteed per Rule 64.
    }
}

/**
 * Standalone spatial elevation cache manager providing quantized (lat_e5, lon_e5) coordinate lookups,
 * nearest-neighbor fallback within spatial tolerance, batch insertions, and route/segment seeding.
 *
 * Traceability: REQ-SEN-025.2, REQ-SEN-025.3, REQ-SEN-025.4.
 */
class ElevationCacheDatabaseManager private constructor(context: Context) {

    private val dbHelper = ElevationCacheDbHelper(context.applicationContext)

    val database: SQLiteDatabase
        @Synchronized get() = dbHelper.writableDatabase

    companion object {
        const val SOURCE_DEM_CACHE = "DEM_CACHE"
        const val SOURCE_ROUTE_SEED = "ROUTE_SEED"
        const val SOURCE_SEGMENT_SEED = "SEGMENT_SEED"
        const val DEFAULT_DEM_CACHE_TOLERANCE_E5 = 20
        private const val CORRUPT_ZERO_SQL_EPSILON = "1e-4"
        private const val SEED_BATCH_SIZE = 500
        private const val MAX_LATITUDE = 90.0
        private const val MAX_LONGITUDE = 180.0
        private const val SOURCE_PRIORITY_CASE_SQL =
            "(CASE ${ElevationCacheDbHelper.COLUMN_SOURCE} " +
                "WHEN '$SOURCE_DEM_CACHE' THEN 30 " +
                "WHEN '$SOURCE_ROUTE_SEED' THEN 20 " +
                "WHEN '$SOURCE_SEGMENT_SEED' THEN 10 " +
                "ELSE 0 END)"

        @JvmStatic
        fun getSourcePriority(source: String?): Int {
            return when (source) {
                SOURCE_DEM_CACHE -> 30
                SOURCE_ROUTE_SEED -> 20
                SOURCE_SEGMENT_SEED -> 10
                else -> 0
            }
        }

        @Volatile
        private var instance: ElevationCacheDatabaseManager? = null

        @JvmStatic
        fun getInstance(context: Context): ElevationCacheDatabaseManager {
            return instance ?: synchronized(this) {
                instance ?: ElevationCacheDatabaseManager(context.applicationContext).also {
                    instance = it
                }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: ElevationCacheDatabaseManager? = null) {
            instance = newInstance
        }

        @JvmStatic
        fun toE5(coord: Double): Int {
            require(coord.isFinite() && coord in -MAX_LONGITUDE..MAX_LONGITUDE) {
                "Coordinate must be finite and within [-180.0, 180.0]: $coord"
            }
            return (coord * 100000.0).roundToLong().toInt()
        }

        private fun isValidLatLon(latitude: Double, longitude: Double): Boolean =
            latitude.isFinite() && longitude.isFinite() &&
                latitude in -MAX_LATITUDE..MAX_LATITUDE &&
                longitude in -MAX_LONGITUDE..MAX_LONGITUDE
    }

    /**
     * Looks up cached elevation item for the given quantized E5 latitude and longitude.
     *
     * @param latE5 Quantized latitude (lat * 1e5).
     * @param lonE5 Quantized longitude (lon * 1e5).
     * @param toleranceE5 Maximum quantized spatial tolerance (default: 2 ≈ ±2.2m).
     * @return [ElevationCacheItem], or null if no point is cached within tolerance.
     */
    @Synchronized
    fun getElevationItem(latE5: Int, lonE5: Int, toleranceE5: Int = 2): ElevationCacheItem? {
        val db = database

        // Fast path: exact match on unique index
        val exactQuery = "${ElevationCacheDbHelper.COLUMN_LAT_E5} = ? AND ${ElevationCacheDbHelper.COLUMN_LON_E5} = ?"
        db.query(
            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
            null,
            exactQuery,
            arrayOf(latE5.toString(), lonE5.toString()),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return ElevationCacheItem.fromCursor(cursor)
            }
        }

        if (toleranceE5 <= 0) return null

        // Nearest-neighbor lookup within bounding box tolerance
        val minLat = latE5 - toleranceE5
        val maxLat = latE5 + toleranceE5
        val minLon = lonE5 - toleranceE5
        val maxLon = lonE5 + toleranceE5

        val rangeQuery = "${ElevationCacheDbHelper.COLUMN_LAT_E5} BETWEEN ? AND ? AND ${ElevationCacheDbHelper.COLUMN_LON_E5} BETWEEN ? AND ?"
        val rangeArgs = arrayOf(minLat.toString(), maxLat.toString(), minLon.toString(), maxLon.toString())

        db.query(
            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
            null,
            rangeQuery,
            rangeArgs,
            null, null, null
        ).use { cursor ->
            var nearestDistSq = Long.MAX_VALUE
            var nearestItem: ElevationCacheItem? = null

            while (cursor.moveToNext()) {
                val item = ElevationCacheItem.fromCursor(cursor)
                val dLat = (item.latE5 - latE5).toLong()
                val dLon = (item.lonE5 - lonE5).toLong()
                val distSq = dLat * dLat + dLon * dLon

                if (distSq < nearestDistSq) {
                    nearestDistSq = distSq
                    nearestItem = item
                }
            }
            return nearestItem
        }
    }

    /**
     * 2-step exact (`0`) -> widened (`toleranceE5`) SQL lookup strictly for authoritative
     * [SOURCE_DEM_CACHE] rows with `abs(altitude) >= 1e-4` (`REQ-FIL-096.1`, `ATT-10751`).
     */
    @Synchronized
    fun getNearestDemCacheItem(
        latE5: Int,
        lonE5: Int,
        toleranceE5: Int = DEFAULT_DEM_CACHE_TOLERANCE_E5
    ): ElevationCacheItem? {
        val db = database
        val demFilter = "${ElevationCacheDbHelper.COLUMN_SOURCE} = ? AND " +
            "abs(${ElevationCacheDbHelper.COLUMN_ALTITUDE}) >= $CORRUPT_ZERO_SQL_EPSILON"
        val exactSel = "${ElevationCacheDbHelper.COLUMN_LAT_E5} = ? AND " +
            "${ElevationCacheDbHelper.COLUMN_LON_E5} = ? AND $demFilter"
        val exactHit = db.query(
            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE, null, exactSel,
            arrayOf(latE5.toString(), lonE5.toString(), SOURCE_DEM_CACHE), null, null, null
        ).use { if (it.moveToFirst()) ElevationCacheItem.fromCursor(it) else null }
        if (exactHit != null || toleranceE5 <= 0) return exactHit

        val rangeSel = "${ElevationCacheDbHelper.COLUMN_LAT_E5} BETWEEN ? AND ? AND " +
            "${ElevationCacheDbHelper.COLUMN_LON_E5} BETWEEN ? AND ? AND $demFilter"
        val rangeArgs = arrayOf(
            (latE5 - toleranceE5).toString(), (latE5 + toleranceE5).toString(),
            (lonE5 - toleranceE5).toString(), (lonE5 + toleranceE5).toString(), SOURCE_DEM_CACHE
        )
        return db.query(
            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE, null, rangeSel, rangeArgs, null, null, null
        ).use { cursor ->
            var nearestDistSq = Long.MAX_VALUE
            var nearestItem: ElevationCacheItem? = null
            while (cursor.moveToNext()) {
                val item = ElevationCacheItem.fromCursor(cursor)
                val dLat = (item.latE5 - latE5).toLong()
                val dLon = (item.lonE5 - lonE5).toLong()
                val distSq = dLat * dLat + dLon * dLon
                if (distSq < nearestDistSq) {
                    nearestDistSq = distSq
                    nearestItem = item
                }
            }
            nearestItem
        }
    }

    /**
     * Looks up cached elevation item for the given latitude and longitude in decimal degrees.
     */
    @Synchronized
    fun getElevationItem(latitude: Double, longitude: Double, toleranceE5: Int = 2): ElevationCacheItem? {
        if (!isValidLatLon(latitude, longitude)) return null
        return getElevationItem(toE5(latitude), toE5(longitude), toleranceE5)
    }

    /**
     * Looks up cached elevation for the given latitude and longitude.
     *
     * @param latitude Target latitude in decimal degrees.
     * @param longitude Target longitude in decimal degrees.
     * @param toleranceE5 Maximum quantized spatial tolerance (default: 2 ≈ ±2.2m).
     * @return Elevation in meters, or null if no point is cached within tolerance.
     */
    @Synchronized
    fun getElevation(latitude: Double, longitude: Double, toleranceE5: Int = 2): Double? {
        return getElevationItem(latitude, longitude, toleranceE5)?.altitude
    }

    /**
     * Stores or updates an elevation point in the cache with priority-aware conflict replacement using quantized E5 coordinates.
     * An existing coordinate is only replaced if the incoming source has equal or higher priority
     * than the existing source (DEM_CACHE: 30 > ROUTE_SEED: 20 > SEGMENT_SEED: 10).
     */
    @Synchronized
    fun putElevationE5(
        latE5: Int,
        lonE5: Int,
        altitude: Double,
        source: String = SOURCE_DEM_CACHE,
        updatedAt: Long = System.currentTimeMillis()
    ): Long {
        if (!altitude.isFinite()) return -1L
        val existingItem = getElevationItem(latE5, lonE5, toleranceE5 = 0)
        return if (existingItem != null && getSourcePriority(source) < getSourcePriority(existingItem.source)) {
            existingItem.id
        } else {
            val cv = ContentValues().apply {
                put(ElevationCacheDbHelper.COLUMN_LAT_E5, latE5)
                put(ElevationCacheDbHelper.COLUMN_LON_E5, lonE5)
                put(ElevationCacheDbHelper.COLUMN_ALTITUDE, altitude)
                put(ElevationCacheDbHelper.COLUMN_SOURCE, source)
                put(ElevationCacheDbHelper.COLUMN_UPDATED_AT, updatedAt)
            }
            database.insertWithOnConflict(
                ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    /**
     * Stores or updates an elevation point in the cache with priority-aware conflict replacement.
     * An existing coordinate is only replaced if the incoming source has equal or higher priority
     * than the existing source (DEM_CACHE: 30 > ROUTE_SEED: 20 > SEGMENT_SEED: 10).
     */
    @Synchronized
    fun putElevation(
        latitude: Double,
        longitude: Double,
        altitude: Double,
        source: String = SOURCE_DEM_CACHE,
        updatedAt: Long = System.currentTimeMillis()
    ): Long {
        if (!isValidLatLon(latitude, longitude) || !altitude.isFinite()) return -1L
        return putElevationE5(toE5(latitude), toE5(longitude), altitude, source, updatedAt)
    }

    /**
     * Inserts or updates multiple elevation records atomically in a transaction while strictly
     * enforcing source authority (`DEM_CACHE: 30 > ROUTE_SEED: 20 > SEGMENT_SEED: 10`) using
     * API 26–29 SQLite 3.19-compatible conditional UPDATE + CONFLICT_IGNORE (`REQ-STB-047.4`).
     */
    @Synchronized
    fun putBatchElevations(items: List<ElevationCacheItem>): Int {
        if (items.isEmpty()) return 0
        var processedCount = 0
        val whereClause =
            "${ElevationCacheDbHelper.COLUMN_LAT_E5} = ? AND " +
                "${ElevationCacheDbHelper.COLUMN_LON_E5} = ? AND " +
                "$SOURCE_PRIORITY_CASE_SQL <= CAST(? AS INTEGER)"
        database.inTransaction { db ->
            val updateCv = ContentValues()
            for (item in items) {
                if (!item.altitude.isFinite()) continue
                val incomingPriority = getSourcePriority(item.source)
                updateCv.clear()
                updateCv.put(ElevationCacheDbHelper.COLUMN_ALTITUDE, item.altitude)
                updateCv.put(ElevationCacheDbHelper.COLUMN_SOURCE, item.source)
                updateCv.put(ElevationCacheDbHelper.COLUMN_UPDATED_AT, item.updatedAt)

                val updatedRows = db.update(
                    ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                    updateCv,
                    whereClause,
                    arrayOf(item.latE5.toString(), item.lonE5.toString(), incomingPriority.toString())
                )
                if (updatedRows > 0) {
                    processedCount++
                } else {
                    val cv = ElevationCacheItem.toContentValues(item)
                    val rowId = db.insertWithOnConflict(
                        ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                        null,
                        cv,
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                    if (rowId != -1L) {
                        processedCount++
                    }
                }
            }
        }
        return processedCount
    }

    /**
     * Purges corrupted zero-elevation entries from lower-priority seed sources
     * (ROUTE_SEED and SEGMENT_SEED) that were poisoned by 2D routes or dummy points (REQ-SEN-025.6).
     * Authoritative DEM_CACHE entries are strictly preserved.
     */
    @Synchronized
    fun purgeCorruptZeroSeeds(): Int {
        return database.delete(
            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
            "(${ElevationCacheDbHelper.COLUMN_ALTITUDE} = 0.0 OR abs(${ElevationCacheDbHelper.COLUMN_ALTITUDE}) < 1e-4) AND ${ElevationCacheDbHelper.COLUMN_SOURCE} IN (?, ?)",
            arrayOf(SOURCE_ROUTE_SEED, SOURCE_SEGMENT_SEED)
        )
    }

    /**
     * Seeds the elevation cache from existing route trackpoints in [RoutesDatabaseManager] (REQ-SEN-025.3, REQ-SEN-025.6).
     * Strictly read-only against Routes.db; never mutates KnownLocations.db.
     * Rejects 2D routes and dummy 0.0m elevations.
     * Upgrades matching SEGMENT_SEED entries to ROUTE_SEED and inserts new points with CONFLICT_IGNORE,
     * guaranteeing authoritative DEM_CACHE entries are never overwritten.
     */
    @Synchronized
    fun seedFromRoutes(routesDatabaseManager: RoutesDatabaseManager): Int {
        purgeCorruptZeroSeeds()
        val dbRoutes = routesDatabaseManager.getDatabase()
        val now = System.currentTimeMillis()
        var processedCount = 0

        val cursor = dbRoutes.query(
            "route_points",
            arrayOf(
                RoutesDatabaseManager.RouteContract.COLUMN_ROUTE_ID_FK,
                "lat",
                "lng",
                "elevation"
            ),
            "lat IS NOT NULL AND lng IS NOT NULL AND elevation IS NOT NULL",
            null,
            null,
            null,
            "${RoutesDatabaseManager.RouteContract.COLUMN_ROUTE_ID_FK} ASC"
        )

        cursor.use { c ->
            val routeIdIdx = c.getColumnIndexOrThrow(RoutesDatabaseManager.RouteContract.COLUMN_ROUTE_ID_FK)
            val latIdx = c.getColumnIndexOrThrow("lat")
            val lngIdx = c.getColumnIndexOrThrow("lng")
            val elevIdx = c.getColumnIndexOrThrow("elevation")

            var currentRouteId: Long? = null
            var currentHasNonZero = false
            val currentRoutePoints = mutableListOf<ElevationCacheItem>()

            fun flushCurrentRoute() {
                if (currentHasNonZero && currentRoutePoints.isNotEmpty()) {
                    processedCount += flushRouteSeedPointsInChunks(currentRoutePoints)
                }
                currentRoutePoints.clear()
                currentHasNonZero = false
            }

            while (c.moveToNext()) {
                val routeId = c.getLong(routeIdIdx)
                if (currentRouteId != null && routeId != currentRouteId) {
                    flushCurrentRoute()
                }
                currentRouteId = routeId

                val lat = c.getDouble(latIdx)
                val lng = c.getDouble(lngIdx)
                val elev = c.getDouble(elevIdx)
                if (isValidLatLon(lat, lng) && elev.isFinite() && Math.abs(elev) >= 1e-4) {
                    currentHasNonZero = true
                    currentRoutePoints.add(
                        ElevationCacheItem(
                            latE5 = toE5(lat),
                            lonE5 = toE5(lng),
                            altitude = elev,
                            source = SOURCE_ROUTE_SEED,
                            updatedAt = now
                        )
                    )
                }
            }
            flushCurrentRoute()
        }
        return processedCount
    }

    private fun flushRouteSeedPointsInChunks(points: List<ElevationCacheItem>): Int {
        var processed = 0
        var offset = 0
        while (offset < points.size) {
            val end = minOf(offset + SEED_BATCH_SIZE, points.size)
            database.inTransaction { db ->
                val updateCv = ContentValues()
                for (i in offset until end) {
                    val item = points[i]
                    updateCv.clear()
                    updateCv.put(ElevationCacheDbHelper.COLUMN_ALTITUDE, item.altitude)
                    updateCv.put(ElevationCacheDbHelper.COLUMN_SOURCE, SOURCE_ROUTE_SEED)
                    updateCv.put(ElevationCacheDbHelper.COLUMN_UPDATED_AT, item.updatedAt)

                    val updatedRows = db.update(
                        ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                        updateCv,
                        "${ElevationCacheDbHelper.COLUMN_LAT_E5} = ? AND ${ElevationCacheDbHelper.COLUMN_LON_E5} = ? AND ${ElevationCacheDbHelper.COLUMN_SOURCE} = ?",
                        arrayOf(item.latE5.toString(), item.lonE5.toString(), SOURCE_SEGMENT_SEED)
                    )

                    if (updatedRows == 0) {
                        val cv = ElevationCacheItem.toContentValues(item)
                        val rowId = db.insertWithOnConflict(
                            ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                            null,
                            cv,
                            SQLiteDatabase.CONFLICT_IGNORE
                        )
                        if (rowId != -1L) {
                            processed++
                        }
                    } else {
                        processed++
                    }
                }
            }
            offset = end
        }
        return processed
    }

    /**
     * Seeds the elevation cache from existing segment streams in [SegmentsDatabaseManager] (REQ-SEN-025.3, REQ-SEN-025.6).
     * Strictly read-only against Segments.db; never mutates KnownLocations.db.
     * Streams cursor rows in bounded batches with CONFLICT_IGNORE so existing ROUTE_SEED and
     * authoritative DEM_CACHE entries are never overwritten (`REQ-STB-047.4`).
     */
    private fun flushSegmentSeedBatch(batch: MutableList<ElevationCacheItem>): Int {
        if (batch.isEmpty()) return 0
        var inserted = 0
        database.inTransaction { db ->
            for (item in batch) {
                val cv = ElevationCacheItem.toContentValues(item)
                val rowId = db.insertWithOnConflict(
                    ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                    null,
                    cv,
                    SQLiteDatabase.CONFLICT_IGNORE
                )
                if (rowId != -1L) {
                    inserted++
                }
            }
        }
        batch.clear()
        return inserted
    }

    private fun readSegmentSeedRowOrNull(
        cursor: Cursor,
        latIdx: Int,
        lngIdx: Int,
        elevIdx: Int,
        now: Long
    ): ElevationCacheItem? {
        val lat = cursor.getDouble(latIdx)
        val lng = cursor.getDouble(lngIdx)
        val elev = cursor.getDouble(elevIdx)
        if (!isValidLatLon(lat, lng) || !elev.isFinite() || Math.abs(elev) < 1e-4) {
            return null
        }
        return ElevationCacheItem(
            latE5 = toE5(lat),
            lonE5 = toE5(lng),
            altitude = elev,
            source = SOURCE_SEGMENT_SEED,
            updatedAt = now
        )
    }

    @Synchronized
    fun seedFromSegments(segmentsDatabaseManager: SegmentsDatabaseManager? = null): Int {
        if (segmentsDatabaseManager == null) return 0
        purgeCorruptZeroSeeds()
        val dbSegments = segmentsDatabaseManager.database
        val now = System.currentTimeMillis()
        var insertedCount = 0
        val batch = ArrayList<ElevationCacheItem>(SEED_BATCH_SIZE)

        val cursor = dbSegments.query(
            "SegmentStreams",
            arrayOf("Latitude", "Longitude", "Altitude"),
            "Latitude IS NOT NULL AND Longitude IS NOT NULL AND Altitude IS NOT NULL",
            null, null, null, null
        )

        cursor.use { c ->
            val latIdx = c.getColumnIndexOrThrow("Latitude")
            val lngIdx = c.getColumnIndexOrThrow("Longitude")
            val elevIdx = c.getColumnIndexOrThrow("Altitude")

            while (c.moveToNext()) {
                val item = readSegmentSeedRowOrNull(c, latIdx, lngIdx, elevIdx, now) ?: continue
                batch.add(item)
                if (batch.size >= SEED_BATCH_SIZE) {
                    insertedCount += flushSegmentSeedBatch(batch)
                }
            }
        }
        insertedCount += flushSegmentSeedBatch(batch)
        return insertedCount
    }

    /**
     * Returns total number of cached elevation entries.
     */
    @Synchronized
    fun getCacheCount(): Long {
        val cursor = database.rawQuery("SELECT COUNT(*) FROM ${ElevationCacheDbHelper.TABLE_ELEVATION_CACHE}", null)
        cursor.use {
            if (it.moveToFirst()) {
                return it.getLong(0)
            }
        }
        return 0L
    }

    /**
     * Clears all cached elevations.
     */
    @Synchronized
    fun clearCache(): Int {
        return database.delete(ElevationCacheDbHelper.TABLE_ELEVATION_CACHE, null, null)
    }

    @Synchronized
    fun close() {
        dbHelper.close()
    }
}
