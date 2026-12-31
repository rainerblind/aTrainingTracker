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

package com.atrainingtracker.trainingtracker.ui.aftermath

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material.icons.filled.SentimentNeutral
import androidx.compose.material.icons.filled.SentimentSatisfied
import androidx.compose.material.icons.filled.SentimentVeryDissatisfied
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Unit and behavioral Compose UI tests verifying REQ-WKO-035 through REQ-WKO-039
 * (TST-WKO-035 through TST-WKO-039), REQ-UI-529 (TST-UI-529), and REQ-UI-2829.3 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutRpeFeelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2829.3")
    fun testDbVersionAndColumnConstants() {
        assertTrue(
            "DB_VERSION must be >= 30 (currently ${WorkoutSummariesDbHelper.DB_VERSION})",
            WorkoutSummariesDbHelper.DB_VERSION >= 30
        )
        assertEquals("Column constant RPE must be 'rpe'", "rpe", WorkoutSummaries.RPE)
        assertEquals("Column constant FEEL must be 'feel'", "feel", WorkoutSummaries.FEEL)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRpeAnchors_coverFullBorgScale1To10() {
        val expectedAnchors = mapOf(
            1 to R.string.rpe_anchor_1,
            2 to R.string.rpe_anchor_2,
            3 to R.string.rpe_anchor_3,
            4 to R.string.rpe_anchor_4,
            5 to R.string.rpe_anchor_5,
            6 to R.string.rpe_anchor_6,
            7 to R.string.rpe_anchor_7,
            8 to R.string.rpe_anchor_8,
            9 to R.string.rpe_anchor_9,
            10 to R.string.rpe_anchor_10
        )
        expectedAnchors.forEach { (score, expectedRes) ->
            assertEquals("RPE $score anchor string resource mismatch", expectedRes, getRpeAnchorStringRes(score))
        }
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testFeelEmojisAndAnchors_coverScale1To5() {
        val expectedEmojis = mapOf(1 to "😫", 2 to "😕", 3 to "😐", 4 to "🙂", 5 to "🤩")
        val expectedAnchors = mapOf(
            1 to R.string.feel_anchor_1,
            2 to R.string.feel_anchor_2,
            3 to R.string.feel_anchor_3,
            4 to R.string.feel_anchor_4,
            5 to R.string.feel_anchor_5
        )
        val expectedIcons = mapOf(
            1 to Icons.Filled.SentimentVeryDissatisfied,
            2 to Icons.Filled.SentimentDissatisfied,
            3 to Icons.Filled.SentimentNeutral,
            4 to Icons.Filled.SentimentSatisfied,
            5 to Icons.Filled.SentimentVerySatisfied
        )
        expectedEmojis.forEach { (score, expectedEmoji) ->
            assertEquals("Feel $score emoji mismatch", expectedEmoji, getFeelEmoji(score))
        }
        expectedAnchors.forEach { (score, expectedRes) ->
            assertEquals("Feel $score anchor string resource mismatch", expectedRes, getFeelAnchorStringRes(score))
        }
        expectedIcons.forEach { (score, expectedIcon) ->
            assertEquals("Feel $score vector icon mismatch", expectedIcon, getFeelIcon(score))
        }
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testTestTagsConstants() {
        assertEquals("workout_rpe_feel_section", WorkoutRpeFeelTestTags.SECTION)
        assertEquals("workout_rpe_badge", WorkoutRpeFeelTestTags.RPE_BADGE)
        assertEquals("workout_feel_badge", WorkoutRpeFeelTestTags.FEEL_BADGE)
        assertEquals("workout_srpe_badge", WorkoutRpeFeelTestTags.SRPE_BADGE)
        assertEquals("workout_rpe_feel_editor", WorkoutRpeFeelTestTags.EDITOR)
        assertEquals("workout_rpe_slider", WorkoutRpeFeelTestTags.RPE_SLIDER)
        assertEquals("workout_rpe_clear", WorkoutRpeFeelTestTags.RPE_CLEAR)
        assertEquals("workout_feel_clear", WorkoutRpeFeelTestTags.FEEL_CLEAR)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testSectionTypeOrderingDefaults() {
        assertEquals("RPE_AND_FEEL must be index 0 of DEFAULT_ORDER", WorkoutSectionType.RPE_AND_FEEL, WorkoutSectionType.DEFAULT_ORDER[0])

        val overviewTab = WorkoutDetailTabConfig.DEFAULT_TABS.find { it.preset == WorkoutDetailTabPreset.OVERVIEW }
        assertNotNull("Overview tab must exist", overviewTab)
        assertEquals("RPE_AND_FEEL must be index 0 of overview tab", WorkoutDetailSectionType.RPE_AND_FEEL, overviewTab!!.sections[0])
    }

    private fun createTestWorkout(rpe: Int? = null, feel: Int? = null): WorkoutData {
        return WorkoutData(
            id = 1L,
            finished = true,
            fileBaseName = "test",
            workoutName = "Test Workout",
            sportId = 1L,
            sportName = "Running",
            bSportType = BSportType.RUN,
            startTimeS = 1700000000L,
            formattedDate = "2023-11-14",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.of(2023, 11, 14, 10, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 5000.0,
            maxDisplacement = 2000.0,
            activeTimeSec = 1800L,
            totalTimeSec = 1800L,
            avgSpeedMps = 3.0,
            ascentMeters = 50L,
            descentMeters = 50L,
            minAltitude = 100.0,
            maxAltitude = 150.0,
            description = null,
            goal = null,
            method = null,
            stravaSportName = null,
            rpe = rpe,
            feel = feel
        )
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testSectionAvailability_hasRpeAndFeel() {
        val withRpe = createTestWorkout(rpe = 5)
        val withFeel = createTestWorkout(feel = 3)
        val withNeither = createTestWorkout()

        val availRpe = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = withRpe,
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false
        )
        val availFeel = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = withFeel,
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false
        )
        val availNeither = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = withNeither,
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false
        )

        assertTrue("hasRpeAndFeel should be true when rpe is set", availRpe.hasRpeAndFeel)
        assertTrue("hasRpeAndFeel should be true when feel is set", availFeel.hasRpeAndFeel)
        assertTrue("hasRpeAndFeel should be false when neither is set", !availNeither.hasRpeAndFeel)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testSessionRpeCalculation() {
        assertEquals(420.0, PowerPhysiologyCalculator.calculateSessionRpe(7, 3600.0), 1e-4)
        assertEquals(180.0, PowerPhysiologyCalculator.calculateSessionRpe(4, 2700.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(5, 0.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(5, -100.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(0, 3600.0), 1e-4)
        assertEquals(0.0, PowerPhysiologyCalculator.calculateSessionRpe(11, 3600.0), 1e-4)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testTier4TrainingLoadFallback() {
        val sampleWithRpe = WorkoutTrainingLoadSample(
            timestampMs = 1_700_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = null,
            normalizedPowerWatts = null,
            avgPowerWatts = null,
            avgHrBpm = null,
            rpe = 6
        )
        assertEquals(70.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(sampleWithRpe), 1e-4)

        val sampleWithPowerAndRpe = WorkoutTrainingLoadSample(
            timestampMs = 1_700_000_000_000L,
            activeTimeSeconds = 3600,
            powerTss = 75.0,
            normalizedPowerWatts = 200.0,
            avgPowerWatts = 190.0,
            avgHrBpm = null,
            rpe = 6
        )
        assertEquals(75.0, PowerPhysiologyCalculator.resolveWorkoutTrainingLoad(sampleWithPowerAndRpe, ftpWatts = 250.0), 1e-4)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRpeColor_mapsToAll7Zones() {
        assertEquals("RPE 1 must map to Zone1", TTColor.Zone1, TTColor.rpeColor(1))
        assertEquals("RPE 2 must map to Zone1", TTColor.Zone1, TTColor.rpeColor(2))
        assertEquals("RPE 3 must map to Zone2", TTColor.Zone2, TTColor.rpeColor(3))
        assertEquals("RPE 4 must map to Zone2", TTColor.Zone2, TTColor.rpeColor(4))
        assertEquals("RPE 5 must map to Zone3", TTColor.Zone3, TTColor.rpeColor(5))
        assertEquals("RPE 6 must map to Zone3", TTColor.Zone3, TTColor.rpeColor(6))
        assertEquals("RPE 7 must map to Zone4", TTColor.Zone4, TTColor.rpeColor(7))
        assertEquals("RPE 8 must map to Zone5", TTColor.Zone5, TTColor.rpeColor(8))
        assertEquals("RPE 9 must map to Zone6", TTColor.Zone6, TTColor.rpeColor(9))
        assertEquals("RPE 10 must map to Zone7", TTColor.Zone7, TTColor.rpeColor(10))
        assertEquals("RPE 0 must clamp to Zone1", TTColor.Zone1, TTColor.rpeColor(0))
        assertEquals("RPE -5 must clamp to Zone1", TTColor.Zone1, TTColor.rpeColor(-5))
        assertEquals("RPE 11 must clamp to Zone7", TTColor.Zone7, TTColor.rpeColor(11))
        assertEquals("RPE 99 must clamp to Zone7", TTColor.Zone7, TTColor.rpeColor(99))
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRpeColor_zone7DarkThemeContrastAndSectionRendering() {
        assertEquals(0.0, TTColor.relativeLuminance(TTColor.Zone7), 1e-4)
        val darkSurfaceLuminance = TTColor.relativeLuminance(Color(0xFF121214))
        val rawContrastRatio = (darkSurfaceLuminance + 0.05) / (0.0 + 0.05)
        assertTrue("Raw contrast against dark surface is insufficient (< 3.0:1)", rawContrastRatio < 3.0)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                WorkoutRpeFeelSection(
                    rpe = 10,
                    feel = 5,
                    activeTimeSec = 3600L
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.SECTION).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.RPE_BADGE).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.FEEL_BADGE).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.SRPE_BADGE).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRpeEditor_dedicatedFullWidthHeaderLayoutAndClearActions() {
        var currentRpe by mutableStateOf<Int?>(7)
        var currentFeel by mutableStateOf<Int?>(4)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                RpeFeelEditorControls(
                    rpe = currentRpe,
                    feel = currentFeel,
                    onRpeChange = { currentRpe = it },
                    onFeelChange = { currentFeel = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.EDITOR).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.RPE_SLIDER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.RPE_CLEAR).performClick()
        composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.FEEL_CLEAR).performClick()
        composeTestRule.waitForIdle()

        assertNull(currentRpe)
        assertNull(currentFeel)
    }
}
