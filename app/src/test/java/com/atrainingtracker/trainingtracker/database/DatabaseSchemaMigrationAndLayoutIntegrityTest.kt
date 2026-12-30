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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RouteContract
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RoutesDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral SQLite migration, fail-fast DDL rollback, schema parity, and cross-sport
 * TrackingViews layout isolation regression suite (`ATT-10134`, `REQ-STB-049.1`–`.4`,
 * `TST-STB-049.1`–`.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseSchemaMigrationAndLayoutIntegrityTest {

    private lateinit var context: Context
    private val createdDbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        TrackingViewsDatabaseManager.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
        SportTypeDatabaseManager.resetForTesting(null)
    }

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
        TrackingViewsDatabaseManager.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
        SportTypeDatabaseManager.resetForTesting(null)
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        createdDbNames.forEach { name ->
            runCatching { context.deleteDatabase(name) }
        }
        createdDbNames.clear()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun openFreshDb(name: String): SQLiteDatabase {
        createdDbNames.add(name)
        context.deleteDatabase(name)
        return context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
    }

    private fun queryLayoutNrs(db: SQLiteDatabase, activityType: ActivityType): List<Pair<String, Int>> {
        val result = mutableListOf<Pair<String, Int>>()
        db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.NAME, TrackingViewsDbHelper.LAYOUT_NR),
            "${TrackingViewsDbHelper.ACTIVITY_TYPE}=?",
            arrayOf(activityType.name),
            null, null,
            "${TrackingViewsDbHelper.LAYOUT_NR} ASC, ${TrackingViewsDbHelper.C_ID} ASC"
        ).use { c ->
            while (c.moveToNext()) {
                result.add(c.getString(0) to c.getInt(1))
            }
        }
        return result
    }

    @Tst("TST-STB-049.1")
    @Test
    fun testAddEmptyTabViewAndDeleteTabView_isolateLayoutNrPerActivityTypeAndGuardInvalidIds() {
        val db = openFreshDb("tv_cross_sport_isolation.db")
        try {
            db.execSQL(TrackingViewsDbHelper.CREATE_VIEWS_TABLE_V21)
            db.execSQL(TrackingViewsDbHelper.CREATE_LAYOUTS_TABLE_V22)
            db.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)

            fun insertView(type: ActivityType, name: String, layoutNr: Int): Long =
                db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                    put(TrackingViewsDbHelper.ACTIVITY_TYPE, type.name)
                    put(TrackingViewsDbHelper.NAME, name)
                    put(TrackingViewsDbHelper.LAYOUT_NR, layoutNr)
                })

            val bike1 = insertView(ActivityType.BIKE_POWER, "Bike-1", 1)
            val bike2 = insertView(ActivityType.BIKE_POWER, "Bike-2", 2)
            val run1 = insertView(ActivityType.RUN_SPEED_AND_CADENCE, "Run-1", 1)
            val run2 = insertView(ActivityType.RUN_SPEED_AND_CADENCE, "Run-2", 2)
            val negativeRow = insertView(ActivityType.GENERIC_HR, "CorruptNeg", -1)
            assertTrue(bike1 > 0 && bike2 > 0 && run1 > 0 && run2 > 0 && negativeRow > 0)

            val manager = TrackingViewsDatabaseManager.getInstance(context)
            manager.setDatabaseForTesting(db)

            // 1. addEmptyTabView after Bike-1 shifts Bike-2 -> 3, leaves RUN_SPEED_AND_CADENCE untouched
            manager.addEmptyTabView(bike1, true)
            assertEquals(listOf("Bike-1" to 1, "2" to 2, "Bike-2" to 3), queryLayoutNrs(db, ActivityType.BIKE_POWER))
            assertEquals(listOf("Run-1" to 1, "Run-2" to 2), queryLayoutNrs(db, ActivityType.RUN_SPEED_AND_CADENCE))

            // 2. addEmptyTabView before Bike-1 shifts Bike tabs only
            manager.addEmptyTabView(bike1, false)
            assertEquals(
                listOf("1" to 1, "Bike-1" to 2, "2" to 3, "Bike-2" to 4),
                queryLayoutNrs(db, ActivityType.BIKE_POWER)
            )
            assertEquals(listOf("Run-1" to 1, "Run-2" to 2), queryLayoutNrs(db, ActivityType.RUN_SPEED_AND_CADENCE))

            // 3. deleteTabView on Bike-1 compacts Bike tabs only, leaves RUN untouched
            manager.deleteTabView(bike1)
            assertEquals(
                listOf("1" to 1, "2" to 2, "Bike-2" to 3),
                queryLayoutNrs(db, ActivityType.BIKE_POWER)
            )
            assertEquals(listOf("Run-1" to 1, "Run-2" to 2), queryLayoutNrs(db, ActivityType.RUN_SPEED_AND_CADENCE))

            // 4. Missing viewId and negative layoutNr perform zero mutations
            manager.addEmptyTabView(99999L, true)
            manager.deleteTabView(99999L)
            manager.addEmptyTabView(negativeRow, true)
            manager.deleteTabView(negativeRow)
            assertEquals(listOf("1" to 1, "2" to 2, "Bike-2" to 3), queryLayoutNrs(db, ActivityType.BIKE_POWER))
            assertEquals(listOf("Run-1" to 1, "Run-2" to 2), queryLayoutNrs(db, ActivityType.RUN_SPEED_AND_CADENCE))
            assertEquals(listOf("CorruptNeg" to -1), queryLayoutNrs(db, ActivityType.GENERIC_HR))
        } finally {
            db.close()
        }
    }

    @Tst("TST-STB-049.1")
    @Test
    fun testAddEmptyTabViewAndDeleteSensorField_rollBackAtomicallyOnMidTransactionFailure() {
        val db = openFreshDb("tv_tx_rollback.db")
        try {
            db.execSQL(TrackingViewsDbHelper.CREATE_VIEWS_TABLE_V21)
            db.execSQL(TrackingViewsDbHelper.CREATE_LAYOUTS_TABLE_V22)
            db.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)

            val viewId = db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.BIKE_POWER.name)
                put(TrackingViewsDbHelper.NAME, "Tab-1")
                put(TrackingViewsDbHelper.LAYOUT_NR, 1)
            })
            db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.BIKE_POWER.name)
                put(TrackingViewsDbHelper.NAME, "Tab-2")
                put(TrackingViewsDbHelper.LAYOUT_NR, 2)
            })

            val field1 = db.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.VIEW_ID, viewId)
                put(TrackingViewsDbHelper.ROW_NR, 1)
                put(TrackingViewsDbHelper.COL_NR, 1)
                put(TrackingViewsDbHelper.SENSOR_TYPE, "POWER")
                put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
            })
            db.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.VIEW_ID, viewId)
                put(TrackingViewsDbHelper.ROW_NR, 2)
                put(TrackingViewsDbHelper.COL_NR, 1)
                put(TrackingViewsDbHelper.SENSOR_TYPE, "HR")
                put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
            })
            db.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.VIEW_ID, viewId)
                put(TrackingViewsDbHelper.ROW_NR, 2)
                put(TrackingViewsDbHelper.TITLE, "Divider")
            })

            val manager = TrackingViewsDatabaseManager.getInstance(context)
            manager.setDatabaseForTesting(db)

            // Trigger abort on ViewsTable INSERT so addEmptyTabView must roll back LayoutNr shift
            db.execSQL(
                "CREATE TRIGGER fail_views_insert BEFORE INSERT ON ${TrackingViewsDbHelper.VIEWS_TABLE} " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated insert failure'); END;"
            )
            try {
                manager.addEmptyTabView(viewId, true)
                fail("Expected SQLiteException from addEmptyTabView insert failure")
            } catch (_: SQLiteException) {
                // expected
            }
            assertEquals(listOf("Tab-1" to 1, "Tab-2" to 2), queryLayoutNrs(db, ActivityType.BIKE_POWER))

            // Trigger abort on SectionDividersTable DELETE during normalizeGrid so deleteSensorField rolls back row delete
            db.execSQL(
                "CREATE TRIGGER fail_divider_delete BEFORE DELETE ON ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated divider failure'); END;"
            )
            try {
                manager.deleteSensorField(field1)
                fail("Expected SQLiteException from deleteSensorField normalizeGrid failure")
            } catch (_: SQLiteException) {
                // expected
            }
            db.rawQuery("SELECT COUNT(*) FROM ${TrackingViewsDbHelper.ROWS_TABLE} WHERE ${TrackingViewsDbHelper.VIEW_ID}=?", arrayOf(viewId.toString())).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Failed deleteSensorField must roll back row deletion atomically", 2, c.getInt(0))
            }
        } finally {
            db.close()
        }
    }

    @Tst("TST-STB-049.2")
    @Test
    fun testTrackingViewsDbHelper_v3ToLatestUpgrade_preservesMultiViewTilesWithoutNullDuplicates() {
        val db = openFreshDb("tv_v3_to_latest.db")
        val helper = TrackingViewsDbHelper(context)
        try {
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V3)
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V3)

            val v1 = db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.BIKE_POWER.name)
                put(TrackingViewsDbHelper.NAME, "Bike")
                put(TrackingViewsDbHelper.LAYOUT_NR, 1)
                put(TrackingViewsDbHelper.NEXT_POSITION, -1)
                put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 0)
                put(TrackingViewsDbHelper.SHOW_MAP, 0)
            })
            val v2 = db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.RUN_SPEED_AND_CADENCE.name)
                put(TrackingViewsDbHelper.NAME, "Run")
                put(TrackingViewsDbHelper.LAYOUT_NR, 1)
                put(TrackingViewsDbHelper.NEXT_POSITION, -1)
                put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 1)
                put(TrackingViewsDbHelper.SHOW_MAP, 1)
            })
            fun insertV3Row(viewId: Long, sensor: String, textSize: Int) {
                db.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
                    put(TrackingViewsDbHelper.VIEW_ID, viewId)
                    put(TrackingViewsDbHelper.SENSOR_TYPE, sensor)
                    put(TrackingViewsDbHelper.TEXT_SIZE, textSize)
                })
            }
            insertV3Row(v1, "POWER", 50)
            insertV3Row(v1, "HR", 40)
            insertV3Row(v2, "PACE_spm", 70)
            insertV3Row(v2, "DISTANCE_m", 30)
            db.version = 3

            helper.onUpgrade(db, 3, TrackingViewsDbHelper.DB_VERSION)
            db.version = TrackingViewsDbHelper.DB_VERSION

            val rows = mutableListOf<Triple<Long, Int, String>>()
            db.query(
                TrackingViewsDbHelper.ROWS_TABLE,
                arrayOf(
                    TrackingViewsDbHelper.VIEW_ID,
                    TrackingViewsDbHelper.ROW_NR,
                    TrackingViewsDbHelper.COL_NR,
                    TrackingViewsDbHelper.SENSOR_TYPE,
                    TrackingViewsDbHelper.VIEW_SIZE
                ),
                null, null, null, null,
                "${TrackingViewsDbHelper.ROW_ID} ASC"
            ).use { c ->
                assertEquals("v3->latest upgrade must not insert duplicate corrupt rows", 4, c.count)
                while (c.moveToNext()) {
                    assertFalse("ViewId must never be NULL", c.isNull(0))
                    assertFalse("SensorType must never be NULL", c.isNull(3))
                    assertEquals("ColNr must be 1", 1, c.getInt(2))
                    assertNotNull("ViewSize must be populated", c.getString(4))
                    rows.add(Triple(c.getLong(0), c.getInt(1), c.getString(3)))
                }
            }
            assertEquals(
                listOf(
                    Triple(v1, 1, "POWER"),
                    Triple(v1, 2, "HR"),
                    Triple(v2, 1, "PACE_spm"),
                    Triple(v2, 2, "DISTANCE_m")
                ),
                rows
            )
        } finally {
            db.close()
            helper.close()
        }
    }

    private fun assertHelperUpgradeFailsFastAndRollsBackVersion(
        dbName: String,
        initialVersion: Int,
        targetVersion: Int,
        seedCorruptedOrMissingSchema: (SQLiteDatabase) -> Unit,
        delegateUpgrade: (SQLiteDatabase, Int, Int) -> Unit
    ) {
        createdDbNames.add(dbName)
        context.deleteDatabase(dbName)
        context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null).use { seedDb ->
            seedCorruptedOrMissingSchema(seedDb)
            seedDb.version = initialVersion
        }

        val probeHelper = object : SQLiteOpenHelper(context, dbName, null, targetVersion) {
            override fun onCreate(db: SQLiteDatabase) {}
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
                delegateUpgrade(db, oldVersion, newVersion)
            }
        }
        try {
            try {
                probeHelper.writableDatabase
                fail("Expected SQLiteException to propagate during failed onUpgrade for $dbName")
            } catch (_: SQLiteException) {
                // expected fail-fast propagation
            }
        } finally {
            runCatching { probeHelper.close() }
        }

        context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null).use { checkDb ->
            assertEquals(
                "Failed onUpgrade on $dbName must roll back and preserve user_version=$initialVersion",
                initialVersion,
                checkDb.version
            )
        }
    }

    @Tst("TST-STB-049.3")
    @Test
    fun testOnUpgrade_failFastDdlRollsBackUserVersionAcrossAllFourHelpers() {
        val wsHelper = WorkoutSummariesDbHelper(context)
        val lapsHelper = LapsDbHelper(context)
        val routesHelper = RoutesDbHelper(context)
        val tvHelper = TrackingViewsDbHelper(context)
        try {
            // 1. WorkoutSummariesDbHelper: missing WorkoutSummaries table on v25 -> latest & missing RaceResults on v36 -> v37
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_ws_v25.db",
                initialVersion = 25,
                targetVersion = WorkoutSummariesDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* intentionally empty */ },
                delegateUpgrade = { db, oldV, newV -> wsHelper.onUpgrade(db, oldV, newV) }
            )
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_ws_v36_raceresults.db",
                initialVersion = 36,
                targetVersion = 37,
                seedCorruptedOrMissingSchema = { /* missing RaceResults for migrateToV37 */ },
                delegateUpgrade = { db, oldV, newV -> wsHelper.onUpgrade(db, oldV, newV) }
            )

            // 2. LapsDbHelper: missing Laps table on v1 -> v4 and v3 -> v4
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_laps_v1.db",
                initialVersion = 1,
                targetVersion = LapsDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* missing Laps table */ },
                delegateUpgrade = { db, oldV, newV -> lapsHelper.onUpgrade(db, oldV, newV) }
            )
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_laps_v3.db",
                initialVersion = 3,
                targetVersion = LapsDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* missing Laps table */ },
                delegateUpgrade = { db, oldV, newV -> lapsHelper.onUpgrade(db, oldV, newV) }
            )

            // 3. RoutesDbHelper: missing routes table on v6 -> v11 and v7 -> v11
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_routes_v6.db",
                initialVersion = 6,
                targetVersion = RoutesDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* missing routes table */ },
                delegateUpgrade = { db, oldV, newV -> routesHelper.onUpgrade(db, oldV, newV) }
            )
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_routes_v7.db",
                initialVersion = 7,
                targetVersion = RoutesDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* missing routes table */ },
                delegateUpgrade = { db, oldV, newV -> routesHelper.onUpgrade(db, oldV, newV) }
            )

            // 4. TrackingViewsDbHelper: missing ViewsTable on v9 -> v22 and conflicting view on SectionDividersTable v13 -> v14
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_tv_v9.db",
                initialVersion = 9,
                targetVersion = TrackingViewsDbHelper.DB_VERSION,
                seedCorruptedOrMissingSchema = { /* missing ViewsTable */ },
                delegateUpgrade = { db, oldV, newV -> tvHelper.onUpgrade(db, oldV, newV) }
            )
            assertHelperUpgradeFailsFastAndRollsBackVersion(
                dbName = "failfast_tv_v13_divider_conflict.db",
                initialVersion = 13,
                targetVersion = 14,
                seedCorruptedOrMissingSchema = { db ->
                    db.execSQL("CREATE VIEW ${TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE} AS SELECT 1 AS x")
                },
                delegateUpgrade = { db, oldV, newV -> tvHelper.onUpgrade(db, oldV, newV) }
            )

            // Valid re-runs remain idempotent (PRAGMA table_info + CREATE TABLE/INDEX IF NOT EXISTS)
            val idempDb = openFreshDb("idempotent_laps_rerun.db")
            try {
                lapsHelper.onCreate(idempDb)
                lapsHelper.onUpgrade(idempDb, 1, LapsDbHelper.DB_VERSION)
                lapsHelper.onUpgrade(idempDb, 1, LapsDbHelper.DB_VERSION)
                assertTrue(SqliteSchemaUtils.hasColumn(idempDb, LapsDatabaseManager.Laps.TABLE, LapsDatabaseManager.Laps.AVG_STEP_LENGTH_m))
            } finally {
                idempDb.close()
            }
        } finally {
            wsHelper.close()
            lapsHelper.close()
            routesHelper.close()
            tvHelper.close()
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testRoutesDbHelper_v4ToLatestPreservesRoutesAndPointsWithDefaultClusterId() {
        val db = openFreshDb("routes_v4_preserve.db")
        val helper = RoutesDbHelper(context)
        try {
            db.execSQL(
                """
                CREATE TABLE ${RouteContract.TABLE_ROUTES} (
                    ${RouteContract.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${RouteContract.COLUMN_EXTERNAL_ID} TEXT,
                    ${RouteContract.COLUMN_NAME} TEXT,
                    ${RouteContract.COLUMN_DISTANCE} REAL,
                    ${RouteContract.COLUMN_ELEVATION_GAIN} REAL,
                    ${RouteContract.COLUMN_SPORT_TYPE} TEXT,
                    ${RouteContract.COLUMN_SOURCE} TEXT,
                    ${RouteContract.COLUMN_IS_SELECTED} INTEGER
                )
                """.trimIndent()
            )
            db.execSQL(RouteContract.CREATE_TABLE_ROUTE_POINTS)
            val routeId = db.insertOrThrow(RouteContract.TABLE_ROUTES, null, ContentValues().apply {
                put(RouteContract.COLUMN_EXTERNAL_ID, "gpx_42")
                put(RouteContract.COLUMN_NAME, "Alpenpass")
                put(RouteContract.COLUMN_DISTANCE, 42000.0)
                put(RouteContract.COLUMN_ELEVATION_GAIN, 1200.0)
                put(RouteContract.COLUMN_SPORT_TYPE, "BIKE")
                put(RouteContract.COLUMN_SOURCE, RouteSource.LOCAL_GPX.name)
                put(RouteContract.COLUMN_IS_SELECTED, 1)
            })
            db.insertOrThrow(RouteContract.TABLE_ROUTE_POINTS, null, ContentValues().apply {
                put(RouteContract.COLUMN_ROUTE_ID_FK, routeId)
                put(RouteContract.COLUMN_LAT, 47.0)
                put(RouteContract.COLUMN_LNG, 11.0)
                put(RouteContract.COLUMN_DIST_FROM_START, 0.0)
                put(RouteContract.COLUMN_ALTITUDE, 800.0)
            })
            db.insertOrThrow(RouteContract.TABLE_ROUTE_POINTS, null, ContentValues().apply {
                put(RouteContract.COLUMN_ROUTE_ID_FK, routeId)
                put(RouteContract.COLUMN_LAT, 47.5)
                put(RouteContract.COLUMN_LNG, 11.5)
                put(RouteContract.COLUMN_DIST_FROM_START, 42000.0)
                put(RouteContract.COLUMN_ALTITUDE, 2000.0)
            })
            db.version = 4

            helper.onUpgrade(db, 4, RoutesDbHelper.DB_VERSION)
            db.version = RoutesDbHelper.DB_VERSION

            db.query(
                RouteContract.TABLE_ROUTES,
                arrayOf(
                    RouteContract.COLUMN_NAME,
                    RouteContract.COLUMN_CLUSTER_ID,
                    RouteContract.COLUMN_BOUND_MIN_LAT,
                    RouteContract.COLUMN_BOUND_MAX_LAT
                ),
                "${RouteContract.COLUMN_ID}=?",
                arrayOf(routeId.toString()),
                null, null, null
            ).use { c ->
                assertTrue("Existing v4 route must survive non-destructive upgrade", c.moveToFirst())
                assertEquals("Alpenpass", c.getString(0))
                assertEquals(-1L, c.getLong(1))
                assertEquals(47.0, c.getDouble(2), 1e-4)
                assertEquals(47.5, c.getDouble(3), 1e-4)
            }
            db.rawQuery("SELECT COUNT(*) FROM ${RouteContract.TABLE_ROUTE_POINTS} WHERE ${RouteContract.COLUMN_ROUTE_ID_FK}=?", arrayOf(routeId.toString())).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Existing v4 route_points must survive upgrade", 2, c.getInt(0))
            }
        } finally {
            db.close()
            helper.close()
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testActiveDevicesDbHelper_v1ToV2NonDestructiveDedupUniqueConstraintAndWorkoutIdIndex() {
        assertEquals(2, ActiveDevicesDbHelper.DB_VERSION)
        assertEquals(
            ActiveDevicesDbHelper.DB_VERSION,
            DatabaseSchemaRegistry.getMaxSupportedVersion(ActiveDevicesDbHelper.DB_NAME)
        )

        createdDbNames.add(ActiveDevicesDbHelper.DB_NAME)
        context.deleteDatabase(ActiveDevicesDbHelper.DB_NAME)
        context.openOrCreateDatabase(ActiveDevicesDbHelper.DB_NAME, Context.MODE_PRIVATE, null).use { seedDb ->
            seedDb.execSQL(
                """
                CREATE TABLE ${ActiveDevicesDbHelper.ActiveDevices.TABLE} (
                    ${ActiveDevicesDbHelper.ActiveDevices.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID} int,
                    ${ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID} int
                )
                """.trimIndent()
            )
            seedDb.execSQL("INSERT INTO ActiveDevices (_id, workoutID, deviceDbId) VALUES (1, 10, 5)")
            seedDb.execSQL("INSERT INTO ActiveDevices (_id, workoutID, deviceDbId) VALUES (2, 10, 5)")
            seedDb.execSQL("INSERT INTO ActiveDevices (_id, workoutID, deviceDbId) VALUES (3, 10, 6)")
            seedDb.execSQL("INSERT INTO ActiveDevices (_id, workoutID, deviceDbId) VALUES (4, 20, 5)")
            seedDb.version = 1
        }

        val helper = ActiveDevicesDbHelper(context)
        try {
            val db = helper.writableDatabase
            assertEquals(2, db.version)

            // Verify non-destructive dedup retaining MIN(_id)=1 and preserving all 3 distinct links
            assertEquals(listOf(5L, 6L), helper.getDatabaseIdsOfActiveDevices(10L).sorted())
            assertEquals(listOf(5L), helper.getDatabaseIdsOfActiveDevices(20L))
            db.rawQuery("SELECT _id FROM ActiveDevices WHERE workoutID=10 AND deviceDbId=5", null).use { c ->
                assertEquals(1, c.count)
                assertTrue(c.moveToFirst())
                assertEquals(1L, c.getLong(0))
            }

            // Verify SQLite-level UNIQUE constraint rejects raw duplicate insert
            try {
                db.insertOrThrow(ActiveDevicesDbHelper.ActiveDevices.TABLE, null, ContentValues().apply {
                    put(ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID, 10L)
                    put(ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID, 5L)
                })
                fail("UNIQUE(workoutID, deviceDbId) must reject duplicate insertion")
            } catch (_: SQLiteConstraintException) {
                // expected
            }

            // Verify addActiveDevice remains idempotent
            helper.addActiveDevice(10L, 5L)
            assertEquals(listOf(5L, 6L), helper.getDatabaseIdsOfActiveDevices(10L).sorted())

            // Verify EXPLAIN QUERY PLAN uses idx_active_devices_workout_device for workoutID lookups
            val planText = buildString {
                db.rawQuery("EXPLAIN QUERY PLAN SELECT deviceDbId FROM ActiveDevices WHERE workoutID = 10", null).use { c ->
                    while (c.moveToNext()) {
                        for (i in 0 until c.columnCount) {
                            append(c.getString(i)).append(' ')
                        }
                    }
                }
            }
            assertTrue(
                "Query by workoutID must use ${ActiveDevicesDbHelper.ActiveDevices.INDEX_WORKOUT_DEVICE_UNIQUE}; got: $planText",
                planText.contains(ActiveDevicesDbHelper.ActiveDevices.INDEX_WORKOUT_DEVICE_UNIQUE)
            )
        } finally {
            helper.close()
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testWorkoutSummariesDbHelper_genuineV8WithLegacySportColumn_migratesSportAndCreatesZeroOrphanTable() {
        val freshDb = openFreshDb("ws_fresh_v38_ref.db")
        val v8Db = openFreshDb("ws_genuine_v8_legacy_sport.db")
        val helper = WorkoutSummariesDbHelper(context)
        try {
            helper.onCreate(freshDb)

            v8Db.execSQL(
                """
                CREATE TABLE ${WorkoutSummaries.TABLE} (
                    ${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummaries.WORKOUT_NAME} text,
                    ${WorkoutSummaries.FILE_BASE_NAME} text,
                    ${WorkoutSummaries.DESCRIPTION} text,
                    ${WorkoutSummaries.GOAL} text,
                    ${WorkoutSummaries.METHOD} text,
                    sport text,
                    ${WorkoutSummaries.EQUIPMENT_ID} int,
                    ${WorkoutSummaries.TIME_START} DATETIME DEFAULT CURRENT_TIMESTAMP,
                    ${WorkoutSummaries.TIME_ACTIVE_s} int,
                    ${WorkoutSummaries.TIME_TOTAL_s} int,
                    ${WorkoutSummaries.DISTANCE_TOTAL_m} real,
                    ${WorkoutSummaries.SPEED_AVERAGE_mps} real,
                    ${WorkoutSummaries.GC_DATA} text,
                    ${WorkoutSummaries.CALORIES} int,
                    ${WorkoutSummaries.LAPS} int,
                    ${WorkoutSummaries.FINISHED} int,
                    ${WorkoutSummaries.COMMUTE} int,
                    ${WorkoutSummaries.TRAINER} int,
                    ${WorkoutSummaries.ASCENDING} int,
                    ${WorkoutSummaries.DESCENDING} int,
                    ${WorkoutSummaries.EXTREMA_VALUES_CALCULATED} int
                )
                """.trimIndent()
            )
            v8Db.execSQL(
                """
                CREATE TABLE ${WorkoutSummaries.TABLE_EXTREMA_VALUES} (
                    ${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummaries.WORKOUT_ID} int,
                    ${WorkoutSummaries.EXTREMA_TYPE} text,
                    ${WorkoutSummaries.SENSOR_TYPE} text,
                    ${WorkoutSummaries.VALUE} real,
                    ${WorkoutSummaries.SAMPLES_COLUMN_ID} int
                )
                """.trimIndent()
            )
            v8Db.execSQL(
                """
                CREATE TABLE ${WorkoutSummaries.TABLE_ACCUMULATED_SENSORS} (
                    ${WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummaries.WORKOUT_ID} int,
                    ${WorkoutSummaries.SENSOR_TYPE} text
                )
                """.trimIndent()
            )
            v8Db.insertOrThrow(WorkoutSummaries.TABLE, null, ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Legacy Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, "2020_legacy_ride")
                put("sport", "BIKE")
            })
            v8Db.version = 8

            helper.onUpgrade(v8Db, 8, WorkoutSummariesDbHelper.DB_VERSION)
            // Also verify < 4 idempotency (CREATE TABLE IF NOT EXISTS + addColumn via SqliteSchemaUtils)
            helper.onUpgrade(v8Db, 3, WorkoutSummariesDbHelper.DB_VERSION)
            v8Db.version = WorkoutSummariesDbHelper.DB_VERSION

            fun tableNames(db: SQLiteDatabase): Set<String> {
                val names = sortedSetOf<String>()
                db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'",
                    null
                ).use { c -> while (c.moveToNext()) names.add(c.getString(0)) }
                return names
            }

            val freshTables = tableNames(freshDb)
            val upgradedTables = tableNames(v8Db)
            assertFalse("Orphan WorkoutNamePatterns table must NOT be created on < 10 upgrade", "WorkoutNamePatterns" in upgradedTables)
            assertEquals("Upgraded v8 table set must match onCreate 100%", freshTables, upgradedTables)

            val freshCols = SqliteSchemaUtils.getTableColumnNames(freshDb, WorkoutSummaries.TABLE)
            val upgradedCols = SqliteSchemaUtils.getTableColumnNames(v8Db, WorkoutSummaries.TABLE)
            assertTrue("Upgraded v8 WorkoutSummaries must contain all fresh onCreate columns", upgradedCols.containsAll(freshCols))

            v8Db.query(
                WorkoutSummaries.TABLE,
                arrayOf(WorkoutSummaries.SPORT_ID, WorkoutSummaries.B_SPORT),
                "${WorkoutSummaries.WORKOUT_NAME}=?",
                arrayOf("Legacy Ride"),
                null, null, null
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertTrue("Legacy sport must migrate to sportId", !c.isNull(0))
                assertNotNull("Legacy sport must migrate to bSport", c.getString(1))
            }
        } finally {
            freshDb.close()
            v8Db.close()
            helper.close()
        }
    }
}
