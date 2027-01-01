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
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Automated unit test suite verifying BLE GATT measurement characteristic parsing resilience,
 * bounds checking, null-safe unboxing, and crash immunity (REQ-CON-014, TST-CON-005, ATT-1485).
 */
class BTLEMeasurementParsingTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockGatt: BluetoothGatt

    private class TestBikePowerDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikePowerDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        public override fun registerSensors() {
            super.registerSensors()
        }

        public override fun unregisterSensors() {
            super.unregisterSensors()
        }

        public override fun newLap() {
            super.newLap()
        }

        public override fun setManufacturerName(name: String?) {
            super.setManufacturerName(name)
        }

        fun setCalibrationFactorForTest(factor: Double) {
            mCalibrationFactor = factor
        }

        fun getPowerSensor() = mPowerSensor
        fun getCadenceSensor() = mCadenceSensor
        fun getSpeedSensor() = mSpeedSensor
        fun getPaceSensor() = mPaceSensor
        fun getDistanceSensor() = mDistanceSensor
        fun getLapDistanceSensor() = mLapDistanceSensor
        fun getPowerBalanceSensor() = mPowerBalanceSensor
    }

    private class TestBikeSpeedAndCadenceDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikeSpeedAndCadenceDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        public override fun registerSensors() {
            super.registerSensors()
        }

        public override fun unregisterSensors() {
            super.unregisterSensors()
        }

        public override fun newLap() {
            super.newLap()
        }

        public override fun setManufacturerName(name: String?) {
            super.setManufacturerName(name)
        }

        fun setCalibrationFactorForTest(factor: Double) {
            mCalibrationFactor = factor
        }

        fun getCadenceSensor() = mCadenceSensor
        fun getSpeedSensor() = mSpeedSensor
        fun getPaceSensor() = mPaceSensor
        fun getDistanceSensor() = mDistanceSensor
        fun getLapDistanceSensor() = mLapDistanceSensor
    }

    private class TestBikeSpeedDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikeSpeedDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        public override fun registerSensors() {
            super.registerSensors()
        }

        public override fun unregisterSensors() {
            super.unregisterSensors()
        }

        public override fun newLap() {
            super.newLap()
        }

        public override fun setManufacturerName(name: String?) {
            super.setManufacturerName(name)
        }

        fun setCalibrationFactorForTest(factor: Double) {
            mCalibrationFactor = factor
        }

        fun getSpeedSensor() = mSpeedSensor
        fun getPaceSensor() = mPaceSensor
        fun getDistanceSensor() = mDistanceSensor
        fun getLapDistanceSensor() = mLapDistanceSensor
        fun getCadenceSensor() = mCadenceSensor
    }

    private class TestBikeCadenceDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikeCadenceDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        fun getSpeedSensor() = mSpeedSensor
        fun getCadenceSensor() = mCadenceSensor
    }

    private class TestRunSpeedDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLERunSpeedDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        fun getCadenceSensor() = mCadenceSensor
        fun getSpeedSensor() = mSpeedSensor
        fun getDistanceSensor() = mDistanceSensor
    }

    private class TestHeartRateDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEHeartRateDevice(context, sensorManager, deviceId, address) {
        public override fun measurementCharacteristicUpdate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            super.measurementCharacteristicUpdate(gatt, characteristic)
        }

        override fun getHeartRateSensor(): com.atrainingtracker.banalservice.sensor.MySensor<Int> = mHeartRateSensor
    }

    @Before
    fun setUp() {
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

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        // Return flags supporting Power Balance (1), Wheel Revolution (2), and Crank Revolution (4) = 7
        every { mockDevicesDbManager.getBikePowerSensorFlags(any()) } returns 7
        every { mockDevicesDbManager.getCalibrationFactor(any()) } returns 2.096
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers { true }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers { }
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } answers { }

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockContext = mockk(relaxed = true)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        mockSensorManager = mockk(relaxed = true)
        mockGatt = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createMockCharacteristic(bytes: ByteArray?): BluetoothGattCharacteristic {
        val char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { char.value } returns bytes
        every { char.getIntValue(any(), any()) } answers {
            val format = firstArg<Int>()
            val offset = secondArg<Int>()
            if (bytes == null) null
            else {
                val typeLen = when (format) {
                    BluetoothGattCharacteristic.FORMAT_UINT8, BluetoothGattCharacteristic.FORMAT_SINT8 -> 1
                    BluetoothGattCharacteristic.FORMAT_UINT16, BluetoothGattCharacteristic.FORMAT_SINT16 -> 2
                    BluetoothGattCharacteristic.FORMAT_UINT32, BluetoothGattCharacteristic.FORMAT_SINT32 -> 4
                    else -> 1
                }
                if (offset + typeLen > bytes.size) null
                else {
                    when (format) {
                        BluetoothGattCharacteristic.FORMAT_UINT8 -> bytes[offset].toInt() and 0xFF
                        BluetoothGattCharacteristic.FORMAT_SINT8 -> bytes[offset].toInt()
                        BluetoothGattCharacteristic.FORMAT_UINT16 -> {
                            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
                        }
                        BluetoothGattCharacteristic.FORMAT_SINT16 -> {
                            val unsigned = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
                            if (unsigned >= 0x8000) unsigned - 0x10000 else unsigned
                        }
                        BluetoothGattCharacteristic.FORMAT_UINT32, BluetoothGattCharacteristic.FORMAT_SINT32 -> {
                            (bytes[offset].toInt() and 0xFF) or
                                    ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                                    ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                                    ((bytes[offset + 3].toInt() and 0xFF) shl 24)
                        }
                        else -> null
                    }
                }
            }
        }
        return char
    }

    /**
     * TST-CON-005.1: Reproduction of production crash ATT-1485.
     * Verify that when a Cycling Power packet has flags declaring Crank Revolution Data present (0x0020),
     * but the payload is truncated (missing the 2-byte crankEventTime), BTLEBikePowerDevice parses
     * instantaneous power cleanly, discards the truncated crank data, and throws ZERO exceptions.
     */
    @Test
    fun testBikePower_truncatedCrankData_doesNotCrashAndDiscardsGracefully() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 101L, "AA:BB:CC:DD:EE:01")

        // Flags = 0x0020 (Crank Revolution Data Present)
        // Power = 200 W (0x00C8)
        // Truncated Crank data: only 2 bytes for cumulative revs (0x000A), missing 2 bytes for timestamp
        // Total bytes = 6 bytes (should be 8 bytes)
        val truncatedBytes = byteArrayOf(
            0x20.toByte(), 0x00.toByte(), // Flags: UINT16 = 0x0020
            0xC8.toByte(), 0x00.toByte(), // Power: SINT16 = 200
            0x0A.toByte(), 0x00.toByte()  // Crank revs: UINT16 = 10, but NO timestamp follows!
        )
        val characteristic = createMockCharacteristic(truncatedBytes)

        device.measurementCharacteristicUpdate(mockGatt, characteristic)

        // Instantaneous power parsed cleanly
        assertEquals(200, device.getPowerSensor().value)
        // Cadence sensor was not corrupted with invalid data
        assertNull(device.getCadenceSensor().value)
    }

    /**
     * TST-CON-005.2: Verify truncated Wheel Revolution Data handling.
     * Flags declare wheel data present (0x0010), but payload has only 4 bytes (needs 4 + 6 = 10 bytes).
     */
    @Test
    fun testBikePower_truncatedWheelData_doesNotCrash() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 102L, "AA:BB:CC:DD:EE:02")

        val bytes = byteArrayOf(
            0x10.toByte(), 0x00.toByte(), // Flags: 0x0010 (Wheel Data Present)
            0x96.toByte(), 0x00.toByte()  // Power: 150 W, but 0 bytes of wheel data follow
        )
        val characteristic = createMockCharacteristic(bytes)

        device.measurementCharacteristicUpdate(mockGatt, characteristic)

        assertEquals(150, device.getPowerSensor().value)
        assertNull(device.getSpeedSensor().value)
    }

    /**
     * TST-CON-005.3: Verify truncated Pedal Power Balance handling.
     * Flags declare balance present (0x0001), but payload has only 4 bytes (needs 4 + 1 = 5 bytes).
     */
    @Test
    fun testBikePower_truncatedPowerBalance_doesNotCrash() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 103L, "AA:BB:CC:DD:EE:03")

        val bytes = byteArrayOf(
            0x01.toByte(), 0x00.toByte(), // Flags: 0x0001 (Power Balance Present)
            0xDC.toByte(), 0x00.toByte()  // Power: 220 W, but missing 1-byte balance
        )
        val characteristic = createMockCharacteristic(bytes)

        device.measurementCharacteristicUpdate(mockGatt, characteristic)

        assertEquals(220, device.getPowerSensor().value)
        assertNull(device.getPowerBalanceSensor().value)
    }

    /**
     * TST-CON-005.4: Verify empty, 1-byte, 2-byte, 3-byte, and null characteristic values.
     */
    @Test
    fun testBikePower_emptyOrTruncatedHeader_doesNotCrash() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 104L, "AA:BB:CC:DD:EE:04")

        // Null value
        val nullChar = createMockCharacteristic(null)
        device.measurementCharacteristicUpdate(mockGatt, nullChar)
        assertNull(device.getPowerSensor().value)

        // 0 bytes
        val emptyChar = createMockCharacteristic(ByteArray(0))
        device.measurementCharacteristicUpdate(mockGatt, emptyChar)
        assertNull(device.getPowerSensor().value)

        // 1 byte
        val oneByteChar = createMockCharacteristic(byteArrayOf(0x01))
        device.measurementCharacteristicUpdate(mockGatt, oneByteChar)
        assertNull(device.getPowerSensor().value)

        // 2 bytes
        val twoBytesChar = createMockCharacteristic(byteArrayOf(0x00, 0x00))
        device.measurementCharacteristicUpdate(mockGatt, twoBytesChar)
        assertNull(device.getPowerSensor().value)

        // 3 bytes
        val threeBytesChar = createMockCharacteristic(byteArrayOf(0x00, 0x00, 0x50))
        device.measurementCharacteristicUpdate(mockGatt, threeBytesChar)
        assertNull(device.getPowerSensor().value)
    }

    /**
     * TST-CON-005.5: Verify specification conformance and mathematical fidelity on full valid packets.
     */
    @Test
    fun testBikePower_validFullPacket_parsesAllSensorsCorrectly() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 105L, "AA:BB:CC:DD:EE:05")

        // Packet 1:
        // Flags: 0x0031 (Power Balance + Wheel Data + Crank Data)
        // Power: 250 W (0x00FA)
        // Balance: 100 (50.0%)
        // Wheel: 1000 revs (0x000003E8), event time 2048 (0x0800)
        // Crank: 500 revs (0x01F4), event time 1024 (0x0400)
        val packet1 = byteArrayOf(
            0x31.toByte(), 0x00.toByte(), // Flags (2)
            0xFA.toByte(), 0x00.toByte(), // Power: 250 (2)
            0x64.toByte(),                // Balance: 100 (1)
            0xE8.toByte(), 0x03.toByte(), 0x00.toByte(), 0x00.toByte(), // Wheel revs: 1000 (4)
            0x00.toByte(), 0x08.toByte(), // Wheel time: 2048 (2)
            0xF4.toByte(), 0x01.toByte(), // Crank revs: 500 (2)
            0x00.toByte(), 0x04.toByte()  // Crank time: 1024 (2)
        )
        val char1 = createMockCharacteristic(packet1)
        device.measurementCharacteristicUpdate(mockGatt, char1)

        assertEquals(250, device.getPowerSensor().value)
        assertEquals(50.0, device.getPowerBalanceSensor().value, 0.001)

        // Packet 2: advancing revs and time
        // Wheel: 1010 revs (+10 revs), event time 4096 (+2048) -> speed = mCalibrationFactor * 10 * 2048 / 2048
        // Crank: 502 revs (+2 revs), event time 2048 (+1024) -> cadence = 60 * 2 * 1024 / 1024 = 120.0 rpm
        val packet2 = byteArrayOf(
            0x31.toByte(), 0x00.toByte(),
            0x2C.toByte(), 0x01.toByte(), // Power: 300
            0x5A.toByte(),                // Balance: 90 -> 45.0%
            0xF2.toByte(), 0x03.toByte(), 0x00.toByte(), 0x00.toByte(), // Wheel revs: 1010
            0x00.toByte(), 0x10.toByte(), // Wheel time: 4096
            0xF6.toByte(), 0x01.toByte(), // Crank revs: 502 (0x01F6)
            0x00.toByte(), 0x08.toByte()  // Crank time: 2048
        )
        val char2 = createMockCharacteristic(packet2)
        device.measurementCharacteristicUpdate(mockGatt, char2)

        assertEquals(300, device.getPowerSensor().value)
        assertEquals(45.0, device.getPowerBalanceSensor().value, 0.001)
        assertNotNull(device.getSpeedSensor().value)
        assertTrue(device.getSpeedSensor().value > 0.0)
        assertNotNull(device.getCadenceSensor().value)
        assertEquals(120.0, device.getCadenceSensor().value, 0.001)
    }

    /**
     * TST-CON-005.6: BTLEBikeDevice parity test with truncated wheel and crank data.
     */
    @Test
    fun testBikeDevice_truncatedPackets_doesNotCrash() {
        val device = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 106L, "AA:BB:CC:DD:EE:06")

        // 0 bytes
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(ByteArray(0)))

        // Flags = 0x03 (wheel + crank present), but only 4 bytes total
        val truncated = byteArrayOf(
            0x03.toByte(), // Flag: wheel + crank present
            0x0A.toByte(), 0x00.toByte(), 0x00.toByte() // 3 bytes instead of 7 for wheel
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(truncated))

        // No exceptions thrown
        assertNull(device.getSpeedSensor().value)
        assertNull(device.getCadenceSensor().value)
    }

    /**
     * TST-CON-005.7: BTLERunSpeedDevice parity test with truncated stride and distance data.
     */
    @Test
    fun testRunSpeedDevice_truncatedPackets_doesNotCrash() {
        val device = TestRunSpeedDevice(mockContext, mockSensorManager, 107L, "AA:BB:CC:DD:EE:07")

        // Less than 4 bytes
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(byteArrayOf(0x01, 0x02)))

        // Distance present (bit 1) with stride present (bit 0), but length only 6 (missing 4 bytes of distance at offset 6)
        val truncatedDistance = byteArrayOf(
            0x03.toByte(),               // Flag: stride present (0x01) + distance present (0x02)
            0x00.toByte(), 0x04.toByte(), // Speed: 1024 -> 4.0 m/s
            0x50.toByte(),               // Cadence: 80
            0x5A.toByte(), 0x00.toByte()  // Stride: 90 cm, but NO 4 bytes distance at offset 6!
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(truncatedDistance))

        // Speed and cadence parse cleanly
        assertNotNull(device.getSpeedSensor().value)
        assertEquals(80, device.getCadenceSensor().value)
    }

    /**
     * TST-CON-005.8: BTLEHeartRateDevice parity test with truncated packets.
     */
    @Test
    fun testHeartRateDevice_truncatedPackets_doesNotCrash() {
        val device = TestHeartRateDevice(mockContext, mockSensorManager, 108L, "AA:BB:CC:DD:EE:08")

        // Null value
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(null))
        assertNull(device.getHeartRateSensor().value)

        // 1 byte
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(byteArrayOf(0x00)))
        assertNull(device.getHeartRateSensor().value)

        // Flag = 0x01 (UINT16 format), but only 2 bytes total (needs 3 bytes)
        val truncatedUint16 = byteArrayOf(0x01.toByte(), 0x78.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(truncatedUint16))
        assertNull(device.getHeartRateSensor().value)

        // Valid UINT8 HR (2 bytes: flag 0x00, HR 140)
        val validUint8 = byteArrayOf(0x00.toByte(), 140.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(validUint8))
        assertEquals(140, device.getHeartRateSensor().value)
    }

    /**
     * TST-CON-022.1: BLE Pedal Power Balance Reference Flag Normalization.
     * Verify that when Bit 1 == 0 (Right reference), raw value scaled by 0.5% is emitted as Right pedal percentage.
     */
    @Test
    fun testBikePower_pedalPowerBalance_rightReference_parsedCleanly() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 109L, "AA:BB:CC:DD:EE:09")

        // Flags: 0x0001 (Bit 0 = 1 Balance Present, Bit 1 = 0 Right Reference)
        // Power: 250 W (0x00FA)
        // Balance raw: 104 (0x68) -> 52.0% Right
        val bytes = byteArrayOf(
            0x01.toByte(), 0x00.toByte(),
            0xFA.toByte(), 0x00.toByte(),
            104.toByte()
        )
        val characteristic = createMockCharacteristic(bytes)

        device.measurementCharacteristicUpdate(mockGatt, characteristic)

        assertEquals(250, device.getPowerSensor().value)
        assertEquals(52.0, device.getPowerBalanceSensor().value, 0.001)
    }

    /**
     * TST-CON-022.1: BLE Pedal Power Balance Reference Flag Normalization.
     * Verify that when Bit 1 == 1 (Left reference), raw value (48% Left) is automatically inverted
     * to Right pedal percentage (52% Right) pursuant to REQ-CON-022.1 and REQ-UI-377.1.
     */
    @Test
    fun testBikePower_pedalPowerBalance_leftReference_automaticallyInvertedToRight() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 110L, "AA:BB:CC:DD:EE:10")

        // Flags: 0x0003 (Bit 0 = 1 Balance Present, Bit 1 = 1 Left Reference)
        // Power: 250 W (0x00FA)
        // Balance raw: 96 (0x60) -> 48.0% Left -> inverted to 52.0% Right
        val bytes = byteArrayOf(
            0x03.toByte(), 0x00.toByte(),
            0xFA.toByte(), 0x00.toByte(),
            96.toByte()
        )
        val characteristic = createMockCharacteristic(bytes)

        device.measurementCharacteristicUpdate(mockGatt, characteristic)

        assertEquals(250, device.getPowerSensor().value)
        assertEquals(52.0, device.getPowerBalanceSensor().value, 0.001)
    }

    /**
     * TST-CON-022.1: BLE Pedal Power Balance boundary value verification.
     */
    @Test
    fun testBikePower_pedalPowerBalance_boundaryValues() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 111L, "AA:BB:CC:DD:EE:11")

        // 1. Bit 1 == 1 (Left reference), raw = 0 (0% Left -> 100% Right)
        val leftZeroBytes = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(leftZeroBytes))
        assertEquals(100.0, device.getPowerBalanceSensor().value, 0.001)

        // 2. Bit 1 == 1 (Left reference), raw = 200 (100% Left -> 0% Right)
        val leftFullBytes = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 200.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(leftFullBytes))
        assertEquals(0.0, device.getPowerBalanceSensor().value, 0.001)

        // 3. Bit 1 == 0 (Right reference), raw = 0 (0% Right)
        val rightZeroBytes = byteArrayOf(0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(rightZeroBytes))
        assertEquals(0.0, device.getPowerBalanceSensor().value, 0.001)

        // 4. Bit 1 == 0 (Right reference), raw = 200 (100% Right)
        val rightFullBytes = byteArrayOf(0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 200.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(rightFullBytes))
        assertEquals(100.0, device.getPowerBalanceSensor().value, 0.001)
    }

    /**
     * TST-CON-024.1: BTLEBikeDevice 16-Bit Crank Rollover & Precision Verification.
     * Verifies that counter wrap from 65535 to 1 yields positive revDiff (2) and 120.0 rpm without negative spikes.
     */
    @Test
    fun testBikeDevice_crankRollover_calculates120RpmWithoutNegativeSpike() {
        val device = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 112L, "AA:BB:CC:DD:EE:12")

        // Packet 1: Flags = 0x02 (Crank present), revs = 65535 (0xFFFF), time = 1000 (0x03E8)
        val packet1 = byteArrayOf(
            0x02.toByte(),
            0xFF.toByte(), 0xFF.toByte(), // revs: 65535
            0xE8.toByte(), 0x03.toByte()  // time: 1000
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(packet1))
        assertNull(device.getCadenceSensor().value)

        // Packet 2: revs = 1 (0x0001), time = 2024 (0x07E8 -> +1024 ticks)
        val packet2 = byteArrayOf(
            0x02.toByte(),
            0x01.toByte(), 0x00.toByte(), // revs: 1 (wrapped from 65535 -> revDiff = 2)
            0xE8.toByte(), 0x07.toByte()  // time: 2024 (+1024 ticks = 1.0 s)
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(packet2))

        assertNotNull(device.getCadenceSensor().value)
        assertEquals(120.0, device.getCadenceSensor().value, 0.001)
    }

    /**
     * TST-CON-024.2: BTLEBikePowerDevice 16-Bit Crank Rollover & Precision Verification.
     * Verifies that Cycling Power characteristic crank rollover from 65535 to 1 yields 120.0 rpm.
     */
    @Test
    fun testBikePower_crankRollover_calculates120RpmWithoutNegativeSpike() {
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 113L, "AA:BB:CC:DD:EE:13")

        // Packet 1: Flags = 0x0020 (Crank present), Power = 200 W, revs = 65535, time = 1000
        val packet1 = byteArrayOf(
            0x20.toByte(), 0x00.toByte(),
            0xC8.toByte(), 0x00.toByte(), // Power: 200
            0xFF.toByte(), 0xFF.toByte(), // revs: 65535
            0xE8.toByte(), 0x03.toByte()  // time: 1000
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(packet1))
        assertNull(device.getCadenceSensor().value)

        // Packet 2: revs = 1, time = 2024 (+1024 ticks -> 120.0 rpm)
        val packet2 = byteArrayOf(
            0x20.toByte(), 0x00.toByte(),
            0xC8.toByte(), 0x00.toByte(), // Power: 200
            0x01.toByte(), 0x00.toByte(), // revs: 1
            0xE8.toByte(), 0x07.toByte()  // time: 2024
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(packet2))

        assertNotNull(device.getCadenceSensor().value)
        assertEquals(120.0, device.getCadenceSensor().value, 0.001)
    }

    /**
     * TST-CON-024.3: Cadence Plausibility Guard (> 250.0 rpm) Verification.
     * Verifies that samples with calculated cadence > 250.0 rpm are discarded in both CSC and CPS.
     */
    @Test
    fun testBikeDevice_and_BikePower_implausibleCadenceOver250Rpm_isDiscarded() {
        val cscDevice = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 114L, "AA:BB:CC:DD:EE:14")
        val pwrDevice = TestBikePowerDevice(mockContext, mockSensorManager, 115L, "AA:BB:CC:DD:EE:15")

        // Baseline: revs = 100, time = 1000
        cscDevice.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(byteArrayOf(0x02, 0x64, 0x00, 0xE8.toByte(), 0x03))
        )
        pwrDevice.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x64, 0x00, 0xE8.toByte(), 0x03))
        )

        // Implausible packet: revs = 150 (+50 revs in 1024 ticks = 3000 rpm > 250 rpm)
        val cscOver = byteArrayOf(0x02, 0x96.toByte(), 0x00, 0xE8.toByte(), 0x07)
        val pwrOver = byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x96.toByte(), 0x00, 0xE8.toByte(), 0x07)

        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(cscOver))
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(pwrOver))

        assertNull("CSC cadence > 250 rpm MUST be discarded", cscDevice.getCadenceSensor().value)
        assertNull("CPS cadence > 250 rpm MUST be discarded", pwrDevice.getCadenceSensor().value)
    }

    /**
     * TST-CON-024.4: Disconnect State Reset Verification.
     * Verifies that unregisterSensors() resets mLastCrankRevolutionsValid and mLastWheelRevolutionsValid.
     */
    @Test
    fun testBikeDevice_and_BikePower_disconnect_resetsRevolutionValidFlags() {
        val cscDevice = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 116L, "AA:BB:CC:DD:EE:16")
        val pwrDevice = TestBikePowerDevice(mockContext, mockSensorManager, 117L, "AA:BB:CC:DD:EE:17")

        // Establish active state
        val p1 = byteArrayOf(0x02, 0x0A, 0x00, 0xE8.toByte(), 0x03)
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(p1))
        val p2 = byteArrayOf(0x02, 0x0C, 0x00, 0xE8.toByte(), 0x07)
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(p2))
        assertEquals(120.0, cscDevice.getCadenceSensor().value, 0.001)

        val pw1 = byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x0A, 0x00, 0xE8.toByte(), 0x03)
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(pw1))
        val pw2 = byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x0C, 0x00, 0xE8.toByte(), 0x07)
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(pw2))
        assertEquals(120.0, pwrDevice.getCadenceSensor().value, 0.001)

        // Trigger disconnect teardown (resets mLastCrankRevolutionsValid and deactivates sensors -> null per REQ-FIL-038.1 / ATT-8994)
        cscDevice.unregisterSensors()
        pwrDevice.unregisterSensors()
        assertNull(cscDevice.getCadenceSensor().value)
        assertNull(pwrDevice.getCadenceSensor().value)

        // Reconnect establishes session (reactivates sensors)
        cscDevice.registerSensors()
        pwrDevice.registerSensors()

        // After disconnect/reconnect, first packet MUST re-initialize baseline without emitting delta
        val reconnectPacket = byteArrayOf(0x02, 0x14, 0x00, 0xD0.toByte(), 0x07) // revs = 20, time = 2000
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(reconnectPacket))
        // Disconnect cleared cadence to null (REQ-FIL-038.1); reconnected baseline packet must NOT compute cadence against pre-disconnect state
        assertNull(cscDevice.getCadenceSensor().value)

        val pwReconnect = byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x14, 0x00, 0xD0.toByte(), 0x07)
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(pwReconnect))
        assertNull(pwrDevice.getCadenceSensor().value)

        // Subsequent post-reconnect packet computes cadence accurately against new baseline (revs = 22, time = 3024 -> 120 rpm)
        val p4 = byteArrayOf(0x02, 0x16, 0x00, 0xD0.toByte(), 0x0B) // revs = 22, time = 3024
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(p4))
        assertEquals(120.0, cscDevice.getCadenceSensor().value, 0.001)
    }

    private fun buildCscWheelAndCrankPacket(
        wheelRevs: Long,
        wheelTime: Int,
        crankRevs: Int,
        crankTime: Int
    ): ByteArray = byteArrayOf(
        0x03.toByte(),
        (wheelRevs and 0xFF).toByte(),
        ((wheelRevs ushr 8) and 0xFF).toByte(),
        ((wheelRevs ushr 16) and 0xFF).toByte(),
        ((wheelRevs ushr 24) and 0xFF).toByte(),
        (wheelTime and 0xFF).toByte(),
        ((wheelTime ushr 8) and 0xFF).toByte(),
        (crankRevs and 0xFF).toByte(),
        ((crankRevs ushr 8) and 0xFF).toByte(),
        (crankTime and 0xFF).toByte(),
        ((crankTime ushr 8) and 0xFF).toByte()
    )

    private fun buildCpsWheelAndCrankPacket(
        powerWatts: Int,
        wheelRevs: Long,
        wheelTime: Int,
        crankRevs: Int,
        crankTime: Int
    ): ByteArray = byteArrayOf(
        0x30.toByte(), 0x00.toByte(), // Flags: Wheel (0x10) + Crank (0x20)
        (powerWatts and 0xFF).toByte(),
        ((powerWatts ushr 8) and 0xFF).toByte(),
        (wheelRevs and 0xFF).toByte(),
        ((wheelRevs ushr 8) and 0xFF).toByte(),
        ((wheelRevs ushr 16) and 0xFF).toByte(),
        ((wheelRevs ushr 24) and 0xFF).toByte(),
        (wheelTime and 0xFF).toByte(),
        ((wheelTime ushr 8) and 0xFF).toByte(),
        (crankRevs and 0xFF).toByte(),
        ((crankRevs ushr 8) and 0xFF).toByte(),
        (crankTime and 0xFF).toByte(),
        ((crankTime ushr 8) and 0xFF).toByte()
    )

    /**
     * TST-SET-126.2: CSC BTLEBikeDevice UINT16 wheel & crank event-time rollover (65000 -> 500)
     * preserves the wrap sample (timeDiff = 1036) and notifies wheel revolutions.
     */
    @Test
    fun testBikeDevice_uint16WheelAndCrankEventTimeRollover_computesSpeedDistanceCadenceAndNotifiesWheel() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        val device = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 118L, "AA:BB:CC:DD:EE:18")

        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCscWheelAndCrankPacket(100L, 64000, 8, 64000))
        )
        assertNull(device.getSpeedSensor().value)
        assertNull(device.getCadenceSensor().value)

        // Second packet increments +1 rev (2.096 m) directly without dropping the first moving packet (REQ-SEN-042.1)
        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCscWheelAndCrankPacket(101L, 65000, 10, 65000))
        )

        // Third packet rolls over 65000 -> 500 (timeDiff = 1036 ticks, revDiff = 2)
        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCscWheelAndCrankPacket(103L, 500, 12, 500))
        )

        val expectedSpeed = 2.096 * 2 * 1024 / 1036.0
        val expectedCadence = (60.0 * 2 * 1024.0) / 1036.0
        assertEquals(expectedSpeed, device.getSpeedSensor().value, 0.001)
        assertEquals(1.0 / expectedSpeed, device.getPaceSensor().value, 0.001)
        assertEquals(2.096 * 3, device.getDistanceSensor().value, 0.001)
        assertEquals(expectedCadence, device.getCadenceSensor().value, 0.001)
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(118L, 2.0, 103.0, any()) }
    }

    /**
     * TST-SET-126.2: CPS BTLEBikePowerDevice UINT16 wheel (2048 Hz) & crank (1024 Hz) event-time rollover
     * preserves the wrap sample (timeDiff = 1036) and omits notifyWheelRevolutions.
     */
    @Test
    fun testBikePower_uint16WheelAndCrankEventTimeRollover_computes2048HzSpeedCadenceAndOmitsNotifyWheel() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        val device = TestBikePowerDevice(mockContext, mockSensorManager, 119L, "AA:BB:CC:DD:EE:19")

        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCpsWheelAndCrankPacket(220, 100L, 64000, 8, 64000))
        )
        assertEquals(220, device.getPowerSensor().value)
        assertNull(device.getSpeedSensor().value)
        assertNull(device.getCadenceSensor().value)

        // Second packet increments +1 rev (2.096 m) directly without dropping the first moving packet (REQ-SEN-042.1)
        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCpsWheelAndCrankPacket(222, 101L, 65000, 10, 65000))
        )

        // Third packet rolls over 65000 -> 500 (timeDiff = 1036 ticks, revDiff = 2)
        device.measurementCharacteristicUpdate(
            mockGatt,
            createMockCharacteristic(buildCpsWheelAndCrankPacket(225, 103L, 500, 12, 500))
        )

        val expectedSpeed = 2.096 * 2 * 2048 / 1036.0
        val expectedCadence = (60.0 * 2 * 1024.0) / 1036.0
        assertEquals(225, device.getPowerSensor().value)
        assertEquals(expectedSpeed, device.getSpeedSensor().value, 0.001)
        assertEquals(1.0 / expectedSpeed, device.getPaceSensor().value, 0.001)
        assertEquals(2.096 * 3, device.getDistanceSensor().value, 0.001)
        assertEquals(expectedCadence, device.getCadenceSensor().value, 0.001)
        verify(exactly = 0) { mockSensorManager.notifyWheelRevolutions(any(), any(), any()) }
        verify(exactly = 0) { mockSensorManager.notifyWheelRevolutions(any(), any(), any(), any()) }
    }

    /**
     * TST-SET-126.2: MAX_IDENTICAL = 4 identical timestamps zero speed (plus null pace) and cadence
     * on the 4th identical packet across both CSC and CPS drivers.
     */
    @Test
    fun testBikeDevice_and_BikePower_identicalEventTimeZeroesAfterFourPackets() {
        val cscDevice = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 120L, "AA:BB:CC:DD:EE:20")
        val pwrDevice = TestBikePowerDevice(mockContext, mockSensorManager, 121L, "AA:BB:CC:DD:EE:21")
        cscDevice.setClockMsForTesting { 10_000L }
        pwrDevice.setClockMsForTesting { 10_000L }

        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(10L, 1000, 10, 1000)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(12L, 2024, 12, 2024)))
        assertTrue(cscDevice.getSpeedSensor().value > 0.0)
        assertEquals(120.0, cscDevice.getCadenceSensor().value, 0.001)

        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 10L, 1000, 10, 1000)))
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 12L, 2024, 12, 2024)))
        assertTrue(pwrDevice.getSpeedSensor().value > 0.0)
        assertEquals(120.0, pwrDevice.getCadenceSensor().value, 0.001)

        repeat(3) {
            cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(12L, 2024, 12, 2024)))
            pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 12L, 2024, 12, 2024)))
            assertTrue(cscDevice.getSpeedSensor().value > 0.0)
            assertTrue(pwrDevice.getSpeedSensor().value > 0.0)
        }

        // 4th identical packet triggers coasting zero
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(12L, 2024, 12, 2024)))
        pwrDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 12L, 2024, 12, 2024)))

        assertEquals(0.0, cscDevice.getSpeedSensor().value, 0.001)
        assertNull(cscDevice.getPaceSensor().value)
        assertEquals(0.0, cscDevice.getCadenceSensor().value, 0.001)

        assertEquals(0.0, pwrDevice.getSpeedSensor().value, 0.001)
        assertNull(pwrDevice.getPaceSensor().value)
        assertEquals(0.0, pwrDevice.getCadenceSensor().value, 0.001)
    }

    /**
     * TST-SET-126.2: Single-sensor BTLEBikeSpeedDevice & BTLEBikeCadenceDevice safely ignore missing sensors
     * even when receiving combined 0x03 wheel+crank CSC notifications.
     */
    @Test
    fun testBikeSpeedOnly_and_BikeCadenceOnly_ignoreMissingSensorsWithoutCrash() {
        val speedOnly = TestBikeSpeedDevice(mockContext, mockSensorManager, 122L, "AA:BB:CC:DD:EE:22")
        val cadenceOnly = TestBikeCadenceDevice(mockContext, mockSensorManager, 123L, "AA:BB:CC:DD:EE:23")

        assertNull(speedOnly.getCadenceSensor())
        assertNull(cadenceOnly.getSpeedSensor())

        val packet1 = createMockCharacteristic(buildCscWheelAndCrankPacket(10L, 1000, 10, 1000))
        val packet2 = createMockCharacteristic(buildCscWheelAndCrankPacket(12L, 2024, 12, 2024))

        speedOnly.measurementCharacteristicUpdate(mockGatt, packet1)
        speedOnly.measurementCharacteristicUpdate(mockGatt, packet2)
        assertEquals(2.096 * 2, speedOnly.getSpeedSensor().value, 0.001)
        assertNull(speedOnly.getCadenceSensor())

        cadenceOnly.measurementCharacteristicUpdate(mockGatt, packet1)
        cadenceOnly.measurementCharacteristicUpdate(mockGatt, packet2)
        assertEquals(120.0, cadenceOnly.getCadenceSensor().value, 0.001)
        assertNull(cadenceOnly.getSpeedSensor())
    }

    private fun buildCscWheelOnlyPacket(wheelRevs: Long, wheelTime: Int): ByteArray = byteArrayOf(
        0x01.toByte(),
        (wheelRevs and 0xFF).toByte(),
        ((wheelRevs ushr 8) and 0xFF).toByte(),
        ((wheelRevs ushr 16) and 0xFF).toByte(),
        ((wheelRevs ushr 24) and 0xFF).toByte(),
        (wheelTime and 0xFF).toByte(),
        ((wheelTime ushr 8) and 0xFF).toByte()
    )

    private fun mockActiveTracking(
        tracking: Boolean = true,
        paused: Boolean = false,
        autoPaused: Boolean = false
    ) {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns tracking
        every { TrainingApplication.isPaused() } returns paused
        every { TrainingApplication.isAutoPaused() } returns autoPaused
    }

    @Tst("TST-SEN-042.1")
    @Test
    fun testAllThreeBleWheelDrivers_midWorkoutDisconnectReconnect_preservesDistanceAndLapWithoutNegativeIncrementWarning_tstSen042_1() {
        mockActiveTracking()
        val cal = 2.136

        val speedDevice = TestBikeSpeedDevice(mockContext, mockSensorManager, 201L, "AA:BB:CC:DD:FE:01").apply {
            setCalibrationFactorForTest(cal)
        }
        val scDevice = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 202L, "AA:BB:CC:DD:FE:02").apply {
            setCalibrationFactorForTest(cal)
        }
        val powerDevice = TestBikePowerDevice(mockContext, mockSensorManager, 203L, "AA:BB:CC:DD:FE:03").apply {
            setCalibrationFactorForTest(cal)
        }

        // Accumulate 444 revs (948.384 m) in plausible batches (37 * 12 revs = 444 revs at ~25.6 m/s)
        var timeCsc = 1000
        var timeCps = 1000
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, timeCsc)))
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(0L, timeCsc, 0, timeCsc)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0L, timeCps, 0, timeCsc)))

        for (step in 1..37) {
            val revs = step * 12L
            timeCsc = (timeCsc + 1024) and 0xFFFF
            timeCps = (timeCps + 2048) and 0xFFFF
            speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(revs, timeCsc)))
            scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(revs, timeCsc, step, timeCsc)))
            powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, revs, timeCps, step, timeCsc)))
        }
        assertEquals(948.384, speedDevice.getDistanceSensor().value, 1e-6)
        assertEquals(948.384, scDevice.getDistanceSensor().value, 1e-6)
        assertEquals(948.384, powerDevice.getDistanceSensor().value, 1e-6)

        // Mid-workout GATT disconnect (bakery stop) and reconnect
        speedDevice.unregisterSensors()
        scDevice.unregisterSensors()
        powerDevice.unregisterSensors()
        speedDevice.registerSensors()
        scDevice.registerSensors()
        powerDevice.registerSensors()

        // Reconnect packet #1: INITIAL_BASELINE at rev = 444
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(444L, 5000)))
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(444L, 5000, 37, 5000)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(180, 444L, 5000, 37, 5000)))

        // Reconnect packet #2: rev = 445 MUST accumulate +2.136 m immediately without negative-increment drop
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(445L, 6024)))
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(445L, 6024, 38, 6024)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(190, 445L, 7048, 38, 6024)))

        assertEquals(948.384 + cal, speedDevice.getDistanceSensor().value, 1e-6)
        assertEquals(948.384 + cal, scDevice.getDistanceSensor().value, 1e-6)
        assertEquals(948.384 + cal, powerDevice.getDistanceSensor().value, 1e-6)

        // Reconnect packets #3 and #4: rev = 446, 447
        for ((idx, rev) in listOf(446L, 447L).withIndex()) {
            val tCsc = 7048 + idx * 1024
            val tCps = 9096 + idx * 2048
            speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(rev, tCsc)))
            scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(rev, tCsc, 39 + idx, tCsc)))
            powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, rev, tCps, 39 + idx, tCsc)))
        }

        val expectedTotal = 948.384 + 3.0 * cal // 954.792 m
        assertEquals(expectedTotal, speedDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedTotal, speedDevice.getLapDistanceSensor().value, 1e-6)
        assertEquals(expectedTotal, scDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedTotal, scDevice.getLapDistanceSensor().value, 1e-6)
        assertEquals(expectedTotal, powerDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedTotal, powerDevice.getLapDistanceSensor().value, 1e-6)

        // Zero negative-increment warnings logged by MyAccumulatorSensor
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
        // CSC devices notify wheel revolutions on post-reconnect packets; CPS omits notifyWheelRevolutions
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(201L, 1.0, 445.0, any()) }
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(202L, 1.0, 445.0, any()) }
        verify(exactly = 0) { mockSensorManager.notifyWheelRevolutions(203L, any(), any(), any()) }
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testBleWheelDrivers_over64sCscAnd32sCpsDisconnect_reanchorsWithoutAliasedSpeedSpikeAndPreservesDistance_tstSen042_2() {
        mockActiveTracking()
        val cal = 2.136

        val cscDevice = TestBikeSpeedDevice(mockContext, mockSensorManager, 204L, "AA:BB:CC:DD:FE:04").apply {
            setCalibrationFactorForTest(cal)
        }
        val cpsDevice = TestBikePowerDevice(mockContext, mockSensorManager, 205L, "AA:BB:CC:DD:FE:05").apply {
            setCalibrationFactorForTest(cal)
        }

        // Pre-disconnect active state: 10 revs -> 21.36 m at event time 10_000
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, 8976)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(10L, 10000)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0L, 7952, 0, 8976)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 10L, 10000, 2, 10000)))
        assertEquals(10.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(10.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)

        // Multi-minute disconnect (> 64 s CSC / > 32 s CPS): wheelEventTime aliases to 10_001 (+1 tick mod 65536)
        cscDevice.unregisterSensors()
        cpsDevice.unregisterSensors()
        cscDevice.registerSensors()
        cpsDevice.registerSensors()

        // Reconnect packet #1: rev = 15, aliased time = 10_001 -> INITIAL_BASELINE (NO aliased speed spike!)
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(15L, 10001)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 15L, 10001, 5, 10001)))
        assertNull("CSC reconnect packet #1 across >64s rollover must NOT emit aliased speed", cscDevice.getSpeedSensor().value)
        assertNull("CPS reconnect packet #1 across >32s rollover must NOT emit aliased speed", cpsDevice.getSpeedSensor().value)

        // Reconnect packet #2: rev = 16, +1.0 s -> accurate 2.136 m/s and preserved total + 2.136 m
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(16L, 11025)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 16L, 12049, 6, 11025)))
        assertEquals(cal, cscDevice.getSpeedSensor().value, 1e-6)
        assertEquals(cal, cpsDevice.getSpeedSensor().value, 1e-6)
        assertEquals(11.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(11.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testBleWheelDrivers_batteryPullCounterResetToZero_acrossDisconnectAndMidConnection_noUint32SpikeAndRecovers_tstSen042_2() {
        mockActiveTracking()
        val cal = 2.136

        val cscDevice = TestBikeSpeedDevice(mockContext, mockSensorManager, 206L, "AA:BB:CC:DD:FE:06").apply {
            setCalibrationFactorForTest(cal)
        }
        val cpsDevice = TestBikePowerDevice(mockContext, mockSensorManager, 207L, "AA:BB:CC:DD:FE:07").apply {
            setCalibrationFactorForTest(cal)
        }

        // Seed 20 revs (42.72 m)
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, 1000)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(20L, 3048)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0L, 1000, 0, 1000)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 20L, 5096, 4, 3048)))
        assertEquals(20.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(20.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)

        // Case A: Mid-connection battery-pull reset 20 -> 0 WITHOUT disconnect -> IGNORED_OUT_OF_RANGE, zero spike
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, 4072)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0L, 7144, 5, 4072)))
        assertEquals(20.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(20.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)
        verify(exactly = 0) { mockSensorManager.notifyWheelRevolutions(206L, any(), 0.0, any()) }

        // Next valid moving packet (rev = 1) recovers seamlessly -> 21 * cal
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(1L, 5096)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 1L, 9192, 6, 5096)))
        assertEquals(21.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(21.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)

        // Case B: Battery-pull counter reset to 0 ACROSS disconnect/reconnect -> rev 0 baseline, rev 1 adds +cal
        cscDevice.unregisterSensors()
        cpsDevice.unregisterSensors()
        cscDevice.registerSensors()
        cpsDevice.registerSensors()
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, 1000)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(1L, 2024)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0L, 1000, 0, 1000)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 1L, 3048, 1, 2024)))

        assertEquals(22.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(22.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
    }

    @Tst("TST-SEN-042.2")
    @Test
    fun testBleWheelDrivers_uint32RevolutionWrapAcrossReconnect_preservesExactDistance_tstSen042_2() {
        mockActiveTracking()
        val cal = 2.136

        val cscDevice = TestBikeSpeedDevice(mockContext, mockSensorManager, 208L, "AA:BB:CC:DD:FE:08").apply {
            setCalibrationFactorForTest(cal)
        }
        val cpsDevice = TestBikePowerDevice(mockContext, mockSensorManager, 209L, "AA:BB:CC:DD:FE:09").apply {
            setCalibrationFactorForTest(cal)
        }

        // Accumulate 5 revs before disconnect, then reconnect near UINT32 max (0xFFFFFFFE) and wrap to 2 (+4 revs)
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(10L, 1000)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(15L, 2024)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 10L, 1000, 0, 1000)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 15L, 3048, 2, 2024)))

        cscDevice.unregisterSensors()
        cpsDevice.unregisterSensors()
        cscDevice.registerSensors()
        cpsDevice.registerSensors()

        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0xFFFFFFFEL, 5000)))
        cscDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(2L, 6024)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 0xFFFFFFFEL, 5000, 2, 5000)))
        cpsDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 2L, 7048, 4, 6024)))

        assertEquals(9.0 * cal, cscDevice.getDistanceSensor().value, 1e-6)
        assertEquals(9.0 * cal, cpsDevice.getDistanceSensor().value, 1e-6)
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(208L, 4.0, 2.0, any()) }
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
    }

    @Tst("TST-SEN-042.3")
    @Test
    fun testBleWheelDrivers_pausedNotTrackingAndAutoPausedGating_onlyAccumulatesActivePostReconnectPackets_tstSen042_3() {
        val cal = 2.136
        // 1. Pre-disconnect revolutions occur while PAUSED -> must accumulate 0.0 m
        mockActiveTracking(tracking = true, paused = true, autoPaused = false)

        val device = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 210L, "AA:BB:CC:DD:FE:10").apply {
            setCalibrationFactorForTest(cal)
        }
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(0L, 1000, 0, 1000)))
        var t = 1000
        for (step in 1..37) {
            t = (t + 1024) and 0xFFFF
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(step * 12L, t, step, t)))
        }
        assertEquals(0.0, device.getDistanceSensor().value, 1e-6)
        assertEquals(0.0, device.getLapDistanceSensor().value, 1e-6)

        // Disconnect/reconnect and resume active tracking
        device.unregisterSensors()
        device.registerSensors()
        every { TrainingApplication.isPaused() } returns false

        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(444L, 5000, 37, 5000)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(445L, 6024, 38, 6024)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(446L, 7048, 39, 7048)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(447L, 8072, 40, 8072)))

        assertEquals(3.0 * cal, device.getDistanceSensor().value, 1e-6) // 6.408 m
        assertEquals(3.0 * cal, device.getLapDistanceSensor().value, 1e-6)

        // 2. Auto-paused blocks increment; not-tracking blocks increment; resuming adds next delta cleanly
        every { TrainingApplication.isAutoPaused() } returns true
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(448L, 9096, 41, 9096)))
        assertEquals(3.0 * cal, device.getDistanceSensor().value, 1e-6)

        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.isTracking() } returns false
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(449L, 10120, 42, 10120)))
        assertEquals(3.0 * cal, device.getDistanceSensor().value, 1e-6)

        every { TrainingApplication.isTracking() } returns true
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(450L, 11144, 43, 11144)))
        assertEquals(4.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(4.0 * cal, device.getLapDistanceSensor().value, 1e-6)
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
    }

    @Tst("TST-SEN-042.3")
    @Test
    fun testBleWheelDrivers_newLapBeforeAndAfterDisconnect_resetsLapIndependentlyWithoutDroppingFirstPacket_tstSen042_3() {
        mockActiveTracking()
        val cal = 2.136

        val device = TestBikeSpeedDevice(mockContext, mockSensorManager, 211L, "AA:BB:CC:DD:FE:11").apply {
            setCalibrationFactorForTest(cal)
        }
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(0L, 1000)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(10L, 2024)))
        assertEquals(10.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(10.0 * cal, device.getLapDistanceSensor().value, 1e-6)

        // Lap reset before disconnect -> first post-lap packet MUST NOT be dropped
        device.newLap()
        assertEquals(10.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(0.0, device.getLapDistanceSensor().value, 1e-6)

        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(11L, 3048)))
        assertEquals(11.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(1.0 * cal, device.getLapDistanceSensor().value, 1e-6)

        // Disconnect/reconnect preserves both independent totals
        device.unregisterSensors()
        device.registerSensors()
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(11L, 5000)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(12L, 6024)))
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(13L, 7048)))
        assertEquals(13.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(3.0 * cal, device.getLapDistanceSensor().value, 1e-6)

        // Lap reset after reconnect -> first moving packet accumulates immediately
        device.newLap()
        assertEquals(0.0, device.getLapDistanceSensor().value, 1e-6)
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(15L, 8072)))
        assertEquals(15.0 * cal, device.getDistanceSensor().value, 1e-6)
        assertEquals(2.0 * cal, device.getLapDistanceSensor().value, 1e-6)
        verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }
    }

    @Tst("TST-SEN-048.3")
    @Test
    fun testBleCscWheelDecay_brakingNotificationsAndStalledTimeout_decaysToZeroWithoutDistanceDrift_tstSen048_3() {
        mockActiveTracking()
        val cal = 2.136
        var nowMs = 10_000L

        val scDevice = TestBikeSpeedAndCadenceDevice(mockContext, mockSensorManager, 301L, "AA:BB:CC:DD:FE:31").apply {
            setCalibrationFactorForTest(cal)
            setClockMsForTesting { nowMs }
        }
        val speedDevice = TestBikeSpeedDevice(mockContext, mockSensorManager, 302L, "AA:BB:CC:DD:FE:32").apply {
            setCalibrationFactorForTest(cal)
            setClockMsForTesting { nowMs }
        }
        val powerDevice = TestBikePowerDevice(mockContext, mockSensorManager, 303L, "AA:BB:CC:DD:FE:33").apply {
            setCalibrationFactorForTest(cal)
            setClockMsForTesting { nowMs }
        }

        // 1. Baseline + moving at ~3.80 m/s (+2 revs in 1151 CSC ticks / 2302 CPS ticks)
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(100L, 1000, 50, 1000)))
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(100L, 1000)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 100L, 1000, 50, 1000)))

        nowMs += 1_124L
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(102L, 2151, 52, 2024)))
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(102L, 2151)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 102L, 3302, 52, 2024)))

        val expectedDist = 2.0 * cal
        assertEquals(3.80, scDevice.getSpeedSensor().value, 0.02)
        assertEquals(3.80, speedDevice.getSpeedSensor().value, 0.02)
        assertEquals(3.80, powerDevice.getSpeedSensor().value, 0.02)
        assertEquals(120.0, scDevice.getCadenceSensor().value, 0.01)
        assertEquals(expectedDist, scDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, speedDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, powerDevice.getDistanceSensor().value, 1e-6)
        assertNotNull("Moving CSC speed device must arm stalled-notification decay timer", speedDevice.wheelDecayRunnableForTesting)

        // 2. Path A: Arriving deltaRevs == 0 notifications on scDevice & powerDevice while crank keeps spinning on scDevice
        nowMs += 1_000L
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(102L, 2151, 54, 3048)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(0, 102L, 3302, 54, 3048)))
        assertTrue("CSC speed at 1.0 s (${scDevice.getSpeedSensor().value}) must be <= 2.1 m/s", scDevice.getSpeedSensor().value <= 2.1)
        assertTrue("CPS speed at 1.0 s (${powerDevice.getSpeedSensor().value}) must be <= 2.1 m/s", powerDevice.getSpeedSensor().value <= 2.1)
        assertEquals("Crank cadence must stay unaffected during wheel decay", 120.0, scDevice.getCadenceSensor().value, 0.01)

        // Path B: Stalled notifications (ZERO incoming packets) on speedDevice -> NO_UPDATE inside 1.60 s grace (+1.0 s & +1.40 s),
        // then smooth cliff-free DECAYED past cadence grace (+1.75 s & +2.0 s) and 0.0 m/s at +2.5 s
        val movingSpeed = speedDevice.getSpeedSensor().value
        speedDevice.wheelDecayRunnableForTesting!!.run()
        assertEquals("Stalled CSC timer at +1.0 s must preserve moving speed inside 1.60 s cadence grace", movingSpeed, speedDevice.getSpeedSensor().value, 1e-6)
        assertNotNull("Stalled CSC timer must stay armed inside cadence grace", speedDevice.wheelDecayRunnableForTesting)

        nowMs += 400L // +1.40 s elapsed (still inside 1.60 s cadence grace)
        speedDevice.wheelDecayRunnableForTesting!!.run()
        assertEquals("Stalled CSC timer at +1.40 s must stay NO_UPDATE inside 1.60 s cadence grace", movingSpeed, speedDevice.getSpeedSensor().value, 1e-6)

        nowMs += 350L // +1.75 s elapsed (past ~1.65 s EWMA cadence grace)
        speedDevice.wheelDecayRunnableForTesting!!.run()
        val stalledAt1_75s = speedDevice.getSpeedSensor().value
        assertTrue("Stalled CSC timer at +1.75 s ($stalledAt1_75s) must taper smoothly below $movingSpeed m/s without C/dt cliff", stalledAt1_75s in 3.50..movingSpeed && stalledAt1_75s < movingSpeed)
        assertNotNull("Stalled CSC timer must re-arm while decayed speed > 0", speedDevice.wheelDecayRunnableForTesting)

        // +2.0 s elapsed since last moving packet
        nowMs += 250L
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(102L, 2151, 56, 4072)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(0, 102L, 3302, 56, 4072)))
        speedDevice.wheelDecayRunnableForTesting!!.run()
        assertTrue("CSC speed at 2.0 s must be <= 1.1 m/s", scDevice.getSpeedSensor().value <= 1.1)
        assertTrue("CPS speed at 2.0 s must be <= 1.1 m/s", powerDevice.getSpeedSensor().value <= 1.1)
        assertTrue("Stalled CSC timer at 2.0 s (${speedDevice.getSpeedSensor().value}) must taper monotonically below 1.75 s", speedDevice.getSpeedSensor().value < stalledAt1_75s && speedDevice.getSpeedSensor().value >= 0.5)

        // +2.5 s elapsed since last moving packet -> snaps to 0.0 m/s and nulls pace
        nowMs += 500L
        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(102L, 2151, 56, 4072)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(0, 102L, 3302, 56, 4072)))
        speedDevice.wheelDecayRunnableForTesting!!.run()
        assertEquals(0.0, scDevice.getSpeedSensor().value, 0.0)
        assertNull(scDevice.getPaceSensor().value)
        assertEquals(0.0, powerDevice.getSpeedSensor().value, 0.0)
        assertNull(powerDevice.getPaceSensor().value)
        assertEquals(0.0, speedDevice.getSpeedSensor().value, 0.0)
        assertNull(speedDevice.getPaceSensor().value)
        assertNull("Stalled timer must disarm cleanly after reaching 0.0 m/s", speedDevice.wheelDecayRunnableForTesting)
        assertNull("Decay timer on scDevice must disarm cleanly after reaching 0.0 m/s", scDevice.wheelDecayRunnableForTesting)

        // Cumulative & lap distances and notifyWheelRevolutions strictly unchanged across decay/zero
        assertEquals(expectedDist, scDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, scDevice.getLapDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, speedDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, speedDevice.getLapDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, powerDevice.getDistanceSensor().value, 1e-6)
        assertEquals(expectedDist, powerDevice.getLapDistanceSensor().value, 1e-6)
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(301L, any(), any(), any()) }
        verify(exactly = 1) { mockSensorManager.notifyWheelRevolutions(302L, any(), any(), any()) }

        // 3. Teardown safety: unregisterSensors, pauseGattOperations, and shutDown cancel active decay timers
        nowMs += 1_000L
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(104L, 3302)))
        assertNotNull(speedDevice.wheelDecayRunnableForTesting)
        speedDevice.unregisterSensors()
        assertNull("unregisterSensors must cancel wheel decay timer", speedDevice.wheelDecayRunnableForTesting)

        speedDevice.registerSensors()
        nowMs += 1_000L
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(104L, 3302)))
        nowMs += 1_000L
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(106L, 4453)))
        assertNotNull(speedDevice.wheelDecayRunnableForTesting)
        speedDevice.pauseGattOperations()
        assertNull("pauseGattOperations must cancel wheel decay timer", speedDevice.wheelDecayRunnableForTesting)

        scDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelAndCrankPacket(104L, 3302, 58, 5096)))
        assertNotNull(scDevice.wheelDecayRunnableForTesting)
        scDevice.shutDown()
        assertNull("shutDown must cancel wheel decay timer", scDevice.wheelDecayRunnableForTesting)
    }

    // REQ-SEN-040.2, REQ-SEN-042.4 / TST-SEN-040.2: Hardware wheelEventTime propagation via MySensorManager try/finally & shutDown clear
    @Tst("TST-SEN-040.2")
    @Test
    fun testBtleBikeAndPowerDevice_propagatesHardwareEventTimeWithTryFinallyCleanup_tstSen040_2() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        val realSensorManager = spyk(MySensorManager(mockContext))
        val observedEventTimes = mutableListOf<Triple<Long, Double, Long>>()
        var throwOnDistance = false
        val listener = object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(
                sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long, eventTimestampMonoMs: Long
            ) {
                observedEventTimes.add(Triple(sensorId, accumulatedDistanceMeters, eventTimestampMonoMs))
                if (throwOnDistance) throw IllegalStateException("Simulated downstream error")
            }
        }
        realSensorManager.addWheelMeasurementListener(listener)

        val speedDevice = TestBikeSpeedDevice(mockContext, realSensorManager, 401L, "AA:BB:CC:DD:EE:41")
        val powerDevice = TestBikePowerDevice(mockContext, realSensorManager, 402L, "AA:BB:CC:DD:EE:42")
        speedDevice.setCalibrationFactorForTest(2.136)
        powerDevice.setCalibrationFactorForTest(2.136)
        realSensorManager.registerSensor(speedDevice.getDistanceSensor())
        realSensorManager.registerSensor(powerDevice.getDistanceSensor())

        var nowMs = 20_000L
        speedDevice.setClockMsForTesting { nowMs }
        powerDevice.setClockMsForTesting { nowMs }

        // 1. Baseline packets at t=20_000 ms
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(10L, 1000)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 10L, 2000, 10, 1000)))

        // 2. Prompt +1.0 s packets at t=21_000 ms
        nowMs = 21_000L
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(13L, 2024)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 13L, 4048, 11, 2024)))

        // 3. Delayed +1.0 s hw packets arriving 2.2 s late at t=24_200 ms -> eventTimestampMonoMs must align near 22_000 ms!
        nowMs = 24_200L
        speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(16L, 3048)))
        powerDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(200, 16L, 6096, 12, 3048)))

        val speedEvents = observedEventTimes.filter { it.first == 401L }
        val powerEvents = observedEventTimes.filter { it.first == 402L }
        assertTrue("Expected >= 2 CSC distance events, got $speedEvents", speedEvents.size >= 2)
        assertTrue("Expected >= 2 CPS distance events, got $powerEvents", powerEvents.size >= 2)
        assertTrue("CSC delayed packet must propagate hardware event time ~22_000 ms, got ${speedEvents.last()}", speedEvents.last().third in 21_999L..22_005L)
        assertTrue("CPS delayed packet must propagate hardware event time ~22_000 ms, got ${powerEvents.last()}", powerEvents.last().third in 21_999L..22_005L)

        // REQ-SEN-042.4: BTLEBikePowerDevice must still NEVER invoke notifyWheelRevolutions
        verify(exactly = 0) { realSensorManager.notifyWheelRevolutions(402L, any<Double>(), any<Double>(), any<Long>()) }
        verify(atLeast = 2) { realSensorManager.notifyWheelRevolutions(401L, any<Double>(), any<Double>(), any<Long>()) }

        // 4. try/finally cleanup: after applyWheelSample returns (even if listener throws), direct increment sees -1L (no leak)
        throwOnDistance = true
        nowMs = 25_200L
        runCatching {
            speedDevice.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(19L, 4072)))
        }
        throwOnDistance = false
        speedDevice.getDistanceSensor().increment(1.0)
        assertEquals(
            "Direct non-BLE distance increment after applyWheelSample must see -1L (no leaked pending event time)",
            -1L,
            observedEventTimes.last().third
        )

        // 5. MySensorManager.shutDown() clears any manually set pending event timestamp
        realSensorManager.setPendingWheelEventTimestampMonoMs(401L, 99_999L)
        realSensorManager.shutDown()
        val reattached = mutableListOf<Long>()
        realSensorManager.addWheelMeasurementListener(object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long, eventTimestampMonoMs: Long) {
                reattached.add(eventTimestampMonoMs)
            }
        })
        realSensorManager.registerSensor(speedDevice.getDistanceSensor())
        speedDevice.getDistanceSensor().increment(1.0)
        assertTrue("shutDown() must clear pending event-time map, got $reattached", reattached.isNotEmpty() && reattached.all { it == -1L })
    }

    @Tst("TST-SEN-048.5")
    @Test
    fun testBleCscAndCps_decayedUpdatesIsolatedFromWheelMeasurementListenerWhileComputedAndZeroForward_tstSen048_5() {
        val realSensorManager = spyk(MySensorManager(mockContext))
        val observedSpeeds = mutableListOf<Triple<Long, Double, Double>>()
        val listener = object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) = Unit
            override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
                observedSpeeds.add(Triple(sensorId, speedMps, variance))
            }
        }
        realSensorManager.addWheelMeasurementListener(listener)

        val cscArriving = TestBikeSpeedDevice(mockContext, realSensorManager, 501L, "AA:BB:CC:DD:EE:51")
        val cpsArriving = TestBikePowerDevice(mockContext, realSensorManager, 502L, "AA:BB:CC:DD:EE:52")
        val cscStalled = TestBikeSpeedDevice(mockContext, realSensorManager, 503L, "AA:BB:CC:DD:EE:53")
        val cal = 2.136
        cscArriving.setCalibrationFactorForTest(cal)
        cpsArriving.setCalibrationFactorForTest(cal)
        cscStalled.setCalibrationFactorForTest(cal)
        realSensorManager.registerSensor(cscArriving.getSpeedSensor())
        realSensorManager.registerSensor(cpsArriving.getSpeedSensor())
        realSensorManager.registerSensor(cscStalled.getSpeedSensor())

        var nowMs = 30_000L
        cscArriving.setClockMsForTesting { nowMs }
        cpsArriving.setClockMsForTesting { nowMs }
        cscStalled.setClockMsForTesting { nowMs }

        // 1. Baseline + genuine COMPUTED ~5.7 m/s (+3 revs in 1151 CSC / 2302 CPS ticks = 1.124 s)
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(100L, 1000)))
        cpsArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(220, 100L, 1000, 10, 1000)))
        cscStalled.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(100L, 1000)))

        nowMs += 1_124L
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(103L, 2151)))
        cpsArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(220, 103L, 3302, 12, 2024)))
        cscStalled.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(103L, 2151)))
        assertEquals("All 3 genuine COMPUTED updates must forward to WheelMeasurementListener", 3, observedSpeeds.size)
        assertTrue(observedSpeeds.all { it.second in 5.6..5.8 && it.third == 0.05 })

        // 2. Synthetic DECAYED updates (arriving deltaRevs == 0 on CSC+CPS @ +1.0 s, stalled timer @ +1.4 s)
        observedSpeeds.clear()
        nowMs += 1_000L
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(103L, 2151)))
        cpsArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(0, 103L, 3302, 12, 2024)))
        assertTrue("Cockpit CSC speed must decay smoothly", cscArriving.getSpeedSensor().value in 0.5..2.2)
        assertTrue("Cockpit CPS speed must decay smoothly", cpsArriving.getSpeedSensor().value in 0.5..2.2)
        assertTrue("Arriving DECAYED ticks MUST NOT forward to WheelMeasurementListener (got $observedSpeeds)", observedSpeeds.isEmpty())

        nowMs += 750L // +1.75 s past ~1.65 s EWMA cadence grace
        cscStalled.wheelDecayRunnableForTesting!!.run()
        assertTrue("Stalled CSC cockpit speed must taper smoothly at +1.75 s", cscStalled.getSpeedSensor().value in 5.0..5.7)
        assertTrue("Stalled timer DECAYED ticks MUST NOT forward to WheelMeasurementListener (got $observedSpeeds)", observedSpeeds.isEmpty())

        // 3. Explicit standstill IDENTICAL_TICK_ZEROED (0.0 m/s @ +2.5 s) MUST still forward to WheelMeasurementListener
        nowMs += 750L
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(103L, 2151)))
        cpsArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCpsWheelAndCrankPacket(0, 103L, 3302, 12, 2024)))
        cscStalled.wheelDecayRunnableForTesting!!.run()
        assertEquals("All 3 standstill 0.0 m/s zeros must forward to WheelMeasurementListener", 3, observedSpeeds.size)
        assertTrue(observedSpeeds.all { it.second == 0.0 && it.third == 0.05 })
        verify(exactly = 0) { realSensorManager.notifyWheelRevolutions(502L, any<Double>(), any<Double>(), any<Long>()) }

        // 4. try/finally exception safety: throwing listener during DECAYED never leaks ThreadLocal suppression
        observedSpeeds.clear()
        nowMs += 1_000L
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(106L, 3302)))
        assertEquals(1, observedSpeeds.size)
        observedSpeeds.clear()
        var shouldThrow = false
        val throwingListener = com.atrainingtracker.banalservice.sensor.MySensor.SensorListener<Double> {
            if (shouldThrow) throw IllegalStateException("Simulated cockpit listener failure")
        }
        cscArriving.getSpeedSensor().addSensorListener(throwingListener)
        shouldThrow = true
        nowMs += 1_000L
        runCatching {
            cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(106L, 3302)))
        }
        cscArriving.getSpeedSensor().removeSensorListener(throwingListener)
        nowMs += 1_000L
        cscArriving.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(buildCscWheelOnlyPacket(109L, 4453)))
        assertEquals("Subsequent real COMPUTED sample after exception must NOT be suppressed", 1, observedSpeeds.size)
        assertTrue(observedSpeeds.single().second in 5.6..5.8)

        // 5. MySensorManager.shutDown() clears synthetic decay ThreadLocal cleanly
        realSensorManager.beginSyntheticWheelDecay(501L)
        realSensorManager.shutDown()
        val postShutdown = mutableListOf<Double>()
        realSensorManager.addWheelMeasurementListener(object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) = Unit
            override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
                postShutdown.add(speedMps)
            }
        })
        realSensorManager.registerSensor(cscArriving.getSpeedSensor())
        cscArriving.getSpeedSensor().newValue(6.2)
        assertTrue("shutDown() must clear synthetic decay ThreadLocal", postShutdown.any { kotlin.math.abs(it - 6.2) < 1e-6 })
    }

    /**
     * TST-CON-085.1: End-to-end signal-driven BLE 0x2A63 auto-detection without name/manufacturer
     * lookups, async DB flag persistence via injected Executor, coasting neutral sentinel, and
     * out-of-spec > 200 rejection.
     */
    @Test
    @Tst("TST-CON-085.1")
    fun testBikePower_signalDrivenAutoDetectionCoastingBoundsAndDiagnostics_tstCon085_1() {
        val db = DevicesDatabaseManager.getInstance(mockContext)
        val initialFlags = BikePowerSensorsHelper.addOffsetCompensationFlag(
            BikePowerSensorsHelper.addPowerBalanceFlag(0)
        )
        var storedFlags = initialFlags
        every { db.getBikePowerSensorFlags(601L) } answers { storedFlags }
        every { db.putBikePowerSensorFlags(601L, any()) } answers { storedFlags = secondArg<Int>() }

        val device = TestBikePowerDevice(mockContext, mockSensorManager, 601L, "AA:BB:CC:DD:EE:61")
        device.setBalanceDbExecutorForTesting(java.util.concurrent.Executor { it.run() })

        // 1. 14 active packets (raw=48, Left ref 0x0003) remain 0.5% (76.0%); 15th latches 1% (52.0%)
        val activeBytes = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0xD2.toByte(), 0x00.toByte(), 48.toByte())
        repeat(14) {
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(activeBytes))
        }
        assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, device.getBalanceScaleModeForTesting())
        assertEquals(76.0, device.getPowerBalanceSensor().value, 0.001)

        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(activeBytes))
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, device.getBalanceScaleModeForTesting())
        assertEquals(210, device.getPowerSensor().value)
        assertEquals(52.0, device.getPowerBalanceSensor().value, 0.001)
        assertEquals(
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT,
            BikePowerSensorsHelper.getPowerBalanceScaleMode(storedFlags)
        )
        assertTrue(
            "Async DB persistence must preserve ATT-6077 bits 0..15",
            BikePowerSensorsHelper.isOffsetCompensationSupported(storedFlags)
        )

        // Zero DB name/manufacturer lookups performed for signal-driven detection
        verify(exactly = 0) { db.getDeviceName(601L) }
        verify(exactly = 0) { db.getManufacturerName(601L) }

        // 2. Coasting sentinel: Left ref (0x0003), 0 W, raw=100 -> 50.0% neutral (NOT 0.0%)
        val coastBytes = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 100.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(coastBytes))
        assertEquals(0, device.getPowerSensor().value)
        assertEquals(50.0, device.getPowerBalanceSensor().value, 0.001)

        // 3. Invalid raw > 200 (0xFF = 255) ignored without overwriting last valid 50.0%
        val invalidBytes = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0xC8.toByte(), 0x00.toByte(), 0xFF.toByte())
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(invalidBytes))
        assertEquals(50.0, device.getPowerBalanceSensor().value, 0.001)

        device.shutDown()
    }

    /**
     * TST-CON-085.2: Async persistence generation fence against concurrent user Save/shutDown,
     * cumulative >= 3-packet self-healing back to STANDARD_HALF_PERCENT with cache listener
     * notification, and DEVICE_ID-filtered live broadcast updates.
     */
    @Test
    @Tst("TST-CON-085.2")
    fun testBikePower_asyncAutoPersistGenerationFenceSelfHealAndLiveBroadcast_tstCon085_2() {
        val db = DevicesDatabaseManager.getInstance(mockContext)
        val initialFlags = BikePowerSensorsHelper.addPowerBalanceFlag(0)
        var storedFlags = initialFlags
        every { db.getBikePowerSensorFlags(603L) } answers { storedFlags }
        every { db.putBikePowerSensorFlags(603L, any()) } answers { storedFlags = secondArg<Int>() }

        val capturedReceivers = mutableListOf<android.content.BroadcastReceiver>()
        val capturedFlags = mutableListOf<Int>()
        every {
            ContextCompat.registerReceiver(any(), capture(capturedReceivers), any(), capture(capturedFlags))
        } returns null

        val queuedDbTasks = mutableListOf<Runnable>()
        val device = TestBikePowerDevice(mockContext, mockSensorManager, 603L, "AA:BB:CC:DD:EE:63")
        device.setBalanceDbExecutorForTesting(java.util.concurrent.Executor { queuedDbTasks.add(it) })
        assertTrue("Balance scale receiver must be registered once in constructor", capturedReceivers.isNotEmpty())
        assertEquals(ContextCompat.RECEIVER_NOT_EXPORTED, capturedFlags.last())
        val scaleReceiver = capturedReceivers.last()

        // 1. Trigger 15-packet auto-detection, queuing async DB write
        val raw48 = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0xDC.toByte(), 0x00.toByte(), 48.toByte())
        repeat(15) {
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(raw48))
        }
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, device.getBalanceScaleModeForTesting())
        assertEquals(1, queuedDbTasks.size)

        // 2. Foreign DEVICE_ID broadcast ignored
        val foreignIntent = mockk<Intent>(relaxed = true)
        every { foreignIntent.getLongExtra(com.atrainingtracker.banalservice.BANALService.DEVICE_ID, -1L) } returns 999L
        every {
            foreignIntent.getIntExtra(
                BikePowerSensorsHelper.EXTRA_POWER_BALANCE_SCALE_MODE,
                any()
            )
        } returns BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT.storageCode
        scaleReceiver.onReceive(mockContext, foreignIntent)
        assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, device.getBalanceScaleModeForTesting())

        // 3. Matching DEVICE_ID user opt-out arrives BEFORE queued auto-detect DB task executes -> stale task aborts!
        val optOutIntent = mockk<Intent>(relaxed = true)
        every { optOutIntent.getLongExtra(com.atrainingtracker.banalservice.BANALService.DEVICE_ID, -1L) } returns 603L
        every {
            optOutIntent.getIntExtra(
                BikePowerSensorsHelper.EXTRA_POWER_BALANCE_SCALE_MODE,
                any()
            )
        } returns BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT.storageCode
        scaleReceiver.onReceive(mockContext, optOutIntent)
        assertEquals(BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT, device.getBalanceScaleModeForTesting())

        // Drain stale queued task -> generation fence MUST prevent overwriting storedFlags
        queuedDbTasks.removeAt(0).run()
        assertEquals(
            "Stale auto-detect DB write must abort after user opt-out broadcast",
            BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT,
            BikePowerSensorsHelper.getPowerBalanceScaleMode(storedFlags)
        )
        device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(raw48))
        assertEquals(76.0, device.getPowerBalanceSensor().value, 0.001)

        // 4. Self-heal from AUTO_CORRECTED_ONE_PERCENT after 3 cumulative active raw > 100 packets
        val persistedEvents = mutableListOf<Pair<Long, Int>>()
        BikePowerSensorsHelper.setPowerBalanceScalePersistedListener { id, flags ->
            persistedEvents.add(id to flags)
        }
        try {
            storedFlags = BikePowerSensorsHelper.withPowerBalanceScaleMode(
                initialFlags,
                BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
            )
            device.setBalanceScaleModeForTesting(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT)
            device.setBalanceDbExecutorForTesting(java.util.concurrent.Executor { it.run() })

            val highRaw = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0xDC.toByte(), 0x00.toByte(), 104.toByte())
            val normal98 = byteArrayOf(0x03.toByte(), 0x00.toByte(), 0xDC.toByte(), 0x00.toByte(), 98.toByte())
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(highRaw))
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(normal98))
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(highRaw))
            assertEquals(BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT, device.getBalanceScaleModeForTesting())

            // 3rd active high packet self-heals to STANDARD_HALF_PERCENT in memory, DB, and listener
            device.measurementCharacteristicUpdate(mockGatt, createMockCharacteristic(highRaw))
            assertEquals(BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT, device.getBalanceScaleModeForTesting())
            assertTrue(device.hasObservedHalfPercentBalanceEvidenceForTesting())
            assertEquals(48.0, device.getPowerBalanceSensor().value, 0.001)
            assertEquals(
                BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT,
                BikePowerSensorsHelper.getPowerBalanceScaleMode(storedFlags)
            )
            assertEquals(1, persistedEvents.size)
            assertEquals(603L, persistedEvents[0].first)
            assertEquals(
                BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT,
                BikePowerSensorsHelper.getPowerBalanceScaleMode(persistedEvents[0].second)
            )
        } finally {
            BikePowerSensorsHelper.setPowerBalanceScalePersistedListener(null)
        }

        // 5. shutDown unregisters cleanly and cancels executor without throwing
        device.shutDown()
    }
}

