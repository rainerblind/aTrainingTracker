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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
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
 * Behavioral Compose UI tests verifying contextual zoom controls suppression in compact list
 * previews (`showZoomControls = false`), explicit enablement in [MapDetailLayout], non-overlapping
 * vertical layout geometry, `fillParentHeight`, and encoded-string overload parity for
 * [ElevationProfile] (TST-UI-151, TST-UI-169, TST-UI-299, TST-UI-306, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildPath(): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.10, 11.50), altitude = 500.0, timeSec = 0L, hr = 135),
        PathPoint(500.0, LatLng(48.11, 11.51), altitude = 580.0, timeSec = 60L, hr = 152),
        PathPoint(1000.0, LatLng(48.12, 11.52), altitude = 550.0, timeSec = 120L, hr = 148)
    )

    @Test
    @Tst("TST-UI-151", "TST-UI-2823.1")
    fun testElevationProfile_defaultCompactPreviewSuppressesLegendAndScrubBadge() {
        val path = buildPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = path,
                        currentDistance = 500.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("elevation_profile_canvas_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("elevation_profile_legend_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("scrubbing_telemetry_badge").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-151", "TST-UI-169", "TST-UI-2823.1")
    fun testElevationProfile_encodedOverloadAndDetailZoomControlsRenderLegendAndScrubBadge() {
        val encodedAlt = NumericalEncodingUtils.encodeDoubles(listOf(500.0, 580.0, 550.0))
        val encodedDist = NumericalEncodingUtils.encodeDoubles(listOf(0.0, 500.0, 1000.0))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        encodedAltitudes = encodedAlt,
                        encodedDistances = encodedDist,
                        currentDistance = 500.0,
                        showZoomControls = true,
                        showScrubbingBadge = true,
                        zoomScale = 2.0f,
                        startDist = 100.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("elevation_profile_legend_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scrubbing_telemetry_badge").assertIsDisplayed()
        val headerBounds = composeTestRule.onNodeWithTag("elevation_profile_header_row").getUnclippedBoundsInRoot()
        val badgeBounds = composeTestRule.onNodeWithTag("scrubbing_telemetry_badge").getUnclippedBoundsInRoot()
        assertTrue(
            "Header legend row (${headerBounds.bottom}) must sit cleanly above ScrubbingTelemetryBadge (${badgeBounds.top})",
            badgeBounds.top >= headerBounds.bottom
        )
    }

    @Test
    @Tst("TST-UI-151", "TST-UI-299", "TST-UI-306", "TST-UI-2823.1")
    fun testElevationProfile_fillParentHeightAndMapDetailLayoutIntegration() {
        val path = buildPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        Box(modifier = Modifier.height(220.dp)) {
                            ElevationProfile(
                                pathPoints = path,
                                currentDistance = null,
                                fillParentHeight = true,
                                modifier = Modifier.testTag("fill_parent_profile")
                            )
                        }
                        MapDetailLayout(
                            bSportType = BSportType.BIKE,
                            zoomFocus = MapZoomFocus.FIT_PRIMARY,
                            activeScrubPath = path,
                            header = { Text("Detail") },
                            displayOptions = MapDetailDisplayOptions(
                                showMap = false,
                                showHeader = false,
                                showZoomControls = true,
                                showElevationProfile = true,
                                showTelemetryCharts = false
                            )
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val filledBounds = composeTestRule.onNodeWithTag("fill_parent_profile").getUnclippedBoundsInRoot()
        assertEquals(220f, (filledBounds.bottom - filledBounds.top).value, 2.0f)
        composeTestRule.onNodeWithTag("workout_detail_section_ELEVATION").assertIsDisplayed()
        composeTestRule.onNodeWithTag("global_telemetry_zoom_toolbar").assertIsDisplayed()
    }
}
