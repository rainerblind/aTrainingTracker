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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.SplitPaneMath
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
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] verifying that
 * non-scrollable viewports (Route and Segment details) omit the proportional 50/50 split-pane
 * divider, maximize the upper map with `weight(1f)`, and switch cleanly to the resizable split-pane
 * when scrollable telemetry or analytics content is present (REQ-UI-273, TST-UI-233; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutDynamicViewportContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleElevationOnlyPath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0),
        PathPoint(distance = 500.0, latLng = LatLng(48.14, 11.58), altitude = 540.0),
        PathPoint(distance = 1000.0, latLng = LatLng(48.15, 11.59), altitude = 520.0)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_differentiatesScrollableContentForDynamicMapExpansion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitterCd = context.getString(R.string.map_splitter_content_description)
        var showTelemetryCharts by mutableStateOf(false)

        val telemetryPath = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0, timeSec = 0L, hr = 135, speedMps = 7.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.14, 11.58), altitude = 540.0, timeSec = 70L, hr = 150, speedMps = 7.5),
            PathPoint(distance = 1000.0, latLng = LatLng(48.15, 11.59), altitude = 520.0, timeSec = 140L, hr = 145, speedMps = 7.2)
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = if (showTelemetryCharts) telemetryPath else sampleElevationOnlyPath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = true,
                        showMap = true,
                        showElevationProfile = true,
                        showTelemetryCharts = showTelemetryCharts
                    ),
                    header = {
                        Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Text("Route Header")
                        }
                    },
                    overlay = {
                        Box(modifier = Modifier.fillMaxSize().testTag("dynamic_map_pane"))
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Non-scrollable route/segment viewport: no SplitPaneDivider, map expands > 50% of screen height
        composeRule.onNodeWithContentDescription(splitterCd).assertDoesNotExist()
        composeRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
        val expandedMapHeight = composeRule.onNodeWithTag("dynamic_map_pane").getBoundsInRoot().height
        assertTrue(
            "Non-scrollable map pane ($expandedMapHeight) must expand beyond 500dp on 915dp viewport",
            expandedMapHeight >= 500.dp && expandedMapHeight >= SplitPaneMath.MIN_MAP_HEIGHT
        )

        // Enabling scrollable telemetry charts mounts SplitPaneDivider and shares 50/50 split height
        composeRule.runOnUiThread { showTelemetryCharts = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(splitterCd).assertIsDisplayed()
        val splitMapHeight = composeRule.onNodeWithTag("dynamic_map_pane").getBoundsInRoot().height
        assertTrue(
            "Split-pane map height ($splitMapHeight) must be smaller than non-scrollable expanded height ($expandedMapHeight)",
            splitMapHeight < expandedMapHeight && splitMapHeight >= SplitPaneMath.MIN_MAP_HEIGHT
        )
    }
}
