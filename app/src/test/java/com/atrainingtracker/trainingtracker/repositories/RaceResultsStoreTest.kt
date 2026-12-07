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

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.migration.DatabaseConnectionManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric & MockK verification for [RaceResultsStore.upsertRaceResult] in-place standalone-to-
 * workout linking, `workout_id` collision orphan cleanup, defensive `-1L` SQLite exception handling,
 * and `CancellationException` propagation (`REQ-STB-043.2`, `TST-STB-043.2`, `ATT-10143`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RaceResultsStoreTest {

    private lateinit var app: Application
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var store: RaceResultsStore

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        resetDb()
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(app)
        store = RaceResultsStore { summariesManager }
    }

    @After
    fun tearDown() {
        unmockkAll()
        resetDb()
    }

    private fun resetDb() {
        DatabaseConnectionManager.quiesceAllDatabases(app, closeConnections = true)
        app.deleteDatabase("WorkoutSummaries.db")
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-STB-043.2")
    fun upsertRaceResult_linkingExistingStandaloneToWorkout_updatesInPlaceWithoutDuplicate() {
        val standalone = RaceResult(
            id = -1L,
            workoutId = null,
            bSport = BSportType.RUN.name,
            raceDate = "2026-05-10 09:00:00",
            eventName = "City 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_400_000L
        )
        val standaloneId = store.upsertRaceResult(standalone)
        assertTrue(standaloneId > 0L)
        assertEquals(1, store.getAllRaceResults().size)

        // Link existing standalone row (id > 0L) to workoutId = 42L
        val linkedId = store.upsertRaceResult(
            standalone.copy(id = standaloneId, workoutId = 42L, eventName = "City 10K Linked")
        )
        assertEquals("Linking standalone row must preserve original _id", standaloneId, linkedId)

        val all = store.getAllRaceResults()
        assertEquals("Zero duplicate or orphan rows may remain", 1, all.size)
        assertEquals(42L, all.single().workoutId)
        assertEquals("City 10K Linked", all.single().eventName)

        val byWorkout = store.getRaceResultForWorkout(42L)
        assertNotNull(byWorkout)
        assertEquals(standaloneId, byWorkout!!.id)
    }

    @Test
    @Tst("TST-STB-043.2")
    fun upsertRaceResult_linkingStandaloneOntoWorkoutWithExistingRow_updatesExistingAndDeletesOrphan() {
        val existingLinkedId = store.upsertRaceResult(
            RaceResult(
                id = -1L,
                workoutId = 77L,
                bSport = BSportType.RUN.name,
                raceDate = "2026-06-01 08:00:00",
                eventName = "Existing Linked",
                distanceCategory = RaceDistanceCategory.CAT_5K,
                officialDistanceM = 5_000.0,
                officialTimeMs = 1_200_000L
            )
        )
        val standaloneId = store.upsertRaceResult(
            RaceResult(
                id = -1L,
                workoutId = null,
                bSport = BSportType.RUN.name,
                raceDate = "2026-06-01 08:00:00",
                eventName = "Standalone Duplicate",
                distanceCategory = RaceDistanceCategory.CAT_5K,
                officialDistanceM = 5_000.0,
                officialTimeMs = 1_180_000L
            )
        )
        assertEquals(2, store.getAllRaceResults().size)

        val resultId = store.upsertRaceResult(
            RaceResult(
                id = standaloneId,
                workoutId = 77L,
                bSport = BSportType.RUN.name,
                raceDate = "2026-06-01 08:00:00",
                eventName = "Merged Official Result",
                distanceCategory = RaceDistanceCategory.CAT_5K,
                officialDistanceM = 5_000.0,
                officialTimeMs = 1_180_000L
            )
        )

        assertEquals(existingLinkedId, resultId)
        val all = store.getAllRaceResults()
        assertEquals("Superseded standalone row must be atomically removed", 1, all.size)
        assertEquals(existingLinkedId, all.single().id)
        assertEquals(77L, all.single().workoutId)
        assertEquals("Merged Official Result", all.single().eventName)
    }

    @Test
    @Tst("TST-STB-043.2")
    fun upsertRaceResult_catchesSqliteExceptionReturningMinusOne_andPropagatesCancellation() {
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        every { mockDb.isOpen } returns true
        every { mockDb.beginTransaction() } throws SQLiteException("disk I/O error")
        val mockManager = mockk<WorkoutSummariesDatabaseManager>()
        every { mockManager.database } returns mockDb

        val failingStore = RaceResultsStore { mockManager }
        val res = failingStore.upsertRaceResult(
            RaceResult(id = -1L, workoutId = 10L, eventName = "Failing Save")
        )
        assertEquals(-1L, res)

        every { mockDb.beginTransaction() } throws CancellationException("cancelled")
        var cancelled = false
        try {
            failingStore.upsertRaceResult(
                RaceResult(id = -1L, workoutId = 10L, eventName = "Cancelled Save")
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException must propagate unswallowed", cancelled)
    }
}
