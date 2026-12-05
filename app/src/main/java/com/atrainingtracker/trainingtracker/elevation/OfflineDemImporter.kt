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

package com.atrainingtracker.trainingtracker.elevation

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Typed outcome for streaming `.hgt` / `.hgt.gz` tile installation (`REQ-MAP-081.6`). */
enum class DemTileStreamInstallStatus {
    SUCCESS,
    INSUFFICIENT_SPACE,
    CANCELLED,
    IO_ERROR,
    OVERSIZED,
    INVALID
}

/**
 * Security-hardened SAF `.hgt` & `.hgt.zip` / `.zip` and online `.hgt.gz` stream importer backing
 * [OfflineDemStorage] (`REQ-MAP-080.2`, `REQ-MAP-081.6`, `ATT-10046`, `ATT-10047`): enforces
 * Zip-Slip canonical containment, streaming byte caps (`<= 25,934,402` B/entry, `<= 256` tiles,
 * `<= 1 GiB`/archive), free-space headroom (`50 MiB`), exact SRTM3/SRTM1 byte length, and atomic
 * `.tmp` + `fd.sync()` + rename.
 */
@Suppress("TooGenericExceptionCaught")
internal object OfflineDemImporter {
    private const val COPY_BUFFER_BYTES: Int = 64 * 1024
    private const val MAGIC_MARK_BYTES: Int = 4
    private const val ZIP_MAGIC_0: Int = 0x50
    private const val ZIP_MAGIC_1: Int = 0x4B
    private const val GZIP_MAGIC_0: Int = 0x1F
    private const val GZIP_MAGIC_1: Int = 0x8B

    private class ZipImportState(
        var scannedEntries: Int = 0,
        var imported: Int = 0,
        var skipped: Int = 0,
        var bytes: Long = 0L,
        var insufficientSpace: Boolean = false,
        var aborted: Boolean = false
    )

    private sealed interface WriteOutcome {
        data class Success(val bytesWritten: Long) : WriteOutcome
        data object InsufficientSpace : WriteOutcome
        data object Cancelled : WriteOutcome
        data object IoError : WriteOutcome
        data object Oversized : WriteOutcome
        data object Invalid : WriteOutcome
    }

    fun importFromUris(
        context: Context,
        uris: List<Uri>,
        availableBytesProvider: (File) -> Long
    ): DemImportResult {
        val demDir = if (uris.isNotEmpty()) {
            OfflineDemStorage.getDemDirectory(context, createIfMissing = true)
        } else {
            null
        }
        return if (demDir == null) {
            DemImportResult(0, uris.size)
        } else {
            importUrisIntoDirectory(context, demDir, uris, availableBytesProvider)
        }
    }

    private fun importUrisIntoDirectory(
        context: Context,
        demDir: File,
        uris: List<Uri>,
        availableBytesProvider: (File) -> Long
    ): DemImportResult {
        var imported = 0
        var skipped = 0
        var noSpace = false
        for (uri in uris) {
            val res = importSingleUri(context, demDir, uri, availableBytesProvider)
            imported += res.importedCount
            skipped += res.skippedCount
            if (res.insufficientSpace) {
                noSpace = true
                break
            }
        }
        return DemImportResult(imported, skipped, noSpace)
    }

    fun importHgtStream(
        demDir: File,
        displayName: String?,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long
    ): DemImportResult {
        val baseName = displayName?.replace('\\', '/')?.substringAfterLast('/')
        val canonicalName = OfflineDemStorage.canonicalizeHgtFileName(baseName)
        val dirReady = canonicalName != null && (demDir.exists() || demDir.mkdirs())
        if (!dirReady) return DemImportResult(0, 1)
        return when (
            writeValidatedTileAtomically(
                demDir = demDir,
                canonicalName = canonicalName,
                inputStream = inputStream,
                maxBytesAllowed = HgtDemReader.SRTM1_FILE_SIZE_BYTES,
                availableBytesProvider = availableBytesProvider
            )
        ) {
            is WriteOutcome.Success -> {
                OfflineDemStorage.notifyDemStorageChanged()
                DemImportResult(1, 0)
            }
            WriteOutcome.InsufficientSpace -> DemImportResult(0, 1, insufficientSpace = true)
            WriteOutcome.Cancelled, WriteOutcome.IoError, WriteOutcome.Oversized, WriteOutcome.Invalid ->
                DemImportResult(0, 1)
        }
    }

