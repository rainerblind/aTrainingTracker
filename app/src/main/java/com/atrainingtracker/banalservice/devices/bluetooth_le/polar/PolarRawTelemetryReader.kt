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

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/**
 * Parsed raw telemetry session data (REQ-SET-117.2, REQ-EXP-046.1, ATT-8019, ATT-9349).
 */
data class PolarRawSession(
    val metadata: PolarRawMetadata,
    val rows: List<RawTelemetryRow>
)

/**
 * Fast, O(1)-memory streaming probe result for a Polar raw telemetry sidecar (`ATT-10008`,
 * `REQ-SET-117.1`, `REQ-EXP-053`).
 *
 * A sidecar with at least one valid telemetry row is treated fail-safe as live unless its
 * metadata explicitly declares `streamMode == "OFFLINE"`.
 */
data class PolarRawSidecarProbe(
    val hasValidDataRow: Boolean,
    val streamMode: String? = null
) {
    val isNonEmptyLiveSidecar: Boolean
        get() = hasValidDataRow && !streamMode.equals("OFFLINE", ignoreCase = true)
}

/**
 * Pure-JVM deterministic reader and replay parser for Polar raw telemetry GZIP sidecar archives
 * (REQ-SET-117.2, REQ-EXP-046.1, ATT-10008).
 *
 * Uses small-chunk [GZIPInputStream] reads (matching `PhoneRawTelemetryReader`), gracefully handles
 * truncated GZIP EOF, and strictly discards any non-newline-terminated trailing bytes.
 */
object PolarRawTelemetryReader {

    private const val METADATA_PREFIX = "# metadata:"
    private const val HEADER_PREFIX = "sensorTimestampNs,"
    private const val GZIP_READ_BUFFER_BYTES = 512
    private const val INFLATE_CHUNK_BYTES = 512
    private const val MAX_LINE_BYTES = 4096

    /**
     * Reads a `.polar_raw.csv.gz` file and parses its metadata header and channel frames.
     */
    @JvmStatic
    fun readFile(file: File): PolarRawSession {
        if (!file.exists() || file.length() == 0L) {
            return PolarRawSession(PolarRawMetadata(), emptyList())
        }
        return try {
            FileInputStream(file).use { fis ->
                readStream(fis)
            }
        } catch (_: IOException) {
            PolarRawSession(PolarRawMetadata(), emptyList())
        }
    }

    /**
     * Probes a `.polar_raw.csv.gz` or truncated `.polar_raw.csv.gz.tmp` file in O(1) memory,
     * short-circuiting immediately upon finding the first valid [RawTelemetryRow] (`ATT-10008`).
     */
    @JvmStatic
    fun probeFile(file: File): PolarRawSidecarProbe {
        if (!file.exists() || file.length() == 0L) {
            return PolarRawSidecarProbe(hasValidDataRow = false)
        }
        return try {
            FileInputStream(file).use { fis ->
                probeStream(fis)
            }
        } catch (_: IOException) {
            PolarRawSidecarProbe(hasValidDataRow = false)
        }
    }

    /**
     * Probes a GZIP compressed input stream in O(1) memory, stopping on the first valid
     * [RawTelemetryRow] without allocating a row list (`ATT-10008`).
     */
    @JvmStatic
    fun probeStream(inputStream: InputStream): PolarRawSidecarProbe {
        var streamMode: String? = null
        var hasValidRow = false
        forEachGzipLine(inputStream) { rawLine ->
            val trimmed = rawLine.trim()
            var keepReading = true
            if (trimmed.isNotEmpty()) {
                when {
                    trimmed.startsWith(METADATA_PREFIX) -> {
                        parseMetadataOrNull(trimmed)?.let { streamMode = it.streamMode }
                    }
                    trimmed.startsWith(HEADER_PREFIX) -> Unit
                    RawTelemetryRow.fromCsvLine(trimmed) != null -> {
                        hasValidRow = true
                        keepReading = false
                    }
                }
            }
            keepReading
        }
        return PolarRawSidecarProbe(hasValidDataRow = hasValidRow, streamMode = streamMode)
    }

    /**
     * Reads from a GZIP compressed input stream in small chunks without Android or `org.json`
     * runtime dependencies.
     */
    @JvmStatic
    fun readStream(inputStream: InputStream): PolarRawSession {
        var metadata = PolarRawMetadata()
        val rows = ArrayList<RawTelemetryRow>()
        forEachGzipLine(inputStream) { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty()) {
                when {
                    trimmed.startsWith(METADATA_PREFIX) -> {
                        parseMetadataOrNull(trimmed)?.let { metadata = it }
                    }
                    trimmed.startsWith(HEADER_PREFIX) -> Unit
                    else -> RawTelemetryRow.fromCsvLine(trimmed)?.let { rows.add(it) }
                }
            }
            true
        }
        return PolarRawSession(metadata, rows)
    }

    private class LineAccumulator(
        val buffer: ByteArrayOutputStream = ByteArrayOutputStream(INFLATE_CHUNK_BYTES),
        var overflow: Boolean = false
    )

    private fun forEachGzipLine(inputStream: InputStream, onLine: (String) -> Boolean) {
        try {
            GZIPInputStream(inputStream, GZIP_READ_BUFFER_BYTES).use { drainGzipLines(it, onLine) }
        } catch (_: EOFException) {
            // Graceful truncated GZIP header/EOF handling
        } catch (_: ZipException) {
            // Graceful corrupt GZIP handling
        } catch (_: IOException) {
            // Graceful IO error handling
        }
    }

    private fun drainGzipLines(gzipIn: GZIPInputStream, onLine: (String) -> Boolean) {
        val chunk = ByteArray(INFLATE_CHUNK_BYTES)
        val acc = LineAccumulator()
        var n = readChunkSafely(gzipIn, chunk)
        while (n > 0 && processChunkBytes(chunk, n, acc, onLine)) {
            n = readChunkSafely(gzipIn, chunk)
        }
    }

    private fun processChunkBytes(
        chunk: ByteArray,
        length: Int,
        acc: LineAccumulator,
        onLine: (String) -> Boolean
    ): Boolean {
        for (i in 0 until length) {
            val b = chunk[i]
            if (b == '\n'.code.toByte()) {
                if (!flushAccumulatedLine(acc, onLine)) return false
            } else if (b != '\r'.code.toByte() && !acc.overflow) {
                if (acc.buffer.size() < MAX_LINE_BYTES) acc.buffer.write(b.toInt()) else acc.overflow = true
            }
        }
        return true
    }

    private fun flushAccumulatedLine(acc: LineAccumulator, onLine: (String) -> Boolean): Boolean {
        val line = if (!acc.overflow && acc.buffer.size() > 0) {
            acc.buffer.toString(StandardCharsets.UTF_8.name())
        } else {
            null
        }
        acc.buffer.reset()
        acc.overflow = false
        return line == null || onLine(line)
    }

    private fun readChunkSafely(gzipIn: GZIPInputStream, chunk: ByteArray): Int {
        return try {
            gzipIn.read(chunk)
        } catch (_: EOFException) {
            -1
        } catch (_: ZipException) {
            -1
        } catch (_: IOException) {
            -1
        }
    }

    private fun parseMetadataOrNull(line: String): PolarRawMetadata? {
        val jsonStr = line.substring(METADATA_PREFIX.length).trim()
        return PolarRawMetadata.fromJsonStringOrNull(jsonStr)
    }
}
