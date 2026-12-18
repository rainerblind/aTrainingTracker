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

import java.util.Collections
import kotlin.math.abs

/**
 * Decoded Garmin Varia RearVue 820 BLE V2 notification preserving scan sequence byte
 * (`payload[1] & 0xFF`) and continuation/final fragment metadata (`REQ-CON-030.3.3`).
 */
data class RadarV2DecodedFrame(
    val sequenceByte: Int,
    val isContinuation: Boolean,
    val targets: List<RadarTarget>
) {
    /** `true` for `0x02` final target fragments and 2-byte idle heartbeats; `false` for `0x00` continuations. */
    val isFinal: Boolean get() = !isContinuation
}

/**
 * Pure-JVM decoder for Garmin Varia RearVue 820 BLE V2 radar packets (`6a4e3204`, `REQ-CON-030.3.1`–`.3.3`).
 *
 * - `len == 2`: idle heartbeat (`02 00`, `02 90`, or bit 0 set) -> empty target list (`isFinal = true`).
 * - `len in 5..6` with header bit 2 (`0x0004`) set: device-status frame ([isV2StatusFrame] = `true`;
 *   [decodeV2Packet] / [parseV2ThreatPacket] return `null` so status frames never wipe active tracks).
 * - `len >= 11 && (len - 2) % 9 == 0`: validated header (final `(payload[0] & 0x0F) == 0x02` or 20+ byte
 *   continuation `(payload[0] & 0x0F) == 0x00` with `0x0004` clear), `rawSpeedY == 0x80` unknown sentinel
 *   guard, and stationary/receding/out-of-range clutter classified as [ThreatLevel.NONE].
 */
object RadarV2PacketDecoder {
    private const val HEADER_BYTES = 2; private const val STATUS_LEN_5 = 5; private const val STATUS_LEN_6 = 6
    private const val TARGET_BYTES = 9; private const val MIN_TARGET_FRAME_LEN = HEADER_BYTES + TARGET_BYTES
    private const val MIN_CONTINUATION_FRAME_LEN = HEADER_BYTES + 2 * TARGET_BYTES
    private const val BYTE_MASK = 0xFF; private const val BYTE_SHIFT = 8; private const val WORD_SHIFT = 16
    private const val LOW_NIBBLE_MASK = 0x0F; private const val TARGET_LOW_NIBBLE = 0x02
    private const val CONTINUATION_LOW_NIBBLE = 0x00
    private const val IDLE_BIT = 0x0001; private const val STATUS_BIT = 0x0004
    private const val CLASS_LARGE = 36; private const val CLASS_MOD_A = 23; private const val CLASS_MOD_B = 26
    private const val LAT_MASK = 0x7FF; private const val LAT_SIGN = 0x400; private const val LAT_EXT = 0x800
    private const val RANGE_SHIFT = 11; private const val RANGE_MASK = 0x1FFF
    private const val RANGE_SIGN = 0x1000; private const val RANGE_EXT = 0x2000
    private const val OFF_CLASS = 1; private const val OFF_B0 = 2; private const val OFF_B1 = 3
    private const val OFF_B2 = 4; private const val OFF_LEN = 5; private const val OFF_WID = 6
    private const val OFF_SPD_Y = 7; private const val OFF_SPD_X = 8
    private const val RANGE_SCALE_M = 0.1f; private const val DIM_SCALE_M = 0.25f; private const val SPD_SCALE = 0.5f
    private const val UNKNOWN_SPEED_SENTINEL = 0x80
    private const val FAST_APPROACHING_MPS = 15.0f; private const val MAX_RANGE_M = 180.0f
    private const val IN_LANE_M = 1.0f; private const val CHANGING_LANE_M = 2.2f

    /** Returns `true` for RearVue 820 5- or 6-byte device-status frames (LE header bit 2 `0x0004` set). */
    @JvmStatic
    fun isV2StatusFrame(payload: ByteArray?): Boolean {
        if (payload == null || (payload.size != STATUS_LEN_5 && payload.size != STATUS_LEN_6)) return false
        return (readLeHeader(payload) and STATUS_BIT) != 0
    }

    /** Returns `true` for 20+ byte RearVue 820 multi-target continuation fragments (`0x00`, `REQ-CON-030.3.3`). */
    @JvmStatic
    fun isV2ContinuationFrame(payload: ByteArray?): Boolean =
        payload != null && payload.size >= MIN_CONTINUATION_FRAME_LEN &&
            (payload.size - HEADER_BYTES) % TARGET_BYTES == 0 &&
            (payload[0].toInt() and LOW_NIBBLE_MASK) == CONTINUATION_LOW_NIBBLE &&
            (readLeHeader(payload) and STATUS_BIT) == 0

