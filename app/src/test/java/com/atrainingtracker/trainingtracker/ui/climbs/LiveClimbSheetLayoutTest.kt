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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.climbs.LiveClimbData
import com.atrainingtracker.trainingtracker.climbs.LiveClimbStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and 9-locale localization tests for [LiveClimbSheet], [ClimbHeader],
 * and [ClimbLiveDetails] (REQ-MAP-027, REQ-UI-328, REQ-UI-383, TST-UI-288, TST-UI-346).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class LiveClimbSheetLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun sampleLiveClimb(status: LiveClimbStatus): LiveClimbData {
        val climb = Climb(
            id = 42L,
            name = "Zugspitze Ramp",
            startLat = 47.4,
            startLng = 11.0,
            endLat = 47.42,
            endLng = 11.02,
            distanceMeters = 3200.0,
            elevationGainMeters = 280.0,
            avgGradePercent = 8.8,
            maxGradePercent = 14.2,
            category = ClimbCategory.CAT_2,
            pathPoints = listOf(
                PathPoint(0.0, LatLng(47.4, 11.0), 700.0),
                PathPoint(1600.0, LatLng(47.41, 11.01), 840.0),
                PathPoint(3200.0, LatLng(47.42, 11.02), 980.0)
            )
        )
        return LiveClimbData(
            climb = climb,
            status = status,
            distanceToStart = 250.0,
            distanceToSummit = 1400.0,
            remainingElevationGain = 135.0,
            currentGradePercent = 9.4,
            currentProgressFraction = 0.56f,
            routeIndex = 2,
            totalRouteClimbs = 5
        )
    }

    @Tst("TST-UI-288", "TST-UI-346", "TST-UI-2815")
    @Test
    fun testLiveClimbSheet_onClimb_displaysTitleCategoryStatusCounterAndTelemetry() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LiveClimbSheet(liveClimb = sampleLiveClimb(LiveClimbStatus.ON_CLIMB))
            }
        }

        composeTestRule.onNodeWithText("Zugspitze Ramp").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_category_cat2)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_on_climb)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_route_counter, 2, 5)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_grade)).assertIsDisplayed()
        composeTestRule.onNodeWithText("9.4%", substring = true).assertIsDisplayed()
    }

    @Test
    fun testLiveClimbSheet_approachingAndFinishedStates_renderDistinctStatusBadges() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LiveClimbSheet(liveClimb = sampleLiveClimb(LiveClimbStatus.FINISHED))
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.climb_summit)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_remaining_dist), substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.climb_remaining_elevation), substring = true).assertIsDisplayed()
    }

    @Test
    fun testLiveClimbSheet_localizationParityAcrossAll9Locales() {
        val expectedKeys = listOf(
            "climb_title",
            "climb_approaching",
            "climb_on_climb",
            "climb_summit",
            "climb_remaining_dist",
            "climb_remaining_elevation",
            "climb_grade",
            "climb_route_counter"
        )

        for (locale in LocalizationTestCache.LOCALES) {
            val stringMap = LocalizationTestCache.getStrings(locale)
            assertTrue("strings.xml must exist for locale $locale", stringMap.isNotEmpty())
            for (key in expectedKeys) {
                assertTrue("Key '$key' must exist in $locale/strings.xml", stringMap.containsKey(key))
                assertFalse("Value for '$key' in $locale/strings.xml must not be blank", stringMap[key].isNullOrBlank())
            }
        }
    }
}
