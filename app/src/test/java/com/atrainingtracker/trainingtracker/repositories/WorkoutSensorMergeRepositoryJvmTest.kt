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
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM behavioral tests for [WorkoutSensorMergeRepository] covering source loading,
 * Strava cross-DB join, duplicate matching tiers, sample inspection/rollback/HRV columns,
 * stream read-back filtering, and companion utilities (`REQ-ARC-014.2`, `TST-ARC-014.2`).
 */
class WorkoutSensorMergeRepositoryJvmTest {

    private lateinit var mockContext: Context
    private lateinit var mockSummariesMgr: WorkoutSummariesDatabaseManager
    private lateinit var mockSamplesMgr: WorkoutSamplesDatabaseManager
    private lateinit var mockStravaDbHelper: StravaUploadDbHelper
    private lateinit var mockExportStatusMgr: ExportStatusDatabaseManager
    private lateinit var summariesDb: SQLiteDatabase
    private lateinit var samplesDb: SQLiteDatabase
    private lateinit var stravaDb: SQLiteDatabase
    private lateinit var repo: WorkoutSensorMergeRepository

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        summariesDb = mockk(relaxed = true)
        samplesDb = mockk(relaxed = true)
        stravaDb = mockk(relaxed = true)

        mockSummariesMgr = mockk(relaxed = true)
        every { mockSummariesMgr.database } returns summariesDb
        mockSamplesMgr = mockk(relaxed = true)
        every { mockSamplesMgr.database } returns samplesDb
        mockStravaDbHelper = mockk(relaxed = true)
        every { mockStravaDbHelper.readableDatabase } returns stravaDb
        mockExportStatusMgr = mockk(relaxed = true)

