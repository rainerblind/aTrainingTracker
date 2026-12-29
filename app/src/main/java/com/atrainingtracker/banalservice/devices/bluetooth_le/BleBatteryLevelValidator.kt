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
import android.util.Log
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Pure-JVM validator and formatter for Bluetooth SIG Battery Level (`0x2A19`) payloads (`REQ-CON-085`). */
object BleBatteryLevelValidator {
    const val UNKNOWN_BATTERY_PERCENTAGE: Int = -1
    const val MIN_BATTERY_PERCENTAGE: Int = 0
    const val MAX_BATTERY_PERCENTAGE: Int = 100
    private const val UNSIGNED_BYTE_MASK: Int = 0xFF

    /** Returns `true` iff [percentage] is within Bluetooth SIG valid bounds `0..100`. */
    @JvmStatic fun isValidBatteryPercentage(percentage: Int): Boolean =
        percentage in MIN_BATTERY_PERCENTAGE..MAX_BATTERY_PERCENTAGE

    /** Returns [percentage] if in `0..100`, otherwise [UNKNOWN_BATTERY_PERCENTAGE] (`-1`). */
    @JvmStatic fun normalizeBatteryPercentage(percentage: Int): Int =
        if (isValidBatteryPercentage(percentage)) percentage else UNKNOWN_BATTERY_PERCENTAGE

    /** Parses a `0x2A19` payload as unsigned `uint8` in `0..100`; returns `null` if null, empty, or `> 100`. */
    @JvmStatic fun parseBatteryLevel(rawBytes: ByteArray?): Int? {
        if (rawBytes == null || rawBytes.isEmpty()) return null
        val level = rawBytes[0].toInt() and UNSIGNED_BYTE_MASK
        return if (isValidBatteryPercentage(level)) level else null
    }

    /** Formats raw payload bytes as uppercase hex for bounded hardware diagnostics. */
    @JvmStatic fun formatPayloadHex(rawBytes: ByteArray?): String = when {
        rawBytes == null -> "null"
        rawBytes.isEmpty() -> "<empty>"
        else -> rawBytes.joinToString(" ") { b -> String.format(Locale.US, "%02X", b.toInt() and UNSIGNED_BYTE_MASK) }
    }
}

/** Lock-free per-session diagnostic latch emitting at most one warning per `0x2A19` anomaly (`REQ-CON-085.2`). */
class BleBatteryDiagnosticLatch(private val warnSink: (String, String) -> Unit = DEFAULT_WARN_SINK) {
    private val readFailureLogged = AtomicBoolean(false)
    private val invalidPayloadLogged = AtomicBoolean(false)
    private val zeroPayloadLogged = AtomicBoolean(false)

    /** Resets all per-session warning latches on reconnect, teardown, or search reset. */
    fun reset() {
        readFailureLogged.set(false)
        invalidPayloadLogged.set(false)
        zeroPayloadLogged.set(false)
    }

    /** Emits at most one warning when a `0x2A19` GATT read fails or delivers null bytes. */
    fun onReadRejected(tag: String, address: String?, characteristicUuid: UUID?, status: Int, payloadIsNull: Boolean) {
        if (BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL != characteristicUuid) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            logReadFailureOnce(tag, address, status)
        } else if (payloadIsNull) {
            logNullPayloadOnce(tag, address, "read")
        }
    }

    /** Emits at most one warning when a `0x2A19` GATT notification delivers null bytes. */
    fun onNotifyNullPayload(tag: String, address: String?, characteristicUuid: UUID?) {
        if (BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL != characteristicUuid) return
        logNullPayloadOnce(tag, address, "notify")
    }

    /** Emits at most one warning per session for a failed `0x2A19` GATT read status. */
    fun logReadFailureOnce(tag: String, address: String?, status: Int) {
        if (readFailureLogged.compareAndSet(false, true)) {
            warnSink(tag, "BLE 0x2A19 battery read failed for ${address ?: "unknown"}: status=$status")
        }
    }

    /** Emits at most one warning per session when `0x2A19` delivers null payload bytes. */
    fun logNullPayloadOnce(tag: String, address: String?, source: String) {
        if (invalidPayloadLogged.compareAndSet(false, true)) {
            warnSink(tag, "BLE 0x2A19 battery $source returned null payload for ${address ?: "unknown"}")
        }
    }

    /** Parses [rawBytes] via [BleBatteryLevelValidator.parseBatteryLevel] with bounded per-session warnings. */
    fun parseAndDiagnose(tag: String, address: String?, rawBytes: ByteArray?): Int? {
        val parsed = BleBatteryLevelValidator.parseBatteryLevel(rawBytes)
        if (parsed == null) {
            if (invalidPayloadLogged.compareAndSet(false, true)) {
                val len = rawBytes?.size ?: -1
                val hex = BleBatteryLevelValidator.formatPayloadHex(rawBytes)
                warnSink(tag, "BLE 0x2A19 invalid battery payload for ${address ?: "unknown"}: len=$len hex=[$hex]")
            }
            return null
        }
        if (parsed == 0 && zeroPayloadLogged.compareAndSet(false, true)) {
            val hex = BleBatteryLevelValidator.formatPayloadHex(rawBytes)
            val len = rawBytes?.size ?: 0
            warnSink(
                tag,
                "BLE 0x2A19 literal 0% battery reading for ${address ?: "unknown"}: len=$len hex=[$hex]"
            )
        }
        return parsed
    }

    companion object {
        private val DEFAULT_WARN_SINK: (String, String) -> Unit = { tag, message ->
            try {
                Log.w(tag, message)
            } catch (_: Throwable) {
                // Safe under plain JVM unit tests where android.util.Log is not mocked
            }
        }
    }
}
