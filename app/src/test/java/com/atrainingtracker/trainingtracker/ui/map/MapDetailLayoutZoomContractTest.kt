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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.GlobalTelemetryZoomToolbarDefaults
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
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] verifying reactive
 * suppression of [GlobalTelemetryZoomToolbar] when no zoomable graphs are rendered and complete
 * reclamation of toolbar height (REQ-UI-249 / TST-UI-208 / ATT-2138; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutZoomContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0, timeSec = 0L, hr = 135),
        PathPoint(distance = 250.0, latLng = LatLng(48.14, 11.58), altitude = 525.0, timeSec = 40L, hr = 150)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_gatesHasZoomToolbarOnActiveGraphsAndReclaimsHeight() {
        var showZoomControls by mutableStateOf(true)
        var path by mutableStateOf<List<PathPoint>?>(samplePath())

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
                        showZoomControls = showZoomControls,
                        showTelemetryCharts = false
                    ),
                    header = { Text("Zoom Header") },
                    analyticsContent = {
                        Text("Analytics Block", modifier = Modifier.testTag("zoom_analytics_block"))
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Active path + showZoomControls=true -> zoom toolbar visible and occupies TOOLBAR_HEIGHT
        composeRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
        val withToolbarElevTop = composeRule.onNodeWithTag("workout_detail_section_ELEVATION").getBoundsInRoot().top
        assertTrue(
            "Elevation section ($withToolbarElevTop) must sit below toolbar (${GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT})",
            withToolbarElevTop >= GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT - 1.dp
        )

        // Turning off showZoomControls hides toolbar and reclaims its height
        composeRule.runOnUiThread { showZoomControls = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertDoesNotExist()
        val withoutToolbarElevTop = composeRule.onNodeWithTag("workout_detail_section_ELEVATION").getBoundsInRoot().top
        assertTrue(
            "Elevation section ($withoutToolbarElevTop) must reclaim toolbar height (< $withToolbarElevTop)",
            withoutToolbarElevTop < withToolbarElevTop
        )

        // Re-enabling showZoomControls with null/empty path also keeps toolbar gated off and height reclaimed
        composeRule.runOnUiThread {
            showZoomControls = true
            path = emptyList()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertDoesNotExist()
        val emptyPathAnalyticsTop = composeRule.onNodeWithTag("zoom_analytics_block").getBoundsInRoot().top
        assertTrue(
            "Analytics block ($emptyPathAnalyticsTop) must reclaim toolbar height when path is empty",
            emptyPathAnalyticsTop < GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT
        )
    }
}