    /**
     * Streams either a `.hgt.gz` (detected via GZIP magic `0x1F 0x8B`) or raw `.hgt` payload
     * directly to a bounded `.tmp` file, validates exact `SRTM1`/`SRTM3` length, syncs, and
     * atomically renames to [canonicalFileName] (`REQ-MAP-081.6`, `ATT-10047`).
     */
    fun importGzipOrRawHgtStream(
        demDir: File,
        canonicalFileName: String,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long,
        isCancelled: () -> Boolean,
        notifyStorage: Boolean
    ): DemTileStreamInstallStatus {
        val canonical = OfflineDemStorage.canonicalizeHgtFileName(canonicalFileName)
        val dirReady = canonical != null && (demDir.exists() || demDir.mkdirs())
        if (!dirReady) return DemTileStreamInstallStatus.INVALID
        val outcome = try {
            val buffered = BufferedInputStream(inputStream, COPY_BUFFER_BYTES)
            val isGzip = peekMagic(buffered, GZIP_MAGIC_0, GZIP_MAGIC_1)
            val effectiveStream: InputStream = if (isGzip) GZIPInputStream(buffered) else buffered
            effectiveStream.use { payloadStream ->
                writeValidatedTileAtomically(
                    demDir = demDir,
                    canonicalName = canonical,
                    inputStream = payloadStream,
                    maxBytesAllowed = HgtDemReader.SRTM1_FILE_SIZE_BYTES,
                    availableBytesProvider = availableBytesProvider,
                    isCancelled = isCancelled
                )
            }
        } catch (_: ZipException) {
            if (isCancelled()) WriteOutcome.Cancelled else WriteOutcome.Invalid
        } catch (_: IOException) {
            if (isCancelled()) WriteOutcome.Cancelled else WriteOutcome.IoError
        } catch (_: Throwable) {
            if (isCancelled()) WriteOutcome.Cancelled else WriteOutcome.Invalid
        }
        return when (outcome) {
            is WriteOutcome.Success -> {
                if (notifyStorage) OfflineDemStorage.notifyDemStorageChanged()
                DemTileStreamInstallStatus.SUCCESS
            }
            WriteOutcome.InsufficientSpace -> DemTileStreamInstallStatus.INSUFFICIENT_SPACE
            WriteOutcome.Cancelled -> DemTileStreamInstallStatus.CANCELLED
            WriteOutcome.IoError -> DemTileStreamInstallStatus.IO_ERROR
            WriteOutcome.Oversized -> DemTileStreamInstallStatus.OVERSIZED
            WriteOutcome.Invalid -> DemTileStreamInstallStatus.INVALID
        }
    }

    fun importZipStream(
        demDir: File,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long
    ): DemImportResult {
        if (!demDir.exists() && !demDir.mkdirs()) return DemImportResult(0, 1)
        val state = ZipImportState()
        try {
            ZipInputStream(inputStream).use { zis ->
                readAllZipEntries(demDir, zis, state, availableBytesProvider)
            }
        } catch (_: Throwable) {
            if (state.imported == 0) state.skipped = state.skipped.coerceAtLeast(1)
        }
        if (state.imported > 0) OfflineDemStorage.notifyDemStorageChanged()
        return DemImportResult(state.imported, state.skipped, state.insufficientSpace)
    }

    @Throws(IOException::class)
    private fun readAllZipEntries(
        demDir: File,
        zis: ZipInputStream,
        state: ZipImportState,
        availableBytesProvider: (File) -> Long
    ) {
        var entry = zis.nextEntry
        while (entry != null && !state.aborted && !state.insufficientSpace) {
            state.scannedEntries++
            if (state.scannedEntries > OfflineDemStorage.MAX_ZIP_ENTRIES) {
                state.aborted = true
                state.skipped++
            } else {
                if (!entry.isDirectory) {
                    processZipEntry(demDir, entry.name, zis, state, availableBytesProvider)
                }
                // Do NOT call closeEntry() on abort/oversized/insufficientSpace: it drains the rest of the entry!
                if (!state.aborted && !state.insufficientSpace) {
                    zis.closeEntry()
                }
            }
            entry = if (state.aborted || state.insufficientSpace) null else zis.nextEntry
        }
    }

