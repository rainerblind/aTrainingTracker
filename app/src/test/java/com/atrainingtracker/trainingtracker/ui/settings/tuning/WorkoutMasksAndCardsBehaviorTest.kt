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
 */

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigTestTags
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [WorkoutMasksAndCardsSection] verifying that the Details
 * Zone Card Display Mode selector follows [WorkoutDetailTabConfig] (`ZONES` / `GRADE_DISTRIBUTION`)
 * rather than legacy `WorkoutDetailPreferences.showZoneAnalysis`
 * (`ATT-8079` / `REQ-UI-2787.4` / `TST-UI-2787.4`).
 *
 * Strictly performs zero `src/main` file reads (`REQ-PRO-049.1`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-xxhdpi")
class WorkoutMasksAndCardsBehaviorTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `TST-UI-2787_4 detailZoneSelectorFollowsDetailTabsRegardlessOfLegacyShowZoneAnalysis`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zoneLabel = context.getString(R.string.settings_zone_card_display_mode_title)

        val tabsWithZones = listOf(
            WorkoutDetailTabConfig(
                id = "tab_zones",
                preset = WorkoutDetailTabPreset.ZONES,
                sections = listOf(WorkoutDetailSectionType.ZONES)
            )
        )
        val tabsWithGradeOnly = listOf(
            WorkoutDetailTabConfig(
                id = "tab_zones",
                preset = WorkoutDetailTabPreset.ZONES,
                sections = listOf(WorkoutDetailSectionType.GRADE_DISTRIBUTION)
            )
        )
        val tabsWithoutZonesOrGrade = listOf(
            WorkoutDetailTabConfig(
                id = "tab_overview",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                sections = listOf(WorkoutDetailSectionType.DETAILS)
            )
        )

        var currentTabs by mutableStateOf(tabsWithZones)
        var currentDetailPrefs by mutableStateOf(WorkoutDetailPreferences(showZoneAnalysis = false))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WorkoutMasksAndCardsSection(
                    workoutCardPrefs = WorkoutCardSectionPreferences(showZoneAnalysis = false),
                    onWorkoutCardPrefsChange = {},
                    workoutDetailPrefs = currentDetailPrefs,
                    onWorkoutDetailPrefsChange = {},
                    detailTabs = currentTabs
                )
            }
        }

        // Legacy showZoneAnalysis = false, but ZONES is in detailTabs -> selector MUST be visible
        composeTestRule.onNodeWithText(zoneLabel).assertIsDisplayed()

        // Only GRADE_DISTRIBUTION is in detailTabs -> selector MUST still be visible
        currentTabs = tabsWithGradeOnly
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(zoneLabel).assertIsDisplayed()

        // Legacy showZoneAnalysis = true, but neither ZONES nor GRADE_DISTRIBUTION is in detailTabs -> hidden
        currentTabs = tabsWithoutZonesOrGrade
        currentDetailPrefs = WorkoutDetailPreferences(showZoneAnalysis = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(zoneLabel).assertDoesNotExist()
    }

    @Test
    @Tst("TST-SET-157.4")
    fun activeCardCount_includesShowHrvMatchingAll14Sections_tstSet157_4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baseOff = WorkoutCardSectionPreferences(
            showRpeAndFeel = false, showDetails = false, showDescription = false, showExtrema = false,
            showLaps = false, showStrava = false, showMapPreview = false, showElevationProfile = false,
            showTelemetryCharts = false, showZoneAnalysis = false, showGradeDistribution = false,
            showHrv = false, showExportStatus = false, showPhotos = false
        )
        var prefs by mutableStateOf(baseOff)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WorkoutMasksAndCardsSection(
                    workoutCardPrefs = prefs,
                    onWorkoutCardPrefsChange = { prefs = it },
                    detailTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                    onDetailTabsChange = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_card_reorder_toggle, 0)).assertIsDisplayed()

        prefs = baseOff.copy(showHrv = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_card_reorder_toggle, 1)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-SET-157.2")
    fun stagedDetailTabs_routesResetToStagedCallbackWithoutImmediatePersistence_tstSet157_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var resetInvoked = false
        val customTabs = listOf(
            WorkoutDetailTabConfig(
                id = "tab_custom",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                sections = listOf(WorkoutDetailSectionType.DETAILS)
            )
        )
        var stagedTabs by mutableStateOf(customTabs)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WorkoutMasksAndCardsSection(
                    workoutCardPrefs = WorkoutCardSectionPreferences(),
                    onWorkoutCardPrefsChange = {},
                    detailTabs = stagedTabs,
                    onDetailTabsChange = { stagedTabs = it },
                    onResetDetailTabs = {
                        resetInvoked = true
                        stagedTabs = WorkoutDetailTabConfig.DEFAULT_TABS
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.workout_detail_tabs_config_title)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutDetailTabsConfigTestTags.RESET_DEFAULTS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Expected staged onResetDetailTabs callback to fire", resetInvoked)
        assertEquals(WorkoutDetailTabConfig.DEFAULT_TABS, stagedTabs)
    }

    @Test
    @Tst("TST-UI-377", "TST-UI-453", "TST-UI-499", "TST-UI-183")
    fun workoutMasksAndCards_collapsibleReorderTableDetailsGradePhotosAndLapMode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var prefs by mutableStateOf(
            WorkoutCardSectionPreferences(
                showLaps = true,
                showZoneAnalysis = true,
                showPhotos = true,
                lapDisplayMode = com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode.VISUALIZER_ONLY
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())
                ) {
                    WorkoutMasksAndCardsSection(
                        workoutCardPrefs = prefs,
                        onWorkoutCardPrefsChange = { prefs = it },
                        detailTabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                        onDetailTabsChange = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially collapsed: matrix column header is not displayed
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_matrix_col_list)).assertDoesNotExist()

        // Expanding reveals single-column matrix including DETAILS and GRADE_DISTRIBUTION
        val activeCount = TuningSubtitleFormatter.countActiveWorkoutCardSections(prefs)
        composeTestRule.onNodeWithText(context.getString(R.string.workout_card_reorder_toggle, activeCount))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_matrix_col_list))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_matrix_col_details))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_detail_section_details))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.settings_workout_card_grade_distribution))
            .performScrollTo()
            .assertIsDisplayed()

        // Lap display mode segmented button switches VISUALIZER_ONLY -> TABLE_ONLY
        composeTestRule.onNodeWithText(context.getString(R.string.settings_lap_display_mode_table))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode.TABLE_ONLY,
            prefs.lapDisplayMode
        )

        // Photo sub-settings remain visible in both Summary and Detail blocks
        composeTestRule.onAllNodesWithText(context.getString(R.string.settings_workout_photos_show_add_button))
            .onFirst().performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.settings_workout_photos_show_add_button))
            .onLast().performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.settings_workout_photos_thumbnail_size))
            .onFirst().performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.settings_workout_photos_thumbnail_size))
            .onLast().performScrollTo().assertIsDisplayed()
    }
}
