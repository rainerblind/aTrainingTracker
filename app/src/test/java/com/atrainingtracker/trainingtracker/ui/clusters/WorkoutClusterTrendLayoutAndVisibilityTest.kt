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
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI and boundary visibility tests for [WorkoutClusterTrendChartCard]
 * and [WorkoutClusterDetailDashboard] (REQ-SET-078 / TST-SET-078).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClusterTrendLayoutAndVisibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun createWorkout(id: Long, activeTimeSec: Long, avgSpeedMps: Double): WorkoutData {
        return WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "dummy_$id",
            workoutName = "Workout $id",
            sportId = 1L,
            sportName = "Radfahren",
            bSportType = BSportType.BIKE,
            startTimeS = 1_700_000_000L + (id * 86400L),
            formattedDate = "2026-10-19",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.now(),
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = avgSpeedMps * activeTimeSec,
            maxDisplacement = 0.0,
            activeTimeSec = activeTimeSec,
            totalTimeSec = activeTimeSec,
            avgSpeedMps = avgSpeedMps,
            ascentMeters = 0L,
            descentMeters = 0L,
            minAltitude = null,
            maxAltitude = null,
            description = null,
            goal = null,
            method = null,
            stravaSportName = null
        )
    }

    @Tst("TST-SET-078", "TST-UI-2815")
    @Test
    fun testTrendSeriesEmptyForLessThanTwoWorkouts() {
        val zeroWorkouts = emptyList<WorkoutData>()
        val oneWorkout = listOf(createWorkout(1L, 1800L, 7.5))
        val oneValidOneCorrupt = listOf(
            createWorkout(1L, 1800L, 7.5),
            createWorkout(2L, 0L, 7.5)
        )

        assertTrue(WorkoutClusterTrendMath.buildTrendSeries(zeroWorkouts, BSportType.BIKE, ClusterTrendMetricMode.DURATION).isEmpty)
        assertTrue(WorkoutClusterTrendMath.buildTrendSeries(oneWorkout, BSportType.BIKE, ClusterTrendMetricMode.DURATION).isEmpty)
        assertTrue(WorkoutClusterTrendMath.buildTrendSeries(oneValidOneCorrupt, BSportType.BIKE, ClusterTrendMetricMode.DURATION).isEmpty)
    }

    @Test
    fun testWorkoutClusterTrendChartCard_hidesCompletelyWhenFewerThanTwoWorkouts() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterTrendChartCard(
                    workouts = listOf(createWorkout(1L, 1800L, 7.5)),
                    sportType = BSportType.BIKE,
                    onSelectWorkout = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.cluster_trend_range_all)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_trend_duration)).assertDoesNotExist()
    }

    @Test
    fun testWorkoutClusterDetailDashboard_showsTrendTabOnlyWhenAtLeastTwoValidWorkouts() {
        val cluster = WorkoutCluster(
            id = 5L,
            name = "Valley Sprint",
            probableSportId = 1L,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.05,
            endLng = 11.05,
            maxDispLat = 48.03,
            maxDispLng = 11.03,
            refDistance = 10000.0,
            hitCount = 2
        )
        val vm = mockk<WorkoutClustersViewModel>(relaxed = true).apply {
            every { sportMetadataById } returns MutableStateFlow(
                mapOf(1L to ClusterSportMetadata("Radfahren", BSportType.BIKE, emptyList()))
            )
            every { clusterStats } returns MutableStateFlow(mapOf(5L to WorkoutClusterStats.EMPTY))
            every { clusterWorkouts } returns MutableStateFlow(
                listOf(
                    createWorkout(1L, 1800L, 7.5),
                    createWorkout(2L, 1750L, 7.8)
                )
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterDetailDashboard(
                    cluster = cluster,
                    viewModel = vm,
                    onHitCountClick = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.cluster_tab_statistics)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_trend_title))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.cluster_trend_range_all)).assertIsDisplayed()
    }
}
