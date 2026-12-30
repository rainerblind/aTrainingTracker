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

package com.atrainingtracker.trainingtracker.database.hrv

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.database.SqliteConnectionConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Repository coordinating workout beat-to-beat RR persistence and retrieval (`REQ-PER-034.1`,
 * `REQ-DAT-055.7`).
 */
class WorkoutRrRepository private constructor(
    private val databaseManagerProvider: () -> WorkoutRrDatabaseManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    @JvmOverloads
    constructor(
        databaseManager: WorkoutRrDatabaseManager,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : this({ databaseManager }, ioDispatcher)

    private val databaseManager: WorkoutRrDatabaseManager
        get() = databaseManagerProvider()

    fun insertIntervalsBlocking(intervals: List<WorkoutRrInterval>): Int =
        databaseManager.insertIntervals(intervals)

    fun getIntervalsForWorkoutBlocking(workoutId: Long): List<WorkoutRrInterval> =
        databaseManager.getIntervalsForWorkout(workoutId)

    fun hasIntervalsForWorkoutBlocking(workoutId: Long): Boolean =
        databaseManager.hasIntervalsForWorkout(workoutId)

    fun deleteWorkoutBlocking(workoutId: Long): Int =
        databaseManager.deleteWorkout(workoutId)

    fun getMaxBeatIndexBlocking(workoutId: Long): Int =
        databaseManager.getMaxBeatIndex(workoutId)

    suspend fun getMaxBeatIndex(workoutId: Long): Int = withContext(ioDispatcher) {
        databaseManager.getMaxBeatIndex(workoutId)
    }

    suspend fun insertIntervals(intervals: List<WorkoutRrInterval>): Int = withContext(ioDispatcher) {
        databaseManager.insertIntervals(intervals)
    }

    /**
     * Persists post-workout beat-level artifact and gap flags into `WorkoutRr.db` (`REQ-HRV-048.2`).
     */
    suspend fun updateBeatQualityFlags(workoutId: Long, updates: List<BeatQualityFlagUpdate>): Int =
        withContext(ioDispatcher) {
            databaseManager.updateBeatQualityFlags(workoutId, updates)
        }

    suspend fun getIntervalsForWorkout(workoutId: Long): List<WorkoutRrInterval> = withContext(ioDispatcher) {
        databaseManager.getIntervalsForWorkout(workoutId)
    }

    suspend fun hasIntervalsForWorkout(workoutId: Long): Boolean = withContext(ioDispatcher) {
        databaseManager.hasIntervalsForWorkout(workoutId)
    }

    /** Deletes RR beats for [workoutId] strictly after [cutoffTimestampMs] (`REQ-WKO-041.3`). */
    suspend fun deleteIntervalsAfterTimestamp(workoutId: Long, cutoffTimestampMs: Long): Int =
        withContext(ioDispatcher) {
            databaseManager.deleteIntervalsAfterTimestamp(workoutId, cutoffTimestampMs)
        }

    suspend fun deleteWorkout(workoutId: Long): Int = withContext(ioDispatcher) {
        databaseManager.deleteWorkout(workoutId)
    }

    suspend fun deleteAll(): Int = withContext(ioDispatcher) {
        databaseManager.deleteAll()
    }

    companion object {
        @Volatile
        private var instance: WorkoutRrRepository? = null

        @JvmStatic
        fun getInstance(context: Context): WorkoutRrRepository {
            val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context
            return instance ?: synchronized(this) {
                instance ?: WorkoutRrRepository(
                    databaseManagerProvider = { WorkoutRrDatabaseManager.getInstance(appContext) }
                ).also { instance = it }
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun resetForTesting(newInstance: WorkoutRrRepository? = null) {
            instance = newInstance
        }
    }
}
