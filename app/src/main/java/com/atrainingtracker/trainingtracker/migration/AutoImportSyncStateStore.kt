/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL-3.0-or-later
 */
package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Device-local atomic JSON store for Auto-Import watermarks, Dropbox cursors, and bounded processed
 * remote-file ledger (`REQ-MIG-070.1`–`.3`), stored under `noBackupFilesDir` (fallback `filesDir`).
 */
class AutoImportSyncStateStore @VisibleForTesting internal constructor(
    private val stateFile: File?
) {
    enum class CloudSource { GOOGLE_DRIVE, DROPBOX }
    enum class LedgerMatch { UNSEEN, UNCHANGED, VERSION_CHANGED }
    data class ProcessedEntry(val versionToken: String, val lastEvaluatedMs: Long)

    private val stateLock = Any()
    private val ioLock = Any()
    private var activeFormat: String? = null
    private var googleDriveAccountKey: String? = null
    private var googleDriveWatermarkMs: Long? = null
    private var dropboxAccountKey: String? = null
    private val dropboxCursors: MutableMap<String, String> = LinkedHashMap()
    private val googleDriveLedger: MutableMap<String, ProcessedEntry> = LinkedHashMap()
    private val dropboxLedger: MutableMap<String, ProcessedEntry> = LinkedHashMap()
    private var stateRevision = 0L
    private var lastPersistedRevision = 0L

    init { loadFromDisk() }

    /** Reconciles format and cloud account keys, invalidating affected sources on change. */
    fun reconcileContext(
        format: String,
        googleDriveAccountKey: String?,
        dropboxAccountKey: String?
    ): Boolean = synchronized(stateLock) {
        val normFormat = format.trim().lowercase(Locale.ROOT)
        val normDrive = googleDriveAccountKey?.trim()?.takeIf { it.isNotEmpty() }
        val normDbx = dropboxAccountKey?.trim()?.takeIf { it.isNotEmpty() }
        var changed = false
        if (activeFormat != null && activeFormat != normFormat) {
            clearSourceLocked(CloudSource.GOOGLE_DRIVE)
            clearSourceLocked(CloudSource.DROPBOX)
            changed = true
        }
        if (activeFormat != normFormat) {
            activeFormat = normFormat
            changed = true
        }
        if (normDrive != null && normDrive != this.googleDriveAccountKey) {
            if (this.googleDriveAccountKey != null) clearSourceLocked(CloudSource.GOOGLE_DRIVE)
            this.googleDriveAccountKey = normDrive
            changed = true
        }
        if (normDbx != null && normDbx != this.dropboxAccountKey) {
            if (this.dropboxAccountKey != null) clearSourceLocked(CloudSource.DROPBOX)
            this.dropboxAccountKey = normDbx
            changed = true
        }
        if (changed) stateRevision++
        changed
    }

    /** Classifies [remoteFileId] against the persisted ledger (`UNSEEN`, `UNCHANGED`, or `VERSION_CHANGED`). */
    fun matchProcessed(source: CloudSource, remoteFileId: String, versionToken: String): LedgerMatch =
        synchronized(stateLock) {
            val existing = ledgerFor(source)[remoteFileId] ?: return LedgerMatch.UNSEEN
            if (existing.versionToken == versionToken) LedgerMatch.UNCHANGED else LedgerMatch.VERSION_CHANGED
        }

    /** Returns `true` if [remoteFileId] was evaluated with identical [versionToken]. */
    fun isProcessedUnchanged(source: CloudSource, remoteFileId: String, versionToken: String): Boolean =
        matchProcessed(source, remoteFileId, versionToken) == LedgerMatch.UNCHANGED

    /** Records an evaluated remote file version and enforces the `5,000`-entry per-source cap. */
    fun recordProcessed(source: CloudSource, remoteFileId: String, versionToken: String, evaluatedAtMs: Long) {
        if (remoteFileId.isBlank()) return
        synchronized(stateLock) {
            val ledger = ledgerFor(source)
            ledger[remoteFileId] = ProcessedEntry(versionToken, evaluatedAtMs)
            trimLedgerLocked(ledger)
            stateRevision++
        }
    }

    fun getGoogleDriveWatermarkMs(): Long? = synchronized(stateLock) { googleDriveWatermarkMs }

    fun advanceGoogleDriveWatermarkMs(observedModifiedMs: Long) {
        if (observedModifiedMs <= 0L) return
        synchronized(stateLock) {
            if (googleDriveWatermarkMs == null || observedModifiedMs > (googleDriveWatermarkMs ?: 0L)) {
                googleDriveWatermarkMs = observedModifiedMs
                stateRevision++
            }
        }
    }

    fun getDropboxCursorsSnapshot(): Map<String, String> = synchronized(stateLock) { LinkedHashMap(dropboxCursors) }
    fun getDropboxCursor(path: String): String? = synchronized(stateLock) { dropboxCursors[path] }

    fun setDropboxCursors(cursors: Map<String, String>) {
        if (cursors.isEmpty()) return
        synchronized(stateLock) {
            var changed = false
            for ((path, cursor) in cursors) {
                if (path.isNotBlank() && cursor.isNotBlank() && dropboxCursors[path] != cursor) {
                    dropboxCursors[path] = cursor
                    changed = true
                }
            }
            if (changed) stateRevision++
        }
    }

    fun clearDropboxCursor(path: String) {
        synchronized(stateLock) { if (dropboxCursors.remove(path) != null) stateRevision++ }
    }

    fun invalidateSource(source: CloudSource) {
        synchronized(stateLock) {
            clearSourceLocked(source)
            if (source == CloudSource.GOOGLE_DRIVE) googleDriveAccountKey = null else dropboxAccountKey = null
            stateRevision++
        }
        flushAsyncOrImmediate()
    }

    fun invalidateAll() {
        synchronized(stateLock) {
            clearSourceLocked(CloudSource.GOOGLE_DRIVE)
            clearSourceLocked(CloudSource.DROPBOX)
            activeFormat = null
            googleDriveAccountKey = null
            dropboxAccountKey = null
            stateRevision++
        }
        flushAsyncOrImmediate()
    }

    @VisibleForTesting
    internal fun ledgerSize(source: CloudSource): Int = synchronized(stateLock) { ledgerFor(source).size }

    /** Serialized, revision-guarded atomic flush under [ioLock] -> [stateLock]. */
    fun flush() {
        val target = stateFile ?: return
        synchronized(ioLock) {
            val snapshot = synchronized(stateLock) {
                if (stateRevision <= lastPersistedRevision) null else stateRevision to serializeLocked()
            }
            if (snapshot != null && writeAtomically(target, snapshot.second)) {
                lastPersistedRevision = snapshot.first
            }
        }
    }

    private fun flushAsyncOrImmediate() {
        if (stateFile != null) {
            if (isOnMainThread()) ioScope.launch { flush() } else flush()
        }
    }

    private fun ledgerFor(source: CloudSource): MutableMap<String, ProcessedEntry> =
        if (source == CloudSource.GOOGLE_DRIVE) googleDriveLedger else dropboxLedger

    private fun clearSourceLocked(source: CloudSource) {
        if (source == CloudSource.GOOGLE_DRIVE) {
            googleDriveWatermarkMs = null
            googleDriveLedger.clear()
        } else {
            dropboxCursors.clear()
            dropboxLedger.clear()
        }
    }

    private fun trimLedgerLocked(ledger: MutableMap<String, ProcessedEntry>) {
        if (ledger.size <= MAX_LEDGER_ENTRIES_PER_SOURCE) return
        val excess = ledger.size - MAX_LEDGER_ENTRIES_PER_SOURCE
        ledger.entries.sortedBy { it.value.lastEvaluatedMs }.take(excess).map { it.key }.forEach { ledger.remove(it) }
    }

    private fun loadFromDisk() {
        val raw = stateFile?.takeIf { it.isFile }?.let { f ->
            runCatching { f.readText(StandardCharsets.UTF_8) }.getOrNull()
        }
        if (!raw.isNullOrBlank()) {
            runCatching { applyJsonLocked(JSONObject(raw)) }.onFailure { err ->
                runCatching { Log.w(TAG, "Corrupt Auto-Import state; resetting: ${err.message}") }
                synchronized(stateLock) {
                    clearSourceLocked(CloudSource.GOOGLE_DRIVE)
                    clearSourceLocked(CloudSource.DROPBOX)
                    activeFormat = null
                    googleDriveAccountKey = null
                    dropboxAccountKey = null
                }
            }
        }
    }

    private fun applyJsonLocked(json: JSONObject) = synchronized(stateLock) {
        activeFormat = json.optString(KEY_ACTIVE_FORMAT).takeIf { it.isNotBlank() }
        googleDriveAccountKey = json.optString(KEY_GDRIVE_ACCOUNT).takeIf { it.isNotBlank() }
        googleDriveWatermarkMs = if (json.has(KEY_GDRIVE_WATERMARK) && !json.isNull(KEY_GDRIVE_WATERMARK)) {
            json.optLong(KEY_GDRIVE_WATERMARK).takeIf { it > 0L }
        } else null
        dropboxAccountKey = json.optString(KEY_DROPBOX_ACCOUNT).takeIf { it.isNotBlank() }
        readStringMap(json.optJSONObject(KEY_DROPBOX_CURSORS), dropboxCursors)
        readLedger(json.optJSONObject(KEY_GDRIVE_LEDGER), googleDriveLedger)
        readLedger(json.optJSONObject(KEY_DROPBOX_LEDGER), dropboxLedger)
        trimLedgerLocked(googleDriveLedger)
        trimLedgerLocked(dropboxLedger)
    }

    private fun serializeLocked(): String = JSONObject().apply {
        activeFormat?.let { put(KEY_ACTIVE_FORMAT, it) }
        googleDriveAccountKey?.let { put(KEY_GDRIVE_ACCOUNT, it) }
        googleDriveWatermarkMs?.let { put(KEY_GDRIVE_WATERMARK, it) }
        dropboxAccountKey?.let { put(KEY_DROPBOX_ACCOUNT, it) }
        put(KEY_DROPBOX_CURSORS, JSONObject(dropboxCursors as Map<*, *>))
        put(KEY_GDRIVE_LEDGER, serializeLedger(googleDriveLedger))
        put(KEY_DROPBOX_LEDGER, serializeLedger(dropboxLedger))
    }.toString()

    private fun serializeLedger(ledger: Map<String, ProcessedEntry>): JSONObject = JSONObject().apply {
        for ((id, entry) in ledger) {
            put(id, JSONObject().put(KEY_VERSION, entry.versionToken).put(KEY_EVALUATED_MS, entry.lastEvaluatedMs))
        }
    }

    private fun readStringMap(source: JSONObject?, dest: MutableMap<String, String>) {
        val keys = source?.keys() ?: return
        while (keys.hasNext()) {
            val k = keys.next()
            val v = source.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) dest[k] = v
        }
    }

    private fun readLedger(source: JSONObject?, dest: MutableMap<String, ProcessedEntry>) {
        val keys = source?.keys() ?: return
        while (keys.hasNext()) {
            val k = keys.next()
            val item = source.optJSONObject(k)
            if (k.isNotBlank() && item != null) {
                dest[k] = ProcessedEntry(item.optString(KEY_VERSION, ""), item.optLong(KEY_EVALUATED_MS, 0L))
            }
        }
    }

    private fun writeAtomically(target: File, payload: String): Boolean {
        val parent = target.parentFile
        if (parent == null || (!parent.exists() && !parent.mkdirs())) return false
        val tmpFile = File(parent, "${target.name}.tmp")
        return runCatching {
            tmpFile.writeText(payload, StandardCharsets.UTF_8)
            runCatching {
                Files.move(
                    tmpFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            }.onFailure {
                if (target.exists()) target.delete()
                if (!tmpFile.renameTo(target)) { tmpFile.copyTo(target, overwrite = true); tmpFile.delete() }
            }
            true
        }.onFailure { err ->
            runCatching { Log.w(TAG, "Failed to persist Auto-Import state: ${err.message}") }
            tmpFile.delete()
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "AutoImportSyncState"
        internal const val STATE_FILE_NAME = "auto_import_sync_state.json"
        const val MAX_LEDGER_ENTRIES_PER_SOURCE = 5_000
        const val GOOGLE_DRIVE_WATERMARK_OVERLAP_MS = 10 * 60 * 1000L
        private const val KEY_ACTIVE_FORMAT = "activeFormat"
        private const val KEY_GDRIVE_ACCOUNT = "googleDriveAccountKey"
        private const val KEY_GDRIVE_WATERMARK = "googleDriveWatermarkMs"
        private const val KEY_DROPBOX_ACCOUNT = "dropboxAccountKey"
        private const val KEY_DROPBOX_CURSORS = "dropboxCursors"
        private const val KEY_GDRIVE_LEDGER = "googleDriveLedger"
        private const val KEY_DROPBOX_LEDGER = "dropboxLedger"
        private const val KEY_VERSION = "v"
        private const val KEY_EVALUATED_MS = "t"

        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val instanceLock = Any()
        @Volatile private var cachedFilePath: String? = null
        @Volatile private var cachedStore: AutoImportSyncStateStore? = null
        @Volatile private var inMemoryStore: AutoImportSyncStateStore? = null

        internal fun resolveStateFile(context: Context): File? {
            val dir = runCatching { context.noBackupFilesDir }.getOrNull()?.takeIf { it.path.isNotBlank() }
                ?: runCatching { context.filesDir }.getOrNull()?.takeIf { it.path.isNotBlank() }
            return dir?.let { File(it, STATE_FILE_NAME) }
        }

        fun forContext(context: Context): AutoImportSyncStateStore {
            val file = resolveStateFile(context.applicationContext ?: context)
            return synchronized(instanceLock) {
                if (file == null) {
                    inMemoryStore ?: AutoImportSyncStateStore(null).also { inMemoryStore = it }
                } else {
                    val path = file.absolutePath
                    cachedStore?.takeIf { cachedFilePath == path }
                        ?: AutoImportSyncStateStore(file).also { cachedFilePath = path; cachedStore = it }
                }
            }
        }

        @VisibleForTesting
        fun resetSingletonForTesting() = synchronized(instanceLock) {
            cachedFilePath = null; cachedStore = null; inMemoryStore = null
        }

        private fun isOnMainThread(): Boolean = runCatching {
            val main = Looper.getMainLooper()
            main != null && Looper.myLooper() === main
        }.getOrDefault(false)
    }
}
