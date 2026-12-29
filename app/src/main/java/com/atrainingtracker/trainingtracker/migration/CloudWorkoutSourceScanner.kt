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

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveClient
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutParser
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.RateLimitException
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.ListFolderContinueErrorException
import com.dropbox.core.v2.files.ListFolderErrorException
import com.dropbox.core.v2.files.ListFolderResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.Locale

/**
 * Shared cloud workout discovery, rate-limited download retry, remote filename sanitization,
 * and [SecureZipExtractor]-hardened `.zip` staging pipeline consumed by both [AutoImportManager]
 * and [LegacyImportEngine] (`REQ-MIG-061.3`, `REQ-MIG-056`, `REQ-MIG-040`).
 */
object CloudWorkoutSourceScanner {

    private const val TAG = "CloudWorkoutScanner"

    data class CloudRemoteEntry(
        val id: String,
        val name: String,
        val pathLower: String? = null,
        val modifiedTimeMillis: Long? = null,
        val versionToken: String? = null
    )

    /**
     * Structured result of an incremental cloud scan carrying newest-first remote entries,
     * completion status, updated Dropbox cursors / reset paths, and observed Drive watermark (`REQ-MIG-070`).
     */
    data class IncrementalScanBatch(
        val entries: List<CloudRemoteEntry>,
        val isComplete: Boolean,
        val updatedDropboxCursors: Map<String, String> = emptyMap(),
        val resetDropboxPaths: Set<String> = emptySet(),
        val maxObservedModifiedTimeMillis: Long? = null
    )

    /**
     * Normalizes a workout filename into its deduplication base name by stripping the file
     * extension and trailing temporary suffixes (`-TMP`, `~`).
     */
    fun normalizeBaseFileName(fileName: String): String {
        return fileName.substringBeforeLast(".").removeSuffix("-TMP").removeSuffix("~")
    }

    /**
     * Returns target workout extensions for the requested [format] (`"fit"`, `"tcx"`, `"gpx"`, or `"all"`).
     */
    fun targetExtensionsFor(format: String, includeZip: Boolean = false): List<String> {
        val base = when (format.lowercase(Locale.ROOT)) {
            "tcx" -> listOf(".tcx")
            "gpx" -> listOf(".gpx")
            "fit" -> listOf(".fit")
            else -> listOf(".fit", ".tcx", ".gpx")
        }
        return if (includeZip) base + ".zip" else base
    }

    /**
     * Returns candidate Dropbox folder paths for the requested [format].
     */
    fun dropboxPathsFor(format: String, includeWorkoutsRoot: Boolean = false): List<String> {
        val fitPaths = if (includeWorkoutsRoot) {
            listOf("/FIT", "/apps/Workouts/FIT", "/Workouts/FIT", "/Workouts")
        } else {
            listOf("/FIT", "/apps/Workouts/FIT", "/Workouts/FIT")
        }
        return when (format.lowercase(Locale.ROOT)) {
            "tcx" -> listOf("/TCX", "/apps/Workouts/TCX")
            "gpx" -> listOf("/GPX", "/apps/Workouts/GPX")
            "fit" -> fitPaths
            else -> listOf("/TCX", "/apps/Workouts/TCX", "/GPX", "/apps/Workouts/GPX") + fitPaths
        }
    }

    /**
     * Returns candidate Google Drive folder hierarchies for the requested [format].
     */
    fun googleDriveFolderHierarchiesFor(format: String, includeAppRoot: Boolean = true): List<List<String>> {
        val appRoot = if (includeAppRoot) listOf(listOf("aTrainingTracker")) else emptyList()
        return when (format.lowercase(Locale.ROOT)) {
            "fit" -> listOf(
                listOf("FIT"),
                listOf("Workouts"),
                listOf("aTrainingTracker", "FIT"),
                listOf("aTrainingTracker", "Workouts")
            ) + appRoot
            "tcx" -> listOf(
                listOf("TCX"),
                listOf("Workouts"),
                listOf("aTrainingTracker", "TCX"),
                listOf("aTrainingTracker", "Workouts")
            ) + appRoot
            "gpx" -> listOf(
                listOf("GPX"),
                listOf("Workouts"),
                listOf("aTrainingTracker", "GPX"),
                listOf("aTrainingTracker", "Workouts")
            ) + appRoot
            else -> listOf(
                listOf("FIT"),
                listOf("TCX"),
                listOf("GPX"),
                listOf("Workouts"),
                listOf("aTrainingTracker", "FIT"),
                listOf("aTrainingTracker", "TCX"),
                listOf("aTrainingTracker", "GPX"),
                listOf("aTrainingTracker", "Workouts")
            ) + appRoot
        }
    }

