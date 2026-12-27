/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests verifying that the marginal Altitude Histogram next to
 * [ElevationProfile] is gated on workout context (`showElevationHistogram`) and suppressed
 * for non-workout callers (`alignWithTelemetryCharts = false`), while preserving 72%/28%
 * landscape alignment (REQ-UI-446.1, REQ-UI-2823.1, TST-UI-446.3, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h412dp-land-xxhdpi")
class ElevationProfileHistogramAlignmentContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..12).map { i ->
        PathPoint(
            distance = i * 250.0,
            latLng = LatLng(48.10 + i * 0.001, 11.50),
            altitude = 450.0 + i * 15.0,
            timeSec = i * 30L,
            hr = 140 + i
        )
    }

    @Test
    @Tst("TST-UI-446.3", "TST-UI-2823.1")
    fun testComputeElevationMarginalHistogram_gatesOnAlignWithTelemetryCharts() {
        val path = buildPath()
        val suppressed = computeElevationMarginalHistogram(
            sanitizedPathPoints = path,
            minAlt = 450.0,
            maxAlt = 630.0,
            alignWithTelemetryCharts = false
        )
        assertTrue("Histogram must be empty when alignWithTelemetryCharts is false", suppressed.isEmpty())

        val enabled = computeElevationMarginalHistogram(
            sanitizedPathPoints = path,
            minAlt = 450.0,
            maxAlt = 630.0,
            alignWithTelemetryCharts = true
        )
        assertEquals("Histogram must produce 20 bins when alignWithTelemetryCharts is true", 20, enabled.size)
        assertTrue("Histogram bins must capture total duration > 0", enabled.sumOf { it.durationSec } > 0L)
    }

    @Test
    @Tst("TST-UI-446.3", "TST-UI-2823.1")
    fun testMapDetailLayout_gatesElevationHistogramWhilePreserving72PercentWidthAlignment() {
        val path = buildPath()
        var showHistogram by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(color = androidx.compose.ui.graphics.Color.White) {
                    Column {
                        MapDetailLayout(
                            bSportType = BSportType.BIKE,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = path,
                            header = { Text("Workout Header") },
                            displayOptions = MapDetailDisplayOptions(
                                showMap = false,
                                showHeader = false,
                                showZoomControls = true,
                                showElevationProfile = true,
                                showElevationHistogram = showHistogram,
                                showTelemetryCharts = true
                            ),
                            modifier = Modifier.testTag("workout_histogram_layout")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
        composeTestRule.onNodeWithTag("elevation_profile_canvas_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()

        fun countGreenHistogramPixelsRightPane(map: androidx.compose.ui.graphics.PixelMap): Int {
            var count = 0
            val startX = (map.width * 0.75f).toInt()
            val endX = (map.width * 0.98f).toInt()
            for (y in 0 until map.height) {
                for (x in startX until endX) {
                    val p = map[x, y]
                    if (p.green > p.red + 0.15f && p.green > p.blue + 0.25f) count++
                }
            }
            return count
        }

        fun findRightmostOrangePlotX(map: androidx.compose.ui.graphics.PixelMap): Int {
            var maxX = -1
            val limitX = (map.width * 0.74f).toInt()
            for (y in 0 until map.height) {
                for (x in 0 until limitX) {
                    val p = map[x, y]
                    if (p.red > p.green && p.red > p.blue + 0.18f && p.green >= p.blue) {
                        if (x > maxX) maxX = x
                    }
                }
            }
            return maxX
        }

        val containerBounds = composeTestRule.onNodeWithTag("elevation_profile_canvas_container").getUnclippedBoundsInRoot()
        val hrBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").getUnclippedBoundsInRoot()
        val totalWidth = (containerBounds.right - containerBounds.left).value
        val hrWidth = (hrBounds.right - hrBounds.left).value
        assertTrue("HR telemetry chart must span ~72% ($hrWidth / $totalWidth)", (hrWidth / totalWidth) in 0.70f..0.74f)

        val falseMap = composeTestRule.onNodeWithTag("elevation_profile_canvas_container").captureToImage().toPixelMap()
        assertEquals(
            "showElevationHistogram = false must render ZERO green histogram pixels in right 28% pane",
            0,
            countGreenHistogramPixelsRightPane(falseMap)
        )
        val plotRightFalse = findRightmostOrangePlotX(falseMap)
        assertTrue("Elevation curve must render inside 72% plot pane (maxX=$plotRightFalse of ${falseMap.width})", plotRightFalse > falseMap.width * 0.65f)

        composeTestRule.runOnIdle { showHistogram = true }
        composeTestRule.waitForIdle()

        val trueMap = composeTestRule.onNodeWithTag("elevation_profile_canvas_container").captureToImage().toPixelMap()
        val greenCount = countGreenHistogramPixelsRightPane(trueMap)
        val plotRightTrue = findRightmostOrangePlotX(trueMap)
        assertTrue("showElevationHistogram = true must render marginal green histogram pixels in right 28% pane (got $greenCount)", greenCount > 200)
        assertTrue(
            "Elevation plot right boundary ($plotRightFalse vs $plotRightTrue) must stay aligned when histogram toggles",
            kotlin.math.abs(plotRightFalse - plotRightTrue) <= 4
        )
    }

    @Test
    @Tst("TST-UI-446.3", "TST-UI-2823.1")
    fun testElevationProfile_landscapeAlignsWithOrWithoutHistogram() {
        val path = buildPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(color = androidx.compose.ui.graphics.Color.White) {
                    Column {
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            alignWithTelemetryCharts = false
                        )
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            alignWithTelemetryCharts = true
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val containers = composeTestRule.onAllNodesWithTag("elevation_profile_canvas_container")
        containers.assertCountEquals(2)
        val b1 = containers[0].getUnclippedBoundsInRoot()
        val b2 = containers[1].getUnclippedBoundsInRoot()
        assertEquals((b1.right - b1.left).value, (b2.right - b2.left).value, 1.0f)

        val mapFalse = containers[0].captureToImage().toPixelMap()
        val mapTrue = containers[1].captureToImage().toPixelMap()

        var greenFalse = 0
        var greenTrue = 0
        for (y in 0 until minOf(mapFalse.height, mapTrue.height)) {
            for (x in (mapFalse.width * 0.75f).toInt() until (mapFalse.width * 0.98f).toInt()) {
                val p0 = mapFalse[x, y]
                val p1 = mapTrue[x, y]
                if (p0.green > p0.red + 0.15f && p0.green > p0.blue + 0.25f) greenFalse++
                if (p1.green > p1.red + 0.15f && p1.green > p1.blue + 0.25f) greenTrue++
            }
        }
        assertEquals("alignWithTelemetryCharts = false must suppress right-pane histogram bars", 0, greenFalse)
        assertTrue("alignWithTelemetryCharts = true must render right-pane histogram bars (got $greenTrue)", greenTrue > 200)

        var maxCurveFalse = -1
        var maxCurveTrue = -1
        for (y in 0 until minOf(mapFalse.height, mapTrue.height)) {
            for (x in 0 until (mapFalse.width * 0.74f).toInt()) {
                val p0 = mapFalse[x, y]
                val p1 = mapTrue[x, y]
                if (p0.red > p0.green && p0.red > p0.blue + 0.18f && p0.green >= p0.blue && x > maxCurveFalse) maxCurveFalse = x
                if (p1.red > p1.green && p1.red > p1.blue + 0.18f && p1.green >= p1.blue && x > maxCurveTrue) maxCurveTrue = x
            }
        }
        assertTrue("Both elevation curves must terminate near ~72% ($maxCurveFalse vs $maxCurveTrue)", maxCurveFalse > mapFalse.width * 0.65f)
        assertTrue(
            "Both landscape ElevationProfiles must align inner plot right edges ($maxCurveFalse vs $maxCurveTrue)",
            kotlin.math.abs(maxCurveFalse - maxCurveTrue) <= 4
        )
    }
}
