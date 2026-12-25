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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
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
 * Behavioral Compose UI tests asserting that [RouteItem] and [MapRoute] accept and render
 * routes with waypoints cleanly (REQ-MAP-026, TST-MAP-028.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteItemWaypointContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-MAP-028.2", "TST-UI-2815")
    @Test
    fun testMapRouteAndRouteItem_withWaypoints_renderAndRetainWaypoints() {
        val summary = RouteSummary(
            id = 42L,
            externalId = "jusi.gpx",
            name = "Gipfelkreuz auf dem Jusi",
            description = "Schwäbische Alb",
            isSelected = false,
            distance = 8500.0,
            elevationGain = 320.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val path = listOf(
            PathPoint(latLng = LatLng(48.553, 9.330), altitude = 450.0, distance = 0.0),
            PathPoint(latLng = LatLng(48.552, 9.334), altitude = 673.0, distance = 1200.0)
        )
        val waypoints = listOf(
            RouteWaypoint(
                id = 1L,
                routeId = 42L,
                latLng = LatLng(48.5527, 9.3347),
                altitude = 673.0,
                name = "Gipfelkreuz auf dem Jusi",
                type = WaypointType.POI_SUMMIT
            )
        )

        val mapRoute = MapRoute(
            id = summary.id,
            name = summary.name,
            isSelected = summary.isSelected,
            bSportType = summary.bSportType,
            path = path,
            waypoints = waypoints
        )
        assertEquals(1, mapRoute.waypoints.size)
        assertEquals(WaypointType.POI_SUMMIT, mapRoute.waypoints[0].type)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    RouteItem(
                        summary = summary,
                        pathPoints = path,
                        waypoints = waypoints,
                        onMapClick = {},
                        onHeaderClick = {},
                        onToggleSelection = { _, _ -> },
                        onDeleteConfirmed = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Gipfelkreuz auf dem Jusi").assertIsDisplayed()
    }
}
