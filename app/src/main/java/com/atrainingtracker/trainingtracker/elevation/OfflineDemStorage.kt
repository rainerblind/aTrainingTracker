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
import android.os.StatFs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Metadata describing a validated 1°×1° `.hgt` DEM tile stored in scoped app storage. */
data class InstalledDemTile(
    val fileName: String,
    val absolutePath: String,
    val fileSizeBytes: Long,
    val resolution: HgtDemReader.HgtResolution,
    val lastModifiedMs: Long
)

/** Structured summary returned by `.hgt` / `.zip` SAF import operations. */
data class DemImportResult(
    val importedCount: Int,
    val skippedCount: Int,
    val insufficientSpace: Boolean = false
)

/**
 * Play-Store-compliant scoped directory, `@Volatile` directory index, reactive revision flow,
 * and tile lifecycle manager (`REQ-MAP-080.2`, `ATT-10046`).
 *
 * Stores canonical uppercase tiles (`N48E009.hgt`) directly inside flat
 * `getExternalFilesDir("dem")` (fallback `filesDir/dem`) with zero runtime storage permissions,
 * ready for Mapsforge `DemFolderFS` (`ATT-10047`).
 */
@Suppress("TooGenericExceptionCaught")
object OfflineDemStorage {
    const val DEM_DIR_NAME: String = "dem"
    const val HGT_EXTENSION: String = ".hgt"
    const val ZIP_EXTENSION: String = ".zip"
    const val MIN_FREE_STORAGE_MARGIN_BYTES: Long = 50L * 1024L * 1024L
    const val MAX_ZIP_ENTRIES: Int = 256
    const val MAX_ZIP_TOTAL_BYTES: Long = 1_024L * 1024L * 1024L

    private const val MAX_NORTH_LAT_TILE = 89
    private const val MAX_SOUTH_LAT_TILE = 90
    private const val MAX_EAST_LON_TILE = 179
    private const val MAX_WEST_LON_TILE = 180
    private const val GROUP_LAT_SIGN = 1
    private const val GROUP_LAT_DEG = 2
    private const val GROUP_LON_SIGN = 3
    private const val GROUP_LON_DEG = 4
    private val HGT_FILENAME_REGEX = Regex("^([NS])(\\d{2})([EW])(\\d{3})\\.hgt$", RegexOption.IGNORE_CASE)

    private data class DemDirectoryIndex(val dirPath: String, val revision: Long, val tilesByName: Map<String, File>)

    private val indexLock = Any()

    @Volatile
    private var cachedIndex: DemDirectoryIndex? = null
    private val revisionCounter = AtomicLong(0L)
    private val _revisionFlow = MutableStateFlow(0L)

    /** Reactive revision counter bumped on every DEM import, atomic overwrite, or deletion. */
    val revisionFlow: StateFlow<Long> = _revisionFlow.asStateFlow()

    /** Resolves flat `getExternalFilesDir("dem")` (fallback `filesDir/dem`), or `null` on plain JVM. */
    @JvmStatic
    fun getDemDirectory(context: Context?, createIfMissing: Boolean = false): File? {
        val demDir = if (context != null) resolveDemDirFromContext(context) else null
        if (demDir != null && createIfMissing && !demDir.exists()) {
            try {
                demDir.mkdirs()
            } catch (_: Throwable) {
                // Non-fatal; caller inspects directory existence
            }
        }
        return demDir
    }

    /** Invalidates the `@Volatile` directory index and bumps [revisionFlow]. */
    @JvmStatic
    fun notifyDemStorageChanged() {
        val next = revisionCounter.incrementAndGet()
        cachedIndex = null
        _revisionFlow.value = next
    }

    /** Validates and canonicalizes a bare `.hgt` filename (e.g. `n48e009.hgt` -> `N48E009.hgt`). */
    @JvmStatic
    fun canonicalizeHgtFileName(rawName: String?): String? {
        val trimmed = rawName?.trim()
        val hasUnsafe = trimmed.isNullOrBlank() || hasPathSeparatorOrNull(trimmed)
        val match = if (!hasUnsafe) HGT_FILENAME_REGEX.matchEntire(trimmed) else null
        return match?.let { formatValidatedTileMatch(it) }
    }

