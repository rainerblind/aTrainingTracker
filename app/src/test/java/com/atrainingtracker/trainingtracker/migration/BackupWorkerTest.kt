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
 * You should have received a copy of the GNU License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.oauth.DbxCredential
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Field

/**
 * TST-MIG-003 / TST-MIG-033: Unit tests verifying BackupWorker scheduling, fallback defaults,
 * process-safe lock contention handling, and decoupled local backups.
 */
class BackupWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockParams: WorkerParameters
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        mockParams = mockk(relaxed = true)
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)

        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns mockPrefs

        mockkStatic(TrainingApplication::class)

        every { mockContext.applicationContext } returns mockContext
        every { mockPrefs.getBoolean(any(), any()) } answers { secondArg() }
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_DROPBOX, true) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_DROPBOX_ONLY_WIFI, true) } returns true
        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putString(any(), any()) } returns mockEditor
        every { mockEditor.putLong(any(), any()) } returns mockEditor
        every { mockEditor.putBoolean(any(), any()) } returns mockEditor
        every { mockEditor.commit() } returns true
        every { mockEditor.apply() } just Runs

        setStaticField(TrainingApplication::class.java, "cSharedPreferences", mockPrefs)
    }

    @After
    fun tearDown() {
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        unmockkAll()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field: Field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    @Test
    fun testDoWork_whenDisabled_skipsExecution() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", any()) } returns false

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun testDoWork_whenLockContention_returnsRetry() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", any()) } returns true

        mockkObject(BackupManager)
        every { BackupManager.acquireLock(any()) } returns null

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun testDoWork_whenNoCloudConnected_createsLocalBackupAndSucceeds() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false

        val dummyBackupFile = tempFolder.newFile("test.attbackup")
        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns dummyBackupFile

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify { mockEditor.putString("last_backup_status", "LOCAL_SUCCESS") }
        verify { mockEditor.putString("last_backup_targets", "local:SUCCESS") }
        verify { mockEditor.putLong("last_backup_timestamp", any()) }
        verify(exactly = 1) { mockLock.close() }
    }

    @Test
    fun testDoWork_whenLocalBackupFails_returnsRetry() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true

        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns null

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        verify { mockEditor.putString("last_backup_status", "Local backup creation failed") }
        verify { mockEditor.putString("last_backup_targets", "local:FAILED") }
        verify(exactly = 1) { mockLock.close() }
    }

    @Test
    fun testDoWork_whenCloudUploadFails_preservesLocalBackupAndReturnsRetry() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)

        val dummyBackupFile = tempFolder.newFile("test.attbackup")
        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns dummyBackupFile

        mockkObject(DropboxBackupManager)
        coEvery { DropboxBackupManager.uploadBackup(any(), dummyBackupFile) } returns false

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        verify { mockEditor.putString("last_backup_status", "Upload failed") }
        verify { mockEditor.putString("last_backup_targets", "local:SUCCESS;dropbox:FAILED") }
        verify(exactly = 1) { mockLock.close() }
    }

    @Test
    fun testDoWork_whenDropboxEnabledWithoutCredentials_skipsDropboxAndSucceedsLocally() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false
        every { TrainingApplication.readDropboxCredential() } returns null

        val dummyBackupFile = tempFolder.newFile("test_no_cred.attbackup")
        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns dummyBackupFile

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify { mockEditor.putString("last_backup_status", "LOCAL_SUCCESS") }
        verify { mockEditor.putString("last_backup_targets", "local:SUCCESS") }
        verify(exactly = 1) { mockLock.close() }
    }

    @Test
    fun testDoWork_whenOneCloudSucceedsAndOneFails_setsPartialSuccess() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true) } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)

        val dummyBackupFile = tempFolder.newFile("test_partial.attbackup")
        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns dummyBackupFile

        mockkObject(DropboxBackupManager)
        coEvery { DropboxBackupManager.uploadBackup(any(), dummyBackupFile) } returns true

        mockkObject(GoogleDriveBackupManager)
        coEvery { GoogleDriveBackupManager.uploadBackup(any(), dummyBackupFile) } returns false

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify { mockEditor.putString("last_backup_status", "PARTIAL_SUCCESS") }
        verify { mockEditor.putString("last_backup_targets", "local:SUCCESS;dropbox:SUCCESS;google_drive:FAILED") }
        verify(exactly = 1) { mockLock.close() }
    }

    @Test
    fun testBuildConstraints_whenCloudDisabled_setsNetworkTypeNotRequired() {
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false

        val constraints = BackupWorker.buildConstraints(mockContext)

        assertEquals(NetworkType.NOT_REQUIRED, constraints.requiredNetworkType)
        assertTrue(constraints.requiresBatteryNotLow())
    }

    @Test
    fun testBuildConstraints_whenDropboxEnabledWithCredential_setsNetworkTypeUnmetered() {
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)

        val constraints = BackupWorker.buildConstraints(mockContext)

        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertTrue(constraints.requiresBatteryNotLow())
    }

    @Test
    fun testBuildConstraints_whenGoogleDriveBackupEnabled_setsNetworkTypeUnmetered() {
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true) } returns true

        val constraints = BackupWorker.buildConstraints(mockContext)

        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertTrue(constraints.requiresBatteryNotLow())
    }

    @Test
    fun testFormatTargets_formatsSuccessAndFailedEntriesCorrectly() {
        val targets = mapOf(
            "local" to true,
            "dropbox" to true,
            "google_drive" to false
        )
        val formatted = BackupWorker.formatTargets(targets)
        assertEquals("local:SUCCESS;dropbox:SUCCESS;google_drive:FAILED", formatted)
    }

    @Test
    fun testCompanionSchedule_structureAndMethodExistence() {
        assertNotNull(BackupWorker::class.java)
        val scheduleMethod = BackupWorker.Companion::class.java.declaredMethods.find { it.name == "schedule" }
        assertNotNull("BackupWorker.Companion must declare schedule()", scheduleMethod)
    }

    @Tst("TST-SET-156.1")
    @Test
    fun testIsAutomatedBackupActive_derivesFromLocalMasterOrConnectedCloudBackup_tstSet156_1() {
        // Local-only disabled, no cloud -> inactive
        every { mockPrefs.getBoolean("automated_backups", true) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns false
        assertTrue(!BackupWorker.isAutomatedBackupActive(mockPrefs))

        // Local-only enabled, no cloud -> active (REQ-MIG-036 preserved)
        every { mockPrefs.getBoolean("automated_backups", true) } returns true
        assertTrue(BackupWorker.isAutomatedBackupActive(mockPrefs))

        // Legacy clobber (automated_backups = false), Google Drive backup enabled -> active
        every { mockPrefs.getBoolean("automated_backups", true) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true) } returns true
        assertTrue(BackupWorker.isAutomatedBackupActive(mockPrefs))

        // Google Drive backup off, Dropbox connected with credential & backup enabled -> active
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_DROPBOX, true) } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        assertTrue(BackupWorker.isAutomatedBackupActive(mockPrefs))

        // Dropbox connected without credential -> inactive
        every { TrainingApplication.readDropboxCredential() } returns null
        assertTrue(!BackupWorker.isAutomatedBackupActive(mockPrefs))
    }

    @Tst("TST-SET-156.1")
    @Test
    fun testDoWork_whenLegacyAutomatedBackupsFalseButGoogleDriveActive_executesCloudBackup_tstSet156_1() = runBlocking {
        every { mockPrefs.getBoolean("automated_backups", true) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, false) } returns false
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false) } returns true
        every { mockPrefs.getBoolean(TrainingApplication.SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true) } returns true

        val dummyBackupFile = tempFolder.newFile("test_gd_self_heal.attbackup")
        mockkObject(BackupManager)
        val mockLock = mockk<BackupManager.BackupLock>(relaxed = true)
        every { BackupManager.acquireLock(any()) } returns mockLock
        every { BackupManager.createBackup(any()) } returns dummyBackupFile

        mockkObject(GoogleDriveBackupManager)
        coEvery { GoogleDriveBackupManager.uploadBackup(any(), dummyBackupFile) } returns true

        val worker = BackupWorker(mockContext, mockParams)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        coVerify(exactly = 1) { GoogleDriveBackupManager.uploadBackup(any(), dummyBackupFile) }
        verify { mockEditor.putString("last_backup_status", "SUCCESS") }
    }
}
