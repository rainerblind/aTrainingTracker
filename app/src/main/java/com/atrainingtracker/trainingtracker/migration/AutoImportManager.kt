/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL-3.0-or-later
 */
package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectWorkoutSyncWorker
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.migration.AutoImportSyncStateStore.CloudSource
import com.atrainingtracker.trainingtracker.migration.parsers.WorkoutParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Incremental cloud auto-import engine (`REQ-MIG-052`, `REQ-MIG-061.3`, `REQ-MIG-070`).
 *
 * Uses Google Drive `modifiedTime` watermarks (`orderBy=modifiedTime desc`), Dropbox per-path
 * `listFolderContinue` cursors with `reset` fallback, and a device-local processed ledger
 * ([AutoImportSyncStateStore]) for O(1) pre-download skipping and newest-first delivery.
 */
object AutoImportManager {

    private const val TAG = "AutoImportManager"
    const val COOLDOWN_MILLIS: Long = 15 * 60 * 1000L

    private val isSyncingState = AtomicBoolean(false)
    private val syncMutex = Mutex()

    fun isSyncing(): Boolean = isSyncingState.get() || syncMutex.isLocked

    data class SyncResult(
        val importedCount: Int,
        val skippedCount: Int,
        val failedCount: Int,
        val errorMessage: String? = null,
        val mergedCount: Int = 0
    ) {
        val totalProcessed: Int get() = importedCount + mergedCount + skippedCount + failedCount
        val isSuccess: Boolean get() = errorMessage == null
    }

    data class CloudFileItem(
        val id: String,
        val name: String,
        val pathLower: String? = null,
        val modifiedTimeMillis: Long? = null,
        val versionToken: String? = null
    )

    internal data class SourceIncrementalBatch(
        val items: List<CloudFileItem>,
        val isComplete: Boolean,
        val updatedDropboxCursors: Map<String, String> = emptyMap(),
        val resetDropboxPaths: Set<String> = emptySet(),
        val maxObservedModifiedTimeMillis: Long? = null
    )

    @VisibleForTesting var snapshotProvider: ((Context) -> ExistingWorkoutsSnapshot)? = null
    @VisibleForTesting var stateStoreProvider: ((Context) -> AutoImportSyncStateStore)? = null
    @VisibleForTesting var clockProvider: () -> Long = { System.currentTimeMillis() }
    @VisibleForTesting var dropboxLister: (suspend (Context, List<String>, List<String>) -> List<CloudFileItem>)? = null
    @VisibleForTesting internal var dropboxIncrementalLister: (
        suspend (Context, String, Map<String, String>) -> SourceIncrementalBatch
    )? = null
    @VisibleForTesting var dropboxDownloader: (suspend (Context, CloudFileItem, File) -> Boolean)? = null
    @VisibleForTesting var googleDriveLister: (suspend (Context, String) -> List<CloudFileItem>)? = null
    @VisibleForTesting internal var googleDriveIncrementalLister: (
        suspend (Context, String, Long?) -> SourceIncrementalBatch
    )? = null
    @VisibleForTesting var googleDriveDownloader: (suspend (Context, CloudFileItem, File) -> Boolean)? = null

    @VisibleForTesting
    fun resetForTesting() {
        isSyncingState.set(false)
        snapshotProvider = null
        stateStoreProvider = null
        clockProvider = { System.currentTimeMillis() }
        dropboxLister = null
        dropboxIncrementalLister = null
        dropboxDownloader = null
        googleDriveLister = null
        googleDriveIncrementalLister = null
        googleDriveDownloader = null
        AutoImportSyncStateStore.resetSingletonForTesting()
    }

    @JvmStatic
    fun invalidateDropboxState(context: Context) =
        resolveStateStore(context.applicationContext ?: context).invalidateSource(CloudSource.DROPBOX)

    @JvmStatic
    fun invalidateGoogleDriveState(context: Context) =
        resolveStateStore(context.applicationContext ?: context).invalidateSource(CloudSource.GOOGLE_DRIVE)

