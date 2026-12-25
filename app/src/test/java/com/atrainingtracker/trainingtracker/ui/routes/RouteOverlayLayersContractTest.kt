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

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and logic tests for [RouteOverlayLayer], visibility toggles in
 * [RouteClimbsBreakdownSection] and [RouteSegmentsBreakdownSection], and background segment filtering
 * (REQ-UI-308, REQ-UI-318, TST-UI-268, TST-UI-278).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteOverlayLayersContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-268", "TST-UI-278", "TST-UI-2815")
    @Test
    fun testRouteOverlayLayer_enumDefinition() {
        val names = RouteOverlayLayer.entries.map { it.name }
        assertEquals(listOf("CLIMBS", "SEGMENTS", "WAYPOINTS"), names)
    }

    @Test
    fun testRouteBreakdownSections_renderWithHiddenIdsAndVisibilityToggleCallbacks() {
        val climb = Climb(
            id = 1L, name = "Peak A", startLat = 48.0, startLng = 11.0, endLat = 48.01, endLng = 11.01,
            distanceMeters = 1000.0, elevationGainMeters = 80.0, avgGradePercent = 8.0, maxGradePercent = 10.0,
            category = ClimbCategory.CAT_4, pathPoints = listOf(PathPoint(0.0, LatLng(48.0, 11.0), 500.0))
        )
        val segSummary = SegmentSummary(
            stravaId = 10L, name = "Seg A", bSportType = BSportType.BIKE, climbCategory_raw = 0, climbCategory = "",
            prTime_raw = 60, prTime = "01:00", city = "Munich", distance = "500 m", distance_raw = 500.0,
            averageGrade_raw = 2.0, averageGrade = "2%", maxGrade = "3%", elevationGain_raw = 10.0,
            elevationGain = "10 m", elevationMin = "500 m", elevationMax = "510 m", map_polyline = ""
        )
        val matched = MatchedRouteSegment(SegmentWithPath(segSummary, emptyList()), 0.0, 500.0, 0, 1)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteClimbsBreakdownSection(
                    climbs = listOf(climb),
                    hiddenClimbIds = setOf(1L),
                    onToggleClimbVisibility = {}
                )
                RouteSegmentsBreakdownSection(
                    segments = listOf(matched),
                    hiddenSegmentIds = setOf(10L),
                    onToggleSegmentVisibility = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Peak A").assertIsDisplayed()
        composeTestRule.onNodeWithText("Seg A").assertIsDisplayed()
    }

    @Test
    fun testResolveRouteVisibleBackgroundPaths_filtersMatchedHiddenAndDisabledSegments() {
        val matchedSeg = MapSegment(stravaId = 101L, name = "Matched", bSportType = BSportType.BIKE, path = emptyList())
        val unmatchedSeg = MapSegment(stravaId = 102L, name = "Visible", bSportType = BSportType.BIKE, path = emptyList())
        val hiddenSeg = MapSegment(stravaId = 103L, name = "Hidden", bSportType = BSportType.BIKE, path = emptyList())
        val bgRoute = MapRoute(id = 999L, name = "BG", isSelected = false, bSportType = BSportType.BIKE, path = emptyList())
        val paths = listOf(matchedSeg, unmatchedSeg, hiddenSeg, bgRoute)

        val enabled = resolveRouteVisibleBackgroundPaths(paths, true, setOf(103L), setOf(101L))
        assertEquals(listOf(unmatchedSeg, bgRoute), enabled)

        val disabled = resolveRouteVisibleBackgroundPaths(paths, false, setOf(103L), setOf(101L))
        assertEquals(listOf(bgRoute), disabled)
        assertTrue(disabled.none { it is MapSegment })
    }
}
