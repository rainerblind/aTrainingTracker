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
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.hardware.SensorManager
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEHeartRateDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying defensive sensor teardown and unregistration in DeviceManager (REQ-UI-349, TST-UI-309.4).
 */
class DeviceManagerTeardownTest {

    private lateinit var mockBanalService: BANALService
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockAndroidSensorManager: SensorManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        mockDevicesDbManager = mockk(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockLocationManager = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockAndroidSensorManager = mockk(relaxed = true)
        every { mockAndroidSensorManager.getDefaultSensor(any()) } returns null

        mockBanalService = mockk(relaxed = true)
        every { mockBanalService.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockBanalService.getSystemService(Context.SENSOR_SERVICE) } returns mockAndroidSensorManager
        every { mockBanalService.packageName } returns "com.atrainingtracker"

        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
    }

    @After
    fun tearDown() {
        try {
            unmockkAll()
        } catch (e: RuntimeException) {
            System.err.println("Ignored MockK teardown exception: ${e.message}")
        }
    }

    /**
     * TST-UI-309.4: DeviceManager.removeAndStopRemoteDevice executes defensively
     * without throwing NullPointerException when device is not in mMyRemoteDevices.
     */
    @Test
    @Tst("TST-UI-309")
    fun testRemoveAndStopRemoteDevice_safeWhenDeviceNotRegistered() {
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager)
        var teardownCompleted = false

        // Act: invoking removeAndStopRemoteDevice for an unmapped device ID must execute gracefully without NPE
        deviceManager.removeAndStopRemoteDevice(99999L)
        deviceManager.removeAndStopRemoteDevice(99999L) { teardownCompleted = true }

