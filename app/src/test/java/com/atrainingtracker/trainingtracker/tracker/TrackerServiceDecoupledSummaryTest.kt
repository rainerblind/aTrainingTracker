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

package com.atrainingtracker.trainingtracker.tracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Real-SQLite unit tests verifying decoupled summary telemetry updates in
 * [WorkoutRepository.recordLiveSample], post-commit [LiveWorkoutCardStateStore] updates,
 * and rate-limited failure logging (`REQ-TRK-051.2`, `REQ-PRO-143.1`, `REQ-PRO-143.4`,
 * `TST-TRK-051.2`, `TST-PRO-142.1`).
 */
@RunWith(RobolectricTestRunner::class)
class TrackerServiceDecoupledSummaryTest {

    private lateinit var context: Context
    private lateinit var samplesDb: SQLiteDatabase
    private lateinit var summariesDb: SQLiteDatabase
    private lateinit var repository: WorkoutRepository

    private val baseFileName = "2026-11-03_140000"
    private val tableName = "\"$baseFileName\""
    private val workoutId = 42L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        LiveWorkoutCardStateStore.Default.clear()
        WorkoutRepository.resetForTesting(null)

        samplesDb = RealSqliteTestHelper.createInMemoryDatabase()
        samplesDb.execSQL(
            "CREATE TABLE $tableName (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "TIME text null, " +
                "TIME_TOTAL int null, " +
                "TIME_ACTIVE int null, " +
                "DISTANCE_TOTAL double null" +
                ");"
        )

        summariesDb = RealSqliteTestHelper.createInMemoryDatabase()
        summariesDb.execSQL(
            "CREATE TABLE ${WorkoutSummaries.TABLE} (" +
                "${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY, " +
                "${WorkoutSummaries.TIME_TOTAL_s} INTEGER, " +
                "${WorkoutSummaries.TIME_ACTIVE_s} INTEGER, " +
                "${WorkoutSummaries.DISTANCE_TOTAL_m} REAL, " +
                "${WorkoutSummaries.SPEED_AVERAGE_mps} REAL" +
                ");"
        )
        summariesDb.execSQL(
            "INSERT INTO ${WorkoutSummaries.TABLE} " +
                "(${WorkoutSummaries.C_ID}, ${WorkoutSummaries.TIME_TOTAL_s}, ${WorkoutSummaries.TIME_ACTIVE_s}, " +
                "${WorkoutSummaries.DISTANCE_TOTAL_m}, ${WorkoutSummaries.SPEED_AVERAGE_mps}) " +
                "VALUES ($workoutId, 0, 0, 0.0, 0.0);"
        )

        val mockSamplesManager = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        every { mockSamplesManager.database } returns samplesDb
        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesManager
        every { WorkoutSamplesDatabaseManager.getTableName(any()) } answers { callOriginal() }

        val mockSummariesManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        every { mockSummariesManager.database } returns summariesDb
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesManager

