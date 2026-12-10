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

import android.database.MatrixCursor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies [RawDeviceDataProvider.createBatchSnapshot] eliminates N+1 queries across `N = 12`
 * devices while producing identical [DeviceRawData] output (including wheel positions & conflicts)
 * compared to single-row hydration (`REQ-SET-147.5`, `TST-SET-147.5`, `ATT-10115`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RawDeviceDataProviderBatchTest {

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-SET-147.5")
    fun testCreateBatchSnapshot_executesO1QueriesFor12DevicesAndMatchesSingleRowParity() {
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)

        val powerFlags = mapOf(2L to 0x1A, 6L to 0x05)
        val deviceNames = (1L..12L).associateWith { "Sensor #$it" }
        val linkedEquipment = mapOf(
            1L to listOf("Road Bike"),
            2L to listOf("Road Bike", "Gravel Bike"),
            3L to listOf("Road Bike"),
            4L to listOf("Running Shoes"),
            5L to listOf("Gravel Bike")
        )
        val equipmentIdByName = mapOf("Road Bike" to 10L, "Gravel Bike" to 20L, "Running Shoes" to 30L)
        val wheelPositionsByEq = mapOf(
            10L to mapOf(1L to WheelPosition.FRONT, 3L to WheelPosition.REAR),
            20L to mapOf(5L to WheelPosition.FRONT)
        )
        val sportNamesByEq = mapOf(
            10L to listOf("Road Cycling"),
            20L to listOf("Gravel Cycling"),
            30L to listOf("Running")
        )

        // Bulk snapshot mocks
        every { mockDevicesDb.allBikePowerSensorFlags } returns powerFlags
        every { mockDevicesDb.allDeviceNames } returns deviceNames
        every { mockEqDb.allLinkedEquipmentByDeviceId } returns linkedEquipment
        every { mockEqDb.allEquipmentIdByName } returns equipmentIdByName
        every { mockEqDb.allDeviceWheelPositionsByEquipmentId } returns wheelPositionsByEq
        every { mockEqDb.getEquipment(BSportType.BIKE) } returns listOf("Road Bike", "Gravel Bike")
        every { mockEqDb.getEquipment(BSportType.RUN) } returns listOf("Running Shoes")
        every { mockEqDb.getEquipment(BSportType.UNKNOWN) } returns emptyList()
        every { mockDiscovery.getLinkedSportTypeNamesByEquipmentId() } returns sportNamesByEq

        // Non-batch single-row mocks (for parity comparison)
        for (id in 1L..12L) {
            every { mockDevicesDb.getBikePowerSensorFlags(id) } returns (powerFlags[id] ?: 0)
            every { mockDevicesDb.getDeviceName(id) } returns deviceNames[id]
            every { mockEqDb.getLinkedEquipmentFromDeviceId(id) } returns linkedEquipment[id].orEmpty()
            val expectedSports = linkedEquipment[id].orEmpty()
                .mapNotNull { equipmentIdByName[it] }
                .flatMap { sportNamesByEq[it].orEmpty() }
                .distinct()
                .toSet()
            every { mockDiscovery.getLinkedSportTypeNames(setOf(id)) } returns expectedSports
        }
        equipmentIdByName.forEach { (name, eqId) ->
            every { mockEqDb.getEquipmentId(name) } returns eqId
            every { mockEqDb.getDeviceWheelPositionsForEquipment(eqId) } returns wheelPositionsByEq[eqId].orEmpty()
            for (id in 1L..12L) {
                every { mockEqDb.getWheelPosition(eqId, id) } returns (wheelPositionsByEq[eqId]?.get(id) ?: WheelPosition.UNSPECIFIED)
            }
        }

        val cols = arrayOf(
            DevicesDatabaseManager.DevicesDbHelper.C_ID,
            DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
            DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
            DevicesDatabaseManager.DevicesDbHelper.LAST_ACTIVE,
            DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE,
            DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME,
            DevicesDatabaseManager.DevicesDbHelper.NAME,
            DevicesDatabaseManager.DevicesDbHelper.PAIRED,
            DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR,
            DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE,
            DevicesDatabaseManager.DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING,
            DevicesDatabaseManager.DevicesDbHelper.POLAR_LIVE_IMU_ENABLED
        )
        val types = listOf(
            DeviceType.BIKE_SPEED, DeviceType.BIKE_POWER, DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.RUN_SPEED, DeviceType.BIKE_SPEED, DeviceType.BIKE_POWER,
            DeviceType.HRM, DeviceType.BIKE_CADENCE, DeviceType.BIKE_RADAR,
            DeviceType.ATT_FUSED, DeviceType.SPEED_AND_LOCATION_GPS, DeviceType.HRM
        )
        val cursor = MatrixCursor(cols)
        types.forEachIndexed { idx, type ->
            val id = (idx + 1).toLong()
            val proto = if (type == DeviceType.ATT_FUSED || type == DeviceType.SPEED_AND_LOCATION_GPS) {
                Protocol.SMARTPHONE.name
            } else {
                Protocol.BLUETOOTH_LE.name
            }
            cursor.addRow(arrayOf<Any?>(id, type.name, proto, "2026-12-09", 90, "Vendor", "Sensor #$id", 1, 2.1, 2.1, 1, 0))
        }

        val provider = RawDeviceDataProvider(mockDevicesDb, mockEqDb, mockDiscovery)
        val snapshot = provider.createBatchSnapshot()
        val batchResults = mutableListOf<DeviceRawData>()
        cursor.moveToPosition(-1)
        while (cursor.moveToNext()) {
            batchResults.add(provider.getDeviceData(cursor, snapshot))
        }

        // Assert strictly O(1) batch calls and ZERO N+1 per-row calls across all 12 devices
        verify(exactly = 1) { mockDevicesDb.allBikePowerSensorFlags }
        verify(exactly = 1) { mockDevicesDb.allDeviceNames }
        verify(exactly = 1) { mockEqDb.allLinkedEquipmentByDeviceId }
        verify(exactly = 1) { mockEqDb.allEquipmentIdByName }
        verify(exactly = 1) { mockEqDb.allDeviceWheelPositionsByEquipmentId }
        verify(exactly = 1) { mockDiscovery.getLinkedSportTypeNamesByEquipmentId() }
        verify(exactly = 0) { mockDevicesDb.getBikePowerSensorFlags(any()) }
        verify(exactly = 0) { mockEqDb.getLinkedEquipmentFromDeviceId(any()) }
        verify(exactly = 0) { mockEqDb.getEquipmentId(any()) }
        verify(exactly = 0) { mockEqDb.getDeviceWheelPositionsForEquipment(any()) }
        verify(exactly = 0) { mockDiscovery.getLinkedSportTypeNames(any<Set<Long>>()) }

        // Assert field-for-field parity against non-batch hydration across all 12 devices
        val singleResults = mutableListOf<DeviceRawData>()
        cursor.moveToPosition(-1)
        while (cursor.moveToNext()) {
            singleResults.add(provider.getDeviceData(cursor, null))
        }
        assertEquals(12, batchResults.size)
        assertEquals(singleResults, batchResults)
        cursor.close()
    }

    @Test
    @Tst("TST-SET-147.5")
    fun testSingleVsBatchParity_retiredEquipmentExcludedFromLinkedSportTypes() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val eqDb = EquipmentDbHelper(context)
        val sportDb = com.atrainingtracker.banalservice.database.SportTypeDatabaseManager.getInstance(context)
        val linkMgr = com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager.getInstance(context)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDevicesDb.allBikePowerSensorFlags } returns emptyMap()
        every { mockDevicesDb.allDeviceNames } returns mapOf(101L to "Active+Retired Sensor", 102L to "Retired-Only Sensor")
        every { mockDevicesDb.getBikePowerSensorFlags(any()) } returns 0
        every { mockDevicesDb.getDeviceName(101L) } returns "Active+Retired Sensor"
        every { mockDevicesDb.getDeviceName(102L) } returns "Retired-Only Sensor"

        try {
            val activeBikeId = eqDb.addEquipment("Active Road Bike", 1, listOf(101L))
            val retiredBikeId = eqDb.addEquipment("Retired Gravel Bike", 1, listOf(101L, 102L))
            eqDb.setEquipmentRetired(retiredBikeId, true)

            val sportIds = sportDb.sportTypesIdList
            val sportA = sportIds[0]
            val sportB = sportIds.getOrElse(1) { sportIds[0] }
            val sportAName = sportDb.getUIName(sportA)
            linkMgr.updateLinksForSportType(sportA, listOf(activeBikeId))
            linkMgr.updateLinksForSportType(sportB, listOf(retiredBikeId))

            val discovery = EquipmentAndSportTypeDiscoveryManager(
                context = context,
                sportTypeManager = sportDb,
                equipmentDbHelper = eqDb,
                sportTypeEquipmentLinkHelper = linkMgr
            )
            val provider = RawDeviceDataProvider(mockDevicesDb, eqDb, discovery)

            val cols = arrayOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
                DevicesDatabaseManager.DevicesDbHelper.LAST_ACTIVE,
                DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE,
                DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME,
                DevicesDatabaseManager.DevicesDbHelper.NAME,
                DevicesDatabaseManager.DevicesDbHelper.PAIRED
            )
            val cursor = MatrixCursor(cols).apply {
                addRow(arrayOf<Any?>(101L, DeviceType.BIKE_POWER.name, Protocol.BLUETOOTH_LE.name, "2026-12-09", 95, "V", "Active+Retired Sensor", 1))
                addRow(arrayOf<Any?>(102L, DeviceType.BIKE_POWER.name, Protocol.BLUETOOTH_LE.name, "2026-12-09", 95, "V", "Retired-Only Sensor", 1))
            }

            val snapshot = provider.createBatchSnapshot()
            val batchRows = mutableListOf<DeviceRawData>()
            cursor.moveToPosition(-1)
            while (cursor.moveToNext()) batchRows.add(provider.getDeviceData(cursor, snapshot))

            val singleRows = mutableListOf<DeviceRawData>()
            cursor.moveToPosition(-1)
            while (cursor.moveToNext()) singleRows.add(provider.getDeviceData(cursor, null))

            assertEquals("Batch and single-row DTOs must match 100% with retired equipment", singleRows, batchRows)
            assertEquals(listOf(sportAName), batchRows[0].linkedSportTypes)
            assertEquals(emptyList<String>(), batchRows[1].linkedSportTypes)
            cursor.close()
        } finally {
            eqDb.close()
            com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager.resetForTesting()
        }
    }
}