    /**
     * Deduplicates remote entries by normalized base filename and sorts ascending case-insensitively
     * (`REQ-MIG-031`, `REQ-MIG-049.4`). Strictly preserved for chronological Bulk Import.
     */
    fun deduplicateAndSort(entries: List<CloudRemoteEntry>): List<CloudRemoteEntry> {
        return entries.distinctBy {
            normalizeBaseFileName(it.name).lowercase(Locale.ROOT)
        }.sortedWith { a, b ->
            String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
        }
    }

    /**
     * Sorts remote entries newest-first by [CloudRemoteEntry.modifiedTimeMillis] descending
     * (tie-breaking by filename descending case-insensitively) and deduplicates identical remote files
     * across overlapping watched folders (`REQ-MIG-070.4`).
     */
    fun deduplicateAndSortNewestFirst(entries: List<CloudRemoteEntry>): List<CloudRemoteEntry> {
        return entries.sortedWith(NEWEST_FIRST_COMPARATOR).distinctBy { entry ->
            entry.id.ifBlank { normalizeBaseFileName(entry.name).lowercase(Locale.ROOT) }
        }
    }

    private val NEWEST_FIRST_COMPARATOR = Comparator<CloudRemoteEntry> { a, b ->
        val timeCompare = (b.modifiedTimeMillis ?: Long.MIN_VALUE).compareTo(a.modifiedTimeMillis ?: Long.MIN_VALUE)
        if (timeCompare != 0) timeCompare else String.CASE_INSENSITIVE_ORDER.compare(b.name, a.name)
    }

    /**
     * Creates a configured [DbxClientV2] from the persisted Dropbox credential, or `null` if unavailable.
     */
    fun createDropboxClient(): DbxClientV2? {
        val credential = TrainingApplication.readDropboxCredential() ?: return null
        return DbxClientV2(DbxRequestConfig(BuildConfig.DROPBOX_APP_KEY), credential)
    }

    /**
     * Ensures a valid Google Drive OAuth token (refreshing synchronously if blank) and creates a
     * [GoogleDriveClient], or returns `null` if unavailable.
     */
    fun createGoogleDriveClient(context: Context): GoogleDriveClient? {
        val appContext = context.applicationContext ?: context
        var token = TrainingApplication.getGoogleDriveAuthToken()
        if (token.isNullOrBlank()) {
            token = GoogleDriveAuthManager.refreshTokenSync(appContext).getOrNull()
        }
        if (token.isNullOrBlank()) {
            return null
        }
        return GoogleDriveClient(
            tokenProvider = { TrainingApplication.getGoogleDriveAuthToken() },
            tokenRefresher = { GoogleDriveAuthManager.refreshTokenSync(appContext).getOrNull() },
            accountProvider = { TrainingApplication.getGoogleDriveAccountEmail() }
        )
    }

