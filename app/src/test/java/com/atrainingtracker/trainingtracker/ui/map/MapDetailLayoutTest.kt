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
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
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
 * Behavioral Robolectric Compose UI & unit tests for [MapDetailLayout] verifying telemetry chart
 * visibility/ordering, analytics content slotting, split-pane activation, global zoom toolbar
 * integration, and unified top-end floating action stacking
 * (REQ-UI-216, REQ-UI-223, REQ-UI-225, REQ-UI-500.1; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun richTelemetryPath(): List<PathPoint> = listOf(
        PathPoint(
            distance = 0.0,
            latLng = LatLng(48.10, 11.50),
            altitude = 520.0,
            timeSec = 0L,
            hr = 140,
            power = 220,
            speedMps = 8.0,
            slope = 2.0,
            wPrimeBalKj = 15.0,
            hrvDfaA1 = 0.80,
            hrvRmssd = 42.0,
            cadence = 88
        ),
        PathPoint(
            distance = 100.0,
            latLng = LatLng(48.11, 11.51),
            altitude = 525.0,
            timeSec = 15L,
            hr = 148,
            power = 240,
            speedMps = 8.4,
            slope = 3.0,
            wPrimeBalKj = 14.2,
            hrvDfaA1 = 0.77,
            hrvRmssd = 38.0,
            cadence = 90
        )
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_telemetryGraphOrdering_speedPrecedesHeartRate() {
        val kinds = availableTelemetryChartKinds(richTelemetryPath(), enableCriticalPowerModel = true)
        assertEquals(
            listOf(
                TelemetryChartKind.SPEED_PACE,
                TelemetryChartKind.SLOPE,
                TelemetryChartKind.CADENCE,
                TelemetryChartKind.POWER,
                TelemetryChartKind.HEART_RATE,
                TelemetryChartKind.W_PRIME_BAL,
                TelemetryChartKind.HRV_DFA_A1,
                TelemetryChartKind.HRV_RMSSD
            ),
            kinds
        )
        assertTrue(kinds.indexOf(TelemetryChartKind.SPEED_PACE) < kinds.indexOf(TelemetryChartKind.HEART_RATE))
        assertTrue(kinds.indexOf(TelemetryChartKind.CADENCE) < kinds.indexOf(TelemetryChartKind.POWER))
        assertTrue(kinds.indexOf(TelemetryChartKind.POWER) < kinds.indexOf(TelemetryChartKind.HEART_RATE))
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_gatesTelemetryChartsActivatesSplitPaneAndStacksTopEndActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitterCd = context.getString(R.string.map_splitter_content_description)
        val shareCd = context.getString(R.string.share)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = richTelemetryPath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = true,
                        showElevationProfile = true,
                        showZoomControls = true,
                        showTelemetryCharts = true,
                        showFloatingShareButton = true
                    ),
                    header = { Text("Detail Header") },
                    topEndActions = {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("custom_top_end_action")
                        ) {
                            Text("Layers")
                        }
                    },
                    analyticsContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .testTag("detail_analytics_slot")
                        ) {
                            Text("Zone Summary")
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(splitterCd).assertIsDisplayed()
        composeRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
        composeRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
        composeRule.onNodeWithTag("workout_detail_section_CHARTS").assertIsDisplayed()

        // Top-end column stacks Share FAB and custom topEndActions vertically without overlap (REQ-UI-500.1)
        val shareBounds = composeRule.onNodeWithContentDescription(shareCd).getBoundsInRoot()
        val customActionBounds = composeRule.onNodeWithTag("custom_top_end_action").getBoundsInRoot()
        assertTrue(
            "Custom topEndAction (${customActionBounds.top}) must stack below Share FAB (${shareBounds.bottom})",
            customActionBounds.top >= shareBounds.bottom + 12.dp
        )

        // Speed/Cadence/Power/HR sections render inside TelemetryChartStack and scroll cleanly into view
        composeRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE").assertExists().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_chart_section_CADENCE").assertExists().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_chart_section_POWER").assertExists().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_chart_section_HEART_RATE").assertExists().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.graph_heading_heart_rate)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testTelemetryChartStack_ordersMetricsCanonicallyWithoutMapClipping() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = richTelemetryPath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = false,
                        showZoomControls = true,
                        showTelemetryCharts = true
                    ),
                    header = { Text("Order Header") }
                )
            }
        }
        composeRule.waitForIdle()

        val speedBounds = composeRule.onNodeWithText(context.getString(R.string.graph_heading_speed)).getBoundsInRoot()
        val cadenceBounds = composeRule.onNodeWithText(context.getString(R.string.graph_heading_cadence)).getBoundsInRoot()
        val powerBounds = composeRule.onNodeWithText(context.getString(R.string.graph_heading_power)).getBoundsInRoot()
        val hrBounds = composeRule.onNodeWithText(context.getString(R.string.graph_heading_heart_rate)).getBoundsInRoot()

        assertTrue("Speed (${speedBounds.top}) must precede Cadence (${cadenceBounds.top})", speedBounds.top < cadenceBounds.top)
        assertTrue("Cadence (${cadenceBounds.top}) must precede Power (${powerBounds.top})", cadenceBounds.top < powerBounds.top)
        assertTrue("Power (${powerBounds.top}) must precede Heart Rate (${hrBounds.top})", powerBounds.top < hrBounds.top)
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_omitsChartsSectionWhenShowTelemetryChartsFalse() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = richTelemetryPath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = false,
                        showZoomControls = true,
                        showTelemetryCharts = false
                    ),
                    header = { Text("No Charts Header") },
                    analyticsContent = {
                        Text("Analytics Only", modifier = Modifier.testTag("only_analytics"))
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("workout_detail_section_CHARTS").assertDoesNotExist()
        composeRule.onNodeWithTag("only_analytics").assertIsDisplayed()
    }
}
