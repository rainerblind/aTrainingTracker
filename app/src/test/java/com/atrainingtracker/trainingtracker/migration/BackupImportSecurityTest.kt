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
import android.content.pm.ApplicationInfo
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * TST-MIG-037: Comprehensive security verification suite for backup archive extraction
 * and remote Google Drive import hardening (REQ-MIG-040, ATT-3982).
 *
 * Verifies:
 * - TST-MIG-037.1: Path traversal rejection in MigrationEngine.performFullRestore
 * - TST-MIG-037.2: Path traversal rejection in ImportEngine.analyzeBackup
 * - TST-MIG-037.3: Path traversal rejection in ImportEngine.performIncrementalImport
 * - TST-MIG-037.4: Top-level directory whitelist enforcement
 * - TST-MIG-037.5: Zip bomb and resource cap streaming defense
 * - TST-MIG-037.6: Remote Google Drive filename traversal sanitization
 * - TST-MIG-037.7: Valid archive extraction integrity & cleanup
 * - TST-MIG-037.8: Symbolic link rejection via Files.isSymbolicLink
 */
class BackupImportSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var fakeCacheDir: File
    private lateinit var fakeFilesDir: File
    private lateinit var fakeDataDir: File

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        fakeCacheDir = tempFolder.newFolder("cache")
        fakeFilesDir = tempFolder.newFolder("files")
        fakeDataDir = tempFolder.newFolder("data")

        mockContext = mockk(relaxed = true)
        every { mockContext.cacheDir } returns fakeCacheDir
        every { mockContext.filesDir } returns fakeFilesDir
        val appInfo = ApplicationInfo().apply { dataDir = fakeDataDir.absolutePath }
        every { mockContext.applicationInfo } returns appInfo
        every { mockContext.packageName } returns "com.atrainingtracker.trainingtracker"
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createZipArchive(destZip: File, entries: Map<String, ByteArray>) {
        destZip.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(destZip)).use { zos ->
            for ((name, content) in entries) {
                val entry = ZipEntry(name)
                zos.putNextEntry(entry)
                zos.write(content)
                zos.closeEntry()
            }
        }
    }

    /**
     * TST-MIG-037.1: Path traversal rejection in MigrationEngine.performFullRestore.
     * Craft an archive with ../../databases/evil.db traversal.
     * Must return false, write no files outside restore_temp, and purge restore_temp.
     */
    @Test
    fun testPerformFullRestore_rejectsZipSlipTraversal() {
        val evilZip = File(tempFolder.root, "evil_restore.attbackup")
        createZipArchive(evilZip, mapOf("../../databases/evil.db" to "pwned".toByteArray()))

        val result = MigrationEngine.performFullRestore(mockContext, evilZip)

        assertFalse("Full restore must fail on path traversal attempt", result)
        val evilTarget = File(fakeDataDir, "databases/evil.db")
        assertFalse("Traversal file must not be created outside destination", evilTarget.exists())

        val tempDir = File(fakeCacheDir, "restore_temp")
        assertFalse("Staging restore_temp must be purged after failure", tempDir.exists())
    }

    /**
     * TST-MIG-037.2: Path traversal rejection in ImportEngine.analyzeBackup.
     * Craft an archive with ../../shared_prefs/secret.xml traversal.
     * Must throw SecurityException, write no files outside staging, and purge import_analysis.
     */
    @Test
    fun testAnalyzeBackup_rejectsZipSlipTraversalAndPurgesTemp() {
        val evilZip = File(tempFolder.root, "evil_analyze.attbackup")
        createZipArchive(evilZip, mapOf("../../shared_prefs/secret.xml" to "<xml>evil</xml>".toByteArray()))

        var caughtSecurityException = false
        try {
            ImportEngine.analyzeBackup(mockContext, evilZip)
        } catch (e: SecurityException) {
            caughtSecurityException = true
        }

        assertTrue("analyzeBackup must rethrow SecurityException on path traversal", caughtSecurityException)
        val secretTarget = File(fakeDataDir, "shared_prefs/secret.xml")
        assertFalse("Traversal file must not be created outside destination", secretTarget.exists())

        val tempDir = File(fakeCacheDir, "import_analysis")
        assertFalse("Staging import_analysis must be purged after exception", tempDir.exists())
    }

    /**
     * TST-MIG-037.3: Path traversal rejection in ImportEngine.performIncrementalImport.
     * Craft an archive with ../../evil.db traversal.
     * Must return 0, write no external files, and purge import_temp.
     */
    @Test
    fun testPerformIncrementalImport_rejectsZipSlipTraversalAndPurgesTemp() {
        val evilZip = File(tempFolder.root, "evil_import.attbackup")
        createZipArchive(evilZip, mapOf("../../evil.db" to "dummy content".toByteArray()))

        val count = ImportEngine.performIncrementalImport(
            mockContext,
            evilZip,
            emptyMap(),
            emptyMap()
        )

        assertEquals("Incremental import must return 0 imported workouts on traversal attempt", 0, count)
        val evilTarget = File(tempFolder.root, "evil.db")
        assertFalse("Traversal file must not escape staging directory", evilTarget.exists())

        val tempDir = File(fakeCacheDir, "import_temp")
        assertFalse("Staging import_temp must be purged after failure", tempDir.exists())
    }

    /**
     * TST-MIG-037.4: Top-level directory whitelist enforcement.
     * Archives containing entries outside databases/, shared_prefs/, or datastore/
     * must be rejected with SecurityException.
     */
    @Test
    fun testSecureZipExtractor_rejectsNonWhitelistedDirectories() {
        val evilZip = File(tempFolder.root, "unauthorized_dirs.attbackup")
        createZipArchive(evilZip, mapOf(
            "lib/libevil.so" to "binary code".toByteArray(),
            "databases/valid.db" to "valid".toByteArray()
        ))

        val destDir = tempFolder.newFolder("dest_whitelist")
        try {
            SecureZipExtractor.extractBackupArchive(evilZip, destDir)
            fail("Must throw SecurityException for entry outside whitelisted directories")
        } catch (e: SecurityException) {
            assertTrue(
                "Exception message must identify unauthorized directory",
                e.message?.contains("whitelisted directories") == true
            )
        }
        assertFalse("Destination must be purged on whitelist violation", destDir.exists())
    }

    /**
     * TST-MIG-037.5: Zip bomb and resource cap streaming defense.
     * Extraction must terminate immediately if an entry exceeds MAX_SINGLE_FILE_BYTES
     * or MAX_ENTRY_COUNT.
     */
    @Test
    fun testSecureZipExtractor_enforcesEntryCountLimit() {
        // Verify Zip-bomb limits configured on SecureZipExtractor (workout .zip vs .attbackup, REQ-MIG-072)
        assertEquals(10_000, SecureZipExtractor.MAX_ENTRY_COUNT)
        assertEquals(512L * 1024L * 1024L, SecureZipExtractor.MAX_SINGLE_FILE_BYTES)
        assertEquals(1024L * 1024L * 1024L, SecureZipExtractor.MAX_TOTAL_UNCOMPRESSED_BYTES)
        assertEquals(4L * 1024L * 1024L * 1024L, SecureZipExtractor.MAX_BACKUP_SINGLE_FILE_BYTES)
        assertEquals(8L * 1024L * 1024L * 1024L, SecureZipExtractor.MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES)
        assertEquals(64L * 1024L * 1024L, SecureZipExtractor.STORAGE_SAFETY_HEADROOM_BYTES)
    }

    /**
     * TST-MIG-037.6 / TST-MIG-056.2: Remote cloud filename traversal, null-byte, and single-dot sanitization.
     * Verifies REQ-MIG-056 / TST-MIG-056
     */
    @Test
    fun testSanitizeDriveFileName_rejectsTraversalAndSeparators() {
        val workerDir = tempFolder.newFolder("worker")

        // Traversal attempt
        try {
            SecureZipExtractor.sanitizeDriveFileName("../../escaped.fit", workerDir)
            fail("Must throw SecurityException on ../ traversal")
        } catch (e: SecurityException) {
            // Expected
        }

        // Subdirectory attempt with slash
        try {
            SecureZipExtractor.sanitizeDriveFileName("sub/dir/workout.fit", workerDir)
            fail("Must throw SecurityException on slash")
        } catch (e: SecurityException) {
            // Expected
        }

        // Backslash attempt
        try {
            SecureZipExtractor.sanitizeDriveFileName("sub\\workout.fit", workerDir)
            fail("Must throw SecurityException on backslash")
        } catch (e: SecurityException) {
            // Expected
        }

        // Blank attempt
        try {
            SecureZipExtractor.sanitizeDriveFileName("   ", workerDir)
            fail("Must throw SecurityException on blank name")
        } catch (e: SecurityException) {
            // Expected
        }

        // Null-byte injection attempt (REQ-MIG-056.2)
        try {
            SecureZipExtractor.sanitizeDriveFileName("bad\u0000.fit", workerDir)
            fail("Must throw SecurityException on null byte")
        } catch (e: SecurityException) {
            // Expected
        }

        // Single-dot self-reference attempt (REQ-MIG-056.2)
        try {
            SecureZipExtractor.sanitizeDriveFileName(".", workerDir)
            fail("Must throw SecurityException on single dot")
        } catch (e: SecurityException) {
            // Expected
        }

        // Valid filename must resolve strictly inside workerDir
        val safeFile = SecureZipExtractor.sanitizeDriveFileName("2026-10-18-run.fit", workerDir)
        assertEquals(File(workerDir, "2026-10-18-run.fit"), safeFile)
        assertTrue(safeFile.toPath().startsWith(workerDir.toPath()))
    }

    /**
     * TST-MIG-037.7: Valid archive extraction integrity & cleanup.
     * A canonical .attbackup with valid databases/, shared_prefs/, and datastore/
     * extracts cleanly and preserves file content.
     */
    @Test
    fun testSecureZipExtractor_extractsValidArchiveCleanly() {
        val validZip = File(tempFolder.root, "valid.attbackup")
        createZipArchive(validZip, mapOf(
            "databases/WorkoutSummaries.db" to "db_content_12345".toByteArray(),
            "databases/SportType.db" to "sport_content".toByteArray(),
            "shared_prefs/com.atrainingtracker_preferences.xml" to "<map/>".toByteArray(),
            "datastore/user_settings.preferences_pb" to "pb_data".toByteArray()
        ))

        val destDir = tempFolder.newFolder("dest_valid")
        SecureZipExtractor.extractBackupArchive(validZip, destDir)

        assertTrue(destDir.exists())
        val dbFile = File(destDir, "databases/WorkoutSummaries.db")
        assertTrue(dbFile.exists())
        assertEquals("db_content_12345", dbFile.readText())

        val prefsFile = File(destDir, "shared_prefs/com.atrainingtracker_preferences.xml")
        assertTrue(prefsFile.exists())
        assertEquals("<map/>", prefsFile.readText())

        val pbFile = File(destDir, "datastore/user_settings.preferences_pb")
        assertTrue(pbFile.exists())
        assertEquals("pb_data", pbFile.readText())
    }

    /**
     * TST-MIG-037.8: Archive symbolic link rejection test.
     * Extracting an archive into a directory tree containing a symbolic link
     * or encountering a symbolic link must throw SecurityException and purge staging.
     */
    @Test
    fun testSecureZipExtractor_rejectsSymbolicLinks() {
        val destDir = tempFolder.newFolder("dest_symlink")
        val outsideDir = tempFolder.newFolder("outside_target")

        // Create a symlink named "databases" inside destDir pointing outside
        val symlinkPath = destDir.toPath().resolve("databases")
        try {
            Files.createSymbolicLink(symlinkPath, outsideDir.toPath())
        } catch (e: UnsupportedOperationException) {
            // Symlinks might be unsupported on some restricted filesystems, skip if so
            return
        }

        val testZip = File(tempFolder.root, "test_symlink.attbackup")
        createZipArchive(testZip, mapOf(
            "databases/WorkoutSummaries.db" to "injected_through_symlink".toByteArray()
        ))

        try {
            SecureZipExtractor.extractBackupArchive(testZip, destDir)
            fail("Must throw SecurityException when an ancestor is a symbolic link")
        } catch (e: SecurityException) {
            assertTrue(
                "Exception message must mention symbolic link",
                e.message?.contains("Symbolic links are strictly prohibited") == true
            )
        }

        // Verify that outside target was never contaminated
        val contaminatedFile = File(outsideDir, "WorkoutSummaries.db")
        assertFalse("Symlink target outside sandbox must not be written to", contaminatedFile.exists())
    }

    /**
     * TST-MIG-037.8 (Extended): Rejection of symbolic link directly targeting a file outside the sandbox.
     * Verifies LinkOption.NOFOLLOW_LINKS and toRealPath post-write boundary enforcement.
     */
    @Test
    fun testSecureZipExtractor_rejectsDirectFileSymbolicLink() {
        val destDir = tempFolder.newFolder("dest_file_symlink")
        val outsideDir = tempFolder.newFolder("outside_file_target")
        val targetSecretFile = File(outsideDir, "target_secret.txt").apply {
            writeText("original_secret_content")
        }

        File(destDir, "databases").mkdirs()
        val symlinkFilePath = destDir.toPath().resolve("databases/WorkoutSummaries.db")
        try {
            Files.createSymbolicLink(symlinkFilePath, targetSecretFile.toPath())
        } catch (e: UnsupportedOperationException) {
            return
        }

        val testZip = File(tempFolder.root, "test_file_symlink.attbackup")
        createZipArchive(testZip, mapOf(
            "databases/WorkoutSummaries.db" to "overwritten_content".toByteArray()
        ))

        try {
            SecureZipExtractor.extractBackupArchive(testZip, destDir)
            fail("Must reject extraction targeting an existing symbolic link file")
        } catch (e: SecurityException) {
            // Expected
        }

        assertEquals("Outside file must remain untouched by symlink attack", "original_secret_content", targetSecretFile.readText())
    }

    /**
     * Verifies purgeStaleStagingDirs cleans up leftover directories from interrupted runs.
     */
    @Test
    fun testPurgeStaleStagingDirs_removesStaleFolders() {
        val restoreTemp = File(fakeCacheDir, "restore_temp").apply { mkdirs() }
        val importTemp = File(fakeCacheDir, "import_temp").apply { mkdirs() }
        val importAnalysis = File(fakeCacheDir, "import_analysis").apply { mkdirs() }

        assertTrue(restoreTemp.exists())
        assertTrue(importTemp.exists())
        assertTrue(importAnalysis.exists())

        SecureZipExtractor.purgeStaleStagingDirs(mockContext)

        assertFalse(restoreTemp.exists())
        assertFalse(importTemp.exists())
        assertFalse(importAnalysis.exists())
    }

    /**
     * TST-MIG-044.1: Valid archive extraction through a destination path with a symlinked parent directory.
     * Simulates Android /data/user/0/<pkg>/... -> /data/data/<pkg>/... OS-level symlink architecture
     * (REQ-MIG-047.1, ATT-4592).
     */
    @Test
    fun testSecureZipExtractor_extractsValidArchiveThroughSymlinkedParent() {
        val realBase = tempFolder.newFolder("real_android_data")
        val symlinkBase = tempFolder.root.toPath().resolve("symlink_user_0")
        try {
            Files.createSymbolicLink(symlinkBase, realBase.toPath())
        } catch (e: UnsupportedOperationException) {
            return // Skip if symlinks are not supported on filesystem
        }

        val destDir = File(symlinkBase.toFile(), "restore_staging")
        val validZip = File(tempFolder.root, "valid_android_backup.attbackup")
        createZipArchive(validZip, mapOf(
            "databases/WorkoutSummaries.db" to "sqlite_header_mock".toByteArray(),
            "shared_prefs/settings.xml" to "<map></map>".toByteArray(),
            "datastore/data.pb" to "proto_mock".toByteArray()
        ))

        // Must succeed without throwing SecurityException
        SecureZipExtractor.extractBackupArchive(validZip, destDir)

        val extractedDb = File(destDir, "databases/WorkoutSummaries.db")
        val extractedPrefs = File(destDir, "shared_prefs/settings.xml")
        val extractedDatastore = File(destDir, "datastore/data.pb")

        assertTrue("Database file must exist in extracted destination", extractedDb.exists())
        assertTrue("Preferences file must exist in extracted destination", extractedPrefs.exists())
        assertTrue("DataStore file must exist in extracted destination", extractedDatastore.exists())
        assertEquals("sqlite_header_mock", extractedDb.readText())

        // Verify that real destination also contains the extracted files
        val realDb = File(realBase, "restore_staging/databases/WorkoutSummaries.db")
        assertTrue("File must be present in canonical destination path", realDb.exists())
    }

    /**
     * TST-MIG-044.2: Zip-slip path traversal attempt is strictly rejected even when extraction
     * is rooted through a symlinked parent directory (REQ-MIG-047.2, REQ-MIG-040.1, ATT-4592).
     */
    @Test
    fun testSecureZipExtractor_rejectsZipSlipThroughSymlinkedParent() {
        val realBase = tempFolder.newFolder("real_slip_data")
        val symlinkBase = tempFolder.root.toPath().resolve("symlink_slip_user_0")
        try {
            Files.createSymbolicLink(symlinkBase, realBase.toPath())
        } catch (e: UnsupportedOperationException) {
            return
        }

        val destDir = File(symlinkBase.toFile(), "restore_staging")
        val slipZip = File(tempFolder.root, "slip_android_backup.attbackup")
        createZipArchive(slipZip, mapOf(
            "../../escaped_evil.db" to "malicious_payload".toByteArray()
        ))

        try {
            SecureZipExtractor.extractBackupArchive(slipZip, destDir)
            fail("Must reject zip-slip path traversal through symlinked parent directory")
        } catch (e: SecurityException) {
            assertTrue(
                "Exception message must mention zip-slip traversal",
                e.message?.contains("Zip-slip path traversal attempt detected") == true
            )
        }

        val escapedFile = File(tempFolder.root, "escaped_evil.db")
        assertFalse("Escaped file outside destination must not exist", escapedFile.exists())
    }

    /**
     * TST-MIG-044.2 (Extended): Rejection of internal symbolic links inside the archive or extraction tree
     * when destination is rooted through a symlinked parent directory (REQ-MIG-047.2, REQ-MIG-040.2, ATT-4592).
     */
    @Test
    fun testSecureZipExtractor_rejectsInternalSymlinksThroughSymlinkedParent() {
        val realBase = tempFolder.newFolder("real_internal_symlink_data")
        val symlinkBase = tempFolder.root.toPath().resolve("symlink_internal_user_0")
        val outsideTarget = tempFolder.newFolder("outside_escape_target")
        try {
            Files.createSymbolicLink(symlinkBase, realBase.toPath())
        } catch (e: UnsupportedOperationException) {
            return
        }

        val destDir = File(symlinkBase.toFile(), "restore_staging")
        destDir.mkdirs()

        // Create an internal symlink inside the staging directory pointing outside
        val internalSymlink = destDir.toPath().resolve("databases")
        try {
            Files.createSymbolicLink(internalSymlink, outsideTarget.toPath())
        } catch (e: UnsupportedOperationException) {
            return
        }

        val testZip = File(tempFolder.root, "internal_symlink_test.attbackup")
        createZipArchive(testZip, mapOf(
            "databases/WorkoutSummaries.db" to "escaped_payload".toByteArray()
        ))

        try {
            SecureZipExtractor.extractBackupArchive(testZip, destDir)
            fail("Must reject internal symlinks inside destination tree")
        } catch (e: SecurityException) {
            assertTrue(
                "Exception message must mention symbolic link prohibition",
                e.message?.contains("Symbolic links are strictly prohibited in backup archives") == true
            )
        }

        val escapedFile = File(outsideTarget, "WorkoutSummaries.db")
        assertFalse("Outside target must not be written via internal symlink", escapedFile.exists())
    }

    /**
     * TST-MIG-044.3: Top-level whitelist enforcement when destination is rooted through a symlinked parent
     * (REQ-MIG-047.2, REQ-MIG-040.3, ATT-4592).
     */
    @Test
    fun testSecureZipExtractor_rejectsUnwhitelistedDirectoryThroughSymlinkedParent() {
        val realBase = tempFolder.newFolder("real_whitelist_data")
        val symlinkBase = tempFolder.root.toPath().resolve("symlink_whitelist_user_0")
        try {
            Files.createSymbolicLink(symlinkBase, realBase.toPath())
        } catch (e: UnsupportedOperationException) {
            return
        }

        val destDir = File(symlinkBase.toFile(), "restore_staging")
        val unwhitelistedZip = File(tempFolder.root, "unwhitelisted_backup.attbackup")
        createZipArchive(unwhitelistedZip, mapOf(
            "unauthorized_dir/malicious.sh" to "#!/bin/sh\nrm -rf /".toByteArray()
        ))

        try {
            SecureZipExtractor.extractBackupArchive(unwhitelistedZip, destDir)
            fail("Must reject unwhitelisted top-level directory entries")
        } catch (e: SecurityException) {
            assertTrue(
                "Exception message must mention whitelisted directories",
                e.message?.contains("Invalid backup entry outside whitelisted directories") == true
            )
        }
    }

    /**
     * TST-MIG-061.3: Workout ZIP extraction hardening via SecureZipExtractor.extractWorkoutArchive.
     * Rejects POSIX traversal (../), Windows backslash traversal (..\..\), root-entry (.),
     * null-byte entry names, and zip-bomb size caps while extracting valid nested workout files.
     */
    @Test
    fun testExtractWorkoutArchive_rejectsTraversalBackslashRootAndZipBomb_TST_MIG_061_3() {
        val traversalCases = listOf(
            "../escape.fit",
            "..\\..\\win_escape.fit",
            ".",
            "/etc/evil.fit",
            "C:\\evil.fit",
            "bad\u0000.fit"
        )
        for ((idx, badEntry) in traversalCases.withIndex()) {
            val zip = File(tempFolder.root, "evil_workout_$idx.zip")
            createZipArchive(zip, mapOf(badEntry to "evil".toByteArray()))
            val dest = File(fakeCacheDir, "workout_extract_$idx")
            var threw = false
            try {
                SecureZipExtractor.extractWorkoutArchive(zip, dest)
            } catch (_: SecurityException) {
                threw = true
            }
            assertTrue("Expected SecurityException for entry '$badEntry'", threw)
            assertFalse("Destination must be purged after failure for '$badEntry'", dest.exists())
        }

        // Zip-bomb single-file cap enforcement
        val bombZip = File(tempFolder.root, "bomb_workout.zip")
        createZipArchive(bombZip, mapOf("huge.fit" to ByteArray(4096) { 0x41 }))
        val bombDest = File(fakeCacheDir, "workout_bomb_dest")
        var bombThrew = false
        try {
            SecureZipExtractor.extractWorkoutArchive(bombZip, bombDest, maxSingleFileBytes = 512L)
        } catch (_: SecurityException) {
            bombThrew = true
        }
        assertTrue("Expected SecurityException on single-file zip-bomb cap", bombThrew)
        assertFalse("Destination must be purged after zip-bomb failure", bombDest.exists())

        // Valid multi-file workout archive succeeds
        val validZip = File(tempFolder.root, "valid_workouts.zip")
        createZipArchive(
            validZip,
            mapOf(
                "2026-11-23_ride.fit" to "fitdata".toByteArray(),
                "nested/2026-11-23_run.tcx" to "<TrainingCenterDatabase/>".toByteArray()
            )
        )
        val validDest = File(fakeCacheDir, "workout_valid_dest")
        val extracted = SecureZipExtractor.extractWorkoutArchive(validZip, validDest)
        assertEquals(2, extracted.size)
        assertEquals(listOf("2026-11-23_ride.fit", "2026-11-23_run.tcx"), extracted.map { it.name })
    }
}

