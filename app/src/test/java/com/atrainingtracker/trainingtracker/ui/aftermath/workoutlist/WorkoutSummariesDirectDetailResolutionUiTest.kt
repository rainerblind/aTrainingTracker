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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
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
import com.atrainingtracker.trainingtracker.ui.map.AftermathMapUIState
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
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
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI & ViewModel tests verifying direct `initialWorkoutId` resolution
 * in [WorkoutSummariesTabbedScreen] and [WorkoutSummariesViewModel.loadWorkoutByIdDirect] when
 * `allWorkouts` is empty or does not yet contain the target workout (`REQ-SET-138.4`, `REQ-TST-005.4`,
 * `ATT-10997`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-xxhdpi")
class WorkoutSummariesDirectDetailResolutionUiTest {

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
        every { mockSummariesViewModel.workoutCardPreferences } returns MutableStateFlow(WorkoutCardSectionPreferences())
        every { mockSummariesViewModel.workoutSectionsOrder } returns MutableStateFlow(WorkoutSectionType.DEFAULT_ORDER)
        every { mockSummariesViewModel.filterCriteria } returns MutableStateFlow(WorkoutFilterCriteria())
        every { mockSummariesViewModel.knownLocations } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.availableClusters } returns MutableStateFlow(emptyList())
        every { mockSummariesViewModel.saveRouteStatus } returns MutableStateFlow(null)
        every { mockSummariesViewModel.deletionProgress } returns MutableLiveData(DeletionProgress.Idle)
        every { mockSummariesViewModel.shouldScrollToTop(any()) } returns false

        mockTrackOnMapViewModel = mockk(relaxed = true)
        every { mockTrackOnMapViewModel.uiState } returns aftermathUiStateFlow
        every { mockTrackOnMapViewModel.enabledTrackTypes } returns MutableStateFlow(setOf(TrackType.BEST))
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.reset()
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutNavigationEvents.resetNavigateToWorkout()
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun buildBikeWorkout(id: Long, name: String): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "att10997_workout_$id",
        workoutName = name,
        sportId = 3L,
        sportName = "Radfahren",
        bSportType = BSportType.BIKE,
        startTimeS = 1797666877L,
        formattedDate = "30.11.2026",
        formattedTime = "09:30",
        localDateTime = LocalDateTime.of(2026, 11, 30, 9, 30),
        equipmentName = "Road Bike",
        equipmentId = 1L,
        commute = false,
        trainer = false,
        race = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 10_000.0,
        maxDisplacement = 5_000.0,
        activeTimeSec = 1_200L,
        totalTimeSec = 1_200L,
        avgSpeedMps = 8.33,
        ascentMeters = 145L,
        descentMeters = 130L,
        minAltitude = 510.0,
        maxAltitude = 655.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride"
    )

    private fun buildGpsTrack(workoutId: Long): MapTrack = MapTrack(
        id = workoutId,
        type = TrackType.BEST,
        bSportType = BSportType.BIKE,
        path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.1355, 11.5750), altitude = 510.0, speedMps = 8.0),
            PathPoint(distance = 500.0, latLng = LatLng(48.1360, 11.5755), altitude = 518.0, speedMps = 8.4)
        )
    )

    @Test
    @Tst("TST-TST-005.3")
    fun initialWorkoutId_whenAllWorkoutsEmpty_resolvesDirectlyAndRendersMapGraphsTab() {
        val targetId = 777L
        val targetWorkout = buildBikeWorkout(targetId, "ATT-10997 Alpine Direct")
        val mapGraphsTabLabel = application.getString(R.string.workout_detail_tab_map_graphs)

        coEvery { mockSummariesViewModel.loadWorkoutByIdDirect(targetId) } returns targetWorkout
        every { mockTrackOnMapViewModel.loadAftermathData(any()) } answers {
            aftermathUiStateFlow.value = AftermathMapUIState(
                tracks = listOf(buildGpsTrack(targetId)),
                loadedWorkoutId = targetId,
                isLoading = false
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel,
                    initialWorkoutId = targetId
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(mapGraphsTabLabel, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("ATT-10997 Alpine Direct", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(mapGraphsTabLabel, useUnmergedTree = true).assertIsDisplayed()
        coVerify(exactly = 1) { mockSummariesViewModel.loadWorkoutByIdDirect(targetId) }
        verify(exactly = 1) { mockTrackOnMapViewModel.loadAftermathData(targetWorkout) }
    }

    @Test
    @Tst("TST-TST-005.3")
    fun initialWorkoutId_whenAllWorkoutsStaleWithoutTarget_resolvesDirectlyAndHandoffsInPlace() {
        val existingWorkout = buildBikeWorkout(100L, "Older Cached Ride")
        val targetId = 200L
        val targetWorkout = buildBikeWorkout(targetId, "Newly Seeded Ride")
        val mapGraphsTabLabel = application.getString(R.string.workout_detail_tab_map_graphs)

        // Simulate a non-empty stale repository cache where loadWorkoutsIfNeeded() is a no-op
        allWorkoutsFlow.value = listOf(existingWorkout)
        coEvery { mockSummariesViewModel.loadWorkoutByIdDirect(targetId) } returns targetWorkout
        every { mockTrackOnMapViewModel.loadAftermathData(any()) } answers {
            aftermathUiStateFlow.value = AftermathMapUIState(
                tracks = listOf(buildGpsTrack(targetId)),
                loadedWorkoutId = targetId,
                isLoading = false
            )
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                WorkoutSummariesTabbedScreen(
                    viewModel = mockSummariesViewModel,
                    trackOnMapViewModel = mockTrackOnMapViewModel,
                    initialWorkoutId = targetId
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText(mapGraphsTabLabel, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("Newly Seeded Ride", useUnmergedTree = true).assertIsDisplayed()

        // Subsequent background list hydration must hand off in-place without reloading TrackOnMap
        allWorkoutsFlow.value = listOf(existingWorkout, targetWorkout)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(mapGraphsTabLabel, useUnmergedTree = true).assertIsDisplayed()
        verify(exactly = 1) { mockTrackOnMapViewModel.loadAftermathData(targetWorkout) }
    }

    @Test
    @Tst("TST-TST-005.3")
    fun viewModelLoadWorkoutByIdDirect_delegatesToRepositoryDirectLookup() = runBlocking {
        val targetId = 303L
        val targetWorkout = buildBikeWorkout(targetId, "Direct Repo Lookup Ride")
        every { mockWorkoutRepository.getWorkoutDataDirect(targetId) } returns targetWorkout

        val realViewModel = WorkoutSummariesViewModel(application)
        val resolved = realViewModel.loadWorkoutByIdDirect(targetId)

        assertEquals(targetWorkout, resolved)
        verify(exactly = 1) { mockWorkoutRepository.getWorkoutDataDirect(targetId) }
    }
}
