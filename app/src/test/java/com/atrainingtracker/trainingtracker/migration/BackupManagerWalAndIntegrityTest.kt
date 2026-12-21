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

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.ElevationCacheDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * Robolectric real-SQLite regression tests for `BackupManager` WAL snapshot fallback, unmanaged
 * `.db` + `-wal` preservation, strict `PRAGMA integrity_check` cursor validation, post-close
 * `-shm` cleanup, and isolated `shared_prefs`/`datastore` staging (`REQ-MIG-065.2`, `REQ-MIG-065.3`,
 * `TST-MIG-065.2`, `TST-MIG-065.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupManagerWalAndIntegrityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupTestDatabases()
    }

    @After
    fun tearDown() {
        unmockkAll()
        cleanupTestDatabases()
    }

    private fun cleanupTestDatabases() {
        context.deleteDatabase(ClimbsDbHelper.DATABASE_NAME)
        context.deleteDatabase(ElevationCacheDbHelper.DB_NAME)
        File(context.filesDir, "backups").deleteRecursively()
        File(context.filesDir, "datastore").deleteRecursively()
    }

    private fun unzipEntry(zipFile: File, entryName: String, outputFile: File) {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry(entryName)
            assertNotNull("Expected entry '$entryName' in backup archive", entry)
            zip.getInputStream(entry).use { input ->
                outputFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    @Test
    @Tst("TST-MIG-065.2")
    fun createBackup_whenVacuumFailsAndCheckpointReturnsFalse_preservesUncheckpointedWalRows() {
        val db = context.openOrCreateDatabase(ClimbsDbHelper.DATABASE_NAME, Context.MODE_PRIVATE, null)
        // Disable auto-checkpoint so newly inserted rows remain strictly inside the -wal file
        db.enableWriteAheadLogging()
        db.rawQuery("PRAGMA wal_autocheckpoint = 0;", null).use { it.moveToFirst() }
        db.execSQL("CREATE TABLE Records (id INTEGER PRIMARY KEY, label TEXT);")
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }

        for (i in 1..5) {
            db.insert("Records", null, ContentValues().apply {
                put("id", i)
                put("label", "wal_row_$i")
            })
        }

        val walFile = File(db.path + "-wal")
        assertTrue("Expected non-empty -wal file before fallback backup", walFile.exists() && walFile.length() > 0L)

        val spiedDb = spyk(db)
        every { spiedDb.execSQL(match { it.startsWith("VACUUM INTO") }) } throws SQLiteException("simulated vacuum fail")

        mockkStatic(DatabaseConnectionManager::class)
        every { DatabaseConnectionManager.getActiveDatabases(any()) } returns listOf(spiedDb)
        every { DatabaseConnectionManager.checkpointWithRetry(any(), any(), any()) } returns false

        try {
            val archive = BackupManager.createBackup(context)
            assertNotNull("Fallback backup must succeed when WAL companion is copied and verified", archive)

            ZipFile(archive!!).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.toList()
                assertFalse("Archive must not contain transient -shm files", names.any { it.endsWith("-shm") })
            }

            val extractedDb = File(tempFolder.root, "extracted_fallback_wal.db")
            unzipEntry(archive, "databases/${ClimbsDbHelper.DATABASE_NAME}", extractedDb)

            SQLiteDatabase.openDatabase(extractedDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { restored ->
                restored.rawQuery("PRAGMA integrity_check;", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("ok", c.getString(0))
                }
                restored.rawQuery("SELECT COUNT(*) FROM Records;", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("All 5 uncheckpointed WAL rows must survive fallback backup", 5, c.getInt(0))
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    @Tst("TST-MIG-065.2")
    fun createBackup_unmanagedDbWithCompanionWal_preservesUncheckpointedWalRows() {
        val db = context.openOrCreateDatabase(ElevationCacheDbHelper.DB_NAME, Context.MODE_PRIVATE, null)
        db.enableWriteAheadLogging()
        db.rawQuery("PRAGMA wal_autocheckpoint = 0;", null).use { it.moveToFirst() }
        db.execSQL("CREATE TABLE Unmanaged (id INTEGER PRIMARY KEY, note TEXT);")
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
        for (i in 1..4) {
            db.insert("Unmanaged", null, ContentValues().apply {
                put("id", i)
                put("note", "unmanaged_$i")
            })
        }

        val walFile = File(db.path + "-wal")
        assertTrue("Expected non-empty unmanaged -wal file", walFile.exists() && walFile.length() > 0L)

        // Unmanaged DB opened directly via context.openOrCreateDatabase is not in OpenDatabaseTracker
        assertFalse(
            "Unmanaged DB must not be in active tracked DBs",
            DatabaseConnectionManager.getActiveDatabases(context).any { it.path == db.path }
        )

        try {
            val archive = BackupManager.createBackup(context)
            assertNotNull("Backup with unmanaged WAL DB must succeed", archive)

            val extractedDb = File(tempFolder.root, "extracted_unmanaged_wal.db")
            unzipEntry(archive!!, "databases/${ElevationCacheDbHelper.DB_NAME}", extractedDb)

            SQLiteDatabase.openDatabase(extractedDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { restored ->
                restored.rawQuery("SELECT COUNT(*) FROM Unmanaged;", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("All 4 unmanaged WAL rows must survive backup", 4, c.getInt(0))
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    @Tst("TST-MIG-065.3")
    fun verifySnapshotIntegrity_rejectsEmptyMultiRowNonOkAndBusyWalCursors_andCleansShmPostClose() {
        val stagingDir = tempFolder.newFolder("strict_integrity")
        val dbFile = File(stagingDir, "sample.db").apply { writeBytes(ByteArray(16)) }

        mockkStatic(SQLiteDatabase::class)
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        every { SQLiteDatabase.openDatabase(dbFile.absolutePath, null, any()) } returns mockDb

        // 1. Empty integrity_check cursor must return false
        val emptyCursor = mockk<Cursor>(relaxed = true)
        every { emptyCursor.moveToFirst() } returns false
        every { mockDb.rawQuery("PRAGMA integrity_check;", null) } returns emptyCursor
        assertFalse("Empty integrity_check cursor must fail", BackupManager.verifySnapshotIntegrity(stagingDir))

        // 2. Multi-row integrity_check cursor must return false
        val multiRowCursor = mockk<Cursor>(relaxed = true)
        every { multiRowCursor.moveToFirst() } returns true
        every { multiRowCursor.getString(0) } returns "ok"
        every { multiRowCursor.moveToNext() } returns true
        every { mockDb.rawQuery("PRAGMA integrity_check;", null) } returns multiRowCursor
        assertFalse("Multi-row integrity_check cursor must fail", BackupManager.verifySnapshotIntegrity(stagingDir))

        // 3. Non-"ok" integrity_check result must return false
        val badCursor = mockk<Cursor>(relaxed = true)
        every { badCursor.moveToFirst() } returns true
        every { badCursor.getString(0) } returns "corruption detected"
        every { badCursor.moveToNext() } returns false
        every { mockDb.rawQuery("PRAGMA integrity_check;", null) } returns badCursor
        assertFalse("Non-ok integrity_check result must fail", BackupManager.verifySnapshotIntegrity(stagingDir))

        // 4. Staged non-empty WAL returning BUSY (1) from wal_checkpoint(TRUNCATE) must fail and delete -shm
        val walFile = File(stagingDir, "sample.db-wal").apply { writeBytes(ByteArray(32)) }
        val shmFile = File(stagingDir, "sample.db-shm").apply { writeBytes(ByteArray(16)) }
        val busyWalCursor = mockk<Cursor>(relaxed = true)
        every { busyWalCursor.moveToFirst() } returns true
        every { busyWalCursor.getInt(0) } returns 1
        every { mockDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null) } returns busyWalCursor
        assertFalse("BUSY staged WAL checkpoint must fail", BackupManager.verifySnapshotIntegrity(stagingDir))
        assertFalse("Transient -shm must be deleted after db.close()", shmFile.exists())
        assertTrue("Non-empty -wal remains untouched when busy", walFile.exists())
    }

    @Test
    @Tst("TST-MIG-065.3")
    fun createBackup_stagesSharedPrefsAndDatastoreExcludingTransientsAndPurgesStagingDirs() {
        val dataDir = File(context.applicationInfo.dataDir)
        val sharedPrefsDir = File(dataDir, "shared_prefs").apply { mkdirs() }
        val datastoreDir = File(context.filesDir, "datastore").apply { mkdirs() }

        File(sharedPrefsDir, "com.atrainingtracker_preferences.xml").writeText("<map><int name=\"k\" value=\"1\"/></map>")
        File(sharedPrefsDir, "com.atrainingtracker_preferences.xml.bak").writeText("<map/>")
        File(sharedPrefsDir, "in_flight.xml.tmp").writeText("<map/>")
        File(sharedPrefsDir, "auth_credentials_prefs.xml").writeText("<map><string name=\"t\">secret</string></map>")
        File(datastoreDir, "user_settings.preferences_pb").writeBytes(byteArrayOf(1, 2, 3))
        File(datastoreDir, "user_settings.preferences_pb.tmp").writeBytes(byteArrayOf(9, 9))
        File(datastoreDir, "user_settings.lock").writeText("lock")

        val archive = BackupManager.createBackup(context)
        assertNotNull("Backup creation must succeed", archive)

        ZipFile(archive!!).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertTrue(names.contains("shared_prefs/com.atrainingtracker_preferences.xml"))
            assertTrue(names.contains("datastore/user_settings.preferences_pb"))
            assertFalse("Transient .bak must be excluded", names.any { it.endsWith(".bak") })
            assertFalse("Transient .tmp must be excluded", names.any { it.endsWith(".tmp") })
            assertFalse("Transient .lock must be excluded", names.any { it.endsWith(".lock") })
            assertFalse("Credentials must be excluded", names.any { it.contains("auth_credentials_prefs") })
        }

        val backupDir = BackupManager.getBackupDir(context)
        assertFalse(File(backupDir, "temp_db_snapshot").exists())
        assertFalse(File(backupDir, "temp_shared_prefs_snapshot").exists())
        assertFalse(File(backupDir, "temp_datastore_snapshot").exists())
        assertFalse(File(backupDir, "${BackupManager.BACKUP_FILENAME}.tmp").exists())
    }
}
