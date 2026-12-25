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

import android.app.UiAutomation
import android.content.Intent
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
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
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @Test
    @Tst("TST-TST-005.2", "TST-PRO-183.2")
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
                val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(appContext)
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must start before lifecycle stress",
                    AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                    }
                )
                workoutId = TrainingApplication.getActiveWorkoutID()

                // 1. Explicit Activity recreation (simulates config change / process UI rebuild)
                scenario.recreate()
                instrumentation.waitForIdleSync()
                assertTrue(
                    "Recreated Activity must settle in RESUMED state",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
                        var alive = false
                        scenario.onActivity { activity -> alive = !activity.isFinishing && !activity.isDestroyed }
                        alive
                    }
                )

                assertActiveSessionIntact(scenario, workoutId, "after scenario.recreate()")

                // 2. Real Display Portrait -> Landscape -> Portrait orientation switches
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90)
                assertTrue(
                    "Activity must actually enter ORIENTATION_LANDSCAPE",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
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
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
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
                assertTrue(
                    "Activity resources configuration must switch to locale 'de'",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
                        var switched = false
                        scenario.onActivity { activity ->
                            switched = activity.resources.configuration.locales[0].language == "de"
                        }
                        switched
                    }
                )

                assertActiveSessionIntact(scenario, workoutId, "after runtime locale switch to de")
                scenario.onActivity { activity ->
                    assertEquals(
                        "Active configuration primary locale language must be 'de'",
                        "de",
                        activity.resources.configuration.locales[0].language
                    )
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
                AndroidTestHarness.stopTrackingAndDeleteWorkout(appContext, workoutId)
            }
        }
    }

    @Test
    @Tst("TST-TST-005.2", "TST-PRO-183.3")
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
                assertTrue(
                    "Selected drawer destination must become drawer_workouts",
                    AndroidTestHarness.waitUntil(timeoutMs = 4_000L) {
                        var selected = false
                        scenario.onActivity { activity ->
                            selected = activity.selectedFragmentIdForTesting == R.id.drawer_workouts
                        }
                        selected
                    }
                )

                val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(appContext)
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must start before background transition",
                    AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                    }
                )
                workoutId = TrainingApplication.getActiveWorkoutID()

                // Simulate backgrounding (Home button -> onPause + onStop -> Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.CREATED)
                instrumentation.waitForIdleSync()
                assertTrue(
                    "Scenario must settle in CREATED state while backgrounded",
                    AndroidTestHarness.waitUntil(timeoutMs = 4_000L) {
                        scenario.state == Lifecycle.State.CREATED
                    }
                )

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
                assertTrue(
                    "Scenario must return to RESUMED state in foreground",
                    AndroidTestHarness.waitUntil(timeoutMs = 4_000L) {
                        scenario.state == Lifecycle.State.RESUMED
                    }
                )

                assertActiveSessionIntact(scenario, workoutId, "after background -> foreground transition")
                scenario.onActivity { activity ->
                    assertEquals(
                        "Selected drawer destination must survive background -> foreground return",
                        R.id.drawer_workouts,
                        activity.selectedFragmentIdForTesting
                    )
                }
            } finally {
                AndroidTestHarness.stopTrackingAndDeleteWorkout(appContext, workoutId)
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
}
