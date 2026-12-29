/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui

import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Unit tests verifying event emission, sticky replay, reset semantics, and `@JvmStatic` Java
 * interop on [WorkoutNavigationEvents] (ATT-2337 / REQ-MIG-032 / TST-MIG-029 / REQ-UI-2828.2).
 */
class WorkoutNavigationEventsTest {

    @Before
    fun setUp() {
        WorkoutNavigationEvents.resetNavigateToWorkout()
    }

    @Test
    @Tst("TST-MIG-029")
    fun triggerNavigateToWorkout_emitsTargetWorkoutId() = runTest {
        WorkoutNavigationEvents.triggerNavigateToWorkout(12345L)
        val emittedId = WorkoutNavigationEvents.navigateToWorkout.first()
        assertEquals(12345L, emittedId)
    }

    @Test
    @Tst("TST-MIG-029")
    fun resetNavigateToWorkout_emitsNull() = runTest {
        WorkoutNavigationEvents.triggerNavigateToWorkout(42L)
        assertEquals(42L, WorkoutNavigationEvents.navigateToWorkout.first())

        WorkoutNavigationEvents.resetNavigateToWorkout()
        val emittedId = WorkoutNavigationEvents.navigateToWorkout.first()
        assertNull(emittedId)
    }

    @Test
    @Tst("TST-UI-2828.2")
    fun reset_exposesJvmStaticMethodAndClearsAllFlows() = runTest {
        val resetMethod = WorkoutNavigationEvents::class.java.getMethod("reset")
        assertTrue(
            "WorkoutNavigationEvents.reset() must be @JvmStatic for Java callers",
            Modifier.isStatic(resetMethod.modifiers)
        )

        WorkoutNavigationEvents.triggerEdit(99L)
        assertEquals(99L, WorkoutNavigationEvents.navigateToEdit.first())
        WorkoutNavigationEvents.reset()
        assertNull(WorkoutNavigationEvents.navigateToEdit.first())
    }
}
