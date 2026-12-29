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
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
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
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Queue
import java.util.UUID

/**
 * Automated unit test suite verifying BLE GATT lifecycle management, thread concurrency,
 * TOCTOU race condition immunity, queue draining, and NullPointerException shielding
 * in MyBTLEDevice (REQ-CON-012, TST-CON-003, ATT-1348).
 */
class MyBTLEDeviceLifecycleTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockGatt: BluetoothGatt
    private lateinit var mockCharacteristic: BluetoothGattCharacteristic
    private val postedRunnables = mutableListOf<Runnable>()
    private val delayedRunnables = mutableListOf<Runnable>()
    private val removedRunnables = mutableListOf<Runnable>()

    // Concrete test harness subclass exposing protected APIs
    private class TestBTLEDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : MyBTLEDevice(context, sensorManager, DeviceType.HRM, deviceId, address) {
        var testSdkInt: Int = Build.VERSION_CODES.S
        var configureServicesCalls: Int = 0
        override fun getBuildVersionSdkInt(): Int = testSdkInt
        override fun addSensors() {}
        override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {}
        override fun configureServices(gatt: BluetoothGatt?) {
            configureServicesCalls++
            super.configureServices(gatt)
        }

        fun getQueue(): Queue<BluetoothGattCharacteristic> = mReadCharacteristicQueue
        fun setGatt(gatt: BluetoothGatt?) { mBluetoothGatt = gatt }
        fun getGatt(): BluetoothGatt? = mBluetoothGatt
        public override fun readNextCharacteristic() { super.readNextCharacteristic() }
        public override fun disconnectFromGatt() { super.disconnectFromGatt() }

        fun triggerCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {
            characteristicUpdateForTesting(gatt, characteristic)
        }

        fun getGattCallback(): BluetoothGattCallback = gattCallbackForTesting
    }

    @Before
    fun setUp() {
        MyBTLEDevice.clearScanTimestampsForTesting()
        postedRunnables.clear()
        delayedRunnables.clear()
        removedRunnables.clear()

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.w(any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(android.text.TextUtils::class)
        every { android.text.TextUtils.equals(any(), any()) } answers {
            java.util.Objects.equals(firstArg<CharSequence?>(), secondArg<CharSequence?>())
        }
        every { android.text.TextUtils.isEmpty(any()) } answers {
            val s = firstArg<CharSequence?>()
            s == null || s.isEmpty()
        }

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(ActivityCompat::class)
        every {
            ActivityCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkConstructor(android.content.Intent::class)
        every { anyConstructed<android.content.Intent>().setPackage(any()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<String>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Int>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Long>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<java.io.Serializable>()) } answers { self as android.content.Intent }

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers {
            val runnable = firstArg<Runnable>()
            postedRunnables.add(runnable)
            true
        }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers {
            val runnable = firstArg<Runnable>()
            delayedRunnables.add(runnable)
            true
        }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers {
            val runnable = firstArg<Runnable>()
            removedRunnables.add(runnable)
        }
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } answers {
            postedRunnables.clear()
            delayedRunnables.clear()
        }

        mockContext = mockk(relaxed = true)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        mockSensorManager = mockk(relaxed = true)

        mockGatt = mockk(relaxed = true)
        mockCharacteristic = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /**
     * TC-1: Verify that when mReadCharacteristicQueue contains characteristics but mBluetoothGatt
     * is null, readNextCharacteristic() processes the queue and executes posted runnables
     * without throwing NullPointerException (fixing ATT-1348).
     */
    @Test
    fun testReadNextCharacteristic_whenGattIsNull_doesNotThrowNpe() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(null)
        device.getQueue().add(mockCharacteristic)

        // Act
        device.readNextCharacteristic()

        // Assert: Queue was polled, runnable was posted, and running it throws no NPE
        assertTrue(device.getQueue().isEmpty())
        assertEquals(1, postedRunnables.size)

        // Execute posted runnable on looper
        postedRunnables.first().run()
        // Success: No NullPointerException thrown
    }

    /**
     * TC-2: Verify that when mReadCharacteristicQueue is empty and sensors are not registered,
     * the empty-queue service discovery branch does not crash when mBluetoothGatt is null.
     */
    @Test
    fun testReadNextCharacteristic_whenQueueEmpty_andGattIsNull_doesNotThrowNpe() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(null)
        assertTrue(device.getQueue().isEmpty())

        // Act
        device.readNextCharacteristic()

        // Assert: Runnable was posted for service registration
        assertEquals(1, postedRunnables.size)

        // Execute posted runnable
        postedRunnables.first().run()
        // Success: Defensive null guard on mBluetoothGatt returned cleanly without NPE
    }

    /**
     * TC-3: Verify that if mBluetoothGatt is set to null concurrently between the posting of
     * the runnable and its execution on the main Looper (TOCTOU race), no crash occurs.
     */
    @Test
    fun testReadNextCharacteristic_toctouRaceConditionSimulation_doesNotThrowNpe() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(mockGatt)
        device.getQueue().add(mockCharacteristic)

        // Act: Post read runnable
        device.readNextCharacteristic()
        assertEquals(1, postedRunnables.size)

        // Simulate concurrent disconnection on a Binder thread before Looper processes runnable
        device.setGatt(null)

        // Execute the queued runnable on the main Looper
        postedRunnables.first().run()

        // Verify: No NPE was thrown
        verify(exactly = 0) { mockGatt.readCharacteristic(any()) }
    }

    /**
     * TC-4: Verify that invoking disconnectFromGatt() purges all queued characteristics,
     * nullifies mBluetoothGatt under mGattLock, and cancels pending battery re-reads.
     */
    @Test
    fun testDisconnectFromGatt_clearsQueue_andNullifiesGattUnderLock() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(mockGatt)
        device.getQueue().add(mockCharacteristic)
        device.getQueue().add(mockk(relaxed = true))

        // Act
        device.disconnectFromGatt()

        // Assert: Queue is cleared and GATT reference is immediately nullified
        assertTrue(device.getQueue().isEmpty())
        assertNull(device.getGatt())

        // Execute the asynchronous cleanup posted by disconnectFromGatt
        assertEquals(1, postedRunnables.size)
        postedRunnables.first().run()

        verify(exactly = 1) { mockGatt.disconnect() }
        verify(exactly = 1) { mockGatt.close() }
    }

    /**
     * TC-5: Verify that the 5-minute delayed battery re-read runnable is cancelled
     * when disconnectFromGatt() is invoked, preventing execution against dead connections.
     */
    @Test
    fun testDelayedBatteryRunnable_cancelledOnDisconnection_doesNotExecute() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(mockGatt)

        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { batteryChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { batteryChar.value } returns byteArrayOf(85)
        every { batteryChar.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 85

        // Act 1: Simulate characteristic update for battery level
        device.triggerCharacteristicUpdate(mockGatt, batteryChar)

        // Verify delayed runnable was scheduled
        assertEquals(1, delayedRunnables.size)
        val scheduledRunnable = delayedRunnables.first()

        // Act 2: Peripheral disconnects
        device.disconnectFromGatt()

        // Verify removeCallbacks was invoked for the battery runnable
        assertTrue(removedRunnables.contains(scheduledRunnable))

        // Act 3: Simulate looper firing the delayed runnable anyway
        scheduledRunnable.run()

        // Verify: Queue remains empty, zero reads attempted because GATT is null
        assertTrue(device.getQueue().isEmpty())
    }

    /**
     * TC-6: Verify that onConnectionStateChange(STATE_CONNECTED) guards discoverServices()
     * if mBluetoothGatt was not initialized or returned null.
     */
    @Test
    fun testOnConnectionStateChange_connected_guardsDiscoverServicesWhenGattNull() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(null)

        val callback = device.getGattCallback()

        // Act
        callback.onConnectionStateChange(mockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)

        // REQ-CON-072.2: Null-GATT STATE_CONNECTED is rejected & stale GATT closed immediately without posting or wedging
        assertEquals(0, postedRunnables.size)
        verify(exactly = 1) { mockGatt.close() }
        verify(exactly = 0) { mockGatt.discoverServices() }
    }

    /**
     * TC-7: Verify that shutDown() cleanly clears callbacks, queue, and nullifies GATT.
     */
    @Test
    fun testShutDown_cleansUpAllCallbacksAndGatt() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(mockGatt)
        device.getQueue().add(mockCharacteristic)

        // Act
        device.shutDown()

        // Assert
        assertTrue(device.getQueue().isEmpty())
        assertNull(device.getGatt())
    }

    /**
     * TC-8: Verify that when BLUETOOTH_CONNECT permission is missing, operations
     * terminate cleanly without SecurityException.
     */
    @Test
    fun testReadNextCharacteristic_whenPermissionDenied_returnsEarlyWithoutCallingGatt() {
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_DENIED

        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:FF")
        device.setGatt(mockGatt)
        device.getQueue().add(mockCharacteristic)

        // Act
        device.readNextCharacteristic()
        assertEquals(1, postedRunnables.size)
        postedRunnables.first().run()

        // Assert: Permission check aborted execution before calling gatt
        verify(exactly = 0) { mockGatt.readCharacteristic(any()) }
    }

    /**
     * TST-CON-011.1: Verify that on API 23+, startSearching connects GATT with BluetoothDevice.TRANSPORT_LE.
     */
    @Test
    fun testStartSearching_onApi23Plus_connectsGattWithTransportLe() {
        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)

        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:01") } returns mockDevice

        val device = TestBTLEDevice(mockContext, mockSensorManager, 1L, "AA:BB:CC:DD:EE:01")

        // Act
        device.startSearching()
        assertEquals(1, postedRunnables.size)
        postedRunnables.first().run()

        // Assert: connectGatt was called with TRANSPORT_LE
        verify(exactly = 1) {
            mockDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE)
        }
    }

    /**
     * TST-CON-011.1: Verify that when BLUETOOTH_CONNECT is denied, startSearching does not call connectGatt.
     */
    @Test
    fun testStartSearching_whenPermissionDenied_doesNotCallConnectGatt() {
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_DENIED

        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)

        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:02") } returns mockDevice

        val device = TestBTLEDevice(mockContext, mockSensorManager, 2L, "AA:BB:CC:DD:EE:02").apply {
            testSdkInt = Build.VERSION_CODES.S
        }

        // Act
        device.startSearching()
        assertEquals(1, postedRunnables.size)
        postedRunnables.first().run()

        // Assert: connectGatt never called
        verify(exactly = 0) { mockDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>(), any<Int>()) }
        verify(exactly = 0) { mockDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>()) }
    }

    /**
     * TST-CON-051.3: Verify pauseGattOperations -> resumeGattOperations while background reconnecting
     * resumes via decoupled reconnect without setting MyRemoteDevice.mSearching=true or State.SEARCHING.
     */
    @Test
    fun testResumeGattOperations_whileBackgroundReconnecting_preservesNonBlockingState() {
        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockBtDevice = mockk<BluetoothDevice>(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:03") } returns mockBtDevice

        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
            com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        )
        try {
            val device = TestBTLEDevice(mockContext, mockSensorManager, 3L, "AA:BB:CC:DD:EE:03")
            device.startSearching()
            device.searchTimeoutRunnable.run()
            assertFalse(device.isSearching)

            device.pauseGattOperations()
            assertTrue(device.isGattPaused)
            MyBTLEDevice.clearScanTimestampsForTesting()
            delayedRunnables.clear()
            device.resumeGattOperations()
            assertFalse(device.isGattPaused)
            assertFalse("Resuming background reconnect must not mark mSearching=true", device.isSearching)
            assertEquals("Passive resume must consume 0 scan quota (TST-SET-125.2)", 0, MyBTLEDevice.getScanTimestampsCountForTesting())
            assertFalse("Passive resume must not schedule mSearchTimeoutRunnable (TST-SET-125.2)", delayedRunnables.contains(device.searchTimeoutRunnable))
        } finally {
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.READY
            )
        }
    }

    // REQ-CON-054.1 / TST-CON-054.1
    @Test
    fun testOnConnectionStateChange_afterShutDown_immediatelyClosesLateGattCallback_TST_CON_054_1() {
        val device = TestBTLEDevice(mockContext, mockSensorManager, 10L, "AA:BB:CC:DD:EE:10")
        device.shutDown()
        postedRunnables.clear()

        val lateGatt = mockk<BluetoothGatt>(relaxed = true)
        device.getGattCallback().onConnectionStateChange(
            lateGatt,
            BluetoothGatt.GATT_SUCCESS,
            BluetoothProfile.STATE_CONNECTED
        )

        verify(exactly = 1) { lateGatt.disconnect() }
        verify(exactly = 1) { lateGatt.close() }
        verify(exactly = 0) { lateGatt.discoverServices() }
        assertTrue("No post-shutdown discovery runnable should be queued", postedRunnables.isEmpty())
    }

    // REQ-CON-054.1 / TST-CON-054.1
    @Test
    fun testDisconnectFromGatt_whenOnHandlerLooper_closesSynchronouslyWithoutPosting_TST_CON_054_1() {
        val sameLooper = mockk<Looper>(relaxed = true)
        every { anyConstructed<Handler>().looper } returns sameLooper
        mockkStatic(Looper::class)
        every { Looper.myLooper() } returns sameLooper

        val device = TestBTLEDevice(mockContext, mockSensorManager, 11L, "AA:BB:CC:DD:EE:11")
        device.setGatt(mockGatt)
        postedRunnables.clear()

        device.disconnectFromGatt()

        verify(exactly = 1) { mockGatt.disconnect() }
        verify(exactly = 1) { mockGatt.close() }
        assertTrue("Same-looper disconnectFromGatt must run synchronously without posting", postedRunnables.isEmpty())
    }

    // REQ-CON-054.1 / TST-CON-054.1
    @Test
    fun testDisconnectFromGatt_whenPostReturnsFalse_stillDisconnectsClosesAndRunsCallback_TST_CON_054_1() {
        every { anyConstructed<Handler>().post(any()) } returns false
        val device = TestBTLEDevice(mockContext, mockSensorManager, 12L, "AA:BB:CC:DD:EE:12")
        device.setGatt(mockGatt)

        var callbackRan = false
        device.shutDown { callbackRan = true }

        verify(exactly = 1) { mockGatt.disconnect() }
        verify(exactly = 1) { mockGatt.close() }
        assertTrue("onTeardownComplete callback must still execute when Handler.post returns false", callbackRan)
    }

    // REQ-TRK-093.4 / TST-TRK-093.4
    @Suppress("DEPRECATION")
    @Test
    fun testPauseGattOperations_synchronouslyReleasesGattUnregistersSensorsAndReconfiguresOnReconnect_TST_TRK_093_4() {
        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockBtDevice = mockk<BluetoothDevice>(relaxed = true)
        val newGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:93") } returns mockBtDevice
        every { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>(), any<Int>()) } returns newGatt
        every { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>()) } returns newGatt

        var unregisterCount = 0
        var configureServicesGatt: BluetoothGatt? = null
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 93L, "AA:BB:CC:DD:EE:93") {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(
                gatt: BluetoothGatt?,
                characteristic: BluetoothGattCharacteristic?
            ) {}
            override fun unregisterSensors() {
                unregisterCount++
                super.unregisterSensors()
            }
            override fun configureServices(gatt: BluetoothGatt) {
                configureServicesGatt = gatt
            }
            fun getGattCallbackForTest(): BluetoothGattCallback = gattCallbackForTesting
            fun registerForTest() { registerSensors() }
            fun setGattForTest(g: BluetoothGatt?) { mBluetoothGatt = g }
            fun getGattForTest(): BluetoothGatt? = mBluetoothGatt
            fun getStateForTest(): State = mState
            fun setStateForTest(s: State) { mState = s }
            fun isSensorsRegisteredForTest(): Boolean = sensorsRegistered()
        }

        // Simulate active connected session with registered sensors
        device.setGattForTest(mockGatt)
        device.setStateForTest(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.registerForTest()
        assertTrue(device.isSensorsRegisteredForTest())
        postedRunnables.clear()

        // 1. pauseGattOperations() MUST synchronously disconnect & close GATT, null mBluetoothGatt,
        //    set DISCONNECTED, and call unregisterSensors() without posting to mHandler
        device.pauseGattOperations()
        assertTrue(device.isGattPaused)
        assertNull("mBluetoothGatt must be cleared immediately on pause", device.getGattForTest())
        assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
        assertFalse("sensorsRegistered() must become false on pause so reconnect re-runs configureServices", device.isSensorsRegisteredForTest())
        assertEquals(1, unregisterCount)
        verify(exactly = 1) { mockGatt.disconnect() }
        verify(exactly = 1) { mockGatt.close() }
        assertTrue("GATT close during pauseGattOperations must be synchronous, not posted", postedRunnables.isEmpty())

        // 2. Late/stale onConnectionStateChange while paused closes stale GATT outside lock and returns cleanly
        val staleGatt = mockk<BluetoothGatt>(relaxed = true)
        device.getGattCallbackForTest().onConnectionStateChange(
            staleGatt,
            BluetoothGatt.GATT_SUCCESS,
            BluetoothProfile.STATE_CONNECTED
        )
        verify(exactly = 1) { staleGatt.disconnect() }
        verify(exactly = 1) { staleGatt.close() }
        verify(exactly = 0) { staleGatt.discoverServices() }
        assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())

        // 3. Resume -> reconnect -> onServicesDiscovered -> readNextCharacteristic -> configureServices -> CONNECTED_WITH_SERVICE
        device.resumeGattOperations()
        assertFalse(device.isGattPaused)
        device.setGattForTest(newGatt)
        device.setStateForTest(MyBTLEDevice.State.CONNECTED_TO_GATT)
        postedRunnables.clear()
        every { newGatt.services } returns emptyList()
        val hrSvc = mockk<BluetoothGattService>(relaxed = true)
        every { hrSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { newGatt.getService(any()) } returns null
        every { newGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc

        device.getGattCallbackForTest().onServicesDiscovered(newGatt, BluetoothGatt.GATT_SUCCESS)
        // Drain posted onServicesDiscovered runnable AND nested configureServices runnable
        while (postedRunnables.isNotEmpty()) {
            postedRunnables.removeAt(0).run()
        }

        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())
        assertTrue("Sensors must be re-registered on reconnect", device.isSensorsRegisteredForTest())
        assertEquals("configureServices(newGatt) must be invoked on reconnect", newGatt, configureServicesGatt)
    }

    // REQ-TRK-093.4 / TST-TRK-093.4 (Stage 6 Bounce 1/5 Concurrency Hardening)
    @Suppress("DEPRECATION")
    @Test
    fun testPauseGattOperations_blocksQueuedConnectScanTimeoutServicesDiscoveredAndCallbackToctou_TST_TRK_093_4() {
        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
        val mockScanner = mockk<android.bluetooth.le.BluetoothLeScanner>(relaxed = true)
        val mockBtDevice = mockk<BluetoothDevice>(relaxed = true)
        val staleGatt = mockk<BluetoothGatt>(relaxed = true)
        val newGatt = mockk<BluetoothGatt>(relaxed = true)
        every { ContextCompat.checkSelfPermission(any(), any()) } returns PackageManager.PERMISSION_GRANTED
        mockkConstructor(android.bluetooth.le.ScanFilter.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().setDeviceAddress(any()) } answers { self as android.bluetooth.le.ScanFilter.Builder }
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().build() } returns mockk(relaxed = true)
        mockkConstructor(android.bluetooth.le.ScanSettings.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().setScanMode(any()) } answers { self as android.bluetooth.le.ScanSettings.Builder }
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().build() } returns mockk(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns mockAdapter
        every { mockAdapter.isEnabled } returns true
        every { mockAdapter.bluetoothLeScanner } returns mockScanner
        every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:94") } returns mockBtDevice
        every { mockBtDevice.address } returns "AA:BB:CC:DD:EE:94"
        every { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>(), any<Int>()) } returns newGatt
        every { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>()) } returns newGatt

        var pauseInsideStopScan = false
        var pauseInsideUnregister = false
        var configureServicesGatt: BluetoothGatt? = null

        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 94L, "AA:BB:CC:DD:EE:94") {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(
                gatt: BluetoothGatt?,
                characteristic: BluetoothGattCharacteristic?
            ) {}
            override fun stopScanAssistance() {
                super.stopScanAssistance()
                if (pauseInsideStopScan) {
                    pauseInsideStopScan = false
                    pauseGattOperations()
                }
            }
            override fun unregisterSensors() {
                super.unregisterSensors()
                if (pauseInsideUnregister) {
                    pauseInsideUnregister = false
                    pauseGattOperations()
                }
            }
            override fun configureServices(gatt: BluetoothGatt) {
                configureServicesGatt = gatt
            }
            fun getGattCallbackForTest(): BluetoothGattCallback = gattCallbackForTesting
            fun callTriggerGattConnect(dev: BluetoothDevice, autoConnect: Boolean) = triggerGattConnect(dev, autoConnect)
            fun callReadNextCharacteristic(gatt: BluetoothGatt?) = readNextCharacteristic(gatt)
            fun setGattForTest(g: BluetoothGatt?) { mBluetoothGatt = g }
            fun getGattForTest(): BluetoothGatt? = mBluetoothGatt
            fun getStateForTest(): State = mState
            fun setStateForTest(s: State) { mState = s }
            fun setBackgroundReconnectingForTest(flag: Boolean) {
                setBackgroundReconnectingForTesting(flag)
            }
            fun isBackgroundReconnectingForTest(): Boolean = isBackgroundReconnectingForTesting
            fun isSensorsRegisteredForTest(): Boolean = sensorsRegistered()
        }

        // --- Race 1: Queued triggerGattConnect, mSearchTimeoutRunnable, onScanResult, onScanFailed while paused ---
        device.startSearching()
        val scanCallback = device.scanCallbackForTesting
        device.setGattForTest(null)
        device.setStateForTest(MyBTLEDevice.State.DISCONNECTED)
        device.setBackgroundReconnectingForTest(true)
        postedRunnables.clear()
        delayedRunnables.clear()

        // Queue a connect runnable BEFORE pause, then pause before Looper drains it
        device.callTriggerGattConnect(mockBtDevice, true)
        assertEquals(1, postedRunnables.size)
        device.pauseGattOperations()
        while (postedRunnables.isNotEmpty()) {
            postedRunnables.removeAt(0).run()
        }
        // Also fire mSearchTimeoutRunnable and scan callbacks while paused
        device.searchTimeoutRunnable.run()
        val scanResult = mockk<android.bluetooth.le.ScanResult>(relaxed = true)
        every { scanResult.device } returns mockBtDevice
        scanCallback?.onScanResult(1, scanResult)
        scanCallback?.onScanFailed(1)
        while (postedRunnables.isNotEmpty()) {
            postedRunnables.removeAt(0).run()
        }

        assertNull("No competing BluetoothGatt may be opened while paused", device.getGattForTest())
        verify(exactly = 0) { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>(), any<Int>()) }
        verify(exactly = 0) { mockBtDevice.connectGatt(any<Context>(), any<Boolean>(), any<BluetoothGattCallback>()) }
        assertTrue("No reconnect runnable may be scheduled while paused", delayedRunnables.isEmpty())

        // --- Race 2: Queued onServicesDiscovered -> readNextCharacteristic after pauseGattOperations() ---
        device.resumeGattOperations()
        postedRunnables.clear()
        device.setGattForTest(staleGatt)
        device.setStateForTest(MyBTLEDevice.State.CONNECTED_TO_GATT)
        every { staleGatt.getService(any()) } returns null

        // Enqueue onServicesDiscovered BEFORE pause, then pause before Looper runs it
        device.getGattCallbackForTest().onServicesDiscovered(staleGatt, BluetoothGatt.GATT_SUCCESS)
        assertEquals(1, postedRunnables.size)
        device.pauseGattOperations()
        while (postedRunnables.isNotEmpty()) {
            postedRunnables.removeAt(0).run()
        }
        // Direct readNextCharacteristic(staleGatt) and 0-arg while paused must also be ignored
        device.callReadNextCharacteristic(staleGatt)
        device.callReadNextCharacteristic(null)
        assertEquals("Paused queued onServicesDiscovered must NOT wedge state into CONNECTED_WITH_SERVICE", MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
        assertFalse("Paused queued onServicesDiscovered must NOT register sensors", device.isSensorsRegisteredForTest())
        assertNull("Paused queued onServicesDiscovered must NOT invoke configureServices", configureServicesGatt)

        // Resume + fresh GATT discovery must still succeed cleanly after Race 2
        device.resumeGattOperations()
        device.setGattForTest(newGatt)
        device.setStateForTest(MyBTLEDevice.State.CONNECTED_TO_GATT)
        val hrSvc2 = mockk<BluetoothGattService>(relaxed = true)
        every { hrSvc2.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { newGatt.getService(any()) } returns null
        every { newGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc2
        postedRunnables.clear()
        device.getGattCallbackForTest().onServicesDiscovered(newGatt, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) {
            postedRunnables.removeAt(0).run()
        }
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())
        assertTrue(device.isSensorsRegisteredForTest())
        assertEquals(newGatt, configureServicesGatt)

        // --- Race 3A: STATE_CONNECTED TOCTOU (pause runs inside stopScanAssistance before re-acquiring mGattLock) ---
        val toctouGatt = mockk<BluetoothGatt>(relaxed = true)
        device.setGattForTest(toctouGatt)
        device.setStateForTest(MyBTLEDevice.State.SEARCHING)
        postedRunnables.clear()
        pauseInsideStopScan = true

        device.getGattCallbackForTest().onConnectionStateChange(
            toctouGatt,
            BluetoothGatt.GATT_SUCCESS,
            BluetoothProfile.STATE_CONNECTED
        )
        assertEquals("STATE_CONNECTED TOCTOU after pause must remain DISCONNECTED", MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
        assertTrue("No discoverServices runnable may be posted on paused STATE_CONNECTED TOCTOU", postedRunnables.isEmpty())
        verify(atLeast = 1) { toctouGatt.disconnect() }
        verify(atLeast = 1) { toctouGatt.close() }

        // --- Race 3B: STATE_DISCONNECTED TOCTOU (pause runs inside unregisterSensors while mIsBackgroundReconnecting=true) ---
        device.resumeGattOperations()
        val discGatt = mockk<BluetoothGatt>(relaxed = true)
        device.setGattForTest(discGatt)
        device.setStateForTest(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.setBackgroundReconnectingForTest(true)
        delayedRunnables.clear()
        pauseInsideUnregister = true

        device.getGattCallbackForTest().onConnectionStateChange(
            discGatt,
            BluetoothGatt.GATT_SUCCESS,
            BluetoothProfile.STATE_DISCONNECTED
        )
        assertTrue("Paused STATE_DISCONNECTED TOCTOU must preserve mIsBackgroundReconnecting", device.isBackgroundReconnectingForTest())
        assertTrue("Paused STATE_DISCONNECTED TOCTOU must NOT schedule mReconnectRunnable", delayedRunnables.isEmpty())
    }

    @Test
    @Tst("TST-STB-051.3")
    fun bleConnectPermissionGate_allowsApi26To30WithoutBluetoothConnect_andEnforcesApi31Plus_tstStb051_3() {
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_DENIED
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_ADMIN)
        } returns PackageManager.PERMISSION_GRANTED
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED

        mockkConstructor(android.bluetooth.le.ScanFilter.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().setDeviceAddress(any()) } answers {
            self as android.bluetooth.le.ScanFilter.Builder
        }
        every { anyConstructed<android.bluetooth.le.ScanFilter.Builder>().build() } returns mockk(relaxed = true)
        mockkConstructor(android.bluetooth.le.ScanSettings.Builder::class)
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().setScanMode(any()) } answers {
            self as android.bluetooth.le.ScanSettings.Builder
        }
        every { anyConstructed<android.bluetooth.le.ScanSettings.Builder>().build() } returns mockk(relaxed = true)

        // API 26 (Android 8.0) and API 30 (Android 11): all 6 GATT paths must work without BLUETOOTH_CONNECT
        for (api in listOf(26, 30)) {
            postedRunnables.clear()
            MyBTLEDevice.clearScanTimestampsForTesting()

            val mockBtManager = mockk<BluetoothManager>(relaxed = true)
            val mockAdapter = mockk<BluetoothAdapter>(relaxed = true)
            val mockScanner = mockk<BluetoothLeScanner>(relaxed = true)
            val mockBtDevice = mockk<BluetoothDevice>(relaxed = true)
            val gatt = mockk<BluetoothGatt>(relaxed = true)
            val scanDevice = mockk<BluetoothDevice>(relaxed = true)
            val scanResult = mockk<ScanResult>(relaxed = true)

            every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
            every { mockBtManager.adapter } returns mockAdapter
            every { mockAdapter.isEnabled } returns true
            every { mockAdapter.bluetoothLeScanner } returns mockScanner
            every { mockAdapter.getRemoteDevice("AA:BB:CC:DD:EE:26") } returns mockBtDevice
            every { mockBtDevice.connectGatt(any(), any(), any(), any()) } returns gatt
            every { scanDevice.address } returns "AA:BB:CC:DD:EE:26"
            every { scanDevice.connectGatt(any(), any(), any(), any()) } returns gatt
            every { scanResult.device } returns scanDevice
            every { gatt.discoverServices() } returns true
            every { gatt.readCharacteristic(any()) } returns true

            val device = TestBTLEDevice(mockContext, mockSensorManager, 10L + api, "AA:BB:CC:DD:EE:26").apply {
                testSdkInt = api
            }

            // 1. triggerGattConnect (startSearching with scanner unavailable -> direct connect)
            every { mockAdapter.bluetoothLeScanner } returns null
            device.startSearching()
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            verify(exactly = 1) { mockBtDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

            // 2. onScanResult connect (scan assist callback)
            val scanCallbackSlot = io.mockk.slot<ScanCallback>()
            every { mockAdapter.bluetoothLeScanner } returns mockScanner
            every { mockScanner.startScan(any(), any(), capture(scanCallbackSlot)) } returns Unit
            val startScanMethod = MyBTLEDevice::class.java.getDeclaredMethod("startScanAssistance", BluetoothAdapter::class.java)
            startScanMethod.isAccessible = true
            startScanMethod.invoke(device, mockAdapter)
            assertTrue("Scan callback must be captured on API $api", scanCallbackSlot.isCaptured)
            scanCallbackSlot.captured.onScanResult(1, scanResult)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            verify(exactly = 1) { scanDevice.connectGatt(mockContext, false, any(), BluetoothDevice.TRANSPORT_LE) }

            // 3. onConnectionStateChange -> discoverServices()
            device.setGatt(gatt)
            device.getGattCallback().onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            verify(exactly = 1) { gatt.discoverServices() }

            // 4. processNextGattOperation -> readCharacteristic()
            device.getQueue().add(mockCharacteristic)
            device.readNextCharacteristic()
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            verify(exactly = 1) { gatt.readCharacteristic(mockCharacteristic) }

            // 5. readNextCharacteristic (empty queue) -> configureServices()
            device.readNextCharacteristic()
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            assertEquals("configureServices must execute on API $api", 1, device.configureServicesCalls)

            // 6. closeGattSafely -> disconnect() & close()
            device.disconnectFromGatt()
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            verify(atLeast = 1) { gatt.disconnect() }
            verify(atLeast = 1) { gatt.close() }
        }

        // API 31 (Android 12): BLUETOOTH_CONNECT denial must block discoverServices, configureServices, and closeGattSafely
        postedRunnables.clear()
        val api31Gatt = mockk<BluetoothGatt>(relaxed = true)
        val api31Device = TestBTLEDevice(mockContext, mockSensorManager, 99L, "AA:BB:CC:DD:EE:31").apply {
            testSdkInt = Build.VERSION_CODES.S
            setGatt(api31Gatt)
            setStateForTesting(MyBTLEDevice.State.SEARCHING)
        }
        api31Device.getGattCallback().onConnectionStateChange(api31Gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        verify(exactly = 0) { api31Gatt.discoverServices() }

        api31Device.readNextCharacteristic()
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals("configureServices must be blocked on API 31 when BLUETOOTH_CONNECT denied", 0, api31Device.configureServicesCalls)

        api31Device.disconnectFromGatt()
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        verify(exactly = 0) { api31Gatt.disconnect() }
        // REQ-CON-072.1 / REQ-STB-051.3: close() executes in try/finally even on API 31 permission denial to prevent native client_if leaks
        verify(exactly = 1) { api31Gatt.close() }
    }

    @Test
    @Tst("TST-CON-072.1")
    fun replacementGattAndSameHandleReconnect_whileSensorsRegistered_reconfiguresServicesAndRemainsIdempotent_tstCon072_1() {
        val gatt1 = mockk<BluetoothGatt>(relaxed = true)
        val gatt2 = mockk<BluetoothGatt>(relaxed = true)
        val hrSvc = mockk<BluetoothGattService>(relaxed = true)
        every { hrSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { gatt1.getService(any()) } returns null
        every { gatt2.getService(any()) } returns null
        every { gatt1.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc
        every { gatt2.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc
        every { gatt1.discoverServices() } returns true
        every { gatt2.discoverServices() } returns true

        var registerCalls = 0
        var lastActiveCalls = 0
        val configuredGatts = mutableListOf<BluetoothGatt>()
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 721L, "AA:BB:CC:DD:EE:71") {
            override fun getBuildVersionSdkInt(): Int = Build.VERSION_CODES.S
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            override fun registerSensors() {
                registerCalls++
                super.registerSensors()
            }
            override fun setLastActive() {
                lastActiveCalls++
                super.setLastActive()
            }
            override fun configureServices(gatt: BluetoothGatt) {
                configuredGatts.add(gatt)
            }
            fun getStateForTest(): State = mState
            fun isSensorsRegisteredForTest(): Boolean = sensorsRegistered()
            fun setBatteryCharForTest(c: BluetoothGattCharacteristic?) { mBatteryCharacteristic = c }
            fun getBatteryCharForTest(): BluetoothGattCharacteristic? = mBatteryCharacteristic
        }

        // 1. Initial connection on gatt1 configures services, sets lastActive, and registers sensors once
        device.setBluetoothGattForTesting(gatt1)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        postedRunnables.clear()
        device.gattCallbackForTesting.onServicesDiscovered(gatt1, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()

        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())
        assertTrue(device.isSensorsRegisteredForTest())
        assertEquals(1, registerCalls)
        assertEquals(1, lastActiveCalls)
        assertEquals(listOf(gatt1), configuredGatts)

        // 2. Duplicate onServicesDiscovered on SAME already-configured gatt1 is strictly idempotent
        device.gattCallbackForTesting.onServicesDiscovered(gatt1, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals("Duplicate onServicesDiscovered on same GATT must not re-run configureServices", 1, configuredGatts.size)
        assertEquals(1, registerCalls)
        assertEquals(1, lastActiveCalls)

        // 3. Replacement gatt2 while sensorsRegistered()==true MUST configure gatt2 & update lastActive without duplicating registerSensors()
        device.setBluetoothGattForTesting(gatt2)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        postedRunnables.clear()
        device.gattCallbackForTesting.onServicesDiscovered(gatt2, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()

        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())
        assertEquals("registerSensors must NOT be duplicated when sensorsRegistered()==true", 1, registerCalls)
        assertEquals("setLastActive must refresh on replacement GATT", 2, lastActiveCalls)
        assertEquals(listOf(gatt1, gatt2), configuredGatts)

        // 4. Same-handle autoConnect STATE_CONNECTED without STATE_DISCONNECTED clears stale queue/battery/mConfiguredGatt and aborts stale R1
        device.enqueueWriteDescriptor(mockk(relaxed = true), byteArrayOf(1))
        device.setBatteryCharForTest(mockCharacteristic)
        assertTrue(device.isGattOperationPendingForTesting)
        // Queue a stale R1 on gatt2 before concurrent STATE_CONNECTED resets mState/mConfiguredGatt
        device.setBluetoothGattForTesting(null)
        device.setBluetoothGattForTesting(gatt2)
        postedRunnables.clear()
        device.gattCallbackForTesting.onServicesDiscovered(gatt2, BluetoothGatt.GATT_SUCCESS)
        // Execute outer onServicesDiscovered runnable -> posts inner configureTask (R1)
        postedRunnables.removeAt(0).run()
        assertEquals("Inner configureTask R1 must be queued", 1, postedRunnables.size)
        val staleR1 = postedRunnables.removeAt(0)

        // Concurrent Binder STATE_CONNECTED on same gatt2 clears queue, pending flag, battery ref, and mConfiguredGatt
        device.gattCallbackForTesting.onConnectionStateChange(gatt2, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertFalse("STATE_CONNECTED must clear mGattOperationPending", device.isGattOperationPendingForTesting)
        assertTrue("STATE_CONNECTED must clear mGattQueue", device.gattQueueForTesting.isEmpty())
        assertNull("STATE_CONNECTED must clear stale mBatteryCharacteristic", device.getBatteryCharForTest())
        assertEquals(MyBTLEDevice.State.CONNECTED_TO_GATT, device.getStateForTest())

        // Stale R1 running after concurrent STATE_CONNECTED must abort cleanly without premature configureServices
        staleR1.run()
        assertEquals("Stale R1 must not invoke configureServices after concurrent STATE_CONNECTED", 2, configuredGatts.size)

        // Fresh onServicesDiscovered(gatt2) after same-handle STATE_CONNECTED configures gatt2 cleanly
        postedRunnables.clear()
        device.gattCallbackForTesting.onServicesDiscovered(gatt2, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals(listOf(gatt1, gatt2, gatt2), configuredGatts)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.getStateForTest())

        // 5. Failed mHandler.post and permission-denied rollback allow subsequent retry to succeed
        val gatt3 = mockk<BluetoothGatt>(relaxed = true)
        every { gatt3.getService(any()) } returns null
        every { gatt3.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc
        device.setBluetoothGattForTesting(gatt3)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        every { anyConstructed<Handler>().post(any()) } returns false
        device.readNextCharacteristic(gatt3)
        // Restore Handler.post, deny permission on first try, then grant and verify retry succeeds
        every { anyConstructed<Handler>().post(any()) } answers { postedRunnables.add(firstArg()); true }
        every { ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT) } returns PackageManager.PERMISSION_DENIED
        device.readNextCharacteristic(gatt3)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals("Permission denial must block configureServices and roll back mConfiguredGatt", 3, configuredGatts.size)

        every { ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT) } returns PackageManager.PERMISSION_GRANTED
        device.readNextCharacteristic(gatt3)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals("Retry after rollback must invoke configureServices(gatt3)", listOf(gatt1, gatt2, gatt2, gatt3), configuredGatts)
    }

    @Test
    @Tst("TST-CON-073.1")
    fun queuedGattClosesDrainOnShutDown_tryFinallyCloseAndMultiCallbackOrdering_tstCon073_1() {
        val gatt1 = mockk<BluetoothGatt>(relaxed = true)
        val gatt2 = mockk<BluetoothGatt>(relaxed = true)
        val gatt3 = mockk<BluetoothGatt>(relaxed = true)
        every { gatt1.disconnect() } throws RuntimeException("Simulated Binder disconnect failure")

        val events = mutableListOf<String>()
        every { gatt1.close() } answers { events.add("close:gatt1") }
        every { gatt2.close() } answers { events.add("close:gatt2") }
        every { gatt3.close() } answers { events.add("close:gatt3") }

        val device = TestBTLEDevice(mockContext, mockSensorManager, 731L, "AA:BB:CC:DD:EE:73")
        // Queue deferred closes for gatt1 (via disconnectFromGatt) and gatt2 (via finishGattTeardownOutsideLock on BT OFF)
        device.setGatt(gatt1)
        device.disconnectFromGatt()
        device.setGatt(gatt2)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.onBluetoothAdapterTurnedOff()
        // Set active gatt3 before shutDown() wipes mHandler
        device.setGatt(gatt3)
        postedRunnables.clear()

        // First shutDown(cb1) + re-entrant second shutDown(cb2) before teardown runnable executes:
        // must NOT wipe teardownRunnable1, must close all 3 GATTs exactly once, then invoke cb1 & cb2 in FIFO order
        device.shutDown { events.add("cb1") }
        device.shutDown { events.add("cb2") }
        assertEquals("Re-entrant shutDown must keep single queued teardown runnable", 1, postedRunnables.size)

        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()

        verify(exactly = 1) { gatt1.close() }
        verify(exactly = 1) { gatt2.close() }
        verify(exactly = 1) { gatt3.close() }
        assertTrue("cb1 must run after all GATT closes", events.indexOf("cb1") > events.indexOf("close:gatt1"))
        assertTrue("cb1 must run after gatt2 close", events.indexOf("cb1") > events.indexOf("close:gatt2"))
        assertTrue("cb1 must run after gatt3 close", events.indexOf("cb1") > events.indexOf("close:gatt3"))
        assertEquals("Callbacks must fire in FIFO order after closes", listOf("cb1", "cb2"), events.filter { it.startsWith("cb") })

        // Post-completion shutDown(cb3) dispatches immediately without double-closing any GATT
        device.shutDown { events.add("cb3") }
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals(listOf("cb1", "cb2", "cb3"), events.filter { it.startsWith("cb") })
        verify(exactly = 1) { gatt1.close() }
        verify(exactly = 1) { gatt2.close() }
        verify(exactly = 1) { gatt3.close() }
    }

    @Test
    @Tst("TST-CON-073.2")
    fun nullGattStateConnected_closesStaleGattWithoutWedgingAndGuardedServicesNotification_tstCon073_2() {
        var stopScanAssistCalls = 0
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 732L, "AA:BB:CC:DD:EE:74") {
            override fun getBuildVersionSdkInt(): Int = Build.VERSION_CODES.S
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            override fun stopScanAssistance() {
                stopScanAssistCalls++
                super.stopScanAssistance()
            }
            fun getStateForTest(): State = mState
        }

        // 1. Null mBluetoothGatt STATE_CONNECTED closes stale GATT BEFORE stopScanAssistance() without wedging state
        val staleGatt = mockk<BluetoothGatt>(relaxed = true)
        device.setBluetoothGattForTesting(null)
        device.setStateForTesting(MyBTLEDevice.State.DISCONNECTED)
        postedRunnables.clear()

        device.gattCallbackForTesting.onConnectionStateChange(staleGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)

        assertEquals("Null-GATT STATE_CONNECTED must not stop active scan-assist", 0, stopScanAssistCalls)
        assertEquals("Null-GATT STATE_CONNECTED must post zero runnables", 0, postedRunnables.size)
        assertEquals("State must stay DISCONNECTED (not wedged in CONNECTED_TO_GATT)", MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
        verify(exactly = 1) { staleGatt.close() }
        verify(exactly = 0) { staleGatt.discoverServices() }

        // 2. onServicesDiscovered catches SecurityException from setCharacteristicNotification without crashing
        val activeGatt = mockk<BluetoothGatt>(relaxed = true)
        val batteryService = mockk<BluetoothGattService>(relaxed = true)
        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { activeGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns batteryService
        every { batteryService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL) } returns batteryChar
        every { activeGatt.setCharacteristicNotification(batteryChar, true) } throws SecurityException("Revoked BLUETOOTH_CONNECT")
        every { activeGatt.readCharacteristic(batteryChar) } returns true

        device.setBluetoothGattForTesting(activeGatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        postedRunnables.clear()

        device.gattCallbackForTesting.onServicesDiscovered(activeGatt, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()

        verify(exactly = 1) { activeGatt.setCharacteristicNotification(batteryChar, true) }
        assertTrue("Battery characteristic read must still be enqueued cleanly", device.isGattOperationPendingForTesting)
    }

    @Test
    @Tst("TST-CON-075.2")
    fun missingTargetServiceOrFailedDiscovery_tearsDownGattWithoutBatterySensorsLastActiveOrLateReconnect_tstCon075_2() {
        val batteryService = mockk<BluetoothGattService>(relaxed = true)
        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val radarService = mockk<BluetoothGattService>(relaxed = true)
        every { batteryService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL) } returns batteryChar

        fun makeRadarOnlyGatt(): BluetoothGatt {
            val g = mockk<BluetoothGatt>(relaxed = true)
            every { g.getService(any()) } returns null
            every { g.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns batteryService
            every { g.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns radarService
            every { g.discoverServices() } returns true
            return g
        }

        var registerCalls = 0
        var lastActiveCalls = 0
        var configureCalls = 0
        var teardownCalls = 0
        val stopSearchResults = mutableListOf<Boolean>()
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 752L, "D0:C6:37:33:67:AA") {
            override fun getBuildVersionSdkInt(): Int = Build.VERSION_CODES.S
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            override fun registerSensors() { registerCalls++; super.registerSensors() }
            override fun setLastActive() { lastActiveCalls++; super.setLastActive() }
            override fun configureServices(gatt: BluetoothGatt) { configureCalls++; super.configureServices(gatt) }
            override fun onGattTeardownCleanup() { teardownCalls++ }
            override fun notifyStopSearching(success: Boolean) { stopSearchResults.add(success); super.notifyStopSearching(success) }
            fun getStateForTest(): State = mState
            fun getGattForTest(): BluetoothGatt? = mBluetoothGatt
            fun getBatteryCharForTest(): BluetoothGattCharacteristic? = mBatteryCharacteristic
            fun callReadNext(g: BluetoothGatt?) = readNextCharacteristic(g)
        }

        // 1. Reused MAC simulator running ATT RDR (Battery + Radar, NO 0x180D) on HRM device
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
            com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
        )
        try {
            val mismatchGatt = makeRadarOnlyGatt()
            device.setBluetoothGattForTesting(mismatchGatt)
            device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
            postedRunnables.clear()
            delayedRunnables.clear()

            device.gattCallbackForTesting.onServicesDiscovered(mismatchGatt, BluetoothGatt.GATT_SUCCESS)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()

            assertEquals("Mismatched peripheral must return to DISCONNECTED", MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
            assertNull("Mismatched GATT must be cleared", device.getGattForTest())
            assertNull("Battery char must never be cached on mismatch", device.getBatteryCharForTest())
            assertEquals("0 registerSensors on mismatch", 0, registerCalls)
            assertEquals("0 setLastActive on mismatch", 0, lastActiveCalls)
            assertEquals("0 configureServices on mismatch", 0, configureCalls)
            assertEquals("onGattTeardownCleanup must run once", 1, teardownCalls)
            assertFalse("hasConnectedInSession must stay false", device.hasConnectedInSession())
            verify(exactly = 0) { mismatchGatt.setCharacteristicNotification(batteryChar, true) }
            verify(exactly = 0) { mismatchGatt.readCharacteristic(any()) }
            verify(exactly = 1) { mismatchGatt.disconnect() }
            verify(exactly = 1) { mismatchGatt.close() }
            assertTrue("0 reconnects scheduled for never-matched mismatch", delayedRunnables.isEmpty())

            // Late STATE_DISCONNECTED for the rejected mismatchGatt during TRACKING must NOT schedule reconnect
            delayedRunnables.clear()
            device.gattCallbackForTesting.onConnectionStateChange(mismatchGatt, 0, BluetoothProfile.STATE_DISCONNECTED)
            assertTrue("Late STATE_DISCONNECTED for mRejectedMismatchGatt must schedule 0 reconnects", delayedRunnables.isEmpty())

            // 2. Non-GATT_SUCCESS status on onServicesDiscovered rejects cleanly even if HR service exists
            val failedStatusGatt = mockk<BluetoothGatt>(relaxed = true)
            val hrSvc = mockk<BluetoothGattService>(relaxed = true)
            every { hrSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
            every { failedStatusGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc
            device.setBluetoothGattForTesting(failedStatusGatt)
            device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
            postedRunnables.clear()

            device.gattCallbackForTesting.onServicesDiscovered(failedStatusGatt, BluetoothGatt.GATT_FAILURE)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
            assertEquals(0, registerCalls)
            verify(exactly = 1) { failedStatusGatt.disconnect() }
            verify(exactly = 1) { failedStatusGatt.close() }

            // 3. discoverServices() returning false tears down immediately
            val failDiscoverGatt = mockk<BluetoothGatt>(relaxed = true)
            every { failDiscoverGatt.discoverServices() } returns false
            device.setBluetoothGattForTesting(failDiscoverGatt)
            device.setStateForTesting(MyBTLEDevice.State.SEARCHING)
            postedRunnables.clear()
            device.gattCallbackForTesting.onConnectionStateChange(failDiscoverGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
            assertNull(device.getGattForTest())
            verify(exactly = 1) { failDiscoverGatt.disconnect() }
            verify(exactly = 1) { failDiscoverGatt.close() }

            // 4. Service discovery timeout tears down hung CONNECTED_TO_GATT handle
            val hungGatt = mockk<BluetoothGatt>(relaxed = true)
            every { hungGatt.discoverServices() } returns true
            device.setBluetoothGattForTesting(hungGatt)
            device.setStateForTesting(MyBTLEDevice.State.SEARCHING)
            postedRunnables.clear()
            delayedRunnables.clear()
            device.gattCallbackForTesting.onConnectionStateChange(hungGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
            assertTrue("Service discovery timeout must be armed when discoverServices() returns true", delayedRunnables.contains(device.serviceDiscoveryTimeoutRunnable))
            device.serviceDiscoveryTimeoutRunnable.run()
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
            verify(exactly = 1) { hungGatt.disconnect() }
            verify(exactly = 1) { hungGatt.close() }

            // 5. Direct readNextCharacteristic(gatt) defense-in-depth rejects missing target service
            val directMismatchGatt = makeRadarOnlyGatt()
            device.setBluetoothGattForTesting(directMismatchGatt)
            device.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
            device.callReadNext(directMismatchGatt)
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.getStateForTest())
            assertEquals(0, registerCalls)
            verify(exactly = 1) { directMismatchGatt.disconnect() }
            verify(exactly = 1) { directMismatchGatt.close() }

            // 6. R_discover stale-state guard: if state changed before R_discover runs, discoverServices() is NOT called
            val staleGatt = mockk<BluetoothGatt>(relaxed = true)
            every { staleGatt.discoverServices() } returns true
            device.setBluetoothGattForTesting(staleGatt)
            device.setStateForTesting(MyBTLEDevice.State.SEARCHING)
            postedRunnables.clear()
            device.gattCallbackForTesting.onConnectionStateChange(staleGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
            val discoverRunnable = postedRunnables.removeAt(0)
            device.setStateForTesting(MyBTLEDevice.State.DISCONNECTED)
            discoverRunnable.run()
            verify(exactly = 0) { staleGatt.discoverServices() }
        } finally {
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.READY
            )
        }
    }

    @Test
    @Tst("TST-CON-075.4")
    fun validTargetServiceAndMultiServicePeripherals_completeSearchMatchAndPreserveSubclassParity_tstCon075_4() {
        // 1. Legacy single-service HRM (NO Battery 0x180F, NO DIS 0x180A) completes search & activates once
        val legacyGatt = mockk<BluetoothGatt>(relaxed = true)
        val hrSvc = mockk<BluetoothGattService>(relaxed = true)
        val hrChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val hrCccd = mockk<android.bluetooth.BluetoothGattDescriptor>(relaxed = true)
        every { legacyGatt.getService(any()) } returns null
        every { legacyGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrSvc
        every { hrSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns hrChar
        every { hrChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns hrCccd
        every { legacyGatt.discoverServices() } returns true
        every { legacyGatt.writeDescriptor(any()) } returns true

        val stopResults = mutableListOf<Boolean>()
        var registerCalls = 0
        var lastActiveCalls = 0
        var configureCalls = 0
        val hrm = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 754L, "AA:BB:CC:DD:EE:54") {
            override fun getBuildVersionSdkInt(): Int = Build.VERSION_CODES.S
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            override fun registerSensors() { registerCalls++; super.registerSensors() }
            override fun setLastActive() { lastActiveCalls++; super.setLastActive() }
            override fun configureServices(gatt: BluetoothGatt) { configureCalls++; super.configureServices(gatt) }
            override fun notifyStopSearching(success: Boolean) { stopResults.add(success); super.notifyStopSearching(success) }
            fun startSearchFlag() { notifyStartSearching() }
            fun getStateForTest(): State = mState
        }
        hrm.startSearchFlag()
        hrm.setBluetoothGattForTesting(legacyGatt)
        hrm.setStateForTesting(MyBTLEDevice.State.SEARCHING)
        postedRunnables.clear()

        hrm.gattCallbackForTesting.onConnectionStateChange(legacyGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertTrue("STATE_CONNECTED must NOT emit notifyStopSearching(true) before service validation", stopResults.isEmpty())
        assertTrue("isSearching must stay true during service discovery", hrm.isSearching)

        hrm.gattCallbackForTesting.onServicesDiscovered(legacyGatt, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, hrm.getStateForTest())
        assertTrue(hrm.hasConnectedInSession())
        assertEquals(listOf(true), stopResults)
        assertEquals(1, registerCalls)
        assertEquals(1, lastActiveCalls)
        assertEquals(1, configureCalls)
        assertTrue("Discovery timeout must be cancelled on valid discovery", removedRunnables.contains(hrm.serviceDiscoveryTimeoutRunnable))

        // 2. Co-hosted multi-service peripheral (CPS + CSC on same MAC) activates BOTH Power and Cadence devices
        val multiGatt = mockk<BluetoothGatt>(relaxed = true)
        val pwrSvc = mockk<BluetoothGattService>(relaxed = true)
        val cscSvc = mockk<BluetoothGattService>(relaxed = true)
        every { pwrSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)) } returns mockk(relaxed = true)
        every { cscSvc.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_CADENCE)) } returns mockk(relaxed = true)
        every { multiGatt.getService(any()) } returns null
        every { multiGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns pwrSvc
        every { multiGatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_CADENCE)) } returns cscSvc
        every { multiGatt.discoverServices() } returns true

        val powerDev = BTLEBikePowerDevice(mockContext, mockSensorManager, 755L, "AA:BB:CC:DD:EE:55")
        val cadenceDev = BTLEBikeCadenceDevice(mockContext, mockSensorManager, 756L, "AA:BB:CC:DD:EE:55")
        powerDev.setBluetoothGattForTesting(multiGatt)
        powerDev.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        cadenceDev.setBluetoothGattForTesting(multiGatt)
        cadenceDev.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        postedRunnables.clear()

        powerDev.gattCallbackForTesting.onServicesDiscovered(multiGatt, BluetoothGatt.GATT_SUCCESS)
        cadenceDev.gattCallbackForTesting.onServicesDiscovered(multiGatt, BluetoothGatt.GATT_SUCCESS)
        while (postedRunnables.isNotEmpty()) postedRunnables.removeAt(0).run()
        assertTrue("Multi-service power device must reach CONNECTED_WITH_SERVICE", powerDev.isReceivingData)
        assertTrue("Multi-service cadence device must reach CONNECTED_WITH_SERVICE", cadenceDev.isReceivingData)
    }

    @Test
    @Tst("TST-CON-086.1")
    fun batteryCharacteristic_preservesServiceAttachedRefAcrossSnapshots_andNullNotifyLogsOncePerSession_tstCon086_1() {
        val device = object : MyBTLEDevice(mockContext, mockSensorManager, DeviceType.BIKE_POWER, 861L, "C1:22:33:44:55:86") {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}
            fun setServiceBatteryChar(ch: BluetoothGattCharacteristic?) { mBatteryCharacteristic = ch }
            fun getCurrentBatteryChar(): BluetoothGattCharacteristic? = mBatteryCharacteristic
        }
        device.setBluetoothGattForTesting(mockGatt)

        val serviceAttachedChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { serviceAttachedChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        device.setServiceBatteryChar(serviceAttachedChar)

        val detachedSnapshot = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { detachedSnapshot.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { detachedSnapshot.value } returns byteArrayOf(86)
        every { detachedSnapshot.getValue() } returns byteArrayOf(86)

        // Updating via detached snapshot must persist 86% WITHOUT clobbering service-attached mBatteryCharacteristic
        device.characteristicUpdateForTesting(mockGatt, detachedSnapshot)
        assertEquals(86, device.batteryPercentage)
        assertSame(
            "Service-attached mBatteryCharacteristic must not be overwritten by detached snapshot",
            serviceAttachedChar,
            device.getCurrentBatteryChar()
        )

        // Null-payload 0x2A19 notification logs once per session without mutating battery percentage
        io.mockk.clearStaticMockk(Log::class, answers = false, recordedCalls = true)
        val nullNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { nullNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { nullNotifyChar.value } returns null
        every { nullNotifyChar.getValue() } returns null

        device.gattCallbackForTesting.onCharacteristicChanged(mockGatt, nullNotifyChar)
        device.gattCallbackForTesting.onCharacteristicChanged(mockGatt, nullNotifyChar)
        assertEquals(86, device.batteryPercentage)
        verify(exactly = 1) {
            Log.w(any<String>(), match<String> { it.contains("0x2A19") && it.contains("null payload") })
        }

        // disconnectFromGatt() invokes clearGattTrackingLocked() resetting the diagnostic latch for the next session
        device.disconnectFromGatt()
        device.setBluetoothGattForTesting(mockGatt)
        device.gattCallbackForTesting.onCharacteristicChanged(mockGatt, nullNotifyChar)
        verify(exactly = 2) {
            Log.w(any<String>(), match<String> { it.contains("0x2A19") && it.contains("null payload") })
        }
    }
}