    /**
     * Security-hardened ZIP entry name validator: rejects NUL, leading `/` or `\`, `..`, and
     * `__MACOSX/` metadata, normalizes `\` -> `/`, extracts basename, and canonicalizes `.hgt` to uppercase.
     */
    @JvmStatic
    fun canonicalizeZipEntryToHgtName(rawEntryName: String?): String? {
        if (rawEntryName.isNullOrBlank() || isUnsafeZipEntryPath(rawEntryName) ||
            isIgnoredZipMetadataEntry(rawEntryName)
        ) {
            return null
        }
        val normalized = rawEntryName.replace('\\', '/')
        val baseName = normalized.substringAfterLast('/')
        return if (!normalized.endsWith("/") && baseName.isNotBlank()) canonicalizeHgtFileName(baseName) else null
    }

    internal fun isIgnoredZipMetadataEntry(rawName: String): Boolean {
        val segments = rawName.replace('\\', '/').split('/')
        val baseName = segments.lastOrNull().orEmpty()
        return segments.any { it.equals("__MACOSX", ignoreCase = true) } || baseName.startsWith(".")
    }

    internal fun isUnsafeZipEntryPath(rawName: String): Boolean {
        val hasBadStart = rawName.indexOf('\u0000') >= 0 || rawName.startsWith("/") || rawName.startsWith("\\")
        return hasBadStart || rawName.replace('\\', '/').split('/').any { it == ".." }
    }

    /** Looks up a canonical `.hgt` tile in [context]'s DEM directory via the `@Volatile` index. */
    @JvmStatic
    fun findTileFile(context: Context?, canonicalTileName: String): File? =
        getDemDirectory(context, createIfMissing = false)?.let { findTileFileInDirectory(it, canonicalTileName) }

    /** Lock-free `O(1)` lookup against the `@Volatile` snapshot for [directory]. */
    @JvmStatic
    fun findTileFileInDirectory(directory: File, canonicalTileName: String): File? {
        val rev = revisionCounter.get()
        val path = directory.path
        val snap = cachedIndex
        val activeIndex = if (snap != null && snap.dirPath == path && snap.revision == rev) {
            snap
        } else {
            rebuildDirectoryIndex(directory, path)
        }
        return activeIndex.tilesByName[canonicalTileName]
    }

    /** Lists all valid installed `.hgt` tiles in [context]'s DEM directory sorted by filename. */
    @JvmStatic
    fun listInstalledTiles(context: Context?): List<InstalledDemTile> =
        listInstalledTilesInDirectory(getDemDirectory(context, createIfMissing = false))

    /** Pure-JVM listing of all valid `.hgt` tiles in [directory], sorted ascending by filename. */
    @JvmStatic
    fun listInstalledTilesInDirectory(directory: File?): List<InstalledDemTile> {
        if (directory == null || !directory.isDirectory) return emptyList()
        return scanValidTilesMap(directory).values.mapNotNull { file ->
            HgtDemReader.HgtResolution.fromFileSize(file.length())?.let { res ->
                InstalledDemTile(
                    fileName = file.name,
                    absolutePath = file.absolutePath,
                    fileSizeBytes = file.length(),
                    resolution = res,
                    lastModifiedMs = file.lastModified().coerceAtLeast(0L)
                )
            }
        }.sortedBy { it.fileName }
    }

    /** Returns total disk footprint in bytes across [tiles]. */
    @JvmStatic
    fun totalInstalledBytes(tiles: List<InstalledDemTile>): Long = tiles.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

    /** Imports one or more `.hgt` or `.hgt.zip`/`.zip` documents selected via Android SAF. */
    @JvmStatic
    fun importFromUris(
        context: Context,
        uris: List<Uri>,
        availableBytesProvider: (File) -> Long = ::getAvailableBytes
    ): DemImportResult = OfflineDemImporter.importFromUris(context, uris, availableBytesProvider)

    /** Pure-JVM atomic importer for a single `.hgt` [inputStream]. */
    @JvmStatic
    fun importHgtStream(
        demDir: File,
        displayName: String?,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long = ::getAvailableBytes
    ): DemImportResult = OfflineDemImporter.importHgtStream(demDir, displayName, inputStream, availableBytesProvider)

    /** Pure-JVM hardened `.hgt.zip` / `.zip` importer. */
    @JvmStatic
    fun importZipStream(
        demDir: File,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long = ::getAvailableBytes
    ): DemImportResult = OfflineDemImporter.importZipStream(demDir, inputStream, availableBytesProvider)

