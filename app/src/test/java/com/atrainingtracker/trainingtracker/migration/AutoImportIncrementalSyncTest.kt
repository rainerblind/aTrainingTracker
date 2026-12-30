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
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveClient
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectWorkoutSyncWorker
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.migration.AutoImportSyncStateStore.CloudSource
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.DbxUserFilesRequests
import com.dropbox.core.v2.files.DbxUserListFolderBuilder
import com.dropbox.core.v2.files.DeletedMetadata
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.FolderMetadata
import com.dropbox.core.v2.files.ListFolderContinueError
import com.dropbox.core.v2.files.ListFolderContinueErrorException
import com.dropbox.core.v2.files.ListFolderError
import com.dropbox.core.v2.files.ListFolderErrorException
import com.dropbox.core.v2.files.ListFolderResult
import com.dropbox.core.v2.files.LookupError
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.FileOutputStream
import java.time.Instant
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * End-to-end unit tests for incremental Live Sync Auto-Import (`REQ-MIG-070.1`–`.5`, `TST-MIG-070.1`–`.5`):
 * - Cross-format (`TRACKED` vs `.fit`) and `.zip` zero-re-download via persisted ledger (AC-1)
 * - Newest-first Live Sync ordering vs preserved oldest-first Bulk Import ordering (AC-2)
 * - Google Drive `modifiedTime` watermark + 10 min overlap + incomplete-scan non-advance (AC-3)
 * - Dropbox per-path `listFolderContinue` cursor + `DeletedMetadata` ignore + `reset` fallback (AC-3)
 * - Remote `modifiedTime`/`rev` modification re-evaluation & failure non-commit (AC-4)
 * - Single-flight `syncMutex` serialization between overlapping syncs (AC-5)
 */
class AutoImportIncrementalSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var tempCacheDir: File
    private lateinit var stateFile: File

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        tempCacheDir = tempFolder.newFolder("cache")
        val noBackupDir = tempFolder.newFolder("nobackup")
        stateFile = File(noBackupDir, AutoImportSyncStateStore.STATE_FILE_NAME)

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.cacheDir } returns tempCacheDir
        every { mockContext.noBackupFilesDir } returns noBackupDir

        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.SettingsDataStore.createForTesting(
                mockContext,
                com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.createForTesting(
                mockContext,
                dataStoreOverride = com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )

        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockPeriodsRepo = mockk<PeriodsRepository>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        mockkObject(WorkoutRepository.Companion)
        every { WorkoutRepository.getInstance(any<Context>()) } returns mockWorkoutRepo
        mockkObject(PeriodsRepository.Companion)
        every { PeriodsRepository.getInstance(any<Context>()) } returns mockPeriodsRepo
        mockkObject(WorkoutClusterRepository.Companion)
        every { WorkoutClusterRepository.getInstance(any<Context>()) } returns mockClusterRepo
        mockkObject(HealthConnectWorkoutSyncWorker.Companion)
        every { HealthConnectWorkoutSyncWorker.enqueue(any(), any()) } just Runs
        coEvery { mockWorkoutRepo.loadAllWorkouts() } returns Unit
        coEvery { mockClusterRepo.refreshClusters(any(), any()) } returns Unit

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isAutoImportEnabled() } returns true
        every { TrainingApplication.isAutoImportDropboxEnabled() } returns false
        every { TrainingApplication.isAutoImportGoogleDriveEnabled() } returns true
        every { TrainingApplication.uploadToDropbox() } returns false
        every { TrainingApplication.uploadToGoogleDrive() } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.getAutoImportFormat() } returns "fit"
        every { TrainingApplication.isSyncImportedWorkoutsToHealthConnect() } returns false
        every { TrainingApplication.uploadImportedWorkoutsToStrava() } returns false
        every { TrainingApplication.getAutoImportLastSyncTime() } returns 0L
        every { TrainingApplication.setAutoImportLastSyncTime(any()) } just Runs
        every { TrainingApplication.setAutoImportLastSyncResult(any()) } just Runs
        every { TrainingApplication.getGoogleDriveAccountEmail() } returns "athlete@drive.test"
        every { TrainingApplication.getDropboxAccountEmail() } returns "athlete@dropbox.test"

        mockkObject(LegacyImportEngine)
        GoogleDriveClient.clearFolderCache()
        AutoImportManager.resetForTesting()
    }

    @After
    fun tearDown() {
        AutoImportManager.resetForTesting()
        GoogleDriveClient.clearFolderCache()
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testCrossFormatTrackedAndZipSkipZeroRedownloadThenReevaluateOnVersionChange() = runBlocking {
        // Locally recorded TRACKED workout (canFastSkip returns false for incoming .fit!),
        // recreated per sync just like ExistingWorkoutsSnapshot.create(context) in production.
        AutoImportManager.snapshotProvider = {
            ExistingWorkoutsSnapshot(
                initialBaseNameSources = mapOf("2026-12-20_ride" to WorkoutSource.TRACKED)
            )
        }

        var fitVersion = "2026-12-20T12:00:00Z"
        var fitModMs = Instant.parse(fitVersion).toEpochMilli()
        val zipVersion = "2026-12-20T12:05:00Z"
        val zipModMs = Instant.parse(zipVersion).toEpochMilli()

        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("gd_fit", "2026-12-20_ride.fit", modifiedTimeMillis = fitModMs, versionToken = fitVersion),
                    AutoImportManager.CloudFileItem("gd_zip", "2026-12-20_archive.zip", modifiedTimeMillis = zipModMs, versionToken = zipVersion)
                ),
                isComplete = true,
                maxObservedModifiedTimeMillis = zipModMs
            )
        }

        val downloadedIds = mutableListOf<String>()
        AutoImportManager.googleDriveDownloader = { _, item, targetFile ->
            downloadedIds.add(item.id)
            if (item.name.endsWith(".zip")) {
                ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
                    zos.putNextEntry(ZipEntry("2026-12-20_zip_ride.fit"))
                    zos.write("fit-in-zip".toByteArray())
                    zos.closeEntry()
                }
            } else {
                targetFile.writeText("fit-payload")
            }
            true
        }
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), any(), null, false)
        } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.DUPLICATE_SKIPPED)

        // Sync 1: both cross-format .fit and .zip are downloaded & evaluated once
        val run1 = AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("gd_zip", "gd_fit"), downloadedIds)
        assertEquals(2, run1.skippedCount)
        assertEquals(0, run1.failedCount)

        // Sync 2: unchanged remote versions -> ZERO downloads (AC-1)
        downloadedIds.clear()
        val run2 = AutoImportManager.syncIncremental(mockContext)
        assertTrue("Expected 0 re-downloads on steady-state run, got $downloadedIds", downloadedIds.isEmpty())
        assertEquals(2, run2.skippedCount)

        // Sync 3: remote file modified in place (newer modifiedTime) -> re-evaluated (AC-4)
        fitVersion = "2026-12-22T15:00:00Z"
        fitModMs = Instant.parse(fitVersion).toEpochMilli()
        val run3 = AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("gd_fit"), downloadedIds)
        assertEquals(2, run3.skippedCount)

        // Invalidate Google Drive state -> clears ledger & watermark so both are re-evaluated
        AutoImportManager.invalidateGoogleDriveState(mockContext)
        assertNull(AutoImportSyncStateStore.forContext(mockContext).getGoogleDriveWatermarkMs())
        downloadedIds.clear()
        AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("gd_fit", "gd_zip"), downloadedIds)
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testPartialZipFailureDoesNotRecordLedgerOrAdvanceWatermark() = runBlocking {
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot() }
        val modMs = 1_766_400_000_000L
        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("gd_zip", "multi.zip", modifiedTimeMillis = modMs, versionToken = "v1")
                ),
                isComplete = true,
                maxObservedModifiedTimeMillis = modMs
            )
        }
        AutoImportManager.googleDriveDownloader = { _, _, targetFile ->
            ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
                zos.putNextEntry(ZipEntry("good.fit"))
                zos.write("ok".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("bad.fit"))
                zos.write("corrupt".toByteArray())
                zos.closeEntry()
            }
            true
        }
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), match { it.name == "good.fit" }, null, false)
        } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.SUCCESS, 11L)
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), match { it.name == "bad.fit" }, null, false)
        } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.FAILED)

        val result = AutoImportManager.syncIncremental(mockContext)
        assertEquals(1, result.importedCount)
        assertEquals(1, result.failedCount)
        val store = AutoImportSyncStateStore.forContext(mockContext)
        assertFalse("Partially failed .zip must not be recorded in ledger", store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "gd_zip", "v1"))
        assertNull("Watermark must not advance when source had failures", store.getGoogleDriveWatermarkMs())
    }

    @Test
    @Tst("TST-MIG-070.4")
    fun testLiveSyncNewestFirstOrderingWhileBulkImportRemainsOldestFirst() = runBlocking {
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot() }
        val olderMs = 1_700_000_000_000L
        val newerMs = 1_766_400_000_000L
        val rawEntries = listOf(
            CloudWorkoutSourceScanner.CloudRemoteEntry("id_old", "2024_01_old.fit", modifiedTimeMillis = olderMs),
            CloudWorkoutSourceScanner.CloudRemoteEntry("id_tie_a", "2026_12_a.fit", modifiedTimeMillis = newerMs),
            CloudWorkoutSourceScanner.CloudRemoteEntry("id_tie_z", "2026_12_z.fit", modifiedTimeMillis = newerMs)
        )

        // Bulk Import helper stays strictly ascending oldest-first
        val bulkSorted = CloudWorkoutSourceScanner.deduplicateAndSort(rawEntries).map { it.name }
        assertEquals(listOf("2024_01_old.fit", "2026_12_a.fit", "2026_12_z.fit"), bulkSorted)

        // Live Sync helper sorts newest-first (modifiedTime desc, tie-break filename desc)
        val liveSorted = CloudWorkoutSourceScanner.deduplicateAndSortNewestFirst(rawEntries).map { it.name }
        assertEquals(listOf("2026_12_z.fit", "2026_12_a.fit", "2024_01_old.fit"), liveSorted)

        // AutoImportManager executes downloads in newest-first order
        AutoImportManager.googleDriveLister = { _, _ ->
            rawEntries.map { AutoImportManager.CloudFileItem(it.id, it.name, modifiedTimeMillis = it.modifiedTimeMillis) }
        }
        val downloadOrder = mutableListOf<String>()
        AutoImportManager.googleDriveDownloader = { _, item, targetFile ->
            downloadOrder.add(item.name)
            targetFile.writeText("fit")
            true
        }
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), any(), null, false)
        } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.SUCCESS, 1L)

        AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("2026_12_z.fit", "2026_12_a.fit", "2024_01_old.fit"), downloadOrder)
    }

    @Test
    @Tst("TST-MIG-070.1")
    fun testGoogleDriveIncrementalAppliesOverlapAndDetectsFolderResolveHttpErrors() {
        val capturedUrls = mutableListOf<String>()
        var failFolderResolve = false
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                capturedUrls.add(url)
                if (failFolderResolve) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("""{"error":"unavailable"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                } else {
                    val body = when {
                        url.contains("name+%3D+%27FIT%27") -> """{"files":[{"id":"fit_folder_id","name":"FIT"}]}"""
                        url.contains("%27fit_folder_id%27+in+parents") -> """
                            {
                              "files": [
                                {"id":"f_new","name":"2026-12-22.fit","mimeType":"application/octet-stream","modifiedTime":"2026-12-22T18:00:00Z"}
                              ]
                            }
                        """.trimIndent()
                        else -> """{"files":[]}"""
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }
            }
            .build()

        val driveClient = GoogleDriveClient(tokenProvider = { "tok" }, client = okHttp)
        val watermarkMs = Instant.parse("2026-12-22T17:00:00Z").toEpochMilli()
        val batch = CloudWorkoutSourceScanner.listGoogleDriveEntriesIncremental(
            driveClient = driveClient,
            format = "fit",
            watermarkMillis = watermarkMs
        )

        assertTrue(batch.isComplete)
        assertEquals(1, batch.entries.size)
        assertEquals(Instant.parse("2026-12-22T18:00:00Z").toEpochMilli(), batch.maxObservedModifiedTimeMillis)
        val childrenCall = capturedUrls.first { it.contains("fit_folder_id") }
        assertTrue("Must apply 10-min safety overlap (16:50:00Z)", childrenCall.contains("2026-12-22T16%3A50%3A00Z"))
        assertTrue("Must request orderBy=modifiedTime desc", childrenCall.contains("orderBy=modifiedTime%20desc"))

        // Folder resolve HTTP 503 must mark batch incomplete (no silent watermark advance)
        GoogleDriveClient.clearFolderCache()
        failFolderResolve = true
        val failedBatch = CloudWorkoutSourceScanner.listGoogleDriveEntriesIncremental(
            driveClient = driveClient,
            format = "fit",
            watermarkMillis = watermarkMs
        )
        assertFalse("HTTP 503 during resolveFolderHierarchy must mark scan incomplete", failedBatch.isComplete)
    }

    @Test
    @Tst("TST-MIG-070.2")
    fun testDropboxIncrementalUsesContinueIgnoresDeletedAndRecoversFromReset() {
        val mockClient = mockk<DbxClientV2>(relaxed = true)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        every { mockClient.files() } returns mockFiles

        val fileNew = mockk<FileMetadata>(relaxed = true) {
            every { id } returns "id:new1"
            every { name } returns "2026-12-22_new.fit"
            every { pathLower } returns "/fit/2026-12-22_new.fit"
            every { rev } returns "rev_new_1"
            every { serverModified } returns Date(1_766_400_000_000L)
        }
        val deletedEntry = mockk<DeletedMetadata>(relaxed = true) {
            every { name } returns "2026-12-20_deleted.fit"
            every { pathLower } returns "/fit/2026-12-20_deleted.fit"
        }
        val folderEntry = mockk<FolderMetadata>(relaxed = true) {
            every { name } returns "2026.fit"
        }

        // /FIT has a saved cursor that returns delta containing file + deleted + folder
        val continuePage = mockk<ListFolderResult>(relaxed = true) {
            every { entries } returns listOf(deletedEntry, folderEntry, fileNew)
            every { hasMore } returns false
            every { cursor } returns "cursor_fit_v2"
        }
        every { mockFiles.listFolderContinue("cursor_fit_v1") } returns continuePage

        // /Workouts has a stale cursor that triggers Dropbox reset -> falls back to full listFolder
        every { mockFiles.listFolderContinue("cursor_stale") } throws ListFolderContinueErrorException(
            "/files/list_folder/continue",
            "req-reset",
            null,
            ListFolderContinueError.RESET
        )
        val fullWorkoutsBuilder = mockk<DbxUserListFolderBuilder>(relaxed = true)
        val workoutsFile = mockk<FileMetadata>(relaxed = true) {
            every { id } returns "id:recovered"
            every { name } returns "2026-12-21_recovered.fit"
            every { pathLower } returns "/workouts/2026-12-21_recovered.fit"
            every { rev } returns "rev_rec_1"
            every { serverModified } returns Date(1_766_300_000_000L)
        }
        every { fullWorkoutsBuilder.withRecursive(true) } returns fullWorkoutsBuilder
        every { fullWorkoutsBuilder.start() } returns mockk<ListFolderResult>(relaxed = true) {
            every { entries } returns listOf(workoutsFile)
            every { hasMore } returns false
            every { cursor } returns "cursor_workouts_fresh"
        }
        every { mockFiles.listFolderBuilder("/Workouts") } returns fullWorkoutsBuilder

        // Optional paths return benign path/not_found
        val notFoundEx = ListFolderErrorException(
            "/files/list_folder",
            "req-404",
            null,
            ListFolderError.path(LookupError.NOT_FOUND)
        )
        for (missingPath in listOf("/apps/Workouts/FIT", "/Workouts/FIT")) {
            val missingBuilder = mockk<DbxUserListFolderBuilder>(relaxed = true)
            every { missingBuilder.withRecursive(true) } returns missingBuilder
            every { missingBuilder.start() } throws notFoundEx
            every { mockFiles.listFolderBuilder(missingPath) } returns missingBuilder
        }

        val batch = CloudWorkoutSourceScanner.listDropboxEntriesIncremental(
            dbxClient = mockClient,
            format = "fit",
            savedCursors = mapOf("/FIT" to "cursor_fit_v1", "/Workouts" to "cursor_stale")
        )

        assertTrue("Benign path/not_found and recovered reset must keep scan complete", batch.isComplete)
        assertEquals(listOf("2026-12-22_new.fit", "2026-12-21_recovered.fit"), batch.entries.map { it.name })
        assertEquals("cursor_fit_v2", batch.updatedDropboxCursors["/FIT"])
        assertEquals("cursor_workouts_fresh", batch.updatedDropboxCursors["/Workouts"])
        assertTrue(batch.resetDropboxPaths.contains("/Workouts"))
        verify(exactly = 1) { mockFiles.listFolderContinue("cursor_fit_v1") }
        verify(exactly = 1) { mockFiles.listFolderContinue("cursor_stale") }
        verify(exactly = 1) { mockFiles.listFolderBuilder("/Workouts") }
    }

    @Test
    @Tst("TST-MIG-070.5")
    fun testOverlappingSyncIncrementalCallsSerializeViaSyncMutex() = runBlocking {
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot() }
        val firstEntered = CompletableDeferred<Unit>()
        val allowFirstToFinish = CompletableDeferred<Unit>()
        val executionEvents = mutableListOf<String>()

        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            executionEvents.add("enter")
            if (!firstEntered.isCompleted) {
                firstEntered.complete(Unit)
                allowFirstToFinish.await()
            }
            executionEvents.add("exit")
            AutoImportManager.SourceIncrementalBatch(emptyList(), isComplete = true)
        }

        val firstJob = async { AutoImportManager.syncIncremental(mockContext) }
        firstEntered.await()
        assertTrue("isSyncing() must report true while syncMutex is held", AutoImportManager.isSyncing())

        val secondJob = async { AutoImportManager.syncIncremental(mockContext) }
        allowFirstToFinish.complete(Unit)

        firstJob.await()
        secondJob.await()
        assertEquals(listOf("enter", "exit", "enter", "exit"), executionEvents)
        assertFalse(AutoImportManager.isSyncing())
    }

    @Test
    @Tst("TST-MIG-070.2")
    fun testDropboxDownloadFailureWithholdsCursorCommitWhileNonWorkoutZipAdvancesCleanly() = runBlocking {
        every { TrainingApplication.isAutoImportDropboxEnabled() } returns true
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.isAutoImportGoogleDriveEnabled() } returns false
        every { TrainingApplication.uploadToGoogleDrive() } returns false
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot() }

        val store = AutoImportSyncStateStore.forContext(mockContext)
        store.setDropboxCursors(mapOf("/FIT" to "stale_cursor"))

        // Run 1: download fails -> reset path cleared, fresh cursor NOT committed, failed entry NOT ledgered
        AutoImportManager.dropboxIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("dbx_fail", "2026-12-22_ride.fit", "/fit/2026-12-22_ride.fit", 1_766_400_000_000L, "rev_1")
                ),
                isComplete = true,
                updatedDropboxCursors = mapOf("/FIT" to "fresh_cursor_1"),
                resetDropboxPaths = setOf("/FIT")
            )
        }
        AutoImportManager.dropboxDownloader = { _, _, _ -> false }

        val failRun = AutoImportManager.syncIncremental(mockContext)
        assertEquals(1, failRun.failedCount)
        assertNull("Reset path cursor must be cleared and fresh cursor withheld on failure", store.getDropboxCursor("/FIT"))
        assertFalse(store.isProcessedUnchanged(CloudSource.DROPBOX, "dbx_fail", "rev_1"))

        // Run 2: valid .zip containing zero workout files -> skipped, recorded in ledger, cursor committed
        val zipDownloads = mutableListOf<String>()
        AutoImportManager.dropboxIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("dbx_meta_zip", "notes_only.zip", "/fit/notes_only.zip", 1_766_400_100_000L, "rev_z1")
                ),
                isComplete = true,
                updatedDropboxCursors = mapOf("/FIT" to "fresh_cursor_2")
            )
        }
        AutoImportManager.dropboxDownloader = { _, item, targetFile ->
            zipDownloads.add(item.id)
            ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
                zos.putNextEntry(ZipEntry("readme.txt"))
                zos.write("no workouts here".toByteArray())
                zos.closeEntry()
            }
            true
        }

        val zipRun = AutoImportManager.syncIncremental(mockContext)
        assertEquals(0, zipRun.failedCount)
        assertEquals(1, zipRun.skippedCount)
        assertEquals("fresh_cursor_2", store.getDropboxCursor("/FIT"))
        assertTrue(store.isProcessedUnchanged(CloudSource.DROPBOX, "dbx_meta_zip", "rev_z1"))
        assertEquals(listOf("dbx_meta_zip"), zipDownloads)
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testSameSourceWorkoutStillReevaluatesWhenRemoteVersionChanges() = runBlocking {
        // Local DB already holds same-source FIT workout (canFastSkip would return true on UNSEEN)
        AutoImportManager.snapshotProvider = {
            ExistingWorkoutsSnapshot(initialBaseNameSources = mapOf("2026-12-22_same_fit" to WorkoutSource.FIT))
        }

        var version = "2026-12-22T10:00:00Z"
        var modMs = Instant.parse(version).toEpochMilli()
        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("gd_same", "2026-12-22_same_fit.fit", modifiedTimeMillis = modMs, versionToken = version)
                ),
                isComplete = true,
                maxObservedModifiedTimeMillis = modMs
            )
        }
        val downloaded = mutableListOf<String>()
        AutoImportManager.googleDriveDownloader = { _, item, targetFile ->
            downloaded.add(item.id)
            targetFile.writeText("updated-fit")
            true
        }
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), any(), null, false)
        } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 55L)

        // Sync 1: UNSEEN + same-source fast-skip stamps v1 in ledger without downloading
        val run1 = AutoImportManager.syncIncremental(mockContext)
        assertTrue(downloaded.isEmpty())
        assertEquals(1, run1.skippedCount)

        // Sync 2: Remote file modified in place -> VERSION_CHANGED bypasses canFastSkip & downloads (AC-4)
        version = "2026-12-22T12:30:00Z"
        modMs = Instant.parse(version).toEpochMilli()
        val run2 = AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("gd_same"), downloaded)
        assertEquals(1, run2.mergedCount)
    }

    @Test
    @Tst("TST-MIG-070.2")
    fun testDropboxContinueDeletedWatchedFolderClearsCursorWithoutBlockingOtherPaths() {
        val mockClient = mockk<DbxClientV2>(relaxed = true)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        every { mockClient.files() } returns mockFiles

        val healthyFile = mockk<FileMetadata>(relaxed = true) {
            every { id } returns "id:healthy"
            every { name } returns "2026-12-23_ride.fit"
            every { pathLower } returns "/fit/2026-12-23_ride.fit"
            every { rev } returns "rev_h1"
            every { serverModified } returns Date(1_766_500_000_000L)
        }
        every { mockFiles.listFolderContinue("cur_fit") } returns mockk<ListFolderResult>(relaxed = true) {
            every { entries } returns listOf(healthyFile)
            every { hasMore } returns false
            every { cursor } returns "cur_fit_next"
        }
        // Watched folder /Workouts/FIT deleted remotely -> PATH(NOT_FOUND) on continue
        every { mockFiles.listFolderContinue("cur_deleted_folder") } throws ListFolderContinueErrorException(
            "/files/list_folder/continue",
            "req-deleted-dir",
            null,
            ListFolderContinueError.path(LookupError.NOT_FOUND)
        )
        val notFoundEx = ListFolderErrorException(
            "/files/list_folder",
            "req-404",
            null,
            ListFolderError.path(LookupError.NOT_FOUND)
        )
        for (missingPath in listOf("/apps/Workouts/FIT", "/Workouts")) {
            val missingBuilder = mockk<DbxUserListFolderBuilder>(relaxed = true)
            every { missingBuilder.withRecursive(true) } returns missingBuilder
            every { missingBuilder.start() } throws notFoundEx
            every { mockFiles.listFolderBuilder(missingPath) } returns missingBuilder
        }

        val batch = CloudWorkoutSourceScanner.listDropboxEntriesIncremental(
            dbxClient = mockClient,
            format = "fit",
            savedCursors = mapOf("/FIT" to "cur_fit", "/Workouts/FIT" to "cur_deleted_folder")
        )

        assertTrue("Deleted watched folder must not poison scan completeness", batch.isComplete)
        assertTrue("Deleted watched folder cursor must be scheduled for clearing", batch.resetDropboxPaths.contains("/Workouts/FIT"))
        assertEquals("cur_fit_next", batch.updatedDropboxCursors["/FIT"])
        assertEquals(listOf("2026-12-23_ride.fit"), batch.entries.map { it.name })
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testUpdatedInPlaceZipReevaluatesSameSourceInnerWorkout() = runBlocking {
        AutoImportManager.snapshotProvider = {
            ExistingWorkoutsSnapshot(initialBaseNameSources = mapOf("inner_ride" to WorkoutSource.FIT))
        }
        var zipRev = "2026-12-22T10:00:00Z"
        var zipModMs = Instant.parse(zipRev).toEpochMilli()
        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = listOf(
                    AutoImportManager.CloudFileItem("gd_zip_same", "bundle.zip", modifiedTimeMillis = zipModMs, versionToken = zipRev)
                ),
                isComplete = true,
                maxObservedModifiedTimeMillis = zipModMs
            )
        }
        AutoImportManager.googleDriveDownloader = { _, _, targetFile ->
            ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
                zos.putNextEntry(ZipEntry("inner_ride.fit"))
                zos.write("updated-zip-fit".toByteArray())
                zos.closeEntry()
            }
            true
        }
        val importedInner = mutableListOf<String>()
        coEvery {
            LegacyImportEngine.importFromFitResult(any(), any(), null, false)
        } coAnswers {
            importedInner.add(secondArg<File>().name)
            LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 88L)
        }

        // Sync 1: UNSEEN .zip -> inner_ride.fit fast-skipped against same-source snapshot & stamped in ledger
        val run1 = AutoImportManager.syncIncremental(mockContext)
        assertTrue(importedInner.isEmpty())
        assertEquals(1, run1.skippedCount)

        // Sync 2: .zip updated in place -> VERSION_CHANGED bypasses inner canFastSkip and re-evaluates inner_ride.fit
        zipRev = "2026-12-23T00:15:00Z"
        zipModMs = Instant.parse(zipRev).toEpochMilli()
        val run2 = AutoImportManager.syncIncremental(mockContext)
        assertEquals(listOf("inner_ride.fit"), importedInner)
        assertEquals(1, run2.mergedCount)
    }

    @Test
    @Tst("TST-MIG-070.3")
    fun testLargeNewestFirstBootstrapRetainsNewestEntriesAtWatermarkFrontier() = runBlocking {
        val total = AutoImportSyncStateStore.MAX_LEDGER_ENTRIES_PER_SOURCE + 20
        val baseTime = 1_700_000_000_000L
        val items = (1..total).map { idx ->
            val modMs = baseTime + idx * 1_000L
            AutoImportManager.CloudFileItem(
                id = "gd_$idx",
                name = "workout_$idx.fit",
                modifiedTimeMillis = modMs,
                versionToken = modMs.toString()
            )
        }
        // All already locally present as same-source FIT so bootstrap runs fast without disk writes
        val existingNames = (1..total).associate { "workout_$it" to WorkoutSource.FIT }
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot(initialBaseNameSources = existingNames) }
        var syntheticClock = 2_000_000_000_000L
        AutoImportManager.clockProvider = { syntheticClock += 10L; syntheticClock }
        AutoImportManager.googleDriveIncrementalLister = { _, _, _ ->
            AutoImportManager.SourceIncrementalBatch(
                items = items,
                isComplete = true,
                maxObservedModifiedTimeMillis = baseTime + total * 1_000L
            )
        }

        AutoImportManager.syncIncremental(mockContext)

        val store = AutoImportSyncStateStore.forContext(mockContext)
        assertEquals(AutoImportSyncStateStore.MAX_LEDGER_ENTRIES_PER_SOURCE, store.ledgerSize(CloudSource.GOOGLE_DRIVE))
        assertTrue(
            "Newest file at watermark frontier MUST be retained after newest-first bootstrap",
            store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "gd_$total", (baseTime + total * 1_000L).toString())
        )
        assertFalse(
            "Oldest historical file MUST be evicted first",
            store.isProcessedUnchanged(CloudSource.GOOGLE_DRIVE, "gd_1", (baseTime + 1_000L).toString())
        )
    }
}
