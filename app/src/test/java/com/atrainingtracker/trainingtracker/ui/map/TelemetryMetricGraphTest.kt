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
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramCalculator
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral JVM and Robolectric Compose UI tests for continuous [TelemetryMetricGraph]s,
 * presence verification, dynamic metric extraction, pace formatting, milestone decimation,
 * marginal histograms, and [MapDetailLayout] integration
 * (TST-UI-160, TST-UI-174, TST-UI-219, TST-UI-2823.2, REQ-UI-206, REQ-UI-2823.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildRichPath(): List<PathPoint> = (0..12).map { i ->
        PathPoint(
            distance = i * 500.0,
            latLng = LatLng(48.10 + i * 0.001, 11.50),
            altitude = 500.0 + i * 8.0,
            timeSec = i * 60L,
            speedMps = 4.0 + (i % 4) * 0.8,
            hr = 135 + (i % 5) * 6,
            power = 210 + (i % 4) * 25
        )
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testHasHeartRateSpeedPowerData_validation() {
        val dummyLatLng = LatLng(48.0, 11.0)
        assertFalse(TelemetryMetricUtils.hasHeartRateData(null))
        assertFalse(TelemetryMetricUtils.hasHeartRateData(emptyList()))
        assertFalse(TelemetryMetricUtils.hasSpeedData(null))
        assertFalse(TelemetryMetricUtils.hasPowerData(null))

        val noData = listOf(
            PathPoint(distance = 100.0, latLng = dummyLatLng, altitude = 500.0, hr = 0, speedMps = 0.0, power = 0)
        )
        assertFalse(TelemetryMetricUtils.hasHeartRateData(noData))
        assertFalse(TelemetryMetricUtils.hasSpeedData(noData))
        assertFalse(TelemetryMetricUtils.hasPowerData(noData))

        val withData = listOf(
            PathPoint(distance = 200.0, latLng = dummyLatLng, altitude = 502.0, hr = 145, speedMps = 6.5, power = 250)
        )
        assertTrue(TelemetryMetricUtils.hasHeartRateData(withData))
        assertTrue(TelemetryMetricUtils.hasSpeedData(withData))
        assertTrue(TelemetryMetricUtils.hasPowerData(withData))
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testExtractMetricValue_heartRatePowerSpeedAndPace() {
        val pt = PathPoint(
            distance = 1000.0,
            latLng = LatLng(48.0, 11.0),
            altitude = 550.0,
            hr = 155,
            power = 280,
            speedMps = 10.0
        )

        assertEquals(155.0, TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.HEART_RATE, MyUnits.METRIC)!!, 0.001)
        assertEquals(280.0, TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.POWER, MyUnits.METRIC)!!, 0.001)
        assertEquals(36.0, TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.SPEED, MyUnits.METRIC)!!, 0.001)
        assertEquals(22.369, TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.SPEED, MyUnits.IMPERIAL)!!, 0.01)
        assertEquals(3.0, TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.PACE, MyUnits.METRIC)!!, 0.01)
        assertEquals(
            100.0 / 60.0,
            TelemetryMetricUtils.extractMetricValue(pt, TelemetryMetricType.PACE, MyUnits.METRIC, paceCeilingMinKm = 1.5f)!!,
            0.01
        )
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_rendersWithMatchingHorizontalBoundsToElevationProfile() {
        val points = buildRichPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        ElevationProfile(
                            pathPoints = points,
                            currentDistance = 1500.0,
                            showZoomControls = true,
                            alignWithTelemetryCharts = true,
                            modifier = Modifier.testTag("aligned_elev")
                        )
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.SPEED,
                            currentDistance = 1500.0,
                            onDistanceSelected = {},
                            headerTitle = "Speed"
                        )
                        TelemetryMetricGraph(
                            pathPoints = points,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = 1500.0,
                            onDistanceSelected = {},
                            headerTitle = "Heart Rate"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Speed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Heart Rate").assertIsDisplayed()
        val elevRoot = composeTestRule.onNodeWithTag("aligned_elev")
        val elevContainer = composeTestRule.onNodeWithTag("elevation_profile_canvas_container")
        elevRoot.assertIsDisplayed()
        elevContainer.assertIsDisplayed()
        val elevBounds = elevContainer.getUnclippedBoundsInRoot()
        val speedBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_SPEED").getUnclippedBoundsInRoot()
        val hrBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").getUnclippedBoundsInRoot()
        assertEquals(elevBounds.left.value, speedBounds.left.value, 1.0f)
        assertEquals(elevBounds.right.value, speedBounds.right.value, 1.0f)
        assertEquals((elevBounds.right - elevBounds.left).value, (speedBounds.right - speedBounds.left).value, 1.0f)
        assertEquals(elevBounds.left.value, hrBounds.left.value, 1.0f)
        assertEquals(elevBounds.right.value, hrBounds.right.value, 1.0f)
        assertEquals((speedBounds.right - speedBounds.left).value, (hrBounds.right - hrBounds.left).value, 1.0f)
        assertTrue("ElevationProfile must appear above Speed graph", elevBounds.top < speedBounds.top)
        assertTrue("Speed header must appear above Heart Rate header", speedBounds.top < hrBounds.top)
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testMapDetailLayout_rendersTelemetryChartsSectionAndOrdering() {
        val points = buildRichPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    MapDetailLayout(
                        bSportType = BSportType.BIKE,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = points,
                        header = { Text("Detail") },
                        displayOptions = MapDetailDisplayOptions(
                            showMap = false,
                            showHeader = false,
                            showZoomControls = true,
                            showElevationProfile = false,
                            showTelemetryCharts = true
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("workout_detail_section_CHARTS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_SPEED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_POWER").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_zoomedCoordinateMappingAndScrubbing() {
        val points = buildRichPath()
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = points,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = 3000.0,
                        onDistanceSelected = {},
                        zoomScale = 2.0f,
                        startDist = 1500.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()

        val totalDist = 10_000.0
        val visibleSpan2x = ElevationProfileZoomMath.calculateVisibleDistance(totalDist, 2.0f)
        assertEquals(5_000.0, visibleSpan2x, 0.001)
        assertEquals(500f, ElevationProfileZoomMath.distanceToCanvasX(5000.0, 2500.0, visibleSpan2x, 1000f), 0.001f)
        assertEquals(5000.0, ElevationProfileZoomMath.canvasXToDistance(500f, 2500.0, visibleSpan2x, 1000f, totalDist), 0.001)
    }

    @Test
    @Tst("TST-UI-219", "TST-UI-2823.2")
    fun testFormatValue_paceFormattingMetricAndImperial() {
        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        every { mockPrefs.getString(TrainingApplication.SP_UNITS, any()) } returns "METRIC"
        val field = TrainingApplication::class.java.getDeclaredField("cSharedPreferences")
        field.isAccessible = true
        val originalPrefs = field.get(null)
        field.set(null, mockPrefs)

        try {
            val paceFormatter = PaceFormatter()
            val speedFormatter = SpeedFormatter()

            val formattedMetric = TelemetryMetricUtils.formatValue(4.0, TelemetryMetricType.PACE, MyUnits.METRIC, speedFormatter, paceFormatter)
            assertEquals("4:00 min/km", formattedMetric)
            assertEquals("--", TelemetryMetricUtils.formatValue(null, TelemetryMetricType.PACE, MyUnits.METRIC, speedFormatter, paceFormatter))

            every { mockPrefs.getString(TrainingApplication.SP_UNITS, any()) } returns "IMPERIAL"
            val formattedImperial = TelemetryMetricUtils.formatValue(8.5, TelemetryMetricType.PACE, MyUnits.IMPERIAL, speedFormatter, paceFormatter)
            assertEquals("8:30 min/mile", formattedImperial)
        } finally {
            field.set(null, originalPrefs)
        }
    }

    @Test
    @Tst("TST-UI-219", "TST-UI-2823.2")
    fun testExtractMetricValue_paceStoppedThresholdAndMmSsFormat() {
        val dummyLatLng = LatLng(48.0, 11.0)
        val fastPt = PathPoint(distance = 500.0, latLng = dummyLatLng, altitude = 500.0, speedMps = 4.166666666666667)
        assertEquals(4.0, TelemetryMetricUtils.extractMetricValue(fastPt, TelemetryMetricType.PACE, MyUnits.METRIC)!!, 0.01)

        val stoppedPt = PathPoint(distance = 500.0, latLng = dummyLatLng, altitude = 500.0, speedMps = 0.50)
        assertNull(TelemetryMetricUtils.extractMetricValue(stoppedPt, TelemetryMetricType.PACE, MyUnits.METRIC))
        assertEquals("5:30", TelemetryMetricUtils.formatPaceMinutes(5.5))
    }

    @Test
    @Tst("TST-UI-174", "TST-UI-2823.2")
    fun testMilestoneLabelFormattingAndDecimation() {
        assertEquals("2", TelemetryMetricUtils.formatMilestoneLabel(2000.0, 17820.0, MyUnits.METRIC))
        assertEquals("500m", TelemetryMetricUtils.formatMilestoneLabel(500.0, 1200.0, MyUnits.METRIC))
        assertEquals("2", TelemetryMetricUtils.formatMilestoneLabel(2.0 * BANALService.METER_PER_MILE, 17820.0, MyUnits.IMPERIAL))

        assertFalse(TelemetryMetricUtils.shouldRenderMilestoneLabel(80f, 110f, 0f, 120f, 800f, 36f))
        assertFalse(TelemetryMetricUtils.shouldRenderMilestoneLabel(780f, 810f, 600f, 120f, 800f, 36f))
        assertFalse(TelemetryMetricUtils.shouldRenderMilestoneLabel(210f, 240f, 200f, 120f, 800f, 36f))
        assertTrue(TelemetryMetricUtils.shouldRenderMilestoneLabel(250f, 280f, 200f, 120f, 800f, 36f))
    }

    @Test
    @Tst("TST-UI-160", "TST-UI-2823.2")
    fun testComputeLinearMarginalHistogram_functionalValidation() {
        val bins = TelemetryHistogramCalculator.computeLinearMarginalHistogram(
            values = listOf(10.0, 15.0, 20.0, 25.0, 30.0),
            timestamps = listOf(0L, 2L, 4L, 6L, 8L),
            dataMin = 10.0,
            dataMax = 30.0,
            numBins = 20,
            color = Color.Blue
        )
        assertEquals(20, bins.size)
        assertTrue(kotlin.math.abs(bins.sumOf { it.percentage.toDouble() } - 100.0) < 0.1)
        assertTrue(TelemetryHistogramCalculator.computeLinearMarginalHistogram(emptyList(), emptyList(), 10.0, 20.0, color = Color.Blue).isEmpty())
        assertNotNull(bins.firstOrNull())
    }
}
