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
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.domain.pauses.PauseDetectionSample
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * Tests for [WorkoutPauseRepository] verifying explicit-over-retroactive precedence,
 * historical/imported sample-gap fallback, and strict repository encapsulation (`TST-WKO-042.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutPauseRepositoryTest {

    private lateinit var context: Context
    private lateinit var store: WorkoutPauseStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        store = WorkoutPauseStore { WorkoutSummariesDatabaseManager.getInstance(context) }
    }

    @After
    fun tearDown() {
        WorkoutPauseRepository.setInstanceForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
    }

    @Test
    fun testGetPausesForWorkout_prefersExplicitPersistedPausesOverSamples_TST_WKO_042_3() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val pauseId = store.insertOpenPause(5L, WorkoutPauseType.AUTO, 10_000L, 48.77, 9.18, 420.0)
        store.closePause(pauseId, 10_000L, 55_000L)

        var sampleLoaderCalled = false
        val repo = WorkoutPauseRepository(
            store = store,
            sampleLoader = {
                sampleLoaderCalled = true
                emptyList()
            },
            ioDispatcher = dispatcher
        )

        val result = repo.getPausesForWorkout(5L)

        assertFalse("Sample loader must be skipped when explicit pauses exist", sampleLoaderCalled)
        assertEquals(WorkoutPauseSource.EXPLICIT, result.source)
        assertEquals(1, result.pauses.size)
        assertEquals(WorkoutPauseType.AUTO, result.pauses[0].pauseType)
        assertEquals(45L, result.pauses[0].durationSec)
    }

    @Test
    fun testGetPausesForWorkout_fallsBackToRetroactiveSamplesWhenNoExplicitRows_TST_WKO_042_3() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val baseMs = 1_700_000_000_000L
        val repo = WorkoutPauseRepository(
            store = store,
            sampleLoader = {
                listOf(
                    PauseDetectionSample(baseMs, 0L, 0L, 48.77, 9.18, 100.0),
                    PauseDetectionSample(baseMs + 31_000L, 31L, 1L, 48.771, 9.181, 105.0)
                )
            },
            ioDispatcher = dispatcher
        )

        val result = repo.getPausesForWorkout(99L)

        assertEquals(WorkoutPauseSource.RETROACTIVE_SAMPLES, result.source)
        assertEquals(1, result.pauses.size)
        assertEquals(WorkoutPauseType.UNKNOWN, result.pauses[0].pauseType)
        assertEquals(30L, result.pauses[0].durationSec)
        assertEquals(1, result.mappablePauses.size)
    }

    @Test
    fun testRepositoryEncapsulation_noPublicDatabaseManagerOrCursorGetters_TST_WKO_042_3() {
        val publicMethods = WorkoutPauseRepository::class.java.methods
        for (method in publicMethods) {
            assertFalse(
                "Repository must not expose SQLiteDatabase: ${method.name}",
                SQLiteDatabase::class.java.isAssignableFrom(method.returnType)
            )
            assertFalse(
                "Repository must not expose Cursor: ${method.name}",
                Cursor::class.java.isAssignableFrom(method.returnType)
            )
            assertFalse(
                "Repository must not expose *DatabaseManager: ${method.name}",
                method.returnType.simpleName.endsWith("DatabaseManager")
            )
        }
        assertTrue(publicMethods.any { it.name == "getPausesForWorkout" })
    }
}
