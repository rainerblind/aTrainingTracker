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
import android.content.SharedPreferences
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveClient
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.DbxDownloader
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.DbxUserFilesRequests
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.UploadBuilder
import com.dropbox.core.v2.users.DbxUserUsersRequests
import com.dropbox.core.v2.users.FullAccount
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Unit tests verifying cloud backup `CancellationException` propagation, atomic Dropbox downloads
 * with `DbxDownloader` closure and refreshed `DbxCredential` persistence, read-only Google Drive
 * folder resolution on restore, and bounded `BackupWorker` retries + interval clamping
 * (`REQ-MIG-065.4`..`.6`, `TST-MIG-065.4`..`.6`).
 */
class CloudBackupResilienceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockDriveClient: GoogleDriveClient
    private lateinit var mockDbxClient: DbxClientV2
    private lateinit var mockDbxFiles: DbxUserFilesRequests
    private lateinit var mockDbxUsers: DbxUserUsersRequests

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

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns mockPrefs
        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putString(any(), any()) } returns mockEditor
        every { mockEditor.putLong(any(), any()) } returns mockEditor
        every { mockEditor.commit() } returns true

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.storeDropboxCredential(any()) } just Runs
        every { TrainingApplication.setDropboxLastSyncTimestamp(any()) } just Runs
        every { TrainingApplication.setGoogleDriveLastSyncStatus(any()) } just Runs
        every { TrainingApplication.setGoogleDriveLastSyncTimestamp(any()) } just Runs

        mockDriveClient = mockk(relaxed = true)
        GoogleDriveBackupManager.clientProvider = { mockDriveClient }

        mockDbxClient = mockk(relaxed = true)
        mockDbxFiles = mockk(relaxed = true)
        mockDbxUsers = mockk(relaxed = true)
        every { mockDbxClient.files() } returns mockDbxFiles
        every { mockDbxClient.users() } returns mockDbxUsers
        DropboxBackupManager.clientProvider = { mockDbxClient }
    }

    @After
    fun tearDown() {
        DropboxBackupManager.resetForTesting()
        GoogleDriveBackupManager.resetForTesting()
        unmockkAll()
    }

    @Test
    @Tst("TST-MIG-065.4")
    fun allFiveCloudSuspendFunctions_rethrowCancellationException() = runBlocking {
        val credential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns credential
        every { TrainingApplication.uploadToGoogleDrive() } returns true
        every { TrainingApplication.getGoogleDriveAuthToken() } returns "valid_token"

        val backupFile = tempFolder.newFile("upload.attbackup").apply { writeText("payload") }
        val destFile = File(tempFolder.root, "download.attbackup")

        // 1. Dropbox uploadBackup
        every { mockDbxFiles.uploadBuilder(any()) } throws CancellationException("cancel dbx upload")
        try {
            DropboxBackupManager.uploadBackup(mockContext, backupFile)
            fail("Dropbox uploadBackup must rethrow CancellationException")
        } catch (_: CancellationException) {
            // expected
        }

        // 2. Dropbox downloadBackup
        every { mockDbxFiles.download(any()) } throws CancellationException("cancel dbx download")
        try {
            DropboxBackupManager.downloadBackup(mockContext, destFile)
            fail("Dropbox downloadBackup must rethrow CancellationException")
        } catch (_: CancellationException) {
            // expected
        }

        // 3. Dropbox fetchAccountEmail
        every { mockDbxUsers.currentAccount } throws CancellationException("cancel dbx email")
        try {
            DropboxBackupManager.fetchAccountEmail()
            fail("Dropbox fetchAccountEmail must rethrow CancellationException")
        } catch (_: CancellationException) {
            // expected
        }

        // 4. Google Drive uploadBackup (must NOT overwrite sync status with FAILED)
        every { mockDriveClient.ensureFolderHierarchy(any()) } throws CancellationException("cancel gdrive upload")
        try {
            GoogleDriveBackupManager.uploadBackup(mockContext, backupFile)
            fail("GoogleDrive uploadBackup must rethrow CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        verify(exactly = 0) { TrainingApplication.setGoogleDriveLastSyncStatus("FAILED") }

        // 5. Google Drive downloadBackup
        every { mockDriveClient.resolveFolderHierarchy(any()) } throws CancellationException("cancel gdrive download")
        try {
            GoogleDriveBackupManager.downloadBackup(mockContext, destFile)
            fail("GoogleDrive downloadBackup must rethrow CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    @Tst("TST-MIG-065.5")
    fun dropboxDownloadBackup_usesAtomicPartFileCreatesParentClosesDownloaderAndCleansUpOnFailure() = runBlocking {
        val credential = mockk<DbxCredential>(relaxed = true)
        every { credential.accessToken } returns "tok1"
        every { credential.expiresAt } returns 1000L
        every { TrainingApplication.readDropboxCredential() } returns credential

        // 1. Success into non-existent nested parent directory
        val nestedDir = File(tempFolder.root, "nested/restore_dir")
        val destFile = File(nestedDir, "restored.attbackup")
        val payload = "VALID_BACKUP_BYTES".toByteArray()
        val mockMetadata = mockk<FileMetadata>(relaxed = true)
        every { mockMetadata.size } returns payload.size.toLong()
        val successDownloader = mockk<DbxDownloader<FileMetadata>>(relaxed = true)
        every { successDownloader.result } returns mockMetadata
        every { successDownloader.download(any()) } answers {
            firstArg<OutputStream>().write(payload)
            mockMetadata
        }
        every { mockDbxFiles.download(any()) } returns successDownloader

        val ok = DropboxBackupManager.downloadBackup(mockContext, destFile)
        assertTrue(ok)
        assertEquals("VALID_BACKUP_BYTES", destFile.readText())
        assertTrue("No .part_ temp files may remain", nestedDir.listFiles()!!.none { it.name.contains(".part_") })
        verify(exactly = 1) { successDownloader.close() }

        // 2. Mid-stream IOException preserves pre-existing destinationFile & closes downloader
        val failingDownloader = mockk<DbxDownloader<FileMetadata>>(relaxed = true)
        every { failingDownloader.download(any()) } answers {
            firstArg<OutputStream>().write("CORRUPT_PARTIAL".toByteArray())
            throw IOException("network reset")
        }
        every { mockDbxFiles.download(any()) } returns failingDownloader

        val failed = DropboxBackupManager.downloadBackup(mockContext, destFile)
        assertFalse(failed)
        assertEquals("Existing file must remain intact on failed download", "VALID_BACKUP_BYTES", destFile.readText())
        assertTrue("Failed .part_ file must be deleted", nestedDir.listFiles()!!.none { it.name.contains(".part_") })
        verify(exactly = 1) { failingDownloader.close() }
    }

    @Test
    @Tst("TST-MIG-065.5")
    fun dropboxOperations_persistRefreshedDbxCredentialWhenTokenOrExpiryMutates() = runBlocking {
        var currentToken = "expired_token"
        var currentExpiry = 100L
        val credential = mockk<DbxCredential>(relaxed = true)
        every { credential.accessToken } answers { currentToken }
        every { credential.expiresAt } answers { currentExpiry }
        every { TrainingApplication.readDropboxCredential() } returns credential

        val backupFile = tempFolder.newFile("refresh_upload.attbackup").apply { writeText("zip") }
        val uploadBuilder = mockk<UploadBuilder>(relaxed = true)
        every { mockDbxFiles.uploadBuilder(any()) } returns uploadBuilder
        every { uploadBuilder.withMode(any()) } returns uploadBuilder
        every { uploadBuilder.uploadAndFinish(any()) } answers {
            currentToken = "refreshed_token_1"
            currentExpiry = 9999L
            mockk(relaxed = true)
        }

        assertTrue(DropboxBackupManager.uploadBackup(mockContext, backupFile))
        verify(exactly = 1) { TrainingApplication.storeDropboxCredential(credential) }

        // fetchAccountEmail refreshing expiry persists credential
        val account = mockk<FullAccount>(relaxed = true)
        every { account.email } returns "athlete@example.com"
        every { mockDbxUsers.currentAccount } answers {
            currentExpiry = 20000L
            account
        }
        assertEquals("athlete@example.com", DropboxBackupManager.fetchAccountEmail())
        verify(exactly = 2) { TrainingApplication.storeDropboxCredential(credential) }

        // Unchanged credential does NOT trigger redundant persistence
        every { mockDbxUsers.currentAccount } returns account
        assertEquals("athlete@example.com", DropboxBackupManager.fetchAccountEmail())
        verify(exactly = 2) { TrainingApplication.storeDropboxCredential(credential) }
    }

    @Test
    @Tst("TST-MIG-065.5")
    fun googleDriveDownloadBackup_usesReadOnlyResolveFolderHierarchyWithoutCreatingFolders() = runBlocking {
        every { TrainingApplication.uploadToGoogleDrive() } returns true
        every { TrainingApplication.getGoogleDriveAuthToken() } returns "valid_token"
        every { mockDriveClient.resolveFolderHierarchy(GoogleDriveBackupManager.BACKUP_FOLDER_HIERARCHY) } returns null

        val destFile = File(tempFolder.root, "gdrive_missing.attbackup")
        val result = GoogleDriveBackupManager.downloadBackup(mockContext, destFile)

        assertFalse(result)
        verify(exactly = 1) {
            mockDriveClient.resolveFolderHierarchy(GoogleDriveBackupManager.BACKUP_FOLDER_HIERARCHY)
        }
        verify(exactly = 0) { mockDriveClient.ensureFolderHierarchy(any()) }
        verify(exactly = 0) { mockDriveClient.downloadFile(any(), any(), any()) }
    }

    @Test
    @Tst("TST-MIG-065.6")
    fun backupWorker_capsRetriesAtMaxAttempts_andClampsBackupIntervalDaysSafely() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        mockkObject(BackupOrchestrator)
        coEvery {
            BackupOrchestrator.executeBackupAndUpload(any(), requireCloudProvider = false)
        } returns BackupOrchestrator.BackupExecutionResult(
            outcome = BackupOrchestrator.BackupOutcome.CLOUD_FAILED
        )

        // Attempts 0, 1, 2 -> Result.retry()
        for (attempt in 0 until BackupWorker.MAX_RETRY_ATTEMPTS) {
            val params = mockk<WorkerParameters>(relaxed = true)
            every { params.runAttemptCount } returns attempt
            val result = BackupWorker(mockContext, params).doWork()
            assertEquals("Attempt $attempt must retry", ListenableWorker.Result.retry(), result)
        }

        // Attempts >= MAX_RETRY_ATTEMPTS (3, 4) -> Result.failure()
        for (attempt in BackupWorker.MAX_RETRY_ATTEMPTS..(BackupWorker.MAX_RETRY_ATTEMPTS + 1)) {
            val params = mockk<WorkerParameters>(relaxed = true)
            every { params.runAttemptCount } returns attempt
            val result = BackupWorker(mockContext, params).doWork()
            assertEquals("Attempt $attempt must fail once retry cap is reached", ListenableWorker.Result.failure(), result)
        }

        // backup_interval_days safe parsing & clamping
        assertEquals(7L, BackupWorker.parseIntervalDays("7"))
        assertEquals(14L, BackupWorker.parseIntervalDays(" 14 "))
        assertEquals(1L, BackupWorker.parseIntervalDays("1"))
        assertEquals(1L, BackupWorker.parseIntervalDays("0"))
        assertEquals(1L, BackupWorker.parseIntervalDays("-5"))
        assertEquals(1L, BackupWorker.parseIntervalDays(""))
        assertEquals(1L, BackupWorker.parseIntervalDays("not_a_number"))
        assertEquals(1L, BackupWorker.parseIntervalDays(null))
    }
}
