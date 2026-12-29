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
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.security.hasActiveGoogleSignInAccount
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import kotlin.concurrent.withLock

/**
 * Handles transactional restoration of application state from an .attbackup archive (REQ-MIG-041, REQ-MIG-066).
 * Enforces pre-restore archive validation, SQLite integrity checking, fail-closed schema version bounds,
 * outer/inner lock coordination, pre-lock disk-only staging sanitization, usable space guards,
 * connection teardown, verified atomic rollback snapshots, atomic directory swap, and durable journaling.
 */
object MigrationEngine {
    private const val TAG = "MigrationEngine"
    private const val ROLLBACK_SPACE_HEADROOM_MULTIPLIER = 1.5
    private const val ASCII_CONTROL_MAX = 0x1F
    private const val ASCII_DEL = 0x7F
    private const val DEFAULT_PREFS_SUFFIX = "_preferences.xml"
    private const val PREFS_BACKUP_SUFFIX = ".bak"
    private val CANONICAL_VARIANT_PACKAGES = listOf(
        "com.atrainingtracker", "com.atrainingtracker.debug",
        "com.atrainingtracker.opensource", "com.atrainingtracker.opensource.debug"
    )

    interface ProgressListener {
        fun onProgress(message: String)
    }

    sealed class ValidationResult {
        object Valid : ValidationResult()
        data class Invalid(val reason: String, @StringRes val messageResId: Int = R.string.restore_failed) : ValidationResult()
    }

    internal enum class RollbackOutcome {
        SUCCESS,
        NO_VALID_SNAPSHOT,
        FAILED
    }

    @VisibleForTesting
    var appRestarter: (Context) -> Unit = { context ->
        val intent = context.packageManager?.getLaunchIntentForPackage(context.packageName)
        val componentName = intent?.component
        if (componentName != null) {
            val mainIntent = Intent.makeRestartActivityTask(componentName)
            context.startActivity(mainIntent)
        }
        Runtime.getRuntime().exit(0)
    }

    @VisibleForTesting
    internal var usableSpaceProvider: (File) -> Long = { it.usableSpace }

    @VisibleForTesting
    internal var directoryCopier: (File, File) -> Boolean = { source, destination ->
        source.copyRecursively(destination, overwrite = true)
    }

    private fun resolveDataDir(context: Context): File =
        context.applicationInfo?.dataDir?.let { File(it) } ?: context.filesDir.parentFile ?: context.filesDir

    private fun copyDirectoryVerified(source: File, destination: File) {
        if (!directoryCopier(source, destination)) {
            throw IOException("Failed to copy directory from ${source.absolutePath} to ${destination.absolutePath}")
        }
    }

