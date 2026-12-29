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

package com.atrainingtracker.trainingtracker.ui.components.workoutheader

import android.app.Application
import android.content.Context
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & drawable resource verification for cluster & endpoint icons
 * in [WorkoutHeader] (ATT-3277, REQ-SET-058, REQ-SET-059, TST-SET-064, TST-SET-057).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutClusterIconVisualContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-SET-057")
    fun drawableResources_favoriteRouteAndMyLocationsLoadCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull(
            "R.drawable.ic_favorite_route must resolve as a valid drawable",
            AppCompatResources.getDrawable(context, R.drawable.ic_favorite_route)
        )
        assertNotNull(
            "R.drawable.my_locations must resolve as a valid drawable",
            AppCompatResources.getDrawable(context, R.drawable.my_locations)
        )
    }

    @Test
    @Tst("TST-SET-057")
    fun workoutHeader_rendersClusterChipAndEndpointsAndDispatchesClusterClick() {
        var clickedClusterId: Long? = null
        val data = WorkoutHeaderData(
            workoutName = "Evening Valley Ride",
            formattedDate = "28.12.2026",
            formattedTime = "17:15",
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            clusterId = 7L,
            clusterName = "Isar Valley Loop",
            startLocationName = "Home",
            endLocationName = "Grünwald",
            finished = true,
            commute = false,
            trainer = false,
            startTimeS = 1_760_000_000L,
            equipmentName = "Road Bike",
            uploadToStrava = 1,
            stravaSportName = "Ride"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    WorkoutHeader(
                        data = data,
                        onExport = {},
                        onSaveAsRoute = {},
                        onDeleteRequest = {},
                        onClusterClick = { clickedClusterId = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Isar Valley Loop").assertIsDisplayed().performClick()
        assertEquals(7L, clickedClusterId)
        composeTestRule.onNodeWithText("Home", substring = true).assertIsDisplayed()
    }
}
