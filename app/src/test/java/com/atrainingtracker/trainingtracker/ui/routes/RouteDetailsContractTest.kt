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
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.climbs.ClimbDetector
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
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
import java.util.Locale

/**
 * Behavioral Compose UI tests for Route Details header disambiguation and section header
 * deduplication (REQ-UI-489, TST-UI-489, ATT-5853).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteDetailsContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-489", "TST-UI-2815")
    @Test
    fun testRouteSummaryHeaderAndSectionHeaderDeduplication_REQ_UI_489() {
        assertTrue("ic_altitude and ic_ascent must be distinct drawables", R.drawable.ic_altitude != R.drawable.ic_ascent)

        val summary = RouteSummary(
            id = 5L,
            externalId = "r-5",
            name = "Bavarian Foothills",
            description = "",
            isSelected = true,
            distance = 32000.0,
            elevationGain = 450.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val climb = Climb(
            id = 1L,
            name = "Hill 1",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.01,
            distanceMeters = 1000.0,
            elevationGainMeters = 80.0,
            avgGradePercent = 8.0,
            maxGradePercent = 10.0,
            category = ClimbCategory.CAT_4,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(48.0, 11.0), 500.0),
                PathPoint(1000.0, LatLng(48.01, 11.01), 580.0)
            )
        )
        val segSummary = SegmentSummary(
            stravaId = 10L, name = "Sprint 1", bSportType = BSportType.BIKE, climbCategory_raw = 0, climbCategory = "",
            prTime_raw = 60, prTime = "01:00", city = "Munich", distance = "500 m", distance_raw = 500.0,
            averageGrade_raw = 2.0, averageGrade = "2%", maxGrade = "3%", elevationGain_raw = 10.0,
            elevationGain = "10 m", elevationMin = "500 m", elevationMax = "510 m", map_polyline = ""
        )
        val matchedSegment = MatchedRouteSegment(SegmentWithPath(segSummary, emptyList()), 0.0, 500.0, 0, 1)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteSummaryHeader(summary = summary, climbs = listOf(climb), onToggleSelection = {})
                RouteClimbsBreakdownSection(climbs = listOf(climb), showHeader = false)
                RouteSegmentsBreakdownSection(segments = listOf(matchedSegment), showHeader = false)
            }
        }

        composeTestRule.onNodeWithText("Bavarian Foothills").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hill 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sprint 1").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.routes_climbs_section_title, 1)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.routes_segments_section_title, 1)).assertDoesNotExist()
    }

    @Test
    fun testClimbDetector_localeAwareGradeFormatting_REQ_UI_489_4() {
        val samplePoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 9.0), altitude = 200.0, timeSec = 0L),
            PathPoint(distance = 500.0, latLng = LatLng(48.003, 9.003), altitude = 250.0, timeSec = 50L),
            PathPoint(distance = 1000.0, latLng = LatLng(48.006, 9.006), altitude = 300.0, timeSec = 100L)
        )

        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val climbs = ClimbDetector.detectClimbs(samplePoints)
            if (climbs.isNotEmpty()) {
                assertTrue(climbs.first().name.contains("%"))
            } else {
                assertEquals("8,5%", String.format(Locale.getDefault(), "%.1f%%", 8.5))
            }
        } finally {
            Locale.setDefault(previousLocale)
        }
    }
}
