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

import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import com.atrainingtracker.database.SqliteSchemaUtils

/**
 * Schema constants and idempotent DDL for the normalized `RaceResults` companion table
 * in `WorkoutSummaries.db` (DB Version 37, `REQ-DAT-051.1`, `REQ-REV-027.1`, `ATT-9025`, `ATT-10032`).
 *
 * Kept free of any `.ui.*` imports to uphold `ArchitectureConformanceContractTest` database
 * layering boundaries while keeping `WorkoutSummariesDatabaseManager` below its LoC ceiling.
 */
object RaceResultsSchema {
    const val TABLE: String = "RaceResults"

    const val C_ID: String = BaseColumns._ID
    const val WORKOUT_ID: String = "workout_id"
    const val B_SPORT: String = "bSport"
    const val SPORT_ID: String = "sportId"
    const val RACE_DATE: String = "race_date"
    const val EVENT_NAME: String = "event_name"
    const val DISTANCE_CATEGORY: String = "distance_category"
    const val OFFICIAL_DISTANCE_M: String = "official_distance_m"
    const val OFFICIAL_TIME_MS: String = "official_time_ms"
    const val PLACE_OVERALL: String = "place_overall"
    const val TOTAL_FINISHERS: String = "total_finishers"
    const val AGE_GROUP: String = "age_group"
    const val PLACE_AGE_GROUP: String = "place_age_group"
    const val TOTAL_AGE_GROUP_FINISHERS: String = "total_age_group_finishers"
    const val PLACE_GENDER: String = "place_gender"
    const val TOTAL_GENDER_FINISHERS: String = "total_gender_finishers"
    const val BIB_NUMBER: String = "bib_number"
    const val RESULTS_URL: String = "results_url"
    const val NOTES: String = "notes"
    const val SWIM_TIME_MS: String = "swim_time_ms"
    const val SWIM_DISTANCE_M: String = "swim_distance_m"
    const val T1_TIME_MS: String = "t1_time_ms"
    const val BIKE_TIME_MS: String = "bike_time_ms"
    const val BIKE_DISTANCE_M: String = "bike_distance_m"
    const val T2_TIME_MS: String = "t2_time_ms"
    const val RUN_TIME_MS: String = "run_time_ms"
    const val RUN_DISTANCE_M: String = "run_distance_m"

    const val INDEX_RACE_DATE: String = "idx_race_results_date"

    const val CREATE_TABLE_SQL: String =
        "CREATE TABLE IF NOT EXISTS $TABLE (" +
            "$C_ID INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "$WORKOUT_ID INTEGER UNIQUE, " +
            "$B_SPORT TEXT, " +
            "$SPORT_ID INTEGER, " +
            "$RACE_DATE DATETIME, " +
            "$EVENT_NAME TEXT, " +
            "$DISTANCE_CATEGORY TEXT, " +
            "$OFFICIAL_DISTANCE_M REAL, " +
            "$OFFICIAL_TIME_MS INTEGER, " +
            "$PLACE_OVERALL INTEGER, " +
            "$TOTAL_FINISHERS INTEGER, " +
            "$AGE_GROUP TEXT, " +
            "$PLACE_AGE_GROUP INTEGER, " +
            "$TOTAL_AGE_GROUP_FINISHERS INTEGER, " +
            "$PLACE_GENDER INTEGER, " +
            "$TOTAL_GENDER_FINISHERS INTEGER, " +
            "$BIB_NUMBER TEXT, " +
            "$RESULTS_URL TEXT, " +
            "$NOTES TEXT, " +
            "$SWIM_TIME_MS INTEGER, " +
            "$SWIM_DISTANCE_M REAL, " +
            "$T1_TIME_MS INTEGER, " +
            "$BIKE_TIME_MS INTEGER, " +
            "$BIKE_DISTANCE_M REAL, " +
            "$T2_TIME_MS INTEGER, " +
            "$RUN_TIME_MS INTEGER, " +
            "$RUN_DISTANCE_M REAL)"

    const val CREATE_INDEX_RACE_DATE_SQL: String =
        "CREATE INDEX IF NOT EXISTS $INDEX_RACE_DATE ON $TABLE ($RACE_DATE)"

    /**
     * Idempotent v36 -> v37 schema migration adding the 8 nullable triathlon split columns
     * symmetrically with [CREATE_TABLE_SQL] (`Rule 64`, `REQ-REV-027.1`, `ATT-10032`).
     */
    @JvmStatic
    fun migrateToV37(db: SQLiteDatabase) {
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, SWIM_TIME_MS, "INTEGER", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, SWIM_DISTANCE_M, "REAL", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, T1_TIME_MS, "INTEGER", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, BIKE_TIME_MS, "INTEGER", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, BIKE_DISTANCE_M, "REAL", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, T2_TIME_MS, "INTEGER", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, RUN_TIME_MS, "INTEGER", null)
        SqliteSchemaUtils.addColumnIfNotExistsLenient(db, TABLE, RUN_DISTANCE_M, "REAL", null)
    }
}