    @JvmStatic
    fun invalidateAllState(context: Context) =
        resolveStateStore(context.applicationContext ?: context).invalidateAll()

    /** Triggers cooldown-gated incremental auto-import on [Dispatchers.IO] (`REQ-MIG-070.5`). */
    fun triggerSyncIfNeeded(context: Context) {
        if (!isAutoImportReadyForTrigger() || syncMutex.isLocked || !isSyncingState.compareAndSet(false, true)) {
            return
        }
        val appContext = context.applicationContext ?: context
        CoroutineScope(Dispatchers.IO).launch {
            try {
                syncIncremental(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "Background auto-import failed: ${e.message}")
            } finally {
                isSyncingState.set(false)
            }
        }
    }

    private fun isAutoImportReadyForTrigger(): Boolean {
        val elapsed = clockProvider() - TrainingApplication.getAutoImportLastSyncTime()
        return TrainingApplication.isAutoImportEnabled() &&
            (isDropboxAutoImportReady() || isGoogleDriveAutoImportReady()) &&
            elapsed >= COOLDOWN_MILLIS
    }

    private fun isDropboxAutoImportReady(): Boolean =
        TrainingApplication.isAutoImportDropboxEnabled() &&
            TrainingApplication.uploadToDropbox() &&
            TrainingApplication.readDropboxCredential() != null

    private fun isGoogleDriveAutoImportReady(): Boolean =
        TrainingApplication.isAutoImportGoogleDriveEnabled() &&
            TrainingApplication.uploadToGoogleDrive()

