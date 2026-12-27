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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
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

/**
 * Behavioral Robolectric Compose UI & unit tests verifying synchronized scrub propagation
 * across [MapDetailLayout], [ElevationProfile], [TelemetryChartStack], [ScrubbingTelemetryBadge],
 * [interpolateScrubAltitude], and multi-sensor overlay target/header resolution
 * (REQ-MAP-032 / TST-MAP-034; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutScrubSynchronizationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleTelemetryPath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0, timeSec = 0L, hr = 132, speedMps = 6.5),
        PathPoint(distance = 200.0, latLng = LatLng(48.002, 11.002), altitude = 520.0, timeSec = 30L, hr = 152, speedMps = 7.2),
        PathPoint(distance = 400.0, latLng = LatLng(48.004, 11.004), altitude = 540.0, timeSec = 60L, hr = 164, speedMps = 7.8)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun mapDetailLayout_synchronizesExternalAndTouchScrubbingAcrossProfileAndBadge() {
        val path = sampleTelemetryPath()
        var externalScrub by mutableStateOf<Double?>(null)
        val reportedScrubs = mutableListOf<Double?>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = path,
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = true,
                        showZoomControls = true,
                        showTelemetryCharts = true
                    ),
                    analyticsOptions = MapDetailAnalyticsOptions(externalScrubDistance = externalScrub),
                    callbacks = MapDetailInteractionCallbacks(
                        onScrubDistanceChange = { reportedScrubs.add(it) }
                    ),
                    header = { Text("Sync Header") }
                )
            }
        }
        composeRule.waitForIdle()

        // Initially no scrub selected -> badge absent
        composeRule.onNodeWithTag("scrubbing_telemetry_badge").assertDoesNotExist()

        // External scrub selection displays synchronized badge with interpolated point data
        composeRule.runOnUiThread { externalScrub = 200.0 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scrubbing_telemetry_badge").assertIsDisplayed()
        composeRule.onNode(
            hasText("152 bpm", substring = true) and hasAnyAncestor(hasTestTag("scrubbing_telemetry_badge"))
        ).assertIsDisplayed()

        // Horizontally scrubbing across the ElevationProfile canvas dispatches updated distance via callback
        composeRule.onNodeWithTag("elevation_profile_canvas_container").performTouchInput {
            down(Offset(width * 0.15f, height * 0.5f))
            moveBy(Offset(width * 0.40f, 0f))
            moveBy(Offset(width * 0.40f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(
            "Touch scrubbing on ElevationProfile must emit non-null distance via onScrubDistanceChange (got $reportedScrubs)",
            reportedScrubs.any { it != null && it > 200.0 }
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun interpolateScrubAltitude_interpolatesLinearlyInDistanceAndTimeDomains() {
        val gpsPath = sampleTelemetryPath()
        val midGpsAlt = interpolateScrubAltitude(selectedDistance = 100.0, path = gpsPath, isTrackless = false)
        assertNotNull(midGpsAlt)
        assertEquals(510.0, midGpsAlt ?: Double.NaN, 1e-6)

        val tracklessPath = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 400.0, timeSec = 0L, hr = 120),
            PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 460.0, timeSec = 60L, hr = 140)
        )
        val midTimeAlt = interpolateScrubAltitude(selectedDistance = 30.0, path = tracklessPath, isTrackless = true)
        assertNotNull(midTimeAlt)
        assertEquals(430.0, midTimeAlt ?: Double.NaN, 1e-6)
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun overlayScrubTarget_resolvesBothDistanceAndTimeDomains_gpsAndTrackless() {
        val origin = LatLng(48.0, 11.0)
        val pathPoints = listOf(
            PathPoint(distance = 0.0, latLng = origin, timeSec = 0L, hr = 120),
            PathPoint(distance = 100.0, latLng = origin, timeSec = 20L, hr = 140),
            PathPoint(distance = 250.0, latLng = origin, timeSec = 45L, hr = 160)
        )

        assertNull(resolveOverlayScrubTarget(pathPoints, null, isTimeDomain = false, isTrackless = false))
        assertEquals(
            100.0,
            resolveOverlayScrubTarget(pathPoints, 100.0, isTimeDomain = false, isTrackless = false) ?: Double.NaN,
            1e-6
        )
        assertEquals(
            20.0,
            resolveOverlayScrubTarget(pathPoints, 100.0, isTimeDomain = true, isTrackless = false) ?: Double.NaN,
            1e-6
        )
        assertEquals(
            45.0,
            resolveOverlayScrubTarget(pathPoints, 45.0, isTimeDomain = true, isTrackless = true) ?: Double.NaN,
            1e-6
        )
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun telemetryHeaderFormatting_appendsActiveOverlayValuesOnlyWhenOverlaysActive() {
        val series = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar H10",
                columnName = "HR (Polar H10)",
                points = listOf(
                    TelemetrySourcePoint(distance = 0.0, timeSec = 0L, value = 132.0),
                    TelemetrySourcePoint(distance = 100.0, timeSec = 20L, value = 148.0)
                ),
                meanValue = 140.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Watch",
                columnName = "HR (Watch)",
                points = listOf(
                    TelemetrySourcePoint(distance = 0.0, timeSec = 0L, value = 128.0),
                    TelemetrySourcePoint(distance = 100.0, timeSec = 20L, value = 141.0)
                ),
                meanValue = 134.5
            )
        )

        assertEquals(
            "Heart Rate: 148 bpm",
            formatTelemetryHeaderWithOverlays(
                baseHeading = "Heart Rate",
                activePrimaryText = "148 bpm",
                metricType = TelemetryMetricType.HEART_RATE,
                activeOverlays = emptyList(),
                overlayScrubTarget = 100.0,
                isTimeDomain = false
            )
        )

        val scrubbingText = formatTelemetryHeaderWithOverlays(
            baseHeading = "Heart Rate",
            activePrimaryText = "148 bpm",
            metricType = TelemetryMetricType.HEART_RATE,
            activeOverlays = series,
            overlayScrubTarget = 20.0,
            isTimeDomain = true
        )
        assertTrue(scrubbingText.contains("148 bpm"))
        assertTrue(scrubbingText.contains("Polar H10: 148 bpm"))
        assertTrue(scrubbingText.contains("Watch: 141 bpm"))

        val staticText = formatTelemetryHeaderWithOverlays(
            baseHeading = "Heart Rate",
            activePrimaryText = null,
            metricType = TelemetryMetricType.HEART_RATE,
            activeOverlays = series,
            overlayScrubTarget = null,
            isTimeDomain = false
        )
        assertEquals("Heart Rate", staticText)
    }
}
