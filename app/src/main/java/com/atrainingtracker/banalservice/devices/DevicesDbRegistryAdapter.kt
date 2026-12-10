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

import android.content.Context
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator

/**
 * Default `banalservice/`-resident [DeviceRegistryGateway] backed directly by
 * [DevicesDatabaseManager] (`REQ-SET-147.5`). Eliminates upward `DeviceManager` / `BANALService`
 * imports into `banalservice/ui/devices/devicedata/` while preserving zero-setup compatibility
 * for unit tests that mock `DevicesDatabaseManager.getInstance(any())`.
 */
class DevicesDbRegistryAdapter(context: Context) : DeviceRegistryGateway {
    private val appContext: Context = try {
        context.applicationContext ?: context
    } catch (_: Throwable) {
        context
    }

    private fun db(): DevicesDatabaseManager = DevicesDatabaseManager.getInstance(appContext)

    override fun isANTDeviceInDB(deviceType: DeviceType, antDeviceNumber: Int): Boolean =
        db().isANTDeviceInDB(deviceType, antDeviceNumber)

    override fun insertNewAntDeviceIntoDB(
        deviceType: DeviceType,
        displayName: String,
        antDeviceNumber: Int,
        paired: Boolean,
        manufacturer: String?,
        batteryPercentage: Int
    ): Long = db().insertNewAntDeviceIntoDB(
        deviceType, displayName, antDeviceNumber, paired, manufacturer, batteryPercentage
    )

    override fun getDeviceId(deviceType: DeviceType, antDeviceNumber: Int): Long =
        db().getDeviceId(deviceType, antDeviceNumber)

    override fun getDeviceId(deviceType: DeviceType, btAddress: String): Long =
        db().getDeviceId(deviceType, btAddress)

    override fun setManufacturerName(deviceId: Long, manufacturer: String?) {
        db().setManufacturerName(deviceId, manufacturer)
    }

    override fun setBatteryPercentage(deviceId: Long, batteryPercentage: Int) {
        db().setBatteryPercentage(deviceId, batteryPercentage)
    }

    override fun isBluetoothDeviceInDB(deviceType: DeviceType, btAddress: String): Boolean =
        db().isBluetoothDeviceInDB(deviceType, btAddress)

    override fun insertNewBluetoothDeviceIntoDB(
        deviceType: DeviceType,
        btAddress: String,
        name: String,
        manufacturer: String?,
        batteryPercentage: Int,
        paired: Boolean
    ): Long = db().insertNewBluetoothDeviceIntoDB(
        deviceType, btAddress, name, manufacturer, batteryPercentage, paired
    )

    override fun ensureSmartphoneDeviceExists(deviceType: DeviceType, paired: Boolean, name: String) {
        db().ensureSmartphoneDeviceExists(deviceType, name, paired)
    }

    override fun getSpeedAndLocationGPSDeviceId(): Long = db().speedAndLocationGPSDeviceId
    override fun getSpeedAndLocationGoogleFusedDeviceId(): Long = db().speedAndLocationGoogleFusedDeviceId
    override fun getAttFusedDeviceId(): Long = db().attFusedDeviceId
    override fun isPaired(deviceId: Long): Boolean = db().isPaired(deviceId)
    override fun getProtocol(deviceId: Long): Protocol? = db().getProtocol(deviceId)
    override fun getDeviceType(deviceId: Long): DeviceType? = db().getDeviceType(deviceId)
    override fun getAntDeviceNumber(deviceId: Long): Int = db().getAntDeviceNumber(deviceId)
    override fun getBluetoothMACAddress(deviceId: Long): String? = db().getBluetoothMACAddress(deviceId)
    override fun hasPairedRemoteDevices(): Boolean = db().hasPairedRemoteDevices()

    override fun isPolarLiveImuBridgeEligible(deviceId: Long, btAddress: String?): Boolean {
        val manager = db()
        if (!manager.isPolarLiveImuEnabled(deviceId)) return false
        val name = manager.getDeviceName(deviceId) ?: ""
        val manufacturer = manager.getManufacturerName(deviceId) ?: ""
        return PolarOfflineGattCoordinator.isPolarOfflineCapableDevice(appContext, name, manufacturer, btAddress)
    }

    override fun getPairedRemoteDeviceRecords(protocol: Protocol): List<PairedRemoteDeviceRecord> =
        db().getPairedRemoteDevices(protocol)
}
