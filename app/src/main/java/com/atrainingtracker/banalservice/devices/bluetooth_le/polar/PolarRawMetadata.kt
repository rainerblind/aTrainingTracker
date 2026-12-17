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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

/**
 * Per-device hardware & streaming metadata entry in Schema v2 Polar raw telemetry sidecars
 * (`REQ-EXP-053.3`, `ATT-9752`).
 *
 * Pure JVM (zero Android or `org.json` dependencies).
 */
data class PolarRawDeviceMetadata(
    val deviceId: String,
    val sensorModel: String = "",
    val firmwareVersion: String = "",
    val accRateHz: Int = 0,
    val gyroRateHz: Int = 0
) {
    fun appendJson(sb: StringBuilder) {
        sb.append('{')
        sb.append("\"deviceId\":\"").append(PolarRawMetadata.escapeJson(deviceId)).append('"')
        sb.append(",\"sensorModel\":\"").append(PolarRawMetadata.escapeJson(sensorModel)).append('"')
        sb.append(",\"firmwareVersion\":\"").append(PolarRawMetadata.escapeJson(firmwareVersion)).append('"')
        sb.append(",\"accRateHz\":").append(accRateHz)
        sb.append(",\"gyroRateHz\":").append(gyroRateHz)
        sb.append('}')
    }
}

/**
 * Metadata header for Polar raw telemetry sidecars (`REQ-SET-117.2`, `REQ-EXP-046.1`,
 * `REQ-EXP-053.3`, `ATT-8019`, `ATT-9349`, `ATT-9752`).
 *
 * Pure JVM (zero Android or `org.json` dependencies) so standalone offline replay (`:app:replayRawTelemetry`)
 * parses `.polar_raw.csv.gz` archives identically on JVM and Android.
 */
