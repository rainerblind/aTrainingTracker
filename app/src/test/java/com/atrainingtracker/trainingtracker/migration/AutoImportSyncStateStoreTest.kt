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
import android.util.Log
import com.atrainingtracker.trainingtracker.migration.AutoImportSyncStateStore.CloudSource
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for [AutoImportSyncStateStore] verifying bounded device-local processed ledger,
 * atomic persistence, corrupt JSON recovery, storage path isolation (no `cacheDir` fallback),
 * and disconnect/account/format invalidation (`REQ-MIG-070.3`, `TST-MIG-070.3`).
 */
class AutoImportSyncStateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        AutoImportSyncStateStore.resetSingletonForTesting()
    }

    @After
    fun tearDown() {
        AutoImportSyncStateStore.resetSingletonForTesting()
        unmockkStatic(Log::class)
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testLedgerHitMissVersionChangeAndAtomicReload() {
        val stateFile = File(tempFolder.newFolder("nobackup"), AutoImportSyncStateStore.STATE_FILE_NAME)
        val store = AutoImportSyncStateStore(stateFile)

        assertFalse(store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "file_1", "2026-12-22T10:00:00Z"))
        store.recordProcessed(CloudSource.GOOGLE_DRIVE, "file_1", "2026-12-22T10:00:00Z", 1_000L)
        store.advanceGoogleDriveWatermarkMs(2_000L)
        store.setDropboxCursors(mapOf("/FIT" to "cursor_abc"))
        store.recordProcessed(CloudSource.DROPBOX, "dbx_1", "rev_001", 1_500L)
        store.flush()

        val reloaded = AutoImportSyncStateStore(stateFile)
        assertTrue(reloaded.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "file_1", "2026-12-22T10:00:00Z"))
        assertFalse(reloaded.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "file_1", "2026-12-22T11:00:00Z"))
        assertFalse(reloaded.isProcessedUnchanged(CloudSource.DROPBOX, "file_1", "2026-12-22T10:00:00Z"))
        assertTrue(reloaded.isProcessedUnchanged(CloudSource.DROPBOX, "dbx_1", "rev_001"))
        assertFalse(reloaded.isProcessedUnchanged(CloudSource.DROPBOX, "dbx_1", "rev_002"))
        assertEquals(2_000L, reloaded.getGoogleDriveWatermarkMs())
        assertEquals("cursor_abc", reloaded.getDropboxCursor("/FIT"))
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testLedgerEnforcesBounded5000EntryCapEvictingOldest() {
        val store = AutoImportSyncStateStore(null)
        val total = AutoImportSyncStateStore.MAX_LEDGER_ENTRIES_PER_SOURCE + 25
        for (i in 1..total) {
            store.recordProcessed(CloudSource.GOOGLE_DRIVE, "f_$i", "v1", i.toLong())
        }

        assertEquals(AutoImportSyncStateStore.MAX_LEDGER_ENTRIES_PER_SOURCE, store.ledgerSize(CloudSource.GOOGLE_DRIVE))
        assertFalse("Oldest entry must be evicted", store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "f_1", "v1"))
        assertFalse("25th oldest entry must be evicted", store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "f_25", "v1"))
        assertTrue("26th entry must remain retained", store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "f_26", "v1"))
        assertTrue("Newest entry must remain retained", store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "f_$total", "v1"))
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testReconcileContextInvalidatesOnFormatChangeAndAccountSwitch() {
        val stateFile = File(tempFolder.newFolder("reconcile"), AutoImportSyncStateStore.STATE_FILE_NAME)
        val store = AutoImportSyncStateStore(stateFile)
        store.reconcileContext("fit", "alice@drive", "alice@dropbox")
        store.recordProcessed(CloudSource.GOOGLE_DRIVE, "g1", "v1", 10L)
        store.advanceGoogleDriveWatermarkMs(100L)
        store.recordProcessed(CloudSource.DROPBOX, "d1", "rev1", 10L)
        store.setDropboxCursors(mapOf("/FIT" to "cur1"))

        // Switching only Google Drive account clears Drive while preserving Dropbox
        assertTrue(store.reconcileContext("fit", "bob@drive", "alice@dropbox"))
        assertFalse(store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "g1", "v1"))
        assertNull(store.getGoogleDriveWatermarkMs())
        assertTrue(store.isProcessedUnchanged(CloudSource.DROPBOX, "d1", "rev1"))
        assertEquals("cur1", store.getDropboxCursor("/FIT"))

        // Changing Auto-Import format clears both sources
        store.recordProcessed(CloudSource.GOOGLE_DRIVE, "g2", "v2", 20L)
        store.advanceGoogleDriveWatermarkMs(200L)
        assertTrue(store.reconcileContext("all", "bob@drive", "alice@dropbox"))
        assertFalse(store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "g2", "v2"))
        assertNull(store.getGoogleDriveWatermarkMs())
        assertFalse(store.isProcessedUnchanged(CloudSource.DROPBOX, "d1", "rev1"))
        assertNull(store.getDropboxCursor("/FIT"))
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testCorruptJsonRecoversCleanlyAndResolveStateFileNeverUsesCacheDir() {
        val dir = tempFolder.newFolder("corrupt")
        val stateFile = File(dir, AutoImportSyncStateStore.STATE_FILE_NAME)
        stateFile.writeText("{not valid json")
        val recovered = AutoImportSyncStateStore(stateFile)
        assertNull(recovered.getGoogleDriveWatermarkMs())
        assertEquals(0, recovered.ledgerSize(CloudSource.GOOGLE_DRIVE))

        val cacheDir = tempFolder.newFolder("cache_only")
        val mockCtxCacheOnly = mockk<Context>(relaxed = true)
        every { mockCtxCacheOnly.noBackupFilesDir } returns File("")
        every { mockCtxCacheOnly.filesDir } returns File("")
        every { mockCtxCacheOnly.cacheDir } returns cacheDir
        assertNull("Must NEVER fall back to cacheDir", AutoImportSyncStateStore.resolveStateFile(mockCtxCacheOnly))
        assertTrue("cacheDir must remain untouched", cacheDir.listFiles().orEmpty().isEmpty())

        val filesDir = tempFolder.newFolder("files_dir")
        val mockCtxFilesOnly = mockk<Context>(relaxed = true)
        every { mockCtxFilesOnly.noBackupFilesDir } returns File("")
        every { mockCtxFilesOnly.filesDir } returns filesDir
        assertEquals(File(filesDir, AutoImportSyncStateStore.STATE_FILE_NAME), AutoImportSyncStateStore.resolveStateFile(mockCtxFilesOnly))
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testFlushFailureDoesNotAdvancePersistedRevisionAndRetriesSuccessfully() {
        val dir = tempFolder.newFolder("flush_retry")
        val stateFile = File(dir, AutoImportSyncStateStore.STATE_FILE_NAME)
        val store = AutoImportSyncStateStore(stateFile)

        // Block target path with a non-empty directory so atomic move/rename/copy fails cleanly
        stateFile.mkdirs()
        File(stateFile, "blocker.txt").writeText("block")

        store.recordProcessed(CloudSource.GOOGLE_DRIVE, "file_retry", "v1", 5_000L)
        store.advanceGoogleDriveWatermarkMs(5_000L)
        store.flush()
        assertTrue("Target directory blocker must still exist after failed flush", stateFile.isDirectory)

        // Remove blocker and retry flush() WITHOUT any new state mutation -> must persist pending revision
        stateFile.deleteRecursively()
        store.flush()

        val reloaded = AutoImportSyncStateStore(stateFile)
        assertTrue("Pending revision must persist on retry flush", reloaded.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "file_retry", "v1"))
        assertEquals(5_000L, reloaded.getGoogleDriveWatermarkMs())
    }
}
