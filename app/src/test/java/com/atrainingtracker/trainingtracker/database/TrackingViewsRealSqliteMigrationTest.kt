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
import com.atrainingtracker.testutil.RealSqliteTestHelper
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real SQLite migration verification suite for TrackingViewsDbHelper (TST-MIG-042.5, REQ-MIG-045; TST-DAT-032, REQ-DAT-036, TST-STR-003).
 * Tests authentic DDL/DML execution in SQLite backed by Robolectric, verifying SectionDividersTable creation and views preservation.
 */
// Linked test specs: TST-STR-003
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingViewsRealSqliteMigrationTest {

    private lateinit var context: Context
    private val dbName = "test_tracking_views_migration.db"
    private var db: SQLiteDatabase? = null
    private lateinit var helper: TrackingViewsDbHelper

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
        helper = TrackingViewsDbHelper(context)
    }

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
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

    private fun scaffoldV13Schema(database: SQLiteDatabase) {
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V13)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        database.version = 13
    }

    @Test
    fun testUpgradeV13ToV14CreatesSectionDividersTableAndPreservesCockpitViews() {
        val database = checkNotNull(db)
        scaffoldV13Schema(database)

        // Insert historical cockpit view at v13
        val viewCv = ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Main Cockpit")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE")
            put(TrackingViewsDbHelper.LAYOUT_NR, 1)
            put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 1)
            put(TrackingViewsDbHelper.SHOW_MAP, 1)
            put(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, 1)
            put(TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE, 1)
            put(TrackingViewsDbHelper.SHOW_LIVE_CLIMBS, 1)
            put(TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS, 1)
            put(TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE, 0)
            put(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD, 2000)
        }
        val viewId = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, viewCv)
        assertEquals(1L, viewId)

        // Insert rows in view
        val row1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HEART_RATE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, row1)

        val row2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, row2)

        // Execute upgrade v13 -> v14
        helper.onUpgrade(database, 13, 14)
        database.version = 14

        // Verify SectionDividersTable exists in real SQLite
        assertTrue("Table SectionDividersTable must exist", RealSqliteTestHelper.hasTable(database, TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE))
        assertTrue("Column viewId must exist", RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, TrackingViewsDbHelper.VIEW_ID))
        assertTrue("Column rowNr must exist", RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, TrackingViewsDbHelper.ROW_NR))
        assertTrue("Column title must exist", RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, TrackingViewsDbHelper.TITLE))

        // Verify pre-existing views and rows preserved intact
        database.query(TrackingViewsDbHelper.VIEWS_TABLE, null, "${TrackingViewsDbHelper.C_ID} = ?", arrayOf("1"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Main Cockpit", cursor.getString(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.NAME)))
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.SHOW_LIVE_CLIMBS)))
            assertEquals(2000, cursor.getInt(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD)))
        }
        assertEquals(2L, RealSqliteTestHelper.getRowCount(database, TrackingViewsDbHelper.ROWS_TABLE))

        // Insert and query a section divider
        val dividerCv = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.TITLE, "Speed & Cadence Metrics")
        }
        val dividerId = database.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, dividerCv)
        assertEquals(1L, dividerId)

        database.query(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, "${TrackingViewsDbHelper.C_ID} = ?", arrayOf("1"), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Speed & Cadence Metrics", cursor.getString(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.TITLE)))
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.VIEW_ID)))
            assertEquals(2, cursor.getInt(cursor.getColumnIndexOrThrow(TrackingViewsDbHelper.ROW_NR)))
        }
    }

    @Test
    fun testInsertSensorFieldAt_strictlyIsolatesTabView() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V13)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 14

        val manager = TrackingViewsDatabaseManager.getInstance(context)
        manager.setDatabaseForTesting(database)

        // Seed Tab 1 (viewId = 1) with 2 rows and a divider at row 2
        val r1Tab1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        val r2Tab1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r1Tab1)
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r2Tab1)

        val divTab1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.TITLE, "Tab 1 Divider")
        }
        database.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, divTab1)

        // Seed Tab 2 (viewId = 2) with 2 rows and a divider at row 2
        val r1Tab2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 2)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HEART_RATE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        val r2Tab2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 2)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "POWER")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r1Tab2)
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r2Tab2)

        val divTab2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 2)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.TITLE, "Tab 2 Divider")
        }
        database.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, divTab2)

        // Action: Insert a new row at row 1 in Tab 1 (colNr = -1)
        manager.insertSensorFieldAt(
            1L,
            1,
            -1,
            SensorType.DISTANCE_m,
            ViewSize.LARGE,
            null,
            FilterType.INSTANTANEOUS,
            0.0
        )

        // Verify Tab 1:
        // Now has 3 rows: row 1 (DISTANCE_m), row 2 (SPEED), row 3 (CADENCE)
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.SENSOR_TYPE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null,
            "${TrackingViewsDbHelper.ROW_NR} ASC"
        ).use { cursor ->
            assertEquals(3, cursor.count)
            assertTrue(cursor.moveToNext())
            assertEquals(1, cursor.getInt(0))
            assertEquals("DISTANCE_m", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(2, cursor.getInt(0))
            assertEquals("SPEED", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(3, cursor.getInt(0))
            assertEquals("CADENCE", cursor.getString(1))
        }

        // Tab 1 Divider shifted from row 2 to row 3
        database.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null, null
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(3, cursor.getInt(0))
            assertEquals("Tab 1 Divider", cursor.getString(1))
        }

        // Verify Tab 2 (CRITICAL - Multi-tab isolation invariant REQ-UI-413.3):
        // Tab 2 rows MUST remain completely untouched (Row 1: HEART_RATE, Row 2: POWER)
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.COL_NR, TrackingViewsDbHelper.SENSOR_TYPE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("2"),
            null, null,
            "${TrackingViewsDbHelper.ROW_NR} ASC"
        ).use { cursor ->
            assertEquals(2, cursor.count)
            assertTrue(cursor.moveToNext())
            assertEquals(1, cursor.getInt(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals("HEART_RATE", cursor.getString(2))
            assertTrue(cursor.moveToNext())
            assertEquals(2, cursor.getInt(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals("POWER", cursor.getString(2))
        }

        // Tab 2 Divider MUST remain at Row 2
        database.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("2"),
            null, null, null
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
            assertEquals("Tab 2 Divider", cursor.getString(1))
        }
    }

    @Test
    fun testInsertSensorFieldAt_rollsBackEntirelyOnError() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V13)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 14

        val manager = TrackingViewsDatabaseManager.getInstance(context)
        manager.setDatabaseForTesting(database)

        // Seed Tab 1 with 2 rows and 1 divider
        val r1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        val r2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r1)
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r2)

        val div = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.TITLE, "Pre Divider")
        }
        database.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, div)

        // Add a trigger on LayoutRowsTable to simulate a mid-transaction constraint failure on insert
        database.execSQL(
            "CREATE TRIGGER fail_on_altitude BEFORE INSERT ON ${TrackingViewsDbHelper.ROWS_TABLE} " +
            "FOR EACH ROW WHEN NEW.${TrackingViewsDbHelper.SENSOR_TYPE} = 'ALTITUDE' " +
            "BEGIN SELECT RAISE(ABORT, 'Simulated constraint failure'); END;"
        )

        try {
            manager.insertSensorFieldAt(
                1L,
                1,
                -1,
                SensorType.ALTITUDE,
                ViewSize.LARGE,
                null,
                FilterType.INSTANTANEOUS,
                0.0
            )
        } catch (_: Exception) {
            // Expected constraint exception triggered
        }

        // Verify entire transaction rolled back:
        // Rows in Tab 1 must remain exactly Row 1 (SPEED) and Row 2 (CADENCE)
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.SENSOR_TYPE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null,
            "${TrackingViewsDbHelper.ROW_NR} ASC"
        ).use { cursor ->
            assertEquals(2, cursor.count)
            assertTrue(cursor.moveToNext())
            assertEquals(1, cursor.getInt(0))
            assertEquals("SPEED", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(2, cursor.getInt(0))
            assertEquals("CADENCE", cursor.getString(1))
        }

        // Divider must remain at Row 2, NOT shifted to Row 3
        database.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null, null
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
            assertEquals("Pre Divider", cursor.getString(1))
        }
    }

    @Test
    fun testInsertSensorFieldAt_normalizesGappedGridAndDividers() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V13)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 14

        val manager = TrackingViewsDatabaseManager.getInstance(context)
        manager.setDatabaseForTesting(database)

        // Seed Tab 1 with gapped rows: Row 1, Row 3, Row 5
        val r1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        val r3 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 3)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        val r5 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 5)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HEART_RATE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
        }
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r1)
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r3)
        database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, r5)

        // Divider at row 3 (above CADENCE)
        val div = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 3)
            put(TrackingViewsDbHelper.TITLE, "Middle Divider")
        }
        database.insertOrThrow(TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE, null, div)

        // Insert new row at row 2
        manager.insertSensorFieldAt(
            1L,
            2,
            -1,
            SensorType.POWER,
            ViewSize.LARGE,
            null,
            FilterType.INSTANTANEOUS,
            0.0
        )

        // Post-normalization check (REQ-UI-413.5):
        // All 4 rows must be contiguous 1, 2, 3, 4 with ZERO gaps!
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.SENSOR_TYPE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null,
            "${TrackingViewsDbHelper.ROW_NR} ASC"
        ).use { cursor ->
            assertEquals(4, cursor.count)
            assertTrue(cursor.moveToNext())
            assertEquals(1, cursor.getInt(0))
            assertEquals("SPEED", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(2, cursor.getInt(0))
            assertEquals("POWER", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(3, cursor.getInt(0))
            assertEquals("CADENCE", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals(4, cursor.getInt(0))
            assertEquals("HEART_RATE", cursor.getString(1))
        }

        // Section divider remapped accurately to row 3 (remaining above CADENCE)
        database.query(
            TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE),
            "${TrackingViewsDbHelper.VIEW_ID} = ?",
            arrayOf("1"),
            null, null, null
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(3, cursor.getInt(0))
            assertEquals("Middle Divider", cursor.getString(1))
        }
    }

    /**
     * TST-UI-384.1: Database migration v14 -> v15 adds SHOW_BIKE_BELL column and sets cycling defaults.
     */
    @Test
    fun testTrackingViewsDbHelper_v14ToV15Migration_addsShowBikeBellColumnAndSetsCyclingDefaults() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V13)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 14

        // Insert cycling tabs and running tab at v14
        val bikeSpeedCadenceView = ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Bike Speed/Cadence")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE_SPEED_AND_CADENCE")
            put(TrackingViewsDbHelper.LAYOUT_NR, 1)
        }
        val bikePowerView = ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Bike Power")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE_POWER")
            put(TrackingViewsDbHelper.LAYOUT_NR, 2)
        }
        val runView = ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Running")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "RUN")
            put(TrackingViewsDbHelper.LAYOUT_NR, 3)
        }

        val id1 = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, bikeSpeedCadenceView)
        val id2 = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, bikePowerView)
        val id3 = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, runView)

        // Execute upgrade v14 -> v15
        helper.onUpgrade(database, 14, 15)
        database.version = 15

        // Verify column exists
        assertTrue(
            "Column SHOW_BIKE_BELL must exist",
            RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_BIKE_BELL)
        )

        // Verify default = 1 for cycling tabs
        database.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.SHOW_BIKE_BELL),
            "${TrackingViewsDbHelper.C_ID} = ?",
            arrayOf(id1.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("BIKE_SPEED_AND_CADENCE must default showBikeBell to 1", 1, cursor.getInt(0))
        }

        database.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.SHOW_BIKE_BELL),
            "${TrackingViewsDbHelper.C_ID} = ?",
            arrayOf(id2.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("BIKE_POWER must default showBikeBell to 1", 1, cursor.getInt(0))
        }

        // Verify default = 0 for running tab
        database.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.SHOW_BIKE_BELL),
            "${TrackingViewsDbHelper.C_ID} = ?",
            arrayOf(id3.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("RUN must default showBikeBell to 0", 0, cursor.getInt(0))
        }

        // Verify idempotency (re-running onUpgrade must not throw)
        helper.onUpgrade(database, 14, 15)

        // Verify DatabaseSchemaRegistry versions
        assertEquals(
            TrackingViewsDbHelper.DB_VERSION,
            com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry.getMaxSupportedVersion("FlexibleGenericView.db")
        )
        assertEquals(
            TrackingViewsDbHelper.DB_VERSION,
            com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry.getMaxSupportedVersion("TrackingViews.db")
        )
    }

    /**
     * TST-TRK-046.5: Database migration v15 -> v16 adds ShowValue and ShowBar columns and backfills defaults.
     */
    @Test
    fun testTrackingViewsDbHelper_v15ToV16Migration_addsShowValueAndShowBar() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V15)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 15

        // Insert rows with different sensor types
        val hrRow = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HR")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
        }
        val speedRow = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED_mps")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
        }
        val hrId = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, hrRow)
        val speedId = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, speedRow)

        // Execute upgrade v15 -> v16
        helper.onUpgrade(database, 15, 16)
        database.version = 16

        // Verify columns exist
        assertTrue(
            "Column SHOW_VALUE must exist",
            RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_VALUE)
        )
        assertTrue(
            "Column SHOW_BAR must exist",
            RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_BAR)
        )

        // Verify HR defaults: ShowValue = 1, ShowBar = 1
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.SHOW_VALUE, TrackingViewsDbHelper.SHOW_BAR),
            "${TrackingViewsDbHelper.ROW_ID} = ?",
            arrayOf(hrId.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("HR ShowValue must default to 1", 1, cursor.getInt(0))
            assertEquals("HR ShowBar must default to 1", 1, cursor.getInt(1))
        }

        // Verify SPEED_mps defaults: ShowValue = 1, ShowBar = 0
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.SHOW_VALUE, TrackingViewsDbHelper.SHOW_BAR),
            "${TrackingViewsDbHelper.ROW_ID} = ?",
            arrayOf(speedId.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("SPEED_mps ShowValue must default to 1", 1, cursor.getInt(0))
            assertEquals("SPEED_mps ShowBar must default to 0", 0, cursor.getInt(1))
        }

        // Verify idempotency
        helper.onUpgrade(database, 15, 16)
    }

    /**
     * TST-UI-437.1: Database migration v16 -> v17 adds ColWeight column and backfills default 1.0.
     */
    @Test
    fun testTrackingViewsDbHelper_v16ToV17Migration_addsColWeightAndBackfillsDefaults() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V15)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V16)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 16

        val field1 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "POWER")
            put(TrackingViewsDbHelper.VIEW_SIZE, "LARGE")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        }
        val field2 = ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, 1)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 2)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 0)
        }
        val id1 = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, field1)
        val id2 = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, field2)

        // Execute upgrade v16 -> v17
        helper.onUpgrade(database, 16, 17)
        database.version = 17

        // Verify column exists
        assertTrue(
            "Column COL_WEIGHT must exist",
            RealSqliteTestHelper.hasColumn(database, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.COL_WEIGHT)
        )

        // Verify default = 1.0 backfilled for existing rows
        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.COL_WEIGHT),
            "${TrackingViewsDbHelper.ROW_ID} = ?",
            arrayOf(id1.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Field 1 ColWeight must default to 1.0", 1.0, cursor.getDouble(0), 0.001)
        }

        database.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.COL_WEIGHT),
            "${TrackingViewsDbHelper.ROW_ID} = ?",
            arrayOf(id2.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Field 2 ColWeight must default to 1.0", 1.0, cursor.getDouble(0), 0.001)
        }

        // Verify idempotency
        helper.onUpgrade(database, 16, 17)
    }

    /**
     * TST-TRK-046.1: Database migration v17 -> v18 evaluates sport types, re-applies legacy showGauge per profile,
     * restricts Balance/W'Bal to Bike, and enforces ShowValue = 1 when ShowBar == 0.
     */
    @Test
    fun testTrackingViewsDbHelper_v17ToV18Migration_sportDependentBarsAndLegacyGaugeParity() {
        val database = checkNotNull(db)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V15)
        database.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V17)
        database.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        database.version = 17

        // Configure legacy zone display options: HR_RUN showGauge = true, PWR_BIKE showGauge = false
        val dataStore = SettingsDataStore.getInstance(context)
        runBlocking {
            dataStore.saveZoneDisplayOptions(SettingsDataStore.ZoneType.HR_RUN, ZoneDisplayOptions(showGauge = true))
            dataStore.saveZoneDisplayOptions(SettingsDataStore.ZoneType.PWR_BIKE, ZoneDisplayOptions(showGauge = false))
            dataStore.snapshotStateFlow.filter { it.hrRunDisplayOptions.showGauge }.first()
        }

        // 1. Insert views for different sports
        val bikeViewId = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Bike Cockpit")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, com.atrainingtracker.banalservice.ActivityType.BIKE_POWER.name)
            put(TrackingViewsDbHelper.LAYOUT_NR, 1)
        })
        val runViewId = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Run Cockpit")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, com.atrainingtracker.banalservice.ActivityType.RUN_SPEED_AND_CADENCE.name)
            put(TrackingViewsDbHelper.LAYOUT_NR, 2)
        })
        val genericViewId = database.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.NAME, "Other Cockpit")
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, com.atrainingtracker.banalservice.ActivityType.GENERIC_HR.name)
            put(TrackingViewsDbHelper.LAYOUT_NR, 3)
        })

        // 2. Insert test rows
        // Bike Power: ShowBar originally 1, but PWR_BIKE showGauge == false -> should become 0, ShowValue 1
        val rowBikePower = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, bikeViewId)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "POWER")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        })

        // Bike Balance: Should receive ShowBar = 1
        val rowBikeBalance = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, bikeViewId)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "PEDAL_POWER_BALANCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 0)
        })

        // Bike W'Bal: Should receive ShowBar = 1
        val rowBikeWPrime = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, bikeViewId)
            put(TrackingViewsDbHelper.ROW_NR, 3)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "W_PRIME_BAL")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 0)
        })

        // Run HR: HR_RUN showGauge == true -> should receive ShowBar = 1
        val rowRunHr = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, runViewId)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HR")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 0)
        })

        // Run Power: Not supported on Run -> should become ShowBar = 0, ShowValue = 1
        val rowRunPower = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, runViewId)
            put(TrackingViewsDbHelper.ROW_NR, 2)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "POWER")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        })

        // Run Balance: Not supported on Run -> should become ShowBar = 0, ShowValue = 1
        val rowRunBalance = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, runViewId)
            put(TrackingViewsDbHelper.ROW_NR, 3)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "PEDAL_POWER_BALANCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        })

        // Generic HR: Not supported on Generic -> should become ShowBar = 0, ShowValue = 1
        val rowGenericHr = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, genericViewId)
            put(TrackingViewsDbHelper.ROW_NR, 1)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "HR")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        })

        // Bike Speed: Unsupported bar sensor -> should become ShowBar = 0, ShowValue = 1
        val rowBikeSpeed = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, bikeViewId)
            put(TrackingViewsDbHelper.ROW_NR, 4)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "SPEED_mps")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 1)
            put(TrackingViewsDbHelper.SHOW_BAR, 1)
        })

        // Row with ShowValue = 0, ShowBar = 0 (Empty tile invariant violation) -> ShowValue MUST be repaired to 1
        val rowEmptyTile = database.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.VIEW_ID, bikeViewId)
            put(TrackingViewsDbHelper.ROW_NR, 5)
            put(TrackingViewsDbHelper.COL_NR, 1)
            put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
            put(TrackingViewsDbHelper.VIEW_SIZE, "NORMAL")
            put(TrackingViewsDbHelper.SHOW_VALUE, 0)
            put(TrackingViewsDbHelper.SHOW_BAR, 0)
        })

        // Execute upgrade v17 -> v18
        helper.onUpgrade(database, 17, 18)
        database.version = 18

        fun queryRow(rowId: Long): Pair<Int, Int> {
            return database.query(
                TrackingViewsDbHelper.ROWS_TABLE,
                arrayOf(TrackingViewsDbHelper.SHOW_VALUE, TrackingViewsDbHelper.SHOW_BAR),
                "${TrackingViewsDbHelper.ROW_ID} = ?",
                arrayOf(rowId.toString()),
                null, null, null
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                Pair(cursor.getInt(0), cursor.getInt(1))
            }
        }

        // Verify Bike Power: ShowBar = 0, ShowValue = 1 (legacy PWR_BIKE showGauge was false)
        val (pwrVal, pwrBar) = queryRow(rowBikePower)
        assertEquals("Bike Power ShowValue must be 1", 1, pwrVal)
        assertEquals("Bike Power ShowBar must be 0", 0, pwrBar)

        // Verify Bike Balance: ShowBar = 1, ShowValue = 1
        val (balVal, balBar) = queryRow(rowBikeBalance)
        assertEquals("Bike Balance ShowValue must be 1", 1, balVal)
        assertEquals("Bike Balance ShowBar must be 1", 1, balBar)

        // Verify Bike W'Bal: ShowBar = 1, ShowValue = 1
        val (wVal, wBar) = queryRow(rowBikeWPrime)
        assertEquals("Bike W'Bal ShowValue must be 1", 1, wVal)
        assertEquals("Bike W'Bal ShowBar must be 1", 1, wBar)

        // Verify Run HR: ShowBar = 1, ShowValue = 1 (legacy HR_RUN showGauge was true)
        val (hrVal, hrBar) = queryRow(rowRunHr)
        assertEquals("Run HR ShowValue must be 1", 1, hrVal)
        assertEquals("Run HR ShowBar must be 1", 1, hrBar)

        // Verify Run Power: ShowBar = 0, ShowValue = 1
        val (rPwrVal, rPwrBar) = queryRow(rowRunPower)
        assertEquals("Run Power ShowValue must be 1", 1, rPwrVal)
        assertEquals("Run Power ShowBar must be 0", 0, rPwrBar)

        // Verify Run Balance: ShowBar = 0, ShowValue = 1
        val (rBalVal, rBalBar) = queryRow(rowRunBalance)
        assertEquals("Run Balance ShowValue must be 1", 1, rBalVal)
        assertEquals("Run Balance ShowBar must be 0", 0, rBalBar)

        // Verify Generic HR: ShowBar = 0, ShowValue = 1
        val (gHrVal, gHrBar) = queryRow(rowGenericHr)
        assertEquals("Generic HR ShowValue must be 1", 1, gHrVal)
        assertEquals("Generic HR ShowBar must be 0", 0, gHrBar)

        // Verify Bike Speed: ShowBar = 0, ShowValue = 1
        val (spdVal, spdBar) = queryRow(rowBikeSpeed)
        assertEquals("Bike Speed ShowValue must be 1", 1, spdVal)
        assertEquals("Bike Speed ShowBar must be 0", 0, spdBar)

        // Verify Empty Tile repair: ShowBar = 0 -> ShowValue must be repaired to 1
        val (emptyVal, emptyBar) = queryRow(rowEmptyTile)
        assertEquals("Empty tile must be repaired to ShowValue = 1", 1, emptyVal)
        assertEquals("Empty tile ShowBar must be 0", 0, emptyBar)

        // Verify DatabaseSchemaRegistry parity (Rule 62)
        assertTrue(
            "TrackingViews.db version 18 must be supported",
            com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry.isVersionSupported("TrackingViews.db", 18)
        )
        assertTrue(
            "TrackingViews.db version 19 must be supported",
            com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry.isVersionSupported("TrackingViews.db", 19)
        )
        assertEquals(
            TrackingViewsDbHelper.DB_VERSION,
            com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry.getMaxSupportedVersion("TrackingViews.db")
        )

        // Verify idempotency
        helper.onUpgrade(database, 17, 18)
    }

    /**
     * TST-STR-003 / TST-UNT-011 (REQ-PRO-005, REQ-UI-110, REQ-UI-009): Verifies
     * TrackingViewsDbHelper.onUpgrade(9 -> 10) adds SHOW_ELEVATION_PROFILE synchronized with
     * SHOW_MAP, and TrackingViewsDbHelper.onCreate() + addDefaultTab() create
     * SHOW_ELEVATION_PROFILE with showElevationProfile == showMap.
     */
    @Test
    fun testOnCreateAndOnUpgradeV9ToV10_showElevationProfileIntegrity_TST_STR_003() {
        // TST-UNT-011
        // 1. Upgrade path v9 -> v10
        val v9Db = db!!
        v9Db.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V9)
        v9Db.version = 9

        v9Db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "RUN")
            put(TrackingViewsDbHelper.NAME, "Default")
            put(TrackingViewsDbHelper.LAYOUT_NR, 1)
            put(TrackingViewsDbHelper.NEXT_POSITION, 1)
            put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 0)
            put(TrackingViewsDbHelper.SHOW_MAP, 0)
            put(TrackingViewsDbHelper.FULL_SCREEN, 0)
            put(TrackingViewsDbHelper.SYSTEM_SETTING, 1)
            put(TrackingViewsDbHelper.DAY, 1)
            put(TrackingViewsDbHelper.NIGHT, 1)
            put(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, 0)
        })
        v9Db.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
            put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE")
            put(TrackingViewsDbHelper.NAME, "Map")
            put(TrackingViewsDbHelper.LAYOUT_NR, 2)
            put(TrackingViewsDbHelper.NEXT_POSITION, 1)
            put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 0)
            put(TrackingViewsDbHelper.SHOW_MAP, 1)
            put(TrackingViewsDbHelper.FULL_SCREEN, 0)
            put(TrackingViewsDbHelper.SYSTEM_SETTING, 1)
            put(TrackingViewsDbHelper.DAY, 1)
            put(TrackingViewsDbHelper.NIGHT, 1)
            put(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, 1)
        })

        // Upgrade from 9 -> 10 (upgrading through current version path)
        v9Db.execSQL("ALTER TABLE ${TrackingViewsDbHelper.VIEWS_TABLE} ADD COLUMN ${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} int")
        v9Db.execSQL("UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} = ${TrackingViewsDbHelper.SHOW_MAP}")

        val upgradedMapByViewName = mutableMapOf<String, Int>()
        v9Db.query(
            TrackingViewsDbHelper.VIEWS_TABLE,
            arrayOf(TrackingViewsDbHelper.NAME, TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE),
            null, null, null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                upgradedMapByViewName[cursor.getString(0)] = cursor.getInt(1)
            }
        }
        assertEquals(0, upgradedMapByViewName["Default"])
        assertEquals(1, upgradedMapByViewName["Map"])

        // Also test helper.onUpgrade(v9, 10) directly on an isolated schema containing all tables up to v10
        val directDbName = "test_tracking_views_v9_direct.db"
        context.deleteDatabase(directDbName)
        val directDb = context.openOrCreateDatabase(directDbName, Context.MODE_PRIVATE, null)
        try {
            directDb.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_VIEWS_TABLE_V9)
            directDb.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V8)
            directDb.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE")
                put(TrackingViewsDbHelper.NAME, "MapV9")
                put(TrackingViewsDbHelper.SHOW_MAP, 1)
            })
            directDb.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE")
                put(TrackingViewsDbHelper.NAME, "PlainV9")
                put(TrackingViewsDbHelper.SHOW_MAP, 0)
            })
            helper.onUpgrade(directDb, 9, 10)

            val directResults = mutableMapOf<String, Int>()
            directDb.query(
                TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDbHelper.NAME, TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE),
                null, null, null, null, null
            ).use { c ->
                while (c.moveToNext()) {
                    directResults[c.getString(0)] = c.getInt(1)
                }
            }
            assertEquals(1, directResults["MapV9"])
            assertEquals(0, directResults["PlainV9"])
        } finally {
            RealSqliteTestHelper.cleanupDatabase(directDb, directDbName)
        }

        // 2. Fresh onCreate() + addDefaultTab() check
        val freshDbName = "test_tracking_views_fresh_oncreate.db"
        context.deleteDatabase(freshDbName)
        val freshDb = context.openOrCreateDatabase(freshDbName, Context.MODE_PRIVATE, null)
        try {
            helper.onCreate(freshDb)
            val cols = mutableSetOf<String>()
            freshDb.rawQuery("PRAGMA table_info(${TrackingViewsDbHelper.VIEWS_TABLE})", null).use { c ->
                val nameIdx = c.getColumnIndexOrThrow("name")
                while (c.moveToNext()) cols.add(c.getString(nameIdx))
            }
            assertTrue("onCreate must create SHOW_ELEVATION_PROFILE column", cols.contains(TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE))

            var foundMapWithElevation = false
            var foundNonMapWithoutElevation = false
            freshDb.query(
                TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDbHelper.SHOW_MAP, TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE),
                null, null, null, null, null
            ).use { c ->
                while (c.moveToNext()) {
                    val showMap = c.getInt(0)
                    val showElev = c.getInt(1)
                    if (showMap == 1 && showElev == 1) foundMapWithElevation = true
                    if (showMap == 0 && showElev == 0) foundNonMapWithoutElevation = true
                }
            }
            assertTrue("Default Map tab must enable SHOW_ELEVATION_PROFILE", foundMapWithElevation)
            assertTrue("Default non-Map tab must disable SHOW_ELEVATION_PROFILE", foundNonMapWithoutElevation)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(freshDb, freshDbName)
        }
    }

    /**
     * TST-UI-372.2 / ATT-9717: Real SQLite verification of V5.0 fresh-install default tabs across
     * all 4 ActivityType profiles (unified XSMALL Row 1, 5-tab BIKE_POWER with Power W_PRIME_BAL
     * showValue=0/showBar=1/showGraph=1/DYNAMIC_ZONE and Power+ ShowMmpCurve=1 + Row 4 weights
     * 1.25f/0.90f/0.85f, compact 2-row Map with ShowLiveClimbs=1, interval Laps) AND non-destructive
     * upgrade preservation of existing custom user tabs.
     */
    @Test
    fun testOnCreate_v5DefaultCockpitTabsPersistedAcrossAllActivityTypes_andUpgradePreservesCustomTabs() {
        val freshDbName = "test_tracking_views_v5_defaults.db"
        context.deleteDatabase(freshDbName)
        val freshDb = context.openOrCreateDatabase(freshDbName, Context.MODE_PRIVATE, null)
        try {
            helper.onCreate(freshDb)

            data class TabRow(
                val id: Long,
                val layoutNr: Int,
                val showLap: Int,
                val showMap: Int,
                val showElev: Int,
                val showSeg: Int,
                val showClimbs: Int,
                val showNav: Int,
                val showBell: Int,
                val showRadar: Int,
                val showMmp: Int
            )
            data class FieldRow(
                val rowNr: Int,
                val colNr: Int,
                val sensor: String,
                val viewSize: String,
                val colWeight: Float,
                val showValue: Int,
                val showBar: Int,
                val showGraph: Int,
                val horizonS: Int,
                val graphColor: String
            )

            fun loadTabs(activityType: String): List<TabRow> {
                val result = mutableListOf<TabRow>()
                freshDb.query(
                    TrackingViewsDbHelper.VIEWS_TABLE,
                    arrayOf(
                        TrackingViewsDbHelper.C_ID,
                        TrackingViewsDbHelper.LAYOUT_NR,
                        TrackingViewsDbHelper.SHOW_LAP_BUTTON,
                        TrackingViewsDbHelper.SHOW_MAP,
                        TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE,
                        TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS,
                        TrackingViewsDbHelper.SHOW_LIVE_CLIMBS,
                        TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS,
                        TrackingViewsDbHelper.SHOW_BIKE_BELL,
                        TrackingViewsDbHelper.SHOW_RADAR_LIGHT,
                        TrackingViewsDbHelper.SHOW_MMP_CURVE
                    ),
                    "${TrackingViewsDbHelper.ACTIVITY_TYPE} = ?",
                    arrayOf(activityType),
                    null, null,
                    "${TrackingViewsDbHelper.LAYOUT_NR} ASC"
                ).use { c ->
                    while (c.moveToNext()) {
                        result.add(
                            TabRow(
                                c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4),
                                c.getInt(5), c.getInt(6), c.getInt(7), c.getInt(8), c.getInt(9), c.getInt(10)
                            )
                        )
                    }
                }
                return result
            }

            fun loadFields(viewId: Long): List<FieldRow> {
                val result = mutableListOf<FieldRow>()
                freshDb.query(
                    TrackingViewsDbHelper.ROWS_TABLE,
                    arrayOf(
                        TrackingViewsDbHelper.ROW_NR,
                        TrackingViewsDbHelper.COL_NR,
                        TrackingViewsDbHelper.SENSOR_TYPE,
                        TrackingViewsDbHelper.VIEW_SIZE,
                        TrackingViewsDbHelper.COL_WEIGHT,
                        TrackingViewsDbHelper.SHOW_VALUE,
                        TrackingViewsDbHelper.SHOW_BAR,
                        TrackingViewsDbHelper.SHOW_GRAPH,
                        TrackingViewsDbHelper.GRAPH_HORIZON_S,
                        TrackingViewsDbHelper.GRAPH_COLOR
                    ),
                    "${TrackingViewsDbHelper.VIEW_ID} = ?",
                    arrayOf(viewId.toString()),
                    null, null,
                    "${TrackingViewsDbHelper.ROW_NR} ASC, ${TrackingViewsDbHelper.COL_NR} ASC"
                ).use { c ->
                    while (c.moveToNext()) {
                        result.add(
                            FieldRow(
                                c.getInt(0), c.getInt(1), c.getString(2), c.getString(3), c.getFloat(4),
                                c.getInt(5), c.getInt(6), c.getInt(7), c.getInt(8), c.getString(9)
                            )
                        )
                    }
                }
                return result
            }

            // 1. Verify tab counts across all 4 ActivityTypes + Unified XSMALL Row 1 on EVERY tab
            val expectedTabCounts = mapOf(
                "BIKE_POWER" to 5,
                "BIKE_SPEED_AND_CADENCE" to 3,
                "RUN_SPEED_AND_CADENCE" to 3,
                "GENERIC_HR" to 3
            )
            for ((actType, expectedCount) in expectedTabCounts) {
                val tabs = loadTabs(actType)
                assertEquals("Tab count mismatch for $actType", expectedCount, tabs.size)
                for (tab in tabs) {
                    val row1 = loadFields(tab.id).filter { it.rowNr == 1 }
                    assertEquals("Unified Row 1 count on $actType layout ${tab.layoutNr}", 3, row1.size)
                    assertEquals(listOf("TIME_ACTIVE", "DISTANCE_m", "TIME_OF_DAY"), row1.map { it.sensor })
                    assertTrue("Row 1 must be XSMALL", row1.all { it.viewSize == "XSMALL" && it.colWeight == 1.0f && it.showValue == 1 && it.showBar == 0 && it.showGraph == 0 })
                }
            }

            // 2. Deep-verify BIKE_POWER 5 tabs
            val bpTabs = loadTabs("BIKE_POWER")
            // Tab 1: Standard
            assertEquals(1, bpTabs[0].showSeg); assertEquals(1, bpTabs[0].showClimbs); assertEquals(1, bpTabs[0].showNav)
            assertEquals(1, bpTabs[0].showBell); assertEquals(1, bpTabs[0].showRadar); assertEquals(0, bpTabs[0].showMmp)
            val bpStdPower = loadFields(bpTabs[0].id).first { it.rowNr == 2 && it.colNr == 1 }
            assertEquals("POWER", bpStdPower.sensor); assertEquals("HUGE", bpStdPower.viewSize)
            assertEquals(1, bpStdPower.showValue); assertEquals(1, bpStdPower.showBar); assertEquals(1, bpStdPower.showGraph)
            assertEquals(300, bpStdPower.horizonS); assertEquals("DYNAMIC_ZONE", bpStdPower.graphColor)

            // Tab 2: Power (W_PRIME_BAL showValue=0, showBar=1, showGraph=1, horizon=300, DYNAMIC_ZONE)
            assertEquals(0, bpTabs[1].showMmp); assertEquals(1, bpTabs[1].showNav); assertEquals(1, bpTabs[1].showBell); assertEquals(1, bpTabs[1].showRadar)
            val bpPowerWPrime = loadFields(bpTabs[1].id).first { it.rowNr == 4 && it.colNr == 1 }
            assertEquals("W_PRIME_BAL", bpPowerWPrime.sensor); assertEquals("NORMAL", bpPowerWPrime.viewSize)
            assertEquals(0, bpPowerWPrime.showValue); assertEquals(1, bpPowerWPrime.showBar); assertEquals(1, bpPowerWPrime.showGraph)
            assertEquals(300, bpPowerWPrime.horizonS); assertEquals("DYNAMIC_ZONE", bpPowerWPrime.graphColor)

            // Tab 3: Power+ (ShowMmpCurve=1, Row 4 weights 1.25f / 0.90f / 0.85f)
            assertEquals(1, bpTabs[2].showMmp); assertEquals(1, bpTabs[2].showNav); assertEquals(1, bpTabs[2].showBell); assertEquals(1, bpTabs[2].showRadar)
            val bpPlusRow4 = loadFields(bpTabs[2].id).filter { it.rowNr == 4 }
            assertEquals(listOf("POWER", "CADENCE", "WORK_KJ"), bpPlusRow4.map { it.sensor })
            assertEquals(1.25f, bpPlusRow4[0].colWeight, 0.001f); assertEquals(1, bpPlusRow4[0].showBar)
            assertEquals(0.90f, bpPlusRow4[1].colWeight, 0.001f); assertEquals(0, bpPlusRow4[1].showBar)
            assertEquals(0.85f, bpPlusRow4[2].colWeight, 0.001f); assertEquals(0, bpPlusRow4[2].showBar)

            // Tab 4: Map (compact 2-row header, ShowMap=1, ShowElevationProfile=1, ShowLiveClimbs=1)
            assertEquals(1, bpTabs[3].showMap); assertEquals(1, bpTabs[3].showElev); assertEquals(1, bpTabs[3].showClimbs); assertEquals(1, bpTabs[3].showNav)
            assertEquals(2, loadFields(bpTabs[3].id).maxOf { it.rowNr })

            // Tab 5: Laps (ShowLapButton=1, asymmetric weights 1.6/0.6 and 1.4/0.9)
            assertEquals(1, bpTabs[4].showLap); assertEquals(0, bpTabs[4].showNav)
            val bpLapRow2 = loadFields(bpTabs[4].id).filter { it.rowNr == 2 }
            assertEquals(1.6f, bpLapRow2[0].colWeight, 0.001f); assertEquals(0.6f, bpLapRow2[1].colWeight, 0.001f)
            val bpLapRow3 = loadFields(bpTabs[4].id).filter { it.rowNr == 3 }
            assertEquals(1.4f, bpLapRow3[0].colWeight, 0.001f); assertEquals(1, bpLapRow3[0].showGraph); assertEquals("DYNAMIC_ZONE", bpLapRow3[0].graphColor)
            assertEquals(0.9f, bpLapRow3[1].colWeight, 0.001f)

            // 3. Verify GENERIC_HR HR ShowBar=1 and Map ShowLiveClimbs=1
            val genTabs = loadTabs("GENERIC_HR")
            assertEquals(1, genTabs[1].showClimbs)
            val genHr = loadFields(genTabs[0].id).first { it.sensor == "HR" }
            assertEquals(1, genHr.showBar); assertEquals(1, genHr.showGraph); assertEquals("DYNAMIC_ZONE", genHr.graphColor)
        } finally {
            RealSqliteTestHelper.cleanupDatabase(freshDb, freshDbName)
        }

        // 4. Non-destructive upgrade invariant: upgrading existing user DB preserves custom tabs intact
        val upgradeDbName = "test_tracking_views_upgrade_preserve_custom.db"
        context.deleteDatabase(upgradeDbName)
        val upgradeDb = context.openOrCreateDatabase(upgradeDbName, Context.MODE_PRIVATE, null)
        try {
            upgradeDb.execSQL(TrackingViewsDbHelper.CREATE_VIEWS_TABLE_V21)
            upgradeDb.execSQL(TrackingViewsLegacySchemaFixtures.CREATE_LAYOUTS_TABLE_V19)
            upgradeDb.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
            val customViewId = upgradeDb.insertOrThrow(TrackingViewsDbHelper.VIEWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.ACTIVITY_TYPE, "BIKE_POWER")
                put(TrackingViewsDbHelper.NAME, "My Custom Race Tab")
                put(TrackingViewsDbHelper.LAYOUT_NR, 1)
                put(TrackingViewsDbHelper.SHOW_MMP_CURVE, 0)
            })
            upgradeDb.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, ContentValues().apply {
                put(TrackingViewsDbHelper.VIEW_ID, customViewId)
                put(TrackingViewsDbHelper.ROW_NR, 1)
                put(TrackingViewsDbHelper.COL_NR, 1)
                put(TrackingViewsDbHelper.SENSOR_TYPE, "CADENCE")
                put(TrackingViewsDbHelper.VIEW_SIZE, "HUGE")
                put(TrackingViewsDbHelper.SHOW_VALUE, 1)
                put(TrackingViewsDbHelper.SHOW_BAR, 0)
                put(TrackingViewsDbHelper.SHOW_GRAPH, 0)
            })
            helper.onUpgrade(upgradeDb, 21, TrackingViewsDbHelper.DB_VERSION)

            assertEquals(1L, RealSqliteTestHelper.getRowCount(upgradeDb, TrackingViewsDbHelper.VIEWS_TABLE))
            assertEquals(1L, RealSqliteTestHelper.getRowCount(upgradeDb, TrackingViewsDbHelper.ROWS_TABLE))
            upgradeDb.query(TrackingViewsDbHelper.VIEWS_TABLE, arrayOf(TrackingViewsDbHelper.NAME), null, null, null, null, null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("My Custom Race Tab", c.getString(0))
            }
        } finally {
            RealSqliteTestHelper.cleanupDatabase(upgradeDb, upgradeDbName)
        }
    }
}
