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
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deterministic multi-screen navigation and tracking click-through instrumented verification
 * executed per OS/AVD and per active locale during the Multi-OS & 9-Language Emulator Sweep
 * (REQ-PRO-135.5, TST-PRO-135.5, ATT-8222; extended under REQ-TST-005.3, TST-TST-005.3, ATT-9922;
 * hardened under REQ-PRO-183.2, ATT-10283).
 */
@RunWith(AndroidJUnit4::class)
class MultiLocaleUiSweepAndroidTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Test
    @Tst("TST-PRO-135.5", "TST-TST-005.3", "TST-PRO-183.2")
    fun sweepCoreScreensAndTrackingLifecycle_withoutCrashing_TST_PRO_135_5() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        assertNotNull("Target context must be non-null", appContext)

        // Verify localized core labels resolve cleanly in the active system/app locale
        assertTrue(appContext.getString(R.string.Start).isNotBlank())
        assertTrue(appContext.getString(R.string.Pause).isNotBlank())
        assertTrue(appContext.getString(R.string.Stop).isNotBlank())

        val drawerScreens = listOf(
            R.id.drawer_start_tracking,
            R.id.drawer_workouts,
            R.id.drawer_races_epics,
            R.id.drawer_periods,
            R.id.drawer_morning_hrv,
            R.id.drawer_my_locations,
            R.id.drawer_routes,
            R.id.drawer_equipment,
            R.id.drawer_my_sensors,
            R.id.drawer_sport_types,
            R.id.drawer_start_locations,
            R.id.drawer_advanced_tuning,
            R.id.drawer_units,
            R.id.drawer_display_settings,
            R.id.drawer_backup_restore
        )

        ActivityScenario.launch(MainActivityWithNavigation::class.java).use { scenario ->
            for (drawerId in drawerScreens) {
                var statusBarTopPx = 0
                scenario.onActivity { activity ->
                    assertFalse("Activity must stay alive before navigating", activity.isFinishing)
                    activity.navigateToDrawerItem(drawerId)
                    statusBarTopPx = ComposeLayoutAuditHelper.resolveStatusBarTopPx(activity)
                }
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    ComposeLayoutAuditHelper.hasVisibleTextNodes(composeRule)
                }
                composeRule.waitForIdle()
                scenario.onActivity { activity ->
                    assertFalse("Activity must remain healthy after navigating to $drawerId", activity.isFinishing)
                }
                ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                    composeRule = composeRule,
                    screenLabel = "SweepDrawer[$drawerId]",
                    statusBarTopPx = statusBarTopPx
                )
                if (NavRoutes.toSettingsBottomSheetType(drawerId) != null) {
                    scenario.onActivity { activity ->
                        activity.onBackPressedDispatcher.onBackPressed()
                    }
                    composeRule.waitForIdle()
                }
            }

            // Exercise pushed Offline Maps route and return cleanly to Start Tracking
            var offlineMapsStatusBarPx = 0
            scenario.onActivity { activity ->
                activity.navController?.navigate(NavRoutes.OFFLINE_MAPS)
                offlineMapsStatusBarPx = ComposeLayoutAuditHelper.resolveStatusBarTopPx(activity)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ComposeLayoutAuditHelper.hasVisibleTextNodes(composeRule)
            }
            composeRule.waitForIdle()
            scenario.onActivity { activity ->
                assertFalse("Activity must remain healthy on Offline Maps", activity.isFinishing)
            }
            ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                composeRule = composeRule,
                screenLabel = "SweepRoute[OfflineMaps]",
                statusBarTopPx = offlineMapsStatusBarPx
            )

            var startTrackingStatusBarPx = 0
            scenario.onActivity { activity ->
                activity.navigateToDrawerItem(R.id.drawer_start_tracking)
                startTrackingStatusBarPx = ComposeLayoutAuditHelper.resolveStatusBarTopPx(activity)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ComposeLayoutAuditHelper.hasVisibleTextNodes(composeRule)
            }
            composeRule.waitForIdle()
            ComposeLayoutAuditHelper.assertComposeScreenHealthy(
                composeRule = composeRule,
                screenLabel = "SweepDrawer[StartTrackingReturn]",
                statusBarTopPx = startTrackingStatusBarPx
            )

            // Exercise non-destructive Start -> Pause -> Stop tracking lifecycle
            var syntheticWorkoutId = -1L
            try {
                val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(appContext)
                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_START_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must start with a newly created workout ID during sweep",
                    AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                    }
                )
                syntheticWorkoutId = TrainingApplication.getActiveWorkoutID()

                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_PAUSE_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking must transition to TrackingMode.PAUSED after REQUEST_PAUSE_TRACKING",
                    AndroidTestHarness.waitUntil(timeoutMs = 5_000L) {
                        TrainingApplication.getTrackingMode() == TrackingMode.PAUSED &&
                            TrainingApplication.isPaused()
                    }
                )
                assertEquals(
                    "TrackingMode must equal TrackingMode.PAUSED",
                    TrackingMode.PAUSED,
                    TrainingApplication.getTrackingMode()
                )
                if (syntheticWorkoutId <= 0L) {
                    syntheticWorkoutId = TrainingApplication.getActiveWorkoutID()
                }

                appContext.sendBroadcast(
                    Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(appContext.packageName)
                )
                assertTrue(
                    "Tracking and post-processing must stop cleanly",
                    AndroidTestHarness.waitUntil(timeoutMs = 8_000L) {
                        !TrainingApplication.isTracking() &&
                            !TrackerService.isRunning() &&
                            !WorkoutPostProcessingCoordinator.hasActiveWork()
                    }
                )
                assertFalse("Tracking must stop cleanly", TrainingApplication.isTracking())
            } finally {
                AndroidTestHarness.stopTrackingAndDeleteWorkout(appContext, syntheticWorkoutId)
            }
        }
    }
}
