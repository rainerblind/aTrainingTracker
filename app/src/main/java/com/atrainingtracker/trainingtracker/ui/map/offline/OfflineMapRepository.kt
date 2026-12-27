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
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.trainingtracker.elevation.DemGeoBounds
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.elevation.OfflineDemTilePlanner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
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
 * Repository managing installed offline Mapsforge `.map` files in scoped app storage
 * (`REQ-MAP-072.1`, `ATT-10048`).
 *
 * Enforces:
 * - Zero runtime storage permissions (`getExternalFilesDir("maps")` -> fallback `filesDir/maps`).
 * - Atomic `.part` replacement helper for catalog downloads (`OfflineMapDownloadWorker`).
 * - Handle-safe deletion/replacement via [OfflineMapTileProviderManager.runWithClosedHandles] so
 *   open `MultiMapDataStore` handles are cleanly released prior to unlinking files on disk.
 */
object OfflineMapRepository {
    /** Minimum free storage headroom required before writing a downloaded `.map` file. */
    const val MIN_FREE_STORAGE_MARGIN_BYTES: Long = 50L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 64 * 1024

    /** Lists all installed `.map` files enriched with parsed Mapsforge header metadata. */
    fun listInstalledMaps(context: Context?): List<InstalledOfflineMap> {
        val files = OfflineMapStorage.listInstalledMapFiles(context)
        return files.map { file -> buildInstalledMapModel(file) }
            .sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    /**
     * Observes offline map download states via the single repository-level completion observer,
     * triggering [OfflineMapTileProviderManager.reload] strictly once per completed download
     * (`REQ-MAP-089.1`, `ATT-10949`).
     */
    fun observeDownloads(
        context: Context,
        sourceFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
    ): Flow<Map<String, OfflineMapDownloadState>> =
        OfflineMapDownloadReloadObserver.observeDownloads(context, sourceFlowOverride)

    /**
     * Monotonic counter incremented once after [OfflineMapTileProviderManager.reload] finishes for
     * a completed download on the matching stream (`REQ-MAP-089.1`, `ATT-10949`).
     */
    fun observeDownloadCompletionEpoch(
        sourceFlowOverride: Flow<Map<String, OfflineMapDownloadState>>? = null
    ): StateFlow<Int> = OfflineMapDownloadReloadObserver.observeCompletionRefreshEpoch(sourceFlowOverride)

    @VisibleForTesting
    internal fun setDownloadReloadExecutorForTesting(
        executor: ((Context) -> Unit)? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ) {
        OfflineMapDownloadReloadObserver.setReloadExecutorForTesting(executor, dispatcher)
    }

    @VisibleForTesting
    internal fun resetDownloadReloadObserverForTesting() {
        OfflineMapDownloadReloadObserver.resetForTesting()
    }

    /** Returns total disk footprint in bytes across all installed offline `.map` files. */
    fun totalInstalledBytes(maps: List<InstalledOfflineMap>): Long =
        maps.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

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
        val matchingFiles = resolveDeletableMapFiles(context, fileName)
        return if (context == null || matchingFiles.isEmpty()) {
            false
        } else {
            runWithClosedHandles {
                var allDeleted = true
                for (file in matchingFiles) {
                    val deleted = file.delete() || !file.exists()
                    if (!deleted) {
                        allDeleted = false
                    }
                }
                if (allDeleted) {
                    garbageCollectOrphanDemTiles(context)
                }
                allDeleted
            }
        }
    }

    private fun resolveDeletableMapFiles(context: Context?, fileName: String): List<File> {
        val validInput = context != null &&
            fileName.isNotBlank() &&
            !fileName.contains("/") &&
            !fileName.contains("\\") &&
            !fileName.contains("..")
        return if (!validInput) {
            emptyList()
        } else {
            val candidates = buildList {
                val primaryDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
                val legacyDir = OfflineMapStorage.getLegacyMapsDirectory(context)
                addAll(OfflineMapStorage.listInstalledMapFiles(primaryDir))
                addAll(OfflineMapStorage.listInstalledMapFiles(legacyDir))
            }
                .distinctBy(::canonicalOrAbsolutePath)
                .filter { it.name.equals(fileName, ignoreCase = true) }
            if (candidates.all { OfflineMapStorage.isInsideAllowedMapsDirectory(context, it) }) {
                candidates
            } else {
                emptyList()
            }
        }
    }

