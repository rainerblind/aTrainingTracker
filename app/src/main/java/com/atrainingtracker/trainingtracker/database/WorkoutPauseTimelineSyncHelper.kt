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
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseGeoSanitizer

/**
 * Shared SQLite helper synchronizing persisted `workout_pauses` distance and GPS coordinates
 * against a monotonic smoothed timeline (`REQ-FIL-095.1`, `REQ-FIL-019.3`, `REQ-DAT-055.1`).
 *
 * Resides in `database/` so both `ErtsFootPodOdometryHelper` and `repositories/WorkoutPauseStore`
 * share a single implementation without upward `database -> repositories` imports.
 */
object WorkoutPauseTimelineSyncHelper {

    /**
     * Synchronizes `workout_pauses` for [workoutId] on the caller's open [db] transaction.
     */
    @Suppress("LongParameterList")
    fun syncPausesWithSmoothedTimeline(
        db: SQLiteDatabase,
        workoutId: Long,
        sampleWallTsMs: LongArray,
        sampleDistM: DoubleArray,
        sampleLat: DoubleArray,
        sampleLon: DoubleArray
    ): Int {
        val n = sampleWallTsMs.size
        val validDb = workoutId > 0L && n > 0 && db.isOpen
        val aligned = sampleDistM.size == n && sampleLat.size == n && sampleLon.size == n
        if (!validDb || !aligned) return 0

        val pauseHeaders = queryPauseIdAndStartMs(db, workoutId)
        var updated = 0
        for ((pauseId, startTimeMs) in pauseHeaders) {
            val k = findLastIndexAtOrBefore(sampleWallTsMs, startTimeMs)
            val matchedDist = resolveMatchedDistanceM(sampleDistM, k) ?: continue
            val values = buildPauseSyncValues(matchedDist, sampleLat, sampleLon, k)
            updated += db.update(
                WorkoutPauseSchema.TABLE,
                values,
                "${WorkoutPauseSchema.C_ID} = ? AND ${WorkoutPauseSchema.WORKOUT_ID} = ?",
                arrayOf(pauseId.toString(), workoutId.toString())
            )
        }
        return updated
    }

    private fun queryPauseIdAndStartMs(db: SQLiteDatabase, workoutId: Long): List<Pair<Long, Long>> {
        val result = ArrayList<Pair<Long, Long>>()
        db.query(
            WorkoutPauseSchema.TABLE,
            arrayOf(WorkoutPauseSchema.C_ID, WorkoutPauseSchema.START_TIME_MS),
            "${WorkoutPauseSchema.WORKOUT_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            "${WorkoutPauseSchema.START_TIME_MS} ASC, ${WorkoutPauseSchema.C_ID} ASC"
        ).use { cursor ->
            val idIdx = cursor.getColumnIndex(WorkoutPauseSchema.C_ID)
            val startIdx = cursor.getColumnIndex(WorkoutPauseSchema.START_TIME_MS)
            while (cursor.moveToNext()) {
                val id = if (idIdx >= 0 && !cursor.isNull(idIdx)) cursor.getLong(idIdx) else 0L
                val startMs = if (startIdx >= 0 && !cursor.isNull(startIdx)) cursor.getLong(startIdx) else 0L
                result.add(id to startMs)
            }
        }
        return result
    }

    private fun resolveMatchedDistanceM(sampleDistM: DoubleArray, k: Int): Double? =
        if (k < 0) 0.0 else sampleDistM[k].takeIf { it.isFinite() }?.coerceAtLeast(0.0)

    private fun buildPauseSyncValues(
        matchedDist: Double,
        sampleLat: DoubleArray,
        sampleLon: DoubleArray,
        k: Int
    ): ContentValues = ContentValues().apply {
        put(WorkoutPauseSchema.DISTANCE_M, matchedDist)
        if (k >= 0 && WorkoutPauseGeoSanitizer.isValidCoordinate(sampleLat[k], sampleLon[k])) {
            put(WorkoutPauseSchema.LATITUDE, sampleLat[k])
            put(WorkoutPauseSchema.LONGITUDE, sampleLon[k])
        }
    }

    private fun findLastIndexAtOrBefore(sortedTsMs: LongArray, targetMs: Long): Int {
        var lo = 0
        var hi = sortedTsMs.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sortedTsMs[mid] <= targetMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
