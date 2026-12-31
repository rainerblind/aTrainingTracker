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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI contract tests verifying dynamic section ordering and permanent top
 * identity anchor placement in [WorkoutSummary]
 * (`REQ-UI-255`, `TST-UI-214-D`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class WorkoutSummaryDynamicOrderContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var mockWorkoutRepository: WorkoutRepository

    @Before
    fun setUp() {
        LiveWorkoutCardStateStore.Default.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockWorkoutRepository = mockk(relaxed = true)
        every { mockWorkoutRepository.getWorkoutPhotos(any()) } returns emptyList()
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
        id = 701L,
        finished = true,
        fileBaseName = "2026-12-30_run_701",
        workoutName = "Order Anchor Run",
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1767000000L,
        formattedDate = "30.12.2026",
        formattedTime = "12:00",
        localDateTime = LocalDateTime.of(2026, 12, 30, 12, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 8000.0,
        maxDisplacement = 2500.0,
        activeTimeSec = 2400L,
        totalTimeSec = 2420L,
        avgSpeedMps = 3.33,
        ascentMeters = 45L,
        descentMeters = 45L,
        minAltitude = 510.0,
        maxAltitude = 555.0,
        description = "Dynamic section body notes",
        goal = "Threshold",
        method = "Cruise intervals",
        stravaSportName = null,
        rpe = 7,
        feel = 4
    )

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutSummary_rendersPermanentTopHeaderAboveReorderedDynamicSections() {
        var sectionOrder by mutableStateOf(
            listOf(
                WorkoutSectionType.DESCRIPTION,
                WorkoutSectionType.DETAILS,
                WorkoutSectionType.RPE_AND_FEEL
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
                    preferences = WorkoutCardSectionPreferences(
                        showRpeAndFeel = true,
                        showDetails = true,
                        showDescription = true,
                        showExtrema = false,
                        showLaps = false,
                        showMapPreview = false,
                        showElevationProfile = false,
                        showTelemetryCharts = false,
                        showZoneAnalysis = false,
                        showGradeDistribution = false,
                        showStrava = false,
                        showPhotos = false,
                        showExportStatus = false
                    ),
                    workoutSectionsOrder = sectionOrder
                )
            }
        }
        composeTestRule.waitForIdle()

        val headerTop = composeTestRule.onNodeWithText("Order Anchor Run").assertIsDisplayed().getUnclippedBoundsInRoot().top
        val descTopFirst = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.DESCRIPTION.name}")
            .assertIsDisplayed().getUnclippedBoundsInRoot().top
        val detailsTopFirst = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.DETAILS.name}")
            .assertIsDisplayed().getUnclippedBoundsInRoot().top
        val rpeTopFirst = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.RPE_AND_FEEL.name}")
            .assertIsDisplayed().getUnclippedBoundsInRoot().top

        assertTrue("Header must anchor above dynamic sections", headerTop < descTopFirst)
        assertTrue("DESCRIPTION must render above DETAILS in first order", descTopFirst < detailsTopFirst)
        assertTrue("DETAILS must render above RPE_AND_FEEL in first order", detailsTopFirst < rpeTopFirst)

        // Reverse dynamic section order -> header remains top anchor while dynamic sections reorder
        sectionOrder = listOf(
            WorkoutSectionType.RPE_AND_FEEL,
            WorkoutSectionType.DETAILS,
            WorkoutSectionType.DESCRIPTION
        )
        composeTestRule.waitForIdle()

        val headerTopSecond = composeTestRule.onNodeWithText("Order Anchor Run").getUnclippedBoundsInRoot().top
        val rpeTopSecond = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.RPE_AND_FEEL.name}")
            .getUnclippedBoundsInRoot().top
        val detailsTopSecond = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.DETAILS.name}")
            .getUnclippedBoundsInRoot().top
        val descTopSecond = composeTestRule.onNodeWithTag("workout_summary_section_${WorkoutSectionType.DESCRIPTION.name}")
            .getUnclippedBoundsInRoot().top

        assertTrue("Header must remain permanent top anchor after reorder", headerTopSecond < rpeTopSecond)
        assertTrue("RPE_AND_FEEL must render above DETAILS after reorder", rpeTopSecond < detailsTopSecond)
        assertTrue("DETAILS must render above DESCRIPTION after reorder", detailsTopSecond < descTopSecond)
    }
}
