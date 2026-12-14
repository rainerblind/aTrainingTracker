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
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.database.SqliteSchemaUtils

/**
 * Helper for `Devices.db` v18 -> v19 migration (`footPodAutoCalibrate int DEFAULT 1`) and
 * read/write accessors keeping `DevicesDatabaseManager.java` within its monolith ceiling (`REQ-SEN-044.3`).
 */
object DevicesDatabaseMigrationV19Helper {

    @JvmStatic
    fun addFootPodAutoCalibrateColumn(db: SQLiteDatabase) {
        SqliteSchemaUtils.addColumnIfNotExists(
            db,
            DevicesDbHelper.DEVICES,
            DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE,
            "int DEFAULT 1"
        )
    }

    @JvmStatic
    fun isFootPodAutoCalibrateEnabled(db: SQLiteDatabase, deviceId: Long): Boolean {
        if (deviceId <= 0L) return true
        var enabled = true
        db.query(
            DevicesDbHelper.DEVICES,
            arrayOf(DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE),
            "${DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                enabled = cursor.getInt(0) == 1
            }
        }
        return enabled
    }

    @JvmStatic
    fun setFootPodAutoCalibrateEnabled(db: SQLiteDatabase, deviceId: Long, enabled: Boolean) {
        if (deviceId <= 0L) return
        val values = ContentValues().apply {
            put(DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE, if (enabled) 1 else 0)
        }
        db.update(
            DevicesDbHelper.DEVICES,
            values,
            "${DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString())
        )
    }

    @JvmStatic
    fun setCalibrationFactor(db: SQLiteDatabase, deviceId: Long, factor: Double) {
        if (deviceId <= 0L || !factor.isFinite() || factor <= 0.0) return
        val values = ContentValues().apply {
            put(DevicesDbHelper.CALIBRATION_FACTOR, factor)
        }
        db.update(
            DevicesDbHelper.DEVICES,
            values,
            "${DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString())
        )
    }
}
