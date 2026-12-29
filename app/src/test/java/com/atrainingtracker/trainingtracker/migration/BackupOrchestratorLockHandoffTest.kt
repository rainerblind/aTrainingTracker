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
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.preference.PreferenceManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.oauth.DbxCredential
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

/**
 * Regression tests for coroutine-safe cross-thread backup lock handoff, cancellation release,
 * idempotent close, and leak-free acquisition (`REQ-MIG-065.1`, `TST-MIG-065.1`).
 */
class BackupOrchestratorLockHandoffTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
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

        fakeFilesDir = tempFolder.newFolder("files")
        fakeDataDir = tempFolder.newFolder("data")
        File(fakeDataDir, "databases").mkdirs()
        File(fakeDataDir, "shared_prefs").mkdirs()
        File(fakeFilesDir, "datastore").mkdirs()

        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns fakeFilesDir
        every { mockContext.applicationInfo } returns ApplicationInfo().apply {
            dataDir = fakeDataDir.absolutePath
        }

        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns mockPrefs
        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putString(any(), any()) } returns mockEditor
        every { mockEditor.putLong(any(), any()) } returns mockEditor
        every { mockEditor.commit() } returns true

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.uploadBackupToDropbox() } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.uploadToGoogleDrive() } returns false
        every { TrainingApplication.uploadBackupToGoogleDrive() } returns false
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-MIG-065.1")
    fun executeBackupAndUpload_releasesRealLockAcrossDistinctThreads_andBlocksConcurrentCallers(): Unit = runBlocking {
        val execA = Executors.newSingleThreadExecutor { r -> Thread(r, "backup-acquire-thread-A") }
        val execB = Executors.newSingleThreadExecutor { r -> Thread(r, "backup-upload-thread-B") }
        val dispatcherA = execA.asCoroutineDispatcher()
        val dispatcherB = execB.asCoroutineDispatcher()

        try {
            var uploadThreadName: String? = null
            var concurrentLockResult: BackupManager.BackupLock? = mockk(relaxed = true)
            var concurrentOutcome: BackupOrchestrator.BackupOutcome? = null

            mockkObject(DropboxBackupManager)
            coEvery { DropboxBackupManager.uploadBackup(any(), any()) } coAnswers {
                withContext(dispatcherB) {
                    uploadThreadName = Thread.currentThread().name
                    // While backup orchestrator holds the real lock across suspension, concurrent
                    // lock acquisitions on another thread must fail with null / LOCK_CONTENTION.
                    concurrentLockResult = BackupManager.acquireLock(mockContext)
                    concurrentOutcome = BackupOrchestrator.executeBackupAndUpload(
                        context = mockContext,
                        requireCloudProvider = false
                    ).outcome
                    true
                }
            }

            // Run first backup acquiring real lock on thread A and suspending onto thread B
            val firstResult = withContext(dispatcherA) {
                BackupOrchestrator.executeBackupAndUpload(
                    context = mockContext,
                    requireCloudProvider = true
                )
            }

            assertEquals(BackupOrchestrator.BackupOutcome.CLOUD_SUCCESS, firstResult.outcome)
            assertEquals(true, uploadThreadName?.startsWith("backup-upload-thread-B"))
            assertNull("Concurrent acquireLock during active upload must return null", concurrentLockResult)
            assertEquals(BackupOrchestrator.BackupOutcome.LOCK_CONTENTION, concurrentOutcome)

            // Verify explicit cross-thread close() works when acquireLock runs on A and close() on B
            val acquireThread: Thread
            val closeThread: Thread
            val realLock = withContext(dispatcherA) {
                acquireThread = Thread.currentThread()
                BackupManager.acquireLock(mockContext)
            }
            assertNotNull("Lock must be immediately acquirable after suspended upload completes", realLock)
            withContext(dispatcherB) {
                closeThread = Thread.currentThread()
                realLock!!.close()
                // Second close() must be strictly idempotent without throwing
                realLock.close()
            }
            assertNotEquals("Acquire and close must execute on distinct threads", acquireThread, closeThread)

            // Subsequent orchestrator run must succeed (proving zero permanent LOCK_CONTENTION)
            val secondResult = withContext(dispatcherB) {
                BackupOrchestrator.executeBackupAndUpload(
                    context = mockContext,
                    requireCloudProvider = true
                )
            }
            assertEquals(BackupOrchestrator.BackupOutcome.CLOUD_SUCCESS, secondResult.outcome)
        } finally {
            dispatcherA.close()
            dispatcherB.close()
            execA.shutdownNow()
            execB.shutdownNow()
        }
    }

    @Test
    @Tst("TST-MIG-065.1")
    fun executeBackupAndUpload_releasesRealLockOnMidUploadCancellationAcrossThreads(): Unit = runBlocking {
        val execA = Executors.newSingleThreadExecutor { r -> Thread(r, "backup-cancel-thread-A") }
        val execB = Executors.newSingleThreadExecutor { r -> Thread(r, "backup-cancel-thread-B") }
        val dispatcherA = execA.asCoroutineDispatcher()
        val dispatcherB = execB.asCoroutineDispatcher()

        try {
            mockkObject(DropboxBackupManager)
            coEvery { DropboxBackupManager.uploadBackup(any(), any()) } coAnswers {
                withContext(dispatcherB) {
                    throw CancellationException("simulated mid-upload cancellation")
                }
            }

            try {
                withContext(dispatcherA) {
                    BackupOrchestrator.executeBackupAndUpload(
                        context = mockContext,
                        requireCloudProvider = true
                    )
                }
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
                // expected
            }

            // Lock must be cleanly released after cancellation on another thread
            val nextLock = withContext(dispatcherB) { BackupManager.acquireLock(mockContext) }
            assertNotNull("Backup lock must be released after mid-upload cancellation", nextLock)
            nextLock?.close()
        } finally {
            dispatcherA.close()
            dispatcherB.close()
            execA.shutdownNow()
            execB.shutdownNow()
        }
    }

    @Test
    @Tst("TST-MIG-065.1")
    fun executeBackupAndUpload_andAcquireLock_doNotLeakLockOnEarlyExceptions(): Unit = runBlocking {
        // 1. PreferenceManager throwing inside executeBackupAndUpload must still close BackupLock
        every { PreferenceManager.getDefaultSharedPreferences(any()) } throws IllegalStateException("prefs failure")
        try {
            BackupOrchestrator.executeBackupAndUpload(context = mockContext, requireCloudProvider = false)
            fail("Expected IllegalStateException to propagate")
        } catch (_: IllegalStateException) {
            // expected
        }
        val lockAfterPrefsFailure = BackupManager.acquireLock(mockContext)
        assertNotNull("Lock must not leak when PreferenceManager throws", lockAfterPrefsFailure)
        lockAfterPrefsFailure?.close()

        // 2. getBackupDir throwing inside acquireLock must unlock backupMutex in finally
        val brokenContext = mockk<Context>()
        every { brokenContext.filesDir } throws SecurityException("filesDir unavailable")
        assertNull(BackupManager.acquireLock(brokenContext))

        val lockAfterAcquireFailure = BackupManager.acquireLock(mockContext)
        assertNotNull("Mutex must not leak when getBackupDir throws inside acquireLock", lockAfterAcquireFailure)
        lockAfterAcquireFailure?.close()
    }
}
