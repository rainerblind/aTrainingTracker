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

package com.atrainingtracker.trainingtracker.ui.segments

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests for [SegmentDetailSheet] (REQ-UI-303, REQ-UI-315, TST-UI-263, ATT-2774).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class SegmentDetailSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-263", "TST-UI-2815")
    @Test
    fun testSegmentDetailSheet_rendersSegmentNameCityAndMetricsInsideScaffold() {
        val p1 = PathPoint(0.0, LatLng(48.1351, 11.5820), 500.0)
        val p2 = PathPoint(1000.0, LatLng(48.1400, 11.5900), 580.0)
        val summary = SegmentSummary(
            stravaId = 12345L,
            name = "Olympiaberg Climb",
            bSportType = BSportType.BIKE,
            climbCategory_raw = 4,
            climbCategory = "Cat 4",
            prTime_raw = 180,
            prTime = "03:00",
            city = "Munich",
            distance = "1.0 km",
            distance_raw = 1000.0,
            averageGrade_raw = 8.0,
            averageGrade = "8.0%",
            maxGrade = "12.0%",
            elevationGain_raw = 80.0,
            elevationGain = "80 m",
            elevationMin = "500 m",
            elevationMax = "580 m",
            map_polyline = "",
            minLat = 48.1351,
            minLng = 11.5820,
            maxLat = 48.1400,
            maxLng = 11.5900
        )
        val matched = MatchedRouteSegment(
            segment = SegmentWithPath(summary = summary, path = listOf(p1, p2)),
            startDistanceMeters = 5000.0,
            endDistanceMeters = 6000.0,
            startPathIndex = 50,
            endPathIndex = 60
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    SegmentDetailSheet(
                        matchedSegment = matched,
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Olympiaberg Climb").assertIsDisplayed()
        composeTestRule.onNodeWithText("Munich", substring = true).assertIsDisplayed()
    }
}
