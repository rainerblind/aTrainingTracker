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
import android.content.Intent
import android.database.Cursor
import android.util.Log
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Verifies off-Main `deleteDevice()` cascade + `EquipmentRepository` notification and atomic
 * `_allDevices.update` under concurrent battery & DB refresh updates
 * (`REQ-SET-147.1`, `TST-SET-147.1`, `ATT-10115`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceDataRepositoryDeletionAndAtomicityTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApplication: Application
    private lateinit var mockDevicesDb: DevicesDatabaseManager
    private lateinit var mockEquipmentDb: EquipmentDbHelper
    private lateinit var mockDiscovery: EquipmentAndSportTypeDiscoveryManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        DeviceDataRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockApplication = mockk(relaxed = true)
        every { mockApplication.packageName } returns "com.atrainingtracker.trainingtracker"

        mockDevicesDb = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        mockDiscovery = mockk(relaxed = true)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)

        mockEquipmentDb = mockk(relaxed = true)
        every { mockEquipmentDb.getLinkedEquipmentFromDeviceId(any()) } returns emptyList()
        every { mockEquipmentDb.getEquipment(any()) } returns emptyList()
        every { mockEquipmentDb.removeAllLinksForDevice(any()) } returns 1
        every { mockEquipmentDb.getAllEquipmentIdByName() } returns emptyMap()
        every { mockEquipmentDb.getAllLinkedEquipmentByDeviceId() } returns emptyMap()
        every { mockEquipmentDb.getAllDeviceWheelPositionsByEquipmentId() } returns emptyMap()
        EquipmentDbHelper.resetForTesting(mockEquipmentDb)

        mockkConstructor(RawDeviceDataProvider::class)
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }
    }

    @After
    fun tearDown() {
        DeviceDataRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testDeleteDevice_runsOffMainRemovesEquipmentLinksAndNotifiesEquipmentRepository() = runTest(testDispatcher) {
        val repository = DeviceDataRepository(mockApplication, testDispatcher)
        DeviceDataRepository.resetForTesting(repository)
        testDispatcher.scheduler.advanceUntilIdle()

        val linkChangedDeferred = async { EquipmentRepository.equipmentLinksChanged.first() }
        testDispatcher.scheduler.runCurrent()

        repository.deleteDevice(77L)

        // Zero synchronous DB work happened on caller thread before dispatcher runs
        verify(exactly = 0) { mockDevicesDb.getBluetoothMACAddress(77L) }
        verify(exactly = 0) { mockDevicesDb.deleteDevice(77L) }
        verify(exactly = 0) { mockEquipmentDb.removeAllLinksForDevice(77L) }

        testDispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 1) { mockDevicesDb.getBluetoothMACAddress(77L) }
        verify(exactly = 1) { mockEquipmentDb.removeAllLinksForDevice(77L) }
        verify(exactly = 1) { mockDevicesDb.deleteDevice(77L) }
        assertNull("deleteDevice must broadcast null deviceId equipmentLinksChanged refresh", linkChangedDeferred.await())
    }

    @Test
    @Tst("TST-SET-147.1")
    fun testConcurrentBatteryUpdateAndDeviceRefresh_preserveBothMutationsAtomically() = runTest(testDispatcher) {
        val raw1 = DeviceRawData(
            id = 1L, protocol = Protocol.BLUETOOTH_LE, deviceType = DeviceType.HRM,
            lastSeen = "Now", batteryPercentage = 80, manufacturer = "Polar",
            deviceName = "H10", isPaired = true, calibrationValue = null,
            linkedEquipment = emptyList(), availableEquipment = emptyList(),
            powerFeaturesFlags = null, linkedSportTypes = emptyList()
        )
        val raw2 = raw1.copy(id = 2L, deviceName = "Cadence", batteryPercentage = 70)
        val raw2Updated = raw2.copy(linkedEquipment = listOf("Road Bike"))

        val listCursor = mockk<Cursor>(relaxed = true)
        var idx = -1
        every { listCursor.moveToFirst() } answers { idx = 0; true }
        every { listCursor.moveToNext() } answers { idx++; idx < 2 }
        every { mockDevicesDb.getCursorForAllDevices() } returns listCursor
        every { anyConstructed<RawDeviceDataProvider>().getDeviceData(listCursor, any()) } answers {
            if (idx == 0) raw1 else raw2
        }

        val singleCursor = mockk<Cursor>(relaxed = true)
        every { singleCursor.moveToFirst() } returns true
        every { mockDevicesDb.getDeviceCursor(2L) } returns singleCursor
        every { anyConstructed<RawDeviceDataProvider>().getDeviceData(singleCursor) } returns raw2Updated

        val repository = DeviceDataRepository(mockApplication, testDispatcher)
        DeviceDataRepository.resetForTesting(repository)
        testDispatcher.scheduler.advanceUntilIdle()

        // Interleave battery update for device 1 with DB refresh for device 2
        DeviceDataRepository.notifyBatteryUpdated(1L, 33)
        EquipmentRepository.notifyEquipmentLinksChanged(2L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(33, repository.getDeviceById(1L)?.batteryPercentage)
        assertEquals(listOf("Road Bike"), repository.getDeviceById(2L)?.linkedEquipment)
    }
}
