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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI contract tests for [EditWorkoutScreen] unconditional field presentation
 * and community-gated Strava visibility pursuant to REQ-UI-239, TST-UI-198.2, and REQ-UI-2829.3 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditWorkoutFieldsLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var initialWorkoutLoadedLiveData: MutableLiveData<WorkoutData>
    private lateinit var allWorkoutsFlow: MutableStateFlow<List<WorkoutData>>

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        initialWorkoutLoadedLiveData = MutableLiveData()
        allWorkoutsFlow = MutableStateFlow(emptyList())

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveData
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockEquipmentRepository.equipmentList } returns emptyList()
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Running", BSportType.RUN)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypesRepository.getStravaName(1L) } returns "Run"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Running")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.RUN)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        HealthConnectManager.sdkStatusOverride = androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE
        mockkStatic(TrainingApplication::class)
    }

    @After
    fun tearDown() {
        HealthConnectManager.sdkStatusOverride = null
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        unmockkAll()
    }

    private fun createViewModel(): EditWorkoutViewModel {
        val workout = WorkoutData(
            id = 201L,
            finished = true,
            fileBaseName = "2026-12-30_run_201",
            workoutName = "Base Run",
            sportId = 1L,
            sportName = "Running",
            bSportType = BSportType.RUN,
            startTimeS = 1767000000L,
            formattedDate = "30.12.2026",
            formattedTime = "09:00",
            localDateTime = LocalDateTime.of(2026, 12, 30, 9, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            race = false,
            epic = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 1,
            totalDistance = 5000.0,
            maxDisplacement = 1500.0,
            activeTimeSec = 1500L,
            totalTimeSec = 1510L,
            avgSpeedMps = 3.33,
            ascentMeters = 20L,
            descentMeters = 20L,
            minAltitude = 100.0,
            maxAltitude = 120.0,
            description = "Easy aerobic",
            goal = "Base",
            method = "Steady",
            stravaSportName = "Run"
        )
        coEvery { mockWorkoutRepository.loadWorkout(201L) } coAnswers {
            initialWorkoutLoadedLiveData.postValue(workout)
        }
        return EditWorkoutViewModel(application, 201L)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testAllMetadataFields_renderUnconditionallyAndShowStravaWhenEnabled() {
        every { TrainingApplication.uploadToCommunity(FileFormat.STRAVA) } returns true
        val viewModel = createViewModel()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val expectedLabels = listOf(
            R.string.hint_workout_name,
            R.string.cluster_naming__selected_route_label,
            R.string.Sport,
            R.string.Equipment,
            R.string.commute,
            R.string.indoor_short,
            R.string.race,
            R.string.stravaUpload,
            R.string.hint_workout_description,
            R.string.hint_workout_goal,
            R.string.hint_workout_method
        )
        expectedLabels.forEach { resId ->
            composeTestRule.onNodeWithText(application.getString(resId))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testStravaUpload_hiddenWhenCommunityStravaDisabledWhileMetadataFieldsRemainVisible() {
        every { TrainingApplication.uploadToCommunity(FileFormat.STRAVA) } returns false
        val viewModel = createViewModel()

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(application.getString(R.string.hint_workout_name)).assertIsDisplayed()
        composeTestRule.onNodeWithText(application.getString(R.string.hint_workout_description))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(application.getString(R.string.stravaUpload)).assertDoesNotExist()
    }
}
