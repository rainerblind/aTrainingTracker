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

import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.Stats
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries

/**
 * Extracted cluster-statistics and period-aggregation SQLite query collaborator for
 * [WorkoutSummariesDatabaseManager] (`REQ-DAT-055.5`, `ATT-10139`).
 */
internal object WorkoutSummariesClusterStatsQueries {

    private const val TAG = "WorkoutSummariesStats"
    private const val COL_DISTANCE = 0
    private const val COL_ACTIVE_TIME = 1
    private const val COL_ASCENT = 2
    private const val COL_FIRST_USAGE = 3
    private const val COL_LAST_USAGE = 4
    private const val COL_COUNT = 5

    private val STATS_PROJECTION = arrayOf(
        "SUM(${WorkoutSummaries.DISTANCE_TOTAL_m})",
        "SUM(${WorkoutSummaries.TIME_ACTIVE_s})",
        "SUM(${WorkoutSummaries.ASCENDING})",
        "MIN(${WorkoutSummaries.TIME_START})",
        "MAX(${WorkoutSummaries.TIME_START})",
        "COUNT(*)"
    )

    private fun clusterStatsSelectColumns(): String =
        "${WorkoutSummaries.CLUSTER_ID}, " +
            "COUNT(*) AS cnt, " +
            "MAX(CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER)) AS lastHitEpochS, " +
            "MAX(${WorkoutSummaries.TIME_START}) AS lastHitDateStr, " +
            "AVG(${WorkoutSummaries.SPEED_AVERAGE_mps}) AS avgSpeedMps, " +
            "AVG(${WorkoutSummaries.TIME_ACTIVE_s}) AS avgDurationSec, " +
            "MIN(CASE WHEN ${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_ACTIVE_s} > 0 " +
            "THEN ${WorkoutSummaries.TIME_ACTIVE_s} ELSE NULL END) AS bestDurationSec, " +
            "SUM(${WorkoutSummaries.DISTANCE_TOTAL_m}) AS totalDistanceMeters, " +
            "SUM(${WorkoutSummaries.ASCENDING}) AS totalAscentMeters, " +
            "SUM(${WorkoutSummaries.TIME_ACTIVE_s}) AS totalActiveTimeSec "

