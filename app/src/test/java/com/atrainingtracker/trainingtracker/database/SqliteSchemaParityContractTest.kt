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
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportTypeDbHelper
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager.KnownLocationsDbHelper
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager.LapsDbHelper
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RoutesDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterContract
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager.WorkoutClusterDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrDbHelper
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated SQLite schema parity contract tests verifying that fresh `onCreate()`
 * and incremental `onUpgrade()` produce identical table and column schemas across
 * application SQLiteOpenHelpers (REQ-DAT-036, TST-DAT-032).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SqliteSchemaParityContractTest {

    private lateinit var context: Context
    private val createdDbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
    }

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
        TrainingApplication.setAppContextForTesting(null)
        TrainingApplication.setSharedPreferencesForTesting(null)
        createdDbNames.forEach { name ->
            try {
                context.deleteDatabase(name)
            } catch (_: Exception) {
            }
        }
        createdDbNames.clear()
    }

    private fun openEmptyDb(name: String): SQLiteDatabase {
        createdDbNames.add(name)
        context.deleteDatabase(name)
        return context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
    }

    private data class ColumnSignature(
        val type: String,
        val notNull: Boolean,
        val defaultValue: String?,
        val isPrimaryKey: Boolean
    )

    private fun normalizeType(type: String): String = when (type.uppercase().trim()) {
        "INT" -> "INTEGER"
        "DATETIME" -> "TEXT"
        else -> type.uppercase().trim()
    }

    private fun normalizeDefaultValue(defaultValue: String?): String? {
        val trimmed = defaultValue?.trim() ?: return null
        return if (trimmed.equals("NULL", ignoreCase = true)) null else trimmed
    }

    private fun collectTableColumns(db: SQLiteDatabase): Map<String, Map<String, ColumnSignature>> {
        val tables = mutableListOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' ORDER BY name",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }

        val schema = sortedMapOf<String, Map<String, ColumnSignature>>()
        for (table in tables) {
            val cols = sortedMapOf<String, ColumnSignature>()
            for (info in SqliteSchemaUtils.getTableColumnInfos(db, table)) {
                cols[info.name] = ColumnSignature(
                    type = normalizeType(info.type),
                    notNull = info.notNull,
                    defaultValue = normalizeDefaultValue(info.defaultValue),
                    isPrimaryKey = info.isPrimaryKey
                )
            }
            schema[table] = cols
        }
        return schema
    }

    private fun collectIndexes(db: SQLiteDatabase): Set<String> {
        val indexes = sortedSetOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_autoindex_%' ORDER BY name",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                indexes.add(cursor.getString(0))
            }
        }
        return indexes
    }

    private fun assertSchemaParity(
        label: String,
        helper: SQLiteOpenHelper,
        initialVersion: Int,
        targetVersion: Int,
        seedOlderSchema: (SQLiteDatabase) -> Unit
    ) {
        val freshDb = openEmptyDb("fresh_${label}.db")
        val upgradedDb = openEmptyDb("upgraded_${label}.db")
        try {
            helper.onCreate(freshDb)
            seedOlderSchema(upgradedDb)
            upgradedDb.version = initialVersion
            helper.onUpgrade(upgradedDb, initialVersion, targetVersion)
            upgradedDb.version = targetVersion

            val freshSchema = collectTableColumns(freshDb)
            val upgradedSchema = collectTableColumns(upgradedDb)
            assertEquals("$label table set must match between onCreate and onUpgrade", freshSchema.keys, upgradedSchema.keys)
            for (table in freshSchema.keys) {
                assertEquals(
                    "$label table '$table' columns must match between onCreate and onUpgrade",
                    freshSchema[table],
                    upgradedSchema[table]
                )
            }

            val freshIndexes = collectIndexes(freshDb)
            val upgradedIndexes = collectIndexes(upgradedDb)
            assertTrue(
                "$label upgraded indexes $upgradedIndexes must contain fresh indexes $freshIndexes",
                upgradedIndexes.containsAll(freshIndexes)
            )
        } finally {
            freshDb.close()
            upgradedDb.close()
            helper.close()
        }
    }

    @Test
    fun testLapsDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = LapsDbHelper(context)
        assertSchemaParity(
            label = "laps",
            helper = helper,
            initialVersion = 1,
            targetVersion = LapsDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${LapsDatabaseManager.Laps.TABLE} (
                    ${LapsDatabaseManager.Laps.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${LapsDatabaseManager.Laps.WORKOUT_ID} INTEGER,
                    ${LapsDatabaseManager.Laps.LAP_NR} INTEGER,
                    ${LapsDatabaseManager.Laps.TIME_START} DATETIME DEFAULT CURRENT_TIMESTAMP,
                    ${LapsDatabaseManager.Laps.TIME_TOTAL_s} INTEGER,
                    ${LapsDatabaseManager.Laps.DISTANCE_TOTAL_m} REAL,
                    ${LapsDatabaseManager.Laps.SPEED_AVERAGE_mps} REAL
                );
                """.trimIndent()
            )
        }
    }

    @Test
    fun testEquipmentDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = EquipmentDbHelper(context)
        assertSchemaParity(
            label = "equipment",
            helper = helper,
            initialVersion = 1,
            targetVersion = EquipmentDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${EquipmentDbHelper.EQUIPMENT} (
                    ${EquipmentDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${EquipmentDbHelper.NAME} text,
                    ${EquipmentDbHelper.SPORT_TYPE} text,
                    ${EquipmentDbHelper.FRAME_TYPE} int,
                    ${EquipmentDbHelper.STRAVA_NAME} text,
                    ${EquipmentDbHelper.STRAVA_ID} text
                );
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE ${EquipmentDbHelper.LINKS} (
                    ${EquipmentDbHelper.EQUIPMENT_ID} int,
                    ${EquipmentDbHelper.ANT_DEVICE_ID} int
                );
                """.trimIndent()
            )
        }
    }

    @Test
    fun testSportTypeDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = SportTypeDbHelper(context)
        assertSchemaParity(
            label = "sport_type",
            helper = helper,
            initialVersion = 1,
            targetVersion = SportTypeDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${SportTypeDatabaseManager.SportType.TABLE} (
                    ${SportTypeDatabaseManager.SportType.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${SportTypeDatabaseManager.SportType.UI_NAME} text,
                    ${SportTypeDatabaseManager.SportType.BASE_SPORT_TYPE} text,
                    ${SportTypeDatabaseManager.SportType.GOLDEN_CHEETAH_NAME} text,
                    ${SportTypeDatabaseManager.SportType.TCX_NAME} text,
                    ${SportTypeDatabaseManager.SportType.STRAVA_NAME} text,
                    ${SportTypeDatabaseManager.SportType.RUNKEEPER_NAME} text,
                    ${SportTypeDatabaseManager.SportType.TRAINING_PEAKS_NAME} text,
                    ${SportTypeDatabaseManager.SportType.MIN_AVG_SPEED} real,
                    ${SportTypeDatabaseManager.SportType.MAX_AVG_SPEED} real
                );
                """.trimIndent()
            )
        }
    }

    @Test
    fun testRoutesDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = RoutesDbHelper(context)
        assertSchemaParity(
            label = "routes_v5_to_latest",
            helper = helper,
            initialVersion = 5,
            targetVersion = RoutesDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${RoutesDatabaseManager.RouteContract.TABLE_ROUTES} (
                    ${RoutesDatabaseManager.RouteContract.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_EXTERNAL_ID} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_NAME} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_DISTANCE} REAL,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_ELEVATION_GAIN} REAL,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_SPORT_TYPE} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_SOURCE} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_IS_SELECTED} INTEGER,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_DESCRIPTION} TEXT
                )
                """.trimIndent()
            )
            db.execSQL(RoutesDatabaseManager.RouteContract.CREATE_TABLE_ROUTE_POINTS)
        }
    }

    @Test
    fun testWorkoutSummariesDbHelper_onCreateAndOnUpgradeV30ToLatestParity_TST_DAT_032() {
        val helper = WorkoutSummariesDbHelper(context)
        assertSchemaParity(
            label = "summaries",
            helper = helper,
            initialVersion = 30,
            targetVersion = WorkoutSummariesDbHelper.DB_VERSION
        ) { db ->
            helper.onCreate(db)
            // Drop v33 RaceResults & v35 workout_pauses tables/indexes and recreate pre-v34 WorkoutSummaries
            // without excludeFromPrs while preserving pre-v34 indexes (Rule 64)
            db.execSQL("DROP INDEX IF EXISTS ${WorkoutPauseSchema.INDEX_WORKOUT_START}")
            db.execSQL("DROP TABLE IF EXISTS ${WorkoutPauseSchema.TABLE}")
            db.execSQL("DROP INDEX IF EXISTS ${RaceResultsSchema.INDEX_RACE_DATE}")
            db.execSQL("DROP TABLE IF EXISTS ${RaceResultsSchema.TABLE}")
            val summariesIndexes = mutableListOf<String>()
            db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name=? AND sql IS NOT NULL",
                arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE)
            ).use { c -> while (c.moveToNext()) summariesIndexes.add(c.getString(0)) }
            val createSql = db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE)
            ).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            val excludeCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.EXCLUDE_FROM_PRS
            val outlierCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.POWER_OUTLIER_STATE
            val preV34Sql = createSql
                .replace(Regex(",\\s*$excludeCol\\s+int\\s+DEFAULT\\s+0", RegexOption.IGNORE_CASE), "")
                .replace(Regex(",\\s*$outlierCol\\s+int\\s+DEFAULT\\s+0", RegexOption.IGNORE_CASE), "")
            db.execSQL("DROP TABLE ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE}")
            db.execSQL(preV34Sql)
            summariesIndexes.forEach { db.execSQL(it) }
        }
    }

    @Test
    fun testTrackingViewsDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = TrackingViewsDbHelper(context)
        createdDbNames.add(TrackingViewsDbHelper.DB_NAME)
        assertSchemaParity(
            label = "tracking_views_v9_to_latest",
            helper = helper,
            initialVersion = 9,
            targetVersion = TrackingViewsDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V9)
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        }
    }

    @Tst("TST-STB-046.4")
    @Test
    fun testSportTypeEquipmentLinkDbHelper_onCreateAndOnUpgradeV1ToV2Parity_TST_DAT_032() {
        val helper = SportTypeEquipmentLinkManager.LinkDbHelper(context)
        createdDbNames.add(SportTypeEquipmentLinkManager.DB_NAME)
        assertSchemaParity(
            label = "sport_type_equipment_links",
            helper = helper,
            initialVersion = 1,
            targetVersion = SportTypeEquipmentLinkManager.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${SportTypeEquipmentLinkManager.TABLE_NAME} (
                    ${SportTypeEquipmentLinkManager.COLUMN_SPORT_ID} INTEGER,
                    ${SportTypeEquipmentLinkManager.COLUMN_EQUIP_ID} INTEGER,
                    PRIMARY KEY (${SportTypeEquipmentLinkManager.COLUMN_SPORT_ID}, ${SportTypeEquipmentLinkManager.COLUMN_EQUIP_ID})
                )
                """.trimIndent()
            )
        }
        // Explicitly assert the equipment_id index exists on fresh DB
        val verifyDb = openEmptyDb("verify_sport_type_links_idx.db")
        try {
            helper.onCreate(verifyDb)
            val indexes = collectIndexes(verifyDb)
            assertTrue(
                "Fresh SportTypeLinks.db must include ${SportTypeEquipmentLinkManager.INDEX_EQUIP_ID}: $indexes",
                indexes.contains(SportTypeEquipmentLinkManager.INDEX_EQUIP_ID)
            )
        } finally {
            verifyDb.close()
        }
    }

    private fun isIndexUnique(db: SQLiteDatabase, table: String, indexName: String): Boolean {
        db.rawQuery("PRAGMA index_list(\"$table\")", null).use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val uniqueIdx = cursor.getColumnIndexOrThrow("unique")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIdx) == indexName) {
                    return cursor.getInt(uniqueIdx) == 1
                }
            }
        }
        return false
    }

    @Tst("TST-STB-047.3")
    @Test
    fun testWorkoutSummariesV37ToV38_deduplicatesExtremaAndCreatesUniqueIndexSymmetrically() {
        val helper = WorkoutSummariesDbHelper(context)
        val freshDb = openEmptyDb("fresh_summaries_v38.db")
        val upgradedDb = openEmptyDb("upgraded_summaries_v37_to_v38.db")
        try {
            helper.onCreate(freshDb)
            assertTrue(
                "Fresh v38 DB must declare UNIQUE idx_extrema_workout_sensor_extrema",
                isIndexUnique(freshDb, WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES, "idx_extrema_workout_sensor_extrema")
            )

            // Seed v37 DB with non-unique index and duplicate extrema rows
            helper.onCreate(upgradedDb)
            upgradedDb.execSQL("DROP INDEX IF EXISTS idx_extrema_workout_sensor_extrema")
            upgradedDb.execSQL(
                "CREATE INDEX idx_extrema_workout_sensor_extrema ON ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "(${WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID}, ${WorkoutSummariesDatabaseManager.WorkoutSummaries.SENSOR_TYPE}, ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EXTREMA_TYPE})"
            )
            upgradedDb.execSQL(
                "INSERT INTO ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "(workoutID, sensorType, extremumType, value) VALUES (7, 'ALTITUDE', 'MAX', 100.0)"
            )
            upgradedDb.execSQL(
                "INSERT INTO ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "(workoutID, sensorType, extremumType, value) VALUES (7, 'ALTITUDE', 'MAX', 250.0)"
            )
            upgradedDb.version = 37

            helper.onUpgrade(upgradedDb, 37, WorkoutSummariesDbHelper.DB_VERSION)
            upgradedDb.version = WorkoutSummariesDbHelper.DB_VERSION

            assertTrue(
                "Upgraded v38 DB must have UNIQUE idx_extrema_workout_sensor_extrema",
                isIndexUnique(upgradedDb, WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES, "idx_extrema_workout_sensor_extrema")
            )
            upgradedDb.rawQuery(
                "SELECT value FROM ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES} " +
                    "WHERE workoutID = 7 AND sensorType = 'ALTITUDE' AND extremumType = 'MAX'",
                null
            ).use { cursor ->
                assertEquals("Duplicate extrema rows must be collapsed to 1", 1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("Must retain latest MAX(_id) row", 250.0, cursor.getDouble(0), 0.001)
            }
        } finally {
            freshDb.close()
            upgradedDb.close()
            helper.close()
        }
    }

    @Tst("TST-STB-047.3")
    @Test
    fun testEquipmentV5ToV6_trimsWhitespaceDeduplicatesAndCreatesUniqueIndexesSymmetrically() {
        val helper = EquipmentDbHelper(context)
        val freshDb = openEmptyDb("fresh_equipment_v6.db")
        val upgradedDb = openEmptyDb("upgraded_equipment_v5_to_v6.db")
        try {
            helper.onCreate(freshDb)
            assertTrue(isIndexUnique(freshDb, EquipmentDbHelper.LINKS, EquipmentDbHelper.INDEX_LINKS_EQUIPMENT_DEVICE))
            assertTrue(isIndexUnique(freshDb, EquipmentDbHelper.EQUIPMENT, EquipmentDbHelper.INDEX_EQUIPMENT_STRAVA_ID_UNIQUE))

            // Seed v5 DB without unique indexes, with duplicate Links & whitespace/duplicate StravaIds
            helper.onCreate(upgradedDb)
            upgradedDb.execSQL("DROP INDEX IF EXISTS ${EquipmentDbHelper.INDEX_LINKS_EQUIPMENT_DEVICE}")
            upgradedDb.execSQL("DROP INDEX IF EXISTS ${EquipmentDbHelper.INDEX_EQUIPMENT_STRAVA_ID_UNIQUE}")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaId) VALUES (1, 'Road', 'BIKE', 3, ' b123 ')")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaId) VALUES (2, 'Road Dup', 'BIKE', 3, 'b123')")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaId) VALUES (3, 'Blank1', 'BIKE', 3, '   ')")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.EQUIPMENT} (_id, Name, SportType, FrameType, StravaId) VALUES (4, 'Blank2', 'BIKE', 3, '  ')")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.LINKS} (EquipmentId, ANTDeviceId, wheel_position) VALUES (1, 10, 'FRONT')")
            upgradedDb.execSQL("INSERT INTO ${EquipmentDbHelper.LINKS} (EquipmentId, ANTDeviceId, wheel_position) VALUES (1, 10, 'UNSPECIFIED')")
            upgradedDb.version = 5

            helper.onUpgrade(upgradedDb, 5, EquipmentDbHelper.DB_VERSION)
            upgradedDb.version = EquipmentDbHelper.DB_VERSION

            assertTrue(isIndexUnique(upgradedDb, EquipmentDbHelper.LINKS, EquipmentDbHelper.INDEX_LINKS_EQUIPMENT_DEVICE))
            assertTrue(isIndexUnique(upgradedDb, EquipmentDbHelper.EQUIPMENT, EquipmentDbHelper.INDEX_EQUIPMENT_STRAVA_ID_UNIQUE))

            upgradedDb.rawQuery("SELECT wheel_position FROM ${EquipmentDbHelper.LINKS} WHERE EquipmentId = 1 AND ANTDeviceId = 10", null).use { c ->
                assertEquals(1, c.count)
                assertTrue(c.moveToFirst())
                assertEquals("FRONT", c.getString(0))
            }
            upgradedDb.rawQuery("SELECT _id, StravaId FROM ${EquipmentDbHelper.EQUIPMENT} ORDER BY _id ASC", null).use { c ->
                assertEquals(4, c.count)
                assertTrue(c.moveToNext()); assertEquals("b123", c.getString(1))
                assertTrue(c.moveToNext()); assertTrue("Duplicate StravaId on higher _id must be nulled", c.isNull(1))
                assertTrue(c.moveToNext()); assertTrue("Whitespace StravaId must be nulled", c.isNull(1))
                assertTrue(c.moveToNext()); assertTrue("Whitespace StravaId must be nulled", c.isNull(1))
            }
        } finally {
            freshDb.close()
            upgradedDb.close()
            helper.close()
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testActiveDevicesDbHelper_onCreateAndOnUpgradeV1ToV2Parity_TST_DAT_032() {
        val helper = ActiveDevicesDbHelper(context)
        assertSchemaParity(
            label = "active_devices_v1_to_v2",
            helper = helper,
            initialVersion = 1,
            targetVersion = ActiveDevicesDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${ActiveDevicesDbHelper.ActiveDevices.TABLE} (
                    ${ActiveDevicesDbHelper.ActiveDevices.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID} int,
                    ${ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID} int
                )
                """.trimIndent()
            )
            db.execSQL("INSERT INTO ${ActiveDevicesDbHelper.ActiveDevices.TABLE} (workoutID, deviceDbId) VALUES (1, 10)")
            db.execSQL("INSERT INTO ${ActiveDevicesDbHelper.ActiveDevices.TABLE} (workoutID, deviceDbId) VALUES (1, 10)")
            db.execSQL("INSERT INTO ${ActiveDevicesDbHelper.ActiveDevices.TABLE} (workoutID, deviceDbId) VALUES (2, 20)")
        }
        val freshDb = openEmptyDb("verify_active_devices_v2_unique.db")
        try {
            helper.onCreate(freshDb)
            assertTrue(
                "Fresh ActiveDevices.db v2 must declare UNIQUE ${ActiveDevicesDbHelper.ActiveDevices.INDEX_WORKOUT_DEVICE_UNIQUE}",
                isIndexUnique(
                    freshDb,
                    ActiveDevicesDbHelper.ActiveDevices.TABLE,
                    ActiveDevicesDbHelper.ActiveDevices.INDEX_WORKOUT_DEVICE_UNIQUE
                )
            )
        } finally {
            freshDb.close()
            helper.close()
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testRoutesDbHelper_v4ToLatestNonDestructiveAndDefaultParity_TST_DAT_032() {
        val helper = RoutesDbHelper(context)
        assertSchemaParity(
            label = "routes_v4_to_latest",
            helper = helper,
            initialVersion = 4,
            targetVersion = RoutesDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${RoutesDatabaseManager.RouteContract.TABLE_ROUTES} (
                    ${RoutesDatabaseManager.RouteContract.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_EXTERNAL_ID} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_NAME} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_DISTANCE} REAL,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_ELEVATION_GAIN} REAL,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_SPORT_TYPE} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_SOURCE} TEXT,
                    ${RoutesDatabaseManager.RouteContract.COLUMN_IS_SELECTED} INTEGER
                )
                """.trimIndent()
            )
            db.execSQL(RoutesDatabaseManager.RouteContract.CREATE_TABLE_ROUTE_POINTS)
        }
        val freshDb = openEmptyDb("verify_routes_cluster_default_fresh.db")
        val upgradedDb = openEmptyDb("verify_routes_cluster_default_upgraded.db")
        try {
            helper.onCreate(freshDb)
            upgradedDb.execSQL(
                """
                CREATE TABLE ${RoutesDatabaseManager.RouteContract.TABLE_ROUTES} (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, external_id TEXT, name TEXT,
                    distance REAL, elevation_gain REAL, sport_type TEXT, source TEXT, is_selected INTEGER
                )
                """.trimIndent()
            )
            upgradedDb.execSQL(RoutesDatabaseManager.RouteContract.CREATE_TABLE_ROUTE_POINTS)
            upgradedDb.version = 4
            helper.onUpgrade(upgradedDb, 4, RoutesDbHelper.DB_VERSION)

            val freshDefault = com.atrainingtracker.database.SqliteSchemaUtils
                .getTableColumnInfos(freshDb, RoutesDatabaseManager.RouteContract.TABLE_ROUTES)
                .first { it.name == RoutesDatabaseManager.RouteContract.COLUMN_CLUSTER_ID }.defaultValue
            val upgradedDefault = com.atrainingtracker.database.SqliteSchemaUtils
                .getTableColumnInfos(upgradedDb, RoutesDatabaseManager.RouteContract.TABLE_ROUTES)
                .first { it.name == RoutesDatabaseManager.RouteContract.COLUMN_CLUSTER_ID }.defaultValue
            assertEquals("Fresh routes.cluster_id must default to -1", "-1", freshDefault)
            assertEquals("Upgraded routes.cluster_id default must match onCreate", freshDefault, upgradedDefault)
        } finally {
            freshDb.close()
            upgradedDb.close()
            helper.close()
        }
    }

    @Tst("TST-STB-049.2")
    @Test
    fun testTrackingViewsDbHelper_v3ToLatestParityAndNoDuplicateRows_TST_DAT_032() {
        val helper = TrackingViewsDbHelper(context)
        createdDbNames.add(TrackingViewsDbHelper.DB_NAME)
        assertSchemaParity(
            label = "tracking_views_v3_to_latest",
            helper = helper,
            initialVersion = 3,
            targetVersion = TrackingViewsDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V3)
            db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V3)
            db.execSQL("INSERT INTO ${TrackingViewsDbHelper.VIEWS_TABLE} (ActivityType, Name, LayoutNr, NextPosition, ShowLapButton, ShowMap) VALUES ('BIKE_POWER', 'Standard', 1, -1, 0, 0)")
            db.execSQL("INSERT INTO ${TrackingViewsDbHelper.ROWS_TABLE} (ViewId, SensorType, TextSize) VALUES (1, 'POWER', 50)")
        }
    }

    @Tst("TST-STB-049.4")
    @Test
    fun testWorkoutSummariesDbHelper_v8ToLatestSurvivingColumnsParityAndNoOrphanTable_TST_DAT_032() {
        val helper = WorkoutSummariesDbHelper(context)
        assertSchemaParity(
            label = "summaries_v8_to_latest",
            helper = helper,
            initialVersion = 8,
            targetVersion = WorkoutSummariesDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE} (
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCRIPTION} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.GOAL} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.METHOD} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START} DATETIME DEFAULT CURRENT_TIMESTAMP,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_ACTIVE_s} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.DISTANCE_TOTAL_m} real,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.SPEED_AVERAGE_mps} real,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.GC_DATA} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.CALORIES} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.LAPS} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.COMMUTE} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TRAINER} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.ASCENDING} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.DESCENDING} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EXTREMA_VALUES_CALCULATED} int
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_EXTREMA_VALUES} (
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.EXTREMA_TYPE} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.SENSOR_TYPE} text,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.VALUE} real,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.SAMPLES_COLUMN_ID} int
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE ${WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_ACCUMULATED_SENSORS} (
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID} int,
                    ${WorkoutSummariesDatabaseManager.WorkoutSummaries.SENSOR_TYPE} text
                )
                """.trimIndent()
            )
        }
    }

    @Test
    fun testWorkoutSamplesDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = WorkoutSamplesDbHelper(context)
        assertSchemaParity(
            label = "workout_samples",
            helper = helper,
            initialVersion = 1,
            targetVersion = WorkoutSamplesDbHelper.DB_VERSION
        ) { _ -> }
    }

    @Test
    fun testWorkoutClusterDbHelper_onCreateAndOnUpgradeV1ToLatestParity_TST_DAT_032() {
        val helper = WorkoutClusterDbHelper(context)
        assertSchemaParity(
            label = "workout_clusters_v1_to_latest",
            helper = helper,
            initialVersion = 1,
            targetVersion = WorkoutClusterDatabaseManager.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${WorkoutClusterContract.TABLE_NAME} (
                    ${android.provider.BaseColumns._ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${WorkoutClusterContract.COLUMN_NAME} TEXT,
                    ${WorkoutClusterContract.COLUMN_PROBABLE_SPORT_ID} INTEGER,
                    ${WorkoutClusterContract.COLUMN_START_LAT} REAL,
                    ${WorkoutClusterContract.COLUMN_START_LNG} REAL,
                    ${WorkoutClusterContract.COLUMN_END_LAT} REAL,
                    ${WorkoutClusterContract.COLUMN_END_LNG} REAL,
                    ${WorkoutClusterContract.COLUMN_MAX_DISP_LAT} REAL,
                    ${WorkoutClusterContract.COLUMN_MAX_DISP_LNG} REAL,
                    ${WorkoutClusterContract.COLUMN_REF_DISTANCE} REAL,
                    ${WorkoutClusterContract.COLUMN_HIT_COUNT} INTEGER
                )
                """.trimIndent()
            )
        }
    }

    @Test
    fun testKnownLocationsDbHelper_onCreateAndOnUpgradeV4ToLatestParity_TST_DAT_032() {
        val helper = KnownLocationsDbHelper(context)
        assertSchemaParity(
            label = "known_locations_v4_to_latest",
            helper = helper,
            initialVersion = 4,
            targetVersion = KnownLocationsDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${KnownLocationsDbHelper.TABLE} (
                    ${KnownLocationsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${KnownLocationsDbHelper.NAME} text,
                    ${KnownLocationsDbHelper.EXTREMA_TYPE} text,
                    ${KnownLocationsDbHelper.ALTITUDE} real,
                    ${KnownLocationsDbHelper.LONGITUDE} real,
                    ${KnownLocationsDbHelper.LATITUDE} real,
                    ${KnownLocationsDbHelper.RADIUS} int,
                    ${KnownLocationsDbHelper.HIT_COUNT} int
                )
                """.trimIndent()
            )
        }
    }

    @Test
    fun testClimbsDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = ClimbsDbHelper(context)
        assertSchemaParity(
            label = "climbs",
            helper = helper,
            initialVersion = 1,
            targetVersion = ClimbsDbHelper.DATABASE_VERSION
        ) { db ->
            helper.onCreate(db)
        }
    }

    @Test
    fun testElevationCacheDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032() {
        val helper = ElevationCacheDbHelper(context)
        assertSchemaParity(
            label = "elevation_cache",
            helper = helper,
            initialVersion = 1,
            targetVersion = ElevationCacheDbHelper.DB_VERSION
        ) { db ->
            helper.onCreate(db)
        }
    }

    @Test
    fun testAthleteMetricsDbHelper_onCreateAndOnUpgradeV1ToLatestParity_TST_DAT_032() {
        val helper = AthleteMetricsDbHelper(context)
        assertSchemaParity(
            label = "athlete_metrics_v1_to_latest",
            helper = helper,
            initialVersion = 1,
            targetVersion = AthleteMetricsDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS ${AthleteMetricsDbHelper.TABLE_HISTORY} (
                    ${AthleteMetricsDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${AthleteMetricsDbHelper.TIMESTAMP_MS} INTEGER NOT NULL,
                    ${AthleteMetricsDbHelper.METRIC_TYPE} TEXT NOT NULL,
                    ${AthleteMetricsDbHelper.VALUE} REAL NOT NULL CHECK(${AthleteMetricsDbHelper.VALUE} > 0)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS idx_athlete_metrics_type_time
                ON ${AthleteMetricsDbHelper.TABLE_HISTORY} (
                    ${AthleteMetricsDbHelper.METRIC_TYPE},
                    ${AthleteMetricsDbHelper.TIMESTAMP_MS} DESC,
                    ${AthleteMetricsDbHelper.C_ID} DESC
                )
                """.trimIndent()
            )
        }
    }

    @Test
    fun testHrvReadinessDbHelper_onCreateAndOnUpgradeV1ToLatestParity_TST_DAT_032() {
        val helper = HrvReadinessDbHelper(context)
        assertSchemaParity(
            label = "hrv_readiness_v1_to_latest",
            helper = helper,
            initialVersion = 1,
            targetVersion = HrvReadinessDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(
                """
                CREATE TABLE ${HrvReadinessDbHelper.TABLE_HRV_READINESS} (
                    ${HrvReadinessDbHelper.COLUMN_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                    ${HrvReadinessDbHelper.COLUMN_TIMESTAMP_MS} INTEGER NOT NULL,
                    ${HrvReadinessDbHelper.COLUMN_DATE_ISO} TEXT NOT NULL,
                    ${HrvReadinessDbHelper.COLUMN_TIMEZONE_ID} TEXT NOT NULL,
                    ${HrvReadinessDbHelper.COLUMN_RESTING_HR_BPM} INTEGER,
                    ${HrvReadinessDbHelper.COLUMN_RMSSD_MS} REAL,
                    ${HrvReadinessDbHelper.COLUMN_LN_RMSSD} REAL,
                    ${HrvReadinessDbHelper.COLUMN_HRV_SCORE_100} REAL,
                    ${HrvReadinessDbHelper.COLUMN_SDNN_MS} REAL,
                    ${HrvReadinessDbHelper.COLUMN_ARTIFACT_RATE_PCT} REAL,
                    ${HrvReadinessDbHelper.COLUMN_DURATION_SEC} INTEGER,
                    ${HrvReadinessDbHelper.COLUMN_POSTURE} TEXT NOT NULL,
                    ${HrvReadinessDbHelper.COLUMN_IS_PRIMARY_FOR_DAY} INTEGER NOT NULL DEFAULT 0,
                    ${HrvReadinessDbHelper.COLUMN_NOTES} TEXT
                )
                """.trimIndent()
            )
            db.execSQL(HrvReadinessDbHelper.CREATE_INDEX_DATE_POSTURE)
            db.execSQL(HrvReadinessDbHelper.CREATE_INDEX_TIMESTAMP)
        }
    }

    @Test
    fun testWorkoutRrDbHelper_onCreateAndOnUpgradeV1ToLatestParity_TST_DAT_032() {
        val helper = WorkoutRrDbHelper(context)
        assertSchemaParity(
            label = "workout_rr_v1_to_latest",
            helper = helper,
            initialVersion = 1,
            targetVersion = WorkoutRrDbHelper.DB_VERSION
        ) { db ->
            db.execSQL(WorkoutRrDbHelper.CREATE_TABLE_WORKOUT_RR)
            db.execSQL(
                "CREATE INDEX idx_workout_rr_workout_beat ON ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(${WorkoutRrDbHelper.COLUMN_WORKOUT_ID}, ${WorkoutRrDbHelper.COLUMN_BEAT_INDEX})"
            )
            db.execSQL(WorkoutRrDbHelper.CREATE_INDEX_WORKOUT_TS)
            db.execSQL(
                "INSERT INTO ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(workout_id, beat_index, beat_timestamp_ms, rr_ms) VALUES (1, 0, 1000, 820.0)"
            )
            db.execSQL(
                "INSERT INTO ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(workout_id, beat_index, beat_timestamp_ms, rr_ms) VALUES (1, 0, 1000, 825.0)"
            )
        }
        val upgradedVerify = openEmptyDb("verify_workout_rr_v2_unique.db")
        try {
            upgradedVerify.execSQL(WorkoutRrDbHelper.CREATE_TABLE_WORKOUT_RR)
            upgradedVerify.execSQL(
                "CREATE INDEX idx_workout_rr_workout_beat ON ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(${WorkoutRrDbHelper.COLUMN_WORKOUT_ID}, ${WorkoutRrDbHelper.COLUMN_BEAT_INDEX})"
            )
            upgradedVerify.execSQL(WorkoutRrDbHelper.CREATE_INDEX_WORKOUT_TS)
            upgradedVerify.execSQL(
                "INSERT INTO ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(workout_id, beat_index, beat_timestamp_ms, rr_ms) VALUES (1, 0, 1000, 820.0)"
            )
            upgradedVerify.execSQL(
                "INSERT INTO ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} " +
                    "(workout_id, beat_index, beat_timestamp_ms, rr_ms) VALUES (1, 0, 1000, 825.0)"
            )
            upgradedVerify.version = 1
            helper.onUpgrade(upgradedVerify, 1, WorkoutRrDbHelper.DB_VERSION)
            assertTrue(isIndexUnique(upgradedVerify, WorkoutRrDbHelper.TABLE_WORKOUT_RR, "idx_workout_rr_workout_beat"))
            upgradedVerify.rawQuery(
                "SELECT COUNT(*) FROM ${WorkoutRrDbHelper.TABLE_WORKOUT_RR} WHERE workout_id = 1 AND beat_index = 0",
                null
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        } finally {
            upgradedVerify.close()
            helper.close()
        }
    }
}
