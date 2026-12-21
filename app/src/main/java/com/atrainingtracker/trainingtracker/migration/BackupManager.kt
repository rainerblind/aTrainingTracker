/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import com.atrainingtracker.trainingtracker.ui.onboarding.permission.DeviceLocalPermissionPrefs
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.withLock

/**
 * Handles the creation of a complete application state bundle (.attbackup).
 * Enforces atomic snapshots, storage space pre-verification, and coroutine-safe
 * concurrent write exclusion (REQ-DAT-031, REQ-MIG-065).
 */
object BackupManager {
    private const val TAG = "BackupManager"
    const val BACKUP_FILENAME = "aTrainingTracker_backup.attbackup"
    private const val TEMP_DB_SNAPSHOT_DIR = "temp_db_snapshot"
    private const val TEMP_PREFS_SNAPSHOT_DIR = "temp_shared_prefs_snapshot"
    private const val TEMP_DATASTORE_SNAPSHOT_DIR = "temp_datastore_snapshot"

    private val backupMutex = Mutex()
    private val activeLock = AtomicReference<BackupLock?>(null)
    private val activeCallerLock = ThreadLocal<BackupLock?>()

    class BackupLock internal constructor(
        private val mutex: Mutex,
        private val owner: Any,
        private val fileLock: java.nio.channels.FileLock?,
        private val raf: java.io.RandomAccessFile?,
        private val onRelease: (BackupLock) -> Unit
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        internal val isActive: Boolean
            get() = !closed.get()

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                releaseFileLockQuietly(fileLock, raf)
                onRelease(this)
            } finally {
                mutex.unlock(owner)
            }
        }
    }

    private fun releaseFileLockQuietly(
        fileLock: java.nio.channels.FileLock?,
        raf: java.io.RandomAccessFile?
    ) {
        try {
            fileLock?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release backup file lock", e)
        }
        try {
            raf?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to close backup lock RandomAccessFile", e)
        }
    }

    fun getBackupDir(context: Context): File {
        val dir = File(context.filesDir, "backups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun acquireLock(context: Context): BackupLock? {
        val owner = Any()
        if (!backupMutex.tryLock(owner)) return null
        var raf: java.io.RandomAccessFile? = null
        var fileLock: java.nio.channels.FileLock? = null
        var acquired = false
        try {
            val lockFile = File(getBackupDir(context), "backup.lock")
            raf = java.io.RandomAccessFile(lockFile, "rw")
            fileLock = raf.channel.tryLock() ?: return null
            val lock = BackupLock(backupMutex, owner, fileLock, raf) { released ->
                activeLock.compareAndSet(released, null)
            }
            activeLock.set(lock)
            acquired = true
            return lock
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire backup file lock", e)
            return null
        } finally {
            if (!acquired) {
                releaseFileLockQuietly(fileLock, raf)
                backupMutex.unlock(owner)
            }
        }
    }

    /**
     * Scopes [lock] ownership strictly around synchronous [createBackup] invocations so the
     * active lock holder can create a local backup without self-deadlocking while clearing
     * thread-local state unconditionally before any coroutine suspension (`REQ-MIG-065.1`).
     */
    internal fun <T> withHeldLock(lock: BackupLock, block: () -> T): T {
        val previous = activeCallerLock.get()
        activeCallerLock.set(lock)
        return try {
            block()
        } finally {
            if (previous == null) activeCallerLock.remove() else activeCallerLock.set(previous)
        }
    }

    interface ProgressListener {
        fun onProgress(message: String)
    }

    private fun isBackupEligibleDatabaseFile(fileName: String): Boolean =
        DatabaseSchemaRegistry.isBackupEligibleDatabase(fileName) ||
            DatabaseSchemaRegistry.isBackupEligibleDatabaseWal(fileName)

    /**
     * Calculates the total size of all registered app-owned database and companion WAL files in bytes
     * (`REQ-DAT-031.1`, `REQ-MIG-069.1`).
     */
    fun calculateTotalDatabaseSize(context: Context): Long {
        val databasesDir = File(context.applicationInfo.dataDir, "databases")
        if (!databasesDir.exists()) return 0L
        val files = databasesDir.listFiles() ?: return 0L
        return files.filter { it.isFile && isBackupEligibleDatabaseFile(it.name) }
            .sumOf { it.length() }
    }

    fun createBackup(context: Context, listener: ProgressListener? = null): File? {
        Log.i(TAG, "Starting state bundling process...")

        val callerLock = activeCallerLock.get()
        val lockHeld = callerLock != null && callerLock.isActive && activeLock.get() === callerLock
        val lock = if (!lockHeld) acquireLock(context) else null
        if (!lockHeld && lock == null) {
            Log.w(TAG, "Backup already in progress; lock could not be acquired.")
            return null
        }

        try {
            val backupDir = getBackupDir(context)
            val tempBackupFile = File(backupDir, "$BACKUP_FILENAME.tmp")
            val canonicalBackupFile = File(backupDir, BACKUP_FILENAME)
            val tempSnapshotDir = File(backupDir, TEMP_DB_SNAPSHOT_DIR)
            val tempPrefsSnapshotDir = File(backupDir, TEMP_PREFS_SNAPSHOT_DIR)
            val tempDatastoreSnapshotDir = File(backupDir, TEMP_DATASTORE_SNAPSHOT_DIR)

            val stagingDirs = listOf(tempSnapshotDir, tempPrefsSnapshotDir, tempDatastoreSnapshotDir)

            try {
                // 1. Stale staging file & directory cleanup
                cleanupStagingArtifacts(tempBackupFile, stagingDirs)

                // 2. Storage Space Pre-Verification (REQ-DAT-031.1)
                val totalDbSize = calculateTotalDatabaseSize(context)
                val usableSpace = context.filesDir.usableSpace
                val requiredSpace = (totalDbSize * 1.5).toLong()
                if (usableSpace < requiredSpace) {
                    val msg = "Insufficient storage space: required at least $requiredSpace bytes, available $usableSpace bytes"
                    Log.w(TAG, msg)
                    listener?.onProgress("Storage full: cannot create backup")
                    return null
                }

                tempSnapshotDir.mkdirs()

                // 3. Snapshot databases into isolated staging directory (REQ-DAT-031.2 / REQ-DAT-031.3)
                listener?.onProgress("Snapshotting databases...")
                snapshotDatabases(context, tempSnapshotDir, listener)

                // 4. Staging Snapshot Integrity Verification (REQ-DAT-031.5 / REQ-MIG-065.3)
                listener?.onProgress("Verifying database integrity...")
                if (!verifySnapshotIntegrity(tempSnapshotDir)) {
                    Log.e(TAG, "Snapshot integrity verification failed. Aborting backup.")
                    return null
                }

                // 5. Stage non-database source directories into isolated snapshots (REQ-MIG-065.3)
                // ATT-4023 / REQ-DAT-032.3: Ensure legacy credential keys are stripped from default prefs
                com.atrainingtracker.trainingtracker.security.AuthCredentialsStore.migrateLegacyCredentials(context)

                val dataDir = context.applicationInfo.dataDir
                val sharedPrefsDir = File(dataDir, "shared_prefs")
                val datastoreDir = File(context.filesDir, "datastore")
                stageDirectoryForBackup(sharedPrefsDir, tempPrefsSnapshotDir)
                stageDirectoryForBackup(datastoreDir, tempDatastoreSnapshotDir)

                // 6. Zip isolated staging directories into co-located temporary staging file
                listener?.onProgress("Bundling files...")
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tempBackupFile))).use { zos ->
                    if (tempSnapshotDir.exists()) zipFolder(tempSnapshotDir, "databases", zos, includeWal = true)
                    if (tempPrefsSnapshotDir.exists()) zipFolder(tempPrefsSnapshotDir, "shared_prefs", zos)
                    if (tempDatastoreSnapshotDir.exists()) zipFolder(tempDatastoreSnapshotDir, "datastore", zos)
                }

                // 7. Co-located atomic move to canonical destination file
                moveBackupAtomically(tempBackupFile, canonicalBackupFile)

                Log.i(TAG, "Backup created successfully: ${canonicalBackupFile.absolutePath}")
                return canonicalBackupFile
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create backup", e)
                return null
            } finally {
                // Guarantee cleanup of temporary staging files and directories on any exit or crash
                cleanupStagingArtifacts(tempBackupFile, stagingDirs)
            }
        } finally {
            lock?.close()
        }
    }

    private fun cleanupStagingArtifacts(tempBackupFile: File, stagingDirs: List<File>) {
        if (tempBackupFile.exists()) tempBackupFile.delete()
        stagingDirs.forEach { if (it.exists()) it.deleteRecursively() }
    }

    private fun moveBackupAtomically(source: File, destination: File) {
        val src = source.toPath()
        val dst = destination.toPath()
        try {
            Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            Log.w(TAG, "ATOMIC_MOVE failed, falling back to REPLACE_EXISTING move", e)
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun snapshotDatabases(context: Context, stagingDir: File, listener: ProgressListener?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            snapshotDatabasesViaVacuum(context, stagingDir)
        } else {
            snapshotDatabasesViaFallback(context, stagingDir)
        }
    }

    /**
     * API 30+ Primary Path: Snapshot databases via SQLite VACUUM INTO (REQ-DAT-031.2).
     * Creates an atomic, defragmented, non-WAL snapshot without blocking concurrent writers.
     */
    fun snapshotDatabasesViaVacuum(context: Context, stagingDir: File) {
        val activeDatabases = DatabaseConnectionManager.getActiveDatabases(context)
        val snapshottedFiles = mutableSetOf<String>()

        for (db in activeDatabases) {
            if (!db.isOpen) continue
            val dbPath = db.path ?: continue
            val dbFile = File(dbPath)
            val dbName = dbFile.name
            if (!DatabaseSchemaRegistry.isBackupEligibleDatabase(dbName)) {
                Log.d(TAG, "Skipping non-app database during VACUUM snapshot: $dbName")
                continue
            }
            val targetFile = File(stagingDir, dbName)
            if (targetFile.exists()) targetFile.delete()

            try {
                // SQLite VACUUM INTO creates an atomic, crash-consistent standalone database file
                val escapedPath = targetFile.absolutePath.replace("'", "''")
                db.execSQL("VACUUM INTO '$escapedPath';")
                snapshottedFiles.add(dbName)
                Log.d(TAG, "Successfully snapshotted $dbName via VACUUM INTO")
            } catch (e: Exception) {
                Log.w(TAG, "VACUUM INTO failed for $dbName, falling back to write-locked copy", e)
                if (targetFile.exists()) targetFile.delete()
                copyActiveDatabaseFallback(db, dbFile, stagingDir, snapshottedFiles)
            }
        }

        // Copy any remaining unmanaged .db files (and non-empty companion -wal) from databases directory
        copyUnmanagedDatabases(context, stagingDir, snapshottedFiles)
    }

    private fun copyActiveDatabaseFallback(
        db: SQLiteDatabase,
        dbFile: File,
        stagingDir: File,
        snapshottedFiles: MutableSet<String>
    ) {
        DatabaseConnectionManager.databaseLock.writeLock().withLock {
            val checkpointed = DatabaseConnectionManager.checkpointWithRetry(db, mode = "FULL")
            if (dbFile.exists()) {
                val walFile = File(dbFile.parentFile, "${dbFile.name}-wal")
                val includeWal = !checkpointed || (walFile.isFile && walFile.length() > 0L)
                copyDbWithCompanionWal(dbFile, stagingDir, copyWal = includeWal)
                snapshottedFiles.add(dbFile.name)
            }
        }
    }

    private fun copyUnmanagedDatabases(context: Context, stagingDir: File, snapshottedFiles: MutableSet<String>) {
        val databasesDir = File(context.applicationInfo.dataDir, "databases")
        if (!databasesDir.exists()) return
        DatabaseConnectionManager.databaseLock.writeLock().withLock {
            val files = databasesDir.listFiles() ?: emptyArray()
            for (file in files) {
                if (file.isFile &&
                    DatabaseSchemaRegistry.isBackupEligibleDatabase(file.name) &&
                    snapshottedFiles.add(file.name)
                ) {
                    copyDbWithCompanionWal(file, stagingDir, copyWal = true)
                }
            }
        }
    }

    private fun copyDbWithCompanionWal(dbFile: File, stagingDir: File, copyWal: Boolean) {
        dbFile.copyTo(File(stagingDir, dbFile.name), overwrite = true)
        if (!copyWal) return
        val walFile = File(dbFile.parentFile, "${dbFile.name}-wal")
        if (walFile.isFile && walFile.length() > 0L) {
            walFile.copyTo(File(stagingDir, walFile.name), overwrite = true)
        }
    }

    /**
     * API 26-29 Fallback Path: Writer-synchronized checkpoint and copy (REQ-DAT-031.3).
     */
    fun snapshotDatabasesViaFallback(context: Context, stagingDir: File) {
        val lock = DatabaseConnectionManager.databaseLock.writeLock()
        lock.lock()
        try {
            val activeDatabases = DatabaseConnectionManager.getActiveDatabases(context)
            for (db in activeDatabases) {
                val dbName = db.path?.let { File(it).name } ?: continue
                if (db.isOpen && DatabaseSchemaRegistry.isBackupEligibleDatabase(dbName)) {
                    DatabaseConnectionManager.checkpointWithRetry(db, mode = "FULL")
                }
            }

            val databasesDir = File(context.applicationInfo.dataDir, "databases")
            if (databasesDir.exists()) {
                val files = databasesDir.listFiles() ?: emptyArray()
                for (file in files) {
                    val shouldCopy = file.isFile && (
                        DatabaseSchemaRegistry.isBackupEligibleDatabase(file.name) ||
                            (DatabaseSchemaRegistry.isBackupEligibleDatabaseWal(file.name) && file.length() > 0L)
                        )
                    if (shouldCopy) {
                        val targetFile = File(stagingDir, file.name)
                        file.copyTo(targetFile, overwrite = true)
                    }
                }
            }
        } finally {
            lock.unlock()
        }
    }

    /**
     * Verifies that all snapshotted database files pass PRAGMA integrity_check (REQ-DAT-031.5,
     * REQ-MIG-065.3). When a staged `.db` carries a non-empty companion `-wal`, folds the WAL
     * via `PRAGMA wal_checkpoint(TRUNCATE)` on the throwaway staged copy and cleans transient
     * `-shm` / 0-byte `-wal` artifacts strictly after closing the database handle.
     */
    fun verifySnapshotIntegrity(stagingDir: File): Boolean {
        val dbFiles = stagingDir.listFiles()?.filter { it.isFile && it.name.endsWith(".db") } ?: return true
        return dbFiles.all { verifySingleSnapshotDb(it, stagingDir) }
    }

    private fun verifySingleSnapshotDb(dbFile: File, stagingDir: File): Boolean {
        val walFile = File(stagingDir, "${dbFile.name}-wal")
        val shmFile = File(stagingDir, "${dbFile.name}-shm")
        val hasNonEmptyWal = walFile.isFile && walFile.length() > 0L
        val openFlags = if (hasNonEmptyWal) SQLiteDatabase.OPEN_READWRITE else SQLiteDatabase.OPEN_READONLY

        return try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, openFlags).use { db ->
                (!hasNonEmptyWal || checkpointStagedSnapshotWal(db, dbFile.name)) &&
                    checkPragmaIntegrity(db, dbFile.name)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during integrity check for snapshot ${dbFile.name}", e)
            false
        } finally {
            // Delete transient -shm and 0-byte -wal strictly after SQLiteDatabase is closed
            if (shmFile.exists()) shmFile.delete()
            if (walFile.exists() && walFile.length() == 0L) walFile.delete()
        }
    }

    private fun checkpointStagedSnapshotWal(db: SQLiteDatabase, dbName: String): Boolean {
        return db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { cursor ->
            val ok = cursor.moveToFirst() && cursor.getInt(0) == 0
            if (!ok) Log.e(TAG, "Staged WAL checkpoint failed or returned BUSY for snapshot $dbName")
            ok
        }
    }

    private fun checkPragmaIntegrity(db: SQLiteDatabase, dbName: String): Boolean {
        return db.rawQuery("PRAGMA integrity_check;", null).use { cursor ->
            if (!cursor.moveToFirst()) {
                Log.e(TAG, "Integrity check returned empty cursor for snapshot $dbName")
                return false
            }
            val result = cursor.getString(0)
            val hasExtraRows = cursor.moveToNext()
            val isOk = result != null && result.equals("ok", ignoreCase = true) && !hasExtraRows
            if (!isOk) Log.e(TAG, "Integrity check failed for $dbName: $result (extraRows=$hasExtraRows)")
            isOk
        }
    }

    private val excludedSuffixes = listOf("-journal", "-shm", ".bak", ".tmp", ".lock")

    private fun isExcludedFromBackup(fileName: String, includeWal: Boolean): Boolean =
        fileName.startsWith("auth_credentials_prefs") ||
            fileName.startsWith(DeviceLocalPermissionPrefs.PREFS_NAME) ||
            (!includeWal && fileName.endsWith("-wal")) ||
            excludedSuffixes.any { fileName.endsWith(it) }

    private fun stageDirectoryForBackup(sourceDir: File, targetDir: File) {
        if (!sourceDir.isDirectory) return
        val files = sourceDir.listFiles() ?: return
        targetDir.mkdirs()
        for (file in files) {
            if (file.isDirectory) {
                stageDirectoryForBackup(file, File(targetDir, file.name))
            } else if (file.isFile && !isExcludedFromBackup(file.name, includeWal = false)) {
                copyStagedFileBestEffort(file, File(targetDir, file.name))
            }
        }
    }

    private fun copyStagedFileBestEffort(source: File, destination: File) {
        try {
            source.copyTo(destination, overwrite = true)
        } catch (e: FileNotFoundException) {
            Log.w(TAG, "Skipping vanished transient file during staging: ${source.name}", e)
        } catch (e: NoSuchFileException) {
            Log.w(TAG, "Skipping vanished transient file during staging: ${source.name}", e)
        }
    }

    private fun zipFolder(folder: File, internalPath: String, zos: ZipOutputStream, includeWal: Boolean = false) {
        val files = folder.listFiles() ?: return
        val buffer = ByteArray(8192)
        for (file in files) {
            if (file.isDirectory) {
                zipFolder(file, "$internalPath/${file.name}", zos, includeWal)
                continue
            }
            if (isExcludedFromBackup(file.name, includeWal)) continue
            zos.putNextEntry(ZipEntry("$internalPath/${file.name}"))
            FileInputStream(file).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    var bytesRead: Int
                    while (bis.read(buffer).also { bytesRead = it } != -1) zos.write(buffer, 0, bytesRead)
                }
            }
            zos.closeEntry()
        }
    }
}