    /**
     * Pure-JVM streaming `.hgt.gz` / raw `.hgt` atomic installer enforcing GZIP magic detection,
     * hard `SRTM1` byte-length cap (gzip-bomb guard), mid-stream cancellation, free-space headroom,
     * `fd.sync()`, and atomic `.tmp` -> `.hgt` rename (`REQ-MAP-081.6`, `ATT-10047`).
     */
    @JvmStatic
    fun importGzipOrRawHgtStream(
        demDir: File,
        canonicalFileName: String,
        inputStream: InputStream,
        availableBytesProvider: (File) -> Long = ::getAvailableBytes,
        isCancelled: () -> Boolean = { false },
        notifyStorage: Boolean = true
    ): DemTileStreamInstallStatus = OfflineDemImporter.importGzipOrRawHgtStream(
        demDir = demDir,
        canonicalFileName = canonicalFileName,
        inputStream = inputStream,
        availableBytesProvider = availableBytesProvider,
        isCancelled = isCancelled,
        notifyStorage = notifyStorage
    )

    /** Containment-checked deletion of a single `.hgt` tile in [context]'s DEM directory. */
    @JvmStatic
    fun deleteTile(context: Context?, fileName: String): Boolean =
        getDemDirectory(context, createIfMissing = false)?.let { deleteTileFromDirectory(it, fileName) } == true

    /** Pure-JVM containment-checked deletion of a single `.hgt` tile (all case variants) inside [demDir]. */
    @JvmStatic
    fun deleteTileFromDirectory(demDir: File, fileName: String): Boolean {
        val canonicalName = canonicalizeHgtFileName(fileName)
        if (canonicalName == null || !demDir.isDirectory) return false
        var deletedAny = false
        for (child in demDir.listFiles().orEmpty()) {
            if (child.isFile && canonicalizeHgtFileName(child.name) == canonicalName &&
                deleteContainedFile(child, demDir)
            ) {
                deletedAny = true
            }
        }
        if (deletedAny) notifyDemStorageChanged()
        return deletedAny
    }

    /** Containment-checked deletion of all `.hgt` tiles in [context]'s DEM directory. */
    @JvmStatic
    fun deleteAllTiles(context: Context?): Int =
        getDemDirectory(context, createIfMissing = false)?.let { deleteAllTilesFromDirectory(it) } ?: 0

    /** Pure-JVM containment-checked deletion of all valid `.hgt` tiles (incl. case variants) inside [demDir]. */
    @JvmStatic
    fun deleteAllTilesFromDirectory(demDir: File): Int {
        if (!demDir.isDirectory) return 0
        var deletedCount = 0
        for (file in demDir.listFiles().orEmpty()) {
            if (file.isFile && canonicalizeHgtFileName(file.name) != null && deleteContainedFile(file, demDir)) {
                deletedCount++
            }
        }
        if (deletedCount > 0) notifyDemStorageChanged()
        return deletedCount
    }

    /**
     * Containment-checked garbage collection deleting any installed `.hgt` tile in [context]'s DEM
     * directory for which [shouldKeepTileId] returns `false` (`REQ-MAP-080.2`, `ATT-10166`).
     */
    @JvmStatic
    fun pruneUnneededTiles(context: Context?, shouldKeepTileId: (String) -> Boolean): Int =
        getDemDirectory(context, createIfMissing = false)
            ?.let { pruneUnneededTilesFromDirectory(it, shouldKeepTileId) }
            ?: 0

    /**
     * Pure-JVM containment-checked garbage collection deleting `.hgt` tiles (incl. case variants)
     * inside [demDir] whose canonical tile ID (e.g. `N48E009`) fails [shouldKeepTileId].
     */
    @JvmStatic
    fun pruneUnneededTilesFromDirectory(demDir: File, shouldKeepTileId: (String) -> Boolean): Int {
        if (!demDir.isDirectory) return 0
        var deletedCount = 0
        for (file in demDir.listFiles().orEmpty()) {
            val canonicalFileName = if (file.isFile) canonicalizeHgtFileName(file.name) else null
            val tileId = canonicalFileName?.removeSuffix(HGT_EXTENSION)
            if (tileId != null && !shouldKeepTileId(tileId) && deleteContainedFile(file, demDir)) {
                deletedCount++
            }
        }
        if (deletedCount > 0) notifyDemStorageChanged()
        return deletedCount
    }

