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

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying BLE Random Static MAC address classification,
 * scan assistance lifecycle management, and configurable search timeouts (REQ-CON-023, TST-CON-023).
 */
class MyBTLEDeviceAddressAndSearchTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockBtManager: BluetoothManager
    private lateinit var mockAdapter: BluetoothAdapter
    private lateinit var mockScanner: BluetoothLeScanner
    private lateinit var mockDevice: BluetoothDevice

    private class ConcreteBTLEDevice(
        context: Context,
        sensorManager: MySensorManager,
        address: String,
        var testSdkInt: Int = Build.VERSION.SDK_INT
    ) : MyBTLEDevice(context, sensorManager, DeviceType.HRM, 1L, address) {
        override fun getBuildVersionSdkInt(): Int = testSdkInt
        override fun addSensors() {}
        override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {}

        fun isScanning(): Boolean = isScanningForTesting
        fun getScanCallback(): ScanCallback? = scanCallbackForTesting
        fun invokeDisconnectFromGatt() = disconnectFromGatt()
        fun getSearchTimeoutRunnableRef(): Runnable = searchTimeoutRunnable
        fun setGatt(gatt: BluetoothGatt?) { mBluetoothGatt = gatt }
        fun getGatt(): BluetoothGatt? = mBluetoothGatt
        fun getGattCallback(): BluetoothGattCallback = gattCallbackForTesting
        fun getState(): State = mState
    }

    @Before
    fun setUp() {
        MyBTLEDevice.clearScanTimestampsForTesting()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.w(any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_SCAN)
        } returns PackageManager.PERMISSION_GRANTED
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_ADMIN)
        } returns PackageManager.PERMISSION_GRANTED
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(ActivityCompat::class)
        every {
            ActivityCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        mockkConstructor(android.content.Intent::class)
        every { anyConstructed<android.content.Intent>().setPackage(any()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<String>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Int>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Long>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<java.io.Serializable>()) } answers { self as android.content.Intent }

        mockkStatic(Looper::class)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { Looper.getMainLooper() } returns mockLooper

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers {
            true
        }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers {}
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } answers {}

        mockkConstructor(android.bluetooth.le.ScanFilter.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().setDeviceAddress(any()) } answers { self as android.bluetooth.le.ScanFilter.Builder }
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().build() } returns mockk(relaxed = true)

        mockkConstructor(android.bluetooth.le.ScanSettings.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().setScanMode(any()) } answers { self as android.bluetooth.le.ScanSettings.Builder }
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().build() } returns mockk(relaxed = true)

        mockContext = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockBtManager = mockk(relaxed = true)
        mockAdapter = mockk(relaxed = true)
        mockScanner = mockk(relaxed = true)
        mockDevice = mockk(relaxed = true)

        every { mockContext.mainLooper } returns mockLooper
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        every { mockAdapter.getRemoteDevice(any<String>()) } returns mockDevice
        every { mockDevice.connectGatt(any(), any(), any(), any()) } returns mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testIsRandomStaticAddress_classifiesCorrectly() {
        // Bit 47 and 46 == 11b (first byte & 0xC0 == 0xC0)
        assertTrue(MyBTLEDevice.isRandomStaticAddress("C6:CC:E3:F5:F0:37")) // 0xC6 = 1100_0110
        assertTrue(MyBTLEDevice.isRandomStaticAddress("E8:4D:74:07:F4:DD")) // 0xE8 = 1110_1000
        assertTrue(MyBTLEDevice.isRandomStaticAddress("FE:00:11:22:33:44")) // 0xFE = 1111_1110
        assertTrue(MyBTLEDevice.isRandomStaticAddress("C0:00:00:00:00:00")) // 0xC0 = 1100_0000
        assertTrue(MyBTLEDevice.isRandomStaticAddress("c6:cc:e3:f5:f0:37")) // case-insensitive

        // Public addresses (bit 47..46 != 11b)
        assertFalse(MyBTLEDevice.isRandomStaticAddress("00:1A:7D:DA:71:13")) // 0x00
        assertFalse(MyBTLEDevice.isRandomStaticAddress("44:55:66:77:88:99")) // 0x44 = 0100_0100
        assertFalse(MyBTLEDevice.isRandomStaticAddress("80:00:00:00:00:00")) // 0x80 = 1000_0000
        assertFalse(MyBTLEDevice.isRandomStaticAddress("3F:FF:FF:FF:FF:FF")) // 0x3F = 0011_1111

        // Malformed / invalid / null
        assertFalse(MyBTLEDevice.isRandomStaticAddress(null))
        assertFalse(MyBTLEDevice.isRandomStaticAddress(""))
        assertFalse(MyBTLEDevice.isRandomStaticAddress("   "))
        assertFalse(MyBTLEDevice.isRandomStaticAddress("C6:CC:E3"))
        assertFalse(MyBTLEDevice.isRandomStaticAddress("not-a-valid-address"))
        assertFalse(MyBTLEDevice.isRandomStaticAddress("ZZ:00:11:22:33:44"))
    }

    @Test
    fun testScanAssistance_startsScanWithAddressFilter() {
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, "C6:CC:E3:F5:F0:37")

        device.startSearching()

        assertTrue(device.isScanning())
        verify { mockScanner.startScan(any<List<android.bluetooth.le.ScanFilter>>(), any<android.bluetooth.le.ScanSettings>(), any<ScanCallback>()) }
    }

    @Test
    fun testScanAssistance_stopsScanOnTimeout() {
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, "C6:CC:E3:F5:F0:37")
        device.startSearching()
        assertTrue(device.isScanning())

        device.getSearchTimeoutRunnableRef().run()

        assertFalse(device.isScanning())
        verify { mockScanner.stopScan(any<ScanCallback>()) }
    }

    @Test
    fun testScanAssistance_stopsScanOnDisconnect() {
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, "C6:CC:E3:F5:F0:37")
        device.startSearching()
        assertTrue(device.isScanning())

        device.invokeDisconnectFromGatt()

        assertFalse(device.isScanning())
        verify { mockScanner.stopScan(any<ScanCallback>()) }
    }

    @Test
    fun testScanAssistance_stopsScanOnShutDown() {
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, "C6:CC:E3:F5:F0:37")
        device.startSearching()
        assertTrue(device.isScanning())

        device.shutDown()

        assertFalse(device.isScanning())
        verify { mockScanner.stopScan(any<ScanCallback>()) }
    }

    @Test
    fun testScanAssistance_connectsGattUponScanResultDiscovery() {
        val address = "C6:CC:E3:F5:F0:37"
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        device.startSearching()
        assertTrue(device.isScanning())

        val callback = device.getScanCallback()
        assertNotNull(callback)

        val mockScanResult = mockk<ScanResult>(relaxed = true)
        val mockDiscoveredDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockScanResult.device } returns mockDiscoveredDevice
        every { mockDiscoveredDevice.address } returns address
        every { mockDiscoveredDevice.connectGatt(any(), any(), any(), any()) } returns mockk(relaxed = true)

        callback!!.onScanResult(0, mockScanResult)

        assertFalse(device.isScanning())
        verify { mockDiscoveredDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE) }
    }

    @Test
    fun testScanAssistance_connectsPublicAddressWithC0ToFCOui() {
        // Public IEEE MAC with 0xD0 OUI (e.g. Intel controller D0:C6:37:33:67:AA) - REQ-SET-099.1, TST-SET-099.1
        val address = "D0:C6:37:33:67:AA"
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        device.startSearching()
        assertTrue(device.isScanning())

        val callback = device.getScanCallback()
        assertNotNull(callback)

        val mockScanResult = mockk<ScanResult>(relaxed = true)
        val mockDiscoveredDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockScanResult.device } returns mockDiscoveredDevice
        every { mockDiscoveredDevice.address } returns address
        every { mockDiscoveredDevice.connectGatt(any(), any(), any(), any()) } returns mockk(relaxed = true)

        callback!!.onScanResult(0, mockScanResult)

        assertFalse(device.isScanning())
        verify { mockDiscoveredDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE) }
    }

    @Test
    fun testScanAssistance_connectsRandomStaticAddress() {
        // Random Static MAC - REQ-SET-099.1, TST-SET-099.2
        val address = "E8:4D:74:07:F4:DD"
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        device.startSearching()
        assertTrue(device.isScanning())

        val callback = device.getScanCallback()
        assertNotNull(callback)

        val mockScanResult = mockk<ScanResult>(relaxed = true)
        val mockDiscoveredDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockScanResult.device } returns mockDiscoveredDevice
        every { mockDiscoveredDevice.address } returns address
        every { mockDiscoveredDevice.connectGatt(any(), any(), any(), any()) } returns mockk(relaxed = true)

        callback!!.onScanResult(0, mockScanResult)

        assertFalse(device.isScanning())
        verify { mockDiscoveredDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE) }
    }

    @Test
    fun testScanAssistance_replacesExistingGattAndIgnoresStaleCallbacks() {
        // REQ-SET-099.2, REQ-SET-099.4, TST-SET-099.3
        val address = "D0:C6:37:33:67:AA"
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        device.startSearching()
        assertTrue(device.isScanning())

        // Simulate an existing speculative GATT handle
        val mockSpeculativeGatt = mockk<BluetoothGatt>(relaxed = true)
        device.setGatt(mockSpeculativeGatt)

        val callback = device.getScanCallback()
        assertNotNull(callback)

        val mockScanResult = mockk<ScanResult>(relaxed = true)
        val mockDiscoveredDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockNewGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockScanResult.device } returns mockDiscoveredDevice
        every { mockDiscoveredDevice.address } returns address
        every { mockDiscoveredDevice.connectGatt(any(), any(), any(), any()) } returns mockNewGatt

        callback!!.onScanResult(0, mockScanResult)

        // Speculative GATT was closed and replaced
        verify { mockSpeculativeGatt.disconnect() }
        verify { mockSpeculativeGatt.close() }
        assertEquals(mockNewGatt, device.getGatt())

        // Stale callback from old speculative GATT must be ignored
        val gattCallback = device.getGattCallback()
        gattCallback.onConnectionStateChange(mockSpeculativeGatt, 0, android.bluetooth.BluetoothProfile.STATE_DISCONNECTED)

        // Device should NOT transition to DISCONNECTED or clobber mBluetoothGatt
        assertEquals(mockNewGatt, device.getGatt())
        assertNotEquals(MyBTLEDevice.State.DISCONNECTED, device.getState())
    }

    @Test
    fun testStartSearching_scanFailsToStart_fallsBackToDirectConnect() {
        // REQ-SET-099.1, TST-SET-099.4
        every { mockAdapter.bluetoothLeScanner } returns null

        val address = "D0:C6:37:33:67:AA"
        val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        device.startSearching()

        assertFalse(device.isScanning())
        verify { mockDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE) }
    }

    /**
     * TST-CON-051.3 / TST-SET-125.2: Verify scan-assist onScanResult connects GATT while in decoupled
     * background reconnect (mIsBackgroundReconnecting=true, mState=DISCONNECTED) without State.SEARCHING
     * for a session-connected sensor (mHasConnectedInSession=true), whereas never-connected devices
     * skip scan-assist during background reconnect.
     */
    @Test
    fun testScanAssistance_onScanResult_connectsDuringDecoupledBackgroundReconnect() {
        TrainingApplication.setTrackingModeForTesting(com.atrainingtracker.trainingtracker.TrackingMode.TRACKING)
        try {
            val address = "D0:C6:37:33:67:AA"
            val device = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
            device.setHasConnectedInSessionForTesting(true)
            device.startSearching()
            assertTrue(device.isScanning())

            // Simulate search timeout transitioning out of SEARCHING into decoupled background reconnect
            device.getSearchTimeoutRunnableRef().run()
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getState())
            assertFalse(device.isSearching)

            // Re-run background reconnect via mReconnectRunnable -> session-connected sensor uses scan-assist
            device.reconnectRunnable.run()
            assertTrue(device.isScanning())
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getState())
            assertFalse(device.isSearching)

            val callback = device.getScanCallback()
            assertNotNull(callback)

            val mockScanResult = mockk<ScanResult>(relaxed = true)
            val mockDiscoveredDevice = mockk<BluetoothDevice>(relaxed = true)
            every { mockScanResult.device } returns mockDiscoveredDevice
            every { mockDiscoveredDevice.address } returns address
            every { mockDiscoveredDevice.connectGatt(any(), any(), any(), any()) } returns mockk(relaxed = true)

            callback!!.onScanResult(0, mockScanResult)

            assertFalse(device.isScanning())
            verify { mockDiscoveredDevice.connectGatt(mockContext, false, any<BluetoothGattCallback>(), BluetoothDevice.TRANSPORT_LE) }

            // Contrast (TST-SET-125.2): never-connected device during TRACKING skips scan-assist in background reconnect
            val absentDevice = ConcreteBTLEDevice(mockContext, mockSensorManager, "D0:C6:37:33:67:BB")
            absentDevice.reconnectRunnable.run()
            assertFalse("Never-connected device must not start scan-assist in background reconnect", absentDevice.isScanning())
        } finally {
            TrainingApplication.setTrackingModeForTesting(com.atrainingtracker.trainingtracker.TrackingMode.READY)
        }
    }

    @Tst("TST-CON-071.2")
    @Test
    fun publicMacInC0ToFfRange_api33ScanAssistNoPoisonAlternatesAndPersistsOnDirectConnect_tstCon071_2() {
        val address = "D0:C6:37:33:67:AA"
        val requestedTypes = mutableListOf<Int>()
        val mockPublicDev = mockk<BluetoothDevice>(relaxed = true)
        val mockRandomDev = mockk<BluetoothDevice>(relaxed = true)
        val mockRandomGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockPublicGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockRandomDev.address } returns address
        every { mockPublicDev.address } returns address
        every { mockRandomGatt.device } returns mockRandomDev
        every { mockPublicGatt.device } returns mockPublicDev
        every { mockRandomDev.connectGatt(any(), any(), any(), any()) } returns mockRandomGatt
        every { mockPublicDev.connectGatt(any(), any(), any(), any()) } returns mockPublicGatt
        every { mockAdapter.getRemoteLeDevice(address, any()) } answers {
            val type = secondArg<Int>()
            requestedTypes.add(type)
            if (type == BluetoothDevice.ADDRESS_TYPE_PUBLIC) mockPublicDev else mockRandomDev
        }

        // 1) Pure scan-assist timeout (mBluetoothGatt == null) must NOT trigger direct-connect alternation
        val scanOnlyDev = ConcreteBTLEDevice(mockContext, mockSensorManager, address, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        scanOnlyDev.startSearching()
        assertTrue(scanOnlyDev.isScanning())
        assertNull("Scan-assist path must not open speculative GATT before match in READY", scanOnlyDev.getGatt())
        scanOnlyDev.getSearchTimeoutRunnableRef().run()
        assertEquals(
            "Pure scan-assist timeout must preserve RANDOM initial heuristic",
            BluetoothDevice.ADDRESS_TYPE_RANDOM,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, address)
        )

        // 2) API 34 scan-assist connect -> STATE_CONNECTED must NOT poison store with heuristic RANDOM
        scanOnlyDev.startSearching()
        val scanResult = mockk<ScanResult>(relaxed = true)
        val scanResolvedDev = mockk<BluetoothDevice>(relaxed = true)
        val scanGatt = mockk<BluetoothGatt>(relaxed = true)
        every { scanResult.device } returns scanResolvedDev
        every { scanResolvedDev.address } returns address
        every { scanResolvedDev.connectGatt(any(), any(), any(), any()) } returns scanGatt
        every { scanGatt.device } returns scanResolvedDev
        scanOnlyDev.getScanCallback()!!.onScanResult(0, scanResult)
        scanOnlyDev.getGattCallback().onConnectionStateChange(
            scanGatt, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED
        )
        assertEquals(
            "API 34 scan-assist connect must leave store unpoisoned (UNKNOWN)",
            BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN,
            BleAddressTypeStore.getPersistedAddressType(mockContext, address)
        )

        // 3) Direct connect (no scanner & no fresh cache): Try 1 uses RANDOM -> timeout -> Try 2 alternates to PUBLIC -> STATE_CONNECTED persists PUBLIC
        BleScanCoordinator.clearQuotaForTesting()
        every { mockAdapter.bluetoothLeScanner } returns null
        requestedTypes.clear()
        val directDev = ConcreteBTLEDevice(mockContext, mockSensorManager, address, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        directDev.startSearching()
        assertEquals(listOf(BluetoothDevice.ADDRESS_TYPE_RANDOM), requestedTypes)
        assertEquals(mockRandomGatt, directDev.getGatt())

        // Timeout on direct RANDOM attempt records failure -> next attempt alternates to PUBLIC
        directDev.getSearchTimeoutRunnableRef().run()
        directDev.startSearching()
        assertEquals(
            listOf(BluetoothDevice.ADDRESS_TYPE_RANDOM, BluetoothDevice.ADDRESS_TYPE_PUBLIC),
            requestedTypes
        )
        assertEquals(mockPublicGatt, directDev.getGatt())

        // Direct PUBLIC connect succeeds -> confirms and persists ADDRESS_TYPE_PUBLIC!
        directDev.getGattCallback().onConnectionStateChange(
            mockPublicGatt, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED
        )
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.getPersistedAddressType(mockContext, address)
        )
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, address)
        )
    }

    @Tst("TST-CON-071.2")
    @Test
    fun connectGatt_executesOutsideGattLockAcrossDirectAndScanAssistPaths_tstCon071_2() {
        val address = "C6:CC:E3:F5:F0:37"
        val gattLockField = MyBTLEDevice::class.java.getDeclaredField("mGattLock").apply { isAccessible = true }

        // 1) Direct triggerGattConnect executes connectGatt with mGattLock released (0 Binder IPC under lock)
        every { mockAdapter.bluetoothLeScanner } returns null
        val directDev = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        val directLock = gattLockField.get(directDev)
        var heldInDirectConnect: Boolean? = null
        every { mockDevice.connectGatt(any(), any(), any(), any()) } answers {
            heldInDirectConnect = Thread.holdsLock(directLock)
            mockk<BluetoothGatt>(relaxed = true)
        }
        directDev.startSearching()
        assertEquals("triggerGattConnect must release mGattLock before connectGatt", false, heldInDirectConnect)

        // 2) Scan-assist handleScanAssistMatched executes connectGatt on mHandler with mGattLock released
        BleScanCoordinator.resetForTesting()
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        val scanDev = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        val scanLock = gattLockField.get(scanDev)
        var heldInScanConnect: Boolean? = null
        val mockScanResult = mockk<ScanResult>(relaxed = true)
        val mockDiscovered = mockk<BluetoothDevice>(relaxed = true)
        every { mockScanResult.device } returns mockDiscovered
        every { mockDiscovered.address } returns address
        every { mockDiscovered.connectGatt(any(), any(), any(), any()) } answers {
            heldInScanConnect = Thread.holdsLock(scanLock)
            mockk<BluetoothGatt>(relaxed = true)
        }
        scanDev.startSearching()
        scanDev.getScanCallback()!!.onScanResult(0, mockScanResult)
        assertEquals("handleScanAssistMatched must release mGattLock before connectGatt", false, heldInScanConnect)

        // 3) Concurrent shutDown() mid-connectGatt closes returned handle cleanly outside mGattLock
        BleScanCoordinator.resetForTesting()
        every { mockAdapter.bluetoothLeScanner } returns null
        val racingDev = ConcreteBTLEDevice(mockContext, mockSensorManager, address)
        val staleGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockDevice.connectGatt(any(), any(), any(), any()) } answers {
            racingDev.shutDown()
            staleGatt
        }
        racingDev.startSearching()
        verify(atLeast = 1) { staleGatt.disconnect() }
        verify(atLeast = 1) { staleGatt.close() }
        assertNull(racingDev.getGatt())
    }

    @Suppress("DEPRECATION")
    @Tst("TST-CON-072.2")
    @Test
    fun scanAssistReplacementAndStaleConnectedSearch_clearsQueuesUnregistersAndConfiguresNewGatt_tstCon072_2() {
        val address = "C6:CC:E3:F5:F0:37"
        val gatt1 = mockk<BluetoothGatt>(relaxed = true)
        val gatt2 = mockk<BluetoothGatt>(relaxed = true)
        val gatt3 = mockk<BluetoothGatt>(relaxed = true)
        val hrService = mockk<android.bluetooth.BluetoothGattService>(relaxed = true)
        every { hrService.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { gatt1.getService(any()) } returns null
        every { gatt2.getService(any()) } returns null
        every { gatt3.getService(any()) } returns null
        every { gatt1.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrService
        every { gatt2.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrService
        every { gatt3.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrService
        every { gatt3.discoverServices() } returns true
        every { gatt1.writeDescriptor(any()) } returns true
        every { gatt2.writeDescriptor(any()) } returns true

        var unregisterCalls = 0
        var teardownCleanupCalls = 0
        val configuredGatts = mutableListOf<BluetoothGatt>()
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 722L, address) {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            override fun unregisterSensors() { unregisterCalls++; super.unregisterSensors() }
            override fun onGattTeardownCleanup() { teardownCleanupCalls++ }
            override fun configureServices(gatt: BluetoothGatt) { configuredGatts.add(gatt) }
            fun isSensorsRegisteredForTest(): Boolean = sensorsRegistered()
            fun registerForTest() { registerSensors() }
            fun setBatteryForTest(c: BluetoothGattCharacteristic?) { mBatteryCharacteristic = c }
            fun getBatteryForTest(): BluetoothGattCharacteristic? = mBatteryCharacteristic
            fun getStateForTest(): State = mState
            fun getGattForTest(): BluetoothGatt? = mBluetoothGatt
        }

        // 1. Stale connected startSearching() (e.g., watchdog-starved radar) clears queues/battery, unregisters, cleans up, and closes gatt1
        every { mockAdapter.bluetoothLeScanner } returns null
        every { mockDevice.connectGatt(any(), any(), any(), any()) } returns gatt2
        device.setBluetoothGattForTesting(gatt1)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.registerForTest()
        device.setBatteryForTest(mockk(relaxed = true))
        device.enqueueWriteDescriptor(mockk(relaxed = true), byteArrayOf(0x01))
        assertTrue(device.isGattOperationPendingForTesting)

        device.startSearching()
        assertEquals(1, unregisterCalls)
        assertEquals(1, teardownCleanupCalls)
        assertFalse("startSearching stale teardown must clear sensorsRegistered", device.isSensorsRegisteredForTest())
        assertFalse("startSearching stale teardown must clear mGattOperationPending", device.isGattOperationPendingForTesting)
        assertNull("startSearching stale teardown must clear mBatteryCharacteristic", device.getBatteryForTest())
        verify(atLeast = 1) { gatt1.disconnect() }
        verify(atLeast = 1) { gatt1.close() }
        assertSame("Direct fallback must attach replacement gatt2 after closing stale gatt1", gatt2, device.getGattForTest())

        // 2. Scan-assist onScanResult replacement with registered sensors & pending queue clears everything and configures gatt3
        BleScanCoordinator.resetForTesting()
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        device.setStateForTesting(MyBTLEDevice.State.SEARCHING)
        device.registerForTest()
        device.setBatteryForTest(mockk(relaxed = true))
        device.enqueueWriteDescriptor(mockk(relaxed = true), byteArrayOf(0x02))
        val startScanMethod = MyBTLEDevice::class.java.getDeclaredMethod("startScanAssistance", BluetoothAdapter::class.java)
        startScanMethod.isAccessible = true
        startScanMethod.invoke(device, mockAdapter)

        val scanResult = mockk<ScanResult>(relaxed = true)
        val scannedDev = mockk<BluetoothDevice>(relaxed = true)
        every { scanResult.device } returns scannedDev
        every { scannedDev.address } returns address
        every { scannedDev.connectGatt(any(), any(), any(), any()) } returns gatt3

        device.scanCallbackForTesting!!.onScanResult(0, scanResult)
        assertEquals(2, unregisterCalls)
        assertEquals(2, teardownCleanupCalls)
        assertFalse(device.isGattOperationPendingForTesting)
        assertNull(device.getBatteryForTest())
        verify(atLeast = 1) { gatt2.disconnect() }
        verify(atLeast = 1) { gatt2.close() }
        assertSame(gatt3, device.getGattForTest())

        // Connect + discover services on gatt3 -> configureServices(gatt3) executes cleanly
        device.gattCallbackForTesting.onConnectionStateChange(gatt3, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        device.gattCallbackForTesting.onServicesDiscovered(gatt3, BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())
        assertEquals(listOf(gatt3), configuredGatts)

        // 3. Stale DISCONNECTED passive GATT on startSearching() closes stale gatt3 and attaches fresh gatt4 (TST-CON-051.4)
        BleScanCoordinator.resetForTesting()
        val gatt4 = mockk<BluetoothGatt>(relaxed = true)
        every { mockAdapter.bluetoothLeScanner } returns null
        every { mockDevice.connectGatt(any(), any(), any(), any()) } returns gatt4
        device.setStateForTesting(MyBTLEDevice.State.DISCONNECTED)
        device.setBluetoothGattForTesting(gatt3)
        clearMocks(gatt3, answers = false, recordedCalls = true)

        device.startSearching()
        verify(exactly = 1) { gatt3.disconnect() }
        verify(exactly = 1) { gatt3.close() }
        assertSame("Disconnected startSearching() must replace stale GATT with gatt4", gatt4, device.getGattForTest())
    }
}
