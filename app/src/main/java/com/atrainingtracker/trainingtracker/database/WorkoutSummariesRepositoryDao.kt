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
import android.provider.BaseColumns
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.database.DatabaseConstants
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate
import com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation

/**
 * Pure database DTO capturing sport identity and average speed from a `WorkoutSummaries` cursor
 * row (`REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
data class WorkoutSportSummaryDto(
    val sportId: Long,
    val avgSpeedMps: Double
) {
    companion object {
        /** Extracts a [WorkoutSportSummaryDto] from the current [cursor] row. */
        fun fromCursor(cursor: Cursor): WorkoutSportSummaryDto = WorkoutSportSummaryDto(
            sportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID)),
            avgSpeedMps = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPEED_AVERAGE_mps))
        )
    }
}

/**
 * Pure database DTO capturing all raw columns of a `WorkoutSummaries` cursor row so higher-layer
 * mappers never depend on `android.database.Cursor` (`REQ-DAT-057.3`, `coding_standards.md` §2.5).
 */
data class WorkoutSummaryRowDto(
    val workoutId: Long,
    val sportId: Long,
    val equipmentId: Long,
    val timeStartString: String?,
    val fileBaseName: String?,
    val totalDistance: Double,
    val mapPolyline: String,
    val encodedAltitudes: String,
    val encodedDistances: String,
    val workoutName: String,
    val clusterId: Long,
    val finished: Boolean,
    val commute: Boolean,
    val trainer: Boolean,
    val race: Boolean,
    val epic: Boolean = false,
    val excludeFromPrs: Boolean = false,
    val powerOutlierState: PowerOutlierState = PowerOutlierState.NONE,
    val source: WorkoutSource = WorkoutSource.TRACKED,
    val uploadToStrava: Int,
    val minLat: Double?,
    val minLng: Double?,
    val maxLat: Double?,
    val maxLng: Double?,
    val activeTimeSec: Long,
    val totalTimeSec: Long,
    val avgSpeedMps: Double,
    val ascentMeters: Long,
    val descentMeters: Long,
    val description: String?,
    val goal: String?,
    val method: String?,
    val calories: Int? = null,
    val recordingErrors: String? = null,
    val rpe: Int? = null,
    val feel: Int? = null,
    val polarSyncPending: Boolean = false,
    val polarDeviceId: String? = null,
    val polarExerciseId: String? = null,
    val polarExpectedStartMs: Long = 0L,
    val polarExpectedEndMs: Long = 0L
) {
    companion object {
        /** Extracts a [WorkoutSummaryRowDto] from the active row of [cursor] without seeking. */
        fun fromCursor(cursor: Cursor): WorkoutSummaryRowDto = WorkoutSummaryRowDto(
            workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)),
            sportId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID)),
            equipmentId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID)),
            timeStartString = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START)),
            fileBaseName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)),
            totalDistance = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m)),
            mapPolyline = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE)) ?: "",
            encodedAltitudes = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.ALTITUDE_STREAM)) ?: "",
            encodedDistances = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_STREAM)) ?: "",
            workoutName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME)) ?: "",
            clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID)),
            finished = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.FINISHED)) == 1,
            commute = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.COMMUTE)) == 1,
            trainer = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TRAINER)) == 1,
            race = readOptionalFlag(cursor, WorkoutSummaries.RACE),
            epic = readOptionalFlag(cursor, WorkoutSummaries.EPIC),
            excludeFromPrs = readOptionalFlag(cursor, WorkoutSummaries.EXCLUDE_FROM_PRS),
            powerOutlierState = readPowerOutlierState(cursor),
            source = readWorkoutSource(cursor),
            uploadToStrava = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.UPLOAD_TO_STRAVA)),
            minLat = readRequiredNullableDouble(cursor, WorkoutSummaries.BOUND_MIN_LAT),
            minLng = readRequiredNullableDouble(cursor, WorkoutSummaries.BOUND_MIN_LNG),
            maxLat = readRequiredNullableDouble(cursor, WorkoutSummaries.BOUND_MAX_LAT),
            maxLng = readRequiredNullableDouble(cursor, WorkoutSummaries.BOUND_MAX_LNG),
            activeTimeSec = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_ACTIVE_s)),
            totalTimeSec = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_TOTAL_s)),
            avgSpeedMps = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPEED_AVERAGE_mps)),
            ascentMeters = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.ASCENDING)),
            descentMeters = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.DESCENDING)),
            description = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.DESCRIPTION)),
            goal = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.GOAL)),
            method = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.METHOD)),
            calories = readOptionalInt(cursor, WorkoutSummaries.CALORIES),
            recordingErrors = readOptionalString(cursor, WorkoutSummaries.RECORDING_ERRORS),
            rpe = readOptionalInt(cursor, WorkoutSummaries.RPE),
            feel = readOptionalInt(cursor, WorkoutSummaries.FEEL),
            polarSyncPending = readOptionalFlag(cursor, WorkoutSummaries.POLAR_SYNC_PENDING),
            polarDeviceId = readOptionalString(cursor, WorkoutSummaries.POLAR_DEVICE_ID),
            polarExerciseId = readOptionalString(cursor, WorkoutSummaries.POLAR_EXERCISE_ID),
            polarExpectedStartMs = readOptionalLong(cursor, WorkoutSummaries.POLAR_EXPECTED_START_MS) ?: 0L,
            polarExpectedEndMs = readOptionalLong(cursor, WorkoutSummaries.POLAR_EXPECTED_END_MS) ?: 0L
        )
    }
}

