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

package com.atrainingtracker.banalservice.devices.radar

/** Decoded Garmin RearVue 820 `6a4e2f11` command `0x04` settings (`REQ-CON-077.1`, `ATT-10606`). */
data class RearVueSystemSettings(
    val threatMode: Int,
    val brakeLight: Int,
    val orientation: Int,
    val reservedHigh: Int = 0
) {
    /** Whether hardware autonomous vehicle-approach flashing is enabled on the radar. */
    val isThreatFlashEnabled: Boolean get() = threatMode != RearVueSystemSettingsCodec.THREAT_MODE_OFF
}

/** Pure-JVM codec for RearVue 820 BLE control `6a4e2f11` opcode `0x04` (`REQ-CON-077.1`). */
object RearVueSystemSettingsCodec {
    const val OPCODE_SYSTEM_SETTINGS: Int = 0x04
    const val OPCODE_LIGHT_MODE: Int = 0x06
    const val OPCODE_LIGHT_MODE_PERSISTENT: Int = 0x07
    const val RESPONSE_PREFIX: Int = 0x20
    const val STATUS_OK: Int = 0x01
    const val THREAT_MODE_OFF: Int = 0
    const val THREAT_MODE_FLASH: Int = 1

    private const val MIN_INDICATION_LENGTH = 5
    private const val MIN_ACK_LENGTH = 3
    private const val INDEX_THREAT_BYTE = 3
    private const val INDEX_CONFIG_BYTE = 4
    private const val MASK_BYTE = 0xFF
    private const val MASK_LOW_NIBBLE = 0x0F
    private const val MASK_HIGH_NIBBLE = 0xF0
    private const val MASK_TWO_BITS = 0x03
    private const val SHIFT_THREAT_MODE = 4
    private const val SHIFT_BRAKE_LIGHT = 2
    private const val HEX_CHARS = "0123456789ABCDEF"
    private const val HEX_CHARS_PER_BYTE = 3

    /** Builds the 1-byte `[0x04]` query payload for `6a4e2f11`. */
    @JvmStatic
    fun buildQueryCommand(): ByteArray = byteArrayOf(OPCODE_SYSTEM_SETTINGS.toByte())

    /**
     * Parses a `6a4e2f11` system settings indication `[0x20, 0x04, 0x01, threatByte, configByte]`.
     * Returns `null` for non-matching frames, non-`0x01` status codes, or truncated payloads.
     */
    @JvmStatic
    fun parseIndication(payload: ByteArray?): RearVueSystemSettings? {
        val validHeader = payload != null &&
            payload.size >= MIN_INDICATION_LENGTH &&
            (payload[0].toInt() and MASK_BYTE) == RESPONSE_PREFIX &&
            (payload[1].toInt() and MASK_BYTE) == OPCODE_SYSTEM_SETTINGS &&
            (payload[2].toInt() and MASK_BYTE) == STATUS_OK
        return if (!validHeader) {
            null
        } else {
            val threatByte = payload[INDEX_THREAT_BYTE].toInt() and MASK_BYTE
            val configByte = payload[INDEX_CONFIG_BYTE].toInt() and MASK_BYTE
            RearVueSystemSettings(
                threatMode = (threatByte ushr SHIFT_THREAT_MODE) and MASK_LOW_NIBBLE,
                brakeLight = (configByte ushr SHIFT_BRAKE_LIGHT) and MASK_TWO_BITS,
                orientation = configByte and MASK_TWO_BITS,
                reservedHigh = configByte and MASK_HIGH_NIBBLE
            )
        }
    }

    /**
     * Builds the 3-byte read-modify-write command `[0x04, threatByte, configByte]`,
     * updating only `threatMode` while preserving [cached]'s `brakeLight`, `orientation`,
     * and `reservedHigh` bits verbatim.
     */
    @JvmStatic
    fun buildWriteCommand(cached: RearVueSystemSettings, threatFlashEnabled: Boolean): ByteArray {
        val threatNibble = if (threatFlashEnabled) THREAT_MODE_FLASH else THREAT_MODE_OFF
        val threatByte = (threatNibble and MASK_LOW_NIBBLE) shl SHIFT_THREAT_MODE
        val configByte = (cached.reservedHigh and MASK_HIGH_NIBBLE) or
            ((cached.brakeLight and MASK_TWO_BITS) shl SHIFT_BRAKE_LIGHT) or
            (cached.orientation and MASK_TWO_BITS)
        return byteArrayOf(
            OPCODE_SYSTEM_SETTINGS.toByte(),
            threatByte.toByte(),
            configByte.toByte()
        )
    }

    /** Returns `true` when [payload] begins with System Settings opcode `0x04`. */
    @JvmStatic
    fun isSystemSettingsPayload(payload: ByteArray?): Boolean =
        payload != null && payload.isNotEmpty() && (payload[0].toInt() and MASK_BYTE) == OPCODE_SYSTEM_SETTINGS

    /** Returns `true` when [payload] begins with persistent (`0x07`) or override (`0x06`) light-mode opcode. */
    @JvmStatic
    fun isLightModePayload(payload: ByteArray?): Boolean {
        if (payload == null || payload.isEmpty()) return false
        val opcode = payload[0].toInt() and MASK_BYTE
        return opcode == OPCODE_LIGHT_MODE_PERSISTENT || opcode == OPCODE_LIGHT_MODE
    }

    /** Returns `true` when [payload] is a benign `6a4e2f11` `0x07`/`0x06` ACK (`20 07|06 01 ...`). */
    @JvmStatic
    fun isLightModeSuccessAck(payload: ByteArray?): Boolean {
        if (payload == null || payload.size < MIN_ACK_LENGTH) return false
        val b0 = payload[0].toInt() and MASK_BYTE
        val b1 = payload[1].toInt() and MASK_BYTE
        val b2 = payload[2].toInt() and MASK_BYTE
        return b0 == RESPONSE_PREFIX &&
            (b1 == OPCODE_LIGHT_MODE_PERSISTENT || b1 == OPCODE_LIGHT_MODE) &&
            b2 == STATUS_OK
    }

    /** Formats [payload] as uppercase space-separated hex bytes (or `<null>` / `<empty>`). */
    @JvmStatic
    fun formatHex(payload: ByteArray?): String = when {
        payload == null -> "<null>"
        payload.isEmpty() -> "<empty>"
        else -> {
            val sb = StringBuilder(payload.size * HEX_CHARS_PER_BYTE - 1)
            for (i in payload.indices) {
                if (i > 0) sb.append(' ')
                val v = payload[i].toInt() and MASK_BYTE
                sb.append(HEX_CHARS[v ushr SHIFT_THREAT_MODE])
                sb.append(HEX_CHARS[v and MASK_LOW_NIBBLE])
            }
            sb.toString()
        }
    }
}
