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
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI-layer repository orchestration helper for MMP PR benchmark mutations and backfill
 * (`REQ-DAT-052.4`, `REQ-DAT-053.2`, `REQ-DAT-053.3`, `ATT-9817`).
 *
 * Extracted into `ui/aftermath/` to keep `WorkoutMmpBenchmarkQueries` strictly DB-only
 * (`REQ-PRO-050.5`, zero `database -> ui` imports) while keeping `WorkoutRepository.kt`
 * below its ratcheted LoC ceiling (`5,117` LoC).
 */
internal object WorkoutMmpRepositoryHelper {

    private const val TAG = "WorkoutMmpRepoHelper"

    fun launchPowerPeakBackfillIfPending(
        scope: CoroutineScope,
        context: Context,
        onBenchmarksUpdated: () -> Unit
    ): Job = scope.launch(Dispatchers.IO) {
        try {
            DatabaseBackfillManager.backfillHistoricalPowerPeaksIfPending(
                context,
                onBenchmarksUpdated
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: android.database.sqlite.SQLiteException) {
            runCatching { Log.w(TAG, "SQLite error triggering historical power peak backfill", e) }
        } catch (e: IllegalStateException) {
            runCatching { Log.w(TAG, "State error triggering historical power peak backfill", e) }
        }
    }

    suspend fun setWorkoutExcludedFromPrs(
        summariesDbProvider: () -> SQLiteDatabase?,
        allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>,
        onEmitMutation: (WorkoutMutationEvent) -> Unit,
        workoutId: Long,
        excluded: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val updated = WorkoutMmpBenchmarkQueries.setWorkoutExcludedFromPrs(
            summariesDb = summariesDbProvider(),
            workoutId = workoutId,
            excluded = excluded
        ) > 0
        if (updated) {
            allWorkoutsFlow.update { list ->
                list.map { item ->
                    if (item.id == workoutId) item.copy(excludeFromPrs = excluded) else item
                }
            }
            onEmitMutation(WorkoutMutationEvent.Finalized(workoutId))
        }
        updated
    }
}
