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
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper as Db
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer

/**
 * Idempotent, transactional `Devices.db` v17 -> v18 migration retiring standalone smartphone
 * Barometer (`ALTITUDE_FROM_PRESSURE`) and Topographic DEM (`ALTITUDE_FROM_POSITION`) rows and
 * absorbing them fully into canonical `DeviceType.ATT_FUSED` while preserving prior user intent
 * (`Coding Standards §5.6`, `REQ-FIL-072.1`, `ATT-9957`).
 */
@Suppress("DEPRECATION")
object DevicesDatabaseMigrationV18Helper {

    private const val TAG = "DevicesMigrationV18"
    private const val DEFAULT_ATT_FUSED_TITLE = "ATT Fused"

    private data class AltitudeOrFusionRow(val id: Long, val deviceType: String, val paired: Boolean)

    /** Result summary returned by [absorbStandaloneAltitudeDevicesIntoAttFused] for diagnostics and tests. */
    data class MigrationV18Result(
        val survivingAttFusedId: Long,
        val retiredIds: List<Long>,
        val migratedLegacyRows: Boolean
    )

    /**
     * Deletes any standalone `ALTITUDE_FROM_PRESSURE` / `ALTITUDE_FROM_POSITION` rows inside an
     * atomic SQLite transaction, ensures one canonical `ATT_FUSED` row with preserved pairing state,
     * carries over vertical/horizontal preferences per `Coding Standards §5.6` (handling chained
     * `v16 -> v18` `.attbackup` restores and position-only `ATT_FUSED` + DEM-only states), and
     * remaps retired device IDs across sibling databases via [DevicesDatabaseMigrationV17Helper].
     */
    @JvmStatic
    fun absorbStandaloneAltitudeDevicesIntoAttFused(
        db: SQLiteDatabase,
        context: Context?
    ): MigrationV18Result {
        val rows = queryTargetRows(db)
        val attRows = rows.filter { it.deviceType == DeviceType.ATT_FUSED.name }
        val baroRows = rows.filter { it.deviceType == DeviceType.ALTITUDE_FROM_PRESSURE.name }
        val demRows = rows.filter { it.deviceType == DeviceType.ALTITUDE_FROM_POSITION.name }
        val legacyRows = baroRows + demRows

        if (legacyRows.isEmpty()) {
            val existingId = attRows.firstOrNull()?.id
                ?: insertAttFusedRow(db, context, paired = false)
            return MigrationV18Result(
                survivingAttFusedId = existingId,
                retiredIds = emptyList(),
                migratedLegacyRows = false
            )
        }

        val wasAttFusedPaired = attRows.any { it.paired }
        val baroPaired = baroRows.any { it.paired }
        val demPaired = demRows.any { it.paired }
        val newAttFusedPaired = wasAttFusedPaired || baroPaired || demPaired
        val retiredIds = legacyRows.map { it.id }

        val survivingId = applyDevicesTableAbsorption(
            db = db,
            context = context,
            existingAttRow = attRows.firstOrNull(),
            newPaired = newAttFusedPaired,
            retiredIds = retiredIds
        )

        if ((baroPaired || demPaired) && context != null) {
            carryOverVerticalPreferences(
                context = context,
                wasAttFusedPaired = wasAttFusedPaired,
                baroPaired = baroPaired,
                demPaired = demPaired
            )
        }

        if (retiredIds.isNotEmpty() && context != null) {
            DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds(context, retiredIds, survivingId)
        }

        return MigrationV18Result(
            survivingAttFusedId = survivingId,
            retiredIds = retiredIds,
            migratedLegacyRows = true
        )
    }

    private fun queryTargetRows(db: SQLiteDatabase): List<AltitudeOrFusionRow> {
        val result = mutableListOf<AltitudeOrFusionRow>()
        val cols = arrayOf(Db.C_ID, Db.DEVICE_TYPE, Db.PAIRED)
        val selection = "${Db.PROTOCOL} = ? AND ${Db.DEVICE_TYPE} IN (?,?,?)"
        val args = arrayOf(
            Protocol.SMARTPHONE.name,
            DeviceType.ATT_FUSED.name,
            DeviceType.ALTITUDE_FROM_PRESSURE.name,
            DeviceType.ALTITUDE_FROM_POSITION.name
        )
        db.query(Db.DEVICES, cols, selection, args, null, null, "${Db.C_ID} ASC").use { c ->
            while (c.moveToNext()) {
                result.add(AltitudeOrFusionRow(c.getLong(0), c.getString(1) ?: "", c.getInt(2) > 0))
            }
        }
        return result
    }