    /**
     * Lists Dropbox entries recursively across candidate paths for [format], continuing pagination
     * safely and returning deduplicated, ascending-sorted entries.
     */
    fun listDropboxEntries(
        dbxClient: DbxClientV2,
        format: String,
        includeWorkoutsRoot: Boolean = false,
        includeZip: Boolean = false,
        onStatus: ((String) -> Unit)? = null
    ): List<CloudRemoteEntry> {
        val possiblePaths = dropboxPathsFor(format, includeWorkoutsRoot)
        val targetExtensions = targetExtensionsFor(format, includeZip)
        val allEntries = mutableListOf<CloudRemoteEntry>()

        for (path in possiblePaths) {
            try {
                onStatus?.invoke("Scanning $path...")
                var result = dbxClient.files().listFolderBuilder(path).withRecursive(true).start()
                while (true) {
                    result.entries
                        .filterIsInstance<FileMetadata>()
                        .filter { entry -> targetExtensions.any { entry.name.lowercase(Locale.ROOT).endsWith(it) } }
                        .forEach { entry -> allEntries.add(toDropboxRemoteEntry(entry)) }
                    if (!result.hasMore) break
                    try {
                        result = dbxClient.files().listFolderContinue(result.cursor)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error continuing Dropbox folder listing for $path, keeping ${allEntries.size} entries", e)
                        break
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Dropbox folder scan failed for $path: ${e.message}")
            }
        }

        return deduplicateAndSort(allEntries)
    }

    /**
     * Lists Dropbox entries incrementally across candidate paths using persisted `listFolder` cursors
     * (`REQ-MIG-070.2`, `REQ-MIG-070.4`). Ignores non-file metadata (folders/deletions), recovers
     * cleanly from `ListFolderContinueErrorException` (`reset`) by falling back to full `listFolder`,
     * and treats missing optional candidate folders (`path/not_found`) as benign.
     */
    fun listDropboxEntriesIncremental(
        dbxClient: DbxClientV2,
        format: String,
        savedCursors: Map<String, String>,
        includeWorkoutsRoot: Boolean = true,
        includeZip: Boolean = true,
        onStatus: ((String) -> Unit)? = null
    ): IncrementalScanBatch {
        val possiblePaths = dropboxPathsFor(format, includeWorkoutsRoot)
        val targetExtensions = targetExtensionsFor(format, includeZip)
        val allEntries = mutableListOf<CloudRemoteEntry>()
        val updatedCursors = LinkedHashMap<String, String>()
        val resetPaths = LinkedHashSet<String>()
        var allComplete = true
        for (path in possiblePaths) {
            onStatus?.invoke("Scanning $path...")
            val ok = scanDropboxPathIncremental(
                dbxClient, path, savedCursors[path], targetExtensions, allEntries, updatedCursors, resetPaths
            )
            if (!ok) allComplete = false
        }
        return IncrementalScanBatch(deduplicateAndSortNewestFirst(allEntries), allComplete, updatedCursors, resetPaths)
    }

    private enum class PathStartStatus { OK, NOT_FOUND, FAILED }
    private data class PathStartOutcome(val status: PathStartStatus, val result: ListFolderResult? = null)

    private fun scanDropboxPathIncremental(
        dbxClient: DbxClientV2,
        path: String,
        savedCursor: String?,
        targetExtensions: List<String>,
        collector: MutableList<CloudRemoteEntry>,
        updatedCursors: MutableMap<String, String>,
        resetPaths: MutableSet<String>
    ): Boolean {
        val start = openDropboxPathStream(dbxClient, path, savedCursor, resetPaths)
        return when (start.status) {
            PathStartStatus.NOT_FOUND -> true
            PathStartStatus.FAILED -> false
            PathStartStatus.OK -> drainDropboxPages(
                dbxClient, path, start.result, targetExtensions, collector, updatedCursors
            )
        }
    }

    private fun openDropboxPathStream(
        dbxClient: DbxClientV2,
        path: String,
        savedCursor: String?,
        resetPaths: MutableSet<String>
    ): PathStartOutcome {
        var fallback = savedCursor.isNullOrBlank()
        var outcome: PathStartOutcome? = null
        if (!savedCursor.isNullOrBlank()) {
            try {
                outcome = PathStartOutcome(PathStartStatus.OK, dbxClient.files().listFolderContinue(savedCursor))
            } catch (e: ListFolderContinueErrorException) {
                val err = e.errorValue
                when {
                    err?.isReset == true -> {
                        Log.w(TAG, "Dropbox cursor reset for $path; falling back to full listFolder")
                        resetPaths.add(path); fallback = true
                    }
                    err?.isPath == true && err.pathValue?.isNotFound == true -> {
                        Log.w(TAG, "Dropbox watched folder $path missing on continue; clearing cursor")
                        resetPaths.add(path); outcome = PathStartOutcome(PathStartStatus.NOT_FOUND)
                    }
                    else -> {
                        Log.w(TAG, "Dropbox cursor continuation failed for $path: ${e.message}")
                        outcome = PathStartOutcome(PathStartStatus.FAILED)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Dropbox cursor continuation error for $path: ${e.message}")
                outcome = PathStartOutcome(PathStartStatus.FAILED)
            }
        }
        return if (fallback) {
            startFullDropboxListFolder(dbxClient, path)
        } else outcome ?: PathStartOutcome(PathStartStatus.FAILED)
    }

    private fun startFullDropboxListFolder(dbxClient: DbxClientV2, path: String): PathStartOutcome = try {
        PathStartOutcome(PathStartStatus.OK, dbxClient.files().listFolderBuilder(path).withRecursive(true).start())
    } catch (e: ListFolderErrorException) {
        if (e.errorValue?.isPath == true && e.errorValue?.pathValue?.isNotFound == true) {
            PathStartOutcome(PathStartStatus.NOT_FOUND)
        } else {
            Log.w(TAG, "Dropbox listFolder failed for $path: ${e.message}")
            PathStartOutcome(PathStartStatus.FAILED)
        }
    } catch (e: Exception) {
        Log.w(TAG, "Dropbox folder scan failed for $path: ${e.message}")
        PathStartOutcome(PathStartStatus.FAILED)
    }

    private fun drainDropboxPages(
        dbxClient: DbxClientV2,
        path: String,
        initialPage: ListFolderResult?,
        targetExtensions: List<String>,
        collector: MutableList<CloudRemoteEntry>,
        updatedCursors: MutableMap<String, String>
    ): Boolean {
        var page = initialPage ?: return false
        var completed = true
        while (true) {
            page.entries.filterIsInstance<FileMetadata>()
                .filter { e -> targetExtensions.any { e.name.lowercase(Locale.ROOT).endsWith(it) } }
                .forEach { collector.add(toDropboxRemoteEntry(it)) }
            if (!page.hasMore) {
                page.cursor.takeIf { it.isNotBlank() }?.let { updatedCursors[path] = it }
                break
            }
            try {
                page = dbxClient.files().listFolderContinue(page.cursor)
            } catch (e: Exception) {
                Log.e(TAG, "Error continuing Dropbox folder listing for $path", e)
                completed = false
                break
            }
        }
        return completed
    }

    private fun toDropboxRemoteEntry(entry: FileMetadata): CloudRemoteEntry {
        val modMs = runCatching { entry.serverModified.time }.getOrNull()?.takeIf { it > 0L }
            ?: runCatching { entry.clientModified.time }.getOrNull()?.takeIf { it > 0L }
        val remoteId = runCatching { entry.id }.getOrNull()?.takeIf { it.isNotBlank() } ?: entry.pathLower ?: entry.name
        val version = runCatching { entry.rev }.getOrNull()?.takeIf { it.isNotBlank() } ?: modMs?.toString()
        return CloudRemoteEntry(remoteId, entry.name, entry.pathLower, modMs, version)
    }

    /**
     * Lists Google Drive entries recursively across candidate folder hierarchies for [format],
     * skipping duplicate resolved folder IDs and returning deduplicated, ascending-sorted entries.
     */
    fun listGoogleDriveEntries(
        driveClient: GoogleDriveClient,
        format: String,
        includeAppRoot: Boolean = true,
        includeZip: Boolean = false,
        onStatus: ((String) -> Unit)? = null
    ): List<CloudRemoteEntry> {
        val targetExtensions = targetExtensionsFor(format, includeZip)
        val candidateHierarchies = googleDriveFolderHierarchiesFor(format, includeAppRoot)
        val allEntries = mutableListOf<CloudRemoteEntry>()
        val searchedFolderIds = mutableSetOf<String>()

        for (hierarchy in candidateHierarchies) {
            try {
                val folderDisplay = hierarchy.joinToString("/")
                onStatus?.invoke("Scanning Google Drive: $folderDisplay...")
                val folderId = driveClient.resolveFolderHierarchy(hierarchy)
                if (folderId != null && searchedFolderIds.add(folderId)) {
                    val scanResult = driveClient.listFilesRecursivelyResult(folderId, targetExtensions)
                    scanResult.entries.forEach { file ->
                        allEntries.add(CloudRemoteEntry(id = file.id, name = file.name))
                    }
                    if (!scanResult.isComplete) {
                        Log.w(TAG, "Google Drive folder scan incomplete for $folderDisplay: ${scanResult.error?.message}")
                        onStatus?.invoke("Google Drive scan incomplete: ${scanResult.error?.message ?: "unknown error"}")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Google Drive folder scan failed for ${hierarchy.joinToString("/")}: ${e.message}")
            }
        }

        return deduplicateAndSort(allEntries)
    }

    /**
     * Lists Google Drive entries incrementally using a server-clock `modifiedTime` watermark
     * minus [overlapMillis] safety overlap and `orderBy=modifiedTime desc` (`REQ-MIG-070.1`, `.4`).
     */
    fun listGoogleDriveEntriesIncremental(
        driveClient: GoogleDriveClient,
        format: String,
        watermarkMillis: Long?,
        overlapMillis: Long = AutoImportSyncStateStore.GOOGLE_DRIVE_WATERMARK_OVERLAP_MS,
        includeAppRoot: Boolean = false,
        includeZip: Boolean = true,
        onStatus: ((String) -> Unit)? = null
    ): IncrementalScanBatch {
        val targetExtensions = targetExtensionsFor(format, includeZip)
        val candidateHierarchies = googleDriveFolderHierarchiesFor(format, includeAppRoot)
        val modifiedAfterIso = watermarkMillis?.takeIf { it > 0L }
            ?.let { Instant.ofEpochMilli((it - overlapMillis).coerceAtLeast(0L)).toString() }
        val allEntries = mutableListOf<CloudRemoteEntry>()
        val searchedFolderIds = mutableSetOf<String>()
        var allComplete = true
        var maxObservedModified: Long? = null

        for (hierarchy in candidateHierarchies) {
            val outcome = scanDriveHierarchyIncremental(
                driveClient, hierarchy, targetExtensions, modifiedAfterIso, searchedFolderIds, allEntries, onStatus
            )
            if (!outcome.isComplete) allComplete = false
            val obs = outcome.maxObservedModifiedTimeMillis
            if (obs != null && (maxObservedModified == null || obs > maxObservedModified)) {
                maxObservedModified = obs
            }
        }
        return IncrementalScanBatch(
            entries = deduplicateAndSortNewestFirst(allEntries),
            isComplete = allComplete,
            maxObservedModifiedTimeMillis = maxObservedModified
        )
    }

    private data class DriveHierarchyScanOutcome(
        val isComplete: Boolean,
        val maxObservedModifiedTimeMillis: Long? = null
    )

    private fun scanDriveHierarchyIncremental(
        driveClient: GoogleDriveClient,
        hierarchy: List<String>,
        targetExtensions: List<String>,
        modifiedAfterIso: String?,
        searchedFolderIds: MutableSet<String>,
        collector: MutableList<CloudRemoteEntry>,
        onStatus: ((String) -> Unit)?
    ): DriveHierarchyScanOutcome = try {
        val folderDisplay = hierarchy.joinToString("/")
        onStatus?.invoke("Scanning Google Drive: $folderDisplay...")
        val folderId = driveClient.resolveFolderHierarchy(hierarchy)
        when {
            folderId == null -> DriveHierarchyScanOutcome(isComplete = !driveClient.hadLastCallFailure())
            !searchedFolderIds.add(folderId) -> DriveHierarchyScanOutcome(isComplete = true)
            else -> collectDriveFolderIncremental(
                driveClient, folderId, folderDisplay, targetExtensions, modifiedAfterIso, collector
            )
        }
    } catch (e: Exception) {
        Log.w(TAG, "Google Drive folder scan failed for ${hierarchy.joinToString("/")}: ${e.message}")
        DriveHierarchyScanOutcome(isComplete = false)
    }

    private fun collectDriveFolderIncremental(
        driveClient: GoogleDriveClient,
        folderId: String,
        folderDisplay: String,
        targetExtensions: List<String>,
        modifiedAfterIso: String?,
        collector: MutableList<CloudRemoteEntry>
    ): DriveHierarchyScanOutcome {
        val scanResult = driveClient.listFilesRecursivelyResult(
            folderId = folderId,
            extensions = targetExtensions,
            modifiedAfterIso = modifiedAfterIso,
            orderByModifiedDesc = true
        )
        var maxObserved: Long? = null
        scanResult.entries.forEach { file ->
            val modMs = file.modifiedTimeMillis
            if (modMs != null && (maxObserved == null || modMs > maxObserved)) maxObserved = modMs
            val token = file.modifiedTime ?: modMs?.toString()
            collector.add(CloudRemoteEntry(file.id, file.name, null, modMs, token))
        }
        if (!scanResult.isComplete) {
            Log.w(TAG, "Google Drive scan incomplete for $folderDisplay: ${scanResult.error?.message}")
        }
        return DriveHierarchyScanOutcome(scanResult.isComplete, maxObserved)
    }

    /**
     * Downloads a Dropbox file with [RateLimitException] backoff (`backoffMillis + 500ms`)
     * and transient retry (`REQ-MIG-061.3`).
     */
    suspend fun downloadDropboxWithRetry(
        dbxClient: DbxClientV2,
        pathLower: String,
        targetFile: File,
        maxRetries: Int = 3,
        delayFn: suspend (Long) -> Unit = ::delay
    ): Boolean {
        var attempt = 0
        while (attempt < maxRetries) {
            attempt++
            try {
                FileOutputStream(targetFile).use { fos ->
                    dbxClient.files().download(pathLower).download(fos)
                }
                return true
            } catch (e: RateLimitException) {
                val backoffMs = e.backoffMillis + 500L
                Log.w(TAG, "Dropbox rate limit hit for $pathLower. Backing off for ${backoffMs}ms (attempt $attempt/$maxRetries)...")
                if (attempt >= maxRetries) return false
                delayFn(backoffMs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "Transient Dropbox download error for $pathLower (attempt $attempt/$maxRetries): ${e.message}")
                if (attempt >= maxRetries) return false
                delayFn(1000L * attempt)
            }
        }
        return false
    }

    /**
     * Downloads a Google Drive file with transient retry backoff (`REQ-MIG-061.3`).
     */
    suspend fun downloadGoogleDriveWithRetry(
        driveClient: GoogleDriveClient,
        fileId: String,
        targetFile: File,
        maxRetries: Int = 3,
        delayFn: suspend (Long) -> Unit = ::delay
    ): Boolean {
        var attempt = 0
        while (attempt < maxRetries) {
            attempt++
            try {
                val success = driveClient.downloadFileById(fileId, targetFile)
                if (success) return true
                if (attempt >= maxRetries) return false
                delayFn(1000L * attempt)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "Transient Google Drive download error for $fileId (attempt $attempt/$maxRetries): ${e.message}")
                if (attempt >= maxRetries) return false
                delayFn(1000L * attempt)
            }
        }
        return false
    }

    /**
     * Validates a remote filename strictly inside [workerDir] via [SecureZipExtractor.sanitizeDriveFileName].
     * Deletes [workerDir] and returns `null` when any traversal or invalid filename violation is detected.
     */
    fun sanitizeRemoteTargetFile(entryName: String, workerDir: File): File? {
        return try {
            SecureZipExtractor.sanitizeDriveFileName(entryName, workerDir)
        } catch (e: SecurityException) {
            Log.e(TAG, "Security violation: Invalid remote file name: $entryName", e)
            workerDir.deleteRecursively()
            null
        }
    }

    /**
     * Prepares downloaded file(s) for workout ingestion. If [downloadedFile] is a `.zip` archive,
     * unpacks it into an isolated child directory under [stagingRoot] strictly via
     * [SecureZipExtractor.extractWorkoutArchive], throwing [SecurityException] on any Zip-Slip,
     * symlink, null-byte, or zip-bomb violation, and returns only supported workout files
     * (`.fit`, `.tcx`, `.gpx`).
     */
    fun prepareLocalImportFiles(downloadedFile: File, stagingRoot: File): List<File> {
        if (!downloadedFile.name.endsWith(".zip", ignoreCase = true)) {
            return listOf(downloadedFile)
        }
        val extractDir = File(stagingRoot, "zip_extract")
        val extracted = SecureZipExtractor.extractWorkoutArchive(downloadedFile, extractDir)
        return extracted.filter { WorkoutParser.forFormat(it.name) != null }
    }
}
