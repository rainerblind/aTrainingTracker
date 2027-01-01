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

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import com.atrainingtracker.trainingtracker.database.RaceResultsSchema
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM behavioral unit tests for [RaceResultsStore] covering read/mapping paths,
 * triathlon split hydration, delete guards, closed-DB guards, and SQLite exception safety
 * without Robolectric startup overhead (`REQ-ARC-014.2`, `TST-ARC-014.2`).
 */
class RaceResultsStoreJvmTest {

    private lateinit var mockDb: SQLiteDatabase
    private lateinit var mockSummariesMgr: WorkoutSummariesDatabaseManager
    private lateinit var store: RaceResultsStore

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockDb = mockk(relaxed = true)
        every { mockDb.isOpen } returns true
        mockSummariesMgr = mockk(relaxed = true)
        every { mockSummariesMgr.database } returns mockDb
        store = RaceResultsStore { mockSummariesMgr }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun cursorWithColumns(values: Map<String, Any?>): Cursor {
        val cursor = mockk<Cursor>(relaxed = true)
        val cols = values.keys.toList()
        every { cursor.getColumnIndex(any()) } answers {
            cols.indexOf(firstArg<String>())
        }
        every { cursor.isNull(any()) } answers {
            val idx = firstArg<Int>()
            idx < 0 || values[cols[idx]] == null
        }
        every { cursor.getLong(any()) } answers { (values[cols[firstArg()]] as Number).toLong() }
        every { cursor.getInt(any()) } answers { (values[cols[firstArg()]] as Number).toInt() }
        every { cursor.getDouble(any()) } answers { (values[cols[firstArg()]] as Number).toDouble() }
        every { cursor.getString(any()) } answers { values[cols[firstArg()]] as String }
        return cursor
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun getRaceResultForWorkout_mapsSplitsAndGuardsClosedOrThrowingDb() {
        val row = mapOf(
            RaceResultsSchema.C_ID to 12L,
            RaceResultsSchema.WORKOUT_ID to 88L,
            RaceResultsSchema.B_SPORT to "TRIATHLON",
            RaceResultsSchema.SPORT_ID to 5L,
            RaceResultsSchema.RACE_DATE to "2026-08-01 07:00:00",
            RaceResultsSchema.EVENT_NAME to "Roth Challenge",
            RaceResultsSchema.OFFICIAL_DISTANCE_M to 226_000.0,
            RaceResultsSchema.OFFICIAL_TIME_MS to 36_000_000L,
            RaceResultsSchema.SWIM_TIME_MS to 3_600_000L,
            RaceResultsSchema.SWIM_DISTANCE_M to 3_800.0,
            RaceResultsSchema.BIKE_TIME_MS to 18_000_000L
        )
        val cursor = cursorWithColumns(row)
        every { cursor.moveToFirst() } returns true
        every {
            mockDb.query(
                RaceResultsSchema.TABLE,
                null,
                "${RaceResultsSchema.WORKOUT_ID} = ?",
                arrayOf("88"),
                null,
                null,
                null
            )
        } returns cursor

        val result = requireNotNull(store.getRaceResultForWorkout(88L))
        assertEquals(12L, result.id)
        assertEquals("Roth Challenge", result.eventName)
        val splits = requireNotNull(result.triathlonSplits)
        assertEquals(3_600_000L, splits.swimTimeMs)
        assertEquals(18_000_000L, splits.bikeTimeMs)
        verify(exactly = 1) { cursor.close() }

        // Empty cursor -> null
        every { cursor.moveToFirst() } returns false
        assertNull(store.getRaceResultForWorkout(88L))

        // Closed DB -> null without query
        every { mockDb.isOpen } returns false
        assertNull(store.getRaceResultForWorkout(88L))

        // Exception -> null
        every { mockDb.isOpen } returns true
        every { mockDb.query(RaceResultsSchema.TABLE, any(), any(), any(), any(), any(), any()) } throws
            SQLiteException("locked")
        assertNull(store.getRaceResultForWorkout(88L))
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun getAllRaceResults_omitsEmptyTriathlonSplitsAndHandlesClosedOrErrorDb() {
        val cursor = cursorWithColumns(
            mapOf(
                RaceResultsSchema.C_ID to 3L,
                RaceResultsSchema.EVENT_NAME to "City 10K"
            )
        )
        every { cursor.moveToNext() } returnsMany listOf(true, false)
        every {
            mockDb.query(
                RaceResultsSchema.TABLE,
                null,
                null,
                null,
                null,
                null,
                "${RaceResultsSchema.RACE_DATE} DESC, ${RaceResultsSchema.C_ID} DESC"
            )
        } returns cursor

        val all = store.getAllRaceResults()
        assertEquals(1, all.size)
        assertNull("All-null split columns must produce null triathlonSplits", all.single().triathlonSplits)
        assertEquals("City 10K", all.single().eventName)

        every { mockDb.isOpen } returns false
        assertTrue(store.getAllRaceResults().isEmpty())

        every { mockDb.isOpen } returns true
        every { mockDb.query(RaceResultsSchema.TABLE, null, null, null, null, null, any()) } throws
            SQLiteException("io error")
        assertTrue(store.getAllRaceResults().isEmpty())
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun deleteRaceResultForWorkout_andDeleteRaceResultById_validateIdsOpenStateAndErrors() {
        every { mockDb.delete(RaceResultsSchema.TABLE, "${RaceResultsSchema.WORKOUT_ID} = ?", arrayOf("42")) } returns 1
        assertTrue(store.deleteRaceResultForWorkout(42L))

        every { mockDb.delete(RaceResultsSchema.TABLE, "${RaceResultsSchema.WORKOUT_ID} = ?", arrayOf("43")) } returns 0
        assertFalse(store.deleteRaceResultForWorkout(43L))

        // Invalid id <= 0L must short-circuit without touching databaseProvider
        assertFalse(store.deleteRaceResultById(0L))
        assertFalse(store.deleteRaceResultById(-5L))
        verify(exactly = 0) { mockDb.delete(RaceResultsSchema.TABLE, "${RaceResultsSchema.C_ID} = ?", any()) }

        every { mockDb.delete(RaceResultsSchema.TABLE, "${RaceResultsSchema.C_ID} = ?", arrayOf("9")) } returns 1
        assertTrue(store.deleteRaceResultById(9L))

        every { mockDb.delete(RaceResultsSchema.TABLE, "${RaceResultsSchema.C_ID} = ?", arrayOf("10")) } throws
            SQLiteException("readonly")
        assertFalse(store.deleteRaceResultById(10L))

        every { mockDb.isOpen } returns false
        assertFalse(store.deleteRaceResultForWorkout(42L))
        assertFalse(store.deleteRaceResultById(9L))
        assertEquals(-1L, store.upsertRaceResult(RaceResult(id = -1L, workoutId = 42L, eventName = "Closed")))
    }
}
