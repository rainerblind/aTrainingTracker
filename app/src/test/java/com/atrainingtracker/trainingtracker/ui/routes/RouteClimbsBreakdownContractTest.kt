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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [RouteClimbsBreakdownSection] click wiring (REQ-UI-300, TST-UI-260, ATT-2511).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteClimbsBreakdownContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-260", "TST-UI-2815")
    @Test
    fun testRouteClimbsBreakdownSection_rendersClimbCardAndInvokesOnClimbClick() {
        val climb = Climb(
            id = 11L,
            name = "Kesselberg Climb",
            startLat = 47.64,
            startLng = 11.35,
            endLat = 47.62,
            endLng = 11.34,
            distanceMeters = 4500.0,
            elevationGainMeters = 260.0,
            avgGradePercent = 5.8,
            maxGradePercent = 9.2,
            category = ClimbCategory.CAT_2,
            pathPoints = listOf(
                PathPoint(1000.0, LatLng(47.64, 11.35), 600.0),
                PathPoint(5500.0, LatLng(47.62, 11.34), 860.0)
            )
        )
        var clickedClimb: Climb? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteClimbsBreakdownSection(
                    climbs = listOf(climb),
                    onClimbClick = { clickedClimb = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Kesselberg Climb").assertIsDisplayed().performClick()
        assertEquals(11L, clickedClimb?.id)
    }
}
