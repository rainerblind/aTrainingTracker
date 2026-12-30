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

package com.atrainingtracker.banalservice.database

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.SportTypeDbHelper
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real SQLite migration and data preservation verification suite for SportTypeDbHelper (TST-MIG-042.2, REQ-MIG-045; TST-DAT-032, REQ-DAT-036).
 * Tests authentic DDL/DML execution in SQLite backed by Robolectric, verifying custom sport preservation and WALK migration.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SportTypeRealSqliteMigrationTest {

    private lateinit var context: Context
    private val dbName = "test_sport_type_migration.db"
    private var db: SQLiteDatabase? = null
    private lateinit var helper: SportTypeDbHelper

    private val createV1SportTypeTable = """
        create table ${SportType.TABLE} (
            ${SportType.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
            ${SportType.UI_NAME} text,
            ${SportType.BASE_SPORT_TYPE} text,
            ${SportType.GOLDEN_CHEETAH_NAME} text,
            ${SportType.TCX_NAME} text,
            ${SportType.STRAVA_NAME} text,
            ${SportType.RUNKEEPER_NAME} text,
            ${SportType.TRAINING_PEAKS_NAME} text,
            ${SportType.MIN_AVG_SPEED} real,
            ${SportType.MAX_AVG_SPEED} real
        )
    """.trimIndent()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        context.deleteDatabase(dbName)
        db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        helper = SportTypeDbHelper(context)
    }

    @After
    fun tearDown() {
        runCatching { helper.close() }
        RealSqliteTestHelper.cleanupDatabase(db, dbName)
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun scaffoldV1Schema(database: SQLiteDatabase) {
        database.execSQL(createV1SportTypeTable)
        database.version = 1

        // Insert default sports at v1 (WALK has baseSportType = UNKNOWN)
        val defaultSports = listOf(
            Triple(1L, "Other", BSportType.UNKNOWN.name),
            Triple(2L, "Run", BSportType.RUN.name),
            Triple(3L, "Bike", BSportType.BIKE.name),
            Triple(4L, "Walk", BSportType.UNKNOWN.name),
            Triple(5L, "MTB", BSportType.BIKE.name)
        )
        for ((id, name, baseType) in defaultSports) {
            val cv = ContentValues().apply {
                put(SportType.C_ID, id)
                put(SportType.UI_NAME, name)
                put(SportType.BASE_SPORT_TYPE, baseType)
            }
            database.insertOrThrow(SportType.TABLE, null, cv)
        }
    }

    @Test
    fun testUpgradeV1ToV3PreservesCustomSportsAndUpdatesWalk() {
        val database = checkNotNull(db)
        scaffoldV1Schema(database)

        // Insert custom user-defined sport types at v1
        val customSport1 = ContentValues().apply {
            put(SportType.C_ID, 6L)
            put(SportType.UI_NAME, "Rollerblading")
            put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
            put(SportType.STRAVA_NAME, "InlineSkate")
        }
        database.insertOrThrow(SportType.TABLE, null, customSport1)

        val customSport2 = ContentValues().apply {
            put(SportType.C_ID, 7L)
            put(SportType.UI_NAME, "Kayaking")
            put(SportType.BASE_SPORT_TYPE, BSportType.UNKNOWN.name)
            put(SportType.STRAVA_NAME, "Kayaking")
        }
        database.insertOrThrow(SportType.TABLE, null, customSport2)

        // Verify pre-upgrade row count = 7
        assertEquals(7L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))

        // Execute real SQLite upgrade v1 -> v3
        helper.onUpgrade(database, 1, 3)
        database.version = 3

        // Assert table was NOT dropped and row count is still 7
        assertTrue("Table SportTypes must exist", RealSqliteTestHelper.hasTable(database, SportType.TABLE))
        assertEquals("All 7 sport types must be preserved", 7L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))

        // Assert is_placeholder column was added
        assertTrue("Column is_placeholder must exist after upgrade", RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.IS_PLACEHOLDER))
        val placeholderCol = RealSqliteTestHelper.getColumn(database, SportType.TABLE, SportType.IS_PLACEHOLDER)
        assertNotNull(placeholderCol)
        assertEquals("0", placeholderCol?.dfltValue)

        // Assert WALK (_id = 4) was updated to BSportType.RUN
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("4"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val baseTypeIdx = cursor.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE)
            val placeholderIdx = cursor.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)
            assertEquals(BSportType.RUN.name, cursor.getString(baseTypeIdx))
            assertEquals(0, cursor.getInt(placeholderIdx))
        }

        // Assert custom sport 6 is preserved intact
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("6"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Rollerblading", cursor.getString(cursor.getColumnIndexOrThrow(SportType.UI_NAME)))
            assertEquals(BSportType.RUN.name, cursor.getString(cursor.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE)))
            assertEquals("InlineSkate", cursor.getString(cursor.getColumnIndexOrThrow(SportType.STRAVA_NAME)))
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)))
        }

        // Assert custom sport 7 is preserved intact
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("7"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Kayaking", cursor.getString(cursor.getColumnIndexOrThrow(SportType.UI_NAME)))
            assertEquals(BSportType.UNKNOWN.name, cursor.getString(cursor.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE)))
            assertEquals("Kayaking", cursor.getString(cursor.getColumnIndexOrThrow(SportType.STRAVA_NAME)))
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)))
        }
    }

    @Test
    fun testUpgradeV2ToV3AddsPlaceholderColumnWithoutModifyingData() {
        val database = checkNotNull(db)
        scaffoldV1Schema(database)
        // Perform v1 -> v2 upgrade (WALK updated)
        helper.onUpgrade(database, 1, 2)
        database.version = 2

        // Insert custom sport at v2
        val customSport = ContentValues().apply {
            put(SportType.C_ID, 6L)
            put(SportType.UI_NAME, "Rowing")
            put(SportType.BASE_SPORT_TYPE, BSportType.UNKNOWN.name)
        }
        database.insertOrThrow(SportType.TABLE, null, customSport)

        // Upgrade v2 -> v3
        helper.onUpgrade(database, 2, 3)
        database.version = 3

        assertTrue(RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.IS_PLACEHOLDER))
        assertEquals(6L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))

        // Query custom sport
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("6"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Rowing", cursor.getString(cursor.getColumnIndexOrThrow(SportType.UI_NAME)))
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)))
        }
    }

    @Test
    fun testDowngradeThrowsSQLiteExceptionAndDoesNotDropTable() {
        val database = checkNotNull(db)
        scaffoldV1Schema(database)
        helper.onUpgrade(database, 1, 3)
        database.version = 3

        try {
            helper.onDowngrade(database, 3, 2)
            fail("Expected SQLiteException on downgrade")
        } catch (e: SQLiteException) {
            assertTrue("Exception should explain downgrade not supported", e.message?.contains("Downgrade from 3 to 2 is not supported") == true)
        }

        // Table and data must remain intact
        assertTrue(RealSqliteTestHelper.hasTable(database, SportType.TABLE))
        assertEquals(5L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))
    }

    /**
     * TST-SET-142.1 (REQ-SET-142.1): Fresh v4 onCreate seeds 7 built-in defaults including
     * Gravel (ID 6, BIKE) and Hike (ID 7, RUN) with validated speed bands, export names, and canDelete.
     */
    @Test
    fun testFreshV4OnCreate_seedsSevenDefaultsWithGravelAndHikeAndSchemaParity_TST_SET_142_1() {
        val freshDbName = "test_sport_type_v4_fresh.db"
        context.deleteDatabase(freshDbName)
        val freshDb = context.openOrCreateDatabase(freshDbName, Context.MODE_PRIVATE, null)
        try {
            helper.onCreate(freshDb)
            freshDb.version = SportTypeDbHelper.DB_VERSION

            assertEquals(6, SportTypeDbHelper.DB_VERSION)
            assertEquals(7L, RealSqliteTestHelper.getRowCount(freshDb, SportType.TABLE))
            assertTrue(SportTypeDatabaseManager.canDelete(6L))
            assertTrue(SportTypeDatabaseManager.canDelete(7L))
            assertEquals(5L, SportTypeDatabaseManager.SYSTEM_SPORT_ID_THRESHOLD)

            freshDb.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("6"), null, null, null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Gravel", c.getString(c.getColumnIndexOrThrow(SportType.UI_NAME)))
                assertEquals(BSportType.BIKE.name, c.getString(c.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE)))
                assertEquals("gravel", c.getString(c.getColumnIndexOrThrow(SportType.GOLDEN_CHEETAH_NAME)))
                assertEquals("GravelRide", c.getString(c.getColumnIndexOrThrow(SportType.STRAVA_NAME)))
                assertEquals("Biking", c.getString(c.getColumnIndexOrThrow(SportType.TCX_NAME)))
                assertEquals("Cycling", c.getString(c.getColumnIndexOrThrow(SportType.RUNKEEPER_NAME)))
                assertEquals("Bike", c.getString(c.getColumnIndexOrThrow(SportType.TRAINING_PEAKS_NAME)))
                assertEquals(4.75, c.getDouble(c.getColumnIndexOrThrow(SportType.MIN_AVG_SPEED)), 0.05)
                assertEquals(8.75, c.getDouble(c.getColumnIndexOrThrow(SportType.MAX_AVG_SPEED)), 0.05)
                assertEquals(0, c.getInt(c.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)))
            }

            freshDb.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("7"), null, null, null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Hike", c.getString(c.getColumnIndexOrThrow(SportType.UI_NAME)))
                assertEquals(BSportType.RUN.name, c.getString(c.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE)))
                assertEquals("hike", c.getString(c.getColumnIndexOrThrow(SportType.GOLDEN_CHEETAH_NAME)))
                assertEquals("Hike", c.getString(c.getColumnIndexOrThrow(SportType.STRAVA_NAME)))
                assertEquals("Walking", c.getString(c.getColumnIndexOrThrow(SportType.TCX_NAME)))
                assertEquals("Hiking", c.getString(c.getColumnIndexOrThrow(SportType.RUNKEEPER_NAME)))
                assertEquals("Walk", c.getString(c.getColumnIndexOrThrow(SportType.TRAINING_PEAKS_NAME)))
                assertEquals(0.1, c.getDouble(c.getColumnIndexOrThrow(SportType.MIN_AVG_SPEED)), 0.05)
                assertEquals(2.0, c.getDouble(c.getColumnIndexOrThrow(SportType.MAX_AVG_SPEED)), 0.05)
                assertEquals(0, c.getInt(c.getColumnIndexOrThrow(SportType.IS_PLACEHOLDER)))
            }

            // Verify PRAGMA table_info parity between fresh v6 onCreate and chained v1 -> v6 upgrade
            val upgradedDb = checkNotNull(db)
            scaffoldV1Schema(upgradedDb)
            helper.onUpgrade(upgradedDb, 1, 6)
            upgradedDb.version = 6
            assertEquals(
                RealSqliteTestHelper.getTableColumns(freshDb, SportType.TABLE),
                RealSqliteTestHelper.getTableColumns(upgradedDb, SportType.TABLE)
            )
            assertEquals(7L, RealSqliteTestHelper.getRowCount(upgradedDb, SportType.TABLE))
        } finally {
            RealSqliteTestHelper.cleanupDatabase(freshDb, freshDbName)
        }
    }

    /**
     * TST-SET-142.2 (REQ-SET-142.2): Upgrading v3 -> v4 preserves existing custom user sports at IDs 6 & 7
     * and inserts Gravel & Hike via AUTOINCREMENT at IDs >= 8; v4 -> v3 downgrade strictly throws.
     */
    @Test
    fun testUpgradeV3ToV4_preservesCustomIds6And7AndAppendsGravelAndHike_TST_SET_142_2() {
        val database = checkNotNull(db)
        scaffoldV1Schema(database)
        helper.onUpgrade(database, 1, 3)
        database.version = 3

        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 6L)
            put(SportType.UI_NAME, "Rollerblading")
            put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
            put(SportType.STRAVA_NAME, "InlineSkate")
            put(SportType.IS_PLACEHOLDER, 0)
        })
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 7L)
            put(SportType.UI_NAME, "Kayaking")
            put(SportType.BASE_SPORT_TYPE, BSportType.UNKNOWN.name)
            put(SportType.STRAVA_NAME, "Kayaking")
            put(SportType.IS_PLACEHOLDER, 0)
        })

        helper.onUpgrade(database, 3, 4)
        database.version = 4

        assertEquals(9L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("6"), null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Rollerblading", c.getString(c.getColumnIndexOrThrow(SportType.UI_NAME)))
        }
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("7"), null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Kayaking", c.getString(c.getColumnIndexOrThrow(SportType.UI_NAME)))
        }
        database.query(SportType.TABLE, null, "${SportType.STRAVA_NAME} = ?", arrayOf("GravelRide"), null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertTrue("Gravel must be inserted at ID >= 8", c.getLong(c.getColumnIndexOrThrow(SportType.C_ID)) >= 8L)
        }
        database.query(SportType.TABLE, null, "${SportType.STRAVA_NAME} = ?", arrayOf("Hike"), null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertTrue("Hike must be inserted at ID >= 8", c.getLong(c.getColumnIndexOrThrow(SportType.C_ID)) >= 8L)
        }

        // Idempotency: re-running upgrade adds 0 rows
        helper.onUpgrade(database, 3, 4)
        assertEquals(9L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))

        // Downgrade v4 -> v3 must throw SQLiteException without dropping table
        try {
            helper.onDowngrade(database, 4, 3)
            fail("Expected SQLiteException on v4 -> v3 downgrade")
        } catch (e: SQLiteException) {
            assertTrue(e.message?.contains("Downgrade from 4 to 3 is not supported") == true)
        }
        assertEquals(9L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))
    }

    /**
     * TST-SET-142.2 (REQ-SET-142.2): Non-destructive v3 -> v4 upgrade deduplicates case-insensitively
     * across English name, localized Unicode name ("RANDONNÉE", "WĘDRÓWKA"), Strava name, and
     * NULL is_placeholder, while ignoring is_placeholder = 1 rows and inverted user speed prefs.
     */
    @Test
    fun testUpgradeV3ToV4_deduplicatesUnicodeAndStravaAndIgnoresPlaceholdersAndInvertedPrefs_TST_SET_142_2() {
        val database = checkNotNull(db)
        scaffoldV1Schema(database)
        helper.onUpgrade(database, 1, 3)
        database.version = 3

        // Custom lowercase "gravel" with Strava "Ride" and NULL is_placeholder (must be preserved, no duplicate)
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 6L)
            put(SportType.UI_NAME, "  gravel ")
            put(SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportType.STRAVA_NAME, "Ride")
            putNull(SportType.IS_PLACEHOLDER)
        })
        // Placeholder row named "Hike" (is_placeholder = 1) MUST NOT suppress seeding active Hike
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 7L)
            put(SportType.UI_NAME, "Hike")
            put(SportType.BASE_SPORT_TYPE, BSportType.UNKNOWN.name)
            put(SportType.STRAVA_NAME, "Hike")
            put(SportType.IS_PLACEHOLDER, 1)
        })

        // Configure inverted speed preferences to verify resolveSpeedBand fallback during upgrade
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit()
            .putString("minWalkSpeed", "10.0")
            .putString("maxWalkSpeed", "2.0")
            .putString("maxRunSpeed", "30.0")
            .putString("maxMTBSpeed", "15.0")
            .commit()

        helper.onUpgrade(database, 3, 4)

        // 5 original + 1 custom gravel (6) + 1 placeholder (7) + 1 new active Hike (8) = 8 rows
        assertEquals(8L, RealSqliteTestHelper.getRowCount(database, SportType.TABLE))
        // Verify custom "gravel" preserved untouched
        database.query(SportType.TABLE, null, "${SportType.C_ID} = ?", arrayOf("6"), null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("  gravel ", c.getString(c.getColumnIndexOrThrow(SportType.UI_NAME)))
            assertEquals("Ride", c.getString(c.getColumnIndexOrThrow(SportType.STRAVA_NAME)))
        }
        // Verify active Hike was seeded with canonical non-inverted fallback speed band [0.1, 2.0]
        database.query(
            SportType.TABLE, null,
            "${SportType.STRAVA_NAME} = ? AND ${SportType.IS_PLACEHOLDER} = 0",
            arrayOf("Hike"), null, null, null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.getLong(c.getColumnIndexOrThrow(SportType.C_ID)) >= 8L)
            assertEquals(0.1, c.getDouble(c.getColumnIndexOrThrow(SportType.MIN_AVG_SPEED)), 1e-6)
            assertEquals(2.0, c.getDouble(c.getColumnIndexOrThrow(SportType.MAX_AVG_SPEED)), 1e-6)
        }

        // Unicode case-insensitive dedup check with French ("RANDONNÉE") & Polish ("WĘDRÓWKA") localized contexts
        val frConfig = android.content.res.Configuration(context.resources.configuration).apply {
            setLocale(java.util.Locale.FRENCH)
        }
        val frHelper = SportTypeDbHelper(context.createConfigurationContext(frConfig))
        val frDbName = "test_sport_type_v4_fr.db"
        context.deleteDatabase(frDbName)
        val frDb = context.openOrCreateDatabase(frDbName, Context.MODE_PRIVATE, null)
        try {
            scaffoldV1Schema(frDb)
            frHelper.onUpgrade(frDb, 1, 3)
            frDb.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
                put(SportType.C_ID, 6L)
                put(SportType.UI_NAME, "RANDONNÉE")
                put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
                put(SportType.STRAVA_NAME, "Walk")
                put(SportType.IS_PLACEHOLDER, 0)
            })
            frDb.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
                put(SportType.C_ID, 7L)
                put(SportType.UI_NAME, "Mon Vélo Tout Chemin")
                put(SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
                put(SportType.STRAVA_NAME, "gravelride")
                put(SportType.IS_PLACEHOLDER, 0)
            })
            frHelper.onUpgrade(frDb, 3, 4)
            assertEquals("French RANDONNÉE & Strava gravelride must both suppress duplicates", 7L, RealSqliteTestHelper.getRowCount(frDb, SportType.TABLE))
        } finally {
            frHelper.close()
            RealSqliteTestHelper.cleanupDatabase(frDb, frDbName)
        }

        val plConfig = android.content.res.Configuration(context.resources.configuration).apply {
            setLocale(java.util.Locale.forLanguageTag("pl"))
        }
        val plHelper = SportTypeDbHelper(context.createConfigurationContext(plConfig))
        val plDbName = "test_sport_type_v4_pl.db"
        context.deleteDatabase(plDbName)
        val plDb = context.openOrCreateDatabase(plDbName, Context.MODE_PRIVATE, null)
        try {
            scaffoldV1Schema(plDb)
            plHelper.onUpgrade(plDb, 1, 3)
            plDb.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
                put(SportType.C_ID, 6L)
                put(SportType.UI_NAME, "WĘDRÓWKA")
                put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
                put(SportType.STRAVA_NAME, "Walk")
                put(SportType.IS_PLACEHOLDER, 0)
            })
            plHelper.onUpgrade(plDb, 3, 4)
            // 5 original + 1 Polish WĘDRÓWKA (6) + 1 seeded Gravel (7) = 7 rows (no duplicate Hike)
            assertEquals("Polish WĘDRÓWKA must suppress Hike while Gravel is seeded", 7L, RealSqliteTestHelper.getRowCount(plDb, SportType.TABLE))
            // Verify Gravel seeded under inverted maxRunSpeed/maxMTBSpeed prefs uses canonical fallback [4.75, 8.75]
            plDb.query(
                SportType.TABLE, null,
                "${SportType.STRAVA_NAME} = ? AND ${SportType.IS_PLACEHOLDER} = 0",
                arrayOf("GravelRide"), null, null, null
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(4.75, c.getDouble(c.getColumnIndexOrThrow(SportType.MIN_AVG_SPEED)), 1e-6)
                assertEquals(8.75, c.getDouble(c.getColumnIndexOrThrow(SportType.MAX_AVG_SPEED)), 1e-6)
            }
        } finally {
            plHelper.close()
            RealSqliteTestHelper.cleanupDatabase(plDb, plDbName)
        }
    }

    @Test
    @Tst("TST-MAP-082.1")
    fun testFreshV5OnCreate_seedsSmartDefaultOsmRenderThemesForBikeMtbGravelAndNullForOthers() {
        val freshDbName = "test_sport_type_v5_fresh.db"
        context.deleteDatabase(freshDbName)
        val freshDb = context.openOrCreateDatabase(freshDbName, Context.MODE_PRIVATE, null)
        try {
            helper.onCreate(freshDb)
            freshDb.version = SportTypeDbHelper.DB_VERSION

            assertEquals(6, SportTypeDbHelper.DB_VERSION)
            assertTrue(RealSqliteTestHelper.hasColumn(freshDb, SportType.TABLE, SportType.OSM_RENDER_THEME))
            assertEquals(13, RealSqliteTestHelper.getTableColumns(freshDb, SportType.TABLE).size)

            fun readTheme(id: Long): String? = freshDb.query(
                SportType.TABLE, arrayOf(SportType.OSM_RENDER_THEME),
                "${SportType.C_ID} = ?", arrayOf(id.toString()), null, null, null
            ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }

            assertNull("Other (1) must inherit", readTheme(1L))
            assertNull("Run (2) must inherit", readTheme(2L))
            assertEquals("MAPSFORGE_BIKER", readTheme(3L))
            assertNull("Walk (4) must inherit", readTheme(4L))
            assertEquals("HIKING_TRAIL", readTheme(5L))
            assertEquals("CYCLING_GRAVEL", readTheme(6L))
            assertNull("Hike (7) must inherit", readTheme(7L))
        } finally {
            RealSqliteTestHelper.cleanupDatabase(freshDb, freshDbName)
        }
    }

    @Test
    @Tst("TST-MAP-082.1")
    fun testUpgradeV1ToV4AndV4ToV5_schemaOrderingIdempotencyCustomPreservationAndDowngradeGuard() {
        val database = checkNotNull(db)
        // Minimal v1 fixture (lacks stravaName/gcName on rows 3 & 5) -> v1->v4 must NOT crash!
        scaffoldV1Schema(database)
        helper.onUpgrade(database, 1, 4)
        database.version = 4
        assertTrue(!RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.OSM_RENDER_THEME))

        // Add custom BIKE sport & placeholder before v5
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 20L)
            put(SportType.UI_NAME, "Velomobile")
            put(SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportType.IS_PLACEHOLDER, 0)
        })
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 21L)
            put(SportType.UI_NAME, "MTB")
            put(SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportType.IS_PLACEHOLDER, 1)
        })

        // Upgrade v4 -> v5
        helper.onUpgrade(database, 4, 5)
        database.version = 5
        assertTrue(RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.OSM_RENDER_THEME))

        fun readTheme(id: Long): String? = database.query(
            SportType.TABLE, arrayOf(SportType.OSM_RENDER_THEME),
            "${SportType.C_ID} = ?", arrayOf(id.toString()), null, null, null
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }

        assertEquals("Bike (_id=3) backfilled on minimal v1 fixture", "MAPSFORGE_BIKER", readTheme(3L))
        assertEquals("MTB (_id=5) backfilled on minimal v1 fixture", "HIKING_TRAIL", readTheme(5L))
        assertEquals("Gravel (seeded at v4) backfilled", "CYCLING_GRAVEL", readTheme(6L))
        assertNull("Run inherits", readTheme(2L))
        assertNull("Walk inherits", readTheme(4L))
        assertNull("Hike inherits", readTheme(7L))
        assertNull("Custom BIKE sport inherits", readTheme(20L))
        assertNull("Placeholder row must NOT be backfilled", readTheme(21L))

        // Mutate Bike to ROAD_TOURING and re-run v4->v5 to verify idempotency (must NOT clobber non-null override)
        database.update(
            SportType.TABLE,
            ContentValues().apply { put(SportType.OSM_RENDER_THEME, "ROAD_TOURING") },
            "${SportType.C_ID} = ?",
            arrayOf("3")
        )
        helper.onUpgrade(database, 4, 5)
        assertEquals("Non-null user override must survive re-run", "ROAD_TOURING", readTheme(3L))

        // v5 -> v4 downgrade strictly throws SQLiteException
        try {
            helper.onDowngrade(database, 5, 4)
            fail("Expected SQLiteException on v5 -> v4 downgrade")
        } catch (e: SQLiteException) {
            assertTrue(e.message?.contains("Downgrade from 5 to 4 is not supported") == true)
        }
    }

    @Test
    @Tst("TST-MAP-082.1")
    fun testUpgradeV4ToV5_localizedGermanAndJapaneseContextsBackfillDeterministically() {
        for (tag in listOf("de", "ja")) {
            val cfg = android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(tag))
            }
            val localizedContext = context.createConfigurationContext(cfg)
            val locHelper = SportTypeDbHelper(localizedContext)
            val locDbName = "test_sport_type_v5_$tag.db"
            context.deleteDatabase(locDbName)
            val locDb = context.openOrCreateDatabase(locDbName, Context.MODE_PRIVATE, null)
            try {
                // Build v4 DB with localized UI names & standard export metadata
                scaffoldV1Schema(locDb)
                locHelper.onUpgrade(locDb, 1, 4)
                locDb.update(
                    SportType.TABLE,
                    ContentValues().apply {
                        put(SportType.UI_NAME, if (tag == "de") "Radfahren" else "自転車")
                    },
                    "${SportType.C_ID} = 3",
                    null
                )
                locDb.update(
                    SportType.TABLE,
                    ContentValues().apply {
                        put(SportType.UI_NAME, if (tag == "de") "Mountainbike" else "マウンテンバイク")
                        put(SportType.STRAVA_NAME, "MountainBikeRide")
                        put(SportType.GOLDEN_CHEETAH_NAME, "mtb")
                    },
                    "${SportType.C_ID} = 5",
                    null
                )
                locHelper.onUpgrade(locDb, 4, 5)

                fun readTheme(id: Long): String? = locDb.query(
                    SportType.TABLE, arrayOf(SportType.OSM_RENDER_THEME),
                    "${SportType.C_ID} = ?", arrayOf(id.toString()), null, null, null
                ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }

                assertEquals("[$tag] Bike (_id=3)", "MAPSFORGE_BIKER", readTheme(3L))
                assertEquals("[$tag] MTB (_id=5)", "HIKING_TRAIL", readTheme(5L))
                assertEquals("[$tag] Gravel (_id=6)", "CYCLING_GRAVEL", readTheme(6L))
                assertNull("[$tag] Run (_id=2)", readTheme(2L))
                assertNull("[$tag] Hike (_id=7)", readTheme(7L))
            } finally {
                locHelper.close()
                RealSqliteTestHelper.cleanupDatabase(locDb, locDbName)
            }
        }
    }

    @Test
    @Tst("TST-MAP-082.1")
    fun testManagerCrud_getOsmRenderThemeMissingIdReturnsNullAndLegacy8ArgUpdatePreservesTheme() {
        val manager = SportTypeDatabaseManager.getInstance(context)
        assertNull("Missing/unknown sportId must return null (not row 1)", manager.getOsmRenderTheme(999_999L))
        assertNull("Non-positive sportId must return null", manager.getOsmRenderTheme(-1L))
        assertEquals("MAPSFORGE_BIKER", manager.getOsmRenderTheme(3L))

        // Update via updateOsmRenderTheme
        manager.updateOsmRenderTheme(3L, "ROAD_TOURING")
        assertEquals("ROAD_TOURING", manager.getOsmRenderTheme(3L))

        // Legacy 8-arg updateSportType MUST preserve existing osmRenderTheme
        manager.updateSportType(3L, "Road Bike", BSportType.BIKE, 5.0, 12.0, "bike", "Ride", "Biking")
        assertEquals("8-arg updateSportType must preserve osmRenderTheme", "ROAD_TOURING", manager.getOsmRenderTheme(3L))

        // Clearing to null reverts to inherit
        manager.updateOsmRenderTheme(3L, null)
        assertNull(manager.getOsmRenderTheme(3L))
    }

    @Test
    @Tst("TST-SET-144.1")
    fun testFreshV6OnCreate_seedsGcSubSportDefaultsAndSchemaParity() {
        val freshDbName = "test_sport_type_v6_fresh.db"
        context.deleteDatabase(freshDbName)
        val freshDb = context.openOrCreateDatabase(freshDbName, Context.MODE_PRIVATE, null)
        try {
            helper.onCreate(freshDb)
            freshDb.version = SportTypeDbHelper.DB_VERSION

            assertEquals(6, SportTypeDbHelper.DB_VERSION)
            assertTrue(RealSqliteTestHelper.hasColumn(freshDb, SportType.TABLE, SportType.GOLDEN_CHEETAH_SUB_SPORT))
            val subCol = RealSqliteTestHelper.getColumn(freshDb, SportType.TABLE, SportType.GOLDEN_CHEETAH_SUB_SPORT)
            assertNotNull(subCol)
            assertEquals("''", subCol?.dfltValue)
            assertEquals(13, RealSqliteTestHelper.getTableColumns(freshDb, SportType.TABLE).size)

            fun readSub(id: Long): String = freshDb.query(
                SportType.TABLE, arrayOf(SportType.GOLDEN_CHEETAH_SUB_SPORT),
                "${SportType.C_ID} = ?", arrayOf(id.toString()), null, null, null
            ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }

            assertEquals("", readSub(1L))
            assertEquals("", readSub(2L))
            assertEquals("", readSub(3L))
            assertEquals("", readSub(4L))
            assertEquals("Mountain", readSub(5L))
            assertEquals("Gravel Cycling", readSub(6L))
            assertEquals("Hiking", readSub(7L))

            val upgradedDb = checkNotNull(db)
            scaffoldV1Schema(upgradedDb)
            helper.onUpgrade(upgradedDb, 1, 6)
            upgradedDb.version = 6
            assertEquals(
                RealSqliteTestHelper.getTableColumns(freshDb, SportType.TABLE),
                RealSqliteTestHelper.getTableColumns(upgradedDb, SportType.TABLE)
            )
        } finally {
            RealSqliteTestHelper.cleanupDatabase(freshDb, freshDbName)
        }
    }

    @Test
    @Tst("TST-SET-144.1")
    fun testUpgradeV1ToV4AndV1ToV6AndV5ToV6_migrationOrderingLocalizedBackfillWithoutClobberingAndDowngradeGuard() {
        val database = checkNotNull(db)
        // Step 1: v1 -> v4 MUST succeed without 'no column named gcSubSport' (v4-safe buildDefaultSportContentValues)
        scaffoldV1Schema(database)
        helper.onUpgrade(database, 1, 4)
        database.version = 4
        assertTrue(!RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.GOLDEN_CHEETAH_SUB_SPORT))

        // Step 2: v4 -> v5 -> add custom sports + placeholder -> v5 -> v6
        helper.onUpgrade(database, 4, 5)
        database.version = 5
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 20L)
            put(SportType.UI_NAME, "Velomobile")
            put(SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportType.IS_PLACEHOLDER, 0)
        })
        database.insertOrThrow(SportType.TABLE, null, ContentValues().apply {
            put(SportType.C_ID, 21L)
            put(SportType.UI_NAME, "Hike")
            put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
            put(SportType.STRAVA_NAME, "Hike")
            put(SportType.IS_PLACEHOLDER, 1)
        })

        helper.onUpgrade(database, 5, 6)
        database.version = 6
        assertTrue(RealSqliteTestHelper.hasColumn(database, SportType.TABLE, SportType.GOLDEN_CHEETAH_SUB_SPORT))

        fun readSub(id: Long): String = database.query(
            SportType.TABLE, arrayOf(SportType.GOLDEN_CHEETAH_SUB_SPORT),
            "${SportType.C_ID} = ?", arrayOf(id.toString()), null, null, null
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }

        assertEquals("MTB (_id=5, BIKE) backfilled", "Mountain", readSub(5L))
        assertEquals("Gravel (BIKE) backfilled", "Gravel Cycling", readSub(6L))
        assertEquals("Hike (RUN) backfilled", "Hiking", readSub(7L))
        assertEquals("Bike stays blank", "", readSub(3L))
        assertEquals("Run stays blank", "", readSub(2L))
        assertEquals("Walk stays blank", "", readSub(4L))
        assertEquals("Custom BIKE stays blank", "", readSub(20L))
        assertEquals("Placeholder row stays blank", "", readSub(21L))

        // Mutate MTB to user override & re-run v5->v6 -> must NOT clobber
        database.update(
            SportType.TABLE,
            ContentValues().apply { put(SportType.GOLDEN_CHEETAH_SUB_SPORT, "Cross Country") },
            "${SportType.C_ID} = ?",
            arrayOf("5")
        )
        helper.onUpgrade(database, 5, 6)
        assertEquals("Non-blank user override must survive re-run", "Cross Country", readSub(5L))

        // Verify _id=5L repurposed to non-BIKE (RUN) is NOT backfilled with "Mountain"
        val nonBikeId5Name = "test_sport_type_v6_nonbike5.db"
        context.deleteDatabase(nonBikeId5Name)
        val nonBikeDb = context.openOrCreateDatabase(nonBikeId5Name, Context.MODE_PRIVATE, null)
        try {
            scaffoldV1Schema(nonBikeDb)
            nonBikeDb.update(
                SportType.TABLE,
                ContentValues().apply {
                    put(SportType.UI_NAME, "Trail Running")
                    put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
                },
                "${SportType.C_ID} = 5",
                null
            )
            helper.onUpgrade(nonBikeDb, 1, 6)
            val id5Sub = nonBikeDb.query(
                SportType.TABLE, arrayOf(SportType.GOLDEN_CHEETAH_SUB_SPORT),
                "${SportType.C_ID} = 5", null, null, null, null
            ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }
            assertEquals("Non-BIKE row at _id=5 must NOT be backfilled as Mountain", "", id5Sub)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(nonBikeDb, nonBikeId5Name)
        }

        // Localized German & Japanese backfill parity
        for (tag in listOf("de", "ja")) {
            val cfg = android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(tag))
            }
            val locHelper = SportTypeDbHelper(context.createConfigurationContext(cfg))
            val locDbName = "test_sport_type_v6_$tag.db"
            context.deleteDatabase(locDbName)
            val locDb = context.openOrCreateDatabase(locDbName, Context.MODE_PRIVATE, null)
            try {
                scaffoldV1Schema(locDb)
                locHelper.onUpgrade(locDb, 1, 5)
                locDb.update(
                    SportType.TABLE,
                    ContentValues().apply {
                        put(SportType.UI_NAME, if (tag == "de") "Wandern" else "ハイキング")
                        put(SportType.STRAVA_NAME, "Hike")
                        put(SportType.GOLDEN_CHEETAH_NAME, "hike")
                    },
                    "${SportType.C_ID} = 7",
                    null
                )
                locHelper.onUpgrade(locDb, 5, 6)
                val hikeSub = locDb.query(
                    SportType.TABLE, arrayOf(SportType.GOLDEN_CHEETAH_SUB_SPORT),
                    "${SportType.C_ID} = 7", null, null, null, null
                ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }
                assertEquals("[$tag] Hike (_id=7) must backfill Hiking", "Hiking", hikeSub)
            } finally {
                locHelper.close()
                RealSqliteTestHelper.cleanupDatabase(locDb, locDbName)
            }
        }

        // Downgrade v6 -> v5 must strictly throw SQLiteException
        try {
            helper.onDowngrade(database, 6, 5)
            fail("Expected SQLiteException on v6 -> v5 downgrade")
        } catch (e: SQLiteException) {
            assertTrue(e.message?.contains("Downgrade from 6 to 5 is not supported") == true)
        }
    }

    @Test
    @Tst("TST-SET-144.1")
    fun testManagerCrud_gcSubSportMissingIdReturnsEmptyAndPreservesOsmRenderTheme() {
        SportTypeDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        context.deleteDatabase(SportTypeDbHelper.DB_NAME)
        val manager = SportTypeDatabaseManager.getInstance(context)
        val repo = com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.getInstance(context)

        // Configure OTHER (1) with a SubSport and confirm missing/invalid IDs NEVER inherit row 1
        assertTrue(repo.updateGcSubSport(1L, "  Indoor Rowing  "))
        assertEquals("Indoor Rowing", repo.getGcSubSport(1L))
        assertEquals("Missing sportId must return empty string, not row 1", "", repo.getGcSubSport(999_999L))
        assertEquals("Non-positive sportId must return empty string", "", repo.getGcSubSport(-1L))
        assertTrue(!repo.updateGcSubSport(999_999L, "Road"))

        // Preserve osmRenderTheme when saving gcSubSport via updateSportTypeWithGcSubSport
        manager.updateOsmRenderTheme(3L, "ROAD_TOURING")
        manager.updateSportTypeWithGcSubSport(3L, "Road Bike", BSportType.BIKE, 5.0, 12.0, "Ride", "Biking", "bike", "  Road  ")
        assertEquals("Road", manager.getGcSubSport(3L))
        assertEquals("updateSportTypeWithGcSubSport must preserve osmRenderTheme", "ROAD_TOURING", manager.getOsmRenderTheme(3L))

        // Legacy 8-arg and 9-arg osmRenderTheme updateSportType MUST preserve gcSubSport
        manager.updateSportType(3L, "Road Bike", BSportType.BIKE, 5.0, 12.0, "Ride", "Biking", "bike")
        assertEquals("8-arg updateSportType must preserve gcSubSport", "Road", manager.getGcSubSport(3L))
        manager.updateSportType(3L, "Road Bike", BSportType.BIKE, 5.0, 12.0, "Ride", "Biking", "bike", "MAPSFORGE_BIKER")
        assertEquals("9-arg osmRenderTheme updateSportType must preserve gcSubSport", "Road", manager.getGcSubSport(3L))

        // Clearing via null normalizes to ""
        assertTrue(repo.updateGcSubSport(3L, null))
        assertEquals("", repo.getGcSubSport(3L))
        SportTypeDatabaseManager.resetForTesting(null)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        context.deleteDatabase(SportTypeDbHelper.DB_NAME)
    }

    @Test
    @Tst("TST-STB-065.2")
    fun testUpgradeV5ToV6_localizedUiNameOnlyBackfillsWithoutEnglishOrStravaFallback() {
        val cases = listOf(
            Triple("fr", "Randonnée", "Hiking"),
            Triple("de", "Wandern", "Hiking")
        )
        for ((tag, localizedHikeUiName, expectedGcSubSport) in cases) {
            val cfg = android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(tag))
            }
            val localizedContext = context.createConfigurationContext(cfg)
            val locHelper = SportTypeDbHelper(localizedContext)
            val locDbName = "test_sport_type_v6_ui_only_$tag.db"
            context.deleteDatabase(locDbName)
            val locDb = context.openOrCreateDatabase(locDbName, Context.MODE_PRIVATE, null)
            try {
                scaffoldV1Schema(locDb)
                locHelper.onUpgrade(locDb, 1, 5)
                // Remove English/Strava/GC fallbacks so backfill MUST rely strictly on localized UI name
                locDb.update(
                    SportType.TABLE,
                    ContentValues().apply {
                        put(SportType.UI_NAME, localizedHikeUiName)
                        put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name)
                        put(SportType.STRAVA_NAME, "Walk")
                        put(SportType.GOLDEN_CHEETAH_NAME, "")
                    },
                    "${SportType.C_ID} = 7",
                    null
                )
                locHelper.onUpgrade(locDb, 5, 6)
                val hikeSub = locDb.query(
                    SportType.TABLE, arrayOf(SportType.GOLDEN_CHEETAH_SUB_SPORT),
                    "${SportType.C_ID} = 7", null, null, null, null
                ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }
                assertEquals(
                    "[$tag] Localized UI name '$localizedHikeUiName' must backfill '$expectedGcSubSport' without English/Strava fallback",
                    expectedGcSubSport,
                    hikeSub
                )
            } finally {
                locHelper.close()
                RealSqliteTestHelper.cleanupDatabase(locDb, locDbName)
            }
        }
    }
}
