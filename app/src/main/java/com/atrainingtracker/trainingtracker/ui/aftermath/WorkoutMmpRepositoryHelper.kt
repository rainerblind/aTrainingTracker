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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.WorkoutPowerOutlierQueries
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI-layer repository orchestration helper for MMP PR benchmark mutations, workout-level power
 * outlier overrides, and background backfills (`REQ-DAT-052.4`, `REQ-DAT-053.2`, `.3`, `.7`,
 * `ATT-9817`, `ATT-10641`).
 *
 * Extracted into `ui/aftermath/` to keep `WorkoutMmpBenchmarkQueries` and
 * `WorkoutPowerOutlierQueries` strictly DB-only (`REQ-PRO-050.5`, zero `database -> ui` imports)
 * while keeping `WorkoutRepository.kt` below its ratcheted LoC ceiling (`5,117` LoC).
 */
internal object WorkoutMmpRepositoryHelper {

    private const val TAG = "WorkoutMmpRepoHelper"

    fun launchPowerPeakBackfillIfPending(
        scope: CoroutineScope,
        context: Context,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onBenchmarksUpdated: () -> Unit
    ): Job = scope.launch(Dispatchers.IO) {
        try {
            DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(
                context,
                onBenchmarksUpdated
            )
            // REQ-DAT-053.7 (ATT-10641): Run idempotent outlier backfill sequentially right after peak backfill
            // even when KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2 is already completed on upgraded devices.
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
        } catch (e: android.database.sqlite.SQLiteException) {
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
        summariesDbProvider: () -> SQLiteDatabase?,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long,
        excluded: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val targetState = if (excluded) PowerOutlierState.USER_EXCLUDED else PowerOutlierState.USER_INCLUDED
        val updated = WorkoutPowerOutlierQueries.setWorkoutExcludedAndOutlierState(
            summariesDb = summariesDbProvider(),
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
        summariesDbProvider: () -> SQLiteDatabase?,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long
    ): Boolean = withContext(Dispatchers.IO) {
        val updated = WorkoutPowerOutlierQueries.setUserDismissedSoftAnomaly(
            summariesDb = summariesDbProvider(),
            workoutId = workoutId
        ) > 0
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
        summariesDbProvider: () -> SQLiteDatabase?,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long
    ): Boolean {
        val updated = WorkoutPowerOutlierQueries.applyAutoHardOutlierExclusionIfNotOverridden(
            summariesDb = summariesDbProvider(),
            workoutId = workoutId
        )
        if (updated) {
            syncAutoExcludedHardOutliersInMemory(allWorkoutsFlow, listOf(workoutId))
            onEmitMutation(WorkoutMutationEvent.Finalized(workoutId))
        }
        return updated
    }
}
