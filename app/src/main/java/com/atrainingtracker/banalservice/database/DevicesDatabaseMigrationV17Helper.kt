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

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper as Db
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper

/**
 * Idempotent, transactional `Devices.db` v16 -> v17 migration unifying legacy
 * `SPEED_AND_LOCATION_ATT_FUSED` and `ALTITUDE_AND_SLOPE_ATT_FUSED` rows into one canonical
 * `DeviceType.ATT_FUSED` smartphone row, preserving partial-pairing intent in [AttFusedPreferences],
 * and schema-guardedly remapping cross-DB device foreign keys (`REQ-FIL-065.2`, `ATT-9860`).
 */
object DevicesDatabaseMigrationV17Helper {

    private const val TAG = "DevicesMigrationV17"
    private const val LEGACY_TRACKING_VIEWS_DB_NAME = "TrackingViews.db"
    private const val DEFAULT_ATT_FUSED_TITLE = "ATT Fused"
    private const val COL_NAME_IDX = 3

    private val KNOWN_DEFAULT_TITLES: Set<String> = setOf(
        "Odometry Fused", "Odometrie-Fusion", "Odometría fusionada", "Odométrie fusionnée",
        "Odometria combinata", "複合オドメトリ", "Odometrie-fusie", "Odometria scalona", "Odometria fundida",
        "Fused (Altitude & Slope)", "Fused (Höhe und Steigung)", "Fused (Altitud y pendiente)",
        "Fused (Altitude et pente)", "Fused (Altitudine e pendenza)", "Fused (高度と勾配)",
        "Fused (Hoogte en helling)", "Fused (Wysokość i nachylenie)", "Fused (Altitude e inclinação)",
        "ATT Odometry Fused", "ATT Odometrie-Fusion", "ATT Odometría fusionada", "ATT Odométrie fusionnée",
        "ATT Odometria combinata", "ATT 複合オドメトリ", "ATT Odometrie-fusie", "ATT Odometria scalona",
        "ATT Odometria fundida", "ATT Fused",
        "ATT Fused (Altitude & Slope)", "ATT Fused (Höhe und Steigung)", "ATT Fused (Altitud y pendiente)",
        "ATT Fused (Altitude et pente)", "ATT Fused (Altitudine e pendenza)", "ATT Fused (高度と勾配)",
        "ATT Fused (Hoogte en helling)", "ATT Fused (Wysokość i nachylenie)", "ATT Fused (Altitude e inclinação)"
    )

    private data class FusionRow(val id: Long, val deviceType: String, val paired: Boolean, val name: String?)

    /** Result summary returned by [migrateToUnifiedAttFused] for diagnostics and tests. */
    data class MigrationV17Result(val survivingId: Long, val retiredIds: List<Long>, val migratedLegacyRows: Boolean)

    /**
     * Migrates `Devices4` rows to a single canonical `DeviceType.ATT_FUSED` smartphone row inside
     * an atomic SQLite transaction, preserves partial-pairing master toggles in [AttFusedPreferences],
     * and remaps retired device IDs across sibling databases.
     */
    @JvmStatic
    fun migrateToUnifiedAttFused(db: SQLiteDatabase, context: Context?): MigrationV17Result {
        val rows = queryFusionRows(db)
        val attRows = rows.filter { it.deviceType == DeviceType.ATT_FUSED.name }
        val posRows = rows.filter { it.deviceType == DeviceType.SPEED_AND_LOCATION_ATT_FUSED.name }
        val altRows = rows.filter { it.deviceType == DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.name }
        val defaultTitle = getStringSafely(context, R.string.track_type_att_fused, DEFAULT_ATT_FUSED_TITLE)

        return when {
            attRows.size == 1 && posRows.isEmpty() && altRows.isEmpty() ->
                MigrationV17Result(attRows.first().id, emptyList(), migratedLegacyRows = false)
            rows.isEmpty() ->
                MigrationV17Result(insertDefaultAttFusedRow(db, defaultTitle), emptyList(), migratedLegacyRows = false)
            else -> {
                val surviving = attRows.firstOrNull() ?: posRows.firstOrNull() ?: altRows.first()
                val retiredIds = rows.filter { it.id != surviving.id }.map { it.id }
                val resolvedName = resolveMergedName(surviving, posRows, altRows, defaultTitle)
                applyDevicesTableMerge(db, surviving.id, retiredIds, rows.any { it.paired }, resolvedName)
                val hasLegacyRows = posRows.isNotEmpty() || altRows.isNotEmpty()
                if (hasLegacyRows && context != null) {
                    applyMasterTogglePreferences(context, posRows.any { it.paired }, altRows.any { it.paired })
                }
                if (retiredIds.isNotEmpty() && context != null) {
                    remapCrossDatabaseDeviceIds(context, retiredIds, surviving.id)
                }
                MigrationV17Result(surviving.id, retiredIds, migratedLegacyRows = hasLegacyRows)
            }
        }
    }

