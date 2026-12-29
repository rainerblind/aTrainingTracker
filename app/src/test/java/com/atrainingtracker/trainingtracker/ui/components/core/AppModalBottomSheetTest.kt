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
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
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
 * Behavioral Compose UI tests verifying [AppBottomSheetContent] dynamic close button contract,
 * header actions slot, and [AppTableHeader] rendering (REQ-UI-148, REQ-UI-473, TST-UI-101, TST-UI-473).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AppModalBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-473")
    fun appBottomSheetContent_withoutActions_showsCloseButtonAndInvokesDismiss() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val closeDesc = context.getString(R.string.close)
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    AppBottomSheetContent(
                        title = "Header Only Sheet",
                        onDismissRequest = { dismissCount++ },
                        headerActions = {
                            TextButton(onClick = {}) { Text("Extra") }
                        }
                    ) {
                        Text("Body Content")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Header Only Sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Extra").assertIsDisplayed()
        composeTestRule.onNodeWithText("Body Content").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(closeDesc).assertIsDisplayed().performClick()
        assertEquals(1, dismissCount)
    }

    @Test
    @Tst("TST-UI-473")
    fun appBottomSheetContent_withActions_hidesDefaultCloseButton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val closeDesc = context.getString(R.string.close)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    AppBottomSheetContent(
                        title = "Action Sheet",
                        onDismissRequest = {},
                        actions = {
                            AppDialogActions.Confirm(onConfirm = {}, confirmText = "Done")
                        }
                    ) {
                        Text("Action Body")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Action Sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Done").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(closeDesc).assertDoesNotExist()
    }
}
