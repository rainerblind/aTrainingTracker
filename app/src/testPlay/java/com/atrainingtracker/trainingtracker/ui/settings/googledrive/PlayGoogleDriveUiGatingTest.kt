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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.migration.AutoImportTabContentLayout
import com.atrainingtracker.trainingtracker.migration.RestoreTabContent
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.SettingsBottomSheetType
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field

/**
 * Behavioral Compose UI test verifying that Play flavor retains all Google Drive UI entry points
 * when [GoogleDriveAuthManager.isSupported] is `true` (`REQ-BLD-004.3`, `TST-BLD-004.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class PlayGoogleDriveUiGatingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    private fun setStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setStaticField("cAppContext", context)
        setStaticField("cSharedPreferences", prefs)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUploadToGoogleDrive(false)
        setStaticField("cSharedPreferences", null)
        setStaticField("cAppContext", null)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun playFlavor_exposesGoogleDriveDrawerSheetRestoreAndAutoImport_tstBld004_3() {
        assertTrue("Play flavor must set GoogleDriveAuthManager.isSupported = true", GoogleDriveAuthManager.isSupported)
        val drawerItemIds = createDrawerGroups(R.string.tab_start).flatMap { it.items }.map { it.id }
        assertTrue("Play drawer must include R.id.drawer_google_drive", drawerItemIds.contains(R.id.drawer_google_drive))
        assertEquals(
            SettingsBottomSheetType.GOOGLE_DRIVE,
            NavRoutes.toBottomSheetType(R.id.drawer_google_drive)
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                GoogleDriveSettingsDialog(onDismiss = {})
            }
        }
        composeRule.onNodeWithText(context.getString(R.string.google_drive_connect)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.google_drive_unavailable_opensource))
            .assertDoesNotExist()
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun playFlavor_rendersGoogleDriveInRestoreTab_tstBld004_3() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                RestoreTabContent(
                    isBusy = false,
                    isDropboxConnected = false,
                    isGoogleDriveConnected = false,
                    automaticBackupTimestamp = null,
                    onIncrementalImportClick = {},
                    onAutomaticBackupRestoreClick = {},
                    onLocalRestoreClick = {},
                    onDropboxRestoreClick = {},
                    onGoogleDriveRestoreClick = {}
                )
            }
        }
        composeRule.onNodeWithText(context.getString(R.string.restore_from_google_drive))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun playFlavor_rendersGoogleDriveInAutoImportTab_tstBld004_3() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                AutoImportTabContentLayout(
                    isBusy = false,
                    isDropboxConnected = false,
                    isGoogleDriveConnected = false,
                    autoImportEnabled = true,
                    autoImportDropbox = false,
                    autoImportGoogleDrive = false,
                    autoImportFormat = "fit",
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
        composeRule.onNodeWithText(context.getString(R.string.auto_import_googledrive_title))
            .performScrollTo()
            .assertIsDisplayed()
    }
}
