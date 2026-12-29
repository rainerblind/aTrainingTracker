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

import android.content.Context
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
 * Crash-recovery salvage helper for truncated `.radar_raw.csv.gz.tmp` sidecar archives
 * (`REQ-EXP-056.3`, `ATT-10547`, mirroring [PhoneRawSidecarRecovery]).
 *
 * Stages an abandoned `.tmp` (or prior finalized `.radar_raw.csv.gz`) to `.salvage`,
 * decompresses complete deflate blocks via small-chunk [GZIPInputStream] reads, validates
 * every row with [RadarRawTelemetryRow.fromCsvLine] to drop crash-truncated tails, tracks
 * `maxFrameSeq` for monotonic resume offsets, and atomically finalizes valid RFC-1952 archives
 * via [RawSidecarAtomicFileMover].
 */
object RadarRawSidecarRecovery {

    const val SALVAGE_SUFFIX = ".salvage"
    const val RECOVERED_TMP_SUFFIX = ".recovered.tmp"
    private const val GZIP_READ_BUFFER_BYTES = 512
    private const val INFLATE_CHUNK_BYTES = 256
    private const val MAX_LINE_BYTES = 4096

    /** Summary returned after salvaging intact rows into a target writer. */
    data class SalvageResult(
        val metadata: RadarRawMetadata,
        val salvagedRowCount: Long,
        val maxFrameSeq: Long = 0L
    )

    private class SalvageState(var metadata: RadarRawMetadata) {
        var headerWritten = false
        var salvagedCount = 0L
        var maxFrameSeq = 0L
    }

    /**
     * Atomically moves an existing `.tmp` (preferred) or finalized `.radar_raw.csv.gz` to a
     * `.salvage` staging file before opening a fresh output stream.
     */
    @JvmStatic
    fun prepareSalvageSource(tempFile: File, targetFile: File): File? {
        val source = when {
            tempFile.exists() && tempFile.length() > 0L -> tempFile
            targetFile.exists() && targetFile.length() > 0L -> targetFile
            else -> null
        } ?: return null
        val salvageFile = File(source.parentFile, "${tempFile.name}$SALVAGE_SUFFIX")
        if (salvageFile.exists()) {
            salvageFile.delete()
        }
        return if (source.renameTo(salvageFile)) salvageFile else null
    }

    /**
     * Reads complete metadata and validated CSV rows from [salvageFile], writes the header and
     * every intact row into [targetWriter], and deletes [salvageFile].
     */
    @JvmStatic
    fun salvageIntoWriter(
        salvageFile: File?,
        targetWriter: BufferedWriter,
        fallbackMetadata: RadarRawMetadata
    ): SalvageResult {
        if (salvageFile == null || !salvageFile.exists() || salvageFile.length() == 0L) {
            salvageFile?.delete()
            writeHeader(targetWriter, fallbackMetadata)
            return SalvageResult(fallbackMetadata, 0L, 0L)
        }

        val state = SalvageState(fallbackMetadata)
        try {
            FileInputStream(salvageFile).use { fis ->
                GZIPInputStream(fis, GZIP_READ_BUFFER_BYTES).use { gzipIn ->
                    inflateLinesIntoWriter(gzipIn, targetWriter, fallbackMetadata, state)
                }
            }
        } catch (_: IOException) {
            // Truncated or unreadable GZIP header — fall through and emit clean header
        } finally {
            salvageFile.delete()
        }

        if (!state.headerWritten) {
            writeHeader(targetWriter, state.metadata)
        }
        return SalvageResult(state.metadata, state.salvagedCount, state.maxFrameSeq)
    }

    private class LineAccumulator {
        val lineBuf = ByteArrayOutputStream(INFLATE_CHUNK_BYTES)
        var overflowLine = false
    }

    private fun inflateLinesIntoWriter(
        gzipIn: GZIPInputStream,
        targetWriter: BufferedWriter,
        fallbackMetadata: RadarRawMetadata,
        state: SalvageState
    ) {
        val chunk = ByteArray(INFLATE_CHUNK_BYTES)
        val acc = LineAccumulator()

        while (true) {
            val n = readChunkSafely(gzipIn, chunk)
            if (n <= 0) break
            for (i in 0 until n) {
                processChunkByte(chunk[i], acc, targetWriter, fallbackMetadata, state)
            }
        }
        // Intentionally discard non-newline-terminated trailing bytes in lineBuf so a
        // crash-truncated trailing field is never salvaged into the output archive.
    }

