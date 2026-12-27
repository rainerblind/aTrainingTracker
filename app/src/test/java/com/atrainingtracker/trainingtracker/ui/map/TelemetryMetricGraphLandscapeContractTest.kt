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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Behavioral Compose UI and mathematical verification suite for TST-UI-396 / REQ-UI-431 / REQ-UI-2823.2:
 * Compact Aligned Marginal Zone Distribution Bars right of [TelemetryMetricGraph] in Landscape Mode.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h412dp-land-xxhdpi")
class TelemetryMetricGraphLandscapeContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..10).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0,
            timeSec = i * 20L,
            hr = 115 + i * 8,
            power = 150 + i * 35
        )
    }

    private fun buildZoneData(): ZoneDistributionData {
        val entries = listOf(
            ZoneTimeEntry(1, 0, 100L, 10f, Color.Blue),
            ZoneTimeEntry(2, 0, 300L, 30f, Color.Green),
            ZoneTimeEntry(3, 0, 400L, 40f, Color.Yellow),
            ZoneTimeEntry(4, 0, 150L, 15f, Color(0xFFFF9800)),
            ZoneTimeEntry(5, 0, 50L, 5f, Color.Red)
        )
        val histogramBins = listOf(
            TelemetryHistogramBin(0, 100, 120, 100L, 10f, 1, Color.Blue),
            TelemetryHistogramBin(1, 120, 140, 300L, 30f, 2, Color.Green),
            TelemetryHistogramBin(2, 140, 160, 400L, 40f, 3, Color.Yellow),
            TelemetryHistogramBin(3, 160, 180, 150L, 15f, 4, Color(0xFFFF9800)),
            TelemetryHistogramBin(4, 180, 200, 50L, 5f, 5, Color.Red)
        )
        return ZoneDistributionData(
            totalActiveTimeSec = 1000L,
            entries = entries,
            histogram = TelemetryHistogramData(
                binWidth = 20,
                dataMin = 100,
                dataMax = 200,
                totalActiveTimeSec = 1000L,
                bins = histogramBins
            )
        )
    }

    @Test
    @Tst("TST-UI-396.1", "TST-UI-2823.2")
    fun testLandscapeProportionalDualPaneLayoutComposition() {
        val path = buildPath()
        val zoneData = buildZoneData()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        TelemetryMetricGraph(
                            pathPoints = path,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = null,
                            onDistanceSelected = {},
                            hrZoneThresholds = HeartRateZoneThresholds(120, 140, 160, 180),
                            zoneDistribution = zoneData,
                            zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("landscape_dual_pane_hr")
                        )
                        AlignedMarginalLinearDistribution(
                            bins = emptyList(),
                            dataMin = 100.0,
                            dataMax = 200.0
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val rowBounds = composeTestRule.onNodeWithTag("landscape_dual_pane_hr").getUnclippedBoundsInRoot()
        val canvasBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").getUnclippedBoundsInRoot()
        val totalWidth = (rowBounds.right - rowBounds.left).value
        val chartWidth = (canvasBounds.right - canvasBounds.left).value
        val ratio = chartWidth / totalWidth

        assertTrue("Landscape chart pane ratio ($ratio) must approximate 72%", ratio in 0.70f..0.74f)
        val bitmap = composeTestRule.onNodeWithTag("landscape_dual_pane_hr").captureToImage()
        assertTrue(bitmap.width > 0 && bitmap.height > 0)
    }

    @Test
    @Tst("TST-UI-396.2", "TST-UI-2823.2")
    fun testVerticalYAxisCoordinateAlignmentMath() {
        val dataMin = 100.0
        val dataMax = 200.0
        val topPaddingPx = 10f
        val chartHeightPx = 76f

        val z5Top = TelemetryZoneMath.mapTelemetryValueToY(200.0, dataMin, dataMax, topPaddingPx, chartHeightPx, false)
        val z5Bottom = TelemetryZoneMath.mapTelemetryValueToY(180.0, dataMin, dataMax, topPaddingPx, chartHeightPx, false)
        assertEquals(topPaddingPx, z5Top, 0.001f)
        assertEquals(topPaddingPx + 0.2f * chartHeightPx, z5Bottom, 0.001f)
        assertTrue("z5Top must be higher (smaller Y) than z5Bottom", z5Top < z5Bottom)

        val z1Top = TelemetryZoneMath.mapTelemetryValueToY(120.0, dataMin, dataMax, topPaddingPx, chartHeightPx, false)
        val z1Bottom = TelemetryZoneMath.mapTelemetryValueToY(100.0, dataMin, dataMax, topPaddingPx, chartHeightPx, false)
        assertEquals(topPaddingPx + chartHeightPx, z1Bottom, 0.001f)
        assertEquals(topPaddingPx + 0.8f * chartHeightPx, z1Top, 0.001f)
        assertEquals(abs(z5Top - z5Bottom), abs(z1Top - z1Bottom), 0.001f)
    }

    @Test
    @Tst("TST-UI-396.3", "TST-UI-2823.2")
    fun testGranularMetricsLegibilityAndFormatting() {
        val formatter = TimeFormatter()
        assertEquals("19:40 min", formatter.format_with_units(1180L))
        assertEquals("50 sec", formatter.format_with_units(50L))
        assertEquals("1:02:05 h", formatter.format_with_units(3725L))
    }

    @Test
    @Tst("TST-UI-396.4", "TST-UI-2823.2")
    fun testSynchronousDisplayModeSwitching_composesAllModesWithoutCrash() {
        val path = buildPath()
        val zoneData = buildZoneData()
        var activeMode by mutableStateOf(ZoneCardDisplayMode.FIVE_ZONES)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = path,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = null,
                        onDistanceSelected = {},
                        hrZoneThresholds = HeartRateZoneThresholds(120, 140, 160, 180),
                        zoneDistribution = zoneData,
                        zoneDisplayMode = activeMode
                    )
                }
            }
        }

        for (mode in ZoneCardDisplayMode.entries) {
            composeTestRule.runOnIdle { activeMode = mode }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        }
    }

    @Test
    @Tst("TST-UI-443.3", "TST-UI-2823.2")
    fun testLandscapeMarginalHistogram_usesLinearBinsAndGuardsEmptyAndOutOfDomainTracks() {
        val regularBins = listOf(
            TelemetryHistogramBin(0, 100, 200, 500L, 50f, 1, Color.Blue),
            TelemetryHistogramBin(1, 200, 300, 0L, 25f, 2, Color.Green),
            TelemetryHistogramBin(2, 300, 400, 400L, 40f, 3, Color.Yellow)
        )
        val overflowBin = TelemetryHistogramBin(3, 400, 600, 100L, 10f, 7, Color.Magenta, isOverflow = true)
        val returnBin = TelemetryHistogramBin(0, 100, 400, 900L, 90f, 1, Color.Gray, isReturn = true)
        val sprintBins = listOf(
            TelemetryHistogramBin(1, 400, 500, 60L, 6f, 6, Color.Red),
            TelemetryHistogramBin(2, 500, 600, 40L, 4f, 7, Color.Magenta)
        )
        val sprintTail = TelemetryHistogramData(
            binWidth = 100,
            dataMin = 400,
            dataMax = 600,
            totalActiveTimeSec = 1000L,
            bins = listOf(returnBin) + sprintBins
        )
        val foldedData = TelemetryHistogramData(
            binWidth = 100,
            dataMin = 100,
            dataMax = 600,
            totalActiveTimeSec = 1000L,
            bins = regularBins + overflowBin,
            tailCutoff = 400,
            sprintTail = sprintTail
        )

        val linearBins = foldedData.linearBins
        assertEquals(5, linearBins.size)
        assertTrue("No overflow bin in linear projection", linearBins.none { it.isOverflow })
        assertNotNull(foldedData.sprintTail)

        // Verify ATT-5311 out-of-domain filtering + clamping on real production computeMarginalBarVerticalBounds
        val dataMin = 100.0
        val dataMax = 450.0
        val topPaddingPx = 10f
        val chartHeightPx = 76f
        val valueToY: (Double) -> Float = { v ->
            TelemetryZoneMath.mapTelemetryValueToY(v, dataMin, dataMax, topPaddingPx, chartHeightPx, isInverted = false)
        }
        assertNull("Bin [0..100] below dataMin must return null", computeMarginalBarVerticalBounds(0.0, 100.0, dataMin, dataMax, valueToY, 1f))
        assertNull("Out-of-domain bin [500..600] must return null (ATT-5311)", computeMarginalBarVerticalBounds(500.0, 600.0, dataMin, dataMax, valueToY, 1f))
        val clampedTopBounds = computeMarginalBarVerticalBounds(400.0, 500.0, dataMin, dataMax, valueToY, 1f)
        assertNotNull("Boundary bin [400..500] clamped to [400..450] must render cleanly", clampedTopBounds)
        assertEquals(topPaddingPx, clampedTopBounds!!.rectTop, 0.01f)
        assertTrue("Clamped bin height must exceed 1f", clampedTopBounds.rectHeight > 5f)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(color = Color.White) {
                    AlignedMarginalZoneDistribution(
                        zoneDistribution = ZoneDistributionData(1000L, emptyList(), foldedData),
                        zoneDisplayMode = ZoneCardDisplayMode.HISTOGRAM,
                        zoneBands = emptyList(),
                        dataMin = dataMin,
                        dataMax = dataMax,
                        metricType = TelemetryMetricType.POWER,
                        modifier = Modifier.testTag("aligned_marginal_zone_dist")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val pixelMap = composeTestRule.onNodeWithTag("aligned_marginal_zone_dist").captureToImage().toPixelMap()
        assertTrue(pixelMap.width > 0 && pixelMap.height > 0)

        var magentaPixels = 0
        var activeBluePixels = 0
        var solidGreenPixels = 0
        var faintGreenTrackPixels = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val c = pixelMap[x, y]
                if (c.red > 0.7f && c.blue > 0.7f && c.green < 0.35f) magentaPixels++
                if (c.blue > 0.6f && c.red < 0.4f && c.green < 0.4f) activeBluePixels++
                if (c.green > 0.6f && c.red < 0.4f && c.blue < 0.4f) solidGreenPixels++
                if (c.green > 0.9f && c.red in 0.70f..0.92f && c.blue in 0.70f..0.92f) faintGreenTrackPixels++
            }
        }
        assertEquals("Out-of-domain Magenta bin [500..600] must NOT draw any pixels above dataMax (ATT-5311)", 0, magentaPixels)
        assertEquals("Empty Green bin [200..300] (durationSec = 0L) must NOT render solid foreground pixels", 0, solidGreenPixels)
        assertTrue("Empty Green bin [200..300] must still render its faint background track (Rule 69)", faintGreenTrackPixels > 0)
        assertTrue("Active Blue bin [100..200] must render foreground pixels", activeBluePixels > 0)
    }
}
