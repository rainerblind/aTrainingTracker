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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Lifecycle-safe, non-composition coordinator for deferred Aftermath Polar offline retry syncs
 * (`REQ-SET-119.1`, `REQ-SET-119.2`, `ATT-8969`).
 *
 * Owns a [SupervisorJob] + [Dispatchers.IO] [CoroutineScope] independent of Jetpack Compose
 * composition lifetimes so recomposition or banner disposal never cancels in-flight PFTP syncs
 * with `ForgottenCoroutineScopeException`, deduplicates concurrent taps per `workoutId`, and emits
 * completion events so Aftermath view models can refresh HR telemetry graphs.
 */
object PolarRetrySyncCoordinator {

    /**
     * Per-workout reactive UI state for the Aftermath retry sync banner (`REQ-SET-119.1`, `REQ-SET-119.4`).
     */
    data class RetrySyncState(
        val isSyncing: Boolean = false,
        val errorMessage: String? = null,
        val failureReason: PolarSyncFailureReason? = null
    )

    internal const val MAX_STATE_ENTRIES = 64

    private val scopeJob = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + scopeJob)
    private val inFlightWorkoutIds = ConcurrentHashMap.newKeySet<Long>()

    private val _states = MutableStateFlow<Map<Long, RetrySyncState>>(emptyMap())
    val states: StateFlow<Map<Long, RetrySyncState>> = _states.asStateFlow()

    private val _completedWorkoutEvents = MutableSharedFlow<Long>(extraBufferCapacity = 16)
    val completedWorkoutEvents: SharedFlow<Long> = _completedWorkoutEvents.asSharedFlow()

    @VisibleForTesting
    var dispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    var syncExecutorOverride: (suspend (Context, Long, String?) -> Boolean)? = null

    @VisibleForTesting
    var syncResultExecutorOverride: (suspend (Context, Long, String?) -> PolarSyncResult)? = null

    /**
     * Returns the current [RetrySyncState] snapshot for [workoutId].
     */
    fun stateFor(workoutId: Long): RetrySyncState = _states.value[workoutId] ?: RetrySyncState()

    /**
     * Records a non-unreachable stop-time backfill failure (e.g. [PolarSyncFailureReason.TRANSFER_TIMEOUT]
     * or [PolarSyncFailureReason.PROTOCOL_ERROR]) in memory so Aftermath immediately reflects the true
     * failure context without requiring a SQLite schema migration (`ATT-10382`, `REQ-SET-119.4`).
     */
    fun recordStopTimeFailure(workoutId: Long, failureReason: PolarSyncFailureReason?) {
        val isTransferFailure = failureReason != null &&
            failureReason != PolarSyncFailureReason.SENSOR_UNREACHABLE &&
            failureReason != PolarSyncFailureReason.UNKNOWN
        if (workoutId > 0L && isTransferFailure && !inFlightWorkoutIds.contains(workoutId)) {
            _states.update { current ->
                putBounded(
                    current,
                    workoutId,
                    RetrySyncState(
                        isSyncing = false,
                        errorMessage = null,
                        failureReason = failureReason
                    )
                )
            }
        }
    }

    /**
     * Launches an offline Polar sync for [workoutId] on the coordinator's non-composition scope.
     *
     * Concurrent invocations while [workoutId] is already syncing are ignored (`null` returned).
     */
    @Suppress("TooGenericExceptionCaught")
    fun startSync(
        context: Context,
        workoutId: Long,
        polarExerciseId: String?,
        failedMessage: String,
        errorMessageResolver: ((PolarSyncFailureReason) -> String)? = null
    ): Job? {
        if (!inFlightWorkoutIds.add(workoutId)) {
            return null
        }

        val appContext = context.applicationContext
        _states.update { current ->
            putBounded(current, workoutId, RetrySyncState(isSyncing = true, errorMessage = null, failureReason = null))
        }

        return scope.launch(dispatcher) {
            try {
                val result = executePendingSync(appContext, workoutId, polarExerciseId)
                if (result.success) {
                    _states.update { current -> current - workoutId }
                    _completedWorkoutEvents.tryEmit(workoutId)
                } else {
                    val reason = result.failureReason ?: PolarSyncFailureReason.UNKNOWN
                    recordSyncFailure(workoutId, reason, failedMessage, errorMessageResolver)
                }
            } catch (ce: CancellationException) {
                _states.update { current -> putBounded(current, workoutId, RetrySyncState()) }
                throw ce
            } catch (t: Throwable) {
                val reason = PolarSyncFailureClassifier.classifyThrowable(t, connected = false).failureReason
                    ?: PolarSyncFailureReason.UNKNOWN
                recordSyncFailure(workoutId, reason, failedMessage, errorMessageResolver)
            } finally {
                inFlightWorkoutIds.remove(workoutId)
            }
        }
    }

    private fun recordSyncFailure(
        workoutId: Long,
        reason: PolarSyncFailureReason,
        failedMessage: String,
        errorMessageResolver: ((PolarSyncFailureReason) -> String)?
    ) {
        val resolvedMessage = errorMessageResolver?.invoke(reason) ?: failedMessage
        _states.update { current ->
            putBounded(
                current,
                workoutId,
                RetrySyncState(isSyncing = false, errorMessage = resolvedMessage, failureReason = reason)
            )
        }
    }

    private fun putBounded(
        current: Map<Long, RetrySyncState>,
        workoutId: Long,
        state: RetrySyncState
    ): Map<Long, RetrySyncState> {
        val updated = LinkedHashMap<Long, RetrySyncState>(current.size + 1)
        for ((id, existing) in current) {
            if (id != workoutId) {
                updated[id] = existing
            }
        }
        updated[workoutId] = state
        if (updated.size > MAX_STATE_ENTRIES) {
            val iterator = updated.entries.iterator()
            while (updated.size > MAX_STATE_ENTRIES && iterator.hasNext()) {
                val entry = iterator.next()
                if (!entry.value.isSyncing && entry.key != workoutId) {
                    iterator.remove()
                }
            }
        }
        return updated
    }

    /**
     * Clears stored UI sync error/progress state for [workoutId] (e.g., on banner dismiss).
     */
    fun clearState(workoutId: Long) {
        _states.update { current -> current - workoutId }
    }

    private suspend fun executePendingSync(
        appContext: Context,
        workoutId: Long,
        polarExerciseId: String?
    ): PolarSyncResult {
        val typedOverride = syncResultExecutorOverride
        val legacyOverride = syncExecutorOverride
        return when {
            typedOverride != null -> typedOverride(appContext, workoutId, polarExerciseId)
            legacyOverride != null -> if (legacyOverride(appContext, workoutId, polarExerciseId)) {
                PolarSyncResult.SUCCESS
            } else {
                PolarSyncResult.failure(PolarSyncFailureReason.SENSOR_UNREACHABLE)
            }
            PolarVeritySenseOfflineController.isVerityPendingSync(polarExerciseId) ->
                PolarVeritySenseOfflineController.syncPendingWorkoutResult(appContext, workoutId)
            else -> PolarH10OfflineController.syncPendingWorkoutResult(appContext, workoutId)
        }
    }

    /**
     * Cancels active child jobs and clears all test overrides and state maps.
     */
    @VisibleForTesting
    fun resetForTesting() {
        scopeJob.cancelChildren()
        inFlightWorkoutIds.clear()
        _states.value = emptyMap()
        dispatcher = Dispatchers.IO
        syncExecutorOverride = null
        syncResultExecutorOverride = null
    }
}
