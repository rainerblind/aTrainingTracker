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
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Looper
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.ArrayDeque

private const val TEST_POWER_MAC = "C2:11:22:33:44:55"
private const val SEARCH_TIMEOUT_SEC = 5L

/**
 * Robolectric real-[Looper]/[android.os.Handler] platform state-machine verification for
 * [MyBTLEDevice] active re-search backoff reset, stale disconnected `BluetoothGatt` teardown,
 * and superseded late-callback suppression (`docs/coding_standards.md` §5.1a, `REQ-CON-051.4`,
 * `REQ-CON-052.1.2`, `TST-CON-051.4`, `TST-CON-052.4`, `ATT-11073`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MyBTLEDeviceReconnectStateMachineRobolectricTest {

    private val appContext = RuntimeEnvironment.getApplication()

    private class RealLooperPowerBTLEDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        private val fakeRemoteDevice: BluetoothDevice
    ) : MyBTLEDevice(context, sensorManager, DeviceType.BIKE_POWER, deviceId, TEST_POWER_MAC) {
        override fun addSensors() = Unit
        override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) = Unit

        override fun getBluetoothDevice(btAdapter: BluetoothAdapter?): BluetoothDevice = fakeRemoteDevice

        fun currentState(): State = mState
        fun currentGatt(): BluetoothGatt? = mBluetoothGatt
        fun isBackgroundReconnecting(): Boolean = isBackgroundReconnectingForTesting
        fun isAutoConnect(): Boolean = isCurrentGattAutoConnectForTesting
    }

    @After
    fun tearDown() {
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        MyBTLEDevice.clearScanTimestampsForTesting()
        DevicesDatabaseManager.getInstance(appContext).closeDatabase()
    }

    private fun createPowerServiceGatt(): BluetoothGatt {
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val powerService = BluetoothGattService(
            BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER),
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        powerService.addCharacteristic(
            BluetoothGattCharacteristic(
                BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER),
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
        )
        every { gatt.getService(any()) } returns null
        every { gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns powerService
        every { gatt.discoverServices() } returns true
        return gatt
    }

    @Test
    @Tst("TST-CON-051.4", "TST-CON-052.4")
    fun realLooperStateMachine_postStopActiveResearchResetsBackoffAndRefreshesStaleGatt_TST_CON_051_4() {
        shadowOf(appContext).grantPermissions(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        shadowOf(btManager.adapter).setEnabled(true)
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        MyBTLEDevice.clearScanTimestampsForTesting()

        val dbMgr = DevicesDatabaseManager.getInstance(appContext)
        val deviceId = dbMgr.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_POWER, TEST_POWER_MAC, "Assioma Power", "Favero", -1, true
        )

        val initialGatt = createPowerServiceGatt()
        val passiveStaleGatt = createPowerServiceGatt()
        val freshResearchGatt = createPowerServiceGatt()
        val gattQueue = ArrayDeque<BluetoothGatt>().apply {
            add(initialGatt)
            add(passiveStaleGatt)
            add(freshResearchGatt)
        }
        val fakeRemote = mockk<BluetoothDevice>(relaxed = true)
        every { fakeRemote.connectGatt(any(), any(), any(), BluetoothDevice.TRANSPORT_LE) } answers {
            if (gattQueue.isNotEmpty()) gattQueue.removeFirst() else freshResearchGatt
        }

        val device = RealLooperPowerBTLEDevice(appContext, mockk(relaxed = true), deviceId, fakeRemote)
        val mainLooper = shadowOf(Looper.getMainLooper())
        try {
            // 1. Authentic initial connect: DISCONNECTED -> SEARCHING -> CONNECTED_TO_GATT -> CONNECTED_WITH_SERVICE
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.currentState())
            device.startSearching()
            assertEquals(MyBTLEDevice.State.SEARCHING, device.currentState())
            mainLooper.idle()
            assertSame(initialGatt, device.currentGatt())

            device.gattCallbackForTesting.onConnectionStateChange(
                initialGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED
            )
            assertEquals(MyBTLEDevice.State.CONNECTED_TO_GATT, device.currentState())
            mainLooper.idle()
            verify(exactly = 1) { initialGatt.discoverServices() }

            device.gattCallbackForTesting.onServicesDiscovered(initialGatt, BluetoothGatt.GATT_SUCCESS)
            mainLooper.idle()
            assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.currentState())
            assertTrue(device.hasConnectedInSession())
            assertTrue(device.isReceivingData)
            assertEquals(1_000L, device.currentReconnectDelayMs)

            // 2. Shopping stop: sensor sleeps and disconnects (HCI LSTO status=8); escalate backoff to 60s cap with passive GATT
            device.gattCallbackForTesting.onConnectionStateChange(
                initialGatt, 8, BluetoothProfile.STATE_DISCONNECTED
            )
            mainLooper.idle()
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.currentState())
            assertEquals(2_000L, device.currentReconnectDelayMs)

            // Step through real Handler delays until 60s cap is reached while holding passiveStaleGatt
            val escalationDelaysSec = listOf(1L, 2L, 4L, 8L, 16L, 32L)
            for (delaySec in escalationDelaysSec) {
                mainLooper.idleFor(Duration.ofSeconds(delaySec))
                mainLooper.idleFor(Duration.ofSeconds(SEARCH_TIMEOUT_SEC))
            }
            assertEquals(60_000L, device.currentReconnectDelayMs)
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.currentState())
            assertTrue(device.isBackgroundReconnecting())
            assertTrue(device.isAutoConnect())
            assertSame("Passive disconnected GATT must still be held before re-search", passiveStaleGatt, device.currentGatt())

            // 3. Saturate 4-in-30s BLE scan quota and trigger explicit active re-search
            val nowMs = BleScanCoordinator.clockMsProvider()
            MyBTLEDevice.clearScanTimestampsForTesting()
            repeat(4) { MyBTLEDevice.addScanTimestampForTesting(nowMs - it * 500L) }

            device.startSearching()
            assertEquals("Active re-search must immediately reset backoff to 1,000 ms", 1_000L, device.currentReconnectDelayMs)
            assertEquals(MyBTLEDevice.State.SEARCHING, device.currentState())
            verify(atLeast = 1) { passiveStaleGatt.disconnect() }
            verify(atLeast = 1) { passiveStaleGatt.close() }

            // Late Binder STATE_DISCONNECTED from closed passiveStaleGatt before freshResearchGatt attaches MUST NOT abort search
            device.gattCallbackForTesting.onConnectionStateChange(
                passiveStaleGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED
            )
            assertEquals(MyBTLEDevice.State.SEARCHING, device.currentState())
            assertTrue(device.isSearching)

            // Drain posted triggerGattConnect -> attaches freshResearchGatt despite saturated scan quota
            mainLooper.idle()
            assertSame(freshResearchGatt, device.currentGatt())

            // 4. Initial 5s search expires right before first pedal stroke -> next retry MUST fire in 1s (not 60s!)
            mainLooper.idleFor(Duration.ofSeconds(SEARCH_TIMEOUT_SEC))
            assertEquals(MyBTLEDevice.State.DISCONNECTED, device.currentState())
            assertFalse(device.isSearching)
            assertEquals("Post-timeout backoff must advance 1s -> 2s, never stay at 60s", 2_000L, device.currentReconnectDelayMs)

            // Advancing 1s fires fast retry; crank wakes up and completes full GATT handshake
            mainLooper.idleFor(Duration.ofSeconds(1L))
            device.gattCallbackForTesting.onConnectionStateChange(
                freshResearchGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED
            )
            mainLooper.idle()
            device.gattCallbackForTesting.onServicesDiscovered(freshResearchGatt, BluetoothGatt.GATT_SUCCESS)
            mainLooper.idle()

            assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, device.currentState())
            assertTrue(device.isReceivingData)
            assertEquals(1_000L, device.currentReconnectDelayMs)
        } finally {
            device.shutDown()
            mainLooper.idle()
        }
    }
}
