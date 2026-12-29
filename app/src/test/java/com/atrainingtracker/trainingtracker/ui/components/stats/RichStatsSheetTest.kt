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

package com.atrainingtracker.trainingtracker.ui.components.stats

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [RichStatsSheet] and [RichStatsSheetContent]
 * verifying period card rendering and click -> dismiss + callback sequencing (`TST-UI-2828.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class RichStatsSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2828.3")
    fun richStatsSheet_rendersPeriodsAndDispatchesDismissBeforeSelection() {
        val periods = listOf(
            StatsData(
                primaryTitle = "Cycling",
                secondaryTitle = "This Month",
                totalWorkouts = 12,
                totalDistanceWithUnits = "342 km",
                timeWithUnits = "14:20:00",
                totalAscentWithUnits = "4,120 m"
            ),
            StatsData(
                primaryTitle = "Cycling",
                secondaryTitle = "This Year",
                totalWorkouts = 96,
                totalDistanceWithUnits = "3,850 km",
                timeWithUnits = "148:15:00",
                totalAscentWithUnits = "42,800 m"
            )
        )
        val events = mutableListOf<String>()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    RichStatsSheet(
                        title = "Detailed Statistics",
                        periodStats = periods,
                        onDismiss = { events.add("dismiss") },
                        onStatsClick = { events.add("select:${it.secondaryTitle}") }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Detailed Statistics").assertIsDisplayed()
        composeTestRule.onNodeWithText("This Month", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("342 km").assertIsDisplayed()
        composeTestRule.onNodeWithText("This Year", substring = true).assertIsDisplayed().performClick()

        assertEquals(listOf("dismiss", "select:This Year"), events)
    }
}
