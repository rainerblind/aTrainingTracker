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
import android.os.Handler
import android.os.Looper
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val BATTERY_POLL_MINUTES = 5L
private const val VALID_BATTERY_PERCENT = 86
private const val INVALID_BATTERY_BYTE = 0xFF
private const val TEST_MAC = "C1:22:33:44:55:89"

/**
 * Robolectric real-[Handler]/[Looper] verification that transient failed, null, or invalid
 * `0x2A19` reads re-arm periodic battery polling exactly once without mutating persisted battery
 * state or leaking callbacks after shutdown (`REQ-CON-085.1`, `TST-CON-086.1`, `ATT-10991`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MyBTLEDeviceBatteryPollRobolectricTest {

    private val appContext = RuntimeEnvironment.getApplication()

    private class HarnessBTLEDevice(
        context: android.content.Context,
        sensorManager: MySensorManager,
        deviceId: Long
    ) : MyBTLEDevice(context, sensorManager, DeviceType.BIKE_POWER, deviceId, TEST_MAC) {
        override fun addSensors() = Unit
        override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) = Unit

        fun realHandler(): Handler = mHandler
        fun batteryRunnable(): Runnable {
            val field = MyBTLEDevice::class.java.getDeclaredField("mBatteryReadRunnable")
            field.isAccessible = true
            return field.get(this) as Runnable
        }
    }

    @After
    fun tearDown() {
        DevicesDatabaseManager.getInstance(appContext).closeDatabase()
    }

    @Suppress("DEPRECATION")
    @Test
    @Tst("TST-CON-086.1")
    fun failedNullAndInvalid0x2A19Reads_rearmRealHandlerBatteryPollOnceAndDrainQueueWithoutMutatingDb_tstCon086_1() {
        shadowOf(appContext).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val dbMgr = DevicesDatabaseManager.getInstance(appContext)
        val deviceId = dbMgr.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_POWER, TEST_MAC, "ZW73-59847", "Sensitivus", -1, true
        )
        val device = HarnessBTLEDevice(appContext, mockk(relaxed = true), deviceId)
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        every { gatt.readCharacteristic(any()) } returns true
        device.setBluetoothGattForTesting(gatt)

        val batteryChar = BluetoothGattCharacteristic(
            BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val disChar = BluetoothGattCharacteristic(
            BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val handler = device.realHandler()
        val pollRunnable = device.batteryRunnable()
        val mainLooper = shadowOf(Looper.getMainLooper())
        fun enqueueAndDispatch(characteristic: BluetoothGattCharacteristic) {
            device.enqueueReadCharacteristic(characteristic)
            mainLooper.idle()
        }

        // 0. Non-battery failed read must NOT spuriously arm mBatteryReadRunnable
        enqueueAndDispatch(disChar)
        device.gattCallbackForTesting.onCharacteristicRead(gatt, disChar, BluetoothGatt.GATT_FAILURE)
        assertFalse("Queue must drain on failed DIS read", device.isGattOperationPendingForTesting)
        assertFalse("Non-battery failure must not arm battery poll", handler.hasCallbacks(pollRunnable))

        // 1. Legacy 3-arg failed 0x2A19 read with {0x00} re-arms real Handler poll (no DB mutation)
        batteryChar.value = byteArrayOf(0x00)
        enqueueAndDispatch(batteryChar)
        device.gattCallbackForTesting.onCharacteristicRead(gatt, batteryChar, BluetoothGatt.GATT_READ_NOT_PERMITTED)
        assertFalse("Queue must drain on failed 3-arg 0x2A19 read", device.isGattOperationPendingForTesting)
        assertTrue("Failed 3-arg 0x2A19 read must re-arm poll runnable", handler.hasCallbacks(pollRunnable))
        assertEquals(-1, device.batteryPercentage)
        assertEquals(-1, readPersistedBattery(dbMgr, deviceId))

        // 2. API 33 4-arg failed read + 3-arg null payload + 4-arg invalid 0xFF/empty all deduplicate to 1 poll
        enqueueAndDispatch(batteryChar)
        device.gattCallbackForTesting.onCharacteristicRead(
            gatt, batteryChar, byteArrayOf(0x00), BluetoothGatt.GATT_FAILURE
        )
        assertFalse(device.isGattOperationPendingForTesting)

        batteryChar.value = null
        enqueueAndDispatch(batteryChar)
        device.gattCallbackForTesting.onCharacteristicRead(gatt, batteryChar, BluetoothGatt.GATT_SUCCESS)
        assertFalse(device.isGattOperationPendingForTesting)

        enqueueAndDispatch(batteryChar)
        device.gattCallbackForTesting.onCharacteristicRead(
            gatt, batteryChar, byteArrayOf(INVALID_BATTERY_BYTE.toByte()), BluetoothGatt.GATT_SUCCESS
        )
        assertFalse(device.isGattOperationPendingForTesting)

        enqueueAndDispatch(batteryChar)
        device.gattCallbackForTesting.onCharacteristicRead(
            gatt, batteryChar, byteArrayOf(), BluetoothGatt.GATT_SUCCESS
        )
        assertFalse(device.isGattOperationPendingForTesting)
        assertTrue(
            "Poll runnable must remain armed after failed/null/invalid reads",
            handler.hasCallbacks(pollRunnable)
        )
        assertEquals(-1, device.batteryPercentage)
        assertEquals(-1, readPersistedBattery(dbMgr, deviceId))

        // 3. Advancing real Robolectric Looper by 5 min dispatches EXACTLY ONE retry read (zero duplicates)
        clearMocks(gatt, answers = false, recordedCalls = true)
        mainLooper.idleFor(Duration.ofMinutes(BATTERY_POLL_MINUTES))
        mainLooper.idle()
        verify(exactly = 1) { gatt.readCharacteristic(batteryChar) }

        // 4. Subsequent valid 0x2A19 read heals state & persists 86%
        device.gattCallbackForTesting.onCharacteristicRead(
            gatt, batteryChar, byteArrayOf(VALID_BATTERY_PERCENT.toByte()), BluetoothGatt.GATT_SUCCESS
        )
        assertEquals(VALID_BATTERY_PERCENT, device.batteryPercentage)
        assertEquals(VALID_BATTERY_PERCENT, readPersistedBattery(dbMgr, deviceId))
        assertTrue(handler.hasCallbacks(pollRunnable))

        // 5. After shutdown, late failed 0x2A19 callback does NOT re-arm poll runnable
        device.shutDown()
        assertFalse("Shutdown must remove pending battery poll", handler.hasCallbacks(pollRunnable))
        device.gattCallbackForTesting.onCharacteristicRead(gatt, batteryChar, BluetoothGatt.GATT_FAILURE)
        assertFalse("Post-shutdown failed callback must not re-arm poll", handler.hasCallbacks(pollRunnable))
    }

    private fun readPersistedBattery(dbMgr: DevicesDatabaseManager, deviceId: Long): Int {
        dbMgr.database.query(
            DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            arrayOf(DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE),
            "${DevicesDatabaseManager.DevicesDbHelper.C_ID} = ?",
            arrayOf(deviceId.toString()),
            null,
            null,
            null
        ).use { c ->
            assertTrue(c.moveToFirst())
            return c.getInt(0)
        }
    }
}