    private fun insertAttFusedRow(db: SQLiteDatabase, context: Context?, paired: Boolean): Long {
        var insertedId = -1L
        withTransaction(db) { insertedId = insertAttFusedRowInTx(db, context, paired) }
        return insertedId
    }

    private fun insertAttFusedRowInTx(db: SQLiteDatabase, context: Context?, paired: Boolean): Long {
        val values = ContentValues().apply {
            put(Db.PROTOCOL, Protocol.SMARTPHONE.name)
            put(Db.DEVICE_TYPE, DeviceType.ATT_FUSED.name)
            put(Db.PAIRED, if (paired) 1 else 0)
            put(Db.NAME, getStringSafely(context, R.string.track_type_att_fused, DEFAULT_ATT_FUSED_TITLE))
            put(Db.MANUFACTURER_NAME, Manufacturer.MANUFACTURER_A_TRAINING_TRACKER)
        }
        return db.insert(Db.DEVICES, null, values)
    }

    private fun applyDevicesTableAbsorption(
        db: SQLiteDatabase,
        context: Context?,
        existingAttRow: AltitudeOrFusionRow?,
        newPaired: Boolean,
        retiredIds: List<Long>
    ): Long {
        var survivingId = existingAttRow?.id ?: -1L
        withTransaction(db) {
            if (existingAttRow == null) {
                survivingId = insertAttFusedRowInTx(db, context, newPaired)
            } else if (existingAttRow.paired != newPaired) {
                val values = ContentValues().apply { put(Db.PAIRED, if (newPaired) 1 else 0) }
                db.update(Db.DEVICES, values, "${Db.C_ID} = ?", arrayOf(survivingId.toString()))
            }
            for (retiredId in retiredIds) {
                db.delete(Db.DEVICES, "${Db.C_ID} = ?", arrayOf(retiredId.toString()))
            }
        }
        return survivingId
    }

    @Suppress("TooGenericExceptionCaught")
    private fun carryOverVerticalPreferences(
        context: Context,
        wasAttFusedPaired: Boolean,
        baroPaired: Boolean,
        demPaired: Boolean
    ) {
        try {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val wasAltitudeFusionEnabled = prefs.getBoolean(AttFusedPreferences.KEY_ALTITUDE_FUSION_ENABLED, true)
            val editor = prefs.edit()
            if (wasAttFusedPaired && wasAltitudeFusionEnabled) {
                // Preserve existing horizontal & enabled vertical toggles; only turn ON absorbed standalone sources.
                editor.putBoolean(AttFusedPreferences.KEY_ALTITUDE_FUSION_ENABLED, true)
                if (baroPaired) {
                    editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_BAROMETER, true)
                }
                if (demPaired) {
                    editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_DEM, true)
                }
            } else {
                // Unconditionally overwrite vertical toggles (handles chained v16->v18 .attbackup where v17
                // pre-wrote KEY_POSITION_FUSION_ENABLED=true, and paired position-only ATT_FUSED + DEM-only).
                if (!wasAttFusedPaired) {
                    editor.putBoolean(AttFusedPreferences.KEY_POSITION_FUSION_ENABLED, false)
                }
                editor.putBoolean(AttFusedPreferences.KEY_ALTITUDE_FUSION_ENABLED, true)
                editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_BAROMETER, baroPaired)
                editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_DEM, demPaired)
                editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_GPS, false)
            }
            editor.apply()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to carry over ATT_FUSED vertical preferences in v18 migration: ${e.message}")
        }
    }

    private inline fun withTransaction(db: SQLiteDatabase, block: () -> Unit) {
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun getStringSafely(context: Context?, resId: Int, fallback: String): String = try {
        context?.getString(resId) ?: fallback
    } catch (_: Exception) {
        fallback
    }
}
