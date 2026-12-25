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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.ui.segments

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import com.atrainingtracker.trainingtracker.routes.SegmentMatchedRoute
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [SegmentRoutesSection] (REQ-UI-305, TST-UI-265, ATT-2585).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class SegmentRoutesSectionContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-265", "TST-UI-2815")
    @Test
    fun testSegmentRoutesSection_rendersMatchingRoutesAndInvokesOnRouteClick() {
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 77L,
                externalId = "r-77",
                name = "Starnberg Classic Loop",
                description = "",
                isSelected = false,
                distance = 45000.0,
                elevationGain = 420.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = emptyList()
        )
        val matched = SegmentMatchedRoute(
            route = route,
            startDistanceMeters = 12500.0,
            endDistanceMeters = 13800.0
        )
        var clickedRouteId: Long? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SegmentRoutesSection(
                    matchingRoutes = listOf(matched),
                    onRouteClick = { clickedRouteId = it }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.segment_routes_containing_title, 1)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Starnberg Classic Loop").assertIsDisplayed().performClick()
        assertEquals(77L, clickedRouteId)
    }
}
