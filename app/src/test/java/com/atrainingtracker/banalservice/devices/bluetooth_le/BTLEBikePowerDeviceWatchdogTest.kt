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
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.devices.CyclingPowerMetricsDevice
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Deterministic JVM unit tests for [BTLEBikePowerDevice] stale telemetry clearing, `0 W` coasting
 * preservation, two-stage `0x2A63` silent-connection recovery, `1x` failed CCCD retry, and
 * disconnect/pause/teardown/shutdown cleanup (`ATT-10690`, `REQ-CON-078`, `TST-CON-079`).
 */
@Suppress("DEPRECATION")
class BTLEBikePowerDeviceWatchdogTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private val postedDelays = mutableListOf<Pair<Runnable, Long>>()

    private class TestBikePowerDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikePowerDevice(context, sensorManager, deviceId, address) {
        override fun notifySensorsChanged() {}

        public override fun configureServices(gatt: BluetoothGatt) {
            super.configureServices(gatt)
        }

        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        public override fun onDescriptorWriteCompleted(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            super.onDescriptorWriteCompleted(gatt, descriptor, status)
        }

        public override fun unregisterSensors() {
            super.unregisterSensors()
        }

        public override fun onGattTeardownCleanup() {
            super.onGattTeardownCleanup()
        }

        fun setCalibrationFactorForTest(factor: Double) {
            mCalibrationFactor = factor
        }

        fun getPowerSensor() = mPowerSensor
        fun getPowerBalanceSensor() = mPowerBalanceSensor
        fun getCadenceSensor() = mCadenceSensor
        fun getSpeedSensor() = mSpeedSensor
        fun getPaceSensor() = mPaceSensor
        fun getDistanceSensor() = mDistanceSensor
        fun getLapDistanceSensor() = mLapDistanceSensor
    }

    @Before
    fun setUp() {
        postedDelays.clear()

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        mockDevicesDbManager = mockk(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockContext = mockk(relaxed = true)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockk<BluetoothManager>(relaxed = true)

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().removeCallbacks(any()) } just Runs
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } just Runs
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers {
            postedDelays.add(firstArg<Runnable>() to secondArg<Long>())
            true
        }
        every { anyConstructed<Handler>().post(any()) } returns true

        mockSensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createPowerGattMocks(): Triple<BluetoothGatt, BluetoothGattCharacteristic, BluetoothGattDescriptor> {
        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val service = mockk<BluetoothGattService>(relaxed = true)
        val characteristic = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val descriptor = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns service
        every { service.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)) } returns characteristic
        every { characteristic.uuid } returns BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)
        every { characteristic.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns descriptor
        every { descriptor.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG
        every { descriptor.characteristic } returns characteristic

        return Triple(gatt, characteristic, descriptor)
    }

    private fun createPowerCharacteristic(
        powerWatts: Int,
        balancePercentRight: Double? = null,
        wheelRevs: Long? = null,
        wheelTime: Int? = null,
        crankRevs: Int? = null,
        crankTime: Int? = null
    ): BluetoothGattCharacteristic {
        var flags = 0
        var size = 4
        if (balancePercentRight != null) {
            flags = flags or 0x01 // right reference (bit 1 = 0)
            size += 1
        }
        if (wheelRevs != null && wheelTime != null) {
            flags = flags or (1 shl 4)
            size += 6
        }
        if (crankRevs != null && crankTime != null) {
            flags = flags or (1 shl 5)
            size += 4
        }
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(flags.toShort())
        buf.putShort(powerWatts.toShort())
        if (balancePercentRight != null) {
            buf.put((balancePercentRight * 2.0).toInt().toByte())
        }
        if (wheelRevs != null && wheelTime != null) {
            buf.putInt(wheelRevs.toInt())
            buf.putShort(wheelTime.toShort())
        }
        if (crankRevs != null && crankTime != null) {
            buf.putShort(crankRevs.toShort())
            buf.putShort(crankTime.toShort())
        }
        val payload = buf.array()
        val ch = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { ch.value } returns payload
        every { ch.getIntValue(any(), any()) } answers {
            val format = firstArg<Int>()
            val offset = secondArg<Int>()
            val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            when (format) {
                BluetoothGattCharacteristic.FORMAT_UINT8 -> payload[offset].toInt() and 0xFF
                BluetoothGattCharacteristic.FORMAT_UINT16 -> bb.getShort(offset).toInt() and 0xFFFF
                BluetoothGattCharacteristic.FORMAT_SINT16 -> bb.getShort(offset).toInt()
                BluetoothGattCharacteristic.FORMAT_UINT32 -> bb.getInt(offset)
                else -> null
            }
        }
        return ch
    }

    @Test
    @Tst("TST-CON-079.1")
    fun testStalePowerClearsInstantaneousSensorsPreservingAccumulatorsAndMetrics_tstCon079_1() {
        var sensorFlags = 0
        sensorFlags = BikePowerSensorsHelper.addPowerBalanceFlag(sensorFlags)
        sensorFlags = BikePowerSensorsHelper.addWheelRevolutionDataFlag(sensorFlags)
        sensorFlags = BikePowerSensorsHelper.addCrankRevolutionDataFlag(sensorFlags)
        every { mockDevicesDbManager.getBikePowerSensorFlags(401L) } returns sensorFlags

        var nowMs = 10_000L
        val (gatt, powerChar, _) = createPowerGattMocks()
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 401L, "AA:BB:CC:DD:EE:10")
        device.setClockMsForTesting { nowMs }
        device.setCalibrationFactorForTest(2.1)
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)

        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
        try {
            // Two packets seed power, balance, wheel speed/pace/distance, and crank cadence
            device.measurementCharacteristicUpdate(
                gatt,
                createPowerCharacteristic(205, 52.0, wheelRevs = 100L, wheelTime = 1000, crankRevs = 50, crankTime = 1000)
            )
            nowMs = 11_000L
            device.measurementCharacteristicUpdate(
                gatt,
                createPowerCharacteristic(205, 52.0, wheelRevs = 105L, wheelTime = 3048, crankRevs = 52, crankTime = 2024)
            )

            assertEquals(205, device.getPowerSensor().value)
            assertEquals(52.0, device.getPowerBalanceSensor().value, 0.01)
            assertEquals(120.0, device.getCadenceSensor().value, 0.01)
            assertEquals(10.5, device.getSpeedSensor().value, 0.01)
            assertNotNull(device.getPaceSensor().value)
            val recordedDistance = device.getDistanceSensor().value
            val recordedLapDistance = device.getLapDistanceSensor().value
            assertEquals(10.5, recordedDistance, 0.01)
            assertEquals(10.5, recordedLapDistance, 0.01)

            // Wire real CyclingPowerMetricsDevice (FilterManager absent -> filtered power is null -> falls back to raw mPowerSensor)
            every { mockSensorManager.getSensor(SensorType.POWER) } returns device.getPowerSensor()
            every { mockSensorManager.getSensor(SensorType.HR) } returns null

            val metricsDevice = CyclingPowerMetricsDevice(
                mockContext,
                mockSensorManager,
                { false },
                { 70.0f },
                { 250 },
                { nowMs },
                { 250 },
                { 20.0f },
                { false },
                { CyclingPowerMetricsDevice.DynamicalBaseline(40.0, 90.0, 0.2) },
                null,
                Runnable::run
            )
            try {
                // Early wakeup at +5.5s reschedules without clearing 205 W
                nowMs = 16_500L
                val initialTask = device.stalenessRunnableForTesting
                assertNotNull(initialTask)
                initialTask!!.run()
                assertEquals("Early wakeup < 6s must not clear power", 205, device.getPowerSensor().value)
                val rescheduledTask = device.stalenessRunnableForTesting
                assertNotNull(rescheduledTask)
                assertNotSame(initialTask, rescheduledTask)

                // Active stream tick feeds 205 W into CyclingPowerMetricsDevice
                metricsDevice.calculateMetrics()
                assertNotNull(metricsDevice.powerToWeightSensor.value)
                val workBeforeStale = metricsDevice.workKjSensor.value
                assertEquals(0.205, workBeforeStale, 1e-6)

                // At +6.0s silence (17_000L), staleness clears all instantaneous sensors, preserves accumulators, and arms watchdog
                nowMs = 17_000L
                rescheduledTask!!.run()
                assertNull("Stale power must clear to null", device.getPowerSensor().value)
                assertNull("Stale pedal balance must clear to null", device.getPowerBalanceSensor().value)
                assertNull("Stale cadence must clear to null", device.getCadenceSensor().value)
                assertNull("Stale speed must clear to null", device.getSpeedSensor().value)
                assertNull("Stale pace must clear to null", device.getPaceSensor().value)
                assertEquals("Cumulative distance must NOT be cleared", recordedDistance, device.getDistanceSensor().value, 0.001)
                assertEquals("Lap distance must NOT be cleared", recordedLapDistance, device.getLapDistanceSensor().value, 0.001)
                assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, device.silentWatchdogStateForTesting)
                assertNotNull("Mid-stream staleness must arm silent-connection watchdog", device.silentWatchdogRunnableForTesting)
                assertEquals(6_000L, postedDelays.last().second)

                // Downstream CyclingPowerMetricsDevice immediately stops ingesting frozen 205 W
                metricsDevice.calculateMetrics()
                assertNull("W/kg must clear to null when power clears", metricsDevice.powerToWeightSensor.value)
                assertEquals("Work kJ must stop accumulating once power is null", workBeforeStale, metricsDevice.workKjSensor.value, 1e-6)

                // Valid 0x2A63 packet arriving in the 6s..12s mid-stream window (before Stage-1 CCCD fires)
                // cancels the armed silent watchdog with 0 CCCD re-enables and preserves CscRevolutionTracker continuity
                nowMs = 19_000L
                device.measurementCharacteristicUpdate(
                    gatt,
                    createPowerCharacteristic(215, 51.0, wheelRevs = 110L, wheelTime = 5096, crankRevs = 54, crankTime = 3048)
                )
                assertEquals(BleHrmSilentConnectionWatchdog.State.DISARMED, device.silentWatchdogStateForTesting)
                assertNull("Mid-stream recovery packet must cancel silent watchdog runnable", device.silentWatchdogRunnableForTesting)
                verify(exactly = 1) { gatt.setCharacteristicNotification(powerChar, true) }
                assertEquals(215, device.getPowerSensor().value)
                assertEquals(51.0, device.getPowerBalanceSensor().value, 0.01)
                assertEquals("CscRevolutionTracker continuity must compute speed immediately", 10.5, device.getSpeedSensor().value, 0.01)
                assertEquals("CscRevolutionTracker continuity must compute cadence immediately", 120.0, device.getCadenceSensor().value, 0.01)
                assertEquals("Cumulative distance must increment seamlessly", 21.0, device.getDistanceSensor().value, 0.01)
                assertEquals("Lap distance must increment seamlessly", 21.0, device.getLapDistanceSensor().value, 0.01)
            } finally {
                metricsDevice.shutDown()
            }
        } finally {
            TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        }
    }

    @Test
    @Tst("TST-CON-079.2")
    fun testZeroWattCoastingPreservedAndTruncatedPacketsDoNotDisarmWatchdog_tstCon079_2() {
        var nowMs = 1_000L
        val (gatt, powerChar, _) = createPowerGattMocks()
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 402L, "AA:BB:CC:DD:EE:20")
        device.setClockMsForTesting { nowMs }
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, device.silentWatchdogStateForTesting)

        // Null and truncated (< 4 byte) packets must NOT disarm armed watchdog or update sensor
        device.measurementCharacteristicUpdate(gatt, null)
        val shortChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { shortChar.value } returns byteArrayOf(0x00, 0x00, 0x01)
        device.measurementCharacteristicUpdate(gatt, shortChar)
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, device.silentWatchdogStateForTesting)
        assertNull(device.getPowerSensor().value)

        // Continuous 1 Hz genuine 0 W coasting over 15 seconds stays 0 W with zero recovery triggers
        var previousStalenessTask: Runnable? = null
        for (sec in 0..15) {
            nowMs = 1_000L + sec * 1_000L
            device.measurementCharacteristicUpdate(gatt, createPowerCharacteristic(0))
            assertEquals(0, device.getPowerSensor().value)
            assertEquals(BleHrmSilentConnectionWatchdog.State.DISARMED, device.silentWatchdogStateForTesting)
            // Running any superseded staleness runnable must be a no-op
            previousStalenessTask?.run()
            assertEquals(0, device.getPowerSensor().value)
            previousStalenessTask = device.stalenessRunnableForTesting
        }
        // Only the initial configureServices() setCharacteristicNotification ran (zero watchdog re-enables)
        verify(exactly = 1) { gatt.setCharacteristicNotification(powerChar, true) }
        assertTrue(device.isReceivingData)
    }

    @Test
    @Tst("TST-CON-079.3")
    fun testSilentConnectionWatchdogReenablesCccdThenReconnectsAndRetriesFailedCccdOnce_tstCon079_3() {
        var nowMs = 1_000L
        val (activeGatt, powerChar, powerDescriptor) = createPowerGattMocks()
        val (staleGatt, _, _) = createPowerGattMocks()

        val device = TestBikePowerDevice(mockContext, mockSensorManager, 403L, "AA:BB:CC:DD:EE:30")
        device.setClockMsForTesting { nowMs }
        device.setBluetoothGattForTesting(activeGatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(activeGatt)
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, device.silentWatchdogStateForTesting)
        verify(exactly = 1) { activeGatt.setCharacteristicNotification(powerChar, true) }

        // Stale GATT descriptor write failure ignored without consuming retry budget
        device.onDescriptorWriteCompleted(staleGatt, powerDescriptor, BluetoothGatt.GATT_FAILURE)
        verify(exactly = 0) { staleGatt.setCharacteristicNotification(any(), any()) }
        verify(exactly = 1) { activeGatt.setCharacteristicNotification(powerChar, true) }

        // Paused GATT ignores failed descriptor write without consuming retry budget (Gate 3 Advisory #3)
        val pausedField = MyBTLEDevice::class.java.getDeclaredField("mIsGattPaused").apply { isAccessible = true }
        pausedField.setBoolean(device, true)
        device.onDescriptorWriteCompleted(activeGatt, powerDescriptor, BluetoothGatt.GATT_FAILURE)
        verify(exactly = 1) { activeGatt.setCharacteristicNotification(powerChar, true) }
        pausedField.setBoolean(device, false)

        // Failed active-GATT 0x2902 CCCD write on non-0x2A63 (Battery 0x2A19) is ignored without consuming 0x2A63 retry budget
        val batteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val batteryDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)
        every { batteryChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        every { batteryDescriptor.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG
        every { batteryDescriptor.characteristic } returns batteryChar
        device.onDescriptorWriteCompleted(activeGatt, batteryDescriptor, BluetoothGatt.GATT_FAILURE)
        verify(exactly = 1) { activeGatt.setCharacteristicNotification(powerChar, true) }
        verify(exactly = 0) { activeGatt.setCharacteristicNotification(batteryChar, any()) }

        // Active GATT failure retries strictly once (second failure ignored)
        device.onDescriptorWriteCompleted(activeGatt, powerDescriptor, BluetoothGatt.GATT_FAILURE)
        verify(exactly = 2) { activeGatt.setCharacteristicNotification(powerChar, true) }
        device.onDescriptorWriteCompleted(activeGatt, powerDescriptor, BluetoothGatt.GATT_FAILURE)
        verify(exactly = 2) { activeGatt.setCharacteristicNotification(powerChar, true) }

        // Mid-stream post-bond silence: receive 205 W, go silent for 6s -> staleness clears & arms watchdog -> Stage 1 CCCD re-enable -> packet resumes
        device.measurementCharacteristicUpdate(activeGatt, createPowerCharacteristic(205))
        assertEquals(205, device.getPowerSensor().value)
        assertEquals(BleHrmSilentConnectionWatchdog.State.DISARMED, device.silentWatchdogStateForTesting)

        nowMs = 7_000L
        device.stalenessRunnableForTesting!!.run()
        assertNull(device.getPowerSensor().value)
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_INITIAL, device.silentWatchdogStateForTesting)

        val stage1Runnable = device.silentWatchdogRunnableForTesting
        assertNotNull(stage1Runnable)
        stage1Runnable!!.run()
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_AFTER_RESUBSCRIBE, device.silentWatchdogStateForTesting)
        verify(exactly = 3) { activeGatt.setCharacteristicNotification(powerChar, true) }

        // Stage 2 silent watchdog timer must be explicitly rescheduled after Stage 1 REENABLE_CCCD (Gate 3 Advisory #4)
        val stage2Runnable = device.silentWatchdogRunnableForTesting
        assertNotNull("Stage-2 silent watchdog runnable must be scheduled after REENABLE_CCCD", stage2Runnable)
        assertNotSame(stage1Runnable, stage2Runnable)
        assertEquals(BlePowerStreamWatchdog.DEFAULT_SILENT_WATCHDOG_TIMEOUT_MS, postedDelays.last().second)

        // Packet arrival after CCCD re-enable immediately disarms Stage 2 and restores live telemetry
        nowMs = 14_000L
        device.measurementCharacteristicUpdate(activeGatt, createPowerCharacteristic(211))
        assertEquals(211, device.getPowerSensor().value)
        assertEquals(BleHrmSilentConnectionWatchdog.State.DISARMED, device.silentWatchdogStateForTesting)
        assertNull(device.silentWatchdogRunnableForTesting)

        // Persistent silence across Stage 1 + Stage 2 triggers clean disconnect/reconnect
        device.configureServices(activeGatt)
        val coldStage1 = device.silentWatchdogRunnableForTesting!!
        coldStage1.run()
        assertEquals(BleHrmSilentConnectionWatchdog.State.ARMED_AFTER_RESUBSCRIBE, device.silentWatchdogStateForTesting)
        val coldStage2 = device.silentWatchdogRunnableForTesting!!
        assertNotSame(coldStage1, coldStage2)
        coldStage2.run()

        assertFalse("Persistent silence must disconnect GATT", device.isReceivingData)
        assertTrue("Persistent silence must schedule background reconnect", device.isBackgroundReconnectingForTesting)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)
        assertNull(device.silentWatchdogRunnableForTesting)
    }

    @Test
    @Tst("TST-CON-079.4")
    fun testDisconnectPauseTeardownAndShutdownCancelPendingTimers_tstCon079_4() {
        var nowMs = 1_000L
        val (gatt, powerChar, _) = createPowerGattMocks()
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 404L, "AA:BB:CC:DD:EE:40")
        device.setClockMsForTesting { nowMs }
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)
        device.measurementCharacteristicUpdate(gatt, createPowerCharacteristic(190))

        // 1. Direct isGattPaused() suppression: neither staleness nor silent watchdog mutates/escalates while paused
        val pausedField = MyBTLEDevice::class.java.getDeclaredField("mIsGattPaused").apply { isAccessible = true }
        pausedField.setBoolean(device, true)
        nowMs = 8_000L
        device.stalenessRunnableForTesting!!.run()
        assertEquals("Paused staleness tick must not clear sensor", 190, device.getPowerSensor().value)
        pausedField.setBoolean(device, false)

        // 2. unregisterSensors() cancels pending staleness & silent watchdog; captured runnables are no-ops
        val capturedStale = device.stalenessRunnableForTesting!!
        device.unregisterSensors()
        assertNull(device.stalenessRunnableForTesting)
        assertNull(device.silentWatchdogRunnableForTesting)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)
        capturedStale.run()
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)

        // 3. pauseGattOperations() cancels armed watchdogs and prevents stale callback firing
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)
        val capturedWatchdog = device.silentWatchdogRunnableForTesting!!
        clearMocks(gatt, answers = false, recordedCalls = true)
        device.pauseGattOperations()
        assertNull(device.silentWatchdogRunnableForTesting)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)
        capturedWatchdog.run()
        verify(exactly = 0) { gatt.setCharacteristicNotification(any(), any()) }
        device.resumeGattOperations()

        // 4. onGattTeardownCleanup() cancels pending timers cleanly
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)
        assertNotNull(device.silentWatchdogRunnableForTesting)
        device.onGattTeardownCleanup()
        assertNull(device.silentWatchdogRunnableForTesting)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)

        // 5. shutDown() cancels pending timers and rejects post-shutdown stale callbacks
        device.setBluetoothGattForTesting(gatt)
        device.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        device.configureServices(gatt)
        device.measurementCharacteristicUpdate(gatt, createPowerCharacteristic(200))
        val preShutdownStale = device.stalenessRunnableForTesting!!
        clearMocks(gatt, answers = false, recordedCalls = true)
        device.shutDown()
        assertNull(device.stalenessRunnableForTesting)
        assertNull(device.silentWatchdogRunnableForTesting)
        assertEquals(BleHrmSilentConnectionWatchdog.State.IDLE, device.silentWatchdogStateForTesting)
        nowMs = 20_000L
        preShutdownStale.run()
        verify(exactly = 0) { gatt.setCharacteristicNotification(powerChar, true) }
    }
}
