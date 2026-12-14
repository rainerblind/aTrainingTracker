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
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * JVM unit tests verifying [WorkoutDeletionCoordinator] truthful primary failure gating,
 * per-store secondary cleanup isolation, legacy non-blank filename cleanup, and
 * `CancellationException` / `Error` propagation (`REQ-STB-043.3`, `TST-STB-043.3`, `ATT-10143`).
 */
class WorkoutDeletionCoordinatorTest {

    private lateinit var mockContext: Context
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var samplesManager: WorkoutSamplesDatabaseManager
    private lateinit var lapsManager: LapsDatabaseManager
    private lateinit var stravaDb: StravaUploadDbHelper
    private lateinit var mockKnownLocationsRepo: KnownLocationsRepository
    private val evictedIds = mutableListOf<Long>()
    private val removedBatches = mutableListOf<Set<Long>>()
    private val emittedEvents = mutableListOf<WorkoutMutationEvent>()

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockContext = mockk(relaxed = true)
        summariesManager = mockk(relaxed = true)
        samplesManager = mockk(relaxed = true)
        lapsManager = mockk(relaxed = true)
        stravaDb = mockk(relaxed = true)
        mockKnownLocationsRepo = mockk(relaxed = true)
        coEvery { mockKnownLocationsRepo.reconcileHitCounts() } returns 0
        evictedIds.clear()
        removedBatches.clear()
        emittedEvents.clear()
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun buildCoordinator(): WorkoutDeletionCoordinator = WorkoutDeletionCoordinator(
        application = mockContext,
        summariesManagerProvider = { summariesManager },
        samplesManagerProvider = { samplesManager },
        lapsDatabaseManagerProvider = { lapsManager },
        stravaUploadDbHelperProvider = { stravaDb },
        resolvePreDeleteWorkout = { null },
        onEvictCaches = { evictedIds.add(it) },
        onRemoveFromAllWorkouts = { removedBatches.add(it) },
        onEmitMutationEvent = { emittedEvents.add(it) },
        knownLocationsRepoProvider = { mockKnownLocationsRepo }
    )

    @Test
    @Tst("TST-STB-043.3")
    fun deleteWorkoutCascade_primaryFailureFalseOrThrow_returnsFalseWithoutStrippingSecondaryStores() {
        val coord = buildCoordinator()
        every { summariesManager.getBaseFileName(10L) } returns "2026-12-07_100000"
        every { summariesManager.deleteWorkout(10L) } returns false

        assertFalse(coord.deleteWorkoutCascade(10L))
        verify(exactly = 0) { lapsManager.deleteWorkout(any()) }
        verify(exactly = 0) { samplesManager.deleteWorkout(any()) }
        verify(exactly = 0) { stravaDb.deleteWorkout(any()) }
        assertTrue(removedBatches.isEmpty())
        assertTrue(emittedEvents.isEmpty())
        assertEquals(listOf(10L, 10L), evictedIds)

        every { summariesManager.deleteWorkout(11L) } throws SQLiteException("db locked")
        assertFalse(coord.deleteWorkoutCascade(11L))
        assertTrue(removedBatches.isEmpty())
        assertTrue(emittedEvents.isEmpty())
    }

    @Test
    @Tst("TST-STB-043.3")
    fun deleteWorkoutCascade_secondaryLapsAndSamplesThrow_stillCleansDownstreamAndEmitsEvent() {
        val coord = buildCoordinator()
        every { summariesManager.getBaseFileName(20L) } returns "2026-12-07_110000"
        every { summariesManager.deleteWorkout(20L) } returns true
        every { lapsManager.deleteWorkout(20L) } throws SQLiteException("laps corrupt")
        every { samplesManager.deleteWorkout("2026-12-07_110000") } throws SQLiteException("samples locked")
        every { stravaDb.deleteWorkout("2026-12-07_110000") } returns 1

        assertTrue(coord.deleteWorkoutCascade(20L))
        verify(exactly = 1) { stravaDb.deleteWorkout("2026-12-07_110000") }
        assertEquals(listOf(setOf(20L)), removedBatches)
        assertEquals(1, emittedEvents.size)
        assertTrue(emittedEvents.single() is WorkoutMutationEvent.Deleted)
    }

