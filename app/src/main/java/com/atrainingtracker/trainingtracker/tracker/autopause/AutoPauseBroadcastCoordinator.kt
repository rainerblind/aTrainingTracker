/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.tracker.autopause

/**
 * Pure-JVM, single-leaf-lock coordinator keeping async `TrackerService` Auto-Pause broadcasts
 * coherent with [AutoPauseManager] and `TrainingApplication` (`REQ-STB-050.1`, `REQ-STB-050.2`).
 * Holds strictly its own intrinsic monitor (never invoking external monitors) for deadlock freedom.
 */
class AutoPauseBroadcastCoordinator {

    /** Pure reconciliation directive applied by `TrackerService` outside this monitor. */
    enum class ReconcileAction { NONE, SYNC_TO_AUTO_PAUSED, SYNC_MANUAL_RESUME }

    private var generation: Long = 0L
    private var pendingPauseGeneration: Long = 0L
    private var pauseDispatchedToMain: Boolean = false
    private var pendingResumeGraceTicks: Int = 0

    /** Returns `true` while a queued or dispatched auto-pause broadcast has not yet settled. */
    @Synchronized
    fun hasPendingPause(): Boolean = pendingPauseGeneration != 0L

    /** Mints a generation immediately before enqueueing `REQUEST_PAUSE_TRACKING` on `mDbExecutor`. */
    @Synchronized
    fun onPauseBroadcastQueued(): Long {
        val gen = ++generation
        pendingPauseGeneration = gen; pauseDispatchedToMain = false; pendingResumeGraceTicks = 0
        return gen
    }

    /** Verifies on `mDbExecutor` whether [expectedGeneration] may still dispatch; marks dispatched or clears stale. */
    @Synchronized
    fun tryAcquirePauseBroadcastDispatch(
        expectedGeneration: Long,
        managerIsAutoPaused: Boolean,
        manualPauseLocked: Boolean
    ): Boolean {
        val valid = expectedGeneration > 0L && pendingPauseGeneration == expectedGeneration
        val canDispatch = valid && managerIsAutoPaused && !manualPauseLocked
        if (canDispatch) {
            pauseDispatchedToMain = true
        } else if (valid) {
            pendingPauseGeneration = 0L; pauseDispatchedToMain = false
        }
        return canDispatch
    }

    /** Clears pending pause tracking when `enqueueAfterInit` or `sendBroadcast` fails for [failedGeneration]. */
    @Synchronized
    fun onPauseBroadcastFailed(failedGeneration: Long) {
        if (pendingPauseGeneration == failedGeneration) { pendingPauseGeneration = 0L; pauseDispatchedToMain = false }
    }

    /** Cancels unexecuted queued pause on resume; returns `true` iff `REQUEST_RESUME_FROM_PAUSED` is needed. */
    @Synchronized
    fun onAutoResumeTriggered(appCurrentlyPaused: Boolean): Boolean {
        val wasDispatched = pauseDispatchedToMain
        generation++; pendingPauseGeneration = 0L; pauseDispatchedToMain = false
        val shouldBroadcast = appCurrentlyPaused || wasDispatched
        pendingResumeGraceTicks = if (shouldBroadcast) 1 else 0
        return shouldBroadcast
    }

    /** Evaluates pre-tick state coherence and bidirectional self-healing with 1-tick symmetric resume grace. */
    @Synchronized
    fun reconcileBeforeTick(
        appIsAutoPaused: Boolean,
        manualPauseLocked: Boolean,
        managerIsAutoPaused: Boolean
    ): ReconcileAction = if (appIsAutoPaused) {
        if (pendingPauseGeneration != 0L) { pendingPauseGeneration = 0L; pauseDispatchedToMain = false }
        when {
            manualPauseLocked || managerIsAutoPaused -> ReconcileAction.NONE
            pendingResumeGraceTicks > 0 -> { pendingResumeGraceTicks--; ReconcileAction.NONE }
            else -> ReconcileAction.SYNC_TO_AUTO_PAUSED
        }
    } else {
        pendingResumeGraceTicks = 0
        if (pendingPauseGeneration == 0L && managerIsAutoPaused && !manualPauseLocked) {
            ReconcileAction.SYNC_MANUAL_RESUME
        } else {
            ReconcileAction.NONE
        }
    }

    /** Invalidates any queued/dispatched auto-pause broadcast and clears pending resume grace. */
    @Synchronized
    fun invalidatePendingPause() {
        generation++; pendingPauseGeneration = 0L; pauseDispatchedToMain = false; pendingResumeGraceTicks = 0
    }
}