        repository = WorkoutRepository.getInstance(context)
    }

    @After
    fun tearDown() {
        LiveWorkoutCardStateStore.Default.clear()
        WorkoutRepository.resetForTesting(null)
        RealSqliteTestHelper.cleanupDatabase(samplesDb)
        RealSqliteTestHelper.cleanupDatabase(summariesDb)
        unmockkAll()
    }

    @Test
    @Tst("TST-PRO-142.1", "TST-TRK-051.2")
    fun testRecordLiveSample_whenSampleInsertFailsUnrecoverably_commitsDecoupledSummaryAndUpdatesLiveStorePostCommit() {
        // Install a real SQLite BEFORE INSERT trigger simulating an unrecoverable insert failure (SQLITE_ABORT)
        samplesDb.execSQL(
            "CREATE TRIGGER fail_sample_insert BEFORE INSERT ON $tableName " +
                "BEGIN SELECT RAISE(ABORT, 'simulated disk full'); END;"
        )
        LiveWorkoutCardStateStore.Default.onSessionStarted(workoutId, isPaused = false)

        val samplingValues = ContentValues().apply {
            put("TIME_TOTAL", 120)
            put("TIME_ACTIVE", 115)
            put("DISTANCE_TOTAL", 850.5)
        }
        val summaryValues = ContentValues().apply {
            put(WorkoutSummaries.TIME_TOTAL_s, 120)
            put(WorkoutSummaries.TIME_ACTIVE_s, 115)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 850.5)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 7.39)
        }

        val failures = mutableListOf<String>()
        val inserted = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = samplingValues,
            summaryValues = summaryValues,
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = mapOf("TIME_TOTAL" to SensorValueType.INTEGER),
            onSampleFailure = { msg, _ -> failures.add(msg) }
        )

        assertFalse("Sample insert must report false on unrecoverable trigger failure", inserted)
        assertTrue("Failure callback must be notified", failures.isNotEmpty())

        // Samples table transaction rolled back (0 rows)
        samplesDb.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Failed sample insert must not commit partial rows", 0, cursor.getInt(0))
        }

        // Decoupled summary transaction MUST still commit telemetry to WorkoutSummaries
        summariesDb.rawQuery(
            "SELECT ${WorkoutSummaries.TIME_TOTAL_s}, ${WorkoutSummaries.TIME_ACTIVE_s}, " +
                "${WorkoutSummaries.DISTANCE_TOTAL_m} FROM ${WorkoutSummaries.TABLE} " +
                "WHERE ${WorkoutSummaries.C_ID} = $workoutId",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(120, cursor.getInt(0))
            assertEquals(115, cursor.getInt(1))
            assertEquals(850.5, cursor.getDouble(2), 1e-6)
        }

        // Live card state updated post-commit
        val snapshot = LiveWorkoutCardStateStore.Default.snapshot.value
        assertNotNull(snapshot)
        assertEquals(115L, snapshot?.activeTimeSec)
        assertEquals(120L, snapshot?.totalTimeSec)
        assertEquals(850.5, snapshot?.distanceM ?: 0.0, 1e-6)
    }

    @Test
    @Tst("TST-PRO-142.1", "TST-PRO-142.4")
    fun testRecordLiveSample_publishesLiveCardSnapshotStrictlyAfterTransactionsCommit() {
        LiveWorkoutCardStateStore.Default.onSessionStarted(workoutId, isPaused = false)

        var observedEmissionCount = 0
        var observedSamplesInTx = true
        var observedSummariesInTx = true
        val collectorJob = Job()
        val collectorScope = CoroutineScope(Dispatchers.Unconfined + collectorJob)
        collectorScope.launch {
            LiveWorkoutCardStateStore.Default.snapshot.collect { snap ->
                if (snap != null) {
                    observedEmissionCount++
                    observedSamplesInTx = samplesDb.inTransaction()
                    observedSummariesInTx = summariesDb.inTransaction()
                }
            }
        }

        val samplingValues = ContentValues().apply {
            put("TIME_TOTAL", 60)
            put("TIME_ACTIVE", 58)
            put("DISTANCE_TOTAL", 400.0)
        }
        val summaryValues = ContentValues().apply {
            put(WorkoutSummaries.TIME_TOTAL_s, 60)
            put(WorkoutSummaries.TIME_ACTIVE_s, 58)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 400.0)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 6.89)
        }

        try {
            val inserted = repository.recordLiveSample(
                baseFileName = baseFileName,
                workoutId = workoutId,
                samplingValues = samplingValues,
                summaryValues = summaryValues,
                extremaUpdates = emptyList(),
                streamIncrement = null,
                name2Type = emptyMap()
            )

            assertTrue("Valid sample must insert cleanly", inserted)
            assertEquals("Live card snapshot must emit once", 1, observedEmissionCount)
            assertFalse(
                "samplesDb transaction MUST be closed before LiveWorkoutCardStateStore emits",
                observedSamplesInTx
            )
            assertFalse(
                "summariesDb transaction MUST be closed before LiveWorkoutCardStateStore emits",
                observedSummariesInTx
            )
        } finally {
            collectorJob.cancel()
        }

        samplesDb.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        val snapshot = LiveWorkoutCardStateStore.Default.snapshot.value
        assertNotNull(snapshot)
        assertEquals(58L, snapshot?.activeTimeSec)
        assertEquals(400.0, snapshot?.distanceM ?: 0.0, 1e-6)
    }

    @Test
    @Tst("TST-PRO-142.1")
    fun testShouldLogSampleInsertFailure_rateLimitingPolicy() {
        assertTrue("Burst 1 must be logged", TrackerService.shouldLogSampleInsertFailure(1))
        assertTrue("Burst 2 must be logged", TrackerService.shouldLogSampleInsertFailure(2))
        assertTrue("Burst 3 must be logged", TrackerService.shouldLogSampleInsertFailure(3))

        assertFalse("4 must be throttled", TrackerService.shouldLogSampleInsertFailure(4))
        assertFalse("59 must be throttled", TrackerService.shouldLogSampleInsertFailure(59))

        assertTrue("Interval 60 must be logged", TrackerService.shouldLogSampleInsertFailure(60))
        assertFalse("61 must be throttled", TrackerService.shouldLogSampleInsertFailure(61))
        assertTrue("Interval 120 must be logged", TrackerService.shouldLogSampleInsertFailure(120))

        assertFalse("0 must not be logged", TrackerService.shouldLogSampleInsertFailure(0))
        assertFalse("-1 must not be logged", TrackerService.shouldLogSampleInsertFailure(-1))
    }

    @Test
    @Tst("TST-PRO-142.1")
    fun testQuoteAndUnquoteSqlColumnIdentifier_roundTrip() {
        val simple = "SPEED"
        val quotedSimple = TrackerService.quoteSqlColumnIdentifier(simple)
        assertEquals("\"SPEED\"", quotedSimple)
        assertEquals(simple, TrackerService.unquoteSqlColumnIdentifier(quotedSimple))

        val complex = "HR (Rainer's \"Sensor\")"
        val quotedComplex = TrackerService.quoteSqlColumnIdentifier(complex)
        assertEquals("\"HR (Rainer's \"\"Sensor\"\")\"", quotedComplex)
        assertEquals(complex, TrackerService.unquoteSqlColumnIdentifier(quotedComplex))
    }
}
