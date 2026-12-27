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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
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
 * Behavioral Compose UI tests for [TelemetryMetricGraph] and [ElevationProfile] enforcing
 * 72% plot width alignment across zoned and non-zoned stacked charts, zero-double-padding parity,
 * and floating zoom toolbar overlay in landscape mode
 * (REQ-UI-433.3, REQ-UI-433.4, REQ-UI-2823.2, TST-UI-398.3, TST-UI-398.4, TST-UI-2823.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h412dp-land-xxhdpi")
class TelemetryMetricGraphLandscapeAlignmentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = (0..12).map { i ->
        PathPoint(
            distance = i * 250.0,
            latLng = LatLng(48.10 + i * 0.001, 11.50),
            altitude = 450.0 + i * 15.0,
            timeSec = i * 30L,
            speedMps = 7.5 + (i % 4),
            hr = 135 + i * 3
        )
    }

    @Test
    @Tst("TST-UI-398.3", "TST-UI-2823.2")
    fun testZeroExtraRowZoomControls_floatsToolbarWithoutAddingVerticalRow() {
        val path = buildPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    MapDetailLayout(
                        bSportType = BSportType.BIKE,
                        zoomFocus = MapZoomFocus.FIT_PRIMARY,
                        activeScrubPath = path,
                        header = { Text("Landscape Detail") },
                        displayOptions = MapDetailDisplayOptions(
                            showMap = false,
                            showHeader = false,
                            showZoomControls = true,
                            showElevationProfile = true,
                            showTelemetryCharts = true
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val toolbarBounds = composeTestRule.onNodeWithTag("global_telemetry_zoom_toolbar").getUnclippedBoundsInRoot()
        val elevBounds = composeTestRule.onNodeWithTag("workout_detail_section_ELEVATION").getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
        assertTrue(
            "Landscape zoom toolbar (${toolbarBounds.top}) must overlap elevation section top (${elevBounds.top}) rather than reserving an extra row",
            toolbarBounds.top <= elevBounds.top + 32.dp
        )
    }

    @Test
    @Tst("TST-UI-398.4", "TST-UI-2823.2")
    fun testLandscapeStackedCharts_72PercentPlotWidthParityAcrossAllCharts() {
        val path = buildPath()
        val hrDistribution = ZoneDistributionData(
            totalActiveTimeSec = 360L,
            entries = listOf(
                ZoneTimeEntry(1, 0, 60L, 16f, Color.Green),
                ZoneTimeEntry(2, 0, 120L, 34f, Color.Green),
                ZoneTimeEntry(3, 0, 100L, 28f, Color.Yellow),
                ZoneTimeEntry(4, 0, 60L, 16f, Color.Red),
                ZoneTimeEntry(5, 0, 20L, 6f, Color.Magenta)
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        ElevationProfile(
                            pathPoints = path,
                            currentDistance = null,
                            showZoomControls = true,
                            alignWithTelemetryCharts = true
                        )
                        TelemetryMetricGraph(
                            pathPoints = path,
                            metricType = TelemetryMetricType.HEART_RATE,
                            currentDistance = null,
                            onDistanceSelected = {},
                            hrZoneThresholds = HeartRateZoneThresholds(120, 140, 160, 180),
                            zoneDistribution = hrDistribution
                        )
                        TelemetryMetricGraph(
                            pathPoints = path,
                            metricType = TelemetryMetricType.SPEED,
                            currentDistance = null,
                            onDistanceSelected = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val elevContainer = composeTestRule.onNodeWithTag("elevation_profile_canvas_container")
        val elevContainerBounds = elevContainer.getUnclippedBoundsInRoot()
        val hrCanvasBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_HEART_RATE").getUnclippedBoundsInRoot()
        val speedCanvasBounds = composeTestRule.onNodeWithTag("telemetry_chart_canvas_SPEED").getUnclippedBoundsInRoot()
        val hrWidth = (hrCanvasBounds.right - hrCanvasBounds.left).value
        val speedWidth = (speedCanvasBounds.right - speedCanvasBounds.left).value
        val elevTotalWidth = (elevContainerBounds.right - elevContainerBounds.left).value

        assertEquals(
            "Landscape Elevation container left (${elevContainerBounds.left}) and HR left (${hrCanvasBounds.left}) must align",
            elevContainerBounds.left.value,
            hrCanvasBounds.left.value,
            1.5f
        )
        assertEquals(
            "Landscape HR chart ($hrWidth dp) and Speed chart ($speedWidth dp) must align to identical 72% plot width",
            hrWidth,
            speedWidth,
            1.5f
        )
        assertTrue("72% of 800dp landscape viewport should be ~573dp (got $hrWidth / $elevTotalWidth)", (hrWidth / elevTotalWidth) in 0.70f..0.74f)

        val elevMap = elevContainer.captureToImage().toPixelMap()
        val hrWidthPx = with(composeTestRule.density) { hrWidth.dp.toPx() }
        var maxElevCurveX = -1
        for (y in 0 until elevMap.height) {
            for (x in 0 until (elevMap.width * 0.74f).toInt()) {
                val p = elevMap[x, y]
                if (p.red > p.green && p.red > p.blue + 0.18f && p.green >= p.blue && x > maxElevCurveX) {
                    maxElevCurveX = x
                }
            }
        }
        assertTrue(
            "Elevation curve right edge ($maxElevCurveX px) must terminate cleanly inside 72% HR plot pane (${hrWidthPx.toInt()} px)",
            maxElevCurveX in (hrWidthPx * 0.90f).toInt()..hrWidthPx.toInt() + 2
        )
    }

    @Test
    @Tst("TST-UI-398.4", "TST-UI-2823.2")
    fun testMathematicalScrubberAlignment_1to1CoordinateParityAcrossStackedCharts() {
        val path = buildPath()
        val totalDist = path.last().distance
        val plotWidthPx = 526f

        val zoomScales = listOf(1.0f, 2.5f)
        for (zoom in zoomScales) {
            val visibleDist = ElevationProfileZoomMath.calculateVisibleDistance(totalDist, zoom)
            val startDist = if (zoom > 1.0f) 500.0 else 0.0
            for (fraction in listOf(0.0, 0.25, 0.50, 0.75, 1.0)) {
                val targetDist = startDist + fraction * visibleDist
                val canvasX = ElevationProfileZoomMath.distanceToCanvasX(
                    dist = targetDist,
                    startDist = startDist,
                    visibleDist = visibleDist,
                    canvasWidth = plotWidthPx
                )
                assertEquals((fraction * plotWidthPx).toFloat(), canvasX, 0.01f)

                val roundTripped = ElevationProfileZoomMath.canvasXToDistance(
                    canvasX = canvasX,
                    startDist = startDist,
                    visibleDist = visibleDist,
                    canvasWidth = plotWidthPx,
                    totalDist = totalDist
                )
                assertEquals(targetDist, roundTripped, 0.01)

                val elevSelection = TelemetryChartSearch.resolveScrubSelection(
                    points = path,
                    selectedDomainValue = roundTripped,
                    isTimeDomain = false,
                    isTrackless = false,
                    semantics = ChartScrubIndexSemantics.FLOOR
                )
                val telemetrySelection = TelemetryChartSearch.resolveScrubSelection(
                    points = path,
                    selectedDomainValue = roundTripped,
                    isTimeDomain = false,
                    isTrackless = false,
                    semantics = ChartScrubIndexSemantics.NEAREST
                )
                assertTrue(
                    "Stacked charts must resolve points near $roundTripped",
                    elevSelection.point != null && telemetrySelection.point != null
                )
            }
        }
    }
}
