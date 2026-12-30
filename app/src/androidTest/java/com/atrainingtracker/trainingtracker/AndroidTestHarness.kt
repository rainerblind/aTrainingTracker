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

package com.atrainingtracker.trainingtracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ConditionVariable
import android.os.SystemClock
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.trainingtracker.repositories.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator

/**
 * Shared instrumentation harness helpers for `app/src/androidTest/`:
 * - Centralized API-aware [GrantPermissionRule] builder
 * - Bounded [waitUntil] condition polling without fixed ad-hoc `SystemClock.sleep` sites
 * - Post-processing-drained synthetic workout teardown (`REQ-PRO-183.3`, `ATT-10283`)
 */
internal object AndroidTestHarness {

    fun createDefaultPermissionRule(): GrantPermissionRule {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        return GrantPermissionRule.grant(*permissions.toTypedArray())
    }

    fun waitUntil(
        timeoutMs: Long,
        pollMs: Long = 100L,
        predicate: () -> Boolean
    ): Boolean {
        if (predicate()) return true
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        val gate = ConditionVariable(false)
        while (SystemClock.uptimeMillis() < deadline) {
            val remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(1L)
            gate.block(pollMs.coerceAtMost(remaining))
            if (predicate()) return true
        }
        return predicate()
    }

    fun queryMaxWorkoutId(context: Context): Long {
        val db = WorkoutSummariesDatabaseManager.getInstance(context).database
        db.rawQuery("SELECT COALESCE(MAX(${WorkoutSummaries.C_ID}), 0) FROM ${WorkoutSummaries.TABLE}", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    fun deleteWorkoutAfterPostProcessing(
        context: Context,
        workoutId: Long,
        timeoutMs: Long = 10_000L
    ) {
        if (workoutId <= 0L) return
        waitUntil(timeoutMs = timeoutMs) { !WorkoutPostProcessingCoordinator.hasActiveWork() }
        WorkoutDeletionHelper(context).deleteWorkout(workoutId)
    }

    fun stopTrackingAndDeleteWorkout(
        context: Context,
        workoutId: Long,
        timeoutMs: Long = 10_000L
    ) {
        if (TrainingApplication.isTracking() || TrackerService.isRunning()) {
            context.sendBroadcast(
                Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(context.packageName)
            )
            waitUntil(timeoutMs = timeoutMs) {
                !TrainingApplication.isTracking() &&
                    !TrackerService.isRunning() &&
                    !WorkoutPostProcessingCoordinator.hasActiveWork()
            }
        }
        deleteWorkoutAfterPostProcessing(context = context, workoutId = workoutId, timeoutMs = timeoutMs)
    }
}
