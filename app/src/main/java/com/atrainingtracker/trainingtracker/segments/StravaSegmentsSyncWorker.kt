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

package com.atrainingtracker.trainingtracker.segments

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaSyncScheduler
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Background [CoroutineWorker] that periodically synchronizes starred Strava segments
 * across all disciplines in a single pass via [SegmentsRepository]
 * (REQ-EXP-011, REQ-EXP-057, TST-EXP-008, TST-EXP-057).
 *
 * Scheduling is managed via [schedule], respecting athlete configuration in [TrainingApplication]
 * and enforcing network connectivity and battery constraints.
 */
class StravaSegmentsSyncWorker @JvmOverloads constructor(
    context: Context,
    params: WorkerParameters,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : CoroutineWorker(context, params) {

    @Suppress("TooGenericExceptionCaught")
    override suspend fun doWork(): Result {
        Log.i(TAG, "Starting periodic automated Strava segments sync...")

        val repository = SegmentsRepository.getInstance(applicationContext)
        val stravaConnected = TrainingApplication.getStravaAccessToken() != null
        val enabled = TrainingApplication.isAutomatedStravaSegmentsSyncEnabled()

        return try {
            if (!stravaConnected || !enabled) {
                // Always enforce 7-day TTL cache retention even when disconnected or disabled (Section 6.2)
                repository.pruneExpiredSegments()
                Log.d(TAG, "Strava disconnected or automated sync disabled. Skipping periodic sync.")
                Result.success()
            } else {
                executeConnectedSync(repository)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            Log.e(TAG, "Error during periodic Strava segments sync", e)
            Result.retry()
        }
    }

    private suspend fun executeConnectedSync(repository: SegmentsRepository): Result {
        val refreshedToken = withContext(ioDispatcher) {
            StravaHelper.getRefreshedAccessToken()
        }
        var result = Result.retry()
        if (refreshedToken.isNullOrBlank()) {
            Log.w(TAG, "Strava access token refresh returned null or blank; pruning TTL and retrying.")
            repository.pruneExpiredSegments()
        } else {
            // syncStarredSegments executes TTL pruning once and updates timestamp strictly on success
            val synced = repository.syncStarredSegments(BSportType.UNKNOWN)
            if (synced) {
                Log.i(TAG, "Periodic automated Strava segments sync completed successfully.")
                result = Result.success()
            } else {
                Log.w(TAG, "Periodic automated Strava segments sync failed; scheduling retry.")
            }
        }
        return result
    }

    companion object {
        private const val TAG = "StravaSegmentsSyncWork"
        const val WORK_NAME = "automated_strava_segments_sync_work"

        /**
         * Schedules or cancels the periodic Strava segments synchronization worker.
         * Runs periodically according to athlete preference whenever authenticated with Strava.
         *
         * @param context Application or activity context.
         */
        fun schedule(context: Context) {
            StravaSyncScheduler.schedulePeriodicSync(
                context = context,
                workerClass = StravaSegmentsSyncWorker::class.java,
                tag = TAG,
                workName = WORK_NAME,
                entityLabel = "segments",
                isEnabled = { TrainingApplication.isAutomatedStravaSegmentsSyncEnabled() },
                getIntervalDays = { TrainingApplication.getStravaSegmentsSyncIntervalDays() }
            )
        }
    }
}

