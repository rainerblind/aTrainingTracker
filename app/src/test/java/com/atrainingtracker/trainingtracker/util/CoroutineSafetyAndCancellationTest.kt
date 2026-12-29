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

package com.atrainingtracker.trainingtracker.util

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.trainingtracker.climbs.WorkoutClimbIngestionCoordinator
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Verifies shared [CoroutineSafety] helpers, structured `CancellationException` propagation in
 * [WorkoutRepository] & [WorkoutClimbIngestionCoordinator], and receiver teardown on
 * [WorkoutRepository.resetForTesting] (`REQ-STB-038.4`, `TST-STB-038.4`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CoroutineSafetyAndCancellationTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        WorkoutRrRepository.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-STB-038.4")
    fun testCoroutineSafetyHelpers_rethrowCancellationAndCaptureNonCancellation() {
        try {
            runCatchingCancellable { throw CancellationException("abort") }
            fail("runCatchingCancellable must rethrow CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("abort", ce.message)
        }

        val failed = runCatchingCancellable { throw IllegalArgumentException("bad input") }
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull() is IllegalArgumentException)

        try {
            CancellationException("stop").rethrowIfCancellation()
            fail("rethrowIfCancellation must rethrow CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("stop", ce.message)
        }

        // Non-cancellation exception must NOT be rethrown by rethrowIfCancellation
        IllegalStateException("normal").rethrowIfCancellation()
    }

    @Test
    @Tst("TST-STB-038.4")
    fun testWorkoutRepositorySuspendMethods_propagateCancellationException() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val mockApp = mockk<Application>(relaxed = true)
        every { mockApp.applicationContext } returns mockApp

        val mockRrRepo = mockk<WorkoutRrRepository>(relaxed = true)
        coEvery { mockRrRepo.getIntervalsForWorkout(any()) } throws CancellationException("rr-cancelled")
        WorkoutRrRepository.resetForTesting(mockRrRepo)

        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        every { mockSummaries.getBaseFileName(any()) } throws CancellationException("lap-cancelled")
        WorkoutSummariesDatabaseManager.setInstanceForTesting(mockSummaries)

        val repo = WorkoutRepository(mockApp, ioDispatcher = dispatcher, defaultDispatcher = dispatcher)

        try {
            repo.isWorkoutHrvSmoothed(101L)
            fail("isWorkoutHrvSmoothed must propagate CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("rr-cancelled", ce.message)
        }

        try {
            repo.splitLapAtSample(101L, 5)
            fail("splitLapAtSample must propagate CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("lap-cancelled", ce.message)
        }

        try {
            repo.moveLapBoundary(101L, 1L, 10)
            fail("moveLapBoundary must propagate CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("lap-cancelled", ce.message)
        }

        try {
            repo.deleteLap(101L, 1L)
            fail("deleteLap must propagate CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("lap-cancelled", ce.message)
        }
    }

    @Test
    @Tst("TST-STB-038.4")
    fun testWorkoutRepositoryClimbDelegates_delegateToCoordinatorAndPropagateCancellation() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val mockApp = mockk<Application>(relaxed = true)
        every { mockApp.applicationContext } returns mockApp

        mockkObject(WorkoutClimbIngestionCoordinator)
        coEvery {
            WorkoutClimbIngestionCoordinator.cleanupCorruptedWorkoutClimbs(any(), any(), any())
        } throws CancellationException("cleanup-cancelled")
        coEvery {
            WorkoutClimbIngestionCoordinator.deduplicateHistoricalClimbs(any(), any(), any())
        } returns 3

        val repo = WorkoutRepository(mockApp, ioDispatcher = dispatcher, defaultDispatcher = dispatcher)

        try {
            repo.cleanupCorruptedWorkoutClimbs()
            fail("cleanupCorruptedWorkoutClimbs must propagate CancellationException")
        } catch (ce: CancellationException) {
            assertEquals("cleanup-cancelled", ce.message)
        }

        assertEquals(3, repo.deduplicateHistoricalClimbs())
    }

    @Test
    @Tst("TST-STB-038.4")
    fun testWorkoutRepositoryResetForTesting_unregistersBothReceiversCleanly() {
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.applicationContext } returns mockCtx
        val mockLbm = mockk<LocalBroadcastManager>(relaxed = true)
        mockkStatic(LocalBroadcastManager::class)
        every { LocalBroadcastManager.getInstance(any()) } returns mockLbm

        val repo = WorkoutRepository.getInstance(mockCtx)
        assertNotNull(repo)

        WorkoutRepository.resetForTesting(null)

        verify(atLeast = 1) { mockLbm.unregisterReceiver(any()) }
        verify(atLeast = 1) { mockCtx.unregisterReceiver(any()) }
    }
}
