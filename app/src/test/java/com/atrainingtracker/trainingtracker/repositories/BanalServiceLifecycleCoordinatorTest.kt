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

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM unit tests for [BanalServiceLifecycleCoordinator] covering normalized route matching,
 * immediate background/non-live/tracking-stop idle teardown, foreground live continuity, and
 * Main-thread-safe `ProcessLifecycleOwner` registration/detachment (`REQ-STB-054`, `TST-STB-054`).
 */
class BanalServiceLifecycleCoordinatorTest {

    @Test
    @Tst("TST-STB-054.3", "TST-STB-054.4")
    fun isLiveSensorRoute_normalizesQueryAndPathVariantsAndIsolatesNonSensorRoutes() {
        val liveRoutes = listOf(
            null,
            "",
            "   ",
            NavRoutes.START_TRACKING,
            NavRoutes.SENSORS,
            " sensors/btle ",
            NavRoutes.MORNING_HRV,
            NavRoutes.MORNING_HRV_PATTERN,
            "morning_hrv?forceFullHrv=true",
            NavRoutes.HRV_TEST,
            NavRoutes.MAP,
            NavRoutes.MAP_PATTERN,
            "map?locationId=42",
            NavRoutes.START_LOCATIONS
        )
        for (route in liveRoutes) {
            assertTrue("Expected live-sensor route for '$route'", BanalServiceLifecycleCoordinator.isLiveSensorRoute(route))
        }

        val nonLiveRoutes = listOf(
            NavRoutes.WORKOUTS,
            NavRoutes.WORKOUTS_PATTERN,
            "workouts?pushed=true&workoutId=99",
            NavRoutes.RACES_EPICS,
            NavRoutes.PERIODS,
            NavRoutes.ROUTES,
            NavRoutes.SEGMENTS,
            NavRoutes.LOCATIONS,
            NavRoutes.LOCATIONS_PATTERN,
            NavRoutes.EQUIPMENT,
            NavRoutes.BIKES,
            NavRoutes.SHOES,
            NavRoutes.SPORT_TYPES,
            NavRoutes.AUTO_PAUSE,
            NavRoutes.TRAINING_ZONES,
            NavRoutes.ATHLETE_PROFILE,
            NavRoutes.ATHLETE_PROFILE_PATTERN,
            NavRoutes.BACKUP_RESTORE,
            NavRoutes.ADVANCED_SETTINGS,
            NavRoutes.TIPS_GUIDE,
            NavRoutes.TRACKING_LAYOUTS,
            NavRoutes.SUPPORTER,
            NavRoutes.SPORTING_JOURNEY,
            NavRoutes.DEVELOPER_MENU,
            NavRoutes.OFFLINE_MAPS
        )
        for (route in nonLiveRoutes) {
            assertFalse("Expected non-sensor route for '$route'", BanalServiceLifecycleCoordinator.isLiveSensorRoute(route))
        }
    }

    @Test
    @Tst("TST-STB-054.3", "TST-STB-054.4")
    fun shouldKeepBanalServiceAlive_enforcesTrackingAndForegroundLiveMatrix() {
        // Active tracking keeps BANALService alive regardless of foreground or route
        assertTrue(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(true, false, NavRoutes.WORKOUTS))
        assertTrue(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(true, true, NavRoutes.WORKOUTS))

        // Idle + background ALWAYS tears down regardless of last route
        assertFalse(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(false, false, NavRoutes.START_TRACKING))
        assertFalse(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(false, false, NavRoutes.SENSORS))

        // Idle + foreground preserves live-sensor routes and tears down non-sensor routes
        assertTrue(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(false, true, NavRoutes.START_TRACKING))
        assertTrue(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(false, true, NavRoutes.SENSORS))
        assertFalse(BanalServiceLifecycleCoordinator.shouldKeepBanalServiceAlive(false, true, NavRoutes.WORKOUTS))
    }

    @Test
    @Tst("TST-STB-054.3")
    fun processLifecycleAndTrackingStop_triggerImmediateTeardownWhenIdleOrBackgrounded() {
        var isTracking = false
        val teardowns = AtomicInteger(0)
        val owner = mockk<LifecycleOwner>(relaxed = true)
        val coordinator = BanalServiceLifecycleCoordinator(
            isTrackingProvider = { isTracking },
            onIdleTeardown = { teardowns.incrementAndGet() }
        )

        // Foreground on START_TRACKING -> ProcessLifecycleOwner.onStop() triggers immediate teardown
        coordinator.onStop(owner)
        assertEquals(1, teardowns.get())
        assertFalse(coordinator.isForegroundSnapshot())

        // Return to foreground -> tracking starts -> backgrounding does NOT tear down
        coordinator.onStart(owner)
        isTracking = true
        coordinator.onStop(owner)
        assertEquals("Active tracking must suppress background teardown", 1, teardowns.get())

        // Notification ACTION_STOP finishes while still backgrounded -> immediate teardown
        isTracking = false
        coordinator.onTrackingStopped()
        assertEquals("Background tracking stop must trigger immediate teardown", 2, teardowns.get())

        // Foreground on START_TRACKING -> tracking stops -> stays alive while on START_TRACKING
        coordinator.onStart(owner)
        coordinator.onRouteChanged(NavRoutes.START_TRACKING)
        coordinator.onTrackingStopped()
        assertEquals("Foreground cockpit must remain alive after stop until route leaves", 2, teardowns.get())

        // Post-workout navigation to WORKOUTS triggers immediate teardown when idle
        coordinator.onRouteChanged(NavRoutes.WORKOUTS_PATTERN)
        assertEquals("Navigating to WORKOUTS when idle must tear down immediately", 3, teardowns.get())
    }

    @Test
    @Tst("TST-STB-054.3")
    fun attachAndDetach_dispatchToMainThreadAndFenceStaleAttachAfterDetach() {
        val mockLifecycle = mockk<Lifecycle>(relaxed = true)
        val queuedMainTasks = mutableListOf<Runnable>()
        val coordinator = BanalServiceLifecycleCoordinator(
            isTrackingProvider = { false },
            onIdleTeardown = {},
            processLifecycleProvider = { mockLifecycle },
            mainThreadDispatcher = { runnable -> queuedMainTasks.add(runnable) }
        )

        // Race: attach() posted off-Main, then detach() called before posted runnable executes
        coordinator.attach()
        coordinator.detach()
        assertEquals("Both attach and detach must dispatch through mainThreadDispatcher", 2, queuedMainTasks.size)
        queuedMainTasks.forEach { it.run() }

        verify(exactly = 0) { mockLifecycle.addObserver(any<LifecycleObserver>()) }
        verify(exactly = 0) { mockLifecycle.removeObserver(any<LifecycleObserver>()) }

        // Normal lifecycle: attach runs -> addObserver once; duplicate attach is idempotent; detach removes once
        queuedMainTasks.clear()
        coordinator.attach()
        coordinator.attach()
        queuedMainTasks.forEach { it.run() }
        verify(exactly = 1) { mockLifecycle.addObserver(coordinator) }

        queuedMainTasks.clear()
        coordinator.detach()
        coordinator.detach()
        queuedMainTasks.forEach { it.run() }
        verify(exactly = 1) { mockLifecycle.removeObserver(coordinator) }
    }
}