    /**
     * Remaps all retired ATT-Fused device IDs to [survivingId] in existing sibling SQLite databases
     * (`FlexibleGenericView.db`, legacy `TrackingViews.db`, `ActiveDevices.db`, `Equipment.db`),
     * guarded by file, table, and column existence so absent or older backup DBs are never created
     * or crashed (`REQ-FIL-065.2`).
     */
    @JvmStatic
    @VisibleForTesting
    fun remapCrossDatabaseDeviceIds(context: Context, retiredIds: List<Long>, survivingId: Long) {
        if (retiredIds.isEmpty() || survivingId <= 0L) return

        for (dbName in listOf(TrackingViewsDbHelper.DB_NAME, LEGACY_TRACKING_VIEWS_DB_NAME).distinct()) {
            openExistingDatabase(context, dbName) { targetDb ->
                remapSimpleForeignKey(
                    targetDb, TrackingViewsDbHelper.ROWS_TABLE, TrackingViewsDbHelper.SOURCE_DEVICE_ID,
                    retiredIds, survivingId
                )
            }
        }
        openExistingDatabase(context, ActiveDevicesDbHelper.DB_NAME) { targetDb ->
            remapDeduplicatedLinkTable(
                targetDb, ActiveDevicesDbHelper.ActiveDevices.TABLE,
                ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID, ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID,
                retiredIds, survivingId
            )
        }
        openExistingDatabase(context, EquipmentDbHelper.DB_NAME) { targetDb ->
            remapDeduplicatedLinkTable(
                targetDb, EquipmentDbHelper.LINKS,
                EquipmentDbHelper.EQUIPMENT_ID, EquipmentDbHelper.ANT_DEVICE_ID,
                retiredIds, survivingId
            )
        }
    }

    private fun queryFusionRows(db: SQLiteDatabase): List<FusionRow> {
        val result = mutableListOf<FusionRow>()
        val cols = arrayOf(Db.C_ID, Db.DEVICE_TYPE, Db.PAIRED, Db.NAME)
        val selection = "${Db.PROTOCOL} = ? AND ${Db.DEVICE_TYPE} IN (?,?,?)"
        val args = arrayOf(
            Protocol.SMARTPHONE.name, DeviceType.ATT_FUSED.name,
            DeviceType.SPEED_AND_LOCATION_ATT_FUSED.name, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.name
        )
        db.query(Db.DEVICES, cols, selection, args, null, null, "${Db.C_ID} ASC")?.use { c ->
            while (c.moveToNext()) {
                result.add(
                    FusionRow(c.getLong(0), c.getString(1) ?: "", c.getInt(2) > 0, c.getString(COL_NAME_IDX))
                )
            }
        }
        return result
    }

    private fun insertDefaultAttFusedRow(db: SQLiteDatabase, defaultTitle: String): Long {
        val values = ContentValues().apply {
            put(Db.PROTOCOL, Protocol.SMARTPHONE.name)
            put(Db.DEVICE_TYPE, DeviceType.ATT_FUSED.name)
            put(Db.PAIRED, 0)
            put(Db.NAME, defaultTitle)
            put(Db.MANUFACTURER_NAME, Manufacturer.MANUFACTURER_A_TRAINING_TRACKER)
        }
        var insertedId = -1L
        withTransaction(db) { insertedId = db.insert(Db.DEVICES, null, values) }
        return insertedId
    }

    private fun applyDevicesTableMerge(
        db: SQLiteDatabase,
        survivingId: Long,
        retiredIds: List<Long>,
        paired: Boolean,
        resolvedName: String
    ) {
        val values = ContentValues().apply {
            put(Db.DEVICE_TYPE, DeviceType.ATT_FUSED.name)
            put(Db.PAIRED, if (paired) 1 else 0)
            put(Db.NAME, resolvedName)
            put(Db.MANUFACTURER_NAME, Manufacturer.MANUFACTURER_A_TRAINING_TRACKER)
        }
        withTransaction(db) {
            db.update(Db.DEVICES, values, "${Db.C_ID} = ?", arrayOf(survivingId.toString()))
            for (retiredId in retiredIds) {
                db.delete(Db.DEVICES, "${Db.C_ID} = ?", arrayOf(retiredId.toString()))
            }
        }
    }

