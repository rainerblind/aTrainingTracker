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

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper

internal data class V18ZoneDisplayOptions(
    val hrRunShowGauge: Boolean = false,
    val hrBikeShowGauge: Boolean = false,
    val pwrBikeShowGauge: Boolean = false,
)

/**
 * Extracted incremental SQLite schema migration helper for [TrackingViewsDbHelper].
 */
internal object TrackingViewsDbMigrationHelper {
    private const val TAG = "TrackingViewsDbMigration"
    private const val VERSION_2 = 2
    private const val VERSION_3 = 3
    private const val VERSION_4 = 4
    private const val VERSION_5 = 5
    private const val VERSION_6 = 6
    private const val VERSION_7 = 7
    private const val VERSION_8 = 8
    private const val VERSION_9 = 9
    private const val VERSION_10 = 10
    private const val VERSION_11 = 11
    private const val VERSION_12 = 12
    private const val VERSION_13 = 13
    private const val VERSION_14 = 14
    private const val VERSION_15 = 15
    private const val VERSION_16 = 16
    private const val VERSION_17 = 17
    private const val VERSION_18 = 18
    private const val VERSION_19 = 19
    private const val VERSION_20 = 20
    private const val VERSION_21 = 21
    private const val VERSION_22 = 22

    @JvmStatic
    fun loadV18ZoneDisplayOptions(context: Context?): V18ZoneDisplayOptions {
        if (context == null) return V18ZoneDisplayOptions()
        return V18ZoneDisplayOptions(
            hrRunShowGauge = readZoneShowGauge(context, SettingsDataStore.ZoneType.HR_RUN, "HR_RUN"),
            hrBikeShowGauge = readZoneShowGauge(context, SettingsDataStore.ZoneType.HR_BIKE, "HR_BIKE"),
            pwrBikeShowGauge = readZoneShowGauge(context, SettingsDataStore.ZoneType.PWR_BIKE, "PWR_BIKE"),
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun readZoneShowGauge(
        context: Context,
        zoneType: SettingsDataStore.ZoneType,
        label: String,
    ): Boolean = try {
        SettingsDataStoreJavaHelper.getZoneDisplayOptions(context, zoneType).showGauge
    } catch (e: Exception) {
        Log.w(TAG, "Failed to load $label zone display options during migration", e)
        false
    }

    @JvmStatic
    fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
        preloadedV18Options: V18ZoneDisplayOptions?,
        context: Context?,
    ) {
        upgradeLegacyV2ToV14(db, oldVersion)
        upgradeV15ToV18(db, oldVersion, newVersion, preloadedV18Options, context)
        upgradeV19ToV22(db, oldVersion, newVersion)
    }

    private fun shouldApply(oldVersion: Int, newVersion: Int, targetVersion: Int): Boolean =
        oldVersion < targetVersion && (newVersion >= targetVersion || newVersion == 0)

    private fun addColumn(db: SQLiteDatabase, table: String, column: String, type: String) {
        SqliteSchemaUtils.addColumnIfNotExists(db, table, column, type)
    }

    private fun hasTable(db: SQLiteDatabase, tableName: String): Boolean {
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(tableName),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun upgradeLegacyV2ToV14(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < VERSION_2) {
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_LAP_BUTTON, "int")
            val values = ContentValues().apply { put(TrackingViewsDbHelper.SHOW_LAP_BUTTON, 1) }
            db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, null, null)
        }
        if (oldVersion < VERSION_3) {
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_MAP, "int")
            val values = ContentValues().apply { put(TrackingViewsDbHelper.SHOW_MAP, 0) }
            db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, null, null)
        }
        if (oldVersion < VERSION_4) {
            migrateV4RowAndColNumbers(db)
        }
        if (oldVersion < VERSION_5) {
            addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SOURCE_DEVICE_ID, "int")
        }
        if (oldVersion < VERSION_6) {
            addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.FILTER_TYPE, "text")
            addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.FILTER_CONSTANT, "real")
            val values = ContentValues().apply {
                put(TrackingViewsDbHelper.FILTER_TYPE, FilterType.INSTANTANEOUS.name)
                put(TrackingViewsDbHelper.FILTER_CONSTANT, 1)
            }
            db.update(TrackingViewsDbHelper.ROWS_TABLE, values, null, null)
        }
        upgradeLegacyV7ToV14(db, oldVersion)
    }

    private fun migrateV4RowAndColNumbers(db: SQLiteDatabase) {
        addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.ROW_NR, "int")
        addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.COL_NR, "int")
        val contentValues = ContentValues()
        val nextRowByView = HashMap<Long, Int>()
        db.query(
            TrackingViewsDbHelper.ROWS_TABLE,
            arrayOf(TrackingViewsDbHelper.ROW_ID, TrackingViewsDbHelper.VIEW_ID),
            null,
            null,
            null,
            null,
            "${TrackingViewsDbHelper.ROW_ID} ASC",
        ).use { cursor ->
            val rowIdCol = cursor.getColumnIndex(TrackingViewsDbHelper.ROW_ID)
            val viewIdCol = cursor.getColumnIndex(TrackingViewsDbHelper.VIEW_ID)
            while (cursor.moveToNext()) {
                val rowId = if (rowIdCol != -1) cursor.getLong(rowIdCol) else -1L
                if (rowId < 0L) continue
                val viewKey = if (viewIdCol != -1 && !cursor.isNull(viewIdCol)) cursor.getLong(viewIdCol) else -1L
                val rowNr = (nextRowByView[viewKey] ?: 0) + 1
                nextRowByView[viewKey] = rowNr
                contentValues.clear()
                contentValues.put(TrackingViewsDbHelper.ROW_NR, rowNr)
                contentValues.put(TrackingViewsDbHelper.COL_NR, 1)
                db.update(
                    TrackingViewsDbHelper.ROWS_TABLE,
                    contentValues,
                    "${TrackingViewsDbHelper.ROW_ID}=?",
                    arrayOf(rowId.toString()),
                )
            }
        }
        Log.i(TAG, "upgraded to db version 4")
    }

    private fun upgradeLegacyV7ToV14(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < VERSION_7) {
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.FULL_SCREEN, "int")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SYSTEM_SETTING, "int")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.DAY, "int")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.NIGHT, "int")
            val values = ContentValues().apply {
                put(TrackingViewsDbHelper.FULL_SCREEN, 0)
                put(TrackingViewsDbHelper.SYSTEM_SETTING, 1)
                put(TrackingViewsDbHelper.DAY, 0)
                put(TrackingViewsDbHelper.NIGHT, 0)
            }
            db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, null, null)
        }
        if (oldVersion < VERSION_8) {
            migrateV8ViewSize(db)
        }
        if (oldVersion < VERSION_9) {
            Log.i(TAG, "Upgrading database from version 8 to 9")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, "int")
            val values = ContentValues().apply { put(TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, 1) }
            db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, null, null)
        }
        if (oldVersion < VERSION_10) {
            Log.i(TAG, "Upgrading database from version 9 to 10")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE, "int")
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET " +
                    "${TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE} = ${TrackingViewsDbHelper.SHOW_MAP}",
            )
        }
        upgradeLegacyV11ToV14(db, oldVersion)
    }

    private fun migrateV8ViewSize(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database from version 7 to 8")
        addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.VIEW_SIZE, "text")
        db.execSQL(
            "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.VIEW_SIZE} = " +
                "CASE ${TrackingViewsDbHelper.TEXT_SIZE} " +
                "WHEN 20 THEN 'XSMALL' WHEN 25 THEN 'XSMALL' " +
                "WHEN 30 THEN 'SMALL' WHEN 35 THEN 'SMALL' " +
                "WHEN 40 THEN 'NORMAL' WHEN 45 THEN 'NORMAL' " +
                "WHEN 50 THEN 'LARGE' WHEN 60 THEN 'LARGE' " +
                "WHEN 70 THEN 'XLARGE' WHEN 80 THEN 'XLARGE' " +
                "ELSE 'NORMAL' END;",
        )
        Log.i(TAG, "Successfully migrated TEXT_SIZE (int) to VIEW_SIZE (text).")
    }

    private fun upgradeLegacyV11ToV14(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < VERSION_11) {
            Log.i(TAG, "Upgrading database to version 11: repairing null VIEW_SIZE values")
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.VIEW_SIZE} = 'NORMAL' " +
                    "WHERE ${TrackingViewsDbHelper.VIEW_SIZE} IS NULL;",
            )
        }
        if (oldVersion < VERSION_12) {
            Log.i(TAG, "Upgrading database to version 12: Adding Live Climbs and Navigation Hints")
            addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, TrackingViewsDbHelper.SHOW_LIVE_CLIMBS, "int DEFAULT 1")
            addColumn(
                db,
                TrackingViewsDbHelper.VIEWS_TABLE,
                TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS,
                "int DEFAULT 1",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} = 1 " +
                    "WHERE ${TrackingViewsDbHelper.SHOW_LIVE_CLIMBS} IS NULL;",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} = 1 " +
                    "WHERE ${TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS} IS NULL;",
            )
        }
        if (oldVersion < VERSION_13) {
            Log.i(TAG, "Upgrading database to version 13: Adding Elevation Profile Scope and Lookahead")
            addColumn(
                db,
                TrackingViewsDbHelper.VIEWS_TABLE,
                TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE,
                "int DEFAULT 0",
            )
            addColumn(
                db,
                TrackingViewsDbHelper.VIEWS_TABLE,
                TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD,
                "int DEFAULT 2000",
            )
            val scopeCol = TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE
            val lookaheadCol = TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET $scopeCol = 0 " +
                    "WHERE $scopeCol IS NULL;",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET $lookaheadCol = 2000 " +
                    "WHERE $lookaheadCol IS NULL;",
            )
        }
        if (oldVersion < VERSION_14) {
            Log.i(TAG, "Upgrading database to version 14: Creating SectionDividersTable")
            db.execSQL(TrackingViewsDbHelper.CREATE_SECTION_DIVIDERS_TABLE_V14)
        }
    }

    private fun upgradeV15ToV18(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
        preloadedV18Options: V18ZoneDisplayOptions?,
        context: Context?,
    ) {
        if (oldVersion < VERSION_15) {
            migrateV15ShowBikeBell(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_16)) {
            migrateV16ShowValueAndBar(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_17)) {
            migrateV17ColWeight(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_18)) {
            migrateV18SportDependentBars(db, preloadedV18Options ?: loadV18ZoneDisplayOptions(context))
        }
    }

    private fun migrateV15ShowBikeBell(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database to version 15: Adding ShowBikeBell column")
        db.beginTransaction()
        try {
            val bellCol = TrackingViewsDbHelper.SHOW_BIKE_BELL
            if (!SqliteSchemaUtils.hasColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, bellCol)) {
                addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, bellCol, "int DEFAULT 0")
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_BIKE_BELL} = 1 WHERE " +
                    "${TrackingViewsDbHelper.ACTIVITY_TYPE} IN ('${ActivityType.BIKE_SPEED_AND_CADENCE.name}', " +
                    "'${ActivityType.BIKE_POWER.name}') AND (${TrackingViewsDbHelper.SHOW_BIKE_BELL} IS NULL OR " +
                    "${TrackingViewsDbHelper.SHOW_BIKE_BELL} = 0);",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV16ShowValueAndBar(db: SQLiteDatabase) {
        Log.i(
            TAG,
            "Upgrading database to version 16: Adding ShowValue and ShowBar columns to LayoutRowsTable (ATT-4841)",
        )
        if (!hasTable(db, TrackingViewsDbHelper.ROWS_TABLE)) return
        db.beginTransaction()
        try {
            val cols = SqliteSchemaUtils.getTableColumnNames(db, TrackingViewsDbHelper.ROWS_TABLE)
            if (!cols.contains(TrackingViewsDbHelper.SHOW_VALUE)) {
                addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_VALUE, "int DEFAULT 1")
            }
            if (!cols.contains(TrackingViewsDbHelper.SHOW_BAR)) {
                addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_BAR, "int DEFAULT 0")
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_VALUE} = 1 " +
                    "WHERE ${TrackingViewsDbHelper.SHOW_VALUE} IS NULL;",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_BAR} = 1 WHERE " +
                    "${TrackingViewsDbHelper.SENSOR_TYPE} IN ('${SensorType.HR.name}', '${SensorType.POWER.name}', " +
                    "'${SensorType.PEDAL_POWER_BALANCE.name}', '${SensorType.W_PRIME_BAL.name}');",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_BAR} = 0 " +
                    "WHERE ${TrackingViewsDbHelper.SHOW_BAR} IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV17ColWeight(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database to version 17: Adding ColWeight column to LayoutRowsTable (ATT-4861)")
        if (!hasTable(db, TrackingViewsDbHelper.ROWS_TABLE)) return
        db.beginTransaction()
        try {
            if (!SqliteSchemaUtils.hasColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.COL_WEIGHT)) {
                addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.COL_WEIGHT, "real DEFAULT 1.0")
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.COL_WEIGHT} = 1.0 " +
                    "WHERE ${TrackingViewsDbHelper.COL_WEIGHT} IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV18SportDependentBars(db: SQLiteDatabase, options: V18ZoneDisplayOptions) {
        Log.i(
            TAG,
            "Upgrading database to version 18: Sport-dependent bar support, " +
                "empty tile fallback, and legacy showGauge migration (ATT-4927)",
        )
        if (!hasTable(db, TrackingViewsDbHelper.ROWS_TABLE)) return
        db.beginTransaction()
        try {
            ensureV18RowColumns(db)
            val joinSql =
                "SELECT r.${TrackingViewsDbHelper.ROW_ID}, r.${TrackingViewsDbHelper.SENSOR_TYPE}, " +
                    "r.${TrackingViewsDbHelper.SHOW_VALUE}, v.${TrackingViewsDbHelper.ACTIVITY_TYPE} " +
                    "FROM ${TrackingViewsDbHelper.ROWS_TABLE} r LEFT JOIN ${TrackingViewsDbHelper.VIEWS_TABLE} v " +
                    "ON r.${TrackingViewsDbHelper.VIEW_ID} = v.${TrackingViewsDbHelper.C_ID}"
            val updateValues = ContentValues()
            db.rawQuery(joinSql, null).use { cursor ->
                val rowIdIdx = cursor.getColumnIndex(TrackingViewsDbHelper.ROW_ID)
                val sensorTypeIdx = cursor.getColumnIndex(TrackingViewsDbHelper.SENSOR_TYPE)
                val showValueIdx = cursor.getColumnIndex(TrackingViewsDbHelper.SHOW_VALUE)
                val activityTypeIdx = cursor.getColumnIndex(TrackingViewsDbHelper.ACTIVITY_TYPE)
                while (cursor.moveToNext()) {
                    applyV18RowMigration(
                        db = db,
                        cursor = cursor,
                        rowIdIdx = rowIdIdx,
                        sensorTypeIdx = sensorTypeIdx,
                        showValueIdx = showValueIdx,
                        activityTypeIdx = activityTypeIdx,
                        options = options,
                        updateValues = updateValues,
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun ensureV18RowColumns(db: SQLiteDatabase) {
        val cols = SqliteSchemaUtils.getTableColumnNames(db, TrackingViewsDbHelper.ROWS_TABLE)
        if (!cols.contains(TrackingViewsDbHelper.SHOW_VALUE)) {
            addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_VALUE, "int DEFAULT 1")
        }
        if (!cols.contains(TrackingViewsDbHelper.SHOW_BAR)) {
            addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_BAR, "int DEFAULT 0")
        }
    }

    @Suppress("LongParameterList")
    private fun applyV18RowMigration(
        db: SQLiteDatabase,
        cursor: android.database.Cursor,
        rowIdIdx: Int,
        sensorTypeIdx: Int,
        showValueIdx: Int,
        activityTypeIdx: Int,
        options: V18ZoneDisplayOptions,
        updateValues: ContentValues,
    ) {
        val rowId = cursor.getLong(rowIdIdx)
        val sensorType = parseSensorTypeOrNull(cursor.getString(sensorTypeIdx))
        val activityType = if (activityTypeIdx != -1) {
            parseActivityTypeOrNull(cursor.getString(activityTypeIdx))
        } else {
            null
        }
        val targetShowBar = computeV18TargetShowBar(sensorType, activityType?.sportType, options)
        val currentShowValue = if (showValueIdx != -1 && !cursor.isNull(showValueIdx)) {
            cursor.getInt(showValueIdx)
        } else {
            1
        }
        val targetShowValue = if (targetShowBar == 0) 1 else currentShowValue
        updateValues.clear()
        updateValues.put(TrackingViewsDbHelper.SHOW_BAR, targetShowBar)
        updateValues.put(TrackingViewsDbHelper.SHOW_VALUE, targetShowValue)
        db.update(
            TrackingViewsDbHelper.ROWS_TABLE,
            updateValues,
            "${TrackingViewsDbHelper.ROW_ID}=?",
            arrayOf(rowId.toString()),
        )
    }

    private fun parseSensorTypeOrNull(raw: String?): SensorType? =
        raw?.let { runCatching { SensorType.valueOf(it) }.getOrNull() }

    private fun parseActivityTypeOrNull(raw: String?): ActivityType? =
        raw?.let { runCatching { ActivityType.valueOf(it) }.getOrNull() }

    private fun computeV18TargetShowBar(
        sensorType: SensorType?,
        sportType: BSportType?,
        options: V18ZoneDisplayOptions,
    ): Int = when (sensorType) {
        SensorType.HR -> when (sportType) {
            BSportType.RUN -> if (options.hrRunShowGauge) 1 else 0
            BSportType.BIKE -> if (options.hrBikeShowGauge) 1 else 0
            else -> 0
        }
        SensorType.POWER -> if (sportType == BSportType.BIKE && options.pwrBikeShowGauge) 1 else 0
        SensorType.PEDAL_POWER_BALANCE,
        SensorType.W_PRIME_BAL,
        -> if (sportType == BSportType.BIKE) 1 else 0
        else -> 0
    }

    private fun upgradeV19ToV22(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (shouldApply(oldVersion, newVersion, VERSION_19)) {
            migrateV19GraphColumns(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_20)) {
            migrateV20ShowMmpCurve(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_21)) {
            migrateV21ShowRadarLight(db)
        }
        if (shouldApply(oldVersion, newVersion, VERSION_22)) {
            migrateV22GraphColor(db)
        }
    }

    private fun migrateV19GraphColumns(db: SQLiteDatabase) {
        Log.i(
            TAG,
            "Upgrading database to version 19: Adding ShowGraph and GraphHorizonS to LayoutRowsTable (ATT-1294)",
        )
        if (!hasTable(db, TrackingViewsDbHelper.ROWS_TABLE)) return
        db.beginTransaction()
        try {
            val cols = SqliteSchemaUtils.getTableColumnNames(db, TrackingViewsDbHelper.ROWS_TABLE)
            if (!cols.contains(TrackingViewsDbHelper.SHOW_GRAPH)) {
                addColumn(db, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SHOW_GRAPH, "int DEFAULT 0")
            }
            if (!cols.contains(TrackingViewsDbHelper.GRAPH_HORIZON_S)) {
                addColumn(
                    db,
                    TrackingViewsDbHelper.ROWS_TABLE,
                    TrackingViewsDbHelper.GRAPH_HORIZON_S,
                    "int DEFAULT 300",
                )
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.SHOW_GRAPH} = 0 " +
                    "WHERE ${TrackingViewsDbHelper.SHOW_GRAPH} IS NULL;",
            )
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET ${TrackingViewsDbHelper.GRAPH_HORIZON_S} = 300 " +
                    "WHERE ${TrackingViewsDbHelper.GRAPH_HORIZON_S} IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV20ShowMmpCurve(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database to version 20: Adding ShowMmpCurve column to ViewsTable (ATT-6688)")
        db.beginTransaction()
        try {
            val mmpCol = TrackingViewsDbHelper.SHOW_MMP_CURVE
            if (!SqliteSchemaUtils.hasColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, mmpCol)) {
                addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, mmpCol, "int DEFAULT 0")
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET $mmpCol = 0 WHERE $mmpCol IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV21ShowRadarLight(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database to version 21: Adding ShowRadarLight column to ViewsTable (ATT-7972)")
        db.beginTransaction()
        try {
            val radarCol = TrackingViewsDbHelper.SHOW_RADAR_LIGHT
            val actCol = TrackingViewsDbHelper.ACTIVITY_TYPE
            if (!SqliteSchemaUtils.hasColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, radarCol)) {
                addColumn(db, TrackingViewsDbHelper.VIEWS_TABLE, radarCol, "int DEFAULT 0")
                db.execSQL(
                    "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET $radarCol = 1 WHERE (" +
                        "$actCol = '${ActivityType.BIKE_SPEED_AND_CADENCE.name}' OR " +
                        "$actCol = '${ActivityType.BIKE_POWER.name}') AND " +
                        "($radarCol IS NULL OR $radarCol = 0);",
                )
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.VIEWS_TABLE} SET $radarCol = 0 WHERE $radarCol IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun migrateV22GraphColor(db: SQLiteDatabase) {
        Log.i(TAG, "Upgrading database to version 22: Adding GraphColor column to LayoutRowsTable (ATT-7760)")
        db.beginTransaction()
        try {
            val colorCol = TrackingViewsDbHelper.GRAPH_COLOR
            if (!SqliteSchemaUtils.hasColumn(db, TrackingViewsDbHelper.ROWS_TABLE, colorCol)) {
                addColumn(
                    db,
                    TrackingViewsDbHelper.ROWS_TABLE,
                    colorCol,
                    "text DEFAULT 'GLOBAL_DEFAULT'",
                )
            }
            db.execSQL(
                "UPDATE ${TrackingViewsDbHelper.ROWS_TABLE} SET $colorCol = 'GLOBAL_DEFAULT' " +
                    "WHERE $colorCol IS NULL;",
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
