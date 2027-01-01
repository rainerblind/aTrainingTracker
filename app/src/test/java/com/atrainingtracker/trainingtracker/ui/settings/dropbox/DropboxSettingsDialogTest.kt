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

package com.atrainingtracker.trainingtracker.ui.settings.dropbox

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.migration.BackupWorker
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.cloud.CloudDisconnectConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.dropbox.core.oauth.DbxCredential
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field

/**
 * Unit and behavioral Compose UI test suite verifying Dropbox settings dialog context unwrapping,
 * single-authority credential capture, sibling-safe automated backup persistence, canonical red
 * disconnect confirmation, and 9-locale parity (`REQ-UI-152`, `REQ-SET-156`, `TST-SET-156`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class DropboxSettingsDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var activity: Activity
    private lateinit var appContext: Context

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
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        unmockkAll()
        TrainingApplication.deleteDropboxCredential()
        TrainingApplication.setUploadToDropbox(false)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", null)
        setStaticField(TrainingApplication::class.java, "cAppContext", null)
    }

    @Test
    fun testFindActivity_withDirectActivity_returnsActivity() {
        val result = activity.findActivity()
        assertSame("Direct Activity context must return itself", activity, result)
    }

    @Test
    fun testFindActivity_withSingleContextWrapper_unwrapsActivity() {
        val wrapper = ContextWrapper(activity)
        val result = wrapper.findActivity()
        assertSame("Single ContextWrapper must resolve the wrapped Activity", activity, result)
    }

    @Test
    fun testFindActivity_withContextThemeWrapper_unwrapsActivity() {
        val themeWrapper = ContextThemeWrapper(activity, android.R.style.Theme_Material)
        val result = themeWrapper.findActivity()
        assertSame("ContextThemeWrapper must resolve the underlying Activity", activity, result)
    }

    @Test
    fun testFindActivity_withDeeplyNestedContextWrappers_unwrapsActivity() {
        val level1 = ContextThemeWrapper(activity, android.R.style.Theme_Material)
        val level2 = ContextWrapper(level1)
        val level3 = ContextWrapper(level2)
        val result = level3.findActivity()
        assertSame("Deeply nested ContextWrappers must recursively resolve the underlying Activity", activity, result)
    }

    @Test
    fun testFindActivity_withNonActivityContext_returnsNull() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val result = appContext.findActivity()
        assertNull("Plain non-Activity ApplicationContext must return null", result)
    }

    @Test
    fun testSingleAuthorityCredentialCapture_persistsCredentialAndEnablesUpload() {
        val cred = DbxCredential("test_oauth_access_token_xyz")

        // Initial state: not connected
        TrainingApplication.deleteDropboxCredential()
        TrainingApplication.setUploadToDropbox(false)
        assertFalse(TrainingApplication.uploadToDropbox())
        assertNull(TrainingApplication.readDropboxCredential())

        // Simulate single authority credential capture in DropboxSettingsDialog
        TrainingApplication.storeDropboxCredential(cred)
        TrainingApplication.setUploadToDropbox(true)

        // Verify persistence and state resolution
        assertTrue(TrainingApplication.uploadToDropbox())
        val savedCred = TrainingApplication.readDropboxCredential()
        assertNotNull(savedCred)
        assertEquals("test_oauth_access_token_xyz", savedCred?.accessToken)
        assertTrue(
            "Upload flag and valid credential MUST both be present for isConnected",
            TrainingApplication.uploadToDropbox() && TrainingApplication.readDropboxCredential() != null
        )

        // Simulate credential revocation
        TrainingApplication.deleteDropboxCredential()
        TrainingApplication.setUploadToDropbox(false)
        assertFalse(TrainingApplication.uploadToDropbox())
        assertNull(TrainingApplication.readDropboxCredential())
    }

    @Test
    fun testGranularDropboxPreferences_commitAndReadBack() {
        // Workout upload toggle
        TrainingApplication.setUploadWorkoutsToDropbox(true)
        assertTrue(TrainingApplication.uploadWorkoutsToDropbox())
        TrainingApplication.setUploadWorkoutsToDropbox(false)
        assertFalse(TrainingApplication.uploadWorkoutsToDropbox())

        // Database backup toggle
        TrainingApplication.setUploadBackupToDropbox(true)
        assertTrue(TrainingApplication.uploadBackupToDropbox())
        TrainingApplication.setUploadBackupToDropbox(false)
        assertFalse(TrainingApplication.uploadBackupToDropbox())

        // Wi-Fi only restriction toggle
        TrainingApplication.setUploadToDropboxOnlyOnWifi(true)
        assertTrue(TrainingApplication.uploadToDropboxOnlyOnWifi())
        TrainingApplication.setUploadToDropboxOnlyOnWifi(false)
        assertFalse(TrainingApplication.uploadToDropboxOnlyOnWifi())

        // Account email persistence
        TrainingApplication.setDropboxAccountEmail("athlete@dropbox.com")
        assertEquals("athlete@dropbox.com", TrainingApplication.getDropboxAccountEmail())
        TrainingApplication.deleteDropboxCredential()
        assertNull(TrainingApplication.getDropboxAccountEmail())
    }

    @Test
    fun testBackupIntervalPersistence_updatesSharedPreferences() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)

        prefs.edit().putString("backup_interval_days", "7").apply()
        assertEquals("7", prefs.getString("backup_interval_days", "1"))

        prefs.edit().putString("backup_interval_days", "30").apply()
        assertEquals("30", prefs.getString("backup_interval_days", "1"))
    }

    @Tst("TST-SET-156.1")
    @Test
    fun dropboxSettingsDialog_disablingBackupPreservesAutomatedBackups_andDisconnectedSaveDoesNotReenable_tstSet156_1() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        prefs.edit().putBoolean("automated_backups", true).commit()
        TrainingApplication.storeDropboxCredential(DbxCredential("dbx_token_1"))
        TrainingApplication.setUploadToDropbox(true)
        TrainingApplication.setUploadBackupToDropbox(true)
        TrainingApplication.setUploadToGoogleDrive(true)
        TrainingApplication.setUploadBackupToGoogleDrive(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit

        var dismissCount = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DropboxSettingsDialog(onDismiss = { dismissCount++ })
            }
        }
        composeTestRule.waitForIdle()

        // Turn Dropbox backup OFF and Save -> must NOT clobber automated_backups to false
        composeTestRule.onNodeWithTag("cloud_upload_backup_switch")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithText(appContext.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, dismissCount)
        assertFalse(TrainingApplication.uploadBackupToDropbox())
        assertTrue(
            "Disabling Dropbox backup must NOT clobber shared automated_backups flag",
            prefs.getBoolean("automated_backups", false)
        )
        verify(atLeast = 1) { BackupWorker.schedule(any()) }
    }

    @Tst("TST-SET-156.1")
    @Test
    fun dropboxSettingsDialog_disconnectedSaveDoesNotReenableDisabledAutomatedBackups_tstSet156_1() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        prefs.edit().putBoolean("automated_backups", false).commit()
        TrainingApplication.deleteDropboxCredential()
        TrainingApplication.setUploadToDropbox(false)
        TrainingApplication.setUploadBackupToDropbox(true)

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DropboxSettingsDialog(onDismiss = {})
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(appContext.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertFalse(
            "Saving a disconnected Dropbox dialog must NOT silently re-enable disabled local automated_backups",
            prefs.getBoolean("automated_backups", true)
        )
    }

    @Tst("TST-SET-156.2")
    @Test
    fun dropboxSettingsDialog_disconnectShowsConfirmationCancelPreservesAndConfirmRevokesAndReschedules_tstSet156_2() {
        TrainingApplication.storeDropboxCredential(DbxCredential("dbx_token_disconnect"))
        TrainingApplication.setUploadToDropbox(true)
        TrainingApplication.setDropboxAccountEmail("athlete@dropbox.com")

        mockkObject(BackupWorker.Companion)
        every { BackupWorker.schedule(any()) } returns Unit

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                DropboxSettingsDialog(onDismiss = {})
            }
        }
        composeTestRule.waitForIdle()

        // 1. Tapping Disconnect opens canonical red confirmation dialog without revoking yet
        composeTestRule.onNodeWithText(appContext.getString(R.string.dropbox_disconnect))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(appContext.getString(R.string.dropbox_disconnect_dialog_title))
            .assertIsDisplayed()
        assertNotNull("Credentials must remain intact before confirmation", TrainingApplication.readDropboxCredential())

        // 2. Tapping Cancel preserves credentials and closes confirmation dialog
        composeTestRule.onNodeWithTag("cloud_disconnect_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(appContext.getString(R.string.dropbox_disconnect_dialog_title))
            .assertDoesNotExist()
        assertTrue(TrainingApplication.uploadToDropbox())
        assertNotNull(TrainingApplication.readDropboxCredential())

        // 3. Confirming revokes credentials, reschedules BackupWorker, and resets loading state
        composeTestRule.onNodeWithText(appContext.getString(R.string.dropbox_disconnect))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cloud_disconnect_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertFalse(TrainingApplication.uploadToDropbox())
        assertNull(TrainingApplication.readDropboxCredential())
        assertNull(TrainingApplication.getDropboxAccountEmail())
        composeTestRule.onNodeWithTag("cloud_settings_loading_indicator").assertDoesNotExist()
        verify(atLeast = 1) { BackupWorker.schedule(any()) }
    }

    @Tst("TST-SET-156.5")
    @Test
    fun cloudDisconnectConfirmationDialog_allNineLocalesAt360dpAnd130PercentFontScale_singleLineConfirmCta_tstSet156_5() {
        val allNineLocales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = appContext,
            locales = allNineLocales,
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, localizedContext ->
                ATrainingTrackerTheme {
                    CloudDisconnectConfirmationDialog(
                        title = localizedContext.getString(R.string.dropbox_disconnect_dialog_title),
                        message = localizedContext.getString(R.string.dropbox_disconnect_dialog_message),
                        confirmText = localizedContext.getString(R.string.cloud_disconnect_dialog_confirm),
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedConfirm = localizedContext.getString(R.string.cloud_disconnect_dialog_confirm)
                val confirmNode = composeTestRule.onNodeWithTag("cloud_disconnect_confirm_button")
                confirmNode.assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = confirmNode,
                    label = "cloud_disconnect_dialog_confirm[$localeTag]",
                    expectedText = expectedConfirm,
                    containerBounds = confirmNode.getUnclippedBoundsInRoot()
                )
            }
        )
    }

    @Tst("TST-SET-156.2")
    @Test
    fun cloudDisconnectConfirmationDialog_visualSnapshots_lightDarkAndGermanStress_tstSet156_2() {
        val captureVariants = listOf(
            Triple("ATT-10252_dropbox_disconnect_en_light.png", "en", false),
            Triple("ATT-10252_google_drive_disconnect_en_dark.png", "en", true),
            Triple("ATT-10252_dropbox_disconnect_de_360dp_130pct.png", "de", false)
        )

        var activeIndex by mutableIntStateOf(0)
        composeTestRule.setContent {
            val (fileName, localeTag, isDark) = captureVariants[activeIndex]
            val fontScale = if (localeTag == "de") StressLocaleComposeTestHelper.STRESS_FONT_SCALE else 1.0f
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(appContext, localeTag, fontScale)
            val baseDensity = LocalDensity.current
            val isGoogleDrive = fileName.contains("google_drive")
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalResources provides localizedContext.resources,
                LocalDensity provides Density(baseDensity.density, fontScale)
            ) {
                Box(modifier = Modifier.width(StressLocaleComposeTestHelper.COMPACT_WIDTH_DP)) {
                    ATrainingTrackerTheme(darkTheme = isDark) {
                        CloudDisconnectConfirmationDialog(
                            title = localizedContext.getString(
                                if (isGoogleDrive) R.string.google_drive_disconnect_dialog_title
                                else R.string.dropbox_disconnect_dialog_title
                            ),
                            message = localizedContext.getString(
                                if (isGoogleDrive) R.string.google_drive_disconnect_dialog_message
                                else R.string.dropbox_disconnect_dialog_message
                            ),
                            confirmText = localizedContext.getString(R.string.cloud_disconnect_dialog_confirm),
                            onConfirm = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }

        captureVariants.forEachIndexed { idx, (fileName, _, _) ->
            activeIndex = idx
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("cloud_disconnect_confirm_button").assertIsDisplayed()
            val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
            val outFile = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bitmap,
                trackedRelativePath = "docs/engineering/walkthroughs/img/$fileName"
            )
            assertTrue(outFile.exists() && outFile.length() > 0L)
        }
    }

    @Tst("TST-SET-156.1")
    @Test
    fun cloudConnectionHeaderAndProviderContent_renderStatesAndCallbacks() {
        var connected by androidx.compose.runtime.mutableStateOf(false)
        var loading by androidx.compose.runtime.mutableStateOf(true)
        var errorMsg by androidx.compose.runtime.mutableStateOf<String?>("Sync warning")
        var connectClicks = 0
        var disconnectClicks = 0
        var workoutsToggle = false
        var backupToggle = false
        var wifiToggle = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                com.atrainingtracker.trainingtracker.ui.settings.cloud.CloudProviderSettingsContent(
                    isConnected = connected,
                    connectPrompt = "Connect prompt",
                    uploadWorkouts = workoutsToggle,
                    onUploadWorkoutsChange = { workoutsToggle = it },
                    uploadWorkoutsSummary = "Workouts summary",
                    uploadBackup = backupToggle,
                    onUploadBackupChange = { backupToggle = it },
                    uploadBackupSummary = "Backup summary",
                    backupIntervalDays = "7",
                    onBackupIntervalChange = {},
                    wifiOnly = wifiToggle,
                    onWifiOnlyChange = { wifiToggle = it },
                    lastSyncText = "Last sync: now",
                    lastBackupText = "Last backup: now",
                    isLoading = loading,
                    errorMessage = errorMsg,
                    header = {
                        com.atrainingtracker.trainingtracker.ui.settings.cloud.CloudConnectionHeader(
                            isConnected = connected,
                            statusConnectedText = "Connected",
                            statusDisconnectedText = "Disconnected",
                            connectButtonText = "Connect Now",
                            disconnectButtonText = "Disconnect Now",
                            iconPainter = androidx.compose.ui.res.painterResource(R.drawable.dropbox_logo_blue),
                            accountEmail = "athlete@example.com",
                            onConnectClick = { connectClicks++ },
                            onDisconnectClick = { disconnectClicks++ }
                        )
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("cloud_settings_loading_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sync warning").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect prompt").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect Now").performClick()
        assertEquals(1, connectClicks)

        connected = true
        loading = false
        errorMsg = null
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("cloud_settings_loading_indicator").assertDoesNotExist()
        composeTestRule.onNodeWithText("athlete@example.com").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cloud_upload_workouts_switch").performClick()
        composeTestRule.onNodeWithTag("cloud_upload_backup_switch").performClick()
        composeTestRule.onNodeWithTag("cloud_wifi_only_switch").performClick()
        assertTrue(workoutsToggle)
        assertTrue(backupToggle)
        assertTrue(wifiToggle)

        composeTestRule.onNodeWithText("Disconnect Now").performClick()
        assertEquals(1, disconnectClicks)
    }
}

