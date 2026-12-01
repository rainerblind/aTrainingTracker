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

import android.app.Application
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [DeviceDataRepository.getPairedExternalDevices] and external-only
 * [DeviceDataRepository.reconcilePairedDevices] protection (REQ-SET-083, REQ-SET-084.5, ATT-9931).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceDataRepositoryQuotaTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockApp: Application
    private lateinit var mockDbManager: DevicesDatabaseManager

    @Before
    fun setUp() {
        DeviceDataRepository.resetForTesting()
        mockApp = mockk(relaxed = true)
        mockDbManager = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDbManager
    }

    @After
    fun tearDown() {
        DeviceDataRepository.resetForTesting()
        unmockkAll()
    }

    private fun sampleDevice(
        id: Long,
        protocol: Protocol,
        deviceType: DeviceType,
        isPaired: Boolean = true
    ) = DeviceUiData(
        id = id,
        protocol = protocol,
        deviceType = deviceType,
        lastSeen = null,
        manufacturer = "Test",
        deviceName = "Device $id",
        isPaired = isPaired,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        linkedSportTypes = emptyList(),
        deviceTypeIconRes = 0,
        batteryStatusIconRes = 0,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = false,
        mainValue = null,
        allValues = null,
        isNewlyDiscovered = false
    )

    @Suppress("UNCHECKED_CAST")
    private fun seedAllDevices(repo: DeviceDataRepository, devices: List<DeviceUiData>) {
        val field = DeviceDataRepository::class.java.getDeclaredField("_allDevices")
        field.isAccessible = true
        val flow = field.get(repo) as MutableStateFlow<List<DeviceUiData>>
        flow.value = devices
    }

    @Test
    fun testGetPairedExternalDevices_filtersStrictlyToPairedBleAndAntPlus_TST_SET_083() {
        val repo = DeviceDataRepository(mockApp, ioDispatcher = testDispatcher, mainDispatcher = testDispatcher)
        val devices = listOf(
            sampleDevice(1L, Protocol.SMARTPHONE, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true),
            sampleDevice(2L, Protocol.SMARTPHONE, DeviceType.ATT_FUSED, isPaired = true),
            sampleDevice(3L, Protocol.SMARTPHONE, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true),
            sampleDevice(4L, Protocol.BLUETOOTH_LE, DeviceType.HRM, isPaired = true),
            sampleDevice(5L, Protocol.ANT_PLUS, DeviceType.BIKE_SPEED_AND_CADENCE, isPaired = true),
            sampleDevice(6L, Protocol.BLUETOOTH_LE, DeviceType.BIKE_POWER, isPaired = false)
        )
        seedAllDevices(repo, devices)

        val pairedExternal = repo.getPairedExternalDevices()
        assertEquals(listOf(4L, 5L), pairedExternal.map { it.id })
    }

    @Test
    fun testReconcilePairedDevices_neverUnpairsInternalSmartphoneSensors_TST_SET_084() = runTest(testDispatcher) {
        val repo = spyk(DeviceDataRepository(mockApp, ioDispatcher = testDispatcher, mainDispatcher = testDispatcher))
        coEvery { repo.updateDevice(any()) } returns Unit

        val devices = listOf(
            sampleDevice(1L, Protocol.SMARTPHONE, DeviceType.SPEED_AND_LOCATION_GPS, isPaired = true),
            sampleDevice(2L, Protocol.SMARTPHONE, DeviceType.ATT_FUSED, isPaired = true),
            sampleDevice(3L, Protocol.SMARTPHONE, DeviceType.ALTITUDE_FROM_PRESSURE, isPaired = true),
            sampleDevice(4L, Protocol.BLUETOOTH_LE, DeviceType.HRM, isPaired = true),
            sampleDevice(5L, Protocol.ANT_PLUS, DeviceType.BIKE_POWER, isPaired = true),
            sampleDevice(6L, Protocol.BLUETOOTH_LE, DeviceType.BIKE_RADAR, isPaired = true)
        )
        seedAllDevices(repo, devices)

        // Keep ONLY external sensor 4L; internal sensors 1L, 2L, 3L are NOT in keepDeviceIds
        repo.reconcilePairedDevices(setOf(4L))

        // Unselected external sensors (5L, 6L) MUST be unpaired
        coVerify(exactly = 1) { repo.updateDevice(match { it.id == 5L && !it.isPaired }) }
        coVerify(exactly = 1) { repo.updateDevice(match { it.id == 6L && !it.isPaired }) }

        // Kept external (4L) AND all internal smartphone sensors (1L, 2L, 3L) MUST NEVER be unpaired
        coVerify(exactly = 0) { repo.updateDevice(match { it.id == 1L }) }
        coVerify(exactly = 0) { repo.updateDevice(match { it.id == 2L }) }
        coVerify(exactly = 0) { repo.updateDevice(match { it.id == 3L }) }
        coVerify(exactly = 0) { repo.updateDevice(match { it.id == 4L }) }
    }
}
