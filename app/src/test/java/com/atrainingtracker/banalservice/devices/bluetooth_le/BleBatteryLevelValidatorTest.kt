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

import android.bluetooth.BluetoothGatt
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [BleBatteryLevelValidator] and [BleBatteryDiagnosticLatch]
 * (`REQ-CON-085.2`, `TST-CON-086.2`, `ATT-10991`).
 */
class BleBatteryLevelValidatorTest {

    @Test
    @Tst("TST-CON-086.2")
    fun parseBatteryLevel_validatesLengthUnsignedByteAnd0To100Bounds_tstCon086_2() {
        assertNull(BleBatteryLevelValidator.parseBatteryLevel(null))
        assertNull(BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf()))
        assertNull(BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(101.toByte())))
        assertNull(BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(0x80.toByte()))) // 128 unsigned
        assertNull(BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(0xFF.toByte()))) // 255 unsigned

        assertEquals(0, BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(0x00)))
        assertEquals(1, BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(0x01)))
        assertEquals(86, BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(86)))
        assertEquals(100, BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(100)))
        // Trailing bytes beyond octet 0 do not break Bluetooth SIG uint8 parsing
        assertEquals(69, BleBatteryLevelValidator.parseBatteryLevel(byteArrayOf(69, 0xFF.toByte())))

        assertFalse(BleBatteryLevelValidator.isValidBatteryPercentage(-1))
        assertFalse(BleBatteryLevelValidator.isValidBatteryPercentage(101))
        assertFalse(BleBatteryLevelValidator.isValidBatteryPercentage(255))
        assertTrue(BleBatteryLevelValidator.isValidBatteryPercentage(0))
        assertTrue(BleBatteryLevelValidator.isValidBatteryPercentage(100))

        assertEquals(-1, BleBatteryLevelValidator.normalizeBatteryPercentage(-5))
        assertEquals(-1, BleBatteryLevelValidator.normalizeBatteryPercentage(-1))
        assertEquals(0, BleBatteryLevelValidator.normalizeBatteryPercentage(0))
        assertEquals(50, BleBatteryLevelValidator.normalizeBatteryPercentage(50))
        assertEquals(100, BleBatteryLevelValidator.normalizeBatteryPercentage(100))
        assertEquals(-1, BleBatteryLevelValidator.normalizeBatteryPercentage(101))
        assertEquals(-1, BleBatteryLevelValidator.normalizeBatteryPercentage(255))

        assertEquals("null", BleBatteryLevelValidator.formatPayloadHex(null))
        assertEquals("<empty>", BleBatteryLevelValidator.formatPayloadHex(byteArrayOf()))
        assertEquals("00", BleBatteryLevelValidator.formatPayloadHex(byteArrayOf(0x00)))
        assertEquals("FF 01", BleBatteryLevelValidator.formatPayloadHex(byteArrayOf(0xFF.toByte(), 0x01)))
    }

    @Test
    @Tst("TST-CON-086.2")
    fun diagnosticLatch_emitsAtMostOneWarningPerCategoryAndRearmsOnReset_tstCon086_2() {
        val captured = mutableListOf<Pair<String, String>>()
        val latch = BleBatteryDiagnosticLatch { tag, msg -> captured.add(tag to msg) }
        val addr = "C1:22:33:44:55:66"

        // Non-0x2A19 UUIDs never emit battery warnings
        latch.onReadRejected("MyBTLEDevice", addr, BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME, BluetoothGatt.GATT_FAILURE, false)
        latch.onNotifyNullPayload("MyBTLEDevice", addr, BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME)
        assertTrue(captured.isEmpty())

        // Repeated 0x2A19 read failures emit strictly one warning
        repeat(3) {
            latch.onReadRejected("MyBTLEDevice", addr, BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL, BluetoothGatt.GATT_READ_NOT_PERMITTED, false)
        }
        assertEquals(1, captured.size)
        assertTrue(captured[0].second.contains("status=2"))
        assertTrue(captured[0].second.contains(addr))

        // Invalid payloads (empty, 255, null notify) share the invalid-payload latch -> strictly 1 warning
        assertNull(latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf()))
        assertNull(latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf(0xFF.toByte())))
        latch.onNotifyNullPayload("MyBTLEDevice", addr, BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL)
        assertEquals(2, captured.size)
        assertTrue(captured[1].second.contains("len=0"))

        // Literal 0x00 returns 0 and emits strictly 1 diagnostic warning
        repeat(3) {
            assertEquals(0, latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf(0x00)))
        }
        assertEquals(3, captured.size)
        assertTrue(captured[2].second.contains("literal 0%"))

        // Valid > 0 readings emit 0 warnings
        assertEquals(86, latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf(86)))
        assertEquals(3, captured.size)

        // Reset re-arms all three latches cleanly
        latch.reset()
        latch.onReadRejected("MyBTLEDevice", addr, BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL, BluetoothGatt.GATT_FAILURE, false)
        assertNull(latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf(0xFF.toByte())))
        assertEquals(0, latch.parseAndDiagnose("MyBTLEDevice", addr, byteArrayOf(0x00)))
        assertEquals(6, captured.size)
        assertTrue(captured[4].second.contains("FF"))
    }
}
