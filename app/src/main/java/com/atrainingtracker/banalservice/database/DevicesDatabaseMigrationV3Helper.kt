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
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.banalservice.helpers.BatteryStatusHelper
import com.dsi.ant.plugins.antplus.pcc.defines.BatteryStatus

/**
 * Clean `v3 -> v18` upgrade helper for `Devices.db` (`REQ-SET-147.4`, `ATT-10115`, `Rule 64`).
 */
internal object DevicesDatabaseMigrationV3Helper {
    private const val TAG = "DevicesDbMigrationV3"
    private const val DEVICES_V3 = "Devices"
    private const val ANT_DEVICE_TYPE_BYTE = "deviceType"
    private const val MANUFACTURER_ID = "manufacturerID"
    private const val LAST_BATTERY_STATUS = "lastBatteryStatus"

    private data class V3Columns(
        val name: Int, val antNum: Int, val paired: Int, val calib: Int,
        val lastActive: Int, val mfr: Int, val batt: Int, val type: Int
    )

    @JvmStatic
    fun migrateFromV3(db: SQLiteDatabase, createCurrentSchema: Runnable) {
        Log.i(TAG, "migrateFromV3: creating current v18 schema and migrating legacy Devices rows")
        createCurrentSchema.run()
        if (tableExists(db, DEVICES_V3)) {
            copyLegacyV3Rows(db)
            db.execSQL("DROP TABLE IF EXISTS $DEVICES_V3")
        }
        BleDisStringSanitizer.sanitizeExistingDevicesTable(db)
    }

    private fun copyLegacyV3Rows(db: SQLiteDatabase) {
        db.query(DEVICES_V3, null, null, null, null, null, null).use { c ->
            val cols = V3Columns(
                name = c.getColumnIndex(DevicesDbHelper.NAME),
                antNum = c.getColumnIndex(DevicesDbHelper.ANT_DEVICE_NUMBER),
                paired = c.getColumnIndex(DevicesDbHelper.PAIRED),
                calib = c.getColumnIndex(DevicesDbHelper.CALIBRATION_FACTOR),
                lastActive = c.getColumnIndex(DevicesDbHelper.LAST_ACTIVE),
                mfr = c.getColumnIndex(MANUFACTURER_ID),
                batt = c.getColumnIndex(LAST_BATTERY_STATUS),
                type = c.getColumnIndex(ANT_DEVICE_TYPE_BYTE)
            )
            val values = ContentValues()
            while (c.moveToNext()) {
                populateRowValues(c, cols, values)?.let { db.insert(DevicesDbHelper.DEVICES, null, it) }
            }
        }
    }

    private fun populateRowValues(cursor: Cursor, cols: V3Columns, values: ContentValues): ContentValues? {
        val typeByte = cursor.optionalInt(cols.type)?.toByte() ?: 0
        val deviceType = mapAntDeviceTypeByte(typeByte) ?: run {
            Log.w(TAG, "migrateFromV3: skipping unknown ANT deviceType byte=$typeByte")
            return null
        }
        values.clear()
        val rawName = if (cols.name >= 0) cursor.getString(cols.name) else null
        values.put(DevicesDbHelper.NAME, BleDisStringSanitizer.sanitize(rawName))
        values.put(DevicesDbHelper.PROTOCOL, Protocol.ANT_PLUS.name)
        cursor.optionalInt(cols.antNum)?.let { values.put(DevicesDbHelper.ANT_DEVICE_NUMBER, it) }
        cursor.optionalInt(cols.paired)?.let { values.put(DevicesDbHelper.PAIRED, it) }
        if (cols.calib >= 0 && !cursor.isNull(cols.calib)) {
            values.put(DevicesDbHelper.CALIBRATION_FACTOR, cursor.getDouble(cols.calib))
        }
        if (cols.lastActive >= 0 && !cursor.isNull(cols.lastActive)) {
            values.put(DevicesDbHelper.LAST_ACTIVE, cursor.getString(cols.lastActive))
        }
        val mfrName = BleDisStringSanitizer.sanitize(Manufacturer.getName(cursor.optionalInt(cols.mfr) ?: 0))
        values.put(DevicesDbHelper.MANUFACTURER_NAME, mfrName)
        val batteryStatus = BatteryStatus.getValueFromInt(cursor.optionalInt(cols.batt) ?: -1)
        values.put(DevicesDbHelper.LAST_BATTERY_PERCENTAGE, BatteryStatusHelper.getBatterPercentage(batteryStatus))
        values.put(DevicesDbHelper.DEVICE_TYPE, deviceType.name)
        return values
    }

    private fun Cursor.optionalInt(colIndex: Int): Int? =
        if (colIndex >= 0 && !isNull(colIndex)) getInt(colIndex) else null

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(tableName))
            .use { it.moveToFirst() }

    private fun mapAntDeviceTypeByte(antDeviceTypeByte: Byte): DeviceType? = when (antDeviceTypeByte) {
        0x7A.toByte() -> DeviceType.BIKE_CADENCE
        0x0B.toByte() -> DeviceType.BIKE_POWER
        0x79.toByte() -> DeviceType.BIKE_SPEED_AND_CADENCE
        0x7B.toByte() -> DeviceType.BIKE_SPEED
        0x19.toByte() -> DeviceType.ENVIRONMENT
        0x78.toByte() -> DeviceType.HRM
        0x7C.toByte() -> DeviceType.RUN_SPEED
        else -> null
    }
}
