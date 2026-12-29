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

package com.atrainingtracker.trainingtracker.ui.components.workoutdescription

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Unit & behavioral Compose UI tests for [DescriptionData] (renamed from `DescripitonData.kt`)
 * and [WorkoutDescription] rendering across full, partial, and blank states (`TST-UI-2828.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class DescriptionDataTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2828.3")
    fun descriptionData_preservesFieldsAndEquality() {
        val data = DescriptionData(
            description = "Trail progression run",
            goal = "Sub 4:45 min/km",
            method = "3x10 min threshold"
        )
        assertEquals("Trail progression run", data.description)
        assertEquals("Sub 4:45 min/km", data.goal)
        assertEquals("3x10 min threshold", data.method)
        assertEquals(data, data.copy())

        val blank = DescriptionData(description = null, goal = null, method = null)
        assertNull(blank.description)
    }

    @Test
    @Tst("TST-UI-2828.3")
    fun workoutDescription_rendersOnlyNonBlankFields() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutDescription(
                        data = DescriptionData(
                            description = "Evening gravel loop",
                            goal = "   ",
                            method = "Zone 2 endurance"
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Evening gravel loop").assertIsDisplayed()
        composeTestRule.onNodeWithText("Zone 2 endurance").assertIsDisplayed()
        composeTestRule.onNodeWithText("   ").assertDoesNotExist()
    }
}
