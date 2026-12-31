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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.repositories.AthleteMetricsRepository

import android.app.Application
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.physiology.PowerPhysiologyCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * ViewModel hydration, restart persistence, and zero-recomputation tests for the PMC 28d
 * chronic-load overlay toggle (`REQ-UI-2814.2`, `TST-UI-2814.2`, `ATT-10905`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AthleteProfileViewModelPmcOverlayTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockRepo: AthleteMetricsRepository
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockHrvRepo: HrvReadinessRepository
    private lateinit var mockSettingsDataStore: SettingsDataStore
    private lateinit var persistedOverlayFlow: MutableStateFlow<Boolean>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockApplication = mockk(relaxed = true)
        val tempFilesDir = File(
            System.getProperty("java.io.tmpdir", "/tmp"),
            "athlete_profile_pmc_overlay_${System.nanoTime()}"
        ).apply { mkdirs() }
        every { mockApplication.applicationContext } returns mockApplication
        every { mockApplication.filesDir } returns tempFilesDir

        mockRepo = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        mockHrvRepo = mockk(relaxed = true)
        mockSettingsDataStore = mockk(relaxed = true)
        persistedOverlayFlow = MutableStateFlow(false)

        mockkObject(AthleteMetricsRepository.Companion)
        every { AthleteMetricsRepository.getInstance(any()) } returns mockRepo
        every { mockRepo.entriesFlow } returns MutableStateFlow<List<AthleteMetricEntry>>(emptyList())
        coEvery { mockRepo.initializeAndRefresh() } returns Unit

        mockkObject(WorkoutRepository.Companion)
        every { WorkoutRepository.getInstance(any()) } returns mockWorkoutRepo
        every { mockWorkoutRepo.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.getWorkoutTrainingLoadRecords() } returns emptyList()
        every { mockWorkoutRepo.getCardioPowerDynamicsFitnessTrendSamples(any()) } returns emptyList()

        mockkObject(SettingsDataStore.Companion)
        every { SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore
        every { mockSettingsDataStore.hrMaxFlow } returns flowOf<Int?>(null)
        every { mockSettingsDataStore.hrvTrendShowRestingHrFlow } returns flowOf(false)
        every { mockSettingsDataStore.mmpDensityHeatmapEnabledFlow } returns flowOf(true)
        every { mockSettingsDataStore.pmcShowChronic28dOverlayFlow } returns persistedOverlayFlow
        coEvery { mockSettingsDataStore.setPmcShowChronic28dOverlay(any()) } answers {
            persistedOverlayFlow.value = firstArg()
        }

        HrvReadinessRepository.resetForTesting(mockHrvRepo)
        coEvery { mockHrvRepo.getAllEntries() } returns emptyList()

        val mockTuningDataStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        every { mockTuningDataStore.tuningConfigFlow } returns flowOf(TuningConfig(enablePmcModel = true))
        mockkObject(TuningPreferencesDataStore.Companion)
        every { TuningPreferencesDataStore.getInstance(any()) } returns mockTuningDataStore
    }

    @After
    fun tearDown() {
        HrvReadinessRepository.resetForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel(): AthleteProfileViewModel = AthleteProfileViewModel(
        application = mockApplication,
        workoutRepository = mockWorkoutRepo,
        ioDispatcher = testDispatcher
    )

    @Test
    @Tst("TST-UI-2814.2")
    fun testPmcChronic28dOverlay_defaultsOffPersistsAcrossViewModelReloadAndSkipsPmcRecompute() = runTest(testDispatcher) {
        var pmcCalls = 0
        mockkStatic(PowerPhysiologyCalculator::class)
        every {
            PowerPhysiologyCalculator.computePerformanceManagementChart(
                workoutSamples = any(),
                nowMs = any(),
                ftpWatts = any(),
                hrRestBpm = any(),
                hrMaxBpm = any(),
                zoneId = any(),
                thresholdResolver = any()
            )
        } answers {
            pmcCalls++
            callOriginal()
        }

        val viewModel1 = createViewModel()
        val collectJob1 = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel1.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertFalse("Fresh install must default showChronic28dOverlay to false", viewModel1.uiState.value.showChronic28dOverlay)
        assertFalse(viewModel1.pmcUiState.value.showChronic28dOverlay)
        val callsBeforeToggle = pmcCalls

        // Toggle ON -> persists to SettingsDataStore without recalculating Banister PMC
        viewModel1.setPmcChronic28dOverlayEnabled(true)
        testScheduler.advanceUntilIdle()

        assertTrue(viewModel1.uiState.value.showChronic28dOverlay)
        assertTrue(viewModel1.pmcUiState.value.showChronic28dOverlay)
        assertTrue(persistedOverlayFlow.value)
        coVerify(exactly = 1) { mockSettingsDataStore.setPmcShowChronic28dOverlay(true) }
        org.junit.Assert.assertEquals(
            "Toggling 28d overlay must NOT recompute Banister PMC",
            callsBeforeToggle,
            pmcCalls
        )
        collectJob1.cancel()

        // Simulate app restart with a brand-new ViewModel hydrating from SettingsDataStore
        val viewModel2 = createViewModel()
        val collectJob2 = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel2.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertTrue(
            "Recreated ViewModel must restore persisted showChronic28dOverlay == true",
            viewModel2.uiState.value.showChronic28dOverlay
        )
        assertTrue(viewModel2.pmcUiState.value.showChronic28dOverlay)

        // Toggle OFF -> persists false across second reload
        viewModel2.setPmcChronic28dOverlayEnabled(false)
        testScheduler.advanceUntilIdle()
        assertFalse(persistedOverlayFlow.value)
        coVerify(exactly = 1) { mockSettingsDataStore.setPmcShowChronic28dOverlay(false) }
        collectJob2.cancel()

        val viewModel3 = createViewModel()
        val collectJob3 = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel3.uiState.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertFalse(
            "Recreated ViewModel must restore persisted showChronic28dOverlay == false",
            viewModel3.uiState.value.showChronic28dOverlay
        )
        collectJob3.cancel()
    }
}
