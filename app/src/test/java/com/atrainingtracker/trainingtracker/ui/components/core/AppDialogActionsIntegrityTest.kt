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
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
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
 * Behavioral Compose UI tests verifying [AppDialogActions] button layouts, enable states,
 * and callback dispatch per REQ-UI-150, REQ-UI-2807, and TST-UI-103.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AppDialogActionsIntegrityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-103")
    fun appDialogActions_allVariantsRenderAndInvokeCallbacks() {
        var saveCount = 0
        var cancelCount = 0
        var confirmCount = 0
        var cancelOnlyCount = 0
        var destructiveCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    Column {
                        AppDialogActions.SaveCancel(
                            onSave = { saveCount++ },
                            onCancel = { cancelCount++ },
                            saveText = "Save Now",
                            cancelText = "Discard"
                        )
                        AppDialogActions.Confirm(
                            onConfirm = { confirmCount++ },
                            confirmText = "Acknowledge"
                        )
                        AppDialogActions.CancelOnly(
                            onCancel = { cancelOnlyCount++ },
                            cancelText = "Dismiss Sheet"
                        )
                        AppDialogActions.DestructiveConfirmButton(
                            onClick = { destructiveCount++ },
                            text = "Delete Forever"
                        )
                        AppDialogActions.SaveCancel(
                            onSave = {},
                            onCancel = {},
                            saveText = "Disabled Save",
                            cancelText = "Ignore",
                            saveEnabled = false
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Save Now").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Discard").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Acknowledge").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Dismiss Sheet").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Delete Forever").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Disabled Save").assertIsNotEnabled()

        assertEquals(1, saveCount)
        assertEquals(1, cancelCount)
        assertEquals(1, confirmCount)
        assertEquals(1, cancelOnlyCount)
        assertEquals(1, destructiveCount)
    }
}
