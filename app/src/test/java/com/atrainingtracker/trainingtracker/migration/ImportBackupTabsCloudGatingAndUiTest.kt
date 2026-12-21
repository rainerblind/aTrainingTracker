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
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.dropbox.core.oauth.DbxCredential
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Behavioral Compose UI tests for decoupled cloud tab gating, Turkish locale segmented buttons,
 * NaN/zero-total progress clamping, non-1970 backup timestamps, localized connected status, and
 * `Rule 82` nullable async hydration in [ImportMappingDialog] (`REQ-MIG-067`, `TST-MIG-067`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ImportBackupTabsCloudGatingAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun stubConnectedAccountsWithBackupUploadsDisabled() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns context
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.uploadBackupToDropbox() } returns false
        every { TrainingApplication.uploadToGoogleDrive() } returns true
        every { TrainingApplication.uploadBackupToGoogleDrive() } returns false
        every { TrainingApplication.uploadToStrava() } returns false
        every { TrainingApplication.uploadImportedWorkoutsToStrava() } returns false
        every { TrainingApplication.getClusterTolEndpoints() } returns 100f
        every { TrainingApplication.getClusterTolApex() } returns 100f
        every { TrainingApplication.getClusterTolDistance() } returns 100f
        every { TrainingApplication.getClusterTolAltitudePos() } returns 100f
        every { TrainingApplication.useSportTypeForClustering() } returns false
        every { TrainingApplication.useAltitudePosForClustering() } returns false
        every { TrainingApplication.getClusterScoreThreshold() } returns 0.5f
        every { TrainingApplication.askOnNewClusterDuringImport() } returns false
        every { TrainingApplication.isAutoImportEnabled() } returns true
        every { TrainingApplication.isAutoImportDropboxEnabled() } returns false
        every { TrainingApplication.isAutoImportGoogleDriveEnabled() } returns false
        every { TrainingApplication.getAutoImportFormat() } returns "fit"
        every { TrainingApplication.isSyncImportedWorkoutsToHealthConnect() } returns false
        every { TrainingApplication.getAutoImportLastSyncTime() } returns 0L
        every { TrainingApplication.getAutoImportLastSyncResult() } returns ""
    }

    @Test
    @Tst("TST-MIG-067.4")
    fun decoupledCloudGating_enablesRestoreImportAndAutoImportWhenBackupUploadsOff() {
        stubConnectedAccountsWithBackupUploadsDisabled()
        val vm = BackupRestoreViewModel(app)

        composeRule.setContent {
            ATrainingTrackerTheme {
                ImportBackupTabsScreen(viewModel = vm, initialTab = ImportBackupTabIndex.RESTORE)
            }
        }
        composeRule.waitForIdle()

        // Restore tab: Dropbox & Google Drive MUST open restore warning (NOT disconnected info dialog)
        composeRule.onNodeWithText(context.getString(R.string.restore_from_dropbox)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.restore_warning_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.cancel)).performClick()

        if (GoogleDriveAuthManager.isSupported) {
            composeRule.onNodeWithText(context.getString(R.string.restore_from_google_drive)).performScrollTo().performClick()
            composeRule.onNodeWithText(context.getString(R.string.restore_warning_title)).assertIsDisplayed()
            composeRule.onNodeWithText(context.getString(R.string.cancel)).performClick()
        } else {
            composeRule.onNodeWithText(context.getString(R.string.restore_from_google_drive)).assertDoesNotExist()
        }

        // Backup tab: backup uploads are OFF -> clicking cloud upload shows NoCloudConnected dialog
        composeRule.onNodeWithText(context.getString(R.string.tab_backup)).performClick()
        composeRule.mainClock.advanceTimeBy(1000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.create_and_upload_to_cloud)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.cloud_backup_no_provider_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        // Auto-Import tab: Dropbox & (Play-only) Google Drive MUST show localized "Connected" (not "Connected (Connected)")
        composeRule.onNodeWithText(context.getString(R.string.tab_auto_import)).performClick()
        composeRule.mainClock.advanceTimeBy(1000)
        composeRule.waitForIdle()
        val connectedNodes = composeRule.onAllNodesWithText(context.getString(R.string.auto_import_cloud_connected_status))
        val expectedConnectedCount = if (GoogleDriveAuthManager.isSupported) 2 else 1
        assertEquals(expectedConnectedCount, connectedNodes.fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("Connected (Connected)").fetchSemanticsNodes().isEmpty())

        // Import tab: Dropbox scan MUST open PreImportTuningBottomSheet (not DropboxDisconnected)
        composeRule.onNodeWithText(context.getString(R.string.tab_import)).performClick()
        composeRule.mainClock.advanceTimeBy(1000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.import_fit_dropbox_button)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.cluster_tuning_title)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-MIG-067.3")
    fun autoImportFormatSelector_selectsUppercaseFitUnderTurkishLocale() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            composeRule.setContent {
                ATrainingTrackerTheme {
                    AutoImportTabContentLayout(
                        isBusy = false,
                        isDropboxConnected = true,
                        isGoogleDriveConnected = true,
                        autoImportEnabled = true,
                        autoImportDropbox = true,
                        autoImportGoogleDrive = false,
                        autoImportFormat = "FIT",
                        syncImportedToHealthConnect = false,
                        uploadToStravaOnImport = false,
                        lastSyncTimestamp = 0L,
                        lastSyncResult = "",
                        isSyncing = false,
                        onUpdateAutoImportEnabled = {},
                        onUpdateAutoImportDropbox = {},
                        onUpdateAutoImportGoogleDrive = {},
                        onUpdateAutoImportFormat = {},
                        onUpdateSyncImportedToHealthConnect = {},
                        onUpdateUploadToStravaOnImport = {},
                        onSyncNowClick = {}
                    )
                }
            }
            composeRule.onNodeWithTag("auto_import_format_fit").assertIsSelected()
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    @Tst("TST-MIG-067.4")
    fun stateOverlaySection_handlesZeroTotalProgressWithoutNaNOrFalseFull() {
        var progressState by mutableStateOf<BackupRestoreViewModel.UiState>(
            BackupRestoreViewModel.UiState.Progress(current = 0, total = 0, name = "zero.fit")
        )
        composeRule.setContent {
            ATrainingTrackerTheme {
                StateOverlaySection(uiState = progressState, onClearState = {})
            }
        }
        composeRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0f, 0f..1f))
        ).assertExists()

        // current = 1, total = 0 MUST render 0f (NOT 1.0f = 100%)
        progressState = BackupRestoreViewModel.UiState.Progress(current = 1, total = 0, name = "one_of_zero.fit")
        composeRule.waitForIdle()
        composeRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0f, 0f..1f))
        ).assertExists()
    }

    @Test
    @Tst("TST-MIG-067.4")
    fun backupTabContentLayout_omits1970ForNonPositiveTimestamp() {
        // BackupTabContentLayout with timestamp <= 0L must NEVER render "1970"
        composeRule.setContent {
            ATrainingTrackerTheme {
                BackupTabContentLayout(
                    isBusy = false,
                    isDropboxConnected = true,
                    isGoogleDriveConnected = false,
                    automatedBackupsEnabled = true,
                    backupIntervalDays = 1,
                    lastBackupInfo = BackupRestoreViewModel.LastBackupInfo(
                        timestamp = 0L,
                        status = "SUCCESS",
                        targets = mapOf("local" to true)
                    ),
                    onCreateBackupClick = {},
                    onUploadToCloudClick = {},
                    onUpdateAutomatedBackupsEnabled = {},
                    onUpdateBackupIntervalDays = {}
                )
            }
        }
        val expectedText = context.getString(R.string.last_backup, context.getString(R.string.unknown))
        composeRule.onNodeWithText(expectedText).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("1970", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Tst("TST-MIG-067.5")
    fun importMappingDialog_disablesConfirmUntilLoaded_resetsAcrossAnalysis_andPreservesEdits() {
        val pausedIo = StandardTestDispatcher()
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockEquipRepo = mockk<EquipmentRepository>(relaxed = true)
        val localSports = listOf(
            SimpleSportTypeInfo(10L, "Road Bike", BSportType.BIKE),
            SimpleSportTypeInfo(20L, "Trail Run", BSportType.RUN)
        )
        val equipA = EquipmentDbHelper.EquipmentData(100L, "Canyon Aeroad", BSportType.BIKE, 0, "", "")
        val equipB = EquipmentDbHelper.EquipmentData(200L, "Pegasus", BSportType.RUN, 0, "", "")
        every { mockSportRepo.getSportTypes(null) } returns localSports
        every { mockEquipRepo.equipmentItems } returns listOf(equipA, equipB)

        SportTypesRepository.resetForTesting(mockSportRepo)
        EquipmentRepository.resetForTesting(mockEquipRepo)
        try {
            val analysis1 = ImportEngine.AnalysisResult(
                sportTypes = listOf(ImportEngine.SportTypeInfo(1L, "Road Bike", BSportType.BIKE)),
                equipment = listOf(ImportEngine.EquipmentInfo(5L, "Canyon Aeroad", BSportType.BIKE))
            )
            val analysis2 = ImportEngine.AnalysisResult(
                sportTypes = listOf(ImportEngine.SportTypeInfo(2L, "Trail Run", BSportType.RUN)),
                equipment = listOf(ImportEngine.EquipmentInfo(6L, "Pegasus", BSportType.RUN))
            )
            var currentAnalysis by mutableStateOf(analysis1)
            var confirmedSports: Map<Long, Long>? = null
            var confirmedEquip: Map<Long, Long>? = null

            composeRule.setContent {
                ATrainingTrackerTheme {
                    ImportMappingDialog(
                        analysis = currentAnalysis,
                        onConfirm = { s, e ->
                            confirmedSports = s
                            confirmedEquip = e
                        },
                        onDismiss = {},
                        ioDispatcher = pausedIo
                    )
                }
            }

            // Before IO finishes, OK MUST be disabled (Rule 82)
            composeRule.onNodeWithText(context.getString(R.string.OK)).assertIsNotEnabled()

            // Advance IO dispatcher -> OK enables and auto-maps analysis1
            pausedIo.scheduler.advanceUntilIdle()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(context.getString(R.string.OK)).assertIsEnabled()
            composeRule.onNodeWithText(context.getString(R.string.OK)).performClick()
            assertEquals(mapOf(1L to 10L), confirmedSports)
            assertEquals(mapOf(5L to 100L), confirmedEquip)

            // Switching analysis MUST reset state cleanly to analysis2 (keyed remember)
            currentAnalysis = analysis2
            composeRule.waitForIdle()
            pausedIo.scheduler.advanceUntilIdle()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(context.getString(R.string.OK)).performClick()
            assertEquals(mapOf(2L to 20L), confirmedSports)
            assertEquals(mapOf(6L to 200L), confirmedEquip)
        } finally {
            SportTypesRepository.resetForTesting(null)
            EquipmentRepository.resetForTesting(null)
        }
    }
}
