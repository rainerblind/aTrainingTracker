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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.tpms.ItpmsCalibrationCarryOverStore
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ActiveRunShoe
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationRecord
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationSource
import com.atrainingtracker.trainingtracker.database.FootPodCalibrationStore
import com.atrainingtracker.trainingtracker.database.FootPodShoeCalibrationFactor
import com.atrainingtracker.trainingtracker.database.PostWorkoutEquipmentPort
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.database.WheelCircumferenceRecord
import com.atrainingtracker.trainingtracker.database.WheelPosition
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Domain alias for persisted equipment rows so UI ViewModels reference `repositories.EquipmentItem`
 * rather than `EquipmentDbHelper.EquipmentData` directly (`REQ-DAT-055.3`).
 */
typealias EquipmentItem = EquipmentDbHelper.EquipmentData

@Suppress("TooManyFunctions")
open class EquipmentRepository internal constructor(
    private val context: Context,
    private val dbHelper: EquipmentDbHelper? = null,
    private val linkManager: SportTypeEquipmentLinkManager? = null
) : PostWorkoutEquipmentPort {

    private val wheelLinkLock = Any()

    private val equipmentDbHelper get() = dbHelper ?: EquipmentDbHelper.getInstance(context)
    private val linksHelper get() = linkManager ?: SportTypeEquipmentLinkManager.getInstance(context)

    open val equipmentList: List<EquipmentDbHelper.EquipmentData>
        get() = equipmentDbHelper.getEquipmentItems()

    open val equipmentItems: List<EquipmentDbHelper.EquipmentData>
        get() = equipmentList

    open fun getEquipmentItems(sportType: BSportType): List<EquipmentDbHelper.EquipmentData> =
        equipmentDbHelper.getEquipmentItems(sportType)

    /** Looks up an existing equipment ID by exact name, returning `-1L` when absent (`REQ-ARC-013.2`). */
    open fun findEquipmentIdByName(name: String): Long =
        equipmentDbHelper.getEquipmentId(name)

    /**
     * Resolves an imported gear item by trimmed [name], creating a local record with `stravaId = null`
     * (preventing plaintext StravaId pollution per `REQ-SET-098.3`) when missing (`REQ-ARC-013.2`).
     */
    open fun ensureImportedGear(name: String, sportType: BSportType): Long {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> -1L
            else -> {
                val existingId = equipmentDbHelper.getEquipmentId(trimmed)
                if (existingId > 0L) {
                    existingId
                } else {
                    val frameType = if (sportType == BSportType.BIKE) EquipmentDbHelper.ROAD else 0
                    equipmentDbHelper.addOrUpdateStravaGear(null, trimmed, frameType, sportType.name, false)
                }
            }
        }
    }

    open fun getDeviceIdsForEquipment(equipmentId: Long): List<Long> =
        equipmentDbHelper.getDeviceIdsForEquipment(equipmentId)

    open fun getSportTypeIdsForEquipment(equipmentId: Long): List<Long> =
        linksHelper.getSportTypeIdsForEquipment(equipmentId)

    open fun setDeviceLink(equipmentId: Long, sensorId: Long, isLinked: Boolean) =
        equipmentDbHelper.setDeviceLink(equipmentId, sensorId, isLinked)

    open fun setDeviceLink(equipmentId: Long, sensorId: Long, isLinked: Boolean, wheelPosition: WheelPosition) =
        equipmentDbHelper.setDeviceLink(equipmentId, sensorId, isLinked, wheelPosition)

    open fun updateDeviceLinkWheelPosition(equipmentId: Long, sensorId: Long, wheelPosition: WheelPosition) =
        equipmentDbHelper.updateDeviceLinkWheelPosition(equipmentId, sensorId, wheelPosition)

    override fun getWheelPosition(equipmentId: Long, sensorId: Long): WheelPosition? =
        equipmentDbHelper.getWheelPosition(equipmentId, sensorId)

    open fun getDeviceWheelPositionsForEquipment(equipmentId: Long): Map<Long, WheelPosition> =
        equipmentDbHelper.getDeviceWheelPositionsForEquipment(equipmentId)

    open fun getWheelPositionForDevice(equipmentId: Long, sensorId: Long): WheelPosition =
        equipmentDbHelper.getWheelPositionForDevice(equipmentId, sensorId)

    open fun getWheelPositionForDevice(sensorId: Long): WheelPosition =
        equipmentDbHelper.getWheelPositionForDevice(sensorId)

    override fun addCircumferenceHistory(
        equipmentId: Long,
        timestampMs: Long,
        wheelPosition: WheelPosition,
        circumferenceMm: Int,
        source: String?
    ): Long {
        val rowId = equipmentDbHelper.addCircumferenceHistory(
            equipmentId, timestampMs, wheelPosition, circumferenceMm, source
        )
        if (rowId > 0L) {
            notifyCircumferenceHistoryChanged(equipmentId)
        }
        return rowId
    }

    override fun getCircumferenceHistory(equipmentId: Long): List<WheelCircumferenceRecord> =
        equipmentDbHelper.getCircumferenceHistory(equipmentId)

    open fun clearCircumferenceHistory(equipmentId: Long): Int {
        val deleted = equipmentDbHelper.clearCircumferenceHistory(equipmentId)
        if (deleted > 0) {
            notifyCircumferenceHistoryChanged(equipmentId)
        }
        return deleted
    }

    /** Resolves unique active `RUN` shoe linked to [deviceId], or `null` (`REQ-SEN-044.3`). */
    override fun resolveUniqueActiveRunShoeForDevice(deviceId: Long): ActiveRunShoe? {
        val linkedIds = if (deviceId > 0L) {
            equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId).toSet()
        } else {
            emptySet()
        }
        val unique = if (linkedIds.isEmpty()) {
            null
        } else {
            equipmentDbHelper.getEquipmentItems(BSportType.RUN)
                .filter { !it.isRetired && it.id in linkedIds }
                .singleOrNull()
        }
        return unique?.let { ActiveRunShoe(id = it.id, name = it.name) }
    }

    override fun getFootPodShoeCalibrationFactor(deviceId: Long, equipmentId: Long): FootPodShoeCalibrationFactor? =
        FootPodCalibrationStore.getShoeCalibrationFactor(equipmentDbHelper.readableDatabase, deviceId, equipmentId)

    override fun recordFootPodCalibration(
        deviceId: Long, equipmentId: Long?, calibrationFactor: Double, timestampMs: Long,
        source: FootPodCalibrationSource, workoutId: Long?,
        qualifiedDistanceMeters: Double?, updateActiveFactor: Boolean
    ): Long {
        if (deviceId <= 0L || !calibrationFactor.isFinite()) return -1L
        val db = equipmentDbHelper.writableDatabase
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
        if (rowId > 0L) notifyFootPodCalibrationHistoryChanged(equipmentId)
        return rowId
    }

    open fun getFootPodCalibrationHistoryForEquipment(equipmentId: Long): List<FootPodCalibrationRecord> =
        FootPodCalibrationStore.getHistoryForEquipment(equipmentDbHelper.readableDatabase, equipmentId)
    override fun getFootPodCalibrationHistoryForDevice(
        deviceId: Long, equipmentId: Long?
    ): List<FootPodCalibrationRecord> =
        FootPodCalibrationStore.getHistoryForDevice(equipmentDbHelper.readableDatabase, deviceId, equipmentId)
    open fun getFootPodFallbackHistoryForDevice(deviceId: Long): List<FootPodCalibrationRecord> =
        FootPodCalibrationStore.getFallbackHistoryForDevice(equipmentDbHelper.readableDatabase, deviceId)
    override fun hasPostWorkoutFootPodCalibration(deviceId: Long, workoutId: Long): Boolean =
        FootPodCalibrationStore.hasPostWorkoutHistory(equipmentDbHelper.readableDatabase, deviceId, workoutId)
    open fun getLatestFootPodHistoryTimestampMs(deviceId: Long, equipmentId: Long?): Long? =
        FootPodCalibrationStore.getLatestHistoryTimestampMs(equipmentDbHelper.readableDatabase, deviceId, equipmentId)
    override fun isRunShoeEquipment(equipmentId: Long): Boolean =
        equipmentId > 0L && equipmentDbHelper.getEquipmentItems(BSportType.RUN).any { it.id == equipmentId }

    /** Returns true if [equipmentId] identifies a cycling bike equipment row (`REQ-SEN-049.2`). */
    override fun isBikeEquipment(equipmentId: Long): Boolean =
        equipmentId > 0L && equipmentDbHelper.getEquipmentItems(BSportType.BIKE).any { it.id == equipmentId }

    /** Resolves unique active (non-retired) `BIKE` linked to [deviceId], or `null` (`REQ-SEN-049.2`). */
    override fun resolveUniqueActiveBikeIdForDevice(deviceId: Long): Long? {
        val linkedIds = if (deviceId > 0L) {
            equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId).toSet()
        } else {
            emptySet()
        }
        return if (linkedIds.isEmpty()) {
            null
        } else {
            equipmentDbHelper.getEquipmentItems(BSportType.BIKE)
                .filter { !it.isRetired && it.id in linkedIds }
                .singleOrNull()?.id
        }
    }

    /**
     * Returns chronologically sorted wheel circumference history across all bikes linked to [deviceId],
     * scoped to this sensor's assigned [WheelPosition] per bike (REQ-SEN-033.2, ATT-8422).
     */
    open fun getCircumferenceHistoryForDevice(deviceId: Long): List<WheelCircumferenceRecord> {
        if (deviceId <= 0L) return emptyList()
        val linkedEquipmentIds = equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId)
        if (linkedEquipmentIds.isEmpty()) return emptyList()

        val merged = mutableListOf<WheelCircumferenceRecord>()
        for (equipmentId in linkedEquipmentIds) {
            val assignedPosition = equipmentDbHelper.getWheelPosition(equipmentId, deviceId) ?: WheelPosition.UNSPECIFIED
            val records = equipmentDbHelper.getCircumferenceHistory(equipmentId)
            if (assignedPosition == WheelPosition.FRONT || assignedPosition == WheelPosition.REAR) {
                merged.addAll(records.filter { it.wheelPosition == assignedPosition })
            } else {
                merged.addAll(records)
            }
        }
        return merged.sortedBy { it.timestampMs }
    }

    /**
     * Records a manual freshly-pumped baseline reset entry in WheelCircumferenceHistory for each
     * bike linked to [deviceId] using its assigned [WheelPosition] (REQ-SEN-033.2, ATT-8422).
     */
    open fun recordManualBaselineResetForDevice(
        deviceId: Long,
        circumferenceMm: Int,
        timestampMs: Long = System.currentTimeMillis()
    ): List<Long> {
        if (deviceId <= 0L || circumferenceMm <= 0) return emptyList()
        val linkedEquipmentIds = equipmentDbHelper.getLinkedEquipmentIdsFromDeviceId(deviceId)
        if (linkedEquipmentIds.isEmpty()) return emptyList()

        val insertedIds = mutableListOf<Long>()
        val mutatedEquipmentIds = linkedSetOf<Long>()
        for (equipmentId in linkedEquipmentIds) {
            val assignedPosition = equipmentDbHelper.getWheelPosition(equipmentId, deviceId) ?: WheelPosition.UNSPECIFIED
            val rowId = equipmentDbHelper.addCircumferenceHistory(
                equipmentId,
                timestampMs,
                assignedPosition,
                circumferenceMm,
                WheelCircumferenceRecord.SOURCE_MANUAL_RESET
            )
            if (rowId > 0L) {
                insertedIds.add(rowId)
                mutatedEquipmentIds.add(equipmentId)
            }
        }
        if (insertedIds.isNotEmpty()) {
            notifyCircumferenceHistoryChanged(mutatedEquipmentIds.singleOrNull())
        }
        return insertedIds
    }

    /**
     * REQ-SEN-029.2 / REQ-STB-043.4: Atomically establishes a link for a wheel speed sensor with
     * conflict detection / swap guardrail inside a single SQLite transaction serialized by
     * [wheelLinkLock].
     */
    open fun setWheelSensorLink(
        equipmentId: Long,
        sensorId: Long,
        wheelPosition: WheelPosition,
        swapConflict: Boolean = true
    ) {
        synchronized(wheelLinkLock) {
            equipmentDbHelper.setWheelSensorLinkAtomic(
                equipmentId,
                sensorId,
                wheelPosition,
                swapConflict
            )
        }
    }

    open fun updateEquipment(id: Long, name: String, frameType: Int, linkedDeviceIds: List<Long>, isRetired: Boolean) =
        equipmentDbHelper.updateEquipment(id, name, frameType, linkedDeviceIds, isRetired)

    open fun updateEquipment(
        id: Long,
        name: String,
        frameType: Int,
        linkedDeviceIds: List<Long>,
        isRetired: Boolean,
        wheelPositions: Map<Long, WheelPosition>
    ) = equipmentDbHelper.updateEquipment(id, name, frameType, linkedDeviceIds, isRetired, wheelPositions)

    open fun updateLinksForEquipment(equipmentId: Long, linkedSportTypeIds: List<Long>) =
        linksHelper.updateLinksForEquipment(equipmentId, linkedSportTypeIds)

    open fun setEquipmentRetired(equipmentId: Long, isRetired: Boolean) =
        equipmentDbHelper.setEquipmentRetired(equipmentId, isRetired)

    open fun addEquipment(name: String, frameType: Int, linkedDeviceIds: List<Long>): Long =
        equipmentDbHelper.addEquipment(name, frameType, linkedDeviceIds)

    open fun addEquipment(
        name: String,
        frameType: Int,
        linkedDeviceIds: List<Long>,
        wheelPositions: Map<Long, WheelPosition>
    ): Long = equipmentDbHelper.addEquipment(name, frameType, linkedDeviceIds, wheelPositions)

    @Suppress("TooGenericExceptionCaught")
    open fun deleteEquipment(equipmentId: Long) {
        if (equipmentId <= 0L) return
        equipmentDbHelper.deleteEquipment(equipmentId)
        try {
            linksHelper.updateLinksForEquipment(equipmentId, emptyList())
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing sport links for deleted equipmentId=$equipmentId: ${e.message}")
        }
        try {
            ItpmsCalibrationCarryOverStore.clearForEquipment(context, equipmentId)
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing iTPMS carry-over for deleted equipmentId=$equipmentId: ${e.message}")
        }
        try {
            BANALServiceRepository.getExistingInstanceOrNull()?.onItpmsEquipmentCarryOverCleared(equipmentId)
        } catch (e: Exception) {
            Log.w(TAG, "Failed notifying BANALServiceRepository for deleted equipmentId=$equipmentId: ${e.message}")
        }
        notifyCircumferenceHistoryChanged(equipmentId)
        notifyFootPodCalibrationHistoryChanged(equipmentId)
    }

    open fun getIdFromStravaId(stravaId: String): Long = equipmentDbHelper.getIdFromStravaId(stravaId)
    open fun getStravaIdFromId(id: Long): String? = equipmentDbHelper.getStravaIdFromId(id)
    open fun addOrUpdateStravaGear(stravaId: String?, name: String, frameType: Int, sportType: String, retired: Boolean): Long =
        equipmentDbHelper.addOrUpdateStravaGear(stravaId, name, frameType, sportType, retired)

    companion object {
        private const val TAG = "EquipmentRepository"
        private val DEBUG = TrainingApplication.getDebug(true)

        private val syncStateLock = Any()
        private val syncingGuard = AtomicBoolean(false)
        private val _isSyncing = MutableStateFlow(false)

        @JvmStatic
        val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

        /** Atomically acquires the equipment sync lock and updates [isSyncing] (`REQ-EXP-055.4`). */
        @JvmStatic
        fun tryAcquireSync(): Boolean = synchronized(syncStateLock) {
            if (!syncingGuard.compareAndSet(false, true)) return false
            _isSyncing.value = true
            true
        }

        /** Clears [isSyncing] before releasing [syncingGuard] under [syncStateLock] (`REQ-EXP-055.4`). */
        @JvmStatic
        fun releaseSync() = synchronized(syncStateLock) {
            _isSyncing.value = false
            syncingGuard.set(false)
        }

        @JvmStatic
        fun setSyncing(syncing: Boolean) = synchronized(syncStateLock) {
            if (syncing) { syncingGuard.set(true); _isSyncing.value = true }
            else { _isSyncing.value = false; syncingGuard.set(false) }
        }

        @androidx.annotation.VisibleForTesting
        fun resetSyncingForTesting() = releaseSync()

        @Volatile
        private var _equipmentLinksChanged = MutableSharedFlow<Long?>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        /**
         * Reactive event stream emitting the device ID of affected sensors whenever
         * equipment-to-sensor mappings are modified in SQLite (REQ-UI-257).
         * Emits null when a bulk or equipment-level modification occurs.
         */
        @JvmStatic
        val equipmentLinksChanged: SharedFlow<Long?>
            get() = _equipmentLinksChanged.asSharedFlow()

        /**
         * Dispatches an equipment link mutation event across the application (REQ-UI-257).
         *
         * @param affectedDeviceId Optional ID of the specific sensor whose links changed,
         * or null for bulk equipment updates/deletions.
         */
        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun notifyEquipmentLinksChanged(affectedDeviceId: Long? = null) {
            try {
                _equipmentLinksChanged.tryEmit(affectedDeviceId)
            } catch (e: Exception) {
                if (DEBUG) Log.w(TAG, "Failed to emit equipmentLinksChanged event: ${e.message}")
            }
        }

        @Volatile
        private var _circumferenceHistoryChanged = MutableSharedFlow<Long?>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        /**
         * Reactive event stream emitting the mutated equipment ID (or `null` for multi-bike updates)
         * whenever `WheelCircumferenceHistory` rows are inserted or cleared (`REQ-SEN-038.3`).
         */
        @JvmStatic
        val circumferenceHistoryChanged: SharedFlow<Long?>
            get() = _circumferenceHistoryChanged.asSharedFlow()

        /**
         * Dispatches a wheel circumference history mutation event across active UI observers (`REQ-SEN-038.3`).
         */
        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun notifyCircumferenceHistoryChanged(equipmentId: Long? = null) {
            try {
                _circumferenceHistoryChanged.tryEmit(equipmentId)
            } catch (e: Exception) {
                if (DEBUG) Log.w(TAG, "Failed to emit circumferenceHistoryChanged event: ${e.message}")
            }
        }

        @Volatile
        private var _footPodCalibrationHistoryChanged = MutableSharedFlow<Long?>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        /** Reactive event stream emitting affected shoe ID (`null` for sensor/bulk updates) (`REQ-SEN-044.3`). */
        @JvmStatic
        val footPodCalibrationHistoryChanged: SharedFlow<Long?>
            get() = _footPodCalibrationHistoryChanged.asSharedFlow()

        @JvmStatic
        @Suppress("TooGenericExceptionCaught")
        fun notifyFootPodCalibrationHistoryChanged(equipmentId: Long? = null) {
            try {
                _footPodCalibrationHistoryChanged.tryEmit(equipmentId)
            } catch (e: Exception) {
                if (DEBUG) Log.w(TAG, "Failed to emit footPodCalibrationHistoryChanged event: ${e.message}")
            }
        }

        // The single, volatile instance of the repository.
        // @Volatile guarantees that writes to this field are immediately visible to other threads.
        @Volatile
        private var INSTANCE: EquipmentRepository? = null

        init {
            PersistencePortBootstrap.registerEquipmentPorts()
        }

        /**
         * Gets the singleton instance of the EquipmentRepository.
         *
         * @param application The application context, needed to create the instance for the first time.
         * @return The single instance of EquipmentRepository.
         */
        fun getInstance(application: Application): EquipmentRepository {
            // Double-check locking ensures thread safety and performance.
            return INSTANCE ?: synchronized(this) {
                val instance = INSTANCE
                if (instance != null) {
                    instance
                } else {
                    val newInstance = EquipmentRepository(application)
                    INSTANCE = newInstance
                    newInstance
                }
            }
        }

        @JvmStatic
        fun getInstance(context: Context): EquipmentRepository {
            return if (context is Application) {
                getInstance(context)
            } else {
                val app = context.applicationContext
                if (app is Application) {
                    getInstance(app)
                } else {
                    INSTANCE ?: synchronized(this) {
                        INSTANCE ?: EquipmentRepository(context.applicationContext ?: context).also { INSTANCE = it }
                    }
                }
            }
        }

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: EquipmentRepository? = null) {
            synchronized(this) {
                INSTANCE = newInstance
                synchronized(syncStateLock) {
                    _isSyncing.value = false
                    syncingGuard.set(false)
                }
                _equipmentLinksChanged = MutableSharedFlow(
                    extraBufferCapacity = 64,
                    onBufferOverflow = BufferOverflow.DROP_OLDEST
                )
                _circumferenceHistoryChanged = MutableSharedFlow(
                    extraBufferCapacity = 64,
                    onBufferOverflow = BufferOverflow.DROP_OLDEST
                )
                _footPodCalibrationHistoryChanged = MutableSharedFlow(
                    extraBufferCapacity = 64,
                    onBufferOverflow = BufferOverflow.DROP_OLDEST
                )
            }
        }
    }
}

/**
 * Extension property providing seamless instance access to [EquipmentRepository.isSyncing].
 */
val EquipmentRepository.isSyncing: StateFlow<Boolean>
    get() = EquipmentRepository.isSyncing
