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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.BatteryDevice
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.ant_plus.MyANTDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [BluetoothAdapterStateMonitor] and Bluetooth `STATE_OFF`/`STATE_ON` recovery
 * (`REQ-CON-070.3`, `TST-CON-071.3`, `ATT-10433`).
 */
class BluetoothAdapterStateMonitorTest {

    @Before
    fun setUp() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkConstructor(IntentFilter::class)
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
    }

    @After
    fun tearDown() {
        BleScanCoordinator.resetForTesting()
        BleAddressTypeStore.clearForTesting()
        unmockkAll()
    }

    private fun stateChangedIntent(state: Int): Intent {
        val intent = mockk<Intent>(relaxed = true)
        every { intent.action } returns BluetoothAdapter.ACTION_STATE_CHANGED
        every { intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) } returns state
        return intent
    }

    @Tst("TST-CON-071.3")
    @Test
    fun btOffUnwindsBleOnlyPreservingAntAndBtOnResetsPolarBleEnabledAndTriggersSearch_tstCon071_3() {
        val mockCtx = mockk<Context>(relaxed = true)
        var offCount = 0
        var onCount = 0
        val scheduled = mutableListOf<Pair<Long, Runnable>>()
        val cancelled = mutableListOf<Runnable>()

        // 1) SDK_INT == 0 safe skip vs API 34 RECEIVER_EXPORTED registration + debounce + unregister
        val jvmMonitor = BluetoothAdapterStateMonitor(
            context = mockCtx,
            onBluetoothOff = Runnable { offCount++ },
            onBluetoothOn = Runnable { onCount++ },
            sdkIntProvider = { 0 }
        )
        jvmMonitor.register()
        verify(exactly = 0) { ContextCompat.registerReceiver(any(), any(), any(), any()) }

        val monitor = BluetoothAdapterStateMonitor(
            context = mockCtx,
            onBluetoothOff = Runnable { offCount++ },
            onBluetoothOn = Runnable { onCount++ },
            stateOnDebounceMs = 300L,
            sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE },
            initialScheduleDelayed = { delayMs, r -> scheduled.add(delayMs to r) },
            initialCancelScheduled = { r -> cancelled.add(r) }
        )
        monitor.register()
        verify(exactly = 1) {
            ContextCompat.registerReceiver(mockCtx, monitor.receiver, any(), ContextCompat.RECEIVER_EXPORTED)
        }

        // Duplicate STATE_ON broadcasts debounce into a single callback
        monitor.receiver.onReceive(mockCtx, stateChangedIntent(BluetoothAdapter.STATE_ON))
        monitor.receiver.onReceive(mockCtx, stateChangedIntent(BluetoothAdapter.STATE_ON))
        assertEquals(2, scheduled.size)
        assertEquals(1, cancelled.size)
        assertEquals(300L, scheduled.last().first)

        // STATE_TURNING_OFF cancels pending STATE_ON and invokes onBluetoothOff
        monitor.receiver.onReceive(mockCtx, stateChangedIntent(BluetoothAdapter.STATE_TURNING_OFF))
        assertEquals(1, offCount)
        assertEquals(2, cancelled.size)
        scheduled.last().second.run()
        assertEquals("Cancelled STATE_ON must not fire", 0, onCount)

        // Fresh STATE_ON fires once
        monitor.receiver.onReceive(mockCtx, stateChangedIntent(BluetoothAdapter.STATE_ON))
        scheduled.last().second.run()
        assertEquals(1, onCount)

        monitor.unregister()
        verify(exactly = 1) { mockCtx.unregisterReceiver(monitor.receiver) }

        // 2) DeviceManager STATE_OFF unwinds BLE-only preserving MyANTDevice, and STATE_ON resets Polar & BLE backoff
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false
        val mockDb = mockk<DevicesDatabaseManager>(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)

        val mockBanal = mockk<BANALService>(relaxed = true)
        val mockLocMgr = mockk<LocationManager>(relaxed = true)
        val mockSensorMgr = mockk<SensorManager>(relaxed = true)
        every { mockSensorMgr.getDefaultSensor(any()) } returns null
        every { mockBanal.getSystemService(Context.LOCATION_SERVICE) } returns mockLocMgr
        every { mockBanal.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorMgr
        every { mockBanal.packageName } returns "com.atrainingtracker"
        every { mockBanal.userSelectedBSportType } returns null
        val dm = DeviceManager(mockBanal, mockk<MySensorManager>(relaxed = true))

        val antDev = mockk<MyANTDevice>(relaxed = true)
        every { antDev.protocol } returns Protocol.ANT_PLUS
        every { antDev.deviceId } returns 11L
        val bleDev = mockk<MyBTLEDevice>(relaxed = true)
        every { bleDev.protocol } returns Protocol.BLUETOOTH_LE
        every { bleDev.deviceId } returns 12L
        every { bleDev.deviceType } returns DeviceType.BIKE_POWER
        val polarDev = mockk<PolarOnlineStreamingBridge>(relaxed = true)
        every { polarDev.protocol } returns Protocol.BLUETOOTH_LE
        every { polarDev.deviceId } returns 13L
        every { polarDev.deviceType } returns DeviceType.HRM

        val curField = DeviceManager::class.java.getDeclaredField("cMyRemoteDeviceCurrentlySearchingFor").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val remoteMap = DeviceManager::class.java.getDeclaredField("mMyRemoteDevices").apply { isAccessible = true }.get(dm) as MutableMap<Long, MyRemoteDevice>
        remoteMap[11L] = antDev
        remoteMap[12L] = bleDev
        remoteMap[13L] = polarDev

        // Active ANT+ device is strictly preserved on BT STATE_OFF
        curField.set(dm, antDev)
        dm.searchQueue.addLast(antDev)
        dm.searchQueue.addLast(bleDev)
        val offMethod = DeviceManager::class.java.getDeclaredMethod("onBluetoothAdapterTurnedOff").apply { isAccessible = true }
        val onMethod = DeviceManager::class.java.getDeclaredMethod("onBluetoothAdapterTurnedOn").apply { isAccessible = true }
        offMethod.invoke(dm)
        assertSame("MyANTDevice active search must survive BT STATE_OFF", antDev, curField.get(dm))
        assertEquals(listOf(antDev), dm.searchQueue.toList())

        // Mixed [bleDev active, antDev queued]: STATE_OFF unwinds bleDev and immediately advances to antDev
        every { antDev.isSearching } returns false
        every { antDev.isReceivingData } returns false
        every { antDev.deviceType } returns DeviceType.HRM
        curField.set(dm, bleDev)
        dm.searchQueue.clear()
        dm.searchQueue.addLast(antDev)
        offMethod.invoke(dm)
        verify(exactly = 1) { bleDev.onBluetoothAdapterTurnedOff() }
        assertSame("Mixed queue must immediately advance to queued MyANTDevice on BT STATE_OFF", antDev, curField.get(dm))
        verify(exactly = 1) { antDev.startSearching() }

        // BLE-only queue [bleDev active]: STATE_OFF unwinds bleDev, clears active slot, and broadcasts SEARCHING_FINISHED_FOR_ALL
        io.mockk.clearMocks(mockBanal, answers = false, recordedCalls = true)
        curField.set(dm, bleDev)
        dm.searchQueue.clear()
        offMethod.invoke(dm)
        assertNull("BLE-only search slot must clear on BT STATE_OFF", curField.get(dm))
        verify(exactly = 2) { bleDev.onBluetoothAdapterTurnedOff() }
        verify(exactly = 1) { mockBanal.sendBroadcast(any()) }

        // BT STATE_ON resets both MyBTLEDevice and PolarOnlineStreamingBridge and triggers paired search
        onMethod.invoke(dm)
        verify(exactly = 1) { bleDev.onBluetoothAdapterTurnedOn() }
        verify(exactly = 1) { polarDev.resetBackoffForBluetoothStateOn() }
        val startedDevice = curField.get(dm) as? MyRemoteDevice
        org.junit.Assert.assertNotNull("Paired search must immediately start after BT STATE_ON", startedDevice)
        verify(atLeast = 1) { startedDevice!!.startSearching() }

        curField.set(dm, null)
        dm.shutDown()
    }

    @Tst("TST-CON-072.3")
    @Test
    fun btOffOnWithoutStateDisconnected_tearsDownActiveBlePreservingAntAndReconfiguresOnReconnect_tstCon072_3() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.havePermission(any()) } returns false
        every { TrainingApplication.searchOnlyForSportSpecificDevices() } returns false
        every { TrainingApplication.getNumberOfSearchTries() } returns 3
        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false
        val mockDb = mockk<DevicesDatabaseManager>(relaxed = true)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb
        mockkConstructor(ClockDevice::class)
        mockkConstructor(BatteryDevice::class)
        mockkStatic(android.os.Looper::class)
        val mockLooper = mockk<android.os.Looper>(relaxed = true)
        every { android.os.Looper.getMainLooper() } returns mockLooper
        mockkConstructor(android.os.Handler::class)
        every { anyConstructed<android.os.Handler>().post(any()) } answers { firstArg<Runnable>().run(); true }
        every { anyConstructed<android.os.Handler>().postDelayed(any(), any()) } returns true
        every { anyConstructed<android.os.Handler>().removeCallbacks(any<Runnable>()) } returns Unit
        every { anyConstructed<android.os.Handler>().removeCallbacksAndMessages(any()) } returns Unit
        every { ContextCompat.checkSelfPermission(any(), any()) } returns android.content.pm.PackageManager.PERMISSION_GRANTED

        val mockBanal = mockk<BANALService>(relaxed = true)
        val mockLocMgr = mockk<LocationManager>(relaxed = true)
        val mockSensorMgr = mockk<SensorManager>(relaxed = true)
        every { mockSensorMgr.getDefaultSensor(any()) } returns null
        every { mockBanal.getSystemService(Context.LOCATION_SERVICE) } returns mockLocMgr
        every { mockBanal.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorMgr
        every { mockBanal.packageName } returns "com.atrainingtracker"
        every { mockBanal.mainLooper } returns mockLooper
        every { mockBanal.userSelectedBSportType } returns null
        val dm = DeviceManager(mockBanal, mockk<MySensorManager>(relaxed = true))

        val gatt1 = mockk<android.bluetooth.BluetoothGatt>(relaxed = true)
        val gatt2 = mockk<android.bluetooth.BluetoothGatt>(relaxed = true)
        val hrService = mockk<android.bluetooth.BluetoothGattService>(relaxed = true)
        every { hrService.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.HRM)) } returns mockk(relaxed = true)
        every { gatt1.getService(any()) } returns null
        every { gatt2.getService(any()) } returns null
        every { gatt1.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrService
        every { gatt2.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) } returns hrService
        val configuredGatts = mutableListOf<android.bluetooth.BluetoothGatt>()
        var teardownHooks = 0
        val activeBle = object : MyBTLEDevice(mockBanal, mockk(relaxed = true), DeviceType.HRM, 723L, "AA:BB:CC:DD:EE:73") {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: android.bluetooth.BluetoothGatt?, c: android.bluetooth.BluetoothGattCharacteristic?) {}
            override fun configureServices(gatt: android.bluetooth.BluetoothGatt) { configuredGatts.add(gatt) }
            override fun onGattTeardownCleanup() { teardownHooks++ }
            fun getStateForTest(): State = mState
            fun getGattForTest(): android.bluetooth.BluetoothGatt? = mBluetoothGatt
            fun isSensorsRegisteredForTest(): Boolean = sensorsRegistered()
        }
        val bgReconnectBle = object : MyBTLEDevice(mockBanal, mockk(relaxed = true), DeviceType.BIKE_POWER, 724L, "AA:BB:CC:DD:EE:74") {
            override fun addSensors() {}
            override fun measurementCharacteristicUpdate(gatt: android.bluetooth.BluetoothGatt?, c: android.bluetooth.BluetoothGattCharacteristic?) {}
            fun setBgReconnectingForTest(flag: Boolean) {
                MyBTLEDevice::class.java.getDeclaredField("mIsBackgroundReconnecting").apply { isAccessible = true }.setBoolean(this, flag)
            }
        }
        val antDev = mockk<MyANTDevice>(relaxed = true)
        every { antDev.protocol } returns Protocol.ANT_PLUS
        every { antDev.deviceId } returns 725L

        // Active connected BLE + background-reconnecting BLE + active ANT+ search
        activeBle.setBluetoothGattForTesting(gatt1)
        activeBle.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        activeBle.gattCallbackForTesting.onServicesDiscovered(gatt1, android.bluetooth.BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, activeBle.getStateForTest())
        assertTrue(activeBle.isSensorsRegisteredForTest())
        assertTrue(activeBle.hasActiveGattOrRegisteredSensors())

        bgReconnectBle.setBgReconnectingForTest(true)
        assertTrue("Background-reconnecting BLE must report active on STATE_OFF", bgReconnectBle.hasActiveGattOrRegisteredSensors())

        val curField = DeviceManager::class.java.getDeclaredField("cMyRemoteDeviceCurrentlySearchingFor").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val remoteMap = DeviceManager::class.java.getDeclaredField("mMyRemoteDevices").apply { isAccessible = true }.get(dm) as MutableMap<Long, MyRemoteDevice>
        remoteMap[723L] = activeBle
        remoteMap[724L] = bgReconnectBle
        remoteMap[725L] = antDev
        curField.set(dm, antDev)

        val offMethod = DeviceManager::class.java.getDeclaredMethod("onBluetoothAdapterTurnedOff").apply { isAccessible = true }
        val onMethod = DeviceManager::class.java.getDeclaredMethod("onBluetoothAdapterTurnedOn").apply { isAccessible = true }

        // BT STATE_OFF without STATE_DISCONNECTED tears down connected & background-reconnecting BLE while preserving ANT+
        offMethod.invoke(dm)
        assertSame("MyANTDevice search must survive BT STATE_OFF", antDev, curField.get(dm))
        assertEquals(MyBTLEDevice.State.DISCONNECTED, activeBle.getStateForTest())
        assertNull("Dead GATT must be cleared on STATE_OFF", activeBle.getGattForTest())
        assertFalse("Sensors must be unregistered on STATE_OFF", activeBle.isSensorsRegisteredForTest())
        assertEquals(1, teardownHooks)
        verify(atLeast = 1) { gatt1.disconnect() }
        verify(atLeast = 1) { gatt1.close() }
        assertFalse("Background reconnect flag must be cleared on STATE_OFF", bgReconnectBle.isBackgroundReconnectingForTesting)

        // BT STATE_ON resets cleanly, reconnect on gatt2 configures services, and duplicate STATE_ON does NOT clobber active connection
        onMethod.invoke(dm)
        activeBle.setBluetoothGattForTesting(gatt2)
        activeBle.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        activeBle.gattCallbackForTesting.onServicesDiscovered(gatt2, android.bluetooth.BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, activeBle.getStateForTest())
        assertEquals(listOf(gatt1, gatt2), configuredGatts)

        // Duplicate STATE_ON while CONNECTED_WITH_SERVICE must NOT tear down healthy connection
        activeBle.onBluetoothAdapterTurnedOn()
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, activeBle.getStateForTest())
        assertSame(gatt2, activeBle.getGattForTest())

        curField.set(dm, null)
        dm.shutDown()
    }
}
