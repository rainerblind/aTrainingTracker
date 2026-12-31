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

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests verifying that [WorkoutFilterBottomSheet] omits the retired
 * Favorite Tracks (Lieblingsstrecken) cluster picker while preserving drill-down cluster
 * filtering across criteria application (`REQ-UI-209`, `TST-UI-163`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutFilterBottomSheetClusterRemovalTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutFilterBottomSheet_omitsClusterSectionAndPreservesDrillDownClusterOnApply() {
        val initialCriteria = WorkoutFilterCriteria(
            query = "Morning",
            clusterId = 42L,
            clusterName = "River Loop",
            year = 2026
        )
        var appliedCriteria: WorkoutFilterCriteria? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutFilterBottomSheet(
                    criteria = initialCriteria,
                    allWorkouts = emptyList(),
                    onApplyCriteria = { appliedCriteria = it },
                    onClearAll = {},
                    onDismissRequest = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Retired Favorite Tracks cluster picker must not be rendered inside the bottom sheet
        composeTestRule.onNodeWithText(context.getString(R.string.my_locations))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.filter_clusters_title))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("River Loop").assertDoesNotExist()

        // Toggle Commute filter and apply via OK button
        composeTestRule.onNodeWithText(context.getString(R.string.filter_commute))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        composeTestRule.waitForIdle()

        val applied = appliedCriteria
        assertNotNull("Applying filter sheet must emit updated WorkoutFilterCriteria", applied)
        assertEquals(true, applied!!.isCommute)
        assertEquals("Morning", applied.query)
        assertEquals(42L, applied.clusterId)
        assertEquals("River Loop", applied.clusterName)
        assertEquals(2026, applied.year)
        assertFalse(applied.isEmpty)
    }
}
