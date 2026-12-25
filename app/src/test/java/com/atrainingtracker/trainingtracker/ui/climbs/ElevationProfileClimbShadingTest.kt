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

package com.atrainingtracker.trainingtracker.ui.climbs

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfile
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.calculateElevationBounds
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose and unit tests for [ElevationProfile] slope gradient color shading,
 * [getClimbGradeColor] grade bands, and degenerate geometry safeguards (REQ-UI-352, TST-UI-312.1).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ElevationProfileClimbShadingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-312.1", "TST-UI-2815")
    @Test
    fun testGetClimbGradeColor_allBandsAndBoundaries() {
        assertEquals(TTColor.Zone1, getClimbGradeColor(-5.0))
        assertEquals(TTColor.Zone1, getClimbGradeColor(0.0))
        assertEquals(TTColor.Zone1, getClimbGradeColor(1.99))

        assertEquals(TTColor.Zone2, getClimbGradeColor(2.0))
        assertEquals(TTColor.Zone2, getClimbGradeColor(3.5))
        assertEquals(TTColor.Zone2, getClimbGradeColor(4.99))

        assertEquals(TTColor.Zone3, getClimbGradeColor(5.0))
        assertEquals(TTColor.Zone3, getClimbGradeColor(7.4))
        assertEquals(TTColor.Zone3, getClimbGradeColor(9.99))

        assertEquals(TTColor.Zone4, getClimbGradeColor(10.0))
        assertEquals(TTColor.Zone4, getClimbGradeColor(12.5))
        assertEquals(TTColor.Zone4, getClimbGradeColor(14.99))

        assertEquals(TTColor.Zone5, getClimbGradeColor(15.0))
        assertEquals(TTColor.Zone5, getClimbGradeColor(17.5))
        assertEquals(TTColor.Zone5, getClimbGradeColor(19.99))

        assertEquals(TTColor.Zone6, getClimbGradeColor(20.0))
        assertEquals(TTColor.Zone6, getClimbGradeColor(22.5))
        assertEquals(TTColor.Zone6, getClimbGradeColor(24.99))

        assertEquals(TTColor.Zone7, getClimbGradeColor(25.0))
        assertEquals(TTColor.Zone7, getClimbGradeColor(35.0))
    }

    @Test
    fun testCalculateElevationBounds_flatClimbDoesNotDivideByZero() {
        val flatPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.01, 11.01), altitude = 500.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.02, 11.02), altitude = 500.0)
        )

        val bounds = calculateElevationBounds(flatPoints)
        assertTrue("Altitude range must be >= 1.0", bounds.range >= 1.0)
        assertTrue("Sanitized max must be >= sanitized min", bounds.max >= bounds.min)
    }

    @Test
    fun testCalculateElevationBounds_emptyAndSinglePointBoundsResilient() {
        val emptyBounds = calculateElevationBounds(emptyList())
        assertTrue("Empty points range must be >= 1.0", emptyBounds.range >= 1.0)

        val singlePoint = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 750.0)
        )
        val singleBounds = calculateElevationBounds(singlePoint)
        assertTrue("Single point range must be >= 1.0", singleBounds.range >= 1.0)
        assertEquals(750.0, singleBounds.min, 15.0)
    }

    @Test
    fun testElevationProfile_rendersClimbGradientShadingAndHandlesDegeneratePointsSafely() {
        val climbPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.0, 11.0), altitude = 500.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.01, 11.01), altitude = 540.0),
            PathPoint(distance = 1000.0, latLng = LatLng(48.02, 11.02), altitude = 620.0)
        )
        var providerInvoked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ElevationProfile(
                    pathPoints = climbPoints,
                    currentDistance = null,
                    climbGradientShading = true,
                    segmentColorProvider = { grade: Double ->
                        providerInvoked = true
                        getClimbGradeColor(grade)
                    },
                    fixedHeight = 120.dp,
                    modifier = Modifier.fillMaxWidth().testTag("climb_elevation_profile")
                )
                // Degenerate < 2 points must not crash
                ElevationProfile(
                    pathPoints = listOf(climbPoints.first()),
                    currentDistance = null,
                    climbGradientShading = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        composeTestRule.onNodeWithTag("climb_elevation_profile").assertIsDisplayed()
        assertTrue("Custom segmentColorProvider should be invoked during shaded draw", providerInvoked)
    }
}