        repo = WorkoutSensorMergeRepository.createForTesting(
            appContext = mockContext,
            summariesManagerProvider = { mockSummariesMgr },
            samplesManagerProvider = { mockSamplesMgr },
            stravaDbProvider = { mockStravaDbHelper },
            exportStatusManagerProvider = { mockExportStatusMgr },
            clusterLockProvider = { Any() }
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun companionHelpers_sqlTypeNullIslandAndGcDataFlags_preserveContract() {
        assertEquals("int", WorkoutSensorMergeRepository.sqlTypeFor(SensorType.HR))
        assertEquals("real", WorkoutSensorMergeRepository.sqlTypeFor(SensorType.POWER))
        val stringSensor = SensorType.entries.first {
            it.sensorValueType == com.atrainingtracker.banalservice.sensor.SensorValueType.STRING
        }
        assertEquals("text", WorkoutSensorMergeRepository.sqlTypeFor(stringSensor))

        assertTrue(WorkoutSensorMergeRepository.isNullIsland(0.0, 0.0))
        assertTrue(WorkoutSensorMergeRepository.isNullIsland(1e-6, -1e-6))
        assertTrue(WorkoutSensorMergeRepository.isNullIsland(Double.NaN, 11.5))
        assertTrue(WorkoutSensorMergeRepository.isNullIsland(48.1, Double.POSITIVE_INFINITY))
        assertFalse(WorkoutSensorMergeRepository.isNullIsland(48.137, 11.576))

        val mergedFlags = WorkoutSensorMergeRepository.mergeGcDataFlags(
            null,
            setOf(SensorType.HR, SensorType.POWER, SensorType.ALTITUDE, SensorType.LATITUDE, SensorType.LONGITUDE)
        )
        assertEquals("T--PH--AG--", mergedFlags)

        // LATITUDE without LONGITUDE must not set G flag
        val partialGps = WorkoutSensorMergeRepository.mergeGcDataFlags(
            "TDS--------",
            setOf(SensorType.LATITUDE, SensorType.CADENCE)
        )
        assertEquals("TDS--C-----", partialGps)
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun loadBaseNameSources_andLoadStravaActivitySources_normalizeNamesAndDefaultTracked() {
        val summaryCursor = mockk<Cursor>(relaxed = true)
        every { summaryCursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME) } returns 0
        every { summaryCursor.getColumnIndex(WorkoutSummaries.SOURCE) } returns 1
        every { summaryCursor.moveToNext() } returnsMany listOf(true, true, true, false)
        every { summaryCursor.getString(0) } returnsMany listOf("  Ride_A ", "   ", "Ride_B")
        every { summaryCursor.isNull(1) } returnsMany listOf(false, true)
        every { summaryCursor.getString(1) } returns WorkoutSource.FIT.name
        every {
            summariesDb.query(WorkoutSummaries.TABLE, any(), any(), null, null, null, null)
        } returns summaryCursor

        val baseSources = repo.loadBaseNameSources()
        assertEquals(
            mapOf("ride_a" to WorkoutSource.FIT, "ride_b" to WorkoutSource.TRACKED),
            baseSources
        )

        val stravaCursor = mockk<Cursor>(relaxed = true)
        every { stravaCursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME) } returns 0
        every { stravaCursor.getColumnIndex(StravaUploadDbHelper.ACTIVITY_ID) } returns 1
        every { stravaCursor.moveToNext() } returnsMany listOf(true, true, true, false)
        every { stravaCursor.getString(0) } returnsMany listOf("RIDE_A", "UNKNOWN_FILE", "ride_b")
        every { stravaCursor.getString(1) } returnsMany listOf(" 9001 ", "9002", "")
        every {
            stravaDb.query(StravaUploadDbHelper.TABLE, any(), any(), null, null, null, null)
        } returns stravaCursor

        val activitySources = repo.loadStravaActivitySources(baseSources)
        assertEquals(mapOf("9001" to WorkoutSource.FIT), activitySources)
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun findMatchingWorkout_resolvesExactFileBaseNameAndTimeStartFallbacks() {
        val exactCursor = mockk<Cursor>(relaxed = true)
        every { exactCursor.moveToFirst() } returns true
        every { exactCursor.getLong(0) } returns 42L
        every { exactCursor.isNull(any()) } returns false
        every { exactCursor.getString(1) } returns "unfinished_ride"
        every { exactCursor.getString(2) } returns "Live Ride"
        every { exactCursor.getString(3) } returns "2026-12-31 09:00:00"
        every { exactCursor.getLong(4) } returns 2L
        every { exactCursor.getString(5) } returns BSportType.BIKE.name
        every { exactCursor.getString(6) } returns "T---------"
        every { exactCursor.getLong(7) } returns -1L
        every { exactCursor.getDouble(8) } returns 5000.0
        every { exactCursor.getInt(9) } returns 600
        every { exactCursor.getString(10) } returns WorkoutSource.TRACKED.name
        every { exactCursor.getInt(11) } returns 0
        every { exactCursor.getString(12) } returns ""
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
                arrayOf("unfinished_ride"),
                null, null,
                "${WorkoutSummaries.FINISHED} DESC, ${WorkoutSummaries.C_ID} ASC",
                "1"
            )
        } returns exactCursor

        val matched = requireNotNull(repo.findMatchingWorkout("unfinished_ride", null, BSportType.BIKE))
        assertEquals(42L, matched.workoutId)
        assertFalse(matched.finished)
        assertFalse(matched.hasExistingMapPolyline)