    private fun deleteContainedFile(file: File, demDir: File): Boolean =
        isInsideDirectory(file, demDir) && (file.delete() || !file.exists())

    /** Verifies [target] resolves canonically strictly inside [rootDirectory]. */
    @JvmStatic
    fun isInsideDirectory(target: File, rootDirectory: File): Boolean {
        val cTarget = try { target.canonicalPath } catch (_: Throwable) { null }
        val cRoot = try { rootDirectory.canonicalPath } catch (_: Throwable) { null }
        return if (cTarget != null && cRoot != null) {
            val prefix = if (cRoot.endsWith(File.separator)) cRoot else "$cRoot${File.separator}"
            cTarget.startsWith(prefix)
        } else {
            false
        }
    }

    /** Returns available free bytes on the storage volume backing [directory], or `-1L` if unavailable. */
    @JvmStatic
    fun getAvailableBytes(directory: File?): Long {
        val probe = when {
            directory == null -> null
            directory.exists() -> directory
            else -> directory.parentFile
        } ?: return -1L
        return try {
            StatFs(probe.absolutePath).availableBytes
        } catch (_: Throwable) {
            try { probe.usableSpace.takeIf { it > 0L } ?: -1L } catch (_: Throwable) { -1L }
        }
    }

    private fun resolveDemDirFromContext(context: Context): File? = try {
        val appCtx = context.applicationContext ?: context
        val ext = appCtx.getExternalFilesDir(DEM_DIR_NAME)
        if (ext != null && ext.path.isNotBlank()) {
            ext
        } else {
            appCtx.filesDir?.takeIf { it.path.isNotBlank() }?.let { File(it, DEM_DIR_NAME) }
        }
    } catch (_: Throwable) {
        null
    }

    private fun hasPathSeparatorOrNull(value: String): Boolean =
        value.indexOf('\u0000') >= 0 || value.contains('/') || value.contains('\\') || value.contains("..")

    private fun formatValidatedTileMatch(match: MatchResult): String? {
        val latChar = match.groupValues[GROUP_LAT_SIGN].uppercase(Locale.ROOT)[0]
        val latDeg = match.groupValues[GROUP_LAT_DEG].toIntOrNull()
        val lonChar = match.groupValues[GROUP_LON_SIGN].uppercase(Locale.ROOT)[0]
        val lonDeg = match.groupValues[GROUP_LON_DEG].toIntOrNull()
        val latOk = latDeg != null &&
            if (latChar == 'N') latDeg in 0..MAX_NORTH_LAT_TILE else latDeg in 1..MAX_SOUTH_LAT_TILE
        val lonOk = lonDeg != null &&
            if (lonChar == 'E') lonDeg in 0..MAX_EAST_LON_TILE else lonDeg in 1..MAX_WEST_LON_TILE
        return if (latOk && lonOk) {
            String.format(Locale.ROOT, "%c%02d%c%03d.hgt", latChar, latDeg, lonChar, lonDeg)
        } else {
            null
        }
    }

    private fun rebuildDirectoryIndex(directory: File, path: String): DemDirectoryIndex = synchronized(indexLock) {
        val latestRev = revisionCounter.get()
        val inside = cachedIndex
        if (inside != null && inside.dirPath == path && inside.revision == latestRev) {
            inside
        } else {
            DemDirectoryIndex(path, latestRev, scanValidTilesMap(directory)).also { cachedIndex = it }
        }
    }

    private fun scanValidTilesMap(directory: File): Map<String, File> {
        val children = if (directory.isDirectory) {
            try { directory.listFiles() } catch (_: Throwable) { null }
        } else {
            null
        } ?: return emptyMap()
        val result = LinkedHashMap<String, File>()
        for (file in children) {
            val canonical = resolveValidTileFile(file)
            if (canonical != null && (canonical !in result || file.name == canonical)) {
                result[canonical] = file
            }
        }
        return result
    }

    private fun resolveValidTileFile(file: File): String? {
        val readable = file.isFile && !file.name.startsWith(".") && file.canRead()
        val canonical = if (readable) canonicalizeHgtFileName(file.name) else null
        return if (canonical != null && HgtDemReader.HgtResolution.fromFileSize(file.length()) != null) {
            canonical
        } else {
            null
        }
    }
}
