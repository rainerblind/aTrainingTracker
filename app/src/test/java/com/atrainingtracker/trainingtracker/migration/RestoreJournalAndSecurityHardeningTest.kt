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
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Verifies atomic `RestoreJournalManager` persistence + dual-file cleanup, fail-closed
 * `DatabaseSchemaRegistry` + retired legacy allowlist, and `SecureZipExtractor` duplicate file
 * entry rejection + compression-ratio zip-bomb guards
 * (`REQ-MIG-066.5`, `REQ-MIG-066.6`, `TST-MIG-066.5`, `TST-MIG-066.6`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RestoreJournalAndSecurityHardeningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        RestoreJournalManager.clearJournal(context)
    }

    @After
    fun tearDown() {
        RestoreJournalManager.clearJournal(context)
    }

    private fun createValidDb(file: File, version: Int = 1) {
        file.parentFile?.mkdirs()
        val db = context.openOrCreateDatabase(file.absolutePath, Context.MODE_PRIVATE, null)
        db.version = version
        db.execSQL("CREATE TABLE IF NOT EXISTS items (_id INTEGER PRIMARY KEY);")
        db.close()
    }

    @Test
    @Tst("TST-MIG-066.5")
    fun restoreJournalManager_atomicWriteCleansLegacyCacheAndStrayTmp_andThrowsWhenUnwritable() {
        val primaryFile = RestoreJournalManager.getPrimaryJournalFile(context)
        val legacyCacheFile = RestoreJournalManager.getLegacyCacheJournalFile(context)
        legacyCacheFile.parentFile?.mkdirs()
        legacyCacheFile.writeText(RestoreJournalManager.RestorePhase.STAGED.name)

        // Write SWAPPING atomically -> primaryFile updated, legacyCacheFile removed, no stray .tmp files
        RestoreJournalManager.recordPhaseOrThrow(context, RestoreJournalManager.RestorePhase.SWAPPING)
        assertEquals(RestoreJournalManager.RestorePhase.SWAPPING, RestoreJournalManager.getActivePhase(context))
        assertTrue("Primary journal file must exist", primaryFile.exists())
        assertEquals("SWAPPING", primaryFile.readText().trim())
        assertFalse("Legacy cache journal file must be deleted on primary write", legacyCacheFile.exists())

        val strayTmps = primaryFile.parentFile?.listFiles { f -> f.name.startsWith(".restore_journal_") } ?: emptyArray()
        assertEquals("Zero stray temp files should remain after atomic move", 0, strayTmps.size)

        // Seed both primary, legacy, and stray temp -> clearJournal() must remove all of them
        legacyCacheFile.writeText(RestoreJournalManager.RestorePhase.STAGED.name)
        val strayTmp = File(primaryFile.parentFile, ".restore_journal_leftover.tmp").apply { writeText("STAGED") }
        RestoreJournalManager.clearJournal(context)
        assertFalse("Primary journal must be deleted by clearJournal", primaryFile.exists())
        assertFalse("Legacy cache journal must be deleted by clearJournal", legacyCacheFile.exists())
        assertFalse("Stray temp file must be deleted by clearJournal", strayTmp.exists())
        assertEquals(RestoreJournalManager.RestorePhase.IDLE, RestoreJournalManager.getActivePhase(context))

        // Unwritable journal parent (regular file blocking dataDir) must throw IOException from recordPhaseOrThrow
        val blockingFile = tempFolder.newFile("not_a_directory")
        val unwritableContext = object : ContextWrapper(context) {
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo(super.getApplicationInfo()).apply {
                dataDir = blockingFile.absolutePath
            }
        }
        var threwIo = false
        try {
            RestoreJournalManager.recordPhaseOrThrow(unwritableContext, RestoreJournalManager.RestorePhase.STAGED)
        } catch (_: IOException) {
            threwIo = true
        }
        assertTrue("recordPhaseOrThrow must throw IOException when target parent is not writable", threwIo)
    }

    @Test
    @Tst("TST-MIG-066.6")
    fun databaseSchemaRegistry_failsClosedForUnknownAndNegativeVersions_whileAllowingRetiredLegacyDbs() {
        // Unknown/future DB must fail closed
        assertFalse("Unknown future DB must be rejected", DatabaseSchemaRegistry.isVersionSupported("FutureFeatureV6.db", 1))
        assertNull("Unknown DB must have null max version", DatabaseSchemaRegistry.getMaxSupportedVersion("FutureFeatureV6.db"))

        // Negative userVersion must fail closed even for registered DBs
        assertFalse("Negative schema version must be rejected", DatabaseSchemaRegistry.isVersionSupported("WorkoutSummaries.db", -1))

        // Retired legacy DBs remain allowed without polluting active registry
        assertTrue("PeriodSummaries.db must be recognized as retired legacy DB", DatabaseSchemaRegistry.isRetiredLegacyDatabase("PeriodSummaries.db"))
        assertTrue("PeriodSummaries_v25.db must be recognized as retired legacy DB", DatabaseSchemaRegistry.isRetiredLegacyDatabase("PeriodSummaries_v25.db"))
        assertTrue("PebbleView.db must be recognized as retired legacy DB", DatabaseSchemaRegistry.isRetiredLegacyDatabase("PebbleView.db"))
        assertTrue("PeriodSummaries.db must remain accepted by isVersionSupported", DatabaseSchemaRegistry.isVersionSupported("PeriodSummaries.db", 27))
        assertTrue("PeriodSummaries_v25.db must remain accepted by isVersionSupported", DatabaseSchemaRegistry.isVersionSupported("PeriodSummaries_v25.db", 25))
        assertTrue("PebbleView.db must remain accepted by isVersionSupported", DatabaseSchemaRegistry.isVersionSupported("PebbleView.db", 1))
        assertFalse("Retired legacy DBs must NOT pollute getSupportedDatabases()", DatabaseSchemaRegistry.getSupportedDatabases().contains("PeriodSummaries.db"))
        assertNull("Retired legacy DB maxSupportedVersion must stay null", DatabaseSchemaRegistry.getMaxSupportedVersion("PeriodSummaries.db"))

        // validateBackupArchive rejects staging dir containing unknown future DB
        val stagingWithUnknown = tempFolder.newFolder("staging_unknown_db")
        val dbDir = File(stagingWithUnknown, "databases").apply { mkdirs() }
        createValidDb(File(dbDir, "WorkoutSummaries.db"), version = 1)
        createValidDb(File(dbDir, "FutureFeatureV6.db"), version = 1)

        val validation = MigrationEngine.validateBackupArchive(stagingWithUnknown)
        assertTrue("Unknown future DB must fail validateBackupArchive", validation is MigrationEngine.ValidationResult.Invalid)
        val invalid = validation as MigrationEngine.ValidationResult.Invalid
        assertTrue("Reason should identify unknown/unsupported database", invalid.reason.contains("FutureFeatureV6.db"))
    }

    @Test
    @Tst("TST-MIG-066.6")
    fun secureZipExtractor_rejectsDuplicateRegularFileEntries_whileAllowingRepeatedDirectories() {
        // 1. Repeated directory entries normalizing to the same directory are benign and accepted
        val okZip = tempFolder.newFile("repeated_dirs.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(okZip))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("databases/./"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            zos.write("content".toByteArray())
            zos.closeEntry()
        }
        val okDest = tempFolder.newFolder("ok_dest")
        SecureZipExtractor.extractBackupArchive(okZip, okDest)
        assertTrue("Valid file should extract cleanly despite repeated dir entries", File(okDest, "databases/WorkoutSummaries.db").exists())

        // 2. Duplicate regular-file entries (even via normalized dot/backslash path) must throw SecurityException & purge destDir
        val dupZip = tempFolder.newFile("duplicate_files.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(dupZip))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            zos.write("first".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("databases/./WorkoutSummaries.db"))
            zos.write("second_poison".toByteArray())
            zos.closeEntry()
        }
        val dupDest = tempFolder.newFolder("dup_dest")
        var dupCaught = false
        try {
            SecureZipExtractor.extractBackupArchive(dupZip, dupDest)
        } catch (e: SecurityException) {
            dupCaught = e.message?.contains("Duplicate", ignoreCase = true) == true
        }
        assertTrue("Duplicate regular-file entry must throw SecurityException", dupCaught)
        assertFalse("Destination directory must be purged after duplicate rejection", dupDest.exists())
    }

    @Test
    @Tst("TST-MIG-066.6")
    fun secureZipExtractor_enforcesCompressionRatioBombGuard_andAllowsSparseDbBelowTenMbFloor() {
        // 1. Default 10 MB floor permits a 2 MB highly compressible sparse payload (e.g. sparse SQLite pages)
        val sparseZip = tempFolder.newFile("sparse_2mb.zip")
        val twoMbZeros = ByteArray(2 * 1024 * 1024)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(sparseZip))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            zos.write(twoMbZeros)
            zos.closeEntry()
        }
        val sparseDest = tempFolder.newFolder("sparse_dest")
        SecureZipExtractor.extractBackupArchive(sparseZip, sparseDest)
        assertEquals(
            "Sparse 2 MB SQLite-like file below 10 MB floor must extract cleanly",
            twoMbZeros.size.toLong(),
            File(sparseDest, "databases/WorkoutSummaries.db").length()
        )

        // 2. 10 MB+ zero-filled zip bomb (~1000:1 compression ratio) trips default 10 MB / 100:1 ratio guard!
        val bombZip = tempFolder.newFile("bomb_11mb.zip")
        val oneMbChunk = ByteArray(1024 * 1024)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(bombZip))).use { zos ->
            zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
            repeat(11) { zos.write(oneMbChunk) }
            zos.closeEntry()
        }
        val bombDest = tempFolder.newFolder("bomb_dest")
        var bombCaught = false
        try {
            SecureZipExtractor.extractBackupArchive(bombZip, bombDest)
        } catch (e: SecurityException) {
            bombCaught = e.message?.contains("compression ratio", ignoreCase = true) == true
        }
        assertTrue("11 MB ~1000:1 zip bomb must throw SecurityException", bombCaught)
        assertFalse("Destination directory must be purged on ratio bomb rejection", bombDest.exists())
    }
}
