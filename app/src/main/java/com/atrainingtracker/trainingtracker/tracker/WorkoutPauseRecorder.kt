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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseGeoSanitizer
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import java.util.concurrent.ExecutorService

/**
 * Coordinates explicit live pause persistence (`AUTO` / `MANUAL`), nested `AUTO -> MANUAL`
 * transitions, stop-while-paused closure, and `RESUME_SERVICE_RECREATION` crash recovery for
 * `TrackerService` (`REQ-WKO-042.2`, `ATT-9895`).
 *
 * Threading & performance invariants:
 * - All SQLite writes serialize on `TrackerService.mDbExecutor` (never on the Main Thread).
 * - Steady-state active and paused 1-Hz ticks execute an O(1) in-memory comparison with zero
 *   SQLite I/O (`TST-NFR-003`).
 * - Open pause rows (`end_time_ms IS NULL`) remain in SQLite across `onDestroy()` so process kills
 *   re-attach seamlessly on `RESUME_SERVICE_RECREATION`.
 */
internal class WorkoutPauseRecorder internal constructor(
    private val storeFactory: (Context) -> WorkoutPauseStore,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    constructor() : this(
        storeFactory = { ctx ->
            WorkoutPauseStore { WorkoutSummariesDatabaseManager.getInstance(ctx.applicationContext ?: ctx) }
        }
    )

    /**
     * Immutable telemetry snapshot captured on the sampling thread BEFORE `sampleAndWriteToDb()`
     * returns early on paused ticks (`REQ-WKO-042.2`).
     */
    data class TickSnapshot(
        val latitude: Double?,
        val longitude: Double?,
        val distanceM: Double?,
        val isAutoPaused: Boolean,
        val isManualPauseLocked: Boolean,
        val timestampMs: Long,
        val isTracking: Boolean = true
    )

    private val lock = Any()
    private var activeWorkoutId: Long = -1L
    private var activePauseId: Long = -1L
    private var activePauseType: WorkoutPauseType? = null
    private var activePauseStartMs: Long = 0L

    /**
     * Self-dispatches session initialization onto [dbExecutor] so `TrackerService.notifyTrackingStarted`
     * (which may execute on the Main Thread during `RESUME_BY_USER`) never performs SQLite I/O on
     * the Main Thread (`REQ-WKO-042.2`).
     */
    fun onSessionInitializedAsync(
        dbExecutor: ExecutorService?,
        context: Context?,
        workoutId: Long,
        banalService: BANALServiceComm?,
        distanceTotalM: Double
    ) {
        if (context == null || workoutId <= 0L) return
        val isPaused = TrainingApplication.isTracking() &&
            TrainingApplication.isPaused() &&
            (TrainingApplication.isAutoPaused() || TrainingApplication.isManualPauseLocked())
        val snap = captureTick(banalService, distanceTotalM, clockMs())
        val task = Runnable {
            onSessionInitializedSync(context, workoutId, isPaused, snap)
        }
        if (dbExecutor != null && !dbExecutor.isShutdown) {
            runCatching { dbExecutor.execute(task) }
                .onFailure { safeLogWarn("Failed enqueuing pause session init for workoutId=$workoutId", it) }
        }
    }

    /**
     * Synchronous initialization hook executed on `mDbExecutor`. Re-attaches to any pre-kill open
     * pause row (`RESUME_SERVICE_RECREATION`) or opens/closes cleanly according to current state.
     */
    @VisibleForTesting
    internal fun onSessionInitializedSync(
        context: Context?,
        workoutId: Long,
        isPaused: Boolean,
        snapshot: TickSnapshot
    ) {
        if (context == null || workoutId <= 0L) return
        val store = runCatching { storeFactory(context) }.getOrNull() ?: return
        synchronized(lock) {
            if (activeWorkoutId != workoutId) {
                clearInMemoryStateLocked()
                activeWorkoutId = workoutId
            }
            val existingOpen = store.findOpenPause(workoutId)
            val desiredType = if (isPaused) resolvePauseType(snapshot) else null
            reconcileRecoveredStateLocked(store, workoutId, existingOpen, desiredType, snapshot)
        }
    }

    /**
     * Evaluates a 1-Hz tick on `mDbExecutor`. Steady-state ticks execute strictly in memory (`O(1)`).
     */
    fun onTick(
        context: Context?,
        workoutId: Long,
        isPaused: Boolean,
        snapshot: TickSnapshot?
    ) {
        if (context == null || workoutId <= 0L) return
        if (snapshot == null || isTeardownPauseTick(isPaused, snapshot)) return
        val desiredType = if (isPaused) resolvePauseType(snapshot) else null

        synchronized(lock) {
            if (activeWorkoutId != workoutId) {
                clearInMemoryStateLocked()
                activeWorkoutId = workoutId
            }
            // Fast O(1) steady-state exit: zero SQLite I/O when pause state is unchanged
            if (desiredType != activePauseType) {
                runCatching { storeFactory(context) }.getOrNull()?.let { store ->
                    handleStateTransitionLocked(store, workoutId, desiredType, snapshot)
                }
            }
        }
    }

    /**
     * Retroactively opens an [WorkoutPauseType.AUTO] pause row anchored at the pre-debounce
     * [preDebounceSnapshot] timestamp and sanitized coordinates/distance on `mDbExecutor`
     * (`REQ-TRK-111.1`, `ATT-10895`). Idempotent if an `AUTO` pause is already open; never
     * downgrades an active [WorkoutPauseType.MANUAL] pause.
     */
    fun onAutoPauseConfirmed(
        context: Context?,
        workoutId: Long,
        preDebounceSnapshot: TickSnapshot
    ) {
        val store = if (context != null && workoutId > 0L) runCatching { storeFactory(context) }.getOrNull() else null
        if (store == null) return
        synchronized(lock) {
            if (activeWorkoutId != workoutId) {
                clearInMemoryStateLocked()
                activeWorkoutId = workoutId
            }
            if (activePauseType == null) {
                val existingOpen = store.findOpenPause(workoutId)
                if (existingOpen != null) {
                    activePauseId = existingOpen.id
                    activePauseType = existingOpen.pauseType
                    activePauseStartMs = existingOpen.startTimeMs
                } else {
                    openNewPauseLocked(store, workoutId, WorkoutPauseType.AUTO, preDebounceSnapshot)
                }
            }
        }
    }

    /**
     * Retroactively closes the active [WorkoutPauseType.AUTO] pause row at
     * [resumeDebounceStartWallMs] (clamped `>= activePauseStartMs`) on `mDbExecutor`
     * (`REQ-TRK-111.2`, `ATT-10895`). Never closes an active [WorkoutPauseType.MANUAL] pause.
     */
    fun onAutoResumeConfirmed(
        context: Context?,
        workoutId: Long,
        resumeDebounceStartWallMs: Long
    ) {
        val store = if (context != null && workoutId > 0L) runCatching { storeFactory(context) }.getOrNull() else null
        if (store == null) return
        synchronized(lock) {
            if (activeWorkoutId != workoutId) {
                clearInMemoryStateLocked()
                activeWorkoutId = workoutId
            }
            if (activePauseType == null) {
                val existingOpen = store.findOpenPause(workoutId)
                if (existingOpen != null) {
                    activePauseId = existingOpen.id
                    activePauseType = existingOpen.pauseType
                    activePauseStartMs = existingOpen.startTimeMs
                }
            }
            if (activePauseType == WorkoutPauseType.AUTO) {
                val closeMs = maxOf(activePauseStartMs, resumeDebounceStartWallMs)
                if (activePauseId > 0L) {
                    store.closePause(activePauseId, activePauseStartMs, closeMs)
                }
                clearInMemoryStateLocked()
            }
        }
    }

    /**
     * Closes any open pause row in SQLite for [workoutId] prior to `markWorkoutFinishedBlocking()`.
     * Resets in-memory state strictly when [activeWorkoutId] matches [workoutId] so rapid
     * `N -> N+1` restarts on the same service instance never clobber session `N+1`.
     */
    fun onWorkoutStopped(context: Context?, workoutId: Long, stopTimeMs: Long) {
        if (context == null || workoutId <= 0L) return
        val store = runCatching { storeFactory(context) }.getOrNull()
        synchronized(lock) {
            runCatching { store?.closeOpenPausesForWorkout(workoutId, stopTimeMs) }
                .onFailure { safeLogWarn("Error closing open pauses on stop for workoutId=$workoutId", it) }
            if (activeWorkoutId == workoutId) {
                clearInMemoryStateLocked()
                activeWorkoutId = -1L
            }
        }
    }

    private fun reconcileRecoveredStateLocked(
        store: WorkoutPauseStore,
        workoutId: Long,
        existingOpen: com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause?,
        desiredType: WorkoutPauseType?,
        snapshot: TickSnapshot
    ) {
        when {
            existingOpen != null && desiredType == existingOpen.pauseType -> {
                activePauseId = existingOpen.id
                activePauseType = existingOpen.pauseType
                activePauseStartMs = existingOpen.startTimeMs
            }
            existingOpen != null && desiredType == null -> {
                store.closePause(existingOpen.id, existingOpen.startTimeMs, snapshot.timestampMs)
                clearInMemoryStateLocked()
            }
            existingOpen != null && desiredType != null -> {
                store.closePause(existingOpen.id, existingOpen.startTimeMs, snapshot.timestampMs)
                openNewPauseLocked(store, workoutId, desiredType, snapshot)
            }
            desiredType != null -> {
                openNewPauseLocked(store, workoutId, desiredType, snapshot)
            }
            else -> {
                clearInMemoryStateLocked()
            }
        }
    }

    private fun handleStateTransitionLocked(
        store: WorkoutPauseStore,
        workoutId: Long,
        desiredType: WorkoutPauseType?,
        snapshot: TickSnapshot
    ) {
        val currentId = activePauseId
        val currentType = activePauseType
        when {
            currentType == null && desiredType != null -> {
                openNewPauseLocked(store, workoutId, desiredType, snapshot)
            }
            currentType != null && desiredType == null -> {
                if (currentId > 0L) {
                    store.closePause(currentId, activePauseStartMs, snapshot.timestampMs)
                }
                clearInMemoryStateLocked()
            }
            currentType != null && desiredType != null && currentType != desiredType -> {
                val elapsedMs = snapshot.timestampMs - activePauseStartMs
                if (currentId > 0L && elapsedMs < MIN_SPLIT_ELAPSED_MS) {
                    // Upgrade open row in-place to avoid noisy 0-second stub on rapid AUTO -> MANUAL
                    if (store.updateOpenPauseType(currentId, desiredType)) {
                        activePauseType = desiredType
                    }
                } else {
                    if (currentId > 0L) {
                        store.closePause(currentId, activePauseStartMs, snapshot.timestampMs)
                    }
                    openNewPauseLocked(store, workoutId, desiredType, snapshot)
                }
            }
        }
    }

    private fun openNewPauseLocked(
        store: WorkoutPauseStore,
        workoutId: Long,
        pauseType: WorkoutPauseType,
        snapshot: TickSnapshot
    ) {
        val rowId = store.insertOpenPause(
            workoutId = workoutId,
            pauseType = pauseType,
            startTimeMs = snapshot.timestampMs,
            latitude = snapshot.latitude,
            longitude = snapshot.longitude,
            distanceM = snapshot.distanceM
        )
        if (rowId > 0L) {
            activePauseId = rowId
            activePauseType = pauseType
            activePauseStartMs = snapshot.timestampMs
        } else {
            clearInMemoryStateLocked()
        }
    }

    private fun clearInMemoryStateLocked() {
        activePauseId = -1L
        activePauseType = null
        activePauseStartMs = 0L
    }

    private fun isTeardownPauseTick(isPaused: Boolean, snapshot: TickSnapshot): Boolean =
        isPaused && (!snapshot.isTracking || (!snapshot.isAutoPaused && !snapshot.isManualPauseLocked))

    private fun resolvePauseType(snapshot: TickSnapshot): WorkoutPauseType = when {
        snapshot.isManualPauseLocked -> WorkoutPauseType.MANUAL
        snapshot.isAutoPaused -> WorkoutPauseType.AUTO
        else -> WorkoutPauseType.MANUAL
    }

    private fun safeLogWarn(message: String, t: Throwable) {
        try {
            Log.w(TAG, message, t)
        } catch (_: RuntimeException) {
            // Unmocked android.util.Log in plain JVM tests
        }
    }

    companion object {
        private const val TAG = "WorkoutPauseRecorder"
        private const val MIN_SPLIT_ELAPSED_MS = 1_000L

        /**
         * Safely captures current GPS coordinates, distance, and pause flags on the sampling thread
         * before `sampleAndWriteToDb()` returns early on paused ticks (`REQ-WKO-042.2`).
         */
        @JvmStatic
        @JvmOverloads
        fun captureTick(
            banalService: BANALServiceComm?,
            distanceTotalM: Double,
            nowMs: Long = System.currentTimeMillis()
        ): TickSnapshot {
            val rawLat = extractNumericSensor(banalService, SensorType.LATITUDE)
            val rawLng = extractNumericSensor(banalService, SensorType.LONGITUDE)
            val (safeLat, safeLng) = WorkoutPauseGeoSanitizer.sanitizeOrNull(rawLat, rawLng)
            val liveBestDist = extractNumericSensor(banalService, SensorType.DISTANCE_m)?.takeIf { it >= 0.0 }
            val fallbackDist = distanceTotalM.takeIf { it.isFinite() && it >= 0.0 }
            val safeDist = when {
                liveBestDist != null && fallbackDist != null -> maxOf(liveBestDist, fallbackDist)
                else -> liveBestDist ?: fallbackDist
            }
            return TickSnapshot(
                latitude = safeLat,
                longitude = safeLng,
                distanceM = safeDist,
                isAutoPaused = TrainingApplication.isAutoPaused(),
                isManualPauseLocked = TrainingApplication.isManualPauseLocked(),
                timestampMs = nowMs,
                isTracking = TrainingApplication.isTracking()
            )
        }

        private fun extractNumericSensor(banalService: BANALServiceComm?, type: SensorType): Double? {
            if (banalService == null) return null
            return runCatching {
                val data = banalService.getBestSensorData(type)
                (data?.value as? Number)?.toDouble()?.takeIf { it.isFinite() }
            }.getOrNull()
        }
    }
}