/** Raw SQLite row snapshot for crash-resumed unfinished workout recovery (`REQ-DAT-057.3`). */
data class ResumedWorkoutRowDto(
    val baseFileName: String,
    val workoutId: Long,
    val timeTotalS: Int,
    val timeActiveS: Int,
    val calories: Int,
    val laps: Int,
    val distanceTotalM: Double,
    val ascent: Double,
    val descent: Double
)

/** Raw SQLite row snapshot for workout export header generation (`REQ-DAT-057.3`). */
data class WorkoutExportHeaderRowDto(
    val workoutId: Long,
    val fileBaseName: String,
    val startTime: String,
    val totalTime: String,
    val data: String,
    val goal: String,
    val method: String,
    val totalDistance: String,
    val description: String,
    val workoutName: String,
    val sportTypeId: Long,
    val indoorTrainerSession: Boolean,
    val calories: Int?,
    val totalAscent: Int?,
    val totalDescent: Int?,
    val avgSpeedMps: Double?,
    val rpe: Int?,
    val feel: Int?,
    val commute: Boolean,
    val race: Boolean,
    val epic: Boolean,
    val equipmentId: Long?
)

/** Raw SQLite row snapshot for Strava workout update metadata (`REQ-DAT-057.3`). */
data class WorkoutSummaryUpdateRowDto(
    val sportId: Long,
    val workoutName: String,
    val description: String,
    val trainer: Boolean,
    val commute: Boolean,
    val race: Boolean,
    val bSportString: String,
    val equipmentId: Long?
)

/** Raw SQLite row snapshot for Strava duplicate evaluation (`REQ-DAT-057.3`). */
data class WorkoutDuplicateRowDto(
    val timeStartStr: String?,
    val bSportStr: String?,
    val sportId: Long,
    val activeTimeS: Long?,
    val totalTimeS: Long?
)

/**
 * Strictly `database/`-scoped DAO encapsulating all raw `SQLiteDatabase` and `Cursor` operations
 * against `WorkoutSummaries.db` on behalf of `repositories/` (`REQ-DAT-057.3`, `REQ-DAT-055.1`).
 *
 * Maintains zero upward imports to `ui.*`, `repositories.*`, `exporter.*`, or `cloud.*`.
 */
