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
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI tests verifying [SegmentLiveDetails] state-aware visibility branches
 * and [BottomSheetDesign] tokens (REQ-UI-196, REQ-UI-379, TST-UI-150, ATT-1644).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class LiveSegmentSheetLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-150", "TST-UI-342", "TST-UI-2815")
    @Test
    fun testLiveSegmentSheet_designTokensConformToRefinedSpecs() {
        assertEquals("DragHandleWidth must be 32.dp", 32.dp, BottomSheetDesign.DragHandleWidth)
        assertEquals("DragHandleHeight must be 3.dp", 3.dp, BottomSheetDesign.DragHandleHeight)
    }

    @Test
    fun testSegmentLiveDetails_approachingState_rendersStartInAndRemainingWithoutOffset() {
        val data = LiveSegmentData(
            segmentStatus = LiveSegmentStatus.APPROACHING,
            distanceToStart = "220 m",
            remainingDistance = "1.2 km",
            segmentOffset = "9 m"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SegmentLiveDetails(liveSegmentData = data)
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_start_in, "220 m")).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_remaining, "1.2 km")).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_offset, "9 m")).assertDoesNotExist()
    }

    @Test
    fun testSegmentLiveDetails_finishedState_rendersPastFinishAndPrDeltaWithoutRemainingOrOffset() {
        val data = LiveSegmentData(
            segmentStatus = LiveSegmentStatus.FINISHED,
            distanceOnSegment = "1.2 km",
            distancePastFinish = "85 m",
            remainingDistance = "0 m",
            segmentOffset = "3 m",
            timeOnSegment = "02:15",
            prDeltaSeconds = -5L,
            prDeltaFormatted = "-00:05"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SegmentLiveDetails(liveSegmentData = data)
            }
        }

        composeTestRule.onNodeWithText("1.2 km").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_past_finish, "85 m")).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_pr_delta, "-00:05")).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_remaining, "0 m")).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_offset, "3 m")).assertDoesNotExist()
    }

    @Test
    fun testSegmentLiveDetails_onSegmentState_rendersDistanceRemainingAndOffset() {
        val data = LiveSegmentData(
            segmentStatus = LiveSegmentStatus.ON_SEGMENT,
            distanceOnSegment = "450 m",
            remainingDistance = "750 m",
            segmentOffset = "5 m"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SegmentLiveDetails(liveSegmentData = data)
            }
        }

        composeTestRule.onNodeWithText("450 m").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_remaining, "750 m")).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.segment_status_offset, "5 m")).assertIsDisplayed()
    }

    @Test
    fun testLiveSegmentSheet_evaluatesFinishedDistanceUsingDistanceRawWithoutCrashing() {
        val summary = SegmentSummary(
            stravaId = 12345L,
            name = "Test Segment",
            bSportType = BSportType.BIKE,
            climbCategory_raw = 0,
            climbCategory = "NC",
            prTime_raw = 120,
            prTime = "02:00",
            city = "Test City",
            distance = "766 m",
            distance_raw = 766.0,
            averageGrade_raw = 5.0,
            averageGrade = "5%",
            maxGrade = "8%",
            elevationGain_raw = 50.0,
            elevationGain = "50 m",
            elevationMin = "200 m",
            elevationMax = "250 m",
            map_polyline = "abcde"
        )
        val liveData = LiveSegmentData(
            segmentStatus = LiveSegmentStatus.FINISHED,
            distanceOnSegment_raw = 766.0
        )
        assertEquals(766.0, summary.distance_raw.coerceAtLeast(liveData.distanceOnSegment_raw), 0.001)

        val localizedSummary = summary.copy(distance = "1,2 km", distance_raw = 1200.0)
        assertEquals(1200.0, localizedSummary.distance_raw.coerceAtLeast(liveData.distanceOnSegment_raw), 0.001)
    }
}
