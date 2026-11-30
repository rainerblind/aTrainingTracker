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

import android.provider.BaseColumns

/**
 * Schema constants and idempotent DDL for the normalized `workout_pauses` companion table
 * in `WorkoutSummaries.db` (DB Version 35, `REQ-WKO-042.1`, `ATT-9895`).
 *
 * Kept free of any `.ui.*` imports to uphold `ArchitectureConformanceContractTest` database
 * layering boundaries while keeping `WorkoutSummariesDatabaseManager` below its LoC ceiling.
 */
object WorkoutPauseSchema {
    const val TABLE: String = "workout_pauses"

    const val C_ID: String = BaseColumns._ID
    const val WORKOUT_ID: String = "workout_id"
    const val PAUSE_TYPE: String = "pause_type"
    const val START_TIME_MS: String = "start_time_ms"
    const val END_TIME_MS: String = "end_time_ms"
    const val DURATION_SEC: String = "duration_sec"
    const val LATITUDE: String = "latitude"
    const val LONGITUDE: String = "longitude"
    const val DISTANCE_M: String = "distance_m"

    const val INDEX_WORKOUT_START: String = "idx_workout_pauses_workout_start"

    const val CREATE_TABLE_SQL: String =
        "CREATE TABLE IF NOT EXISTS $TABLE (" +
            "$C_ID INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "$WORKOUT_ID INTEGER NOT NULL, " +
            "$PAUSE_TYPE TEXT NOT NULL DEFAULT 'UNKNOWN', " +
            "$START_TIME_MS INTEGER NOT NULL, " +
            "$END_TIME_MS INTEGER, " +
            "$DURATION_SEC INTEGER NOT NULL DEFAULT 0, " +
            "$LATITUDE REAL, " +
            "$LONGITUDE REAL, " +
            "$DISTANCE_M REAL)"

    const val CREATE_INDEX_WORKOUT_START_SQL: String =
        "CREATE INDEX IF NOT EXISTS $INDEX_WORKOUT_START ON $TABLE ($WORKOUT_ID, $START_TIME_MS)"
}
