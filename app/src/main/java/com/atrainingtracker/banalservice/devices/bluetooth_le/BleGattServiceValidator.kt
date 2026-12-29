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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.bluetooth.BluetoothGatt
import com.atrainingtracker.banalservice.devices.DeviceType

/**
 * Pure validator verifying that a discovered BLE [BluetoothGatt] service table exposes the
 * required target service UUID and at least one primary measurement characteristic for a paired
 * [DeviceType] prior to optional Battery/DIS subscription, sensor registration, or session
 * activation (`REQ-CON-074.1`, `REQ-CON-074.4`, `ATT-10422`).
 *
 * Optional services (`0x180F` Battery, `0x180A` Device Information, `6a4e2f00` RearVue control,
 * Polar PMD/PFTP) are never required, and co-hosted multi-service peripherals exposing multiple
 * BLE profiles on one MAC address remain fully supported.
 */
object BleGattServiceValidator {

    /**
     * Returns `true` iff [gatt] exposes the required primary GATT service UUID for [deviceType]
     * together with at least one matching primary measurement characteristic (including either V1
     * `6a4e3203` or V2 `6a4e3204` for [DeviceType.BIKE_RADAR]).
     */
    @JvmStatic
    fun hasRequiredTargetService(deviceType: DeviceType?, gatt: BluetoothGatt?): Boolean {
        val serviceUuid = deviceType?.let { BluetoothConstants.getServiceUUID(it) }
        val service = if (gatt != null && serviceUuid != null) gatt.getService(serviceUuid) else null
        return when {
            service == null -> false
            deviceType == DeviceType.BIKE_RADAR ->
                service.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) != null ||
                    service.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) != null
            else -> {
                val charUuid = BluetoothConstants.getCharacteristicUUID(deviceType)
                charUuid == null || service.getCharacteristic(charUuid) != null
            }
        }
    }

    /**
     * Builds a concise diagnostic description explaining why [gatt] failed target-service
     * validation for [deviceType].
     */
    @JvmStatic
    fun describeMissingTarget(deviceType: DeviceType?, gatt: BluetoothGatt?): String {
        val serviceUuid = deviceType?.let { BluetoothConstants.getServiceUUID(it) }
        return when {
            deviceType == null || gatt == null ->
                "missing target GATT service (deviceType=$deviceType, gatt=$gatt)"
            serviceUuid == null ->
                "no registered target service UUID for $deviceType"
            gatt.getService(serviceUuid) == null ->
                "missing target GATT service $serviceUuid for $deviceType"
            else -> {
                val expectedChar = if (deviceType == DeviceType.BIKE_RADAR) {
                    val v1 = BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1
                    val v2 = BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
                    "$v1/$v2"
                } else {
                    BluetoothConstants.getCharacteristicUUID(deviceType)?.toString() ?: "none"
                }
                "missing measurement characteristic $expectedChar in service $serviceUuid for $deviceType"
            }
        }
    }
}
