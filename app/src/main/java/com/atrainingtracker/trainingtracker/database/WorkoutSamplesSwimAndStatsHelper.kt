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
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Extracted collaborator for [WorkoutSamplesDatabaseManager] owning heart-rate summary stats,
 * swim kinematics backfill, and lap-number sample range updates (`REQ-DAT-055.5`, `ATT-10139`).
 */
internal object WorkoutSamplesSwimAndStatsHelper {

    private const val TAG = "WorkoutSamplesSwimStats"
    private const val MIN_DURATION_MS = 1_000L
    private const val MIN_INTERVAL_MS = 500L
    private const val MILLIS_PER_SECOND_DOUBLE = 1_000.0
    private const val MILLIS_PER_SECOND_LONG = 1_000L
    private const val MIN_DURATION_SEC = 0.5
    private const val BIND_IDX_1 = 1
    private const val BIND_IDX_2 = 2
    private const val BIND_IDX_3 = 3
    private const val BIND_IDX_4 = 4
    private const val COL_MIN = 0
    private const val COL_MAX = 1
    private const val COL_AVG = 2
    private const val COL_COUNT = 3

    private val TIMESTAMP_PATTERNS = arrayOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd_HHmmss"
    )

    private data class SwimInterval(
        val startMs: Long,
        val endMs: Long,
        val speedMps: Double
    ) {
        companion object {
            fun create(startMs: Long, endMs: Long, poolLengthM: Double): SwimInterval {
                val safeEnd = maxOf(startMs + MIN_INTERVAL_MS, endMs)
                val durSec = maxOf(MIN_DURATION_SEC, (safeEnd - startMs) / MILLIS_PER_SECOND_DOUBLE)
                return SwimInterval(startMs, safeEnd, poolLengthM / durSec)
            }
        }
    }

    private data class SwimSamplePoint(
        val activeLap: Int,
        val cumDist: Double,
        val speedMps: Double
    )

    @JvmStatic
    fun calcHeartRateStats(
        db: SQLiteDatabase,
        table: String,
        debug: Boolean
    ): WorkoutSamplesDatabaseManager.HrStats? {
        val hrCol = SensorType.HR.name
        if (!SqliteSchemaUtils.hasColumn(db, table, hrCol)) {
            return null
        }
        val sql = "SELECT MIN($hrCol), MAX($hrCol), AVG($hrCol), COUNT($hrCol) FROM $table " +
            "WHERE $hrCol IS NOT NULL AND $hrCol > 0"
        return try {
            db.rawQuery(sql, null).use { cursor -> readHrStatsRow(cursor) }
        } catch (e: SQLException) {
            if (debug) Log.w(TAG, "Error calculating HR stats for $table: ${e.message}", e)
            null
        }
    }

    private fun readHrStatsRow(cursor: Cursor): WorkoutSamplesDatabaseManager.HrStats? {
        if (!cursor.moveToFirst()) return null
        val count = cursor.getInt(COL_COUNT)
        val hasValues = count > 0 &&
            !cursor.isNull(COL_MIN) &&
            !cursor.isNull(COL_MAX) &&
            !cursor.isNull(COL_AVG)
        return if (hasValues) {
            WorkoutSamplesDatabaseManager.HrStats(
                cursor.getDouble(COL_MIN),
                cursor.getDouble(COL_MAX),
                cursor.getDouble(COL_AVG),
                count
            )
        } else {
            null
        }
    }

    @JvmStatic
    @Suppress("LongParameterList")
    fun patchSwimKinematics(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        durationMs: Long,
        turnTimestampsMs: List<Long?>,
        poolLengthM: Double,
        ensureColumn: (SQLiteDatabase, String, String, String) -> Boolean
    ) {
        val sortedTurns = turnTimestampsMs.filterNotNull().filter { it > startTimeMs }.sorted()
        val intervals = ArrayList<SwimInterval>()
        if (sortedTurns.isEmpty()) {
            val endMs = startTimeMs + maxOf(MIN_DURATION_MS, durationMs)
            intervals.add(SwimInterval.create(startTimeMs, endMs, poolLengthM))
        } else {
            intervals.add(SwimInterval.create(startTimeMs, sortedTurns.first(), poolLengthM))
            for (i in 0 until sortedTurns.size - 1) {
                intervals.add(SwimInterval.create(sortedTurns[i], sortedTurns[i + 1], poolLengthM))
            }
            val lastTurn = sortedTurns.last()
            val endMs = maxOf(lastTurn + MIN_DURATION_MS, startTimeMs + durationMs)
            intervals.add(SwimInterval.create(lastTurn, endMs, poolLengthM))
        }
        applySwimKinematicsIntervals(db, table, startTimeMs, durationMs, intervals, poolLengthM, ensureColumn)
    }

    @JvmStatic
    @Suppress("LongParameterList")
    fun patchSwimKinematicsUniform(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        durationMs: Long,
        lengthCount: Int,
        poolLengthM: Double,
        ensureColumn: (SQLiteDatabase, String, String, String) -> Boolean
    ) {
        val count = maxOf(1, lengthCount)
        val totalDur = maxOf(MIN_DURATION_MS, durationMs)
        val intervalDur = maxOf(MIN_INTERVAL_MS, totalDur / count)

        val intervals = ArrayList<SwimInterval>(count)
        for (i in 0 until count) {
            val start = startTimeMs + i * intervalDur
            val end = if (i == count - 1) startTimeMs + totalDur else startTimeMs + (i + 1) * intervalDur
            intervals.add(SwimInterval.create(start, maxOf(start + MIN_INTERVAL_MS, end), poolLengthM))
        }
        applySwimKinematicsIntervals(db, table, startTimeMs, durationMs, intervals, poolLengthM, ensureColumn)
    }

    @Suppress("LongParameterList")
    private fun applySwimKinematicsIntervals(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        durationMs: Long,
        intervals: List<SwimInterval>,
        poolLengthM: Double,
        ensureColumn: (SQLiteDatabase, String, String, String) -> Boolean
    ) {
        if (intervals.isEmpty()) return

        val hasDist = ensureColumn(db, table, SensorType.DISTANCE_m.name, "REAL DEFAULT 0.0")
        val hasSpeed = ensureColumn(db, table, SensorType.SPEED_mps.name, "REAL DEFAULT 0.0")
        val hasLap = ensureColumn(db, table, SensorType.LAP_NR.name, "INTEGER DEFAULT 1")
        if (!hasDist || !hasSpeed || !hasLap) {
            Log.w(TAG, "Skipping swim kinematics patch for $table: required columns unavailable")
            return
        }

        db.beginTransaction()
        try {
            val rows = loadSampleRowTimestamps(db, table)
            if (rows.isNotEmpty()) {
                updateExistingSwimRows(db, table, rows, startTimeMs, intervals, poolLengthM)
            } else if (durationMs > 0L) {
                insertSyntheticSwimRows(db, table, startTimeMs, durationMs, intervals, poolLengthM)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun loadSampleRowTimestamps(db: SQLiteDatabase, table: String): List<Pair<Long, Long>> {
        val rows = ArrayList<Pair<Long, Long>>()
        val idCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.C_ID
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val sql = "SELECT $idCol, $timeCol, CAST(strftime('%s', $timeCol) AS INTEGER) FROM $table ORDER BY $idCol ASC"
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                val rowId = cursor.getLong(0)
                val timeStr = cursor.getString(1)
                val timeSec = cursor.getLong(2)
                val tsMs = if (timeSec > 0L) timeSec * MILLIS_PER_SECOND_LONG else parseTimestampMs(timeStr)
                rows.add(rowId to tsMs)
            }
        }
        return rows
    }

    @Suppress("LongParameterList")
    private fun updateExistingSwimRows(
        db: SQLiteDatabase,
        table: String,
        rows: List<Pair<Long, Long>>,
        startTimeMs: Long,
        intervals: List<SwimInterval>,
        poolLengthM: Double
    ) {
        val sql = "UPDATE $table SET ${SensorType.DISTANCE_m.name} = ?, " +
            "${SensorType.SPEED_mps.name} = ?, ${SensorType.LAP_NR.name} = ? " +
            "WHERE ${WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.C_ID} = ?"
        db.compileStatement(sql).use { stmt ->
            for ((rowId, rawTs) in rows) {
                val tsMs = if (rawTs > 0L) rawTs else startTimeMs
                val sample = evaluateSwimPoint(tsMs, intervals, poolLengthM)
                stmt.bindDouble(BIND_IDX_1, sample.cumDist)
                stmt.bindDouble(BIND_IDX_2, sample.speedMps)
                stmt.bindLong(BIND_IDX_3, sample.activeLap.toLong())
                stmt.bindLong(BIND_IDX_4, rowId)
                stmt.executeUpdateDelete()
            }
        }
    }

    @Suppress("LongParameterList")
    private fun insertSyntheticSwimRows(
        db: SQLiteDatabase,
        table: String,
        startTimeMs: Long,
        durationMs: Long,
        intervals: List<SwimInterval>,
        poolLengthM: Double
    ) {
        val secCount = maxOf(1L, durationMs / MILLIS_PER_SECOND_LONG)
        val sql = "INSERT INTO $table (${WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME}, " +
            "${SensorType.DISTANCE_m.name}, ${SensorType.SPEED_mps.name}, ${SensorType.LAP_NR.name}) " +
            "VALUES (datetime(?, 'unixepoch'), ?, ?, ?)"
        db.compileStatement(sql).use { insertStmt ->
            for (s in 0 until secCount) {
                val currentSec = (startTimeMs / MILLIS_PER_SECOND_LONG) + s
                val tsMs = currentSec * MILLIS_PER_SECOND_LONG
                val sample = evaluateSwimPoint(tsMs, intervals, poolLengthM)
                insertStmt.bindLong(BIND_IDX_1, currentSec)
                insertStmt.bindDouble(BIND_IDX_2, sample.cumDist)
                insertStmt.bindDouble(BIND_IDX_3, sample.speedMps)
                insertStmt.bindLong(BIND_IDX_4, sample.activeLap.toLong())
                insertStmt.executeInsert()
            }
        }
    }

    private fun evaluateSwimPoint(
        tsMs: Long,
        intervals: List<SwimInterval>,
        poolLengthM: Double
    ): SwimSamplePoint {
        val first = intervals.first()
        val last = intervals.last()
        return when {
            tsMs <= first.startMs -> SwimSamplePoint(1, 0.0, first.speedMps)
            tsMs >= last.endMs -> SwimSamplePoint(intervals.size, intervals.size * poolLengthM, 0.0)
            else -> findIntervalSample(tsMs, intervals, poolLengthM)
        }
    }

    private fun findIntervalSample(
        tsMs: Long,
        intervals: List<SwimInterval>,
        poolLengthM: Double
    ): SwimSamplePoint {
        var matched: SwimSamplePoint? = null
        for (i in intervals.indices) {
            val inv = intervals[i]
            matched = when {
                tsMs in inv.startMs..inv.endMs -> {
                    val fraction = if (inv.endMs > inv.startMs) {
                        ((tsMs - inv.startMs).toDouble() / (inv.endMs - inv.startMs).toDouble()).coerceIn(0.0, 1.0)
                    } else {
                        1.0
                    }
                    SwimSamplePoint(i + 1, (i * poolLengthM) + (fraction * poolLengthM), inv.speedMps)
                }
                i < intervals.lastIndex && tsMs > inv.endMs && tsMs < intervals[i + 1].startMs ->
                    SwimSamplePoint(i + 1, (i + 1) * poolLengthM, inv.speedMps)
                else -> null
            }
            if (matched != null) break
        }
        return matched ?: SwimSamplePoint(1, 0.0, intervals.first().speedMps)
    }

    private fun parseTimestampMs(timeStr: String?): Long {
        if (timeStr.isNullOrBlank()) return 0L
        return TIMESTAMP_PATTERNS.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(timeStr)?.time
            }.getOrNull()
        } ?: 0L
    }

    @JvmStatic
    fun updateLapNumberForSampleRange(
        db: SQLiteDatabase,
        table: String,
        startRowId: Long,
        endRowId: Long,
        newLapNr: Long,
        ensureColumnCacheSync: (SQLiteDatabase, String, Boolean, Boolean) -> Unit
    ): Int {
        var committed = false
        var lapNrAdded = false
        db.beginTransaction()
        try {
            val lapCol = SensorType.LAP_NR.name
            if (!SqliteSchemaUtils.hasColumn(db, table, lapCol)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $lapCol INTEGER DEFAULT 1")
                lapNrAdded = true
            }
            val sql = "UPDATE $table SET $lapCol = ? WHERE _id >= ? AND _id <= ?"
            val rowsAffected = db.compileStatement(sql).use { stmt ->
                stmt.bindLong(BIND_IDX_1, newLapNr)
                stmt.bindLong(BIND_IDX_2, minOf(startRowId, endRowId))
                stmt.bindLong(BIND_IDX_3, maxOf(startRowId, endRowId))
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
            committed = true
            return rowsAffected
        } finally {
            db.endTransaction()
            ensureColumnCacheSync(db, table, committed, lapNrAdded)
        }
    }

    @JvmStatic
    fun incrementLapNumbersFromSample(
        db: SQLiteDatabase,
        table: String,
        splitRowId: Long,
        ensureColumnCacheSync: (SQLiteDatabase, String, Boolean, Boolean) -> Unit
    ): Int {
        var committed = false
        var lapNrAdded = false
        db.beginTransaction()
        try {
            val lapCol = SensorType.LAP_NR.name
            if (!SqliteSchemaUtils.hasColumn(db, table, lapCol)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $lapCol INTEGER DEFAULT 1")
                lapNrAdded = true
            }
            val sql = "UPDATE $table SET $lapCol = COALESCE($lapCol, 1) + 1 WHERE _id >= ?"
            val rowsAffected = db.compileStatement(sql).use { stmt ->
                stmt.bindLong(BIND_IDX_1, splitRowId)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
            committed = true
            return rowsAffected
        } finally {
            db.endTransaction()
            ensureColumnCacheSync(db, table, committed, lapNrAdded)
        }
    }

    @JvmStatic
    fun decrementLapNumbersAbove(
        db: SQLiteDatabase,
        table: String,
        boundaryLapNr: Long
    ): Int {
        db.beginTransaction()
        try {
            val lapCol = SensorType.LAP_NR.name
            if (!SqliteSchemaUtils.hasColumn(db, table, lapCol)) {
                db.setTransactionSuccessful()
                return 0
            }
            val sql = "UPDATE $table SET $lapCol = $lapCol - 1 WHERE $lapCol > ?"
            val rowsAffected = db.compileStatement(sql).use { stmt ->
                stmt.bindLong(BIND_IDX_1, boundaryLapNr)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
            return rowsAffected
        } finally {
            db.endTransaction()
        }
    }
}
