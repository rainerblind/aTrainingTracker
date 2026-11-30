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
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime

/**
 * Real Robolectric SQLite v33 -> v34 migration, `onCreate`/`onUpgrade` parity (`Rule 64`),
 * `DatabaseSchemaRegistry` sync (`Rule 62`), and `WorkoutRepository.setWorkoutExcludedFromPrs`
 * persistence & reactive mutation tests (`REQ-DAT-053.2`, `REQ-DAT-053.3`, `TST-DAT-053.2`, `ATT-9817`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesExcludePrMigrationTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private val openedDbs = mutableListOf<Pair<SQLiteDatabase, File>>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        WorkoutRepository.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        openedDbs.forEach { (db, file) ->
            try {
                if (db.isOpen) db.close()
            } catch (_: Exception) {
            }
            file.delete()
        }
        openedDbs.clear()
    }

    private fun openTestDb(name: String): SQLiteDatabase {
        val file = File(context.cacheDir, name)
        if (file.exists()) file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        openedDbs.add(db to file)
        return db
    }

    @Test
    fun dbVersionIs34AndRegistryMatches_TST_DAT_053_2() {
        val currentVersion = WorkoutSummariesDbHelper.DB_VERSION
        assertTrue("DB_VERSION must be >= 34", currentVersion >= 34)
        assertEquals(
            currentVersion,
            DatabaseSchemaRegistry.getMaxSupportedVersion(WorkoutSummariesDbHelper.DB_NAME)
        )
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, 34))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, currentVersion))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, currentVersion + 1))
    }

    @Suppress("LongMethod")
    @Test
    fun genuinePreV34UpgradeToV34_addsExcludeFromPrsDefaultZeroAndMatchesOnCreate_TST_DAT_053_2() {
        val helper = WorkoutSummariesDbHelper(context)

        // 1. Seed a genuine v33 database strictly lacking excludeFromPrs (compatible with SQLite < 3.35)
        val upgradedDb = openTestDb("exclude_prs_upgrade_v33_to_v34.db")
        helper.onCreate(upgradedDb)
        val createSql = upgradedDb.rawQuery(
            "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(WorkoutSummaries.TABLE)
        ).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
        val preV34Sql = createSql.replace(
            Regex(",\\s*${WorkoutSummaries.EXCLUDE_FROM_PRS}\\s+int\\s+DEFAULT\\s+0", RegexOption.IGNORE_CASE),
            ""
        )
        upgradedDb.execSQL("DROP TABLE ${WorkoutSummaries.TABLE}")
        upgradedDb.execSQL(preV34Sql)
        upgradedDb.version = 33
        assertFalse(
            "Pre-v34 schema must not contain excludeFromPrs",
            RealSqliteTestHelper.hasColumn(upgradedDb, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS)
        )

        val preExistingId = upgradedDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Corrupted Legacy TCX")
                put(WorkoutSummaries.FILE_BASE_NAME, "2015-12-01_100000")
                put(WorkoutSummaries.TIME_START, "2015-12-01 10:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EPIC, 1)
            }
        )
        assertTrue(preExistingId > 0L)

        // 2. Run v33 -> v34 migration (and verify idempotency)
        helper.onUpgrade(upgradedDb, 33, 34)
        helper.onUpgrade(upgradedDb, 33, 34)

        assertTrue(
            "Upgraded v34 table must contain excludeFromPrs",
            RealSqliteTestHelper.hasColumn(upgradedDb, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS)
        )
        val colMeta = RealSqliteTestHelper.getColumn(
            upgradedDb,
            WorkoutSummaries.TABLE,
            WorkoutSummaries.EXCLUDE_FROM_PRS
        )
        assertNotNull(colMeta)
        assertEquals("0", colMeta!!.dfltValue)

        // Pre-existing row preserved intact with default excludeFromPrs = 0
        upgradedDb.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.WORKOUT_NAME, WorkoutSummaries.EPIC, WorkoutSummaries.EXCLUDE_FROM_PRS),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(preExistingId.toString()),
            null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Corrupted Legacy TCX", c.getString(0))
            assertEquals(1, c.getInt(1))
            assertEquals(0, c.getInt(2))
        }

        // 3. Verify 100% column parity against a fresh v34 onCreate database
        val freshDb = openTestDb("exclude_prs_fresh_v34.db")
        helper.onCreate(freshDb)
        val freshCols = RealSqliteTestHelper.getTableColumns(freshDb, WorkoutSummaries.TABLE)
            .associateBy { it.name.lowercase() }
        val upgradedCols = RealSqliteTestHelper.getTableColumns(upgradedDb, WorkoutSummaries.TABLE)
            .associateBy { it.name.lowercase() }

        assertEquals(freshCols.keys, upgradedCols.keys)
        freshCols.forEach { (colName, freshCol) ->
            val upCol = upgradedCols[colName]!!
            assertEquals("Type mismatch for $colName", freshCol.type.lowercase(), upCol.type.lowercase())
            assertEquals("Default mismatch for $colName", freshCol.dfltValue, upCol.dfltValue)
        }
    }

    @Suppress("LongMethod")
    @Test
    fun repositoryToggleAndUpdateWorkoutData_persistExcludeFromPrsAndEmitMutation_TST_DAT_053_2_and_3() = runBlocking {
        val manager = WorkoutSummariesDatabaseManager.getInstance(context)
        val db = manager.database
        val repo = WorkoutRepository.getInstance(app)

        val corruptedId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Corrupted Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-11-20_080000")
                put(WorkoutSummaries.TIME_START, "2026-11-20 08:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 0)
            }
        )
        val cleanId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Clean Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-11-22_080000")
                put(WorkoutSummaries.TIME_START, "2026-11-22 08:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 0)
            }
        )

        fun insertPeak(workoutId: Long, sensor: SensorType, watts: Double) {
            db.insertOrThrow(
                WorkoutSummaries.TABLE_EXTREMA_VALUES,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, workoutId)
                    put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                    put(WorkoutSummaries.VALUE, watts)
                }
            )
        }
        insertPeak(corruptedId, SensorType.POWER_PEAK_20M, 340.0)
        insertPeak(cleanId, SensorType.POWER_PEAK_20M, 300.0)

        assertEquals(340.0, manager.historicalPowerBenchmarks[1200]!!, 0.01)

        // Toggle via WorkoutRepository and verify WorkoutMutationEvent.Finalized fires
        val mutationDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(3_000L) { repo.workoutMutationEvents.first() }
        }
        val toggled = repo.setWorkoutExcludedFromPrs(corruptedId, true)
        assertTrue(toggled)
        val event = mutationDeferred.await()
        assertTrue(event is WorkoutMutationEvent.Finalized && event.workoutId == corruptedId)

        // PR falls back to Clean Ride (300 W) while Corrupted Ride remains in DB
        assertEquals(300.0, manager.historicalPowerBenchmarks[1200]!!, 0.01)
        assertTrue(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(db, corruptedId))

        // updateWorkoutData persists excludeFromPrs = false cleanly
        val minimalWorkout = WorkoutData(
            id = corruptedId,
            finished = true,
            fileBaseName = "2026-11-20_080000",
            workoutName = "Corrupted Ride",
            sportId = 1L,
            sportName = "Bike",
            bSportType = BSportType.BIKE,
            startTimeS = 1763625600L,
            formattedDate = "2026-11-20",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.of(2026, 11, 20, 8, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            race = false,
            epic = false,
            excludeFromPrs = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 0.0,
            maxDisplacement = null,
            activeTimeSec = 1800L,
            totalTimeSec = 1800L,
            avgSpeedMps = 0.0,
            ascentMeters = 0L,
            descentMeters = 0L,
            minAltitude = null,
            maxAltitude = null,
            calories = null,
            laps = emptyList(),
            clusterId = -1L,
            clusterName = null,
            startLocationName = null,
            endLocationName = null,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Ride",
            extremaRows = emptyList()
        )
        manager.updateWorkoutData(minimalWorkout)
        assertFalse(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(db, corruptedId))
        assertEquals(340.0, manager.historicalPowerBenchmarks[1200]!!, 0.01)
    }
}