    private fun processChunkByte(
        b: Byte,
        acc: LineAccumulator,
        targetWriter: BufferedWriter,
        fallbackMetadata: RadarRawMetadata,
        state: SalvageState
    ) {
        if (b == '\n'.code.toByte()) {
            if (!acc.overflowLine && acc.lineBuf.size() > 0) {
                val trimmed = acc.lineBuf.toString(StandardCharsets.UTF_8.name()).trim()
                if (trimmed.isNotEmpty()) {
                    processSalvageLine(trimmed, targetWriter, fallbackMetadata, state)
                }
            }
            acc.lineBuf.reset()
            acc.overflowLine = false
        } else if (b != '\r'.code.toByte() && !acc.overflowLine) {
            if (acc.lineBuf.size() < MAX_LINE_BYTES) {
                acc.lineBuf.write(b.toInt())
            } else {
                acc.overflowLine = true
            }
        }
    }

    private fun readChunkSafely(gzipIn: GZIPInputStream, chunk: ByteArray): Int = try {
        gzipIn.read(chunk)
    } catch (_: EOFException) {
        -1
    } catch (_: ZipException) {
        -1
    } catch (_: IOException) {
        -1
    }

    private fun processSalvageLine(
        trimmed: String,
        targetWriter: BufferedWriter,
        fallbackMetadata: RadarRawMetadata,
        state: SalvageState
    ) {
        when {
            trimmed.startsWith(RadarRawMetadata.METADATA_PREFIX) -> {
                if (!state.headerWritten) {
                    state.metadata = RadarRawMetadata.parseHeaderLine(trimmed) ?: fallbackMetadata
                }
            }
            trimmed == RadarRawTelemetryRow.CSV_HEADER -> Unit
            else -> {
                val parsed = RadarRawTelemetryRow.fromCsvLine(trimmed)
                if (parsed != null) {
                    if (!state.headerWritten) {
                        writeHeader(targetWriter, state.metadata)
                        state.headerWritten = true
                    }
                    targetWriter.write(trimmed)
                    targetWriter.newLine()
                    state.salvagedCount++
                    if (parsed.frameSeq > state.maxFrameSeq) {
                        state.maxFrameSeq = parsed.frameSeq
                    }
                }
            }
        }
    }

    /**
     * Recovers an abandoned `.radar_raw.csv.gz.tmp` file into a finalized valid RFC-1952
     * `.radar_raw.csv.gz` archive (export-time fallback). Returns `true` if a non-empty valid
     * archive was produced.
     */
    @JvmStatic
    fun recoverAbandonedTmpToFinal(tempFile: File, targetFile: File): Boolean {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            if (tempFile.exists()) tempFile.delete()
            return targetFile.exists() && targetFile.length() > 0L
        }
        val salvageFile = prepareSalvageSource(tempFile, targetFile)
        return if (salvageFile == null) {
            false
        } else {
            val recoveredTmp = File(targetFile.parentFile, "${targetFile.name}$RECOVERED_TMP_SUFFIX")
            if (recoveredTmp.exists()) recoveredTmp.delete()
            writeAndMoveRecovered(salvageFile, recoveredTmp, targetFile)
        }
    }

    private fun writeAndMoveRecovered(salvageFile: File, recoveredTmp: File, targetFile: File): Boolean {
        var success = false
        try {
            var salvagedRows = 0L
            GZIPOutputStream(FileOutputStream(recoveredTmp), true).use { gzipOut ->
                BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                    salvagedRows = salvageIntoWriter(salvageFile, writer, RadarRawMetadata()).salvagedRowCount
                    writer.flush()
                }
            }
            if (salvagedRows > 0L) {
                success = RawSidecarAtomicFileMover.moveAtomically(recoveredTmp, targetFile)
            }
        } catch (_: IOException) {
            success = false
        } finally {
            if (!success && recoveredTmp.exists()) {
                recoveredTmp.delete()
            }
        }
        return success
    }

    /**
     * Context-convenience overload for export-time and diagnostic bundle fallback
     * (`RawSensorSidecarFiles`). Refuses to touch `.tmp` while [fileBaseName] is actively
     * recording or draining (`REQ-EXP-056.3`, `REQ-EXP-056.4`).
     */
    @JvmStatic
    fun recoverAbandonedTmpToFinal(context: Context, fileBaseName: String): Boolean {
        val targetFile = if (RadarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName)) {
            null
        } else {
            RadarRawTelemetryRecorder.getSidecarFile(context, fileBaseName)
        }
        val tempFile = targetFile?.let { RadarRawTelemetryRecorder.getTempSidecarFile(context, fileBaseName) }
        return targetFile != null && tempFile != null && recoverAbandonedTmpToFinal(tempFile, targetFile)
    }

    /** Writes the `# metadata:` line and canonical 18-column CSV header into [writer]. */
    @JvmStatic
    fun writeHeader(writer: BufferedWriter, metadata: RadarRawMetadata) {
        writer.write(metadata.toHeaderLine())
        writer.newLine()
        writer.write(RadarRawTelemetryRow.CSV_HEADER)
        writer.newLine()
    }
}
