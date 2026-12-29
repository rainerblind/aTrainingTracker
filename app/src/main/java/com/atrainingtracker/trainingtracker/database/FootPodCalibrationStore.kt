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

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import com.atrainingtracker.banalservice.odometry.FootPodCalibrator
import com.atrainingtracker.database.SqliteSchemaUtils

/**
 * SQLite schema & DAO helper for `FootPodCalibrationFactors` and `FootPodCalibrationHistory` inside
 * `Equipment.db` v7 (`REQ-SEN-044.3`, `TST-SEN-044.3`, `ATT-10477`).
 *
 * Strictly internal to the persistence/repository layer (`docs/coding_standards.md` §2.5).
 */
@Suppress("TooManyFunctions")
object FootPodCalibrationStore {

    const val TABLE_FACTORS = "FootPodCalibrationFactors"
    const val TABLE_HISTORY = "FootPodCalibrationHistory"

    const val C_ID = BaseColumns._ID
    const val C_DEVICE_ID = "device_id"
    const val C_EQUIPMENT_ID = "equipment_id"
    const val C_CALIBRATION_FACTOR = "calibration_factor"
    const val C_UPDATED_AT_MS = "updated_at_ms"
    const val C_TIMESTAMP_MS = "timestamp_ms"
    const val C_SOURCE = "source"
    const val C_WORKOUT_ID = "workout_id"
    const val C_QUALIFIED_DISTANCE_M = "qualified_distance_m"

    const val INDEX_HISTORY_DEVICE_TIME = "idx_footpod_history_device_time"
    const val INDEX_HISTORY_EQUIPMENT_TIME = "idx_footpod_history_equipment_time"

    const val CREATE_FACTORS_TABLE = "CREATE TABLE IF NOT EXISTS $TABLE_FACTORS (" +
        "$C_DEVICE_ID INTEGER NOT NULL, " +
        "$C_EQUIPMENT_ID INTEGER NOT NULL, " +
        "$C_CALIBRATION_FACTOR REAL NOT NULL, " +
        "$C_UPDATED_AT_MS INTEGER NOT NULL, " +
        "$C_SOURCE TEXT NOT NULL, " +
        "PRIMARY KEY ($C_DEVICE_ID, $C_EQUIPMENT_ID))"

    const val CREATE_HISTORY_TABLE = "CREATE TABLE IF NOT EXISTS $TABLE_HISTORY (" +
        "$C_ID INTEGER PRIMARY KEY AUTOINCREMENT, " +
        "$C_DEVICE_ID INTEGER NOT NULL, " +
        "$C_EQUIPMENT_ID INTEGER, " +
        "$C_TIMESTAMP_MS INTEGER NOT NULL, " +
        "$C_CALIBRATION_FACTOR REAL NOT NULL, " +
        "$C_SOURCE TEXT NOT NULL, " +
        "$C_WORKOUT_ID INTEGER, " +
        "$C_QUALIFIED_DISTANCE_M REAL)"

    const val CREATE_INDEX_HISTORY_DEVICE_TIME =
        "CREATE INDEX IF NOT EXISTS $INDEX_HISTORY_DEVICE_TIME ON $TABLE_HISTORY ($C_DEVICE_ID, $C_TIMESTAMP_MS)"

    const val CREATE_INDEX_HISTORY_EQUIPMENT_TIME =
        "CREATE INDEX IF NOT EXISTS $INDEX_HISTORY_EQUIPMENT_TIME ON $TABLE_HISTORY ($C_EQUIPMENT_ID, $C_TIMESTAMP_MS)"

    @JvmStatic
    fun createSchema(db: SQLiteDatabase) {
        db.execSQL(CREATE_FACTORS_TABLE)
        db.execSQL(CREATE_HISTORY_TABLE)
        db.execSQL(CREATE_INDEX_HISTORY_DEVICE_TIME)
        db.execSQL(CREATE_INDEX_HISTORY_EQUIPMENT_TIME)
    }

