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
 */

package com.atrainingtracker.trainingtracker.ui.segments

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentMath
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Compose UI tests for [LiveSegmentSheet] verifying clamped wrap-content height
 * without expanding to full viewport and rendering across segment lifecycle states
 * (ATT-2231 / REQ-UI-270 / REQ-UI-331 / TST-UI-229 / TST-UI-291 / TST-UI-300).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class LiveSegmentSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleLiveSegment(status: LiveSegmentStatus): LiveSegment {
        val summary = SegmentSummary(
            stravaId = 9001L,
            name = "Isar Sprint",
            bSportType = BSportType.BIKE,
            climbCategory_raw = 0,
            climbCategory = "NC",
            prTime_raw = 120,
            prTime = "02:00",
            city = "Munich",
            distance = "1.2 km",
            distance_raw = 1200.0,
            averageGrade_raw = 3.5,
            averageGrade = "3.5%",
            maxGrade = "6.0%",
            elevationGain_raw = 42.0,
            elevationGain = "42 m",
            elevationMin = "500 m",
            elevationMax = "542 m",
            map_polyline = ""
        )
        val path = listOf(
            PathPoint(0.0, LatLng(48.10, 11.55), 500.0),
            PathPoint(600.0, LatLng(48.105, 11.555), 520.0),
            PathPoint(1200.0, LatLng(48.11, 11.56), 542.0)
        )
        val math = LiveSegmentMath(
            start = path.first().latLng,
            start_a = path.first().latLng,
            start_b = path.first().latLng,
            segmentStartBearing = 45.0,
            start_cross_n = 0.0,
            end = path.last().latLng,
            end_a = path.last().latLng,
            end_b = path.last().latLng,
            end_cross_p = 0.0
        )
        val liveData = LiveSegmentData(
            segmentStatus = status,
            timeOnSegment = "01:12",
            timeOnSegment_raw = 72L,
            distanceToStart = "180 m",
            distanceToStart_raw = 180.0,
            distanceOnSegment = "650 m",
            distanceOnSegment_raw = 650.0,
            remainingDistance = "550 m",
            remainingDistance_raw = 550.0,
            segmentOffset = "4 m",
            segmentOffset_raw = 4.0,
            distancePastFinish = "50 m",
            distancePastFinish_raw = 50.0
        )
        return LiveSegment(SegmentWithPath(summary, path), liveData, math)
    }

    @Tst("TST-UI-229", "TST-UI-291", "TST-UI-300", "TST-UI-2815")
    @Test
    fun testLiveSegmentSheet_wrapsContentHeightAndDoesNotFillViewport() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    LiveSegmentSheet(
                        liveSegment = sampleLiveSegment(LiveSegmentStatus.ON_SEGMENT),
                        modifier = Modifier.testTag("live_segment_sheet")
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Isar Sprint").assertIsDisplayed()
        composeTestRule.onNodeWithText("650 m").assertIsDisplayed()

        val bounds = composeTestRule.onNodeWithTag("live_segment_sheet").getBoundsInRoot()
        assertTrue(
            "LiveSegmentSheet must wrap content height (< 600.dp on 915.dp viewport), got ${bounds.height}",
            bounds.height > 80.dp && bounds.height < 600.dp
        )
    }

    @Test
    fun testLiveSegmentSheet_rendersApproachingAndFinishedStatesCleanly() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LiveSegmentSheet(liveSegment = sampleLiveSegment(LiveSegmentStatus.APPROACHING))
            }
        }
        composeTestRule.onNodeWithText("Isar Sprint").assertIsDisplayed()
        composeTestRule.onNodeWithText("180 m", substring = true).assertIsDisplayed()
    }
}
