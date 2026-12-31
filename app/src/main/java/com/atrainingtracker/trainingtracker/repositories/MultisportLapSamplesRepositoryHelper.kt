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

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs

/**
 * Domain value object representing a committed multisport transition boundary for sample-table
 * `LAP_NR` backfilling and finalization reconciliation (`REQ-TRK-096`, `REQ-WKO-044.4`).
 */
data class MultisportLapTransitionWindow(
    val exitTotalS: Long,
    val enterTotalS: Long,
    val exitEpochS: Long,
    val enterEpochS: Long,
    val hasTransition: Boolean,
    val transitionLapNr: Int,
    val newLegLapNr: Int
)

/**
 * Repository-layer SQL helper encapsulating `WorkoutSamples.db` multisport `LAP_NR` updates,
 * bounded tail altitude queries, and null-island-filtered coordinate reads behind
 * `WorkoutRepository` (`coding_standards.md` §2.5, `REQ-WKO-044.1`, `REQ-WKO-044.4`, `REQ-ARC-011.4`).
 */
internal object MultisportLapSamplesRepositoryHelper {

    private const val TAG = "MultisportLapRepoHelper"
    internal const val LAST_ALTITUDE_SCAN_LIMIT = 300
    private const val NULL_ISLAND_EPSILON = 1e-5

