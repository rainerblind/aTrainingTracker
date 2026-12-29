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

package com.atrainingtracker.trainingtracker.ui.components

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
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
 * Behavioral Compose UI tests for [RouteSelectionButton] verifying inactive, dimmed,
 * custom empty subtitle, and active route + clear button states (REQ-UI-279, REQ-UI-281, REQ-UI-289).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class RouteSelectionButtonTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-241.4")
    fun routeSelectionButton_inactiveDimmedStateRendersSubtitleAndDispatchesClick() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var clicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    RouteSelectionButton(
                        activeRoute = null,
                        onClick = { clicks++ },
                        isDimmed = true,
                        emptySubtitleRes = R.string.route_action_select_desc
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.route_action_select)).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.route_action_select_desc)).assertIsDisplayed()
        assertEquals(1, clicks)
    }

    @Test
    @Tst("TST-UI-241.4")
    fun routeSelectionButton_activeRouteRendersNameAndClearButton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 1L,
                externalId = "r1",
                name = "Taunus Ridge Loop",
                description = "",
                isSelected = true,
                distance = 42_500.0,
                elevationGain = 890.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX,
                syncedAt = 0L
            ),
            path = emptyList()
        )
        var clearClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    RouteSelectionButton(
                        activeRoute = route,
                        onClick = {},
                        onClearRoute = { clearClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("✓ Taunus Ridge Loop").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.route_action_clear))
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, clearClicks)
    }
}
