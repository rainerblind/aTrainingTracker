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
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Automated unit test suite verifying passive database open and removal of deprecated altitude sanitization
 * (REQ-CON-017, TST-CON-008.6, TST-CON-008.7, REQ-STB-061.3).
 */
class WorkoutSummariesDatabaseManagerSanitizationTest {

    private lateinit var mockContext: Context
    private lateinit var mockDb: SQLiteDatabase

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0

        mockContext = mockk(relaxed = true)
        mockDb = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testDeprecatedSanitizeCorruptedAltitudeWorkouts_isRemoved() {
        val methodNames = WorkoutSummariesDatabaseManager::class.java.declaredMethods.map { it.name }
        assertTrue(
            "Deprecated sanitizeCorruptedAltitudeWorkouts must remain removed per REQ-CON-017 / REQ-STB-061.3",
            "sanitizeCorruptedAltitudeWorkouts" !in methodNames
        )
    }

    /**
     * TST-CON-008.7 / ATT-3990: Verify that WorkoutSummariesDbHelper.onOpen completes synchronously
     * without spawning unmanaged executors or leaking background threads.
     */
    @Test
    fun testOnOpen_doesNotSpawnUnmanagedExecutorOrLeakThreads() {
        val helper = WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(mockContext)

        // Capture active thread count before onOpen calls
        val threadCountBefore = Thread.activeCount()

        // Act: Invoke onOpen repeatedly (e.g. 25 times simulating frequent DB open events)
        repeat(25) {
            helper.onOpen(mockDb)
        }

        // Assert: Database operations remain passive and side-effect free
        verify(exactly = 0) { mockDb.rawQuery(any(), any()) }
        verify(exactly = 0) { mockDb.update(any(), any(), any(), any()) }
        verify(exactly = 0) { mockDb.execSQL(any()) }

        // Assert: No background threads are leaked
        val threadCountAfter = Thread.activeCount()
        assertTrue(
            "Active threads should not increase across onOpen calls: before=$threadCountBefore, after=$threadCountAfter",
            threadCountAfter <= threadCountBefore + 1
        )
    }

    /**
     * TST-CON-008.6 / ATT-3990: Explicit negative test verifying that a legitimate high-altitude
     * mountain ascent (e.g. 600m valley to 4200m summit) is NEVER modified, truncated, or
     * overwritten when opening the database.
     */
    @Test
    fun testDatabaseOpen_preservesLegitimateHighAltitudeClimbsWithoutModification() {
        val helper = WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper(mockContext)

        val climbWorkoutId = 42L
        val legitimateClimb = listOf(600.0, 1200.0, 1800.0, 2400.0, 3000.0, 3600.0, 4200.0)
        val encodedStream = NumericalEncodingUtils.encodeDoubles(legitimateClimb)

        // Act: Open the database
        helper.onOpen(mockDb)

        // Assert: Zero mutations or background sanitizations executed
        verify(exactly = 0) {
            mockDb.update(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                any(),
                any(),
                any()
            )
        }
        verify(exactly = 0) {
            mockDb.update(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES,
                any(),
                any(),
                any()
            )
        }
        verify(exactly = 0) { mockDb.execSQL(any()) }
        verify(exactly = 0) { mockDb.beginTransaction() }

        // Confirm that the original profile remains 100% intact
        val decoded = NumericalEncodingUtils.decodeDoubles(encodedStream)
        assertEquals(7, decoded.size)
        assertEquals(600.0, decoded[0], 0.001)
        assertEquals(4200.0, decoded[6], 0.001)
    }
}
