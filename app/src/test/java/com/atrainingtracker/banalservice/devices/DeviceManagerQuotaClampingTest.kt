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

import android.app.Application
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.hardware.SensorManager
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests verifying defense-in-depth Free-tier hardware connection clamping
 * in [DeviceManager.startSearchForPairedDevices] (REQ-SET-084.7, TST-SET-084.12).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceManagerQuotaClampingTest {

    private lateinit var mockBanalService: BANALService
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockAndroidSensorManager: SensorManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private lateinit var mockProFeatureManager: ProFeatureManager
    private val isProActiveFlow = MutableStateFlow(false)

    @Before
    fun setUp() {
        DeviceDataRepository.resetForTesting()

        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false
        every { TrainingApplication.getNumberOfSearchTries() } returns 3

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        mockDevicesDbManager = mockk(relaxed = true)
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        val mockCursor = mockk<Cursor>(relaxed = true)
        every { mockCursor.moveToNext() } returns false
        every { mockDb.query(any(), any(), any(), any(), any(), any(), any()) } returns mockCursor
        every { mockDevicesDbManager.database } returns mockDb

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockProFeatureManager = mockk(relaxed = true)
        every { mockProFeatureManager.isProActive } returns isProActiveFlow
        mockkObject(ProFeatureManager.Companion)
        every { ProFeatureManager.getInstance(any()) } returns mockProFeatureManager

        mockLocationManager = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockAndroidSensorManager = mockk(relaxed = true)
        every { mockAndroidSensorManager.getDefaultSensor(any()) } returns null

        mockBanalService = mockk(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockBanalService.getSystemService(Context.SENSOR_SERVICE) } returns mockAndroidSensorManager
        every { mockBanalService.packageName } returns "com.atrainingtracker"
        every { mockBanalService.userSelectedBSportType } returns null

        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
    }

    @After
    fun tearDown() {
        unmockkAll()
        DeviceDataRepository.resetForTesting()
        SensorQuotaReconciliationManager.setInstanceForTesting(null)
        ProFeatureManager.setInstanceForTesting(null)
    }

    private fun addMockDeviceToQueue(deviceManager: DeviceManager, id: Long, name: String) {
        val dev = mockk<MyRemoteDevice>(relaxed = true)
        every { dev.deviceId } returns id
        every { dev.name } returns name
        every { dev.deviceType } returns DeviceType.HRM
        deviceManager.searchQueue.add(dev)
    }

    @Test
    fun testStartSearchForPairedDevices_clampsSearchQueueToOne_whenFreeTier_TST_SET_084_12() {
        isProActiveFlow.value = false
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        // Seed 4 external devices into the search queue
        addMockDeviceToQueue(deviceManager, 1L, "Device 1")
        addMockDeviceToQueue(deviceManager, 2L, "Device 2")
        addMockDeviceToQueue(deviceManager, 3L, "Device 3")
        addMockDeviceToQueue(deviceManager, 4L, "Device 4")

        assertEquals(4, deviceManager.searchQueue.size)

        deviceManager.startSearchForPairedDevices()

        // Total active search items clamped to MAX_FREE_EXTERNAL_PAIRED_DEVICES (1) on Free tier
        val totalActiveDevices = (if (deviceManager.currentlySearchingForRemoteDevice != null) 1 else 0) + deviceManager.searchQueue.size
        assertEquals(1, SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES)
        assertEquals(SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES, totalActiveDevices)
        assertEquals(SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES, deviceManager.mMyRemoteDeviceTries.size)
    }

    @Test
    fun testStartSearchForPairedDevices_doesNotClampSearchQueue_whenProTier_TST_SET_084_12() {
        isProActiveFlow.value = true
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        // Seed 4 external devices into the search queue
        addMockDeviceToQueue(deviceManager, 1L, "Device 1")
        addMockDeviceToQueue(deviceManager, 2L, "Device 2")
        addMockDeviceToQueue(deviceManager, 3L, "Device 3")
        addMockDeviceToQueue(deviceManager, 4L, "Device 4")

        assertEquals(4, deviceManager.searchQueue.size)

        deviceManager.startSearchForPairedDevices()

        // Total active search items retains all 4 devices on Pro tier
        val totalActiveDevices = (if (deviceManager.currentlySearchingForRemoteDevice != null) 1 else 0) + deviceManager.searchQueue.size
        assertEquals(4, totalActiveDevices)
        assertEquals(4, deviceManager.mMyRemoteDeviceTries.size)
    }

    @Test
    fun testPairingChanged_clampsSecondRemoteDevice_whenFreeTier_TST_SET_084_12() {
        isProActiveFlow.value = false
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        // Pre-populate 1 active external remote device in mMyRemoteDevices
        val remoteDevicesField = DeviceManager::class.java.getDeclaredField("mMyRemoteDevices")
        remoteDevicesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val remoteMap = remoteDevicesField.get(deviceManager) as MutableMap<Long, MyRemoteDevice>
        val existingRemote = mockk<MyRemoteDevice>(relaxed = true)
        every { existingRemote.deviceId } returns 10L
        remoteMap[10L] = existingRemote

        // Attempt to pair a 2nd external remote device (id=20L) via pairingChanged
        every { mockDevicesDbManager.getProtocol(20L) } returns com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE
        every { mockDevicesDbManager.getDeviceType(20L) } returns DeviceType.BIKE_POWER
        every { mockDevicesDbManager.getBluetoothMACAddress(20L) } returns "AA:BB:CC:DD:EE:20"

        val pairingChangedMethod = DeviceManager::class.java.getDeclaredMethod("pairingChanged", Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        pairingChangedMethod.isAccessible = true
        pairingChangedMethod.invoke(deviceManager, 20L, true)

        // Second remote device must be clamped on Free tier (size stays 1)
        assertEquals(1, remoteMap.size)
        assertEquals(true, remoteMap.containsKey(10L))
        assertEquals(false, remoteMap.containsKey(20L))
    }

    /**
     * ERR-04 (ATT-10131): Verifies isFreeTierQuotaRestricted logs a warning and fails open on
     * RuntimeException (preserving athlete sensor access) while never swallowing JVM Errors.
     */
    @Test
    fun testIsFreeTierQuotaRestricted_logsOnRuntimeExceptionAndPropagatesJvmError_err04() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)

        every { ProFeatureManager.getInstance(any()) } throws IllegalStateException("billing store unavailable")
        assertEquals(
            "RuntimeException must fail open to protect athlete sensor access",
            false,
            deviceManager.isFreeTierQuotaRestricted()
        )
        io.mockk.verify(atLeast = 1) {
            Log.w("DeviceManager", match<String> { it.contains("ProFeatureManager") && it.contains("IllegalStateException") })
        }

        every { ProFeatureManager.getInstance(any()) } throws LinkageError("simulated linkage error")
        var caughtError: LinkageError? = null
        try {
            deviceManager.isFreeTierQuotaRestricted()
        } catch (e: LinkageError) {
            caughtError = e
        }
        org.junit.Assert.assertNotNull("JVM Error (LinkageError) must propagate and never be swallowed", caughtError)
    }

    @Test
    @Tst("TST-CON-077.2")
    fun testStartSearchForPairedDevices_hrmScoped_freeTierIdleAndActiveSearchRace_tstCon077_2() {
        isProActiveFlow.value = false
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.READY

        val registry = mockk<DeviceRegistryGateway>(relaxed = true)
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE) } returns listOf(
            PairedRemoteDeviceRecord(101L, true, DeviceType.BIKE_SPEED, 0, "AA:BB:CC:DD:EE:01"),
            PairedRemoteDeviceRecord(102L, true, DeviceType.HRM, 0, "AA:BB:CC:DD:EE:02")
        )
        every { registry.getPairedRemoteDeviceRecords(com.atrainingtracker.banalservice.Protocol.ANT_PLUS) } returns emptyList()

        val dm = io.mockk.spyk(DeviceManager(mockBanalService, mockSensorManager, registry))
        val hrm = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 102L; every { deviceType } returns DeviceType.HRM
            every { isReceivingData } returns false; every { isSearching } returns false
        }
        every { dm.createNewBluetoothLEDevice(102L, DeviceType.HRM, "AA:BB:CC:DD:EE:02") } answers {
            dm.getMyRemoteDevicesForTesting()[102L] = hrm; dm.searchQueue.addFirst(hrm); hrm
        }

        // 1. Idle Free-tier HRM search: bike sensor ordered first must NOT consume the 1 Free-tier slot
        dm.startSearchForPairedDevices(DeviceType.HRM)
        io.mockk.verify(exactly = 0) { dm.createNewBluetoothLEDevice(101L, any(), any()) }
        io.mockk.verify(exactly = 1) { dm.createNewBluetoothLEDevice(102L, DeviceType.HRM, "AA:BB:CC:DD:EE:02") }
        assertEquals(hrm, dm.currentlySearchingForRemoteDevice)

        // 2. Active-search Free-tier race: unconnected BIKE_SPEED in mMyRemoteDevices must NOT block HRM creation
        dm.setCurrentlySearchingForTesting(null)
        dm.searchQueue.clear()
        dm.getMyRemoteDevicesForTesting().clear()
        val bikeSearching = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 101L; every { deviceType } returns DeviceType.BIKE_SPEED
            every { isReceivingData } returns false; every { hasConnectedInSession() } returns false
        }
        dm.getMyRemoteDevicesForTesting()[101L] = bikeSearching
        dm.setCurrentlySearchingForTesting(bikeSearching)
        dm.getMyRemoteDeviceTriesForTesting()[bikeSearching] = 3

        dm.startSearchForPairedDevices(DeviceType.HRM)
        io.mockk.verify(exactly = 2) { dm.createNewBluetoothLEDevice(102L, DeviceType.HRM, "AA:BB:CC:DD:EE:02") }
        assertEquals(1, dm.getMyRemoteDeviceTriesForTesting()[bikeSearching])
        assertEquals(hrm, dm.searchQueue.peekFirst())

        // 3. Actively connected bike sensor (isReceivingData == true) STILL enforces Free-tier 1-active-sensor cap
        dm.setCurrentlySearchingForTesting(null)
        dm.searchQueue.clear()
        dm.getMyRemoteDevicesForTesting().clear()
        val activeBike = mockk<MyRemoteDevice>(relaxed = true).apply {
            every { deviceId } returns 101L; every { deviceType } returns DeviceType.BIKE_SPEED
            every { isReceivingData } returns true; every { hasConnectedInSession() } returns true
        }
        dm.getMyRemoteDevicesForTesting()[101L] = activeBike

        dm.startSearchForPairedDevices(DeviceType.HRM)
        io.mockk.verify(exactly = 2) { dm.createNewBluetoothLEDevice(102L, DeviceType.HRM, "AA:BB:CC:DD:EE:02") }
        dm.shutDown()
    }
}
