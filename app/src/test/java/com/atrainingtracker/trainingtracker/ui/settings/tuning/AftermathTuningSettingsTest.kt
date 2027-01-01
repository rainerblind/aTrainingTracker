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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.EditWorkoutFieldPreferences
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.ReorderDragState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests verifying state mutation, defaults, factory reset restoration,
 * lap display mode, production [WorkoutDetailTabConfig.moveSectionInTab] & [ReorderDragState],
 * elevation smoothing bounds, and aftermath localization parity
 * (`REQ-UI-216`, `REQ-UI-377`, `REQ-UI-453`, `REQ-UI-499`).
 */
class AftermathTuningSettingsTest {

    private val locales = listOf(
        "values", "values-de", "values-es", "values-fr",
        "values-it", "values-ja", "values-nl", "values-pl", "values-pt"
    )

    @Test
    @Tst("TST-UI-170.3")
    fun testWorkoutCardSectionPreferences_defaultAndMutation() {
        val defaultPrefs = WorkoutCardSectionPreferences()

        // Verify factory defaults (REQ-UI-285)
        assertTrue(defaultPrefs.showDescription)
        assertTrue(defaultPrefs.showExtrema)
        assertFalse(defaultPrefs.showLaps)
        assertTrue(defaultPrefs.showStrava)
        assertTrue(defaultPrefs.showMapPreview)
        assertFalse(defaultPrefs.showElevationProfile)
        assertFalse(defaultPrefs.showTelemetryCharts)
        assertTrue(defaultPrefs.showZoneAnalysis)
        assertTrue(defaultPrefs.showExportStatus)

        // Simulate tuning customization
        val customizedPrefs = defaultPrefs.copy(
            showMapPreview = false,
            showTelemetryCharts = true,
            showZoneAnalysis = true
        )
        assertFalse(customizedPrefs.showMapPreview)
        assertTrue(customizedPrefs.showTelemetryCharts)
        assertTrue(customizedPrefs.showZoneAnalysis)

        // Simulate reset to factory defaults
        val resetPrefs = WorkoutCardSectionPreferences()
        assertEquals(defaultPrefs, resetPrefs)
    }

    @Test
    fun testEditWorkoutFieldPreferences_defaultAndMutation() {
        val defaultPrefs = EditWorkoutFieldPreferences()

        // Verify factory defaults
        assertTrue(defaultPrefs.showCluster)
        assertTrue(defaultPrefs.showCommuteTrainer)
        assertTrue(defaultPrefs.showStravaUpload)
        assertTrue(defaultPrefs.showDescription)
        assertTrue(defaultPrefs.showGoal)
        assertTrue(defaultPrefs.showMethod)

        // Simulate tuning customization
        val customizedPrefs = defaultPrefs.copy(
            showGoal = false,
            showMethod = false,
            showCommuteTrainer = false
        )
        assertFalse(customizedPrefs.showGoal)
        assertFalse(customizedPrefs.showMethod)
        assertFalse(customizedPrefs.showCommuteTrainer)
        assertTrue(customizedPrefs.showCluster)

        // Simulate reset to factory defaults
        val resetPrefs = EditWorkoutFieldPreferences()
        assertEquals(defaultPrefs, resetPrefs)
    }

    @Test
    @Tst("TST-UI-183")
    fun testWorkoutCardSectionPreferences_lapDisplayModeDefaultAndMutation_and9LocaleParity() {
        val defaultPrefs = WorkoutCardSectionPreferences()
        assertEquals(LapDisplayMode.VISUALIZER_ONLY, defaultPrefs.lapDisplayMode)

        val tableOnly = defaultPrefs.copy(lapDisplayMode = LapDisplayMode.TABLE_ONLY)
        assertEquals(LapDisplayMode.TABLE_ONLY, tableOnly.lapDisplayMode)

        val visualizerOnly = tableOnly.copy(lapDisplayMode = LapDisplayMode.VISUALIZER_ONLY)
        assertEquals(LapDisplayMode.VISUALIZER_ONLY, visualizerOnly.lapDisplayMode)

        val requiredKeys = listOf(
            "settings_lap_display_mode_title",
            "settings_lap_display_mode_table",
            "settings_lap_display_mode_visualizer"
        )
        for (locale in locales) {
            val strings = LocalizationTestCache.getStrings(locale, "strings.xml")
            for (key in requiredKeys) {
                val value = strings[key]
                assertNotNull("Missing key '$key' in $locale", value)
                assertTrue("Key '$key' in $locale must not be blank", value!!.isNotBlank())
            }
        }
    }

