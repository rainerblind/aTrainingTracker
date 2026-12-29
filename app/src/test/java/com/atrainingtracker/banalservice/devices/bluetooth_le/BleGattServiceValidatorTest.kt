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
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Pure JVM unit tests for [BleGattServiceValidator] covering all 7 BLE [DeviceType]s,
 * V1/V2 radar characteristics, legacy sensors without Battery/DIS, co-hosted multi-service
 * peripherals, and missing service/characteristic rejection (`REQ-CON-074.1`, `REQ-CON-074.4`, `TST-CON-075.1`).
 */
class BleGattServiceValidatorTest {

    private fun mockGattWithServices(services: Map<UUID, Set<UUID>>): BluetoothGatt {
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        every { gatt.getService(any()) } answers {
            val uuid = firstArg<UUID>()
            val charUuids = services[uuid] ?: return@answers null
            val service = mockk<BluetoothGattService>(relaxed = true)
            every { service.getCharacteristic(any()) } answers {
                val cUuid = firstArg<UUID>()
                if (cUuid in charUuids) mockk<BluetoothGattCharacteristic>(relaxed = true) else null
            }
            service
        }
        return gatt
    }

    @Test
    @Tst("TST-CON-075.1")
    fun allBleDeviceTypes_requirePrimaryServiceAndMeasurementChar_andAllowMultiServiceOrLegacyWithoutBattery_tstCon075_1() {
        val standardTypes = listOf(
            DeviceType.HRM,
            DeviceType.BIKE_POWER,
            DeviceType.BIKE_SPEED,
            DeviceType.BIKE_CADENCE,
            DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.RUN_SPEED
        )

        // 1. Legacy single-service peripherals (NO Battery 0x180F, NO DIS 0x180A) pass across all 6 standard BLE types
        for (type in standardTypes) {
            val svcUuid = BluetoothConstants.getServiceUUID(type)!!
            val charUuid = BluetoothConstants.getCharacteristicUUID(type)!!
            val legacyGatt = mockGattWithServices(mapOf(svcUuid to setOf(charUuid)))
            assertTrue("Legacy $type without Battery/DIS must pass", BleGattServiceValidator.hasRequiredTargetService(type, legacyGatt))

            // Service present but measurement characteristic absent -> reject
            val noCharGatt = mockGattWithServices(mapOf(svcUuid to emptySet()))
            assertFalse("$type without measurement char must fail", BleGattServiceValidator.hasRequiredTargetService(type, noCharGatt))
            assertTrue(
                "Missing char diagnostic must mention characteristic UUID",
                BleGattServiceValidator.describeMissingTarget(type, noCharGatt).contains(charUuid.toString())
            )

            // Battery-only peripheral (no primary service) -> reject
            val batteryOnlyGatt = mockGattWithServices(
                mapOf(BluetoothConstants.UUID_SERVICE_BATTERY to setOf(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL))
            )
            assertFalse("$type with Battery-only GATT must fail", BleGattServiceValidator.hasRequiredTargetService(type, batteryOnlyGatt))
            assertTrue(
                "Missing service diagnostic must mention service UUID",
                BleGattServiceValidator.describeMissingTarget(type, batteryOnlyGatt).contains(svcUuid.toString())
            )
        }

        // 2. Radar supports V1-only, V2-only, and V1+V2 without requiring Battery/DIS/RearVue light control
        val radarV1Only = mockGattWithServices(
            mapOf(BluetoothConstants.UUID_SERVICE_RADAR to setOf(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1))
        )
        val radarV2Only = mockGattWithServices(
            mapOf(BluetoothConstants.UUID_SERVICE_RADAR to setOf(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2))
        )
        val radarBoth = mockGattWithServices(
            mapOf(
                BluetoothConstants.UUID_SERVICE_RADAR to setOf(
                    BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1,
                    BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
                )
            )
        )
        val radarLightOnly = mockGattWithServices(
            mapOf(
                BluetoothConstants.UUID_SERVICE_RADAR to setOf(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL),
                BluetoothConstants.UUID_SERVICE_BATTERY to setOf(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL)
            )
        )
        assertTrue("V1-only radar must pass", BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_RADAR, radarV1Only))
        assertTrue("V2-only radar must pass", BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_RADAR, radarV2Only))
        assertTrue("V1+V2 radar must pass", BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_RADAR, radarBoth))
        assertFalse("Radar service with light-only char must fail", BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_RADAR, radarLightOnly))

        // 3. Reused MAC simulator scenario: ATT RDR (Radar + Battery) MUST reject HRM & BIKE_POWER while accepting BIKE_RADAR
        val attRdrSimulatorGatt = mockGattWithServices(
            mapOf(
                BluetoothConstants.UUID_SERVICE_RADAR to setOf(
                    BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1,
                    BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
                ),
                BluetoothConstants.UUID_SERVICE_BATTERY to setOf(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL)
            )
        )
        assertTrue(BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_RADAR, attRdrSimulatorGatt))
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(DeviceType.HRM, attRdrSimulatorGatt))
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_POWER, attRdrSimulatorGatt))

        // 4. Co-hosted multi-service peripheral (CPS + CSC + Battery on one MAC) accepts BOTH power & cadence while rejecting HRM
        val multiServicePowerMeter = mockGattWithServices(
            mapOf(
                BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)!! to setOf(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)!!),
                BluetoothConstants.getServiceUUID(DeviceType.BIKE_CADENCE)!! to setOf(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_CADENCE)!!),
                BluetoothConstants.UUID_SERVICE_BATTERY to setOf(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL)
            )
        )
        assertTrue(BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_POWER, multiServicePowerMeter))
        assertTrue(BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_CADENCE, multiServicePowerMeter))
        assertTrue(BleGattServiceValidator.hasRequiredTargetService(DeviceType.BIKE_SPEED_AND_CADENCE, multiServicePowerMeter))
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(DeviceType.HRM, multiServicePowerMeter))

        // 5. Null & non-BLE DeviceType guards
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(null, radarBoth))
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(DeviceType.HRM, null))
        assertFalse(BleGattServiceValidator.hasRequiredTargetService(DeviceType.DUMMY, radarBoth))
    }
}
