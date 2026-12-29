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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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
 * Behavioral Compose UI tests verifying [LiveTrackingSheetContainer] and [LiveTrackingEntitySheet]
 * expand gesture behavior, slot rendering, and design tokens (REQ-UI-366, REQ-UI-383, TST-UI-329).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class LiveTrackingSheetContainerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-329")
    fun liveTrackingSheetContainer_partiallyExpanded_clickInvokesOnExpand() {
        var expandClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LiveTrackingSheetContainer(
                        onExpand = { expandClicks++ },
                        isPartiallyExpanded = true
                    ) {
                        LiveTrackingEntitySheet(
                            headerContent = { mod -> Text("Olympiaberg Climb", modifier = mod) },
                            telemetryHudContent = { mod -> Text("+12s ahead", modifier = mod) },
                            elevationContent = { Text("Elevation Chart Slot") }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Olympiaberg Climb").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("+12s ahead").assertIsDisplayed()
        composeTestRule.onNodeWithText("Elevation Chart Slot").assertIsDisplayed()
        assertEquals("Clicking partially expanded sheet must invoke onExpand", 1, expandClicks)
    }

    @Test
    @Tst("TST-UI-329")
    fun liveTrackingSheetContainer_fullyExpanded_clickDoesNotInvokeOnExpand() {
        var expandClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    LiveTrackingSheetContainer(
                        onExpand = { expandClicks++ },
                        isPartiallyExpanded = false
                    ) {
                        Text("Expanded Live Segment")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Expanded Live Segment").assertIsDisplayed().performClick()
        assertEquals("Clicking already-expanded sheet must not invoke onExpand", 0, expandClicks)
    }

    @Test
    @Tst("TST-UI-329")
    fun liveTrackingSheetContainer_designTokensConformToRefinedSpecs() {
        assertEquals("SheetCornerRadius must be 20.dp", 20.dp, BottomSheetDesign.SheetCornerRadius)
        assertEquals("PeekHeightLiveSegment must be 126.dp", 126.dp, BottomSheetDesign.PeekHeightLiveSegment)
        assertEquals("SheetTonalElevation must be 0.dp", 0.dp, BottomSheetDesign.SheetTonalElevation)
    }
}