        assertTrue("Teardown callback must run immediately when device is not registered", teardownCompleted)
        assertTrue("Remote device map must remain empty", deviceManager.getMyRemoteDevicesForTesting().isEmpty())
    }

    /**
     * TST-TRK-039.4: createPairedRemoteDevices queries paired remote devices via DeviceDataRepository (REQ-TRK-039.5, REQ-TRK-066.3).
     */
    @Test
    fun testCreatePairedRemoteDevices_delegatesToRepository() {
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        val deviceManager = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        deviceManager.createPairedRemoteDevices(Protocol.BLUETOOTH_LE)

        verify(exactly = 1) { mockRepo.getPairedRemoteDeviceRecords(Protocol.BLUETOOTH_LE) }
    }

    /**
     * TST-CON-050.1: POLAR_LIVE_IMU_CHANGED tears down existing BTLEHeartRateDevice and waits
     * for its GATT close completion callback before creating/searching the replacement PolarOnlineStreamingBridge,
     * preserving RrBeatSource wiring and < API 33 fallback.
     */
    @Test
    fun testPolarLiveImuChanged_waitsForGattTeardownCompletionBeforeCreatingReplacement() {
        val deviceId = 42L
        val mac = "24:AC:AC:24:82:56"
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.isPaired(deviceId) } returns true
        every { mockRepo.getProtocol(deviceId) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(deviceId) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac
        every { mockRepo.isPolarLiveImuBridgeEligible(deviceId, mac) } returns true
        every { TrainingApplication.getNumberOfSearchTries() } returns 3

        mockkConstructor(PolarOnlineStreamingBridge::class)
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceId } returns deviceId
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceType } returns DeviceType.HRM
        every { anyConstructed<PolarOnlineStreamingBridge>().startSearching() } just Runs
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown() } just Runs
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown(any()) } just Runs

        val deviceManager = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        deviceManager.setSdkIntForTesting(34)

        val oldBtleDevice = mockk<BTLEHeartRateDevice>(relaxed = true)
        every { oldBtleDevice.deviceId } returns deviceId
        val teardownCallbackSlot = slot<Runnable>()
        every { oldBtleDevice.shutDown(capture(teardownCallbackSlot)) } just Runs
        deviceManager.mMyRemoteDevices[deviceId] = oldBtleDevice

        val toggleIntent = mockk<Intent>(relaxed = true)
        every { toggleIntent.hasExtra(BANALService.DEVICE_ID) } returns true
        every { toggleIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
        every { toggleIntent.getBooleanExtra(BANALService.POLAR_LIVE_IMU_ENABLED, false) } returns true

        deviceManager.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, toggleIntent)

        // Old device removed & shutDown(callback) invoked, but replacement NOT created until callback runs
        verify(exactly = 1) { oldBtleDevice.shutDown(any()) }
        assertFalse(deviceManager.mMyRemoteDevices.containsKey(deviceId))
        verify(exactly = 0) { anyConstructed<PolarOnlineStreamingBridge>().startSearching() }

        // Complete async GATT close -> replacement bridge is created and searched
        teardownCallbackSlot.captured.run()
        val replacement = deviceManager.mMyRemoteDevices[deviceId]
        assertTrue(replacement is PolarOnlineStreamingBridge)
        verify(exactly = 1) { anyConstructed<PolarOnlineStreamingBridge>().startSearching() }

        deviceManager.shutDown()
    }

    /**
     * TST-CON-050.1: Below API 33, toggling polarLiveImuEnabled keeps BTLEHeartRateDevice fallback
     * without tearing down or creating PolarOnlineStreamingBridge.
     */
    @Test
    fun testPolarLiveImuChanged_belowApi33KeepsBtleHeartRateFallback() {
        val deviceId = 43L
        val mac = "24:AC:AC:25:0F:A6"
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.isPaired(deviceId) } returns true
        every { mockRepo.getProtocol(deviceId) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(deviceId) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac
        every { mockRepo.isPolarLiveImuBridgeEligible(deviceId, mac) } returns true

        val deviceManager = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        deviceManager.setSdkIntForTesting(32)

        val oldBtleDevice = mockk<BTLEHeartRateDevice>(relaxed = true)
        deviceManager.mMyRemoteDevices[deviceId] = oldBtleDevice

        val toggleIntent = mockk<Intent>(relaxed = true)
        every { toggleIntent.hasExtra(BANALService.DEVICE_ID) } returns true
        every { toggleIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
        every { toggleIntent.getBooleanExtra(BANALService.POLAR_LIVE_IMU_ENABLED, false) } returns true

        deviceManager.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, toggleIntent)

        verify(exactly = 0) { oldBtleDevice.shutDown(any()) }
        assertSame(oldBtleDevice, deviceManager.mMyRemoteDevices[deviceId])
    }

    /**
     * TST-CON-050.1 (Bounce 1/3 heal): Rapid follow-up POLAR_LIVE_IMU_CHANGED while GATT teardown
     * is still in flight must NOT bypass the teardown wait; replacement uses the latest state only
     * once the active teardown completes.
     */
    @Test
    fun testPolarLiveImuChanged_rapidToggleWaitsForActiveTeardownAndUsesLatestState() {
        val deviceId = 44L
        val mac = "24:AC:AC:24:82:57"
        var bridgeEligibleInRepo = true
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.isPaired(deviceId) } returns true
        every { mockRepo.getProtocol(deviceId) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(deviceId) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac
        every { mockRepo.isPolarLiveImuBridgeEligible(deviceId, mac) } answers { bridgeEligibleInRepo }
        every { TrainingApplication.getNumberOfSearchTries() } returns 3

        mockkConstructor(BTLEHeartRateDevice::class)
        every { anyConstructed<BTLEHeartRateDevice>().deviceId } returns deviceId
        every { anyConstructed<BTLEHeartRateDevice>().deviceType } returns DeviceType.HRM
        every { anyConstructed<BTLEHeartRateDevice>().startSearching() } just Runs
        every { anyConstructed<BTLEHeartRateDevice>().shutDown() } just Runs

        val deviceManager = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        deviceManager.setSdkIntForTesting(34)

        val oldBtleDevice = mockk<BTLEHeartRateDevice>(relaxed = true)
        every { oldBtleDevice.deviceId } returns deviceId
        val teardownCallbackSlot = slot<Runnable>()
        every { oldBtleDevice.shutDown(capture(teardownCallbackSlot)) } just Runs
        deviceManager.mMyRemoteDevices[deviceId] = oldBtleDevice

        val enableIntent = mockk<Intent>(relaxed = true)
        every { enableIntent.hasExtra(BANALService.DEVICE_ID) } returns true
        every { enableIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
        every { enableIntent.getBooleanExtra(BANALService.POLAR_LIVE_IMU_ENABLED, false) } returns true

        val disableIntent = mockk<Intent>(relaxed = true)
        every { disableIntent.hasExtra(BANALService.DEVICE_ID) } returns true
        every { disableIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
        every { disableIntent.getBooleanExtra(BANALService.POLAR_LIVE_IMU_ENABLED, false) } returns false

        // 1. Toggle true -> starts async teardown
        deviceManager.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, enableIntent)
        assertFalse(deviceManager.mMyRemoteDevices.containsKey(deviceId))

        // 2. Rapidly toggle back to false BEFORE teardown callback completes
        bridgeEligibleInRepo = false
        deviceManager.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, disableIntent)
        assertFalse(
            "Replacement must NOT be created while active GATT teardown is still pending",
            deviceManager.mMyRemoteDevices.containsKey(deviceId)
        )
        verify(exactly = 0) { anyConstructed<BTLEHeartRateDevice>().startSearching() }

        // 3. Teardown finishes -> recreates BTLEHeartRateDevice (latest state) and starts searching
        teardownCallbackSlot.captured.run()
        assertTrue(deviceManager.mMyRemoteDevices[deviceId] is BTLEHeartRateDevice)
        verify(exactly = 1) { anyConstructed<BTLEHeartRateDevice>().startSearching() }

        deviceManager.shutDown()
    }

    // REQ-CON-054.1 / TST-CON-054.1
    @Test
    fun testPairingChangedUnpair_whenAbsentFromRemoteDevices_forceDisconnectsPolarSession_TST_CON_054_1() {
        val deviceId = 77L
        val mac = "24:AC:AC:24:82:56"
        val polarId = "24825632"
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac

        val mockPolarApi = mockk<com.polar.sdk.api.PolarBleApi>(relaxed = true)
        com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockPolarApi }
        try {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.acquirePersistentSession(
                mockBanalService,
                polarId,
                mac,
                mockk(relaxed = true)
            )
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(com.polar.sdk.api.model.PolarDeviceInfo(polarId, mac, -55, "Polar Sense $polarId", true))

            val deviceManager = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
            assertFalse(deviceManager.mMyRemoteDevices.containsKey(deviceId))

            val pairingChangedField = DeviceManager::class.java.getDeclaredField("mPairingChangedReceiver")
            pairingChangedField.isAccessible = true
            val receiver = pairingChangedField.get(deviceManager) as android.content.BroadcastReceiver

            val unpairIntent = mockk<Intent>(relaxed = true)
            every { unpairIntent.hasExtra(BANALService.PAIRED) } returns true
            every { unpairIntent.hasExtra(BANALService.DEVICE_ID) } returns true
            every { unpairIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
            every { unpairIntent.getBooleanExtra(BANALService.PAIRED, true) } returns false

            receiver.onReceive(mockBanalService, unpairIntent)

            verify(exactly = 1) { mockPolarApi.disconnectFromDevice(mac) }
            verify(exactly = 1) { mockPolarApi.disconnectFromDevice(polarId) }
            assertFalse(com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.isDeviceConnected(polarId))
            deviceManager.shutDown()
        } finally {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator.resetForTesting()
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-147.1")
    fun testConcurrentShutdownDuringOffMainRemoteCreation_noLeakedDeviceAndShutsDownLateDevice() {
        val deviceId = 88L
        val mac = "AA:BB:CC:DD:EE:88"
        val enteredCreation = java.util.concurrent.CountDownLatch(1)
        val allowFinishCreation = java.util.concurrent.CountDownLatch(1)
        val taskFinished = java.util.concurrent.CountDownLatch(1)

        val mockRepo = mockk<DeviceRegistryGateway>(relaxed = true)
        every { mockRepo.getSpeedAndLocationGPSDeviceId() } returns 1L
        every { mockRepo.getSpeedAndLocationGoogleFusedDeviceId() } returns 2L
        every { mockRepo.getAttFusedDeviceId() } returns 3L
        every { mockRepo.getProtocol(deviceId) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(deviceId) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac
        every { mockRepo.isPolarLiveImuBridgeEligible(any(), any()) } answers {
            enteredCreation.countDown()
            allowFinishCreation.await(5, java.util.concurrent.TimeUnit.SECONDS)
            false
        }
        every { TrainingApplication.getNumberOfSearchTries() } returns 2

        mockkConstructor(BTLEHeartRateDevice::class)
        every { anyConstructed<BTLEHeartRateDevice>().deviceId } returns deviceId
        every { anyConstructed<BTLEHeartRateDevice>().deviceType } returns DeviceType.HRM
        every { anyConstructed<BTLEHeartRateDevice>().startSearching() } just Runs
        every { anyConstructed<BTLEHeartRateDevice>().shutDown() } just Runs

        val bgExec = java.util.concurrent.Executors.newSingleThreadExecutor()
        val trackedExec = java.util.concurrent.Executor { r ->
            bgExec.execute {
                try {
                    r.run()
                } finally {
                    if (enteredCreation.count == 0L) taskFinished.countDown()
                }
            }
        }
        try {
            val dm = DeviceManager(mockBanalService, mockSensorManager, mockRepo, trackedExec, java.util.concurrent.Executor(Runnable::run))
            dm.setSdkIntForTesting(android.os.Build.VERSION_CODES.TIRAMISU)
            val receiverField = DeviceManager::class.java.getDeclaredField("mPairingChangedReceiver").apply { isAccessible = true }
            val receiver = receiverField.get(dm) as android.content.BroadcastReceiver
            val pairIntent = mockk<Intent>(relaxed = true)
            every { pairIntent.hasExtra(BANALService.PAIRED) } returns true
            every { pairIntent.hasExtra(BANALService.DEVICE_ID) } returns true
            every { pairIntent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId
            every { pairIntent.getBooleanExtra(BANALService.PAIRED, true) } returns true

            receiver.onReceive(mockBanalService, pairIntent)
            assertTrue("Background DB thread must enter remote device creation", enteredCreation.await(5, java.util.concurrent.TimeUnit.SECONDS))

            // Concurrent shutDown() while off-main remote creation is in flight
            dm.shutDown()
            allowFinishCreation.countDown()
            assertTrue("Background creation task must finish cleanly", taskFinished.await(5, java.util.concurrent.TimeUnit.SECONDS))

            assertTrue("mMyRemoteDevices must be empty after concurrent shutDown()", dm.mMyRemoteDevices.isEmpty())
            assertTrue("mSearchQueue must be empty after concurrent shutDown()", dm.searchQueue.isEmpty())
            verify(atLeast = 1) { anyConstructed<BTLEHeartRateDevice>().shutDown() }
            verify(exactly = 0) { anyConstructed<BTLEHeartRateDevice>().startSearching() }
        } finally {
            bgExec.shutdownNow()
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-073.4")
    fun lateCallbacksAfterShutDown_instantiateZeroDevicesAndSynchronizeLocationTeardown_tstCon073_4() {
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.getProtocol(901L) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(901L) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(901L) } returns "AA:BB:CC:DD:EE:99"
        every { mockRepo.getPairedRemoteDeviceRecords(any()) } returns listOf(
            PairedRemoteDeviceRecord(901L, true, DeviceType.HRM, 0, "AA:BB:CC:DD:EE:99")
        )

        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        val mockGps = mockk<SpeedAndLocationDevice>(relaxed = true)
        val mockFused = mockk<SpeedAndLocationDevice>(relaxed = true)
        val mockAttFused = mockk<AttFusedDevice>(relaxed = true)
        dm.mSpeedAndLocationDevice_GPS = mockGps
        dm.mSpeedAndLocationDevice_GoogleFused = mockFused
        dm.mAttFusedDevice = mockAttFused

        // shutDown() shuts down every location device exactly once (disjoint synchronized(this) snapshot, zero double-shutdown)
        dm.shutDown()
        verify(exactly = 1) { mockGps.shutDown() }
        verify(exactly = 1) { mockFused.shutDown() }
        verify(exactly = 1) { mockAttFused.shutDown() }
        assertTrue(dm.mSpeedAndLocationDevice_GPS == null && dm.mSpeedAndLocationDevice_GoogleFused == null && dm.mAttFusedDevice == null)

        // Post-shutDown() entry points must return early with 0 new remote devices and 0 discovery/search starts
        assertTrue(dm.createRemoteDevice(901L) == null)
        assertTrue(dm.createNewANTDevice(902L, DeviceType.HRM, 1234) == null)
        assertTrue(dm.createNewBluetoothLEDevice(903L, DeviceType.HRM, "AA:BB:CC:DD:EE:98") == null)
        dm.createPairedRemoteDevices(Protocol.BLUETOOTH_LE)
        dm.startSearchForNewRemoteDevices(Protocol.BLUETOOTH_LE, DeviceType.HRM)
        dm.mBTSearchInterface.onNewDeviceFound(DeviceType.HRM, "AA:BB:CC:DD:EE:97", "Late", "Polar", 90)
        dm.mANTAsyncSearchEngineInterface.onNewDeviceFound(DeviceType.HRM, 4321, "LateANT", true, "Garmin", 80)

        assertTrue("Zero remote devices may be created after shutDown()", dm.mMyRemoteDevices.isEmpty())
        assertTrue("Zero discovery engines may be started after shutDown()", !dm.isSearchingForNewRemoteDevices)
        verify(exactly = 0) { mockRepo.getPairedRemoteDeviceRecords(any()) }
        verify(exactly = 0) { mockRepo.insertNewBluetoothDeviceIntoDB(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { mockRepo.insertNewAntDeviceIntoDB(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-155.2")
    fun testCreateNewBluetoothLEDevice_verityPpiAndImuBridgeSelectionMatrix_tstSet155_2() {
        val mac = "24:AC:AC:25:10:01"
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        mockkConstructor(PolarOnlineStreamingBridge::class)
        mockkConstructor(BTLEHeartRateDevice::class)
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceId } returns 501L
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceType } returns DeviceType.HRM
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown() } just Runs
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown(any()) } just Runs
        every { anyConstructed<BTLEHeartRateDevice>().deviceId } returns 502L
        every { anyConstructed<BTLEHeartRateDevice>().deviceType } returns DeviceType.HRM
        every { anyConstructed<BTLEHeartRateDevice>().shutDown() } just Runs

        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        dm.setSdkIntForTesting(34)

        // 1. Verity default (ppi=true, imu=false) on API 34 -> PolarOnlineStreamingBridge
        every { mockRepo.isPolarLiveImuBridgeEligible(501L, mac) } returns true
        every { mockRepo.isPolarLiveImuEnabled(501L) } returns false
        every { mockRepo.isPolarPpiEnabled(501L) } returns true
        assertTrue(dm.createNewBluetoothLEDevice(501L, DeviceType.HRM, mac) is PolarOnlineStreamingBridge)

        // 2. Verity both off (ppi=false, imu=false) on API 34 -> BTLEHeartRateDevice
        every { mockRepo.isPolarLiveImuBridgeEligible(502L, mac) } returns false
        every { mockRepo.isPolarLiveImuEnabled(502L) } returns false
        every { mockRepo.isPolarPpiEnabled(502L) } returns false
        assertTrue(dm.createNewBluetoothLEDevice(502L, DeviceType.HRM, mac) is BTLEHeartRateDevice)

        // 3. Verity on API 32 even with ppi=true -> BTLEHeartRateDevice
        dm.setSdkIntForTesting(32)
        every { mockRepo.isPolarLiveImuBridgeEligible(503L, mac) } returns true
        every { mockRepo.isPolarPpiEnabled(503L) } returns true
        assertTrue(dm.createNewBluetoothLEDevice(503L, DeviceType.HRM, mac) is BTLEHeartRateDevice)

        dm.shutDown()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-155.4")
    fun testPolarToggle_bridgeToBridgeConfigFlipTearsDownAndRecreates_whileMatchingConfigIsNoOp_tstSet155_4() {
        val deviceId = 510L
        val mac = "24:AC:AC:25:10:02"
        val mockRepo = mockk<DeviceDataRepository>(relaxed = true)
        every { mockRepo.isPaired(deviceId) } returns true
        every { mockRepo.getProtocol(deviceId) } returns Protocol.BLUETOOTH_LE
        every { mockRepo.getDeviceType(deviceId) } returns DeviceType.HRM
        every { mockRepo.getBluetoothMACAddress(deviceId) } returns mac
        every { mockRepo.isPolarLiveImuBridgeEligible(deviceId, mac) } returns true
        every { TrainingApplication.getNumberOfSearchTries() } returns 3

        mockkConstructor(PolarOnlineStreamingBridge::class)
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceId } returns deviceId
        every { anyConstructed<PolarOnlineStreamingBridge>().deviceType } returns DeviceType.HRM
        every { anyConstructed<PolarOnlineStreamingBridge>().startSearching() } just Runs
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown() } just Runs
        every { anyConstructed<PolarOnlineStreamingBridge>().shutDown(any()) } just Runs

        val dm = DeviceManager(mockBanalService, mockSensorManager, mockRepo)
        dm.setSdkIntForTesting(34)

        val currentBridge = mockk<PolarOnlineStreamingBridge>(relaxed = true)
        every { currentBridge.deviceId } returns deviceId
        every { currentBridge.matchesStreamConfig(false, true) } returns true
        every { currentBridge.matchesStreamConfig(true, true) } returns false
        val teardownSlot = slot<Runnable>()
        every { currentBridge.shutDown(capture(teardownSlot)) } just Runs
        dm.mMyRemoteDevices[deviceId] = currentBridge

        val intent = mockk<Intent>(relaxed = true)
        every { intent.hasExtra(BANALService.DEVICE_ID) } returns true
        every { intent.getLongExtra(BANALService.DEVICE_ID, -1) } returns deviceId

        // 1. Matching config (imu=false, ppi=true) -> no-op, zero teardown
        every { mockRepo.isPolarLiveImuEnabled(deviceId) } returns false
        every { mockRepo.isPolarPpiEnabled(deviceId) } returns true
        dm.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, intent)
        verify(exactly = 0) { currentBridge.shutDown(any()) }
        assertSame(currentBridge, dm.mMyRemoteDevices[deviceId])

        // 2. Flip to (imu=true, ppi=true) -> tears down active bridge and recreates after callback
        every { mockRepo.isPolarLiveImuEnabled(deviceId) } returns true
        every { mockRepo.isPolarPpiEnabled(deviceId) } returns true
        dm.polarLiveImuChangedReceiverForTesting.onReceive(mockBanalService, intent)
        verify(exactly = 1) { currentBridge.shutDown(any()) }
        assertFalse(dm.mMyRemoteDevices.containsKey(deviceId))

        teardownSlot.captured.run()
        assertTrue(dm.mMyRemoteDevices[deviceId] is PolarOnlineStreamingBridge)
        assertTrue(dm.mMyRemoteDevices[deviceId] !== currentBridge)
        verify(exactly = 1) { anyConstructed<PolarOnlineStreamingBridge>().startSearching() }

        dm.shutDown()
    }
}
