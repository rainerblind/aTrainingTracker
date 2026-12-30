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

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.database.SqliteConnectionConfig

/**
 * Dependency-inversion port used by `ErtsFootPodOdometryHelper`, `FootPodPostWorkoutCalibrator`,
 * and `WheelCircumferencePostWorkoutCalibrator` to access equipment/calibration persistence without
 * importing `repositories.*` (`REQ-DAT-055.1`, `ATT-10139`).
 */
interface PostWorkoutEquipmentPort {
    fun isRunShoeEquipment(equipmentId: Long): Boolean
    fun isBikeEquipment(equipmentId: Long): Boolean
    fun resolveUniqueActiveRunShoeForDevice(deviceId: Long): ActiveRunShoe?
    fun resolveUniqueActiveBikeIdForDevice(deviceId: Long): Long?
    fun getFootPodCalibrationHistoryForDevice(
        deviceId: Long,
        equipmentId: Long? = null
    ): List<FootPodCalibrationRecord>
    fun getFootPodShoeCalibrationFactor(deviceId: Long, equipmentId: Long): FootPodShoeCalibrationFactor?
    fun hasPostWorkoutFootPodCalibration(deviceId: Long, workoutId: Long): Boolean

    @Suppress("LongParameterList")
    fun recordFootPodCalibration(
        deviceId: Long,
        equipmentId: Long?,
        calibrationFactor: Double,
        timestampMs: Long,
        source: FootPodCalibrationSource,
        workoutId: Long? = null,
        qualifiedDistanceMeters: Double? = null,
        updateActiveFactor: Boolean = true
    ): Long

    fun getWheelPosition(equipmentId: Long, sensorId: Long): WheelPosition?
    fun getCircumferenceHistory(equipmentId: Long): List<WheelCircumferenceRecord>
    fun addCircumferenceHistory(
        equipmentId: Long,
        timestampMs: Long,
        wheelPosition: WheelPosition,
        circumferenceMm: Int,
        source: String? = null
    ): Long
}

/**
 * Default SQLite-backed [PostWorkoutEquipmentPort] delegating directly to [EquipmentDbHelper] and
 * [FootPodCalibrationStore].
 */
internal class DirectSqliteEquipmentPort(context: Context) : PostWorkoutEquipmentPort {
    private val appContext = SqliteConnectionConfig.normalizeApplicationContext(context) ?: context
    private val dbHelper get() = EquipmentDbHelper.getInstance(appContext)

    override fun isRunShoeEquipment(equipmentId: Long): Boolean =
        equipmentId > 0L && dbHelper.getEquipmentItems(BSportType.RUN).any { it.id == equipmentId }

    override fun isBikeEquipment(equipmentId: Long): Boolean =
        equipmentId > 0L && dbHelper.getEquipmentItems(BSportType.BIKE).any { it.id == equipmentId }

