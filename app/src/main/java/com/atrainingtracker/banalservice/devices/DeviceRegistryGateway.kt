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

package com.atrainingtracker.banalservice.devices

import com.atrainingtracker.banalservice.Protocol

/**
 * Pure domain record of a paired remote sensor used by [DeviceManager] (`REQ-SET-147.5`).
 */
data class PairedRemoteDeviceRecord(
    val id: Long,
    val isPaired: Boolean,
    val deviceType: DeviceType?,
    val antDeviceNumber: Int,
    val btAddress: String?
)

/**
 * Persistence gateway consumed by [DeviceManager] so `banalservice/devices/` has zero upward
 * imports into `banalservice/ui/` (`REQ-SET-147.5`).
 */
interface DeviceRegistryGateway {
    fun isANTDeviceInDB(deviceType: DeviceType, antDeviceNumber: Int): Boolean
    fun insertNewAntDeviceIntoDB(
        deviceType: DeviceType,
        displayName: String,
        antDeviceNumber: Int,
        paired: Boolean,
        manufacturer: String?,
        batteryPercentage: Int
    ): Long

    fun getDeviceId(deviceType: DeviceType, antDeviceNumber: Int): Long
    fun getDeviceId(deviceType: DeviceType, btAddress: String): Long
    fun setManufacturerName(deviceId: Long, manufacturer: String?)
    fun setBatteryPercentage(deviceId: Long, batteryPercentage: Int)

    fun isBluetoothDeviceInDB(deviceType: DeviceType, btAddress: String): Boolean
    fun insertNewBluetoothDeviceIntoDB(
        deviceType: DeviceType,
        btAddress: String,
        name: String,
        manufacturer: String?,
        batteryPercentage: Int,
        paired: Boolean
    ): Long

    fun ensureSmartphoneDeviceExists(deviceType: DeviceType, paired: Boolean, name: String)
    fun getSpeedAndLocationGPSDeviceId(): Long
    fun getSpeedAndLocationGoogleFusedDeviceId(): Long
    fun getAttFusedDeviceId(): Long
    fun isPaired(deviceId: Long): Boolean
    fun getProtocol(deviceId: Long): Protocol?
    fun getDeviceType(deviceId: Long): DeviceType?
    fun getAntDeviceNumber(deviceId: Long): Int
    fun getBluetoothMACAddress(deviceId: Long): String?
    fun hasPairedRemoteDevices(): Boolean
    fun isPolarLiveImuBridgeEligible(deviceId: Long, btAddress: String?): Boolean
    fun isPolarLiveImuEnabled(deviceId: Long): Boolean = false
    fun isPolarPpiEnabled(deviceId: Long): Boolean = false
    fun getPairedRemoteDeviceRecords(protocol: Protocol): List<PairedRemoteDeviceRecord>
}
