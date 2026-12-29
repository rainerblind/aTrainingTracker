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
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.TrackingSQLiteOpenHelper
import android.provider.BaseColumns
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.util.safeEnumValueOf
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.google.android.gms.maps.model.LatLng
import org.json.JSONArray

data class WorkoutBoundsDto(
    val minLat: Double?,
    val minLng: Double?,
    val maxLat: Double?,
    val maxLng: Double?
) {
    val hasPoints: Boolean
        get() = minLat != null && minLng != null && maxLat != null && maxLng != null

    companion object {
        fun fromCursor(cursor: Cursor): WorkoutBoundsDto {
            val minLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LAT)
            val minLngIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MIN_LNG)
            val maxLatIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LAT)
            val maxLngIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.BOUND_MAX_LNG)

            return WorkoutBoundsDto(
                minLat = if (cursor.isNull(minLatIdx)) null else cursor.getDouble(minLatIdx),
                minLng = if (cursor.isNull(minLngIdx)) null else cursor.getDouble(minLngIdx),
                maxLat = if (cursor.isNull(maxLatIdx)) null else cursor.getDouble(maxLatIdx),
                maxLng = if (cursor.isNull(maxLngIdx)) null else cursor.getDouble(maxLngIdx)
            )
        }
    }
}

data class ClusterWorkoutCandidateDto(
    val workoutId: Long,
    val workoutName: String?,
    val fileBaseName: String?,
    val sportId: Long,
    val distance: Double,
    val mapPolyline: String? = null,
    val bounds: WorkoutBoundsDto? = null,
    val hasInlineMetadata: Boolean = false
) {
    companion object {
        fun fromCursor(cursor: Cursor): ClusterWorkoutCandidateDto {
            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME)
            val fileIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)
            val sportIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID)
            val distIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m)
            val polyIdx = cursor.getColumnIndex(WorkoutSummaries.MAP_POLYLINE)
            val minLatIdx = cursor.getColumnIndex(WorkoutSummaries.BOUND_MIN_LAT)
            val minLngIdx = cursor.getColumnIndex(WorkoutSummaries.BOUND_MIN_LNG)
            val maxLatIdx = cursor.getColumnIndex(WorkoutSummaries.BOUND_MAX_LAT)
            val maxLngIdx = cursor.getColumnIndex(WorkoutSummaries.BOUND_MAX_LNG)
            val hasBoundsCols = minLatIdx >= 0 && minLngIdx >= 0 && maxLatIdx >= 0 && maxLngIdx >= 0
            val inlineBounds = if (hasBoundsCols) {
                WorkoutBoundsDto(
                    minLat = if (cursor.isNull(minLatIdx)) null else cursor.getDouble(minLatIdx),
                    minLng = if (cursor.isNull(minLngIdx)) null else cursor.getDouble(minLngIdx),
                    maxLat = if (cursor.isNull(maxLatIdx)) null else cursor.getDouble(maxLatIdx),
                    maxLng = if (cursor.isNull(maxLngIdx)) null else cursor.getDouble(maxLngIdx)
                )
            } else {
                null
            }
            val inlinePolyline = if (polyIdx >= 0 && !cursor.isNull(polyIdx)) cursor.getString(polyIdx) else null

            return ClusterWorkoutCandidateDto(
                workoutId = cursor.getLong(idIdx),
                workoutName = if (!cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null,
                fileBaseName = if (!cursor.isNull(fileIdx)) cursor.getString(fileIdx) else null,
                sportId = cursor.getLong(sportIdx),
                distance = cursor.getDouble(distIdx),
                mapPolyline = inlinePolyline,
                bounds = inlineBounds,
                hasInlineMetadata = polyIdx >= 0 && hasBoundsCols
            )
        }
    }
}

data class WorkoutEquipmentDto(
    val sportId: Long,
    val equipmentId: Long
) {
    companion object {
        fun fromCursor(cursor: Cursor): WorkoutEquipmentDto {
            val sportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID))
            val equipmentId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID))
            return WorkoutEquipmentDto(sportId, equipmentId)
        }
    }
}

data class WorkoutPolylineCandidateDto(
    val workoutId: Long,
    val clusterId: Long,
    val polyline: String?
) {
    companion object {
        fun fromCursor(cursor: Cursor): WorkoutPolylineCandidateDto {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID))
            val polylineIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE)
            val polyline = if (!cursor.isNull(polylineIdx)) cursor.getString(polylineIdx) else null
            return WorkoutPolylineCandidateDto(id, clusterId, polyline)
        }
    }
}

