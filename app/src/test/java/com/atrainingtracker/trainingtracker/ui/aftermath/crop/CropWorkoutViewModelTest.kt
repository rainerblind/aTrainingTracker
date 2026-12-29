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
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [CropWorkoutViewModel] concurrency protection:
 * - Synchronous double-tap guard on executeCrop
 * - Rejection of duplicate concurrent crop invocations
 * (REQ-UI-427.4, TST-UI-392.4, ATT-4018).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CropWorkoutViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockRepository = mockk<WorkoutRepository>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    @Test
    fun executeCrop_setsIsCroppingSynchronouslyAndRejectsDuplicateTap() = runTest(testDispatcher) {
        every { mockRepository.allWorkouts } returns MutableStateFlow(emptyList())
        coEvery { mockRepository.getCropSamplePoints(any()) } returns emptyList()
        coEvery { mockRepository.cropWorkout(any(), any(), any()) } coAnswers {
            kotlinx.coroutines.delay(1000)
            Result.success(Unit)
        }

        val viewModel = CropWorkoutViewModel(mockApplication, 1L, mockRepository)
        val validState = viewModel.uiState.value.copy(isValid = true, totalPoints = 100, startIndex = 10, endIndex = 90)

        val uiStateField = CropWorkoutViewModel::class.java.getDeclaredField("_uiState").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = uiStateField.get(viewModel) as MutableStateFlow<CropWorkoutUiState>
        stateFlow.value = validState

        assertFalse("Initial isCropping must be false", viewModel.uiState.value.isCropping)

        var successCount = 0
        var errorCount = 0

        // First tap
        viewModel.executeCrop(onSuccess = { successCount++ }, onError = { errorCount++ })

        // MUST be true immediately and synchronously without advancing dispatcher (REQ-UI-427.4, TST-UI-392.4)
        assertTrue("isCropping must be set synchronously before coroutine dispatch", viewModel.uiState.value.isCropping)

        // Second tap immediately while first is in-flight
        viewModel.executeCrop(onSuccess = { successCount++ }, onError = { errorCount++ })

        // Complete the in-flight coroutine
        advanceUntilIdle()

        // Verify repository only invoked once
        coVerify(exactly = 1) { mockRepository.cropWorkout(1L, 10, 90) }
        assertEquals(1, successCount)
        assertEquals(0, errorCount)
        assertFalse("isCropping must be reset to false after completion", viewModel.uiState.value.isCropping)
    }

    private fun samplePoints(count: Int, stepSec: Long = 10L): List<CropSamplePoint> =
        (0 until count).map { i ->
            CropSamplePoint(
                rowId = i.toLong() + 1L,
                index = i,
                timeStr = "2026-12-06 10:00:%02d".format(i % 60),
                timeTotalS = i * stepSec,
                timeActiveS = i * stepSec,
                distanceTotalM = i * 50.0,
                latLng = null,
                altitude = 100.0,
                lapNr = 1L
            )
        }

    @Test
    @Tst("TST-STB-039.1")
    fun reopenAfterCancelOrCrop_reloadsFreshPointsResetsBoundsAndResolvesBSportType() = runTest(testDispatcher) {
        val runWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 7L
            every { workoutName } returns "Tempo Run"
            every { bSportType } returns BSportType.RUN
        }
        every { mockRepository.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockRepository.getWorkoutDataDirect(7L) } returns runWorkout
        var currentPoints = samplePoints(10)
        coEvery { mockRepository.getCropSamplePoints(7L) } coAnswers { currentPoints }
        coEvery { mockRepository.cropWorkout(7L, any(), any()) } returns Result.success(Unit)

        val viewModel = CropWorkoutViewModel(mockApplication, 7L, mockRepository, testDispatcher)
        advanceUntilIdle()

        assertEquals(BSportType.RUN, viewModel.uiState.value.bSportType)
        assertEquals(10, viewModel.uiState.value.totalPoints)
        assertEquals(0, viewModel.uiState.value.startIndex)
        assertEquals(9, viewModel.uiState.value.endIndex)

        // User scrubs range and dismisses (cancel) -> markStale + reloadIfStale resets bounds
        viewModel.updateRange(2, 7)
        assertEquals(2, viewModel.uiState.value.startIndex)
        assertEquals(7, viewModel.uiState.value.endIndex)
        viewModel.markStale()
        viewModel.reloadIfStale()
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.startIndex)
        assertEquals(9, viewModel.uiState.value.endIndex)

        // User crops -> DB now holds 6 pruned samples -> reopening reloads 6 samples with 0..5
        viewModel.updateRange(2, 7)
        currentPoints = samplePoints(6)
        viewModel.executeCrop(onSuccess = {}, onError = {})
        advanceUntilIdle()

        viewModel.reloadIfStale()
        assertTrue("Stale points must be cleared synchronously before IO reload", viewModel.uiState.value.points.isEmpty())
        advanceUntilIdle()

        assertEquals(6, viewModel.uiState.value.totalPoints)
        assertEquals(0, viewModel.uiState.value.startIndex)
        assertEquals(5, viewModel.uiState.value.endIndex)
        coVerify(exactly = 3) { mockRepository.getCropSamplePoints(7L) }
    }

    @Test
    @Tst("TST-STB-039.1")
    fun markStale_cancelsInFlightLoadWhenIdleButPreservesActiveCrop() = runTest(testDispatcher) {
        every { mockRepository.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockRepository.getWorkoutDataDirect(9L) } returns null
        coEvery { mockRepository.getCropSamplePoints(9L) } coAnswers {
            kotlinx.coroutines.delay(500)
            samplePoints(8)
        }

        val viewModel = CropWorkoutViewModel(mockApplication, 9L, mockRepository, testDispatcher)
        // Dismiss before initial load finishes
        viewModel.markStale()
        advanceUntilIdle()

        assertTrue("Cancelled in-flight load must not populate stale points", viewModel.uiState.value.points.isEmpty())
        // Reopening triggers fresh load cleanly
        viewModel.reloadIfStale()
        advanceUntilIdle()
        assertEquals(8, viewModel.uiState.value.totalPoints)
    }
}
