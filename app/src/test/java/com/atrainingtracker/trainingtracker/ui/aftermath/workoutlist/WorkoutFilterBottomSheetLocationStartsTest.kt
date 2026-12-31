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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI tests for the "Startet bei (Lieblingsorte)" start count threshold
 * filtering and "Show all" toggle inside [WorkoutFilterBottomSheet]
 * (`ATT-5822`, `REQ-UI-467`, `TST-UI-467`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutFilterBottomSheetLocationStartsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun createLocation(
        id: Long,
        name: String,
        hitCount: Int,
        lat: Double = 48.0,
        lng: Double = 11.5
    ): KnownLocationItem = KnownLocationItem(
        id = id,
        name = name,
        altitude = 500.0,
        radius = 100,
        latLng = LatLng(lat, lng),
        hitCount = hitCount,
        isLocked = false,
        source = ElevationSource.GPS_FALLBACK
    )

    @Test
    @Tst("TST-UI-2829.3")
    fun testDisplayedLocations_filtersInfrequentByDefaultAndExpandsOnShowAllToggle() {
        val frequent1 = createLocation(1L, "Home Base", 12, 48.0, 11.5)
        val frequent2 = createLocation(2L, "Office Hub", 5, 48.1, 11.6)
        val infrequent1 = createLocation(3L, "Vacation Spot", 2, 47.5, 12.0)
        val infrequent2 = createLocation(4L, "Trailhead Once", 1, 47.6, 12.1)

        var appliedCriteria: WorkoutFilterCriteria? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutFilterBottomSheet(
                    criteria = WorkoutFilterCriteria(),
                    allWorkouts = emptyList(),
                    onApplyCriteria = { appliedCriteria = it },
                    onClearAll = {},
                    onDismissRequest = {},
                    knownLocations = listOf(frequent1, frequent2, infrequent1, infrequent2)
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Home Base").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Office Hub").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Vacation Spot").assertDoesNotExist()
        composeTestRule.onNodeWithText("Trailhead Once").assertDoesNotExist()

        // Tap "Show all" toggle chip -> infrequent locations appear
        val showAllLabel = context.getString(R.string.filter_locations_show_all)
        val showFrequentLabel = context.getString(R.string.filter_locations_show_frequent, 5)
        composeTestRule.onNodeWithText(showAllLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Vacation Spot").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Trailhead Once").performScrollTo().assertIsDisplayed()

        // Select an infrequent location and apply
        composeTestRule.onNodeWithText("Vacation Spot").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        composeTestRule.waitForIdle()
        assertEquals("Vacation Spot", appliedCriteria?.startLocationName)
        assertEquals(47.5, appliedCriteria?.startLocationLat ?: 0.0, 1e-6)

        // Collapse back via frequent toggle
        composeTestRule.onNodeWithText(showFrequentLabel).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Trailhead Once").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testDisplayedLocations_preservesActiveSelectedLocationEvenWhenBelowThreshold() {
        val frequent = createLocation(1L, "Home Base", 10, 48.0, 11.0)
        val infrequentSelected = createLocation(2L, "Vacation Cabin", 3, 47.5, 12.0)
        val infrequentUnselected = createLocation(3L, "One-off Park", 1, 48.2, 11.8)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutFilterBottomSheet(
                    criteria = WorkoutFilterCriteria(
                        startLocationName = "Vacation Cabin",
                        startLocationLat = 47.5,
                        startLocationLng = 12.0,
                        startLocationRadiusM = 100.0
                    ),
                    allWorkouts = emptyList(),
                    onApplyCriteria = {},
                    onClearAll = {},
                    onDismissRequest = {},
                    knownLocations = listOf(frequent, infrequentSelected, infrequentUnselected)
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Home Base").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Vacation Cabin").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("One-off Park").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testShowAllToggle_omittedWhenAllLocationsMeetFrequentThreshold() {
        val loc1 = createLocation(1L, "Hub A", 5, 48.0, 11.0)
        val loc2 = createLocation(2L, "Hub B", 20, 48.1, 11.1)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutFilterBottomSheet(
                    criteria = WorkoutFilterCriteria(),
                    allWorkouts = emptyList(),
                    onApplyCriteria = {},
                    onClearAll = {},
                    onDismissRequest = {},
                    knownLocations = listOf(loc1, loc2)
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Hub A").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Hub B").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.filter_locations_show_all)).assertDoesNotExist()
    }
}
