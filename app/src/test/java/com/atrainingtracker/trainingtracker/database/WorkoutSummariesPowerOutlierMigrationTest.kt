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
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.EditWorkoutViewModel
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
 * Real Robolectric SQLite v38 -> v39 migration, `onCreate == onUpgrade` parity (`Rule 64`),
 * `DatabaseSchemaRegistry` sync (`Rule 62`), override persistence, and `EditWorkoutViewModel`
 * merge symmetry tests (`REQ-DAT-053.7`, `TST-DAT-053.7`, `ATT-10641`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutSummariesPowerOutlierMigrationTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private val openedDbs = mutableListOf<Pair<SQLiteDatabase, File>>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        WorkoutPowerOutlierQueries.clearSchemaCacheForTesting()
        WorkoutMmpBenchmarkQueries.clearSchemaCacheForTesting()
        WorkoutRepository.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        WorkoutPowerOutlierQueries.clearSchemaCacheForTesting()
        WorkoutMmpBenchmarkQueries.clearSchemaCacheForTesting()
        WorkoutRepository.resetForTesting()
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        openedDbs.forEach { (db, file) ->
            try { if (db.isOpen) db.close() } catch (_: Exception) {}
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
    @Tst("TST-DAT-053.7")
    fun dbVersionIs39AndRegistryMatches() {
        assertTrue("DB_VERSION must be >= 39", WorkoutSummariesDbHelper.DB_VERSION >= 39)
        assertEquals(
            WorkoutSummariesDbHelper.DB_VERSION,
            DatabaseSchemaRegistry.getMaxSupportedVersion(WorkoutSummariesDbHelper.DB_NAME)
        )
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, 39))
    }

    @Test
    @Tst("TST-DAT-053.7")
    fun genuinePreV39UpgradeToV39_addsPowerOutlierStateDefaultZeroAndMatchesOnCreate() {
        val helper = WorkoutSummariesDbHelper(context)
        val upgradedDb = openTestDb("power_outlier_v38_to_v39.db")
        helper.onCreate(upgradedDb)
        val createSql = upgradedDb.rawQuery(
            "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(WorkoutSummaries.TABLE)
        ).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
        val preV39Sql = createSql.replace(
            Regex(",\\s*${WorkoutSummaries.POWER_OUTLIER_STATE}\\s+int\\s+DEFAULT\\s+0", RegexOption.IGNORE_CASE),
            ""
        )
        upgradedDb.execSQL("DROP TABLE ${WorkoutSummaries.TABLE}")
        upgradedDb.execSQL(preV39Sql)
        upgradedDb.version = 38
        assertFalse(RealSqliteTestHelper.hasColumn(upgradedDb, WorkoutSummaries.TABLE, WorkoutSummaries.POWER_OUTLIER_STATE))

        val manualExcludedId = upgradedDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Prior Manual Exclude")
                put(WorkoutSummaries.FILE_BASE_NAME, "2016-03-09_100000")
                put(WorkoutSummaries.TIME_START, "2016-03-09 10:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 1)
            }
        )

        helper.onUpgrade(upgradedDb, 38, 39)
        helper.onUpgrade(upgradedDb, 38, 39) // idempotent

        assertTrue(RealSqliteTestHelper.hasColumn(upgradedDb, WorkoutSummaries.TABLE, WorkoutSummaries.POWER_OUTLIER_STATE))
        val colMeta = RealSqliteTestHelper.getColumn(upgradedDb, WorkoutSummaries.TABLE, WorkoutSummaries.POWER_OUTLIER_STATE)
        assertNotNull(colMeta)
        assertEquals("0", colMeta!!.dfltValue)

        // Prior manual exclusion preserved with powerOutlierState = NONE (0)
        assertEquals(PowerOutlierState.NONE, WorkoutPowerOutlierQueries.queryPowerOutlierState(upgradedDb, manualExcludedId))
        assertTrue(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(upgradedDb, manualExcludedId))

        val freshDb = openTestDb("power_outlier_fresh_v39.db")
        helper.onCreate(freshDb)
        val freshCols = RealSqliteTestHelper.getTableColumns(freshDb, WorkoutSummaries.TABLE).associateBy { it.name.lowercase() }
        val upgradedCols = RealSqliteTestHelper.getTableColumns(upgradedDb, WorkoutSummaries.TABLE).associateBy { it.name.lowercase() }
        assertEquals(freshCols.keys, upgradedCols.keys)
    }

    @Test
    @Tst("TST-DAT-053.7")
    fun hardOutlierAutoExclude_removesAllDurationsIncluding5s_andRespectsUserIncludeOverride() {
        val helper = WorkoutSummariesDbHelper(context)
        val db = openTestDb("power_outlier_override_semantics.db")
        helper.onCreate(db)

        val badId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "#bike2home #38")
                put(WorkoutSummaries.FILE_BASE_NAME, "2016-03-09_180000")
                put(WorkoutSummaries.TIME_START, "2016-03-09 18:00:00")
                put(WorkoutSummaries.TIME_ACTIVE_s, 1800)
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 0)
            }
        )
        val goodId = db.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Clean Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, "2026-12-01_100000")
                put(WorkoutSummaries.TIME_START, "2026-12-01 10:00:00")
                put(WorkoutSummaries.TIME_ACTIVE_s, 3600)
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.EXCLUDE_FROM_PRS, 0)
            }
        )
        fun insertPeak(wid: Long, sensor: SensorType, watts: Double) {
            db.insertOrThrow(
                WorkoutSummaries.TABLE_EXTREMA_VALUES,
                null,
                ContentValues().apply {
                    put(WorkoutSummaries.WORKOUT_ID, wid)
                    put(WorkoutSummaries.SENSOR_TYPE, sensor.name)
                    put(WorkoutSummaries.EXTREMA_TYPE, ExtremaType.MAX.name)
                    put(WorkoutSummaries.VALUE, watts)
                }
            )
        }
        // Corrupted ride has 5s = 2480 W (under 2500 W ceiling!) alongside impossible 20m = 1667 W
        insertPeak(badId, SensorType.POWER_PEAK_5S, 2480.0)
        insertPeak(badId, SensorType.POWER_PEAK_20M, 1667.0)
        insertPeak(goodId, SensorType.POWER_PEAK_5S, 920.0)
        insertPeak(goodId, SensorType.POWER_PEAK_20M, 285.0)

        // Before auto-exclusion, 5s PR was poisoned by 2480 W
        assertEquals(2480.0, WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(db)[5]!!, 0.1)

        // Auto-exclude hard outlier -> 5s PR immediately heals to clean 920 W
        assertTrue(WorkoutPowerOutlierQueries.applyAutoHardOutlierExclusionIfNotOverridden(db, badId))
        assertEquals(PowerOutlierState.AUTO_EXCLUDED_HARD, WorkoutPowerOutlierQueries.queryPowerOutlierState(db, badId))
        assertEquals(920.0, WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(db)[5]!!, 0.1)

        // User taps "Include anyway" -> USER_INCLUDED persisted; subsequent auto-exclude refuses to re-exclude
        assertEquals(
            1,
            WorkoutPowerOutlierQueries.setWorkoutExcludedAndOutlierState(db, badId, false, PowerOutlierState.USER_INCLUDED)
        )
        assertFalse(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(db, badId))
        assertEquals(PowerOutlierState.USER_INCLUDED, WorkoutPowerOutlierQueries.queryPowerOutlierState(db, badId))
        assertFalse(
            "Auto-exclusion MUST respect explicit USER_INCLUDED override",
            WorkoutPowerOutlierQueries.applyAutoHardOutlierExclusionIfNotOverridden(db, badId)
        )
        assertFalse(WorkoutMmpBenchmarkQueries.queryWorkoutExcludedFromPrs(db, badId))
    }

    @Test
    @Tst("TST-DAT-053.7")
    fun editWorkoutMerge_syncsExcludeAndOutlierStateSymmetricallyWithoutSplitState() {
        val base = WorkoutData(
            id = 42L, finished = true, fileBaseName = "test", workoutName = "Ride",
            sportId = 1L, sportName = "Bike", bSportType = BSportType.BIKE,
            startTimeS = 1700000000L, formattedDate = "2026-12-18", formattedTime = "10:00",
            localDateTime = LocalDateTime.of(2026, 12, 18, 10, 0),
            equipmentName = null, equipmentId = -1L, commute = false, trainer = false,
            excludeFromPrs = false, powerOutlierState = PowerOutlierState.NONE,
            mapPolyline = "", encodedAltitudes = "", encodedDistances = "", uploadToStrava = -1,
            totalDistance = 10000.0, maxDisplacement = null, activeTimeSec = 1800L, totalTimeSec = 1800L,
            avgSpeedMps = 8.0, ascentMeters = 100L, descentMeters = 100L, minAltitude = null, maxAltitude = null,
            description = null, goal = null, method = null, stravaSportName = null,
            clusterId = -1L, clusterName = null, startLocationName = null, endLocationName = null,
            minLat = null, minLng = null, maxLat = null, maxLng = null
        )
        val freshAutoExcluded = base.copy(excludeFromPrs = true, powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD)

        // When user did NOT toggle excludeFromPrs, async post-finalization AUTO_EXCLUDED_HARD is adopted cleanly
        val adopted = EditWorkoutViewModel.mergeTelemetryPreservingUserEdits(
            current = base.copy(workoutName = "Renamed"),
            fresh = freshAutoExcluded,
            userManuallyChangedWorkoutName = true,
            userManuallyChangedExcludeFromPrs = false
        )
        assertTrue(adopted.excludeFromPrs)
        assertEquals(PowerOutlierState.AUTO_EXCLUDED_HARD, adopted.powerOutlierState)
        assertEquals("Renamed", adopted.workoutName)

        // When user DID manually toggle excludeFromPrs = false (USER_INCLUDED), async refresh preserves BOTH
        val preservedUserInclude = EditWorkoutViewModel.mergeTelemetryPreservingUserEdits(
            current = base.copy(excludeFromPrs = false, powerOutlierState = PowerOutlierState.USER_INCLUDED),
            fresh = freshAutoExcluded,
            userManuallyChangedExcludeFromPrs = true
        )
        assertFalse(preservedUserInclude.excludeFromPrs)
        assertEquals(PowerOutlierState.USER_INCLUDED, preservedUserInclude.powerOutlierState)
    }
}
