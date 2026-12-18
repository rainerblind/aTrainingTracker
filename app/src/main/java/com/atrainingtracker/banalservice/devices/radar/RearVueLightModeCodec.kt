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

/**
 * Pure-JVM codec for RearVue 820 BLE tail-light control (`6a4e2f11` persistent `07 01 <mode>` and
 * `6a4e2f14` 4-byte `01 [slot] ff [type]` notifications, `REQ-CON-031.2.2`/`.2.7`, `ATT-10710`).
 */
object RearVueLightModeCodec {
    const val OPCODE_PERSISTENT_MODE: Int = 0x07
    const val SUBCMD_PERSISTENT_MODE: Int = 0x01
    const val OPCODE_OVERRIDE_MODE: Int = 0x06
    const val SUBCMD_OVERRIDE_PREFIX: Int = 0x09
    const val SUBCMD_OVERRIDE_PARAM: Int = 0x01
    const val SLOT_HEADER: Int = 0x01
    const val SLOT_MARKER: Int = 0xFF
    const val MODE_CODE_SOLID: Int = 0x01
    const val MODE_CODE_PELOTON: Int = 0x02
    const val MODE_CODE_NIGHT_FLASH: Int = 0x03
    const val MODE_CODE_DAY_FLASH: Int = 0x04
    const val MODE_CODE_OFF: Int = 0x05
    const val TYPE_SOLID: Int = 0x11
    const val TYPE_PELOTON: Int = 0x12
    const val TYPE_DAY_FLASH: Int = 0x13
    const val TYPE_NIGHT_FLASH: Int = 0x14
    const val TYPE_OFF: Int = 0x1F
    private const val TYPE_OFF_ZERO: Int = 0x00
    private const val MAX_SLOT_INDEX: Int = 0x04
    private const val PERSISTENT_CMD_LENGTH = 3
    private const val SLOT_FRAME_LENGTH = 4
    private const val OVERRIDE_CMD_LENGTH = 4
    private const val INDEX_SLOT = 1
    private const val INDEX_MARKER = 2
    private const val INDEX_TYPE = 3
    private const val MASK_BYTE = 0xFF

    /** Returns the 1-based RearVue 820 persistent mode code (`1..5`) for `07 01 <mode>`. */
    @JvmStatic
    fun getPersistentModeCode(mode: RadarLightMode): Byte = when (mode) {
        RadarLightMode.SOLID -> MODE_CODE_SOLID
        RadarLightMode.PELOTON -> MODE_CODE_PELOTON
        RadarLightMode.NIGHT_FLASH -> MODE_CODE_NIGHT_FLASH
        RadarLightMode.DAY_FLASH -> MODE_CODE_DAY_FLASH
        RadarLightMode.OFF -> MODE_CODE_OFF
    }.toByte()

    /** Returns the 0-based RearVue 820 slot index (`0..4`) corresponding to [mode]. */
    @JvmStatic fun getSlotIndex(mode: RadarLightMode): Byte = (getPersistentModeCode(mode).toInt() - 1).toByte()

    /** Builds the 3-byte persistent RearVue 820 mode command `[0x07, 0x01, modeCode]`. */
    @JvmStatic fun buildSetModeCommand(mode: RadarLightMode): ByteArray =
        byteArrayOf(OPCODE_PERSISTENT_MODE.toByte(), SUBCMD_PERSISTENT_MODE.toByte(), getPersistentModeCode(mode))

    /** Decodes a 1-based persistent mode code (`1..5`) into [RadarLightMode]. */
    @JvmStatic
    fun decodePersistentModeCode(code: Byte): RadarLightMode? = when (code.toInt() and MASK_BYTE) {
        MODE_CODE_SOLID -> RadarLightMode.SOLID
        MODE_CODE_PELOTON -> RadarLightMode.PELOTON
        MODE_CODE_NIGHT_FLASH -> RadarLightMode.NIGHT_FLASH
        MODE_CODE_DAY_FLASH -> RadarLightMode.DAY_FLASH
        MODE_CODE_OFF -> RadarLightMode.OFF
        else -> null
    }

