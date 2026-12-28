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
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.content.Context
import android.content.pm.PackageManager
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying the thread-safe serialized GATT operation queue in MyBTLEDevice (TST-CON-028.1, REQ-CON-028.2).
 */
class MyBTLEDeviceQueueTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockGatt: BluetoothGatt
    private lateinit var testDevice: TestBTLEDevice

    private class TestBTLEDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceType: DeviceType,
        deviceId: Long,
        address: String
    ) : MyBTLEDevice(context, sensorManager, deviceType, deviceId, address) {
        var lastWriteCompletedCharacteristic: BluetoothGattCharacteristic? = null
        var lastWriteCompletedStatus: Int? = null

        override fun addSensors() {}
        override fun measurementCharacteristicUpdate(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic?) {}

        override fun onCharacteristicWriteCompleted(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
            status: Int
        ) {
            lastWriteCompletedCharacteristic = characteristic
            lastWriteCompletedStatus = status
        }

        fun setMockGatt(gatt: BluetoothGatt, handler: Handler) {
            mBluetoothGatt = gatt
            mHandler = handler
        }

        fun getLegacyQueue(): java.util.Queue<BluetoothGattCharacteristic> = mReadCharacteristicQueue

        fun setBatteryCharacteristic(char: BluetoothGattCharacteristic?) {
            val field = MyBTLEDevice::class.java.getDeclaredField("mBatteryCharacteristic")
            field.isAccessible = true
            field.set(this, char)
        }

        fun getBatteryReadRunnable(): Runnable {
            val field = MyBTLEDevice::class.java.getDeclaredField("mBatteryReadRunnable")
            field.isAccessible = true
            return field.get(this) as Runnable
        }

        public override fun readNextCharacteristic() {
            super.readNextCharacteristic()
        }
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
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
            ContextCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(ActivityCompat::class)
        every {
            ActivityCompat.checkSelfPermission(any(), any())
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

        mockkConstructor(BluetoothGattCharacteristic::class)
        every { anyConstructed<BluetoothGattCharacteristic>().setValue(any<ByteArray>()) } returns true
        every { anyConstructed<BluetoothGattCharacteristic>().value } returns byteArrayOf()
        every { anyConstructed<BluetoothGattCharacteristic>().getValue() } returns byteArrayOf()
        every { anyConstructed<BluetoothGattCharacteristic>().uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { anyConstructed<BluetoothGattCharacteristic>().getUuid() } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { anyConstructed<BluetoothGattCharacteristic>().getIntValue(any(), any()) } returns 85
        every { anyConstructed<BluetoothGattCharacteristic>().properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { anyConstructed<BluetoothGattCharacteristic>().permissions } returns 0

        mockkStatic(Looper::class)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { Looper.getMainLooper() } returns mockLooper

        mockContext = mockk(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        mockSensorManager = mockk(relaxed = true)
        mockGatt = mockk(relaxed = true)

        val mockHandler = mockk<Handler>(relaxed = true)
        every { mockHandler.post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }

        testDevice = TestBTLEDevice(mockContext, mockSensorManager, DeviceType.HRM, 1L, "AA:BB:CC:DD:EE:FF")
        testDevice.setMockGatt(mockGatt, mockHandler)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testQueue_executesOperationsSequentiallyWithoutDropping() {
        val desc1 = mockk<BluetoothGattDescriptor>(relaxed = true)
        val desc2 = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockGatt.writeDescriptor(any()) } returns true

        // Enqueue two descriptor write operations
        testDevice.enqueueWriteDescriptor(desc1, byteArrayOf(0x01, 0x00))
        testDevice.enqueueWriteDescriptor(desc2, byteArrayOf(0x02, 0x00))

        // First operation should be executing and queue should contain second operation
        assertTrue("Queue should have pending operation active", testDevice.isGattOperationPendingForTesting)

        // Simulate callback for first descriptor write
        testDevice.gattCallbackForTesting.onDescriptorWrite(mockGatt, desc1, BluetoothGatt.GATT_SUCCESS)

        // Simulate callback for second descriptor write
        testDevice.gattCallbackForTesting.onDescriptorWrite(mockGatt, desc2, BluetoothGatt.GATT_SUCCESS)

        assertEquals("Queue should be empty after both callbacks complete", 0, testDevice.gattQueueForTesting.size)
        assertFalse("GATT operation should no longer be pending", testDevice.isGattOperationPendingForTesting)
    }

    @Test
    fun testQueue_clearsOnDisconnect() {
        val desc = mockk<BluetoothGattDescriptor>(relaxed = true)
        testDevice.enqueueWriteDescriptor(desc, byteArrayOf(0x01))

        testDevice.disconnectFromGatt()

        assertEquals("Queue must be empty after disconnect", 0, testDevice.gattQueueForTesting.size)
        assertFalse("Pending flag must be false after disconnect", testDevice.isGattOperationPendingForTesting)
    }

    /**
     * REQ-CON-028.2 / TST-CON-028.1: Verify characteristic read operation serializes strictly
     * behind an in-flight descriptor write via mGattQueue without split-brain collision.
     */
    @Test
    fun testQueue_characteristicReadSerializesWithDescriptorWrite() {
        val desc = mockk<BluetoothGattDescriptor>(relaxed = true)
        val char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.writeDescriptor(any()) } returns true
        every { mockGatt.readCharacteristic(any()) } returns true

        // Enqueue write descriptor first, then read characteristic
        testDevice.enqueueWriteDescriptor(desc, byteArrayOf(0x01, 0x00))
        testDevice.enqueueReadCharacteristic(char)

        assertTrue("First operation must be active pending", testDevice.isGattOperationPendingForTesting)
        assertEquals("Second operation must wait in queue", 1, testDevice.gattQueueForTesting.size)
        assertTrue(testDevice.gattQueueForTesting.peek() is MyBTLEDevice.ReadCharacteristicOp)

        // Simulate descriptor write completion callback
        testDevice.gattCallbackForTesting.onDescriptorWrite(mockGatt, desc, BluetoothGatt.GATT_SUCCESS)

        // Second operation is now active and queue is empty
        assertTrue("Read operation must now be pending", testDevice.isGattOperationPendingForTesting)
        assertEquals(0, testDevice.gattQueueForTesting.size)

        // Simulate characteristic read completion callback
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, char, BluetoothGatt.GATT_SUCCESS)

        assertFalse("GATT operation must not be pending after read completes", testDevice.isGattOperationPendingForTesting)
        assertEquals(0, testDevice.gattQueueForTesting.size)
    }

    /**
     * REQ-CON-028.2 / TST-CON-028.1: Verify mBatteryReadRunnable routes through enqueueReadCharacteristic
     * rather than adding directly to mReadCharacteristicQueue outside mGattQueue.
     */
    @Test
    fun testBatteryReadRunnable_enqueuesViaGattQueue() {
        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.readCharacteristic(any()) } returns true

        testDevice.setBatteryCharacteristic(batteryChar)
        val runnable = testDevice.getBatteryReadRunnable()

        runnable.run()

        // Should have enqueued read operation into mGattQueue and initiated execution
        assertTrue("mGattOperationPending must be true after battery read runnable runs", testDevice.isGattOperationPendingForTesting)
        assertTrue("Legacy mReadCharacteristicQueue must remain empty", testDevice.getLegacyQueue().isEmpty())

        // Simulate callback
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, BluetoothGatt.GATT_SUCCESS)
        assertFalse("Pending flag must be cleared after onCharacteristicRead", testDevice.isGattOperationPendingForTesting)
    }

    /**
     * REQ-CON-028.2 / TST-CON-028.1: Verify readNextCharacteristic drains legacy mReadCharacteristicQueue
     * into mGattQueue for backward compatibility.
     */
    @Test
    fun testReadNextCharacteristic_drainsLegacyReadQueueIntoGattQueue() {
        val char1 = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.readCharacteristic(any()) } returns true

        testDevice.getLegacyQueue().add(char1)
        testDevice.readNextCharacteristic()

        // Legacy queue must be empty, operation moved to mGattQueue
        assertTrue("Legacy queue must be drained", testDevice.getLegacyQueue().isEmpty())
        assertTrue("Operation must be pending in GATT queue", testDevice.isGattOperationPendingForTesting)
    }

    /**
     * TST-CON-031 / TST-CON-031.2: Verify WriteCharacteristicOp automatically sets WRITE_TYPE_NO_RESPONSE
     * when characteristic supports PROPERTY_WRITE_NO_RESPONSE and not PROPERTY_WRITE.
     */
    @Test
    fun testWriteCharacteristicOp_enforcesNoResponseWhenPropertyMatches() {
        val mockChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        every { mockGatt.writeCharacteristic(any()) } returns true

        val op = MyBTLEDevice.WriteCharacteristicOp(mockChar, byteArrayOf(0x06, 0x09, 0x01, 0x14))
        val executed = op.execute(mockGatt)

        assertTrue("WriteCharacteristicOp must succeed", executed)
        io.mockk.verify { mockChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE }
        io.mockk.verify { mockChar.value = byteArrayOf(0x06, 0x09, 0x01, 0x14) }
        io.mockk.verify { mockGatt.writeCharacteristic(mockChar) }
    }

    /**
     * TST-CON-031 / TST-CON-031.2: Verify WriteCharacteristicOp selects WRITE_TYPE_DEFAULT
     * whenever PROPERTY_WRITE is advertised (e.g. RearVue 6a4e2f11 WRITE | INDICATE).
     */
    @Test
    fun testWriteCharacteristicOp_prefersWriteTypeDefaultWhenPropertyWritePresent() {
        val mockChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        every { mockChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockGatt.writeCharacteristic(any()) } returns true

        val op = MyBTLEDevice.WriteCharacteristicOp(mockChar, byteArrayOf(0x06, 0x09, 0x01, 0x14))
        val executed = op.execute(mockGatt)

        assertTrue("WriteCharacteristicOp must succeed", executed)
        io.mockk.verify { mockChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT }
        io.mockk.verify { mockGatt.writeCharacteristic(mockChar) }
    }

    /**
     * TST-CON-031.2: Verify onCharacteristicWrite propagates status to onCharacteristicWriteCompleted
     * and drains the serialized GATT queue even on failure status.
     */
    @Test
    fun testOnCharacteristicWrite_propagatesFailureStatusToSubclassHook() {
        val mockChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.writeCharacteristic(any()) } returns true

        testDevice.enqueueWriteCharacteristic(mockChar, byteArrayOf(0x06, 0x09, 0x01, 0x14))
        assertTrue(testDevice.isGattOperationPendingForTesting)

        testDevice.gattCallbackForTesting.onCharacteristicWrite(
            mockGatt,
            mockChar,
            BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION
        )

        assertEquals(mockChar, testDevice.lastWriteCompletedCharacteristic)
        assertEquals(BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, testDevice.lastWriteCompletedStatus)
        assertFalse("Pending flag must clear after write error callback", testDevice.isGattOperationPendingForTesting)
    }

    /**
     * REQ-CON-062.2 / TST-CON-062.2: Verify onCharacteristicRead for 0x2A29 Manufacturer Name
     * sanitizes NUL bytes, persists through MyDevice.setManufacturerName on mHandler, and advances mGattQueue.
     */
    @Suppress("DEPRECATION")
    @Test
    fun testOnCharacteristicRead_manufacturerNameBackfillsAndAdvancesQueue_TST_CON_062_2() {
        val mfgBytes = "Polar Electro Oy\u0000".toByteArray(java.nio.charset.StandardCharsets.UTF_8)
        val mfgChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mfgChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { mfgChar.value } returns mfgBytes
        every { mockGatt.readCharacteristic(any()) } returns true

        // Override setUp's global BluetoothGattCharacteristic constructor mock for 0x2A29 snapshot (Gate 3 Tip #2)
        every { anyConstructed<BluetoothGattCharacteristic>().uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { anyConstructed<BluetoothGattCharacteristic>().getUuid() } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { anyConstructed<BluetoothGattCharacteristic>().value } returns mfgBytes
        every { anyConstructed<BluetoothGattCharacteristic>().getValue() } returns mfgBytes
        every { anyConstructed<BluetoothGattCharacteristic>().getStringValue(0) } returns "Polar Electro Oy\u0000"

        testDevice.enqueueReadCharacteristic(mfgChar)
        assertTrue(testDevice.isGattOperationPendingForTesting)

        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, mfgChar, BluetoothGatt.GATT_SUCCESS)

        assertFalse("Pending flag must clear after 0x2A29 read callback", testDevice.isGattOperationPendingForTesting)
        assertEquals("Polar Electro Oy", testDevice.manufacturerName)
    }

    @Test
    @Tst("TST-CON-073.2")
    fun staleGattCallbacks_doNotAdvanceActiveQueueOrMutateState_tstCon073_2() {
        val staleGatt = mockk<BluetoothGatt>(relaxed = true)
        val desc1 = mockk<BluetoothGattDescriptor>(relaxed = true)
        val desc2 = mockk<BluetoothGattDescriptor>(relaxed = true)
        val ch = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.writeDescriptor(any()) } returns true
        every { ch.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME
        every { ch.value } returns "StaleMfg".toByteArray(java.nio.charset.StandardCharsets.UTF_8)

        testDevice.enqueueWriteDescriptor(desc1, byteArrayOf(0x01, 0x00))
        testDevice.enqueueWriteDescriptor(desc2, byteArrayOf(0x02, 0x00))
        assertTrue(testDevice.isGattOperationPendingForTesting)
        assertEquals(1, testDevice.gattQueueForTesting.size)

        // Stale gatt1 callbacks across all 4 GATT operation completions must be ignored completely
        testDevice.gattCallbackForTesting.onCharacteristicRead(staleGatt, ch, BluetoothGatt.GATT_SUCCESS)
        testDevice.gattCallbackForTesting.onDescriptorWrite(staleGatt, desc1, BluetoothGatt.GATT_SUCCESS)
        testDevice.gattCallbackForTesting.onCharacteristicWrite(staleGatt, ch, BluetoothGatt.GATT_SUCCESS)
        testDevice.gattCallbackForTesting.onMtuChanged(staleGatt, 247, BluetoothGatt.GATT_SUCCESS)

        assertTrue("Active op #1 must remain pending after stale callbacks", testDevice.isGattOperationPendingForTesting)
        assertEquals("Op #2 must remain queued (not prematurely dispatched)", 1, testDevice.gattQueueForTesting.size)
        io.mockk.verify(exactly = 1) { mockGatt.writeDescriptor(desc1) }
        io.mockk.verify(exactly = 0) { mockGatt.writeDescriptor(desc2) }
        assertEquals(null, testDevice.lastWriteCompletedCharacteristic)
    }

    @Suppress("DEPRECATION")
    @Test
    @Tst("TST-CON-086.1")
    fun onCharacteristicRead_failedStatusOrInvalid0x2A19_skipsUpdatePersistsOnlyValid0To100AndDrainsQueue_tstCon086_1() {
        val dbMgr = DevicesDatabaseManager.getInstance(mockContext)
        io.mockk.clearMocks(dbMgr, answers = false, recordedCalls = true)

        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { batteryChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { batteryChar.getUuid() } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { mockGatt.readCharacteristic(any()) } returns true

        // 1. Legacy 3-arg failed read (GATT_READ_NOT_PERMITTED) with zeroed {0x00} buffer must NOT persist 0% and MUST drain queue
        every { batteryChar.value } returns byteArrayOf(0x00)
        every { batteryChar.getValue() } returns byteArrayOf(0x00)
        testDevice.enqueueReadCharacteristic(batteryChar)
        assertTrue(testDevice.isGattOperationPendingForTesting)
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, BluetoothGatt.GATT_READ_NOT_PERMITTED)
        assertFalse("Queue must drain on failed 3-arg read", testDevice.isGattOperationPendingForTesting)
        assertEquals(-1, testDevice.batteryPercentage)
        io.mockk.verify(exactly = 0) { dbMgr.setBatteryPercentage(any(), any()) }

        // 2. API 33 4-arg failed read (GATT_FAILURE) with {0x00} must NOT persist 0% and MUST drain queue
        testDevice.enqueueReadCharacteristic(batteryChar)
        assertTrue(testDevice.isGattOperationPendingForTesting)
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, byteArrayOf(0x00), BluetoothGatt.GATT_FAILURE)
        assertFalse("Queue must drain on failed 4-arg read", testDevice.isGattOperationPendingForTesting)
        assertEquals(-1, testDevice.batteryPercentage)
        io.mockk.verify(exactly = 0) { dbMgr.setBatteryPercentage(any(), any()) }

        // 3. GATT_SUCCESS with null payload, empty array, and 0xFF (255) must NOT persist
        every { batteryChar.value } returns null
        every { batteryChar.getValue() } returns null
        testDevice.enqueueReadCharacteristic(batteryChar)
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, BluetoothGatt.GATT_SUCCESS)
        assertFalse(testDevice.isGattOperationPendingForTesting)

        every { anyConstructed<BluetoothGattCharacteristic>().value } returns byteArrayOf()
        every { anyConstructed<BluetoothGattCharacteristic>().getValue() } returns byteArrayOf()
        testDevice.enqueueReadCharacteristic(batteryChar)
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, byteArrayOf(), BluetoothGatt.GATT_SUCCESS)
        assertFalse(testDevice.isGattOperationPendingForTesting)

        val invalid255 = byteArrayOf(0xFF.toByte())
        every { anyConstructed<BluetoothGattCharacteristic>().value } returns invalid255
        every { anyConstructed<BluetoothGattCharacteristic>().getValue() } returns invalid255
        testDevice.enqueueReadCharacteristic(batteryChar)
        testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, invalid255, BluetoothGatt.GATT_SUCCESS)
        assertFalse(testDevice.isGattOperationPendingForTesting)
        assertEquals(-1, testDevice.batteryPercentage)
        io.mockk.verify(exactly = 0) { dbMgr.setBatteryPercentage(any(), any()) }

        // 4. GATT_SUCCESS with valid 0..100 values (0, 1, 86, 100) persists cleanly
        for (validLevel in listOf(0, 1, 86, 100)) {
            val payload = byteArrayOf(validLevel.toByte())
            every { anyConstructed<BluetoothGattCharacteristic>().value } returns payload
            every { anyConstructed<BluetoothGattCharacteristic>().getValue() } returns payload
            testDevice.enqueueReadCharacteristic(batteryChar)
            testDevice.gattCallbackForTesting.onCharacteristicRead(mockGatt, batteryChar, payload, BluetoothGatt.GATT_SUCCESS)
            assertFalse(testDevice.isGattOperationPendingForTesting)
            assertEquals(validLevel, testDevice.batteryPercentage)
            io.mockk.verify(exactly = 1) { dbMgr.setBatteryPercentage(1L, validLevel) }
        }
    }
}
