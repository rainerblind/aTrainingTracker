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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and 9-locale localization tests for [WorkoutClusterMetadataBlock]
 * effective hit count healing and bidirectional location badges (ATT-5846 / REQ-UI-493 / TST-UI-493).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ClusterItemAndFilterPolishTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @Tst("TST-UI-493", "TST-UI-2815")
    @Test
    fun workoutClusterMetadataBlock_displaysEffectiveHitCountAndBidirectionalLocationBadge() {
        val cluster = WorkoutCluster(
            id = 10L,
            name = "Commute Loop",
            probableSportId = 1L,
            startLat = 48.10,
            startLng = 11.50,
            endLat = 48.15,
            endLng = 11.60,
            maxDispLat = 48.12,
            maxDispLng = 11.55,
            refDistance = 15000.0,
            hitCount = 0
        )
        val stats = WorkoutClusterStats(
            clusterId = 10L,
            workoutCount = 5,
            avgSpeedMps = 6.25,
            avgDurationSec = 2400L,
            bestDurationSec = 2100L,
            totalDistanceMeters = 75000.0
        )
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { getSportName(1L) } returns "Road Bike"
            every { getBSportType(1L) } returns BSportType.BIKE
            every { getLinkedEquipment(1L) } returns listOf("Canyon Endurace")
            every { clusterStats } returns MutableStateFlow(mapOf(10L to stats))
            every { getLocationName(48.10, 11.50) } returns "Home"
            every { getLocationName(48.15, 11.60) } returns "Office"
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterMetadataBlock(cluster = cluster, viewModel = vm)
            }
        }

        composeTestRule.onNodeWithText("Home → Office").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.resources.getQuantityString(R.plurals.cluster_recordings, 5, 5))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Canyon Endurace", substring = true).assertIsDisplayed()
    }

    @Test
    fun workoutClusterMetadataBlock_formatsLoopStartAndDestinationBadge() {
        val cluster = WorkoutCluster(
            id = 11L,
            name = "Home Loop",
            probableSportId = 1L,
            startLat = 48.10,
            startLng = 11.50,
            endLat = 48.10,
            endLng = 11.50,
            maxDispLat = 48.15,
            maxDispLng = 11.55,
            refDistance = 20000.0,
            hitCount = 3
        )
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { getSportName(1L) } returns "Road Bike"
            every { getBSportType(1L) } returns BSportType.BIKE
            every { getLinkedEquipment(1L) } returns emptyList()
            every { clusterStats } returns MutableStateFlow(emptyMap())
            every { getLocationName(48.10, 11.50) } returns "Home"
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterMetadataBlock(cluster = cluster, viewModel = vm)
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.workout_start_and_destination, "Home"))
            .assertIsDisplayed()
    }

    @Test
    fun filterReset_existsInAllNineLocalesWithoutEmojis() {
        val emojiRegex = Regex("[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF]")
        for (loc in LocalizationTestCache.LOCALES) {
            val value = LocalizationTestCache.getStrings(loc)["filter_reset"]
            assertNotNull("filter_reset must exist in $loc", value)
            assertFalse("filter_reset in $loc must not contain emojis (ATT-5400): $value", emojiRegex.containsMatchIn(value!!))
            assertTrue("filter_reset in $loc must not be blank", value.isNotBlank())
        }
    }
}
