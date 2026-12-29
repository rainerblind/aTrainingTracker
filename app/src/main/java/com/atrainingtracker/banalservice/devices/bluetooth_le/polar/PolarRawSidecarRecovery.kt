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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.devices.raw.RawSidecarAtomicFileMover
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/**
 * Crash-recovery salvage helper for truncated `.polar_raw.csv.gz.tmp` sidecar files
 * (`ATT-9344`, `REQ-STB-025.2`, `ATT-9752`, `REQ-EXP-053.4`).
 *
 * When the process terminates mid-recording (e.g., OOM/SIGKILL), `GZIPOutputStream.close()` never
 * writes the RFC-1952 CRC32/ISIZE footer, leaving a truncated `.tmp` archive on disk. This helper
 * atomically moves the `.tmp` (or prior finalized `.polar_raw.csv.gz`) to `.salvage`, decompresses
 * every complete deflate block via [GZIPInputStream] (gracefully terminating on [EOFException] /
 * [ZipException]), validates every CSV data line through [RawTelemetryRow.fromCsvLine] to drop any
 * crash-truncated partial trailing line, normalizes v1/v2 rows into uniform 12-column Schema v2
 * output under [RawTelemetryRow.CSV_HEADER_V2], forwards valid mid-stream `# metadata:` updates,
 * and reports per-`(deviceId, channel)` `maxElapsedMs` monotonicity floors.
 */
object PolarRawSidecarRecovery {

    private const val TAG = "PolarRawSidecarRecovery"
    private const val METADATA_PREFIX = "# metadata:"
    private const val HEADER_PREFIX = "sensorTimestampNs,"
    private const val SALVAGE_SUFFIX = ".salvage"
    private const val GZIP_READ_BUFFER_BYTES = 512
    private const val INFLATE_CHUNK_BYTES = 256
    private const val MAX_LINE_BYTES = 4096
    private const val LINE_BUFFER_CAPACITY = 128

    data class SalvageResult(
        val metadata: PolarRawMetadata,
        val salvagedRowCount: Long,
        val maxElapsedMs: Long = 0L,
        val maxElapsedMsByDeviceChannel: Map<Pair<String, RawTelemetryChannel>, Long> = emptyMap(),
        val line1Metadata: PolarRawMetadata? = null,
        val hadMidStreamMetadata: Boolean = false
    )

    /**
     * Atomically stages an existing `.tmp` (preferred, or existing finalized `.polar_raw.csv.gz`)
     * to a `.salvage` file before opening a fresh output `.tmp` stream. Returns `null` if neither
     * exists or is empty.
     */
    @JvmStatic
    fun prepareSalvageSource(tempFile: File, targetFile: File): File? {
        val source = when {
            tempFile.exists() && tempFile.length() > 0L -> tempFile
            targetFile.exists() && targetFile.length() > 0L -> targetFile
            else -> return null
        }
        val salvageFile = File(source.parentFile, "${tempFile.name}$SALVAGE_SUFFIX")
        if (salvageFile.exists()) {
            salvageFile.delete()
        }
        return if (source.renameTo(salvageFile)) {
            salvageFile
        } else {
            Log.w(TAG, "Failed to stage ${source.name} to ${salvageFile.name} for salvage")
            null
        }
    }

