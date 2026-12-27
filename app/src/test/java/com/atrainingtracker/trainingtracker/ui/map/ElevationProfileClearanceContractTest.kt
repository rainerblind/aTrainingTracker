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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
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
 * Unit and behavioral Compose UI tests verifying Y-axis intermediate elevation grid label clearance,
 * altitude step sizing, and rendering stability in [ElevationProfile]
 * (REQ-UI-494.1, REQ-UI-494.2, REQ-UI-2823.1, TST-UI-494.1, TST-UI-494.2, TST-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileClearanceContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-494.1", "TST-UI-2823.1")
    fun testShouldRenderYTickLabel_suppressesBottomCollision() {
        val shouldRender = ElevationProfileZoomMath.shouldRenderYTickLabel(
            y = 75f,
            canvasHeight = 100f,
            maxLabelBaselineY = 20f,
            lastY = -1000f,
            textSize = 24f
        )
        assertFalse("Tick label whose baseline falls within clearance of bottom label must be suppressed", shouldRender)
    }

    @Test
    @Tst("TST-UI-494.1", "TST-UI-2823.1")
    fun testShouldRenderYTickLabel_rendersWhenClearanceSatisfied() {
        val shouldRender = ElevationProfileZoomMath.shouldRenderYTickLabel(
            y = 75f,
            canvasHeight = 150f,
            maxLabelBaselineY = 20f,
            lastY = -1000f,
            textSize = 24f
        )
        assertTrue("Tick label with sufficient vertical clearance must be rendered", shouldRender)
    }

    @Test
    @Tst("TST-UI-494.1", "TST-UI-2823.1")
    fun testShouldRenderYTickLabel_suppressesTopCollision() {
        val shouldRender = ElevationProfileZoomMath.shouldRenderYTickLabel(
            y = 20f,
            canvasHeight = 150f,
            maxLabelBaselineY = 25f,
            lastY = -1000f,
            textSize = 24f
        )
        assertFalse("Tick label whose baseline falls within clearance of maxAltLabel must be suppressed", shouldRender)
    }

    @Test
    @Tst("TST-UI-494.1", "TST-UI-2823.1")
    fun testShouldRenderYTickLabel_suppressesAdjacentTickCollision() {
        val shouldRender = ElevationProfileZoomMath.shouldRenderYTickLabel(
            y = 115f,
            canvasHeight = 200f,
            maxLabelBaselineY = 20f,
            lastY = 100f,
            textSize = 24f
        )
        assertFalse("Tick label within minimum spacing of previous tick must be suppressed", shouldRender)
    }

    @Test
    @Tst("TST-UI-494.2", "TST-UI-2823.1")
    fun testElevationProfile_rendersSteepProfileAndComputesAdaptiveAltitudeSteps() {
        assertEquals(1000f, computeElevationAltitudeStep(2500.0, MyUnits.METRIC), 0.01f)
        assertEquals(200f, computeElevationAltitudeStep(800.0, MyUnits.METRIC), 0.01f)
        assertEquals(50f, computeElevationAltitudeStep(80.0, MyUnits.METRIC), 0.01f)

        val points = (0..10).map { idx ->
            PathPoint(
                distance = idx * 400.0,
                latLng = LatLng(48.10 + idx * 0.001, 11.50),
                altitude = 320.0 + idx * 65.0,
                timeSec = idx * 60L
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ElevationProfile(
                        pathPoints = points,
                        currentDistance = 1200.0,
                        showZoomControls = true,
                        modifier = Modifier.testTag("clearance_elevation_profile")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("elevation_profile_canvas_container").assertIsDisplayed()
        val bounds = composeTestRule.onNodeWithTag("elevation_profile_canvas_container")
            .getUnclippedBoundsInRoot()
        val heightDp = bounds.bottom - bounds.top
        assertTrue("Steep 650m elevation profile must scale adaptively above 140.dp (was $heightDp)", heightDp >= 140.dp)
    }
}
