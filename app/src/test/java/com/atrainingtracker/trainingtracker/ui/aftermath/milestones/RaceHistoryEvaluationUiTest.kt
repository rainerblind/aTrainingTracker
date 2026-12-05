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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field
import java.time.LocalDateTime
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests for Race History Evaluation (`REQ-REV-020`, `TST-REV-021.2`, `ATT-9027`).
 */
// Linked test specs: TST-REV-021
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class RaceHistoryEvaluationUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", prefs)
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun buildRaceWorkout(id: Long, name: String, sport: BSportType = BSportType.RUN): WorkoutData =
        WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "race_$id",
            workoutName = name,
            sportId = 1L,
            sportName = if (sport == BSportType.RUN) "Running" else "Cycling",
            bSportType = sport,
            startTimeS = 1_750_000_000L + id * 1_000L,
            formattedDate = "18.10.2026",
            formattedTime = "09:00",
            localDateTime = LocalDateTime.of(2026, 10, 18, 9, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            race = true,
            epic = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 10_000.0,
            maxDisplacement = null,
            activeTimeSec = 2_400L,
            totalTimeSec = 2_400L,
            avgSpeedMps = 4.16,
            ascentMeters = 40L,
            descentMeters = 40L,
            minAltitude = null,
            maxAltitude = null,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Run"
        )

    @Test
    fun racesTab_switchesBetweenListAndHistoryAndDrillsDownToWorkout() {
        val w1 = buildRaceWorkout(101L, "Spring City 10K")
        val w2 = buildRaceWorkout(102L, "Autumn Championship 10K")
        val results = listOf(
            RaceResult(
                id = 1L,
                workoutId = 101L,
                bSport = "RUN",
                raceDate = "2024-04-14",
                eventName = "Spring City 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_610_000L,
                placeOverall = 45,
                totalFinishers = 500,
                ageGroup = "M40",
                placeAgeGroup = 8,
                totalAgeGroupFinishers = 80
            ),
            RaceResult(
                id = 2L,
                workoutId = 102L,
                bSport = "RUN",
                raceDate = "2026-10-18",
                eventName = "Autumn Championship 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_382_000L,
                placeOverall = 18,
                totalFinishers = 600,
                ageGroup = "M40",
                placeAgeGroup = 2,
                totalAgeGroupFinishers = 90
            )
        )

        var subView by mutableStateOf(RacesSubView.LIST)
        val clickedWorkoutIds = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = listOf(w2, w1),
                        raceResults = results,
                        raceStats = calculateMilestoneAggregateStats(listOf(w2, w1))
                    ),
                    isPlayServiceAvailable = false,
                    racesSubView = subView,
                    onRacesSubViewSelected = { subView = it },
                    onWorkoutClick = { clickedWorkoutIds.add(it.id) }
                )
            }
        }

        // Starts in List mode with Hall of Fame visible
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_SWITCHER).assertIsDisplayed()

        // Switch to History & Trends
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_HISTORY).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_SUMMARY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PERFORMANCE_CHART_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_chart_time_title)).assertIsDisplayed()

        // Scroll to placement chart & evaluated race entry and tap to open Workout Detail
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_2")))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.entryRow("rr_2")).performClick()
        assertEquals(listOf(102L), clickedWorkoutIds)

        // Scroll back to top and switch back to List
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.SUBVIEW_LIST))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_LIST).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME).assertIsDisplayed()
    }

    @Test
    fun customDistance_displaysOfficialPaceChartAndOptionalDistanceFilter() {
        val customResults = listOf(
            RaceResult(
                id = 10L,
                workoutId = 201L,
                bSport = "RUN",
                raceDate = "2024-06-01",
                eventName = "Forest Trail 15K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 15_000.0,
                officialTimeMs = 4_500_000L
            ),
            RaceResult(
                id = 11L,
                workoutId = 202L,
                bSport = "RUN",
                raceDate = "2025-06-01",
                eventName = "Alpine 30K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 30_000.0,
                officialTimeMs = 10_800_000L
            ),
            RaceResult(
                id = 12L,
                workoutId = 203L,
                bSport = "RUN",
                raceDate = "2026-06-01",
                eventName = "Fast 15K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 15_000.0,
                officialTimeMs = 4_050_000L
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RaceHistoryEvaluationContent(
                    raceResults = customResults,
                    workouts = emptyList(),
                    onOpenWorkout = {},
                    unit = MyUnits.METRIC,
                    locale = Locale.US
                )
            }
        }

        // Custom distance plots official pace (NOT raw finish time) and shows optional distance filter
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CUSTOM_DISTANCE_FILTER_ROW).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_chart_pace_title)).assertIsDisplayed()

        // Tap 15 km filter -> narrows evaluated entries to 2
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.customDistanceChip("15 km")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_12")))
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_entries_title, 2)).assertIsDisplayed()
    }

    @Test
    fun placementChart_togglesPercentileAndRankAndShowsOmittedDenominatorsNote() {
        val results = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2024-04-01",
                eventName = "City 10K 2024",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_600_000L,
                placeOverall = 50,
                totalFinishers = 500,
                placeAgeGroup = 7,
                totalAgeGroupFinishers = 70
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2025-04-01",
                eventName = "Local 10K 2025",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_500_000L,
                placeOverall = 12,
                totalFinishers = null // missing denominator
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RaceHistoryEvaluationContent(
                    raceResults = results,
                    workouts = emptyList(),
                    onOpenWorkout = {},
                    unit = MyUnits.METRIC,
                    locale = Locale.US
                )
            }
        }

        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.PLACEMENT_CHART_CARD))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.OMITTED_DENOMINATORS_NOTE).assertIsDisplayed()

        // Switch to Rank # mode -> omitted denominators note disappears and all ranked entries plot
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_RANK).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.OMITTED_DENOMINATORS_NOTE).assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS).assertIsDisplayed()
    }

    @Test
    fun emptyAndSingleRaceStates_displayClearGuidance() {
        var raceResults by mutableStateOf<List<RaceResult>>(emptyList())

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RaceHistoryEvaluationContent(
                    raceResults = raceResults,
                    workouts = emptyList(),
                    onOpenWorkout = {},
                    unit = MyUnits.METRIC,
                    locale = Locale.US
                )
            }
        }

        // Empty state
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.EMPTY_STATE).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_empty_title)).assertIsDisplayed()

        // Single race state
        raceResults = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2026-05-01",
                eventName = "Solo 5K",
                distanceCategory = RaceDistanceCategory.CAT_5K,
                officialDistanceM = 5_000.0,
                officialTimeMs = 1_190_000L
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SINGLE_RACE_NOTE).assertIsDisplayed()
    }

    @Test
    fun cyclingStandardPresets_renderCyclingBucketChipsAndCareerPrBadges() {
        val bikeResults = listOf(
            RaceResult(
                id = 201L,
                bSport = "BIKE",
                raceDate = "2025-05-01",
                eventName = "Eschborn-Frankfurt 100",
                distanceCategory = RaceDistanceCategory.CAT_100K,
                officialDistanceM = 100_000.0,
                officialTimeMs = 9_600_000L // 2:40:00
            ),
            RaceResult(
                id = 202L,
                bSport = "BIKE",
                raceDate = "2026-05-01",
                eventName = "Eschborn-Frankfurt 100",
                distanceCategory = RaceDistanceCategory.CAT_100K,
                officialDistanceM = 100_000.0,
                officialTimeMs = 9_180_000L // 2:33:00
            ),
            RaceResult(
                id = 203L,
                bSport = "BIKE",
                raceDate = "2026-06-14",
                eventName = "State 40K TT",
                distanceCategory = RaceDistanceCategory.CAT_40K_TT,
                officialDistanceM = 40_000.0,
                officialTimeMs = 3_420_000L // 57:00
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RaceHistoryEvaluationContent(
                    raceResults = bikeResults,
                    workouts = emptyList(),
                    onOpenWorkout = {},
                    unit = MyUnits.METRIC,
                    locale = Locale.US
                )
            }
        }

        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_40K_TT))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_100K))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_HALF_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_SUMMARY).assertIsDisplayed()
    }
}
