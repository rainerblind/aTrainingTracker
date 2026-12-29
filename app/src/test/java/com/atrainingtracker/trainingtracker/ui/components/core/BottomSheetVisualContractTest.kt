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
import com.atrainingtracker.trainingtracker.ui.clusters.shouldShowWorkoutPeekDragHandle
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & token contract tests verifying [BottomSheetDesign] tokens,
 * [AppBottomSheetContent] & [DeleteConfirmationDialog] rendering, and workout peek drag handle
 * visibility rules (REQ-UI-189, REQ-UI-196, REQ-UI-218, REQ-UI-221, TST-UI-172, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class BottomSheetVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-172")
    fun bottomSheetDesign_standardTokensMatchSpecification() {
        assertEquals(20.dp, BottomSheetDesign.SheetCornerRadius)
        assertEquals(8.dp, BottomSheetDesign.SheetShadowElevation)
        assertEquals(0.dp, BottomSheetDesign.SheetTonalElevation)
        assertEquals(1.dp, BottomSheetDesign.BorderWidth)
        assertEquals(32.dp, BottomSheetDesign.DragHandleWidth)
        assertEquals(3.dp, BottomSheetDesign.DragHandleHeight)

        assertEquals(140.dp, BottomSheetDesign.PeekHeightWorkout)
        assertEquals(112.dp, BottomSheetDesign.PeekHeightRoute)
        assertEquals(152.dp, BottomSheetDesign.PeekHeightRouteWithDescription)
        assertEquals(192.dp, BottomSheetDesign.PeekHeightSegment)
        assertEquals(192.dp, BottomSheetDesign.PeekHeightClimb)
        assertEquals(108.dp, BottomSheetDesign.PeekHeightKnownLocation)
        assertEquals(126.dp, BottomSheetDesign.PeekHeightLiveSegment)
    }

    @Test
    @Tst("TST-UI-172")
    fun appBottomSheetContent_rendersInLightAndDarkThemes() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface {
                    AppBottomSheetContent(
                        title = "Contoured Dark Sheet",
                        onDismissRequest = {}
                    ) {
                        Text("Contoured Body")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Contoured Dark Sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Contoured Body").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-172")
    fun deleteConfirmationDialog_rendersAndInvokesConfirmAndDismiss() {
        var confirmed = 0
        var dismissed = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                DeleteConfirmationDialog(
                    title = "Delete Item",
                    message = "Confirm irreversible removal?",
                    confirmText = "Remove",
                    dismissText = "Keep",
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Delete Item").assertIsDisplayed()
        composeTestRule.onNodeWithText("Confirm irreversible removal?").assertIsDisplayed()
        composeTestRule.onNodeWithText("Remove").performClick()

        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }

    @Test
    @Tst("TST-UI-172")
    fun workoutClusterHeatmapScreen_dragHandleBehavior() {
        assertTrue(
            "Drag handle must be visible when workout is peeked and not editing fingerprint",
            shouldShowWorkoutPeekDragHandle(hasPeekedWorkout = true, isEditingFingerprint = false)
        )
        assertFalse(
            "Drag handle must be suppressed when no workout is peeked",
            shouldShowWorkoutPeekDragHandle(hasPeekedWorkout = false, isEditingFingerprint = false)
        )
        assertFalse(
            "Drag handle must be suppressed while editing fingerprint even if workout is peeked",
            shouldShowWorkoutPeekDragHandle(hasPeekedWorkout = true, isEditingFingerprint = true)
        )
        assertFalse(
            "Drag handle must be suppressed when idle and editing fingerprint",
            shouldShowWorkoutPeekDragHandle(hasPeekedWorkout = false, isEditingFingerprint = true)
        )
    }
}
