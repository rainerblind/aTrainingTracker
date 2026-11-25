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
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer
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

/**
 * Behavioral Robolectric Compose UI tests for the Races & Epics showcase (`REQ-REV-019`, `TST-REV-020`, `ATT-9023`).
 */
// Linked test specs: TST-REV-020
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class RacesAndEpicsUiTest {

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
    }

    @After
    fun tearDown() {
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun buildWorkout(
        id: Long,
        name: String,
        sportType: BSportType = BSportType.RUN,
        race: Boolean = false,
        epic: Boolean = false,
        commute: Boolean = false,
        distanceM: Double = 21_100.0,
        ascentM: Long = 150L,
        activeTimeSec: Long = 5_400L,
        description: String? = null
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "test_$id",
        workoutName = name,
        sportId = 1L,
        sportName = if (sportType == BSportType.RUN) "Running" else "Cycling",
        bSportType = sportType,
        startTimeS = 1_760_000_000L + id * 100L,
        formattedDate = "12.10.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = commute,
        trainer = false,
        race = race,
        epic = epic,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 4.0,
        ascentMeters = ascentM,
        descentMeters = ascentM,
        minAltitude = null,
        maxAltitude = null,
        description = description,
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun drawer_displaysRacesAndEpicsItemAndDispatchesSelection() {
        val clickedIds = mutableListOf<Int>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AppNavigationDrawer(
                    selectedItemId = R.id.drawer_start_tracking,
                    startTrackingTitleRes = R.string.tab_start,
                    onItemSelected = { clickedIds.add(it) }
                )
            }
        }

        val label = context.getString(R.string.drawer_races_epics)
        composeTestRule.onNodeWithText(label)
            .assertIsDisplayed()
            .performClick()

        assertEquals(listOf(R.id.drawer_races_epics), clickedIds)
    }

    @Test
    fun showcaseTabs_filterWorkoutsSwitchTabsAndHandleCardClick() {
        val raceOnly = buildWorkout(
            id = 10L,
            name = "City 10K Championship",
            race = true,
            description = "Paced every kilometer cleanly."
        )
        val epicOnly = buildWorkout(
            id = 20L,
            name = "Stelvio Pass Dawn Ride",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 142_000.0,
            ascentM = 3_600L,
            description = "Unforgettable sunrise above the clouds."
        )
        val dualTagged = buildWorkout(
            id = 30L,
            name = "Alpine Ultra Marathon",
            race = true,
            epic = true,
            distanceM = 52_000.0,
            ascentM = 2_400L,
            description = "Hardest race of the year."
        )
        val routineCommute = buildWorkout(
            id = 40L,
            name = "Office Commute",
            commute = true
        )

        val all = listOf(raceOnly, epicOnly, dualTagged, routineCommute)
        val races = filterRaceWorkouts(all)
        val epics = filterEpicWorkouts(all)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = races,
            epicWorkouts = epics,
            raceStats = calculateMilestoneAggregateStats(races),
            epicStats = calculateMilestoneAggregateStats(epics)
        )
        val clickedWorkoutIds = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = { clickedWorkoutIds.add(it.id) },
                    onMenuClick = {}
                )
            }
        }

        // Races tab active by default: Hall of Fame + Race-only & Dual-tagged visible; Epic-only & Routine absent
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("City 10K Championship").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpine Ultra Marathon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hardest race of the year.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stelvio Pass Dawn Ride").assertDoesNotExist()
        composeTestRule.onNodeWithText("Office Commute").assertDoesNotExist()

        // Tap race card -> drill-down callback invoked
        composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(30L)).performClick()
        assertEquals(listOf(30L), clickedWorkoutIds)

        // Switch to Epic Workouts tab
        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("Stelvio Pass Dawn Ride").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpine Ultra Marathon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Unforgettable sunrise above the clouds.").assertIsDisplayed()
        composeTestRule.onNodeWithText("City 10K Championship").assertDoesNotExist()
        composeTestRule.onNodeWithText("Office Commute").assertDoesNotExist()

        // Tap epic card -> drill-down callback invoked
        composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(20L)).performClick()
        assertEquals(listOf(30L, 20L), clickedWorkoutIds)
    }

    @Test
    fun emptyStates_displayLocalizedGuidanceForBothTabs() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onMenuClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_RACES).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_races_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_races_hint)).assertIsDisplayed()

        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_EPICS).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_epics_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_epics_hint)).assertIsDisplayed()
    }

    @Test
    fun racesTabExtensionSlot_rendersHookForAtt9027HistoryEvaluation() {
        val sampleRace = buildWorkout(id = 55L, name = "Spring Half Marathon", race = true)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = listOf(sampleRace),
                        raceStats = calculateMilestoneAggregateStats(listOf(sampleRace))
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    racesHeaderExtensionSlot = {
                        Text(text = "Race History Switcher Hook")
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT).assertIsDisplayed()
        composeTestRule.onNodeWithText("Race History Switcher Hook").assertIsDisplayed()
    }

    @Test
    fun initialTabEpics_restoresEpicsTabDirectlyAfterDetailDrillDown() {
        val epicOnly = buildWorkout(
            id = 77L,
            name = "Dolomites Epic Century",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 160_000.0,
            ascentM = 4_100L
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = emptyList(),
                        epicWorkouts = listOf(epicOnly),
                        raceStats = MilestoneAggregateStats(),
                        epicStats = calculateMilestoneAggregateStats(listOf(epicOnly))
                    ),
                    isPlayServiceAvailable = false,
                    initialTab = MilestoneTab.EPICS,
                    onWorkoutClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("Dolomites Epic Century").assertIsDisplayed()
    }
}
