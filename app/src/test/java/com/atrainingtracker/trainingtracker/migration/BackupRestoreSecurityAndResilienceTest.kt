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

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.oauth.DbxCredential
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Security, concurrency, locale, cancellation, and temp-file cleanup regression tests for
 * [SecureZipExtractor.sanitizeDriveFileName] and [BackupRestoreViewModel] (`REQ-MIG-067`, `TST-MIG-067`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreSecurityAndResilienceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockApp: Application
    private lateinit var mockContext: Context
    private lateinit var mockResolver: ContentResolver
    private lateinit var cacheDir: File
    private lateinit var filesDir: File
    private lateinit var databasesDir: File
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        cacheDir = tempFolder.newFolder("cache")
        filesDir = tempFolder.newFolder("files")
        databasesDir = tempFolder.newFolder("databases")

        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockApp = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        mockResolver = mockk(relaxed = true)
        every { mockApp.cacheDir } returns cacheDir
        every { mockContext.cacheDir } returns cacheDir
        every { mockApp.filesDir } returns filesDir
        every { mockContext.filesDir } returns filesDir
        every { mockApp.applicationContext } returns mockApp
        every { mockContext.applicationContext } returns mockApp
        every { mockContext.contentResolver } returns mockResolver
        every { mockContext.packageName } returns "com.atrainingtracker.debug"

        every { mockContext.getString(R.string.migration_status_preparing_backup) } returns "Preparing backup..."
        every { mockContext.getString(R.string.migration_error_create_backup_failed) } returns "Failed to create backup"
        every { mockContext.getString(R.string.migration_status_downloading_dropbox) } returns "Downloading from Dropbox..."
        every { mockContext.getString(R.string.migration_error_dropbox_download_failed) } returns "Failed to download from Dropbox"
        every { mockContext.getString(R.string.migration_status_downloading_google_drive) } returns "Downloading from Google Drive..."
        every { mockContext.getString(R.string.migration_error_google_drive_download_failed) } returns "Failed to download from Google Drive"
        every { mockContext.getString(R.string.migration_status_processing_backup) } returns "Processing backup file..."
        every { mockContext.getString(R.string.restore_failed) } returns "Restore failed"
        every { mockContext.getString(R.string.migration_error_process_backup_failed, *anyVararg()) } answers {
            "Failed to process backup file: ${secondArg<Array<Any>>()[0]}"
        }
        every { mockContext.getString(R.string.import_fit_progress, *anyVararg()) } returns "Importing FIT"
        every { mockContext.getString(R.string.import_workout_files_progress, *anyVararg()) } returns "Importing"
        every { mockContext.getString(R.string.import_fit_summary_success, *anyVararg()) } answers {
            val a = secondArg<Array<Any>>()
            "ok:${a[0]}:${a[1]}"
        }
        every { mockContext.getString(R.string.import_fit_summary_with_errors, *anyVararg()) } answers {
            val a = secondArg<Array<Any>>()
            "err:${a[0]}:${a[1]}:${a[2]}"
        }

        SettingsDataStore.setInstanceForTesting(
            SettingsDataStore.createForTesting(mockApp, InMemoryPreferencesDataStore())
        )
        TuningPreferencesDataStore.setInstanceForTesting(
            TuningPreferencesDataStore.createForTesting(mockApp, dataStoreOverride = InMemoryPreferencesDataStore())
        )

        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        every { mockPrefs.getString("backup_interval_days", any()) } returns "1"
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns mockPrefs

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.uploadImportedWorkoutsToStrava() } returns false
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.uploadToGoogleDrive() } returns true
        every { TrainingApplication.getGoogleDriveAuthToken() } returns "valid-token"
        every { TrainingApplication.getClusterTolEndpoints() } returns 100f
        every { TrainingApplication.getClusterTolApex() } returns 100f
        every { TrainingApplication.getClusterTolDistance() } returns 100f
        every { TrainingApplication.getClusterTolAltitudePos() } returns 100f
        every { TrainingApplication.useSportTypeForClustering() } returns false
        every { TrainingApplication.useAltitudePosForClustering() } returns false
        every { TrainingApplication.getClusterScoreThreshold() } returns 0.5f
        every { TrainingApplication.askOnNewClusterDuringImport() } returns false
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    @Tst("TST-MIG-067.1")
    fun sanitizeDriveFileName_rejectsControlCharsDrivePrefixAndSymlinks_whileAllowingIsoTimestamps() {
        val workerDir = File(cacheDir, "worker").apply { mkdirs() }
        val rejected = listOf(
            "../databases/WorkoutSummaries.db",
            "bad\nname.fit",
            "bad\rname.fit",
            "bad\tname.fit",
            "bad\u0000.fit",
            "bad\u007F.fit",
            "C:evil.fit",
            "z:evil.fit"
        )
        rejected.forEach { bad ->
            try {
                SecureZipExtractor.sanitizeDriveFileName(bad, workerDir)
                fail("Expected SecurityException for '$bad'")
            } catch (_: SecurityException) {
                // expected
            }
        }

        // ISO timestamp colons MUST remain allowed
        val isoFile = SecureZipExtractor.sanitizeDriveFileName("2026-12-12T10:30:00.fit", workerDir)
        assertEquals("2026-12-12T10:30:00.fit", isoFile.name)

        // Existing and dangling symlinks inside workerDir MUST be rejected
        val outsideTarget = File(databasesDir, "secret.db").apply { writeText("secret") }
        val existingLink = File(workerDir, "existing_link.fit").toPath()
        Files.createSymbolicLink(existingLink, outsideTarget.toPath())
        try {
            SecureZipExtractor.sanitizeDriveFileName("existing_link.fit", workerDir)
            fail("Expected SecurityException for existing symlink")
        } catch (_: SecurityException) {
            // expected
        }

        val danglingLink = File(workerDir, "dangling_link.fit").toPath()
        Files.createSymbolicLink(danglingLink, File(databasesDir, "nonexistent.db").toPath())
        try {
            SecureZipExtractor.sanitizeDriveFileName("dangling_link.fit", workerDir)
            fail("Expected SecurityException for dangling symlink")
        } catch (_: SecurityException) {
            // expected
        }
    }

    @Test
    @Tst("TST-MIG-067.1")
    fun importWorkoutFiles_rejectsSafTraversalWithoutTouchingOutsideDbAndContinuesBatch() = runTest(testDispatcher) {
        val victimDb = File(databasesDir, "WorkoutSummaries.db").apply { writeText("ORIGINAL_DB_CONTENT") }
        val evilUri = mockk<Uri>(relaxed = true)
        val goodUri = mockk<Uri>(relaxed = true)
        every { evilUri.toString() } returns "content://evil/1"
        every { goodUri.toString() } returns "content://good/2"

        mockkObject(ImportFileValidator)
        every { ImportFileValidator.resolveDisplayName(mockContext, evilUri) } returns "../databases/WorkoutSummaries.db"
        every { ImportFileValidator.resolveDisplayName(mockContext, goodUri) } returns "2026-12-12T10:30:00.fit"

        every { mockResolver.openInputStream(evilUri) } answers { ByteArrayInputStream("OVERWRITTEN".toByteArray()) }
        every { mockResolver.openInputStream(goodUri) } answers { ByteArrayInputStream("FITDATA".toByteArray()) }

        mockkObject(ExistingWorkoutsSnapshot)
        every { ExistingWorkoutsSnapshot.create(any()) } returns ExistingWorkoutsSnapshot(emptySet(), emptySet(), emptyMap())

        mockkObject(LegacyImportEngine)
        var capturedStagedFile: File? = null
        coEvery { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) } answers {
            capturedStagedFile = secondArg()
            LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.SUCCESS, workoutId = 42L)
        }
        mockkStatic("com.atrainingtracker.trainingtracker.migration.BulkImportBatchContextKt")
        coEvery { reconcileBulkImportBatch(any(), any(), any()) } returns Unit

        val vm = BackupRestoreViewModel(mockApp, testDispatcher)
        val job = vm.importWorkoutFiles(mockContext, listOf(evilUri, goodUri), "fit", testDispatcher)
        advanceUntilIdle()
        job.join()

        assertTrue("Victim DB must still exist untouched", victimDb.exists())
        assertEquals("ORIGINAL_DB_CONTENT", victimDb.readText())
        assertEquals("2026-12-12T10:30:00.fit", capturedStagedFile?.name)
        assertTrue(
            "Staged file must live inside dedicated import_temp subdir",
            capturedStagedFile?.parentFile?.parentFile?.name == "import_temp"
        )
        assertFalse("Per-import temp dir must be cleaned up in finally", capturedStagedFile!!.parentFile!!.exists())
        val state = vm.uiState.value as BackupRestoreViewModel.UiState.Success
        assertEquals("err:1:0:1", state.message)
    }

    @Test
    @Tst("TST-MIG-067.1")
    fun restoreFlows_deleteTempFilesInFinallyAndSurfaceExceptionsAsUiStateError() = runTest(testDispatcher) {
        mockkObject(DropboxBackupManager)
        mockkObject(GoogleDriveBackupManager)
        mockkObject(MigrationEngine)

        coEvery { DropboxBackupManager.downloadBackup(any(), any()) } answers {
            secondArg<File>().writeText("dropbox-bytes")
            true
        }
        every { MigrationEngine.performFullRestore(any(), any(), any()) } throws RuntimeException("boom")

        val vm = BackupRestoreViewModel(mockApp, testDispatcher)
        val dropboxUnit: Unit = vm.restoreFromDropbox(mockContext)
        assertEquals(Unit, dropboxUnit)
        advanceUntilIdle()
        assertTrue(vm.uiState.value is BackupRestoreViewModel.UiState.Error)
        assertTrue(
            "No dropbox_restore_*.attbackup temp files may remain in cacheDir",
            cacheDir.listFiles()?.none { it.name.startsWith("dropbox_restore_") } == true
        )

        coEvery { GoogleDriveBackupManager.downloadBackup(any(), any()) } answers {
            secondArg<File>().writeText("gdrive-bytes")
            false
        }
        val gdriveUnit: Unit = vm.restoreFromGoogleDrive(mockContext)
        assertEquals(Unit, gdriveUnit)
        advanceUntilIdle()
        assertTrue(vm.uiState.value is BackupRestoreViewModel.UiState.Error)
        assertTrue(
            "No google_drive_restore_*.attbackup temp files may remain in cacheDir",
            cacheDir.listFiles()?.none { it.name.startsWith("google_drive_restore_") } == true
        )

        val safUri = mockk<Uri>(relaxed = true)
        every { mockResolver.openInputStream(safUri) } answers { ByteArrayInputStream("local-bytes".toByteArray()) }
        vm.performFullRestore(mockContext, safUri)
        advanceUntilIdle()
        assertTrue(vm.uiState.value is BackupRestoreViewModel.UiState.Error)
        assertTrue(
            "No restore_upload_*.attbackup temp files may remain in cacheDir",
            cacheDir.listFiles()?.none { it.name.startsWith("restore_upload_") } == true
        )
    }

    @Test
    @Tst("TST-MIG-067.3")
    fun turkishLocale_importsUppercaseFitFileAndRethrowsCancellationException() = runTest(testDispatcher) {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val fitUri = mockk<Uri>(relaxed = true)
            mockkObject(ImportFileValidator)
            every { ImportFileValidator.resolveDisplayName(mockContext, fitUri) } returns "RIDE.FIT"
            every { mockResolver.openInputStream(fitUri) } answers { ByteArrayInputStream("FIT".toByteArray()) }

            mockkObject(ExistingWorkoutsSnapshot)
            every { ExistingWorkoutsSnapshot.create(any()) } returns ExistingWorkoutsSnapshot(emptySet(), emptySet(), emptyMap())

            mockkObject(LegacyImportEngine)
            coEvery { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) } returns
                LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.SUCCESS, workoutId = 7L)
            mockkStatic("com.atrainingtracker.trainingtracker.migration.BulkImportBatchContextKt")
            coEvery { reconcileBulkImportBatch(any(), any(), any()) } returns Unit

            val vm = BackupRestoreViewModel(mockApp, testDispatcher)
            val job = vm.importWorkoutFiles(mockContext, listOf(fitUri), "FIT", testDispatcher)
            advanceUntilIdle()
            job.join()

            val state = vm.uiState.value as BackupRestoreViewModel.UiState.Success
            assertEquals("ok:1:0", state.message)
            coVerify(exactly = 1) { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) }

            // CancellationException thrown during import must cancel the job rather than increment failedCount
            coEvery { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) } throws CancellationException("cancel")
            val cancelledJob = vm.importWorkoutFiles(mockContext, listOf(fitUri), "FIT", testDispatcher)
            advanceUntilIdle()
            assertTrue("Import job must be cancelled when CancellationException is thrown", cancelledJob.isCancelled)
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    @Tst("TST-MIG-067.4")
    fun createBackup_runsBackupOnIoDispatcherAndInvokesOnBackupReadyOnMainThread() = runBlocking {
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-main-thread") }
        val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-io-thread") }
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            Dispatchers.setMain(mainDispatcher)
            val createdFile = File(cacheDir, "created.attbackup").apply { writeText("zip") }
            val expectedUri = mockk<Uri>(relaxed = true)
            val backupThread = AtomicReference<String>()
            val callbackThread = AtomicReference<String>()
            val callbackUiState = AtomicReference<BackupRestoreViewModel.UiState>()
            val latch = CountDownLatch(1)

            mockkObject(BackupManager)
            every { BackupManager.createBackup(any(), any()) } answers {
                backupThread.set(Thread.currentThread().name)
                createdFile
            }
            mockkStatic(FileProvider::class)
            every { FileProvider.getUriForFile(any(), any(), any()) } returns expectedUri

            val vm = BackupRestoreViewModel(mockApp, ioDispatcher)
            vm.createBackup(mockContext) { uri ->
                assertEquals(expectedUri, uri)
                callbackThread.set(Thread.currentThread().name)
                callbackUiState.set(vm.uiState.value)
                latch.countDown()
            }

            assertTrue("onBackupReady must be invoked", latch.await(5, TimeUnit.SECONDS))
            assertTrue(
                "Expected test-io-thread, got ${backupThread.get()}",
                backupThread.get()?.startsWith("test-io-thread") == true
            )
            assertTrue(
                "Expected test-main-thread, got ${callbackThread.get()}",
                callbackThread.get()?.startsWith("test-main-thread") == true
            )
            assertTrue("UiState must reset to Idle before onBackupReady", callbackUiState.get() is BackupRestoreViewModel.UiState.Idle)
        } finally {
            Dispatchers.setMain(testDispatcher)
            ioDispatcher.close()
            mainDispatcher.close()
            ioExecutor.shutdownNow()
            mainExecutor.shutdownNow()
        }
    }
}
