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
import androidx.compose.material3.Text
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
 * Behavioral Compose UI tests for [EntityDetailSheetScaffold] verifying body rendering
 * and floating TopEnd circular close button dismiss dispatch (REQ-UI-333, TST-UI-293, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class EntityDetailSheetScaffoldContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-293")
    fun entityDetailSheetScaffold_rendersContentAndCloseButtonDispatchesDismiss() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val closeDesc = context.getString(R.string.close)
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EntityDetailSheetScaffold(onDismiss = { dismissCount++ }) {
                    Text("Entity Detail Map Body")
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Entity Detail Map Body").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(closeDesc).assertIsDisplayed().performClick()
        assertEquals("Tapping floating close button must invoke onDismiss", 1, dismissCount)
    }
}