class WorkoutSummariesRepositoryDao(
    private val summariesManagerProvider: () -> WorkoutSummariesDatabaseManager
) {
    private val summariesManager: WorkoutSummariesDatabaseManager
        get() = summariesManagerProvider()

    /** Opens the underlying `WorkoutSummaries.db` connection eagerly to warm SQLite caches. */
    fun warmUp() {
        summariesManager.database
    }

    /** Queries the most recent unfinished workout row for process-crash recovery. */
    fun queryResumedWorkoutRow(): ResumedWorkoutRowDto? {
        val projection = arrayOf(
            WorkoutSummaries.FILE_BASE_NAME,
            WorkoutSummaries.C_ID,
            WorkoutSummaries.TIME_TOTAL_s,
            WorkoutSummaries.TIME_ACTIVE_s,
            WorkoutSummaries.CALORIES,
            WorkoutSummaries.LAPS,
            WorkoutSummaries.DISTANCE_TOTAL_m,
            WorkoutSummaries.ASCENDING,
            WorkoutSummaries.DESCENDING
        )
        return summariesManager.database.query(
            WorkoutSummaries.TABLE,
            projection,
            "${WorkoutSummaries.FINISHED} = 0",
            null,
            null,
            null,
            "${WorkoutSummaries.C_ID} DESC",
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val laps = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.LAPS))
                .coerceAtLeast(BANALService.INIT_LAP_NR)
            ResumedWorkoutRowDto(
                baseFileName = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME)) ?: "",
                workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID)),
                timeTotalS = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_TOTAL_s)),
                timeActiveS = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_ACTIVE_s)),
                calories = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutSummaries.CALORIES)),
                laps = laps,
                distanceTotalM = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m)),
                ascent = readOptionalDouble(cursor, WorkoutSummaries.ASCENDING) ?: 0.0,
                descent = readOptionalDouble(cursor, WorkoutSummaries.DESCENDING) ?: 0.0
            )
        }
    }

    /** Reads the `uploadToStrava` status flag for [workoutId], or `-1` on miss/error. */
    @Suppress("TooGenericExceptionCaught")
    fun getUploadToStravaStatus(workoutId: Long): Int = try {
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.UPLOAD_TO_STRAVA),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else -1
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG, "Could not query uploadToStrava for workout $workoutId", e)
        -1
    }

    /** Reads the raw `WorkoutSummaries` row needed for export header construction. */
    @Suppress("TooGenericExceptionCaught")
    fun queryExportHeaderRow(fileBaseName: String): WorkoutExportHeaderRowDto? = try {
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            null,
            "${WorkoutSummaries.FILE_BASE_NAME}=?",
            arrayOf(fileBaseName),
            null,
            null,
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            WorkoutExportHeaderRowDto(
                workoutId = readOptionalLong(cursor, WorkoutSummaries.C_ID) ?: DatabaseConstants.INVALID_ID,
                fileBaseName = fileBaseName,
                startTime = readNonEmptyString(cursor, WorkoutSummaries.TIME_START, ""),
                totalTime = readNonEmptyString(cursor, WorkoutSummaries.TIME_TOTAL_s, "0"),
                data = readNonEmptyString(cursor, WorkoutSummaries.GC_DATA, DEFAULT_GC_DATA),
                goal = readNonEmptyString(cursor, WorkoutSummaries.GOAL, ""),
                method = readNonEmptyString(cursor, WorkoutSummaries.METHOD, ""),
                totalDistance = readNonEmptyString(cursor, WorkoutSummaries.DISTANCE_TOTAL_m, "0"),
                description = readNonEmptyString(cursor, WorkoutSummaries.DESCRIPTION, ""),
                workoutName = readNonEmptyString(cursor, WorkoutSummaries.WORKOUT_NAME, ""),
                sportTypeId = readOptionalLong(cursor, WorkoutSummaries.SPORT_ID) ?: DatabaseConstants.INVALID_ID,
                indoorTrainerSession = readPositiveIntFlag(cursor, WorkoutSummaries.TRAINER),
                calories = readOptionalInt(cursor, WorkoutSummaries.CALORIES),
                totalAscent = readOptionalInt(cursor, WorkoutSummaries.ASCENDING),
                totalDescent = readOptionalInt(cursor, WorkoutSummaries.DESCENDING),
                avgSpeedMps = readOptionalDouble(cursor, WorkoutSummaries.SPEED_AVERAGE_mps),
                rpe = readOptionalInt(cursor, WorkoutSummaries.RPE),
                feel = readOptionalInt(cursor, WorkoutSummaries.FEEL),
                commute = readPositiveIntFlag(cursor, WorkoutSummaries.COMMUTE),
                race = readPositiveIntFlag(cursor, WorkoutSummaries.RACE),
                epic = readPositiveIntFlag(cursor, WorkoutSummaries.EPIC),
                equipmentId = readOptionalLong(cursor, WorkoutSummaries.EQUIPMENT_ID)
            )
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG, "queryExportHeaderRow failed for $fileBaseName", e)
        null
    }

    /** Reads the raw `WorkoutSummaries` row needed for Strava metadata updates. */
    @Suppress("TooGenericExceptionCaught")
    fun querySummaryUpdateRow(fileBaseName: String): WorkoutSummaryUpdateRowDto? = try {
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            null,
            "${WorkoutSummaries.FILE_BASE_NAME}=?",
            arrayOf(fileBaseName),
            null,
            null,
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            WorkoutSummaryUpdateRowDto(
                sportId = readOptionalLong(cursor, WorkoutSummaries.SPORT_ID) ?: DatabaseConstants.INVALID_ID,
                workoutName = readOptionalString(cursor, WorkoutSummaries.WORKOUT_NAME) ?: "",
                description = readOptionalString(cursor, WorkoutSummaries.DESCRIPTION) ?: "",
                trainer = readPositiveIntFlag(cursor, WorkoutSummaries.TRAINER),
                commute = readPositiveIntFlag(cursor, WorkoutSummaries.COMMUTE),
                race = readPositiveIntFlag(cursor, WorkoutSummaries.RACE),
                bSportString = readOptionalString(cursor, WorkoutSummaries.B_SPORT) ?: "",
                equipmentId = readOptionalLong(cursor, WorkoutSummaries.EQUIPMENT_ID)
            )
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG, "querySummaryUpdateRow failed for $fileBaseName", e)
        null
    }

    /** Reads the raw `WorkoutSummaries` row needed for duplicate detection. */
    @Suppress("TooGenericExceptionCaught")
    fun queryDuplicateCheckRow(fileBaseName: String): WorkoutDuplicateRowDto? = try {
        val projection = arrayOf(
            WorkoutSummaries.TIME_START,
            WorkoutSummaries.B_SPORT,
            WorkoutSummaries.SPORT_ID,
            WorkoutSummaries.TIME_TOTAL_s,
            WorkoutSummaries.TIME_ACTIVE_s
        )
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            projection,
            "${WorkoutSummaries.FILE_BASE_NAME}=?",
            arrayOf(fileBaseName),
            null,
            null,
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            WorkoutDuplicateRowDto(
                timeStartStr = readOptionalString(cursor, WorkoutSummaries.TIME_START),
                bSportStr = readOptionalString(cursor, WorkoutSummaries.B_SPORT),
                sportId = readOptionalLong(cursor, WorkoutSummaries.SPORT_ID) ?: -1L,
                activeTimeS = readOptionalLong(cursor, WorkoutSummaries.TIME_ACTIVE_s),
                totalTimeS = readOptionalLong(cursor, WorkoutSummaries.TIME_TOTAL_s)
            )
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        Log.w(TAG, "queryDuplicateCheckRow failed for $fileBaseName", e)
        null
    }

    /** Checks whether a matching workout exists by file base name or start-time tolerance window. */
    fun isWorkoutExisting(
        fileBaseName: String,
        timeStart: String?,
        bSportType: BSportType?
    ): Boolean {
        val projection = arrayOf(WorkoutSummaries.C_ID)
        if (timeStart.isNullOrBlank()) {
            return summariesManager.database.query(
                WorkoutSummaries.TABLE,
                projection,
                "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
                arrayOf(fileBaseName),
                null,
                null,
                null
            ).use { it.count > 0 }
        }
        val hasKnownSport = bSportType != null && bSportType != BSportType.UNKNOWN
        val timeWindowExpr = "${WorkoutSummaries.TIME_START} IS NOT NULL AND " +
            "ABS(strftime('%s', ${WorkoutSummaries.TIME_START}) - strftime('%s', ?)) <= $DUPLICATE_WINDOW_SEC"
        val selection = if (hasKnownSport) {
            "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE OR " +
                "${WorkoutSummaries.TIME_START} = ? OR " +
                "(${WorkoutSummaries.B_SPORT} = ? AND $timeWindowExpr)"
        } else {
            "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE OR " +
                "${WorkoutSummaries.TIME_START} = ? OR ($timeWindowExpr)"
        }
        val args = if (hasKnownSport) {
            arrayOf(fileBaseName, timeStart, bSportType.name, timeStart)
        } else {
            arrayOf(fileBaseName, timeStart, timeStart)
        }
        return summariesManager.database.query(
            WorkoutSummaries.TABLE,
            projection,
            selection,
            args,
            null,
            null,
            null
        ).use { it.count > 0 }
    }

    /** Resolves a workout `_id` by case-insensitive `fileBaseName`, or `-1L` if absent. */
    fun getWorkoutIdByBaseFileName(fileBaseName: String): Long =
        summariesManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.C_ID),
            "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
            arrayOf(fileBaseName),
            null,
            null,
            null
        ).use { if (it.moveToFirst()) it.getLong(0) else -1L }

    /** Inserts a new row into `WorkoutSummaries` and returns the row ID. */
    fun insertWorkoutSummary(values: ContentValues): Long =
        summariesManager.database.insert(WorkoutSummaries.TABLE, null, values)

    /** Updates `WorkoutSummaries` row [workoutId] with [values]. */
    fun updateWorkoutSummaryById(workoutId: Long, values: ContentValues): Int =
        summariesManager.database.update(
            WorkoutSummaries.TABLE,
            values,
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString())
        )

    /** Updates `WorkoutSummaries` row matching [fileBaseName] with [values]. */
    fun updateWorkoutSummaryByFileBaseName(fileBaseName: String, values: ContentValues): Int =
        summariesManager.database.update(
            WorkoutSummaries.TABLE,
            values,
            "${WorkoutSummaries.FILE_BASE_NAME}=?",
            arrayOf(fileBaseName)
        )

    /** Reads a single [WorkoutSummaryRowDto] by [workoutId] safely against relaxed test doubles. */
    fun queryWorkoutRowById(workoutId: Long): WorkoutSummaryRowDto? {
        val mapped: Any? = summariesManager.queryWorkoutById<Any?>(workoutId) { cursor ->
            WorkoutSummaryRowDto.fromCursor(cursor)
        }
        return mapped as? WorkoutSummaryRowDto
    }

    /** Streams all workouts in ascending `_id` order as [ClusterWorkoutCandidateDto] records. */
    fun forEachWorkoutAsc(block: (ClusterWorkoutCandidateDto) -> Unit) {
        summariesManager.queryAllWorkoutsAsc { cursor ->
            while (cursor.moveToNext()) {
                block(ClusterWorkoutCandidateDto.fromCursor(cursor))
            }
        }
    }

    /**
     * Streams all `WorkoutSummaries` rows in descending order in fixed-size [batchSize] chunks,
     * invoking [onBatch] with each decoded chunk and the total cursor count.
     *
     * @return `true` if at least one row existed in the cursor.
     */
    @Suppress("TooGenericExceptionCaught")
    fun forEachWorkoutRowBatchDesc(
        batchSize: Int,
        onBatch: (rows: List<WorkoutSummaryRowDto>, totalCount: Int) -> Unit
    ): Boolean {
        var hasRows = false
        summariesManager.queryAllWorkoutsDesc { cursor ->
            if (!cursor.moveToFirst()) return@queryAllWorkoutsDesc
            hasRows = true
            val totalCount = cursor.count
            while (!cursor.isAfterLast) {
                val rows = readRowBatch(cursor, batchSize)
                if (rows.isNotEmpty()) {
                    onBatch(rows, totalCount)
                }
            }
        }
        return hasRows
    }

    @Suppress("TooGenericExceptionCaught")
    private fun readRowBatch(cursor: Cursor, batchSize: Int): List<WorkoutSummaryRowDto> {
        val rows = ArrayList<WorkoutSummaryRowDto>(batchSize)
        var count = 0
        while (count < batchSize && !cursor.isAfterLast) {
            try {
                rows.add(WorkoutSummaryRowDto.fromCursor(cursor))
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Log.e(TAG, "forEachWorkoutRowBatchDesc: error reading row at position ${cursor.position}", e)
            }
            cursor.moveToNext()
            count++
        }
        return rows
    }

    /** Queries finished workouts whose UTC start timestamp falls within `[dayStartUtcSec, dayEndUtcSec)`. */
    @Suppress("TooGenericExceptionCaught")
    fun queryFinishedWorkoutRowsInEpochRange(
        dayStartUtcSec: Long,
        dayEndUtcSec: Long
    ): List<WorkoutSummaryRowDto> {
        val rawDb: SQLiteDatabase? = summariesManager.database
        val db = rawDb?.takeIf { it.isOpen } ?: return emptyList()
        val selection = "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} IS NOT NULL AND " +
            "CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) >= CAST(? AS INTEGER) AND " +
            "CAST(strftime('%s', ${WorkoutSummaries.TIME_START}) AS INTEGER) < CAST(? AS INTEGER)"
        val rows = mutableListOf<WorkoutSummaryRowDto>()
        db.query(
            WorkoutSummaries.TABLE,
            null,
            selection,
            arrayOf(dayStartUtcSec.toString(), dayEndUtcSec.toString()),
            null,
            null,
            "${WorkoutSummaries.TIME_START} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                try {
                    rows.add(WorkoutSummaryRowDto.fromCursor(cursor))
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    Log.w(TAG, "queryFinishedWorkoutRowsInEpochRange: skipping malformed row", e)
                }
            }
        }
        return rows
    }

    /** Queries candidate finished outdoor GPS workout IDs eligible for historical climb backfill. */
    fun queryClimbBackfillCandidateIds(): List<Long> {
        val rawDb: SQLiteDatabase? = summariesManager.database
        val db = rawDb?.takeIf { it.isOpen } ?: return emptyList()
        val selection = "${WorkoutSummaries.FINISHED} = 1 AND " +
            "(${WorkoutSummaries.TRAINER} IS NULL OR ${WorkoutSummaries.TRAINER} = 0) AND " +
            "${WorkoutSummaries.B_SPORT} IN ('BIKE', 'RUN', 'UNKNOWN') AND " +
            "${WorkoutSummaries.MAP_POLYLINE} IS NOT NULL AND " +
            "${WorkoutSummaries.MAP_POLYLINE} != ''"
        val ids = mutableListOf<Long>()
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(BaseColumns._ID),
            selection,
            null,
            null,
            null,
            "${BaseColumns._ID} ASC"
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(BaseColumns._ID)
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(idCol))
            }
        }
        return ids
    }

    /** Queries historical MMP power PR benchmarks for [window]. */
    fun queryHistoricalPowerBenchmarks(window: MmpPrReferenceWindow): Map<Int, Double> =
        if (window == MmpPrReferenceWindow.ALL_TIME) {
            summariesManager.historicalPowerBenchmarks
        } else {
            WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(summariesManager.database, window)
        }

    /** Updates workout PR exclusion and power outlier state in SQLite. */
    fun setWorkoutExcludedAndOutlierState(
        workoutId: Long,
        excluded: Boolean,
        state: PowerOutlierState
    ): Int = WorkoutPowerOutlierQueries.setWorkoutExcludedAndOutlierState(
        summariesDb = summariesManager.database,
        workoutId = workoutId,
        excluded = excluded,
        state = state
    )

    /** Marks a soft power anomaly as dismissed by the athlete in SQLite. */
    fun setUserDismissedSoftAnomaly(workoutId: Long): Int =
        WorkoutPowerOutlierQueries.setUserDismissedSoftAnomaly(
            summariesDb = summariesManager.database,
            workoutId = workoutId
        )

    /** Applies automatic hard power outlier exclusion unless already overridden by the athlete. */
    fun applyAutoHardOutlierExclusionIfNotOverridden(workoutId: Long): Boolean =
        WorkoutPowerOutlierQueries.applyAutoHardOutlierExclusionIfNotOverridden(
            summariesDb = summariesManager.database,
            workoutId = workoutId
        )

    /** Loads a workout's MMP benchmark snapshot across summaries and samples DBs. */
    fun loadWorkoutMmpSnapshot(
        samplesManager: WorkoutSamplesDatabaseManager,
        workoutId: Long
    ): WorkoutMmpBenchmarkQueries.Snapshot = WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(
        summariesManager.database,
        samplesManager.database,
        workoutId
    )

    /** Queries longitudinal athlete MMP benchmarks for [window] as of [nowMs]. */
    fun queryAthleteMmpBenchmarks(window: MmpTimeWindow, nowMs: Long): List<AthleteMmpBenchmark> =
        AthleteMmpBenchmarkQueries.queryBenchmarks(summariesManager.database, window, nowMs)

    /** Queries the 2D athlete MMP power-duration density grid for [window] as of [nowMs]. */
    fun queryAthleteMmpDensityGrid(window: MmpTimeWindow, nowMs: Long): MmpDensityGrid =
        AthleteMmpBenchmarkQueries.queryDensityGrid(summariesManager.database, window, nowMs)

    /**
     * Applies live extrema, summary, and stream increments inside an active summaries transaction.
     */
    internal fun applyLiveExtremaAndSummaryUpdate(
        summariesDb: SQLiteDatabase,
        workoutId: Long,
        summaryValues: ContentValues,
        extremaUpdates: List<ExtremaUpdate>,
        streamIncrement: StreamIncrement?
    ) {
        for (update in extremaUpdates) {
            if (update.count != null) {
                summariesManager.updateExtremaValue(
                    summariesDb,
                    workoutId,
                    update.type,
                    update.extrema,
                    update.value,
                    update.pos,
                    update.count
                )
            } else {
                summariesManager.updateExtremaValue(
                    summariesDb,
                    workoutId,
                    update.type,
                    update.extrema,
                    update.value,
                    update.pos
                )
            }
        }
        summariesDb.update(
            WorkoutSummaries.TABLE,
            summaryValues,
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString())
        )
        if (streamIncrement != null) {
            summariesManager.appendToMapAndStreams(
                workoutId,
                streamIncrement.polylineIncrement,
                streamIncrement.altitudeIncrement,
                streamIncrement.distanceIncrement
            )
        }
    }

    companion object {
        private const val TAG = "WorkoutSummariesRepoDao"
        private const val DEFAULT_GC_DATA = "--------"
        private const val DUPLICATE_WINDOW_SEC = 180
    }
}

