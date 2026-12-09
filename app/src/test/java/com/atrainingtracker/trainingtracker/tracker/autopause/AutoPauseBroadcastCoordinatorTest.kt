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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseBroadcastCoordinator.ReconcileAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [AutoPauseBroadcastCoordinator] (`REQ-STB-050.1`, `REQ-STB-050.2`,
 * `TST-STB-050.1`, `TST-STB-050.2`, `ATT-10323`).
 */
class AutoPauseBroadcastCoordinatorTest {

    @Test
    @Tst("TST-STB-050.1")
    fun delayedPauseBroadcast_suppressesFalseManualResumeAndCancelsWhenStale() {
        val coord = AutoPauseBroadcastCoordinator()

        // 1. Tick N queues REQUEST_PAUSE_TRACKING onto delayed mDbExecutor
        val gen1 = coord.onPauseBroadcastQueued()
        assertTrue(coord.hasPendingPause())

        // Tick N+1 arrives before mDbExecutor drains -> MUST NOT return SYNC_MANUAL_RESUME
        assertEquals(
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = false, manualPauseLocked = false, managerIsAutoPaused = true)
        )
        assertTrue(coord.hasPendingPause())

        // mDbExecutor drains -> acquires dispatch, marks pauseDispatchedToMain
        assertTrue(
            coord.tryAcquirePauseBroadcastDispatch(gen1, managerIsAutoPaused = true, manualPauseLocked = false)
        )
        // Tick arrives before Main Looper runs TrainingApplication.pauseTracking(true) -> STILL NONE
        assertEquals(
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = false, manualPauseLocked = false, managerIsAutoPaused = true)
        )
        // Main Looper delivers pauseTracking(true) -> observed on next tick, clears pending state
        assertEquals(
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = false, managerIsAutoPaused = true)
        )
        assertFalse(coord.hasPendingPause())

        // 2. Motion resumes BEFORE mDbExecutor drains -> cancels queued pause with 0 spurious resume broadcasts
        val gen2 = coord.onPauseBroadcastQueued()
        assertFalse(
            "Pre-drain auto-resume must cancel queued pause without spurious REQUEST_RESUME_FROM_PAUSED",
            coord.onAutoResumeTriggered(appCurrentlyPaused = false)
        )
        assertFalse(coord.hasPendingPause())
        assertFalse(
            "Stale queued pause lambda must be rejected after pre-drain resume",
            coord.tryAcquirePauseBroadcastDispatch(gen2, managerIsAutoPaused = false, manualPauseLocked = false)
        )

        // 3. Motion resumes AFTER mDbExecutor called sendBroadcast (pauseDispatchedToMain) but before Main Looper applied it
        val gen3 = coord.onPauseBroadcastQueued()
        assertTrue(coord.tryAcquirePauseBroadcastDispatch(gen3, managerIsAutoPaused = true, manualPauseLocked = false))
        assertTrue(
            "Post-dispatch auto-resume must emit REQUEST_RESUME_FROM_PAUSED even if appCurrentlyPaused is still false",
            coord.onAutoResumeTriggered(appCurrentlyPaused = false)
        )

        // 4. Manual pause lock / invalidatePendingPause / failure all cancel pending pause cleanly
        val gen4 = coord.onPauseBroadcastQueued()
        assertFalse(coord.tryAcquirePauseBroadcastDispatch(gen4, managerIsAutoPaused = true, manualPauseLocked = true))
        assertFalse(coord.hasPendingPause())

        val gen5 = coord.onPauseBroadcastQueued()
        coord.invalidatePendingPause()
        assertFalse(coord.tryAcquirePauseBroadcastDispatch(gen5, managerIsAutoPaused = true, manualPauseLocked = false))

        val gen6 = coord.onPauseBroadcastQueued()
        coord.onPauseBroadcastFailed(gen6)
        assertFalse(coord.hasPendingPause())
        assertFalse(coord.tryAcquirePauseBroadcastDispatch(gen6, managerIsAutoPaused = true, manualPauseLocked = false))
    }

    @Test
    @Tst("TST-STB-050.2")
    fun externalDesyncSelfHeals_symmetricResumeGraceAvoidsDuplicate_andIdleManualResumePreserved() {
        val coord = AutoPauseBroadcastCoordinator()

        // 1. Criterion 2: external desync (appIsAutoPaused=true, !manualPauseLocked, manager=TRACKING) self-heals immediately
        assertEquals(
            ReconcileAction.SYNC_TO_AUTO_PAUSED,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = false, managerIsAutoPaused = false)
        )
        // Manual pause lock never triggers AUTO_PAUSED self-heal
        assertEquals(
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = true, managerIsAutoPaused = false)
        )

        // 2. Symmetric resume race: after broadcasting REQUEST_RESUME_FROM_PAUSED, 1-tick Main-Looper lag gets grace
        assertTrue(coord.onAutoResumeTriggered(appCurrentlyPaused = true))
        assertEquals(
            "Tick K+1 immediately after resume broadcast must use 1-tick grace (avoid duplicate resume)",
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = false, managerIsAutoPaused = false)
        )
        assertEquals(
            "Tick K+2 still stuck in isAutoPaused=true must self-heal back to AUTO_PAUSED",
            ReconcileAction.SYNC_TO_AUTO_PAUSED,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = false, managerIsAutoPaused = false)
        )

        // Grace clears immediately once appIsAutoPaused becomes false
        assertTrue(coord.onAutoResumeTriggered(appCurrentlyPaused = true))
        assertEquals(
            ReconcileAction.NONE,
            coord.reconcileBeforeTick(appIsAutoPaused = false, manualPauseLocked = false, managerIsAutoPaused = false)
        )
        assertEquals(
            ReconcileAction.SYNC_TO_AUTO_PAUSED,
            coord.reconcileBeforeTick(appIsAutoPaused = true, manualPauseLocked = false, managerIsAutoPaused = false)
        )

        // 3. Idle (!hasPendingPause) preserves REQ-TRK-037.4 SYNC_MANUAL_RESUME when app already resumed
        assertFalse(coord.hasPendingPause())
        assertEquals(
            ReconcileAction.SYNC_MANUAL_RESUME,
            coord.reconcileBeforeTick(appIsAutoPaused = false, manualPauseLocked = false, managerIsAutoPaused = true)
        )
    }
}
