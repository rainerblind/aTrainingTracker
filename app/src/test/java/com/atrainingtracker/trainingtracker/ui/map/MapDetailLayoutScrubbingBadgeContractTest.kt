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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] and [ElevationProfile]
 * verifying that `MapDetailLayout` suppresses `ElevationProfile`'s internal badge and pins a
 * single floating [ScrubbingTelemetryBadge] at top-end above the scrollable lower charts
 * (TST-UI-200.1 / REQ-UI-241 / TST-UI-205; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutScrubbingBadgeContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0, timeSec = 0L, hr = 132, power = 190, speedMps = 7.0),
        PathPoint(distance = 150.0, latLng = LatLng(48.135, 11.575), altitude = 515.0, timeSec = 20L, hr = 156, power = 250, speedMps = 7.5),
        PathPoint(distance = 300.0, latLng = LatLng(48.14, 11.58), altitude = 530.0, timeSec = 40L, hr = 165, power = 280, speedMps = 8.0)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testElevationProfile_showScrubbingBadgeParameterControlsInternalBadgeVisibility() {
        val path = samplePath()
        var showBadge by mutableStateOf(true)

        composeRule.setContent {
            ATrainingTrackerTheme {
                ElevationProfile(
                    pathPoints = path,
                    currentDistance = 150.0,
                    showZoomControls = true,
                    showScrubbingBadge = showBadge,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("scrubbing_telemetry_badge").assertIsDisplayed()
        composeRule.onNodeWithText("156 bpm", substring = true).assertIsDisplayed()

        composeRule.runOnUiThread { showBadge = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scrubbing_telemetry_badge").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_suppressesInternalBadgeAndPinsSingleFloatingBadgeAtTopEndWithZones() {
        val hrThresholds = HeartRateZoneThresholds(120, 140, 160, 175)
        val powerThresholds = PowerZoneThresholds(138, 188, 225, 263, 300, 375)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = samplePath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = false,
                        showMap = false,
                        showElevationProfile = true,
                        showZoomControls = true,
                        showTelemetryCharts = true
                    ),
                    analyticsOptions = MapDetailAnalyticsOptions(
                        externalScrubDistance = 150.0,
                        hrZoneThresholds = hrThresholds,
                        powerZoneThresholds = powerThresholds
                    ),
                    header = { Text("Badge Header") }
                )
            }
        }
        composeRule.waitForIdle()

        // Strictly one unified badge (internal ElevationProfile badge is suppressed)
        composeRule.onAllNodesWithTag("scrubbing_telemetry_badge").assertCountEquals(1)
        val badgeBounds = composeRule.onNodeWithTag("scrubbing_telemetry_badge").getBoundsInRoot()
        val toolbarBounds = composeRule.onNodeWithTag("global_telemetry_zoom_toolbar").getBoundsInRoot()

        assertTrue(
            "Floating badge (${badgeBounds.right}) must align toward top-end within toolbar band",
            badgeBounds.right > 250.dp && badgeBounds.top <= toolbarBounds.bottom
        )
        composeRule.onNode(
            hasText("156 bpm", substring = true) and hasAnyAncestor(hasTestTag("scrubbing_telemetry_badge"))
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText("250 W", substring = true) and hasAnyAncestor(hasTestTag("scrubbing_telemetry_badge"))
        ).assertIsDisplayed()
    }
}