    /**
     * Reads complete metadata and validated CSV rows from [salvageFile] (which may be a truncated
     * GZIP stream), writes the Schema v2 header (`# metadata:` + [RawTelemetryRow.CSV_HEADER_V2])
     * and every valid row normalized to 12 columns into [targetWriter], forwards valid mid-stream
     * `# metadata:` updates, and deletes [salvageFile].
     */
    @JvmStatic
    fun salvageIntoWriter(
        salvageFile: File?,
        targetWriter: BufferedWriter,
        fallbackMetadata: PolarRawMetadata
    ): SalvageResult {
        val v2Fallback = ensureSchemaV2(fallbackMetadata)
        if (salvageFile == null || !salvageFile.exists() || salvageFile.length() == 0L) {
            salvageFile?.delete()
            writeHeader(targetWriter, v2Fallback)
            return SalvageResult(v2Fallback, 0L)
        }

        var resolvedMetadata = v2Fallback
        var line1Metadata: PolarRawMetadata? = null
        var hadMidStreamMetadata = false
        var headerWritten = false
        var salvagedCount = 0L
        var maxElapsedMs = 0L
        val maxByDeviceChannel = HashMap<Pair<String, RawTelemetryChannel>, Long>()
        val rowBuffer = StringBuilder(LINE_BUFFER_CAPACITY)

        try {
            FileInputStream(salvageFile).use { fis ->
                GZIPInputStream(fis, GZIP_READ_BUFFER_BYTES).use { gzipIn ->
                    val chunk = ByteArray(INFLATE_CHUNK_BYTES)
                    val lineBuf = ByteArrayOutputStream(INFLATE_CHUNK_BYTES)
                    var overflowLine = false

                    // Read small byte chunks directly from GZIPInputStream rather than wrapping in
                    // BufferedReader/InputStreamReader (whose 8 KB StreamDecoder pre-fill triggers
                    // EOFException before emitting early lines on truncated <8 KB streams).
                    while (true) {
                        val n = try {
                            gzipIn.read(chunk)
                        } catch (e: EOFException) {
                            Log.d(TAG, "Reached truncated GZIP EOF while salvaging ${salvageFile.name} after $salvagedCount rows: ${e.message}")
                            -1
                        } catch (e: ZipException) {
                            Log.w(TAG, "Truncated/corrupt GZIP tail in ${salvageFile.name} after $salvagedCount rows: ${e.message}")
                            -1
                        } catch (e: IOException) {
                            Log.w(TAG, "IOException reading ${salvageFile.name} after $salvagedCount rows: ${e.message}")
                            -1
                        }
                        if (n <= 0) break

                        for (i in 0 until n) {
                            val b = chunk[i]
                            if (b == '\n'.code.toByte()) {
                                if (!overflowLine && lineBuf.size() > 0) {
                                    val line = lineBuf.toString(StandardCharsets.UTF_8.name())
                                    val trimmed = line.trim()
                                    if (trimmed.isNotEmpty()) {
                                        when {
                                            trimmed.startsWith(METADATA_PREFIX) -> {
                                                val parsedMeta = parseMetadataOrNull(trimmed)
                                                if (parsedMeta != null) {
                                                    resolvedMetadata = ensureSchemaV2(parsedMeta)
                                                    if (headerWritten) {
                                                        hadMidStreamMetadata = true
                                                        targetWriter.write("$METADATA_PREFIX ${resolvedMetadata.toJsonString()}")
                                                        targetWriter.newLine()
                                                    }
                                                }
                                            }
                                            trimmed.startsWith(HEADER_PREFIX) -> Unit
                                            else -> {
                                                // Validate line structure to drop crash-truncated partial rows (REQ-STB-025.2)
                                                // and normalize v1/v2 rows to uniform 12-column v2 CSV (REQ-EXP-053.4).
                                                val parsedRow = RawTelemetryRow.fromCsvLine(trimmed)
                                                if (parsedRow != null) {
                                                    if (!headerWritten) {
                                                        writeHeader(targetWriter, resolvedMetadata)
                                                        line1Metadata = resolvedMetadata
                                                        headerWritten = true
                                                    }
                                                    rowBuffer.setLength(0)
                                                    parsedRow.appendCsvLine(rowBuffer, includeDeviceIdColumn = true)
                                                    targetWriter.append(rowBuffer)
                                                    targetWriter.newLine()
                                                    salvagedCount++
                                                    if (parsedRow.elapsedMs > maxElapsedMs) {
                                                        maxElapsedMs = parsedRow.elapsedMs
                                                    }
                                                    val key = parsedRow.deviceId to parsedRow.channel
                                                    val prevMax = maxByDeviceChannel[key]
                                                    if (prevMax == null || parsedRow.elapsedMs > prevMax) {
                                                        maxByDeviceChannel[key] = parsedRow.elapsedMs
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                lineBuf.reset()
                                overflowLine = false
                            } else if (!overflowLine) {
                                if (lineBuf.size() < MAX_LINE_BYTES) {
                                    lineBuf.write(b.toInt() and 0xFF)
                                } else {
                                    overflowLine = true
                                }
                            }
                        }
                    }
                    // Any remaining non-newline-terminated trailing bytes in lineBuf are dropped
                    // intentionally because a crash-truncated tail without '\n' may be incomplete.
                }
            }
        } catch (e: EOFException) {
            Log.d(TAG, "Truncated GZIP stream header/tail in ${salvageFile.name} (salvaged=$salvagedCount): ${e.message}")
        } catch (e: ZipException) {
            Log.w(TAG, "Invalid GZIP stream in ${salvageFile.name} (salvaged=$salvagedCount): ${e.message}")
        } catch (e: IOException) {
            Log.w(TAG, "IOException opening ${salvageFile.name} for salvage: ${e.message}")
        } finally {
            salvageFile.delete()
        }

        if (!headerWritten) {
            writeHeader(targetWriter, resolvedMetadata)
            line1Metadata = resolvedMetadata
        }
        return SalvageResult(
            metadata = resolvedMetadata,
            salvagedRowCount = salvagedCount,
            maxElapsedMs = maxElapsedMs,
            maxElapsedMsByDeviceChannel = maxByDeviceChannel,
            line1Metadata = line1Metadata,
            hadMidStreamMetadata = hadMidStreamMetadata
        )
    }

    /**
     * Offline/export-time fallback: if an abandoned `.polar_raw.csv.gz.tmp` exists for
     * [fileBaseName] while no valid finalized `.polar_raw.csv.gz` exists yet, salvages all
     * complete valid rows into a valid RFC-1952 `.polar_raw.csv.gz` file. Leaves zero orphan
     * files if the `.tmp` contains zero recoverable rows (`REQ-SET-117.1`, `REQ-STB-025.2`).
     */
    @JvmStatic
    fun recoverAbandonedTmpToFinal(context: Context, fileBaseName: String): Boolean {
        if (fileBaseName.isBlank() || PolarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName)) return false
        val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        val targetFile = PolarRawTelemetryRecorder.getSidecarFile(context, fileBaseName)
        if (targetFile.exists() && targetFile.length() > 0L) {
            return true
        }
        val tempFile = File(
            dir,
            "$fileBaseName${PolarRawTelemetryRecorder.SIDECAR_EXTENSION}${PolarRawTelemetryRecorder.TMP_EXTENSION}"
        )
        if (!tempFile.exists() || tempFile.length() == 0L) {
            if (tempFile.exists()) tempFile.delete()
            return false
        }

        val salvageFile = prepareSalvageSource(tempFile, targetFile) ?: return false
        val rebuiltTmp = File(dir, "${tempFile.name}.rebuilt")
        var salvageResult: SalvageResult? = null
        try {
            FileOutputStream(rebuiltTmp).use { fos ->
                GZIPOutputStream(fos, true).use { gzipOut ->
                    BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                        val result = salvageIntoWriter(
                            salvageFile,
                            writer,
                            PolarRawMetadata(schemaVersion = 2, streamMode = "LIVE")
                        )
                        salvageResult = result
                        writer.flush()
                    }
                }
            }
            val result = salvageResult
            if (result != null && result.salvagedRowCount > 0L) {
                return finalizeRecoveredArchive(dir, rebuiltTmp, targetFile, fileBaseName, result)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Failed to recover abandoned .tmp sidecar for $fileBaseName: ${e.message}")
        }
        rebuiltTmp.delete()
        return false
    }

    private fun finalizeRecoveredArchive(
        dir: File,
        rebuiltTmp: File,
        targetFile: File,
        fileBaseName: String,
        result: SalvageResult
    ): Boolean {
        val needsRewrite = result.hadMidStreamMetadata || result.metadata != result.line1Metadata
        if (needsRewrite) {
            val stagingFile = File(dir, "${targetFile.name}.recovered.tmp")
            val rewritten = RawSidecarAtomicFileMover.rewriteWithSingleHeader(
                sourceFile = rebuiltTmp,
                stagingFile = stagingFile,
                targetFile = targetFile,
                headerLine = "$METADATA_PREFIX ${result.metadata.toJsonString()}",
                metadataPrefix = METADATA_PREFIX,
                csvHeaderPrefix = HEADER_PREFIX,
                defaultCsvHeaderLine = RawTelemetryRow.CSV_HEADER_V2
            )
            if (rewritten) {
                rebuiltTmp.delete()
                logRecoveredArchive(fileBaseName, result.salvagedRowCount, targetFile.name)
                return true
            }
        }
        val moved = RawSidecarAtomicFileMover.moveAtomically(rebuiltTmp, targetFile)
        if (moved) {
            logRecoveredArchive(fileBaseName, result.salvagedRowCount, targetFile.name)
        } else {
            Log.w(TAG, "Failed to rename rebuilt sidecar ${rebuiltTmp.name} -> ${targetFile.name}")
        }
        return moved
    }

    private fun logRecoveredArchive(fileBaseName: String, salvagedRowCount: Long, targetName: String) {
        Log.i(TAG, "Recovered abandoned .tmp sidecar for $fileBaseName ($salvagedRowCount rows -> $targetName)")
    }

    private fun ensureSchemaV2(metadata: PolarRawMetadata): PolarRawMetadata {
        return if (metadata.schemaVersion < 2) metadata.copy(schemaVersion = 2) else metadata
    }

    private fun writeHeader(writer: BufferedWriter, metadata: PolarRawMetadata) {
        writer.write("$METADATA_PREFIX ${metadata.toJsonString()}")
        writer.newLine()
        writer.write(RawTelemetryRow.CSV_HEADER_V2)
        writer.newLine()
    }

    private fun parseMetadataOrNull(line: String): PolarRawMetadata? {
        val jsonStr = line.substring(METADATA_PREFIX.length).trim()
        return PolarRawMetadata.fromJsonStringOrNull(jsonStr)
    }
}
