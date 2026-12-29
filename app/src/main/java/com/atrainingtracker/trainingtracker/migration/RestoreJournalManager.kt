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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Manages transactional journaling and disaster-recovery for full restore operations
 * (REQ-MIG-041.4, REQ-MIG-041.5, REQ-MIG-066.5).
 * Persists journal phases atomically via co-located temp file + FileDescriptor.sync() + atomic move
 * and guarantees that interrupted restores roll back safely without losing the rollback snapshot on retry.
 */
object RestoreJournalManager {

    private const val TAG = "RestoreJournalManager"
    private const val JOURNAL_FILENAME = "restore_journal.state"
    private const val JOURNAL_TEMP_PREFIX = ".restore_journal_"
    private const val JOURNAL_TEMP_SUFFIX = ".tmp"

    enum class RestorePhase {
        IDLE,
        STAGED,     // Rollback snapshot is created and verified
        SWAPPING,   // Files are being moved into active directories
        COMMITTED   // Files are in place; ready to delete rollback snapshot
    }

    private fun resolveDataDir(context: Context): File =
        context.applicationInfo?.dataDir?.let { File(it) } ?: context.filesDir.parentFile ?: context.filesDir

    internal fun getPrimaryJournalFile(context: Context): File =
        File(resolveDataDir(context), JOURNAL_FILENAME)

    internal fun getLegacyCacheJournalFile(context: Context): File =
        File(context.cacheDir, JOURNAL_FILENAME)

    private fun getActiveJournalFile(context: Context): File {
        val primaryFile = getPrimaryJournalFile(context)
        if (primaryFile.exists()) return primaryFile
        val legacyCacheFile = getLegacyCacheJournalFile(context)
        return if (legacyCacheFile.exists()) legacyCacheFile else primaryFile
    }

    private fun ensureJournalParentDir(primaryFile: File): File {
        val parentDir = primaryFile.parentFile
        val isReady = parentDir != null && (parentDir.exists() || parentDir.mkdirs()) && parentDir.isDirectory
        if (!isReady) throw IOException("Restore journal parent directory unavailable: ${parentDir?.absolutePath}")
        return parentDir
    }

    @Synchronized
    @Throws(IOException::class)
    fun recordPhaseOrThrow(context: Context, phase: RestorePhase) {
        if (phase == RestorePhase.IDLE) { clearJournal(context); return }
        val primaryFile = getPrimaryJournalFile(context)
        val parentDir = ensureJournalParentDir(primaryFile)
        val tempFile = File.createTempFile(JOURNAL_TEMP_PREFIX, JOURNAL_TEMP_SUFFIX, parentDir)
        try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(phase.name.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            try {
                Files.move(
                    tempFile.toPath(), primaryFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile.toPath(), primaryFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
        val legacyCacheFile = getLegacyCacheJournalFile(context)
        val isDistinctLegacy = legacyCacheFile.exists() && legacyCacheFile.absolutePath != primaryFile.absolutePath
        if (isDistinctLegacy && !legacyCacheFile.delete()) {
            Log.w(TAG, "Failed to delete stale legacy cache journal: ${legacyCacheFile.absolutePath}")
        }
    }

    @Synchronized
    fun recordPhase(context: Context, phase: RestorePhase) {
        try {
            recordPhaseOrThrow(context, phase)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write restore journal phase: $phase", e)
        }
    }

    @Synchronized
    fun getActivePhase(context: Context): RestorePhase {
        val file = getActiveJournalFile(context)
        if (!file.exists()) return RestorePhase.IDLE
        return try {
            val text = file.readText().trim()
            RestorePhase.valueOf(text)
        } catch (_: Exception) {
            RestorePhase.IDLE
        }
    }

    @Synchronized
    fun clearJournal(context: Context) {
        val primaryFile = getPrimaryJournalFile(context)
        val legacyCacheFile = getLegacyCacheJournalFile(context)
        if (primaryFile.exists() && !primaryFile.delete()) {
            Log.w(TAG, "Failed to delete primary restore journal: ${primaryFile.absolutePath}")
        }
        if (legacyCacheFile.exists() && !legacyCacheFile.delete()) {
            Log.w(TAG, "Failed to delete legacy cache restore journal: ${legacyCacheFile.absolutePath}")
        }
        purgeStrayTempFiles(resolveDataDir(context))
        purgeStrayTempFiles(context.cacheDir)
    }

    private fun purgeStrayTempFiles(dir: File?) {
        if (dir == null || !dir.isDirectory) return
        val tempFiles = dir.listFiles { file ->
            file.isFile && (
                (file.name.startsWith(JOURNAL_TEMP_PREFIX) && file.name.endsWith(JOURNAL_TEMP_SUFFIX)) ||
                    file.name == "$JOURNAL_FILENAME$JOURNAL_TEMP_SUFFIX"
                )
        } ?: return
        tempFiles.forEach { file ->
            if (!file.delete()) {
                Log.w(TAG, "Failed to delete stray restore journal temp file: ${file.absolutePath}")
            }
        }
    }

    /**
     * Startup recovery hook called from TrainingApplication.onCreate() to repair any
     * interrupted restore operations following app crashes, reboots, or process termination.
     */
    @JvmStatic
    fun recoverInterruptedRestoreIfNecessary(context: Context) {
        val phase = getActivePhase(context)
        if (phase == RestorePhase.STAGED || phase == RestorePhase.SWAPPING) {
            Log.w(TAG, "Detected interrupted restore in phase $phase; executing emergency rollback to prior state.")
            val outcome = MigrationEngine.executeEmergencyRollbackInternal(context)
            if (outcome == MigrationEngine.RollbackOutcome.FAILED) {
                Log.e(
                    TAG,
                    "Emergency rollback failed during startup recovery; preserving journal and rollback snapshot."
                )
                SecureZipExtractor.purgeStaleStagingDirs(context, preserveRollback = true)
                return
            }
        }
        clearJournal(context)
        SecureZipExtractor.purgeStaleStagingDirs(context, preserveRollback = false)
    }
}
