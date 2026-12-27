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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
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
import java.util.Locale

/**
 * Direct behavioral unit and Compose UI tests for [ElevationProfileOverlayComponents.kt]
 * covering [calculateElevationBoundsWithOverlays], [drawElevationOverlayScrubDots],
 * [formatElevationOverlayScrubSummary], and [GradeLegend]
 * (REQ-PER-044.3, REQ-UI-2823.4, TST-UI-2823.4).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileOverlayComponentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.10, 11.50), altitude = 500.0, timeSec = 0L),
        PathPoint(distance = 250.0, latLng = LatLng(48.11, 11.51), altitude = 540.0, timeSec = 30L),
        PathPoint(distance = 500.0, latLng = LatLng(48.12, 11.52), altitude = 520.0, timeSec = 60L)
    )

    private fun buildOverlays(): List<TelemetrySourceSeries> = listOf(
        TelemetrySourceSeries(
            metricType = TelemetryMetricType.ALTITUDE,
            sourceName = "Barometer",
            columnName = "ALTITUDE (Barometer)",
            points = listOf(
                TelemetrySourcePoint(0.0, 0L, 470.0),
                TelemetrySourcePoint(250.0, 30L, 595.0),
                TelemetrySourcePoint(500.0, 60L, Double.NaN)
            ),
            meanValue = 532.5
        ),
        TelemetrySourceSeries(
            metricType = TelemetryMetricType.ALTITUDE,
            sourceName = "Phone GPS",
            columnName = "ALTITUDE (GPS)",
            points = listOf(
                TelemetrySourcePoint(0.0, 0L, 505.0),
                TelemetrySourcePoint(250.0, 30L, 550.0),
                TelemetrySourcePoint(500.0, 60L, 522.0)
            ),
            meanValue = 525.0
        )
    )

    @Test
    @Tst("TST-UI-2823.4")
    fun testCalculateElevationBoundsWithOverlays_expandsForFiniteSamplesAndIgnoresNonFinite() {
        val path = buildPath()
        val base = calculateElevationBounds(path)
        assertEquals(base, calculateElevationBoundsWithOverlays(path, null, null, emptyList()))

        val nonFiniteOnly = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.ALTITUDE,
                sourceName = "Invalid",
                columnName = "ALT_INVALID",
                points = listOf(TelemetrySourcePoint(0.0, 0L, Double.NaN), TelemetrySourcePoint(250.0, 30L, Double.POSITIVE_INFINITY)),
                meanValue = 0.0
            )
        )
        assertEquals(base, calculateElevationBoundsWithOverlays(path, null, null, nonFiniteOnly))

        val expanded = calculateElevationBoundsWithOverlays(path, null, null, buildOverlays())
        assertEquals(470.0, expanded.min, 0.001)
        assertEquals(595.0, expanded.max, 0.001)
        assertEquals(125.0, expanded.range, 0.001)
    }

    @Test
    @Tst("TST-UI-2823.4")
    fun testFormatElevationOverlayScrubSummary_handlesNullEmptyNonFiniteAndValidSamples() {
        val overlays = buildOverlays()
        val formatter = AltitudeFormatter()
        var nullTargetResult: String? = "unset"
        var emptySeriesResult: String? = "unset"
        var validDistanceResult: String? = null
        var nonFiniteAtEndResult: String? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                nullTargetResult = formatElevationOverlayScrubSummary(
                    activeOverlaySeries = overlays,
                    targetValue = null,
                    isTimeDomain = false,
                    unit = MyUnits.METRIC,
                    altitudeFormatter = formatter,
                    locale = Locale.US
                )
                emptySeriesResult = formatElevationOverlayScrubSummary(
                    activeOverlaySeries = emptyList(),
                    targetValue = 250.0,
                    isTimeDomain = false,
                    unit = MyUnits.METRIC,
                    altitudeFormatter = formatter,
                    locale = Locale.US
                )
                validDistanceResult = formatElevationOverlayScrubSummary(
                    activeOverlaySeries = overlays,
                    targetValue = 250.0,
                    isTimeDomain = false,
                    unit = MyUnits.METRIC,
                    altitudeFormatter = formatter,
                    locale = Locale.US
                )
                nonFiniteAtEndResult = formatElevationOverlayScrubSummary(
                    activeOverlaySeries = listOf(overlays.first()),
                    targetValue = 60.0,
                    isTimeDomain = true,
                    unit = MyUnits.METRIC,
                    altitudeFormatter = formatter,
                    locale = Locale.US
                )
            }
        }
        composeTestRule.waitForIdle()

        assertNull(nullTargetResult)
        assertNull(emptySeriesResult)
        assertNull("Non-finite nearest overlay sample must be skipped", nonFiniteAtEndResult)
        val validResult = requireNotNull(validDistanceResult)
        assertTrue(validResult.contains("Barometer: 595 m"))
        assertTrue(validResult.contains("Phone GPS: 550 m"))
        assertTrue(validResult.contains(" • "))
    }

    @Test
    @Tst("TST-UI-2823.4")
    fun testDrawElevationOverlayScrubDots_andGradeLegendRenderInLightAndDarkThemes() {
        val overlays = buildOverlays()
        val context = ApplicationProvider.getApplicationContext<Context>()
        var isDarkTheme by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDarkTheme) {
                Surface(modifier = Modifier.testTag("overlay_theme_surface")) {
                    Column {
                        Canvas(
                            modifier = Modifier
                                .size(width = 200.dp, height = 100.dp)
                                .testTag("overlay_dots_canvas")
                        ) {
                            drawElevationOverlayScrubDots(
                                activeOverlaySeries = overlays,
                                allOverlaySeries = overlays,
                                targetValue = 250.0,
                                isTimeDomain = false,
                                markerX = size.width / 2f,
                                minAlt = 450.0,
                                altRange = 175.0,
                                height = size.height
                            )
                        }
                        GradeLegend(modifier = Modifier.testTag("overlay_grade_legend"))
                    }
                }
            }
        }

        fun assertOverlayDotsRendered(bitmap: androidx.compose.ui.graphics.PixelMap): Color {
            val bgColor = bitmap[2, 2]
            val midX = bitmap.width / 2
            var nonBgDotPixels = 0
            for (y in 0 until bitmap.height) {
                for (x in (midX - 15).coerceAtLeast(0)..(midX + 15).coerceAtMost(bitmap.width - 1)) {
                    val p = bitmap[x, y]
                    val diff = kotlin.math.abs(p.red - bgColor.red) +
                        kotlin.math.abs(p.green - bgColor.green) +
                        kotlin.math.abs(p.blue - bgColor.blue)
                    if (diff > 0.15f) nonBgDotPixels++
                }
            }
            assertTrue(
                "drawElevationOverlayScrubDots must render visible colored dot pixels along markerX (got $nonBgDotPixels)",
                nonBgDotPixels > 0
            )
            return bgColor
        }

        composeTestRule.waitForIdle()
        val lightSurfacePixel = assertOverlayDotsRendered(
            composeTestRule.onNodeWithTag("overlay_dots_canvas").captureToImage().toPixelMap()
        )
        composeTestRule.onNodeWithTag("overlay_grade_legend").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.grade_legend_under_2)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.grade_legend_over_25)).assertIsDisplayed()

        composeTestRule.runOnIdle { isDarkTheme = true }
        composeTestRule.waitForIdle()
        val darkSurfacePixel = assertOverlayDotsRendered(
            composeTestRule.onNodeWithTag("overlay_dots_canvas").captureToImage().toPixelMap()
        )
        composeTestRule.onNodeWithTag("overlay_grade_legend").assertIsDisplayed()
        assertTrue(
            "Light theme background luminance (${lightSurfacePixel.luminance()}) must exceed dark theme (${darkSurfacePixel.luminance()})",
            lightSurfacePixel.luminance() > 0.7f && darkSurfacePixel.luminance() < 0.25f
        )
    }
}
