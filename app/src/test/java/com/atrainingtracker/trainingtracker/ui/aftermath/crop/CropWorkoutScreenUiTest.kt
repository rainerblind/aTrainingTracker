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

package com.atrainingtracker.trainingtracker.ui.aftermath.crop

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI test verifying that dismissing and reopening [CropWorkoutScreen]
 * with a cached [CropWorkoutViewModel] reloads fresh sample points, resets bounds, and resolves
 * actual [BSportType] (`REQ-STB-039.1`, `TST-STB-039.1`, `REQ-PRO-132`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CropWorkoutScreenUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val field = TrainingApplication::class.java.getDeclaredField("cAppContext")
        field.isAccessible = true
        field.set(null, app)
    }

    @After
    fun tearDown() {
        val field = TrainingApplication::class.java.getDeclaredField("cAppContext")
        field.isAccessible = true
        field.set(null, null)
    }

    private fun pointsOf(count: Int): List<CropSamplePoint> = (0 until count).map { i ->
        CropSamplePoint(
            rowId = i + 1L,
            index = i,
            timeStr = "2026-12-06 10:00:%02d".format(i % 60),
            timeTotalS = i * 10L,
            timeActiveS = i * 10L,
            distanceTotalM = i * 50.0,
            latLng = null,
            altitude = 100.0,
            lapNr = 1L
        )
    }

    @Test
    @Tst("TST-STB-039.1")
    fun testCropWorkoutScreen_reopenWithCachedViewModelReloadsFreshPointsAndSportType() {
        val workout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { workoutName } returns "Evening Run"
            every { bSportType } returns BSportType.RUN
        }
        val repo = mockk<WorkoutRepository>(relaxed = true)
        every { repo.allWorkouts } returns MutableStateFlow(listOf(workout))
        var dbPoints = pointsOf(10)
        coEvery { repo.getCropSamplePoints(42L) } coAnswers { dbPoints }

        val viewModel = CropWorkoutViewModel(app, 42L, repo, Dispatchers.Unconfined)
        var showSheet by mutableStateOf(true)

        composeTestRule.setContent {
            MaterialTheme {
                if (showSheet) {
                    CropWorkoutScreen(
                        workoutId = 42L,
                        onDismiss = { showSheet = false },
                        viewModel = viewModel
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("crop_workout_action_button").assertIsDisplayed()
        assertEquals(BSportType.RUN, viewModel.uiState.value.bSportType)
        assertEquals(10, viewModel.uiState.value.totalPoints)

        // Scrub range and dismiss sheet -> DisposableEffect marks VM stale
        viewModel.updateRange(2, 7)
        assertEquals(2, viewModel.uiState.value.startIndex)
        showSheet = false
        composeTestRule.waitForIdle()

        // Simulate post-crop DB mutation (only 5 samples remain) and reopen same sheet/VM
        dbPoints = pointsOf(5)
        showSheet = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("crop_workout_action_button").assertIsDisplayed()
        assertEquals("Reopening must load fresh 5-point list", 5, viewModel.uiState.value.totalPoints)
        assertEquals("Reopening must reset startIndex to 0", 0, viewModel.uiState.value.startIndex)
        assertEquals("Reopening must reset endIndex to 4", 4, viewModel.uiState.value.endIndex)
        assertEquals(BSportType.RUN, viewModel.uiState.value.bSportType)
        coVerify(exactly = 2) { repo.getCropSamplePoints(42L) }
    }
}
