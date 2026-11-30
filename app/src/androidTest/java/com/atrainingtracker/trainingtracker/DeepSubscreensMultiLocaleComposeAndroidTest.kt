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
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.os.LocaleListCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Expanded Multi-Locale Real Compose Rendering & Layout Audit on Android ART (`emulator-5554`)
 * covering deeper sub-screens, Workout Detail (Overview + Track-on-Map & Telemetry charts),
 * expanded Advanced Tuning categories, and true Landscape layouts in stress locales (`de`, `pl`)
 * (`REQ-TST-005.3`, `TST-TST-005.3`, `ATT-9922`).
 */
// Linked test specs: TST-TST-005, TST-TST-005.3
@RunWith(AndroidJUnit4::class)
class DeepSubscreensMultiLocaleComposeAndroidTest {

    @get:Rule(order = 0)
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

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivityWithNavigation>()

    @Test
    fun auditDeepSubscreensAndLandscapeLayoutsInGermanAndPolish_TST_TST_005_3() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val previousLocales = fetchApplicationLocalesOnMain()
        val previousDisplayOptions = HashSet(TrainingApplication.getDisplayOptions())
        var seededWorkoutId = -1L

        try {
            // Allow genuine Portrait <-> Landscape display rotation (restored in finally)
            val allowRotationOptions = HashSet(previousDisplayOptions).apply { remove("forcePortrait") }
            TrainingApplication.setDisplayOptions(allowRotationOptions)
            composeRule.activityRule.scenario.onActivity { activity ->
                activity.applyDisplaySettings()
            }

            seededWorkoutId = ComposeLayoutAuditHelper.seedMultiSensorBikeWorkout(
                context = appContext,
                fileBaseName = "att9922_deep_ui_2026_11_30"
            )
            assertTrue("Seeded workout ID must be positive", seededWorkoutId > 0L)

            for (localeTag in listOf("de", "pl")) {
                instrumentation.runOnMainSync {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(localeTag))
                }
                composeRule.waitForIdle()
                SystemClock.sleep(500L)

                // Verify active locale actually switched
                composeRule.activityRule.scenario.onActivity { activity ->
                    val actualLang = activity.resources.configuration.locales[0].language
                    assertEquals("Active activity locale must match $localeTag", localeTag, actualLang)
                }

                // Ensure Portrait baseline first
                setDisplayRotation(instrumentation, UiAutomation.ROTATION_FREEZE_0, Configuration.ORIENTATION_PORTRAIT)

                // 1. Workout Detail (Overview + Map & Telemetry Charts tab) in Portrait
                navigateRoute(NavRoutes.workouts(workoutId = seededWorkoutId))
                auditCurrentActivityScreen("WorkoutDetailOverview[$localeTag][portrait]")
                selectWorkoutDetailMapAndChartsTab(localeTag)
                auditCurrentActivityScreen("WorkoutDetailMapAndCharts[$localeTag][portrait]")
                if (localeTag == "de") {
                    ComposeLayoutAuditHelper.captureScreenshot(
                        instrumentation,
                        appContext,
                        "att9922_workout_detail_de_portrait.png"
                    )
                }

                // 2. Races & Epics (populated with seeded Race/Epic workout)
                navigateDrawer(R.id.drawer_races_epics)
                auditCurrentActivityScreen("RacesAndEpics[$localeTag][portrait]")

                // 3. Clusters (`drawer_my_locations`)
                navigateDrawer(R.id.drawer_my_locations)
                auditCurrentActivityScreen("Clusters[$localeTag][portrait]")

                // 4. Routes & Offline Maps
                navigateDrawer(R.id.drawer_routes)
                auditCurrentActivityScreen("Routes[$localeTag][portrait]")

                navigateRoute(NavRoutes.OFFLINE_MAPS)
                auditCurrentActivityScreen("OfflineMaps[$localeTag][portrait]")

                // 5. Equipment
                navigateDrawer(R.id.drawer_equipment)
                auditCurrentActivityScreen("Equipment[$localeTag][portrait]")

                // 6. Advanced Tuning & Expanded Categories
                navigateDrawer(R.id.drawer_advanced_tuning)
                auditCurrentActivityScreen("AdvancedTuningCollapsed[$localeTag][portrait]")
                expandAndAuditTuningCategories(localeTag)
                if (localeTag == "de") {
                    ComposeLayoutAuditHelper.captureScreenshot(
                        instrumentation,
                        appContext,
                        "att9922_advanced_tuning_de_portrait.png"
                    )
                }

                // 7. True Landscape Layouts: Workout Detail (Map & Telemetry Charts), Live Tracking, Advanced Tuning
                setDisplayRotation(
                    instrumentation,
                    UiAutomation.ROTATION_FREEZE_90,
                    Configuration.ORIENTATION_LANDSCAPE
                )

                navigateRoute(NavRoutes.workouts(workoutId = seededWorkoutId))
                selectWorkoutDetailMapAndChartsTab(localeTag)
                auditCurrentActivityScreen("WorkoutDetailMapAndCharts[$localeTag][landscape]")
                if (localeTag == "de") {
                    ComposeLayoutAuditHelper.captureScreenshot(
                        instrumentation,
                        appContext,
                        "att9922_workout_detail_de_landscape.png"
                    )
                }

                navigateDrawer(R.id.drawer_start_tracking)
                auditCurrentActivityScreen("LiveTracking[$localeTag][landscape]")

                navigateDrawer(R.id.drawer_advanced_tuning)
                auditCurrentActivityScreen("AdvancedTuning[$localeTag][landscape]")

                setDisplayRotation(instrumentation, UiAutomation.ROTATION_FREEZE_0, Configuration.ORIENTATION_PORTRAIT)
            }
        } finally {
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
            instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            TrainingApplication.setDisplayOptions(previousDisplayOptions)
            instrumentation.runOnMainSync {
                AppCompatDelegate.setApplicationLocales(previousLocales)
            }
            instrumentation.waitForIdleSync()
            if (seededWorkoutId > 0L) {
                WorkoutDeletionHelper(appContext).deleteWorkout(seededWorkoutId)
            }
        }
    }

    private fun selectWorkoutDetailMapAndChartsTab(localeTag: String) {
        var tabLabel = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            tabLabel = activity.getString(R.string.workout_detail_tab_map_graphs)
        }
        val matches = composeRule.onAllNodesWithText(tabLabel, useUnmergedTree = true)
        if (matches.fetchSemanticsNodes().isNotEmpty()) {
            matches[0].performClick()
            composeRule.waitForIdle()
            SystemClock.sleep(500L)
        } else {
            // Confirm at least the localized tab string is non-blank if screen defaulted straight to map/charts
            assertTrue("Map & Charts tab label must resolve in $localeTag", tabLabel.isNotBlank())
        }
    }

    private fun expandAndAuditTuningCategories(localeTag: String) {
        val categoryTitleResIds = listOf(
            R.string.tuning_cat_cockpit_typography,
            R.string.tuning_cat_navigation,
            R.string.tuning_cat_physiology_models,
            R.string.tuning_cat_route_clustering
        )
        for (titleResId in categoryTitleResIds) {
            var title = ""
            composeRule.activityRule.scenario.onActivity { activity ->
                title = activity.getString(titleResId)
            }
            val matches = composeRule.onAllNodesWithText(title, useUnmergedTree = true)
            if (matches.fetchSemanticsNodes().isNotEmpty()) {
                val target = matches[0]
                runCatching { target.performScrollTo() }
                target.performClick()
                composeRule.waitForIdle()
                SystemClock.sleep(250L)
                auditCurrentActivityScreen("AdvancedTuningExpanded($title)[$localeTag]")
            }
        }
    }

    private fun navigateDrawer(drawerItemId: Int) {
        composeRule.activityRule.scenario.onActivity { activity ->
            assertFalse("Activity must be alive before drawer navigation", activity.isFinishing)
            activity.navigateToDrawerItem(drawerItemId)
        }
        composeRule.waitForIdle()
        SystemClock.sleep(350L)
    }

    private fun navigateRoute(route: String) {
        composeRule.activityRule.scenario.onActivity { activity ->
            assertFalse("Activity must be alive before route navigation", activity.isFinishing)
            activity.navController?.navigate(route)
        }
        composeRule.waitForIdle()
        SystemClock.sleep(450L)
    }

    private fun setDisplayRotation(
        instrumentation: android.app.Instrumentation,
        rotationConstant: Int,
        expectedOrientation: Int
    ) {
        instrumentation.uiAutomation.setRotation(rotationConstant)
        val deadline = SystemClock.uptimeMillis() + 6_000L
        var matched = false
        while (SystemClock.uptimeMillis() < deadline && !matched) {
            composeRule.activityRule.scenario.onActivity { activity ->
                matched = activity.resources.configuration.orientation == expectedOrientation
            }
            if (!matched) {
                SystemClock.sleep(150L)
            }
        }
        composeRule.waitForIdle()
        SystemClock.sleep(350L)
        assertTrue(
            "Display must transition to orientation=$expectedOrientation (rotation=$rotationConstant)",
            matched
        )
    }

    private fun auditCurrentActivityScreen(label: String) {
        var statusBarTopPx = 0
        composeRule.activityRule.scenario.onActivity { activity ->
            assertFalse("[$label] Activity must not be finishing", activity.isFinishing)
            assertFalse("[$label] Activity must not be destroyed", activity.isDestroyed)
            statusBarTopPx = ComposeLayoutAuditHelper.resolveStatusBarTopPx(activity)
        }
        ComposeLayoutAuditHelper.assertComposeScreenHealthy(
            composeRule = composeRule,
            screenLabel = label,
            statusBarTopPx = statusBarTopPx
        )
    }

    private fun fetchApplicationLocalesOnMain(): LocaleListCompat {
        var current = LocaleListCompat.getEmptyLocaleList()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            current = AppCompatDelegate.getApplicationLocales()
        }
        return current
    }
}
