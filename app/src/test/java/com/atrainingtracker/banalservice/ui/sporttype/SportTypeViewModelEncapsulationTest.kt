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

package com.atrainingtracker.banalservice.ui.sporttype

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeRow
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies [SportTypeViewModel] & [SportTypesRepository] off-Main IO dispatch and guarded
 * `deleteSportType` invariant (`REQ-SET-147.1`, `REQ-SET-147.5`, `TST-SET-147.1`, `ATT-10115`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportTypeViewModelEncapsulationTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockSportDb: SportTypeDatabaseManager
    private lateinit var mockEquipmentDb: EquipmentDbHelper
    private lateinit var mockLinksDb: SportTypeEquipmentLinkManager
    private lateinit var mockWorkoutRepo: WorkoutRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockApplication = mockk(relaxed = true)
        every { mockApplication.applicationContext } returns mockApplication
        mockSportDb = mockk(relaxed = true)
        mockEquipmentDb = mockk(relaxed = true)
        mockLinksDb = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow<WorkoutMutationEvent>()

        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportDb

        mockkObject(SportTypeEquipmentLinkManager.Companion)
        every { SportTypeEquipmentLinkManager.getInstance(any()) } returns mockLinksDb

        EquipmentDbHelper.resetForTesting(mockEquipmentDb)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        SportTypesRepository.resetForTesting(null)

        every { mockSportDb.allSportTypeRecords } returns listOf(
            SportTypeRow(1L, "Run", BSportType.RUN, 2.0, 4.0, "Run", "Running", "run", "", false),
            SportTypeRow(10L, "Custom Gravel", BSportType.BIKE, 5.0, 9.0, "GravelRide", "Biking", "gravel", "", false)
        )
        every { SportTypeDatabaseManager.canDelete(1L) } returns false
        every { SportTypeDatabaseManager.canDelete(10L) } returns true
        val activeBike = EquipmentDbHelper.EquipmentData(
            55L, "Road Bike", BSportType.BIKE, 3, "RoadBike", "b1", false
        )
        every { mockEquipmentDb.getEquipmentItems(BSportType.BIKE, true) } returns listOf(activeBike)
        every { mockWorkoutRepo.getSportTypeStatsForPeriod(any(), any(), any()) } returns
            WorkoutStatsSummary(10000.0, 3600L, 120, "2026-01-01 10:00:00", "2026-02-01 10:00:00", 5)
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testDeleteSportType_preservesEquipmentLinksWhenCanDeleteIsFalse() = runTest(testDispatcher) {
        val repo = SportTypesRepository.getInstance(mockApplication)
        val viewModel = SportTypeViewModel(mockApplication, mockWorkoutRepo, emptyFlow(), repo, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        // System sport type (canDelete == false) must NOT delete equipment links or row
        assertFalse(repo.deleteSportTypeIfAllowed(1L))
        verify(exactly = 0) { mockLinksDb.updateLinksForSportType(1L, any()) }
        verify(exactly = 0) { mockSportDb.delete(1L) }

        // User-deletable sport type (canDelete == true) deletes row and clears links cleanly
        viewModel.deleteSportType(10L)
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { mockSportDb.delete(10L) }
        verify(exactly = 1) { mockLinksDb.updateLinksForSportType(10L, emptyList()) }
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testAvailableEquipmentAndDetailedStats_dispatchOnIoDispatcher() = runTest(testDispatcher) {
        val repo = SportTypesRepository.getInstance(mockApplication)
        val viewModel = SportTypeViewModel(mockApplication, mockWorkoutRepo, emptyFlow(), repo, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()

        val equipDeferred = async { viewModel.availableEquipment(BSportType.BIKE) }
        val statsDeferred = async { viewModel.getDetailedStats("Custom Gravel", 10L, "2026-01-01") }

        // Deferred on StandardTestDispatcher: zero DB reads before scheduler advances
        verify(exactly = 0) { mockEquipmentDb.getEquipmentItems(BSportType.BIKE, true) }
        verify(exactly = 0) { mockWorkoutRepo.getSportTypeStatsForPeriod(any(), any(), any()) }

        testDispatcher.scheduler.advanceUntilIdle()

        val equip = equipDeferred.await()
        val stats = statsDeferred.await()
        assertEquals(1, equip.size)
        assertEquals(55L, equip[0].id)
        assertEquals("Road Bike", equip[0].name)
        assertTrue(stats.isNotEmpty())
        verify(atLeast = 1) { mockWorkoutRepo.getSportTypeStatsForPeriod(10L, any(), any()) }
    }
}
