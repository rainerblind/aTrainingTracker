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

import android.content.ContentValues
import android.database.Cursor
import android.util.Log
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/**
 * Encapsulated SQLite persistence delegate for the `RaceResults` companion table
 * (`REQ-DAT-051.2`, `ATT-9025`).
 *
 * Resides in `repositories/` (matching `WorkoutDeletionCoordinator` and `BatchMetadataLoader`)
 * so `WorkoutRepository` keeps zero public DB backdoor getters and `database/` retains zero
 * upward `.ui.*` imports (`ArchitectureConformanceContractTest`).
 */
internal class RaceResultsStore(
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager
) {
    fun getRaceResultForWorkout(workoutId: Long): RaceResult? {
        val db = summariesManagerProvider().database
        if (!db.isOpen) return null
        return try {
            db.query(
                RaceResultsSchema.TABLE,
                null,
                "${RaceResultsSchema.WORKOUT_ID} = ?",
                arrayOf(workoutId.toString()),
                null,
                null,
                null
            ).use { cursor ->
                if (cursor.moveToFirst()) readCursorRow(cursor) else null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying RaceResults for workoutId=$workoutId", e)
            null
        }
    }

    /**
     * Inserts or updates a [RaceResult] row and returns the persisted `_id`, or `-1L` on error
     * (`REQ-DAT-051.2`, `REQ-STB-043.2`). Updates existing standalone (`id > 0L`) rows in place when
     * linked to a workout and removes orphaned standalone rows on `workout_id` collisions.
     */
    fun upsertRaceResult(raceResult: RaceResult): Long {
        val db = summariesManagerProvider().database
        if (!db.isOpen) return -1L
        val cv = toContentValues(raceResult)
        val idWhere = "${RaceResultsSchema.C_ID} = ?"
        return try {
            db.inTransaction { txDb ->
                val linkedWorkoutId = raceResult.workoutId
                if (linkedWorkoutId != null) {
                    val existingId = txDb.query(
                        RaceResultsSchema.TABLE, arrayOf(RaceResultsSchema.C_ID),
                        "${RaceResultsSchema.WORKOUT_ID} = ?", arrayOf(linkedWorkoutId.toString()),
                        null, null, null
                    ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L }
                    when {
                        existingId > 0L -> {
                            txDb.update(RaceResultsSchema.TABLE, cv, idWhere, arrayOf(existingId.toString()))
                            if (raceResult.id > 0L && raceResult.id != existingId) {
                                txDb.delete(
                                    RaceResultsSchema.TABLE,
                                    "$idWhere AND ${RaceResultsSchema.WORKOUT_ID} IS NULL",
                                    arrayOf(raceResult.id.toString())
                                )
                            }
                            existingId
                        }
                        raceResult.id > 0L -> {
                            val updated = txDb.update(
                                RaceResultsSchema.TABLE, cv, idWhere, arrayOf(raceResult.id.toString())
                            )
                            if (updated > 0) raceResult.id else txDb.insertOrThrow(RaceResultsSchema.TABLE, null, cv)
                        }
                        else -> txDb.insertOrThrow(RaceResultsSchema.TABLE, null, cv)
                    }
                } else if (raceResult.id > 0L) {
                    val updated = txDb.update(
                        RaceResultsSchema.TABLE, cv, idWhere, arrayOf(raceResult.id.toString())
                    )
                    if (updated > 0) raceResult.id else txDb.insertOrThrow(RaceResultsSchema.TABLE, null, cv)
                } else {
                    txDb.insertOrThrow(RaceResultsSchema.TABLE, null, cv)
                }
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error upserting RaceResults for id=${raceResult.id}, workoutId=${raceResult.workoutId}", e)
            -1L
        }
    }

    fun deleteRaceResultForWorkout(workoutId: Long): Boolean {
        val db = summariesManagerProvider().database
        if (!db.isOpen) return false
        return try {
            db.delete(
                RaceResultsSchema.TABLE,
                "${RaceResultsSchema.WORKOUT_ID} = ?",
                arrayOf(workoutId.toString())
            ) > 0
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting RaceResults for workoutId=$workoutId", e)
            false
        }
    }

    /**
     * Deletes a [RaceResult] row by its primary key `_id` (used for standalone historical race
     * entries where `workout_id IS NULL`, `REQ-REV-026.3`, `ATT-9866`).
     */
    fun deleteRaceResultById(raceResultId: Long): Boolean {
        val db = if (raceResultId > 0L) summariesManagerProvider().database else null
        return if (db == null || !db.isOpen) {
            false
        } else {
            try {
                db.delete(
                    RaceResultsSchema.TABLE,
                    "${RaceResultsSchema.C_ID} = ?",
                    arrayOf(raceResultId.toString())
                ) > 0
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting RaceResults for id=$raceResultId", e)
                false
            }
        }
    }

    fun getAllRaceResults(): List<RaceResult> {
        val db = summariesManagerProvider().database
        if (!db.isOpen) return emptyList()
        val results = ArrayList<RaceResult>()
        try {
            db.query(
                RaceResultsSchema.TABLE,
                null,
                null,
                null,
                null,
                null,
                "${RaceResultsSchema.RACE_DATE} DESC, ${RaceResultsSchema.C_ID} DESC"
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    results.add(readCursorRow(cursor))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying all RaceResults", e)
        }
        return results
    }

    private fun toContentValues(raceResult: RaceResult): ContentValues = ContentValues().apply {
        val splits = raceResult.triathlonSplits
        putNullableLong(RaceResultsSchema.WORKOUT_ID, raceResult.workoutId)
        putNullableString(RaceResultsSchema.B_SPORT, raceResult.bSport)
        putNullableLong(RaceResultsSchema.SPORT_ID, raceResult.sportId)
        putNullableString(RaceResultsSchema.RACE_DATE, raceResult.raceDate)
        putNullableString(RaceResultsSchema.EVENT_NAME, raceResult.eventName)
        putNullableString(RaceResultsSchema.DISTANCE_CATEGORY, raceResult.distanceCategory)
        putNullableDouble(RaceResultsSchema.OFFICIAL_DISTANCE_M, raceResult.officialDistanceM)
        putNullableLong(RaceResultsSchema.OFFICIAL_TIME_MS, raceResult.officialTimeMs)
        putNullableInt(RaceResultsSchema.PLACE_OVERALL, raceResult.placeOverall)
        putNullableInt(RaceResultsSchema.TOTAL_FINISHERS, raceResult.totalFinishers)
        putNullableString(RaceResultsSchema.AGE_GROUP, raceResult.ageGroup)
        putNullableInt(RaceResultsSchema.PLACE_AGE_GROUP, raceResult.placeAgeGroup)
        putNullableInt(RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS, raceResult.totalAgeGroupFinishers)
        putNullableInt(RaceResultsSchema.PLACE_GENDER, raceResult.placeGender)
        putNullableInt(RaceResultsSchema.TOTAL_GENDER_FINISHERS, raceResult.totalGenderFinishers)
        putNullableString(RaceResultsSchema.BIB_NUMBER, raceResult.bibNumber)
        putNullableString(RaceResultsSchema.RESULTS_URL, raceResult.resultsUrl)
        putNullableString(RaceResultsSchema.NOTES, raceResult.notes)
        putNullableLong(RaceResultsSchema.SWIM_TIME_MS, splits?.swimTimeMs)
        putNullableDouble(RaceResultsSchema.SWIM_DISTANCE_M, splits?.swimDistanceM)
        putNullableLong(RaceResultsSchema.T1_TIME_MS, splits?.t1TimeMs)
        putNullableLong(RaceResultsSchema.BIKE_TIME_MS, splits?.bikeTimeMs)
        putNullableDouble(RaceResultsSchema.BIKE_DISTANCE_M, splits?.bikeDistanceM)
        putNullableLong(RaceResultsSchema.T2_TIME_MS, splits?.t2TimeMs)
        putNullableLong(RaceResultsSchema.RUN_TIME_MS, splits?.runTimeMs)
        putNullableDouble(RaceResultsSchema.RUN_DISTANCE_M, splits?.runDistanceM)
    }

    private fun readCursorRow(cursor: Cursor): RaceResult {
        val splits = TriathlonSplits(
            swimTimeMs = getNullableLong(cursor, RaceResultsSchema.SWIM_TIME_MS),
            swimDistanceM = getNullableDouble(cursor, RaceResultsSchema.SWIM_DISTANCE_M),
            t1TimeMs = getNullableLong(cursor, RaceResultsSchema.T1_TIME_MS),
            bikeTimeMs = getNullableLong(cursor, RaceResultsSchema.BIKE_TIME_MS),
            bikeDistanceM = getNullableDouble(cursor, RaceResultsSchema.BIKE_DISTANCE_M),
            t2TimeMs = getNullableLong(cursor, RaceResultsSchema.T2_TIME_MS),
            runTimeMs = getNullableLong(cursor, RaceResultsSchema.RUN_TIME_MS),
            runDistanceM = getNullableDouble(cursor, RaceResultsSchema.RUN_DISTANCE_M)
        ).takeIf { it.hasAnySplit() }

        return RaceResult(
            id = getNullableLong(cursor, RaceResultsSchema.C_ID) ?: -1L,
            workoutId = getNullableLong(cursor, RaceResultsSchema.WORKOUT_ID),
            bSport = getNullableString(cursor, RaceResultsSchema.B_SPORT),
            sportId = getNullableLong(cursor, RaceResultsSchema.SPORT_ID),
            raceDate = getNullableString(cursor, RaceResultsSchema.RACE_DATE),
            eventName = getNullableString(cursor, RaceResultsSchema.EVENT_NAME),
            distanceCategory = getNullableString(cursor, RaceResultsSchema.DISTANCE_CATEGORY),
            officialDistanceM = getNullableDouble(cursor, RaceResultsSchema.OFFICIAL_DISTANCE_M),
            officialTimeMs = getNullableLong(cursor, RaceResultsSchema.OFFICIAL_TIME_MS),
            placeOverall = getNullableInt(cursor, RaceResultsSchema.PLACE_OVERALL),
            totalFinishers = getNullableInt(cursor, RaceResultsSchema.TOTAL_FINISHERS),
            ageGroup = getNullableString(cursor, RaceResultsSchema.AGE_GROUP),
            placeAgeGroup = getNullableInt(cursor, RaceResultsSchema.PLACE_AGE_GROUP),
            totalAgeGroupFinishers = getNullableInt(cursor, RaceResultsSchema.TOTAL_AGE_GROUP_FINISHERS),
            placeGender = getNullableInt(cursor, RaceResultsSchema.PLACE_GENDER),
            totalGenderFinishers = getNullableInt(cursor, RaceResultsSchema.TOTAL_GENDER_FINISHERS),
            bibNumber = getNullableString(cursor, RaceResultsSchema.BIB_NUMBER),
            resultsUrl = getNullableString(cursor, RaceResultsSchema.RESULTS_URL),
            notes = getNullableString(cursor, RaceResultsSchema.NOTES),
            triathlonSplits = splits
        )
    }

    private fun ContentValues.putNullableLong(key: String, value: Long?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun ContentValues.putNullableInt(key: String, value: Int?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun ContentValues.putNullableDouble(key: String, value: Double?) {
        if (value != null && value.isFinite()) put(key, value) else putNull(key)
    }

    private fun ContentValues.putNullableString(key: String, value: String?) {
        if (value != null) put(key, value) else putNull(key)
    }

    private fun getNullableLong(cursor: Cursor, column: String): Long? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
    }

    private fun getNullableInt(cursor: Cursor, column: String): Int? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else null
    }

    private fun getNullableDouble(cursor: Cursor, column: String): Double? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getDouble(idx) else null
    }

    private fun getNullableString(cursor: Cursor, column: String): String? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
    }

    companion object {
        private const val TAG = "RaceResultsStore"
    }
}