    @Suppress("TooGenericExceptionCaught")
    fun queryLastFiniteAltitude(
        samplesManager: WorkoutSamplesDatabaseManager,
        baseFileName: String
    ): Double {
        if (baseFileName.isBlank() || !samplesManager.existsTable(baseFileName)) return Double.NaN
        return try {
            val tableName = SqliteSchemaUtils.quoteSqlIdentifier(
                SqliteSchemaUtils.unquoteSqlIdentifier(
                    WorkoutSamplesDatabaseManager.getTableName(baseFileName)
                )
            )
            val altCol = SensorType.ALTITUDE.name
            val idCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.C_ID
            samplesManager.database.query(
                tableName,
                arrayOf(altCol),
                null,
                null,
                null,
                null,
                "$idCol DESC",
                LAST_ALTITUDE_SCAN_LIMIT.toString()
            ).use { cursor ->
                findFirstFiniteDouble(cursor)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            runCatching { Log.w(TAG, "Failed to query last finite altitude for $baseFileName", e) }
            Double.NaN
        }
    }

    private fun findFirstFiniteDouble(cursor: Cursor?): Double {
        if (cursor == null) return Double.NaN
        var result = Double.NaN
        while (!result.isFinite() && cursor.moveToNext()) {
            val value = if (cursor.isNull(0)) Double.NaN else cursor.getDouble(0)
            if (value.isFinite()) result = value
        }
        return result
    }

    fun readValidLatLng(cursor: Cursor, latIdx: Int, lngIdx: Int): LatLng? {
        val missingColumn = latIdx == -1 || lngIdx == -1
        if (missingColumn || cursor.isNull(latIdx) || cursor.isNull(lngIdx)) return null
        val lat = cursor.getDouble(latIdx)
        val lng = cursor.getDouble(lngIdx)
        val nonZero = abs(lat) >= NULL_ISLAND_EPSILON || abs(lng) >= NULL_ISLAND_EPSILON
        return if (lat.isFinite() && lng.isFinite() && nonZero) LatLng(lat, lng) else null
    }

    fun applyTransitionWindows(
        samplesManager: WorkoutSamplesDatabaseManager,
        baseFileName: String,
        windows: List<MultisportLapTransitionWindow>
    ) {
        if (baseFileName.isBlank() || windows.isEmpty() || !samplesManager.existsTable(baseFileName)) return
        val db = samplesManager.database
        val table = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        if (applyTransitionWindowsToTable(db, table, windows)) {
            samplesManager.recordColumnAdded(table, SensorType.LAP_NR.name)
        }
    }

    internal fun applyTransitionWindowsToTable(
        db: SQLiteDatabase,
        table: String,
        windows: List<MultisportLapTransitionWindow>
    ): Boolean {
        val columns = if (windows.isEmpty()) emptySet() else SqliteSchemaUtils.getTableColumnNames(db, table)
        val lapNrCol = SensorType.LAP_NR.name
        val timeTotalCol = SensorType.TIME_TOTAL.name
        val timeCol = WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME
        val hasTimeTotal = columns.contains(timeTotalCol)
        val hasTimeCol = columns.contains(timeCol)
        if (!hasTimeTotal && !hasTimeCol) return false

        val quotedTable = SqliteSchemaUtils.quoteSqlIdentifier(
            SqliteSchemaUtils.unquoteSqlIdentifier(table)
        )
        val epochExpr = "CAST(strftime('%s', $timeCol) AS INTEGER)"
        var lapNrAdded = false
        db.beginTransaction()
        try {
            if (!columns.contains(lapNrCol)) {
                db.execSQL("ALTER TABLE $quotedTable ADD COLUMN $lapNrCol INTEGER DEFAULT 1")
                lapNrAdded = true
            }
            for (window in windows) {
                applySingleWindow(db, quotedTable, lapNrCol, timeTotalCol, epochExpr, hasTimeTotal, hasTimeCol, window)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return lapNrAdded
    }

    @Suppress("LongParameterList")
    private fun applySingleWindow(
        db: SQLiteDatabase,
        table: String,
        lapNrCol: String,
        timeTotalCol: String,
        epochExpr: String,
        hasTimeTotal: Boolean,
        hasTimeCol: Boolean,
        w: MultisportLapTransitionWindow
    ) {
        when {
            hasTimeTotal && hasTimeCol -> applyDualColumnWindow(db, table, lapNrCol, timeTotalCol, epochExpr, w)
            hasTimeTotal -> applySingleColumnWindow(db, table, lapNrCol, timeTotalCol, w.exitTotalS, w.enterTotalS, w)
            else -> applySingleColumnWindow(db, table, lapNrCol, epochExpr, w.exitEpochS, w.enterEpochS, w)
        }
    }

    private fun applyDualColumnWindow(
        db: SQLiteDatabase,
        table: String,
        lapNrCol: String,
        timeTotalCol: String,
        epochExpr: String,
        w: MultisportLapTransitionWindow
    ) {
        if (w.hasTransition) {
            val hasTotalSpan = w.enterTotalS > w.exitTotalS
            val hasEpochSpan = w.enterEpochS > w.exitEpochS
            when {
                hasTotalSpan && hasEpochSpan -> db.execSQL(
                    "UPDATE $table SET $lapNrCol = ? WHERE (($timeTotalCol >= ? AND $timeTotalCol < ?) " +
                        "OR ($timeTotalCol IS NULL AND $epochExpr >= ? AND $epochExpr < ?)) " +
                        "AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
                    arrayOf<Any>(
                        w.transitionLapNr, w.exitTotalS, w.enterTotalS,
                        w.exitEpochS, w.enterEpochS, w.transitionLapNr
                    )
                )
                hasTotalSpan -> db.execSQL(
                    "UPDATE $table SET $lapNrCol = ? WHERE $timeTotalCol >= ? AND $timeTotalCol < ? " +
                        "AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
                    arrayOf<Any>(w.transitionLapNr, w.exitTotalS, w.enterTotalS, w.transitionLapNr)
                )
                hasEpochSpan -> db.execSQL(
                    "UPDATE $table SET $lapNrCol = ? WHERE $timeTotalCol IS NULL AND $epochExpr >= ? " +
                        "AND $epochExpr < ? AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
                    arrayOf<Any>(w.transitionLapNr, w.exitEpochS, w.enterEpochS, w.transitionLapNr)
                )
            }
        }
        db.execSQL(
            "UPDATE $table SET $lapNrCol = ? WHERE ($timeTotalCol >= ? OR ($timeTotalCol IS NULL AND " +
                "$epochExpr >= ?)) AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
            arrayOf<Any>(w.newLegLapNr, w.enterTotalS, w.enterEpochS, w.newLegLapNr)
        )
    }

    private fun applySingleColumnWindow(
        db: SQLiteDatabase,
        table: String,
        lapNrCol: String,
        colExpr: String,
        exitVal: Long,
        enterVal: Long,
        w: MultisportLapTransitionWindow
    ) {
        if (w.hasTransition && enterVal > exitVal) {
            db.execSQL(
                "UPDATE $table SET $lapNrCol = ? WHERE $colExpr >= ? AND $colExpr < ? " +
                    "AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
                arrayOf<Any>(w.transitionLapNr, exitVal, enterVal, w.transitionLapNr)
            )
        }
        db.execSQL(
            "UPDATE $table SET $lapNrCol = ? WHERE $colExpr >= ? AND ($lapNrCol < ? OR $lapNrCol IS NULL)",
            arrayOf<Any>(w.newLegLapNr, enterVal, w.newLegLapNr)
        )
    }
}
