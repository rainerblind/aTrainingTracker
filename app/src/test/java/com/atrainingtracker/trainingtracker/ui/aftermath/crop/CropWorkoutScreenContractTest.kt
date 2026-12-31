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
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.domain.crop.CropWorkoutMath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.map.MapVisualization
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & math contract tests verifying [CropWorkoutScreen] layout inside
 * [AppModalBottomSheet], validation invariants, range scrubbing calculations, and map track
 * styling (`REQ-UI-368`, `TST-UI-331`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CropWorkoutScreenContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    private val samplePoints = listOf(
        CropSamplePoint(1, 0, "2026-10-14 10:00:00", 0, 0, 0.0, null, 100.0, 1),
        CropSamplePoint(2, 1, "2026-10-14 10:00:10", 10, 10, 50.0, null, 101.0, 1),
        CropSamplePoint(3, 2, "2026-10-14 10:00:20", 20, 20, 100.0, null, 102.0, 1),
        CropSamplePoint(4, 3, "2026-10-14 10:00:30", 30, 30, 150.0, null, 103.0, 1),
        CropSamplePoint(5, 4, "2026-10-14 10:00:40", 40, 40, 200.0, null, 104.0, 1),
        CropSamplePoint(6, 5, "2026-10-14 10:00:50", 50, 50, 250.0, null, 105.0, 1)
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(app)
    }

    @After
    fun tearDown() {
        TrainingApplication.setAppContextForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testInitialUiStateCalculation() {
        val total = samplePoints.size
        val origDist = samplePoints.last().distanceTotalM - samplePoints.first().distanceTotalM
        val origDur = samplePoints.last().timeTotalS - samplePoints.first().timeTotalS
        val avgSpeed = CropWorkoutMath.calculateAverageSpeed(origDist, origDur.toInt())

        val state = CropWorkoutUiState(
            isLoading = false,
            workoutName = "Morning Run",
            totalPoints = total,
            startIndex = 0,
            endIndex = total - 1,
            originalDistanceM = origDist,
            originalDurationS = origDur,
            croppedDistanceM = origDist,
            croppedDurationS = origDur,
            croppedAvgSpeedMps = avgSpeed,
            points = samplePoints,
            isValid = CropWorkoutMath.isCropValid(0, total - 1, total, origDur.toDouble())
        )

        assertFalse(state.isLoading)
        assertFalse(state.isCropping)
        assertTrue(state.isValid)
        assertEquals(6, state.totalPoints)
        assertEquals(250.0, state.croppedDistanceM, 1e-4)
        assertEquals(50L, state.croppedDurationS)
        assertEquals(5.0, state.croppedAvgSpeedMps, 1e-4)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testRangeUpdateValidatesAndRecomputesMetrics() {
        val total = samplePoints.size
        val start = 1
        val end = 4
        val startPt = samplePoints[start]
        val endPt = samplePoints[end]

        val croppedDist = endPt.distanceTotalM - startPt.distanceTotalM
        val croppedDur = endPt.timeTotalS - startPt.timeTotalS
        val avgSpeed = CropWorkoutMath.calculateAverageSpeed(croppedDist, croppedDur.toInt())
        val valid = CropWorkoutMath.isCropValid(start, end, total, croppedDur.toDouble())

        assertTrue(valid)
        assertEquals(150.0, croppedDist, 1e-4)
        assertEquals(30L, croppedDur)
        assertEquals(5.0, avgSpeed, 1e-4)
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testInvalidZeroDurationOrSinglePointCropRejected() {
        val total = samplePoints.size
        assertFalse(CropWorkoutMath.isCropValid(2, 2, total, 0.0))
        assertFalse(CropWorkoutMath.isCropValid(4, 2, total, 10.0))
        assertFalse(CropWorkoutMath.isCropValid(-1, 3, total, 10.0))
        assertFalse(CropWorkoutMath.isCropValid(2, 10, total, 10.0))
    }

    @Test
    @Tst("TST-UI-2829.3")
    fun testCropWorkoutScreen_rendersInsideModalSheetWithoutNestedScrollCrashAndDismissesOnCancel() {
        val workout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { workoutName } returns "Morning Run"
            every { bSportType } returns BSportType.RUN
        }
        val repo = mockk<WorkoutRepository>(relaxed = true)
        every { repo.allWorkouts } returns MutableStateFlow(listOf(workout))
        coEvery { repo.getCropSamplePoints(42L) } returns samplePoints

        val viewModel = CropWorkoutViewModel(app, 42L, repo, Dispatchers.Unconfined)
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                CropWorkoutScreen(
                    workoutId = 42L,
                    onDismiss = { dismissed = true },
                    viewModel = viewModel
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText((app as Context).getString(R.string.crop_workout_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_workout_action_button").assertIsDisplayed()
        composeTestRule.onNodeWithText((app as Context).getString(R.string.cancel)).performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    @Tst("TST-UI-2829.3")
    @Suppress("DEPRECATION")
    fun testBuildPreviewMapTrack_usesTrackTypeBestForCanonicalBlueRendering() {
        val path = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.1351, 11.5820), altitude = 520.0, timeSec = 0L),
            PathPoint(distance = 250.0, latLng = LatLng(48.1375, 11.5850), altitude = 525.0, timeSec = 60L)
        )
        val mapTrack = CropWorkoutPreviewMath.buildPreviewMapTrack(
            workoutId = 42L,
            bSportType = BSportType.BIKE,
            pathPoints = path
        )

        assertEquals(42L, mapTrack.id)
        assertEquals(TrackType.BEST, mapTrack.type)
        assertNotEquals(TrackType.GPS, mapTrack.type)
        assertEquals(BSportType.BIKE, mapTrack.bSportType)
        assertEquals(Color.Blue, mapTrack.color)
        assertEquals(MapVisualization.TRACK_WIDTH, mapTrack.width, 1e-4f)
        assertEquals(path, mapTrack.path)
    }
}