    /**
     * Garbage-collects `.hgt` DEM tiles no longer covered by any remaining installed `.map` pack
     * (`REQ-MAP-080.2`, `REQ-MAP-081.6`, `ATT-10166`).
     *
     * Preserves shared border tiles still covered by another installed `.map`. When the last `.map`
     * is removed, deletes all `.hgt` files, cancels active DEM downloads, and clears cached ocean-404 IDs.
     */
    internal fun garbageCollectOrphanDemTiles(context: Context): Int {
        val remainingMaps = listInstalledMaps(context)
        return if (remainingMaps.isEmpty()) {
            clearAllDemStateOnLastMapDeleted(context)
        } else {
            val validBounds = remainingMaps.mapNotNull { map ->
                map.boundingBox?.takeIf { it.isValid() }?.let { b ->
                    DemGeoBounds(b.minLat, b.minLon, b.maxLat, b.maxLon)
                }
            }
            if (validBounds.size < remainingMaps.size) {
                0
            } else {
                val hadActiveDownload = OfflineDemDownloadWorker.cancelActiveDownloadForReconcile(context)
                val pruned = OfflineDemStorage.pruneUnneededTiles(context) { tileId ->
                    OfflineDemTilePlanner.isTileCoveredByAnyBounds(tileId, validBounds)
                }
                if (hadActiveDownload) {
                    OfflineDemDownloadWorker.enqueueForInstalledMaps(
                        context = context,
                        wifiOnly = OfflineMapPreferences.isWifiOnlyDownloads(context),
                        replaceExisting = true
                    )
                }
                pruned
            }
        }
    }

    private fun clearAllDemStateOnLastMapDeleted(context: Context): Int {
        // Cancel any active DEM download BEFORE pruning disk/prefs to eliminate TOCTOU resurrection
        runCatching {
            OfflineDemDownloadWorker.cancelDownload(context)
        }
        val deletedCount = OfflineDemStorage.deleteAllTiles(context)
        runCatching {
            OfflineMapPreferences.clearUnavailableDemTiles(context)
        }
        return deletedCount
    }

    /**
     * Atomically replaces [targetFile] with [sourcePartFile] without deleting a valid [targetFile]
     * before a complete replacement is staged (`REQ-MAP-087.3`, `ATT-10232`).
     */
    internal fun atomicReplaceFile(sourcePartFile: File, targetFile: File): Boolean =
        atomicReplaceFileInternal(sourcePartFile, targetFile)

    internal fun atomicReplaceFileInternal(
        sourcePartFile: File,
        targetFile: File,
        renameOp: (File, File) -> Boolean = { src, dst -> src.renameTo(dst) },
        copyOp: (File, File) -> Unit = ::copyAndSyncFile
    ): Boolean = when {
        !sourcePartFile.isFile -> false
        isSameFilePath(sourcePartFile, targetFile) -> true
        renameOp(sourcePartFile, targetFile) -> true
        isSameParentDir(sourcePartFile, targetFile) && swapWithBackup(sourcePartFile, targetFile, renameOp) -> true
        else -> copyStageAndSwap(sourcePartFile, targetFile, renameOp, copyOp)
    }

    private fun copyStageAndSwap(
        sourcePartFile: File,
        targetFile: File,
        renameOp: (File, File) -> Boolean,
        copyOp: (File, File) -> Unit
    ): Boolean {
        val stagedFile = File(targetFile.parentFile, "${targetFile.name}.replacing")
        return try {
            if (stagedFile.exists()) stagedFile.delete()
            copyOp(sourcePartFile, stagedFile)
            val replaced = renameOp(stagedFile, targetFile) || swapWithBackup(stagedFile, targetFile, renameOp)
            if (replaced) sourcePartFile.delete()
            replaced && targetFile.isFile
        } catch (_: Exception) {
            false
        } finally {
            if (stagedFile.exists()) stagedFile.delete()
        }
    }

    private fun swapWithBackup(
        candidateFile: File,
        targetFile: File,
        renameOp: (File, File) -> Boolean
    ): Boolean = if (!targetFile.exists()) {
        renameOp(candidateFile, targetFile)
    } else {
        val backupFile = File(targetFile.parentFile, "${targetFile.name}.bak")
        val cleared = !backupFile.exists() || backupFile.delete()
        when {
            !cleared || !renameOp(targetFile, backupFile) -> false
            renameOp(candidateFile, targetFile) -> {
                backupFile.delete()
                true
            }
            else -> {
                renameOp(backupFile, targetFile)
                false
            }
        }
    }

    private fun copyAndSyncFile(sourceFile: File, destFile: File) {
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, COPY_BUFFER_BYTES)
                output.fd.sync()
            }
        }
    }

    private fun isSameFilePath(first: File, second: File): Boolean =
        canonicalOrAbsolutePath(first) == canonicalOrAbsolutePath(second)

    private fun isSameParentDir(first: File, second: File): Boolean {
        val a = first.parentFile
        val b = second.parentFile
        return a != null && b != null && canonicalOrAbsolutePath(a) == canonicalOrAbsolutePath(b)
    }

    private fun canonicalOrAbsolutePath(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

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
}
