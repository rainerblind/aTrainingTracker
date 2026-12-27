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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI contract tests for [TrackOnMapScreen] verifying Strava
 * activity section routing after workout extrema and graceful omission when `stravaActivityData`
 * is absent (REQ-UI-248 / TST-UI-207 / ATT-2137; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class TrackOnMapScreenMetadataRoutingContractTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleWorkout(stravaJson: String?): WorkoutData = WorkoutData(
        id = 99L,
        finished = true,
        fileBaseName = "strava_routing_test",
        workoutName = "Morning Loop",
        sportId = 1L,
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1_766_824_200L,
        formattedDate = "2026-12-27",
        formattedTime = "08:30",
        localDateTime = LocalDateTime.of(2026, 12, 27, 8, 30),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 32_000.0,
        maxDisplacement = 10_000.0,
        activeTimeSec = 3500L,
        totalTimeSec = 3600L,
        avgSpeedMps = 8.9,
        ascentMeters = 450L,
        descentMeters = 445L,
        minAltitude = 480.0,
        maxAltitude = 620.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride",
        extremaRows = listOf(
            ExtremaDataRow(
                sensorLabel = "HR",
                unitLabel = "bpm",
                minValue = "102",
                avgValue = "148",
                maxValue = "176"
            )
        ),
        stravaActivityData = stravaJson
    )

    private fun sampleStravaJson(): String = """
        {
          "id": 123456789,
          "name": "Morning Loop",
          "achievement_count": 2,
          "pr_count": 1,
          "kudos_count": 5,
          "segment_efforts": [
            {
              "id": 111,
              "name": "Perlacher Mugl Sprint",
              "elapsed_time": 95,
              "moving_time": 95,
              "distance": 850.0,
              "pr_rank": 1,
              "segment": { "id": 222, "name": "Perlacher Mugl Sprint", "average_grade": 4.5, "climb_category": 0 }
            }
          ],
          "best_efforts": []
        }
    """.trimIndent()

    private fun singleTabWithExtremaAndStrava(): List<WorkoutDetailTabConfig> = listOf(
        WorkoutDetailTabConfig(
            id = "summary",
            preset = WorkoutDetailTabPreset.OVERVIEW,
            customTitle = "Summary",
            sections = listOf(
                WorkoutDetailSectionType.EXTREMA,
                WorkoutDetailSectionType.STRAVA
            )
        )
    )

    @Test
    @Tst("TST-UI-2824.2")
    fun testTrackOnMapScreen_rendersStravaActivitySectionAfterExtremaWhenPresent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val stravaTitle = context.getString(R.string.strava_results_title)

        composeRule.setContent {
            ATrainingTrackerTheme {
                TrackOnMapScreen(
                    workoutData = sampleWorkout(sampleStravaJson()),
                    showMap = false,
                    useStatusBarsPadding = false,
                    tabsConfig = singleTabWithExtremaAndStrava()
                )
            }
        }
        composeRule.waitForIdle()

        val extremaSection = composeRule.onNodeWithTag("workout_detail_section_EXTREMA").assertIsDisplayed()
        composeRule.onNodeWithTag("workout_detail_section_STRAVA").assertIsDisplayed()
        composeRule.onNodeWithText(stravaTitle).assertIsDisplayed()
        val segmentNode = composeRule.onNodeWithText("Perlacher Mugl Sprint", substring = true).assertIsDisplayed()
        assertTrue(
            "Strava section (${segmentNode.getBoundsInRoot().top}) must render after Extrema (${extremaSection.getBoundsInRoot().bottom})",
            segmentNode.getBoundsInRoot().top >= extremaSection.getBoundsInRoot().bottom - 1.dp
        )
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testTrackOnMapScreen_omitsStravaActivitySectionWhenJsonNullOrBlank() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val stravaTitle = context.getString(R.string.strava_results_title)

        composeRule.setContent {
            ATrainingTrackerTheme {
                TrackOnMapScreen(
                    workoutData = sampleWorkout(null),
                    showMap = false,
                    useStatusBarsPadding = false,
                    tabsConfig = singleTabWithExtremaAndStrava()
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("workout_detail_section_EXTREMA").assertIsDisplayed()
        composeRule.onNodeWithTag("workout_detail_section_STRAVA").assertDoesNotExist()
        composeRule.onNodeWithText(stravaTitle).assertDoesNotExist()
    }
}
