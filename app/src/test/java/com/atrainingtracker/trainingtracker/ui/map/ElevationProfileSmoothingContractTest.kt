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
import androidx.compose.foundation.layout.Column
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral verification tests for [ElevationProfile] integration with [ElevationSmoothingMath],
 * distance-weighted Gaussian smoothing attenuation, grade computation, and Compose rendering
 * (TST-UI-257, TST-UI-2823.1, REQ-UI-297, REQ-UI-2823.1).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ElevationProfileSmoothingContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-257", "TST-UI-2823.1")
    fun testElevationProfile_gaussianSmoothingAttenuatesJitterAndBuildsSegments() {
        val noisyPath = (0..20).map { i ->
            val alt = 500.0 + i * 2.0 + if (i % 2 == 0) 6.0 else -6.0
            PathPoint(
                distance = i * 25.0,
                latLng = LatLng(48.10 + i * 0.0002, 11.50),
                altitude = alt,
                timeSec = i * 5L
            )
        }

        val smoothedZero = ElevationSmoothingMath.smoothAltitudes(noisyPath, sigma = 0.0)
        val smoothedStrong = ElevationSmoothingMath.smoothAltitudes(noisyPath, sigma = 30.0)

        assertEquals(noisyPath.size, smoothedZero.size)
        assertEquals(noisyPath.size, smoothedStrong.size)

        val unsmoothedMidDelta = kotlin.math.abs(smoothedZero[10] - smoothedZero[11])
        val smoothedMidDelta = kotlin.math.abs(smoothedStrong[10] - smoothedStrong[11])
        assertTrue(
            "Gaussian smoothing (delta=$smoothedMidDelta) must attenuate high-frequency jitter (unsmoothed=$unsmoothedMidDelta)",
            smoothedMidDelta < unsmoothedMidDelta
        )

        val grade = ElevationSmoothingMath.calculateGrade(dist1 = 0.0, alt1 = 100.0, dist2 = 100.0, alt2 = 110.0)
        assertEquals(10.0, grade, 0.001)

        val cached = buildCachedProfileData(
            CachedProfileBuildRequest(
                sanitizedPathPoints = noisyPath,
                isPreSanitizeTimeDomain = false,
                unit = MyUnits.METRIC,
                minAltitudeOverride = null,
                maxAltitudeOverride = null,
                effectiveSigma = 30.0,
                climbGradientShading = false,
                segmentColorProvider = null,
                activeOverlaySeries = emptyList()
            )
        )
        assertEquals(20, cached.segments.size)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column {
                        ElevationProfile(
                            pathPoints = noisyPath,
                            currentDistance = 250.0,
                            smoothingSigma = 30.0,
                            modifier = Modifier.testTag("smoothed_profile")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("smoothed_profile").assertIsDisplayed()
        val img = composeTestRule.onNodeWithTag("smoothed_profile").captureToImage()
        assertTrue(img.width > 0 && img.height > 0)
    }
}
