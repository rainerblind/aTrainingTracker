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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfileZoomMath
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & math tests for [GlobalTelemetryZoomToolbar] verifying dimension defaults,
 * zoom/pan/reset button callbacks, and centroid zoom math (REQ-UI-225, TST-UI-179, TST-UI-2828.3).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class GlobalTelemetryZoomToolbarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-179")
    fun testDefaults_toolbarHeight_is48dp() {
        assertEquals(
            "GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT must be 48.dp for WCAG touch target parity",
            48.dp,
            GlobalTelemetryZoomToolbarDefaults.TOOLBAR_HEIGHT
        )
    }

    @Test
    @Tst("TST-UI-179")
    fun globalTelemetryZoomToolbar_rendersControlsAndDispatchesZoomPanAndReset() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val zoomUpdates = mutableListOf<Pair<Float, Double>>()
        var panToggles = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    GlobalTelemetryZoomToolbar(
                        zoomScale = 2.0f,
                        startDist = 2000.0,
                        totalSpan = 10_000.0,
                        onZoomChanged = { z, s -> zoomUpdates.add(z to s) },
                        isPanMode = false,
                        onPanModeToggle = { panToggles++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
        composeTestRule.onNodeWithText("2.0x").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.zoom_in)).performClick()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.zoom_out)).performClick()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.zoom_scrub_mode)).performClick()
        composeTestRule.onNodeWithTag("global_telemetry_zoom_reset_button").performClick()

        assertEquals(3, zoomUpdates.size)
        assertEquals(3.0f, zoomUpdates[0].first, 0.01f)
        assertTrue(zoomUpdates[1].first < 2.0f)
        assertEquals(1.0f, zoomUpdates[2].first, 0.001f)
        assertEquals(0.0, zoomUpdates[2].second, 0.001)
        assertEquals(1, panToggles)
    }

    @Test
    @Tst("TST-UI-179")
    fun testZoomMath_clampsToMinAndMaxBounds() {
        val (minZoom, minStart) = ElevationProfileZoomMath.applyZoomAtCentroid(
            totalDist = 5000.0,
            currentZoom = 1.2f,
            targetZoom = 1.2f / 1.5f,
            centroidX = 0.5f,
            canvasWidth = 1.0f,
            currentStartDist = 500.0
        )
        assertEquals(ElevationProfileZoomMath.MIN_ZOOM, minZoom, 0.001f)
        assertEquals(0.0, minStart, 0.001)

        val (maxZoom, _) = ElevationProfileZoomMath.applyZoomAtCentroid(
            totalDist = 10_000.0,
            currentZoom = 8.0f,
            targetZoom = 8.0f * 1.5f,
            centroidX = 0.5f,
            canvasWidth = 1.0f,
            currentStartDist = 1000.0
        )
        assertEquals(ElevationProfileZoomMath.MAX_ZOOM, maxZoom, 0.001f)
    }
}
