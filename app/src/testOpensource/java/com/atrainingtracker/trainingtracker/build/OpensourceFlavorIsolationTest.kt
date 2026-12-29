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

package com.atrainingtracker.trainingtracker.build

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.SpeedAndLocationDevice_GoogleFused
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthErrorResolver
import com.atrainingtracker.trainingtracker.cloud.googledrive.GoogleDriveAuthManager
import com.atrainingtracker.trainingtracker.migration.AutoImportTabContentLayout
import com.atrainingtracker.trainingtracker.migration.RestoreTabContent
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.findActivity
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.dialogs.PlayInAppReviewLauncher
import com.atrainingtracker.trainingtracker.ui.map.FlavorCrashReporter
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import com.atrainingtracker.trainingtracker.ui.settings.googledrive.GoogleDriveSettingsDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral unit tests for opensource flavor isolation adapters (`REQ-BLD-004.3`, `TST-BLD-004.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class OpensourceFlavorIsolationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        SupporterBillingClient.setInstanceForTesting(null)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_buildConfigAndBillingNoOp_tstBld004_3() {
        assertTrue("opensource flavor must set BuildConfig.IS_OPEN_SOURCE_BUILD = true", BuildConfig.IS_OPEN_SOURCE_BUILD)
        val context = mockk<Context>(relaxed = true)
        val activity = mockk<Activity>(relaxed = true)
        val wrapper = mockk<ContextWrapper> { every { baseContext } returns activity }
        assertEquals(activity, wrapper.findActivity())

        val billing = SupporterBillingClient.getInstance(context)
        billing.refreshOffers()
        billing.refreshPurchases()
        assertTrue(billing.subscriptionOffers.value.isEmpty())
        assertNull(billing.activeBasePlanId.value)
        assertFalse(
            billing.launchSubscriptionFlow(
                activity = activity,
                plan = SupporterBasePlan.fromBasePlanId("silver-yearly")!!,
                effectiveTier = SupporterTier.OPEN_SOURCE,
                isPioneer = false
            )
        )
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_reviewCrashReporterAndGoogleFusedAreNoOp_tstBld004_3() {
        val activity = mockk<Activity>(relaxed = true)
        var fallbackInvoked = false
        assertFalse(PlayInAppReviewLauncher.launch(activity) { fallbackInvoked = true })
        assertFalse("Opensource PlayInAppReviewLauncher returns false without side effects", fallbackInvoked)

        FlavorCrashReporter.recordNonFatal("TestTag", "stage", RuntimeException("boom"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        val fused = SpeedAndLocationDevice_GoogleFused(context, sensorManager)
        assertFalse(fused.isLocationUpdatesRegistered)
        fused.shutDown()
        assertFalse(fused.isLocationUpdatesRegistered)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_googleDriveAuthUnavailableAndErrorResolverSafe_tstBld004_3() = runBlocking {
        val context = mockk<Context>(relaxed = true)
        assertFalse(GoogleDriveAuthManager.isSupported)
        assertFalse(GoogleDriveAuthManager.hasSignedInAccount(context))
        assertNull(GoogleDriveAuthManager.getSignedInAccountEmail(context))
        assertNull(GoogleDriveAuthManager.getSignInIntent(context))
        assertTrue(GoogleDriveAuthManager.handleSignInResult(context, null).isFailure)
        assertTrue(GoogleDriveAuthManager.refreshTokenSync(context).isFailure)
        assertTrue(GoogleDriveAuthManager.refreshToken(context).isFailure)

        assertNull(GoogleDriveAuthErrorResolver.resolveErrorMessageResId(null))
        assertEquals(
            R.string.google_drive_unavailable_opensource,
            GoogleDriveAuthErrorResolver.resolveErrorMessageResId(IllegalStateException("fail"))
        )

        mockkStatic(TrainingApplication::class)
        try {
            every { TrainingApplication.deleteGoogleDriveCredential() } just runs
            every { TrainingApplication.getGoogleDriveAuthToken() } returns "cached-token"
            assertEquals("cached-token", GoogleDriveAuthManager.getOrRefreshTokenSync(context))
            GoogleDriveAuthManager.disconnect(context)
            verify(exactly = 1) { TrainingApplication.deleteGoogleDriveCredential() }
        } finally {
            unmockkStatic(TrainingApplication::class)
        }
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_hidesGoogleDriveDrawerRouteAndShowsUnavailableNotice_tstBld004_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val drawerItemIds = createDrawerGroups(R.string.tab_start).flatMap { it.items }.map { it.id }
        assertFalse(
            "Opensource drawer must omit R.id.drawer_google_drive",
            drawerItemIds.contains(R.id.drawer_google_drive)
        )
        assertNull(
            "Opensource NavRoutes.toBottomSheetType must return null for R.id.drawer_google_drive",
            NavRoutes.toBottomSheetType(R.id.drawer_google_drive)
        )

        var dismissed = false
        composeRule.setContent {
            ATrainingTrackerTheme {
                GoogleDriveSettingsDialog(onDismiss = { dismissed = true })
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.google_drive_unavailable_opensource))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.google_drive_connect)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.google_drive_error_generic)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.OK))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertTrue("OK acknowledgement button must dismiss unavailable Google Drive sheet", dismissed)
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_hidesGoogleDriveInRestoreTab_tstBld004_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
        composeRule.onNodeWithText(context.getString(R.string.restore_from_dropbox))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.restore_from_google_drive)).assertDoesNotExist()
    }

    @Tst("TST-BLD-004.3")
    @Test
    fun opensourceFlavor_hidesGoogleDriveInAutoImportTab_tstBld004_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
        composeRule.onNodeWithText(context.getString(R.string.auto_import_dropbox_title))
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.auto_import_googledrive_title)).assertDoesNotExist()
    }
}