    private fun processZipEntry(
        demDir: File,
        rawName: String,
        zis: ZipInputStream,
        state: ZipImportState,
        availableBytesProvider: (File) -> Long
    ) {
        if (OfflineDemStorage.isUnsafeZipEntryPath(rawName)) {
            state.skipped++
            return
        }
        val canonicalName = OfflineDemStorage.canonicalizeZipEntryToHgtName(rawName)
        if (canonicalName == null) {
            if (!OfflineDemStorage.isIgnoredZipMetadataEntry(rawName) &&
                rawName.endsWith(OfflineDemStorage.HGT_EXTENSION, ignoreCase = true)
            ) {
                state.skipped++
            }
            return
        }
        val budget = (OfflineDemStorage.MAX_ZIP_TOTAL_BYTES - state.bytes)
            .coerceAtMost(HgtDemReader.SRTM1_FILE_SIZE_BYTES)
        if (budget < HgtDemReader.SRTM3_FILE_SIZE_BYTES) {
            state.aborted = true
            state.skipped++
        } else {
            applyZipWriteOutcome(
                writeValidatedTileAtomically(demDir, canonicalName, zis, budget, availableBytesProvider),
                state
            )
        }
    }

    private fun applyZipWriteOutcome(outcome: WriteOutcome, state: ZipImportState) {
        when (outcome) {
            is WriteOutcome.Success -> {
                state.imported++
                state.bytes += outcome.bytesWritten
            }
            WriteOutcome.InsufficientSpace -> {
                state.insufficientSpace = true
                state.aborted = true
                state.skipped++
            }
            WriteOutcome.Cancelled -> {
                state.aborted = true
                state.skipped++
            }
            WriteOutcome.Oversized -> {
                state.aborted = true
                state.skipped++
            }
            WriteOutcome.IoError, WriteOutcome.Invalid -> state.skipped++
        }
    }

