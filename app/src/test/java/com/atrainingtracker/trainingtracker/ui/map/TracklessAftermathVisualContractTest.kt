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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI verification for trackless aftermath rendering in [MapDetailLayout]
 * (REQ-UI-235, REQ-UI-2823.2, TST-UI-194.3, TST-UI-2823.2, ATT-2006).
 * Verifies map suppression, time-domain telemetry routing, rendering of telemetry graphs even
 * when `showElevationProfile = false`, and instantaneous scrubbing badge readout in the overlay.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TracklessAftermathVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildTracklessWorkoutPoints(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 0L, hr = 122, power = 160),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 300L, hr = 148, power = 215),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 600L, hr = 164, power = 250)
    )

    @Test
    @Tst("TST-UI-194.3", "TST-UI-2823.2")
    fun testMapDetailLayout_tracklessAftermathRendersTelemetryGraphsAndScrubReadoutWithoutMapOrElevation() {
        val tracklessPoints = buildTracklessWorkoutPoints()
        assertTrue(ProfileDomainMath.isTracklessWorkout(tracklessPoints))
        assertFalse(ProfileDomainMath.isTracklessWorkout(listOf(PathPoint(100.0, LatLng(48.1, 11.5), timeSec = 30L))))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    MapDetailLayout(
                        bSportType = BSportType.BIKE,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = tracklessPoints,
                        header = { Text("Indoor Cycling") },
                        displayOptions = MapDetailDisplayOptions(
                            showMap = false,
                            showHeader = true,
                            showZoomControls = true,
                            showElevationProfile = false,
                            showTelemetryCharts = true
                        ),
                        analyticsOptions = MapDetailAnalyticsOptions(
                            externalScrubDistance = 300.0
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Indoor Cycling").assertIsDisplayed()
        composeTestRule.onNodeWithTag("workout_detail_section_ELEVATION").assertDoesNotExist()
        composeTestRule.onNodeWithTag("workout_detail_section_CHARTS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_POWER").assertIsDisplayed()
        composeTestRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scrubbing_telemetry_badge").assertIsDisplayed()
    }
}
