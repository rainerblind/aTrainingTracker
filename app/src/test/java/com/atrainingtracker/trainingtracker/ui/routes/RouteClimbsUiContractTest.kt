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

package com.atrainingtracker.trainingtracker.ui.routes

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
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
import com.atrainingtracker.trainingtracker.ui.climbs.ClimbCategoryChip
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbCategoryColors
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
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
 * Behavioral Compose UI and color contract tests for Route Climbs visualization (REQ-UI-274, TST-UI-234.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RouteClimbsUiContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-234.2", "TST-UI-2815")
    @Test
    fun testClimbCategoryColors_allCategoriesMappedWithContrastColors() {
        for (category in ClimbCategory.entries) {
            val (bgColor, textColor, labelRes) = getClimbCategoryColors(category)
            assertNotNull(bgColor)
            assertNotNull(textColor)
            assertTrue(labelRes > 0)
        }

        assertEquals(Triple(Color(0xFF880E4F), Color.White, R.string.climb_category_hc), getClimbCategoryColors(ClimbCategory.HC))
        assertEquals(Triple(Color(0xFFC62828), Color.White, R.string.climb_category_cat1), getClimbCategoryColors(ClimbCategory.CAT_1))
        assertEquals(Triple(Color(0xFFEF6C00), Color.White, R.string.climb_category_cat2), getClimbCategoryColors(ClimbCategory.CAT_2))
        assertEquals(Triple(Color(0xFFF9A825), Color.Black, R.string.climb_category_cat3), getClimbCategoryColors(ClimbCategory.CAT_3))
        assertEquals(Triple(Color(0xFF2E7D32), Color.White, R.string.climb_category_cat4), getClimbCategoryColors(ClimbCategory.CAT_4))
    }

    @Test
    fun testClimbCategoryChipAndMapRoute_renderAndRetainClimbData() {
        val climb = Climb(
            id = 1L,
            name = "Alb Aufstieg",
            startLat = 48.4,
            startLng = 9.3,
            endLat = 48.42,
            endLng = 9.32,
            distanceMeters = 3500.0,
            elevationGainMeters = 240.0,
            avgGradePercent = 6.8,
            maxGradePercent = 11.2,
            category = ClimbCategory.CAT_2,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(48.4, 9.3), 450.0),
                PathPoint(3500.0, LatLng(48.42, 9.32), 690.0)
            )
        )
        val mapRoute = MapRoute(10L, "Test Alb Route", true, BSportType.BIKE, climb.pathPoints, climbs = listOf(climb))
        assertEquals(1, mapRoute.climbs.size)
        assertEquals(48.4, mapRoute.climbs[0].startLat, 1e-6)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RouteClimbsBreakdownSection(climbs = listOf(climb))
            }
        }

        composeTestRule.onNodeWithText("Alb Aufstieg").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_category_cat2)).assertIsDisplayed()
    }
}
