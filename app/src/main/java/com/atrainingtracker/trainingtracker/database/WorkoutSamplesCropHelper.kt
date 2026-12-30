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
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath
import com.google.android.gms.maps.model.LatLng

/**
 * Transactional crop pruning, cumulative rebasing, `LINE_DISTANCE_m` recalculation, and
 * post-condition verification helper for [WorkoutSamplesDatabaseManager] (`REQ-UI-368`, `REQ-STB-064.2`).
 */
internal object WorkoutSamplesCropHelper {

    private const val TAG = "WorkoutSamplesCrop"
    private const val REBASE_EPSILON = 1e-6
    private const val FIRST_MIN_COL_IDX = 3

    private val DOUBLE_CUMULATIVE_COLS = listOf(
        SensorType.DISTANCE_m.name,
        SensorType.ASCENT.name,
        SensorType.DESCENT.name,
    )

    private val LONG_CUMULATIVE_COLS = listOf(
        SensorType.TIME_TOTAL.name,
        SensorType.TIME_ACTIVE.name,
        SensorType.CALORIES.name,
    )

    private data class RebasePlan(
        val doubleBaselines: LinkedHashMap<String, Double>,
        val longBaselines: LinkedHashMap<String, Long>,
        val shiftLapNr: Boolean,
    )

    @JvmStatic
    @Suppress("LongParameterList")
    fun pruneAndShiftSamples(
        db: SQLiteDatabase,
        table: String,
        startRowId: Long,
        endRowId: Long,
        expectedRetainedRows: Int,
        lapOffset: Int,
        newStartLatLng: LatLng?,
    ): Int {
        db.beginTransaction()
        try {
            val deletedRows = db.delete(
                table,
                "_id < ? OR _id > ?",
                arrayOf(startRowId.toString(), endRowId.toString()),
            )
            // Single PRAGMA table_info schema read (TST-DAT-044.2)
            val cols = SqliteSchemaUtils.getTableColumnNames(db, table)
            val rebasePlan = resolveRebasePlan(db, table, cols, startRowId, endRowId, lapOffset)
            executeRebaseUpdate(db, table, rebasePlan, lapOffset, startRowId, endRowId)
            recalculateLineDistance(db, table, cols, startRowId, endRowId, newStartLatLng)
            verifyPostConditions(db, table, startRowId, endRowId, expectedRetainedRows, rebasePlan)
            db.setTransactionSuccessful()
            return deletedRows
        } catch (e: SQLiteException) {
            val errType = e.javaClass.simpleName
            Log.e(TAG, "SQLite error ($errType) during pruneAndShiftSamples, rolling back: ${e.message}", e)
            throw e
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Validation aborted pruneAndShiftSamples, rolling back cleanly: ${e.message}", e)
            throw e
        } finally {
            db.endTransaction()
        }
    }

