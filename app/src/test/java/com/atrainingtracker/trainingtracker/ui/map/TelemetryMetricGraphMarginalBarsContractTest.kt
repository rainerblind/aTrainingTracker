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
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI and mathematical tests verifying REQ-UI-251 / REQ-UI-443.2 / REQ-UI-2823.2:
 * Integrated minimalist marginal zone bars & histogram right of [TelemetryMetricGraph] in portrait mode,
 * synchronous [ZoneCardDisplayMode] hoisting across zone cards, and [MapDetailLayout] wiring.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TelemetryMetricGraphMarginalBarsContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildZoneDistribution(): ZoneDistributionData {
        val entries = listOf(
            ZoneTimeEntry(1, 0, 100L, 10f, Color.Blue),
            ZoneTimeEntry(2, 0, 300L, 30f, Color.Green),
            ZoneTimeEntry(3, 0, 400L, 40f, Color.Yellow),
            ZoneTimeEntry(4, 0, 150L, 15f, Color(0xFFFF9800)),
            ZoneTimeEntry(5, 0, 50L, 5f, Color.Red)
        )
        val bins = listOf(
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
                bins = bins
            )
        )
    }

    private fun buildPath(): List<PathPoint> = (0..10).map { i ->
        PathPoint(
            distance = i * 100.0,
            latLng = LatLng(48.10 + i * 0.0002, 11.50),
            altitude = 500.0,
            timeSec = i * 20L,
            hr = 110 + i * 8,
            power = 150 + i * 25
        )
    }

    @Test
    @Tst("TST-UI-210", "TST-UI-2823.2")
    fun testTelemetryMetricGraph_rendersPortraitMarginalBarsAcrossModes() {
        val path = buildPath()
        val zoneData = buildZoneDistribution()
        var mode by mutableStateOf(ZoneCardDisplayMode.FIVE_ZONES)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryMetricGraph(
                        pathPoints = path,
                        metricType = TelemetryMetricType.HEART_RATE,
                        currentDistance = 300.0,
                        onDistanceSelected = {},
                        hrZoneThresholds = HeartRateZoneThresholds(120, 140, 160, 180),
                        zoneDistribution = zoneData,
                        zoneDisplayMode = mode,
                        modifier = Modifier.testTag("portrait_marginal_hr_graph")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        val zonesBitmap = composeTestRule.onNodeWithTag("portrait_marginal_hr_graph").captureToImage()
        assertTrue(zonesBitmap.width > 0 && zonesBitmap.height > 0)

        composeTestRule.runOnIdle { mode = ZoneCardDisplayMode.HISTOGRAM }
        composeTestRule.waitForIdle()
        val histBitmap = composeTestRule.onNodeWithTag("portrait_marginal_hr_graph").captureToImage()
        assertTrue(histBitmap.width > 0 && histBitmap.height > 0)
    }

    @Test
    @Tst("TST-UI-210", "TST-UI-2823.2")
    fun testZoneCards_hoistDisplayModeAndMapDetailLayoutWiresSynchronously() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val histogramLabel = context.getString(R.string.zone_mode_histogram)
        val distribution = buildZoneDistribution()
        val path = buildPath()
        var hrMode by mutableStateOf(ZoneCardDisplayMode.FIVE_ZONES)
        var pwrMode by mutableStateOf(ZoneCardDisplayMode.FIVE_ZONES)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        HeartRateZoneDistributionCard(
                            distribution = distribution,
                            displayMode = hrMode,
                            onDisplayModeChange = { hrMode = it }
                        )
                        PowerZoneDistributionCard(
                            distribution = distribution,
                            displayMode = pwrMode,
                            onDisplayModeChange = { pwrMode = it }
                        )
                        MapDetailLayout(
                            bSportType = BSportType.BIKE,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = path,
                            header = { Text("Sync Header") },
                            displayOptions = MapDetailDisplayOptions(
                                showMap = false,
                                showHeader = false,
                                showZoomControls = true,
                                showElevationProfile = false,
                                showTelemetryCharts = true
                            ),
                            analyticsOptions = MapDetailAnalyticsOptions(
                                hrZoneDistribution = distribution,
                                hrZoneDisplayMode = hrMode,
                                powerZoneDistribution = distribution,
                                powerZoneDisplayMode = pwrMode
                            )
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").assertIsDisplayed()
        composeTestRule.onAllNodes(androidx.compose.ui.test.hasText(histogramLabel))[0].performClick()
        composeTestRule.waitForIdle()
        assertEquals(ZoneCardDisplayMode.HISTOGRAM, hrMode)
    }

    @Test
    @Tst("TST-UI-210", "TST-UI-2823.2")
    fun testMarginalBarMath_5ZonesAndHistogramScaling() {
        val zoneData = buildZoneDistribution()
        val z1DominantEntries = listOf(
            ZoneTimeEntry(1, 0, 800L, 80f, Color.Blue),
            ZoneTimeEntry(2, 0, 50L, 5f, Color.Green),
            ZoneTimeEntry(3, 0, 50L, 5f, Color.Yellow),
            ZoneTimeEntry(4, 0, 50L, 5f, Color(0xFFFF9800)),
            ZoneTimeEntry(5, 0, 50L, 5f, Color.Red)
        )
        val z3Dominant = ZoneDistributionData(1000L, zoneData.entries, zoneData.histogram)
        val z1Dominant = ZoneDistributionData(1000L, z1DominantEntries, zoneData.histogram)
        val zoneBands = TelemetryZoneMath.calculateHeartRateZoneBands(
            HeartRateZoneThresholds(120, 140, 160, 180),
            100.0,
            200.0
        )

        var activeDist by mutableStateOf(z3Dominant)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(color = Color.White) {
                    AlignedMarginalZoneDistribution(
                        zoneDistribution = activeDist,
                        zoneDisplayMode = ZoneCardDisplayMode.FIVE_ZONES,
                        zoneBands = zoneBands,
                        dataMin = 100.0,
                        dataMax = 200.0,
                        metricType = TelemetryMetricType.HEART_RATE,
                        modifier = Modifier.testTag("marginal_5zone_strip")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        fun measureForegroundBarRightPx(pixelMap: androidx.compose.ui.graphics.PixelMap, y: Int): Int {
            var rightMost = -1
            for (x in 0 until pixelMap.width) {
                val p = pixelMap[x, y]
                val chroma = maxOf(p.red, p.green, p.blue) - minOf(p.red, p.green, p.blue)
                if (p.alpha > 0.5f && chroma > 0.50f) {
                    rightMost = x
                }
            }
            return rightMost + 1
        }

        val z3Img = composeTestRule.onNodeWithTag("marginal_5zone_strip").captureToImage().toPixelMap()
        val z3MidY = with(composeTestRule.density) {
            val topPx = TELEMETRY_CHART_TOP_PADDING_DP.dp.toPx()
            val chartH = (z3Img.height.toFloat() - topPx - TELEMETRY_CHART_BOTTOM_PADDING_DP.dp.toPx()).coerceAtLeast(1f)
            TelemetryZoneMath.mapTelemetryValueToY(150.0, 100.0, 200.0, topPx, chartH, isInverted = false).toInt()
        }
        val z1MidY = with(composeTestRule.density) {
            val topPx = TELEMETRY_CHART_TOP_PADDING_DP.dp.toPx()
            val chartH = (z3Img.height.toFloat() - topPx - TELEMETRY_CHART_BOTTOM_PADDING_DP.dp.toPx()).coerceAtLeast(1f)
            TelemetryZoneMath.mapTelemetryValueToY(110.0, 100.0, 200.0, topPx, chartH, isInverted = false).toInt()
        }
        val z3BarPxInZ3Dom = measureForegroundBarRightPx(z3Img, z3MidY)
        val z1BarPxInZ3Dom = measureForegroundBarRightPx(z3Img, z1MidY)
        assertTrue(
            "40% Z3 foreground bar ($z3BarPxInZ3Dom px at y=$z3MidY) must span wider than 10% Z1 bar ($z1BarPxInZ3Dom px at y=$z1MidY)",
            z1BarPxInZ3Dom > 0 && z3BarPxInZ3Dom > z1BarPxInZ3Dom * 2
        )

        composeTestRule.runOnIdle { activeDist = z1Dominant }
        composeTestRule.waitForIdle()
        val z1Img = composeTestRule.onNodeWithTag("marginal_5zone_strip").captureToImage().toPixelMap()
        val z1BarPxInZ1Dom = measureForegroundBarRightPx(z1Img, z1MidY)
        assertTrue(
            "Switching Z1 to 80% ($z1BarPxInZ1Dom px) must expand rendered Z1 width over 10% ($z1BarPxInZ3Dom px)",
            z1BarPxInZ1Dom > z1BarPxInZ3Dom * 4
        )
    }

    @Test
    @Tst("TST-UI-443.2", "TST-UI-2823.2")
    fun testPortraitMarginalHistogram_usesLinearBinsAndGuardsEmptyTracks() {
        val regularBins = listOf(
            TelemetryHistogramBin(0, 100, 200, 500L, 50f, 1, Color.Blue),
            TelemetryHistogramBin(1, 200, 300, 400L, 40f, 2, Color.Green)
        )
        val overflowBin = TelemetryHistogramBin(2, 300, 500, 100L, 10f, 7, Color.Black, isOverflow = true)
        val returnBin = TelemetryHistogramBin(0, 100, 300, 900L, 90f, 1, Color.Gray, isReturn = true)
        val sprintBins = listOf(
            TelemetryHistogramBin(1, 300, 400, 0L, 25f, 6, Color.Magenta),
            TelemetryHistogramBin(2, 400, 500, 100L, 10f, 7, Color.Black)
        )
        val sprintTail = TelemetryHistogramData(
            binWidth = 100,
            dataMin = 300,
            dataMax = 500,
            totalActiveTimeSec = 1000L,
            bins = listOf(returnBin) + sprintBins
        )
        val foldedData = TelemetryHistogramData(
            binWidth = 100,
            dataMin = 100,
            dataMax = 500,
            totalActiveTimeSec = 1000L,
            bins = regularBins + overflowBin,
            tailCutoff = 300,
            sprintTail = sprintTail
        )

        val linearBins = foldedData.linearBins
        assertEquals(4, linearBins.size)
        assertTrue("No overflow bin in linear projection", linearBins.none { it.isOverflow })

        val dataMin = 100.0
        val dataMax = 500.0
        val chartHeightPx = 200f
        val valueToY: (Double) -> Float = { v ->
            TelemetryZoneMath.mapTelemetryValueToY(v, dataMin, dataMax, 0f, chartHeightPx, isInverted = false)
        }

        for (bin in linearBins) {
            val bounds = computeMarginalBarVerticalBounds(
                binRangeMin = bin.rangeMin.toDouble(),
                binRangeMax = bin.rangeMax.toDouble(),
                dataMin = dataMin,
                dataMax = dataMax,
                valueToY = valueToY,
                minBarHeightPx = 1f
            )
            assertTrue("Linear bin ${bin.rangeMin}..${bin.rangeMax} must map inside domain", bounds != null)
            assertEquals(50f, bounds!!.rectHeight, 0.01f)
        }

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
                        modifier = Modifier.testTag("portrait_marginal_hist_empty_guard")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val pixelMap = composeTestRule.onNodeWithTag("portrait_marginal_hist_empty_guard").captureToImage().toPixelMap()
        assertTrue(pixelMap.width > 0 && pixelMap.height > 0)
        var solidMagentaPixels = 0
        var faintMagentaTrackPixels = 0
        var activeBluePixels = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val c = pixelMap[x, y]
                if (c.red > 0.7f && c.blue > 0.7f && c.green < 0.35f) solidMagentaPixels++
                if (c.red > 0.9f && c.blue > 0.9f && c.green in 0.70f..0.92f) faintMagentaTrackPixels++
                if (c.blue > 0.6f && c.red < 0.4f && c.green < 0.4f) activeBluePixels++
            }
        }
        assertEquals("Empty Magenta bin [300..400] (durationSec = 0L) must NOT render solid foreground pixels", 0, solidMagentaPixels)
        assertTrue("Empty Magenta bin [300..400] must still render its faint background track (Rule 69)", faintMagentaTrackPixels > 0)
        assertTrue("Active Blue bin [100..200] must render foreground pixels", activeBluePixels > 0)
    }

    @Test
    @Tst("TST-UI-443.2", "TST-UI-2823.2")
    fun testPortraitMarginalHistogram_filtersOutOfDomainBinsAndPreventsTopBarStacking_ATT_5311() {
        val dataMin = 100.0
        val dataMax = 450.0
        val chartHeightPx = 350f
        val topPaddingPx = 10f
        val valueToY: (Double) -> Float = { v ->
            TelemetryZoneMath.mapTelemetryValueToY(v, dataMin, dataMax, topPaddingPx, chartHeightPx, isInverted = false)
        }

        val allBins = listOf(
            TelemetryHistogramBin(0, 0, 100, 50L, 5f, 1, Color.Blue),
            TelemetryHistogramBin(1, 100, 200, 200L, 20f, 2, Color.Green),
            TelemetryHistogramBin(2, 200, 300, 300L, 30f, 3, Color.Yellow),
            TelemetryHistogramBin(3, 300, 400, 250L, 25f, 4, Color.Yellow),
            TelemetryHistogramBin(4, 400, 500, 100L, 10f, 5, Color.Red),
            TelemetryHistogramBin(5, 500, 600, 50L, 5f, 6, Color.Magenta),
            TelemetryHistogramBin(6, 600, 700, 30L, 3f, 7, Color.Black),
            TelemetryHistogramBin(7, 700, 800, 20L, 2f, 7, Color.Black)
        )

        val renderedBounds = allBins.mapNotNull { bin ->
            computeMarginalBarVerticalBounds(
                binRangeMin = bin.rangeMin.toDouble(),
                binRangeMax = bin.rangeMax.toDouble(),
                dataMin = dataMin,
                dataMax = dataMax,
                valueToY = valueToY,
                minBarHeightPx = 1f
            )
        }

        assertEquals("Only the 4 in-domain bins must produce vertical bounds", 4, renderedBounds.size)
        assertNull(computeMarginalBarVerticalBounds(0.0, 100.0, dataMin, dataMax, valueToY, 1f))
        assertNull(computeMarginalBarVerticalBounds(500.0, 600.0, dataMin, dataMax, valueToY, 1f))

        val topRect = renderedBounds.last()
        assertEquals(topPaddingPx, topRect.rectTop, 0.01f)
        assertEquals(50f, topRect.rectHeight, 0.01f)
        val stackedOnePx = renderedBounds.filter { it.rectTop == topPaddingPx && it.rectHeight == 1f }
        assertEquals("Zero 1px stacked rects at topPaddingPx (ATT-5311)", 0, stackedOnePx.size)
    }
}