    private fun resolveMergedName(
        surviving: FusionRow,
        posRows: List<FusionRow>,
        altRows: List<FusionRow>,
        defaultTitle: String
    ): String {
        val candidates = buildList { add(surviving); addAll(posRows); addAll(altRows) }
        for (row in candidates) {
            val trimmed = row.name?.trim()
            if (!trimmed.isNullOrEmpty() && trimmed !in KNOWN_DEFAULT_TITLES && trimmed != defaultTitle) {
                return trimmed
            }
        }
        return defaultTitle
    }

    @Suppress("TooGenericExceptionCaught")
    private fun applyMasterTogglePreferences(context: Context, pairedPos: Boolean, pairedAlt: Boolean) {
        val posEnabled = if (pairedPos != pairedAlt) pairedPos else true
        val altEnabled = if (pairedPos != pairedAlt) pairedAlt else true
        try {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val editor = prefs.edit()
            var changed = false
            if (!prefs.contains(AttFusedPreferences.KEY_POSITION_FUSION_ENABLED)) {
                editor.putBoolean(AttFusedPreferences.KEY_POSITION_FUSION_ENABLED, posEnabled)
                changed = true
            }
            if (!prefs.contains(AttFusedPreferences.KEY_ALTITUDE_FUSION_ENABLED)) {
                editor.putBoolean(AttFusedPreferences.KEY_ALTITUDE_FUSION_ENABLED, altEnabled)
                changed = true
            }
            if (changed) editor.apply()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to persist migrated ATT_FUSED master toggles: ${e.message}")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun openExistingDatabase(context: Context, dbName: String, action: (SQLiteDatabase) -> Unit) {
        val dbFile = context.getDatabasePath(dbName)
        if (!dbFile.exists() || !dbFile.isFile || dbFile.length() == 0L) return
        var targetDb: SQLiteDatabase? = null
        try {
            targetDb = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
            action(targetDb)
        } catch (e: Exception) {
            Log.w(TAG, "Skipped cross-DB remap for $dbName: ${e.message}")
        } finally {
            try { targetDb?.close() } catch (_: Exception) { /* best-effort close */ }
        }
    }

    private fun remapSimpleForeignKey(
        db: SQLiteDatabase, table: String, deviceIdCol: String, retiredIds: List<Long>, survivingId: Long
    ) {
        if (!hasTable(db, table) || !SqliteSchemaUtils.hasColumn(db, table, deviceIdCol)) return
        val values = ContentValues().apply { put(deviceIdCol, survivingId) }
        withTransaction(db) {
            for (retiredId in retiredIds) {
                db.update(table, values, "$deviceIdCol = ?", arrayOf(retiredId.toString()))
            }
        }
    }

    private fun remapDeduplicatedLinkTable(
        db: SQLiteDatabase, table: String, ownerIdCol: String, deviceIdCol: String,
        retiredIds: List<Long>, survivingId: Long
    ) {
        if (!hasTable(db, table) || !SqliteSchemaUtils.hasColumn(db, table, ownerIdCol) ||
            !SqliteSchemaUtils.hasColumn(db, table, deviceIdCol)
        ) return
        val values = ContentValues().apply { put(deviceIdCol, survivingId) }
        val survivingStr = survivingId.toString()
        withTransaction(db) {
            for (retiredId in retiredIds) {
                val retiredStr = retiredId.toString()
                db.delete(
                    table,
                    "$deviceIdCol = ? AND $ownerIdCol IN (SELECT $ownerIdCol FROM $table WHERE $deviceIdCol = ?)",
                    arrayOf(retiredStr, survivingStr)
                )
                db.update(table, values, "$deviceIdCol = ?", arrayOf(retiredStr))
            }
        }
    }

    private inline fun withTransaction(db: SQLiteDatabase, block: () -> Unit) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    private fun hasTable(db: SQLiteDatabase, tableName: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(tableName))
            ?.use { it.moveToFirst() } ?: false

    @Suppress("TooGenericExceptionCaught")
    private fun getStringSafely(context: Context?, resId: Int, fallback: String): String = try {
        context?.getString(resId) ?: fallback
    } catch (_: Exception) {
        fallback
    }
}
