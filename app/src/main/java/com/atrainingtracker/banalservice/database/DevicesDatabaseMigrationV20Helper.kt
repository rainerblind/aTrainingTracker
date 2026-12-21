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
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.database.SqliteSchemaUtils
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Helper for `Devices.db` v19 -> v20 migration (`crankLengthMm real DEFAULT NULL`) and
 * read/write accessors keeping `DevicesDatabaseManager.java` within its monolith ceiling (`REQ-CON-083.3`).
 */
object DevicesDatabaseMigrationV20Helper {

    /** Minimum valid cycling crank length in millimeters (`110.0 mm`). */
    const val MIN_CRANK_LENGTH_MM: Double = 110.0

    /** Maximum valid ANT+ Bike Power crank length (`110.0 + 0.5 * 0xFD = 236.5 mm`; `0xFE` invalid, `0xFF` default). */
    const val ANT_MAX_CRANK_LENGTH_MM: Double = 236.5

    /** Maximum valid BLE CPS v1.1 crank length (`237.5 mm`, `0.5 mm` upper bound). */
    const val BLE_MAX_CRANK_LENGTH_MM: Double = 237.5

    /** Maximum valid persisted cycling crank length in millimeters (`237.5 mm`). */
    const val MAX_CRANK_LENGTH_MM: Double = BLE_MAX_CRANK_LENGTH_MM

    /** Required quantization step in millimeters (`0.5 mm` per ANT+ & BLE CPS v1.1). */
    const val CRANK_LENGTH_STEP_MM: Double = 0.5

    private const val HALF_MM_QUANTIZATION_EPSILON: Double = 1e-6

    /**
     * Returns the protocol-specific maximum crank length in mm (`236.5` for ANT+, `237.5` for BLE).
     */
    @JvmStatic
    fun maxCrankLengthMmFor(protocol: Protocol): Double =
        if (protocol == Protocol.ANT_PLUS) ANT_MAX_CRANK_LENGTH_MM else BLE_MAX_CRANK_LENGTH_MM

    /**
     * Returns true iff [crankLengthMm] is finite, within [MIN_CRANK_LENGTH_MM]..[maxMm],
     * and aligned to `0.5 mm` resolution.
     */
    @JvmOverloads
    @JvmStatic
    fun isValidCrankLengthMm(crankLengthMm: Double, maxMm: Double = MAX_CRANK_LENGTH_MM): Boolean {
        val inBounds = crankLengthMm.isFinite() &&
            crankLengthMm in MIN_CRANK_LENGTH_MM..maxMm
        val halfMmUnits = crankLengthMm * 2.0
        return inBounds && abs(halfMmUnits - halfMmUnits.roundToInt()) <= HALF_MM_QUANTIZATION_EPSILON
    }

    /**
     * Returns true iff [crankLengthMm] is valid for ANT+ Bike Power (`110.0..236.5 mm`, `0.5 mm` steps).
     */
    @JvmStatic
    fun isValidAntCrankLengthMm(crankLengthMm: Double): Boolean =
        isValidCrankLengthMm(crankLengthMm, ANT_MAX_CRANK_LENGTH_MM)

    /**
     * Rounds a valid crank length cleanly to exact `0.5 mm` representation (e.g. `172.5`).
     */
    @JvmStatic
    fun normalizeCrankLengthMm(crankLengthMm: Double): Double =
        (crankLengthMm * 2.0).roundToInt() / 2.0

    /**
     * Idempotently adds the nullable `crankLengthMm` column to `Devices4` during v19 -> v20 upgrade.
     */
    @JvmStatic
    fun addCrankLengthMmColumn(db: SQLiteDatabase) {
        SqliteSchemaUtils.addColumnIfNotExists(
            db,
            DevicesDbHelper.DEVICES,
            DevicesDbHelper.CRANK_LENGTH_MM,
            "real DEFAULT NULL"
        )
    }

    /**
     * Reads the persisted crank length (in mm) for [deviceId], or `null` when unset/invalid.
     */
    @JvmStatic
    fun getCrankLengthMm(db: SQLiteDatabase, deviceId: Long): Double? {
        if (deviceId <= 0L) return null
        var result: Double? = null
        db.query(
            DevicesDbHelper.DEVICES,
            arrayOf(DevicesDbHelper.CRANK_LENGTH_MM),
            "${DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                val value = cursor.getDouble(0)
                if (isValidCrankLengthMm(value)) {
                    result = normalizeCrankLengthMm(value)
                }
            }
        }
        return result
    }

    /**
     * Reads the persisted crank length (in mm) via [devicesDatabaseManager], or `null` when unset.
     */
    @JvmStatic
    fun getCrankLengthMm(devicesDatabaseManager: DevicesDatabaseManager, deviceId: Long): Double? =
        getCrankLengthMm(devicesDatabaseManager.database, deviceId)

    /**
     * Persists a validated `0.5 mm`-step [crankLengthMm] (or `null` to clear) for [deviceId].
     * Returns `true` if updated, or `false` when [deviceId] is invalid or [crankLengthMm] is out of bounds.
     */
    @JvmStatic
    fun setCrankLengthMm(db: SQLiteDatabase, deviceId: Long, crankLengthMm: Double?): Boolean {
        if (deviceId <= 0L || (crankLengthMm != null && !isValidCrankLengthMm(crankLengthMm))) {
            return false
        }
        val values = ContentValues()
        if (crankLengthMm == null) {
            values.putNull(DevicesDbHelper.CRANK_LENGTH_MM)
        } else {
            values.put(DevicesDbHelper.CRANK_LENGTH_MM, normalizeCrankLengthMm(crankLengthMm))
        }
        val rows = db.update(
            DevicesDbHelper.DEVICES,
            values,
            "${DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString())
        )
        return rows > 0
    }

    /**
     * Persists a validated `0.5 mm`-step [crankLengthMm] (or `null` to clear) via [devicesDatabaseManager].
     */
    @JvmStatic
    fun setCrankLengthMm(
        devicesDatabaseManager: DevicesDatabaseManager,
        deviceId: Long,
        crankLengthMm: Double?
    ): Boolean = setCrankLengthMm(devicesDatabaseManager.database, deviceId, crankLengthMm)
}
