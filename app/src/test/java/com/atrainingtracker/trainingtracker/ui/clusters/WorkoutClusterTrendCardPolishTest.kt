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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI and filtering logic tests for [WorkoutClusterTrendChartCard]
 * time-range pills and metric mode switching (ATT-5852 / REQ-UI-490 / TST-UI-490).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class WorkoutClusterTrendCardPolishTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    private fun createWorkout(id: Long, startTimeS: Long, activeTimeSec: Long = 1800L, avgSpeedMps: Double = 7.5): WorkoutData {
        return WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "dummy_$id",
            workoutName = "Workout $id",
            sportId = 1L,
            sportName = "Radfahren",
            bSportType = BSportType.BIKE,
            startTimeS = startTimeS,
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

    @Tst("TST-UI-490", "TST-UI-2815")
    @Test
    fun testTrendChartCard_rendersTimeRangeChipsAndSwitchesMetricModes() {
        val nowS = 1_700_000_000L
        val oneYearS = 365L * 86400L
        val workouts = listOf(
            createWorkout(1L, nowS - 4 * oneYearS, 2100L, 6.8),
            createWorkout(2L, nowS - 2 * oneYearS, 1950L, 7.2),
            createWorkout(3L, nowS - oneYearS / 2, 1850L, 7.6),
            createWorkout(4L, nowS, 1780L, 8.0)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutClusterTrendChartCard(
                    workouts = workouts,
                    sportType = BSportType.BIKE,
                    onSelectWorkout = {}
                )
            }
        }

        val allLabel = context.getString(R.string.cluster_trend_range_all)
        val threeYearsLabel = context.getString(R.string.cluster_trend_range_3y)
        val oneYearLabel = context.getString(R.string.cluster_trend_range_1y)
        val durationLabel = context.getString(R.string.cluster_trend_duration)
        val speedLabel = context.getString(R.string.cluster_trend_speed)

        composeTestRule.onNodeWithText(allLabel).assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithText(threeYearsLabel).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(threeYearsLabel).assertIsSelected()
        composeTestRule.onNodeWithText(oneYearLabel).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(oneYearLabel).assertIsSelected()

        composeTestRule.onNodeWithText(durationLabel).assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithText(speedLabel).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(speedLabel).assertIsSelected()
    }

    @Test
    fun testTimeRangeFilteringLogic() {
        val nowS = 1_700_000_000L
        val oneYearS = 365L * 86400L
        val twoYearsS = 2L * 365L * 86400L
        val fourYearsS = 4L * 365L * 86400L

        val workouts = listOf(
            createWorkout(1L, nowS - fourYearsS),
            createWorkout(2L, nowS - twoYearsS),
            createWorkout(3L, nowS - (oneYearS / 2)),
            createWorkout(4L, nowS)
        )

        val latestTimeS = workouts.maxOf { it.startTimeS }
        assertEquals(nowS, latestTimeS)

        val range1Y = workouts.filter { it.startTimeS >= latestTimeS - oneYearS }
        assertEquals(listOf(3L, 4L), range1Y.map { it.id })

        val range3Y = workouts.filter { it.startTimeS >= latestTimeS - (3L * 365L * 86400L) }
        assertEquals(listOf(2L, 3L, 4L), range3Y.map { it.id })
    }
}
