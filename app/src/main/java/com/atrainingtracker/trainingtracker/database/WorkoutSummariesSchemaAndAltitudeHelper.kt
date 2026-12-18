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
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator

/**
 * Schema v38 unique-extrema migration and Case B piecewise-linear altitude drift helper
 * delegated from [WorkoutSummariesDatabaseManager] (`REQ-STB-047.3`, `REQ-STB-047.4`).
 */
internal object WorkoutSummariesSchemaAndAltitudeHelper {

    private const val MILLIS_PER_SECOND = 1000L

    const val CREATE_UNIQUE_EXTREMA_INDEX_SQL =
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_extrema_workout_sensor_extrema ON " +
            "${WorkoutSummaries.TABLE_EXTREMA_VALUES} (" +
            "${WorkoutSummaries.WORKOUT_ID}, ${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE})"

    /**
     * Upgrades `WorkoutSummaries.db` to v38 (`Rule 64`): deduplicates any legacy duplicate
     * `(workoutID, sensorType, extremumType)` rows retaining `MAX(_id)` and replaces
     * `idx_extrema_workout_sensor_extrema` with a `UNIQUE` index.
     */
    @JvmStatic
    fun migrateToV38(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "WHERE ${WorkoutSummaries.C_ID} NOT IN (" +
                "SELECT MAX(${WorkoutSummaries.C_ID}) FROM ${WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                "GROUP BY ${WorkoutSummaries.WORKOUT_ID}, " +
                "${WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummaries.EXTREMA_TYPE})"
        )
        db.execSQL("DROP INDEX IF EXISTS idx_extrema_workout_sensor_extrema")
        db.execSQL(CREATE_UNIQUE_EXTREMA_INDEX_SQL)
    }

    /**
     * Upgrades `WorkoutSummaries.db` to v39 (`Rule 64`, `REQ-DAT-053.7`, `ATT-10641`):
     * adds `powerOutlierState int DEFAULT 0` idempotently.
     */
    @JvmStatic
    fun migrateToV39(db: SQLiteDatabase) {
        SqliteSchemaUtils.addColumnIfNotExists(
            db,
            WorkoutSummaries.TABLE,
            WorkoutSummaries.POWER_OUTLIER_STATE,
            "int",
            "0"
        )
    }

    /**
     * Validates `column` strictly against the allowlisted summary filter columns (`REQ-STB-047.1`).
     */
    @JvmStatic
    fun requireAllowedStatsColumn(column: String?): String {
        if (column == WorkoutSummaries.EQUIPMENT_ID || column == WorkoutSummaries.SPORT_ID) {
            return column
        }
        throw IllegalArgumentException("Disallowed WorkoutSummaries stats filter column: $column")
    }

    /**
     * Case B piecewise-linear altitude drift correction (`REQ-STB-047.4`): anchors sample times
     * (`startMs + i * ENCODING_STEP_SIZE * 1000L`) to `[t0Ms, t1Ms]` when `TIME_START` parses to
     * `startMs > 0 && t1Ms >= startMs` (index-fraction fallback otherwise), then updates stream & extrema.
     */
    @JvmStatic
    fun applyCaseBAltitudeShift(
        db: SQLiteDatabase,
        manager: WorkoutSummariesDatabaseManager,
        workoutId: Long,
        stream: String?,
        offset: Double,
        t0Ms: Long,
        t1Ms: Long
    ) {
        if (stream.isNullOrEmpty() || !offset.isFinite()) return
        val alts = NumericalEncodingUtils.decodeDoubles(stream)
        val n = alts.size
        if (n == 0) return

        val startMs = queryWorkoutStartMs(db, workoutId)
        val effectiveStartMs = if (startMs != null && startMs > 0L && t1Ms >= startMs) startMs else null
        val stepMs = WorkoutSummaries.ENCODING_STEP_SIZE * MILLIS_PER_SECOND
        val windowDurationMs = (t1Ms - t0Ms).toDouble()
        val shiftedAlts = List(n) { i ->
            val fraction = computeDriftFraction(i, n, effectiveStartMs, stepMs, t0Ms, t1Ms, windowDurationMs)
            alts[i] + offset * fraction
        }
        persistShiftedStreamAndExtrema(db, manager, workoutId, shiftedAlts)
    }

    private fun computeDriftFraction(
        index: Int,
        totalCount: Int,
        startMs: Long?,
        stepMs: Long,
        t0Ms: Long,
        t1Ms: Long,
        windowDurationMs: Double
    ): Double {
        if (startMs == null) return if (totalCount > 1) index.toDouble() / (totalCount - 1).toDouble() else 1.0
        val sampleMs = startMs + index.toLong() * stepMs
        return when {
            sampleMs <= t0Ms -> 0.0
            sampleMs >= t1Ms -> 1.0
            else -> (sampleMs - t0Ms).toDouble() / windowDurationMs
        }
    }

    private fun persistShiftedStreamAndExtrema(
        db: SQLiteDatabase,
        manager: WorkoutSummariesDatabaseManager,
        workoutId: Long,
        shiftedAlts: List<Double>
    ) {
        val ascentDescent = StreamSummaryCalculator.computeAscentDescentRaw(shiftedAlts)
        val streamValues = ContentValues().apply {
            put(WorkoutSummaries.ALTITUDE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(shiftedAlts))
            put(WorkoutSummaries.ASCENDING, ascentDescent.ascending)
            put(WorkoutSummaries.DESCENDING, ascentDescent.descending)
        }
        db.update(WorkoutSummaries.TABLE, streamValues, "${WorkoutSummaries.C_ID}=?", arrayOf(workoutId.toString()))

        val finite = shiftedAlts.filter { it.isFinite() }
        if (finite.isNotEmpty()) {
            manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, finite.min(), null)
            manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, finite.max(), null)
            manager.updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, finite.average(), null)
        }
    }

    private fun queryWorkoutStartMs(db: SQLiteDatabase, workoutId: Long): Long? {
        val sql = "SELECT CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) " +
            "FROM ${WorkoutSummaries.TABLE} WHERE ${WorkoutSummaries.C_ID}=?"
        return db.rawQuery(sql, arrayOf(workoutId.toString())).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) * MILLIS_PER_SECOND else null
        }
    }
}
