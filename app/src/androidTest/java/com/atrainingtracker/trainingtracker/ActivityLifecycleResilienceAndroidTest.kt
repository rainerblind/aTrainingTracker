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
import android.app.UiAutomation
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Android Lifecycle & Configuration-Change Resilience instrumented verification on Android ART:
 * verifies active tracking and UI navigation state survive Activity recreation, Portrait<->Landscape
 * orientation rotation, runtime locale switch (`en` -> `de` -> restore), and background-to-foreground
 * transitions without crashes, ANRs, or session loss (`REQ-TST-005.2`, `TST-TST-005.2`, `ATT-9922`).
 */
// Linked test specs: TST-TST-005, TST-TST-005.2
@RunWith(AndroidJUnit4::class)
class ActivityLifecycleResilienceAndroidTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }

    @Test
    fun activeTrackingSurvivesRecreationRotationAndLocaleSwitch_TST_TST_005_2() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val previousLocales = fetchApplicationLocalesOnMain()
        val previousDisplayOptions = HashSet(TrainingApplication.getDisplayOptions())
        var workoutId = -1L

        // Allow genuine Portrait <-> Landscape rotation during this test (restored in finally)
        val allowRotationOptions = HashSet(previousDisplayOptions).apply { remove("forcePortrait") }
        TrainingApplication.setDisplayOptions(allowRotationOptions)

        ActivityScenario.launch(MainActivityWithNavigation::class.java).use { scenario ->
            try {
                // Start active tracking
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must start before lifecycle stress",
                    waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > 0L
                    }
                )
                workoutId = TrainingApplication.getActiveWorkoutID()

                // 1. Explicit Activity recreation (simulates config change / process UI rebuild)
                scenario.recreate()
                instrumentation.waitForIdleSync()
                SystemClock.sleep(350L)

                assertActiveSessionIntact(scenario, workoutId, "after scenario.recreate()")

                // 2. Real Display Portrait -> Landscape -> Portrait orientation switches
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90)
                assertTrue(
                    "Activity must actually enter ORIENTATION_LANDSCAPE",
                    waitUntil(timeoutMs = 5_000L) {
                        var isLand = false
                        scenario.onActivity { activity ->
                            isLand = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        }
                        isLand
                    }
                )
                assertActiveSessionIntact(scenario, workoutId, "in ORIENTATION_LANDSCAPE")

                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
                assertTrue(
                    "Activity must return to ORIENTATION_PORTRAIT",
                    waitUntil(timeoutMs = 5_000L) {
                        var isPort = false
                        scenario.onActivity { activity ->
                            isPort = activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
                        }
                        isPort
                    }
                )
                assertActiveSessionIntact(scenario, workoutId, "back in ORIENTATION_PORTRAIT")

                // 3. Runtime locale switch -> German (`de`) while tracking remains active
                instrumentation.runOnMainSync {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("de"))
                }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(600L)

                assertActiveSessionIntact(scenario, workoutId, "after runtime locale switch to de")
                scenario.onActivity { activity ->
                    val startLabel = activity.getString(R.string.Start)
                    assertTrue("Localized label must be non-blank after locale switch", startLabel.isNotBlank())
                }
            } finally {
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
                TrainingApplication.setDisplayOptions(previousDisplayOptions)
                instrumentation.runOnMainSync {
                    AppCompatDelegate.setApplicationLocales(previousLocales)
                }
                instrumentation.waitForIdleSync()
                stopTrackingAndDeleteSyntheticWorkout(appContext, workoutId)
            }
        }
    }

    @Test
    fun activeTrackingAndDestinationSurviveBackgroundToForegroundTransition_TST_TST_005_2() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        var workoutId = -1L

        ActivityScenario.launch(MainActivityWithNavigation::class.java).use { scenario ->
            try {
                // Navigate to a non-default destination (Workouts) before starting tracking
                scenario.onActivity { activity ->
                    activity.navigateToDrawerItem(R.id.drawer_workouts)
                }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(250L)

                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must start before background transition",
                    waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > 0L
                    }
                )
                workoutId = TrainingApplication.getActiveWorkoutID()

                // Simulate backgrounding (Home button -> onPause + onStop -> Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.CREATED)
                instrumentation.waitForIdleSync()
                SystemClock.sleep(500L)

                assertTrue(
                    "TrackerService must stay running while Activity is in background",
                    TrackerService.isRunning()
                )
                assertTrue(
                    "TrainingApplication must remain in tracking state while in background",
                    TrainingApplication.isTracking()
                )
                assertEquals(
                    "Active workout ID must remain unchanged in background",
                    workoutId,
                    TrainingApplication.getActiveWorkoutID()
                )

                // Simulate returning to foreground (onStart + onResume -> Lifecycle.State.RESUMED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                instrumentation.waitForIdleSync()
                SystemClock.sleep(350L)

                assertActiveSessionIntact(scenario, workoutId, "after background -> foreground transition")
                scenario.onActivity { activity ->
                    assertEquals(
                        "Selected drawer destination must survive background -> foreground return",
                        R.id.drawer_workouts,
                        activity.selectedFragmentIdForTesting
                    )
                }
            } finally {
                stopTrackingAndDeleteSyntheticWorkout(appContext, workoutId)
            }
        }
    }

    private fun assertActiveSessionIntact(
        scenario: ActivityScenario<MainActivityWithNavigation>,
        expectedWorkoutId: Long,
        phase: String
    ) {
        assertTrue("TrackerService must remain running $phase", TrackerService.isRunning())
        assertTrue("TrainingApplication must remain tracking $phase", TrainingApplication.isTracking())
        assertEquals(
            "Active workout ID must remain unchanged $phase",
            expectedWorkoutId,
            TrainingApplication.getActiveWorkoutID()
        )
        scenario.onActivity { activity ->
            assertFalse("Activity must not be finishing $phase", activity.isFinishing)
            assertFalse("Activity must not be destroyed $phase", activity.isDestroyed)
        }
    }

    private fun fetchApplicationLocalesOnMain(): LocaleListCompat {
        var current = LocaleListCompat.getEmptyLocaleList()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            current = AppCompatDelegate.getApplicationLocales()
        }
        return current
    }

    private fun stopTrackingAndDeleteSyntheticWorkout(context: android.content.Context, workoutId: Long) {
        if (TrainingApplication.isTracking() || TrackerService.isRunning()) {
            context.sendBroadcast(
                Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(context.packageName)
            )
            waitUntil(timeoutMs = 8_000L) {
                !TrainingApplication.isTracking() &&
                    !TrackerService.isRunning() &&
                    !WorkoutPostProcessingCoordinator.hasActiveWork()
            }
        }
        if (workoutId > 0L) {
            WorkoutDeletionHelper(context).deleteWorkout(workoutId)
        }
    }

    private fun waitUntil(timeoutMs: Long, pollMs: Long = 100L, predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return true
            SystemClock.sleep(pollMs)
        }
        return predicate()
    }
}
