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
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesRepositoryDao
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Repository orchestration helper for MMP PR benchmark mutations, workout-level power outlier
 * overrides, and background backfills (`REQ-DAT-052.4`, `REQ-DAT-053.2`, `.3`, `.7`, `REQ-DAT-057.3`).
 *
 * Encapsulates SQLite operations behind [WorkoutSummariesRepositoryDao] with injectable
 * [CoroutineDispatcher]s and zero raw `SQLiteDatabase` exposure.
 */
internal object WorkoutMmpRepositoryHelper {

    private const val TAG = "WorkoutMmpRepoHelper"

    fun launchPowerPeakBackfillIfPending(
        scope: CoroutineScope,
        context: Context,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        onBenchmarksUpdated: () -> Unit
    ): Job = scope.launch(ioDispatcher) {
        try {
            DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(
                context,
                onBenchmarksUpdated
            )
            // REQ-DAT-053.7 (ATT-10641): Run idempotent outlier backfill sequentially after peak backfill.
            DatabaseBackfillManager.backfillHistoricalPowerOutliersIfPending(context) { excludedIds ->
                syncAutoExcludedHardOutliersInMemory(allWorkoutsFlow, excludedIds)
                onBenchmarksUpdated()
            }
            // REQ-MIG-073.3 (ATT-10735): One-time / post-restore idempotent distance-offset backfill off Main thread.
            val repairedDistanceIds = DatabaseBackfillManager.backfillHistoricalDistanceOffsetsIfPending(context)
            if (repairedDistanceIds.isNotEmpty()) {
                val repo = WorkoutRepository.getInstance(context)
                repairedDistanceIds.forEach { workoutId -> repo.reloadWorkoutData(workoutId) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: SQLiteException) {
            runCatching { Log.w(TAG, "SQLite error triggering historical power peak/outlier backfill", e) }
        } catch (e: IllegalStateException) {
            runCatching { Log.w(TAG, "State error triggering historical power peak/outlier backfill", e) }
        }
    }

    fun syncAutoExcludedHardOutliersInMemory(
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        excludedIds: List<Long>
    ) {
        if (excludedIds.isEmpty()) return
        val idSet = excludedIds.toHashSet()
        allWorkoutsFlow.update { list ->
            list.map { item ->
                if (item.id in idSet) {
                    item.copy(
                        excludeFromPrs = true,
                        powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD
                    )
                } else {
                    item
                }
            }
        }
    }

    suspend fun setWorkoutExcludedFromPrs(
        summariesDao: WorkoutSummariesRepositoryDao,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long,
        excluded: Boolean,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Boolean = withContext(ioDispatcher) {
        val targetState = if (excluded) PowerOutlierState.USER_EXCLUDED else PowerOutlierState.USER_INCLUDED
        val updated = summariesDao.setWorkoutExcludedAndOutlierState(
            workoutId = workoutId,
            excluded = excluded,
            state = targetState
        ) > 0
        if (updated) {
            allWorkoutsFlow.update { list ->
                list.map { item ->
                    if (item.id == workoutId) {
                        item.copy(excludeFromPrs = excluded, powerOutlierState = targetState)
                    } else {
                        item
                    }
                }
            }
            onEmitMutation(WorkoutMutationEvent.Finalized(workoutId))
        }
        updated
    }

    suspend fun dismissSoftPowerAnomaly(
        summariesDao: WorkoutSummariesRepositoryDao,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Boolean = withContext(ioDispatcher) {
        val updated = summariesDao.setUserDismissedSoftAnomaly(workoutId) > 0
        if (updated) {
            allWorkoutsFlow.update { list ->
                list.map { item ->
                    if (item.id == workoutId) {
                        item.copy(powerOutlierState = PowerOutlierState.USER_DISMISSED_SOFT)
                    } else {
                        item
                    }
                }
            }
            onEmitMutation(WorkoutMutationEvent.Finalized(workoutId))
        }
        updated
    }

    fun applyHardPowerOutlierIfNotOverridden(
        summariesDao: WorkoutSummariesRepositoryDao,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long
    ): Boolean {
        val updated = summariesDao.applyAutoHardOutlierExclusionIfNotOverridden(workoutId)
        if (updated) {
            syncAutoExcludedHardOutliersInMemory(allWorkoutsFlow, listOf(workoutId))
            onEmitMutation(WorkoutMutationEvent.Finalized(workoutId))
        }
        return updated
    }
}
