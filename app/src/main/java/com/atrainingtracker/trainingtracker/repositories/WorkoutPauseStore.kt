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
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.database.WorkoutPauseSchema
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseGeoSanitizer
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType

/**
 * Encapsulated SQLite persistence delegate for the `workout_pauses` companion table
 * (`REQ-WKO-042.1`, `ATT-9895`).
 *
 * Keeps all SQLite queries, table/column identifiers, and cursors strictly private to the
 * repository layer (`docs/coding_standards.md` §2.5).
 */
@Suppress("TooManyFunctions")
internal class WorkoutPauseStore(
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager
) {
    fun insertOpenPause(
        workoutId: Long,
        pauseType: WorkoutPauseType,
        startTimeMs: Long,
        latitude: Double?,
        longitude: Double?,
        distanceM: Double?
    ): Long = withOpenDb(defaultValue = -1L, opName = "inserting open pause for workoutId=$workoutId") { db ->
        if (workoutId <= 0L) {
            -1L
        } else {
            val (safeLat, safeLng) = WorkoutPauseGeoSanitizer.sanitizeOrNull(latitude, longitude)
            val cv = ContentValues().apply {
                put(WorkoutPauseSchema.WORKOUT_ID, workoutId)
                put(WorkoutPauseSchema.PAUSE_TYPE, pauseType.name)
                put(WorkoutPauseSchema.START_TIME_MS, startTimeMs)
                putNull(WorkoutPauseSchema.END_TIME_MS)
                put(WorkoutPauseSchema.DURATION_SEC, 0L)
                putNullableDouble(WorkoutPauseSchema.LATITUDE, safeLat)
                putNullableDouble(WorkoutPauseSchema.LONGITUDE, safeLng)
                putNullableDouble(WorkoutPauseSchema.DISTANCE_M, distanceM?.takeIf { it.isFinite() && it >= 0.0 })
            }
            db.insert(WorkoutPauseSchema.TABLE, null, cv)
        }
    }

    fun updateOpenPauseType(pauseId: Long, pauseType: WorkoutPauseType): Boolean =
        withOpenDb(defaultValue = false, opName = "updating open pause type for pauseId=$pauseId") { db ->
            if (pauseId <= 0L) {
                false
            } else {
                val cv = ContentValues().apply {
                    put(WorkoutPauseSchema.PAUSE_TYPE, pauseType.name)
                }
                db.update(
                    WorkoutPauseSchema.TABLE,
                    cv,
                    "${WorkoutPauseSchema.C_ID} = ? AND ${WorkoutPauseSchema.END_TIME_MS} IS NULL",
                    arrayOf(pauseId.toString())
                ) > 0
            }
        }

    /**
     * Closes an open pause row, computing `DURATION_SEC` strictly from the persisted
     * `START_TIME_MS` column (guarded `>= 0`) rather than trusting caller-supplied [startTimeMs]
     * (`REQ-STB-042.4`).
     */
    fun closePause(
        pauseId: Long,
        @Suppress("UNUSED_PARAMETER") startTimeMs: Long,
        endTimeMs: Long
    ): Boolean = closePause(pauseId, endTimeMs)

    /**
     * Closes an open pause row, computing `DURATION_SEC` strictly from the persisted
     * `START_TIME_MS` column (guarded `>= 0`) (`REQ-STB-042.4`).
     */
    fun closePause(pauseId: Long, endTimeMs: Long): Boolean =
        withOpenDb(defaultValue = false, opName = "closing pauseId=$pauseId") { db ->
            if (pauseId <= 0L) {
                false
            } else {
                db.inTransaction {
                    val persistedStartMs = queryOpenPauseStartMs(db, pauseId) ?: return@inTransaction false
                    val safeStartMs = persistedStartMs.coerceAtLeast(0L)
                    val clampedEndMs = maxOf(endTimeMs, safeStartMs)
                    val durationSec = ((clampedEndMs - safeStartMs) / MILLIS_PER_SECOND).coerceAtLeast(1L)
                    val cv = ContentValues().apply {
                        put(WorkoutPauseSchema.END_TIME_MS, clampedEndMs)
                        put(WorkoutPauseSchema.DURATION_SEC, durationSec)
                    }
                    db.update(
                        WorkoutPauseSchema.TABLE,
                        cv,
                        "${WorkoutPauseSchema.C_ID} = ? AND ${WorkoutPauseSchema.END_TIME_MS} IS NULL",
                        arrayOf(pauseId.toString())
                    ) > 0
                }
            }
        }

    private fun queryOpenPauseStartMs(db: SQLiteDatabase, pauseId: Long): Long? {
        db.query(
            WorkoutPauseSchema.TABLE,
            arrayOf(WorkoutPauseSchema.START_TIME_MS),
            "${WorkoutPauseSchema.C_ID} = ? AND ${WorkoutPauseSchema.END_TIME_MS} IS NULL",
            arrayOf(pauseId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0)) return null
            return cursor.getLong(0)
        }
    }

    fun closeOpenPausesForWorkout(workoutId: Long, endTimeMs: Long): Int =
        withOpenDb(defaultValue = 0, opName = "closing open pauses for workoutId=$workoutId") { db ->
            if (workoutId <= 0L) {
                0
            } else {
                db.inTransaction { closeOpenPauseRows(db, queryOpenPauses(db, workoutId), endTimeMs) }
            }
        }

    fun closeOpenPausesForUnfinishedWorkouts(endTimeMs: Long): Int =
        withOpenDb(defaultValue = 0, opName = "closing open pauses for unfinished workouts") { db ->
            db.inTransaction { closeOpenPauseRows(db, queryOpenPausesForUnfinishedWorkouts(db), endTimeMs) }
        }

    private fun closeOpenPauseRows(db: SQLiteDatabase, openRows: List<WorkoutPause>, endTimeMs: Long): Int {
        var closedCount = 0
        for (row in openRows) {
            val safeStart = row.startTimeMs.coerceAtLeast(0L)
            val clampedEnd = maxOf(endTimeMs, safeStart)
            val durationSec = ((clampedEnd - safeStart) / MILLIS_PER_SECOND).coerceAtLeast(1L)
            val cv = ContentValues().apply {
                put(WorkoutPauseSchema.END_TIME_MS, clampedEnd)
                put(WorkoutPauseSchema.DURATION_SEC, durationSec)
            }
            val where = "${WorkoutPauseSchema.C_ID} = ?"
            closedCount += db.update(WorkoutPauseSchema.TABLE, cv, where, arrayOf(row.id.toString()))
        }
        return closedCount
    }

    fun findOpenPause(workoutId: Long): WorkoutPause? =
        withOpenDb(defaultValue = null, opName = "finding open pause for workoutId=$workoutId") { db ->
            if (workoutId <= 0L) null else queryOpenPauses(db, workoutId).lastOrNull()
        }

    fun getClosedPausesForWorkout(workoutId: Long): List<WorkoutPause> =
        withOpenDb(defaultValue = emptyList(), opName = "querying pauses for workoutId=$workoutId") { db ->
            if (workoutId <= 0L) {
                emptyList()
            } else {
                val results = ArrayList<WorkoutPause>()
                db.query(
                    WorkoutPauseSchema.TABLE,
                    null,
                    "${WorkoutPauseSchema.WORKOUT_ID} = ? AND ${WorkoutPauseSchema.END_TIME_MS} IS NOT NULL",
                    arrayOf(workoutId.toString()),
                    null,
                    null,
                    "${WorkoutPauseSchema.START_TIME_MS} ASC, ${WorkoutPauseSchema.C_ID} ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        results.add(readCursorRow(cursor))
                    }
                }
                results
            }
        }

    /**
     * Prunes pauses completely outside `[retainedStartMs, retainedEndMs]`, clamps overlapping
     * pauses (dropping `< 1 s` stubs), and shifts retained non-null `distance_m` by
     * `-[distanceShiftM]` (clamped `>= 0.0`) to stay aligned with `pruneAndShiftSamples()`
     * (`REQ-WKO-042.1`).
     */
    fun pruneOrClampPausesToWindow(
        workoutId: Long,
        retainedStartMs: Long,
        retainedEndMs: Long,
        distanceShiftM: Double = 0.0
    ): Int = withOpenDb(defaultValue = 0, opName = "pruning/clamping pauses for workoutId=$workoutId") { db ->
        if (workoutId <= 0L || retainedEndMs <= retainedStartMs) {
            0
        } else {
            val safeShiftM = distanceShiftM.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            db.inTransaction {
                queryAllPauses(db, workoutId).sumOf { pause ->
                    pruneOrClampSinglePause(db, pause, retainedStartMs, retainedEndMs, safeShiftM)
                }
            }
        }
    }

    private fun pruneOrClampSinglePause(
        db: SQLiteDatabase,
        pause: WorkoutPause,
        retainedStartMs: Long,
        retainedEndMs: Long,
        safeShiftM: Double
    ): Int {
        val effectiveEndMs = pause.endTimeMs ?: retainedEndMs
        val outsideWindow = effectiveEndMs <= retainedStartMs || pause.startTimeMs >= retainedEndMs
        val clampedStart = maxOf(pause.startTimeMs, retainedStartMs)
        val clampedEnd = minOf(effectiveEndMs, retainedEndMs)
        val newDurationSec = (clampedEnd - clampedStart) / MILLIS_PER_SECOND
        return if (outsideWindow || newDurationSec < 1L) {
            db.delete(
                WorkoutPauseSchema.TABLE,
                "${WorkoutPauseSchema.C_ID} = ?",
                arrayOf(pause.id.toString())
            )
        } else {
            val shiftedDist = pause.distanceM?.let { (it - safeShiftM).coerceAtLeast(0.0) }
            val cv = ContentValues().apply {
                put(WorkoutPauseSchema.START_TIME_MS, clampedStart)
                put(WorkoutPauseSchema.END_TIME_MS, clampedEnd)
                put(WorkoutPauseSchema.DURATION_SEC, newDurationSec)
                putNullableDouble(WorkoutPauseSchema.DISTANCE_M, shiftedDist)
            }
            db.update(
                WorkoutPauseSchema.TABLE,
                cv,
                "${WorkoutPauseSchema.C_ID} = ?",
                arrayOf(pause.id.toString())
            )
        }
    }

    private inline fun <T> withOpenDb(
        defaultValue: T,
        opName: String,
        block: (SQLiteDatabase) -> T
    ): T {
        val db = getOpenDbOrNull()
        return if (db == null) {
            defaultValue
        } else {
            try {
                block(db)
            } catch (e: SQLiteException) {
                safeLogError("SQLite error $opName", e)
                defaultValue
            } catch (e: IllegalStateException) {
                safeLogError("Database state error $opName", e)
                defaultValue
            }
        }
    }

    private fun queryOpenPauses(db: SQLiteDatabase, workoutId: Long): List<WorkoutPause> {
        val rows = ArrayList<WorkoutPause>()
        db.query(
            WorkoutPauseSchema.TABLE,
            null,
            "${WorkoutPauseSchema.WORKOUT_ID} = ? AND ${WorkoutPauseSchema.END_TIME_MS} IS NULL",
            arrayOf(workoutId.toString()),
            null,
            null,
            "${WorkoutPauseSchema.START_TIME_MS} ASC, ${WorkoutPauseSchema.C_ID} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(readCursorRow(cursor))
            }
        }
        return rows
    }

    /** Synchronizes `workout_pauses` for [workoutId] on caller's open [db] tx (`REQ-FIL-095.1`, `REQ-FIL-019.3`). */
    @Suppress("LongParameterList")
    internal fun syncPausesWithSmoothedTimeline(
        db: SQLiteDatabase, workoutId: Long, sampleWallTsMs: LongArray,
        sampleDistM: DoubleArray, sampleLat: DoubleArray, sampleLon: DoubleArray
    ): Int {
        val n = sampleWallTsMs.size
        val validDb = workoutId > 0L && n > 0 && db.isOpen
        val aligned = sampleDistM.size == n && sampleLat.size == n && sampleLon.size == n
        if (!validDb || !aligned) return 0
        var updated = 0
        for (pause in queryAllPauses(db, workoutId)) {
            val k = findLastIndexAtOrBefore(sampleWallTsMs, pause.startTimeMs)
            val matchedDist = resolveMatchedDistanceM(sampleDistM, k) ?: continue
            val values = buildPauseSyncValues(matchedDist, sampleLat, sampleLon, k)
            updated += db.update(
                WorkoutPauseSchema.TABLE, values,
                "${WorkoutPauseSchema.C_ID} = ? AND ${WorkoutPauseSchema.WORKOUT_ID} = ?",
                arrayOf(pause.id.toString(), workoutId.toString())
            )
        }
        return updated
    }

    private fun resolveMatchedDistanceM(sampleDistM: DoubleArray, k: Int): Double? =
        if (k < 0) 0.0 else sampleDistM[k].takeIf { it.isFinite() }?.coerceAtLeast(0.0)

    private fun buildPauseSyncValues(
        matchedDist: Double, sampleLat: DoubleArray, sampleLon: DoubleArray, k: Int
    ): ContentValues = ContentValues().apply {
        put(WorkoutPauseSchema.DISTANCE_M, matchedDist)
        if (k >= 0 && WorkoutPauseGeoSanitizer.isValidCoordinate(sampleLat[k], sampleLon[k])) {
            put(WorkoutPauseSchema.LATITUDE, sampleLat[k]); put(WorkoutPauseSchema.LONGITUDE, sampleLon[k])
        }
    }

    private fun findLastIndexAtOrBefore(sortedTsMs: LongArray, targetMs: Long): Int {
        var lo = 0; var hi = sortedTsMs.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sortedTsMs[mid] <= targetMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    private fun queryOpenPausesForUnfinishedWorkouts(db: SQLiteDatabase): List<WorkoutPause> {
        val rows = ArrayList<WorkoutPause>()
        val summaries = WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE
        val cid = WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID
        val fin = WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED
        val where = "${WorkoutPauseSchema.END_TIME_MS} IS NULL AND ${WorkoutPauseSchema.WORKOUT_ID} IN " +
            "(SELECT $cid FROM $summaries WHERE $fin IS NULL OR $fin = 0)"
        val orderBy = "${WorkoutPauseSchema.START_TIME_MS} ASC"
        db.query(WorkoutPauseSchema.TABLE, null, where, null, null, null, orderBy).use { c ->
            while (c.moveToNext()) rows.add(readCursorRow(c))
        }
        return rows
    }

    private fun queryAllPauses(db: SQLiteDatabase, workoutId: Long): List<WorkoutPause> {
        val rows = ArrayList<WorkoutPause>()
        db.query(
            WorkoutPauseSchema.TABLE,
            null,
            "${WorkoutPauseSchema.WORKOUT_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            "${WorkoutPauseSchema.START_TIME_MS} ASC, ${WorkoutPauseSchema.C_ID} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(readCursorRow(cursor))
            }
        }
        return rows
    }

    private fun readCursorRow(cursor: Cursor): WorkoutPause {
        val rawLat = getNullableDouble(cursor, WorkoutPauseSchema.LATITUDE)
        val rawLng = getNullableDouble(cursor, WorkoutPauseSchema.LONGITUDE)
        val (safeLat, safeLng) = WorkoutPauseGeoSanitizer.sanitizeOrNull(rawLat, rawLng)
        return WorkoutPause(
            id = getNullableLong(cursor, WorkoutPauseSchema.C_ID) ?: 0L,
            workoutId = getNullableLong(cursor, WorkoutPauseSchema.WORKOUT_ID) ?: -1L,
            pauseType = WorkoutPauseType.fromStoredValue(getNullableString(cursor, WorkoutPauseSchema.PAUSE_TYPE)),
            startTimeMs = getNullableLong(cursor, WorkoutPauseSchema.START_TIME_MS) ?: 0L,
            endTimeMs = getNullableLong(cursor, WorkoutPauseSchema.END_TIME_MS),
            durationSec = getNullableLong(cursor, WorkoutPauseSchema.DURATION_SEC)?.coerceAtLeast(0L) ?: 0L,
            latitude = safeLat,
            longitude = safeLng,
            distanceM = getNullableDouble(cursor, WorkoutPauseSchema.DISTANCE_M)?.takeIf { it.isFinite() && it >= 0.0 },
            source = WorkoutPauseSource.EXPLICIT
        )
    }

    private fun getOpenDbOrNull(): SQLiteDatabase? {
        val db = runCatching { summariesManagerProvider().database }.getOrNull()
        return if (db != null && db.isOpen) db else null
    }

    private fun ContentValues.putNullableDouble(key: String, value: Double?) {
        if (value != null && value.isFinite()) put(key, value) else putNull(key)
    }

    private fun getNullableLong(cursor: Cursor, column: String): Long? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
    }

    private fun getNullableDouble(cursor: Cursor, column: String): Double? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getDouble(idx) else null
    }

    private fun getNullableString(cursor: Cursor, column: String): String? {
        val idx = cursor.getColumnIndex(column)
        return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
    }

    private fun safeLogError(message: String, t: Throwable) {
        try {
            Log.e(TAG, message, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }

    companion object {
        private const val TAG = "WorkoutPauseStore"
        private const val MILLIS_PER_SECOND = 1_000L
    }
}
