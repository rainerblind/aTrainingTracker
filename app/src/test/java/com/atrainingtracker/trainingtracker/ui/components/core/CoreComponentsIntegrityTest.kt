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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
 * Behavioral Compose UI tests verifying all universal UI design primitives
 * in package [com.atrainingtracker.trainingtracker.ui.components.core]
 * (REQ-UI-148, TST-UI-101, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class CoreComponentsIntegrityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-101")
    fun coreDesignPrimitives_renderTogetherWithoutError() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    Column {
                        AppBottomSheetContent(
                            title = "Core Primitives Sheet",
                            onDismissRequest = {}
                        ) {
                            AppTableHeader {
                                AppTableHeaderCell(text = "Metric", modifier = Modifier.weight(1f))
                                AppTableHeaderCell(text = "Value", modifier = Modifier.weight(1f))
                            }
                            Row {
                                BadgeBox {
                                    Text("B1")
                                }
                                BadgeSpacer()
                                Text("Row Content")
                            }
                            val listState = rememberLazyListState()
                            FastScrollableBox(
                                state = listState,
                                modifier = Modifier.height(120.dp)
                            ) {
                                LazyColumn(state = listState) {
                                    items(5) { idx -> Text("Scroll Item $idx") }
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Core Primitives Sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Metric").assertIsDisplayed()
        composeTestRule.onNodeWithText("Value").assertIsDisplayed()
        composeTestRule.onNodeWithText("B1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Row Content").assertIsDisplayed()
        composeTestRule.onNodeWithText("Scroll Item 0").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-101")
    fun badgeBox_defaultWidthToken_is26Dp() {
        assertEquals("BADGE_BOX_DEFAULT_WIDTH must be 26.dp", 26.dp, BADGE_BOX_DEFAULT_WIDTH)
    }
}
