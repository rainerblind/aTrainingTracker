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
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Robolectric Compose UI contract tests for [MapDetailLayout] verifying the upper
 * `metadataContent` slot above the map viewport, its default `null` omission, and its contribution
 * to `hasScrollableContent` / `SplitPaneDivider` activation (TST-UI-204.1 / REQ-UI-245; REQ-UI-2824.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MapDetailLayoutMetadataSlotContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleElevationPath(): List<PathPoint> = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0),
        PathPoint(distance = 400.0, latLng = LatLng(48.14, 11.58), altitude = 530.0)
    )

    @Test
    @Tst("TST-UI-2824.1")
    fun testMapDetailLayout_metadataSlotDefaultsNullAndActivatesScrollableSplitWhenPopulated() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val splitterCd = context.getString(R.string.map_splitter_content_description)
        var includeMetadata by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme {
                MapDetailLayout(
                    bSportType = BSportType.BIKE,
                    zoomFocus = MapZoomFocus.FIT_PRIMARY,
                    activeScrubPath = sampleElevationPath(),
                    displayOptions = MapDetailDisplayOptions(
                        useStatusBarsPadding = false,
                        showHeader = true,
                        showMap = true,
                        showElevationProfile = true,
                        showTelemetryCharts = false
                    ),
                    header = {
                        Box(modifier = Modifier.fillMaxWidth().height(56.dp).testTag("slot_header")) {
                            Text("Header")
                        }
                    },
                    metadataContent = if (includeMetadata) {
                        {
                            Box(modifier = Modifier.fillMaxWidth().height(48.dp).testTag("slot_metadata")) {
                                Text("Workout Notes & Extrema")
                            }
                        }
                    } else {
                        null
                    },
                    overlay = {
                        Box(modifier = Modifier.fillMaxSize().testTag("slot_map_overlay"))
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Default metadataContent = null -> no metadata node and no split divider on elevation-only path
        composeRule.onNodeWithTag("slot_metadata").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(splitterCd).assertDoesNotExist()

        // Providing metadataContent renders it between header and map and activates hasScrollableContent
        composeRule.runOnUiThread { includeMetadata = true }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("slot_header").assertIsDisplayed()
        composeRule.onNodeWithTag("slot_metadata").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(splitterCd).assertIsDisplayed()

        val headerBounds = composeRule.onNodeWithTag("slot_header").getBoundsInRoot()
        val metadataBounds = composeRule.onNodeWithTag("slot_metadata").getBoundsInRoot()
        val mapBounds = composeRule.onNodeWithTag("slot_map_overlay").getBoundsInRoot()

        assertTrue(
            "metadataContent (${metadataBounds.top}) must render below header (${headerBounds.bottom})",
            metadataBounds.top >= headerBounds.bottom - 1.dp
        )
        assertTrue(
            "Map viewport (${mapBounds.top}) must start below metadataContent (${metadataBounds.bottom})",
            mapBounds.top >= metadataBounds.bottom - 1.dp
        )
    }
}