    override fun resolveUniqueActiveRunShoeForDevice(deviceId: Long): ActiveRunShoe? {
        val linkedIds = if (deviceId > 0L) {
            dbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId).toSet()
        } else {
            emptySet()
        }
        val unique = if (linkedIds.isEmpty()) {
            null
        } else {
            dbHelper.getEquipmentItems(BSportType.RUN)
                .filter { !it.isRetired && it.id in linkedIds }
                .singleOrNull()
        }
        return unique?.let { ActiveRunShoe(id = it.id, name = it.name) }
    }

    override fun resolveUniqueActiveBikeIdForDevice(deviceId: Long): Long? {
        val linkedIds = if (deviceId > 0L) {
            dbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId).toSet()
        } else {
            emptySet()
        }
        return if (linkedIds.isEmpty()) {
            null
        } else {
            dbHelper.getEquipmentItems(BSportType.BIKE)
                .filter { !it.isRetired && it.id in linkedIds }
                .singleOrNull()?.id
        }
    }

    override fun getFootPodCalibrationHistoryForDevice(
        deviceId: Long,
        equipmentId: Long?
    ): List<FootPodCalibrationRecord> =
        FootPodCalibrationStore.getHistoryForDevice(dbHelper.readableDatabase, deviceId, equipmentId)

    override fun getFootPodShoeCalibrationFactor(deviceId: Long, equipmentId: Long): FootPodShoeCalibrationFactor? =
        FootPodCalibrationStore.getShoeCalibrationFactor(dbHelper.readableDatabase, deviceId, equipmentId)

    override fun hasPostWorkoutFootPodCalibration(deviceId: Long, workoutId: Long): Boolean =
        FootPodCalibrationStore.hasPostWorkoutHistory(dbHelper.readableDatabase, deviceId, workoutId)

    @Suppress("LongParameterList")
    override fun recordFootPodCalibration(
        deviceId: Long,
        equipmentId: Long?,
        calibrationFactor: Double,
        timestampMs: Long,
        source: FootPodCalibrationSource,
        workoutId: Long?,
        qualifiedDistanceMeters: Double?,
        updateActiveFactor: Boolean
    ): Long {
        if (deviceId <= 0L || !calibrationFactor.isFinite()) return -1L
        val db = dbHelper.writableDatabase
        var rowId = -1L
        db.beginTransaction()
        try {
            if (updateActiveFactor && equipmentId != null && equipmentId > 0L) {
                FootPodCalibrationStore.upsertShoeCalibrationFactor(
                    db, deviceId, equipmentId, calibrationFactor, timestampMs, source
                )
            }
            rowId = FootPodCalibrationStore.insertHistory(
                db, deviceId, equipmentId, timestampMs, calibrationFactor, source, workoutId, qualifiedDistanceMeters
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (rowId > 0L) EquipmentMutationNotifier.notifyFootPodCalibrationHistoryChanged(equipmentId)
        return rowId
    }

    override fun getWheelPosition(equipmentId: Long, sensorId: Long): WheelPosition? =
        dbHelper.getWheelPosition(equipmentId, sensorId)

    override fun getCircumferenceHistory(equipmentId: Long): List<WheelCircumferenceRecord> =
        dbHelper.getCircumferenceHistory(equipmentId)

    override fun addCircumferenceHistory(
        equipmentId: Long,
        timestampMs: Long,
        wheelPosition: WheelPosition,
        circumferenceMm: Int,
        source: String?
    ): Long {
        val rowId = dbHelper.addCircumferenceHistory(equipmentId, timestampMs, wheelPosition, circumferenceMm, source)
        if (rowId > 0L) EquipmentMutationNotifier.notifyCircumferenceHistoryChanged(equipmentId)
        return rowId
    }
}

/**
 * Registry bridging `repositories/` session coordinators and `EquipmentRepository` into
 * `database/` post-workout calibrators without upward imports (`REQ-DAT-055.1`, `ATT-10139`).
 */
object PostWorkoutCalibrationPorts {

    @Volatile
    private var equipmentPortProvider: ((Context) -> PostWorkoutEquipmentPort)? = null

    @Volatile
    private var footPodInitialLiveFactorProvider: ((workoutId: Long, deviceId: Long) -> Double?)? = null

    @Volatile
    private var itpmsBaselineLearnedObserver: ((deviceId: Long, estimatedMeters: Double) -> Unit)? = null

    fun registerEquipmentPortProvider(provider: (Context) -> PostWorkoutEquipmentPort) {
        equipmentPortProvider = provider
    }

    fun registerFootPodInitialLiveFactorProvider(provider: (workoutId: Long, deviceId: Long) -> Double?) {
        footPodInitialLiveFactorProvider = provider
    }

    fun registerItpmsBaselineLearnedObserver(observer: (deviceId: Long, estimatedMeters: Double) -> Unit) {
        itpmsBaselineLearnedObserver = observer
    }

    fun resolveEquipmentPort(context: Context): PostWorkoutEquipmentPort =
        equipmentPortProvider?.invoke(context) ?: DirectSqliteEquipmentPort(context)

    fun getFootPodWorkoutInitialLiveFactor(workoutId: Long, deviceId: Long): Double? =
        footPodInitialLiveFactorProvider?.invoke(workoutId, deviceId)

    fun notifyItpmsBaselineLearned(deviceId: Long, estimatedMeters: Double) {
        itpmsBaselineLearnedObserver?.invoke(deviceId, estimatedMeters)
    }

    @androidx.annotation.VisibleForTesting
    fun clearForTesting() {
        equipmentPortProvider = null
        footPodInitialLiveFactorProvider = null
        itpmsBaselineLearnedObserver = null
    }
}
