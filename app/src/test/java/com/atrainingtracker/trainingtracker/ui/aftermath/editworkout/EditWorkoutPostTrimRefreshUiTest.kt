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
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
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
import io.mockk.unmockkAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import kotlin.math.max

/**
 * Behavioral Compose UI test verifying that [EditWorkoutScreen] live-updates the displayed workout
 * name and sport when async post-trim metadata finishes, and captures a Before/After screenshot
 * (`REQ-WKO-041.6`, `TST-WKO-041.6`, `ATT-10073`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditWorkoutPostTrimRefreshUiTest {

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
    private var activeViewModel: EditWorkoutViewModel? = null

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
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "Walk", BSportType.UNKNOWN)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getBSportType(5L) } returns BSportType.UNKNOWN
        every { mockSportTypesRepository.getStravaName(1L) } returns "Ride"
        every { mockSportTypesRepository.getStravaName(5L) } returns "Walk"
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Walk", "Road Cycling")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.UNKNOWN)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)
    }

    @After
    fun tearDown() {
        activeViewModel?.viewModelScope?.cancel()
        activeViewModel = null
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        unmockkAll()
    }

    private fun buildWorkout(
        id: Long,
        name: String,
        sportId: Long,
        sportName: String,
        bSport: BSportType,
        distanceM: Double,
        avgSpeedMps: Double
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-12-06_walk",
        workoutName = name,
        sportId = sportId,
        sportName = sportName,
        bSportType = bSport,
        startTimeS = 1765000000L,
        formattedDate = "06.12.2026",
        formattedTime = "09:15",
        localDateTime = LocalDateTime.of(2026, 12, 6, 9, 15),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 1,
        totalDistance = distanceM,
        maxDisplacement = 1200.0,
        activeTimeSec = 2370L,
        totalTimeSec = 2400L,
        avgSpeedMps = avgSpeedMps,
        ascentMeters = 35L,
        descentMeters = 35L,
        minAltitude = 500.0,
        maxAltitude = 535.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = if (sportId == 5L) "Walk" else "Ride"
    )

    @Test
    @Tst("TST-WKO-041.6")
    fun editWorkoutScreen_liveAdoptsPostTrimNameAndSportAndCapturesBeforeAfterPng_TST_WKO_041_6() {
        val workoutId = 10073L
        val preTrim = buildWorkout(
            id = workoutId,
            name = "2026-12-06_walk",
            sportId = 1L,
            sportName = "Road Cycling",
            bSport = BSportType.BIKE,
            distanceM = 15200.0,
            avgSpeedMps = 8.4
        )
        coEvery { mockWorkoutRepository.loadWorkout(workoutId) } coAnswers {
            initialWorkoutLoadedLiveData.postValue(preTrim)
        }
        val viewModel = EditWorkoutViewModel(application, workoutId).also { activeViewModel = it }

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithText("2026-12-06_walk").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.waitForIdle()
        val beforeBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        val postTrim = buildWorkout(
            id = workoutId,
            name = "Walk from Park A (3.2 km)",
            sportId = 5L,
            sportName = "Walk",
            bSport = BSportType.UNKNOWN,
            distanceM = 3200.0,
            avgSpeedMps = 1.35
        )
        allWorkoutsFlow.value = listOf(postTrim)

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Walk from Park A (3.2 km)").assertIsDisplayed()
                composeTestRule.onNodeWithText("Walk").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.waitForIdle()
        val afterBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        val gapPx = 24
        val combined = Bitmap.createBitmap(
            beforeBmp.width + gapPx + afterBmp.width,
            max(beforeBmp.height, afterBmp.height),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(combined)
        canvas.drawColor(android.graphics.Color.DKGRAY)
        canvas.drawBitmap(beforeBmp, 0f, 0f, null)
        canvas.drawBitmap(afterBmp, (beforeBmp.width + gapPx).toFloat(), 0f, null)

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            combined,
            "ATT-10073_edit_workout_post_trim_refresh.png"
        )
        assertTrue("Screenshot PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }
}
