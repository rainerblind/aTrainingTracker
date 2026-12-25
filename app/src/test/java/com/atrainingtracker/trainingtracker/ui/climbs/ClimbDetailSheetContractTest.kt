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
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and geometry tests for [ClimbDetailSheet], [ClimbOnMapScreen],
 * and [calculateClimbBounds] (REQ-UI-300, REQ-UI-338, TST-UI-260, TST-UI-275, TST-UI-2815).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ClimbDetailSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleClimb(name: String = "Col du Galibier"): Climb {
        val p1 = PathPoint(5000.0, LatLng(48.1351, 11.5820), 500.0)
        val p2 = PathPoint(6000.0, LatLng(48.1400, 11.5900), 580.0)
        return Climb(
            id = 1L,
            name = name,
            startLat = 48.1351,
            startLng = 11.5820,
            endLat = 48.1400,
            endLng = 11.5900,
            distanceMeters = 1000.0,
            elevationGainMeters = 80.0,
            avgGradePercent = 8.0,
            maxGradePercent = 12.0,
            category = ClimbCategory.CAT_3,
            pathPoints = listOf(p1, p2)
        )
    }

    @Tst("TST-UI-260", "TST-UI-275", "TST-UI-298", "TST-UI-2815")
    @Test
    fun testClimbOnMapScreen_rendersClimbNameCategoryCounterAndGradeTelemetry() {
        val climb = sampleClimb()

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    ClimbOnMapScreen(
                        climb = climb,
                        routeIndex = 2,
                        totalRouteClimbs = 4,
                        bSportType = BSportType.BIKE,
                        useStatusBarsPadding = false
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Col du Galibier").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_category_cat3)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_route_counter, 2, 4)).assertIsDisplayed()
        composeTestRule.onNodeWithText("8.0%", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("12.0%", substring = true).assertIsDisplayed()
    }

    @Test
    fun testClimbDetailSheet_rendersHostedClimbInsideEntityDetailSheetScaffold() {
        val climb = sampleClimb("Alpe d'Huez")

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme {
                    ClimbDetailSheet(
                        climb = climb,
                        routeIndex = 1,
                        totalRouteClimbs = 3,
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Alpe d'Huez").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_route_counter, 1, 3)).assertIsDisplayed()
    }

    @Test
    fun testCalculateClimbBounds_validClimb_computesCorrectBounds() {
        val climb = sampleClimb()
        val bounds = calculateClimbBounds(climb)
        assertNotNull("Bounds must not be null for valid climb", bounds)
        assertEquals(48.1351, bounds!!.southwest.latitude, 0.0001)
        assertEquals(11.5820, bounds.southwest.longitude, 0.0001)
        assertEquals(48.1400, bounds.northeast.latitude, 0.0001)
        assertEquals(11.5900, bounds.northeast.longitude, 0.0001)
    }

    @Test
    fun testCalculateClimbBounds_singlePoint_expandsZeroAreaGracefully() {
        val climb = Climb(
            id = 2L,
            name = "Single Point Climb",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.0,
            endLng = 11.0,
            distanceMeters = 0.0,
            elevationGainMeters = 0.0,
            avgGradePercent = 0.0,
            maxGradePercent = 0.0,
            category = ClimbCategory.UNCATEGORIZED,
            pathPoints = emptyList()
        )

        val bounds = calculateClimbBounds(climb)
        assertNotNull("Bounds must not be null even for single point climb", bounds)
        assertTrue(
            "Northeast latitude must be strictly greater than southwest",
            bounds!!.northeast.latitude > bounds.southwest.latitude
        )
        assertTrue(
            "Northeast longitude must be strictly greater than southwest",
            bounds.northeast.longitude > bounds.southwest.longitude
        )
    }

    @Test
    fun testNormalizedPathPoints_zeroBasesDistanceWhileRetainingGlobalStartOffset() {
        val climb = sampleClimb()
        val normalized = climb.normalizedPathPoints
        assertEquals(2, normalized.size)
        assertEquals(0.0, normalized.first().distance, 0.001)
        assertEquals(1000.0, normalized.last().distance, 0.001)
        assertEquals(5000.0, climb.pathPoints.first().distance, 0.001)
    }
}
