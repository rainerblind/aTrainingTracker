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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentMath
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.segments.LiveSegmentSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] bottom-sheet vs.
 * full-screen padding, `onHeaderHeightMeasured` callback dispatch, defensive spacer handling when
 * lower sections are absent, and [LiveSegmentSheet] bottom-sheet integration
 * (REQ-UI-237, TST-UI-196; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutNavigationBarsPaddingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 510.0),
        PathPoint(distance = 300.0, latLng = LatLng(48.14, 11.58), altitude = 535.0)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_bottomSheetHeaderMeasurementAndDefensiveSpacer() {
        var measuredSheetHeaderDp: Dp? = null

        composeRule.setContent {
            ATrainingTrackerTheme {
                // Bottom-sheet mode with both elevation and analytics absent -> defensive spacer + header measurement
                MapDetailLayout(
                    bSportType = BSportType.RUN,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = null,
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = true,
                        showMap = false,
                        showElevationProfile = false,
                        showTelemetryCharts = false
                    ),
                    callbacks = MapDetailInteractionCallbacks(
                        onHeaderHeightMeasured = { measuredSheetHeaderDp = it }
                    ),
                    header = {
                        Box(modifier = Modifier.fillMaxWidth().height(72.dp).testTag("sheet_header")) {
                            Text("Bottom Sheet Header")
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet_header").assertIsDisplayed()
        assertNotNull("Bottom-sheet mode must report measured header height", measuredSheetHeaderDp)
        assertTrue(
            "Measured header height (${measuredSheetHeaderDp}) must be >= 72.dp",
            (measuredSheetHeaderDp ?: 0.dp) >= 72.dp
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_fullScreenSuppressesHeaderMeasurementAndRendersAnalytics() {
        var measuredFullScreenHeaderDp: Dp? = null

        // Full-screen mode (useStatusBarsPadding = true) suppresses onHeaderHeightMeasured and renders analytics cleanly
        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.RUN,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = samplePath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = true,
                        showHeader = true,
                        showMap = false,
                        showElevationProfile = true,
                        showTelemetryCharts = false
                    ),
                    callbacks = MapDetailInteractionCallbacks(
                        onHeaderHeightMeasured = { measuredFullScreenHeaderDp = it }
                    ),
                    header = { Text("Full Screen Header") },
                    analyticsContent = {
                        Text("Analytics Footer", modifier = Modifier.testTag("analytics_footer"))
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_footer").assertIsDisplayed()
        assertEquals(null, measuredFullScreenHeaderDp)
        val elevBounds = composeRule.onNodeWithTag("workout_detail_section_ELEVATION").getBoundsInRoot()
        val analyticsBounds = composeRule.onNodeWithTag("analytics_footer").getBoundsInRoot()
        assertTrue(
            "Analytics content must stack below elevation section",
            analyticsBounds.top >= elevBounds.bottom - 1.dp && elevBounds.height > 0.dp
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testLiveSegmentSheet_configuresMapDetailLayoutForBottomSheetMode() {
        val summary = SegmentSummary(
            stravaId = 101L,
            name = "Olympiaberg Climb",
            bSportType = BSportType.BIKE,
            climbCategory_raw = 4,
            climbCategory = "4",
            prTime_raw = 90,
            prTime = "01:30",
            city = "Munich",
            distance = "300 m",
            distance_raw = 300.0,
            averageGrade_raw = 8.0,
            averageGrade = "8.0%",
            maxGrade = "12.0%",
            elevationGain_raw = 24.0,
            elevationGain = "24 m",
            elevationMin = "510 m",
            elevationMax = "534 m",
            map_polyline = ""
        )
        val liveSegment = LiveSegment(
            staticData = SegmentWithPath(summary = summary, path = samplePath()),
            liveData = LiveSegmentData(
                segmentStatus = LiveSegmentStatus.ON_SEGMENT,
                distanceOnSegment_raw = 150.0
            ),
            math = LiveSegmentMath(
                start = LatLng(48.13, 11.57),
                start_a = LatLng(48.13, 11.57),
                start_b = LatLng(48.13, 11.57),
                segmentStartBearing = 45.0,
                start_cross_n = 0.0,
                end = LatLng(48.14, 11.58),
                end_a = LatLng(48.14, 11.58),
                end_b = LatLng(48.14, 11.58),
                end_cross_p = 0.0
            )
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                LiveSegmentSheet(liveSegment = liveSegment)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Olympiaberg Climb", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
    }
}