    private fun importSingleUri(
        context: Context,
        demDir: File,
        uri: Uri,
        availableBytesProvider: (File) -> Long
    ): DemImportResult {
        val displayName = queryDisplayName(context, uri)
        return try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                val buffered = BufferedInputStream(raw, COPY_BUFFER_BYTES)
                val isZip = displayName?.endsWith(OfflineDemStorage.ZIP_EXTENSION, ignoreCase = true) == true ||
                    peekZipMagic(buffered)
                if (isZip) {
                    importZipStream(demDir, buffered, availableBytesProvider)
                } else {
                    importHgtStream(demDir, displayName, buffered, availableBytesProvider)
                }
            } ?: DemImportResult(0, 1)
        } catch (_: Throwable) {
            DemImportResult(0, 1)
        }
    }

    private fun writeValidatedTileAtomically(
        demDir: File,
        canonicalName: String,
        inputStream: InputStream,
        maxBytesAllowed: Long,
        availableBytesProvider: (File) -> Long,
        isCancelled: () -> Boolean = { false }
    ): WriteOutcome {
        val targetFile = File(demDir, canonicalName)
        val tmpFile = File(demDir, ".$canonicalName.tmp")
        val inside = OfflineDemStorage.isInsideDirectory(targetFile, demDir) &&
            OfflineDemStorage.isInsideDirectory(tmpFile, demDir)
        val avail = if (inside) availableBytesProvider(demDir) else -1L
        val hasMinSpace = avail < 0L ||
            avail >= HgtDemReader.SRTM3_FILE_SIZE_BYTES + OfflineDemStorage.MIN_FREE_STORAGE_MARGIN_BYTES
        return when {
            isCancelled() -> WriteOutcome.Cancelled
            !inside -> WriteOutcome.Invalid
            !hasMinSpace -> WriteOutcome.InsufficientSpace
            else -> streamAndActivateTile(tmpFile, targetFile, inputStream, maxBytesAllowed, avail, isCancelled)
        }
    }

    private fun streamAndActivateTile(
        tmpFile: File,
        targetFile: File,
        inputStream: InputStream,
        maxBytesAllowed: Long,
        avail: Long,
        isCancelled: () -> Boolean
    ): WriteOutcome = try {
        val streamRes = copyBoundedToTmp(tmpFile, inputStream, maxBytesAllowed, avail, isCancelled)
        when {
            streamRes !is WriteOutcome.Success -> streamRes
            isCancelled() -> WriteOutcome.Cancelled
            HgtDemReader.HgtResolution.fromFileSize(streamRes.bytesWritten) == null -> WriteOutcome.Invalid
            atomicReplaceFile(tmpFile, targetFile) -> streamRes
            else -> WriteOutcome.Invalid
        }
    } catch (_: ZipException) {
        if (isCancelled()) WriteOutcome.Cancelled else WriteOutcome.Invalid
    } catch (_: IOException) {
        if (isCancelled()) WriteOutcome.Cancelled else WriteOutcome.IoError
    } finally {
        if (tmpFile.exists()) tmpFile.delete()
    }

    @Throws(IOException::class)
    private fun copyBoundedToTmp(
        tmpFile: File,
        input: InputStream,
        maxBytes: Long,
        avail: Long,
        isCancelled: () -> Boolean
    ): WriteOutcome {
        val spaceCap = if (avail >= 0L) avail - OfflineDemStorage.MIN_FREE_STORAGE_MARGIN_BYTES else Long.MAX_VALUE
        var written = 0L
        var failure: WriteOutcome? = null
        FileOutputStream(tmpFile).use { out ->
            val buf = ByteArray(COPY_BUFFER_BYTES)
            var read = input.read(buf)
            while (read >= 0 && failure == null) {
                written += read.toLong()
                failure = if (isCancelled()) {
                    WriteOutcome.Cancelled
                } else {
                    writeChunkIfWithinCaps(out, buf, read, written, maxBytes, spaceCap)
                }
                if (failure == null) read = input.read(buf)
            }
            if (failure == null) {
                out.flush()
                out.fd.sync()
            }
        }
        return failure ?: WriteOutcome.Success(written)
    }

    @Throws(IOException::class)
    private fun writeChunkIfWithinCaps(
        out: FileOutputStream,
        buf: ByteArray,
        read: Int,
        written: Long,
        maxBytes: Long,
        spaceCap: Long
    ): WriteOutcome? = when {
        read <= 0 -> null
        written > maxBytes -> WriteOutcome.Oversized
        written > spaceCap -> WriteOutcome.InsufficientSpace
        else -> {
            out.write(buf, 0, read)
            null
        }
    }

    private fun atomicReplaceFile(sourceTmp: File, targetFile: File): Boolean {
        if (!sourceTmp.isFile) return false
        val renamed = sourceTmp.renameTo(targetFile) ||
            ((!targetFile.exists() || targetFile.delete()) && sourceTmp.renameTo(targetFile))
        return renamed || fallbackSyncedCopy(sourceTmp, targetFile)
    }

    private fun fallbackSyncedCopy(sourceTmp: File, targetFile: File): Boolean = try {
        FileInputStream(sourceTmp).use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output, COPY_BUFFER_BYTES)
                output.fd.sync()
            }
        }
        sourceTmp.delete()
        targetFile.isFile
    } catch (_: Throwable) {
        targetFile.delete()
        false
    }

    private fun peekZipMagic(stream: BufferedInputStream): Boolean =
        peekMagic(stream, ZIP_MAGIC_0, ZIP_MAGIC_1)

    private fun peekMagic(stream: BufferedInputStream, byte0: Int, byte1: Int): Boolean {
        if (!stream.markSupported()) return false
        stream.mark(MAGIC_MARK_BYTES)
        return try {
            stream.read() == byte0 && stream.read() == byte1
        } catch (_: IOException) {
            false
        } finally {
            try {
                stream.reset()
            } catch (_: IOException) {
                // Ignored; caller handles unreadable stream
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        var resolved: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) {
                    resolved = c.getString(idx)?.takeIf { it.isNotBlank() }
                }
            }
        } catch (_: Throwable) {
            // Fall through to lastPathSegment
        }
        return resolved ?: uri.lastPathSegment
    }
}
