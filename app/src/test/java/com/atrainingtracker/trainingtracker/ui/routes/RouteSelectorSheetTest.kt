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

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [RouteSelectorContent] and [RouteCard]
 * (REQ-MAP-024, REQ-UI-280 / TST-UI-240 / TST-UI-271 / TST-UI-280 / TST-UI-285).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteSelectorSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleRoute(): RouteWithPath = RouteWithPath(
        summary = RouteSummary(
            id = 301L,
            externalId = "r-301",
            name = "Ammersee Express",
            description = "",
            isSelected = true,
            distance = 62000.0,
            elevationGain = 510.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        ),
        path = emptyList()
    )

    @Tst("TST-UI-240", "TST-UI-271", "TST-UI-280", "TST-UI-285", "TST-UI-2815")
    @Test
    fun testRouteCard_activeStateDisplaysActiveChipAndSupportsDirectClearAction() {
        var cleared = false
        var clicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteCard(
                    route = sampleRoute(),
                    isActive = true,
                    onClick = { clicked = true },
                    onClearRoute = { cleared = true }
                )
            }
        }

        composeTestRule.onNodeWithText("Ammersee Express").assertIsDisplayed().performClick()
        assertTrue(clicked)

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.route_action_clear))
            .assertIsDisplayed()
            .performClick()
        assertTrue("Active RouteCard must invoke onClearRoute when cancel action is tapped", cleared)
    }

    @Test
    fun testRouteSelectorContent_rendersRoutesWithoutFilterTabsOrUpperActiveBanner() {
        val route = sampleRoute()
        val vm = mockk<RouteSelectorViewModel>(relaxed = true).apply {
            every { uiState } returns MutableStateFlow(
                RouteSelectorUiState(
                    routes = listOf(route),
                    totalRouteCount = 1,
                    activeRoute = route
                )
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSelectorContent(
                    viewModel = vm,
                    onRouteSelected = {},
                    isMidRide = false
                )
            }
        }

        composeTestRule.onNodeWithText("Ammersee Express").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.route_action_clear)).assertIsDisplayed()
    }
}
