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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.EncodedStreams
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.ExtremaRecord
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.util.EnumUtils
import com.google.android.gms.maps.model.LatLng
import java.util.LinkedList

/**
 * Extracted batch extrema, start-location, encoded-stream, and training-load query collaborator
 * for [WorkoutSummariesDatabaseManager] (`REQ-DAT-055.5`, `ATT-10139`).
 */
internal object WorkoutSummariesExtremaQueries {

    private const val TAG = "WorkoutSummariesExtrema"

    private data class TrainingLoadColumns(
        val startMsIdx: Int,
        val activeSIdx: Int,
        val rpeIdx: Int,
        val bSportIdx: Int,
        val tssIdx: Int,
        val npIdx: Int,
        val pwrIdx: Int,
        val hrIdx: Int
    )

    private data class ExtremaColumns(
        val wIdIdx: Int,
        val sensorIdx: Int,
        val typeIdx: Int,
        val valIdx: Int,
        val latIdx: Int,
        val lonIdx: Int,
        val countIdx: Int
    )

    @JvmStatic
    fun getAllWorkoutStartLocations(db: SQLiteDatabase?): List<LatLng> {
        checkNotNull(db) { "WorkoutSummaries database is unavailable" }
        val locations = LinkedList<LatLng>()
        val selection = "${WorkoutSummaries.SENSOR_TYPE}=? AND ${WorkoutSummaries.EXTREMA_TYPE}=? AND " +
            "${WorkoutSummaries.LATITUDE} IS NOT NULL AND ${WorkoutSummaries.LONGITUDE} IS NOT NULL"
        val args = arrayOf(SensorType.LATITUDE.name, ExtremaType.START.name)
        db.query(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            arrayOf(WorkoutSummaries.LATITUDE, WorkoutSummaries.LONGITUDE),
            selection, args, null, null, null
        ).use { cursor ->
            val latIdx = cursor.getColumnIndex(WorkoutSummaries.LATITUDE)
            val lonIdx = cursor.getColumnIndex(WorkoutSummaries.LONGITUDE)
            while (cursor.moveToNext()) {
                val lat = cursor.getNullableDouble(latIdx)
                val lon = cursor.getNullableDouble(lonIdx)
                if (lat != null && lon != null) {
                    locations.add(LatLng(lat, lon))
                }
            }
        }
        return locations
    }

    @JvmStatic
    fun getWorkoutTrainingLoadRecords(db: SQLiteDatabase?): List<WorkoutTrainingLoadSample> {
        val results = ArrayList<WorkoutTrainingLoadSample>()
        if (db == null || !db.isOpen) return results

        val sql = buildTrainingLoadSql()
        try {
            db.rawQuery(sql, null).use { cursor ->
                val cols = TrainingLoadColumns(
                    startMsIdx = cursor.getColumnIndex("start_ms"),
                    activeSIdx = cursor.getColumnIndex("active_s"),
                    rpeIdx = cursor.getColumnIndex("workout_rpe"),
                    bSportIdx = cursor.getColumnIndex("workout_bsport"),
                    tssIdx = cursor.getColumnIndex("power_tss"),
                    npIdx = cursor.getColumnIndex("np_watts"),
                    pwrIdx = cursor.getColumnIndex("avg_power"),
                    hrIdx = cursor.getColumnIndex("avg_hr")
                )
                while (cursor.moveToNext()) {
                    parseTrainingLoadSample(cursor, cols)?.let(results::add)
                }
            }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying workout training load records: ${e.message}", e)
        }
        return results
    }

    private fun buildTrainingLoadSql(): String {
        val st = WorkoutSummaries.SENSOR_TYPE
        val et = WorkoutSummaries.EXTREMA_TYPE
        val v = WorkoutSummaries.VALUE
        return "SELECT w.${WorkoutSummaries.C_ID}, " +
            "CAST(strftime('%s', w.${WorkoutSummaries.TIME_START}) AS INTEGER) * 1000 AS start_ms, " +
            "IFNULL(w.${WorkoutSummaries.TIME_ACTIVE_s}, 0) AS active_s, " +
            "w.${WorkoutSummaries.RPE} AS workout_rpe, " +
            "w.${WorkoutSummaries.B_SPORT} AS workout_bsport, " +
            "MAX(CASE WHEN e.$st = 'TSS' AND e.$et IN ('END', 'AVG', 'MAX') THEN e.$v END) AS power_tss, " +
            "MAX(CASE WHEN e.$st = 'NORMALIZED_POWER' AND e.$et IN ('END', 'AVG') THEN e.$v END) AS np_watts, " +
            "MAX(CASE WHEN e.$st = 'POWER' AND e.$et = 'AVG' THEN e.$v END) AS avg_power, " +
            "MAX(CASE WHEN e.$st = 'HR' AND e.$et = 'AVG' THEN e.$v END) AS avg_hr " +
            "FROM ${WorkoutSummaries.TABLE} w " +
            "LEFT JOIN ${WorkoutSummaries.TABLE_EXTREMA_VALUES} e " +
            "ON w.${WorkoutSummaries.C_ID} = e.${WorkoutSummaries.WORKOUT_ID} " +
            "WHERE w.${WorkoutSummaries.FINISHED} = 1 " +
            "GROUP BY w.${WorkoutSummaries.C_ID} ORDER BY start_ms ASC"
    }

