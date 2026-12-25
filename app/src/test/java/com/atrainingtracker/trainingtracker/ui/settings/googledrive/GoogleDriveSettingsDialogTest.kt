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

package com.atrainingtracker.trainingtracker.ui.settings.googledrive

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityOptionsCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.exporter.ExportManager
import com.atrainingtracker.trainingtracker.migration.BackupWorker
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unit and behavioral Compose UI test suite verifying Google Drive settings dialog preferences,
 * sibling-safe backup scheduling, canonical red disconnect confirmation with `try/finally`
 * loading reset, and off-Main-thread stuck-export recovery (`REQ-UI-430`, `REQ-SET-156`, `TST-SET-156`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class GoogleDriveSettingsDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var appContext: Context

    private val noopRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) = Unit
        }
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field: Field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        prefs.edit().clear().commit()
        setStaticField(TrainingApplication::class.java, "cAppContext", appContext)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", prefs)
        ExportManager.setRecoveryExecutorForTesting(null)
    }

    @After
    fun tearDown() {
        ExportManager.setRecoveryExecutorForTesting(null)
        unmockkAll()
        TrainingApplication.setUploadToGoogleDrive(false)
        TrainingApplication.setUploadWorkoutsToGoogleDrive(false)
        TrainingApplication.setUploadBackupToGoogleDrive(false)
        TrainingApplication.setUploadToGoogleDriveOnlyOnWifi(false)
        TrainingApplication.deleteGoogleDriveCredential()
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
    }

    @Test
    fun testGoogleDrivePreferences_commitAndReadBack() {
        TrainingApplication.setUploadToGoogleDrive(true)
        assertTrue(TrainingApplication.uploadToGoogleDrive())

        TrainingApplication.setUploadWorkoutsToGoogleDrive(true)
        assertTrue(TrainingApplication.uploadWorkoutsToGoogleDrive())
        TrainingApplication.setUploadWorkoutsToGoogleDrive(false)
        assertFalse(TrainingApplication.uploadWorkoutsToGoogleDrive())

        TrainingApplication.setUploadBackupToGoogleDrive(true)
        assertTrue(TrainingApplication.uploadBackupToGoogleDrive())
        TrainingApplication.setUploadBackupToGoogleDrive(false)
        assertFalse(TrainingApplication.uploadBackupToGoogleDrive())

        TrainingApplication.setUploadToGoogleDriveOnlyOnWifi(true)
        assertTrue(TrainingApplication.uploadToGoogleDriveOnlyOnWifi())
        TrainingApplication.setUploadToGoogleDriveOnlyOnWifi(false)
        assertFalse(TrainingApplication.uploadToGoogleDriveOnlyOnWifi())

        TrainingApplication.storeGoogleDriveCredential("athlete@gmail.com", "dummy_token")
        assertEquals("athlete@gmail.com", TrainingApplication.getGoogleDriveAccountEmail())
    }

    @Test
    fun testBackupIntervalPersistence_updatesSharedPreferences() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)

        prefs.edit().putString("backup_interval_days", "3").apply()
        assertEquals("3", prefs.getString("backup_interval_days", "1"))

        prefs.edit().putString("backup_interval_days", "7").apply()
        assertEquals("7", prefs.getString("backup_interval_days", "1"))
    }

    @Test
    fun testLastBackupTimestamp_readFromPreferences() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)

        assertEquals(0L, prefs.getLong("last_backup_timestamp", 0L))
        val testTs = 1729580000000L
        prefs.edit().putLong("last_backup_timestamp", testTs).apply()
        assertEquals(testTs, prefs.getLong("last_backup_timestamp", 0L))
    }

    @Test
    fun testGoogleDriveSettingsDialog_disconnectedStateWhenNoCredentials() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        TrainingApplication.setUploadToGoogleDrive(true)
        TrainingApplication.deleteGoogleDriveCredential()

        val isConnected = TrainingApplication.uploadToGoogleDrive() &&
            (!TrainingApplication.getGoogleDriveAuthToken().isNullOrBlank() ||
             com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager.hasSignedInAccount(appContext))

        assertFalse("Should evaluate to disconnected when uploadToGoogleDrive is true but credentials/account are missing", isConnected)
    }

    @Tst("TST-SET-156.1")
    @Test
    fun googleDriveSettingsDialog_connectedSaveEnablesAutomatedBackups_disconnectedSaveDoesNot_tstSet156_1() {
        if (!GoogleDriveAuthManager.isSupported) return

        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        prefs.edit().putBoolean("automated_backups", false).commit()
        TrainingApplication.storeGoogleDriveCredential("athlete@gmail.com", "bearer_token")
        TrainingApplication.setUploadToGoogleDrive(true)
        TrainingApplication.setUploadBackupToGoogleDrive(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit
        mockkStatic(ExportManager::class)
        every { ExportManager.recoverStuckGoogleDriveExportsAsync(any()) } returns Unit

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides noopRegistryOwner) {
                ATrainingTrackerTheme {
                    GoogleDriveSettingsDialog(onDismiss = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(appContext.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            "Saving connected Google Drive dialog with uploadBackup=true must set automated_backups=true",
            prefs.getBoolean("automated_backups", false)
        )
        verify(atLeast = 1) { BackupWorker.schedule(any()) }
    }

    @Tst("TST-SET-156.1")
    @Test
    fun googleDriveSettingsDialog_disconnectedSaveDoesNotReenableDisabledAutomatedBackups_tstSet156_1() {
        if (!GoogleDriveAuthManager.isSupported) return

        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        prefs.edit().putBoolean("automated_backups", false).commit()
        TrainingApplication.deleteGoogleDriveCredential()
        TrainingApplication.setUploadToGoogleDrive(false)
        TrainingApplication.setUploadBackupToGoogleDrive(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides noopRegistryOwner) {
                ATrainingTrackerTheme {
                    GoogleDriveSettingsDialog(onDismiss = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(appContext.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertFalse(
            "Saving disconnected Google Drive dialog must NOT re-enable disabled local automated_backups",
            prefs.getBoolean("automated_backups", true)
        )
    }

    @Tst("TST-SET-156.2")
    @Test
    fun googleDriveSettingsDialog_disconnectConfirms_resetsIsLoadingOnError_andReschedulesOnSuccess_tstSet156_2() {
        if (!GoogleDriveAuthManager.isSupported) return

        TrainingApplication.storeGoogleDriveCredential("athlete@gmail.com", "bearer_token")
        TrainingApplication.setUploadToGoogleDrive(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit
        mockkObject(GoogleDriveAuthManager)
        var shouldThrow = true
        coEvery { GoogleDriveAuthManager.disconnect(any()) } answers {
            if (shouldThrow) throw IllegalStateException("Simulated GMS disconnect failure")
            TrainingApplication.deleteGoogleDriveCredential()
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides noopRegistryOwner) {
                ATrainingTrackerTheme {
                    GoogleDriveSettingsDialog(onDismiss = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Tap Disconnect -> confirmation dialog appears; Cancel leaves state untouched
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_disconnect))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_disconnect_dialog_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("cloud_disconnect_cancel_button").performClick()
        composeTestRule.waitForIdle()
        coVerify(exactly = 0) { GoogleDriveAuthManager.disconnect(any()) }

        // 2. Confirm when disconnect throws -> no crash, error displayed, isLoading reset in finally
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_disconnect))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cloud_disconnect_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("cloud_settings_loading_indicator").assertDoesNotExist()
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_error_generic))
            .assertIsDisplayed()

        // 3. Confirm when disconnect succeeds -> disconnects cleanly and reschedules BackupWorker
        shouldThrow = false
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_disconnect))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cloud_disconnect_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("cloud_settings_loading_indicator").assertDoesNotExist()
        composeTestRule.onNodeWithText(appContext.getString(R.string.google_drive_connect_prompt))
            .assertIsDisplayed()
        verify(atLeast = 1) { BackupWorker.schedule(any()) }
    }

    @Tst("TST-SET-156.4")
    @Test
    fun googleDriveSettingsDialog_saveRunsExportRecoveryOffMainThreadAndSurvivesDismiss_tstSet156_4() {
        if (!GoogleDriveAuthManager.isSupported) return

        TrainingApplication.storeGoogleDriveCredential("athlete@gmail.com", "bearer_token")
        TrainingApplication.setUploadToGoogleDrive(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit

        val bgExecutor = Executors.newSingleThreadExecutor()
        val recoveryCompleted = CountDownLatch(1)
        val ranOffMainThread = AtomicBoolean(false)
        ExportManager.setRecoveryExecutorForTesting { runnable ->
            bgExecutor.execute {
                ranOffMainThread.set(Looper.myLooper() != Looper.getMainLooper())
                runnable.run()
                recoveryCompleted.countDown()
            }
        }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides noopRegistryOwner) {
                    ATrainingTrackerTheme {
                        var visible by remember { mutableStateOf(true) }
                        if (visible) {
                            GoogleDriveSettingsDialog(onDismiss = { visible = false })
                        }
                    }
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(appContext.getString(R.string.save)).performClick()
            composeTestRule.waitForIdle()

            assertTrue(
                "Async stuck export recovery must complete even after dialog dismisses",
                recoveryCompleted.await(5, TimeUnit.SECONDS)
            )
            assertTrue(
                "ExportManager.recoverStuckGoogleDriveExports must execute strictly off Main Thread",
                ranOffMainThread.get()
            )
        } finally {
            bgExecutor.shutdownNow()
        }
    }
}