    private fun directorySizeBytes(dir: File): Long = when {
        !dir.exists() -> 0L
        dir.isFile -> dir.length()
        else -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun moveDirectoryWithFallback(source: File, destination: File) {
        if (source.exists() && !source.renameTo(destination)) {
            copyDirectoryVerified(source, destination)
            if (!source.deleteRecursively()) {
                throw IOException("Failed to clear source directory after fallback move: ${source.absolutePath}")
            }
        }
    }

    private fun installStagedDirectory(staged: File, destination: File) {
        if (!staged.renameTo(destination)) {
            copyDirectoryVerified(staged, destination)
        }
    }

    private fun restoreFromTrash(trashDir: File, liveDir: File) {
        if (!trashDir.exists()) return
        try {
            liveDir.deleteRecursively()
            if (!trashDir.renameTo(liveDir)) {
                copyDirectoryVerified(trashDir, liveDir)
                trashDir.deleteRecursively()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed immediate trash recovery for ${liveDir.absolutePath}; deferring to rollback snapshot", e)
        }
    }

    /**
     * Inspects and validates an unpacked archive before any production data is touched (REQ-MIG-041.1, REQ-MIG-041.2, REQ-MIG-066.6).
     *
     * @param tempDir The staging directory containing extracted archive contents.
     * @return [ValidationResult.Valid] if integrity and schemas are verified, or [ValidationResult.Invalid] with reason and string resource.
     * @throws SecurityException if an illegal path traversal or unauthorized entry is inspected.
     */
    fun validateBackupArchive(tempDir: File): ValidationResult {
        val dbDir = File(tempDir, "databases")
        if (!dbDir.exists() || !dbDir.isDirectory) {
            return ValidationResult.Invalid("Archive missing databases directory", R.string.backup_restore_error_missing_databases)
        }

        val dbFiles = dbDir.listFiles { f -> f.isFile && f.extension == "db" } ?: emptyArray()
        if (dbFiles.isEmpty()) {
            return ValidationResult.Invalid("No SQLite databases found in backup archive", R.string.backup_restore_error_missing_databases)
        }

        if (!File(dbDir, "WorkoutSummaries.db").exists()) {
            return ValidationResult.Invalid("Core WorkoutSummaries.db missing from backup archive", R.string.backup_restore_error_missing_databases)
        }

        for (dbFile in dbFiles) {
            if (DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase(dbFile.name)) {
                Log.i(TAG, "Ignoring known third-party SDK database during pre-validation: ${dbFile.name}")
                continue
            }
            val invalid = validateSingleDatabaseFile(dbFile)
            if (invalid != null) return invalid
        }

        return ValidationResult.Valid
    }

    private fun validateSingleDatabaseFile(dbFile: File): ValidationResult.Invalid? {
        var db: SQLiteDatabase? = null
        return try {
            db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            validateDatabaseIntegrity(db, dbFile.name) ?: validateDatabaseSchemaVersion(db, dbFile.name)
        } catch (e: Exception) {
            ValidationResult.Invalid(
                "Failed to validate database ${dbFile.name}: ${e.message}",
                R.string.backup_restore_error_integrity_failed
            )
        } finally {
            try {
                db?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing database ${dbFile.name} during pre-validation", e)
            }
        }
    }

    private fun validateDatabaseIntegrity(db: SQLiteDatabase, dbName: String): ValidationResult.Invalid? =
        db.rawQuery("PRAGMA integrity_check;", null).use { cursor ->
            when {
                !cursor.moveToFirst() -> ValidationResult.Invalid(
                    "Integrity check returned empty for $dbName",
                    R.string.backup_restore_error_integrity_failed
                )
                !cursor.getString(0).equals("ok", ignoreCase = true) || cursor.moveToNext() -> ValidationResult.Invalid(
                    "Integrity check failed for $dbName: ${cursor.getString(0)}",
                    R.string.backup_restore_error_integrity_failed
                )
                else -> null
            }
        }

    private fun validateDatabaseSchemaVersion(db: SQLiteDatabase, dbName: String): ValidationResult.Invalid? {
        val version = db.version
        if (DatabaseSchemaRegistry.isVersionSupported(dbName, version)) return null
        val maxAllowed = DatabaseSchemaRegistry.getMaxSupportedVersion(dbName)
        val reason = if (maxAllowed == null) {
            "Unsupported or unknown database $dbName (version $version) rejected by schema registry"
        } else {
            "Database $dbName schema version $version exceeds supported maximum $maxAllowed"
        }
        return ValidationResult.Invalid(reason, R.string.backup_restore_error_schema_downgrade)
    }

    /**
     * Purges known third-party SDK databases and their SQLite sidecars (`-wal`, `-shm`, `-journal`)
     * from the staged `databases/` directory prior to atomic directory swap (`REQ-MIG-069.2`).
     * Throws [IOException] if any matched artifact cannot be deleted so restore aborts before live
     * storage is mutated.
     */
    private fun purgeIgnoredThirdPartySdkDatabaseArtifacts(databasesDir: File): Int {
        val files = databasesDir.listFiles() ?: return 0
        var removedCount = 0
        for (file in files) {
            if (file.isFile && DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact(file.name)) {
                if (!file.delete()) {
                    throw IOException("Failed to purge third-party SDK database artifact: ${file.name}")
                }
                removedCount++
            }
        }
        if (removedCount > 0) {
            Log.i(TAG, "Purged $removedCount legacy third-party SDK database artifact(s) from restore staging")
        }
        return removedCount
    }

    private fun isSafeTargetPackageName(pkg: String): Boolean =
        pkg.isNotEmpty() && !pkg.contains('/') && !pkg.contains('\\') && !pkg.contains("..") &&
            pkg.none { it.code <= ASCII_CONTROL_MAX || it.code == ASCII_DEL }

    private fun isNonEmptyRegularFile(file: File): Boolean = file.toPath().let { path ->
        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path) && file.length() > 0L
    }

    private fun moveFileAtomicallyWithFallback(source: File, destination: File) {
        val (srcPath, dstPath) = source.toPath() to destination.toPath()
        if (Files.isSymbolicLink(srcPath) || Files.isSymbolicLink(dstPath)) {
            throw IOException("Refusing to remap symbolic link preference file: ${source.name}")
        }
        try { Files.move(srcPath, dstPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: AtomicMoveNotSupportedException) { Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun deleteStaleCanonicalPrefFile(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (!file.delete() && Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Failed to delete stale other-variant preference file: ${file.name}")
        }
    }

    /** Remaps cross-variant default prefs to `${targetPackageName}_preferences.xml` (`REQ-DAT-056`). */
    @VisibleForTesting
    internal fun remapCrossVariantDefaultPreferences(stagingPrefsDir: File, targetPackageName: String?) {
        val safePackage = targetPackageName?.trim().orEmpty()
        val stagingPath = stagingPrefsDir.toPath().toAbsolutePath().normalize()
        val dirValid = stagingPrefsDir.isDirectory &&
            !Files.isSymbolicLink(stagingPath) &&
            isSafeTargetPackageName(safePackage)
        if (!dirValid) return
        val targetXml = File(stagingPrefsDir, "$safePackage$DEFAULT_PREFS_SUFFIX")
        val targetBak = File(stagingPrefsDir, "$safePackage$DEFAULT_PREFS_SUFFIX$PREFS_BACKUP_SUFFIX")
        if (targetXml.toPath().toAbsolutePath().normalize().parent != stagingPath) return
        val otherPackages = CANONICAL_VARIANT_PACKAGES.filter { it != safePackage }
        if (!isNonEmptyRegularFile(targetXml) && !isNonEmptyRegularFile(targetBak)) {
            val source = otherPackages.firstNotNullOfOrNull { pkg ->
                File(stagingPrefsDir, "$pkg$DEFAULT_PREFS_SUFFIX").takeIf(::isNonEmptyRegularFile)
            } ?: otherPackages.firstNotNullOfOrNull { pkg ->
                File(stagingPrefsDir, "$pkg$DEFAULT_PREFS_SUFFIX$PREFS_BACKUP_SUFFIX").takeIf(::isNonEmptyRegularFile)
            }
            if (source != null) {
                moveFileAtomicallyWithFallback(source, targetXml)
                Log.i(TAG, "Remapped cross-variant default preferences ${source.name} -> ${targetXml.name}")
            }
        }
        otherPackages.forEach { pkg ->
            deleteStaleCanonicalPrefFile(File(stagingPrefsDir, "$pkg$DEFAULT_PREFS_SUFFIX"))
            deleteStaleCanonicalPrefFile(File(stagingPrefsDir, "$pkg$DEFAULT_PREFS_SUFFIX$PREFS_BACKUP_SUFFIX"))
        }
    }

    /**
     * Checkpoints WAL and closes active SQLite connections prior to file substitution (REQ-MIG-041.3).
     *
     * @param context Application context used to query active database singletons.
     */
    fun closeOpenDatabaseConnections(context: Context) {
        DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)
    }

    /**
     * Executes emergency rollback of local data using the snapshot in backup_rollback (REQ-MIG-041.4, REQ-MIG-066.4).
     * Verifies that the rollback directory contains non-empty snapshots before performing any destructive wipe.
     *
     * @param context Application context.
     */
    @JvmStatic
    fun executeEmergencyRollback(context: Context) {
        executeEmergencyRollbackInternal(context)
    }

    private fun clearDirectoryVerified(dir: File, label: String) {
        if (dir.exists() && !dir.deleteRecursively()) {
            throw IOException("Failed to clear live $label directory prior to rollback")
        }
    }

    private fun restoreRollbackDirectories(rollbackDir: File, dataDir: File, filesDir: File) {
        val databasesDir = File(dataDir, "databases")
        val sharedPrefsDir = File(dataDir, "shared_prefs")
        val datastoreDir = File(filesDir, "datastore")
        clearDirectoryVerified(databasesDir, "databases")
        clearDirectoryVerified(sharedPrefsDir, "shared_prefs")
        clearDirectoryVerified(datastoreDir, "datastore")

        copyDirectoryVerified(File(rollbackDir, "databases"), databasesDir)
        val rollbackPrefs = File(rollbackDir, "shared_prefs")
        if (rollbackPrefs.exists()) {
            copyDirectoryVerified(rollbackPrefs, sharedPrefsDir)
        }
        val rollbackDatastore = File(rollbackDir, "datastore")
        if (rollbackDatastore.exists()) {
            copyDirectoryVerified(rollbackDatastore, datastoreDir)
        }
    }

    internal fun executeEmergencyRollbackInternal(context: Context): RollbackOutcome {
        val dataDir = resolveDataDir(context)
        val primaryRollbackDir = File(dataDir, "backup_rollback")
        val cacheRollbackDir = File(context.cacheDir, "backup_rollback")
        val primaryDbDir = File(primaryRollbackDir, "databases")
        val rollbackDir = if (primaryDbDir.isDirectory && primaryDbDir.listFiles()?.isNotEmpty() == true) {
            primaryRollbackDir
        } else {
            cacheRollbackDir
        }

        return DatabaseConnectionManager.databaseLock.writeLock().withLock {
            val rollbackDb = File(rollbackDir, "databases")
            if (!rollbackDir.exists() || !rollbackDb.exists() || rollbackDb.listFiles().isNullOrEmpty()) {
                Log.w(TAG, "Emergency rollback aborted: No valid rollback snapshot found in $rollbackDir")
                return@withLock RollbackOutcome.NO_VALID_SNAPSHOT
            }

            Log.w(TAG, "Restoring previous application state from rollback snapshot...")
            try {
                // Close active DB handles before deleting or overwriting live database files (REQ-MIG-066.4)
                closeOpenDatabaseConnections(context)
                restoreRollbackDirectories(rollbackDir, dataDir, context.filesDir)

                // Only purge rollback snapshot after every directory copy succeeds (REQ-MIG-066.4)
                rollbackDir.deleteRecursively()
                Log.i(TAG, "Emergency rollback completed successfully.")
                RollbackOutcome.SUCCESS
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Critical: Error during emergency rollback; preserving snapshot at ${rollbackDir.absolutePath}",
                    e
                )
                RollbackOutcome.FAILED
            }
        }
    }

    /**
     * Performs a transactional full restore: acquires exclusive backup & database locks, enforces usable space checks,
     * pre-validates content, sanitizes staged preferences on disk before swap, checkpoints open databases,
     * creates a verified rollback snapshot, swaps directories atomically with durable journaling, and restarts the
     * application strictly outside both locks (REQ-MIG-041, REQ-MIG-066).
     *
     * @param context Application context.
     * @param backupFile The archive file to restore.
     * @param listener Optional progress observer.
     * @return True if restore and restart succeeded, false if rejected or failed.
     */
    fun performFullRestore(context: Context, backupFile: File, listener: ProgressListener? = null): Boolean {
        Log.i(TAG, "Starting full restore from ${backupFile.absolutePath}")

        val backupLock = BackupManager.acquireLock(context)
        if (backupLock == null) {
            Log.w(TAG, "Full restore rejected: backup/restore lock is currently held by another operation")
            return false
        }

        val dataDir = resolveDataDir(context)
        val tempDir = File(dataDir, "restore_staging")
        val rollbackDir = File(dataDir, "backup_rollback")
        val dbTrash = File(dataDir, "databases_staging_trash")
        val prefsTrash = File(dataDir, "shared_prefs_staging_trash")
        val datastoreTrash = File(context.filesDir, "datastore_staging_trash")
        var restoreSucceeded = false

        backupLock.use {
            var swapStarted = false
            var journalWritten = false
            try {
                // 0. Pre-extract usable space check (REQ-MIG-066.3)
                val archiveSizeBytes = backupFile.length()
                val preExtractAvailable = usableSpaceProvider(dataDir)
                if (archiveSizeBytes > 0L && preExtractAvailable < archiveSizeBytes) {
                    Log.e(
                        TAG,
                        "Restore rejected: insufficient space before extract ($preExtractAvailable < $archiveSizeBytes)"
                    )
                    return@use
                }

                // 1. Unzip to temporary directory
                listener?.onProgress("Unpacking archive...")
                if (tempDir.exists()) tempDir.deleteRecursively()
                tempDir.mkdirs()

                SecureZipExtractor.extractBackupArchive(backupFile, tempDir)

                // 2. Pre-validate archive structure, integrity, and schema versions (REQ-MIG-041, REQ-MIG-066.6)
                listener?.onProgress("Validating backup content...")
                val validation = validateBackupArchive(tempDir)
                if (validation is ValidationResult.Invalid) {
                    Log.e(TAG, "Restore rejected during pre-validation: ${validation.reason}")
                    tempDir.deleteRecursively()
                    return@use
                }

                // 3. Pre-lock disk-only staging sanitization (REQ-MIG-066.1/.2, REQ-MIG-069.2)
                val restoredDatabases = File(tempDir, "databases")
                val climbsDbPresentInArchive = File(restoredDatabases, ClimbsDbHelper.DATABASE_NAME).exists()
                PeriodsRepository.cleanupObsoletePeriodDatabasesInDirectory(restoredDatabases)
                purgeIgnoredThirdPartySdkDatabaseArtifacts(restoredDatabases)

                val restoredPrefs = File(tempDir, "shared_prefs")
                if (restoredPrefs.exists()) {
                    remapCrossVariantDefaultPreferences(restoredPrefs, context.packageName)
                    val hasGoogleAccount = hasActiveGoogleSignInAccount(context)
                    val additionalKeysToRemove = if (!climbsDbPresentInArchive) {
                        setOf(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1)
                    } else {
                        emptySet()
                    }
                    AuthCredentialsStore.sanitizeStagedPreferencesDirectory(
                        stagingPrefsDir = restoredPrefs,
                        resetGoogleDrive = !hasGoogleAccount,
                        additionalKeysToRemove = additionalKeysToRemove
                    )
                }

                val databasesDir = File(dataDir, "databases")
                val sharedPrefsDir = File(dataDir, "shared_prefs")
                val datastoreDir = File(context.filesDir, "datastore")

                // 4. Pre-rollback usable space check before mutating live directories (REQ-MIG-066.3)
                val liveBytes = directorySizeBytes(databasesDir) +
                    directorySizeBytes(sharedPrefsDir) +
                    directorySizeBytes(datastoreDir)
                val requiredRollbackBytes = (liveBytes * ROLLBACK_SPACE_HEADROOM_MULTIPLIER).toLong()
                val preRollbackAvailable = usableSpaceProvider(dataDir)
                if (requiredRollbackBytes > 0L && preRollbackAvailable < requiredRollbackBytes) {
                    Log.e(
                        TAG,
                        "Restore rejected: insufficient space for rollback " +
                            "($preRollbackAvailable < $requiredRollbackBytes)"
                    )
                    tempDir.deleteRecursively()
                    return@use
                }

                // 5. Exclusive DB write lock: quiescence, rollback snapshot, durable journal, swap (REQ-MIG-066.3/.4)
                DatabaseConnectionManager.databaseLock.writeLock().withLock {
                    // 5a. Checkpoint WAL and close active database singletons (REQ-MIG-041.3)
                    listener?.onProgress("Closing database connections...")
                    closeOpenDatabaseConnections(context)

                    // 5b. Create verified rollback snapshot before modifying any local state (REQ-MIG-041.4)
                    listener?.onProgress("Creating rollback snapshot...")
                    if (rollbackDir.exists()) rollbackDir.deleteRecursively()
                    rollbackDir.mkdirs()

                    val rollbackDb = File(rollbackDir, "databases")
                    val rollbackPrefs = File(rollbackDir, "shared_prefs")
                    val rollbackDatastore = File(rollbackDir, "datastore")

                    if (databasesDir.exists()) copyDirectoryVerified(databasesDir, rollbackDb)
                    if (sharedPrefsDir.exists()) copyDirectoryVerified(sharedPrefsDir, rollbackPrefs)
                    if (datastoreDir.exists()) copyDirectoryVerified(datastoreDir, rollbackDatastore)

                    // Verify rollback snapshot validity before touching live data (when live databases exist)
                    val hasLiveDatabases = databasesDir.exists() && (databasesDir.listFiles()?.isNotEmpty() == true)
                    if (hasLiveDatabases && (rollbackDb.listFiles()?.isEmpty() != false)) {
                        throw IOException("Failed to create valid rollback snapshot for databases")
                    }

                    // 5c. Durable atomic journal transitions (aborts before live dir mutation on ENOSPC/I/O error)
                    RestoreJournalManager.recordPhaseOrThrow(context, RestoreJournalManager.RestorePhase.STAGED)
                    journalWritten = true

                    // 5d. Execute state swap using atomic directory rename pattern (REQ-MIG-041.4)
                    listener?.onProgress("Installing restored data...")
                    RestoreJournalManager.recordPhaseOrThrow(context, RestoreJournalManager.RestorePhase.SWAPPING)
                    swapStarted = true

                    if (dbTrash.exists()) dbTrash.deleteRecursively()
                    if (prefsTrash.exists()) prefsTrash.deleteRecursively()
                    if (datastoreTrash.exists()) datastoreTrash.deleteRecursively()

                    try {
                        // Move current live data into staging trash
                        moveDirectoryWithFallback(databasesDir, dbTrash)
                        moveDirectoryWithFallback(sharedPrefsDir, prefsTrash)
                        moveDirectoryWithFallback(datastoreDir, datastoreTrash)

                        // Move pre-sanitized restored directories into production paths
                        installStagedDirectory(restoredDatabases, databasesDir)
                        if (restoredPrefs.exists()) {
                            installStagedDirectory(restoredPrefs, sharedPrefsDir)
                        }
                        val restoredDatastore = File(tempDir, "datastore")
                        if (restoredDatastore.exists()) {
                            installStagedDirectory(restoredDatastore, datastoreDir)
                        }

                        // Everything swapped successfully, purge staging trash
                        dbTrash.deleteRecursively()
                        prefsTrash.deleteRecursively()
                        datastoreTrash.deleteRecursively()

                        // Durable marker files only — ZERO post-swap SharedPreferences calls (REQ-MIG-066.1/.2)
                        if (!climbsDbPresentInArchive) {
                            DatabaseBackfillManager.markClimbsBackfillRequiredAfterRestore(context)
                        } else {
                            DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(context)
                        }

                        // REQ-DAT-052.4, REQ-DAT-053.7 & REQ-MIG-073.3: Re-verify post-restore backfills
                        DatabaseBackfillManager.markHistoricalPowerPeakBackfillRequiredAfterRestore(context)
                        DatabaseBackfillManager.markHistoricalPowerOutlierBackfillRequiredAfterRestore(context)
                        DatabaseBackfillManager.markHistoricalDistanceOffsetBackfillRequiredAfterRestore(context)
                    } catch (swapError: Exception) {
                        Log.e(
                            TAG,
                            "Error during atomic swap, attempting immediate recovery from staging trash",
                            swapError
                        )
                        restoreFromTrash(dbTrash, databasesDir)
                        restoreFromTrash(prefsTrash, sharedPrefsDir)
                        restoreFromTrash(datastoreTrash, datastoreDir)
                        throw swapError
                    }

                    // 6. Commit and finalize
                    RestoreJournalManager.recordPhase(context, RestoreJournalManager.RestorePhase.COMMITTED)
                    rollbackDir.deleteRecursively()
                    tempDir.deleteRecursively()
                    RestoreJournalManager.clearJournal(context)
                    restoreSucceeded = true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Restore failed, reverting to previous state", e)
                if (swapStarted) {
                    val outcome = executeEmergencyRollbackInternal(context)
                    if (outcome != RollbackOutcome.FAILED) {
                        if (dbTrash.exists()) dbTrash.deleteRecursively()
                        if (prefsTrash.exists()) prefsTrash.deleteRecursively()
                        if (datastoreTrash.exists()) datastoreTrash.deleteRecursively()
                        RestoreJournalManager.clearJournal(context)
                    }
                } else {
                    if (rollbackDir.exists()) rollbackDir.deleteRecursively()
                    if (journalWritten) {
                        RestoreJournalManager.clearJournal(context)
                    }
                }
                if (tempDir.exists()) tempDir.deleteRecursively()
                restoreSucceeded = false
            }
        }

        // Invoke appRestarter strictly outside both databaseLock.writeLock() and backupLock (REQ-MIG-066.3)
        if (restoreSucceeded) {
            Log.i(TAG, "Restore successful. Restarting application...")
            listener?.onProgress("Restarting application...")
            appRestarter(context)
            return true
        }
        return false
    }
}