    private fun parseTrainingLoadSample(
        cursor: Cursor,
        cols: TrainingLoadColumns
    ): WorkoutTrainingLoadSample? {
        val startMs = cursor.getNullableLong(cols.startMsIdx) ?: 0L
        if (startMs <= 0L) return null
        val activeS = cursor.getNullableInt(cols.activeSIdx) ?: 0
        val rpe = cursor.getNullableInt(cols.rpeIdx)
        val rawBSport = cursor.getNullableString(cols.bSportIdx)
        val bSportType = EnumUtils.safeValueOfOrNull(BSportType::class.java, rawBSport, TAG)
            ?: BSportType.UNKNOWN
        return WorkoutTrainingLoadSample(
            startMs,
            activeS,
            cursor.getNullableDouble(cols.tssIdx),
            cursor.getNullableDouble(cols.npIdx),
            cursor.getNullableDouble(cols.pwrIdx),
            cursor.getNullableDouble(cols.hrIdx),
            rpe,
            bSportType
        )
    }

    @JvmStatic
    fun getEncodedStreams(db: SQLiteDatabase, workoutId: Long): EncodedStreams? {
        return try {
            db.query(
                WorkoutSummaries.TABLE,
                arrayOf(
                    WorkoutSummaries.MAP_POLYLINE,
                    WorkoutSummaries.ALTITUDE_STREAM,
                    WorkoutSummaries.DISTANCE_STREAM
                ),
                "${WorkoutSummaries.C_ID}=?",
                arrayOf(workoutId.toString()),
                null, null, null
            ).use { cursor -> readEncodedStreamsRow(cursor) }
        } catch (e: SQLException) {
            Log.e(TAG, "Error querying encoded streams for workout $workoutId", e)
            null
        }
    }

    private fun readEncodedStreamsRow(cursor: Cursor): EncodedStreams? {
        if (!cursor.moveToFirst()) return null
        val poly = cursor.getNullableString(cursor.getColumnIndex(WorkoutSummaries.MAP_POLYLINE))
        val alt = cursor.getNullableString(cursor.getColumnIndex(WorkoutSummaries.ALTITUDE_STREAM))
        val dist = cursor.getNullableString(cursor.getColumnIndex(WorkoutSummaries.DISTANCE_STREAM))
        return EncodedStreams(poly, alt, dist)
    }

    @JvmStatic
    fun getExtremaForWorkouts(db: SQLiteDatabase, workoutIds: Collection<Long>?): List<ExtremaRecord> {
        val records = ArrayList<ExtremaRecord>()
        if (workoutIds.isNullOrEmpty()) return records
        for (chunkArgs in SqliteSchemaUtils.chunkLongIdsAsStrings(workoutIds)) {
            appendExtremaChunk(db, chunkArgs, records)
        }
        return records
    }

    private fun appendExtremaChunk(
        db: SQLiteDatabase,
        chunkArgs: Array<String>,
        records: MutableList<ExtremaRecord>
    ) {
        val selection = "${WorkoutSummaries.WORKOUT_ID} IN (" +
            "${SqliteSchemaUtils.buildInPlaceholders(chunkArgs.size)})"
        db.query(
            WorkoutSummaries.TABLE_EXTREMA_VALUES,
            null, selection, chunkArgs, null, null, null
        ).use { cursor ->
            val cols = ExtremaColumns(
                wIdIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_ID),
                sensorIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.SENSOR_TYPE),
                typeIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.EXTREMA_TYPE),
                valIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.VALUE),
                latIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.LATITUDE),
                lonIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.LONGITUDE),
                countIdx = cursor.getColumnIndex(WorkoutSummaries.COUNT)
            )
            while (cursor.moveToNext()) {
                parseExtremaRow(cursor, cols)?.let(records::add)
            }
        }
    }

    private fun parseExtremaRow(cursor: Cursor, cols: ExtremaColumns): ExtremaRecord? {
        val sensorRaw = cursor.getString(cols.sensorIdx)
        val extremaRaw = cursor.getString(cols.typeIdx)
        val sensorType = EnumUtils.safeValueOfOrNull(SensorType::class.java, sensorRaw, TAG)
        val extremaType = EnumUtils.safeValueOfOrNull(ExtremaType::class.java, extremaRaw, TAG)
        if (sensorType == null || extremaType == null) {
            Log.w(TAG, "Skipping corrupted or unrecognized extrema record at cursor pos ${cursor.position}")
            return null
        }
        val pos = if (!cursor.isNull(cols.latIdx) && !cursor.isNull(cols.lonIdx)) {
            LatLng(cursor.getDouble(cols.latIdx), cursor.getDouble(cols.lonIdx))
        } else {
            null
        }
        val count = cursor.getNullableInt(cols.countIdx)
        return ExtremaRecord(
            cursor.getLong(cols.wIdIdx),
            sensorType,
            extremaType,
            cursor.getDouble(cols.valIdx),
            pos,
            count
        )
    }

    private fun Cursor.getNullableInt(idx: Int): Int? =
        if (idx != -1 && !isNull(idx)) getInt(idx) else null

    private fun Cursor.getNullableLong(idx: Int): Long? =
        if (idx != -1 && !isNull(idx)) getLong(idx) else null

    private fun Cursor.getNullableDouble(idx: Int): Double? =
        if (idx != -1 && !isNull(idx)) getDouble(idx) else null

    private fun Cursor.getNullableString(idx: Int): String? =
        if (idx != -1 && !isNull(idx)) getString(idx) else null
}