    /** Executes non-interactive incremental cloud synchronization serialized under [syncMutex]. */
    suspend fun syncIncremental(
        context: Context,
        onStatus: ((String) -> Unit)? = null
    ): SyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock { runSyncIncrementalLocked(context, onStatus) }
    }

    private suspend fun runSyncIncrementalLocked(
        context: Context,
        onStatus: ((String) -> Unit)?
    ): SyncResult {
        val preconditionError = resolveSyncPreconditionError()
        if (preconditionError != null) return SyncResult(0, 0, 0, preconditionError)

        val appContext = context.applicationContext ?: context
        val stateStore = resolveStateStore(appContext)
        val format = TrainingApplication.getAutoImportFormat()
        reconcileStoreContext(stateStore, format)

        val runCtx = SyncRunContext(
            appContext = appContext,
            existingSnapshot = snapshotProvider?.invoke(appContext) ?: ExistingWorkoutsSnapshot.create(appContext),
            stateStore = stateStore,
            tempDir = File(appContext.cacheDir, "auto_import_temp").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            },
            format = format,
            syncHealthConnect = TrainingApplication.isSyncImportedWorkoutsToHealthConnect(),
            uploadToStrava = TrainingApplication.uploadImportedWorkoutsToStrava(),
            counters = SyncCounters()
        )
        return executeSyncBatch(runCtx, onStatus)
    }

    private fun resolveSyncPreconditionError(): String? = when {
        !TrainingApplication.isAutoImportEnabled() -> "Auto-import is disabled"
        !isDropboxAutoImportReady() && !isGoogleDriveAutoImportReady() -> "No cloud storage sources connected"
        else -> null
    }

    private fun reconcileStoreContext(stateStore: AutoImportSyncStateStore, format: String) {
        val driveAccount = runCatching { TrainingApplication.getGoogleDriveAccountEmail() }.getOrNull()
        val dropboxAccount = runCatching { TrainingApplication.getDropboxAccountEmail() }.getOrNull()
        if (stateStore.reconcileContext(format, driveAccount, dropboxAccount)) stateStore.flush()
    }

    private suspend fun executeSyncBatch(runCtx: SyncRunContext, onStatus: ((String) -> Unit)?): SyncResult {
        try {
            withBulkImportBatch { batch ->
                if (isDropboxAutoImportReady()) syncDropboxSource(runCtx, onStatus)
                if (isGoogleDriveAutoImportReady()) syncGoogleDriveSource(runCtx, onStatus)
                if (runCtx.counters.imported > 0 || runCtx.counters.merged > 0) {
                    reconcileBulkImportBatch(runCtx.appContext, batch?.hasPersistedClimbs == true, TAG)
                }
            }
            TrainingApplication.setAutoImportLastSyncTime(clockProvider())
            val c = runCtx.counters
            TrainingApplication.setAutoImportLastSyncResult(
                formatAutoImportSummary(runCtx.appContext, c.imported, c.merged, c.skipped)
            )
            return SyncResult(c.imported, c.skipped, c.failed, mergedCount = c.merged)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Incremental auto-import failed", e)
            val errorMsg = e.message ?: "Unknown error"
            TrainingApplication.setAutoImportLastSyncResult("Failed: $errorMsg")
            val c = runCtx.counters
            return SyncResult(c.imported, c.skipped, c.failed, errorMsg, c.merged)
        } finally {
            runCtx.tempDir.deleteRecursively()
        }
    }

    private suspend fun syncDropboxSource(runCtx: SyncRunContext, onStatus: ((String) -> Unit)?) {
        onStatus?.invoke("Scanning Dropbox...")
        val batch = queryDropboxIncrementalBatch(runCtx.appContext, runCtx.format, runCtx.stateStore)
        batch.resetDropboxPaths.forEach { runCtx.stateStore.clearDropboxCursor(it) }
        val failed = processCloudEntries(
            runCtx, CloudSource.DROPBOX, "Dropbox", sortItemsNewestFirst(batch.items), ::downloadDropboxFile
        )
        if (batch.isComplete && failed == 0) runCtx.stateStore.setDropboxCursors(batch.updatedDropboxCursors)
        runCtx.stateStore.flush()
    }

    private suspend fun syncGoogleDriveSource(runCtx: SyncRunContext, onStatus: ((String) -> Unit)?) {
        onStatus?.invoke("Scanning Google Drive...")
        val batch = queryGoogleDriveIncrementalBatch(runCtx.appContext, runCtx.format, runCtx.stateStore)
        val failed = processCloudEntries(
            runCtx,
            CloudSource.GOOGLE_DRIVE,
            "Google Drive",
            sortItemsNewestFirst(batch.items),
            ::downloadGoogleDriveFile
        )
        if (batch.isComplete && failed == 0) {
            batch.maxObservedModifiedTimeMillis?.let { runCtx.stateStore.advanceGoogleDriveWatermarkMs(it) }
        }
        runCtx.stateStore.flush()
    }

    internal fun formatAutoImportSummary(context: Context, imported: Int, merged: Int, skipped: Int): String {
        val localized = runCatching {
            if (merged > 0) {
                context.getString(R.string.auto_import_status_success_with_merged, imported, merged, skipped)
            } else {
                context.getString(R.string.auto_import_status_success, imported, skipped)
            }
        }.getOrNull()
        return when {
            !localized.isNullOrBlank() -> localized
            merged > 0 -> "$imported imported, $merged merged, $skipped skipped"
            else -> "$imported imported, $skipped skipped"
        }
    }

    private class SyncCounters(
        var imported: Int = 0,
        var merged: Int = 0,
        var skipped: Int = 0,
        var failed: Int = 0,
        var jobCounter: Int = 0
    )

    private data class SyncRunContext(
        val appContext: Context,
        val existingSnapshot: ExistingWorkoutsSnapshot,
        val stateStore: AutoImportSyncStateStore,
        val tempDir: File,
        val format: String,
        val syncHealthConnect: Boolean,
        val uploadToStrava: Boolean,
        val counters: SyncCounters
    )

    private suspend fun processCloudEntries(
        runCtx: SyncRunContext,
        source: CloudSource,
        sourceLabel: String,
        entries: List<CloudFileItem>,
        downloader: suspend (Context, CloudFileItem, File) -> Boolean
    ): Int {
        var sourceFailed = 0
        for (entry in entries) {
            val token = effectiveVersionToken(entry)
            val recencyMs = entry.modifiedTimeMillis?.takeIf { it > 0L } ?: clockProvider()
            val match = runCtx.stateStore.matchProcessed(source, entry.id, token)
            if (canSkipViaLedgerOrSnapshot(runCtx, source, entry, token, recencyMs, match)) {
                runCtx.counters.skipped++
            } else if (
                downloadAndIngestEntry(
                    runCtx,
                    sourceLabel,
                    entry,
                    downloader,
                    bypassFastSkip = match == AutoImportSyncStateStore.LedgerMatch.VERSION_CHANGED
                )
            ) {
                runCtx.stateStore.recordProcessed(source, entry.id, token, recencyMs)
            } else {
                sourceFailed++
            }
        }
        return sourceFailed
    }

    private fun canSkipViaLedgerOrSnapshot(
        runCtx: SyncRunContext,
        source: CloudSource,
        entry: CloudFileItem,
        versionToken: String,
        recencyMs: Long,
        match: AutoImportSyncStateStore.LedgerMatch
    ): Boolean = when (match) {
        AutoImportSyncStateStore.LedgerMatch.UNCHANGED -> true
        AutoImportSyncStateStore.LedgerMatch.VERSION_CHANGED -> false
        AutoImportSyncStateStore.LedgerMatch.UNSEEN -> {
            val isZip = entry.name.endsWith(".zip", ignoreCase = true)
            val baseName = CloudWorkoutSourceScanner.normalizeBaseFileName(entry.name)
            val incoming = WorkoutParser.forFormat(entry.name)?.workoutSource
                ?: LegacyImportEngine.resolveSourceFromFormatHint(runCtx.format)
            val hit = !isZip && runCtx.existingSnapshot.canFastSkip(baseName, incoming)
            if (hit) runCtx.stateStore.recordProcessed(source, entry.id, versionToken, recencyMs)
            hit
        }
    }

    private suspend fun downloadAndIngestEntry(
        runCtx: SyncRunContext,
        sourceLabel: String,
        entry: CloudFileItem,
        downloader: suspend (Context, CloudFileItem, File) -> Boolean,
        bypassFastSkip: Boolean = false
    ): Boolean {
        val workerDir = File(runCtx.tempDir, "job_${++runCtx.counters.jobCounter}").apply { mkdirs() }
        val targetFile = CloudWorkoutSourceScanner.sanitizeRemoteTargetFile(entry.name, workerDir)
        if (targetFile == null) {
            runCtx.counters.failed++
            return false
        }
        return try {
            val downloaded = downloader(runCtx.appContext, entry, targetFile)
            if (!downloaded || !targetFile.exists()) {
                runCtx.counters.failed++
                false
            } else {
                val isZip = entry.name.endsWith(".zip", ignoreCase = true)
                val files = CloudWorkoutSourceScanner.prepareLocalImportFiles(targetFile, workerDir)
                when {
                    files.isEmpty() && isZip -> {
                        runCtx.counters.skipped++
                        true
                    }
                    files.isEmpty() -> {
                        runCtx.counters.failed++
                        false
                    }
                    else -> ingestExtractedFiles(runCtx, isZip, files, bypassFastSkip)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (se: SecurityException) {
            Log.e(TAG, "Security violation importing ${entry.name} from $sourceLabel: ${se.message}", se)
            runCtx.counters.failed++
            false
        } catch (e: Exception) {
            Log.e(TAG, "Error importing file ${entry.name} from $sourceLabel", e)
            runCtx.counters.failed++
            false
        } finally {
            workerDir.deleteRecursively()
        }
    }

    private suspend fun ingestExtractedFiles(
        runCtx: SyncRunContext,
        isZipArchive: Boolean,
        filesToImport: List<File>,
        bypassFastSkip: Boolean = false
    ): Boolean {
        var entryFailures = 0
        for (workoutFile in filesToImport) {
            val baseName = CloudWorkoutSourceScanner.normalizeBaseFileName(workoutFile.name)
            val incoming = WorkoutParser.forFormat(workoutFile.name)?.workoutSource
                ?: LegacyImportEngine.resolveSourceFromFormatHint(runCtx.format)
            if (isZipArchive && !bypassFastSkip && runCtx.existingSnapshot.canFastSkip(baseName, incoming)) {
                runCtx.counters.skipped++
            } else {
                val res = importLocalFileNonInteractively(
                    runCtx.appContext, workoutFile, runCtx.format, runCtx.uploadToStrava
                )
                if (recordImportOutcome(runCtx, baseName, incoming, res)) entryFailures++
            }
        }
        return entryFailures == 0
    }

    private fun recordImportOutcome(
        runCtx: SyncRunContext,
        workoutBaseName: String,
        incomingSource: WorkoutSource?,
        importResult: LegacyImportEngine.ImportResult
    ): Boolean = when (importResult.status) {
        LegacyImportEngine.ImportStatus.SUCCESS -> {
            runCtx.existingSnapshot.register(workoutBaseName, source = incomingSource)
            runCtx.counters.imported++
            importResult.workoutId?.let { id ->
                if (runCtx.syncHealthConnect) HealthConnectWorkoutSyncWorker.enqueue(runCtx.appContext, id)
            }
            false
        }
        LegacyImportEngine.ImportStatus.MERGED -> {
            runCtx.existingSnapshot.register(workoutBaseName, source = incomingSource)
            runCtx.counters.merged++
            false
        }
        LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED -> {
            runCtx.existingSnapshot.register(workoutBaseName, source = incomingSource)
            runCtx.counters.skipped++
            false
        }
        LegacyImportEngine.ImportStatus.FAILED -> {
            runCtx.counters.failed++
            true
        }
    }

    private fun resolveStateStore(context: Context): AutoImportSyncStateStore =
        stateStoreProvider?.invoke(context) ?: AutoImportSyncStateStore.forContext(context)

    internal fun effectiveVersionToken(item: CloudFileItem): String =
        item.versionToken?.takeIf { it.isNotBlank() } ?: item.modifiedTimeMillis?.toString() ?: ""

    internal fun sortItemsNewestFirst(items: List<CloudFileItem>): List<CloudFileItem> =
        items.sortedWith(ITEM_NEWEST_FIRST_COMPARATOR)

    private val ITEM_NEWEST_FIRST_COMPARATOR = Comparator<CloudFileItem> { a, b ->
        val timeCompare = (b.modifiedTimeMillis ?: Long.MIN_VALUE).compareTo(a.modifiedTimeMillis ?: Long.MIN_VALUE)
        if (timeCompare != 0) timeCompare else String.CASE_INSENSITIVE_ORDER.compare(b.name, a.name)
    }

    private suspend fun queryDropboxIncrementalBatch(
        context: Context,
        format: String,
        stateStore: AutoImportSyncStateStore
    ): SourceIncrementalBatch {
        val savedCursors = stateStore.getDropboxCursorsSnapshot()
        val incHook = dropboxIncrementalLister
        val legacyHook = dropboxLister
        return when {
            incHook != null -> incHook.invoke(context, format, savedCursors)
            legacyHook != null -> {
                val exts = CloudWorkoutSourceScanner.targetExtensionsFor(format)
                val paths = CloudWorkoutSourceScanner.dropboxPathsFor(format, includeWorkoutsRoot = true)
                SourceIncrementalBatch(legacyHook.invoke(context, paths, exts), isComplete = true)
            }
            else -> queryDropboxClientIncremental(format, savedCursors)
        }
    }

    private fun queryDropboxClientIncremental(
        format: String,
        savedCursors: Map<String, String>
    ): SourceIncrementalBatch {
        val dbxClient = CloudWorkoutSourceScanner.createDropboxClient()
            ?: return SourceIncrementalBatch(emptyList(), false)
        val scan = CloudWorkoutSourceScanner.listDropboxEntriesIncremental(
            dbxClient = dbxClient,
            format = format,
            savedCursors = savedCursors,
            includeWorkoutsRoot = true,
            includeZip = true
        )
        return SourceIncrementalBatch(
            items = scan.entries.map {
                CloudFileItem(it.id, it.name, it.pathLower, it.modifiedTimeMillis, it.versionToken)
            },
            isComplete = scan.isComplete,
            updatedDropboxCursors = scan.updatedDropboxCursors,
            resetDropboxPaths = scan.resetDropboxPaths
        )
    }

    private suspend fun downloadDropboxFile(context: Context, item: CloudFileItem, targetFile: File): Boolean {
        val hook = dropboxDownloader
        if (hook != null) return hook.invoke(context, item, targetFile)
        val dbxClient = CloudWorkoutSourceScanner.createDropboxClient()
        return dbxClient != null &&
            CloudWorkoutSourceScanner.downloadDropboxWithRetry(dbxClient, item.pathLower ?: item.name, targetFile)
    }

    private suspend fun queryGoogleDriveIncrementalBatch(
        context: Context,
        format: String,
        stateStore: AutoImportSyncStateStore
    ): SourceIncrementalBatch {
        val watermarkMs = stateStore.getGoogleDriveWatermarkMs()
        val incHook = googleDriveIncrementalLister
        val legacyHook = googleDriveLister
        return when {
            incHook != null -> incHook.invoke(context, format, watermarkMs)
            legacyHook != null -> {
                val items = legacyHook.invoke(context, format)
                val maxMod = items.mapNotNull { it.modifiedTimeMillis }.maxOrNull()
                SourceIncrementalBatch(items, true, maxObservedModifiedTimeMillis = maxMod)
            }
            else -> queryGoogleDriveClientIncremental(context, format, watermarkMs)
        }
    }

    private fun queryGoogleDriveClientIncremental(
        context: Context,
        format: String,
        watermarkMs: Long?
    ): SourceIncrementalBatch {
        val driveClient = CloudWorkoutSourceScanner.createGoogleDriveClient(context)
            ?: return SourceIncrementalBatch(emptyList(), false)
        val scan = CloudWorkoutSourceScanner.listGoogleDriveEntriesIncremental(
            driveClient = driveClient,
            format = format,
            watermarkMillis = watermarkMs,
            includeAppRoot = false,
            includeZip = true
        )
        return SourceIncrementalBatch(
            items = scan.entries.map { CloudFileItem(it.id, it.name, null, it.modifiedTimeMillis, it.versionToken) },
            isComplete = scan.isComplete,
            maxObservedModifiedTimeMillis = scan.maxObservedModifiedTimeMillis
        )
    }

    private suspend fun downloadGoogleDriveFile(context: Context, item: CloudFileItem, targetFile: File): Boolean {
        val hook = googleDriveDownloader
        if (hook != null) return hook.invoke(context, item, targetFile)
        val driveClient = CloudWorkoutSourceScanner.createGoogleDriveClient(context)
        return driveClient != null &&
            CloudWorkoutSourceScanner.downloadGoogleDriveWithRetry(driveClient, item.id, targetFile)
    }

    private suspend fun importLocalFileNonInteractively(
        context: Context,
        file: File,
        format: String,
        uploadToStrava: Boolean
    ): LegacyImportEngine.ImportResult {
        val ext = file.name.substringAfterLast('.').lowercase(Locale.ROOT)
        return when (ext) {
            "fit" -> LegacyImportEngine.importFromFitResult(context, file, null, uploadToStrava)
            "tcx" -> LegacyImportEngine.importFromTcxResult(context, file, null, uploadToStrava)
            "gpx" -> LegacyImportEngine.importFromGpxResult(context, file, null, uploadToStrava)
            else -> when (format.lowercase(Locale.ROOT)) {
                "fit" -> LegacyImportEngine.importFromFitResult(context, file, null, uploadToStrava)
                "tcx" -> LegacyImportEngine.importFromTcxResult(context, file, null, uploadToStrava)
                "gpx" -> LegacyImportEngine.importFromGpxResult(context, file, null, uploadToStrava)
                else -> LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.FAILED)
            }
        }
    }
}
