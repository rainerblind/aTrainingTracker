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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI & transformer test suite for [ActiveFilterChipsRow]
 * pursuant to REQ-UI-509.5, TST-UI-509.3, and REQ-UI-2829.3 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ActiveFilterChipsRowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2829.3")
    fun testActiveFilterChipsRow_rendersChipsAndDispatchesFunctionalTransformersAndClearAll() {
        var criteria by mutableStateOf(
            WorkoutFilterCriteria(
                query = "Intervall",
                minDistanceMeters = 10_000.0,
                maxDistanceMeters = 25_000.0,
                startLocationName = "Home",
                startLocationLat = 48.1,
                startLocationLng = 11.5,
                startLocationRadiusM = 300.0,
                clusterId = 12L,
                clusterName = "Isar Route"
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                ActiveFilterChipsRow(
                    criteria = criteria,
                    onUpdateCriteria = { transform -> criteria = transform(criteria) },
                    onClearAll = { criteria = WorkoutFilterCriteria() }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("\"Intervall\"").assertIsDisplayed()
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Isar Route").assertIsDisplayed()
        composeTestRule.onNodeWithTag("workout_filter_clear_all").assertIsDisplayed()

        // Tapping query chip removes query cleanly via onUpdateCriteria
        composeTestRule.onNodeWithText("\"Intervall\"").performClick()
        composeTestRule.waitForIdle()
        assertEquals("", criteria.query)
        composeTestRule.onNodeWithText("\"Intervall\"").assertDoesNotExist()

        // Tapping Clear All resets remaining filters and hides row
        composeTestRule.onNodeWithTag("workout_filter_clear_all").performClick()
        composeTestRule.waitForIdle()
        assertTrue(criteria.isEmpty)
        composeTestRule.onNodeWithText("Home").assertDoesNotExist()
        composeTestRule.onNodeWithText("Isar Route").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testActiveFilterChipsRow_removesClusterLocationAndDistanceChipsIndividually() {
        var criteria by mutableStateOf(
            WorkoutFilterCriteria(
                minDistanceMeters = 10_000.0,
                maxDistanceMeters = 25_000.0,
                startLocationName = "Home",
                startLocationLat = 48.1,
                startLocationLng = 11.5,
                startLocationRadiusM = 300.0,
                clusterId = 12L,
                clusterName = "Isar"
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                ActiveFilterChipsRow(
                    criteria = criteria,
                    onUpdateCriteria = { transform -> criteria = transform(criteria) },
                    onClearAll = { criteria = WorkoutFilterCriteria() }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Distance range chip renders formatted interval and clears independently on click
        composeTestRule.onNodeWithText("10 - 25 km").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertNull(criteria.minDistanceMeters)
        assertNull(criteria.maxDistanceMeters)
        composeTestRule.onNodeWithText("10 - 25 km").assertDoesNotExist()
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()
        composeTestRule.onNodeWithText("Isar").assertIsDisplayed()

        // Remove cluster chip
        composeTestRule.onNodeWithText("Isar").performClick()
        composeTestRule.waitForIdle()
        assertNull(criteria.clusterId)
        assertNull(criteria.clusterName)
        composeTestRule.onNodeWithText("Home").assertIsDisplayed()

        // Remove start location chip
        composeTestRule.onNodeWithText("Home").performClick()
        composeTestRule.waitForIdle()
        assertNull(criteria.startLocationName)
        assertNull(criteria.startLocationLat)
        assertNull(criteria.startLocationLng)
        assertNull(criteria.startLocationRadiusM)
        assertTrue(criteria.isEmpty)
        composeTestRule.onNodeWithTag("workout_filter_clear_all").assertDoesNotExist()
    }
}
