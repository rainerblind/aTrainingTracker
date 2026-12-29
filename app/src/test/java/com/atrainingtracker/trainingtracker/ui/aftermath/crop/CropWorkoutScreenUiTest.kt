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
import android.graphics.Color as AndroidColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    private fun pointsOf(count: Int, withCoordinates: Boolean = false): List<CropSamplePoint> = (0 until count).map { i ->
        CropSamplePoint(
            rowId = i + 1L,
            index = i,
            timeStr = "2026-12-06 10:00:%02d".format(i % 60),
            timeTotalS = i * 10L,
            timeActiveS = i * 10L,
            distanceTotalM = i * 50.0,
            latLng = if (withCoordinates) LatLng(48.1351 + i * 0.001, 11.5820 + i * 0.001) else null,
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

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w390dp-h844dp-xhdpi")
    fun testCropWorkoutScreen_rendersPreviewTrackInDefaultBlueNotBrightGreen() {
        val workout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 77L
            every { workoutName } returns "Blue Preview Run"
            every { bSportType } returns BSportType.RUN
        }
        val repo = mockk<WorkoutRepository>(relaxed = true)
        every { repo.allWorkouts } returns MutableStateFlow(listOf(workout))
        coEvery { repo.getCropSamplePoints(77L) } returns pointsOf(10, withCoordinates = true)

        val viewModel = CropWorkoutViewModel(app, 77L, repo, Dispatchers.Unconfined)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CropWorkoutScreen(
                    workoutId = 77L,
                    onDismiss = {},
                    viewModel = viewModel
                )
            }
        }

        composeTestRule.waitForIdle()
        val previewNode = composeTestRule.onNodeWithTag("crop_workout_map_preview")
        previewNode.assertIsDisplayed()

        val bitmap = previewNode.captureToImage().asAndroidBitmap()
        var blueTrackPixels = 0
        var brightGreenGpsPixels = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val r = AndroidColor.red(px)
                val g = AndroidColor.green(px)
                val b = AndroidColor.blue(px)
                if (b > 200 && r < 40 && g < 40) {
                    blueTrackPixels++
                }
                if (g > 200 && r < 80 && b < 80) {
                    brightGreenGpsPixels++
                }
            }
        }

        assertTrue(
            "CropWorkoutScreen preview track must render TrackType.BEST blue pixels (found $blueTrackPixels)",
            blueTrackPixels > 20
        )
        assertEquals(
            "CropWorkoutScreen preview track must NOT render TrackType.GPS bright green pixels",
            0,
            brightGreenGpsPixels
        )

        val dialogBitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = dialogBitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10188/ATT-10188_crop_workout_light.png"
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w390dp-h844dp-xhdpi")
    fun testCropWorkoutScreen_rendersPreviewTrackInDarkModeCyanNotBrightGreen() {
        val workout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 78L
            every { workoutName } returns "Dark Preview Ride"
            every { bSportType } returns BSportType.BIKE
        }
        val repo = mockk<WorkoutRepository>(relaxed = true)
        every { repo.allWorkouts } returns MutableStateFlow(listOf(workout))
        coEvery { repo.getCropSamplePoints(78L) } returns pointsOf(10, withCoordinates = true)

        val viewModel = CropWorkoutViewModel(app, 78L, repo, Dispatchers.Unconfined)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                CropWorkoutScreen(
                    workoutId = 78L,
                    onDismiss = {},
                    viewModel = viewModel
                )
            }
        }

        composeTestRule.waitForIdle()
        val previewNode = composeTestRule.onNodeWithTag("crop_workout_map_preview")
        previewNode.assertIsDisplayed()

        val bitmap = previewNode.captureToImage().asAndroidBitmap()
        var cyanTrackPixels = 0
        var brightGreenGpsPixels = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val r = AndroidColor.red(px)
                val g = AndroidColor.green(px)
                val b = AndroidColor.blue(px)
                // TTColor.DarkMapTrackCyan (#40C4FF): high blue & cyan-green, low red
                if (b > 200 && g > 140 && r < 100) {
                    cyanTrackPixels++
                }
                if (g > 200 && r < 80 && b < 80) {
                    brightGreenGpsPixels++
                }
            }
        }

        assertTrue(
            "CropWorkoutScreen dark preview track must render TrackType.BEST dark-cyan pixels (found $cyanTrackPixels)",
            cyanTrackPixels > 20
        )
        assertEquals(
            "CropWorkoutScreen dark preview track must NOT render TrackType.GPS bright green pixels",
            0,
            brightGreenGpsPixels
        )

        val dialogBitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = dialogBitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10188/ATT-10188_crop_workout_dark.png"
        )
    }
}