    private fun resolveRebasePlan(
        db: SQLiteDatabase,
        table: String,
        cols: Set<String>,
        startRowId: Long,
        endRowId: Long,
        lapOffset: Int,
    ): RebasePlan {
        val doubleBaselines = LinkedHashMap<String, Double>()
        val longBaselines = LinkedHashMap<String, Long>()
        db.query(
            table,
            null,
            "_id = ?",
            arrayOf(startRowId.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            check(cursor.moveToFirst()) { "Crop baseline row _id=$startRowId not found in $table" }
            populateBaselines(db, table, cols, cursor, startRowId, endRowId, doubleBaselines, longBaselines)
        }
        val shiftLapNr = cols.contains(SensorType.LAP_NR.name) && lapOffset > 0
        return RebasePlan(doubleBaselines, longBaselines, shiftLapNr)
    }

    @Suppress("LongParameterList")
    private fun populateBaselines(
        db: SQLiteDatabase,
        table: String,
        cols: Set<String>,
        cursor: Cursor,
        startRowId: Long,
        endRowId: Long,
        doubleBaselines: LinkedHashMap<String, Double>,
        longBaselines: LinkedHashMap<String, Long>,
    ) {
        DOUBLE_CUMULATIVE_COLS.filter { cols.contains(it) }.forEach { col ->
            resolveDoubleBaseline(db, table, cursor, col, startRowId, endRowId)?.let { doubleBaselines[col] = it }
        }
        LONG_CUMULATIVE_COLS.filter { cols.contains(it) }.forEach { col ->
            resolveLongBaseline(db, table, cursor, col, startRowId, endRowId)?.let { longBaselines[col] = it }
        }
    }

    @Suppress("LongParameterList")
    private fun resolveDoubleBaseline(
        db: SQLiteDatabase,
        table: String,
        startCursor: Cursor,
        col: String,
        startRowId: Long,
        endRowId: Long,
    ): Double? {
        val idx = startCursor.getColumnIndex(col)
        val fromStart = if (idx >= 0 && !startCursor.isNull(idx)) {
            startCursor.getDouble(idx).takeIf { it.isFinite() }
        } else {
            null
        }
        if (fromStart != null) return fromStart
        val sql = "SELECT $col FROM $table WHERE _id >= ? AND _id <= ? AND $col IS NOT NULL ORDER BY _id ASC LIMIT 1"
        return db.rawQuery(sql, arrayOf(startRowId.toString(), endRowId.toString())).use { fallback ->
            if (fallback.moveToFirst() && !fallback.isNull(0)) {
                fallback.getDouble(0).takeIf { it.isFinite() }
            } else {
                null
            }
        }
    }

    @Suppress("LongParameterList")
    private fun resolveLongBaseline(
        db: SQLiteDatabase,
        table: String,
        startCursor: Cursor,
        col: String,
        startRowId: Long,
        endRowId: Long,
    ): Long? {
        val idx = startCursor.getColumnIndex(col)
        val fromStart = if (idx >= 0 && !startCursor.isNull(idx)) startCursor.getLong(idx) else null
        if (fromStart != null) return fromStart
        val sql = "SELECT $col FROM $table WHERE _id >= ? AND _id <= ? AND $col IS NOT NULL ORDER BY _id ASC LIMIT 1"
        return db.rawQuery(sql, arrayOf(startRowId.toString(), endRowId.toString())).use { fallback ->
            if (fallback.moveToFirst() && !fallback.isNull(0)) fallback.getLong(0) else null
        }
    }

    private fun executeRebaseUpdate(
        db: SQLiteDatabase,
        table: String,
        plan: RebasePlan,
        lapOffset: Int,
        startRowId: Long,
        endRowId: Long,
    ) {
        val setClauses = ArrayList<String>()
        val bindings = ArrayList<Number>()
        for ((col, baseVal) in plan.doubleBaselines) {
            setClauses.add("$col = CASE WHEN $col IS NULL THEN NULL ELSE MAX(0.0, $col - ?) END")
            bindings.add(baseVal)
        }
        for ((col, baseVal) in plan.longBaselines) {
            setClauses.add("$col = CASE WHEN $col IS NULL THEN NULL ELSE MAX(0, $col - ?) END")
            bindings.add(baseVal)
        }
        if (plan.shiftLapNr) {
            val lapCol = SensorType.LAP_NR.name
            setClauses.add("$lapCol = CASE WHEN $lapCol IS NULL THEN NULL ELSE MAX(1, $lapCol - ?) END")
            bindings.add(lapOffset.toLong())
        }
        if (setClauses.isEmpty()) return

        bindings.add(startRowId)
        bindings.add(endRowId)
        val sql = "UPDATE $table SET ${setClauses.joinToString(", ")} WHERE _id >= ? AND _id <= ?"
        db.compileStatement(sql).use { stmt ->
            for (i in bindings.indices) {
                val value = bindings[i]
                if (value is Long) stmt.bindLong(i + 1, value) else stmt.bindDouble(i + 1, value.toDouble())
            }
            stmt.executeUpdateDelete()
        }
    }

    private fun recalculateLineDistance(
        db: SQLiteDatabase,
        table: String,
        cols: Set<String>,
        startRowId: Long,
        endRowId: Long,
        newStartLatLng: LatLng?,
    ) {
        val lineDistCol = SensorType.LINE_DISTANCE_m.name
        if (!cols.contains(lineDistCol)) return
        val latCol = SensorType.LATITUDE.name
        val lonCol = SensorType.LONGITUDE.name
        if (newStartLatLng == null || !cols.contains(latCol) || !cols.contains(lonCol)) {
            db.execSQL(
                "UPDATE $table SET $lineDistCol = 0.0 WHERE _id >= ? AND _id <= ?",
                arrayOf<Any>(startRowId, endRowId),
            )
            return
        }
        db.execSQL("UPDATE $table SET $lineDistCol = 0.0 WHERE _id = ?", arrayOf<Any>(startRowId))
        db.execSQL(
            "UPDATE $table SET $lineDistCol = NULL WHERE _id > ? AND _id <= ? " +
                "AND ($latCol IS NULL OR $lonCol IS NULL)",
            arrayOf<Any>(startRowId, endRowId),
        )
        db.compileStatement("UPDATE $table SET $lineDistCol = ? WHERE _id = ?").use { stmt ->
            db.query(
                table,
                arrayOf("_id", latCol, lonCol),
                "_id > ? AND _id <= ? AND $latCol IS NOT NULL AND $lonCol IS NOT NULL",
                arrayOf(startRowId.toString(), endRowId.toString()),
                null,
                null,
                "_id ASC",
            ).use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow("_id")
                val latIdx = cursor.getColumnIndexOrThrow(latCol)
                val lonIdx = cursor.getColumnIndexOrThrow(lonCol)
                while (cursor.moveToNext()) {
                    val lineDist = CropWorkoutMath.haversineDistanceMeters(
                        newStartLatLng,
                        LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx)),
                    )
                    stmt.bindDouble(1, lineDist)
                    stmt.bindLong(2, cursor.getLong(idIdx))
                    stmt.executeUpdateDelete()
                }
            }
        }
    }

    private fun verifyPostConditions(
        db: SQLiteDatabase,
        table: String,
        startRowId: Long,
        endRowId: Long,
        expectedRetainedRows: Int,
        plan: RebasePlan,
    ) {
        val selectCols = ArrayList<String>().apply {
            add("COUNT(*)")
            add("MIN(_id)")
            add("MAX(_id)")
            for (col in plan.doubleBaselines.keys) add("MIN($col)")
            for (col in plan.longBaselines.keys) add("MIN($col)")
            if (plan.shiftLapNr) add("MIN(${SensorType.LAP_NR.name})")
        }
        val sql = "SELECT ${selectCols.joinToString(", ")} FROM $table"
        db.rawQuery(sql, null).use { cursor ->
            check(cursor.moveToFirst()) { "Crop post-condition query returned no rows for $table" }
            val remainingRows = cursor.getInt(0)
            check(remainingRows == expectedRetainedRows && remainingRows >= 2) {
                "Crop checksum failure: expected $expectedRetainedRows remaining rows, found $remainingRows"
            }
            val minId = cursor.getLong(1)
            val maxId = cursor.getLong(2)
            check(minId == startRowId && maxId == endRowId) {
                "Crop boundary checksum failure: expected [$startRowId, $endRowId], found [$minId, $maxId]"
            }
            validateRebasedMinima(cursor, plan)
        }
    }

    private fun validateRebasedMinima(cursor: Cursor, plan: RebasePlan) {
        var idx = FIRST_MIN_COL_IDX
        for (col in plan.doubleBaselines.keys) {
            if (!cursor.isNull(idx)) {
                val minVal = cursor.getDouble(idx)
                check(minVal.isFinite() && minVal >= -REBASE_EPSILON && minVal <= REBASE_EPSILON) {
                    "Crop rebase post-condition failure for $col: MIN=$minVal"
                }
            }
            idx++
        }
        for (col in plan.longBaselines.keys) {
            if (!cursor.isNull(idx)) {
                val minVal = cursor.getLong(idx)
                check(minVal == 0L) { "Crop rebase post-condition failure for $col: MIN=$minVal" }
            }
            idx++
        }
        if (plan.shiftLapNr && !cursor.isNull(idx)) {
            val minLap = cursor.getLong(idx)
            check(minLap >= 1L) { "Crop lap post-condition failure: MIN(LAP_NR)=$minLap" }
        }
    }
}
