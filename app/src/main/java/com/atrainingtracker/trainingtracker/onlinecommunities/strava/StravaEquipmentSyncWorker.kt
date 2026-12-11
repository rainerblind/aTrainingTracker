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

package com.atrainingtracker.trainingtracker.onlinecommunities.strava

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Background [CoroutineWorker] that periodically synchronizes athlete bikes and shoes
 * from Strava into Equipment.db via [StravaEquipmentSynchronizeThread] (REQ-EXP-019, TST-EXP-016,
 * REQ-EXP-055.5, ATT-10193).
 *
 * Scheduling is managed via [schedule], respecting athlete configuration in [TrainingApplication]
 * and enforcing network connectivity and battery constraints.
 */
class StravaEquipmentSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private fun retryOrFail(): Result {
        return if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Log.w(
                TAG,
                "Strava equipment sync exhausted max retry attempts ($runAttemptCount/$MAX_RETRY_ATTEMPTS); failing."
            )
            Result.failure()
        }
    }

    override suspend fun doWork(): Result {
        Log.i(TAG, "Starting periodic automated Strava equipment sync...")

        val stravaConnected = !TrainingApplication.getStravaAccessToken().isNullOrBlank()
        val enabled = TrainingApplication.isAutomatedStravaEquipmentSyncEnabled()

        if (!stravaConnected || !enabled) {
            Log.d(TAG, "Strava disconnected or automated sync disabled. Skipping periodic equipment sync.")
            return Result.success()
        }

        return withContext(ioDispatcher) {
            try {
                val refreshedToken = StravaHelper.getRefreshedAccessToken()
                if (refreshedToken.isNullOrBlank()) {
                    Log.w(TAG, "Strava access token refresh returned null or empty. Skipping periodic equipment sync.")
                    return@withContext Result.success()
                }

                val syncThread = StravaEquipmentSynchronizeThread(applicationContext)
                syncThread.run()

                when (syncThread.lastOutcome) {
                    StravaEquipmentSynchronizeThread.SyncOutcome.SUCCESS,
                    StravaEquipmentSynchronizeThread.SyncOutcome.SKIPPED_ALREADY_SYNCING,
                    StravaEquipmentSynchronizeThread.SyncOutcome.NOT_CONNECTED -> {
                        Log.i(TAG, "Periodic automated Strava equipment sync completed (${syncThread.lastOutcome}).")
                        Result.success()
                    }
                    StravaEquipmentSynchronizeThread.SyncOutcome.PERMANENT_FAILURE -> {
                        Log.w(TAG, "Strava equipment synchronization reported permanent failure; not retrying.")
                        Result.failure()
                    }
                    StravaEquipmentSynchronizeThread.SyncOutcome.RETRYABLE_FAILURE -> {
                        Log.w(
                            TAG,
                            "Strava equipment sync reported retryable failure (attempt=$runAttemptCount)."
                        )
                        retryOrFail()
                    }
                    null -> {
                        val lastUpdate = TrainingApplication.getLastUpdateTimeOfStravaEquipment()
                        if (lastUpdate.equals("updating failed", ignoreCase = true)) {
                            Log.w(
                                TAG,
                                "Strava equipment sync reported failure; scheduling retry (attempt=$runAttemptCount)."
                            )
                            retryOrFail()
                        } else {
                            Log.i(TAG, "Periodic automated Strava equipment sync completed successfully.")
                            Result.success()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error during periodic Strava equipment sync", e)
                retryOrFail()
            }
        }
    }

    companion object {
        private const val TAG = "StravaEquipmentSyncWork"
        const val WORK_NAME = "automated_strava_equipment_sync_work"
        internal const val MAX_RETRY_ATTEMPTS = 3

        /**
         * Schedules or cancels the periodic Strava equipment synchronization worker.
         * Runs periodically according to athlete preference whenever authenticated with Strava.
         *
         * @param context Application or activity context.
         */
        fun schedule(context: Context) {
            StravaSyncScheduler.schedulePeriodicSync(
                context = context,
                workerClass = StravaEquipmentSyncWorker::class.java,
                tag = TAG,
                workName = WORK_NAME,
                entityLabel = "equipment",
                isEnabled = { TrainingApplication.isAutomatedStravaEquipmentSyncEnabled() },
                getIntervalDays = { TrainingApplication.getStravaEquipmentSyncIntervalDays() }
            )
        }
    }
}
