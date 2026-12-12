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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Verifies lock coordination, lock release before app restart, usable disk space pre-checks,
 * `swapStarted` pre-swap failure safety, open DB handle closure on rollback, primary-vs-cache
 * rollback directory selection, and non-destructive rollback retention on failure
 * (`REQ-MIG-066.3`, `REQ-MIG-066.4`, `TST-MIG-066.3`, `TST-MIG-066.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationEngineLockSpaceRollbackTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var originalAppRestarter: (Context) -> Unit

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAppRestarter = MigrationEngine.appRestarter
        MigrationEngine.appRestarter = {}
        MigrationEngine.usableSpaceProvider = { Long.MAX_VALUE }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        RestoreJournalManager.clearJournal(context)
        SecureZipExtractor.purgeStaleStagingDirs(context, preserveRollback = false)
    }

    @After
    fun tearDown() {
        MigrationEngine.appRestarter = originalAppRestarter
        MigrationEngine.usableSpaceProvider = { it.usableSpace }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        RestoreJournalManager.clearJournal(context)
        SecureZipExtractor.purgeStaleStagingDirs(context, preserveRollback = false)
    }

    private fun dataDir(): File =
        context.applicationInfo?.dataDir?.let { File(it) } ?: context.filesDir.parentFile!!

    private fun createValidDb(file: File, markerTable: String) {
        file.parentFile?.mkdirs()
        val db = context.openOrCreateDatabase(file.absolutePath, Context.MODE_PRIVATE, null)
        db.version = 1
        db.execSQL("CREATE TABLE IF NOT EXISTS $markerTable (_id INTEGER PRIMARY KEY);")
        db.close()
    }

    private fun createValidArchive(archiveName: String, tableName: String = "restored_table"): File {
        val dbFile = tempFolder.newFile("${archiveName}_ws.db")
        createValidDb(dbFile, tableName)
        val archive = tempFolder.newFile(archiveName)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(archive))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            zos.write(dbFile.readBytes())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("shared_prefs/${context.packageName}_preferences.xml"))
            zos.write("<map><string name=\"marker\">restored</string></map>".toByteArray())
            zos.closeEntry()
        }
        return archive
    }

    @Test
    @Tst("TST-MIG-066.3")
    fun performFullRestore_rejectsWhenBackupLockHeldByAnotherThread() {
        val livePrefs = File(File(dataDir(), "shared_prefs").apply { mkdirs() }, "${context.packageName}_preferences.xml")
        livePrefs.writeText("<map><string name=\"marker\">live_original</string></map>")
        val archive = createValidArchive("contended.attbackup")

        val lockAcquired = CountDownLatch(1)
        val releaseLock = CountDownLatch(1)
        val holderThread = Thread {
            val lock = BackupManager.acquireLock(context)
            lockAcquired.countDown()
            try {
                releaseLock.await(5, TimeUnit.SECONDS)
            } finally {
                lock?.close()
            }
        }
        holderThread.start()
        assertTrue("Background holder must acquire lock", lockAcquired.await(5, TimeUnit.SECONDS))

        try {
            val result = MigrationEngine.performFullRestore(context, archive)
            assertFalse("Restore must fail fast when BackupManager lock is contended", result)
            assertTrue("Live prefs must stay untouched", livePrefs.readText().contains("live_original"))
        } finally {
            releaseLock.countDown()
            holderThread.join(5_000)
        }
    }

    @Test
    @Tst("TST-MIG-066.3")
    fun performFullRestore_releasesBothBackupAndDatabaseLocksStrictlyBeforeAppRestarter() {
        val archive = createValidArchive("lock_release.attbackup")
        val backupLockFreeAtRestart = AtomicBoolean(false)
        val dbWriteLockFreeAtRestart = AtomicBoolean(false)

        MigrationEngine.appRestarter = { ctx ->
            val probeBackupLock = BackupManager.acquireLock(ctx)
            if (probeBackupLock != null) {
                backupLockFreeAtRestart.set(true)
                probeBackupLock.close()
            }
            dbWriteLockFreeAtRestart.set(!DatabaseConnectionManager.databaseLock.isWriteLockedByCurrentThread)
        }

        val result = MigrationEngine.performFullRestore(context, archive)
        assertTrue("Restore must succeed", result)
        assertTrue("BackupManager lock must already be released when appRestarter executes", backupLockFreeAtRestart.get())
        assertTrue("Database write lock must already be released when appRestarter executes", dbWriteLockFreeAtRestart.get())
    }

    @Test
    @Tst("TST-MIG-066.3")
    fun performFullRestore_rejectsInsufficientDiskSpacePreExtractAndPreRollback_withoutMutatingLiveData() {
        val liveDbDir = File(dataDir(), "databases").apply { mkdirs() }
        val liveDbFile = File(liveDbDir, "WorkoutSummaries.db")
        createValidDb(liveDbFile, "live_sentinel")
        val livePrefsFile = File(File(dataDir(), "shared_prefs").apply { mkdirs() }, "${context.packageName}_preferences.xml")
        livePrefsFile.writeText("<map><string name=\"marker\">untouched_live</string></map>")
        val archive = createValidArchive("low_space.attbackup")

        // 1. Pre-extract failure (usableSpace < archive.length())
        MigrationEngine.usableSpaceProvider = { 1L }
        assertFalse("Must reject when usable space < archive size", MigrationEngine.performFullRestore(context, archive))
        assertTrue("Live prefs must remain untouched after pre-extract space rejection", livePrefsFile.readText().contains("untouched_live"))

        // 2. Pre-rollback failure (enough for extract, insufficient for 1.5x live snapshot)
        var calls = 0
        MigrationEngine.usableSpaceProvider = {
            calls++
            if (calls == 1) archive.length() + 1024L else 10L
        }
        assertFalse("Must reject when usable space < 1.5x live dirs", MigrationEngine.performFullRestore(context, archive))
        assertTrue("Live prefs must remain untouched after pre-rollback space rejection", livePrefsFile.readText().contains("untouched_live"))
        assertFalse("tempDir must be cleaned after pre-rollback space rejection", File(dataDir(), "restore_staging").exists())
    }

    @Test
    @Tst("TST-MIG-066.4")
    fun performFullRestore_preSwapSnapshotFailure_leavesLiveDataAndExistingJournalUntouched() {
        val liveDbDir = File(dataDir(), "databases").apply { mkdirs() }
        createValidDb(File(liveDbDir, "WorkoutSummaries.db"), "live_untouched")
        val livePrefsFile = File(File(dataDir(), "shared_prefs").apply { mkdirs() }, "${context.packageName}_preferences.xml")
        livePrefsFile.writeText("<map><string name=\"live_key\">must_survive</string></map>")

        // Seed a pre-existing journal phase to verify !journalWritten does not clear it
        RestoreJournalManager.recordPhaseOrThrow(context, RestoreJournalManager.RestorePhase.STAGED)

        // Inject snapshot copy failure BEFORE swapStarted becomes true
        MigrationEngine.directoryCopier = { _, dst ->
            if (dst.absolutePath.contains("backup_rollback")) false else true
        }

        val archive = createValidArchive("pre_swap_fail.attbackup")
        val result = MigrationEngine.performFullRestore(context, archive)

        assertFalse("Restore must fail when rollback snapshot creation fails", result)
        assertTrue("Live prefs must stay intact when swap never started", livePrefsFile.readText().contains("must_survive"))
        assertFalse("Partial backup_rollback must be cleaned on pre-swap failure", File(dataDir(), "backup_rollback").exists())
        assertEquals(
            "Pre-existing journal must not be cleared when this run never wrote STAGED",
            RestoreJournalManager.RestorePhase.STAGED,
            RestoreJournalManager.getActivePhase(context)
        )
    }

    @Test
    @Tst("TST-MIG-066.4")
    fun executeEmergencyRollback_closesOpenDbHandles_fallsBackToCacheSnapshot_andRetainsRollbackAndJournalOnFailure() {
        // Open a real tracked SQLiteDatabase handle via WorkoutSummariesDatabaseManager to verify executeEmergencyRollback closes it before wiping
        val openDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        assertTrue("Tracked DB should be open before rollback", openDb.isOpen)

        // Create empty primary backup_rollback dir (no databases inside) + valid cache backup_rollback snapshot
        val emptyPrimaryRollback = File(dataDir(), "backup_rollback").apply { mkdirs() }
        File(emptyPrimaryRollback, "databases").mkdirs()

        val cacheRollback = File(context.cacheDir, "backup_rollback")
        val cacheRollbackDbDir = File(cacheRollback, "databases").apply { mkdirs() }
        createValidDb(File(cacheRollbackDbDir, "WorkoutSummaries.db"), "snapshot_good")
        val cacheRollbackPrefsDir = File(cacheRollback, "shared_prefs").apply { mkdirs() }
        File(cacheRollbackPrefsDir, "restored.xml").writeText("<map><string name=\"ok\">from_cache_snapshot</string></map>")

        // Seed active SWAPPING journal and stale restore_staging dir
        RestoreJournalManager.recordPhaseOrThrow(context, RestoreJournalManager.RestorePhase.SWAPPING)
        val staleStaging = File(dataDir(), "restore_staging").apply { mkdirs() }
        File(staleStaging, "temp.txt").writeText("stale")

        // Step 1: Simulate copy failure during rollback -> snapshot + SWAPPING journal MUST be preserved!
        MigrationEngine.directoryCopier = { _, _ -> false }
        RestoreJournalManager.recoverInterruptedRestoreIfNecessary(context)

        assertFalse("Tracked DB handle must be closed prior to rollback wipe", openDb.isOpen)
        assertTrue("Rollback snapshot must be retained on copy failure", cacheRollback.exists())
        assertEquals(
            "Active SWAPPING journal must remain intact for retry on next launch",
            RestoreJournalManager.RestorePhase.SWAPPING,
            RestoreJournalManager.getActivePhase(context)
        )
        assertFalse("Stale restore_staging should still be purged even when rollback is preserved", staleStaging.exists())

        // Step 2: Retry with working copier -> must succeed from cacheRollback, clear journal, and remove rollback snapshot
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        RestoreJournalManager.recoverInterruptedRestoreIfNecessary(context)

        assertEquals(
            "Journal must return to IDLE after successful rollback retry",
            RestoreJournalManager.RestorePhase.IDLE,
            RestoreJournalManager.getActivePhase(context)
        )
        assertFalse("Cache rollback snapshot must be deleted strictly after successful restore", cacheRollback.exists())
        val recoveredPrefs = File(File(dataDir(), "shared_prefs"), "restored.xml")
        assertTrue("Recovered prefs from cache rollback snapshot must exist", recoveredPrefs.exists())
        assertTrue("Recovered prefs must contain snapshot marker", recoveredPrefs.readText().contains("from_cache_snapshot"))
    }
}
