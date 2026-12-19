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

import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies [StoppingWorkoutStateCoordinator] UI & non-UI stop synchronization, early-stop
 * immediate clearing (`!trackerWasRunning`), route-exit clearing, generation-gated post-finish
 * grace, abort clearing, and `10 s` fail-safe watchdog (`REQ-TRK-109.3`, `TST-TRK-109.3`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoppingWorkoutStateCoordinatorTest {

    @Test
    @Tst("TST-TRK-109.3")
    fun testStoppingState_nonUiStopEarlyStopGenerationGraceAndWatchdog_tstTrk109_3() = runTest {
        var clearAppCalls = 0
        val coordinator = StoppingWorkoutStateCoordinator(
            scope = this,
            stopTimeoutMs = 10_000L,
            postFinishGraceMs = 400L,
            onClearAppStoppingState = { clearAppCalls++ }
        )

        // 1. UI optimistic stop followed by !trackerWasRunning (READY + appIsStopping=false) clears immediately
        coordinator.onForegroundRouteChanged(NavRoutes.START_TRACKING)
        coordinator.markStoppingRequested()
        assertTrue(coordinator.isStoppingWorkout.value)
        coordinator.onTrackingModeChanged(TrackingMode.READY, appIsStopping = false)
        assertFalse("Optimistic stop must clear immediately when !trackerWasRunning", coordinator.isStoppingWorkout.value)

        // 2. Non-UI stop (Notification/Wear/Alert) arms stopping when READY && appIsStopping=true
        coordinator.onTrackingModeChanged(TrackingMode.READY, appIsStopping = true)
        assertTrue("Non-UI stop must arm stopping state", coordinator.isStoppingWorkout.value)

        // 3. onTrackingFinished while on START_TRACKING holds for 400 ms grace then clears
        coordinator.onTrackingFinished()
        assertTrue("Grace window must keep saving indicator briefly while navigation commits", coordinator.isStoppingWorkout.value)
        advanceTimeBy(399L)
        runCurrent()
        assertTrue(coordinator.isStoppingWorkout.value)
        advanceTimeBy(2L)
        runCurrent()
        assertFalse("Grace window must clear stopping state after 400 ms", coordinator.isStoppingWorkout.value)

        // 4. Route exit off START_TRACKING clears immediately (0 ms wait)
        coordinator.markStoppingRequested()
        coordinator.onTrackingFinished()
        assertTrue(coordinator.isStoppingWorkout.value)
        coordinator.onForegroundRouteChanged(NavRoutes.WORKOUTS_PATTERN)
        assertFalse("Leaving START_TRACKING must clear stopping state immediately", coordinator.isStoppingWorkout.value)

        // 5. onTrackingFinished while already off START_TRACKING uses 0 ms grace
        coordinator.markStoppingRequested()
        coordinator.onTrackingFinished()
        assertFalse("Off-START_TRACKING finish must clear with 0 ms grace", coordinator.isStoppingWorkout.value)

        // 6. Generation-gated grace prevents stale finish from clearing a subsequent stop
        coordinator.onForegroundRouteChanged(NavRoutes.START_TRACKING)
        coordinator.markStoppingRequested()
        coordinator.onTrackingFinished() // arms 400 ms grace for gen N
        advanceTimeBy(150L)
        runCurrent()
        coordinator.onTrackingModeChanged(TrackingMode.TRACKING, appIsStopping = false)
        assertFalse(coordinator.isStoppingWorkout.value)
        coordinator.markStoppingRequested() // arms gen N+2
        advanceTimeBy(300L) // past original 400 ms deadline
        runCurrent()
        assertTrue("Stale grace from previous session must never clear new stop", coordinator.isStoppingWorkout.value)

        // 7. onTrackingAborted clears both UI and app state
        coordinator.onTrackingAborted()
        assertFalse(coordinator.isStoppingWorkout.value)
        assertEquals(1, clearAppCalls)

        // 8. 10 s fail-safe watchdog clears both UI and app state if broadcasts are lost
        coordinator.markStoppingRequested()
        assertTrue(coordinator.isStoppingWorkout.value)
        advanceTimeBy(9_999L)
        runCurrent()
        assertTrue(coordinator.isStoppingWorkout.value)
        advanceTimeBy(2L)
        runCurrent()
        assertFalse("10 s watchdog must clear stuck saving state", coordinator.isStoppingWorkout.value)
        assertEquals(2, clearAppCalls)
    }
}
