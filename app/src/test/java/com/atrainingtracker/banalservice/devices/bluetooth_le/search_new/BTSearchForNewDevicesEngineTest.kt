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

package com.atrainingtracker.banalservice.devices.bluetooth_le.search_new

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleAddressTypeStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.LinkedList
import java.util.Queue
import java.util.UUID

/**
 * Unit test suite verifying robust GATT characteristic queue progression,
 * null-safe enqueueing, state resetting, and direct LE transport connection / aggressive
 * BLE scanning in BTSearchForNewDevicesEngine (REQ-CON-018, REQ-CON-019, TST-CON-009, TST-CON-011, ATT-2224, ATT-2773).
 */
class BTSearchForNewDevicesEngineTest {

    private lateinit var mockContext: Context
    private lateinit var mockCallback: BTSearchForNewDevicesEngine.IBTSearchForNewDevicesEngineInterface
    private lateinit var mockBluetoothManager: BluetoothManager
    private lateinit var mockBluetoothAdapter: BluetoothAdapter
    private lateinit var mockScanner: BluetoothLeScanner
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private val postedRunnables = mutableListOf<Runnable>()
    private val postedDelayedRunnables = mutableListOf<Pair<Runnable, Long>>()

    // Test harness exposing protected and package-private members for test verification
    private class TestSearchEngine(
        context: Context,
        deviceType: DeviceType,
        callback: IBTSearchForNewDevicesEngineInterface
    ) : BTSearchForNewDevicesEngine(context, deviceType, callback) {

        var testSdkInt: Int = Build.VERSION_CODES.S
        override fun getBuildVersionSdkInt(): Int = testSdkInt

        fun getGattsMap(): MutableMap<String, BluetoothGatt> = mBTGatts
        fun getInformedMap(): MutableMap<String, Boolean> = mInformedDevices
        fun getNameMap(): MutableMap<String, String> = mNameMap
        fun getManufacturerMap(): MutableMap<String, String> = mManufacturerMap
        fun getBatteryMap(): MutableMap<String, Int> = mBatteryPercentage
        fun getQueueMap(): MutableMap<String, Queue<BluetoothGattCharacteristic>> = mReadCharacteristicQueue
        fun getHandledAddresses(): MutableSet<String> = mHandledAddresses
        fun getConnectedProbes(): MutableSet<String> = mConnectedGattProbes
        fun getScanCallback(): ScanCallback = mScanCallback
        fun getGattCallback(): BluetoothGattCallback = mGattCallback
        fun isScanning(): Boolean = scanning

        public override fun buildScanFilters(deviceType: DeviceType): List<ScanFilter>? {
            return super.buildScanFilters(deviceType)
        }

        public override fun enqueueCharacteristicIfPresent(
            address: String,
            service: BluetoothGattService?,
            charUuid: UUID?
        ) {
            super.enqueueCharacteristicIfPresent(address, service, charUuid)
        }

        public override fun resetTrackingState() {
            super.resetTrackingState()
        }

        public override fun readNextCharacteristic(address: String) {
            super.readNextCharacteristic(address)
        }

        public override fun newDeviceFound(address: String) {
            super.newDeviceFound(address)
        }
    }

    @Before
    fun setUp() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        postedRunnables.clear()
        postedDelayedRunnables.clear()

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED

        mockkStatic(ActivityCompat::class)
        every {
            ActivityCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED

        mockkStatic(DevicesDatabaseManager::class)
        mockDevicesDbManager = mockk(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers {
            val runnable = firstArg<Runnable>()
            postedRunnables.add(runnable)
            true
        }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers {
            postedDelayedRunnables.add(firstArg<Runnable>() to secondArg<Long>())
            true
        }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers {
            val target = firstArg<Runnable>()
            postedDelayedRunnables.removeAll { it.first === target }
        }

        mockkConstructor(ScanFilter.Builder::class)
        every { anyConstructed<ScanFilter.Builder>().setServiceUuid(any()) } answers { self as ScanFilter.Builder }
        every { anyConstructed<ScanFilter.Builder>().setServiceData(any(), any()) } answers { self as ScanFilter.Builder }
        every { anyConstructed<ScanFilter.Builder>().setServiceData(any(), any(), any()) } answers { self as ScanFilter.Builder }
        every { anyConstructed<ScanFilter.Builder>().build() } returns mockk(relaxed = true)

        mockkConstructor(ScanSettings.Builder::class)
        every { anyConstructed<ScanSettings.Builder>().setScanMode(any()) } answers { self as ScanSettings.Builder }
        every { anyConstructed<ScanSettings.Builder>().setCallbackType(any()) } answers { self as ScanSettings.Builder }
        every { anyConstructed<ScanSettings.Builder>().setMatchMode(any()) } answers { self as ScanSettings.Builder }
        every { anyConstructed<ScanSettings.Builder>().setNumOfMatches(any()) } answers { self as ScanSettings.Builder }
        every { anyConstructed<ScanSettings.Builder>().build() } returns mockk(relaxed = true)

        mockContext = mockk(relaxed = true)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper

        mockBluetoothManager = mockk<BluetoothManager>(relaxed = true)
        mockBluetoothAdapter = mockk(relaxed = true)
        mockScanner = mockk(relaxed = true)
        every { mockBluetoothAdapter.bluetoothLeScanner } returns mockScanner
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBluetoothManager
        every { mockBluetoothManager.adapter } returns mockBluetoothAdapter

        mockCallback = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun drainPostedRunnables() {
        while (postedRunnables.isNotEmpty()) {
            val runnable = postedRunnables.removeAt(0)
            runnable.run()
        }
    }

    /**
     * TST-CON-009.1: Defensive queue enqueueing must omit null characteristics
     * when services or characteristics are missing.
     */
    @Test
    fun testEnqueue_omitsNullCharacteristics() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:01"
        val queue = LinkedList<BluetoothGattCharacteristic>()
        engine.getQueueMap()[testAddress] = queue

        // 1. Service is null -> should not crash or add to queue
        engine.enqueueCharacteristicIfPresent(testAddress, null, UUID.randomUUID())
        assertTrue("Queue must remain empty when service is null", queue.isEmpty())

        // 2. Characteristic UUID is null -> should not crash or add to queue
        val mockService = mockk<BluetoothGattService>()
        engine.enqueueCharacteristicIfPresent(testAddress, mockService, null)
        assertTrue("Queue must remain empty when UUID is null", queue.isEmpty())

        // 3. Service returns null characteristic -> should not add null to queue
        val charUuid = UUID.randomUUID()
        every { mockService.getCharacteristic(charUuid) } returns null
        engine.enqueueCharacteristicIfPresent(testAddress, mockService, charUuid)
        assertTrue("Queue must remain empty when characteristic is missing from service", queue.isEmpty())

        // 4. Valid characteristic -> should add non-null characteristic
        val mockChar = mockk<BluetoothGattCharacteristic>()
        val validUuid = UUID.randomUUID()
        every { mockService.getCharacteristic(validUuid) } returns mockChar
        engine.enqueueCharacteristicIfPresent(testAddress, mockService, validUuid)
        assertEquals("Queue must contain exactly 1 element", 1, queue.size)
        assertEquals(mockChar, queue.peek())
    }

    /**
     * TST-CON-009.2: Deadlock-free read progression must advance immediately
     * if polled characteristic is null or if gatt.readCharacteristic returns false.
     */
    @Test
    fun testReadNextCharacteristic_handlesNullAndReadFailureGracefully() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:02"
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        engine.getGattsMap()[testAddress] = mockGatt

        // Create a queue with:
        // 1. A null entry (simulating any legacy null insertion)
        // 2. A characteristic where gatt.readCharacteristic() returns false
        val queue = LinkedList<BluetoothGattCharacteristic?>()
        queue.add(null)

        val failingChar = mockk<BluetoothGattCharacteristic>()
        every { failingChar.uuid } returns UUID.randomUUID()
        every { mockGatt.readCharacteristic(failingChar) } returns false
        queue.add(failingChar)

        @Suppress("UNCHECKED_CAST")
        engine.getQueueMap()[testAddress] = queue as Queue<BluetoothGattCharacteristic>

        // Act: trigger readNextCharacteristic
        engine.readNextCharacteristic(testAddress)
        drainPostedRunnables()

        // Assert: Queue was drained completely and discovery finished
        assertTrue("Queue must be completely drained", queue.isEmpty())
        // For HRM, when queue is empty, newDeviceFound should be called
        verify(exactly = 1) {
            mockCallback.onNewDeviceFound(DeviceType.HRM, testAddress, any(), any(), -1)
        }
    }

