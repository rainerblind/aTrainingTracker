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
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM behavioral unit tests for [MultisportLapSamplesRepositoryHelper] covering
 * bounded finite altitude scanning, Null-Island coordinate filtering, transition-window SQL
 * branching, and transaction/error invariants (`REQ-ARC-014.2`, `TST-ARC-014.2`).
 */
class MultisportLapSamplesRepositoryHelperTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun queryLastFiniteAltitude_skipsNonFiniteAndGuardsBlankMissingAndErrors() {
        val mgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)

        assertTrue(MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(mgr, "  ").isNaN())
        every { mgr.existsTable("missing") } returns false
        assertTrue(MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(mgr, "missing").isNaN())

        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        val mockCursor = mockk<Cursor>(relaxed = true)
        every { mgr.existsTable("w1") } returns true
        every { mgr.database } returns mockDb
        every {
            mockDb.query(
                any(),
                arrayOf(SensorType.ALTITUDE.name),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                "${WorkoutSamplesDbHelper.C_ID} DESC",
                MultisportLapSamplesRepositoryHelper.LAST_ALTITUDE_SCAN_LIMIT.toString()
            )
        } returns mockCursor

        // Row 0: SQL NULL; Row 1: NaN; Row 2: 531.5 -> must return 531.5 and close cursor
        every { mockCursor.moveToNext() } returnsMany listOf(true, true, true, false)
        every { mockCursor.isNull(0) } returnsMany listOf(true, false, false)
        every { mockCursor.getDouble(0) } returnsMany listOf(Double.NaN, 531.5)

        val alt = MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(mgr, "w1")
        assertEquals(531.5, alt, 1e-6)
        verify(exactly = 1) { mockCursor.close() }

        // CancellationException and Error must propagate
        every { mgr.database } throws CancellationException("cancel")
        try {
            MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(mgr, "w1")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }
        every { mgr.database } throws AssertionError("fatal")
        try {
            MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(mgr, "w1")
            fail("Expected AssertionError")
        } catch (_: AssertionError) {
            // Expected
        }
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun readValidLatLng_rejectsMissingIndicesNullsNonFiniteAndNullIsland() {
        val cursor = mockk<Cursor>(relaxed = true)
        assertNull(MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, -1, 1))
        assertNull(MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, -1))

        every { cursor.isNull(0) } returns true
        assertNull(MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, 1))

        every { cursor.isNull(0) } returns false
        every { cursor.isNull(1) } returns false
        every { cursor.getDouble(0) } returns 0.0
        every { cursor.getDouble(1) } returns 0.0
        assertNull("Exact Null-Island (0,0) must be rejected", MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, 1))

        every { cursor.getDouble(0) } returns 1e-6
        every { cursor.getDouble(1) } returns -1e-6
        assertNull("Sub-epsilon Null-Island must be rejected", MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, 1))

        every { cursor.getDouble(0) } returns Double.NaN
        every { cursor.getDouble(1) } returns 11.5
        assertNull("NaN latitude must be rejected", MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, 1))

        every { cursor.getDouble(0) } returns 48.137
        every { cursor.getDouble(1) } returns 11.576
        assertEquals(LatLng(48.137, 11.576), MultisportLapSamplesRepositoryHelper.readValidLatLng(cursor, 0, 1))
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun applyTransitionWindows_recordsAddedColumnOnlyWhenLapNrWasMissing_andGuardsEmptyInputs() {
        val mgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        val db = mockk<SQLiteDatabase>(relaxed = true)
        val win = MultisportLapTransitionWindow(10L, 20L, 100L, 110L, true, 2, 3)

        // Early-exit guards
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(mgr, "", listOf(win))
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(mgr, "w1", emptyList())
        every { mgr.existsTable("w1") } returns false
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(mgr, "w1", listOf(win))
        verify(exactly = 0) { mgr.database }

        // Missing LAP_NR column -> ALTER TABLE + recordColumnAdded
        every { mgr.existsTable("w1") } returns true
        every { mgr.database } returns db
        mockkObject(SqliteSchemaUtils)
        mockkStatic(SqliteSchemaUtils::class)
        every { SqliteSchemaUtils.getTableColumnNames(db, any()) } returns setOf(
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDbHelper.TIME
        )
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(mgr, "w1", listOf(win))
        verify(exactly = 1) { db.execSQL(match { it.startsWith("ALTER TABLE") && it.contains(SensorType.LAP_NR.name) }) }
        verify(exactly = 1) { mgr.recordColumnAdded(any(), SensorType.LAP_NR.name) }

        // Existing LAP_NR column -> skips ALTER TABLE and recordColumnAdded
        every { SqliteSchemaUtils.getTableColumnNames(db, any()) } returns setOf(
            SensorType.TIME_TOTAL.name,
            WorkoutSamplesDbHelper.TIME,
            SensorType.LAP_NR.name
        )
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(mgr, "w1", listOf(win))
        verify(exactly = 1) { mgr.recordColumnAdded(any(), SensorType.LAP_NR.name) }
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun applyTransitionWindowsToTable_handlesMissingTimeColsSingleColumnBranchesAndEndsTxOnThrow() {
        val db = mockk<SQLiteDatabase>(relaxed = true)
        mockkObject(SqliteSchemaUtils)
        mockkStatic(SqliteSchemaUtils::class)
        val win = MultisportLapTransitionWindow(10L, 20L, 100L, 110L, true, 2, 3)

        // Neither TIME_TOTAL nor TIME -> returns false without opening transaction
        every { SqliteSchemaUtils.getTableColumnNames(db, "t1") } returns setOf(SensorType.ALTITUDE.name)
        assertFalse(MultisportLapSamplesRepositoryHelper.applyTransitionWindowsToTable(db, "t1", listOf(win)))
        verify(exactly = 0) { db.beginTransaction() }

        // TIME-only branch with hasTransition = false -> only newLeg UPDATE via strftime('%s', TIME)
        every { SqliteSchemaUtils.getTableColumnNames(db, "t1") } returns setOf(
            WorkoutSamplesDbHelper.TIME,
            SensorType.LAP_NR.name
        )
        assertFalse(
            MultisportLapSamplesRepositoryHelper.applyTransitionWindowsToTable(
                db,
                "t1",
                listOf(win.copy(hasTransition = false))
            )
        )
        verify(exactly = 1) {
            db.execSQL(
                "UPDATE \"t1\" SET LAP_NR = ? WHERE CAST(strftime('%s', time) AS INTEGER) >= ? AND (LAP_NR < ? OR LAP_NR IS NULL)",
                match<Array<Any>> { it.contentEquals(arrayOf<Any>(3, 110L, 3)) }
            )
        }
        verify(exactly = 1) { db.setTransactionSuccessful() }
        verify(exactly = 1) { db.endTransaction() }

        // Failure mid-transaction still calls endTransaction without setTransactionSuccessful
        every { db.execSQL(any<String>(), any<Array<Any>>()) } throws IllegalStateException("sql error")
        try {
            MultisportLapSamplesRepositoryHelper.applyTransitionWindowsToTable(db, "t1", listOf(win))
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
            // Expected
        }
        verify(exactly = 1) { db.setTransactionSuccessful() }
        verify(exactly = 2) { db.endTransaction() }
    }
}
