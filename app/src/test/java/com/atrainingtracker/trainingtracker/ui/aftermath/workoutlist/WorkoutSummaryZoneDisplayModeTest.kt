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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneDistributionCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI and state precedence tests for [WorkoutSummary],
 * [HeartRateZoneDistributionCard], and [PowerZoneDistributionCard] zone display modes
 * (`REQ-UI-372.8`, `TST-UI-335.9`, `TST-UI-349`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class WorkoutSummaryZoneDisplayModeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var mockWorkoutRepository: WorkoutRepository

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val sampleZones = listOf(
        ZoneTimeEntry(1, R.string.zone_1_label, 600L, 50f, TTColor.Zone1),
        ZoneTimeEntry(2, R.string.zone_2_label, 600L, 50f, TTColor.Zone2)
    )

    @Before
    fun setUp() {
        LiveWorkoutCardStateStore.Default.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockWorkoutRepository = mockk(relaxed = true)
        every { mockWorkoutRepository.getWorkoutPhotos(any()) } returns emptyList()
        coEvery { mockWorkoutRepository.getHeartRateZoneDistribution(any(), any()) } returns ZoneDistributionData(
            totalActiveTimeSec = 1200L,
            entries = sampleZones
        )
        coEvery { mockWorkoutRepository.getPowerZoneDistribution(any()) } returns ZoneDistributionData(
            totalActiveTimeSec = 1200L,
            entries = sampleZones
        )
        WorkoutRepository.resetForTesting(mockWorkoutRepository)
    }

    @After
    fun tearDown() {
        LiveWorkoutCardStateStore.Default.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleWorkout(): WorkoutData = WorkoutData(
        id = 801L,
        finished = true,
        fileBaseName = "2026-12-30_bike_801",
        workoutName = "Zone Mode Ride",
        sportId = 1L,
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1767000000L,
        formattedDate = "30.12.2026",
        formattedTime = "13:00",
        localDateTime = LocalDateTime.of(2026, 12, 30, 13, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 20_000.0,
        maxDisplacement = 6000.0,
        activeTimeSec = 2400L,
        totalTimeSec = 2410L,
        avgSpeedMps = 8.33,
        ascentMeters = 100L,
        descentMeters = 100L,
        minAltitude = 500.0,
        maxAltitude = 600.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Test
    @Tst("TST-UI-2829.3")
    fun workoutSummary_rendersZoneCardsReactivelyAndOmitsInlineModeSelector() {
        var summaryPrefs by mutableStateOf(
            WorkoutCardSectionPreferences(
                showDetails = false,
                showExtrema = false,
                showLaps = false,
                showDescription = false,
                showMapPreview = false,
                showElevationProfile = false,
                showTelemetryCharts = false,
                showZoneAnalysis = true,
                showGradeDistribution = false,
                showStrava = false,
                showRpeAndFeel = false,
                showPhotos = false,
                showExportStatus = false,
                zoneCardDisplayMode = ZoneCardDisplayMode.STACKED_BAR
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutSummary(
                    workoutData = sampleWorkout(),
                    isPlayServiceAvailable = false,
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {},
                    onEditWorkout = {},
                    onMapClick = {},
                    preferences = summaryPrefs,
                    workoutSectionsOrder = listOf(WorkoutSectionType.ZONES)
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_hr_zones_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_power_zones_title)).assertIsDisplayed()
        // Mode selector toggle buttons are suppressed in WorkoutSummary (showModeSelector = false)
        composeTestRule.onNodeWithText(context.getString(R.string.zone_mode_stacked_bar)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_mode_columns)).assertDoesNotExist()
        // STACKED_BAR renders segment percentage labels without column X-axis zone badges or column durations
        composeTestRule.onAllNodesWithText("50%", useUnmergedTree = true).assertCountEquals(4)
        composeTestRule.onAllNodesWithText("Z1", useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("10:00", useUnmergedTree = true).assertCountEquals(0)

        summaryPrefs = summaryPrefs.copy(zoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_hr_zones_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_power_zones_title)).assertIsDisplayed()
        // COLUMNS mode adds per-zone column X-axis badges (Z1/Z2) and column duration labels
        composeTestRule.onAllNodesWithText("Z1", useUnmergedTree = true).assertCountEquals(2)
        composeTestRule.onAllNodesWithText("Z2", useUnmergedTree = true).assertCountEquals(2)
        composeTestRule.onAllNodesWithText("10:00", useUnmergedTree = true).assertCountEquals(4)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun zoneCards_withModeSelectorEnabled_dispatchDisplayModeChanges() {
        var hrMode by mutableStateOf(ZoneCardDisplayMode.STACKED_BAR)
        var powerMode by mutableStateOf(ZoneCardDisplayMode.COLUMNS)

        val hrData = ZoneDistributionData(totalActiveTimeSec = 1200L, entries = sampleZones)
        val powerData = ZoneDistributionData(totalActiveTimeSec = 1200L, entries = sampleZones)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                androidx.compose.foundation.layout.Column {
                    HeartRateZoneDistributionCard(
                        distribution = hrData,
                        displayMode = hrMode,
                        onDisplayModeChange = { hrMode = it },
                        showModeSelector = true
                    )
                    PowerZoneDistributionCard(
                        distribution = powerData,
                        displayMode = powerMode,
                        onDisplayModeChange = { powerMode = it },
                        showModeSelector = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_hr_zones_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.aftermath_power_zones_title)).assertIsDisplayed()
        // Initially only bottom Power card is COLUMNS (1 Z1 badge, 2 column durations, 4 total 50% labels)
        composeTestRule.onAllNodesWithText("Z1").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("10:00").assertCountEquals(2)
        val initialZ1Top = composeTestRule.onAllNodesWithText("Z1")[0].getUnclippedBoundsInRoot().top

        // Click Columns on the first card (HR) and Stacked on the second card (Power)
        composeTestRule.onAllNodesWithText(context.getString(R.string.zone_mode_columns))[0].performClick()
        composeTestRule.onAllNodesWithText(context.getString(R.string.zone_mode_stacked_bar))[1].performClick()
        composeTestRule.waitForIdle()
        assertEquals(ZoneCardDisplayMode.COLUMNS, hrMode)
        assertEquals(ZoneCardDisplayMode.STACKED_BAR, powerMode)
        // Column badges and durations moved from bottom Power card up into top HR card
        composeTestRule.onAllNodesWithText("Z1").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("10:00").assertCountEquals(2)
        val updatedZ1Top = composeTestRule.onAllNodesWithText("Z1")[0].getUnclippedBoundsInRoot().top
        org.junit.Assert.assertTrue(
            "Expected Z1 column badge to move up from Power card ($initialZ1Top) to HR card ($updatedZ1Top)",
            updatedZ1Top < initialZ1Top
        )
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun zoneModeSelector_supportsAllThreeDisplayModesWithDeterministicSelectionAndHistogramFallback() {
        val selectableModes = listOf(
            ZoneCardDisplayMode.STACKED_BAR,
            ZoneCardDisplayMode.COLUMNS,
            ZoneCardDisplayMode.HISTOGRAM
        )
        for (targetMode in selectableModes) {
            val prefs = WorkoutCardSectionPreferences(zoneCardDisplayMode = targetMode)
            assertEquals(targetMode, prefs.zoneCardDisplayMode)
            val detailPrefs = WorkoutDetailPreferences(zoneCardDisplayMode = targetMode)
            assertEquals(targetMode, detailPrefs.zoneCardDisplayMode)
        }

        assertEquals(
            ZoneCardDisplayMode.HISTOGRAM,
            ZoneCardDisplayMode.HISTOGRAM.resolveWithHistogramFallback(hasHistogram = true)
        )
        assertEquals(
            ZoneCardDisplayMode.COLUMNS,
            ZoneCardDisplayMode.HISTOGRAM.resolveWithHistogramFallback(hasHistogram = false)
        )
    }
}
