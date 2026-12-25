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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [RouteOnMapScreen] climb integration (REQ-UI-298, TST-UI-258, ATT-2509).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteOnMapScreenClimbContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-258", "TST-UI-2815")
    @Test
    fun testRouteOnMapScreen_rendersRouteWithClimbsAndStartStopDrawablesExist() {
        assertTrue("control_start marker drawable must exist", R.drawable.control_start != 0)
        assertTrue("control_stop marker drawable must exist", R.drawable.control_stop != 0)

        val points = listOf(
            PathPoint(0.0, LatLng(47.64, 11.35), 600.0),
            PathPoint(4500.0, LatLng(47.62, 11.34), 860.0)
        )
        val climb = Climb(
            id = 1L,
            name = "Sudelfeld Climb",
            startLat = 47.64,
            startLng = 11.35,
            endLat = 47.62,
            endLng = 11.34,
            distanceMeters = 4500.0,
            elevationGainMeters = 260.0,
            avgGradePercent = 5.8,
            maxGradePercent = 9.0,
            category = ClimbCategory.CAT_2,
            pathPoints = points
        )
        val summary = RouteSummary(
            id = 1L,
            externalId = "r-1",
            name = "Alpine Pass Route",
            description = "",
            isSelected = true,
            distance = 4500.0,
            elevationGain = 260.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val mapRoute = MapRoute(1L, "Alpine Pass Route", true, BSportType.BIKE, points, climbs = listOf(climb))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteOnMapScreen(
                        route = mapRoute,
                        routeSummary = summary,
                        onToggleSelection = {},
                        useStatusBarsPadding = false
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Alpine Pass Route").assertIsDisplayed()
    }
}
