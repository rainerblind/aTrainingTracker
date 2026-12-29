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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Behavioral Compose UI & unit tests verifying that [WorkoutDetailTabsConfigSheet] opens focused on
 * the currently active Workout Details tab (`REQ-UI-408.5`, `TST-UI-371`, `ATT-9713`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutDetailTabsConfigFocusUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleWorkoutData(): WorkoutData = WorkoutData(
        id = 9713L,
        finished = true,
        fileBaseName = "ride_9713.tcx",
        workoutName = "Tabs Focus Ride",
        sportId = 1L,
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1_760_000_000L,
        formattedDate = "26.11.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 11, 26, 9, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 15_000.0,
        maxDisplacement = 6_000.0,
        activeTimeSec = 1800L,
        totalTimeSec = 1820L,
        avgSpeedMps = 8.33,
        ascentMeters = 150L,
        descentMeters = 150L,
        minAltitude = 500.0,
        maxAltitude = 540.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Test
    fun resolveInitialSelectedTabIndex_mapsActiveTabIdAndFallsBackSafely() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS
        assertEquals(0, resolveInitialSelectedTabIndex(defaults, null))
        assertEquals(0, resolveInitialSelectedTabIndex(defaults, "   "))
        assertEquals(0, resolveInitialSelectedTabIndex(defaults, "unknown_tab_id"))
        assertEquals(0, resolveInitialSelectedTabIndex(emptyList(), "tab_zones"))
        assertEquals(1, resolveInitialSelectedTabIndex(defaults, "tab_map_graphs"))
        assertEquals(2, resolveInitialSelectedTabIndex(defaults, "tab_zones"))
        assertEquals(3, resolveInitialSelectedTabIndex(defaults, "tab_power_curve"))
        assertEquals(4, resolveInitialSelectedTabIndex(defaults, "tab_hrv"))
        assertEquals(5, resolveInitialSelectedTabIndex(defaults, "tab_laps_segments"))
        assertEquals(6, resolveInitialSelectedTabIndex(defaults, "tab_pauses"))
    }

    @Test
    fun configSheet_opensFocusedOnActiveTabAndUpdatesFocusOnSubsequentReopen() {
        var tabs by mutableStateOf(WorkoutDetailTabConfig.DEFAULT_TABS)
        var showSheet by mutableStateOf(true)
        var initialTabId by mutableStateOf<String?>("tab_zones")

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                if (showSheet) {
                    WorkoutDetailTabsConfigSheet(
                        tabs = tabs,
                        initialSelectedTabId = initialTabId,
                        onTabsChange = { tabs = it },
                        onResetDefaults = { tabs = WorkoutDetailTabConfig.DEFAULT_TABS },
                        onDismiss = { showSheet = false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Opens focused on tab_zones (not index 0 tab_overview)
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_zones"))
            .assertIsSelected()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .assertIsNotSelected()

        // 2. User switches to another tab inside the sheet (tab_overview), then dismisses
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .assertIsSelected()

        composeTestRule.runOnIdle { showSheet = false }
        composeTestRule.waitForIdle()

        // 3. Reopen from a different active tab (tab_map_graphs) -> opens focused on tab_map_graphs
        composeTestRule.runOnIdle {
            initialTabId = "tab_map_graphs"
            showSheet = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_map_graphs"))
            .assertIsSelected()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_overview"))
            .assertIsNotSelected()

        // 4. Reorder tab_map_graphs down inside sheet, dismiss, reopen from tab_laps_segments -> focuses tab_laps_segments
        val moveDownDesc = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.action_move_down)
        composeTestRule.onNodeWithContentDescription(moveDownDesc).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { showSheet = false }
        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            initialTabId = "tab_laps_segments"
            showSheet = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.tabPill("tab_laps_segments"))
            .assertIsSelected()
    }

    @Test
    fun workoutDetailTabbedContent_reportsCurrentlyActiveTabIdIncludingWhenEmptyTabsHidden() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val mapGraphsTitle = context.getString(R.string.workout_detail_tab_map_graphs)
        val lapsTitle = context.getString(R.string.workout_detail_tab_laps_segments)

        // Omit HRV data so tab_hrv (full index 3) is hidden and tab_laps_segments (full index 4) sits at visible page 3
        val availabilityWithoutHrv = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true,
            hasHrv = false,
            hasLaps = true
        )
        val openedTabIds = mutableListOf<String>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    WorkoutDetailTabbedContent(
                        workoutData = sampleWorkoutData(),
                        tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                        availability = availabilityWithoutHrv,
                        detailPreferences = WorkoutDetailPreferences(),
                        tuningConfig = TuningConfig(),
                        activeScrubPath = null,
                        hasAltitudeData = false,
                        splitChartData = null,
                        selectedLapNr = null,
                        onSelectLapNr = {},
                        hrZoneDistribution = null,
                        powerZoneDistribution = null,
                        effectiveHrZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                        effectivePowerZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                        onHrZoneDisplayModeChange = {},
                        onPowerZoneDisplayModeChange = {},
                        useStatusBarsPadding = false,
                        onClusterClick = null,
                        onEditWorkout = null,
                        headerActions = {},
                        onOpenTabsConfig = {},
                        onOpenTabsConfigForTab = { openedTabIds.add(it) },
                        mapContent = {},
                        mapOverlay = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Switch to Tab 2 ("Map & Graphs") and tap Configure Detail Tabs
        composeTestRule.onNodeWithText(mapGraphsTitle).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutHeaderTestTags.TABS_CONFIG_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("tab_map_graphs"), openedTabIds)

        // Switch to "Laps & Segments" (visible index 3, full config index 4 since HRV is hidden) and tap Configure Detail Tabs
        composeTestRule.onNodeWithText(lapsTitle).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutHeaderTestTags.TABS_CONFIG_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("tab_map_graphs", "tab_laps_segments"), openedTabIds)
    }
}
