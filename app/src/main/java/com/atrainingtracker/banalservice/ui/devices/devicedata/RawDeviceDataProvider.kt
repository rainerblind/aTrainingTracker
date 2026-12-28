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

package com.atrainingtracker.banalservice.ui.devices.devicedata

import android.database.Cursor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryLevelValidator
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.util.safeEnumValueOf

/**
 * Pre-loaded `O(1)`-per-table bulk snapshot eliminating N+1 SQLite query storms when hydrating
 * device lists in [RawDeviceDataProvider] (`REQ-SET-147.5`, `ATT-10115`).
 */
data class DeviceBatchSnapshot(
    val powerFlagsByDeviceId: Map<Long, Int>,
    val linkedEquipmentByDeviceId: Map<Long, List<String>>,
    val availableEquipmentBySport: Map<BSportType, List<String>>,
    val equipmentIdByName: Map<String, Long>,
    val wheelPositionsByEquipmentId: Map<Long, Map<Long, WheelPosition>>,
    val deviceNameById: Map<Long, String>,
    val sportTypeNamesByEquipmentId: Map<Long, List<String>> = emptyMap()
)

class RawDeviceDataProvider(
    val devicesDatabaseManager: DevicesDatabaseManager,
    val equipmentDbHelper: EquipmentDbHelper,
    val discoveryManager: EquipmentAndSportTypeDiscoveryManager
) {
    /**
     * Loads all auxiliary device metadata in `O(1)` bulk queries across `Devices.db` and
     * `Equipment.db` so `loadAllDevices()` avoids N+1 per-row DB queries (`REQ-SET-147.5`).
     */
    fun createBatchSnapshot(): DeviceBatchSnapshot {
        val powerFlags = runCatching { devicesDatabaseManager.allBikePowerSensorFlags }.getOrDefault(emptyMap())
        val deviceNames = runCatching { devicesDatabaseManager.allDeviceNames }.getOrDefault(emptyMap())
        val linkedEquipment = runCatching { equipmentDbHelper.allLinkedEquipmentByDeviceId }.getOrDefault(emptyMap())
        val equipmentIdByName = runCatching { equipmentDbHelper.allEquipmentIdByName }.getOrDefault(emptyMap())
        val wheelPositionsByEq = runCatching {
            equipmentDbHelper.allDeviceWheelPositionsByEquipmentId
        }.getOrDefault(emptyMap())
        val availableBySport = buildMap<BSportType, List<String>> {
            for (sport in listOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)) {
                put(sport, runCatching { equipmentDbHelper.getEquipment(sport, true) }.getOrDefault(emptyList()))
            }
        }
        val sportNamesByEq = runCatching {
            discoveryManager.getLinkedSportTypeNamesByEquipmentId()
        }.getOrDefault(emptyMap())
        return DeviceBatchSnapshot(
            powerFlags, linkedEquipment, availableBySport, equipmentIdByName,
            wheelPositionsByEq, deviceNames, sportNamesByEq
        )
    }

    @JvmOverloads
    fun getDeviceData(cursor: Cursor, snapshot: DeviceBatchSnapshot? = null): DeviceRawData {
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(DevicesDbHelper.C_ID))
        val rawType = getSafeString(cursor, DevicesDbHelper.DEVICE_TYPE)
        val deviceType = DeviceType.fromPersistedName(rawType, DeviceType.DUMMY)
        val rawProto = getSafeString(cursor, DevicesDbHelper.PROTOCOL)
        val protocol = safeEnumValueOf(rawProto, Protocol.ALL, "RawDeviceDataProvider")
        val canLink = DeviceDataRepository.supportsEquipmentLinking(protocol, deviceType)
        val linkedEquip = resolveLinkedEquipment(id, canLink, snapshot)
        val availEquip = resolveAvailableEquipment(deviceType, canLink, linkedEquip, snapshot)
        val (wheelPos, wheelConflicts) = resolveWheelData(id, deviceType, canLink, linkedEquip, availEquip, snapshot)
        val rawMfr = getSafeString(cursor, DevicesDbHelper.MANUFACTURER_NAME)
        return DeviceRawData(
            id = id,
            protocol = protocol,
            deviceType = deviceType,
            lastSeen = getSafeString(cursor, DevicesDbHelper.LAST_ACTIVE),
            batteryPercentage = BleBatteryLevelValidator.normalizeBatteryPercentage(
                getSafeInt(cursor, DevicesDbHelper.LAST_BATTERY_PERCENTAGE)
            ),
            manufacturer = BleDisStringSanitizer.sanitize(rawMfr) ?: "",
            deviceName = BleDisStringSanitizer.sanitize(getSafeString(cursor, DevicesDbHelper.NAME)) ?: "",
            isPaired = getSafeInt(cursor, DevicesDbHelper.PAIRED) == 1,
            calibrationValue = getOptionalDouble(cursor, DevicesDbHelper.CALIBRATION_FACTOR),
            linkedEquipment = linkedEquip,
            availableEquipment = availEquip,
            powerFeaturesFlags = resolvePowerFlags(id, snapshot),
            linkedSportTypes = resolveLinkedSportTypes(id, canLink, linkedEquip, snapshot),
            baselineCircumference = getOptionalDouble(cursor, DevicesDbHelper.BASELINE_CIRCUMFERENCE),
            polarH10OfflineRecording = getOptionalBool(cursor, DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING, true),
            polarLiveImuEnabled = getOptionalBool(cursor, DevicesDbHelper.POLAR_LIVE_IMU_ENABLED, false),
            polarPpiEnabled = getOptionalBool(cursor, DevicesDbHelper.POLAR_PPI_ENABLED, false),
            linkedWheelPositions = wheelPos,
            wheelPositionConflicts = wheelConflicts,
            btAddress = resolveBtAddress(cursor, id, deviceType, protocol, snapshot),
            footPodAutoCalibrate = getOptionalBool(cursor, DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE, true),
            crankLengthMm = getOptionalDouble(cursor, DevicesDbHelper.CRANK_LENGTH_MM)
        )
    }

    private fun resolvePowerFlags(id: Long, snapshot: DeviceBatchSnapshot?): Int =
        snapshot?.powerFlagsByDeviceId?.get(id)
            ?: if (snapshot != null) 0 else devicesDatabaseManager.getBikePowerSensorFlags(id)

    private fun resolveLinkedEquipment(
        id: Long, canLink: Boolean, snapshot: DeviceBatchSnapshot?
    ): List<String> = when {
        !canLink -> emptyList()
        snapshot != null -> snapshot.linkedEquipmentByDeviceId[id].orEmpty()
        else -> equipmentDbHelper.getLinkedEquipmentFromDeviceId(id)
    }

    private fun resolveAvailableEquipment(
        deviceType: DeviceType,
        canLink: Boolean,
        linkedEquipment: List<String>,
        snapshot: DeviceBatchSnapshot?
    ): List<String> {
        if (!canLink) return emptyList()
        val activeEquipment = snapshot?.availableEquipmentBySport?.get(deviceType.sportType)
            ?: runCatching { equipmentDbHelper.getEquipment(deviceType.sportType, true) }.getOrDefault(emptyList())
        return if (linkedEquipment.isEmpty()) {
            activeEquipment
        } else {
            (activeEquipment + linkedEquipment).filter { it.isNotBlank() }.distinct()
        }
    }

    private fun resolveLinkedSportTypes(
        id: Long, canLink: Boolean, linkedEquip: List<String>, snapshot: DeviceBatchSnapshot?
    ): List<String> = when {
        !canLink || linkedEquip.isEmpty() -> emptyList()
        snapshot != null -> linkedEquip.asSequence()
            .mapNotNull { snapshot.equipmentIdByName[it] }
            .flatMap { snapshot.sportTypeNamesByEquipmentId[it].orEmpty().asSequence() }
            .distinct()
            .toList()
        else -> discoveryManager.getLinkedSportTypeNames(setOf(id)).toList()
    }

    private fun resolveWheelData(
        id: Long, deviceType: DeviceType, canLink: Boolean,
        linkedEquip: List<String>, availEquip: List<String>, snapshot: DeviceBatchSnapshot?
    ): Pair<Map<String, WheelPosition>, Map<String, Map<WheelPosition, String>>> = when {
        !canLink || !isWheelSpeedSensor(deviceType) -> emptyMap<String, WheelPosition>() to emptyMap()
        snapshot != null -> hydrateWheelPositionsFromSnapshot(id, linkedEquip, availEquip, snapshot)
        else -> hydrateWheelPositionsAndConflicts(id, linkedEquip, availEquip)
    }

    private fun resolveBtAddress(
        cursor: Cursor, id: Long, deviceType: DeviceType, protocol: Protocol, snapshot: DeviceBatchSnapshot?
    ): String? {
        val fromCursor = getSafeString(cursor, DevicesDbHelper.BT_ADDRESS).takeIf { it.isNotBlank() }
        val fallbackNeeded = fromCursor == null && snapshot == null &&
            deviceType == DeviceType.HRM && protocol == Protocol.BLUETOOTH_LE
        return fromCursor ?: if (fallbackNeeded) {
            runCatching { devicesDatabaseManager.getBluetoothMACAddress(id) }
                .getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun hydrateWheelPositionsFromSnapshot(
        sensorId: Long,
        linkedEquipment: List<String>,
        availableEquipment: List<String>,
        snapshot: DeviceBatchSnapshot
    ): Pair<Map<String, WheelPosition>, Map<String, Map<WheelPosition, String>>> {
        val positions = linkedEquipment.associateWith { eqName ->
            val eqId = snapshot.equipmentIdByName[eqName] ?: -1L
            snapshot.wheelPositionsByEquipmentId[eqId]?.get(sensorId) ?: WheelPosition.UNSPECIFIED
        }
        val conflicts = mutableMapOf<String, Map<WheelPosition, String>>()
        for (eqName in (linkedEquipment + availableEquipment).distinct()) {
            val eqId = snapshot.equipmentIdByName[eqName] ?: continue
            val bikePositions = snapshot.wheelPositionsByEquipmentId[eqId].orEmpty()
            val occupied = collectOccupiedPositions(sensorId, bikePositions) { otherId ->
                snapshot.deviceNameById[otherId]?.takeIf { it.isNotBlank() } ?: "#$otherId"
            }
            if (occupied.isNotEmpty()) conflicts[eqName] = occupied
        }
        return positions to conflicts
    }

    private fun hydrateWheelPositionsAndConflicts(
        sensorId: Long,
        linkedEquipment: List<String>,
        availableEquipment: List<String>
    ): Pair<Map<String, WheelPosition>, Map<String, Map<WheelPosition, String>>> {
        val positions = linkedEquipment.associateWith { eqName ->
            val eqId = runCatching { equipmentDbHelper.getEquipmentId(eqName) }.getOrDefault(-1L)
            if (eqId > 0L) {
                runCatching { equipmentDbHelper.getWheelPosition(eqId, sensorId) }
                    .getOrNull() ?: WheelPosition.UNSPECIFIED
            } else {
                WheelPosition.UNSPECIFIED
            }
        }
        val conflicts = mutableMapOf<String, Map<WheelPosition, String>>()
        for (eqName in (linkedEquipment + availableEquipment).distinct()) {
            val eqId = runCatching { equipmentDbHelper.getEquipmentId(eqName) }.getOrDefault(-1L)
            if (eqId <= 0L) continue
            val bikePositions = runCatching {
                equipmentDbHelper.getDeviceWheelPositionsForEquipment(eqId)
            }.getOrDefault(emptyMap())
            val occupied = collectOccupiedPositions(sensorId, bikePositions) { otherId ->
                runCatching { devicesDatabaseManager.getDeviceName(otherId) }
                    .getOrNull()?.takeIf { it.isNotBlank() } ?: "#$otherId"
            }
            if (occupied.isNotEmpty()) conflicts[eqName] = occupied
        }
        return positions to conflicts
    }

    private fun collectOccupiedPositions(
        sensorId: Long,
        bikePositions: Map<Long, WheelPosition>,
        nameResolver: (Long) -> String
    ): Map<WheelPosition, String> {
        val occupied = mutableMapOf<WheelPosition, String>()
        for ((otherSensorId, pos) in bikePositions) {
            if (otherSensorId != sensorId && (pos == WheelPosition.FRONT || pos == WheelPosition.REAR)) {
                occupied[pos] = nameResolver(otherSensorId)
            }
        }
        return occupied
    }

    private fun getOptionalDouble(cursor: Cursor, columnName: String): Double? {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx != -1 && !cursor.isNull(idx)) cursor.getDouble(idx) else null
    }

    private fun getOptionalBool(cursor: Cursor, columnName: String, default: Boolean): Boolean {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx != -1 && !cursor.isNull(idx)) cursor.getInt(idx) == 1 else default
    }

    private fun getSafeString(cursor: Cursor, columnName: String): String {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx != -1) cursor.getString(idx) ?: "" else ""
    }

    private fun getSafeInt(cursor: Cursor, columnName: String): Int {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx != -1 && !cursor.isNull(idx)) cursor.getInt(idx) else -1
    }
}