    @Test
    @Tst("TST-UI-214")
    fun testWorkoutSectionReorderingLogic_boundariesAndDragState() {
        // Test production WorkoutDetailTabConfig.moveSectionInTab reordering & bounds/MAP-pinning
        val tabs = listOf(
            WorkoutDetailTabConfig(
                id = "tab_overview",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                sections = listOf(
                    WorkoutDetailSectionType.MAP,
                    WorkoutDetailSectionType.DETAILS,
                    WorkoutDetailSectionType.EXTREMA
                )
            )
        )
        val moved = WorkoutDetailTabConfig.moveSectionInTab(tabs, tabIndex = 0, fromSectionIndex = 2, toSectionIndex = 1)
        assertEquals(
            listOf(WorkoutDetailSectionType.MAP, WorkoutDetailSectionType.EXTREMA, WorkoutDetailSectionType.DETAILS),
            moved[0].sections
        )
        // Pinned MAP at index 0 cannot be moved or displaced; out-of-bounds indices are no-ops
        assertEquals(tabs, WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, fromSectionIndex = 0, toSectionIndex = 1))
        assertEquals(tabs, WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, fromSectionIndex = 1, toSectionIndex = 0))
        assertEquals(tabs, WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, fromSectionIndex = 1, toSectionIndex = 99))

        var currentOrder = listOf(WorkoutSectionType.DESCRIPTION, WorkoutSectionType.EXTREMA, WorkoutSectionType.LAPS)
        val state = ReorderDragState(
            thresholdPx = 44f,
            minIndex = 0,
            maxIndex = 2,
            onMoveItem = { from, to ->
                val mutable = currentOrder.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                currentOrder = mutable
            }
        )
        state.onDragStart(0)
        assertEquals(0, state.draggingIndex)
        state.onVerticalDrag(50f)
        assertEquals(1, state.draggingIndex)
        assertEquals(WorkoutSectionType.EXTREMA, currentOrder[0])
        assertEquals(WorkoutSectionType.DESCRIPTION, currentOrder[1])
        assertEquals(6f, state.dragOffsetPx, 0.001f)
        state.onVerticalDrag(-50f)
        assertEquals(0, state.draggingIndex)
        assertEquals(WorkoutSectionType.DESCRIPTION, currentOrder[0])
        assertEquals(WorkoutSectionType.EXTREMA, currentOrder[1])
        state.onVerticalDrag(-100f)
        assertEquals(0, state.draggingIndex)
        assertEquals(-44f, state.dragOffsetPx, 0.001f)
        state.onDragEnd()
        assertEquals(null, state.draggingIndex)
        assertEquals(0f, state.dragOffsetPx, 0.001f)
    }

    @Test
    @Tst("TST-UI-377", "TST-UI-453", "TST-UI-499")
    fun testAftermathStringsAndSectionEnums_elevationBoundsAndMatrixKeys() {
        assertTrue(TuningPreferencesDefaults.MIN_ELEVATION_SMOOTHING_SIGMA_METERS >= 0f)
        assertTrue(
            TuningPreferencesDefaults.MAX_ELEVATION_SMOOTHING_SIGMA_METERS >
                TuningPreferencesDefaults.MIN_ELEVATION_SMOOTHING_SIGMA_METERS
        )
        val constants = WorkoutSectionType.entries.map { it.name }
        assertTrue("WorkoutSectionType must support GRADE_DISTRIBUTION", constants.contains("GRADE_DISTRIBUTION"))
        assertTrue("WorkoutSectionType must support DETAILS", constants.contains("DETAILS"))

        val strings = LocalizationTestCache.getStrings("values", "strings.xml")
        listOf(
            "tuning_elevation_smoothing_sigma_title",
            "tuning_elevation_smoothing_sigma_desc",
            "settings_workout_card_title",
            "settings_workout_details_title",
            "tuning_matrix_col_list",
            "tuning_matrix_feature",
            "workout_card_reorder_toggle",
            "action_drag_to_reorder",
            "settings_workout_photos_show_add_button",
            "settings_workout_photos_thumbnail_size",
            "workout_detail_section_details"
        ).forEach { key ->
            assertNotNull("String key '$key' must exist", strings[key])
            assertFalse("String key '$key' must not be empty", strings[key]!!.isEmpty())
        }
    }
}