        // Blank timeStart without fileBaseName hit returns null
        val emptyCursor = mockk<Cursor>(relaxed = true)
        every { emptyCursor.moveToFirst() } returns false
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FILE_BASE_NAME} = ? COLLATE NOCASE",
                arrayOf("other_file"),
                null, null, any(), "1"
            )
        } returns emptyCursor
        assertNull(repo.findMatchingWorkout("other_file", "  ", BSportType.BIKE))

        // Tier 2: exact TIME_START with B_SPORT hit, plus sport-agnostic fallback when B_SPORT misses
        val tier2Cursor = mockk<Cursor>(relaxed = true)
        every { tier2Cursor.moveToFirst() } returns true
        every { tier2Cursor.getLong(0) } returns 51L
        every { tier2Cursor.isNull(any()) } returns false
        every { tier2Cursor.getString(1) } returns "exact_time_ride"
        every { tier2Cursor.getString(2) } returns "Morning Ride"
        every { tier2Cursor.getString(3) } returns "2026-12-31 09:00:00"
        every { tier2Cursor.getLong(4) } returns 2L
        every { tier2Cursor.getString(5) } returns BSportType.BIKE.name
        every { tier2Cursor.getString(6) } returns "TDS-------"
        every { tier2Cursor.getLong(7) } returns 3L
        every { tier2Cursor.getDouble(8) } returns 10_000.0
        every { tier2Cursor.getInt(9) } returns 1200
        every { tier2Cursor.getString(10) } returns WorkoutSource.FIT.name
        every { tier2Cursor.getInt(11) } returns 1
        every { tier2Cursor.getString(12) } returns "poly"
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} = ? AND ${WorkoutSummaries.B_SPORT} = ?",
                arrayOf("2026-12-31 09:00:00", BSportType.BIKE.name),
                null, null, "${WorkoutSummaries.C_ID} ASC", "1"
            )
        } returns tier2Cursor

        val tier2Match = requireNotNull(repo.findMatchingWorkout("other_file", "2026-12-31 09:00:00", BSportType.BIKE))
        assertEquals(51L, tier2Match.workoutId)
        assertTrue(tier2Match.finished)
        assertTrue(tier2Match.hasExistingMapPolyline)

        // Tier 2 sport-agnostic fallback when B_SPORT misses
        val tier2MissCursor = mockk<Cursor>(relaxed = true)
        every { tier2MissCursor.moveToFirst() } returns false
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} = ? AND ${WorkoutSummaries.B_SPORT} = ?",
                arrayOf("2026-12-31 10:00:00", BSportType.RUN.name),
                null, null, "${WorkoutSummaries.C_ID} ASC", "1"
            )
        } returns tier2MissCursor
        val tier2AnySportCursor = mockk<Cursor>(relaxed = true)
        every { tier2AnySportCursor.moveToFirst() } returns true
        every { tier2AnySportCursor.getLong(0) } returns 52L
        every { tier2AnySportCursor.isNull(any()) } returns false
        every { tier2AnySportCursor.getString(1) } returns "unknown_sport_workout"
        every { tier2AnySportCursor.getString(3) } returns "2026-12-31 10:00:00"
        every { tier2AnySportCursor.getString(5) } returns BSportType.UNKNOWN.name
        every { tier2AnySportCursor.getString(10) } returns WorkoutSource.TRACKED.name
        every { tier2AnySportCursor.getInt(11) } returns 1
        every { tier2AnySportCursor.getString(12) } returns ""
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} = ?",
                arrayOf("2026-12-31 10:00:00"),
                null, null, "${WorkoutSummaries.C_ID} ASC", "1"
            )
        } returns tier2AnySportCursor

        val tier2Fallback = requireNotNull(repo.findMatchingWorkout("other_file", "2026-12-31 10:00:00", BSportType.RUN))
        assertEquals(52L, tier2Fallback.workoutId)

        // Tier 3: ±180 s delta window picks closest candidate and ignores out-of-window rows
        val tier3Time = "2026-12-31 11:00:00"
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} = ? AND ${WorkoutSummaries.B_SPORT} = ?",
                arrayOf(tier3Time, BSportType.BIKE.name),
                null, null, "${WorkoutSummaries.C_ID} ASC", "1"
            )
        } returns tier2MissCursor
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.TIME_START} = ?",
                arrayOf(tier3Time),
                null, null, "${WorkoutSummaries.C_ID} ASC", "1"
            )
        } returns tier2MissCursor

        val windowCursor = mockk<Cursor>(relaxed = true)
        every { windowCursor.moveToNext() } returnsMany listOf(true, true, true, false)
        every { windowCursor.getLong(0) } returnsMany listOf(60L, 61L, 62L)
        every { windowCursor.isNull(any()) } returns false
        every { windowCursor.getString(1) } returnsMany listOf("far_in_window", "closest_in_window", "out_of_window")
        every { windowCursor.getString(3) } returnsMany listOf("2026-12-31 11:02:30", "2026-12-31 11:00:45", "2026-12-31 11:05:00")
        every { windowCursor.getString(5) } returns BSportType.BIKE.name
        every { windowCursor.getString(10) } returns WorkoutSource.TRACKED.name
        every { windowCursor.getInt(11) } returns 1
        every { windowCursor.getString(12) } returns ""
        val deltaExpr = "ABS(strftime('%s', ${WorkoutSummaries.TIME_START}) - strftime('%s', ?))"
        every {
            summariesDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FINISHED} = 1 AND ${WorkoutSummaries.B_SPORT} = ? AND ${WorkoutSummaries.TIME_START} IS NOT NULL AND $deltaExpr <= 180",
                arrayOf(BSportType.BIKE.name, tier3Time),
                null, null, "${WorkoutSummaries.C_ID} ASC"
            )
        } returns windowCursor

        val tier3Match = requireNotNull(repo.findMatchingWorkout("other_file", tier3Time, BSportType.BIKE))
        assertEquals(61L, tier3Match.workoutId)
        assertEquals("closest_in_window", tier3Match.fileBaseName)
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun inspectMissingStreamsAndTimeline_handlesMissingTableAndDetectsAllNullColumn() {
        every { mockSamplesMgr.existsTable("absent") } returns false
        val absent = repo.inspectMissingStreamsAndTimeline("absent", setOf(SensorType.HR))
        assertFalse(absent.tableExists)
        assertEquals(0, absent.totalRowCount)
        assertTrue(absent.missingSensors.isEmpty())

        every { mockSamplesMgr.existsTable("present") } returns true
        mockkObject(SqliteSchemaUtils)
        mockkStatic(SqliteSchemaUtils::class)
        every { SqliteSchemaUtils.getTableColumnNames(samplesDb, any()) } returns setOf(
            WorkoutSamplesDbHelper.C_ID,
            WorkoutSamplesDbHelper.TIME,
            SensorType.HR.name
        )
        val timelineCursor = mockk<Cursor>(relaxed = true)
        every { timelineCursor.moveToNext() } returnsMany listOf(true, false)
        every { timelineCursor.getLong(0) } returns 1L
        every { timelineCursor.isNull(1) } returns false
        every { timelineCursor.getString(1) } returns "2026-12-31 10:00:00"
        every { timelineCursor.isNull(2) } returns false
        every { timelineCursor.getLong(2) } returns 1798711200L

        val allNullHrCursor = mockk<Cursor>(relaxed = true)
        every { allNullHrCursor.moveToFirst() } returns false

        every { samplesDb.rawQuery(match { it.startsWith("SELECT ${WorkoutSamplesDbHelper.C_ID}") }, null) } returns timelineCursor
        every { samplesDb.rawQuery(match { it.contains("\"${SensorType.HR.name}\" IS NOT NULL") }, null) } returns allNullHrCursor

        val inspection = repo.inspectMissingStreamsAndTimeline(
            "present",
            setOf(SensorType.HR, SensorType.POWER)
        )
        assertTrue(inspection.tableExists)
        assertEquals(1, inspection.totalRowCount)
        assertEquals(setOf(SensorType.HR, SensorType.POWER), inspection.missingSensors)
        assertEquals(listOf(SensorType.POWER), inspection.columnsToAdd)
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun applyRollbackAndEnsureHrvColumns_executeTransactionsAndRecordAddedColumns() {
        assertEquals(0, repo.applyMergedSamplesAtomically("w1", emptyList(), emptyList(), listOf(MergedRowUpdate(1L, emptyMap()))))

        mockkObject(SqliteSchemaUtils)
        mockkStatic(SqliteSchemaUtils::class)
        every { SqliteSchemaUtils.addColumnIfNotExists(any(), any(), any(), any(), any()) } returns true
        val stmt = mockk<SQLiteStatement>(relaxed = true)
        every { stmt.executeUpdateDelete() } returns 1
        every { samplesDb.compileStatement(any()) } returns stmt

        val updated = repo.applyMergedSamplesAtomically(
            baseFileName = "w1",
            sensorsToWrite = listOf(SensorType.HR, SensorType.POWER),
            columnsToAdd = listOf(SensorType.POWER, SensorType.CADENCE),
            rowUpdates = listOf(MergedRowUpdate(10L, mapOf(SensorType.HR to 150, SensorType.POWER to Double.NaN)))
        )
        assertEquals(1, updated)
        verify(exactly = 1) { stmt.bindLong(1, 150L) }
        verify(exactly = 1) { stmt.bindNull(2) }
        verify(exactly = 1) { stmt.bindLong(3, 10L) }
        verify(exactly = 1) { mockSamplesMgr.recordColumnAdded(any(), SensorType.POWER.name) }
        verify(exactly = 0) { mockSamplesMgr.recordColumnAdded(any(), SensorType.CADENCE.name) }

        every { mockSamplesMgr.existsTable("w1") } returns true
        every { SqliteSchemaUtils.getTableColumnNames(samplesDb, any()) } returns setOf(SensorType.POWER.name)
        repo.rollbackMergedColumns("w1", listOf(SensorType.POWER, SensorType.CADENCE))
        verify(exactly = 1) { samplesDb.execSQL(match { it.contains("\"${SensorType.POWER.name}\" = NULL") && !it.contains(SensorType.CADENCE.name) }) }

        repo.ensureHrvSampleColumns("w1")
        verify(exactly = 1) { SqliteSchemaUtils.addColumnIfNotExists(samplesDb, any(), SensorType.HRV_DFA_A1.name, "real", null) }
        verify(exactly = 1) { SqliteSchemaUtils.addColumnIfNotExists(samplesDb, any(), SensorType.HRV_RMSSD.name, "real", null) }
        verify(exactly = 1) { SqliteSchemaUtils.addColumnIfNotExists(samplesDb, any(), SensorType.HRV_ARTIFACT_RATE.name, "real", null) }
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun readPersistedMergedTrackAndStreams_filtersNullIslandAndNonFiniteExtremes() {
        every { mockSamplesMgr.existsTable("missing") } returns false
        val empty = repo.readPersistedMergedTrackAndStreams("missing")
        assertTrue(empty.points.isEmpty())
        assertNull(empty.startAltitude)

        every { mockSamplesMgr.existsTable("w_streams") } returns true
        mockkObject(SqliteSchemaUtils)
        mockkStatic(SqliteSchemaUtils::class)
        every { SqliteSchemaUtils.getTableColumnNames(samplesDb, any()) } returns setOf(
            WorkoutSamplesDbHelper.C_ID,
            SensorType.LATITUDE.name,
            SensorType.LONGITUDE.name,
            SensorType.ALTITUDE.name,
            SensorType.DISTANCE_m.name
        )
        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.getColumnIndex(SensorType.LATITUDE.name) } returns 1
        every { cursor.getColumnIndex(SensorType.LONGITUDE.name) } returns 2
        every { cursor.getColumnIndex(SensorType.ALTITUDE.name) } returns 3
        every { cursor.getColumnIndex(SensorType.DISTANCE_m.name) } returns 4
        every { cursor.moveToNext() } returnsMany listOf(true, true, true, false)
        every { cursor.isNull(any()) } returns false
        // Row 0: Null-Island (0,0), Row 1: valid (48.1, 11.5) alt 500, Row 2: valid (48.2, 11.6) alt NaN
        every { cursor.getDouble(1) } returnsMany listOf(0.0, 48.1, 48.2)
        every { cursor.getDouble(2) } returnsMany listOf(0.0, 11.5, 11.6)
        every { cursor.getDouble(3) } returnsMany listOf(400.0, 500.0, Double.NaN)
        every { cursor.getDouble(4) } returnsMany listOf(0.0, 100.0, Double.POSITIVE_INFINITY)
        every { samplesDb.rawQuery(any(), null) } returns cursor

        val streams = repo.readPersistedMergedTrackAndStreams("w_streams")
        assertEquals(listOf(LatLng(48.1, 11.5), LatLng(48.2, 11.6)), streams.points)
        assertEquals(listOf(400.0, 500.0), streams.altitudes)
        assertEquals(listOf(0.0, 100.0), streams.distances)
        assertEquals(500.0, streams.startAltitude!!, 1e-6)
        assertEquals(LatLng(48.1, 11.5), streams.maxAltPos)
    }
}
