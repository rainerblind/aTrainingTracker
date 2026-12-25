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

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented smoke test verifying application context bootstrap, package id,
 * Activity launch, and non-destructive tracking start/stop lifecycle under AndroidJUnit4
 * on an Android runtime / emulator (REQ-PRO-051.2, TST-PRO-051.3, ATT-6737).
 *
 * ASPICE SYS.4 Interface & System Requirement Traceability (ATT-9520, REQ-PRO-140.2):
 * - System Interfaces: SYS-IF-04, SYS-IF-06
 * - SYS.4 Measure: SYS-INT-004
 * - System Requirements: SYSREQ-TRK-005, SYSREQ-TRK-006, SYSREQ-TRK-013
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeAndroidTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @Test
    @Tst("TST-PRO-051.3", "TST-PRO-183.3")
    fun useAppContext() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertNotNull("Target context must not be null", appContext)

        val packageName = appContext.packageName
        assertTrue(
            "Package name must be either debug or release application id. Actual: $packageName",
            packageName == "com.atrainingtracker" || packageName == "com.atrainingtracker.debug"
        )
    }

    @Test
    @Tst("TST-PRO-051.3", "TST-PRO-183.3")
    fun testInstrumentationBootstrap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assertNotNull("Instrumentation registry must provide valid instrumentation", instrumentation)
        assertNotNull("Instrumentation context must be non-null", instrumentation.context)
    }

    @Test
    @Tst("TST-PRO-051.3", "TST-PRO-183.3")
    fun testMainActivityLaunchAndTrackingLifecycle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        assertNotNull("Target context must not be null", appContext)

        val scenario = ActivityScenario.launch(MainActivityWithNavigation::class.java)
        assertNotNull("Activity scenario must launch successfully", scenario)

        scenario.use {
            scenario.onActivity { activity ->
                assertNotNull("MainActivityWithNavigation must not be null", activity)
                assertFalse("MainActivityWithNavigation must not be finishing", activity.isFinishing)
            }

            var syntheticWorkoutId = -1L
            try {
                val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(appContext)
                val startIntent = Intent(TrainingApplication.REQUEST_START_TRACKING)
                    .setPackage(appContext.packageName)
                appContext.sendBroadcast(startIntent)

                val isTrackingOrStarted = AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                    TrainingApplication.isTracking() &&
                        TrackerService.isRunning() &&
                        TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                }
                syntheticWorkoutId = TrainingApplication.getActiveWorkoutID()
                assertTrue(
                    "Application must enter tracking state with new workout ID after start broadcast",
                    isTrackingOrStarted && syntheticWorkoutId > maxExistingWorkoutId
                )

                val stopIntent = Intent(TrainingApplication.REQUEST_STOP_TRACKING)
                    .setPackage(appContext.packageName)
                appContext.sendBroadcast(stopIntent)

                val isStoppedAndDrained = AndroidTestHarness.waitUntil(timeoutMs = 8_000L) {
                    !TrainingApplication.isTracking() &&
                        !TrackerService.isRunning() &&
                        !WorkoutPostProcessingCoordinator.hasActiveWork()
                }
                assertTrue(
                    "Application must return to idle / ready state and drain post-processing after stop",
                    isStoppedAndDrained && !TrainingApplication.isTracking()
                )
            } finally {
                AndroidTestHarness.stopTrackingAndDeleteWorkout(appContext, syntheticWorkoutId)
            }
        }
    }
}