    @JvmStatic
    fun getWorkoutClusterStatsForAllClusters(db: SQLiteDatabase): Map<Long, WorkoutClusterStats> {
        val results = HashMap<Long, WorkoutClusterStats>()
        val sql = "SELECT ${clusterStatsSelectColumns()}FROM ${WorkoutSummaries.TABLE} " +
            "WHERE ${WorkoutSummaries.CLUSTER_ID} > 0 GROUP BY ${WorkoutSummaries.CLUSTER_ID}"
        try {
            db.rawQuery(sql, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID))
                    val workoutCount = cursor.getInt(cursor.getColumnIndexOrThrow("cnt"))
                    results[clusterId] = readClusterStatsRow(cursor, clusterId, workoutCount)
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error calculating workout cluster stats", e)
        }
        return results
    }

    @JvmStatic
    fun getWorkoutClusterStats(db: SQLiteDatabase, clusterId: Long): WorkoutClusterStats {
        if (clusterId <= 0L) {
            return emptyClusterStats(clusterId)
        }
        val sql = "SELECT ${clusterStatsSelectColumns()}FROM ${WorkoutSummaries.TABLE} " +
            "WHERE ${WorkoutSummaries.CLUSTER_ID} = ?"
        return try {
            db.rawQuery(sql, arrayOf(clusterId.toString())).use { cursor ->
                readSingleClusterStatsOrEmpty(cursor, clusterId)
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error calculating stats for cluster $clusterId", e)
            emptyClusterStats(clusterId)
        }
    }

    private fun readSingleClusterStatsOrEmpty(cursor: Cursor, clusterId: Long): WorkoutClusterStats {
        val workoutCount = if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow("cnt")) else 0
        return if (workoutCount > 0) {
            readClusterStatsRow(cursor, clusterId, workoutCount)
        } else {
            emptyClusterStats(clusterId)
        }
    }

    private fun readClusterStatsRow(cursor: Cursor, clusterId: Long, workoutCount: Int): WorkoutClusterStats {
        val epochCol = cursor.getColumnIndexOrThrow("lastHitEpochS")
        val dateCol = cursor.getColumnIndexOrThrow("lastHitDateStr")
        val speedCol = cursor.getColumnIndexOrThrow("avgSpeedMps")
        val avgDurCol = cursor.getColumnIndexOrThrow("avgDurationSec")
        val bestDurCol = cursor.getColumnIndexOrThrow("bestDurationSec")
        val distCol = cursor.getColumnIndexOrThrow("totalDistanceMeters")
        val ascentCol = cursor.getColumnIndexOrThrow("totalAscentMeters")
        val activeTimeCol = cursor.getColumnIndexOrThrow("totalActiveTimeSec")
        return WorkoutClusterStats(
            clusterId = clusterId,
            workoutCount = workoutCount,
            lastHitTimestampS = if (cursor.isNull(epochCol)) null else cursor.getLong(epochCol),
            lastHitDateStr = if (cursor.isNull(dateCol)) null else cursor.getString(dateCol),
            avgSpeedMps = if (cursor.isNull(speedCol)) 0.0 else cursor.getDouble(speedCol),
            avgDurationSec = if (cursor.isNull(avgDurCol)) 0L else cursor.getLong(avgDurCol),
            bestDurationSec = if (cursor.isNull(bestDurCol)) null else cursor.getLong(bestDurCol),
            totalDistanceMeters = if (cursor.isNull(distCol)) 0.0 else cursor.getDouble(distCol),
            totalAscentMeters = if (cursor.isNull(ascentCol)) 0L else cursor.getLong(ascentCol),
            totalActiveTimeSec = if (cursor.isNull(activeTimeCol)) 0L else cursor.getLong(activeTimeCol)
        )
    }

    private fun emptyClusterStats(clusterId: Long): WorkoutClusterStats =
        WorkoutClusterStats(clusterId, 0, null, null, 0.0, 0L, null, 0.0, 0L, 0L)

    @JvmStatic
    fun getStatsForColumn(db: SQLiteDatabase, column: String, id: Long): Stats {
        val safeColumn = WorkoutSummariesSchemaAndAltitudeHelper.requireAllowedStatsColumn(column)
        val stats = Stats()
        db.query(
            WorkoutSummaries.TABLE,
            STATS_PROJECTION,
            "$safeColumn=?",
            arrayOf(id.toString()),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                populateStatsFromCursor(cursor, stats)
            }
        }
        return stats
    }

    @JvmStatic
    fun getStatsForPeriod(
        db: SQLiteDatabase,
        column: String,
        id: Long,
        startTimeS: Long,
        endTimeS: Long
    ): Stats {
        val safeColumn = WorkoutSummariesSchemaAndAltitudeHelper.requireAllowedStatsColumn(column)
        val stats = Stats()
        val selection = "$safeColumn=? AND " +
            "CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) >= CAST(? AS INTEGER) AND " +
            "CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) <= CAST(? AS INTEGER)"
        val selectionArgs = arrayOf(id.toString(), startTimeS.toString(), endTimeS.toString())
        db.query(
            WorkoutSummaries.TABLE,
            STATS_PROJECTION,
            selection,
            selectionArgs,
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                populateStatsFromCursor(cursor, stats)
            }
        }
        return stats
    }

    private fun populateStatsFromCursor(cursor: Cursor, stats: Stats) {
        stats.totalDistanceM = cursor.getDouble(COL_DISTANCE)
        stats.totalActiveTimeS = cursor.getLong(COL_ACTIVE_TIME)
        stats.totalAscentM = cursor.getInt(COL_ASCENT)
        stats.firstUsage = cursor.getString(COL_FIRST_USAGE)
        stats.lastUsage = cursor.getString(COL_LAST_USAGE)
        stats.count = cursor.getInt(COL_COUNT)
    }
}