    @JvmStatic
    fun getShoeCalibrationFactor(
        db: SQLiteDatabase,
        deviceId: Long,
        equipmentId: Long
    ): FootPodShoeCalibrationFactor? {
        if (deviceId <= 0L || equipmentId <= 0L) return null
        db.query(
            TABLE_FACTORS,
            arrayOf(C_DEVICE_ID, C_EQUIPMENT_ID, C_CALIBRATION_FACTOR, C_UPDATED_AT_MS, C_SOURCE),
            "$C_DEVICE_ID=? AND $C_EQUIPMENT_ID=?",
            arrayOf(deviceId.toString(), equipmentId.toString()),
            null,
            null,
            null
        ).use { c ->
            return if (c.moveToFirst()) readFactorRow(c) else null
        }
    }

    @JvmStatic
    fun upsertShoeCalibrationFactor(
        db: SQLiteDatabase,
        deviceId: Long,
        equipmentId: Long,
        calibrationFactor: Double,
        updatedAtMs: Long,
        source: FootPodCalibrationSource
    ) {
        if (deviceId <= 0L || equipmentId <= 0L || !calibrationFactor.isFinite()) return
        val clamped = FootPodCalibrator.clampFactor(calibrationFactor)
        val cv = ContentValues().apply {
            put(C_DEVICE_ID, deviceId)
            put(C_EQUIPMENT_ID, equipmentId)
            put(C_CALIBRATION_FACTOR, clamped)
            put(C_UPDATED_AT_MS, updatedAtMs)
            put(C_SOURCE, source.name)
        }
        db.insertWithOnConflict(TABLE_FACTORS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @JvmStatic
    fun insertHistory(
        db: SQLiteDatabase,
        deviceId: Long,
        equipmentId: Long?,
        timestampMs: Long,
        calibrationFactor: Double,
        source: FootPodCalibrationSource,
        workoutId: Long? = null,
        qualifiedDistanceMeters: Double? = null
    ): Long {
        if (deviceId <= 0L || !calibrationFactor.isFinite()) return -1L
        val clamped = FootPodCalibrator.clampFactor(calibrationFactor)
        val cv = ContentValues().apply {
            put(C_DEVICE_ID, deviceId)
            if (equipmentId != null && equipmentId > 0L) put(C_EQUIPMENT_ID, equipmentId) else putNull(C_EQUIPMENT_ID)
            put(C_TIMESTAMP_MS, timestampMs)
            put(C_CALIBRATION_FACTOR, clamped)
            put(C_SOURCE, source.name)
            if (workoutId != null && workoutId > 0L) put(C_WORKOUT_ID, workoutId) else putNull(C_WORKOUT_ID)
            if (qualifiedDistanceMeters != null && qualifiedDistanceMeters.isFinite()) {
                put(C_QUALIFIED_DISTANCE_M, qualifiedDistanceMeters)
            } else {
                putNull(C_QUALIFIED_DISTANCE_M)
            }
        }
        return db.insert(TABLE_HISTORY, null, cv)
    }

    @JvmStatic
    fun getHistoryForEquipment(db: SQLiteDatabase, equipmentId: Long): List<FootPodCalibrationRecord> {
        if (equipmentId <= 0L) return emptyList()
        return queryHistory(db, "$C_EQUIPMENT_ID=?", arrayOf(equipmentId.toString()))
    }

    @JvmStatic
    fun getHistoryForDevice(
        db: SQLiteDatabase,
        deviceId: Long,
        equipmentId: Long? = null
    ): List<FootPodCalibrationRecord> {
        if (deviceId <= 0L) return emptyList()
        return if (equipmentId != null && equipmentId > 0L) {
            queryHistory(
                db,
                "$C_DEVICE_ID=? AND $C_EQUIPMENT_ID=?",
                arrayOf(deviceId.toString(), equipmentId.toString())
            )
        } else {
            queryHistory(db, "$C_DEVICE_ID=?", arrayOf(deviceId.toString()))
        }
    }

    @JvmStatic
    fun getFallbackHistoryForDevice(db: SQLiteDatabase, deviceId: Long): List<FootPodCalibrationRecord> {
        if (deviceId <= 0L) return emptyList()
        return queryHistory(db, "$C_DEVICE_ID=? AND $C_EQUIPMENT_ID IS NULL", arrayOf(deviceId.toString()))
    }

    @JvmStatic
    fun hasPostWorkoutHistory(db: SQLiteDatabase, deviceId: Long, workoutId: Long): Boolean {
        if (deviceId <= 0L || workoutId <= 0L) return false
        db.query(
            TABLE_HISTORY,
            arrayOf(C_ID),
            "$C_DEVICE_ID=? AND $C_WORKOUT_ID=? AND $C_SOURCE=?",
            arrayOf(deviceId.toString(), workoutId.toString(), FootPodCalibrationSource.POST_WORKOUT_ERTS.name),
            null,
            null,
            null,
            "1"
        ).use { c ->
            return c.moveToFirst()
        }
    }

    @JvmStatic
    fun getLatestHistoryTimestampMs(db: SQLiteDatabase, deviceId: Long, equipmentId: Long?): Long? {
        if (deviceId <= 0L) return null
        val (where, args) = if (equipmentId != null && equipmentId > 0L) {
            "$C_DEVICE_ID=? AND $C_EQUIPMENT_ID=?" to arrayOf(deviceId.toString(), equipmentId.toString())
        } else {
            "$C_DEVICE_ID=? AND $C_EQUIPMENT_ID IS NULL" to arrayOf(deviceId.toString())
        }
        db.query(TABLE_HISTORY, arrayOf("MAX($C_TIMESTAMP_MS)"), where, args, null, null, null).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }

    @JvmStatic
    fun deleteForEquipment(db: SQLiteDatabase, equipmentId: Long) {
        if (equipmentId <= 0L) return
        val arg = arrayOf(equipmentId.toString())
        if (SqliteSchemaUtils.getTableColumnNames(db, TABLE_FACTORS).contains(C_EQUIPMENT_ID)) {
            db.delete(TABLE_FACTORS, "$C_EQUIPMENT_ID=?", arg)
        }
        if (SqliteSchemaUtils.getTableColumnNames(db, TABLE_HISTORY).contains(C_EQUIPMENT_ID)) {
            db.delete(TABLE_HISTORY, "$C_EQUIPMENT_ID=?", arg)
        }
    }

    @JvmStatic
    fun deleteForDevice(db: SQLiteDatabase, deviceId: Long) {
        if (deviceId <= 0L) return
        val arg = arrayOf(deviceId.toString())
        if (SqliteSchemaUtils.getTableColumnNames(db, TABLE_FACTORS).contains(C_DEVICE_ID)) {
            db.delete(TABLE_FACTORS, "$C_DEVICE_ID=?", arg)
        }
        if (SqliteSchemaUtils.getTableColumnNames(db, TABLE_HISTORY).contains(C_DEVICE_ID)) {
            db.delete(TABLE_HISTORY, "$C_DEVICE_ID=?", arg)
        }
    }

    /**
     * PK-conflict-safe duplicate-equipment migration inside `EquipmentReconciliationHelper` Phase 2
     * (`REQ-SEN-044.3`, `REQ-STB-048.3`).
     */
    @JvmStatic
    fun migrateForDuplicateEquipment(db: SQLiteDatabase, canonicalId: Long, duplicateId: Long) {
        if (canonicalId <= 0L || duplicateId <= 0L || canonicalId == duplicateId) return

        val historyCols = SqliteSchemaUtils.getTableColumnNames(db, TABLE_HISTORY)
        if (historyCols.contains(C_EQUIPMENT_ID)) {
            val cv = ContentValues().apply { put(C_EQUIPMENT_ID, canonicalId) }
            db.update(TABLE_HISTORY, cv, "$C_EQUIPMENT_ID=?", arrayOf(duplicateId.toString()))
        }

        val factorCols = SqliteSchemaUtils.getTableColumnNames(db, TABLE_FACTORS)
        if (!factorCols.contains(C_EQUIPMENT_ID)) return

        val canonicalByDevice = HashMap<Long, FootPodShoeCalibrationFactor>()
        db.query(
            TABLE_FACTORS,
            arrayOf(C_DEVICE_ID, C_EQUIPMENT_ID, C_CALIBRATION_FACTOR, C_UPDATED_AT_MS, C_SOURCE),
            "$C_EQUIPMENT_ID=?",
            arrayOf(canonicalId.toString()),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) {
                val row = readFactorRow(c)
                canonicalByDevice[row.deviceId] = row
            }
        }

        val dupRows = mutableListOf<FootPodShoeCalibrationFactor>()
        db.query(
            TABLE_FACTORS,
            arrayOf(C_DEVICE_ID, C_EQUIPMENT_ID, C_CALIBRATION_FACTOR, C_UPDATED_AT_MS, C_SOURCE),
            "$C_EQUIPMENT_ID=?",
            arrayOf(duplicateId.toString()),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) dupRows.add(readFactorRow(c))
        }

        for (dup in dupRows) {
            val existing = canonicalByDevice[dup.deviceId]
            if (existing == null || dup.updatedAtMs > existing.updatedAtMs) {
                upsertShoeCalibrationFactor(
                    db = db,
                    deviceId = dup.deviceId,
                    equipmentId = canonicalId,
                    calibrationFactor = dup.calibrationFactor,
                    updatedAtMs = dup.updatedAtMs,
                    source = dup.source
                )
                canonicalByDevice[dup.deviceId] = dup.copy(equipmentId = canonicalId)
            }
        }
        db.delete(TABLE_FACTORS, "$C_EQUIPMENT_ID=?", arrayOf(duplicateId.toString()))
    }