data class WorkoutDistanceCandidateDto(
    val workoutId: Long,
    val distance: Double
) {
    companion object {
        fun fromCursor(cursor: Cursor): WorkoutDistanceCandidateDto {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val dist = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))
            return WorkoutDistanceCandidateDto(id, dist)
        }
    }
}

data class WorkoutBatchKey(
    val id: Long,
    val fileName: String?,
    val clusterId: Long
) {
    companion object {
        fun fromCursor(cursor: Cursor): WorkoutBatchKey {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID))
            val fileIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)
            val fileName = if (!cursor.isNull(fileIdx)) cursor.getString(fileIdx) else null
            val clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID))
            return WorkoutBatchKey(id, fileName, clusterId)
        }
    }
}

data class WorkoutBatchKeys(
    val idList: List<Long>,
    val fileNameList: List<String>,
    val clusterIdList: Set<Long>
)

data class WorkoutCluster(
    val id: Long = 0,
    val name: String,
    val probableSportId: Long,
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val maxDispLat: Double,
    val maxDispLng: Double,
    val refDistance: Double,
    val hitCount: Int,
    val bSportType: BSportType = BSportType.UNKNOWN,
    val previewPaths: List<String> = emptyList(), // List of encoded polylines for preview
    val routePolyline: String? = null, // Encoded polyline of the linked authoritative route
    // Persisted spatial bounds and anchors (ATT-354)
    val minLat: Double? = null,
    val minLng: Double? = null,
    val maxLat: Double? = null,
    val maxLng: Double? = null,
    // 3D Altitude Extrema coordinates (ATT-502, REQ-SET-065)
    val minAltLat: Double? = null,
    val minAltLng: Double? = null,
    val maxAltLat: Double? = null,
    val maxAltLng: Double? = null,
    // Optional Activity Counter (ATT-714, REQ-SET-067)
    val hasCounter: Boolean = true
) {
    val minAltLatLng: LatLng? get() = if (minAltLat != null && minAltLng != null) LatLng(minAltLat, minAltLng) else null
    val maxAltLatLng: LatLng? get() = if (maxAltLat != null && maxAltLng != null) LatLng(maxAltLat, maxAltLng) else null

    /**
     * Determines whether this cluster represents a point-to-point (A->B) route rather than a closed loop (REQ-SET-097.5, ATT-7315).
     */
    val isPointToPoint: Boolean
        get() = WorkoutClusterEngine.distanceBetween(
            LatLng(startLat, startLng),
            LatLng(endLat, endLng)
        ) >= 150f

    /**
     * Returns an updated cluster incorporating a workout's spatial signature, optional bounds,
     * and optional altitude extrema using running arithmetic mean weighted by [hitCount].
     * Preserves [hitCount] so callers can reconcile counts from authoritative SQLite rows.
     */
    fun withAddedWorkout(
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        distance: Double,
        minLat: Double? = null,
        minLng: Double? = null,
        maxLat: Double? = null,
        maxLng: Double? = null,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null
    ): WorkoutCluster {
        val nextCount = hitCount + 1
        return copy(
            startLat = (startLat * hitCount + start.latitude) / nextCount,
            startLng = (startLng * hitCount + start.longitude) / nextCount,
            endLat = (endLat * hitCount + end.latitude) / nextCount,
            endLng = (endLng * hitCount + end.longitude) / nextCount,
            maxDispLat = (maxDispLat * hitCount + apex.latitude) / nextCount,
            maxDispLng = (maxDispLng * hitCount + apex.longitude) / nextCount,
            refDistance = WorkoutClusterSimilarityMath.computeUpdatedRefDistance(refDistance, hitCount, distance),
            minLat = if (minLat != null) minOf(this.minLat ?: 90.0, minLat) else this.minLat,
            minLng = if (minLng != null) minOf(this.minLng ?: 180.0, minLng) else this.minLng,
            maxLat = if (maxLat != null) maxOf(this.maxLat ?: -90.0, maxLat) else this.maxLat,
            maxLng = if (maxLng != null) maxOf(this.maxLng ?: -180.0, maxLng) else this.maxLng,
            minAltLat = addWeightedCoord(minAltLat, minAltPos?.latitude, hitCount),
            minAltLng = addWeightedCoord(minAltLng, minAltPos?.longitude, hitCount),
            maxAltLat = addWeightedCoord(maxAltLat, maxAltPos?.latitude, hitCount),
            maxAltLng = addWeightedCoord(maxAltLng, maxAltPos?.longitude, hitCount)
        )
    }

    /**
     * Returns an updated cluster reversing a removed workout's weighted centroid, [refDistance],
     * and nullable altitude extrema contribution, guarding [hitCount] <= 1. Spatial bounds cannot
     * shrink incrementally and must be recalculated via `WorkoutClusterEngine.recalculateClusterAnchors`.
     */
    fun withRemovedWorkout(
        start: LatLng?,
        end: LatLng?,
        apex: LatLng?,
        distance: Double,
        minAltPos: LatLng? = null,
        maxAltPos: LatLng? = null,
        decrementHitCount: Boolean = false
    ): WorkoutCluster {
        if (hitCount <= 1) {
            return if (decrementHitCount) copy(hitCount = 0) else this
        }
        val newHitCount = hitCount - 1
        val reversedRefDistance = if (distance.isFinite() && distance >= 0.0) {
            ((refDistance * hitCount - distance) / newHitCount).takeIf { it.isFinite() && it > 0.0 } ?: refDistance
        } else {
            refDistance
        }
        return copy(
            hitCount = if (decrementHitCount) newHitCount else hitCount,
            startLat = (startLat * hitCount - (start?.latitude ?: startLat)) / newHitCount,
            startLng = (startLng * hitCount - (start?.longitude ?: startLng)) / newHitCount,
            endLat = (endLat * hitCount - (end?.latitude ?: endLat)) / newHitCount,
            endLng = (endLng * hitCount - (end?.longitude ?: endLng)) / newHitCount,
            maxDispLat = (maxDispLat * hitCount - (apex?.latitude ?: maxDispLat)) / newHitCount,
            maxDispLng = (maxDispLng * hitCount - (apex?.longitude ?: maxDispLng)) / newHitCount,
            refDistance = reversedRefDistance,
            minAltLat = removeWeightedCoord(minAltLat, minAltPos?.latitude, hitCount),
            minAltLng = removeWeightedCoord(minAltLng, minAltPos?.longitude, hitCount),
            maxAltLat = removeWeightedCoord(maxAltLat, maxAltPos?.latitude, hitCount),
            maxAltLng = removeWeightedCoord(maxAltLng, maxAltPos?.longitude, hitCount)
        )
    }

    private fun addWeightedCoord(existing: Double?, added: Double?, count: Int): Double? {
        if (added == null) return existing
        return if (existing != null) (existing * count + added) / (count + 1) else added
    }

    private fun removeWeightedCoord(existing: Double?, removed: Double?, count: Int): Double? {
        if (existing == null || removed == null || count <= 1) return existing
        return (existing * count - removed) / (count - 1)
    }

    companion object {
        fun fromCursor(cursor: Cursor): WorkoutCluster = WorkoutClusterDatabaseManager.mapCursorToCluster(cursor)
    }
}

