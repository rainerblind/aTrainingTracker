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

package com.atrainingtracker.banalservice.devices.raw

import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory

/**
 * Transport protocol discriminator for raw cycling radar telemetry sidecar rows
 * (`REQ-EXP-056.2`, `ATT-10547`).
 */
enum class RadarRawProtocol {
    BLE_V2,
    BLE_V1,
    ANT_PLUS
}

/**
 * Self-describing pure-JVM metadata header for `.radar_raw.csv.gz` sidecar archives
 * (`REQ-EXP-056.2`, `ATT-10547`, mirroring [PhoneRawMetadata]).
 */
data class RadarRawMetadata(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String = "unknown",
    val deviceModel: String = "unknown",
    val sportId: Long = -1L,
    val sessionStartTimeMs: Long = 0L
) {
    /** Serializes metadata to the canonical single-line `# metadata: {...}` header. */
    fun toHeaderLine(): String {
        val sb = StringBuilder(HEADER_CAPACITY)
        sb.append(METADATA_PREFIX).append(" {")
        sb.append("\"schemaVersion\":").append(schemaVersion)
        sb.append(",\"appVersion\":\"").append(escapeJson(appVersion)).append('"')
        sb.append(",\"deviceModel\":\"").append(escapeJson(deviceModel)).append('"')
        sb.append(",\"sportId\":").append(sportId)
        sb.append(",\"sessionStartTimeMs\":").append(sessionStartTimeMs)
        sb.append('}')
        return sb.toString()
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val METADATA_PREFIX = "# metadata:"
        private const val HEADER_CAPACITY = 160
        private const val ESCAPE_PADDING = 8
        private const val PRINTABLE_ASCII_MIN = 0x20

        private val SCHEMA_RE = Regex("\"schemaVersion\"\\s*:\\s*(-?\\d+)")
        private val SPORT_RE = Regex("\"sportId\"\\s*:\\s*(-?\\d+)")
        private val START_RE = Regex("\"sessionStartTimeMs\"\\s*:\\s*(-?\\d+)")
        private val APP_RE = Regex("\"appVersion\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val MODEL_RE = Regex("\"deviceModel\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")

        /** Parses a `# metadata: {...}` header line, returning `null` if malformed. */
        @JvmStatic
        fun parseHeaderLine(line: String): RadarRawMetadata? {
            val trimmed = line.trim()
            val json = if (trimmed.startsWith(METADATA_PREFIX)) {
                trimmed.removePrefix(METADATA_PREFIX).trim()
            } else {
                ""
            }
            return if (!json.startsWith("{") || !json.endsWith("}")) {
                null
            } else {
                RadarRawMetadata(
                    schemaVersion = SCHEMA_RE.find(json)?.groupValues?.get(1)?.toIntOrNull()
                        ?: CURRENT_SCHEMA_VERSION,
                    appVersion = APP_RE.find(json)?.groupValues?.get(1)?.let(::unescapeJson) ?: "unknown",
                    deviceModel = MODEL_RE.find(json)?.groupValues?.get(1)?.let(::unescapeJson) ?: "unknown",
                    sportId = SPORT_RE.find(json)?.groupValues?.get(1)?.toLongOrNull() ?: -1L,
                    sessionStartTimeMs = START_RE.find(json)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                )
            }
        }

        private fun escapeJson(value: String): String {
            val out = StringBuilder(value.length + ESCAPE_PADDING)
            for (ch in value) {
                when (ch) {
                    '\\' -> out.append("\\\\")
                    '"' -> out.append("\\\"")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (ch.code >= PRINTABLE_ASCII_MIN) out.append(ch)
                }
            }
            return out.toString()
        }

        private fun unescapeJson(value: String): String {
            val out = StringBuilder(value.length)
            var i = 0
            while (i < value.length) {
                val ch = value[i]
                if (ch == '\\' && i + 1 < value.length) {
                    out.append(unescapeChar(value[i + 1]))
                    i += 2
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }

        private fun unescapeChar(next: Char): Char = when (next) {
            '\\' -> '\\'
            '"' -> '"'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            else -> next
        }
    }
}

/** Frame-level envelope shared by every row emitted from a single wire radar packet. */
data class RadarRawFrameHeader(
    val elapsedRealtimeNs: Long,
    val epochMs: Long,
    val frameSeq: Long,
    val protocol: RadarRawProtocol,
    val sourceId: String,
    val payloadHex: String
)

/**
 * Single typed cycling radar raw telemetry row for `.radar_raw.csv.gz` sidecar recording and
 * pure-JVM offline replay (`REQ-EXP-056.2`, `ATT-10547`).
 *
 * 18-column CSV schema synchronized on `CLOCK_BOOTTIME` (`elapsedRealtimeNs`):
 * `elapsedRealtimeNs,epochMs,frameSeq,protocol,sourceId,payloadHex,targetCount,targetIndex,`
 * `targetId,rangeMeters,lateralOffsetMeters,approachSpeedMps,lateralSpeedMps,widthMeters,`
 * `lengthMeters,vehicleSizeCategory,threatLevel,laneState`
 */
data class RadarRawTelemetryRow(
    val elapsedRealtimeNs: Long,
    val epochMs: Long,
    val frameSeq: Long,
    val protocol: RadarRawProtocol,
    val sourceId: String,
    val payloadHex: String,
    val targetCount: Int,
    val targetIndex: Int,
    val targetId: Int? = null,
    val rangeMeters: Float? = null,
    val lateralOffsetMeters: Float? = null,
    val approachSpeedMps: Float? = null,
    val lateralSpeedMps: Float? = null,
    val widthMeters: Float? = null,
    val lengthMeters: Float? = null,
    val vehicleSizeCategory: VehicleSizeCategory? = null,
    val threatLevel: ThreatLevel? = null,
    val laneState: LaneState? = null
) {
    /**
     * Appends this row as a canonical 18-column CSV line directly into [sb] without
     * `String.format` allocations (`REQ-EXP-056.1`, `REQ-EXP-056.2`).
     */
    fun appendCsvLine(sb: StringBuilder, frameSeqOverride: Long = frameSeq) {
        sb.append(elapsedRealtimeNs).append(',')
        sb.append(epochMs).append(',')
        sb.append(frameSeqOverride).append(',')
        sb.append(protocol.name).append(',')
        sb.append(sourceId).append(',')
        sb.append(payloadHex).append(',')
        sb.append(targetCount).append(',')
        sb.append(targetIndex).append(',')
        appendNullableInt(sb, targetId).append(',')
        appendNullableFloat(sb, rangeMeters).append(',')
        appendNullableFloat(sb, lateralOffsetMeters).append(',')
        appendNullableFloat(sb, approachSpeedMps).append(',')
        appendNullableFloat(sb, lateralSpeedMps).append(',')
        appendNullableFloat(sb, widthMeters).append(',')
        appendNullableFloat(sb, lengthMeters).append(',')
        appendNullableEnum(sb, vehicleSizeCategory).append(',')
        appendNullableEnum(sb, threatLevel).append(',')
        appendNullableEnum(sb, laneState)
    }

    /** Formats this row into a CSV line string (convenience helper for tests/tooling). */
    fun toCsvLine(frameSeqOverride: Long = frameSeq): String {
        val sb = StringBuilder(LINE_CAPACITY)
        appendCsvLine(sb, frameSeqOverride)
        return sb.toString()
    }

    companion object {
        const val CSV_HEADER =
            "elapsedRealtimeNs,epochMs,frameSeq,protocol,sourceId,payloadHex," +
                "targetCount,targetIndex,targetId,rangeMeters,lateralOffsetMeters," +
                "approachSpeedMps,lateralSpeedMps,widthMeters,lengthMeters," +
                "vehicleSizeCategory,threatLevel,laneState"

        private const val EXPECTED_COLUMNS = 18
        private const val LINE_CAPACITY = 160
        private const val NIBBLE_SHIFT = 4
        private const val NIBBLE_MASK = 0x0F
        private const val BYTE_MASK = 0xFF
        private const val ASCII_MIN = 0x20
        private const val ASCII_DEL = 0x7F

        private const val COL_ELAPSED_NS = 0
        private const val COL_EPOCH_MS = 1
        private const val COL_FRAME_SEQ = 2
        private const val COL_PROTOCOL = 3
        private const val COL_SOURCE_ID = 4
        private const val COL_PAYLOAD_HEX = 5
        private const val COL_TARGET_COUNT = 6
        private const val COL_TARGET_INDEX = 7
        private const val COL_TARGET_ID = 8
        private const val COL_RANGE_M = 9
        private const val COL_LATERAL_OFFSET_M = 10
        private const val COL_APPROACH_SPEED_MPS = 11
        private const val COL_LATERAL_SPEED_MPS = 12
        private const val COL_WIDTH_M = 13
        private const val COL_LENGTH_M = 14
        private const val COL_SIZE_CATEGORY = 15
        private const val COL_THREAT_LEVEL = 16
        private const val COL_LANE_STATE = 17

        private val HEX_DIGITS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'
        )

        /** Creates a clear/heartbeat/status/unparsed row with empty target fields. */
        @JvmStatic
        fun emptyFrame(
            elapsedRealtimeNs: Long,
            epochMs: Long,
            frameSeq: Long,
            protocol: RadarRawProtocol,
            sourceId: String,
            payloadHex: String
        ): RadarRawTelemetryRow = RadarRawTelemetryRow(
            elapsedRealtimeNs = elapsedRealtimeNs,
            epochMs = epochMs,
            frameSeq = frameSeq,
            protocol = protocol,
            sourceId = sourceId,
            payloadHex = payloadHex,
            targetCount = 0,
            targetIndex = -1
        )

        /** Creates a row for one decoded [RadarTarget] within a multi-target wire frame. */
        @JvmStatic
        fun fromTarget(
            frame: RadarRawFrameHeader,
            targetCount: Int,
            targetIndex: Int,
            target: RadarTarget
        ): RadarRawTelemetryRow = RadarRawTelemetryRow(
            elapsedRealtimeNs = frame.elapsedRealtimeNs,
            epochMs = frame.epochMs,
            frameSeq = frame.frameSeq,
            protocol = frame.protocol,
            sourceId = frame.sourceId,
            payloadHex = frame.payloadHex,
            targetCount = targetCount,
            targetIndex = targetIndex,
            targetId = target.targetId,
            rangeMeters = finiteOrNull(target.rangeMeters),
            lateralOffsetMeters = finiteOrNull(target.lateralOffsetMeters),
            approachSpeedMps = finiteOrNull(target.approachSpeedMps),
            lateralSpeedMps = finiteOrNull(target.lateralSpeedMps),
            widthMeters = finiteOrNull(target.vehicleWidthMeters),
            lengthMeters = finiteOrNull(target.vehicleLengthMeters),
            vehicleSizeCategory = target.vehicleSizeCategory,
            threatLevel = target.threatLevel,
            laneState = target.laneState
        )

        /** Converts raw wire bytes into uppercase hex without `String.format`. */
        @JvmStatic
        fun bytesToHex(bytes: ByteArray?): String {
            if (bytes == null || bytes.isEmpty()) return ""
            val chars = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val unsigned = bytes[i].toInt() and BYTE_MASK
                chars[i * 2] = HEX_DIGITS[unsigned ushr NIBBLE_SHIFT]
                chars[i * 2 + 1] = HEX_DIGITS[unsigned and NIBBLE_MASK]
            }
            return String(chars)
        }

        /** Strips CSV-breaking delimiters and control characters from a radar source identifier. */
        @JvmStatic
        fun sanitizeSourceId(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val out = StringBuilder(raw.length)
            for (ch in raw) {
                val code = ch.code
                val allowed = code >= ASCII_MIN && code != ASCII_DEL && ch != ','
                if (allowed) out.append(ch)
            }
            return out.toString().trim()
        }

        /**
         * Strictly parses and validates an 18-column CSV row line, returning `null` for truncated,
         * malformed, or non-finite rows (`REQ-EXP-056.2`, `REQ-EXP-056.3`).
         */
        @JvmStatic
        fun fromCsvLine(line: String): RadarRawTelemetryRow? {
            if (line.isEmpty()) return null
            val parts = line.split(',')
            return if (parts.size == EXPECTED_COLUMNS) parseValidatedColumns(parts) else null
        }

        @Suppress("ReturnCount")
        private fun parseValidatedColumns(parts: List<String>): RadarRawTelemetryRow? {
            val elapsedNs = parts[COL_ELAPSED_NS].toLongOrNull() ?: return null
            val epochMs = parts[COL_EPOCH_MS].toLongOrNull() ?: return null
            val frameSeq = parts[COL_FRAME_SEQ].toLongOrNull() ?: return null
            if (frameSeq <= 0L) return null
            val protocol = parseProtocol(parts[COL_PROTOCOL]) ?: return null
            val payloadHex = parts[COL_PAYLOAD_HEX]
            if (!isValidHex(payloadHex)) return null
            val targetCount = parts[COL_TARGET_COUNT].toIntOrNull() ?: return null
            val targetIndex = parts[COL_TARGET_INDEX].toIntOrNull() ?: return null

            val frame = RadarRawFrameHeader(
                elapsedRealtimeNs = elapsedNs,
                epochMs = epochMs,
                frameSeq = frameSeq,
                protocol = protocol,
                sourceId = parts[COL_SOURCE_ID],
                payloadHex = payloadHex
            )

            return if (targetCount == 0) {
                parseEmptyTargetRow(parts, frame, targetIndex)
            } else if (targetCount > 0 && targetIndex in 0 until targetCount) {
                parsePopulatedTargetRow(parts, frame, targetCount, targetIndex)
            } else {
                null
            }
        }

        private fun parseEmptyTargetRow(
            parts: List<String>,
            frame: RadarRawFrameHeader,
            targetIndex: Int
        ): RadarRawTelemetryRow? {
            val allTargetColsEmpty = (COL_TARGET_ID..COL_LANE_STATE).all { parts[it].isEmpty() }
            return if (targetIndex == -1 && allTargetColsEmpty) {
                emptyFrame(
                    frame.elapsedRealtimeNs,
                    frame.epochMs,
                    frame.frameSeq,
                    frame.protocol,
                    frame.sourceId,
                    frame.payloadHex
                )
            } else {
                null
            }
        }

        @Suppress("ReturnCount")
        private fun parsePopulatedTargetRow(
            parts: List<String>,
            frame: RadarRawFrameHeader,
            targetCount: Int,
            targetIndex: Int
        ): RadarRawTelemetryRow? {
            val targetId = parts[COL_TARGET_ID].toIntOrNull() ?: return null
            val rangeM = parseRequiredFiniteFloat(parts[COL_RANGE_M]) ?: return null
            val latOffset = parseOptionalFloat(parts[COL_LATERAL_OFFSET_M]) ?: return null
            val approachSpd = parseRequiredFiniteFloat(parts[COL_APPROACH_SPEED_MPS]) ?: return null
            val latSpeed = parseOptionalFloat(parts[COL_LATERAL_SPEED_MPS]) ?: return null
            val widthM = parseOptionalFloat(parts[COL_WIDTH_M]) ?: return null
            val lengthM = parseOptionalFloat(parts[COL_LENGTH_M]) ?: return null
            val sizeCat = parseVehicleSize(parts[COL_SIZE_CATEGORY]) ?: return null
            val threat = parseThreatLevel(parts[COL_THREAT_LEVEL]) ?: return null
            val lane = parseLaneState(parts[COL_LANE_STATE]) ?: return null

            return RadarRawTelemetryRow(
                elapsedRealtimeNs = frame.elapsedRealtimeNs,
                epochMs = frame.epochMs,
                frameSeq = frame.frameSeq,
                protocol = frame.protocol,
                sourceId = frame.sourceId,
                payloadHex = frame.payloadHex,
                targetCount = targetCount,
                targetIndex = targetIndex,
                targetId = targetId,
                rangeMeters = rangeM,
                lateralOffsetMeters = latOffset.value,
                approachSpeedMps = approachSpd,
                lateralSpeedMps = latSpeed.value,
                widthMeters = widthM.value,
                lengthMeters = lengthM.value,
                vehicleSizeCategory = sizeCat,
                threatLevel = threat,
                laneState = lane
            )
        }

        private class OptionalFloat(val value: Float?)

        private fun parseOptionalFloat(token: String): OptionalFloat? {
            if (token.isEmpty()) return OptionalFloat(null)
            val parsed = token.toFloatOrNull()
            return if (parsed != null && parsed.isFinite()) OptionalFloat(parsed) else null
        }

        private fun parseRequiredFiniteFloat(token: String): Float? {
            val parsed = token.toFloatOrNull()
            return if (parsed != null && parsed.isFinite()) parsed else null
        }

        private fun finiteOrNull(value: Float?): Float? = if (value != null && value.isFinite()) value else null

        private fun isValidHex(hex: String): Boolean =
            hex.length % 2 == 0 && hex.all { ch -> ch in '0'..'9' || ch in 'A'..'F' || ch in 'a'..'f' }

        private fun parseProtocol(token: String): RadarRawProtocol? = when (token) {
            "BLE_V2" -> RadarRawProtocol.BLE_V2
            "BLE_V1" -> RadarRawProtocol.BLE_V1
            "ANT_PLUS" -> RadarRawProtocol.ANT_PLUS
            else -> null
        }

        private fun parseVehicleSize(token: String): VehicleSizeCategory? = when (token) {
            "UNKNOWN_OR_LIGHT" -> VehicleSizeCategory.UNKNOWN_OR_LIGHT
            "CAR" -> VehicleSizeCategory.CAR
            "TRUCK_OR_BUS" -> VehicleSizeCategory.TRUCK_OR_BUS
            else -> null
        }

        private fun parseThreatLevel(token: String): ThreatLevel? = when (token) {
            "NONE" -> ThreatLevel.NONE
            "APPROACHING" -> ThreatLevel.APPROACHING
            "FAST_APPROACHING" -> ThreatLevel.FAST_APPROACHING
            else -> null
        }

        private fun parseLaneState(token: String): LaneState? = when (token) {
            "UNKNOWN" -> LaneState.UNKNOWN
            "IN_RIDER_LANE" -> LaneState.IN_RIDER_LANE
            "CHANGING_LANE" -> LaneState.CHANGING_LANE
            "PASSING_LANE" -> LaneState.PASSING_LANE
            else -> null
        }

        private fun appendNullableInt(sb: StringBuilder, value: Int?): StringBuilder {
            if (value != null) sb.append(value)
            return sb
        }

        private fun appendNullableFloat(sb: StringBuilder, value: Float?): StringBuilder {
            if (value != null && value.isFinite()) sb.append(value)
            return sb
        }

        private fun appendNullableEnum(sb: StringBuilder, value: Enum<*>?): StringBuilder {
            if (value != null) sb.append(value.name)
            return sb
        }
    }
}