private fun readOptionalFlag(cursor: Cursor, columnName: String): Boolean {
    val idx = cursor.getColumnIndex(columnName)
    return idx >= 0 && !cursor.isNull(idx) && cursor.getInt(idx) == 1
}

private fun readPositiveIntFlag(cursor: Cursor, columnName: String): Boolean {
    val idx = cursor.getColumnIndex(columnName)
    return idx >= 0 && !cursor.isNull(idx) && cursor.getInt(idx) > 0
}

private fun readOptionalInt(cursor: Cursor, columnName: String): Int? {
    val idx = cursor.getColumnIndex(columnName)
    return if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else null
}

private fun readOptionalLong(cursor: Cursor, columnName: String): Long? {
    val idx = cursor.getColumnIndex(columnName)
    return if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
}

private fun readOptionalDouble(cursor: Cursor, columnName: String): Double? {
    val idx = cursor.getColumnIndex(columnName)
    return if (idx >= 0 && !cursor.isNull(idx)) cursor.getDouble(idx) else null
}

private fun readOptionalString(cursor: Cursor, columnName: String): String? {
    val idx = cursor.getColumnIndex(columnName)
    return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
}

private fun readNonEmptyString(cursor: Cursor, columnName: String, defaultVal: String): String {
    val value = readOptionalString(cursor, columnName)
    return if (!value.isNullOrEmpty()) value else defaultVal
}

private fun readRequiredNullableDouble(cursor: Cursor, columnName: String): Double? {
    val idx = cursor.getColumnIndexOrThrow(columnName)
    return if (cursor.isNull(idx)) null else cursor.getDouble(idx)
}

private fun readPowerOutlierState(cursor: Cursor): PowerOutlierState {
    val idx = cursor.getColumnIndex(WorkoutSummaries.POWER_OUTLIER_STATE)
    return if (idx >= 0 && !cursor.isNull(idx)) {
        PowerOutlierState.fromDbCode(cursor.getInt(idx))
    } else {
        PowerOutlierState.NONE
    }
}

private fun readWorkoutSource(cursor: Cursor): WorkoutSource {
    val idx = cursor.getColumnIndex(WorkoutSummaries.SOURCE)
    return if (idx >= 0) WorkoutSource.fromString(cursor.getString(idx)) else WorkoutSource.TRACKED
}
