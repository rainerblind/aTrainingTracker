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
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral contract tests for [ElevationProfile] verifying dynamic tick clearance,
 * adjacent label collision prevention, readable step resolution, and composed Canvas rendering
 * as mandated by REQ-UI-272, REQ-UI-2823.1, TST-UI-232, and TST-UI-2823.1.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-232", "TST-UI-2823.1")
    fun testElevationProfile_shouldRenderTickLabelSuppressesEndpointAndAdjacentCollisions() {
        assertFalse(
            "Tick overlapping end label clearance must be suppressed",
            ElevationProfileZoomMath.shouldRenderTickLabel(
                labelLeft = 740f,
                labelRight = 780f,
                lastDrawnRightX = 500f,
                startClearanceThreshold = 40f,
                endClearanceThreshold = 710f,
                minSpacing = 24f
            )
        )
        assertFalse(
            "Tick overlapping previous drawn tick must be suppressed",
            ElevationProfileZoomMath.shouldRenderTickLabel(
                labelLeft = 220f,
                labelRight = 260f,
                lastDrawnRightX = 210f,
                startClearanceThreshold = 40f,
                endClearanceThreshold = 710f,
                minSpacing = 24f
            )
        )
        assertTrue(
            "Well-spaced interior tick must render",
            ElevationProfileZoomMath.shouldRenderTickLabel(
                labelLeft = 280f,
                labelRight = 320f,
                lastDrawnRightX = 210f,
                startClearanceThreshold = 40f,
                endClearanceThreshold = 710f,
                minSpacing = 24f
            )
        )
    }

    @Test
    @Tst("TST-UI-232", "TST-UI-2823.1")
    fun testElevationProfile_rendersAdaptiveTicksOnRealCanvas() {
        val points = (0..20).map { idx ->
            PathPoint(
                distance = idx * 500.0,
                latLng = LatLng(48.10 + idx * 0.001, 11.50),
                altitude = 480.0 + (idx % 5) * 20.0,
                timeSec = idx * 90L
            )
        }

        val resolvedStep = ElevationProfileZoomMath.resolveReadableDistanceStep(
            visibleDist = 10_000.0,
            unit = MyUnits.METRIC,
            plotWidthPx = 800f,
            minTickPitchPx = 80f
        )
        assertEquals(1_000.0, resolvedStep, 0.01)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = points,
                        currentDistance = 5_000.0,
                        showZoomControls = true,
                        modifier = Modifier.testTag("tick_clearance_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tick_clearance_profile").assertIsDisplayed()
        val image = composeTestRule.onNodeWithTag("tick_clearance_profile").captureToImage()
        assertTrue("ElevationProfile canvas capture must succeed with positive size", image.width > 0 && image.height > 0)
    }
}
