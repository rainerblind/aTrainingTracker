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

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

/**
 * Metadata describing a locally installed offline Mapsforge `.map` pack (`REQ-MAP-072.1`).
 */
data class InstalledOfflineMap(
    val fileName: String,
    val absolutePath: String,
    val displayName: String,
    val catalogRegionId: String?,
    val fileSizeBytes: Long,
    val creationDateMs: Long,
    val boundingBox: OfflineMapBounds?
)

/**
 * Outcome of importing a local `.map` file via Android's Storage Access Framework (`REQ-MAP-072.3`).
 */
sealed interface OfflineMapImportResult {
    data class Success(val map: InstalledOfflineMap) : OfflineMapImportResult
    data object InvalidHeader : OfflineMapImportResult
    data object InsufficientSpace : OfflineMapImportResult
    data class ReadError(val reason: String? = null) : OfflineMapImportResult
}

/**
 * Repository managing installed offline Mapsforge `.map` files in scoped app storage (`REQ-MAP-072.1`,
 * `REQ-MAP-072.3`).
 *
 * Enforces:
 * - Zero runtime storage permissions (`getExternalFilesDir("maps")` -> fallback `filesDir/maps`).
 * - Atomic `.part` staging + binary Mapsforge header validation before exposing imported maps.
 * - Handle-safe deletion/replacement via [OfflineMapTileProviderManager.runWithClosedHandles] so
 *   open `MultiMapDataStore` handles are cleanly released prior to unlinking files on disk.
 */
object OfflineMapRepository {
    /** Minimum free storage headroom required before writing a downloaded or imported `.map` file. */
    const val MIN_FREE_STORAGE_MARGIN_BYTES: Long = 50L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 64 * 1024

