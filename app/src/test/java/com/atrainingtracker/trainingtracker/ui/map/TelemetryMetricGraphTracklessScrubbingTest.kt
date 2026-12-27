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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Compose UI and domain verification for trackless time-domain scrubbing in
 * [TelemetryMetricGraph] (REQ-UI-235, REQ-UI-2823.2, TST-UI-194.4, TST-UI-2823.2, ATT-2006).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphTracklessScrubbingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildTracklessPoints(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 0L, hr = 120),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 300L, hr = 145),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 600L, hr = 160),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 900L, hr = 155),
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 0.0, timeSec = 1200L, hr = 130)
    )

    @Test
    @Tst("TST-UI-194.4", "TST-UI-2823.2")
    fun testTracklessScrubbing_tappingCanvasDispatchesTimeDomainValueAndNearestPoint() {
        val points = buildTracklessPoints()
        assertTrue("Points must be detected as trackless", ProfileDomainMath.isTracklessWorkout(points))
        assertTrue("Trackless workout must force effective time domain", ProfileDomainMath.isEffectiveTimeDomain(ProfileXAxisDomain.DISTANCE, points))

        var selectedValue: Double? = null
        var selectedPoint: PathPoint? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = points,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = 600.0,
                        onDistanceSelected = { selectedValue = it },
                        onPointSelected = { selectedPoint = it },
                        xAxisDomain = ProfileXAxisDomain.DISTANCE,
                        clearSelectionOnDragEnd = false,
                        modifier = Modifier.testTag("trackless_hr_graph")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trackless_hr_graph").performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()

        val point = requireNotNull(selectedPoint) { "Tapping trackless graph must dispatch nearest PathPoint" }
        val reported = requireNotNull(selectedValue) { "Tapping trackless graph must dispatch time-domain value" }
        assertTrue("Reported trackless scrub value must be > 0.0s (got $reported)", reported > 0.0)
        assertEquals(point.timeSec.toDouble(), reported, 0.001)
    }

    @Test
    @Tst("TST-UI-194.4", "TST-UI-2823.2")
    fun testTracklessTelemetryScrubbingMath_resolveScrubSelectionAndNearestPoint() {
        val tracklessPoints = buildTracklessPoints()
        val resolved50 = TelemetryChartSearch.resolveScrubSelection(
            points = tracklessPoints,
            selectedDomainValue = 600.0,
            isTimeDomain = true,
            isTrackless = true,
            semantics = ChartScrubIndexSemantics.NEAREST
        )
        val point50 = requireNotNull(resolved50.point)
        assertEquals(600L, point50.timeSec)
        assertEquals(160, point50.hr)
        assertEquals(600.0, requireNotNull(resolved50.reportedDistance), 0.001)

        val resolved70 = TelemetryChartSearch.resolveScrubSelection(
            points = tracklessPoints,
            selectedDomainValue = 840.0,
            isTimeDomain = true,
            isTrackless = true,
            semantics = ChartScrubIndexSemantics.NEAREST
        )
        val point70 = requireNotNull(resolved70.point)
        assertEquals(900L, point70.timeSec)
        assertEquals(155, point70.hr)
        assertEquals(900.0, requireNotNull(resolved70.reportedDistance), 0.001)
    }
}
