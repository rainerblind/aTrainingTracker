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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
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
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Behavioral Compose UI contract tests for [EditWorkoutScreen] Strava upload toggle row
 * and non-destructive disabled state pursuant to REQ-UI-497.3, TST-UI-497.2, and REQ-UI-2829.3 (`ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditWorkoutLayoutContractTest {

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
            SimpleSportTypeInfo(1L, "Cycling", BSportType.BIKE)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getStravaName(1L) } returns "Ride"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Cycling")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.BIKE)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        HealthConnectManager.sdkStatusOverride = androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.uploadToCommunity(FileFormat.STRAVA) } returns true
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

    private fun createViewModel(stravaSportName: String?, uploadToStrava: Int): EditWorkoutViewModel {
        val workout = WorkoutData(
            id = 301L,
            finished = true,
            fileBaseName = "2026-12-30_bike_301",
            workoutName = "Endurance Ride",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1767000000L,
            formattedDate = "30.12.2026",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.of(2026, 12, 30, 10, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            race = false,
            epic = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = uploadToStrava,
            totalDistance = 30000.0,
            maxDisplacement = 10000.0,
            activeTimeSec = 3600L,
            totalTimeSec = 3620L,
            avgSpeedMps = 8.33,
            ascentMeters = 200L,
            descentMeters = 200L,
            minAltitude = 500.0,
            maxAltitude = 650.0,
            description = "",
            goal = "",
            method = "",
            stravaSportName = stravaSportName
        )
        coEvery { mockWorkoutRepository.loadWorkout(301L) } coAnswers {
            initialWorkoutLoadedLiveData.postValue(workout)
        }
        return EditWorkoutViewModel(application, 301L)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testStravaRow_enabledWhenMappedAndNonDestructivelyDisabledWhenUnmapped() {
        val mappedViewModel = createViewModel(stravaSportName = "Ride", uploadToStrava = 1)
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = mappedViewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val stravaMatcher = hasText(application.getString(R.string.stravaUpload)) and isToggleable()
        composeTestRule.onNode(stravaMatcher)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertIsOn()
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNode(stravaMatcher).assertIsOff()
        assertEquals(0, mappedViewModel.workoutData.value?.uploadToStrava)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testStravaRow_remainsVisibleButDisabledWhenMappingUnavailable() {
        val unmappedViewModel = createViewModel(stravaSportName = null, uploadToStrava = 1)
        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = unmappedViewModel, onBack = {})
            }
        }
        composeTestRule.waitForIdle()

        val stravaMatcher = hasText(application.getString(R.string.stravaUpload)) and isToggleable()
        composeTestRule.onNode(stravaMatcher)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertIsOff()
    }
}