    /** Lists all installed `.map` files enriched with parsed Mapsforge header metadata. */
    fun listInstalledMaps(context: Context?): List<InstalledOfflineMap> {
        val files = OfflineMapStorage.listInstalledMapFiles(context)
        return files.map { file -> buildInstalledMapModel(file) }
            .sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    /** Returns total disk footprint in bytes across all installed offline `.map` files. */
    fun totalInstalledBytes(maps: List<InstalledOfflineMap>): Long =
        maps.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

    /**
     * Imports a user-selected local `.map` document stream into scoped `maps/` storage (`REQ-MAP-072.3`).
     *
     * Streams into a temporary `.part` file, validates the Mapsforge binary header before finalizing,
     * atomically installs the `.map` inside [runWithClosedHandles] (triggering live tile-provider
     * reload), and guarantees `.part` cleanup on any validation or I/O failure.
     */
    fun importLocalMapFile(
        context: Context?,
        displayNameHint: String?,
        expectedSizeBytes: Long = -1L,
        openInputStream: () -> InputStream?,
        availableBytesProvider: (File) -> Long = OfflineMapStorage::getAvailableBytes,
        runWithClosedHandles: ((() -> Boolean) -> Boolean) = { op ->
            OfflineMapTileProviderManager.runWithClosedHandles(context) { op() }
        }
    ): OfflineMapImportResult {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)
            ?: return OfflineMapImportResult.ReadError("Offline maps storage unavailable")

        if (!mapsDir.exists() && !mapsDir.mkdirs()) {
            return OfflineMapImportResult.ReadError("Unable to create maps directory")
        }

        val availableBytes = availableBytesProvider(mapsDir)
        if (availableBytes >= 0L) {
            val requiredBytes = expectedSizeBytes.coerceAtLeast(0L) + MIN_FREE_STORAGE_MARGIN_BYTES
            if (availableBytes < requiredBytes) {
                return OfflineMapImportResult.InsufficientSpace
            }
        }

        val safeFileName = OfflineMapStorage.sanitizeMapFileName(displayNameHint)
        val targetFile = File(mapsDir, safeFileName)
        if (!OfflineMapStorage.isInsideAnyDirectory(targetFile, listOf(mapsDir))) {
            return OfflineMapImportResult.ReadError("Target path escaped maps directory")
        }

        val partFile = File(
            mapsDir,
            "$safeFileName.${System.nanoTime()}${OfflineMapStorage.PART_FILE_EXTENSION}"
        )

        try {
            val input = openInputStream()
                ?: return OfflineMapImportResult.ReadError("Unable to open input stream")

            input.use { source ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var read = source.read(buffer)
                    while (read >= 0) {
                        if (read > 0) {
                            output.write(buffer, 0, read)
                        }
                        read = source.read(buffer)
                    }
                    output.fd.sync()
                }
            }

            val header = OfflineMapHeaderParser.parse(partFile)
            if (header == null) {
                partFile.delete()
                return OfflineMapImportResult.InvalidHeader
            }

            val installed = runWithClosedHandles {
                atomicReplaceFile(partFile, targetFile)
            }
            if (!installed || !targetFile.isFile) {
                partFile.delete()
                return OfflineMapImportResult.ReadError("Failed to finalize imported map file")
            }

            return OfflineMapImportResult.Success(buildInstalledMapModel(targetFile, header))
        } catch (t: Throwable) {
            partFile.delete()
            return OfflineMapImportResult.ReadError(t.message)
        }
    }

    /**
     * Convenience SAF wrapper resolving display name & size from [uri] via `ContentResolver`
     * without requiring any runtime storage permissions (`REQ-MAP-072.3`).
     */
    fun importFromDocumentUri(context: Context, uri: Uri): OfflineMapImportResult {
        val (displayName, reportedSize) = queryDocumentMetadata(context, uri)
        return importLocalMapFile(
            context = context,
            displayNameHint = displayName,
            expectedSizeBytes = reportedSize,
            openInputStream = {
                try {
                    context.contentResolver.openInputStream(uri)
                } catch (_: Throwable) {
                    null
                }
            }
        )
    }

    /**
     * Safely deletes all installed copies of a `.map` file matching [fileName] across both
     * canonical `maps/` and legacy `offline_maps/` directories (`REQ-MAP-072.1`), eliminating
     * duplicate ghost reappearance.
     *
     * Validates canonical path containment inside the app-owned offline maps directories, closes
     * open `MultiMapDataStore` handles before deleting, and reloads the active provider afterward.
     */
    fun deleteInstalledMap(
        context: Context?,
        fileName: String,
        runWithClosedHandles: ((() -> Boolean) -> Boolean) = { op ->
            OfflineMapTileProviderManager.runWithClosedHandles(context) { op() }
        }
    ): Boolean {
        if (context == null || fileName.isBlank()) return false
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            return false
        }

        val matchingFiles = buildList {
            val primaryDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
            val legacyDir = OfflineMapStorage.getLegacyMapsDirectory(context)
            addAll(OfflineMapStorage.listInstalledMapFiles(primaryDir))
            addAll(OfflineMapStorage.listInstalledMapFiles(legacyDir))
        }
            .distinctBy {
                try {
                    it.canonicalPath
                } catch (_: Throwable) {
                    it.absolutePath
                }
            }
            .filter { it.name.equals(fileName, ignoreCase = true) }

        if (matchingFiles.isEmpty()) {
            return false
        }

        if (matchingFiles.any { !OfflineMapStorage.isInsideAllowedMapsDirectory(context, it) }) {
            return false
        }

        return runWithClosedHandles {
            var allDeleted = true
            for (file in matchingFiles) {
                val deleted = file.delete() || !file.exists()
                if (!deleted) {
                    allDeleted = false
                }
            }
            allDeleted
        }
    }

    /**
     * Atomically replaces [targetFile] with [sourcePartFile].
     *
     * Attempts POSIX atomic `renameTo` first (preserving [targetFile] with zero crash window on
     * Linux/Android filesystems), falling back to delete-then-rename or synced copy only if the
     * underlying filesystem rejects overwriting rename.
     */
    internal fun atomicReplaceFile(sourcePartFile: File, targetFile: File): Boolean {
        if (!sourcePartFile.isFile) return false
        // 1. POSIX atomic overwrite rename (zero data-loss window if rename succeeds)
        if (sourcePartFile.renameTo(targetFile)) {
            return true
        }
        // 2. Fallback for filesystems that disallow overwriting rename
        if (targetFile.exists() && !targetFile.delete()) {
            return false
        }
        if (sourcePartFile.renameTo(targetFile)) {
            return true
        }
        return try {
            FileInputStream(sourcePartFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, COPY_BUFFER_BYTES)
                    output.fd.sync()
                }
            }
            sourcePartFile.delete()
            targetFile.isFile
        } catch (_: Throwable) {
            targetFile.delete()
            false
        }
    }

    internal fun buildInstalledMapModel(
        file: File,
        preParsedHeader: OfflineMapHeaderMetadata? = null
    ): InstalledOfflineMap {
        val header = preParsedHeader ?: OfflineMapHeaderParser.parse(file)
        val catalogEntry = OfflineMapCatalog.findByFileName(file.name)
            ?: OfflineMapDirectoryBrowser.findKnownRegionByFileName(file.name)
        val displayName = catalogEntry?.displayName ?: humanizeFileName(file.name)
        val createdMs = header?.creationDateMs ?: file.lastModified().coerceAtLeast(0L)
        return InstalledOfflineMap(
            fileName = file.name,
            absolutePath = file.absolutePath,
            displayName = displayName,
            catalogRegionId = catalogEntry?.id,
            fileSizeBytes = file.length().coerceAtLeast(0L),
            creationDateMs = createdMs,
            boundingBox = header?.boundingBox ?: catalogEntry?.boundingBox?.takeIf { it.isValid() }
        )
    }

    internal fun humanizeFileName(fileName: String): String {
        val base = fileName.removeSuffix(OfflineMapStorage.MAP_FILE_EXTENSION)
            .replace(Regex("[_-]+"), " ")
            .trim()
        if (base.isEmpty()) return fileName
        return base.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
    }

    private fun queryDocumentMetadata(context: Context, uri: Uri): Pair<String?, Long> {
        var displayName: String? = null
        var sizeBytes = -1L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall back to URI segment
        }
        if (displayName.isNullOrBlank()) {
            displayName = uri.lastPathSegment
        }
        return displayName to sizeBytes
    }
}
