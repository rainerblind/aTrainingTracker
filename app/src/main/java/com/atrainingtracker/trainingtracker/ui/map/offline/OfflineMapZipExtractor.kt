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

package com.atrainingtracker.trainingtracker.ui.map.offline

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Result of extracting a Mapsforge `.map` payload from a downloaded `.map.zip` archive
 * (`REQ-MAP-072.2`, `REQ-MAP-072.5`, `ATT-10045`).
 */
internal sealed interface OfflineMapZipExtractionOutcome {
    data class Success(
        val extractedFile: File,
        val bytesWritten: Long
    ) : OfflineMapZipExtractionOutcome

    data object InsufficientSpace : OfflineMapZipExtractionOutcome

    data class InvalidArchive(val detail: String) : OfflineMapZipExtractionOutcome

    data object Cancelled : OfflineMapZipExtractionOutcome

    data object Stopped : OfflineMapZipExtractionOutcome
}

/**
 * Bundled filesystem targets for finalizing a downloaded `.part` file into an installed `.map`
 * (`REQ-MAP-072.2`, `REQ-MAP-072.5`, `ATT-10045`).
 */
internal data class OfflineMapPartFiles(
    val mapsDir: File,
    val safeFileName: String,
    val partFile: File,
    val metaFile: File,
    val targetFile: File
)

/**
 * Runtime callbacks for finalizing a downloaded `.part` file into an installed `.map`
 * (`REQ-MAP-072.2`, `REQ-MAP-072.5`, `ATT-10045`).
 */
internal data class OfflineMapPartCallbacks(
    val availableBytesProvider: (File) -> Long,
    val onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    val isExplicitlyCancelled: () -> Boolean,
    val isStopped: () -> Boolean,
    val onAtomicInstall: (partFile: File, targetFile: File) -> Boolean
)

/**
 * Pure-JVM, security-hardened streaming `.zip` -> `.map` extractor for contour-line-enabled
 * offline map archives such as Freizeitkarte (`REQ-MAP-072.2`, `REQ-MAP-072.5`, `ATT-10045`).
 *
 * Enforces:
 * - **Zip-Slip defense**: rejects any entry containing `..`, leading `/` or `\`, NUL bytes, or
 *   Windows drive prefixes, and always writes strictly to a canonicalized temp file inside
 *   `mapsDir` rather than trusting `ZipEntry.name` as a filesystem path.
 * - **Zip-bomb defense**: enforces entry-count cap ([MAX_ZIP_ENTRIES]), absolute byte ceiling
 *   ([MAX_EXTRACTED_MAP_BYTES]), compression-ratio ceiling ([MAX_COMPRESSION_RATIO]), and skips
 *   `ZipInputStream.closeEntry()` on abort so inflated streams are never drained.
 * - **Storage headroom**: enforces [OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES] before
 *   and during streaming extraction.
 * - **Crash & cancellation safety**: writes to `<safeFileName>.extract.tmp`, calls `fd.sync()`,
 *   and guarantees temp cleanup on any failure, cancellation, or stop.
 */
internal object OfflineMapZipExtractor {
    const val ZIP_FILE_EXTENSION: String = ".zip"
    const val EXTRACT_TMP_EXTENSION: String = ".extract.tmp"
    const val MAX_ZIP_ENTRIES: Int = 64
    const val MAX_EXTRACTED_MAP_BYTES: Long = 4L * 1024L * 1024L * 1024L
    const val MAX_SKIPPED_ENTRY_BYTES: Long = 16L * 1024L * 1024L
    const val MIN_RATIO_FLOOR_BYTES: Long = 64L * 1024L * 1024L
    const val MAX_COMPRESSION_RATIO: Long = 12L

    private const val COPY_BUFFER_BYTES: Int = 64 * 1024
    private const val SPACE_RECHECK_INTERVAL_BYTES: Long = 4L * 1024L * 1024L
    private const val ZIP_EXTRACTION_SIZE_NUMERATOR: Long = 3L
    private const val ZIP_EXTRACTION_SIZE_DENOMINATOR: Long = 2L
    private const val ZIP_MAGIC_0: Int = 0x50
    private const val ZIP_MAGIC_1: Int = 0x4B
    private const val MACOSX_PREFIX: String = "__MACOSX/"
    private const val APPLE_DOUBLE_PREFIX: String = "._"

