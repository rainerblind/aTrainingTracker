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
import android.content.ContentValues
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.provider.BaseColumns
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RouteContract
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterContract
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRecomputer
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRepositoryRegistry
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsGeometryMath
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real-SQLite & JVM verification suite for ATT-10976 (`REQ-STB-064.1`–`.5`, `TST-STB-064.1`–`.5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseFinalizationCropAndIntegrityHardeningTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        resetAllManagers()
    }

    @After
    fun tearDown() {
        LiveWorkoutCardStateStore.Default.clear()
        resetAllManagers()
    }

    private fun resetAllManagers() {
        // Cancel and join WorkoutRepository coroutines BEFORE closing SQLite connection pools
        WorkoutRepository.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        TrackingViewsDatabaseManager.resetForTesting()
        RoutesDatabaseManager.resetForTesting(null)
        KnownLocationsDatabaseManager.getInstance(app).setDatabaseForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutRrDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
    }

    // ---------------------------------------------------------------------------------------------
    // TST-STB-064.1 (M-2): Finalization status/error propagation & active-recording exclusion
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-064.1")
    fun testSetWorkoutFinished_returnsStatus_throwsOnClosedDb_andPropagatesSqliteErrors() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(app)
        val db = manager.database
        val workoutId = insertSummaryRow(db, "fin_test_1", finished = 0)

        assertFalse("Non-positive ID must return false", manager.setWorkoutFinished(-1L))
        assertFalse("Missing workout row must return false", manager.setWorkoutFinished(999_999L))
        assertTrue("Existing workout row must update and return true", manager.setWorkoutFinished(workoutId))
        assertEquals(1, queryFinishedFlag(db, workoutId))

        // Closed DB must throw IllegalStateException rather than silently returning
        val closedDb = SQLiteDatabase.create(null)
        closedDb.close()
        val closedMgr = object : WorkoutSummariesDatabaseManager(null) {
            override val database: SQLiteDatabase get() = closedDb
        }
        try {
            closedMgr.setWorkoutFinished(workoutId)
            fail("Expected IllegalStateException on closed DB")
        } catch (_: IllegalStateException) {
            // expected
        }

        // SQLiteFullException must propagate rather than be swallowed
        val failingDb = mockk<SQLiteDatabase>(relaxed = true)
        every { failingDb.isOpen } returns true
        every { failingDb.update(any(), any(), any(), any()) } throws SQLiteFullException("disk full")
        manager.setDatabaseForTesting(failingDb)
        try {
            manager.setWorkoutFinished(workoutId)
            fail("Expected SQLiteFullException to propagate")
        } catch (_: SQLiteFullException) {
            // expected
        }
    }

    @Test
    @Tst("TST-STB-064.1")
    fun testDiscardOrFinishUnfinishedWorkout_excludesActiveRecordingAndOpenPause_andPropagatesErrors() {
        val manager = WorkoutSummariesDatabaseManager.getInstance(app)
        val db = manager.database
        val staleZeroId = insertSummaryRow(db, "stale_zero", finished = 0)
        val staleNullId = insertSummaryRow(db, "stale_null", finished = null)
        val activeId = insertSummaryRow(db, "active_recording", finished = 0)

        val pauseStore = WorkoutPauseStore { manager }
        pauseStore.insertOpenPause(staleZeroId, WorkoutPauseType.MANUAL, 10_000L, null, null, null)
        pauseStore.insertOpenPause(activeId, WorkoutPauseType.MANUAL, 20_000L, null, null, null)

        val closedPauses = pauseStore.closeOpenPausesForUnfinishedWorkouts(30_000L, excludeWorkoutId = activeId)
        assertEquals("Only stale unfinished workout pause must close", 1, closedPauses)
        assertNull("Stale workout must have no open pause", pauseStore.findOpenPause(staleZeroId))
        assertNotNull("Active workout open pause must remain open", pauseStore.findOpenPause(activeId))

        val updated = manager.discardOrFinishUnfinishedWorkout(activeId)
        assertEquals("Only the two stale unfinished rows must finalize", 2, updated)
        assertEquals(1, queryFinishedFlag(db, staleZeroId))
        assertEquals(1, queryFinishedFlag(db, staleNullId))
        assertEquals("Active recording must remain FINISHED = 0", 0, queryFinishedFlag(db, activeId))

        // Failing DB must propagate SQLiteException
        val failingDb = mockk<SQLiteDatabase>(relaxed = true)
        every { failingDb.isOpen } returns true
        every { failingDb.update(any(), any(), any(), any()) } throws SQLiteFullException("disk full")
        manager.setDatabaseForTesting(failingDb)
        try {
            manager.discardOrFinishUnfinishedWorkout(activeId)
            fail("Expected SQLiteFullException to propagate from discardOrFinishUnfinishedWorkout")
        } catch (_: SQLiteFullException) {
            // expected
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Tst("TST-STB-064.1")
    fun testWorkoutRepositoryMarkWorkoutFinished_preservesLiveCardOnFailure() = runTest {
        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(mockSummaries)
        every { mockSummaries.setWorkoutFinished(42L) } returns false
        every { mockSummaries.setWorkoutFinished(43L) } returns false

        LiveWorkoutCardStateStore.Default.onActiveTick(
            workoutId = 42L,
            activeTimeSec = 60L,
            totalTimeSec = 60L,
            distanceM = 100.0,
        )

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = WorkoutRepository(app, ioDispatcher = dispatcher, defaultDispatcher = dispatcher)
        assertFalse(repo.markWorkoutFinishedBlocking(42L))
        assertNotNull(
            "Live card state must NOT clear when setWorkoutFinished returns false (blocking)",
            LiveWorkoutCardStateStore.Default.snapshot.value
        )

        every { mockSummaries.setWorkoutFinished(42L) } returns true
        assertTrue(repo.markWorkoutFinishedBlocking(42L))
        assertNull(
            "Live card state must clear after setWorkoutFinished returns true (blocking)",
            LiveWorkoutCardStateStore.Default.snapshot.value
        )

        // Async markWorkoutFinished must also gate clearIfMatches behind finished == true
        LiveWorkoutCardStateStore.Default.onActiveTick(
            workoutId = 43L,
            activeTimeSec = 120L,
            totalTimeSec = 120L,
            distanceM = 200.0,
        )
        repo.markWorkoutFinished(43L)
        testScheduler.advanceUntilIdle()
        assertNotNull(
            "Live card state must NOT clear when async markWorkoutFinished fails",
            LiveWorkoutCardStateStore.Default.snapshot.value
        )
        every { mockSummaries.setWorkoutFinished(43L) } returns true
        repo.markWorkoutFinished(43L)
        testScheduler.advanceUntilIdle()
        assertNull(
            "Live card state must clear after async markWorkoutFinished succeeds",
            LiveWorkoutCardStateStore.Default.snapshot.value
        )
    }

    // ---------------------------------------------------------------------------------------------
    // TST-STB-064.2 (M-6 / G-15): Crop NULL/missing baselines, bind args, non-GPS LINE_DISTANCE_m
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-064.2")
    fun testPruneAndShiftSamples_absentStartRowAndBoundaryMismatch_rollBackCleanly() {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(app)
        val baseName = "crop_missing_start_2026"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        createFullCropSampleTable(samplesMgr.database, table)
        insertCropSampleRow(samplesMgr.database, table, 100.0, 10, 10, 1.0, 1.0, 5, 100.0, 1, 48.0, 9.0)
        insertCropSampleRow(samplesMgr.database, table, 200.0, 20, 20, 2.0, 2.0, 10, 200.0, 1, 48.001, 9.0)
        insertCropSampleRow(samplesMgr.database, table, 300.0, 30, 30, 3.0, 3.0, 15, 300.0, 2, 48.002, 9.0)

        // Missing startRowId must throw and roll back
        try {
            samplesMgr.pruneAndShiftSamples(baseName, 99L, 100L, 2, 0, null)
            fail("Expected IllegalStateException for absent startRowId")
        } catch (_: IllegalStateException) {
            // expected
        }
        assertEquals("Rollback must retain all 3 rows", 3, countTableRows(samplesMgr.database, table))

        // Boundary mismatch (endRowId = 99 when MAX(_id) = 3) must throw and roll back
        try {
            samplesMgr.pruneAndShiftSamples(baseName, 1L, 99L, 3, 0, null)
            fail("Expected IllegalStateException for MAX(_id) != endRowId")
        } catch (_: IllegalStateException) {
            // expected
        }
        assertEquals("Rollback must retain all 3 rows", 3, countTableRows(samplesMgr.database, table))
    }

    @Test
    @Tst("TST-STB-064.2")
    fun testPruneAndShiftSamples_nullStartBaselinesRebaseFromFirstNonNull_andClearNonGpsLineDistance() {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(app)
        val baseName = "crop_null_baseline_2026"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val db = samplesMgr.database
        createFullCropSampleTable(db, table)

        // Row 1 (pruned)
        insertCropSampleRow(db, table, 0.0, 0, 0, 0.0, 0.0, 0, 0.0, 1, 47.999, 9.0)
        // Row 2 (startRowId): DISTANCE_m NULL, TIME_ACTIVE NULL, ASCENT NULL, CALORIES NULL
        insertCropSampleRow(db, table, null, 100L, null, null, 5.0, null, 500.0, 2, 48.0, 9.0)
        // Row 3 (retained non-GPS gap!): first non-null DISTANCE_m=1000 & TIME_ACTIVE=90, stale LINE_DISTANCE_m=777
        insertCropSampleRow(db, table, 1000.0, 110L, 90L, null, 8.0, null, 777.0, 2, null, null)
        // Row 4 (endRowId, GPS): DISTANCE_m=1250, TIME_ACTIVE=100, DESCENT=12.0
        insertCropSampleRow(db, table, 1250.0, 120L, 100L, null, 12.0, null, 999.0, 3, 48.001, 9.0)
        // Row 5 (pruned)
        insertCropSampleRow(db, table, 1500.0, 130L, 110L, null, 15.0, null, 1200.0, 3, 48.002, 9.0)

        val deleted = samplesMgr.pruneAndShiftSamples(baseName, 2L, 4L, 3, 1, LatLng(48.0, 9.0))
        assertEquals(2, deleted)

        db.rawQuery(
            "SELECT _id, DISTANCE_m, TIME_TOTAL, TIME_ACTIVE, ASCENT, DESCENT, CALORIES, LINE_DISTANCE_m, LAP_NR " +
                "FROM $table ORDER BY _id ASC",
            null,
        ).use { c ->
            // Row 2
            assertTrue(c.moveToNext())
            assertEquals(2L, c.getLong(0))
            assertTrue("SQL NULL DISTANCE_m at startRowId must stay NULL", c.isNull(1))
            assertEquals(0L, c.getLong(2))
            assertTrue("SQL NULL TIME_ACTIVE at startRowId must stay NULL", c.isNull(3))
            assertTrue("All-NULL ASCENT must remain NULL", c.isNull(4))
            assertEquals(0.0, c.getDouble(5), 1e-6)
            assertTrue("All-NULL CALORIES must remain NULL", c.isNull(6))
            assertEquals(0.0, c.getDouble(7), 1e-6)
            assertEquals(1, c.getInt(8))

            // Row 3 (non-GPS gap)
            assertTrue(c.moveToNext())
            assertEquals(3L, c.getLong(0))
            assertEquals("First non-null DISTANCE_m must rebase to 0.0", 0.0, c.getDouble(1), 1e-6)
            assertEquals(10L, c.getLong(2))
            assertEquals("First non-null TIME_ACTIVE must rebase to 0", 0L, c.getLong(3))
            assertEquals(3.0, c.getDouble(5), 1e-6)
            assertTrue("Non-GPS row stale LINE_DISTANCE_m must be cleared to NULL", c.isNull(7))
            assertEquals(1, c.getInt(8))

            // Row 4 (GPS)
            assertTrue(c.moveToNext())
            assertEquals(4L, c.getLong(0))
            assertEquals(250.0, c.getDouble(1), 1e-6)
            assertEquals(20L, c.getLong(2))
            assertEquals(10L, c.getLong(3))
            assertEquals(7.0, c.getDouble(5), 1e-6)
            assertFalse(c.isNull(7))
            assertTrue("GPS row LINE_DISTANCE_m must be recomputed Haversine (~111m)", c.getDouble(7) in 100.0..125.0)
            assertEquals(2, c.getInt(8))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // TST-STB-064.3 (G-03 / G-08): Cache-synchronized dynamic DDL & sorted HRV anchor
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-064.3")
    fun testEnsureColumnExists_syncsColumnCacheAcrossHelpers_andGatesOnDdlFailure() {
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(app)
        val baseName = "ddl_cache_sync_2026"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        samplesMgr.createNewTable(baseName, listOf(SensorType.SPEED_mps))
        val db = samplesMgr.database

        val initialCached = samplesMgr.getCachedTableColumnsForTesting(table)
        assertNotNull(initialCached)
        assertFalse(initialCached!!.contains(SensorType.HR.name))

        // 1. HR + RR backfill must sync WorkoutSamplesColumnCache
        val startMs = 1_700_000_000_000L
        db.execSQL("INSERT INTO $table (time, SPEED_mps) VALUES ('2023-11-14 22:13:20', 3.0)")
        samplesMgr.patchMissingHrAndRrSamples(
            baseName,
            startMs,
            listOf(WorkoutSamplesHrRrBackfillHelper.HrRrSample(startMs, 145, 780)),
            null,
        )
        val afterHr = samplesMgr.getCachedTableColumnsForTesting(table)!!
        assertTrue("HR must be synced into column cache", afterHr.contains(SensorType.HR.name))
        assertTrue("RR_INTERVAL must be synced into column cache", afterHr.contains(SensorType.RR_INTERVAL.name))

        // 2. ERTS RD ensureAndCollectCanonicalColumns wired with samplesMgr::ensureColumnExists
        val rdPlan = ErtsRunningDynamicsRecomputer.ErtsRunningDynamicsPlan(
            hasActiveHardwareStepLength = false,
            hasActiveHardwareVerticalRatio = false,
            shouldUpdateStepLength = true,
            shouldUpdateVerticalRatio = false,
            stepLengthSeries = arrayOf(1.12),
            verticalRatioSeries = arrayOf(null),
            voSeries = arrayOf(null),
            gctSeries = arrayOf(null),
            gctbSeries = arrayOf(null),
            hasAnyRdData = true,
        )
        val outCols = mutableListOf<String>()
        ErtsRunningDynamicsRecomputer.ensureAndCollectCanonicalColumns(
            db, table, setOf(SensorType.SPEED_mps.name), rdPlan, outCols, samplesMgr::ensureColumnExists
        )
        assertEquals(listOf(SensorType.STEP_LENGTH.name), outCols)
        assertTrue(samplesMgr.getCachedTableColumnsForTesting(table)!!.contains(SensorType.STEP_LENGTH.name))

        // 3. Already-existing column must still return true
        assertTrue(
            "ensureColumnExists must return true for already-existing column",
            samplesMgr.ensureColumnExists(db, table, SensorType.STEP_LENGTH.name, "real", null)
        )

        // 4. Simulated DDL failure must omit column from ERTS outCols and skip swim UPDATE safely
        val failedOutCols = mutableListOf<String>()
        ErtsRunningDynamicsRecomputer.ensureAndCollectCanonicalColumns(
            db, table, emptySet(), rdPlan, failedOutCols
        ) { _, _, _, _, _ -> false }
        assertTrue("Failed DDL must omit column from outCols", failedOutCols.isEmpty())

        WorkoutSamplesSwimAndStatsHelper.patchSwimKinematics(
            db, table, startMs, 10_000L, emptyList(), 25.0
        ) { _, _, _, _ -> false }

        // 5. Real DDL failure on non-existent table must return false and invalidate cache
        assertFalse(samplesMgr.ensureColumnExists(db, "\"nonexistent_tbl_xyz\"", "NEW_COL", "real", null))
        assertNull(samplesMgr.getCachedTableColumnsForTesting("\"nonexistent_tbl_xyz\""))
    }

    @Test
    @Tst("TST-STB-064.3")
    fun testHrvPostWorkoutRecomputer_anchorsUnparseableTimeToSortedFirstBeat_andSyncsColumnCache() = runTest {
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(app)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(app)
        val baseName = "hrv_unsorted_anchor_2026"
        val workoutId = insertSummaryRow(summariesMgr.database, baseName, finished = 1)
        samplesMgr.createNewTable(baseName, listOf(SensorType.HR))
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val samplesDb = samplesMgr.database

        // Insert 20 rows with unparseable timestamps so row 0 falls back to first beat timestamp
        for (i in 0 until 20) {
            samplesDb.execSQL("INSERT INTO $table (time, HR) VALUES ('NOT_A_TIMESTAMP', 140)")
        }

        // Unsorted beats: beatIndex=0 sits at t=+600_000ms (returned FIRST by ORDER BY beat_index ASC),
        // while true earliest beats occupy beatIndex=1..80 starting at 100_000ms
        val t0 = 100_000L
        val chronologicalBeats = (1..80).map { idx ->
            WorkoutRrInterval(
                workoutId = workoutId,
                beatIndex = idx,
                beatTimestampMs = t0 + (idx - 1) * 800L,
                rrMs = (800.0 + (if (idx % 2 == 0) 15.0 else -15.0)).toFloat(),
                artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
                gapBeats = 0,
            )
        }
        val unsortedBeats = listOf(
            WorkoutRrInterval(
                workoutId = workoutId,
                beatIndex = 0,
                beatTimestampMs = t0 + 600_000L,
                rrMs = 800.0f,
                artifactFlag = RrBeatEvent.ARTIFACT_NORMAL,
                gapBeats = 0,
            )
        ) + chronologicalBeats

        val rrMgr = WorkoutRrDatabaseManager.getInstance(app)
        rrMgr.insertIntervals(unsortedBeats)

        HrvPostWorkoutRepositoryRegistry.setTestOverride(mockk(relaxed = true))
        val recomputed = HrvPostWorkoutRecomputer.recomputeWorkout(
            context = app,
            workoutId = workoutId,
        )
        assertTrue("HRV recomputation must succeed", recomputed)

        val cached = samplesMgr.getCachedTableColumnsForTesting(table)!!
        assertTrue(cached.contains(SensorType.HRV_RMSSD.name))
        assertTrue(cached.contains(SensorType.HRV_DFA_A1.name))
        assertTrue(cached.contains(SensorType.HRV_SDNN.name))
        assertTrue(cached.contains(SensorType.HRV_ARTIFACT_RATE.name))

        // If anchored to unsorted beats.first() (+600s), window [t-15s, t+15s] has 1 beat -> RMSSD is NULL.
        // Anchored to sortedBeats.first() (t0), window has ~20+ beats -> RMSSD is populated!
        samplesDb.rawQuery("SELECT COUNT(${SensorType.HRV_RMSSD.name}) FROM $table", null).use { c ->
            assertTrue(c.moveToFirst())
            assertTrue("Expected non-null RMSSD values when anchored to sortedBeats.first()", c.getInt(0) > 0)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // TST-STB-064.4 (G-06): Checked -1L inserts, null sentinels, polyline decode & math guards
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-064.4")
    fun testUncheckedInsertMinusOneGuards_routesKnownLocationsTrackingViewsAndWorkoutRr() {
        // 1. RoutesDatabaseManager: real SQLite BEFORE INSERT RAISE(IGNORE) forces insert() == -1L
        val routesMgr = RoutesDatabaseManager.getInstance(app)
        val routesDb = routesMgr.getDatabase()
        routesDb.execSQL(
            "CREATE TRIGGER fail_route_insert BEFORE INSERT ON ${RouteContract.TABLE_ROUTES} " +
                "BEGIN SELECT RAISE(IGNORE); END"
        )
        try {
            try {
                routesMgr.insertRoute(
                    summary = RouteSummary(
                        id = -1L,
                        externalId = "ext-fail",
                        name = "Fail Route",
                        description = "",
                        isSelected = false,
                        distance = 1000.0,
                        elevationGain = 10.0,
                        bSportType = BSportType.BIKE,
                        source = RouteSource.LOCAL_GPX,
                        clusterId = -1L,
                    ),
                    path = listOf(PathPoint(distance = 0.0, latLng = LatLng(48.0, 9.0), altitude = 300.0)),
                )
                fail("Expected SQLiteException on failed route insert")
            } catch (_: SQLiteException) {
                // expected
            }
            assertEquals(0, countTableRows(routesDb, RouteContract.TABLE_ROUTES))
            assertEquals(0, countTableRows(routesDb, RouteContract.TABLE_ROUTE_POINTS))
        } finally {
            routesDb.execSQL("DROP TRIGGER IF EXISTS fail_route_insert")
        }

        // 2. KnownLocationsDatabaseManager: insert returning -1L must return null (no ghost MyLocation(-1))
        val locMgr = KnownLocationsDatabaseManager.getInstance(app)
        val mockLocDb = mockk<SQLiteDatabase>(relaxed = true)
        every { mockLocDb.isOpen } returns true
        every { mockLocDb.insert(any(), any(), any()) } returns -1L
        locMgr.setDatabaseForTesting(mockLocDb)
        assertNull(
            locMgr.addNewLocation(
                "Ghost", 300.0, 100, 48.0, 9.0,
                ExtremaType.START, false, ElevationSource.LEGACY_RAW, 1
            )
        )

        // 3. TrackingViewsDefaultLayoutSeeder: view insert -1L must return -1L without inserting orphan rows
        val mockTvDb = mockk<SQLiteDatabase>(relaxed = true)
        every { mockTvDb.insert(TrackingViewsDbHelper.VIEWS_TABLE, null, any()) } returns -1L
        val rowData = listOf(TrackingViewsDbHelper.RowData(SensorType.HR, ViewSize.LARGE, 1, 1))
        val viewId = TrackingViewsDefaultLayoutSeeder.addDefaultTab(
            mockTvDb, ActivityType.GENERIC_HR, "Test", 1,
            showLapButton = true, showMap = false, showLiveSegments = false,
            showLiveClimbs = false, showNavigationHints = false,
            showBikeBell = false, showRadarLight = false, showMmpCurve = false,
            rowDataList = rowData,
        )
        assertEquals(-1L, viewId)
        verify(exactly = 0) { mockTvDb.insert(TrackingViewsDbHelper.ROWS_TABLE, any(), any()) }

        // 4. WorkoutRrDatabaseManager: real SQLite BEFORE INSERT RAISE(IGNORE) forces executeInsert() == -1L
        val rrMgr = WorkoutRrDatabaseManager.getInstance(app)
        val rrDb = rrMgr.database
        rrDb.execSQL(
            "CREATE TRIGGER fail_rr_insert BEFORE INSERT ON ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                "BEGIN SELECT RAISE(IGNORE); END"
        )
        try {
            try {
                rrMgr.insertIntervals(
                    listOf(
                        WorkoutRrInterval(
                            workoutId = 1L,
                            beatIndex = 0,
                            beatTimestampMs = 1000L,
                            rrMs = 800.0f,
                            artifactFlag = 0,
                            gapBeats = 0,
                        )
                    )
                )
                fail("Expected SQLiteException when RR executeInsert returns -1L")
            } catch (_: SQLiteException) {
                // expected
            }
            assertEquals(0, countTableRows(rrDb, WorkoutRrDbHelper.TABLE_WORKOUT_RR))
        } finally {
            rrDb.execSQL("DROP TRIGGER IF EXISTS fail_rr_insert")
        }
    }

    @Test
    @Tst("TST-STB-064.4")
    fun testNullSentinelsCorruptPolylineAndMathGuards() {
        // 1. RoutesDatabaseManager: SQL NULL cluster_id must map to -1L, never 0L
        val routesMgr = RoutesDatabaseManager.getInstance(app)
        val routesDb = routesMgr.getDatabase()
        routesDb.execSQL(
            "INSERT INTO ${RouteContract.TABLE_ROUTES} " +
                "(${RouteContract.COLUMN_EXTERNAL_ID}, ${RouteContract.COLUMN_NAME}, ${RouteContract.COLUMN_CLUSTER_ID}) " +
                "VALUES ('null_cluster_ext', 'Null Cluster Route', NULL)"
        )
        routesDb.query(
            RouteContract.TABLE_ROUTES, null,
            "${RouteContract.COLUMN_EXTERNAL_ID}=?", arrayOf("null_cluster_ext"), null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(-1L, routesMgr.mapCursorToRouteSummary(c).clusterId)
        }

        // 2. ClusterPreviewStationCache: corrupt/truncated polylines must degrade without crash
        val cache = ClusterPreviewStationCache()
        assertTrue(cache.getOrCompute(10L, listOf("~", "???", "invalid_truncated_~")).isEmpty())
        assertTrue(cache.getOrCompute(-1L, listOf("~", "???")).isEmpty())

        // 3. WorkoutClusterDatabaseManager: SQL NULL COLUMN_NAME must not throw NPE
        val clusterCursor = MatrixCursor(
            arrayOf(
                BaseColumns._ID,
                WorkoutClusterContract.COLUMN_NAME,
                WorkoutClusterContract.COLUMN_PROBABLE_SPORT_ID,
                WorkoutClusterContract.COLUMN_START_LAT,
                WorkoutClusterContract.COLUMN_START_LNG,
                WorkoutClusterContract.COLUMN_END_LAT,
                WorkoutClusterContract.COLUMN_END_LNG,
                WorkoutClusterContract.COLUMN_MAX_DISP_LAT,
                WorkoutClusterContract.COLUMN_MAX_DISP_LNG,
                WorkoutClusterContract.COLUMN_REF_DISTANCE,
                WorkoutClusterContract.COLUMN_HIT_COUNT,
                WorkoutClusterContract.COLUMN_SPORT_TYPE,
            )
        )
        clusterCursor.addRow(arrayOf<Any?>(5L, null, 1L, 48.0, 9.0, 48.1, 9.1, 48.05, 9.05, 5000.0, 3, "BIKE"))
        assertTrue(clusterCursor.moveToFirst())
        assertEquals("", WorkoutClusterDatabaseManager.mapCursorToCluster(clusterCursor).name)
        clusterCursor.close()

        // 4. WorkoutClusterSimilarityMath: zero/negative/NaN tolerances must return finite scores
        val rZero = WorkoutClusterSimilarityMath.computeDistanceRatio(1200.0, 1000.0, 0.0)
        val rNeg = WorkoutClusterSimilarityMath.computeDistanceRatio(1200.0, 1000.0, -0.5)
        val rNan = WorkoutClusterSimilarityMath.computeDistanceRatio(1200.0, 1000.0, Double.NaN)
        assertTrue(rZero.isFinite() && rZero > 0.0)
        assertTrue(rNeg.isFinite() && rNeg > 0.0)
        assertTrue(rNan.isFinite() && rNan > 0.0)

        // 5. KnownLocationsGeometryMath: antipodal coordinates must return finite LatLng
        val eqMid = KnownLocationsGeometryMath.interpolateGeodesic(LatLng(0.0, 0.0), LatLng(0.0, 180.0), 0.5)
        assertTrue("Equatorial antipodal lat must be finite", eqMid.latitude.isFinite())
        assertTrue("Equatorial antipodal lng must be finite", eqMid.longitude.isFinite())

        val poleMid = KnownLocationsGeometryMath.interpolateGeodesic(LatLng(90.0, 0.0), LatLng(-90.0, 0.0), 0.5)
        assertTrue("Polar antipodal lat must be finite", poleMid.latitude.isFinite())
        assertTrue("Polar antipodal lng must be finite", poleMid.longitude.isFinite())
    }

    // ---------------------------------------------------------------------------------------------
    // TST-STB-064.5 (G-08): Divider-synced moveSensorField, numeric MAX(CAST), INNER JOIN, Equipment, Photos
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-064.5")
    fun testMoveSensorField_validatesTargetAndShiftsConsecutiveSectionDividersCollisionFree() {
        val tvMgr = TrackingViewsDatabaseManager.getInstance(app)
        val db = tvMgr.database

        // Create clean test view with 4 rows and consecutive dividers at Row 2 ("Sec2") and Row 3 ("Sec3")
        val viewId = insertTrackingView(db, ActivityType.BIKE_POWER, "DividerTest", 99)
        val f1 = insertTrackingField(db, viewId, 1, 1, SensorType.SPEED_mps)
        val f2 = insertTrackingField(db, viewId, 2, 1, SensorType.HR)
        val f3 = insertTrackingField(db, viewId, 3, 1, SensorType.POWER)
        val f4 = insertTrackingField(db, viewId, 4, 1, SensorType.CADENCE)
        insertDivider(db, viewId, 2, "Sec2")
        insertDivider(db, viewId, 3, "Sec3")

        // 1. Invalid targetRow < 1 or targetCol == 0 must be a safe no-op
        tvMgr.moveSensorField(f1, 0, 1)
        tvMgr.moveSensorField(f1, -2, 1)
        tvMgr.moveSensorField(f1, 2, 0)
        assertEquals(mapOf(2 to "Sec2", 3 to "Sec3"), queryDividers(db, viewId))

        // 2. New-row insertion (targetCol = -1 at Row 2): BOTH consecutive dividers must shift 2->3 and 3->4 without wipe!
        tvMgr.moveSensorField(f4, 2, -1)
        assertEquals(
            "Consecutive dividers must shift collision-free on new-row insertion",
            mapOf(3 to "Sec2", 4 to "Sec3"),
            queryDividers(db, viewId),
        )

        // 3. Origin-row collapse: move sole field f1 (Row 1) onto Row 4 Col 2 -> Row 1 collapses, Sec2 3->2, Sec3 4->3!
        tvMgr.moveSensorField(f1, 4, 2)
        assertEquals(
            "Consecutive dividers must shift collision-free on origin-row collapse",
            mapOf(2 to "Sec2", 3 to "Sec3"),
            queryDividers(db, viewId),
        )

        // 4. normalizeGrid gap collapse with consecutive dividers (rows 1, 3, 4; dividers at 3 and 4 -> remap to 2 and 3)
        val gapViewId = insertTrackingView(db, ActivityType.RUN_SPEED_AND_CADENCE, "GapNormTest", 98)
        insertTrackingField(db, gapViewId, 1, 1, SensorType.SPEED_mps)
        insertTrackingField(db, gapViewId, 3, 1, SensorType.HR)
        insertTrackingField(db, gapViewId, 4, 1, SensorType.CADENCE)
        insertDivider(db, gapViewId, 3, "GapA")
        insertDivider(db, gapViewId, 4, "GapB")
        TrackingViewsGridMutationHelper.normalizeGrid(db, gapViewId)
        assertEquals(mapOf(2 to "GapA", 3 to "GapB"), queryDividers(db, gapViewId))

        // 5. Sibling insertSensorFieldAt(colNr = -1) must also shift consecutive dividers collision-free
        val insViewId = insertTrackingView(db, ActivityType.BIKE_POWER, "InsertDividerTest", 97)
        insertTrackingField(db, insViewId, 1, 1, SensorType.SPEED_mps)
        insertTrackingField(db, insViewId, 2, 1, SensorType.HR)
        insertTrackingField(db, insViewId, 3, 1, SensorType.CADENCE)
        insertDivider(db, insViewId, 2, "InsSec2")
        insertDivider(db, insViewId, 3, "InsSec3")
        tvMgr.insertSensorFieldAt(
            insViewId, 2, -1, SensorType.POWER, ViewSize.NORMAL, null, FilterType.INSTANTANEOUS, 1.0
        )
        assertEquals(
            "insertSensorFieldAt(colNr=-1) must preserve consecutive dividers without UNIQUE REPLACE wipe",
            mapOf(3 to "InsSec2", 4 to "InsSec3"),
            queryDividers(db, insViewId),
        )

        // Unused local sanity check
        assertTrue(f2 > 0L && f3 > 0L)
    }

    @Test
    @Tst("TST-STB-064.5")
    fun testClusterStatsNumericMax_mmpInnerJoin_equipmentIntegrity_andDbFirstPhotoDeletion() {
        // 1. Numeric MAX(CAST(strftime('%s', timeStart) AS INTEGER)): 2025 (1735689600) > 2001 (999999999)
        val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(app)
        val sumDb = summariesMgr.database
        insertSummaryRow(sumDb, "w_2001", finished = 1, clusterId = 7L, timeStart = "2001-09-09 01:46:39")
        val w2025 = insertSummaryRow(sumDb, "w_2025", finished = 1, clusterId = 7L, timeStart = "2025-01-01 00:00:00")
        val stats = summariesMgr.getWorkoutClusterStats(7L)
        assertEquals(1_735_689_600L, stats.lastHitTimestampS)

        // 2. WorkoutMmpBenchmarkQueries INNER JOIN excludes orphan ExtremumValues lacking parent summary
        summariesMgr.updateExtremaValue(sumDb, w2025, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 820.0, null)
        summariesMgr.updateExtremaValue(sumDb, 888_888L, SensorType.POWER_PEAK_5S, ExtremaType.MAX, 1450.0, null)
        val benchmarks = WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(sumDb, MmpPrReferenceWindow.ALL_TIME)
        assertEquals("Orphan extrema must be excluded by INNER JOIN", 820.0, benchmarks[5] ?: 0.0, 0.01)

        // 3. EquipmentDbHelper: Retired IS NULL parity, 64-bit long ID, and observer notifications
        val eqDbHelper = EquipmentDbHelper.getInstance(app)
        val eqDb = eqDbHelper.writableDatabase
        eqDb.execSQL(
            "INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (${EquipmentDbHelper.C_ID}, ${EquipmentDbHelper.NAME}, " +
                "${EquipmentDbHelper.SPORT_TYPE}, ${EquipmentDbHelper.RETIRED}, ${EquipmentDbHelper.STRAVA_ID}) " +
                "VALUES (3000000001, 'BigIdBike', 'BIKE', NULL, 'g123')"
        )
        eqDb.execSQL(
            "INSERT INTO ${EquipmentDbHelper.LINKS} (${EquipmentDbHelper.EQUIPMENT_ID}, ${EquipmentDbHelper.ANT_DEVICE_ID}, " +
                "${EquipmentDbHelper.WHEEL_POSITION}) VALUES (3000000001, 42, 'FRONT')"
        )
        assertEquals(
            "Equipment with Retired IS NULL must be treated as active",
            WheelPosition.FRONT,
            eqDbHelper.getWheelPositionForDevice(42L),
        )
        assertEquals(
            "64-bit EQUIPMENT_ID > Int.MAX_VALUE must not truncate",
            listOf("BigIdBike"),
            eqDbHelper.getLinkedEquipmentFromDeviceId(42L),
        )

        val notifyCount = AtomicInteger(0)
        val listener = object : EquipmentMutationNotifier.Listener {
            override fun onEquipmentLinksChanged(deviceId: Long?) {
                notifyCount.incrementAndGet()
            }
        }
        EquipmentMutationNotifier.registerListener(listener)
        try {
            eqDbHelper.setEquipmentRetired(3_000_000_001L, true)
            assertEquals("setEquipmentRetired must notify observers", 1, notifyCount.get())
            val unlinked = eqDbHelper.unlinkAllStravaEquipment()
            assertEquals(1, unlinked)
            assertEquals("unlinkAllStravaEquipment must notify observers", 2, notifyCount.get())
        } finally {
            EquipmentMutationNotifier.unregisterListener(listener)
        }

        // 4. deletePhotosForWorkout: DB rows deleted BEFORE physical photo files
        val photoWorkoutId = w2025
        val photoDir = File(app.filesDir, "workout_photos/$photoWorkoutId").apply { mkdirs() }
        val photoFile = File(photoDir, "p1.jpg").apply { writeText("jpeg-bytes") }
        summariesMgr.insertPhoto(photoWorkoutId, photoFile.absolutePath, 1_000L, null, null, null)

        val failingDb = mockk<SQLiteDatabase>(relaxed = true)
        every { failingDb.isOpen } returns true
        every {
            failingDb.delete(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, any(), any())
        } throws SQLiteFullException("disk full")
        summariesMgr.setDatabaseForTesting(failingDb)
        try {
            summariesMgr.deletePhotosForWorkout(photoWorkoutId)
            fail("Expected SQLiteFullException")
        } catch (_: SQLiteFullException) {
            // expected
        }
        assertTrue("Physical photo file MUST survive when DB delete fails", photoFile.exists())

        summariesMgr.setDatabaseForTesting(sumDb)
        assertTrue(summariesMgr.deletePhotosForWorkout(photoWorkoutId))
        assertFalse("Physical photo file must be deleted after DB rows succeed", photoFile.exists())
        assertTrue(summariesMgr.getPhotosForWorkout(photoWorkoutId).isEmpty())
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun insertSummaryRow(
        db: SQLiteDatabase,
        baseFileName: String,
        finished: Int?,
        clusterId: Long = -1L,
        timeStart: String = "2026-12-30 08:00:00",
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.WORKOUT_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.CLUSTER_ID, clusterId)
            if (finished != null) put(WorkoutSummaries.FINISHED, finished) else putNull(WorkoutSummaries.FINISHED)
        }
        return db.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    private fun queryFinishedFlag(db: SQLiteDatabase, workoutId: Long): Int {
        db.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.FINISHED),
            "${WorkoutSummaries.C_ID}=?",
            arrayOf(workoutId.toString()),
            null, null, null,
        ).use { c ->
            assertTrue(c.moveToFirst())
            return c.getInt(0)
        }
    }

    private fun createFullCropSampleTable(db: SQLiteDatabase, quotedTable: String) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $quotedTable (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "time DATETIME DEFAULT CURRENT_TIMESTAMP, " +
                "DISTANCE_m REAL, TIME_TOTAL INTEGER, TIME_ACTIVE INTEGER, " +
                "ASCENT REAL, DESCENT REAL, CALORIES INTEGER, LINE_DISTANCE_m REAL, " +
                "LAP_NR INTEGER, LATITUDE REAL, LONGITUDE REAL)"
        )
    }

    @Suppress("LongParameterList")
    private fun insertCropSampleRow(
        db: SQLiteDatabase,
        quotedTable: String,
        dist: Double?,
        timeTotal: Long?,
        timeActive: Long?,
        ascent: Double?,
        descent: Double?,
        calories: Long?,
        lineDist: Double?,
        lapNr: Int?,
        lat: Double?,
        lon: Double?,
    ) {
        val cv = ContentValues().apply {
            if (dist != null) put("DISTANCE_m", dist) else putNull("DISTANCE_m")
            if (timeTotal != null) put("TIME_TOTAL", timeTotal) else putNull("TIME_TOTAL")
            if (timeActive != null) put("TIME_ACTIVE", timeActive) else putNull("TIME_ACTIVE")
            if (ascent != null) put("ASCENT", ascent) else putNull("ASCENT")
            if (descent != null) put("DESCENT", descent) else putNull("DESCENT")
            if (calories != null) put("CALORIES", calories) else putNull("CALORIES")
            if (lineDist != null) put("LINE_DISTANCE_m", lineDist) else putNull("LINE_DISTANCE_m")
            if (lapNr != null) put("LAP_NR", lapNr) else putNull("LAP_NR")
            if (lat != null) put("LATITUDE", lat) else putNull("LATITUDE")
            if (lon != null) put("LONGITUDE", lon) else putNull("LONGITUDE")
        }
        db.insertOrThrow(quotedTable, null, cv)
    }

    private fun countTableRows(db: SQLiteDatabase, quotedTable: String): Int {
        db.rawQuery("SELECT COUNT(*) FROM $quotedTable", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun insertTrackingView(db: SQLiteDatabase, type: ActivityType, name: String, layoutNr: Int): Long {
        val cv = ContentValues().apply {
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, type.name)
            put(TrackingViewsDbHelper.NAME, name)
            put(TrackingViewsDbHelper.LAYOUT_NR, layoutNr)
        }
        return db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, cv)
    }

    private fun insertTrackingField(db: SQLiteDatabase, viewId: Long, rowNr: Int, colNr: Int, sensor: SensorType): Long {
        val cv = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, viewId)
            put(TrackingViewsDbHelper.ROW_NR, rowNr)
            put(TrackingViewsDbHelper.COL_NR, colNr)
            put(TrackingViewsDbHelper.SENSOR_TYPE, sensor.name)
            put(TrackingViewsDbHelper.VIEW_SIZE, ViewSize.NORMAL.name)
        }
        return db.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, cv)
    }

    private fun insertDivider(db: SQLiteDatabase, viewId: Long, rowNr: Int, title: String) {
        val cv = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, viewId)
            put(TrackingViewsDbHelper.ROW_NR, rowNr)
            put(TrackingViewsDbHelper.TITLE, title)
        }
        db.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, cv)
    }

    private fun queryDividers(db: SQLiteDatabase, viewId: Long): Map<Int, String> {
        val result = LinkedHashMap<Int, String>()
        db.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE),
            "${TrackingViewsDbHelper.VIEW_ID}=?",
            arrayOf(viewId.toString()),
            null, null,
            "${TrackingViewsDbHelper.ROW_NR} ASC",
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getInt(0)] = c.getString(1) ?: ""
            }
        }
        return result
    }
}