    /**
     * TST-CON-009.3: Comprehensive lifecycle & state reset must clear all internal tracking
     * maps and disconnect/close existing GATT connections, enabling rediscovery.
     */
    @Test
    fun testResetTrackingState_clearsAllMapsAndEnablesRediscovery() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:03"
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)

        engine.getGattsMap()[testAddress] = mockGatt
        engine.getInformedMap()[testAddress] = true
        engine.getNameMap()[testAddress] = "Test HRM Sensor"
        engine.getManufacturerMap()[testAddress] = "Test Manufacturer"
        engine.getBatteryMap()[testAddress] = 95
        engine.getQueueMap()[testAddress] = LinkedList()

        // Act: reset tracking state
        engine.resetTrackingState()
        drainPostedRunnables()

        // Verify all tracking structures are cleared
        assertTrue("mBTGatts must be empty", engine.getGattsMap().isEmpty())
        assertTrue("mInformedDevices must be empty", engine.getInformedMap().isEmpty())
        assertTrue("mNameMap must be empty", engine.getNameMap().isEmpty())
        assertTrue("mManufacturerMap must be empty", engine.getManufacturerMap().isEmpty())
        assertTrue("mBatteryPercentage must be empty", engine.getBatteryMap().isEmpty())
        assertTrue("mReadCharacteristicQueue must be empty", engine.getQueueMap().isEmpty())

        // Verify gatt disconnect and close were requested
        verify(exactly = 1) { mockGatt.disconnect() }
        verify(exactly = 1) { mockGatt.close() }

        // Verify that the same device can be reported again after reset
        engine.newDeviceFound(testAddress)
        verify(exactly = 1) {
            mockCallback.onNewDeviceFound(DeviceType.HRM, testAddress, null, null, -1)
        }
    }

    /**
     * Test Bike Power discovery handles empty queue with power service present.
     */
    @Test
    fun testBikePowerDiscovery_completesWhenQueueEmpty() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:04"
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockPowerService = mockk<BluetoothGattService>()

        every { mockGatt.getService(any()) } returns mockPowerService
        engine.getGattsMap()[testAddress] = mockGatt
        val queue = LinkedList<BluetoothGattCharacteristic>()
        engine.getQueueMap()[testAddress] = queue

        // Act: readNextCharacteristic with empty queue
        engine.readNextCharacteristic(testAddress)
        drainPostedRunnables()

        // Verify newDeviceFound is called for BIKE_POWER
        verify(exactly = 1) {
            mockCallback.onNewDeviceFound(DeviceType.BIKE_POWER, testAddress, any(), any(), -1)
        }
    }

    /**
     * REQ-CON-019 / TST-CON-011.1: Direct LE transport connection must be explicitly
     * specified when discovering new BLE peripherals on API 23+.
     */
    @Test
    fun testScanResult_onApi23Plus_connectsGattWithTransportLe() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val testAddress = "11:22:33:44:55:66"
        every { mockDevice.address } returns testAddress
        every { mockDevice.name } returns "Heart Rate Sensor"

        val mockScanResult = mockk<ScanResult>(relaxed = true)
        every { mockScanResult.device } returns mockDevice

        // Trigger onScanResult callback
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, mockScanResult)
        drainPostedRunnables()

        // Verify connectGatt was invoked with TRANSPORT_LE (API 23+)
        verify(exactly = 1) {
            mockDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE)
        }
        assertTrue("mBTGatts must contain the discovered device address", engine.getGattsMap().containsKey(testAddress))
    }

    /**
     * REQ-CON-019 / TST-CON-011.2: Scan must abort gracefully without throwing SecurityException
     * if BLUETOOTH_SCAN (API 31+) or ACCESS_FINE_LOCATION (API <31) is not granted.
     */
    @Test
    fun testStartAsyncSearch_missingBluetoothScanPermission_abortsGracefully() {
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_SCAN)
        } returns PackageManager.PERMISSION_DENIED
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_DENIED

        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.startAsyncSearch()

        assertFalse("Scanning flag must not be true when scan permission is denied", engine.isScanning())
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
    }

    /**
     * REQ-CON-019 / TST-CON-011.3: Scan must configure aggressive low-latency scan settings
     * when permissions are granted.
     */
    @Test
    fun testStartAsyncSearch_grantedBluetoothScanPermission_configuresAggressiveSettings() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val settingsSlot = slot<ScanSettings>()

        every {
            mockScanner.startScan(any<List<ScanFilter>>(), capture(settingsSlot), any<ScanCallback>())
        } returns Unit

        engine.startAsyncSearch()

        assertTrue("Scanning flag must be true when scan starts", engine.isScanning())
        verify(exactly = 1) {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        }

        verify(exactly = 1) { anyConstructed<ScanSettings.Builder>().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY) }
        verify(exactly = 1) { anyConstructed<ScanSettings.Builder>().setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES) }
        verify(exactly = 1) { anyConstructed<ScanSettings.Builder>().setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE) }
        verify(exactly = 1) { anyConstructed<ScanSettings.Builder>().setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT) }
    }

    /**
     * REQ-CON-021.2 / TST-CON-021.1: Pre-API 31 scan must abort gracefully without initiating
     * a platform scan if BLUETOOTH_ADMIN permission is denied.
     */
    @Test
    fun testStartAsyncSearch_onApiBelow31_missingBluetoothAdminPermission_abortsGracefully() {
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_ADMIN)
        } returns PackageManager.PERMISSION_DENIED
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED

        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.testSdkInt = Build.VERSION_CODES.R

        engine.startAsyncSearch()

        assertFalse("Scanning flag must remain false when BLUETOOTH_ADMIN is denied on API < 31", engine.isScanning())
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
    }

    /**
     * REQ-CON-021.2 / TST-CON-021.2: Pre-API 31 scan must abort gracefully without initiating
     * a platform scan if ACCESS_FINE_LOCATION permission is denied.
     */
    @Test
    fun testStartAsyncSearch_onApiBelow31_missingFineLocationPermission_abortsGracefully() {
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_ADMIN)
        } returns PackageManager.PERMISSION_GRANTED
        every {
            ContextCompat.checkSelfPermission(mockContext, Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_DENIED

        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.testSdkInt = Build.VERSION_CODES.R

        engine.startAsyncSearch()

        assertFalse("Scanning flag must remain false when ACCESS_FINE_LOCATION is denied on API < 31", engine.isScanning())
        verify(exactly = 0) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
    }

    /**
     * REQ-CON-021.3 / TST-CON-021.3: startScan throwing SecurityException must be caught,
     * resetting scanning flag to false and preventing permanent engine lockup.
     */
    @Test
    fun testStartAsyncSearch_startScanThrowsSecurityException_catchesAndResetsScanning() {
        every {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        } throws SecurityException("Need BLUETOOTH_ADMIN permission")

        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.startAsyncSearch()

        assertFalse("Scanning flag must be reset to false when startScan throws SecurityException", engine.isScanning())

        // Verify engine is not permanently locked in 'already searching' state:
        // A subsequent scan call when scanner succeeds must start cleanly.
        every {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        } returns Unit

        engine.startAsyncSearch()
        assertTrue("Subsequent startAsyncSearch must succeed and set scanning to true", engine.isScanning())
    }

    /**
     * REQ-CON-021.3 / TST-CON-021.4: startScan throwing IllegalStateException (e.g. BT adapter disabled)
     * must be caught and reset scanning flag to false.
     */
    @Test
    fun testStartAsyncSearch_startScanThrowsIllegalStateException_catchesAndResetsScanning() {
        every {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        } throws IllegalStateException("BT adapter not turned ON")

        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.startAsyncSearch()

        assertFalse("Scanning flag must be reset to false when startScan throws IllegalStateException", engine.isScanning())
    }

    /**
     * REQ-CON-021.4 / TST-CON-021.5: stopScan throwing SecurityException must be caught gracefully,
     * ensuring scanning is set to false and resetTrackingState executes cleanly.
     */
    @Test
    fun testStopAsyncSearch_stopScanThrowsSecurityException_catchesGracefully() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        every {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        } returns Unit
        engine.startAsyncSearch()
        assertTrue(engine.isScanning())

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        engine.getGattsMap()["AA:BB:CC:DD:EE:05"] = mockGatt

        every {
            mockScanner.stopScan(any<ScanCallback>())
        } throws SecurityException("Permission revoked")

        engine.stopAsyncSearch()

        assertFalse("Scanning flag must be false after stopAsyncSearch", engine.isScanning())
        assertTrue("resetTrackingState must have cleared GATT map even after exception", engine.getGattsMap().isEmpty())
    }

    /**
     * REQ-CON-021.4 / TST-CON-021.6: stopScan throwing IllegalStateException (e.g. BT adapter turned off)
     * must be caught gracefully without crashing.
     */
    @Test
    fun testStopAsyncSearch_stopScanThrowsIllegalStateException_catchesGracefully() {
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        every {
            mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>())
        } returns Unit
        engine.startAsyncSearch()
        assertTrue(engine.isScanning())

        every {
            mockScanner.stopScan(any<ScanCallback>())
        } throws IllegalStateException("BT adapter off")

        engine.stopAsyncSearch()

        assertFalse("Scanning flag must be false after stopAsyncSearch", engine.isScanning())
    }

    /**
     * REQ-CON-021.1 / TST-CON-021.7: AndroidManifest.xml must actively declare BLUETOOTH_ADMIN
     * bounded with android:maxSdkVersion="30" (not commented out).
     */
    @Test
    fun testManifest_declaresBluetoothAdminPermissionWithMaxSdkVersion30() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
            File("../app/src/main/AndroidManifest.xml")
        )
        val manifestFile = candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate AndroidManifest.xml in any candidate path: $candidates")

        val content = manifestFile.readText()
        assertTrue(
            "AndroidManifest.xml must declare active BLUETOOTH_ADMIN permission (REQ-CON-021.1)",
            content.contains("android.permission.BLUETOOTH_ADMIN")
        )
        assertFalse(
            "BLUETOOTH_ADMIN permission must NOT be commented out in AndroidManifest.xml",
            content.contains("<!-- uses-permission android:name=\"android.permission.BLUETOOTH_ADMIN\"") ||
                content.contains("<!--uses-permission android:name=\"android.permission.BLUETOOTH_ADMIN\"")
        )

        val pattern = Regex(
            """<uses-permission\s+[^>]*android:name="android\.permission\.BLUETOOTH_ADMIN"[^>]*android:maxSdkVersion="30"[^>]*/>""" +
                """|<uses-permission\s+[^>]*android:maxSdkVersion="30"[^>]*android:name="android\.permission\.BLUETOOTH_ADMIN"[^>]*/>""",
            RegexOption.DOT_MATCHES_ALL
        )
        assertTrue(
            "AndroidManifest.xml must declare BLUETOOTH_ADMIN with android:maxSdkVersion=\"30\" attribute",
            pattern.containsMatchIn(content)
        )
    }

    /**
     * REQ-CON-028.3 / TST-CON-028.7: buildScanFilters for BIKE_RADAR must include both
     * Service UUID and Service Data filters for UUID_SERVICE_RADAR and Garmin Member UUID_SERVICE_GARMIN_MEMBER.
     * Standard devices build single service UUID filter.
     */
    @Test
    fun testBuildScanFilters_radarAndStandardDevices() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)

        val radarFilters = engine.buildScanFilters(DeviceType.BIKE_RADAR)
        assertNotNull("Radar filters must not be null", radarFilters)
        assertEquals("Radar must have 4 scan filters (Radar Service UUID + Service Data, Member Service UUID + Service Data)", 4, radarFilters!!.size)

        val hrmFilters = engine.buildScanFilters(DeviceType.HRM)
        assertNotNull("HRM filters must not be null", hrmFilters)
        assertEquals("HRM must have 1 scan filter", 1, hrmFilters!!.size)

        val noServiceFilters = engine.buildScanFilters(DeviceType.CLOCK)
        assertTrue("Device type without service UUID returns null filters", noServiceFilters == null)
    }

    /**
     * REQ-CON-028.3 / TST-CON-028.7: onServicesDiscovered for BIKE_RADAR must enqueue metadata
     * characteristics first, and verify UUID_SERVICE_RADAR in readNextCharacteristic when queue empties.
     */
    @Test
    fun testOnServicesDiscovered_bikeRadar_enqueuesMetadataAndFindsDeviceWhenRadarPresent() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:88"

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockGatt.device } returns mockDevice
        every { mockDevice.address } returns testAddress
        every { mockDevice.name } returns "Garmin Varia RTL515"

        val mockDeviceInfoService = mockk<BluetoothGattService>(relaxed = true)
        val mockBatteryService = mockk<BluetoothGattService>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)

        val mockMfgChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockBatteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockMfgChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { mockBatteryChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDeviceInfoService
        every { mockDeviceInfoService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME) } returns mockMfgChar

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns mockBatteryService
        every { mockBatteryService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL) } returns mockBatteryChar

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.readCharacteristic(any()) } returns true

        // Track GATT connection
        engine.getGattsMap()[testAddress] = mockGatt

        // Act: onServicesDiscovered
        engine.getGattCallback().onServicesDiscovered(mockGatt, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()

        // Assert: Metadata characteristics were enqueued in mReadCharacteristicQueue (not bypassed!)
        val queue = engine.getQueueMap()[testAddress]
        assertNotNull("Queue must be initialized for address", queue)

        // Drain the queue to simulate reading characteristics
        queue!!.clear()

        // Empty queue triggers final type check in readNextCharacteristic
        engine.readNextCharacteristic(testAddress)
        drainPostedRunnables()

        // Assert: onNewDeviceFound was invoked because radarService was present
        verify(exactly = 1) {
            mockCallback.onNewDeviceFound(
                DeviceType.BIKE_RADAR,
                testAddress,
                any(),
                any(),
                any()
            )
        }
    }

    /**
     * REQ-CON-028.3 / TST-CON-028.8: onServicesDiscovered for BIKE_RADAR must NOT invoke
     * onNewDeviceFound when UUID_SERVICE_RADAR is missing.
     */
    @Test
    fun testOnServicesDiscovered_bikeRadar_missingRadarService_doesNotFindDevice() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)
        val testAddress = "AA:BB:CC:DD:EE:99"

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockGatt.device } returns mockDevice
        every { mockDevice.address } returns testAddress
        every { mockDevice.name } returns "Non-Radar BLE Device"

        // Radar services return null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER) } returns null
        every { mockGatt.readCharacteristic(any()) } returns true

        engine.getGattsMap()[testAddress] = mockGatt

        // Act: onServicesDiscovered
        engine.getGattCallback().onServicesDiscovered(mockGatt, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()

        val queue = engine.getQueueMap()[testAddress]
        queue?.clear()

        // Empty queue triggers check in readNextCharacteristic
        engine.readNextCharacteristic(testAddress)
        drainPostedRunnables()

        // Assert: onNewDeviceFound was NOT invoked
        verify(exactly = 0) {
            mockCallback.onNewDeviceFound(
                DeviceType.BIKE_RADAR,
                testAddress,
                any(),
                any(),
                any()
            )
        }
    }

    /**
     * REQ-CON-049.1/.2/.3 / TST-CON-049.2: Pairing an HRM with Polar PMD+PFTP UUIDs and DIS 0x2A24/0x2A25
     * persists hardware capabilities and aliases without falsely marking H10 as legacy offline_rec.
     */
    @Test
    fun testOnServicesDiscovered_hrm_persistsDisModelSerialAndPolarServiceUuids() {
        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        try {
            val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
            val testAddress = "AA:BB:CC:DD:EE:44"

            val mockGatt = mockk<BluetoothGatt>(relaxed = true)
            val mockDevice = mockk<BluetoothDevice>(relaxed = true)
            every { mockGatt.device } returns mockDevice
            every { mockDevice.address } returns testAddress
            every { mockDevice.name } returns "Chest Strap"

            val mockDisService = mockk<BluetoothGattService>(relaxed = true)
            val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val mockSerialChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
            every { mockModelChar.getStringValue(0) } returns "H10"
            every { mockSerialChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER
            every { mockSerialChar.getStringValue(0) } returns "1A2B3C4D"

            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
            every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
            every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER) } returns mockSerialChar
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) } returns mockk(relaxed = true)
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) } returns mockk(relaxed = true)
            every { mockGatt.readCharacteristic(any()) } returns true

            engine.getGattsMap()[testAddress] = mockGatt
            engine.getGattCallback().onServicesDiscovered(mockGatt, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()

            val queue = engine.getQueueMap()[testAddress]!!
            assertTrue(queue.any { it.uuid == BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER })
            assertTrue(queue.any { it.uuid == BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER })

            queue.clear()
            queue.add(mockSerialChar)
            engine.getGattCallback().onCharacteristicRead(mockGatt, mockModelChar, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            engine.getGattCallback().onCharacteristicRead(mockGatt, mockSerialChar, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()

            assertTrue(PolarOfflineCapabilityStore.hasPmdService(mockContext, testAddress))
            assertTrue(PolarOfflineCapabilityStore.hasPftpService(mockContext, testAddress))
            assertFalse(PolarOfflineCapabilityStore.hasOfflineRecordingCapability(mockContext, testAddress))
            assertEquals("H10", PolarOfflineCapabilityStore.getModelNumber(mockContext, testAddress))
            assertEquals("1A2B3C4D", PolarOfflineCapabilityStore.getPolarDeviceId(mockContext, testAddress))
            assertEquals(
                PolarOfflineCapabilityStore.PolarDeviceType.H10,
                PolarOfflineCapabilityStore.getDeviceType(mockContext, testAddress)
            )
            assertTrue(PolarOfflineGattCoordinator.matchesDeviceIdentifier("1A2B3C4D", testAddress))
        } finally {
            PolarOfflineCapabilityStore.resetForTesting()
            PolarOfflineGattCoordinator.resetForTesting()
        }
    }

    /**
     * REQ-CON-049.3 / TST-CON-049.2: Non-Polar BLE HRM leaves Polar capability store untouched.
     */
    @Test
    fun testOnServicesDiscovered_nonPolarHrm_doesNotPopulatePolarStore() {
        PolarOfflineCapabilityStore.resetForTesting()
        try {
            val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
            val testAddress = "AA:BB:CC:DD:EE:45"

            val mockGatt = mockk<BluetoothGatt>(relaxed = true)
            val mockDevice = mockk<BluetoothDevice>(relaxed = true)
            val mockDisService = mockk<BluetoothGattService>(relaxed = true)
            val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val mockSerialChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { mockGatt.device } returns mockDevice
            every { mockDevice.address } returns testAddress
            every { mockDevice.name } returns "CardioSense HRM"
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) } returns null
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) } returns null
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
            every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
            every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER) } returns mockSerialChar
            every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
            every { mockModelChar.getStringValue(0) } returns "CardioSense"
            every { mockSerialChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER
            every { mockSerialChar.getStringValue(0) } returns "1234567890123"

            engine.getGattsMap()[testAddress] = mockGatt
            engine.getGattCallback().onServicesDiscovered(mockGatt, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            val queue = engine.getQueueMap()[testAddress]!!
            assertFalse(queue.any { it.uuid == BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER })
            assertFalse(queue.any { it.uuid == BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER })
            queue.clear()
            engine.readNextCharacteristic(testAddress)
            drainPostedRunnables()

            assertFalse(PolarOfflineCapabilityStore.hasPmdService(mockContext, testAddress))
            assertFalse(PolarOfflineCapabilityStore.hasPftpService(mockContext, testAddress))
            assertTrue(PolarOfflineCapabilityStore.isConfirmedNonPolarGatt(mockContext, testAddress))
            assertNull(PolarOfflineCapabilityStore.getModelNumber(mockContext, testAddress))
            assertNull(PolarOfflineCapabilityStore.getPolarDeviceId(mockContext, testAddress))
            assertEquals(
                PolarOfflineCapabilityStore.PolarDeviceType.UNKNOWN,
                PolarOfflineCapabilityStore.getDeviceType(mockContext, testAddress)
            )
            assertFalse(PolarOfflineGattCoordinator.isPolarVeritySenseDevice(mockContext, "CardioSense HRM", "", testAddress))
            assertFalse(
                "Non-Polar HRM confirmed during pairing must reject Polar H10 rename",
                PolarOfflineGattCoordinator.isPolarH10Device(mockContext, "Polar H10", "", testAddress)
            )
            verify(exactly = 1) {
                mockCallback.onNewDeviceFound(DeviceType.HRM, testAddress, any(), any(), any())
            }
        } finally {
            PolarOfflineCapabilityStore.resetForTesting()
        }
    }

    // REQ-CON-054.2 / TST-CON-054.2
    @Test
    fun testStartAsyncSearch_probesConnectedGattHrmSkipsPairedAndRejectsNonMatching_TST_CON_054_2() {
        val verityMac = "24:AC:AC:24:82:56"
        val pairedH10Mac = "AA:BB:CC:DD:EE:11"
        val earbudsMac = "11:22:33:44:55:99"

        val verityDevice = mockk<BluetoothDevice>(relaxed = true)
        val verityGatt = mockk<BluetoothGatt>(relaxed = true)
        every { verityDevice.address } returns verityMac
        every { verityDevice.name } returns "Polar Sense 24825632"
        every { verityDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns verityGatt
        every { verityGatt.device } returns verityDevice
        every { verityGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { verityGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { verityGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { verityGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) } returns null
        every { verityGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) } returns null
        every { verityGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_SPEED_AND_CADENCE)) } returns null
        every { verityGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns null

        val pairedH10Device = mockk<BluetoothDevice>(relaxed = true)
        every { pairedH10Device.address } returns pairedH10Mac
        every { mockDevicesDbManager.isBluetoothDeviceInDB(DeviceType.HRM, pairedH10Mac) } returns true
        every { mockDevicesDbManager.getDeviceId(DeviceType.HRM, pairedH10Mac) } returns 55L
        every { mockDevicesDbManager.isPaired(55L) } returns true

        val earbudsDevice = mockk<BluetoothDevice>(relaxed = true)
        val earbudsGatt = mockk<BluetoothGatt>(relaxed = true)
        every { earbudsDevice.address } returns earbudsMac
        every { earbudsDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns earbudsGatt
        every { earbudsGatt.device } returns earbudsDevice
        every { earbudsGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns null

        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns listOf(
            verityDevice,
            pairedH10Device,
            earbudsDevice
        )

        val mockPolarApi = mockk<com.polar.sdk.api.PolarBleApi>(relaxed = true)
        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineGattCoordinator.apiFactoryForTesting = { _, _ -> mockPolarApi }
        try {
            PolarOfflineGattCoordinator.acquirePersistentSession(mockContext, "24825632", verityMac, mockk(relaxed = true))
            PolarOfflineGattCoordinator.getMultiplexerCallbackForTesting()
                .deviceConnected(com.polar.sdk.api.model.PolarDeviceInfo("24825632", verityMac, -55, "Polar Sense 24825632", true))

            val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
            engine.startAsyncSearch()
            drainPostedRunnables()

            // Unpaired Polar session released before scan
            verify(atLeast = 1) { mockPolarApi.disconnectFromDevice(verityMac) }
            // Already-paired H10 skipped completely
            verify(exactly = 0) { pairedH10Device.connectGatt(any(), any(), any(), any()) }
            // Unpaired Verity Sense & earbuds probed
            verify(exactly = 1) { verityDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }
            verify(exactly = 1) { earbudsDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

            // Non-matching earbuds probe rejected and closed immediately
            engine.getGattCallback().onServicesDiscovered(earbudsGatt, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            verify(exactly = 1) { earbudsGatt.disconnect() }
            verify(exactly = 1) { earbudsGatt.close() }
            verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.HRM, earbudsMac, any(), any(), any()) }

            // Matching connected-GATT Verity Sense surfaces via onNewDeviceFound
            engine.getGattCallback().onServicesDiscovered(verityGatt, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            verify(exactly = 1) { mockCallback.onNewDeviceFound(DeviceType.HRM, verityMac, any(), any(), any()) }
        } finally {
            PolarOfflineGattCoordinator.resetForTesting()
        }
    }

    // REQ-CON-054.2 / TST-CON-054.2
    @Test
    fun testStartAsyncSearch_missingBluetoothConnectPermission_skipsConnectedProbeGracefully_TST_CON_054_2() {
        every { ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT) } returns PackageManager.PERMISSION_DENIED
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine.testSdkInt = Build.VERSION_CODES.S

        engine.startAsyncSearch()
        drainPostedRunnables()

        assertTrue("BLE scan should still run when only BLUETOOTH_SCAN is granted", engine.isScanning())
        verify(exactly = 0) { mockBluetoothManager.getConnectedDevices(any()) }
    }

    // REQ-CON-060.1 / TST-CON-060.1
    @Test
    fun testOnCharacteristicReadAndDeviceName_stripsNulBytesFromDisAndGap_TST_CON_060_1() {
        val mac = "AA:BB:CC:DD:EE:88"
        val device = mockk<BluetoothDevice>(relaxed = true)
        every { device.address } returns mac
        every { device.name } returns "Polar Sense 24825632\u0000"

        val gatt = mockk<BluetoothGatt>(relaxed = true)
        every { gatt.device } returns device
        every { gatt.readCharacteristic(any()) } returns true

        val mfgChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mfgChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { mfgChar.value } returns "Polar Electro Oy\u0000".toByteArray()
        every { mfgChar.getStringValue(0) } returns "Polar Electro Oy\u0000"

        val modelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { modelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { modelChar.value } returns "Sense\u0000".toByteArray()
        every { modelChar.getStringValue(0) } returns "Sense\u0000"

        val serialChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { serialChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER
        every { serialChar.value } returns "24825632\u0000".toByteArray()
        every { serialChar.getStringValue(0) } returns "24825632\u0000"

        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
        try {
            PolarOfflineCapabilityStore.recordGattServiceCapabilities(mockContext, mac, hasPmdService = true, hasPftpService = true)

            val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
            engine.mBTGatts[mac] = gatt
            engine.mReadCharacteristicQueue[mac] = java.util.LinkedList(listOf(modelChar, serialChar))

            engine.getGattCallback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
            drainPostedRunnables()
            assertEquals("Polar Sense 24825632", engine.mNameMap[mac])

            engine.getGattCallback().onCharacteristicRead(gatt, mfgChar, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            engine.getGattCallback().onCharacteristicRead(gatt, modelChar, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            engine.getGattCallback().onCharacteristicRead(gatt, serialChar, BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()

            assertEquals("Polar Electro Oy", engine.mManufacturerMap[mac])
            assertEquals("Sense", PolarOfflineCapabilityStore.getModelNumber(mockContext, mac))
            assertEquals("24825632", PolarOfflineCapabilityStore.getPolarDeviceId(mockContext, mac))
            assertEquals(
                PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE,
                PolarOfflineCapabilityStore.getDeviceType(mockContext, mac)
            )
            assertTrue(PolarOfflineGattCoordinator.matchesDeviceIdentifier(mac, "24825632"))
            verify(exactly = 1) {
                mockCallback.onNewDeviceFound(DeviceType.HRM, mac, "Polar Sense 24825632", "Polar Electro Oy", -1)
            }
        } finally {
            PolarOfflineCapabilityStore.resetForTesting()
            PolarOfflineGattCoordinator.resetForTesting()
        }
    }

    @Tst("TST-CON-068.1")
    @Test
    fun testPerDeviceDiscoveryGattRelease_strictlyBeforeOnNewDeviceFound_acrossAllBleTypes_TST_CON_068_1() {
        // 1. BIKE_SPEED: CSC feature read deferred until full queue (incl. Battery) drains, then disconnect -> close -> onNewDeviceFound
        val speedEngine = TestSearchEngine(mockContext, DeviceType.BIKE_SPEED, mockCallback)
        val speedMac = "AA:BB:CC:DD:01:01"
        val speedDev = mockk<BluetoothDevice>(relaxed = true)
        every { speedDev.address } returns speedMac
        every { speedDev.name } returns "Front Wheel"
        val speedGatt = mockk<BluetoothGatt>(relaxed = true)
        every { speedGatt.device } returns speedDev
        every { speedGatt.readCharacteristic(any()) } returns true

        val cscChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { cscChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE
        every { cscChar.value } returns byteArrayOf(0x01)
        every { cscChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 0x01

        val batChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { batChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { batChar.value } returns byteArrayOf(87)
        every { batChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 87

        speedEngine.getGattsMap()[speedMac] = speedGatt
        speedEngine.getNameMap()[speedMac] = "Front Wheel"
        speedEngine.getManufacturerMap()[speedMac] = "Garmin"
        speedEngine.getQueueMap()[speedMac] = LinkedList(listOf(batChar))

        // Mid-queue CSC feature callback must NOT notify while batChar is still queued
        speedEngine.getGattCallback().onCharacteristicRead(speedGatt, cscChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, speedMac, any(), any(), any()) }
        verify(exactly = 0) { speedGatt.disconnect() }

        // Final queued Battery read completes -> disconnect -> close -> onNewDeviceFound with full metadata
        speedEngine.getGattCallback().onCharacteristicRead(speedGatt, batChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verifyOrder {
            speedGatt.disconnect()
            speedGatt.close()
            mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, speedMac, "Front Wheel", "Garmin", 87)
        }
        assertFalse(speedEngine.getGattsMap().containsKey(speedMac))

        // 2. Mismatched CSC (cadence-only 0x02 during BIKE_SPEED search) closes GATT with 0 notifications
        val cadenceMac = "AA:BB:CC:DD:01:02"
        val cadenceDev = mockk<BluetoothDevice>(relaxed = true)
        every { cadenceDev.address } returns cadenceMac
        val cadenceGatt = mockk<BluetoothGatt>(relaxed = true)
        every { cadenceGatt.device } returns cadenceDev
        val cadenceChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { cadenceChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE
        every { cadenceChar.value } returns byteArrayOf(0x02)
        every { cadenceChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 0x02
        speedEngine.getGattsMap()[cadenceMac] = cadenceGatt
        speedEngine.getQueueMap()[cadenceMac] = LinkedList()
        speedEngine.getGattCallback().onCharacteristicRead(cadenceGatt, cadenceChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verifyOrder {
            cadenceGatt.disconnect()
            cadenceGatt.close()
        }
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, cadenceMac, any(), any(), any()) }

        // 3. BIKE_POWER: Power feature deferred until queue drains, GATT closed BEFORE onNewDeviceFound, then flags persisted
        val powerEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        val powerMac = "AA:BB:CC:DD:01:03"
        val powerDev = mockk<BluetoothDevice>(relaxed = true)
        every { powerDev.address } returns powerMac
        val powerGatt = mockk<BluetoothGatt>(relaxed = true)
        every { powerGatt.device } returns powerDev
        every { powerGatt.readCharacteristic(any()) } returns true
        every { mockDevicesDbManager.getDeviceId(DeviceType.BIKE_POWER, powerMac) } returns 77L
        val powerChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { powerChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE
        every { powerChar.value } returns byteArrayOf(0x01, 0x00, 0x00, 0x00)
        every { powerChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, 0) } returns 0x01
        powerEngine.getGattsMap()[powerMac] = powerGatt
        powerEngine.getQueueMap()[powerMac] = LinkedList(listOf(batChar))
        powerEngine.getGattCallback().onCharacteristicRead(powerGatt, powerChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_POWER, powerMac, any(), any(), any()) }
        powerEngine.getGattCallback().onCharacteristicRead(powerGatt, batChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verifyOrder {
            powerGatt.disconnect()
            powerGatt.close()
            mockCallback.onNewDeviceFound(DeviceType.BIKE_POWER, powerMac, any(), any(), 87)
            mockDevicesDbManager.putBikePowerSensorFlags(77L, any())
        }

        // 4. RUN_SPEED & disconnect() throwing RuntimeException still executes close() before onNewDeviceFound
        val runEngine = TestSearchEngine(mockContext, DeviceType.RUN_SPEED, mockCallback)
        val runMac = "AA:BB:CC:DD:01:04"
        val runGatt = mockk<BluetoothGatt>(relaxed = true)
        every { runGatt.disconnect() } throws RuntimeException("DeadObjectException")
        runEngine.getGattsMap()[runMac] = runGatt
        runEngine.getQueueMap()[runMac] = LinkedList()
        runEngine.readNextCharacteristic(runMac)
        drainPostedRunnables()
        verifyOrder {
            runGatt.disconnect()
            runGatt.close()
            mockCallback.onNewDeviceFound(DeviceType.RUN_SPEED, runMac, any(), any(), -1)
        }

        // 5. BIKE_RADAR matching service -> disconnect -> close -> onNewDeviceFound; missing service -> disconnect -> close with 0 callbacks
        val radarEngine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)
        val radarMac = "AA:BB:CC:DD:01:05"
        val radarGatt = mockk<BluetoothGatt>(relaxed = true)
        every { radarGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockk(relaxed = true)
        radarEngine.getGattsMap()[radarMac] = radarGatt
        radarEngine.getNameMap()[radarMac] = "Varia RTL515"
        radarEngine.getManufacturerMap()[radarMac] = "Garmin"
        radarEngine.getBatteryMap()[radarMac] = 82
        radarEngine.getQueueMap()[radarMac] = LinkedList()
        radarEngine.readNextCharacteristic(radarMac)
        drainPostedRunnables()
        verifyOrder {
            radarGatt.disconnect()
            radarGatt.close()
            mockCallback.onNewDeviceFound(DeviceType.BIKE_RADAR, radarMac, "Varia RTL515", "Garmin", 82)
        }

        val nonRadarMac = "AA:BB:CC:DD:01:06"
        val nonRadarGatt = mockk<BluetoothGatt>(relaxed = true)
        every { nonRadarGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns null
        every { nonRadarGatt.getService(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER) } returns null
        radarEngine.getGattsMap()[nonRadarMac] = nonRadarGatt
        radarEngine.getQueueMap()[nonRadarMac] = LinkedList()
        radarEngine.readNextCharacteristic(nonRadarMac)
        drainPostedRunnables()
        verifyOrder {
            nonRadarGatt.disconnect()
            nonRadarGatt.close()
        }
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_RADAR, nonRadarMac, any(), any(), any()) }

        // 6. HRM: Polar PMD/PFTP getService evaluated strictly BEFORE disconnect -> close -> onNewDeviceFound
        PolarOfflineCapabilityStore.resetForTesting()
        try {
            val hrmEngine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
            val hrmMac = "AA:BB:CC:DD:01:07"
            val hrmGatt = mockk<BluetoothGatt>(relaxed = true)
            every { hrmGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) } returns mockk(relaxed = true)
            every { hrmGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) } returns mockk(relaxed = true)
            every { hrmGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
            hrmEngine.getGattsMap()[hrmMac] = hrmGatt
            hrmEngine.getNameMap()[hrmMac] = "Polar H10"
            hrmEngine.getManufacturerMap()[hrmMac] = "Polar"
            hrmEngine.getBatteryMap()[hrmMac] = 91
            hrmEngine.getQueueMap()[hrmMac] = LinkedList()
            hrmEngine.readNextCharacteristic(hrmMac)
            drainPostedRunnables()
            verifyOrder {
                hrmGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD)
                hrmGatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP)
                hrmGatt.disconnect()
                hrmGatt.close()
                mockCallback.onNewDeviceFound(DeviceType.HRM, hrmMac, "Polar H10", "Polar", 91)
            }
            assertTrue(PolarOfflineCapabilityStore.hasPmdService(mockContext, hrmMac))
            assertTrue(PolarOfflineCapabilityStore.hasPftpService(mockContext, hrmMac))
        } finally {
            PolarOfflineCapabilityStore.resetForTesting()
        }
    }

    @Tst("TST-CON-068.2")
    @Test
    fun testMultiSensorScanContinuity_sessionGenerationAndProbeRecovery_TST_CON_068_2() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_SPEED, mockCallback)
        engine.startAsyncSearch()
        assertTrue(engine.isScanning())

        val mac1 = "AA:BB:CC:DD:02:01"
        val dev1 = mockk<BluetoothDevice>(relaxed = true)
        val gatt1 = mockk<BluetoothGatt>(relaxed = true)
        every { dev1.address } returns mac1
        every { dev1.name } returns "Front Speed"
        every { dev1.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns gatt1
        every { gatt1.device } returns dev1
        every { gatt1.readCharacteristic(any()) } returns true
        val cscService1 = mockk<BluetoothGattService>(relaxed = true)
        val cscChar1 = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { cscChar1.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE
        every { cscChar1.value } returns byteArrayOf(0x01)
        every { cscChar1.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 0x01
        every { gatt1.getService(any()) } returns null
        every { gatt1.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_SPEED_AND_CADENCE)) } returns cscService1
        every { cscService1.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE) } returns cscChar1

        val res1 = mockk<ScanResult>(relaxed = true)
        every { res1.device } returns dev1
        // Rapid duplicate scan results before draining -> strictly 1 connectGatt
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res1)
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res1)
        drainPostedRunnables()
        verify(exactly = 1) { dev1.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

        engine.getGattCallback().onConnectionStateChange(gatt1, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        drainPostedRunnables()
        engine.getGattCallback().onServicesDiscovered(gatt1, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        engine.getGattCallback().onCharacteristicRead(gatt1, cscChar1, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()

        verifyOrder {
            gatt1.disconnect()
            gatt1.close()
            mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, mac1, "Front Speed", null, -1)
        }
        assertTrue("Scan must remain active after releasing sensor 1", engine.isScanning())

        // Repeat advertisement from sensor 1 after GATT close MUST NOT re-connect
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res1)
        drainPostedRunnables()
        verify(exactly = 1) { dev1.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

        // Sensor 2 discovered cleanly in the same session, including GATT 133 probe failure -> retry recovery
        val mac2 = "AA:BB:CC:DD:02:02"
        val dev2 = mockk<BluetoothDevice>(relaxed = true)
        val failedGatt2 = mockk<BluetoothGatt>(relaxed = true)
        val okGatt2 = mockk<BluetoothGatt>(relaxed = true)
        every { dev2.address } returns mac2
        every { dev2.name } returns "Rear Speed"
        every { dev2.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returnsMany listOf(failedGatt2, okGatt2)
        every { failedGatt2.device } returns dev2
        every { okGatt2.device } returns dev2
        every { okGatt2.readCharacteristic(any()) } returns true
        every { okGatt2.getService(any()) } returns null
        every { okGatt2.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_SPEED_AND_CADENCE)) } returns cscService1
        val res2 = mockk<ScanResult>(relaxed = true)
        every { res2.device } returns dev2

        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res2)
        drainPostedRunnables()
        // Simulate GATT 133 disconnect on first probe -> dead GATT closed & address released for retry
        engine.getGattCallback().onConnectionStateChange(failedGatt2, 133, android.bluetooth.BluetoothProfile.STATE_DISCONNECTED)
        drainPostedRunnables()
        verify(exactly = 1) { failedGatt2.close() }
        assertFalse(engine.getHandledAddresses().contains(mac2))

        // Stale callbacks (onConnectionStateChange AND delayed onCharacteristicRead) from failedGatt2 are ignored after retry opens okGatt2
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res2)
        drainPostedRunnables()
        engine.getGattCallback().onConnectionStateChange(failedGatt2, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        drainPostedRunnables()
        verify(exactly = 0) { failedGatt2.discoverServices() }

        val staleBatChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { staleBatChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { staleBatChar.value } returns byteArrayOf(12)
        every { staleBatChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 12
        engine.getQueueMap()[mac2] = LinkedList()
        engine.getGattCallback().onCharacteristicRead(failedGatt2, staleBatChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        assertNull("Delayed onCharacteristicRead from stale GATT must not mutate metadata", engine.getBatteryMap()[mac2])
        verify(exactly = 0) { okGatt2.disconnect() }
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, mac2, any(), any(), any()) }

        engine.getGattCallback().onConnectionStateChange(okGatt2, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        drainPostedRunnables()
        engine.getGattCallback().onServicesDiscovered(okGatt2, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        engine.getGattCallback().onCharacteristicRead(okGatt2, cscChar1, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        verifyOrder {
            okGatt2.disconnect()
            okGatt2.close()
            mockCallback.onNewDeviceFound(DeviceType.BIKE_SPEED, mac2, "Rear Speed", null, -1)
        }

        // Stale queued onScanResult runnable aborted cleanly via mSessionGeneration when stopAsyncSearch() runs first
        val mac3 = "AA:BB:CC:DD:02:03"
        val dev3 = mockk<BluetoothDevice>(relaxed = true)
        every { dev3.address } returns mac3
        val res3 = mockk<ScanResult>(relaxed = true)
        every { res3.device } returns dev3
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res3)
        engine.stopAsyncSearch()
        drainPostedRunnables()
        verify(exactly = 0) { dev3.connectGatt(any(), any(), any(), any()) }
        assertTrue(engine.getHandledAddresses().isEmpty())

        // Mid-connectGatt resetTrackingState() -> returned stale BluetoothGatt is closed immediately & never stored
        val mac3b = "AA:BB:CC:DD:02:3B"
        val dev3b = mockk<BluetoothDevice>(relaxed = true)
        val staleGatt3b = mockk<BluetoothGatt>(relaxed = true)
        every { dev3b.address } returns mac3b
        every { dev3b.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } answers {
            engine.resetTrackingState()
            staleGatt3b
        }
        val res3b = mockk<ScanResult>(relaxed = true)
        every { res3b.device } returns dev3b
        engine.getScanCallback().onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, res3b)
        drainPostedRunnables()
        verifyOrder {
            staleGatt3b.disconnect()
            staleGatt3b.close()
        }
        assertFalse(engine.getGattsMap().containsKey(mac3b))

        // Gate 3 watchpoint: connected probe connectGatt returning null clears BOTH mConnectedGattProbes and mHandledAddresses
        val mac4 = "AA:BB:CC:DD:02:04"
        val dev4 = mockk<BluetoothDevice>(relaxed = true)
        every { dev4.address } returns mac4
        every { dev4.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns null
        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns listOf(dev4)
        engine.startAsyncSearch()
        drainPostedRunnables()
        assertFalse(engine.getConnectedProbes().contains(mac4))
        assertFalse(engine.getHandledAddresses().contains(mac4))

        // Concurrent resetTrackingState() / next-session GATT replacement mid-completion must NOT emit zombie onNewDeviceFound or close next-session GATT
        val radarEngine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)
        val zombieMac = "AA:BB:CC:DD:02:05"
        val zombieGatt = mockk<BluetoothGatt>(relaxed = true)
        val nextSessionGatt = mockk<BluetoothGatt>(relaxed = true)
        every { zombieGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } answers {
            radarEngine.resetTrackingState()
            radarEngine.getGattsMap()[zombieMac] = nextSessionGatt
            mockk(relaxed = true)
        }
        radarEngine.getGattsMap()[zombieMac] = zombieGatt
        radarEngine.getQueueMap()[zombieMac] = LinkedList()
        radarEngine.readNextCharacteristic(zombieMac)
        verify(exactly = 0) { mockCallback.onNewDeviceFound(DeviceType.BIKE_RADAR, zombieMac, any(), any(), any()) }
        verify(exactly = 0) { nextSessionGatt.disconnect() }
        verify(exactly = 0) { nextSessionGatt.close() }
        assertEquals(nextSessionGatt, radarEngine.getGattsMap()[zombieMac])
    }

    @Test
    @Tst("TST-CON-071.1")
    fun startAsyncSearch_suspendsPairedSessionEnforcesUnifiedQuotaAndRollsBackOnThrow_tstCon071_1() {
        BleScanCoordinator.resetForTesting()
        every { anyConstructed<ScanFilter.Builder>().setDeviceAddress(any()) } answers {
            self as ScanFilter.Builder
        }
        every { mockBluetoothAdapter.isEnabled } returns true
        assertTrue(
            BleScanCoordinator.beginPairedSearchSession(
                mockContext,
                listOf(BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37")),
                mockBluetoothAdapter,
                Build.VERSION_CODES.S
            )
        )
        assertTrue(BleScanCoordinator.isPairedSessionActive())

        // 1) Exhaust unified quota (1 used by paired session + 3 more = 4/4):
        //    startAsyncSearch suspends paired session, skips OS startScan(), keeps scanning=false,
        //    AND still probes already-connected unpaired GATT peripherals (REQ-CON-054.2, 0 scans).
        repeat(3) { assertNotNull(BleScanCoordinator.tryAcquireQuotaSlot()) }
        val alreadyConnectedMac = "AA:BB:CC:DD:99:01"
        val connectedDev = mockk<BluetoothDevice>(relaxed = true)
        val connectedGatt = mockk<BluetoothGatt>(relaxed = true)
        every { connectedDev.address } returns alreadyConnectedMac
        every { connectedDev.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns connectedGatt
        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns listOf(connectedDev)

        val throttledEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        throttledEngine.startAsyncSearch()
        drainPostedRunnables()
        assertFalse("startAsyncSearch must clear pairedSessionActive", BleScanCoordinator.isPairedSessionActive())
        assertFalse("Quota exhaustion must keep scanning=false", throttledEngine.isScanning())
        verify(exactly = 1) { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } // only paired session
        verify(exactly = 1) { connectedDev.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }
        assertEquals(connectedGatt, throttledEngine.getGattsMap()[alreadyConnectedMac])
        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns emptyList()

        // 2) startScan() throwing IllegalStateException rolls back unified quota slot cleanly
        BleScanCoordinator.resetForTesting()
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } throws IllegalStateException("BT off")
        val failingEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        failingEngine.startAsyncSearch()
        assertFalse(failingEngine.isScanning())
        assertEquals("Failed startScan must roll back unified quota slot", 0, BleScanCoordinator.getQuotaCountForTesting())
        assertFalse("Failed startScan must release interactive fence token", BleScanCoordinator.isInteractiveDiscoveryActive())
    }

    @Test
    @Tst("TST-CON-074.1")
    fun interactiveDiscovery_usesReservedSlotFencesBackgroundDefersOn4Of4AndClearsOnFailOrStop_tstCon074_1() {
        var fakeClockMs = 50_000L
        BleScanCoordinator.resetForTesting()
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        every { mockBluetoothAdapter.isEnabled } returns true

        // 1) 3/3 background slots saturate BACKGROUND, but interactive discovery immediately acquires reserved slot #4
        repeat(3) { i ->
            assertNotNull(
                BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + i * 1_000L, BleScanCoordinator.ScanPriority.BACKGROUND)
            )
        }
        assertNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + 3_000L, BleScanCoordinator.ScanPriority.BACKGROUND))

        val engine1 = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        engine1.startAsyncSearch()
        assertTrue("Interactive discovery must succeed via reserved slot #4", engine1.isScanning())
        assertTrue("Interactive fence must be active", BleScanCoordinator.isInteractiveDiscoveryActive())
        assertEquals(4, BleScanCoordinator.getQuotaCountForTesting())

        // Token ownership: a second engine acquiring its own token keeps fence alive if engine1 stops afterwards
        fakeClockMs += 35_000L
        val engine2 = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        engine2.startAsyncSearch()
        engine1.stopAsyncSearch()
        assertTrue("Stopping engine1 must NOT drop engine2's interactive fence", BleScanCoordinator.isInteractiveDiscoveryActive())

        // onScanFailed(6) clears scanning=false, releases engine2 token, and records platform rejection backoff
        engine2.getScanCallback().onScanFailed(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        assertFalse("onScanFailed must clear volatile scanning flag", engine2.isScanning())
        assertFalse("onScanFailed must release owner's interactive token", BleScanCoordinator.isInteractiveDiscoveryActive())
        assertTrue(
            "onScanFailed(6) must engage background backoff",
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs) >= 5_000L
        )

        // 2) Transient 4/4 saturation probes connected GATT AND schedules probe-preserving deferred scan launch
        BleScanCoordinator.resetForTesting()
        fakeClockMs = 200_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        postedDelayedRunnables.clear()
        postedRunnables.clear()
        repeat(4) { i ->
            assertNotNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + i * 500L, BleScanCoordinator.ScanPriority.INTERACTIVE))
        }
        val alreadyConnectedMac = "AA:BB:CC:DD:88:01"
        val connectedDev = mockk<BluetoothDevice>(relaxed = true)
        val connectedGatt = mockk<BluetoothGatt>(relaxed = true)
        every { connectedDev.address } returns alreadyConnectedMac
        every { connectedDev.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) } returns connectedGatt
        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns listOf(connectedDev)

        val deferredEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        deferredEngine.startAsyncSearch()
        drainPostedRunnables()
        assertFalse(deferredEngine.isScanning())
        assertTrue("Fence must stay held while deferred retry awaits slot", BleScanCoordinator.isInteractiveDiscoveryActive())
        assertEquals(connectedGatt, deferredEngine.getGattsMap()[alreadyConnectedMac])
        deferredEngine.getInformedMap()[alreadyConnectedMac] = true
        assertEquals("Deferred retry must be scheduled via postDelayed", 1, postedDelayedRunnables.size)
        val (retryRunnable, scheduledDelayMs) = postedDelayedRunnables.removeAt(0)
        assertEquals(30_001L, scheduledDelayMs)

        // Advance past 30s expiry and execute deferred retry -> starts scan WITHOUT resetting mBTGatts/mInformedDevices!
        fakeClockMs += scheduledDelayMs
        retryRunnable.run()
        assertTrue("Deferred retry must start interactive scan once slot opens", deferredEngine.isScanning())
        assertEquals("In-flight connected GATT probe must be preserved", connectedGatt, deferredEngine.getGattsMap()[alreadyConnectedMac])
        assertTrue("mInformedDevices must be preserved to prevent duplicate callbacks", deferredEngine.getInformedMap()[alreadyConnectedMac] == true)
        verify(exactly = 1) { connectedDev.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

        deferredEngine.stopAsyncSearch()
        assertFalse(BleScanCoordinator.isInteractiveDiscoveryActive())
        every { mockBluetoothManager.getConnectedDevices(android.bluetooth.BluetoothProfile.GATT) } returns emptyList()

        // 3) Stage 6 Bounce 1/5 Finding 2b: stopAsyncSearch stops OS scan BEFORE releasing fence token & resuming waiting bg subscriber
        BleScanCoordinator.resetForTesting()
        fakeClockMs = 300_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        every { anyConstructed<ScanFilter.Builder>().setDeviceAddress(any()) } answers { self as ScanFilter.Builder }
        val orderEvents = mutableListOf<String>()
        val bgSub = object : BleScanCoordinator.ScanSubscriber {
            override val stopUnderlyingScanOnMatch = false
            override fun matches(result: android.bluetooth.le.ScanResult, normalizedMac: String?, advertisedName: String?) = false
            override fun onTargetMatched(result: android.bluetooth.le.ScanResult, normalizedMac: String?, advertisedName: String?) {}
            override fun onScanFailed(errorCode: Int) {}
        }
        val bgHandle = BleScanCoordinator.subscribe(
            mockContext, mockBluetoothAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            bgSub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, bgHandle.status)
        val orderEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        orderEngine.startAsyncSearch()
        assertTrue(orderEngine.isScanning())
        every { mockScanner.stopScan(any<ScanCallback>()) } answers { orderEvents.add("stopScan") }
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } answers { orderEvents.add("bgResumedStartScan") }
        orderEngine.stopAsyncSearch()
        assertEquals(listOf("stopScan", "bgResumedStartScan"), orderEvents)
        assertFalse(BleScanCoordinator.isInteractiveDiscoveryActive())
        BleScanCoordinator.unsubscribe(bgHandle.token)

        // 4) Permission revoked before deferred retry fires releases interactive fence cleanly (zero leak)
        BleScanCoordinator.resetForTesting()
        fakeClockMs = 400_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        postedDelayedRunnables.clear()
        repeat(4) { i ->
            assertNotNull(BleScanCoordinator.tryAcquireQuotaSlot(fakeClockMs + i * 500L, BleScanCoordinator.ScanPriority.INTERACTIVE))
        }
        val permRevokedEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        permRevokedEngine.startAsyncSearch()
        assertTrue(BleScanCoordinator.isInteractiveDiscoveryActive())
        val (permRetry, permDelay) = postedDelayedRunnables.removeAt(0)
        every { ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_SCAN) } returns PackageManager.PERMISSION_DENIED
        fakeClockMs += permDelay
        permRetry.run()
        assertFalse("Permission-revoked deferred retry must release interactive fence", BleScanCoordinator.isInteractiveDiscoveryActive())
        every { ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_SCAN) } returns PackageManager.PERMISSION_GRANTED

        // 5) Stage 6 Bounce 2/5 Findings 1 & 2: interactive startScan() preserves active background cooldown,
        //    and interactive onScanFailed(6) records rejection BEFORE releasing fence -> 0 resumed background startScan() calls
        BleScanCoordinator.resetForTesting()
        fakeClockMs = 500_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        assertTrue(BleScanCoordinator.recordPlatformScanRejection(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY, fakeClockMs))
        assertEquals(5_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))
        val cooldownPreservingEngine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        cooldownPreservingEngine.startAsyncSearch()
        assertTrue(cooldownPreservingEngine.isScanning())
        // Interactive startScan() alone MUST NOT clear background cooldown prior to onScanResult
        assertTrue(
            "Interactive startScan() must NOT wipe active background rejection cooldown before onScanResult",
            BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs) >= 5_000L
        )
        cooldownPreservingEngine.stopAsyncSearch()

        // Interactive onScanFailed(6) with a waiting background subscriber MUST NOT synchronously resume background scan!
        BleScanCoordinator.resetForTesting()
        fakeClockMs = 600_000L
        BleScanCoordinator.clockMsProvider = { fakeClockMs }
        every { anyConstructed<ScanFilter.Builder>().setDeviceAddress(any()) } answers { self as ScanFilter.Builder }
        var resumedStartScans = 0
        val waitingBgHandle = BleScanCoordinator.subscribe(
            mockContext, mockBluetoothAdapter, BleScanCoordinator.TargetSpec("C6:CC:E3:F5:F0:37"),
            bgSub, Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(BleScanCoordinator.SubscribeStatus.STARTED_NEW, waitingBgHandle.status)
        val failingInteractive = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        failingInteractive.startAsyncSearch()
        assertTrue(failingInteractive.isScanning())
        every { mockScanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } answers {
            resumedStartScans++
        }
        failingInteractive.getScanCallback().onScanFailed(BleScanCoordinator.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        assertEquals("Interactive onScanFailed(6) must engage backoff BEFORE releasing fence (0 resumed bg startScan)", 0, resumedStartScans)
        assertFalse("No resumed background OS scan may start after interactive onScanFailed(6)", BleScanCoordinator.isOsScanning())
        assertFalse(BleScanCoordinator.isInteractiveDiscoveryActive())
        assertEquals(5_000L, BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.BACKGROUND, fakeClockMs))
        BleScanCoordinator.unsubscribe(waitingBgHandle.token)
    }

    @Test
    @Tst("TST-CON-073.2")
    fun stopWithoutScanPermissionNullAdapterClonedReadAndRadarGarminMemberParity_tstCon073_2() {
        // 1) stopAsyncSearch() clears volatile scanning and resets/closes open probes even when BLUETOOTH_SCAN is revoked or adapter is null
        val engine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val probeGatt = mockk<BluetoothGatt>(relaxed = true)
        engine.scanning = true
        engine.getGattsMap()["AA:BB:CC:DD:EE:91"] = probeGatt

        every { ContextCompat.checkSelfPermission(mockContext, Manifest.permission.BLUETOOTH_SCAN) } returns PackageManager.PERMISSION_DENIED
        engine.stopAsyncSearch()
        drainPostedRunnables()
        assertFalse("stopAsyncSearch must clear scanning even when BLUETOOTH_SCAN is revoked", engine.isScanning())
        assertTrue("stopAsyncSearch must clear open GATT map", engine.getGattsMap().isEmpty())
        verify(exactly = 1) { probeGatt.close() }

        // Null adapter in both startAsyncSearch() and stopAsyncSearch() must never NPE
        val nullAdapterEngine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        nullAdapterEngine.mBluetoothAdapter = null
        nullAdapterEngine.startAsyncSearch()
        assertFalse(nullAdapterEngine.isScanning())
        nullAdapterEngine.scanning = true
        nullAdapterEngine.stopAsyncSearch()
        assertFalse(nullAdapterEngine.isScanning())

        // 2) onCharacteristicRead clones characteristic.getValue() synchronously before posting to mHandler
        val cloneEngine = TestSearchEngine(mockContext, DeviceType.HRM, mockCallback)
        val addr = "AA:BB:CC:DD:EE:92"
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val dev = mockk<BluetoothDevice>(relaxed = true)
        every { gatt.device } returns dev
        every { dev.address } returns addr
        val mutablePayload = "Garmin\u0000".toByteArray(java.nio.charset.StandardCharsets.UTF_8)
        val mfgChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mfgChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { mfgChar.value } returns mutablePayload
        every { mfgChar.getValue() } returns mutablePayload

        cloneEngine.getGattsMap()[addr] = gatt
        cloneEngine.getQueueMap()[addr] = java.util.LinkedList()
        cloneEngine.getGattCallback().onCharacteristicRead(gatt, mfgChar, BluetoothGatt.GATT_SUCCESS)
        // Mutate underlying buffer BEFORE posted handler runnable executes
        mutablePayload.fill('X'.code.toByte())
        drainPostedRunnables()
        verify(exactly = 1) { mockCallback.onNewDeviceFound(DeviceType.HRM, addr, any(), "Garmin", any()) }

        // 3) BIKE_RADAR discovery accepts UUID_SERVICE_GARMIN_MEMBER symmetrically in readNextCharacteristic()
        val radarEngine = TestSearchEngine(mockContext, DeviceType.BIKE_RADAR, mockCallback)
        val radarAddr = "AA:BB:CC:DD:EE:93"
        val radarGatt = mockk<BluetoothGatt>(relaxed = true)
        every { radarGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns null
        every { radarGatt.getService(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER) } returns mockk(relaxed = true)
        radarEngine.getGattsMap()[radarAddr] = radarGatt
        radarEngine.getQueueMap()[radarAddr] = java.util.LinkedList()

        radarEngine.readNextCharacteristic(radarAddr)
        verify(exactly = 1) { mockCallback.onNewDeviceFound(DeviceType.BIKE_RADAR, radarAddr, any(), any(), any()) }
        verify(exactly = 1) { radarGatt.close() }
    }

    @Test
    @Tst("TST-CON-085.3")
    fun bikePowerRediscovery_preservesExistingBalanceScaleBits16To17ViaBitwiseOr_tstCon085_3() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        val addr = "AA:BB:CC:DD:EE:94"
        val deviceId = 777L
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val dev = mockk<BluetoothDevice>(relaxed = true)
        every { gatt.device } returns dev
        every { dev.address } returns addr
        every { gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns mockk(relaxed = true)

        // Existing persisted flags carry AUTO_CORRECTED_ONE_PERCENT (bits 16..17) + Offset Compensation (bit 13)
        val existingFlags = com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.withPowerBalanceScaleMode(
            com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.addOffsetCompensationFlag(0),
            com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
        )
        every { mockDevicesDbManager.getDeviceId(DeviceType.BIKE_POWER, addr) } returns deviceId
        every { mockDevicesDbManager.getBikePowerSensorFlags(deviceId) } returns existingFlags

        // Newly read 0x2A65 feature characteristic reports Pedal Power Balance (bit 0) + Crank (bit 3)
        val featurePayload = byteArrayOf(0x09.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte())
        val featureChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { featureChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE
        every { featureChar.value } returns featurePayload
        every { featureChar.getValue() } returns featurePayload
        every { featureChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, 0) } returns 0x09

        engine.getGattsMap()[addr] = gatt
        engine.getQueueMap()[addr] = java.util.LinkedList()
        engine.getGattCallback().onCharacteristicRead(gatt, featureChar, BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()

        val savedFlagsSlot = slot<Int>()
        verify(exactly = 1) { mockDevicesDbManager.putBikePowerSensorFlags(deviceId, capture(savedFlagsSlot)) }
        val saved = savedFlagsSlot.captured
        assertEquals(
            com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT,
            com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.getPowerBalanceScaleMode(saved)
        )
        assertTrue(com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.isPowerBalanceSupported(saved))
        assertTrue(com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.isCrankRevolutionDataSupported(saved))
        assertTrue(com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.isOffsetCompensationSupported(saved))
    }

    @Suppress("DEPRECATION")
    @Test
    @Tst("TST-CON-086.2")
    fun battery0x2A19_failedEmptyAndOutOfRangeRejectedWithBoundedPerAddressWarning_whileValid0To100Accepted_tstCon086_2() {
        val engine = TestSearchEngine(mockContext, DeviceType.BIKE_POWER, mockCallback)
        val addr = "C1:22:33:44:55:91"
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val dev = mockk<BluetoothDevice>(relaxed = true)
        every { gatt.device } returns dev
        every { dev.address } returns addr
        every { gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns mockk(relaxed = true)
        every { gatt.readCharacteristic(any()) } returns true

        val batChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { batChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { batChar.getUuid() } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        // Deliberately stub getIntValue to 42 to prove empty-array fallback is NOT used
        every { batChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 42

        engine.getGattsMap()[addr] = gatt
        engine.getQueueMap()[addr] = java.util.LinkedList(listOf(batChar, batChar, batChar, batChar, batChar))

        io.mockk.clearStaticMockk(Log::class, answers = false, recordedCalls = true)

        // 1. Failed read (status != GATT_SUCCESS) even with {0x00} bytes -> rejected, 1 bounded Log.w
        every { batChar.value } returns byteArrayOf(0x00)
        every { batChar.getValue() } returns byteArrayOf(0x00)
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, BluetoothGatt.GATT_READ_NOT_PERMITTED)
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(0x00), BluetoothGatt.GATT_FAILURE)
        drainPostedRunnables()
        assertFalse("Failed 0x2A19 read must not populate mBatteryPercentage", engine.getBatteryMap().containsKey(addr))
        verify(exactly = 1) { Log.w(any<String>(), match<String> { it.contains("0x2A19") && it.contains("failed") }) }

        // 2. Empty array & out-of-range (255, 101) -> rejected, 1 bounded Log.w
        engine.getQueueMap()[addr] = java.util.LinkedList(listOf(batChar, batChar, batChar))
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(), BluetoothGatt.GATT_SUCCESS)
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(0xFF.toByte()), BluetoothGatt.GATT_SUCCESS)
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(101.toByte()), BluetoothGatt.GATT_SUCCESS)
        drainPostedRunnables()
        assertFalse("Invalid 0x2A19 payloads must not populate mBatteryPercentage", engine.getBatteryMap().containsKey(addr))
        verify(exactly = 1) { Log.w(any<String>(), match<String> { it.contains("0x2A19") && it.contains("invalid") }) }

        // 3. Completing discovery reports -1 (unknown)
        engine.getQueueMap()[addr] = java.util.LinkedList()
        engine.readNextCharacteristic(addr)
        drainPostedRunnables()
        verify(exactly = 1) { mockCallback.onNewDeviceFound(DeviceType.BIKE_POWER, addr, any(), any(), eq(-1)) }

        // 4. resetTrackingState() clears per-address diagnostic latches and accepts valid 0..100 values
        engine.resetTrackingState()
        engine.getGattsMap()[addr] = gatt
        for (valid in listOf(0, 1, 73, 100)) {
            engine.getQueueMap()[addr] = java.util.LinkedList(listOf(batChar))
            engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(valid.toByte()), BluetoothGatt.GATT_SUCCESS)
            drainPostedRunnables()
            assertEquals(valid, engine.getBatteryMap()[addr])
        }
        // After resetTrackingState(), another failed read emits a fresh warning
        engine.getQueueMap()[addr] = java.util.LinkedList(listOf(batChar))
        engine.getGattCallback().onCharacteristicRead(gatt, batChar, byteArrayOf(0x00), BluetoothGatt.GATT_READ_NOT_PERMITTED)
        drainPostedRunnables()
        verify(exactly = 2) { Log.w(any<String>(), match<String> { it.contains("0x2A19") && it.contains("failed") }) }
    }
}

