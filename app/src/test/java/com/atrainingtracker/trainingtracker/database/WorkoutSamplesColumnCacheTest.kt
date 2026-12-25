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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.SensorValueType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.migration.OrphanDataDiagnosticHelper
import com.atrainingtracker.trainingtracker.repositories.MergedRowUpdate
import com.atrainingtracker.trainingtracker.repositories.MultisportLapSamplesRepositoryHelper
import com.atrainingtracker.trainingtracker.repositories.MultisportLapTransitionWindow
import com.atrainingtracker.trainingtracker.repositories.WorkoutSensorMergeRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Real-SQLite Robolectric tests for [WorkoutSamplesColumnCache],
 * [WorkoutSamplesDatabaseManager], and [WorkoutRepository.recordLiveSample] proactive
 * pre-INSERT column provisioning (`REQ-DAT-054`, `TST-DAT-054`, `ATT-10720`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutSamplesColumnCacheTest {

    private lateinit var context: Context
    private lateinit var samplesManager: WorkoutSamplesDatabaseManager
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var repository: WorkoutRepository
    private var workoutId: Long = 1L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutRepository.resetForTesting(null)
        WorkoutSensorMergeRepository.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)

        samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        repository = WorkoutRepository.getInstance(context)

        val summaryInit = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-19_070000")
            put(WorkoutSummaries.FINISHED, 0)
        }
        workoutId = summariesManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, summaryInit)
    }

    @After
    fun tearDown() {
        try {
            unmockkStatic(SqliteSchemaUtils::class)
        } catch (e: RuntimeException) {
            System.err.println("Ignored teardown unmockkStatic error: ${e.message}")
        }
        WorkoutRepository.resetForTesting(null)
        WorkoutSensorMergeRepository.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
    }

    @Test
    @Tst("TST-DAT-054.1")
    fun testCreateNewTableAndRecordLiveSample_proactivelyProvisionsDynamicColumnsWithoutPragmaOrExceptions() {
        val baseFileName = "2026-12-19_070000"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        mockkStatic(SqliteSchemaUtils::class)
        samplesManager.createNewTable(baseFileName, listOf(SensorType.TIME_TOTAL, SensorType.HR))

        val initialCached = samplesManager.getCachedTableColumnsForTesting(tableName)
        assertNotNull(initialCached)
        assertTrue(initialCached!!.contains("TIME_TOTAL"))
        assertTrue(initialCached.contains("HR"))

        val dynamicName2Type = mapOf(
            "TIME_TOTAL" to SensorValueType.INTEGER,
            "ALTITUDE_att_fused" to SensorValueType.DOUBLE,
            "\"VERTICAL_SPEED (Vertical speed and slope)\"" to SensorValueType.DOUBLE,
            "\"RADAR_CLOSEST_DISTANCE_m (RearVue8)\"" to SensorValueType.DOUBLE,
            "\"HR (Rainer's HRM)\"" to SensorValueType.INTEGER,
            "\"POWER (Stage's \"\"Pro\"\" v2.1)\"" to SensorValueType.DOUBLE
        )

        // Tick 1: 5 dynamic fused and device-qualified columns appear simultaneously
        val tick1 = ContentValues().apply {
            put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, "2026-12-19 07:00:01")
            put("TIME_TOTAL", 1)
            put("ALTITUDE_att_fused", 512.4)
            put("\"VERTICAL_SPEED (Vertical speed and slope)\"", 0.42)
            put("\"RADAR_CLOSEST_DISTANCE_m (RearVue8)\"", 48.5)
            put("\"HR (Rainer's HRM)\"", 142)
            put("\"POWER (Stage's \"\"Pro\"\" v2.1)\"", 265.0)
        }
        val summaryValues = ContentValues().apply {
            put(WorkoutSummaries.TIME_TOTAL_s, 1)
        }
        val failures = mutableListOf<String>()
        val inserted1 = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = tick1,
            summaryValues = summaryValues,
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = dynamicName2Type,
            onSampleFailure = { msg, ex -> failures.add("$msg: ${ex?.message}") }
        )
        assertTrue("Tick 1 must succeed: $failures", inserted1)
        assertTrue("Zero failure callbacks expected: $failures", failures.isEmpty())

        // Tick 2: steady-state tick with same columns (including case-insensitive column key)
        val tick2 = ContentValues().apply {
            put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, "2026-12-19 07:00:02")
            put("TIME_TOTAL", 2)
            put("altitude_att_fused", 513.1)
            put("\"VERTICAL_SPEED (Vertical speed and slope)\"", 0.55)
            put("\"RADAR_CLOSEST_DISTANCE_m (RearVue8)\"", 32.0)
            put("\"HR (Rainer's HRM)\"", 146)
            put("\"POWER (Stage's \"\"Pro\"\" v2.1)\"", 272.5)
        }
        val inserted2 = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = tick2,
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 2) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = dynamicName2Type,
            onSampleFailure = { msg, ex -> failures.add("$msg: ${ex?.message}") }
        )
        assertTrue("Tick 2 must succeed: $failures", inserted2)
        assertTrue("Zero failure callbacks expected: $failures", failures.isEmpty())

        // Because createNewTable seeded the cache and ensureColumnsForInsert provisioned columns
        // before insertOrThrow, handleMissingColumns never ran and PRAGMA table_info was called 0 times.
        verify(exactly = 0) { SqliteSchemaUtils.getTableColumnNames(any(), any()) }

        // Verify persisted rows and exact values in SQLite
        samplesManager.database.rawQuery(
            "SELECT TIME_TOTAL, ALTITUDE_att_fused, \"VERTICAL_SPEED (Vertical speed and slope)\", " +
                "\"RADAR_CLOSEST_DISTANCE_m (RearVue8)\", \"HR (Rainer's HRM)\", \"POWER (Stage's \"\"Pro\"\" v2.1)\" " +
                "FROM $tableName ORDER BY _id ASC",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals(512.4, cursor.getDouble(1), 0.001)
            assertEquals(0.42, cursor.getDouble(2), 0.001)
            assertEquals(48.5, cursor.getDouble(3), 0.001)
            assertEquals(142, cursor.getInt(4))
            assertEquals(265.0, cursor.getDouble(5), 0.001)

            assertTrue(cursor.moveToNext())
            assertEquals(2, cursor.getInt(0))
            assertEquals(513.1, cursor.getDouble(1), 0.001)
            assertEquals(0.55, cursor.getDouble(2), 0.001)
            assertEquals(32.0, cursor.getDouble(3), 0.001)
            assertEquals(146, cursor.getInt(4))
            assertEquals(272.5, cursor.getDouble(5), 0.001)
            assertFalse(cursor.moveToNext())
        }
    }

    @Test
    @Tst("TST-DAT-054.2")
    fun testCrashRecoveryResume_hydratesOnceViaPragmaAndAddsOnlyMissingColumns() {
        val baseFileName = "2026-12-19_071500"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.database.execSQL(
            "CREATE TABLE $tableName (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "time DATETIME DEFAULT CURRENT_TIMESTAMP, " +
                "HR INTEGER, " +
                "ALTITUDE_att_fused REAL)"
        )

        // Simulate process restart with empty in-memory cache
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)
        assertNull(samplesManager.getCachedTableColumnsForTesting(tableName))

        mockkStatic(SqliteSchemaUtils::class)
        val name2Type = mapOf(
            "HR" to SensorValueType.INTEGER,
            "altitude_att_fused" to SensorValueType.DOUBLE,
            "\"PACE_spm (endurance rear)\"" to SensorValueType.DOUBLE
        )

        val tickAfterResume = ContentValues().apply {
            put("HR", 150)
            put("altitude_att_fused", 410.2)
            put("\"PACE_spm (endurance rear)\"", 0.25)
        }
        val inserted1 = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = tickAfterResume,
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 10) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = name2Type
        )
        assertTrue(inserted1)

        // Second post-recovery tick reuses the hydrated cache without another PRAGMA
        val tick2 = ContentValues().apply {
            put("HR", 152)
            put("ALTITUDE_att_fused", 411.0)
            put("\"PACE_spm (endurance rear)\"", 0.24)
        }
        val inserted2 = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = tick2,
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 11) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = name2Type
        )
        assertTrue(inserted2)

        verify(exactly = 1) { SqliteSchemaUtils.getTableColumnNames(any(), tableName) }

        val cachedCols = samplesManager.getCachedTableColumnsForTesting(tableName)
        assertNotNull(cachedCols)
        assertTrue(cachedCols!!.contains("HR"))
        assertTrue(cachedCols.contains("ALTITUDE_att_fused"))
        assertTrue(cachedCols.contains("PACE_spm (endurance rear)"))

        samplesManager.database.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }
    }

    @Test
    @Tst("TST-DAT-054.2")
    fun testMissingTable_doesNotPoisonCacheAndSelfHealsViaHandleMissingColumns() {
        val baseFileName = "2026-12-19_073000"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        val values = ContentValues().apply {
            put("HR", 138)
        }
        val inserted = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = values,
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 5) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = mapOf("HR" to SensorValueType.INTEGER)
        )
        assertTrue("Missing table must self-heal via handleMissingColumns -> createNewTable", inserted)
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(tableName))

        samplesManager.database.rawQuery("SELECT HR FROM $tableName", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(138, cursor.getInt(0))
        }
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testTransactionalRollback_invalidatesTableCacheSoNextInsertReaddsRolledBackColumn() {
        val baseFileName = "2026-12-19_074500"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.createNewTable(baseFileName, listOf(SensorType.TIME_TOTAL))

        val db = samplesManager.database
        db.execSQL(
            "CREATE TRIGGER abort_insert_once BEFORE INSERT ON $tableName " +
                "BEGIN SELECT RAISE(ABORT, 'simulated write failure'); END;"
        )

        val dynamicCol = "\"RADAR_PASSING_DISTANCE_m (RearVue8)\""
        val name2Type = mapOf(
            "TIME_TOTAL" to SensorValueType.INTEGER,
            dynamicCol to SensorValueType.DOUBLE
        )
        val failingValues = ContentValues().apply {
            put("TIME_TOTAL", 1)
            put(dynamicCol, 1.8)
        }
        val insertedFail = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = failingValues,
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 1) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = name2Type
        )
        assertFalse("Triggered insert failure must return false", insertedFail)
        assertNull(
            "Failed/rolled-back transaction must invalidate table column cache",
            samplesManager.getCachedTableColumnsForTesting(tableName)
        )
        assertFalse(
            "Rolled-back ALTER TABLE column must not exist in SQLite",
            SqliteSchemaUtils.hasColumn(db, tableName, "RADAR_PASSING_DISTANCE_m (RearVue8)")
        )

        db.execSQL("DROP TRIGGER abort_insert_once")
        val insertedRetry = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = ContentValues().apply {
                put("TIME_TOTAL", 2)
                put(dynamicCol, 2.1)
            },
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 2) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = name2Type
        )
        assertTrue("Post-rollback retry must re-hydrate, re-add column, and insert cleanly", insertedRetry)
        samplesManager.database.rawQuery("SELECT $dynamicCol FROM $tableName", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2.1, cursor.getDouble(0), 0.001)
        }
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testDeleteWorkoutCloseDatabaseSetDatabaseForTestingAndLapSync_evictAndSyncCacheCleanly() {
        val base1 = "2026-12-19_080000"
        val base2 = "2026-12-19_081500"
        val table1 = WorkoutSamplesDatabaseManager.getTableName(base1)
        val table2 = WorkoutSamplesDatabaseManager.getTableName(base2)

        samplesManager.createNewTable(base1, listOf(SensorType.TIME_TOTAL))
        samplesManager.createNewTable(base2, listOf(SensorType.TIME_TOTAL))
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(table1))
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(table2))

        // Out-of-band lap column addition updates cached entry
        samplesManager.database.execSQL("INSERT INTO $table1 (TIME_TOTAL) VALUES (1)")
        samplesManager.incrementLapNumbersFromSample(base1, 1L)
        assertTrue(samplesManager.getCachedTableColumnsForTesting(table1)!!.contains(SensorType.LAP_NR.name))

        // deleteWorkout evicts only the deleted table
        samplesManager.deleteWorkout(base1)
        assertNull(samplesManager.getCachedTableColumnsForTesting(table1))
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(table2))

        // closeDatabase clears all entries
        samplesManager.closeDatabase()
        assertNull(samplesManager.getCachedTableColumnsForTesting(table2))

        // setDatabaseForTesting also clears entries cleanly
        samplesManager.createNewTable(base2, listOf(SensorType.TIME_TOTAL))
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(table2))
        samplesManager.setDatabaseForTesting(samplesManager.database)
        assertNull(samplesManager.getCachedTableColumnsForTesting(table2))
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testConcurrentEnsureColumnsForInsert_threadSafeUnderParallelWriters() {
        val baseFileName = "2026-12-19_083000"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.createNewTable(baseFileName, listOf(SensorType.TIME_TOTAL))
        val db = samplesManager.database

        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until 4).map { workerIdx ->
                Callable {
                    for (i in 1..10) {
                        val cv = ContentValues().apply {
                            put("TIME_TOTAL", i)
                            put("ALTITUDE_att_fused", 300.0 + i)
                            put("\"HR (Sensor_$workerIdx)\"", 130 + i)
                        }
                        val types = mapOf(
                            "TIME_TOTAL" to SensorValueType.INTEGER,
                            "ALTITUDE_att_fused" to SensorValueType.DOUBLE,
                            "\"HR (Sensor_$workerIdx)\"" to SensorValueType.INTEGER
                        )
                        samplesManager.ensureColumnsForInsert(db, tableName, cv, types)
                    }
                    true
                }
            }
            val futures = pool.invokeAll(tasks, 15, TimeUnit.SECONDS)
            futures.forEach { assertTrue(it.get()) }
        } finally {
            pool.shutdownNow()
        }

        val cached = samplesManager.getCachedTableColumnsForTesting(tableName)!!
        assertTrue(cached.contains("ALTITUDE_att_fused"))
        for (workerIdx in 0 until 4) {
            assertTrue(cached.contains("HR (Sensor_$workerIdx)"))
        }
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testEarlyReturnApplyTransitionWindows_doesNotPoisonCacheWithLapNr() {
        val baseFileName = "2026-12-19_084500"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        // Table without TIME or TIME_TOTAL triggers early return in applyTransitionWindowsToTable
        samplesManager.database.execSQL("CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, HR INTEGER)")
        val probeValues = ContentValues().apply { put("HR", 140) }
        samplesManager.ensureColumnsForInsert(samplesManager.database, tableName, probeValues, null)
        assertFalse(samplesManager.getCachedTableColumnsForTesting(tableName)!!.contains(SensorType.LAP_NR.name))

        val windows = listOf(
            MultisportLapTransitionWindow(
                exitTotalS = 10L,
                enterTotalS = 20L,
                exitEpochS = 100L,
                enterEpochS = 110L,
                hasTransition = true,
                transitionLapNr = 2,
                newLegLapNr = 3
            )
        )
        MultisportLapSamplesRepositoryHelper.applyTransitionWindows(samplesManager, baseFileName, windows)

        assertFalse(
            "Early-return applyTransitionWindows must not poison cache with LAP_NR",
            samplesManager.getCachedTableColumnsForTesting(tableName)!!.contains(SensorType.LAP_NR.name)
        )
        assertFalse(
            "SQLite table must not contain LAP_NR on early return",
            SqliteSchemaUtils.hasColumn(samplesManager.database, tableName, SensorType.LAP_NR.name)
        )
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testRolledBackLapUpdate_doesNotPolluteCacheWithLapNr() {
        val baseFileName = "2026-12-19_090000"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.createNewTable(baseFileName, listOf(SensorType.TIME_TOTAL))
        val db = samplesManager.database
        db.execSQL("INSERT INTO $tableName (TIME_TOTAL) VALUES (1)")
        db.execSQL(
            "CREATE TRIGGER abort_lap_update BEFORE UPDATE ON $tableName " +
                "BEGIN SELECT RAISE(ABORT, 'simulated lap update failure'); END;"
        )

        try {
            samplesManager.incrementLapNumbersFromSample(baseFileName, 1L)
            fail("Expected incrementLapNumbersFromSample to fail and roll back")
        } catch (_: Exception) {
            // Expected rollback
        }
        assertFalse(
            "Rolled-back incrementLapNumbersFromSample must not add LAP_NR to cache",
            samplesManager.getCachedTableColumnsForTesting(tableName)?.contains(SensorType.LAP_NR.name) == true
        )
        assertFalse(SqliteSchemaUtils.hasColumn(db, tableName, SensorType.LAP_NR.name))

        try {
            samplesManager.updateLapNumberForSampleRange(baseFileName, 1L, 1L, 2L)
            fail("Expected updateLapNumberForSampleRange to fail and roll back")
        } catch (_: Exception) {
            // Expected rollback
        }
        assertFalse(
            "Rolled-back updateLapNumberForSampleRange must not add LAP_NR to cache",
            samplesManager.getCachedTableColumnsForTesting(tableName)?.contains(SensorType.LAP_NR.name) == true
        )
        assertFalse(SqliteSchemaUtils.hasColumn(db, tableName, SensorType.LAP_NR.name))
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testExternalDbCloseAndHandleSwap_invalidatesStaleCachedSchemas() {
        val baseFileName = "2026-12-19_091500"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesManager.createNewTable(baseFileName, listOf(SensorType.TIME_TOTAL, SensorType.HR))
        val db1 = samplesManager.database
        assertTrue(samplesManager.getCachedTableColumnsForTesting(tableName)!!.contains("HR"))

        // Simulate DatabaseConnectionManager.quiesceAllDatabases(closeConnections=true) closing db1 directly
        db1.close()
        assertNull(
            "Closing SQLiteDatabase externally must invalidate cached table snapshots",
            samplesManager.getCachedTableColumnsForTesting(tableName)
        )

        // Simulate .db restore onto the reopened handle db2 (where HR column no longer exists)
        val db2 = samplesManager.database
        assertNotSame(db1, db2)
        db2.execSQL("DROP TABLE IF EXISTS $tableName")
        db2.execSQL(
            "CREATE TABLE $tableName (_id INTEGER PRIMARY KEY AUTOINCREMENT, time DATETIME DEFAULT CURRENT_TIMESTAMP, TIME_TOTAL INTEGER)"
        )

        val inserted = repository.recordLiveSample(
            baseFileName = baseFileName,
            workoutId = workoutId,
            samplingValues = ContentValues().apply {
                put("TIME_TOTAL", 10)
                put("HR", 155)
            },
            summaryValues = ContentValues().apply { put(WorkoutSummaries.TIME_TOTAL_s, 10) },
            extremaUpdates = emptyList(),
            streamIncrement = null,
            name2Type = mapOf("HR" to SensorValueType.INTEGER)
        )
        assertTrue("Reopened handle must re-hydrate schema and add HR cleanly", inserted)
        assertTrue(SqliteSchemaUtils.hasColumn(db2, tableName, "HR"))
    }

    @Test
    @Tst("TST-DAT-054.3")
    fun testOrphanPurgeAndMergeSync_evictAndSyncCacheCleanly() {
        val orphanBase = "2026-12-19_093000_orphan"
        val orphanTable = WorkoutSamplesDatabaseManager.getTableName(orphanBase)
        samplesManager.createNewTable(orphanBase, listOf(SensorType.TIME_TOTAL))
        assertNotNull(samplesManager.getCachedTableColumnsForTesting(orphanTable))

        val purgeResult = OrphanDataDiagnosticHelper.purgeOrphans(context)
        assertTrue(purgeResult.droppedSampleTables.any { it.removeSurrounding("\"") == orphanBase })
        assertNull(
            "Orphan table drop must evict table entry from column cache",
            samplesManager.getCachedTableColumnsForTesting(orphanTable)
        )

        val mergeBase = "2026-12-19_070000"
        val mergeTable = WorkoutSamplesDatabaseManager.getTableName(mergeBase)
        samplesManager.createNewTable(mergeBase, listOf(SensorType.TIME_TOTAL))
        samplesManager.database.execSQL("INSERT INTO $mergeTable (_id, TIME_TOTAL) VALUES (1, 10)")

        val mergeRepo = WorkoutSensorMergeRepository.getInstance(context)
        val updated = mergeRepo.applyMergedSamplesAtomically(
            baseFileName = mergeBase,
            sensorsToWrite = listOf(SensorType.POWER),
            columnsToAdd = listOf(SensorType.POWER),
            rowUpdates = listOf(
                MergedRowUpdate(
                    rowId = 1L,
                    values = mapOf(SensorType.POWER to 240.0)
                )
            )
        )
        assertEquals(1, updated)
        assertTrue(
            "Post-commit merge column sync must record newly added SensorType column",
            samplesManager.getCachedTableColumnsForTesting(mergeTable)!!.contains(SensorType.POWER.name)
        )
    }
}