data class PolarRawMetadata(
    val schemaVersion: Int = 1,
    val appVersion: String = "5.0.0",
    val sensorModel: String = "",
    val firmwareVersion: String = "",
    val streamMode: String = "LIVE", // "LIVE" or "OFFLINE"
    val accRateHz: Int = 0,
    val gyroRateHz: Int = 0,
    val sportId: Int = 0,
    val bSportType: String = "",
    val sportDbId: Long? = null,
    val poolLengthM: Float? = null,
    val devices: List<PolarRawDeviceMetadata> = emptyList()
) {
    fun toJsonString(): String {
        val sb = StringBuilder(if (devices.isEmpty()) 192 else 256 + devices.size * 112)
        sb.append('{')
        sb.append("\"schemaVersion\":").append(schemaVersion)
        sb.append(",\"appVersion\":\"").append(escapeJson(appVersion)).append('"')
        sb.append(",\"sensorModel\":\"").append(escapeJson(sensorModel)).append('"')
        sb.append(",\"firmwareVersion\":\"").append(escapeJson(firmwareVersion)).append('"')
        sb.append(",\"streamMode\":\"").append(escapeJson(streamMode)).append('"')
        sb.append(",\"accRateHz\":").append(accRateHz)
        sb.append(",\"gyroRateHz\":").append(gyroRateHz)
        sb.append(",\"sportId\":").append(sportId)
        if (bSportType.isNotBlank()) {
            sb.append(",\"bSportType\":\"").append(escapeJson(bSportType)).append('"')
        }
        if (sportDbId != null) {
            sb.append(",\"sportDbId\":").append(sportDbId)
        }
        if (poolLengthM != null && poolLengthM.isFinite()) {
            sb.append(",\"poolLength_m\":").append(poolLengthM.toDouble())
        }
        if (devices.isNotEmpty()) {
            sb.append(",\"devices\":[")
            for (i in devices.indices) {
                if (i > 0) sb.append(',')
                devices[i].appendJson(sb)
            }
            sb.append(']')
        }
        sb.append('}')
        return sb.toString()
    }

    companion object {
        private val SCHEMA_VER_RE = Regex("\"schemaVersion\"\\s*:\\s*(-?\\d+)")
        private val ACC_RATE_RE = Regex("\"accRateHz\"\\s*:\\s*(-?\\d+)")
        private val GYRO_RATE_RE = Regex("\"gyroRateHz\"\\s*:\\s*(-?\\d+)")
        private val SPORT_ID_RE = Regex("\"sportId\"\\s*:\\s*(-?\\d+)")
        private val B_SPORT_TYPE_RE = Regex("\"bSportType\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val SPORT_DB_ID_RE = Regex("\"sportDbId\"\\s*:\\s*(-?\\d+)")
        private val POOL_LEN_RE = Regex("\"poolLength_m\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)")
        private val APP_VER_RE = Regex("\"appVersion\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val SENSOR_MODEL_RE = Regex("\"sensorModel\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val FIRMWARE_RE = Regex("\"firmwareVersion\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val STREAM_MODE_RE = Regex("\"streamMode\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val DEVICE_ID_RE = Regex("\"deviceId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        private val DEVICES_KEY_RE = Regex("\"devices\"\\s*:\\s*\\[")

        /**
         * Parses a JSON object string into [PolarRawMetadata], returning `null` if malformed or
         * unbalanced so corrupt inline `# metadata:` lines cannot clobber a valid earlier snapshot
         * (`REQ-EXP-053.3`).
         */
        @JvmStatic
        fun fromJsonStringOrNull(jsonStr: String): PolarRawMetadata? {
            val trimmed = jsonStr.trim()
            if (trimmed.length < 2 || !trimmed.startsWith("{") || !trimmed.endsWith("}")) {
                return null
            }
            if (!hasBalancedJsonDelimiters(trimmed)) {
                return null
            }

            // Excise nested "devices":[...] span before running top-level regexes so nested keys
            // (sensorModel, firmwareVersion, accRateHz, gyroRateHz) never bleed into top-level fields.
            val devicesSpan = findDevicesArraySpan(trimmed)
            val parsedDevices = if (devicesSpan != null) {
                parseDevicesArray(trimmed.substring(devicesSpan.arrayStart, devicesSpan.arrayEnd + 1))
            } else {
                emptyList()
            }
            val topLevel = if (devicesSpan != null) {
                trimmed.substring(0, devicesSpan.keyStart) + trimmed.substring(devicesSpan.arrayEnd + 1)
            } else {
                trimmed
            }

            val schemaMatch = SCHEMA_VER_RE.find(topLevel)
            val appVerMatch = APP_VER_RE.find(topLevel)
            val sensorModelMatch = SENSOR_MODEL_RE.find(topLevel)
            val firmwareMatch = FIRMWARE_RE.find(topLevel)
            val streamModeMatch = STREAM_MODE_RE.find(topLevel)
            val accRateMatch = ACC_RATE_RE.find(topLevel)
            val gyroRateMatch = GYRO_RATE_RE.find(topLevel)
            val sportIdMatch = SPORT_ID_RE.find(topLevel)
            val bSportTypeMatch = B_SPORT_TYPE_RE.find(topLevel)
            val sportDbIdMatch = SPORT_DB_ID_RE.find(topLevel)
            val poolLenMatch = POOL_LEN_RE.find(topLevel)

            val recognizedAny = schemaMatch != null || appVerMatch != null || sensorModelMatch != null ||
                firmwareMatch != null || streamModeMatch != null || accRateMatch != null ||
                gyroRateMatch != null || sportIdMatch != null || bSportTypeMatch != null ||
                sportDbIdMatch != null || poolLenMatch != null || devicesSpan != null
            if (!recognizedAny && trimmed != "{}") {
                return null
            }

            return PolarRawMetadata(
                schemaVersion = schemaMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1,
                appVersion = appVerMatch?.groupValues?.get(1)?.let(::unescapeJson) ?: "5.0.0",
                sensorModel = sensorModelMatch?.groupValues?.get(1)?.let(::unescapeJson) ?: "",
                firmwareVersion = firmwareMatch?.groupValues?.get(1)?.let(::unescapeJson) ?: "",
                streamMode = streamModeMatch?.groupValues?.get(1)?.let(::unescapeJson) ?: "LIVE",
                accRateHz = accRateMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                gyroRateHz = gyroRateMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                sportId = sportIdMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                bSportType = bSportTypeMatch?.groupValues?.get(1)?.let(::unescapeJson) ?: "",
                sportDbId = sportDbIdMatch?.groupValues?.get(1)?.toLongOrNull(),
                poolLengthM = poolLenMatch?.groupValues?.get(1)?.toDoubleOrNull()?.toFloat(),
                devices = parsedDevices
            )
        }

        /**
         * Parses a JSON object string into [PolarRawMetadata], returning default [PolarRawMetadata]
         * if malformed rather than throwing Android-specific exceptions.
         */
        @JvmStatic
        fun fromJsonString(jsonStr: String): PolarRawMetadata {
            return fromJsonStringOrNull(jsonStr) ?: PolarRawMetadata()
        }

        private data class DevicesSpan(
            val keyStart: Int,
            val arrayStart: Int,
            val arrayEnd: Int
        )

        private fun hasBalancedJsonDelimiters(json: String): Boolean {
            var inString = false
            var escaped = false
            var braceDepth = 0
            var bracketDepth = 0
            for (i in json.indices) {
                val ch = json[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{' -> braceDepth++
                    '}' -> {
                        braceDepth--
                        if (braceDepth < 0) return false
                    }
                    '[' -> bracketDepth++
                    ']' -> {
                        bracketDepth--
                        if (bracketDepth < 0) return false
                    }
                }
            }
            return !inString && braceDepth == 0 && bracketDepth == 0
        }

        private fun findDevicesArraySpan(json: String): DevicesSpan? {
            var inString = false
            var escaped = false
            var braceDepth = 0
            var bracketDepth = 0
            var i = 0
            while (i < json.length) {
                val ch = json[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    i++
                    continue
                }
                if (braceDepth == 1 && bracketDepth == 0 && ch == '"') {
                    val match = DEVICES_KEY_RE.matchAt(json, i)
                    if (match != null) {
                        val arrayStart = match.range.last
                        val arrayEnd = findMatchingBracketEnd(json, arrayStart) ?: return null
                        return DevicesSpan(keyStart = i, arrayStart = arrayStart, arrayEnd = arrayEnd)
                    }
                }
                when (ch) {
                    '"' -> inString = true
                    '{' -> braceDepth++
                    '}' -> braceDepth--
                    '[' -> bracketDepth++
                    ']' -> bracketDepth--
                }
                i++
            }
            return null
        }

        private fun findMatchingBracketEnd(json: String, openIndex: Int): Int? {
            var inString = false
            var escaped = false
            var depth = 0
            for (i in openIndex until json.length) {
                val ch = json[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            return null
        }

        private fun parseDevicesArray(arrayJson: String): List<PolarRawDeviceMetadata> {
            val result = ArrayList<PolarRawDeviceMetadata>()
            var inString = false
            var escaped = false
            var braceDepth = 0
            var objStart = -1
            for (i in arrayJson.indices) {
                val ch = arrayJson[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{' -> {
                        if (braceDepth == 0) objStart = i
                        braceDepth++
                    }
                    '}' -> {
                        braceDepth--
                        if (braceDepth == 0 && objStart >= 0) {
                            val objStr = arrayJson.substring(objStart, i + 1)
                            parseDeviceObject(objStr)?.let(result::add)
                            objStart = -1
                        }
                    }
                }
            }
            return result
        }

        private fun parseDeviceObject(objStr: String): PolarRawDeviceMetadata? {
            val deviceId = DEVICE_ID_RE.find(objStr)?.groupValues?.get(1)?.let(::unescapeJson) ?: return null
            return PolarRawDeviceMetadata(
                deviceId = deviceId,
                sensorModel = SENSOR_MODEL_RE.find(objStr)?.groupValues?.get(1)?.let(::unescapeJson) ?: "",
                firmwareVersion = FIRMWARE_RE.find(objStr)?.groupValues?.get(1)?.let(::unescapeJson) ?: "",
                accRateHz = ACC_RATE_RE.find(objStr)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                gyroRateHz = GYRO_RATE_RE.find(objStr)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            )
        }

        internal fun escapeJson(value: String): String {
            val out = StringBuilder(value.length + 8)
            for (ch in value) {
                when (ch) {
                    '\\' -> out.append("\\\\")
                    '"' -> out.append("\\\"")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (ch.code >= 0x20) out.append(ch)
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
                    when (val next = value[i + 1]) {
                        '\\' -> out.append('\\')
                        '"' -> out.append('"')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (i + 5 < value.length) {
                                val code = value.substring(i + 2, i + 6).toIntOrNull(16)
                                if (code != null) {
                                    out.append(code.toChar())
                                    i += 6
                                    continue
                                }
                            }
                            out.append('u')
                        }
                        else -> out.append(next)
                    }
                    i += 2
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }
    }
}
