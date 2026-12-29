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

package com.atrainingtracker.trainingtracker.ui.theme

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & token tests verifying [MappableListItem] rendering in Dark/AMOLED themes
 * and pitch-black AMOLED invariants (REQ-UI-190, TST-UI-144.2, ATT-1585).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class DarkThemeVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-144.2")
    fun mappableListItem_rendersCleanlyInAmoledTheme() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                Surface {
                    MappableListItem {
                        Text("Evening Loop")
                        Text("28.4 km")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Evening Loop").assertIsDisplayed()
        composeTestRule.onNodeWithText("28.4 km").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-144.2")
    fun testAmoledTheme_preservesPureBlackInvariants() {
        assertEquals(
            "AMOLED background must remain pitch black (#000000)",
            Color(0xFF000000),
            AmoledDarkColorScheme.background
        )
        assertEquals(
            "AMOLED surface must remain pitch black (#000000)",
            Color(0xFF000000),
            AmoledDarkColorScheme.surface
        )
        assertEquals(
            "AMOLED outlineVariant must remain #262626 (REQ-UI-171)",
            Color(0xFF262626),
            AmoledDarkColorScheme.outlineVariant
        )
    }
}
