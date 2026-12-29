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
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSampleRecord
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real Robolectric SQLite verification suite for `Laps.db` v3 -> v4 Running Dynamics migration,
 * `onCreate`/`onUpgrade` parity (`Rule 64`), single/batch mapping symmetry (`Rule 20`),
 * `DatabaseSchemaRegistry` parity (`Rule 62`), and `WorkoutRepository.streamSamples()` 0-based
 * `lapNr` + legacy-column safety (`REQ-EXP-054.3`, `TST-EXP-054.3`, `ATT-8191`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LapsDbRunningDynamicsMigrationTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        LapsDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting()
        app.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting()
        LapsDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        app.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        app.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
    }

    private fun readColumnNames(db: SQLiteDatabase, table: String): List<String> {
        val cols = mutableListOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                cols.add(cursor.getString(nameIdx))
            }
        }
        return cols
    }

    @Test
    @Tst("TST-EXP-054.3")
    fun testLapsDb_genuineV3ToV4Upgrade_matchesFreshOnCreateAndPreservesExistingRows() {
        // 1. Create a genuine v3 Laps.db lacking all 5 Running Dynamics columns
        val dbFile = app.getDatabasePath(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { legacyDb ->
            legacyDb.execSQL(
                "CREATE TABLE Laps (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "workoutID int, lapNr int, timeStart DATETIME DEFAULT CURRENT_TIMESTAMP, " +
                    "timeTotal_s int, distanceTotal_m real, speedAverage_mps real, " +
                    "name TEXT, description TEXT)"
            )
            legacyDb.execSQL("CREATE INDEX IF NOT EXISTS idx_laps_workout_id ON Laps (workoutID);")
            legacyDb.execSQL(
                "INSERT INTO Laps (workoutID, lapNr, timeStart, timeTotal_s, distanceTotal_m, speedAverage_mps, name, description) " +
                    "VALUES (42, 1, '2026-12-01 08:00:00', 300, 1000.0, 3.33, 'Warmup', 'Legacy v3 lap')"
            )
            legacyDb.version = 3
        }

        // 2. Open with LapsDatabaseManager -> triggers v3 -> v4 onUpgrade
        val manager = LapsDatabaseManager.getInstance(app)
        val upgradedDb = manager.database
        assertEquals(4, upgradedDb.version)
        assertEquals(4, DatabaseSchemaRegistry.getMaxSupportedVersion(LapsDatabaseManager.LapsDbHelper.DB_NAME))
        val upgradedCols = readColumnNames(upgradedDb, LapsDatabaseManager.Laps.TABLE)

        // Pre-existing v3 row survives intact with null RD averages
        val upgradedLaps = manager.getLaps(42L)
        assertEquals(1, upgradedLaps.size)
        val legacyLap = upgradedLaps.first()
        assertEquals("Warmup", legacyLap.name)
        assertEquals(300, legacyLap.timeTotalS)
        assertNull(legacyLap.avgVerticalOscillationCm)
        assertNull(legacyLap.avgGroundContactTimeMs)
        assertNull(legacyLap.avgGroundContactBalancePct)
        assertNull(legacyLap.avgStepLengthM)
        assertNull(legacyLap.avgVerticalRatioPct)

        // 3. Compare schema against fresh v4 onCreate (Rule 64)
        LapsDatabaseManager.resetForTesting(null)
        app.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        val freshDb = LapsDatabaseManager.getInstance(app).database
        val freshCols = readColumnNames(freshDb, LapsDatabaseManager.Laps.TABLE)
        assertEquals("v3->v4 upgraded columns must match fresh v4 onCreate 100%", freshCols, upgradedCols)
    }

    @Test
    @Tst("TST-EXP-054.3")
    fun testLapsDatabaseManager_singleBatchAndCropSymmetry_preservesRunningDynamics() {
        val manager = LapsDatabaseManager.getInstance(app)
        val rd = LapRunningDynamics(
            avgVerticalOscillationCm = 8.4,
            avgGroundContactTimeMs = 238.0,
            avgGroundContactBalancePct = 49.7,
            avgStepLengthM = 1.18,
            avgVerticalRatioPct = 7.12
        )
        manager.saveLap(77L, 1L, "2026-12-01 09:00:00", 240, 1000.0, 4.16, "Interval 1", "Fast", rd)

        val single = manager.getLaps(77L)
        val batch = manager.getLapsForWorkouts(listOf(77L))[77L].orEmpty()
        assertEquals("Single and batch LapData reads must be 100% symmetric (Rule 20)", single, batch)

        val lap = single.single()
        assertEquals(8.4, lap.avgVerticalOscillationCm!!, 1e-6)
        assertEquals(238.0, lap.avgGroundContactTimeMs!!, 1e-6)
        assertEquals(49.7, lap.avgGroundContactBalancePct!!, 1e-6)
        assertEquals(1.18, lap.avgStepLengthM!!, 1e-6)
        assertEquals(7.12, lap.avgVerticalRatioPct!!, 1e-6)

        // replaceCroppedLaps must preserve all 5 RD columns
        val cropped = LapData(
            workoutId = 77L,
            lapNr = 1L,
            timeStart = "2026-12-01 09:00:00",
            timeTotalS = 200,
            distanceTotalM = 850.0,
            speedAverageMps = 4.25,
            name = "Interval 1",
            description = "Cropped",
            avgVerticalOscillationCm = 8.4,
            avgGroundContactTimeMs = 238.0,
            avgGroundContactBalancePct = 49.7,
            avgStepLengthM = 1.18,
            avgVerticalRatioPct = 7.12
        )
        manager.replaceCroppedLaps(77L, listOf(cropped))
        val afterCrop = manager.getLaps(77L).single()
        assertEquals(8.4, afterCrop.avgVerticalOscillationCm!!, 1e-6)
        assertEquals(7.12, afterCrop.avgVerticalRatioPct!!, 1e-6)
    }

    @Test
    @Tst("TST-EXP-054.3")
    fun testWorkoutRepositoryStreamSamples_preservesZeroBasedLapNrAndHandlesLegacyTables() {
        val repo = WorkoutRepository.getInstance(app)
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(app)

        // 1. Modern table with all 71 SensorTypes + 0-based lapNr (0 and 1)
        val modernBase = "2026-12-01_090000"
        samplesMgr.createNewTable(modernBase, SensorType.values().toList())
        val db = samplesMgr.database
        val table = WorkoutSamplesDatabaseManager.getTableName(modernBase)
        db.insertOrThrow(
            table, null,
            ContentValues().apply {
                put("time", "2026-12-01 09:00:00")
                put(SensorType.LAP_NR.name, 0)
                put(SensorType.VERTICAL_OSCILLATION.name, 8.2)
                put(SensorType.GROUND_CONTACT_TIME.name, 240.0)
                put(SensorType.GROUND_CONTACT_BALANCE.name, 50.3)
                put(SensorType.STEP_LENGTH.name, 1.12)
                put(SensorType.VERTICAL_RATIO.name, 7.32)
            }
        )
        db.insertOrThrow(
            table, null,
            ContentValues().apply {
                put("time", "2026-12-01 09:00:01")
                put(SensorType.LAP_NR.name, 1)
                put(SensorType.VERTICAL_OSCILLATION.name, 9.4)
                put(SensorType.GROUND_CONTACT_TIME.name, 220.0)
                put(SensorType.GROUND_CONTACT_BALANCE.name, 49.4)
                put(SensorType.STEP_LENGTH.name, 1.30)
                put(SensorType.VERTICAL_RATIO.name, 7.23)
            }
        )

        val streamed = mutableListOf<WorkoutSampleRecord>()
        repo.streamSamples(modernBase) { streamed.add(it) }
        assertEquals(2, streamed.size)
        assertEquals(0, streamed[0].lapNr)
        assertEquals(1, streamed[1].lapNr)
        assertEquals(50.3, streamed[0].groundContactBalancePct!!, 1e-6)
        assertEquals(1.12, streamed[0].stepLengthM!!, 1e-6)
        assertEquals(7.32, streamed[0].verticalRatioPct!!, 1e-6)

        // 2. Legacy table lacking all 5 Running Dynamics columns reads null safely
        val legacyBase = "2020-01-01_080000"
        samplesMgr.createNewTable(legacyBase, listOf(SensorType.HR, SensorType.SPEED_mps, SensorType.LAP_NR))
        db.insertOrThrow(
            WorkoutSamplesDatabaseManager.getTableName(legacyBase), null,
            ContentValues().apply {
                put("time", "2020-01-01 08:00:00")
                put(SensorType.LAP_NR.name, 1)
                put(SensorType.HR.name, 152)
            }
        )
        val legacyStreamed = mutableListOf<WorkoutSampleRecord>()
        repo.streamSamples(legacyBase) { legacyStreamed.add(it) }
        assertEquals(1, legacyStreamed.size)
        assertEquals(152, legacyStreamed[0].hr)
        assertNull(legacyStreamed[0].verticalOscillationCm)
        assertNull(legacyStreamed[0].groundContactBalancePct)
        assertNull(legacyStreamed[0].stepLengthM)
        assertNull(legacyStreamed[0].verticalRatioPct)
        assertTrue(legacyStreamed[0].lapNr == 1)
    }
}
