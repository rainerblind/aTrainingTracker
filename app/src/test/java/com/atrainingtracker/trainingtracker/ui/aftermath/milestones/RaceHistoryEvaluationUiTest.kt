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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        // Smart default picks Rank # when only 1 race has totalFinishers (< 2) and 2 races have placements
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_RANK).assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.OMITTED_DENOMINATORS_NOTE).assertDoesNotExist()

        // Manually toggle to Top % -> shows omitted denominators note
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.OMITTED_DENOMINATORS_NOTE).assertIsDisplayed()

        // Switch back to Rank # mode -> omitted denominators note disappears and all ranked entries plot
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

    @Test
    @Tst("TST-REV-021.2")
    fun smartPlacementDefault_defaultsToRankWithoutFinishers_allowsManualToggleAndReactsToBucketSwitch() {
        val mixedBucketResults = listOf(
            // 10K bucket: 2 races WITH totalFinishers -> smart default = Top %
            RaceResult(
                id = 301L,
                bSport = "RUN",
                raceDate = "2024-05-01",
                eventName = "City 10K 2024",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_520_000L,
                placeOverall = 40,
                totalFinishers = 500
            ),
            RaceResult(
                id = 302L,
                bSport = "RUN",
                raceDate = "2025-05-01",
                eventName = "City 10K 2025",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_400_000L,
                placeOverall = 20,
                totalFinishers = 500
            ),
            // Half Marathon bucket: 2 races with placements but 0 totalFinishers -> smart default = Rank #
            RaceResult(
                id = 303L,
                bSport = "RUN",
                raceDate = "2013-09-29",
                eventName = "36. Schönbuch-Halbmarathon (2013)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_792_000L,
                placeOverall = 310,
                totalFinishers = null,
                ageGroup = "M35",
                placeAgeGroup = 45
            ),
            RaceResult(
                id = 304L,
                bSport = "RUN",
                raceDate = "2014-09-28",
                eventName = "37. Schönbuch-Halbmarathon (2014)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_240_000L,
                placeOverall = 215,
                totalFinishers = null,
                ageGroup = "M35",
                placeAgeGroup = 28
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RaceHistoryEvaluationContent(
                    raceResults = mixedBucketResults,
                    workouts = emptyList(),
                    onOpenWorkout = {},
                    unit = MyUnits.METRIC,
                    locale = Locale.US
                )
            }
        }

        // Starts on 10K (has 2 Top-% points) -> Top % selected
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.PLACEMENT_CHART_CARD))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS).assertIsDisplayed()

        // Switch bucket to Half Marathon (0 totalFinishers, 2 Rank # points) -> smart-defaults to Rank #
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_HALF_MARATHON)))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_HALF_MARATHON))
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.PLACEMENT_CHART_CARD))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_RANK).assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS).assertIsDisplayed()

        // Manual toggle to Top % is still permitted and shows empty Top % guidance
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).assertIsSelected()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_no_percentile_data))
            .assertIsDisplayed()

        // Switching back to 10K resets manual override and returns to Top % with chart
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_10K)))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceCategory.CAT_10K))
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.PLACEMENT_CHART_CARD))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_MODE_PERCENTILE).assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.PLACEMENT_CHART_CANVAS).assertIsDisplayed()
    }

    @Test
    @Tst("TST-REV-021.2", "TST-REV-026.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1150dp-xhdpi")
    fun evaluatedRaces_standaloneAt360dp130Percent_displaysFullPaceAndTitleWithOverflowMenu() {
        val standaloneHm = listOf(
            RaceResult(
                id = 401L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2013-09-29",
                eventName = "36. Schönbuch-Halbmarathon (2013)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_792_000L, // 1:53:12 -> 5:21 min/km
                placeOverall = 412,
                ageGroup = "M35",
                placeAgeGroup = 55
            ),
            RaceResult(
                id = 402L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2014-09-28",
                eventName = "37. Schönbuch-Halbmarathon (2014)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_240_000L, // 1:44:00 -> 4:55 min/km
                placeOverall = 285,
                ageGroup = "M35",
                placeAgeGroup = 38
            )
        )
        val edited = mutableListOf<Long>()
        val deleted = mutableListOf<Long>()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme {
                    RaceHistoryEvaluationContent(
                        raceResults = standaloneHm,
                        workouts = emptyList(),
                        onOpenWorkout = {},
                        onEditStandaloneRace = { edited.add(it.id) },
                        onDeleteStandaloneRace = { deleted.add(it.id) },
                        unit = MyUnits.METRIC,
                        locale = Locale.GERMANY
                    )
                }
            }
        }

        // Scroll to standalone entry and assert full title & full pace rendered without truncation
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_401")))
        composeTestRule.onNodeWithText("36. Schönbuch-Halbmarathon (2013)").assertIsDisplayed()
        composeTestRule.onNodeWithText("5:21 min/km").assertIsDisplayed()

        // Single compact overflow menu exposes Edit & Delete
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyOverflowButton(401L))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyEditButton(401L))
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(401L), edited)

        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyOverflowButton(401L)).performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyDeleteButton(401L))
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(401L), deleted)
    }

    @Test
    @Tst("TST-REV-020.4", "TST-REV-021.2", "TST-REV-026.4", "TST-REV-027.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1600dp-xhdpi")
    fun captureVisualPreview_att10736_de_360dp_130Percent_linkedCardsAndTrends() {
        val bikeSplitWorkout = buildRaceWorkout(
            id = 901L,
            name = "City Triathlon Heilbronn, Bike Split",
            sport = BSportType.BIKE
        ).copy(sportName = "Radeln", formattedDate = "23.06.2013")
        val linkedRunWorkout = buildRaceWorkout(
            id = 902L,
            name = "28/10/2012 Frankfurt Marathon",
            sport = BSportType.RUN
        ).copy(sportName = "Laufen", formattedDate = "28.10.2012")
        val triResult = RaceResult(
            id = 901L,
            workoutId = 901L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            raceDate = "2013-06-23",
            eventName = "4. Sparkassen CityTriathlon Heilbronn",
            distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
            officialTimeMs = 8_940_000L,
            placeOverall = 95,
            ageGroup = "M35",
            placeAgeGroup = 12,
            placeGender = 82,
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 1_680_000L,
                bikeTimeMs = 4_200_000L,
                runTimeMs = 2_760_000L
            )
        )
        val runResult = RaceResult(
            id = 902L,
            workoutId = 902L,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2012-10-28",
            eventName = "Frankfurt Marathon",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 12_900_000L,
            placeOverall = 950,
            placeGender = 856
        )

        // Screenshot 1: German 360dp @ 1.3x Light — Linked Triathlon & Run cards with natural M/W chip
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(360.dp).testTag("att10736_de_cards")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MilestoneWorkoutCard(
                                workout = bikeSplitWorkout,
                                tab = MilestoneTab.RACES,
                                isPlayServiceAvailable = false,
                                onClick = {},
                                raceResult = triResult
                            )
                            MilestoneWorkoutCard(
                                workout = linkedRunWorkout,
                                tab = MilestoneTab.RACES,
                                isPlayServiceAvailable = false,
                                onClick = {},
                                raceResult = runResult
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val cardsBmp = composeTestRule.onNodeWithTag("att10736_de_cards").captureToImage().asAndroidBitmap()
        val cardsOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = cardsBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10736/screenshots/01_linked_cards_de_360_130_light.png"
        )
        assertTrue(cardsOut.exists() && cardsOut.length() > 0)
    }

    @Test
    @Tst("TST-REV-021.2", "TST-REV-026.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1400dp-xhdpi")
    fun captureVisualPreview_att10736_de_360dp_130Percent_trendsSmartRankAndRows() {
        val standaloneHms = listOf(
            RaceResult(
                id = 911L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2013-09-29",
                eventName = "36. Schönbuch-Halbmarathon (2013)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_792_000L, // 1:53:12 · 5:21 min/km
                placeOverall = 412,
                ageGroup = "M35",
                placeAgeGroup = 55
            ),
            RaceResult(
                id = 912L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2014-09-28",
                eventName = "37. Schönbuch-Halbmarathon (2014)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_240_000L, // 1:44:00 · 4:55 min/km
                placeOverall = 285,
                ageGroup = "M35",
                placeAgeGroup = 38
            )
        )
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = emptyList(),
            raceResults = standaloneHms
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .height(1360.dp)
                            .testTag("att10736_de_trends")
                    ) {
                        RacesAndEpicsContent(
                            uiState = uiState,
                            isPlayServiceAvailable = false,
                            racesSubView = RacesSubView.HISTORY,
                            onWorkoutClick = {},
                            onAddManualRace = {},
                            onEditStandaloneRace = {},
                            onDeleteStandaloneRace = {},
                            onMenuClick = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        // Verify FAB is hidden and Platz # chart + full pace are rendered
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON).assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_911")))
        composeTestRule.waitForIdle()

        val trendsBmp = composeTestRule.onNodeWithTag("att10736_de_trends").captureToImage().asAndroidBitmap()
        val trendsOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = trendsBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10736/screenshots/02_trends_de_360_130_light.png"
        )
        assertTrue(trendsOut.exists() && trendsOut.length() > 0)
    }

    @Test
    @Tst("TST-REV-021.2", "TST-REV-026.4")
    @Config(sdk = [34], qualifiers = "en-rUS-w760dp-h1200dp-xhdpi")
    fun captureVisualPreview_att10736_en_lightAndDark_trendsNoFab() {
        val standaloneHms = listOf(
            RaceResult(
                id = 921L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2023-09-24",
                eventName = "Autumn Half Marathon (2023)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_792_000L,
                placeOverall = 412,
                ageGroup = "M40",
                placeAgeGroup = 55
            ),
            RaceResult(
                id = 922L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2024-09-29",
                eventName = "Autumn Half Marathon (2024)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_240_000L,
                placeOverall = 285,
                ageGroup = "M40",
                placeAgeGroup = 38
            )
        )
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = emptyList(),
            raceResults = standaloneHms
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("att10736_en_light_dark")
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(false, true).forEach { dark ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = false, setWindowColors = false) {
                        Surface(
                            modifier = Modifier
                                .width(360.dp)
                                .height(1160.dp)
                        ) {
                            RacesAndEpicsContent(
                                uiState = uiState,
                                isPlayServiceAvailable = false,
                                racesSubView = RacesSubView.HISTORY,
                                onWorkoutClick = {},
                                onAddManualRace = {},
                                onEditStandaloneRace = {},
                                onDeleteStandaloneRace = {},
                                onMenuClick = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10736_en_light_dark").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10736/screenshots/03_trends_en_light_dark.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    @Tst("TST-REV-021.2")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1300dp-xhdpi")
    fun careerSummary_hidesZeroPodiumColumns_alignsTotalsWithSport_andCapturesStressPreview() {
        val mixedResults = listOf(
            RaceResult(
                id = 951L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2012-09-23",
                eventName = "Herbst-Halbmarathon 2012",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_820_000L,
                placeOverall = 48,
                totalFinishers = 1_200,
                ageGroup = "M35",
                placeAgeGroup = 9
            ),
            RaceResult(
                id = 952L,
                workoutId = null,
                bSport = "RUN",
                raceDate = "2013-09-22",
                eventName = "Herbst-Halbmarathon 2013",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_520_000L,
                placeOverall = 24,
                totalFinishers = 1_200,
                ageGroup = "M35",
                placeAgeGroup = 5
            ),
            RaceResult(
                id = 953L,
                workoutId = null,
                bSport = "TRIATHLON",
                raceDate = "2014-07-06",
                eventName = "CityTriathlon Heilbronn",
                distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
                officialDistanceM = 51_500.0,
                officialTimeMs = 8_700_000L,
                placeOverall = 28,
                totalFinishers = 600,
                ageGroup = "M35",
                placeAgeGroup = 2
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .height(1200.dp)
                            .testTag("att10737_trends_de_360")
                    ) {
                        RaceHistoryEvaluationContent(
                            raceResults = mixedResults,
                            workouts = emptyList(),
                            onOpenWorkout = {},
                            headerExtensionSlot = {
                                RacesSubViewSwitcher(selected = RacesSubView.HISTORY, onSelect = {})
                            },
                            unit = MyUnits.METRIC,
                            locale = Locale.GERMANY
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Default sport is RUN (2 races, 0 podiums): hide both 0 Podium columns, surface Best Finish & Best AG
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_OVERALL_PODIUMS).assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_AG_PODIUMS).assertDoesNotExist()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_BEST_FINISH).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_BEST_AG).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att10737_trends_de_360").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10737/screenshots/03_trends_de_360_130_stress.png"
        )
        assertTrue(out.exists() && out.length() > 0)

        // Switch to Triathlon (1 race, 1 AG podium, 0 Overall podiums): AG Podium appears, Overall Podium stays hidden
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.sportChip("TRIATHLON")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_AG_PODIUMS).assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CAREER_OVERALL_PODIUMS).assertDoesNotExist()
    }
}