class WorkoutClusterDatabaseManager private constructor(context: Context) {

    private val dbHelper = WorkoutClusterDbHelper(context)
    @Volatile
    private var mDatabase: SQLiteDatabase? = null

    /**
     * Closes any cached [SQLiteDatabase] handle and its underlying [WorkoutClusterDbHelper].
     */
    @Synchronized
    fun closeDatabase() {
        val db = mDatabase
        if (db != null && db.isOpen) {
            db.close()
        }
        mDatabase = null
        dbHelper.close()
    }

    companion object {
        private const val TAG = "WorkoutClusterDatabaseManager"
        const val DB_NAME = "RouteClusters.db"
        const val DB_VERSION = 11

        @Volatile
        private var instance: WorkoutClusterDatabaseManager? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutClusterDatabaseManager {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                instance ?: WorkoutClusterDatabaseManager(appContext).also { instance = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: WorkoutClusterDatabaseManager? = null) {
            synchronized(this) {
                val prev = instance
                if (prev != null && prev !== newInstance) {
                    runCatching { prev.closeDatabase() }
                }
                instance = newInstance
            }
        }

        @JvmStatic
        fun deserializePreviewPaths(serialized: String): List<String> {
            if (serialized.isEmpty()) return emptyList()
            return try {
                val array = JSONArray(serialized)
                val list = mutableListOf<String>()
                for (i in 0 until array.length()) {
                    list.add(array.getString(i))
                }
                list
            } catch (e: org.json.JSONException) {
                Log.w(TAG, "Failed to deserialize preview paths JSON: $serialized", e)
                emptyList()
            }
        }

        /**
         * Authoritative row-level mapper from a positioned [Cursor] to a [WorkoutCluster].
         * Adheres to REQ-DAT-025: Does not advance or close the cursor.
         */
        @JvmStatic
        fun mapCursorToCluster(cursor: Cursor): WorkoutCluster {
            val minLatIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_BOUND_MIN_LAT)
            val minLngIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_BOUND_MIN_LNG)
            val maxLatIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_BOUND_MAX_LAT)
            val maxLngIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_BOUND_MAX_LNG)
            val previewIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_PREVIEW_PATHS)
            val routeIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_ROUTE_POLYLINE)

            val minAltLatIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_MIN_ALT_LAT)
            val minAltLngIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_MIN_ALT_LNG)
            val maxAltLatIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_MAX_ALT_LAT)
            val maxAltLngIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_MAX_ALT_LNG)
            val hasCounterIdx = cursor.getColumnIndex(WorkoutClusterContract.COLUMN_HAS_COUNTER)

            return WorkoutCluster(
                id = cursor.getLong(cursor.getColumnIndexOrThrow(BaseColumns._ID)),
                name = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_NAME)),
                probableSportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_PROBABLE_SPORT_ID)),
                startLat = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_START_LAT)),
                startLng = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_START_LNG)),
                endLat = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_END_LAT)),
                endLng = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_END_LNG)),
                maxDispLat = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_MAX_DISP_LAT)),
                maxDispLng = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_MAX_DISP_LNG)),
                refDistance = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_REF_DISTANCE)),
                hitCount = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_HIT_COUNT)),
                bSportType = safeEnumValueOf(cursor.getString(cursor.getColumnIndexOrThrow(WorkoutClusterContract.COLUMN_SPORT_TYPE)), BSportType.UNKNOWN),
                previewPaths = if (previewIdx != -1 && !cursor.isNull(previewIdx)) deserializePreviewPaths(cursor.getString(previewIdx)) else emptyList(),
                routePolyline = if (routeIdx != -1 && !cursor.isNull(routeIdx)) cursor.getString(routeIdx) else null,
                minLat = if (minLatIdx != -1 && !cursor.isNull(minLatIdx)) cursor.getDouble(minLatIdx) else null,
                minLng = if (minLngIdx != -1 && !cursor.isNull(minLngIdx)) cursor.getDouble(minLngIdx) else null,
                maxLat = if (maxLatIdx != -1 && !cursor.isNull(maxLatIdx)) cursor.getDouble(maxLatIdx) else null,
                maxLng = if (maxLngIdx != -1 && !cursor.isNull(maxLngIdx)) cursor.getDouble(maxLngIdx) else null,
                minAltLat = if (minAltLatIdx != -1 && !cursor.isNull(minAltLatIdx)) cursor.getDouble(minAltLatIdx) else null,
                minAltLng = if (minAltLngIdx != -1 && !cursor.isNull(minAltLngIdx)) cursor.getDouble(minAltLngIdx) else null,
                maxAltLat = if (maxAltLatIdx != -1 && !cursor.isNull(maxAltLatIdx)) cursor.getDouble(maxAltLatIdx) else null,
                maxAltLng = if (maxAltLngIdx != -1 && !cursor.isNull(maxAltLngIdx)) cursor.getDouble(maxAltLngIdx) else null,
                hasCounter = if (hasCounterIdx != -1 && !cursor.isNull(hasCounterIdx)) cursor.getInt(hasCounterIdx) == 1 else true
            )
        }

        /**
         * Authoritative batch key extraction mapping open cursor to [WorkoutBatchKeys].
         * Pre-resolves column indices once before iteration (REQ-DAT-025, TST-DAT-020).
         * Leaves cursor closure to the caller's `.use { ... }` block.
         */
        @JvmStatic
        fun fromCursorBatchKeys(cursor: Cursor): WorkoutBatchKeys {
            val idList = mutableListOf<Long>()
            val fileNameList = mutableListOf<String>()
            val clusterIdList = mutableSetOf<Long>()

            val idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)
            val fileIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)
            val clusterIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID)

            while (cursor.moveToNext()) {
                idList.add(cursor.getLong(idIdx))
                if (!cursor.isNull(fileIdx)) {
                    cursor.getString(fileIdx)?.let { fileNameList.add(it) }
                }
                val clusterId = cursor.getLong(clusterIdx)
                if (clusterId != -1L) {
                    clusterIdList.add(clusterId)
                }
            }
            return WorkoutBatchKeys(idList, fileNameList, clusterIdList)
        }

        /**
         * Backfills 3D altitude extrema for route clusters whose extrema are unpopulated (REQ-MIG-046.3).
         * Strictly idempotent: queries only clusters WHERE min_alt_lat IS NULL.
         */
        @JvmStatic
        fun backfillAltitudeExtrema(context: Context, db: SQLiteDatabase) {
            try {
                val clusterIds = mutableListOf<Long>()
                db.query(
                    WorkoutClusterContract.TABLE_NAME,
                    arrayOf(BaseColumns._ID),
                    "${WorkoutClusterContract.COLUMN_MIN_ALT_LAT} IS NULL",
                    null, null, null, null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        clusterIds.add(cursor.getLong(0))
                    }
                }
                if (clusterIds.isEmpty()) return

                val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
                val summariesDb = summariesManager.database

                for (clusterId in clusterIds) {
                    val workoutIds = mutableListOf<Long>()
                    summariesDb.query(
                        WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                        arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID),
                        "${WorkoutSummariesDatabaseManager.WorkoutSummaries.CLUSTER_ID} = ?",
                        arrayOf(clusterId.toString()),
                        null, null, null
                    ).use { wCursor ->
                        while (wCursor.moveToNext()) {
                            workoutIds.add(wCursor.getLong(0))
                        }
                    }
                    if (workoutIds.isEmpty()) continue

                    var minAltLatSum = 0.0
                    var minAltLngSum = 0.0
                    var minAltCount = 0

                    var maxAltLatSum = 0.0
                    var maxAltLngSum = 0.0
                    var maxAltCount = 0

                    for (wId in workoutIds) {
                        val minPos = summariesManager.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MIN)
                        if (minPos != null) {
                            minAltLatSum += minPos.latitude
                            minAltLngSum += minPos.longitude
                            minAltCount++
                        }
                        val maxPos = summariesManager.getExtremaPosition(wId, SensorType.ALTITUDE, ExtremaType.MAX)
                        if (maxPos != null) {
                            maxAltLatSum += maxPos.latitude
                            maxAltLngSum += maxPos.longitude
                            maxAltCount++
                        }
                    }

                    val cv = ContentValues()
                    if (minAltCount > 0) {
                        cv.put(WorkoutClusterContract.COLUMN_MIN_ALT_LAT, minAltLatSum / minAltCount)
                        cv.put(WorkoutClusterContract.COLUMN_MIN_ALT_LNG, minAltLngSum / minAltCount)
                    }
                    if (maxAltCount > 0) {
                        cv.put(WorkoutClusterContract.COLUMN_MAX_ALT_LAT, maxAltLatSum / maxAltCount)
                        cv.put(WorkoutClusterContract.COLUMN_MAX_ALT_LNG, maxAltLngSum / maxAltCount)
                    }
                    if (cv.size() > 0) {
                        db.update(
                            WorkoutClusterContract.TABLE_NAME,
                            cv,
                            "${BaseColumns._ID} = ?",
                            arrayOf(clusterId.toString())
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("WorkoutClusterDatabaseManager", "Altitude extrema backfill migration failed", e)
            }
        }
    }

    /**
     * Maps a single cursor row positioned at a cluster record to a [WorkoutCluster].
     * Adheres to REQ-DAT-025: Does not advance or close the cursor.
     */
    fun fromCursor(cursor: Cursor): WorkoutCluster = mapCursorToCluster(cursor)

    /**
     * Maps an open cursor to a list of [WorkoutCluster] items.
     */
    fun fromCursorBatch(cursor: Cursor): List<WorkoutCluster> {
        val clusters = mutableListOf<WorkoutCluster>()
        while (cursor.moveToNext()) {
            clusters.add(mapCursorToCluster(cursor))
        }
        return clusters
    }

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

    fun getAllClusters(): List<WorkoutCluster> {
        return getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, null, null, null, null, null, null
        ).use { cursor ->
            fromCursorBatch(cursor)
        }
    }

    /**
     * Finds candidate clusters based on rough spatial and distance filtering.
     * @param latToleranceDegrees The maximum latitude drift allowed for the start point.
     * @param distToleranceMeters The maximum distance drift allowed for the total length.
     */
    fun findCandidates(
        startLat: Double, 
        startLng: Double, 
        distance: Double,
        latToleranceDegrees: Double,
        distToleranceMeters: Double
    ): List<WorkoutCluster> {
        val cosLat = Math.cos(Math.toRadians(startLat)).coerceAtLeast(0.01)
        val lngToleranceDegrees = latToleranceDegrees / cosLat
        val selection = "${WorkoutClusterContract.COLUMN_START_LAT} BETWEEN ? AND ? AND " +
                "${WorkoutClusterContract.COLUMN_START_LNG} BETWEEN ? AND ? AND " +
                "${WorkoutClusterContract.COLUMN_REF_DISTANCE} BETWEEN ? AND ?"
        val args = arrayOf(
            (startLat - latToleranceDegrees).toString(), (startLat + latToleranceDegrees).toString(),
            (startLng - lngToleranceDegrees).toString(), (startLng + lngToleranceDegrees).toString(),
            (distance - distToleranceMeters).toString(), (distance + distToleranceMeters).toString()
        )

        return getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, null, selection, args, null, null, null
        ).use { cursor ->
            fromCursorBatch(cursor)
        }
    }

    /**
     * Inserts a [WorkoutCluster] after trimming its name, rejecting blank-only names (REQ-PER-041.1).
     */
    fun insertCluster(cluster: WorkoutCluster): Long {
        val trimmed = cluster.name.trim()
        if (trimmed.isEmpty()) return -1L
        val values = createContentValues(cluster.copy(name = trimmed))
        return getDatabase().insert(WorkoutClusterContract.TABLE_NAME, null, values)
    }

    /**
     * Updates a [WorkoutCluster] after trimming its name, ignoring blank-only names (REQ-PER-041.1).
     */
    fun updateCluster(cluster: WorkoutCluster) {
        val trimmed = cluster.name.trim()
        if (trimmed.isEmpty()) return
        val values = createContentValues(cluster.copy(name = trimmed))
        getDatabase().update(
            WorkoutClusterContract.TABLE_NAME, values,
            "${BaseColumns._ID} = ?", arrayOf(cluster.id.toString())
        )
    }

    fun deleteCluster(id: Long) {
        getDatabase().delete(
            WorkoutClusterContract.TABLE_NAME,
            "${BaseColumns._ID} = ?",
            arrayOf(id.toString())
        )
    }

    fun getClusterById(id: Long): WorkoutCluster? {
        val selection = "${BaseColumns._ID} = ?"
        val args = arrayOf(id.toString())
        getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, null, selection, args, null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return fromCursor(cursor)
            }
        }
        return null
    }

    /**
     * Exact name lookup for route clusters (ATT-496 Fix).
     */
    fun getClusterByName(name: String): WorkoutCluster? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val selection = "${WorkoutClusterContract.COLUMN_NAME} = ?"
        val args = arrayOf(trimmed)
        getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, null, selection, args, null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return fromCursor(cursor)
            }
        }
        return null
    }

    /**
     * Fast lookup of a cluster name by ID (ATT-388).
     */
    fun getClusterNameById(id: Long): String? {
        if (id == -1L) return null
        val selection = "${BaseColumns._ID} = ?"
        val args = arrayOf(id.toString())
        getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, arrayOf(WorkoutClusterContract.COLUMN_NAME), 
            selection, args, null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(0)
            }
        }
        return null
    }

    fun deleteAllClusters() {
        getDatabase().delete(WorkoutClusterContract.TABLE_NAME, null, null)
    }

    /**
     * Fast chunked lookup of cluster names for a batch of IDs (`ATT-388`, `REQ-STB-046.2`).
     * Chunks parameterized `IN (?, ...)` queries at `<= 500` args to avoid SQLite's 999-parameter limit.
     */
    fun getClusterNamesForIds(ids: Collection<Long>): Map<Long, String> {
        val results = mutableMapOf<Long, String>()
        if (ids.isEmpty()) return results

        val db = getDatabase()
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(ids)) {
            val selection = "${BaseColumns._ID} IN (${SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)})"
            db.query(
                WorkoutClusterContract.TABLE_NAME,
                arrayOf(BaseColumns._ID, WorkoutClusterContract.COLUMN_NAME),
                selection, chunkArgs, null, null, null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    results[cursor.getLong(0)] = cursor.getString(1)
                }
            }
        }
        return results
    }

    /**
     * Checks whether a normalized cluster name already exists (REQ-PER-041.1).
     */
    fun isNameTaken(name: String, excludeId: Long = -1): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        var selection = "${WorkoutClusterContract.COLUMN_NAME} = ?"
        var args = arrayOf(trimmed)

        if (excludeId != -1L) {
            selection += " AND ${BaseColumns._ID} != ?"
            args = arrayOf(trimmed, excludeId.toString())
        }

        getDatabase().query(
            WorkoutClusterContract.TABLE_NAME, arrayOf(BaseColumns._ID), selection, args, null, null, null
        ).use { cursor ->
            return cursor.count > 0
        }
    }

    private fun createContentValues(cluster: WorkoutCluster) = ContentValues().apply {
        put(WorkoutClusterContract.COLUMN_NAME, cluster.name)
        put(WorkoutClusterContract.COLUMN_PROBABLE_SPORT_ID, cluster.probableSportId)
        put(WorkoutClusterContract.COLUMN_START_LAT, cluster.startLat)
        put(WorkoutClusterContract.COLUMN_START_LNG, cluster.startLng)
        put(WorkoutClusterContract.COLUMN_END_LAT, cluster.endLat)
        put(WorkoutClusterContract.COLUMN_END_LNG, cluster.endLng)
        put(WorkoutClusterContract.COLUMN_MAX_DISP_LAT, cluster.maxDispLat)
        put(WorkoutClusterContract.COLUMN_MAX_DISP_LNG, cluster.maxDispLng)
        put(WorkoutClusterContract.COLUMN_REF_DISTANCE, cluster.refDistance)
        put(WorkoutClusterContract.COLUMN_HIT_COUNT, cluster.hitCount)
        put(WorkoutClusterContract.COLUMN_SPORT_TYPE, cluster.bSportType.name)
        // ATT-441
        put(WorkoutClusterContract.COLUMN_PREVIEW_PATHS, serializePreviewPaths(cluster.previewPaths))
        put(WorkoutClusterContract.COLUMN_ROUTE_POLYLINE, cluster.routePolyline)
        // ATT-354
        put(WorkoutClusterContract.COLUMN_BOUND_MIN_LAT, cluster.minLat)
        put(WorkoutClusterContract.COLUMN_BOUND_MIN_LNG, cluster.minLng)
        put(WorkoutClusterContract.COLUMN_BOUND_MAX_LAT, cluster.maxLat)
        put(WorkoutClusterContract.COLUMN_BOUND_MAX_LNG, cluster.maxLng)
        // ATT-502 / REQ-SET-065: Altitude Extrema coordinates
        put(WorkoutClusterContract.COLUMN_MIN_ALT_LAT, cluster.minAltLat)
        put(WorkoutClusterContract.COLUMN_MIN_ALT_LNG, cluster.minAltLng)
        put(WorkoutClusterContract.COLUMN_MAX_ALT_LAT, cluster.maxAltLat)
        put(WorkoutClusterContract.COLUMN_MAX_ALT_LNG, cluster.maxAltLng)
        // ATT-714 / REQ-SET-067: Optional Activity Counter
        put(WorkoutClusterContract.COLUMN_HAS_COUNTER, if (cluster.hasCounter) 1 else 0)
    }

    private fun serializePreviewPaths(paths: List<String>): String {
        val array = JSONArray()
        paths.forEach { array.put(it) }
        return array.toString()
    }

    object WorkoutClusterContract {
        const val TABLE_NAME = "RouteClusters" // Keep existing table name to avoid migration for now
        const val COLUMN_NAME = "name"
        const val COLUMN_PROBABLE_SPORT_ID = "probable_sport_id"
        const val COLUMN_START_LAT = "start_lat"
        const val COLUMN_START_LNG = "start_lng"
        const val COLUMN_END_LAT = "end_lat"
        const val COLUMN_END_LNG = "end_lng"
        const val COLUMN_MAX_DISP_LAT = "max_disp_lat"
        const val COLUMN_MAX_DISP_LNG = "max_disp_lng"
        const val COLUMN_REF_DISTANCE = "ref_distance"
        const val COLUMN_HIT_COUNT = "hit_count"
        const val COLUMN_SPORT_TYPE = "b_sport_type"
        const val COLUMN_PREVIEW_PATHS = "preview_paths" // added in Version 8
        const val COLUMN_ROUTE_POLYLINE = "route_polyline" // added in Version 8
        const val COLUMN_BOUND_MIN_LAT = "bound_min_lat"
        const val COLUMN_BOUND_MIN_LNG = "bound_min_lng"
        const val COLUMN_BOUND_MAX_LAT = "bound_max_lat"
        const val COLUMN_BOUND_MAX_LNG = "bound_max_lng"
        // ATT-502: 3D Altitude extrema coordinate columns
        const val COLUMN_MIN_ALT_LAT = "min_alt_lat"
        const val COLUMN_MIN_ALT_LNG = "min_alt_lng"
        const val COLUMN_MAX_ALT_LAT = "max_alt_lat"
        const val COLUMN_MAX_ALT_LNG = "max_alt_lng"
        // ATT-714: Optional Activity Counter
        const val COLUMN_HAS_COUNTER = "has_counter"

        const val CREATE_TABLE = """
            CREATE TABLE $TABLE_NAME (
                ${BaseColumns._ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_NAME TEXT,
                $COLUMN_PROBABLE_SPORT_ID INTEGER,
                $COLUMN_START_LAT REAL,
                $COLUMN_START_LNG REAL,
                $COLUMN_END_LAT REAL,
                $COLUMN_END_LNG REAL,
                $COLUMN_MAX_DISP_LAT REAL,
                $COLUMN_MAX_DISP_LNG REAL,
                $COLUMN_REF_DISTANCE REAL,
                $COLUMN_HIT_COUNT INTEGER,
                $COLUMN_SPORT_TYPE TEXT DEFAULT 'UNKNOWN',
                $COLUMN_PREVIEW_PATHS TEXT,
                $COLUMN_ROUTE_POLYLINE TEXT,
                $COLUMN_BOUND_MIN_LAT REAL,
                $COLUMN_BOUND_MIN_LNG REAL,
                $COLUMN_BOUND_MAX_LAT REAL,
                $COLUMN_BOUND_MAX_LNG REAL,
                $COLUMN_MIN_ALT_LAT REAL,
                $COLUMN_MIN_ALT_LNG REAL,
                $COLUMN_MAX_ALT_LAT REAL,
                $COLUMN_MAX_ALT_LNG REAL,
                $COLUMN_HAS_COUNTER INTEGER DEFAULT 1
            )
        """
    }

    internal class WorkoutClusterDbHelper(context: Context) : TrackingSQLiteOpenHelper(
        context, DB_NAME, null, DB_VERSION
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(WorkoutClusterContract.CREATE_TABLE)
        }

        private fun addColumnIfNotExists(
            db: SQLiteDatabase,
            tableName: String,
            columnName: String,
            columnType: String,
            defaultValue: String? = null
        ) {
            SqliteSchemaUtils.addColumnIfNotExists(db, tableName, columnName, columnType, defaultValue)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Relational Integrity Migration (v7: Ensuring consistent schema after v4 drop)
            if (oldVersion < 2) {
                addColumnIfNotExists(
                    db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_SPORT_TYPE, "TEXT", "'UNKNOWN'"
                )
            }
            if (oldVersion < 3) {
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MIN_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MIN_LNG, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MAX_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MAX_LNG, "REAL")
            }
            // v4 was destructive (dropped table). 
            // v5/v6 tried to reconstruct.
            // v7 ensures all columns exist and triggers a repository-led re-aggregation if empty.
            if (oldVersion < 7) {
                // Final safety check: ensure all spatial columns exist without dropping
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MIN_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MIN_LNG, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MAX_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_BOUND_MAX_LNG, "REAL")
            }
            
            if (oldVersion < 8) {
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_PREVIEW_PATHS, "TEXT")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_ROUTE_POLYLINE, "TEXT")
            }

            if (oldVersion < 9) {
                // Clear corrupted piped-strings from v8 to force clean JSON re-enrichment
                db.execSQL("UPDATE ${WorkoutClusterContract.TABLE_NAME} SET ${WorkoutClusterContract.COLUMN_PREVIEW_PATHS} = NULL")
            }

            // ATT-502 / REQ-SET-065: Upgrade to Version 10 with 3D altitude extrema columns and automated backfill
            if (oldVersion < 10) {
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_MIN_ALT_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_MIN_ALT_LNG, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_MAX_ALT_LAT, "REAL")
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_MAX_ALT_LNG, "REAL")
                // REQ-MIG-046.2: Heavy backfill excised from synchronous onUpgrade; managed asynchronously by DatabaseBackfillManager.
            }

            // ATT-714 / REQ-SET-067: Upgrade to Version 11 with has_counter column
            if (oldVersion < 11) {
                addColumnIfNotExists(db, WorkoutClusterContract.TABLE_NAME, WorkoutClusterContract.COLUMN_HAS_COUNTER, "INTEGER", "1")
            }
        }

        private fun backfillAltitudeExtrema(context: Context, db: SQLiteDatabase) {
            WorkoutClusterDatabaseManager.backfillAltitudeExtrema(context, db)
        }
    }
}
