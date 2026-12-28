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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit verification suite for [SportingJourneyViewModel] (REQ-SPT-002, TST-SPT-005).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SportingJourneyViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application
    private lateinit var repository: SportingJourneyRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        repository = mockk()
        coEvery { repository.loadJourneyData(any(), any()) } returns SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.ALL,
            isLoading = false
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testInitialLoad_callsRepositoryWithDefaults() = runTest(testDispatcher) {
        val viewModel = SportingJourneyViewModel(application, repository)
        assertTrue(viewModel.uiState.value.isLoading)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(SportingHorizon.AllTime, viewModel.uiState.value.horizon)
        assertEquals(SportingSportFilter.ALL, viewModel.uiState.value.sportFilter)
        coVerify(exactly = 1) { repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL) }
    }

    @Test
    fun testSetHorizon_immediatelyKeysStateAndRefreshes() = runTest(testDispatcher) {
        coEvery { repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL) } returns SportingJourneyData(
            horizon = SportingHorizon.Year(2026),
            sportFilter = SportingSportFilter.ALL,
            isLoading = false
        )

        val viewModel = SportingJourneyViewModel(application, repository)
        advanceUntilIdle()

        viewModel.setHorizon(SportingHorizon.Year(2026))

        // UI state must immediately key to Year(2026) with isLoading = true
        assertEquals(SportingHorizon.Year(2026), viewModel.uiState.value.horizon)
        assertTrue(viewModel.uiState.value.isLoading)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(SportingHorizon.Year(2026), viewModel.uiState.value.horizon)
        coVerify(exactly = 1) { repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL) }
    }

    @Test
    fun testSetSportFilter_immediatelyKeysStateAndRefreshes() = runTest(testDispatcher) {
        coEvery { repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.RUNNING) } returns SportingJourneyData(
            horizon = SportingHorizon.AllTime,
            sportFilter = SportingSportFilter.RUNNING,
            isLoading = false
        )

        val viewModel = SportingJourneyViewModel(application, repository)
        advanceUntilIdle()

        viewModel.setSportFilter(SportingSportFilter.RUNNING)

        // UI state must immediately key to RUNNING with isLoading = true
        assertEquals(SportingSportFilter.RUNNING, viewModel.uiState.value.sportFilter)
        assertTrue(viewModel.uiState.value.isLoading)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(SportingSportFilter.RUNNING, viewModel.uiState.value.sportFilter)
        coVerify(exactly = 1) { repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.RUNNING) }
    }

    @Test
    fun testAndroidViewModelFactoryInstantiation_hasSingleArgConstructor() {
        val constructor = SportingJourneyViewModel::class.java.getConstructor(Application::class.java)
        org.junit.Assert.assertNotNull(constructor)
        val vm = constructor.newInstance(application)
        org.junit.Assert.assertNotNull(vm)
    }

    @Tst("TST-SPT-014.3")
    @Test
    fun testLoadData_failureClearsLoadingAndSupersededCancelNeverClobbersActiveLoad_tstSpt014_3() =
        runTest(testDispatcher) {
            // 1. Repository exception MUST clear isLoading back to false (no permanent loading trap)
            coEvery { repository.loadJourneyData(any(), any()) } throws IllegalStateException("Corrupt SQLite page")
            val failingVm = SportingJourneyViewModel(application, repository)
            assertTrue(failingVm.uiState.value.isLoading)
            advanceUntilIdle()
            assertFalse("Repository failure must clear isLoading to false", failingVm.uiState.value.isLoading)

            // 2. Rapid filter switch snapshots filters and superseded cancelled load never clobbers newer active load
            val firstLoadGate = CompletableDeferred<SportingJourneyData>()
            val secondLoadGate = CompletableDeferred<SportingJourneyData>()
            coEvery {
                repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
            } coAnswers { firstLoadGate.await() }
            coEvery {
                repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.ALL)
            } coAnswers { secondLoadGate.await() }

            val raceVm = SportingJourneyViewModel(application, repository)
            runCurrent()
            assertTrue("Initial load should be in progress", raceVm.uiState.value.isLoading)

            // Supersede first load before it finishes
            raceVm.setHorizon(SportingHorizon.Year(2026))
            runCurrent()
            assertEquals(SportingHorizon.Year(2026), raceVm.uiState.value.horizon)
            assertTrue(
                "Cancelled first load's finally block must NOT clobber newer active load's isLoading=true",
                raceVm.uiState.value.isLoading
            )

            // Complete second load
            secondLoadGate.complete(
                SportingJourneyData(
                    horizon = SportingHorizon.Year(2026),
                    sportFilter = SportingSportFilter.ALL,
                    isLoading = false
                )
            )
            advanceUntilIdle()
            assertFalse("Active load completion must clear isLoading", raceVm.uiState.value.isLoading)
            assertEquals(SportingHorizon.Year(2026), raceVm.uiState.value.horizon)
        }

    @Tst("TST-SPT-015.3")
    @Test
    fun testUnitPreferenceChange_reactivelyUpdatesIsImperialAndReloadsJourney_tstSpt015_3() =
        runTest(testDispatcher) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(application)
            prefs.edit().clear().commit()
            try {
                // 1. Injected reactive unit flow toggles isImperial and reloads repository
                val unitFlow = MutableStateFlow(false)
                val flowVm = SportingJourneyViewModel(
                    application = application,
                    repository = repository,
                    isImperialFlow = unitFlow
                )
                advanceUntilIdle()
                assertFalse(flowVm.isImperial.value)
                coVerify(exactly = 1) { repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL) }

                unitFlow.value = true
                advanceUntilIdle()
                assertTrue("isImperial StateFlow must update reactively", flowVm.isImperial.value)
                coVerify(exactly = 2) { repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL) }

                // 2. Real SharedPreferences SP_UNITS toggle updates ViewModel reactively and unregisters on clear
                prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name).commit()
                val prefsVm = SportingJourneyViewModel(application, repository)
                advanceUntilIdle()
                assertFalse(prefsVm.isImperial.value)

                prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.IMPERIAL.name).commit()
                advanceUntilIdle()
                assertTrue("SP_UNITS=IMPERIAL must reactively update ViewModel.isImperial", prefsVm.isImperial.value)

                prefs.edit().putString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name).commit()
                advanceUntilIdle()
                assertFalse("SP_UNITS=METRIC must reactively revert ViewModel.isImperial", prefsVm.isImperial.value)

                // Plain mocked Application must degrade safely without crashing (§5.5)
                val mockedApp = mockk<Application>(relaxed = true)
                val safeVm = SportingJourneyViewModel(mockedApp, repository)
                advanceUntilIdle()
                assertFalse(safeVm.isImperial.value)
            } finally {
                prefs.edit().clear().commit()
            }
        }
}
