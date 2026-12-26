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

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real Robolectric SQLite verification for transactional batched Select-All selection
 * in [RoutesDatabaseManager.setRoutesSelected] and [RoutesRepository.setRoutesSelected]
 * (`REQ-MAP-088.4`, `TST-MAP-088.4`, `ATT-10273`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RoutesDatabaseManagerBatchSelectionTest {

    private lateinit var app: Application
    private lateinit var dbManager: RoutesDatabaseManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        RoutesDatabaseManager.resetForTesting(null)
        dbManager = RoutesDatabaseManager.getInstance(app)
    }

    @After
    fun tearDown() {
        RoutesDatabaseManager.resetForTesting(null)
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testSetRoutesSelected_updatesChunkedBatchInSingleTransaction_tstMap088_4() {
        val insertedIds = mutableListOf<Long>()
        val points = listOf(PathPoint(0.0, LatLng(48.1, 11.5), 500.0))
        // Insert 505 routes to verify >500 chunk boundary stays below SQLite's 999 bind-arg limit
        val db = dbManager.getDatabase()
        db.beginTransaction()
        try {
            for (i in 1..505) {
                val id = dbManager.insertRoute(
                    RouteSummary(
                        id = 0L,
                        externalId = "batch_$i",
                        name = "Route $i",
                        description = "",
                        isSelected = false,
                        distance = 1000.0,
                        elevationGain = 10.0,
                        bSportType = BSportType.BIKE,
                        source = RouteSource.LOCAL_GPX
                    ),
                    points
                )
                insertedIds += id
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Empty list returns 0 cleanly
        assertEquals(0, dbManager.setRoutesSelected(emptyList(), true))

        // Select all 505 routes (with duplicate IDs deduplicated) in one transaction
        val updatedSelected = dbManager.setRoutesSelected(insertedIds + insertedIds.first(), true)
        assertEquals(505, updatedSelected)
        val afterSelect = dbManager.getAllRouteSummaries()
        assertEquals(505, afterSelect.size)
        assertTrue(afterSelect.all { it.isSelected })

        // Deselect all 505 routes in one transaction
        val updatedDeselected = dbManager.setRoutesSelected(insertedIds, false)
        assertEquals(505, updatedDeselected)
        assertTrue(dbManager.getAllRouteSummaries().none { it.isSelected })
    }

    @Tst("TST-MAP-088.4")
    @Test
    fun testRoutesRepositorySetRoutesSelected_executesOneDbCallAndOneRefresh_tstMap088_4() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mockRoutesDb = mockk<RoutesDatabaseManager>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        every { mockRoutesDb.getAllRoutes() } returns emptyList()
        every { mockRoutesDb.setRoutesSelected(any(), any()) } returns 3

        val repo = RoutesRepository(
            context = app,
            routesDb = mockRoutesDb,
            climbsDb = mockClimbsDb,
            ioDispatcher = dispatcher,
            knownLocationsRepoProvider = { null }
        )
        advanceUntilIdle()
        val beforeAllRoutesCalls = 1 // init calls getAllRoutes once

        repo.setRoutesSelected(listOf(1L, 2L, 3L), true)
        advanceUntilIdle()

        verify(exactly = 1) { mockRoutesDb.setRoutesSelected(listOf(1L, 2L, 3L), true) }
        verify(exactly = 0) { mockRoutesDb.setRouteSelected(any(), any()) }
        verify(exactly = beforeAllRoutesCalls + 1) { mockRoutesDb.getAllRoutes() }

        // Empty collection is a no-op
        repo.setRoutesSelected(emptyList(), false)
        advanceUntilIdle()
        verify(exactly = 1) { mockRoutesDb.setRoutesSelected(any(), any()) }
        repo.cancelScope()
    }
}
