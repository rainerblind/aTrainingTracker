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
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.database.inTransaction
import java.util.Locale

/**
 * Persistence-layer helper encapsulating linked and standalone `RaceResults` row copying &
 * natural-key deduplication during incremental `.attbackup` merges
 * (`REQ-DAT-051.3`, `REQ-REV-026.3`, `REQ-ARC-013.2`).
 */
object StandaloneRaceImportStore {
    private const val TAG = "StandaloneRaceImport"
    private const val ISO_DATE_PREFIX_LENGTH = 10
    private const val COL_EVENT_NAME = 0
    private const val COL_RACE_DATE = 1
    private const val COL_B_SPORT = 2
    private const val COL_DISTANCE_CATEGORY = 3
    private const val COL_OFFICIAL_DISTANCE_M = 4
    private const val COL_OFFICIAL_TIME_MS = 5

    internal val ALLOWED_RACE_RESULTS_COLUMNS = setOf(
        RaceResultsSchema.WORKOUT_ID,
        RaceResultsSchema.B_SPORT,
        RaceResultsSchema.SPORT_ID,
        RaceResultsSchema.RACE_DATE,
        RaceResultsSchema.EVENT_NAME,
        RaceResultsSchema.DISTANCE_CATEGORY,
        RaceResultsSchema.OFFICIAL_DISTANCE_M,
        RaceResultsSchema.OFFICIAL_TIME_MS,
        RaceResultsSchema.PLACE_OVERALL,
        RaceResultsSchema.TOTAL_FINISHERS,
        RaceResultsSchema.AGE_GROUP,
        RaceResultsSchema.PLACE_AGE_GROUP,
        RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS,
        RaceResultsSchema.PLACE_GENDER,
        RaceResultsSchema.TOTAL_GENDER_FINISHERS,
        RaceResultsSchema.BIB_NUMBER,
        RaceResultsSchema.RESULTS_URL,
        RaceResultsSchema.NOTES,
        RaceResultsSchema.SWIM_TIME_MS,
        RaceResultsSchema.SWIM_DISTANCE_M,
        RaceResultsSchema.T1_TIME_MS,
        RaceResultsSchema.BIKE_TIME_MS,
        RaceResultsSchema.BIKE_DISTANCE_M,
        RaceResultsSchema.T2_TIME_MS,
        RaceResultsSchema.RUN_TIME_MS,
        RaceResultsSchema.RUN_DISTANCE_M
    )

    internal fun copyLinkedRaceResultRow(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        oldId: Long,
        newId: Long,
        sportTypeMapping: Map<Long, Long>
    ) {
        require(newId > 0) { "Valid newWorkoutId (> 0) required: $newId" }
        if (!hasRaceResultsTable(srcDb)) return

        srcDb.query(
            RaceResultsSchema.TABLE,
            null,
            "${RaceResultsSchema.WORKOUT_ID} = ?",
            arrayOf(oldId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val values = buildRaceResultContentValues(
                    cursor = cursor,
                    workoutIdOverride = newId,
                    sportTypeMapping = sportTypeMapping
                )
                targetDb.insertOrThrow(RaceResultsSchema.TABLE, null, values)
            }
        }
    }

    /**
     * Imports standalone `RaceResults` rows (`workout_id IS NULL`) inside a transaction with
     * natural-key deduplication so repeated incremental `.attbackup` merges create 0 duplicates.
     */
    internal fun importStandaloneRowsTransactional(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        sportTypeMapping: Map<Long, Long>
    ): Int = try {
        targetDb.inTransaction {
            val count = copyStandaloneRaceResultRows(srcDb, targetDb, sportTypeMapping)
            if (count > 0) {
                Log.i(TAG, "Imported $count standalone historical RaceResults row(s).")
            }
            count
        }
    } catch (e: SQLiteException) {
        Log.e(TAG, "SQLite failure importing standalone RaceResults rows", e)
        0
    } catch (e: IllegalArgumentException) {
        Log.e(TAG, "Invalid argument importing standalone RaceResults rows", e)
        0
    }

    internal fun copyStandaloneRaceResultRows(
        srcDb: SQLiteDatabase,
        targetDb: SQLiteDatabase,
        sportTypeMapping: Map<Long, Long>
    ): Int = if (hasRaceResultsTable(srcDb) && hasRaceResultsTable(targetDb)) {
        val existingKeys = collectExistingStandaloneRaceKeys(targetDb)
        srcDb.query(
            RaceResultsSchema.TABLE,
            null,
            "${RaceResultsSchema.WORKOUT_ID} IS NULL",
            null,
            null,
            null,
            "${RaceResultsSchema.C_ID} ASC"
        ).use { cursor ->
            insertStandaloneRowsFromCursor(cursor, targetDb, sportTypeMapping, existingKeys)
        }
    } else {
        0
    }

    private fun insertStandaloneRowsFromCursor(
        cursor: Cursor,
        targetDb: SQLiteDatabase,
        sportTypeMapping: Map<Long, Long>,
        existingKeys: MutableSet<String>
    ): Int {
        var inserted = 0
        while (cursor.moveToNext()) {
            val values = buildRaceResultContentValues(
                cursor = cursor,
                workoutIdOverride = null,
                sportTypeMapping = sportTypeMapping
            )
            if (existingKeys.add(standaloneRaceNaturalKey(values))) {
                targetDb.insertOrThrow(RaceResultsSchema.TABLE, null, values)
                inserted++
            }
        }
        return inserted
    }