    private const val COL_HIST_ID = 0
    private const val COL_HIST_DEVICE_ID = 1
    private const val COL_HIST_EQUIPMENT_ID = 2
    private const val COL_HIST_TIMESTAMP = 3
    private const val COL_HIST_FACTOR = 4
    private const val COL_HIST_SOURCE = 5
    private const val COL_HIST_WORKOUT_ID = 6
    private const val COL_HIST_QUALIFIED_DIST = 7

    private const val COL_FAC_DEVICE_ID = 0
    private const val COL_FAC_EQUIPMENT_ID = 1
    private const val COL_FAC_FACTOR = 2
    private const val COL_FAC_UPDATED_AT = 3
    private const val COL_FAC_SOURCE = 4

    private fun queryHistory(
        db: SQLiteDatabase,
        selection: String,
        selectionArgs: Array<String>
    ): List<FootPodCalibrationRecord> {
        val list = mutableListOf<FootPodCalibrationRecord>()
        db.query(
            TABLE_HISTORY,
            arrayOf(
                C_ID,
                C_DEVICE_ID,
                C_EQUIPMENT_ID,
                C_TIMESTAMP_MS,
                C_CALIBRATION_FACTOR,
                C_SOURCE,
                C_WORKOUT_ID,
                C_QUALIFIED_DISTANCE_M
            ),
            selection,
            selectionArgs,
            null,
            null,
            "$C_TIMESTAMP_MS ASC, $C_ID ASC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    FootPodCalibrationRecord(
                        id = c.getLong(COL_HIST_ID),
                        deviceId = c.getLong(COL_HIST_DEVICE_ID),
                        equipmentId = if (c.isNull(COL_HIST_EQUIPMENT_ID)) null else c.getLong(COL_HIST_EQUIPMENT_ID),
                        timestampMs = c.getLong(COL_HIST_TIMESTAMP),
                        calibrationFactor = c.getDouble(COL_HIST_FACTOR),
                        source = FootPodCalibrationSource.fromString(c.getString(COL_HIST_SOURCE)),
                        workoutId = if (c.isNull(COL_HIST_WORKOUT_ID)) null else c.getLong(COL_HIST_WORKOUT_ID),
                        qualifiedDistanceMeters = if (c.isNull(COL_HIST_QUALIFIED_DIST)) {
                            null
                        } else {
                            c.getDouble(COL_HIST_QUALIFIED_DIST)
                        }
                    )
                )
            }
        }
        return list
    }

    private fun readFactorRow(c: Cursor): FootPodShoeCalibrationFactor = FootPodShoeCalibrationFactor(
        deviceId = c.getLong(COL_FAC_DEVICE_ID),
        equipmentId = c.getLong(COL_FAC_EQUIPMENT_ID),
        calibrationFactor = c.getDouble(COL_FAC_FACTOR),
        updatedAtMs = c.getLong(COL_FAC_UPDATED_AT),
        source = FootPodCalibrationSource.fromString(c.getString(COL_FAC_SOURCE))
    )
}