    @Test
    @Tst("TST-STB-043.3")
    fun deleteWorkoutCascade_legacyFileBaseNameStillAttemptsSampleAndStravaCleanup() {
        val coord = buildCoordinator()
        every { summariesManager.getBaseFileName(30L) } returns "null"
        every { summariesManager.deleteWorkout(30L) } returns true
        every { lapsManager.deleteWorkout(30L) } just runs
        every { samplesManager.deleteWorkout("null") } throws IllegalArgumentException("invalid table")
        every { stravaDb.deleteWorkout("null") } returns 1

        assertTrue(coord.deleteWorkoutCascade(30L))
        verify(exactly = 1) { samplesManager.deleteWorkout("null") }
        verify(exactly = 1) { stravaDb.deleteWorkout("null") }
        assertEquals(listOf(setOf(30L)), removedBatches)
    }

    @Test
    @Tst("TST-STB-043.3")
    fun deleteOldWorkoutsCascade_partialAndTotalPrimaryFailure_honorsDeletedIdsGuard() {
        val coord = buildCoordinator()
        every { summariesManager.getOldWorkouts(30) } returns listOf(1L, 2L)
        every { summariesManager.deleteWorkout(1L) } returns false
        every { summariesManager.deleteWorkout(2L) } returns false

        assertFalse(coord.deleteOldWorkoutsCascade(30))
        assertTrue("onRemoveFromAllWorkouts must not be called with emptySet()", removedBatches.isEmpty())
        assertTrue(emittedEvents.isEmpty())

        every { summariesManager.deleteWorkout(1L) } returns true
        every { summariesManager.deleteWorkout(2L) } returns false
        assertFalse(coord.deleteOldWorkoutsCascade(30))
        assertEquals(listOf(setOf(1L)), removedBatches)
        val bulk = emittedEvents.single() as WorkoutMutationEvent.BulkDeleted
        assertEquals(listOf(1L), bulk.workoutIds)
    }

    @Test
    @Tst("TST-STB-043.3")
    fun deleteWorkoutCascade_propagatesCancellationExceptionAndJvmError() {
        val coord = buildCoordinator()
        every { summariesManager.deleteWorkout(40L) } throws CancellationException("cancelled")
        var cancelled = false
        try {
            coord.deleteWorkoutCascade(40L)
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)

        every { summariesManager.deleteWorkout(41L) } returns true
        every { lapsManager.deleteWorkout(41L) } throws AssertionError("fatal jvm error")
        var errorPropagated = false
        try {
            coord.deleteWorkoutCascade(41L)
        } catch (_: AssertionError) {
            errorPropagated = true
        }
        assertTrue("JVM Error must never be swallowed", errorPropagated)
    }

    @Test
    fun deleteWorkoutAndOldWorkouts_triggerKnownLocationsReconciliationOnlyOnSuccess() {
        val coord = buildCoordinator()
        every { summariesManager.deleteWorkout(50L) } returns false
        assertFalse(coord.deleteWorkoutCascade(50L))
        coVerify(exactly = 0) { mockKnownLocationsRepo.reconcileHitCounts() }

        every { summariesManager.deleteWorkout(51L) } returns true
        assertTrue(coord.deleteWorkoutCascade(51L))
        coVerify(exactly = 1) { mockKnownLocationsRepo.reconcileHitCounts() }

        every { summariesManager.getOldWorkouts(30) } returns listOf(52L)
        every { summariesManager.deleteWorkout(52L) } returns true
        assertTrue(coord.deleteOldWorkoutsCascade(30))
        coVerify(exactly = 2) { mockKnownLocationsRepo.reconcileHitCounts() }

        coord.reconcileExternalDelete(53L, null)
        coVerify(exactly = 3) { mockKnownLocationsRepo.reconcileHitCounts() }
    }
}
