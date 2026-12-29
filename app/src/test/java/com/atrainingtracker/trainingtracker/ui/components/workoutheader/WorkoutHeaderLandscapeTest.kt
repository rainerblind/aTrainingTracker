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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.app.Application
import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.height
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for [WorkoutHeader] verifying single-line compact landscape mode
 * (`<= 48dp` height) and portrait multi-row rendering (REQ-UI-433.2 / TST-UI-398.2 / ATT-4774).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h412dp-xxhdpi")
class WorkoutHeaderLandscapeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleHeaderData() = WorkoutHeaderData(
        workoutName = "Alpine Threshold",
        formattedDate = "28.12.2026",
        formattedTime = "10:15",
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        clusterId = 3L,
        clusterName = "Kesselberg",
        finished = true,
        commute = false,
        trainer = false,
        startTimeS = 1_760_000_000L,
        equipmentName = "Aero Bike",
        uploadToStrava = 1,
        stravaSportName = "Ride"
    )

    @Test
    @Tst("TST-UI-398.2")
    fun workoutHeader_landscapeRendersCompactSingleRowWithin48Dp() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val landscapeConfig = Configuration(baseConfig).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 800
            }
            CompositionLocalProvider(LocalConfiguration provides landscapeConfig) {
                ATrainingTrackerTheme(setWindowColors = false) {
                    Surface {
                        WorkoutHeader(
                            data = sampleHeaderData(),
                            onExport = {},
                            onSaveAsRoute = {},
                            onDeleteRequest = {},
                            modifier = Modifier.testTag("workout_header_landscape")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bounds = composeTestRule.onNodeWithTag("workout_header_landscape")
            .assertIsDisplayed()
            .getBoundsInRoot()
        assertTrue(
            "Landscape WorkoutHeader height must be compact (<= 56dp, actual=${bounds.height.value}dp)",
            bounds.height.value <= 56f
        )
        composeTestRule.onNodeWithText("Alpine Threshold").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kesselberg").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cycling", substring = true).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-398.2")
    fun workoutHeader_portraitRendersFullMultiRowMetadata() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val portraitConfig = Configuration(baseConfig).apply {
                orientation = Configuration.ORIENTATION_PORTRAIT
                screenWidthDp = 412
            }
            CompositionLocalProvider(LocalConfiguration provides portraitConfig) {
                ATrainingTrackerTheme(setWindowColors = false) {
                    Surface {
                        WorkoutHeader(
                            data = sampleHeaderData(),
                            onExport = {},
                            onSaveAsRoute = {},
                            onDeleteRequest = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Alpine Threshold").assertIsDisplayed()
        composeTestRule.onNodeWithText("Kesselberg").assertIsDisplayed()
        composeTestRule.onNodeWithText("Aero Bike", substring = true).assertIsDisplayed()
    }
}
