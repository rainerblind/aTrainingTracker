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
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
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
 * Behavioral Compose UI tests for [RouteSegmentsBreakdownSection] and [RouteBreakdownTab]
 * (REQ-UI-302, TST-UI-262, ATT-2583).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteSegmentsBreakdownContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-262", "TST-UI-2815")
    @Test
    fun testRouteSegmentsBreakdownSection_rendersSegmentCardAndDispatchesClick() {
        val summary = SegmentSummary(
            stravaId = 88L, name = "Isar Sprint South", bSportType = BSportType.BIKE, climbCategory_raw = 0, climbCategory = "",
            prTime_raw = 90, prTime = "01:30", city = "Munich", distance = "1.1 km", distance_raw = 1100.0,
            averageGrade_raw = 2.5, averageGrade = "2.5%", maxGrade = "4.0%", elevationGain_raw = 28.0,
            elevationGain = "28 m", elevationMin = "510 m", elevationMax = "538 m", map_polyline = ""
        )
        val matched = MatchedRouteSegment(SegmentWithPath(summary, emptyList()), 2000.0, 3100.0, 10, 20)
        var clickedSegment: MatchedRouteSegment? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSegmentsBreakdownSection(
                    segments = listOf(matched),
                    onSegmentClick = { clickedSegment = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Isar Sprint South").assertIsDisplayed().performClick()
        assertEquals(88L, clickedSegment?.segment?.summary?.stravaId)
    }

    @Test
    fun testRouteBreakdownTab_containsClimbsAndSegments() {
        assertEquals(listOf("CLIMBS", "SEGMENTS"), RouteBreakdownTab.entries.map { it.name })
    }
}