    /**
     * Decodes a BLE V2 notification into a [RadarV2DecodedFrame] carrying `sequenceByte` (`payload[1] & 0xFF`),
     * `isContinuation`/`isFinal`, and decoded targets (empty list for 2-byte idle heartbeats), or `null`
     * for 5/6-byte device-status frames and invalid packets (`REQ-CON-030.3.3`).
     */
    @JvmStatic
    @Suppress("ReturnCount")
    fun decodeV2Packet(payload: ByteArray?): RadarV2DecodedFrame? {
        if (payload == null || payload.size < HEADER_BYTES) return null
        val header = readLeHeader(payload)
        val sequenceByte = payload[1].toInt() and BYTE_MASK
        if (payload.size == HEADER_BYTES) {
            return if ((header and IDLE_BIT) != 0 || payload[0] == TARGET_LOW_NIBBLE.toByte()) {
                RadarV2DecodedFrame(sequenceByte, isContinuation = false, targets = Collections.emptyList())
            } else {
                null
            }
        }
        if (isV2StatusFrame(payload)) return null
        val isMulti = payload.size >= MIN_TARGET_FRAME_LEN && (payload.size - HEADER_BYTES) % TARGET_BYTES == 0
        val isFinalTarget = (payload[0].toInt() and LOW_NIBBLE_MASK) == TARGET_LOW_NIBBLE &&
            (header and STATUS_BIT) == 0
        val isContinuation = isV2ContinuationFrame(payload)
        if (!isMulti || (!isFinalTarget && !isContinuation)) {
            return null
        }
        val numTargets = (payload.size - HEADER_BYTES) / TARGET_BYTES
        val targets = ArrayList<RadarTarget>(numTargets)
        for (i in 0 until numTargets) {
            targets.add(decodeTarget(payload, HEADER_BYTES + i * TARGET_BYTES))
        }
        return RadarV2DecodedFrame(sequenceByte, isContinuation, targets)
    }

    /** Parses a BLE V2 notification into targets, empty list (2-byte idle heartbeat), or `null` (status/invalid). */
    @JvmStatic
    fun parseV2ThreatPacket(payload: ByteArray?): List<RadarTarget>? = decodeV2Packet(payload)?.targets

    private fun readLeHeader(payload: ByteArray): Int =
        (payload[0].toInt() and BYTE_MASK) or ((payload[1].toInt() and BYTE_MASK) shl BYTE_SHIFT)

    private fun decodeTarget(payload: ByteArray, offset: Int): RadarTarget {
        val targetId = payload[offset].toInt() and BYTE_MASK
        val sizeCategory = when (payload[offset + OFF_CLASS].toInt() and BYTE_MASK) {
            CLASS_LARGE -> VehicleSizeCategory.TRUCK_OR_BUS
            CLASS_MOD_A, CLASS_MOD_B -> VehicleSizeCategory.CAR
            else -> VehicleSizeCategory.UNKNOWN_OR_LIGHT
        }
        val packed = (payload[offset + OFF_B0].toInt() and BYTE_MASK) or
            ((payload[offset + OFF_B1].toInt() and BYTE_MASK) shl BYTE_SHIFT) or
            ((payload[offset + OFF_B2].toInt() and BYTE_MASK) shl WORD_SHIFT)

        var latBits = packed and LAT_MASK
        if ((latBits and LAT_SIGN) != 0) latBits -= LAT_EXT
        val lateralOffsetMeters = latBits * RANGE_SCALE_M

        var rangeBits = (packed ushr RANGE_SHIFT) and RANGE_MASK
        if ((rangeBits and RANGE_SIGN) != 0) rangeBits -= RANGE_EXT
        val rangeMeters = rangeBits * RANGE_SCALE_M

        val lengthMeters = (payload[offset + OFF_LEN].toInt() and BYTE_MASK) * DIM_SCALE_M
        val widthMeters = (payload[offset + OFF_WID].toInt() and BYTE_MASK) * DIM_SCALE_M

        val rawSpeedY = payload[offset + OFF_SPD_Y]
        val speedYUnknown = (rawSpeedY.toInt() and BYTE_MASK) == UNKNOWN_SPEED_SENTINEL
        val approachSpeedMps = if (speedYUnknown) 0.0f else (-rawSpeedY * SPD_SCALE).coerceAtLeast(0.0f)
        val longitudinalSpeedMps: Float? = if (speedYUnknown) null else approachSpeedMps

        val rawSpeedX = payload[offset + OFF_SPD_X]
        val speedXMps: Float? = if ((rawSpeedX.toInt() and BYTE_MASK) != UNKNOWN_SPEED_SENTINEL) {
            rawSpeedX * SPD_SCALE
        } else {
            null
        }
        val threatLevel = classifyThreatLevel(speedYUnknown, rangeMeters, approachSpeedMps)
        val laneState = classifyLaneState(lateralOffsetMeters)
        return RadarTarget(
            targetId, rangeMeters, approachSpeedMps, threatLevel, lateralOffsetMeters,
            longitudinalSpeedMps, speedXMps, widthMeters, lengthMeters, sizeCategory, laneState
        )
    }

    private fun classifyThreatLevel(speedYUnknown: Boolean, rangeMeters: Float, approachSpeedMps: Float): ThreatLevel {
        val validRange = rangeMeters.isFinite() && rangeMeters > 0.0f && rangeMeters <= MAX_RANGE_M
        return when {
            !speedYUnknown && validRange && approachSpeedMps >= FAST_APPROACHING_MPS -> ThreatLevel.FAST_APPROACHING
            !speedYUnknown && validRange && approachSpeedMps > 0.0f -> ThreatLevel.APPROACHING
            else -> ThreatLevel.NONE
        }
    }

    private fun classifyLaneState(lateralOffsetMeters: Float): LaneState = when {
        abs(lateralOffsetMeters) < IN_LANE_M -> LaneState.IN_RIDER_LANE
        abs(lateralOffsetMeters) <= CHANGING_LANE_M -> LaneState.CHANGING_LANE
        else -> LaneState.PASSING_LANE
    }
}
