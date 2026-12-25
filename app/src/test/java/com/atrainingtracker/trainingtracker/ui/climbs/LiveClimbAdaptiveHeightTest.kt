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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.climbs.LiveClimbData
import com.atrainingtracker.trainingtracker.climbs.LiveClimbStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.calculateElevationBounds
import com.atrainingtracker.trainingtracker.ui.map.calculateElevationProfileHeight
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Compose and unit tests verifying adaptive elevation profile height scaling
 * based on climb elevation gain for [LiveClimbSheet] (REQ-UI-352, ATT-3316, Rule 36).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class LiveClimbAdaptiveHeightTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-312", "TST-UI-2815")
    @Test
    fun testCalculateElevationProfileHeight_acrossClimbCategories() {
        assertEquals(70.dp, calculateElevationProfileHeight(0.0))
        assertEquals(82.dp, calculateElevationProfileHeight(20.0))
        assertEquals(94.dp, calculateElevationProfileHeight(60.0))
        assertEquals(111.dp, calculateElevationProfileHeight(150.0))
        assertEquals(133.dp, calculateElevationProfileHeight(300.0))
        assertEquals(165.dp, calculateElevationProfileHeight(600.0))
        assertEquals(200.dp, calculateElevationProfileHeight(1000.0))
        assertEquals(200.dp, calculateElevationProfileHeight(1500.0))
    }

    @Test
    fun testLiveClimbElevationBounds_computesAdaptiveHeightFromPathPoints() {
        val climbPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), altitude = 500.0, timeSec = 0L),
            PathPoint(distance = 500.0, latLng = LatLng(0.0, 0.0), altitude = 550.0, timeSec = 100L),
            PathPoint(distance = 1000.0, latLng = LatLng(0.0, 0.0), altitude = 650.0, timeSec = 200L),
            PathPoint(distance = 2000.0, latLng = LatLng(0.0, 0.0), altitude = 800.0, timeSec = 400L)
        )

        val bounds = calculateElevationBounds(climbPoints)
        assertEquals(500.0, bounds.min, 0.01)
        assertEquals(800.0, bounds.max, 0.01)
        assertEquals(300.0, bounds.range, 0.01)

        val adaptiveHeight = calculateElevationProfileHeight(bounds.range)
        assertEquals(133.dp, adaptiveHeight)
    }

    @Test
    fun testLiveClimbSheet_rendersTallerForHighGainPassThanFlatHill() {
        val lowGainClimb = LiveClimbData(
            climb = Climb(
                id = 1L,
                name = "Small Hill",
                startLat = 48.0,
                startLng = 11.0,
                endLat = 48.01,
                endLng = 11.01,
                distanceMeters = 500.0,
                elevationGainMeters = 20.0,
                avgGradePercent = 4.0,
                maxGradePercent = 5.0,
                category = ClimbCategory.CAT_4,
                pathPoints = listOf(
                    PathPoint(0.0, LatLng(48.0, 11.0), 500.0),
                    PathPoint(500.0, LatLng(48.01, 11.01), 520.0)
                )
            ),
            status = LiveClimbStatus.ON_CLIMB,
            distanceToSummit = 300.0,
            remainingElevationGain = 12.0,
            currentGradePercent = 4.0,
            currentProgressFraction = 0.4f
        )
        val hcClimb = lowGainClimb.copy(
            climb = lowGainClimb.climb.copy(
                id = 2L,
                name = "Stelvio Pass",
                distanceMeters = 12000.0,
                elevationGainMeters = 1000.0,
                category = ClimbCategory.HC,
                pathPoints = listOf(
                    PathPoint(0.0, LatLng(46.5, 10.4), 1500.0),
                    PathPoint(12000.0, LatLng(46.52, 10.45), 2500.0)
                )
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LiveClimbSheet(liveClimb = lowGainClimb, modifier = Modifier.testTag("sheet_low"))
                LiveClimbSheet(liveClimb = hcClimb, modifier = Modifier.testTag("sheet_hc"))
            }
        }

        val lowHeight = composeTestRule.onNodeWithTag("sheet_low").getBoundsInRoot().height
        val hcHeight = composeTestRule.onNodeWithTag("sheet_hc").getBoundsInRoot().height
        assertTrue(
            "HC climb sheet height ($hcHeight) must exceed small hill sheet height ($lowHeight) via adaptive profile scaling",
            hcHeight > lowHeight + 50.dp
        )
    }
}
