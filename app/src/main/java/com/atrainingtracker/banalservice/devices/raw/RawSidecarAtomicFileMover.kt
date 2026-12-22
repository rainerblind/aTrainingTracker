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

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/**
 * Atomic sidecar finalizer replacing `.tmp` into target without pre-deleting an existing target
 * archive (`REQ-SET-147.3`, `ATT-10115`), plus $O(1)$-memory streaming GZIP single-header
 * finalization (`REQ-EXP-059.1`, `REQ-EXP-059.2`, `ATT-10625`).
 */
object RawSidecarAtomicFileMover {
    private const val STREAM_BUFFER_BYTES = 65_536

    @JvmStatic
    fun moveAtomically(tempFile: File, targetFile: File): Boolean {
        if (!tempFile.exists()) return false
        return try {
            Files.move(
                tempFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (_: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            } catch (_: IOException) {
                false
            }
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Reads line 1 from a GZIP-compressed sidecar [file] for O(1) metadata header checks, or `null`
     * if missing/empty/unreadable.
     */
    @JvmStatic
    fun readFirstLine(file: File): String? = if (!file.exists() || file.length() == 0L) {
        null
    } else {
        try {
            openGzipReader(file).use { it.readLine() }
        } catch (_: IOException) {
            null
        } catch (_: ZipException) {
            null
        }
    }

    /** Rewrites [file] with a new single header if [transformHeader] returns a replacement line. */
    @JvmStatic
    fun rewriteHeaderIfChanged(
        file: File?,
        metadataPrefix: String,
        csvHeaderPrefix: String,
        defaultCsvHeaderLine: String,
        transformHeader: (String) -> String?
    ): Boolean {
        val newHeader = file?.let(::readFirstLine)?.let(transformHeader)
        return if (file != null && newHeader != null) {
            rewriteWithSingleHeader(
                sourceFile = file,
                stagingFile = File(file.parentFile, "${file.name}.recovered.tmp"),
                targetFile = file,
                headerLine = newHeader,
                metadataPrefix = metadataPrefix,
                csvHeaderPrefix = csvHeaderPrefix,
                defaultCsvHeaderLine = defaultCsvHeaderLine
            )
        } else {
            false
        }
    }

    /**
     * Streams GZIP-compressed [sourceFile] into [stagingFile] with strictly one [headerLine] on
     * line 1 and one CSV header line on line 2, stripping all prior or mid-body [metadataPrefix]
     * lines in O(1) heap memory, then atomically replaces [targetFile] (`REQ-EXP-059.1`,
     * `REQ-EXP-059.2`).
     */
    @JvmStatic
    fun rewriteWithSingleHeader(
        sourceFile: File,
        stagingFile: File,
        targetFile: File,
        headerLine: String,
        metadataPrefix: String,
        csvHeaderPrefix: String,
        defaultCsvHeaderLine: String
    ): Boolean {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return false
        if (stagingFile.exists()) stagingFile.delete()
        val copiedOk = try {
            streamRewriteGzip(
                sourceFile = sourceFile,
                stagingFile = stagingFile,
                headerLine = headerLine,
                metadataPrefix = metadataPrefix,
                csvHeaderPrefix = csvHeaderPrefix,
                defaultCsvHeaderLine = defaultCsvHeaderLine
            )
        } catch (_: IOException) {
            false
        } catch (_: ZipException) {
            false
        } catch (_: SecurityException) {
            false
        }
        val movedOk = copiedOk && moveAtomically(stagingFile, targetFile)
        if (!movedOk && stagingFile.exists()) {
            stagingFile.delete()
        }
        return movedOk
    }

    private fun streamRewriteGzip(
        sourceFile: File,
        stagingFile: File,
        headerLine: String,
        metadataPrefix: String,
        csvHeaderPrefix: String,
        defaultCsvHeaderLine: String
    ): Boolean {
        return openGzipReader(sourceFile).use { reader ->
            openGzipWriter(stagingFile).use { writer ->
                writer.write(headerLine)
                writer.newLine()
                val rows = copyBodyLines(
                    reader = reader,
                    writer = writer,
                    metadataPrefix = metadataPrefix,
                    csvHeaderPrefix = csvHeaderPrefix,
                    defaultCsvHeaderLine = defaultCsvHeaderLine
                )
                writer.flush()
                rows > 0L
            }
        }
    }

    private fun copyBodyLines(
        reader: BufferedReader,
        writer: BufferedWriter,
        metadataPrefix: String,
        csvHeaderPrefix: String,
        defaultCsvHeaderLine: String
    ): Long {
        var csvHeaderWritten = false
        var dataRowsWritten = 0L
        var line = readLineSafely(reader)
        while (line != null) {
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith(metadataPrefix)) {
                val isCsvHeader = trimmed.startsWith(csvHeaderPrefix)
                csvHeaderWritten = writeCsvBodyLine(
                    line = line,
                    trimmed = trimmed,
                    isCsvHeader = isCsvHeader,
                    writer = writer,
                    defaultCsvHeaderLine = defaultCsvHeaderLine,
                    csvHeaderWritten = csvHeaderWritten
                )
                if (!isCsvHeader) {
                    dataRowsWritten++
                }
            }
            line = readLineSafely(reader)
        }
        return dataRowsWritten
    }

    private fun writeCsvBodyLine(
        line: String,
        trimmed: String,
        isCsvHeader: Boolean,
        writer: BufferedWriter,
        defaultCsvHeaderLine: String,
        csvHeaderWritten: Boolean
    ): Boolean {
        if (isCsvHeader) {
            if (!csvHeaderWritten) {
                writer.write(trimmed)
                writer.newLine()
            }
            return true
        }
        if (!csvHeaderWritten) {
            writer.write(defaultCsvHeaderLine)
            writer.newLine()
        }
        writer.write(line)
        writer.newLine()
        return true
    }

    private fun readLineSafely(reader: BufferedReader): String? = try {
        reader.readLine()
    } catch (_: EOFException) {
        null
    } catch (_: ZipException) {
        null
    }

    private fun openGzipReader(file: File): BufferedReader {
        val gzipIn = GZIPInputStream(
            BufferedInputStream(FileInputStream(file), STREAM_BUFFER_BYTES),
            STREAM_BUFFER_BYTES
        )
        return BufferedReader(InputStreamReader(gzipIn, StandardCharsets.UTF_8), STREAM_BUFFER_BYTES)
    }

    private fun openGzipWriter(file: File): BufferedWriter {
        val gzipOut = GZIPOutputStream(
            BufferedOutputStream(FileOutputStream(file), STREAM_BUFFER_BYTES),
            STREAM_BUFFER_BYTES
        )
        return BufferedWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8), STREAM_BUFFER_BYTES)
    }
}
