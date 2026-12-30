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

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectWorkoutSyncWorker
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.dropbox.core.oauth.DbxCredential
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.regex.Pattern

/**
 * Unit tests verifying `ImportStatus.MERGED` / `mergedCount` reporting across single-file (FIT/TCX/GPX),
 * multi-file, Strava bulk archive, cloud recovery, `AutoImportManager` (including Health Connect
 * non-duplication on `MERGED`), and 9-language localization parity (`REQ-MIG-063.5`, `TST-MIG-063.5`).
 */
// Linked test specs: TST-MIG-063.5
@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreViewModelMergeTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApp: Application
    private lateinit var mockContext: Context
    private lateinit var mockResolver: ContentResolver
    private lateinit var tempCacheDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tempCacheDir = java.nio.file.Files.createTempDirectory("merge_vm_test").toFile()
        mockApp = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        mockResolver = mockk(relaxed = true)

        every { mockApp.applicationContext } returns mockApp
        every { mockContext.applicationContext } returns mockApp
        every { mockContext.cacheDir } returns tempCacheDir
        every { mockApp.cacheDir } returns tempCacheDir
        every { mockContext.filesDir } returns tempCacheDir
        every { mockApp.filesDir } returns tempCacheDir
        every { mockContext.contentResolver } returns mockResolver

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.w(any(), any<String>(), any()) } returns 0
        every { android.util.Log.e(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any<String>(), any()) } returns 0

        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.SettingsDataStore.createForTesting(
                mockApp,
                com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.createForTesting(
                mockApp,
                dataStoreOverride = com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )

        mockkStatic(androidx.preference.PreferenceManager::class)
        every { androidx.preference.PreferenceManager.getDefaultSharedPreferences(any()) } returns mockk(relaxed = true)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.uploadImportedWorkoutsToStrava() } returns false
        every { TrainingApplication.getClusterTolEndpoints() } returns 200f
        every { TrainingApplication.getClusterTolApex() } returns 500f
        every { TrainingApplication.getClusterTolDistance() } returns 0.1f
        every { TrainingApplication.getClusterTolAltitudePos() } returns 500f
        every { TrainingApplication.useSportTypeForClustering() } returns true
        every { TrainingApplication.useAltitudePosForClustering() } returns false
        every { TrainingApplication.getClusterScoreThreshold() } returns 0.6f
        every { TrainingApplication.askOnNewClusterDuringImport() } returns false
        every { TrainingApplication.isAutoImportEnabled() } returns true
        every { TrainingApplication.isAutoImportDropboxEnabled() } returns true
        every { TrainingApplication.isAutoImportGoogleDriveEnabled() } returns false
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.uploadToGoogleDrive() } returns false
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.getAutoImportFormat() } returns "all"
        every { TrainingApplication.isSyncImportedWorkoutsToHealthConnect() } returns true
        every { TrainingApplication.getAutoImportLastSyncTime() } returns 0L
        every { TrainingApplication.getAutoImportLastSyncResult() } returns ""
        every { TrainingApplication.setAutoImportLastSyncTime(any()) } returns Unit
        every { TrainingApplication.setAutoImportLastSyncResult(any()) } returns Unit

        mockkObject(ExistingWorkoutsSnapshot.Companion)
        every { ExistingWorkoutsSnapshot.create(any()) } returns ExistingWorkoutsSnapshot()

        mockkObject(ImportFileValidator)
        mockkObject(LegacyImportEngine)
        mockkObject(StravaBulkExportImporter)
        mockkObject(HealthConnectWorkoutSyncWorker.Companion)
    }

    @After
    fun tearDown() {
        AutoImportManager.resetForTesting()
        WorkoutRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        Dispatchers.resetMain()
        unmockkAll()
        tempCacheDir.deleteRecursively()
    }

    @Test
    fun singleFileMerge_acrossFitTcxGpx_emitsSingleMergedSuccessWithWorkoutId() = runTest(testDispatcher) {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        every { mockContext.getString(R.string.import_single_merged_success) } returns "Merged missing sensor data into existing workout."

        val vm = BackupRestoreViewModel(mockApp, testDispatcher)
        for (ext in listOf("fit", "tcx", "gpx")) {
            val uri = mockk<Uri>(relaxed = true)
            every { ImportFileValidator.resolveDisplayName(mockContext, uri) } returns "2026-06-01.$ext"
            every { mockResolver.openInputStream(uri) } returns ByteArrayInputStream("data".toByteArray())
            coEvery { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 55L)
            coEvery { LegacyImportEngine.importFromTcxResult(any(), any(), any(), any()) } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 55L)
            coEvery { LegacyImportEngine.importFromGpxResult(any(), any(), any(), any()) } returns LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 55L)

            val job = vm.importWorkoutFiles(mockContext, listOf(uri), ext, testDispatcher)
            advanceUntilIdle()
            job.join()

            val state = vm.uiState.value as BackupRestoreViewModel.UiState.Success
            assertEquals("Merged missing sensor data into existing workout.", state.message)
            assertEquals(55L, state.importedWorkoutId)
        }
        coVerify(atLeast = 3) { mockWorkoutRepo.loadAllWorkouts() }
    }

    @Test
    fun multiFileBatchAndCloudRecovery_reportDistinctMergedCountsAndReconcileOnMergedOnly() = runTest(testDispatcher) {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)

        every {
            mockContext.getString(R.string.import_fit_summary_with_merged, 1, 1, 1)
        } returns "Imported 1, merged 1, skipped 1."
        every {
            mockApp.getString(R.string.legacy_import__finished_with_merged, 0, 2, 1, 3)
        } returns "Import finished: 0 imported, 2 merged, 1 skipped out of 3 files scanned."

        // Cross-format snapshot: 2026-06-01 stored as TCX -> incoming 2026-06-01.fit must NOT fast-skip!
        every { ExistingWorkoutsSnapshot.create(any()) } returns ExistingWorkoutsSnapshot(
            initialBaseNameSources = mapOf(
                "2026-06-01" to WorkoutSource.TCX,
                "2026-06-02" to WorkoutSource.FIT
            )
        )

        val uriMerged = mockk<Uri>(relaxed = true)
        val uriSkipped = mockk<Uri>(relaxed = true)
        val uriNew = mockk<Uri>(relaxed = true)
        every { ImportFileValidator.resolveDisplayName(mockContext, uriMerged) } returns "2026-06-01.fit"
        every { ImportFileValidator.resolveDisplayName(mockContext, uriSkipped) } returns "2026-06-02.fit"
        every { ImportFileValidator.resolveDisplayName(mockContext, uriNew) } returns "2026-06-03.fit"
        every { mockResolver.openInputStream(any()) } answers { ByteArrayInputStream("fit".toByteArray()) }

        coEvery { LegacyImportEngine.importFromFitResult(any(), match { it.name == "2026-06-01.fit" }, any(), any()) } returns
            LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 101L)
        coEvery { LegacyImportEngine.importFromFitResult(any(), match { it.name == "2026-06-03.fit" }, any(), any()) } returns
            LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.SUCCESS, 102L)

        val vm = BackupRestoreViewModel(mockApp, testDispatcher)
        val batchJob = vm.importWorkoutFiles(mockContext, listOf(uriMerged, uriSkipped, uriNew), "fit", testDispatcher)
        advanceUntilIdle()
        batchJob.join()

        val batchState = vm.uiState.value as BackupRestoreViewModel.UiState.Success
        assertEquals("Imported 1, merged 1, skipped 1.", batchState.message)
        assertEquals(102L, batchState.importedWorkoutId)

        // Cloud recovery with 0 imported, 2 merged -> must still trigger reconcileBulkImportBatch!
        coEvery { LegacyImportEngine.bulkRecoverFromDropbox(any(), any(), any(), any()) } returns
            LegacyImportEngine.RecoveryResult(importedCount = 0, skippedCount = 1, failedCount = 0, totalScanned = 3, mergedCount = 2)
        val cloudJob = vm.bulkRecoverLegacyData(mockContext, "all", testDispatcher)
        advanceUntilIdle()
        cloudJob.join()

        val cloudState = vm.uiState.value as BackupRestoreViewModel.UiState.Success
        assertEquals("Import finished: 0 imported, 2 merged, 1 skipped out of 3 files scanned.", cloudState.message)
        verify(atLeast = 2) { mockWorkoutRepo.notifyHistoricalPowerBenchmarksUpdated(-1L) }
    }

    @Test
    fun autoImportManager_crossFormatMerge_doesNotFastSkipOrReEnqueueHealthConnect() = runTest {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        WorkoutRepository.resetForTesting(mockWorkoutRepo)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        every {
            mockApp.getString(R.string.auto_import_status_success_with_merged, 0, 1, 0)
        } returns "0 imported, 1 merged, 0 skipped"

        AutoImportManager.snapshotProvider = {
            ExistingWorkoutsSnapshot(initialBaseNameSources = mapOf("2026-06-01" to WorkoutSource.TCX))
        }
        AutoImportManager.dropboxLister = { _, _, _ ->
            listOf(AutoImportManager.CloudFileItem("id1", "2026-06-01.fit", "/FIT/2026-06-01.fit"))
        }
        AutoImportManager.dropboxDownloader = { _, _, target ->
            target.writeText("fit-bytes")
            true
        }
        coEvery { LegacyImportEngine.importFromFitResult(any(), any(), any(), any()) } returns
            LegacyImportEngine.ImportResult(LegacyImportEngine.ImportStatus.MERGED, 88L)

        val result = AutoImportManager.syncIncremental(mockContext)

        assertEquals(0, result.importedCount)
        assertEquals(1, result.mergedCount)
        assertEquals(0, result.skippedCount)
        assertEquals(1, result.totalProcessed)
        verify(exactly = 0) { HealthConnectWorkoutSyncWorker.enqueue(any(), any()) }
        verify { TrainingApplication.setAutoImportLastSyncResult("0 imported, 1 merged, 0 skipped") }
    }

    @Test
    fun nineLocaleMergedSummaryStrings_haveCompleteParityAndMatchingFormatSpecifiers() {
        val keys = listOf(
            "import_single_merged_success",
            "import_fit_summary_with_merged",
            "import_fit_summary_with_merged_and_errors",
            "import_strava_archive_summary_with_merged",
            "import_strava_archive_summary_with_merged_and_errors",
            "legacy_import__finished_with_merged",
            "legacy_import__finished_with_merged_and_failed"
        )
        val specifierRegex = Pattern.compile("%(?:\\d+\\$)?[sdf]")
        fun specifiers(text: String): List<String> {
            val out = mutableListOf<String>()
            val m = specifierRegex.matcher(text)
            while (m.find()) out.add(m.group())
            return out.sorted()
        }

        val defaultStrings = LocalizationTestCache.getStrings("values", "strings.xml")
        for (key in keys) {
            val defaultVal = defaultStrings[key]?.trim()
            assertNotNull("Default strings.xml missing $key", defaultVal)
            assertFalse("Default strings.xml empty $key", defaultVal!!.isEmpty())
            val expectedSpecs = specifiers(defaultVal)

            for (locale in LocalizationTestCache.LOCALES) {
                val locVal = LocalizationTestCache.getStrings(locale, "strings.xml")[key]?.trim()
                assertNotNull("Locale $locale missing $key", locVal)
                assertFalse("Locale $locale empty $key", locVal!!.isEmpty())
                assertEquals("Specifier mismatch for $key in $locale", expectedSpecs, specifiers(locVal))
            }
        }
    }
}