    private fun hasRaceResultsTable(db: SQLiteDatabase): Boolean = db.rawQuery(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
        arrayOf(RaceResultsSchema.TABLE)
    ).use { it.moveToFirst() }

    private fun buildRaceResultContentValues(
        cursor: Cursor,
        workoutIdOverride: Long?,
        sportTypeMapping: Map<Long, Long>
    ): ContentValues {
        val values = ContentValues()
        if (workoutIdOverride != null) {
            values.put(RaceResultsSchema.WORKOUT_ID, workoutIdOverride)
        } else {
            values.putNull(RaceResultsSchema.WORKOUT_ID)
        }
        for (i in 0 until cursor.columnCount) {
            val name = cursor.getColumnName(i)
            when {
                name == RaceResultsSchema.C_ID || name == RaceResultsSchema.WORKOUT_ID -> Unit
                !ALLOWED_RACE_RESULTS_COLUMNS.contains(name) -> {
                    Log.w(TAG, "Discarding unrecognized column '$name' in '${RaceResultsSchema.TABLE}'.")
                }
                else -> copyColumnValue(cursor, i, name, sportTypeMapping, values)
            }
        }
        return values
    }

    private fun copyColumnValue(
        cursor: Cursor,
        columnIndex: Int,
        name: String,
        sportTypeMapping: Map<Long, Long>,
        values: ContentValues
    ) {
        if (name == RaceResultsSchema.SPORT_ID) {
            if (cursor.getType(columnIndex) == Cursor.FIELD_TYPE_NULL) {
                values.putNull(name)
            } else {
                val srcSportId = cursor.getLong(columnIndex)
                values.put(name, sportTypeMapping[srcSportId] ?: srcSportId)
            }
            return
        }
        when (cursor.getType(columnIndex)) {
            Cursor.FIELD_TYPE_INTEGER -> values.put(name, cursor.getLong(columnIndex))
            Cursor.FIELD_TYPE_FLOAT -> values.put(name, cursor.getDouble(columnIndex))
            Cursor.FIELD_TYPE_STRING -> values.put(name, cursor.getString(columnIndex))
            Cursor.FIELD_TYPE_BLOB -> values.put(name, cursor.getBlob(columnIndex))
            Cursor.FIELD_TYPE_NULL -> values.putNull(name)
        }
    }

    private fun collectExistingStandaloneRaceKeys(targetDb: SQLiteDatabase): MutableSet<String> {
        val keys = HashSet<String>()
        targetDb.query(
            RaceResultsSchema.TABLE,
            arrayOf(
                RaceResultsSchema.EVENT_NAME,
                RaceResultsSchema.RACE_DATE,
                RaceResultsSchema.B_SPORT,
                RaceResultsSchema.DISTANCE_CATEGORY,
                RaceResultsSchema.OFFICIAL_DISTANCE_M,
                RaceResultsSchema.OFFICIAL_TIME_MS
            ),
            "${RaceResultsSchema.WORKOUT_ID} IS NULL",
            null,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                keys.add(
                    buildStandaloneNaturalKey(
                        eventName = cursor.stringOrNull(COL_EVENT_NAME),
                        raceDate = cursor.stringOrNull(COL_RACE_DATE),
                        bSport = cursor.stringOrNull(COL_B_SPORT),
                        distanceCategory = cursor.stringOrNull(COL_DISTANCE_CATEGORY),
                        officialDistanceM = cursor.doubleOrNull(COL_OFFICIAL_DISTANCE_M),
                        officialTimeMs = cursor.longOrNull(COL_OFFICIAL_TIME_MS)
                    )
                )
            }
        }
        return keys
    }

    private fun Cursor.stringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)
    private fun Cursor.doubleOrNull(index: Int): Double? = if (isNull(index)) null else getDouble(index)
    private fun Cursor.longOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index)

    private fun standaloneRaceNaturalKey(values: ContentValues): String = buildStandaloneNaturalKey(
        eventName = values.getAsString(RaceResultsSchema.EVENT_NAME),
        raceDate = values.getAsString(RaceResultsSchema.RACE_DATE),
        bSport = values.getAsString(RaceResultsSchema.B_SPORT),
        distanceCategory = values.getAsString(RaceResultsSchema.DISTANCE_CATEGORY),
        officialDistanceM = values.getAsDouble(RaceResultsSchema.OFFICIAL_DISTANCE_M),
        officialTimeMs = values.getAsLong(RaceResultsSchema.OFFICIAL_TIME_MS)
    )

    private fun buildStandaloneNaturalKey(
        eventName: String?,
        raceDate: String?,
        bSport: String?,
        distanceCategory: String?,
        officialDistanceM: Double?,
        officialTimeMs: Long?
    ): String {
        val normEvent = eventName?.trim()?.lowercase(Locale.US).orEmpty()
        val normDate = raceDate?.trim()?.let { raw ->
            if (raw.length >= ISO_DATE_PREFIX_LENGTH) raw.substring(0, ISO_DATE_PREFIX_LENGTH) else raw
        }.orEmpty()
        val normSport = bSport?.trim()?.uppercase(Locale.US).orEmpty()
        val normCategory = distanceCategory?.trim()?.uppercase(Locale.US).orEmpty()
        val normDistance = officialDistanceM?.takeIf { it.isFinite() && it > 0.0 }?.let {
            String.format(Locale.US, "%.1f", it)
        }.orEmpty()
        val normTime = officialTimeMs?.takeIf { it > 0L }?.toString().orEmpty()
        return "$normEvent|$normDate|$normSport|$normCategory|$normDistance|$normTime"
    }
}