    private val WINDOWS_DRIVE_PREFIX_REGEX = Regex("^[A-Za-z]:.*")

    private data class ExtractionSession(
        val mapsDir: File,
        val extractTmp: File,
        val maxBytesAllowed: Long,
        val maxSkippedBytesAllowed: Long,
        val availableBytesProvider: (File) -> Long,
        val isExplicitlyCancelled: () -> Boolean,
        val isStopped: () -> Boolean
    )

    fun isZipUrl(url: String?): Boolean =
        url?.trim()?.endsWith(ZIP_FILE_EXTENSION, ignoreCase = true) == true

    fun extractTmpFileFor(mapsDir: File, safeFileName: String): File =
        File(mapsDir, "$safeFileName$EXTRACT_TMP_EXTENSION")

    fun deleteExtractTemp(mapsDir: File, safeFileName: String) {
        if (safeFileName.isBlank()) return
        val sanitized = OfflineMapStorage.sanitizeMapFileName(safeFileName)
        val tmpFile = extractTmpFileFor(mapsDir, sanitized)
        if (!OfflineMapStorage.isInsideAnyDirectory(tmpFile, listOf(mapsDir))) return
        deleteQuietly(tmpFile)
    }

    /** Returns `true` iff [file] starts with the PKZip local-file-header signature (`PK`). */
    fun hasZipMagic(file: File?): Boolean {
        if (file == null || !file.isFile || file.length() < 2L) return false
        return try {
            FileInputStream(file).use { input ->
                input.read() == ZIP_MAGIC_0 && input.read() == ZIP_MAGIC_1
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** Rejects Zip-Slip traversal tokens, absolute paths, Windows drive prefixes, and NUL bytes. */
    fun isUnsafeZipEntryPath(rawName: String?): Boolean {
        val name = rawName?.takeIf { it.isNotBlank() }
        val isRootedOrPrefixed = name == null ||
            name.startsWith('/') ||
            name.startsWith('\\') ||
            WINDOWS_DRIVE_PREFIX_REGEX.matches(name)
        val hasInvalidCharsOrTraversal = name != null && (
            name.contains('\u0000') ||
                name.replace('\\', '/').split('/').any { segment -> segment == ".." }
            )
        return isRootedOrPrefixed || hasInvalidCharsOrTraversal
    }

    fun isIgnoredZipMetadataEntry(rawName: String): Boolean {
        val normalized = rawName.replace('\\', '/')
        val base = normalized.substringAfterLast('/')
        return normalized.startsWith(MACOSX_PREFIX, ignoreCase = true) ||
            base.startsWith(APPLE_DOUBLE_PREFIX)
    }

    /**
     * Computes an archive-aware uncompressed byte ceiling preventing high-ratio zip bombs while
     * safely allowing legitimate Mapsforge `.map.zip` files (typically ~1.3x–2.5x inflation).
     */
    fun computeMaxAllowedExtractedBytes(compressedArchiveBytes: Long): Long {
        val safeCompressed = compressedArchiveBytes.coerceAtLeast(0L)
        val ratioCap = if (safeCompressed > MAX_EXTRACTED_MAP_BYTES / MAX_COMPRESSION_RATIO) {
            MAX_EXTRACTED_MAP_BYTES
        } else {
            safeCompressed * MAX_COMPRESSION_RATIO
        }
        return ratioCap.coerceAtLeast(MIN_RATIO_FLOOR_BYTES).coerceAtMost(MAX_EXTRACTED_MAP_BYTES)
    }

    /**
     * Streams the single `.map` file inside [zipFile] into `<safeFileName>.extract.tmp` inside
     * [mapsDir], enforcing Zip-Slip, zip-bomb, free-space margin, and cancellation invariants.
     */
    fun extractSingleMapToTemp(
        zipFile: File,
        mapsDir: File,
        safeFileName: String,
        availableBytesProvider: (File) -> Long = OfflineMapStorage::getAvailableBytes,
        maxExtractedBytesOverride: Long? = null,
        isExplicitlyCancelled: () -> Boolean = { false },
        isStopped: () -> Boolean = { false },
        maxSkippedBytesOverride: Long? = null
    ): OfflineMapZipExtractionOutcome {
        val sanitized = OfflineMapStorage.sanitizeMapFileName(safeFileName)
        val extractTmp = extractTmpFileFor(mapsDir, sanitized)
        val preflightError = validatePreflight(zipFile, mapsDir, extractTmp)
        if (preflightError != null) return preflightError

        val maxBytesAllowed = (maxExtractedBytesOverride ?: computeMaxAllowedExtractedBytes(zipFile.length()))
            .coerceIn(1L, MAX_EXTRACTED_MAP_BYTES)
        val maxSkippedBytesAllowed = (maxSkippedBytesOverride ?: MAX_SKIPPED_ENTRY_BYTES)
            .coerceIn(1L, MAX_SKIPPED_ENTRY_BYTES)
        val session = ExtractionSession(
            mapsDir = mapsDir,
            extractTmp = extractTmp,
            maxBytesAllowed = maxBytesAllowed,
            maxSkippedBytesAllowed = maxSkippedBytesAllowed,
            availableBytesProvider = availableBytesProvider,
            isExplicitlyCancelled = isExplicitlyCancelled,
            isStopped = isStopped
        )

        val outcome = try {
            scanAndExtractZip(zipFile, session)
        } catch (e: ZipException) {
            OfflineMapZipExtractionOutcome.InvalidArchive("ZIP format error: ${e.message ?: "corrupt archive"}")
        } catch (e: IOException) {
            OfflineMapZipExtractionOutcome.InvalidArchive("ZIP read error: ${e.message ?: "I/O failure"}")
        } catch (e: IllegalArgumentException) {
            OfflineMapZipExtractionOutcome.InvalidArchive("ZIP encoding error: ${e.message ?: "corrupt archive"}")
        } catch (e: SecurityException) {
            OfflineMapZipExtractionOutcome.InvalidArchive("ZIP security error: ${e.message ?: "forbidden entry"}")
        }

        if (outcome !is OfflineMapZipExtractionOutcome.Success) {
            deleteQuietly(extractTmp)
        }
        return outcome
    }

    private fun validatePreflight(
        zipFile: File,
        mapsDir: File,
        extractTmp: File
    ): OfflineMapZipExtractionOutcome? = when {
        !zipFile.isFile || zipFile.length() <= 0L ->
            OfflineMapZipExtractionOutcome.InvalidArchive("ZIP file missing or empty")
        !OfflineMapStorage.isInsideAnyDirectory(extractTmp, listOf(mapsDir)) ->
            OfflineMapZipExtractionOutcome.InvalidArchive("Extract temp file escaped mapsDir")
        else -> null
    }

    @Throws(IOException::class)
    private fun scanAndExtractZip(
        zipFile: File,
        session: ExtractionSession
    ): OfflineMapZipExtractionOutcome {
        var scannedEntries = 0
        var remainingSkipBudget = session.maxSkippedBytesAllowed
        var outcome: OfflineMapZipExtractionOutcome? = null

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile), COPY_BUFFER_BYTES)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null && outcome == null) {
                scannedEntries++
                // Stop immediately on Success or abort/cancel/stop without calling closeEntry()
                outcome = evaluateEntry(entry, scannedEntries, alreadyExtracted = false, zis, session)
                if (outcome == null) {
                    val (skipped, skipAbort) = skipEntryBounded(entry, zis, session, remainingSkipBudget)
                    remainingSkipBudget = (remainingSkipBudget - skipped).coerceAtLeast(0L)
                    outcome = skipAbort
                }
                if (outcome == null) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return outcome ?: OfflineMapZipExtractionOutcome.InvalidArchive("Archive contained no .map entry")
    }

    @Throws(IOException::class)
    private fun skipEntryBounded(
        entry: ZipEntry,
        zis: ZipInputStream,
        session: ExtractionSession,
        remainingSkipBudget: Long
    ): Pair<Long, OfflineMapZipExtractionOutcome?> {
        var skipped = 0L
        var abort: OfflineMapZipExtractionOutcome? = when {
            entry.isDirectory -> null
            entry.size >= 0L && entry.size > remainingSkipBudget ->
                OfflineMapZipExtractionOutcome.InvalidArchive("Skipped ZIP entry '${entry.name}' exceeds skip budget")
            else -> null
        }
        val buffer = if (!entry.isDirectory && abort == null) ByteArray(COPY_BUFFER_BYTES) else null
        var done = buffer == null
        while (!done && abort == null) {
            abort = checkSkipLoopCancelledOrStopped(session)
            val read = if (abort == null) zis.read(buffer!!) else -1
            done = abort == null && read < 0
            if (abort == null && read > 0) {
                skipped += read.toLong()
                if (skipped > remainingSkipBudget) {
                    abort = OfflineMapZipExtractionOutcome.InvalidArchive("Skipped ZIP entries exceeded budget")
                }
            }
        }
        return skipped to abort
    }

    private fun checkSkipLoopCancelledOrStopped(session: ExtractionSession): OfflineMapZipExtractionOutcome? = when {
        session.isExplicitlyCancelled() -> OfflineMapZipExtractionOutcome.Cancelled
        session.isStopped() -> OfflineMapZipExtractionOutcome.Stopped
        else -> null
    }

    @Throws(IOException::class)
    private fun evaluateEntry(
        entry: ZipEntry,
        scannedEntries: Int,
        alreadyExtracted: Boolean,
        zis: ZipInputStream,
        session: ExtractionSession
    ): OfflineMapZipExtractionOutcome? {
        val rawName = entry.name
        val abortReason = when {
            session.isExplicitlyCancelled() -> OfflineMapZipExtractionOutcome.Cancelled
            session.isStopped() -> OfflineMapZipExtractionOutcome.Stopped
            scannedEntries > MAX_ZIP_ENTRIES ->
                OfflineMapZipExtractionOutcome.InvalidArchive("Archive exceeded $MAX_ZIP_ENTRIES entries")
            isUnsafeZipEntryPath(rawName) ->
                OfflineMapZipExtractionOutcome.InvalidArchive("Unsafe ZIP entry path: $rawName")
            else -> null
        }
        val shouldExtract = abortReason == null &&
            !alreadyExtracted &&
            !entry.isDirectory &&
            !isIgnoredZipMetadataEntry(rawName) &&
            rawName.lowercase(Locale.ROOT).endsWith(OfflineMapStorage.MAP_FILE_EXTENSION)

        return abortReason ?: if (shouldExtract) {
            extractMapEntryToTemp(entry, zis, session)
        } else {
            null
        }
    }

    @Throws(IOException::class)
    private fun extractMapEntryToTemp(
        entry: ZipEntry,
        zis: ZipInputStream,
        session: ExtractionSession
    ): OfflineMapZipExtractionOutcome {
        val declaredSize = entry.size
        val initialAvail = session.availableBytesProvider(session.mapsDir)
        val preCheck = validateEntryHeaderBudget(declaredSize, session.maxBytesAllowed, initialAvail)
        if (preCheck != null) return preCheck

        val spaceBudget = if (initialAvail >= 0L) {
            (initialAvail - OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }

        deleteQuietly(session.extractTmp)
        return copyEntryBounded(zis, session, spaceBudget)
    }

    private fun validateEntryHeaderBudget(
        declaredSize: Long,
        maxBytesAllowed: Long,
        availableBytes: Long
    ): OfflineMapZipExtractionOutcome? = when {
        declaredSize > maxBytesAllowed ->
            OfflineMapZipExtractionOutcome.InvalidArchive("Declared entry size $declaredSize exceeds $maxBytesAllowed")
        availableBytes >= 0L && availableBytes < OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES ->
            OfflineMapZipExtractionOutcome.InsufficientSpace
        availableBytes >= 0L && declaredSize > 0L &&
            declaredSize > availableBytes - OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES ->
            OfflineMapZipExtractionOutcome.InsufficientSpace
        else -> null
    }

    @Throws(IOException::class)
    private fun copyEntryBounded(
        zis: ZipInputStream,
        session: ExtractionSession,
        initialSpaceBudget: Long
    ): OfflineMapZipExtractionOutcome {
        val (totalWritten, failure) = FileOutputStream(session.extractTmp).use { output ->
            writeBoundedToOutput(zis, output, session, initialSpaceBudget)
        }
        return failure ?: if (totalWritten <= 0L) {
            OfflineMapZipExtractionOutcome.InvalidArchive("Extracted .map entry was empty")
        } else {
            OfflineMapZipExtractionOutcome.Success(session.extractTmp, totalWritten)
        }
    }

    @Throws(IOException::class)
    private fun writeBoundedToOutput(
        zis: ZipInputStream,
        output: FileOutputStream,
        session: ExtractionSession,
        initialSpaceBudget: Long
    ): Pair<Long, OfflineMapZipExtractionOutcome?> {
        var totalWritten = 0L
        var nextSpaceCheckAt = SPACE_RECHECK_INTERVAL_BYTES
        var failure: OfflineMapZipExtractionOutcome? = null
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var read = zis.read(buffer)

        while (read >= 0 && failure == null) {
            failure = checkLoopGuards(session, totalWritten + read.toLong(), initialSpaceBudget)
            if (failure == null && read > 0) {
                output.write(buffer, 0, read)
                totalWritten += read.toLong()
                if (totalWritten >= nextSpaceCheckAt) {
                    nextSpaceCheckAt += SPACE_RECHECK_INTERVAL_BYTES
                    failure = checkLiveFreeSpace(session)
                }
            }
            if (failure == null) {
                read = zis.read(buffer)
            }
        }
        if (failure == null) {
            syncQuietly(output)
        }
        return totalWritten to failure
    }

    private fun checkLiveFreeSpace(session: ExtractionSession): OfflineMapZipExtractionOutcome? {
        val liveAvail = session.availableBytesProvider(session.mapsDir)
        return if (liveAvail >= 0L && liveAvail < OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES) {
            OfflineMapZipExtractionOutcome.InsufficientSpace
        } else {
            null
        }
    }

    private fun syncQuietly(output: FileOutputStream) {
        output.flush()
        try {
            output.fd.sync()
        } catch (_: Throwable) {
            // Best-effort sync
        }
    }

    private fun checkLoopGuards(
        session: ExtractionSession,
        nextTotal: Long,
        initialSpaceBudget: Long
    ): OfflineMapZipExtractionOutcome? = when {
        session.isExplicitlyCancelled() -> OfflineMapZipExtractionOutcome.Cancelled
        session.isStopped() -> OfflineMapZipExtractionOutcome.Stopped
        nextTotal > session.maxBytesAllowed ->
            OfflineMapZipExtractionOutcome.InvalidArchive("Extracted .map exceeded ${session.maxBytesAllowed} bytes")
        nextTotal > initialSpaceBudget -> OfflineMapZipExtractionOutcome.InsufficientSpace
        else -> null
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    /**
     * Computes required free storage headroom for a pending download, accounting for temporary
     * simultaneous storage of compressed `.part` + extracted `.map` (~1.5x) on `.zip` downloads.
     */
    fun computeRequiredStorageBytes(
        remainingBytes: Long,
        totalBytes: Long,
        isZipDownload: Boolean
    ): Long {
        val baseNeeded = remainingBytes + OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES
        return if (isZipDownload && totalBytes > 0L) {
            baseNeeded + (totalBytes * ZIP_EXTRACTION_SIZE_NUMERATOR) / ZIP_EXTRACTION_SIZE_DENOMINATOR
        } else {
            baseNeeded
        }
    }

    /**
     * Finalizes a completed `.part` file into [OfflineMapPartFiles.targetFile], automatically
     * extracting `.map.zip` archives into a validated temp `.map` before atomic installation while
     * preserving direct `.map` handling for non-ZIP mirrors (`REQ-MAP-072.2`, `REQ-MAP-072.5`,
     * `ATT-10045`).
     */
    fun finalizeDownloadedPart(
        url: String,
        files: OfflineMapPartFiles,
        callbacks: OfflineMapPartCallbacks
    ): OfflineMapDownloadOutcome {
        val isZipPayload = isZipUrl(url) || hasZipMagic(files.partFile)
        return if (isZipPayload) {
            extractAndInstallZipPart(files, callbacks)
        } else {
            validateAndInstallDirectMapPart(files.partFile, files, callbacks)
        }
    }

    private fun extractAndInstallZipPart(
        files: OfflineMapPartFiles,
        callbacks: OfflineMapPartCallbacks
    ): OfflineMapDownloadOutcome = when (
        val extracted = extractSingleMapToTemp(
            zipFile = files.partFile,
            mapsDir = files.mapsDir,
            safeFileName = files.safeFileName,
            availableBytesProvider = callbacks.availableBytesProvider,
            isExplicitlyCancelled = callbacks.isExplicitlyCancelled,
            isStopped = callbacks.isStopped
        )
    ) {
        is OfflineMapZipExtractionOutcome.Success ->
            validateAndInstallDirectMapPart(extracted.extractedFile, files, callbacks)
        OfflineMapZipExtractionOutcome.Cancelled -> {
            OfflineMapPartialDownloadStore.deletePartialArtifacts(files.partFile, files.metaFile)
            OfflineMapDownloadOutcome.Cancelled
        }
        OfflineMapZipExtractionOutcome.Stopped -> OfflineMapDownloadOutcome.Interrupted(
            OfflineMapDownloadWorker.ERR_IO_ERROR,
            "Worker stopped during archive extraction; preserved ${files.partFile.length()} bytes"
        )
        OfflineMapZipExtractionOutcome.InsufficientSpace -> {
            OfflineMapPartialDownloadStore.deletePartialArtifacts(files.partFile, files.metaFile)
            OfflineMapDownloadOutcome.Failure(
                OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE,
                "Insufficient free storage while extracting offline map archive"
            )
        }
        is OfflineMapZipExtractionOutcome.InvalidArchive -> {
            OfflineMapPartialDownloadStore.deletePartialArtifacts(files.partFile, files.metaFile)
            OfflineMapDownloadOutcome.Failure(OfflineMapDownloadWorker.ERR_INVALID_ARCHIVE, extracted.detail)
        }
    }

    private fun validateAndInstallDirectMapPart(
        sourceFile: File,
        files: OfflineMapPartFiles,
        callbacks: OfflineMapPartCallbacks
    ): OfflineMapDownloadOutcome {
        val header = OfflineMapHeaderParser.parse(sourceFile)
        val installed = header != null &&
            callbacks.onAtomicInstall(sourceFile, files.targetFile) &&
            files.targetFile.isFile
        return if (header == null) {
            if (sourceFile != files.partFile) deleteQuietly(sourceFile)
            OfflineMapPartialDownloadStore.deletePartialArtifacts(files.partFile, files.metaFile)
            OfflineMapDownloadOutcome.Failure(
                OfflineMapDownloadWorker.ERR_INVALID_MAP_HEADER,
                "Downloaded file failed Mapsforge binary header validation"
            )
        } else if (!installed) {
            // Transient atomic-install failure: delete only temp extract file (never the completed
            // .part/.part.meta archive) and return retriable Interrupted so WorkManager retries install.
            if (sourceFile != files.partFile) deleteQuietly(sourceFile)
            OfflineMapDownloadOutcome.Interrupted(
                OfflineMapDownloadWorker.ERR_IO_ERROR,
                "Atomic move from ${sourceFile.name} to ${files.targetFile.name} failed; preserved partial archive",
                retriable = true
            )
        } else {
            if (sourceFile != files.partFile) deleteQuietly(sourceFile)
            OfflineMapPartialDownloadStore.deletePartialArtifacts(files.partFile, files.metaFile)
            callbacks.onProgress(files.targetFile.length(), files.targetFile.length())
            OfflineMapDownloadOutcome.Success(files.targetFile, header)
        }
    }
}

/**
 * Verified contour-enabled Freizeitkarte Android archive metadata (`CC-BY-3.0`, Sonny/SRTM
 * contours, developer-authorized repository on `download.freizeitkarte-osm.de/android/latest/`)
 * mapped to stable [OfflineMapCatalog] region IDs (`REQ-MAP-072.2`, `ATT-10045`).
 */
internal data class FreizeitkartePackSpec(
    val archiveFileName: String,
    val approxZipMb: Int,
    val approxExtractedMb: Int
)

internal object OfflineMapFreizeitkarteSpecs {
    const val LATEST_BASE_URL = "https://download.freizeitkarte-osm.de/android/latest/"
    private val ALLOWED_ARCHIVE_REGEX = Regex("^freizeitkarte_[a-z0-9_+-]+\\.map\\.zip$")

    val BY_REGION_ID: Map<String, FreizeitkartePackSpec> = mapOf(
        // Germany (all 16 Bundeslaender)
        "de_baden_wuerttemberg" to FreizeitkartePackSpec("freizeitkarte_baden-wuerttemberg.map.zip", 354, 503),
        "de_bayern" to FreizeitkartePackSpec("freizeitkarte_bayern.map.zip", 489, 681),
        "de_berlin" to FreizeitkartePackSpec("freizeitkarte_berlin.map.zip", 39, 55),
        "de_brandenburg" to FreizeitkartePackSpec("freizeitkarte_brandenburg.map.zip", 158, 220),
        "de_bremen" to FreizeitkartePackSpec("freizeitkarte_bremen.map.zip", 9, 13),
        "de_hamburg" to FreizeitkartePackSpec("freizeitkarte_hamburg.map.zip", 21, 30),
        "de_hessen" to FreizeitkartePackSpec("freizeitkarte_hessen.map.zip", 192, 272),
        "de_mecklenburg_vorpommern" to FreizeitkartePackSpec("freizeitkarte_mecklenburg-vorpommern.map.zip", 80, 109),
        "de_niedersachsen" to FreizeitkartePackSpec("freizeitkarte_niedersachsen.map.zip", 287, 398),
        "de_nordrhein_westfalen" to FreizeitkartePackSpec("freizeitkarte_nordrhein-westfalen.map.zip", 473, 654),
        "de_rheinland_pfalz" to FreizeitkartePackSpec("freizeitkarte_rheinland-pfalz.map.zip", 165, 227),
        "de_saarland" to FreizeitkartePackSpec("freizeitkarte_saarland.map.zip", 28, 39),
        "de_sachsen" to FreizeitkartePackSpec("freizeitkarte_sachsen.map.zip", 144, 203),
        "de_sachsen_anhalt" to FreizeitkartePackSpec("freizeitkarte_sachsen-anhalt.map.zip", 103, 142),
        "de_schleswig_holstein" to FreizeitkartePackSpec("freizeitkarte_schleswig-holstein.map.zip", 91, 125),
        "de_thueringen" to FreizeitkartePackSpec("freizeitkarte_thueringen.map.zip", 101, 138),
        // Europe (contour-enabled country packs)
        "eu_andorra" to FreizeitkartePackSpec("freizeitkarte_and.map.zip", 4, 5),
        "eu_austria" to FreizeitkartePackSpec("freizeitkarte_aut+.map.zip", 1376, 1824),
        "eu_switzerland" to FreizeitkartePackSpec("freizeitkarte_che+.map.zip", 985, 1327),
        "eu_belgium" to FreizeitkartePackSpec("freizeitkarte_bel+.map.zip", 979, 1353),
        "eu_netherlands" to FreizeitkartePackSpec("freizeitkarte_nld+.map.zip", 1177, 1639),
        "eu_luxembourg" to FreizeitkartePackSpec("freizeitkarte_lux+.map.zip", 173, 239),
        "eu_spain" to FreizeitkartePackSpec("freizeitkarte_esp+.map.zip", 1664, 2251),
        "eu_portugal" to FreizeitkartePackSpec("freizeitkarte_prt+.map.zip", 393, 532),
        "eu_czech_republic" to FreizeitkartePackSpec("freizeitkarte_cze+.map.zip", 1105, 1502),
        "eu_poland" to FreizeitkartePackSpec("freizeitkarte_pol+.map.zip", 1768, 2342),
        "eu_denmark" to FreizeitkartePackSpec("freizeitkarte_dnk+.map.zip", 425, 575),
        "eu_sweden" to FreizeitkartePackSpec("freizeitkarte_swe+.map.zip", 1096, 1493),
        "eu_slovenia" to FreizeitkartePackSpec("freizeitkarte_svn+.map.zip", 499, 638),
        "eu_croatia" to FreizeitkartePackSpec("freizeitkarte_hrv+.map.zip", 603, 786),
        "eu_great_britain" to FreizeitkartePackSpec("freizeitkarte_gbr.map.zip", 1335, 1855),
        "eu_ireland" to FreizeitkartePackSpec("freizeitkarte_irl.map.zip", 302, 440),
        "eu_greece" to FreizeitkartePackSpec("freizeitkarte_grc+.map.zip", 549, 745)
    )

    fun isTrustedArchiveUrl(url: String?): Boolean {
        val rel = url?.takeIf { it.startsWith(LATEST_BASE_URL) }?.removePrefix(LATEST_BASE_URL)
        return rel != null &&
            !rel.contains("..") &&
            ALLOWED_ARCHIVE_REGEX.matches(rel)
    }

    fun applyContourOverrides(regions: List<OfflineMapRegion>): List<OfflineMapRegion> =
        regions.map { region ->
            val spec = BY_REGION_ID[region.id]
            if (spec != null) {
                region.copy(
                    approxSizeMb = spec.approxZipMb,
                    provider = OfflineMapProvider.FREIZEITKARTE,
                    archiveFileName = spec.archiveFileName,
                    approxExtractedSizeMb = spec.approxExtractedMb
                )
            } else {
                region
            }
        }
}
