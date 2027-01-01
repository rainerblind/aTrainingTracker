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

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDetectionSample
import com.atrainingtracker.trainingtracker.domain.pauses.SampleGapPauseDetector
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseQueryResult
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shared hybrid repository resolving workout pauses for both the Workout Detail map (`ATT-9895`)
 * and the companion Workout Details Pauses statistics tab (`ATT-9904`) (`REQ-WKO-042.3`).
 *
 * Returns explicitly persisted `AUTO`/`MANUAL` pause rows from `workout_pauses` when available,
 * and seamlessly falls back to retroactive sample-gap detection (`UNKNOWN` pauses) delegating to
 * [ErtsPostWorkoutRecomputer.reconstructTimingWithPauses] for historical and imported workouts.
 *
 * Encapsulation invariant (`docs/coding_standards.md` §2.5): exposes strictly domain DTOs/methods
 * with zero public `*DatabaseManager`, `SQLiteDatabase`, or `Cursor` getters.
 */
class WorkoutPauseRepository internal constructor(
    private val store: WorkoutPauseStore,
    private val sampleLoader: (workoutId: Long) -> List<PauseDetectionSample>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    /**
     * Loads pauses for [workoutId] off the main thread on [ioDispatcher].
     *
     * Explicit persisted rows take precedence over retroactive sample-gap detection.
     */
    suspend fun getPausesForWorkout(workoutId: Long): WorkoutPauseQueryResult =
        withContext(ioDispatcher) {
            if (workoutId <= 0L) {
                return@withContext WorkoutPauseQueryResult(
                    pauses = emptyList(),
                    source = WorkoutPauseSource.EXPLICIT
                )
            }
            val persisted = store.getClosedPausesForWorkout(workoutId)
            if (persisted.isNotEmpty()) {
                return@withContext WorkoutPauseQueryResult(
                    pauses = persisted,
                    source = WorkoutPauseSource.EXPLICIT
                )
            }
            val samples = runCatching { sampleLoader(workoutId) }.getOrElse { t ->
                safeLogWarn("Failed loading samples for retroactive pause detection (workoutId=$workoutId)", t)
                emptyList()
            }
            val detected = SampleGapPauseDetector.detectPauses(
                workoutId = workoutId,
                samples = samples
            )
            WorkoutPauseQueryResult(
                pauses = detected,
                source = WorkoutPauseSource.RETROACTIVE_SAMPLES
            )
        }

    /**
     * Closes any open (`end_time_ms IS NULL`) pauses for [workoutId] when finalizing a workout
     * outside `TrackerService` (`REQ-WKO-042.2`).
     */
    internal fun closeOpenPausesForWorkout(workoutId: Long, endTimeMs: Long = System.currentTimeMillis()): Int =
        store.closeOpenPausesForWorkout(workoutId, endTimeMs)

    /**
     * Closes any open pauses belonging to unfinished workouts prior to bulk startup finalization
     * (`REQ-WKO-042.2`).
     */
    internal fun closeOpenPausesForUnfinishedWorkouts(
        endTimeMs: Long = System.currentTimeMillis(),
        excludeWorkoutId: Long? = null
    ): Int = store.closeOpenPausesForUnfinishedWorkouts(endTimeMs, excludeWorkoutId)

    /**
     * Prunes/clamps persisted pauses to `[retainedStartMs, retainedEndMs]` and shifts retained
     * `distance_m` by `-[distanceShiftM]` during workout cropping (`REQ-WKO-042.1`).
     */
    internal fun pruneOrClampPausesForCrop(
        workoutId: Long,
        retainedStartMs: Long,
        retainedEndMs: Long,
        distanceShiftM: Double
    ): Int = store.pruneOrClampPausesToWindow(
        workoutId = workoutId,
        retainedStartMs = retainedStartMs,
        retainedEndMs = retainedEndMs,
        distanceShiftM = distanceShiftM
    )

    private fun safeLogWarn(message: String, t: Throwable) {
        try {
            Log.w(TAG, message, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }

    companion object {
        private const val TAG = "WorkoutPauseRepository"

        private val SAMPLE_PROJECTION_COLUMNS = arrayOf(
            WorkoutSamplesDbHelper.TIME,
            SensorType.TIME_TOTAL.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.LATITUDE.name,
            SensorType.LONGITUDE.name,
            SensorType.DISTANCE_m.name
        )

        @Volatile
        private var instance: WorkoutPauseRepository? = null

        /**
         * Returns the process-wide [WorkoutPauseRepository] singleton.
         */
        @JvmStatic
        fun getInstance(context: Context): WorkoutPauseRepository {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: createProductionInstance(context.applicationContext ?: context).also {
                    instance = it
                }
            }
        }

        @VisibleForTesting
        internal fun setInstanceForTesting(testInstance: WorkoutPauseRepository?) {
            synchronized(this) {
                instance = testInstance
            }
        }

        private fun createProductionInstance(appContext: Context): WorkoutPauseRepository {
            val store = WorkoutPauseStore { WorkoutSummariesDatabaseManager.getInstance(appContext) }
            val loader: (Long) -> List<PauseDetectionSample> = { workoutId ->
                loadSamplesForWorkout(appContext, workoutId)
            }
            return WorkoutPauseRepository(
                store = store,
                sampleLoader = loader,
                ioDispatcher = Dispatchers.IO
            )
        }

        private data class SampleColumnIndices(
            val timeIdx: Int,
            val totalIdx: Int,
            val activeIdx: Int,
            val latIdx: Int,
            val lonIdx: Int,
            val distIdx: Int
        )

        @VisibleForTesting
        internal fun loadSamplesForWorkout(appContext: Context, workoutId: Long): List<PauseDetectionSample> {
            val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(appContext)
            val baseFileName = summariesMgr.getBaseFileName(workoutId)
            val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(appContext)
            val samplesDb = if (baseFileName != null && samplesMgr.existsTable(baseFileName)) {
                samplesMgr.database.takeIf { it.isOpen }
            } else {
                null
            }
            val tableName = baseFileName?.let { WorkoutSamplesDatabaseManager.getTableName(it) }
            val projection = if (tableName != null && samplesDb != null) {
                val existingColumns = SqliteSchemaUtils.getTableColumnNames(samplesDb, tableName)
                SAMPLE_PROJECTION_COLUMNS.filter { it in existingColumns }.toTypedArray()
            } else {
                emptyArray()
            }
            if (tableName == null || samplesDb == null || projection.isEmpty()) {
                return emptyList()
            }

            val result = ArrayList<PauseDetectionSample>()
            samplesDb.query(
                tableName,
                projection,
                null,
                null,
                null,
                null,
                "${WorkoutSamplesDbHelper.C_ID} ASC"
            ).use { cursor ->
                val cols = SampleColumnIndices(
                    timeIdx = cursor.getColumnIndex(WorkoutSamplesDbHelper.TIME),
                    totalIdx = cursor.getColumnIndex(SensorType.TIME_TOTAL.name),
                    activeIdx = cursor.getColumnIndex(SensorType.TIME_ACTIVE.name),
                    latIdx = cursor.getColumnIndex(SensorType.LATITUDE.name),
                    lonIdx = cursor.getColumnIndex(SensorType.LONGITUDE.name),
                    distIdx = cursor.getColumnIndex(SensorType.DISTANCE_m.name)
                )
                while (cursor.moveToNext()) {
                    result.add(readDetectionSample(cursor, cols))
                }
            }
            return result
        }

        private fun readDetectionSample(
            cursor: android.database.Cursor,
            cols: SampleColumnIndices
        ): PauseDetectionSample {
            val timeStr = cursor.stringOrNull(cols.timeIdx)
            return PauseDetectionSample(
                wallTimestampMs = ErtsPostWorkoutRecomputer.parseTimestampMs(timeStr),
                timeTotalSec = cursor.longOrNull(cols.totalIdx),
                timeActiveSec = cursor.longOrNull(cols.activeIdx),
                latitude = cursor.finiteDoubleOrNull(cols.latIdx),
                longitude = cursor.finiteDoubleOrNull(cols.lonIdx),
                distanceM = cursor.finiteDoubleOrNull(cols.distIdx)
            )
        }

        private fun android.database.Cursor.stringOrNull(idx: Int): String? =
            if (idx >= 0 && !isNull(idx)) getString(idx) else null

        private fun android.database.Cursor.longOrNull(idx: Int): Long? =
            if (idx >= 0 && !isNull(idx)) getLong(idx) else null

        private fun android.database.Cursor.finiteDoubleOrNull(idx: Int): Double? =
            if (idx >= 0 && !isNull(idx)) getDouble(idx).takeIf { it.isFinite() } else null
    }
}
