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

package com.atrainingtracker.banalservice.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.database.SqliteSchemaUtils

/**
 * Helper for `Devices.db` v20 -> v21 migration (`polarPpiEnabled int DEFAULT 0` with one-time
 * Verity Sense backfill to `1`), fresh BLE insert defaults, read/write accessors, and Polar
 * bridge eligibility evaluation (`REQ-SET-155.1`, `REQ-SET-155.2`, `ATT-10903`).
 */
object DevicesDatabaseMigrationV21Helper {
    private const val COL_BT_ADDRESS = 3

    /** Idempotently adds `polarPpiEnabled int DEFAULT 0` and backfills existing Verity Sense rows to `1` once. */
    @JvmStatic
    fun migrateAddPolarPpiEnabled(db: SQLiteDatabase, context: Context?) {
        val columnExisted = hasColumn(db, DevicesDbHelper.DEVICES, DevicesDbHelper.POLAR_PPI_ENABLED)
        SqliteSchemaUtils.addColumnIfNotExists(
            db, DevicesDbHelper.DEVICES, DevicesDbHelper.POLAR_PPI_ENABLED, "int DEFAULT 0"
        )
        if (columnExisted) return

        val verityIds = mutableListOf<Long>()
        val cols = arrayOf(
            DevicesDbHelper.C_ID, DevicesDbHelper.NAME, DevicesDbHelper.MANUFACTURER_NAME, DevicesDbHelper.BT_ADDRESS
        )
        db.query(
            DevicesDbHelper.DEVICES, cols, "${DevicesDbHelper.PROTOCOL}=? AND ${DevicesDbHelper.DEVICE_TYPE}=?",
            arrayOf(Protocol.BLUETOOTH_LE.name, DeviceType.HRM.name), null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val name = BleDisStringSanitizer.sanitize(cursor.getString(1)).orEmpty()
                val manufacturer = BleDisStringSanitizer.sanitize(cursor.getString(2)).orEmpty()
                val mac = cursor.getString(COL_BT_ADDRESS)
                if (isPolarVeritySenseSafely(context, name, manufacturer, mac)) verityIds.add(id)
            }
        }
        if (verityIds.isEmpty()) return
        val values = ContentValues().apply { put(DevicesDbHelper.POLAR_PPI_ENABLED, 1) }
        for (id in verityIds) {
            db.update(DevicesDbHelper.DEVICES, values, "${DevicesDbHelper.C_ID}=?", arrayOf(id.toString()))
        }
    }

    /** Sets default `polarPpiEnabled` on newly inserted BLE devices (`1` for Verity Sense HRM, `0` otherwise). */
    @JvmStatic
    fun applyDefaultPolarPpiOnInsert(
        context: Context?,
        values: ContentValues,
        deviceType: DeviceType?,
        btAddress: String?,
        name: String?,
        manufacturer: String?
    ) {
        val enabled = deviceType == DeviceType.HRM && isPolarVeritySenseSafely(
            context,
            BleDisStringSanitizer.sanitize(name).orEmpty(),
            BleDisStringSanitizer.sanitize(manufacturer).orEmpty(),
            btAddress
        )
        values.put(DevicesDbHelper.POLAR_PPI_ENABLED, if (enabled) 1 else 0)
    }

    /** Reads `polarPpiEnabled` for [deviceId] directly from [db], defaulting to `false`. */
    @JvmStatic
    fun isPolarPpiEnabled(db: SQLiteDatabase, deviceId: Long): Boolean {
        if (deviceId <= 0L) return false
        var enabled = false
        db.query(
            DevicesDbHelper.DEVICES, arrayOf(DevicesDbHelper.POLAR_PPI_ENABLED),
            "${DevicesDbHelper.C_ID}=?", arrayOf(deviceId.toString()), null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) enabled = cursor.getInt(0) == 1
        }
        return enabled
    }

    /** Reads `polarPpiEnabled` for [deviceId] via [devicesDatabaseManager]. */
    @JvmStatic
    fun isPolarPpiEnabled(devicesDatabaseManager: DevicesDatabaseManager, deviceId: Long): Boolean =
        isPolarPpiEnabled(devicesDatabaseManager.database, deviceId)

    /** Persists `polarPpiEnabled` for [deviceId] directly into [db]. */
    @JvmStatic
    fun setPolarPpiEnabled(db: SQLiteDatabase, deviceId: Long, enabled: Boolean): Boolean {
        if (deviceId <= 0L) return false
        val values = ContentValues().apply { put(DevicesDbHelper.POLAR_PPI_ENABLED, if (enabled) 1 else 0) }
        return db.update(DevicesDbHelper.DEVICES, values, "${DevicesDbHelper.C_ID}=?", arrayOf(deviceId.toString())) > 0
    }

    /** Persists `polarPpiEnabled` for [deviceId] via [devicesDatabaseManager]. */
    @JvmStatic
    fun setPolarPpiEnabled(devicesDatabaseManager: DevicesDatabaseManager, deviceId: Long, enabled: Boolean): Boolean =
        setPolarPpiEnabled(devicesDatabaseManager.database, deviceId, enabled)

    /** Evaluates Android 13+ `PolarOnlineStreamingBridge` eligibility (`REQ-SET-155.2`). */
    @JvmStatic
    fun isPolarBridgeEligible(
        context: Context?,
        devicesDatabaseManager: DevicesDatabaseManager,
        deviceId: Long,
        btAddress: String?
    ): Boolean {
        val liveImu = devicesDatabaseManager.isPolarLiveImuEnabled(deviceId)
        val ppi = isPolarPpiEnabled(devicesDatabaseManager, deviceId)
        if (!liveImu && !ppi) return false
        val name = devicesDatabaseManager.getDeviceName(deviceId).orEmpty()
        val manufacturer = devicesDatabaseManager.getManufacturerName(deviceId).orEmpty()
        val imuEligible = liveImu && isPolarOfflineCapableSafely(context, name, manufacturer, btAddress)
        return imuEligible || (ppi && isPolarVeritySenseSafely(context, name, manufacturer, btAddress))
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            while (cursor.moveToNext()) if (column.equals(cursor.getString(1), ignoreCase = true)) return true
        }
        return false
    }

    private fun isPolarVeritySenseSafely(context: Context?, name: String, mfr: String, btAddress: String?): Boolean =
        runCatching { PolarOfflineGattCoordinator.isPolarVeritySenseDevice(context, name, mfr, btAddress) }
            .getOrElse {
                runCatching { PolarOfflineGattCoordinator.isPolarVeritySenseDevice(null, name, mfr, btAddress) }
                    .getOrDefault(false)
            }

    private fun isPolarOfflineCapableSafely(context: Context?, name: String, mfr: String, btAddress: String?): Boolean =
        runCatching { PolarOfflineGattCoordinator.isPolarOfflineCapableDevice(context, name, mfr, btAddress) }
            .getOrElse {
                runCatching { PolarOfflineGattCoordinator.isPolarOfflineCapableDevice(null, name, mfr, btAddress) }
                    .getOrDefault(false)
            }
}
