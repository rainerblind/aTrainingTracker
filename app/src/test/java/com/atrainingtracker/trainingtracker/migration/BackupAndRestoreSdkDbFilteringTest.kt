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
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.trainingtracker.database.ClimbsDbHelper
import com.atrainingtracker.trainingtracker.database.ElevationCacheDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Robolectric real-SQLite regression tests for `REQ-MIG-069` (`ATT-10678`):
 * - App-owned database allowlist & third-party SDK DB/sidecar exclusion in `BackupManager` (`TST-MIG-069.1`)
 * - Backward-compatible legacy `.attbackup` restore skipping & purging known SDK DBs/sidecars (`TST-MIG-069.2`)
 * - Fail-closed rejection of unknown/malicious `.db`, SDK-only archives, and forward-version DBs (`TST-MIG-069.3`)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupAndRestoreSdkDbFilteringTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var originalRestarter: (Context) -> Unit
    private var restartCount = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalRestarter = MigrationEngine.appRestarter
        restartCount = 0
        MigrationEngine.appRestarter = { restartCount++ }
        cleanupSandbox()
    }

    @After
    fun tearDown() {
        MigrationEngine.appRestarter = originalRestarter
        cleanupSandbox()
    }

    private fun cleanupSandbox() {
        val dataDir = File(context.applicationInfo.dataDir)
        File(dataDir, "databases").deleteRecursively()
        File(dataDir, "shared_prefs").deleteRecursively()
        File(dataDir, "restore_staging").deleteRecursively()
        File(dataDir, "backup_rollback").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        File(context.filesDir, "datastore").deleteRecursively()
        RestoreJournalManager.clearJournal(context)
    }

    private fun createSqliteDb(file: File, version: Int, sentinelValue: String) {
        file.parentFile?.mkdirs()
        val db = context.openOrCreateDatabase(file.absolutePath, Context.MODE_PRIVATE, null)
        try {
            db.version = version
            db.execSQL("CREATE TABLE IF NOT EXISTS sentinel (_id INTEGER PRIMARY KEY, label TEXT);")
            db.insert("sentinel", null, ContentValues().apply { put("label", sentinelValue) })
        } finally {
            db.close()
        }
    }

    private fun readSentinel(file: File): String? {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT label FROM sentinel LIMIT 1;", null).use { c ->
                return if (c.moveToFirst()) c.getString(0) else null
            }
        }
    }

    private fun writeBackupZip(targetZip: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip))).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    @Test
    @Tst("TST-MIG-069.1")
    fun createBackup_packsRegisteredAppDbsAndExcludesThirdPartySdkDbsAndSidecars() {
        val databasesDir = File(context.applicationInfo.dataDir, "databases").apply { mkdirs() }

        createSqliteDb(File(databasesDir, WorkoutSummariesDbHelper.DB_NAME), 1, "ws_live")

        // Create registered Climbs.db with uncheckpointed WAL row
        val climbsDb = context.openOrCreateDatabase(ClimbsDbHelper.DATABASE_NAME, Context.MODE_PRIVATE, null)
        climbsDb.enableWriteAheadLogging()
        climbsDb.rawQuery("PRAGMA wal_autocheckpoint = 0;", null).use { it.moveToFirst() }
        climbsDb.execSQL("CREATE TABLE IF NOT EXISTS sentinel (_id INTEGER PRIMARY KEY, label TEXT);")
        climbsDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
        climbsDb.insert("sentinel", null, ContentValues().apply { put("label", "climbs_wal_row") })

        // Seed third-party SDK databases, sidecars, and an unknown stray .db
        createSqliteDb(File(databasesDir, "google_app_measurement_local.db"), 1, "sdk_meas")
        File(databasesDir, "google_app_measurement_local.db-wal").writeBytes(ByteArray(4096) { 0x11 })
        File(databasesDir, "google_app_measurement_local.db-shm").writeBytes(ByteArray(1024) { 0x22 })
        File(databasesDir, "google_app_measurement_local.db-journal").writeBytes(ByteArray(512) { 0x33 })
        createSqliteDb(File(databasesDir, "ue3.db"), 1, "sdk_maps")
        File(databasesDir, "ue3.db-wal").writeBytes(ByteArray(2048) { 0x44 })
        File(databasesDir, "ue3.db-journal").writeBytes(ByteArray(512) { 0x55 })
        File(databasesDir, "androidx.work.workdb").writeBytes(ByteArray(8192) { 0x66 })
        File(databasesDir, "androidx.work.workdb-wal").writeBytes(ByteArray(4096) { 0x77 })
        File(databasesDir, "androidx.work.workdb-shm").writeBytes(ByteArray(1024) { 0x78 })
        File(databasesDir, "com.google.android.datatransport.events").writeBytes(ByteArray(4096) { 0x79 })
        File(databasesDir, "com.google.android.datatransport.events-wal").writeBytes(ByteArray(2048) { 0x7A })
        createSqliteDb(File(databasesDir, "stray_unknown.db"), 1, "unknown")

        try {
            // calculateTotalDatabaseSize must count strictly registered app DBs and their -wal companions
            val expectedSize = listOf(
                File(databasesDir, WorkoutSummariesDbHelper.DB_NAME),
                File(databasesDir, "${WorkoutSummariesDbHelper.DB_NAME}-wal"),
                File(databasesDir, ClimbsDbHelper.DATABASE_NAME),
                File(databasesDir, "${ClimbsDbHelper.DATABASE_NAME}-wal")
            ).filter { it.isFile }.sumOf { it.length() }
            assertEquals(
                "calculateTotalDatabaseSize must exclude third-party SDK and unknown databases",
                expectedSize,
                BackupManager.calculateTotalDatabaseSize(context)
            )

            val archive = BackupManager.createBackup(context)
            assertNotNull("Backup creation must succeed when SDK DBs exist alongside app DBs", archive)

            ZipFile(archive!!).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.toSet()
                assertTrue("Archive must include WorkoutSummaries.db", names.contains("databases/${WorkoutSummariesDbHelper.DB_NAME}"))
                assertTrue("Archive must include Climbs.db", names.contains("databases/${ClimbsDbHelper.DATABASE_NAME}"))
                assertFalse("Archive must exclude google_app_measurement_local.db*", names.any { it.contains("google_app_measurement") })
                assertFalse("Archive must exclude ue3.db*", names.any { it.contains("ue3") })
                assertFalse("Archive must exclude androidx.work.workdb*", names.any { it.contains("workdb") })
                assertFalse("Archive must exclude datatransport.events*", names.any { it.contains("datatransport") })
                assertFalse("Archive must exclude unrecognized stray_unknown.db", names.any { it.contains("stray_unknown") })
                assertFalse("Archive must exclude -shm sidecars", names.any { it.endsWith("-shm") })
                assertFalse("Archive must exclude -journal sidecars", names.any { it.endsWith("-journal") })

                // Confirm uncheckpointed Climbs.db WAL row survived
                val extractedClimbs = File(tempFolder.root, "extracted_climbs.db")
                zip.getInputStream(zip.getEntry("databases/${ClimbsDbHelper.DATABASE_NAME}")).use { input ->
                    extractedClimbs.outputStream().use { out -> input.copyTo(out) }
                }
                assertEquals("climbs_wal_row", readSentinel(extractedClimbs))
            }
        } finally {
            climbsDb.close()
        }
    }

    @Test
    @Tst("TST-MIG-069.1")
    fun snapshotDatabasesViaFallback_api26To29_includesOnlyRegisteredAppDbsAndNonEmptyAppWal() {
        val databasesDir = File(context.applicationInfo.dataDir, "databases").apply { mkdirs() }
        createSqliteDb(File(databasesDir, WorkoutSummariesDbHelper.DB_NAME), 1, "ws_fb")
        File(databasesDir, "${WorkoutSummariesDbHelper.DB_NAME}-wal").writeBytes(ByteArray(0))
        createSqliteDb(File(databasesDir, ElevationCacheDbHelper.DB_NAME), 1, "elev_fb")
        File(databasesDir, "${ElevationCacheDbHelper.DB_NAME}-wal").writeBytes(ByteArray(128) { 0x10 })

        // Third-party SDK & unknown DBs and their -wal sidecars
        createSqliteDb(File(databasesDir, "google_app_measurement_local.db"), 1, "sdk")
        File(databasesDir, "google_app_measurement_local.db-wal").writeBytes(ByteArray(512) { 0x11 })
        createSqliteDb(File(databasesDir, "ue3.db"), 1, "sdk")
        File(databasesDir, "ue3.db-wal").writeBytes(ByteArray(512) { 0x12 })
        File(databasesDir, "androidx.work.workdb-wal").writeBytes(ByteArray(512) { 0x13 })
        File(databasesDir, "com.google.android.datatransport.events-wal").writeBytes(ByteArray(512) { 0x14 })
        createSqliteDb(File(databasesDir, "stray_unknown.db"), 1, "unknown")
        File(databasesDir, "stray_unknown.db-wal").writeBytes(ByteArray(512) { 0x15 })

        val stagingDir = tempFolder.newFolder("fallback_staging")
        BackupManager.snapshotDatabasesViaFallback(context, stagingDir)

        val stagedNames = stagingDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(
            setOf(
                WorkoutSummariesDbHelper.DB_NAME,
                ElevationCacheDbHelper.DB_NAME,
                "${ElevationCacheDbHelper.DB_NAME}-wal"
            ),
            stagedNames
        )
    }

    @Test
    @Tst("TST-MIG-069.2")
    fun performFullRestore_legacyArchiveWithValidAndCorruptThirdPartySdkDbsAndSidecars_restoresCleanlyAndPurgesSdkArtifacts() {
        val liveDbDir = File(context.applicationInfo.dataDir, "databases").apply { mkdirs() }
        createSqliteDb(File(liveDbDir, WorkoutSummariesDbHelper.DB_NAME), 1, "before_restore")

        // Build source DB fixtures for legacy archives
        val wsSource = File(tempFolder.root, "src_ws.db").also { createSqliteDb(it, 1, "restored_workout_42") }
        val devSource = File(tempFolder.root, "src_dev.db").also { createSqliteDb(it, 1, "restored_device_7") }
        val measSource = File(tempFolder.root, "src_meas.db").also { createSqliteDb(it, 1, "legacy_meas") }
        val ue3Source = File(tempFolder.root, "src_ue3.db").also { createSqliteDb(it, 1, "legacy_ue3") }

        // 1. Legacy archive with valid SDK DBs + all sidecars + extensionless WorkManager/DataTransport DBs
        val legacyValidArchive = File(tempFolder.root, "legacy_valid_sdk.attbackup")
        writeBackupZip(
            legacyValidArchive,
            mapOf(
                "databases/${WorkoutSummariesDbHelper.DB_NAME}" to wsSource.readBytes(),
                "databases/${DevicesDbHelper.DB_NAME}" to devSource.readBytes(),
                "databases/google_app_measurement_local.db" to measSource.readBytes(),
                "databases/google_app_measurement_local.db-wal" to ByteArray(256) { 0x01 },
                "databases/google_app_measurement_local.db-shm" to ByteArray(128) { 0x02 },
                "databases/google_app_measurement_local.db-journal" to ByteArray(128) { 0x03 },
                "databases/ue3.db" to ue3Source.readBytes(),
                "databases/ue3.db-wal" to ByteArray(256) { 0x04 },
                "databases/androidx.work.workdb" to ByteArray(256) { 0x05 },
                "databases/androidx.work.workdb-wal" to ByteArray(128) { 0x06 },
                "databases/androidx.work.workdb-shm" to ByteArray(64) { 0x07 },
                "databases/com.google.android.datatransport.events" to ByteArray(256) { 0x08 },
                "databases/com.google.android.datatransport.events-wal" to ByteArray(128) { 0x09 }
            )
        )

        // Verify validateBackupArchive is read-only and returns Valid
        val readOnlyStage = tempFolder.newFolder("readonly_stage_valid")
        SecureZipExtractor.extractBackupArchive(legacyValidArchive, readOnlyStage)
        val validation1 = MigrationEngine.validateBackupArchive(readOnlyStage)
        assertTrue("Legacy archive with valid SDK DBs must validate cleanly: $validation1", validation1 is MigrationEngine.ValidationResult.Valid)
        assertTrue(
            "validateBackupArchive must remain read-only and not delete staged files",
            File(readOnlyStage, "databases/google_app_measurement_local.db").exists()
        )

        // Perform full restore and assert live databases/ has ONLY restored app DBs
        assertTrue("Legacy restore with valid SDK DBs must succeed", MigrationEngine.performFullRestore(context, legacyValidArchive))
        assertEquals(1, restartCount)
        assertEquals("restored_workout_42", readSentinel(File(liveDbDir, WorkoutSummariesDbHelper.DB_NAME)))
        assertEquals("restored_device_7", readSentinel(File(liveDbDir, DevicesDbHelper.DB_NAME)))
        val liveNames1 = liveDbDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(setOf(WorkoutSummariesDbHelper.DB_NAME, DevicesDbHelper.DB_NAME), liveNames1)

        // 2. Legacy archive with 0-byte google_app_measurement_local.db + corrupt ue3.db + sidecars + extensionless SDK DBs
        val wsSource2 = File(tempFolder.root, "src_ws2.db").also { createSqliteDb(it, 1, "restored_corrupt_sdk_case") }
        val legacyCorruptSdkArchive = File(tempFolder.root, "legacy_corrupt_sdk.attbackup")
        writeBackupZip(
            legacyCorruptSdkArchive,
            mapOf(
                "databases/${WorkoutSummariesDbHelper.DB_NAME}" to wsSource2.readBytes(),
                "databases/google_app_measurement_local.db" to ByteArray(0),
                "databases/google_app_measurement_local.db-wal" to ByteArray(64) { 0x21 },
                "databases/google_app_measurement_local.db-shm" to ByteArray(64) { 0x22 },
                "databases/ue3.db" to "NOT_A_VALID_SQLITE_HEADER_CORRUPT_SDK_BYTES".toByteArray(),
                "databases/ue3.db-wal" to ByteArray(64) { 0x23 },
                "databases/androidx.work.workdb" to "CORRUPT_WORKDB".toByteArray(),
                "databases/com.google.android.datatransport.events" to "CORRUPT_TRANSPORT".toByteArray()
            )
        )

        val readOnlyStage2 = tempFolder.newFolder("readonly_stage_corrupt_sdk")
        SecureZipExtractor.extractBackupArchive(legacyCorruptSdkArchive, readOnlyStage2)
        val validation2 = MigrationEngine.validateBackupArchive(readOnlyStage2)
        assertTrue("0-byte / corrupt known SDK DBs must be skipped during pre-validation: $validation2", validation2 is MigrationEngine.ValidationResult.Valid)

        assertTrue("Legacy restore with 0-byte/corrupt SDK DBs must succeed", MigrationEngine.performFullRestore(context, legacyCorruptSdkArchive))
        assertEquals(2, restartCount)
        assertEquals("restored_corrupt_sdk_case", readSentinel(File(liveDbDir, WorkoutSummariesDbHelper.DB_NAME)))
        val liveNames2 = liveDbDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(setOf(WorkoutSummariesDbHelper.DB_NAME), liveNames2)
    }

    @Test
    @Tst("TST-MIG-069.3")
    fun schemaRegistryAndRestore_failClosedForUnknownMaliciousSdkOnlyAndForwardVersionArchives() {
        // 1. DatabaseSchemaRegistry exact-match & fail-closed contract checks
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("google_app_measurement_local.db"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("ue3.db"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("androidx.work.workdb"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("com.google.android.datatransport.events"))
        assertFalse("Unknown DB must not match SDK allowlist", DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("malicious.db"))
        assertFalse("Wildcard-like google_* DB must not match SDK allowlist", DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase("google_custom_evil.db"))
        assertFalse("App DB must not match SDK allowlist", DatabaseSchemaRegistry.isKnownThirdPartySdkDatabase(WorkoutSummariesDbHelper.DB_NAME))

        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("google_app_measurement_local.db-wal"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("ue3.db-shm"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("ue3.db-journal"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("androidx.work.workdb-wal"))
        assertTrue(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("com.google.android.datatransport.events-wal"))
        assertFalse(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("${WorkoutSummariesDbHelper.DB_NAME}-wal"))
        assertFalse(DatabaseSchemaRegistry.isKnownThirdPartySdkDatabaseArtifact("malicious.db-wal"))

        assertFalse("SDK DBs must stay fail-closed in isVersionSupported", DatabaseSchemaRegistry.isVersionSupported("google_app_measurement_local.db", 1))
        assertFalse("SDK DBs must stay fail-closed in isVersionSupported", DatabaseSchemaRegistry.isVersionSupported("ue3.db", 1))
        assertFalse("Unknown DB must stay fail-closed", DatabaseSchemaRegistry.isVersionSupported("malicious.db", 1))
        assertFalse("Negative version must stay fail-closed", DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, -1))
        assertFalse("Forward version must stay fail-closed", DatabaseSchemaRegistry.isVersionSupported(WorkoutSummariesDbHelper.DB_NAME, WorkoutSummariesDbHelper.DB_VERSION + 1))
        assertNull(DatabaseSchemaRegistry.getMaxSupportedVersion("google_app_measurement_local.db"))
        assertNull(DatabaseSchemaRegistry.getMaxSupportedVersion("ue3.db"))
        assertFalse(DatabaseSchemaRegistry.getSupportedDatabases().contains("google_app_measurement_local.db"))
        assertFalse(DatabaseSchemaRegistry.getSupportedDatabases().contains("ue3.db"))

        // Seed live original DB to verify zero mutation on rejected restores
        val liveDbDir = File(context.applicationInfo.dataDir, "databases").apply { mkdirs() }
        createSqliteDb(File(liveDbDir, WorkoutSummariesDbHelper.DB_NAME), 1, "live_original_data")

        val wsValid = File(tempFolder.root, "ws_ok.db").also { createSqliteDb(it, 1, "injected") }
        val maliciousDb = File(tempFolder.root, "malicious.db").also { createSqliteDb(it, 1, "evil") }
        val wsFuture = File(tempFolder.root, "ws_future.db").also {
            createSqliteDb(it, WorkoutSummariesDbHelper.DB_VERSION + 1, "future_v")
        }
        val sdkMeas = File(tempFolder.root, "sdk_only_meas.db").also { createSqliteDb(it, 1, "sdk") }

        // 2a. Unrecognized malicious.db must be rejected fail-closed
        val maliciousZip = File(tempFolder.root, "malicious_archive.attbackup")
        writeBackupZip(
            maliciousZip,
            mapOf(
                "databases/${WorkoutSummariesDbHelper.DB_NAME}" to wsValid.readBytes(),
                "databases/malicious.db" to maliciousDb.readBytes()
            )
        )
        val stageMalicious = tempFolder.newFolder("stage_malicious")
        SecureZipExtractor.extractBackupArchive(maliciousZip, stageMalicious)
        val maliciousValidation = MigrationEngine.validateBackupArchive(stageMalicious)
        assertTrue(maliciousValidation is MigrationEngine.ValidationResult.Invalid)
        assertTrue((maliciousValidation as MigrationEngine.ValidationResult.Invalid).reason.contains("malicious.db"))
        assertFalse("Archive with malicious.db must fail restore", MigrationEngine.performFullRestore(context, maliciousZip))

        // 2b. SDK-only archive missing WorkoutSummaries.db must be rejected fail-closed
        val sdkOnlyZip = File(tempFolder.root, "sdk_only.attbackup")
        writeBackupZip(
            sdkOnlyZip,
            mapOf(
                "databases/google_app_measurement_local.db" to sdkMeas.readBytes(),
                "databases/ue3.db" to sdkMeas.readBytes()
            )
        )
        val stageSdkOnly = tempFolder.newFolder("stage_sdk_only")
        SecureZipExtractor.extractBackupArchive(sdkOnlyZip, stageSdkOnly)
        val sdkOnlyValidation = MigrationEngine.validateBackupArchive(stageSdkOnly)
        assertTrue(sdkOnlyValidation is MigrationEngine.ValidationResult.Invalid)
        assertEquals(
            R.string.backup_restore_error_missing_databases,
            (sdkOnlyValidation as MigrationEngine.ValidationResult.Invalid).messageResId
        )
        assertFalse("SDK-only archive must fail restore", MigrationEngine.performFullRestore(context, sdkOnlyZip))

        // 2c. Forward-version app DB must still be rejected fail-closed
        val futureZip = File(tempFolder.root, "future_version.attbackup")
        writeBackupZip(
            futureZip,
            mapOf("databases/${WorkoutSummariesDbHelper.DB_NAME}" to wsFuture.readBytes())
        )
        val stageFuture = tempFolder.newFolder("stage_future")
        SecureZipExtractor.extractBackupArchive(futureZip, stageFuture)
        val futureValidation = MigrationEngine.validateBackupArchive(stageFuture)
        assertTrue(futureValidation is MigrationEngine.ValidationResult.Invalid)
        assertEquals(
            R.string.backup_restore_error_schema_downgrade,
            (futureValidation as MigrationEngine.ValidationResult.Invalid).messageResId
        )
        assertFalse("Forward-version app DB must fail restore", MigrationEngine.performFullRestore(context, futureZip))

        // Live database remained completely untouched and restart was never called
        assertEquals("live_original_data", readSentinel(File(liveDbDir, WorkoutSummariesDbHelper.DB_NAME)))
        assertEquals(0, restartCount)
    }
}
