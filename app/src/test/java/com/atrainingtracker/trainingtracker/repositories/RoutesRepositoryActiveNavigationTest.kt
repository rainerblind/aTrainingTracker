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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying active navigation state tracking in RoutesRepository (REQ-MAP-023 / TST-MAP-025 / ATT-1841).
 */
// Linked test specs: TST-MAP-033
class RoutesRepositoryActiveNavigationTest {

    private lateinit var mockContext: Context
    private lateinit var mockRoutesDb: RoutesDatabaseManager
    private lateinit var mockClimbsDb: ClimbsDatabaseManager
    private lateinit var mockKnownLocationsRepo: KnownLocationsRepository
    private lateinit var repository: RoutesRepository

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockRoutesDb = mockk(relaxed = true)
        every { mockRoutesDb.getAllRoutes() } returns emptyList()
        every { mockRoutesDb.deleteRoute(any()) } returns 1
        mockClimbsDb = mockk(relaxed = true)
        coEvery { mockClimbsDb.deleteClimbsForRoute(any()) } returns 1
        mockKnownLocationsRepo = mockk(relaxed = true)
        coEvery { mockKnownLocationsRepo.reconcileHitCounts() } returns 0
        KnownLocationsRepository.resetForTesting(mockKnownLocationsRepo)
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        repository = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined) {
            mockKnownLocationsRepo
        }
    }

    @Test
    fun testActiveNavigatedRouteId_defaultsToNull() {
        assertNull(repository.activeNavigatedRouteId.value)
    }

    @Test
    fun testSetActiveNavigatedRoute_updatesStateFlow() {
        repository.setActiveNavigatedRoute(42L)
        assertEquals(42L, repository.activeNavigatedRouteId.value)

        repository.setActiveNavigatedRoute(100L)
        assertEquals(100L, repository.activeNavigatedRouteId.value)

        repository.setActiveNavigatedRoute(null)
        assertNull(repository.activeNavigatedRouteId.value)
    }

    @Test
    fun testIsRouteAutoSelected_defaultsToFalse() {
        assertEquals(false, repository.isRouteAutoSelected.value)
    }

    @Test
    fun testSetActiveNavigatedRoute_withAutoSelectedTrue_updatesProvenance() {
        repository.setActiveNavigatedRoute(42L, isAutoSelected = true)
        assertEquals(42L, repository.activeNavigatedRouteId.value)
        assertEquals(true, repository.isRouteAutoSelected.value)

        // Manual selection overrides to false
        repository.setActiveNavigatedRoute(100L, isAutoSelected = false)
        assertEquals(100L, repository.activeNavigatedRouteId.value)
        assertEquals(false, repository.isRouteAutoSelected.value)

        // Clearing route resets provenance to false
        repository.setActiveNavigatedRoute(42L, isAutoSelected = true)
        assertEquals(true, repository.isRouteAutoSelected.value)
        repository.setActiveNavigatedRoute(null)
        assertNull(repository.activeNavigatedRouteId.value)
        assertEquals(false, repository.isRouteAutoSelected.value)
    }

    @Test
    @Tst("TST-STB-044.3")
    fun testDeleteRoute_clearsActiveNavigatedRouteAndDeletesClimbs_preservingOtherActiveRoute() = runBlocking {
        repository.setActiveNavigatedRoute(42L, isAutoSelected = true)
        repository.deleteRoute(99L)
        assertEquals(42L, repository.activeNavigatedRouteId.value)
        assertEquals(true, repository.isRouteAutoSelected.value)
        coVerify(exactly = 1) { mockClimbsDb.deleteClimbsForRoute(99L) }

        // Even if climb deletion throws, active navigation still clears cleanly
        coEvery { mockClimbsDb.deleteClimbsForRoute(42L) } throws IllegalStateException("climbs db error")
        repository.deleteRoute(42L)
        assertNull(repository.activeNavigatedRouteId.value)
        assertEquals(false, repository.isRouteAutoSelected.value)
        coVerify(exactly = 1) { mockClimbsDb.deleteClimbsForRoute(42L) }
        coVerify(exactly = 2) { mockKnownLocationsRepo.reconcileHitCounts() }
    }

    @After
    fun tearDown() {
        KnownLocationsRepository.resetForTesting(null)
        repository.cancelScope()
        TuningPreferencesDataStore.setInstanceForTesting(null)
        unmockkAll()
    }
}
