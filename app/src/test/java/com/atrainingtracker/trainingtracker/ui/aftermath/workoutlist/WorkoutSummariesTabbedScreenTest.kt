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

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.MutableLiveData
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.migration.AutoImportManager
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderTestTags
import com.atrainingtracker.trainingtracker.ui.map.AftermathMapUIState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI and excision contract tests for [WorkoutSummariesTabbedScreen]
 * verifying initial load, snackbar/navigation scaffolding, edit sheet launch, and elimination
 * of legacy `WorkoutSummariesListFragment` (`REQ-UI-350`, `TST-UI-310`, `REQ-UI-2801.1`,
 * `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutSummariesTabbedScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockSummariesViewModel: WorkoutSummariesViewModel
    private lateinit var mockTrackOnMapViewModel: TrackOnMapAftermathViewModel
    private lateinit var allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>
    private lateinit var aftermathUiStateFlow: MutableStateFlow<AftermathMapUIState>

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(application)
        TrainingApplication.setSharedPreferencesForTesting(
            PreferenceManager.getDefaultSharedPreferences(application)
        )

        WorkoutNavigationEvents.reset()
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutNavigationEvents.resetNavigateToWorkout()

        runBlocking {
            TuningPreferencesDataStore.getInstance(application)
                .setHasDismissedBackgroundReliabilityPrompt(true)
        }

        allWorkoutsFlow = MutableStateFlow(emptyList())
        aftermathUiStateFlow = MutableStateFlow(AftermathMapUIState())

        mockWorkoutRepository = mockk(relaxed = true)
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockWorkoutRepository.raceResultsVersion } returns MutableStateFlow(0L)
        every { mockWorkoutRepository.workoutMutationEvents } returns MutableSharedFlow<WorkoutMutationEvent>()
        every { mockWorkoutRepository.getWorkoutPhotos(any()) } returns emptyList()
        WorkoutRepository.resetForTesting(mockWorkoutRepository)

        mockkObject(AutoImportManager)
        every { AutoImportManager.triggerSyncIfNeeded(any()) } returns Unit

        mockkStatic(GoogleApiAvailability::class)
        val mockApiAvailability = mockk<GoogleApiAvailability>(relaxed = true)
        every { GoogleApiAvailability.getInstance() } returns mockApiAvailability
        every { mockApiAvailability.isGooglePlayServicesAvailable(any()) } returns ConnectionResult.SERVICE_MISSING

        mockSummariesViewModel = mockk(relaxed = true)
        every { mockSummariesViewModel.workouts } returns allWorkoutsFlow
        every { mockSummariesViewModel.allWorkouts } returns allWorkoutsFlow
        every { mockSummariesViewModel.sortOrder } returns MutableStateFlow(WorkoutSortOrder.DATE)
        every { mockSummariesViewModel.isCompactView } returns MutableStateFlow(false)
        every { mockSummariesViewModel.workoutCardPreferences } returns MutableStateFlow(
            WorkoutCardSectionPreferences(
                showDetails = true,
                showExtrema = false,
                showLaps = false,
                showDescription = false,
                showMapPreview = false,
                showElevationProfile = false,
                showTelemetryCharts = false,
                showZoneAnalysis = false,
                showGradeDistribution = false,
                showStrava = false,
                showRpeAndFeel = false,
                showPhotos = false,
                showExportStatus = false
            )
        )
        every { mockSummariesViewModel.workoutSectionsOrder } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
        every { mockSummariesViewModel.filterCriteria } returns MutableStateFlow(WorkoutFilterCriteria())
        every { mockSummariesViewModel.knownLocations } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.availableClusters } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.saveRouteStatus } returns MutableStateFlow(null)
        every { mockSummariesViewModel.deletionProgress } returns MutableLiveData(DeletionProgress.Idle)
        every { mockSummariesViewModel.shouldScrollToTop(any()) } returns false

        mockTrackOnMapViewModel = mockk(relaxed = true)
        every { mockTrackOnMapViewModel.uiState } returns aftermathUiStateFlow
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.reset()
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutNavigationEvents.resetNavigateToWorkout()
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleWorkout(id: Long = 501L, name: String = "Morning Trail"): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-12-30_run_$id",
        workoutName = name,
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = 1767000000L,
        formattedDate = "30.12.2026",
        formattedTime = "07:45",
        localDateTime = LocalDateTime.of(2026, 12, 30, 7, 45),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 6200.0,
        maxDisplacement = 1800.0,
        activeTimeSec = 1900L,
        totalTimeSec = 1920L,
        avgSpeedMps = 3.26,
        ascentMeters = 80L,
        descentMeters = 80L,
        minAltitude = 500.0,
        maxAltitude = 580.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutSummariesTabbedScreen_rendersWorkoutsTriggersLoadAndOpensEditSheet() {
        val workout = sampleWorkout()
        allWorkoutsFlow.value = listOf(workout)

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel
                )
            }
        }
        composeTestRule.waitForIdle()

        verify(atLeast = 1) { mockSummariesViewModel.loadWorkoutsIfNeeded() }
        verify(atLeast = 1) { AutoImportManager.triggerSyncIfNeeded(any()) }
        composeTestRule.onNodeWithText("Morning Trail").assertIsDisplayed()

        // Tapping Edit pencil icon opens EditWorkoutScreen scoped cleanly inside WorkoutSummariesTabbedScreen
        composeTestRule.onNodeWithTag(WorkoutHeaderTestTags.EDIT_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(application.getString(R.string.edit_workout)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutSummariesListFragment_isEliminatedInFavorOfComposeScreen() {
        try {
            Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutSummariesListFragment")
            fail("Legacy WorkoutSummariesListFragment must be eliminated (REQ-UI-2801.1)")
        } catch (_: ClassNotFoundException) {
            // Expected
        }
    }
}