    /** Decodes a 0-based `6a4e2f14` slot index (`0..4`) into [RadarLightMode] (`LightMode(slot + 1)`). */
    @JvmStatic
    fun decodeSlotIndex(slot: Byte): RadarLightMode? {
        val idx = slot.toInt() and MASK_BYTE
        return if (idx in 0..MAX_SLOT_INDEX) decodePersistentModeCode((idx + 1).toByte()) else null
    }

    /** Maps [RadarLightMode] to the legacy RearVue 820 override type byte (`0x11..0x1F`). */
    @JvmStatic
    fun getOverrideModeType(mode: RadarLightMode): Byte = when (mode) {
        RadarLightMode.SOLID -> TYPE_SOLID
        RadarLightMode.PELOTON -> TYPE_PELOTON
        RadarLightMode.DAY_FLASH -> TYPE_DAY_FLASH
        RadarLightMode.NIGHT_FLASH -> TYPE_NIGHT_FLASH
        RadarLightMode.OFF -> TYPE_OFF
    }.toByte()

    /** Decodes unambiguous RearVue 820 override type bytes (`0x11..0x1F`, `0x00`); rejects `0x01`. */
    @JvmStatic
    fun parseOverrideModeType(type: Byte): RadarLightMode? = when (type.toInt() and MASK_BYTE) {
        TYPE_SOLID -> RadarLightMode.SOLID
        TYPE_PELOTON -> RadarLightMode.PELOTON
        TYPE_DAY_FLASH -> RadarLightMode.DAY_FLASH
        TYPE_NIGHT_FLASH -> RadarLightMode.NIGHT_FLASH
        TYPE_OFF, TYPE_OFF_ZERO -> RadarLightMode.OFF
        else -> null
    }

    /** Returns `true` when [payload] is a 4-byte `6a4e2f14` slot notification (`01 [slot] ff [type]`). */
    @JvmStatic fun isControlSlotNotification(payload: ByteArray?): Boolean = payload != null &&
        payload.size == SLOT_FRAME_LENGTH &&
        (payload[0].toInt() and MASK_BYTE) == SLOT_HEADER &&
        (payload[INDEX_MARKER].toInt() and MASK_BYTE) == SLOT_MARKER

    /** Decodes a `6a4e2f14` 4-byte notification via slot `data[1]` (`0..4`), falling back to `0x11..0x1F`. */
    @JvmStatic fun decodeSlotNotification(payload: ByteArray?): RadarLightMode? =
        if (!isControlSlotNotification(payload)) null
        else decodeSlotIndex(payload!![INDEX_SLOT]) ?: parseOverrideModeType(payload[INDEX_TYPE])

    /** Decodes light-mode confirmation indications received on `6a4e2f11`. */
    @JvmStatic fun parseControlIndicationMode(payload: ByteArray?): RadarLightMode? = when {
        payload == null -> null
        isControlSlotNotification(payload) -> decodeSlotNotification(payload)
        isPersistentIndication(payload) -> decodePersistentModeCode(payload[INDEX_MARKER])
        isOverrideIndication(payload) -> parseOverrideModeType(payload[INDEX_TYPE])
        else -> null
    }

    private fun isPersistentIndication(p: ByteArray): Boolean = p.size >= PERSISTENT_CMD_LENGTH &&
        (p[0].toInt() and MASK_BYTE) == OPCODE_PERSISTENT_MODE &&
        (p[1].toInt() and MASK_BYTE) == SUBCMD_PERSISTENT_MODE

    private fun isOverrideIndication(p: ByteArray): Boolean = p.size >= OVERRIDE_CMD_LENGTH &&
        (p[0].toInt() and MASK_BYTE) == OPCODE_OVERRIDE_MODE &&
        (p[1].toInt() and MASK_BYTE) == SUBCMD_OVERRIDE_PREFIX &&
        (p[INDEX_MARKER].toInt() and MASK_BYTE) == SUBCMD_OVERRIDE_PARAM
}
