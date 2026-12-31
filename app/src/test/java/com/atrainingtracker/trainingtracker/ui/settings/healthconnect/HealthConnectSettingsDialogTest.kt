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

package com.atrainingtracker.trainingtracker.ui.settings.healthconnect

import android.app.Application
import com.atrainingtracker.testing.GoldenScreenshotOutput
import android.content.Context
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectMorningCheckExporter
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coEvery
import io.mockk.mockk
import android.graphics.Bitmap
import java.util.Locale
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

/**
 * Contract and behavioral Compose UI test suite for [HealthConnectSettingsDialog]
 * (`REQ-SET-100.2`, `REQ-SET-103`, `TST-SET-100.6`, `TST-SET-103`, `ATT-10324`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class HealthConnectSettingsDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field: Field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", prefs)
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
        HealthConnectHrvImporter.resetForTesting()
        HealthConnectMorningCheckExporter.resetForTesting()
        HealthConnectMorningCheckExporter.setEnabled(context, false)
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        TrainingApplication.setSyncToHealthConnect(false)
    }

    @After
    fun tearDown() {
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
        HealthConnectHrvImporter.resetForTesting()
        HealthConnectMorningCheckExporter.resetForTesting()
        HealthConnectMorningCheckExporter.setEnabled(context, false)
        Dispatchers.resetMain()
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        TrainingApplication.setSyncToHealthConnect(false)
    }

    @Test
    fun testHealthConnectManager_permissionsContract() {
        assertTrue(
            HealthConnectManager.HRV_READ_PERMISSIONS.contains(
                HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
            )
        )
        assertTrue(
            HealthConnectManager.HRV_READ_PERMISSIONS.contains(
                HealthPermission.getReadPermission(RestingHeartRateRecord::class)
            )
        )
        assertEquals(
            setOf(
                HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
                HealthPermission.getReadPermission(RestingHeartRateRecord::class),
                HealthPermission.getReadPermission(SleepSessionRecord::class)
            ),
            HealthConnectManager.RECOVERY_READ_PERMISSIONS
        )
    }

    @Test
    fun testPreferences_hrvImportToggleStatePersistence() {
        assertFalse(TrainingApplication.isHealthConnectHrvImportEnabled())
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        assertTrue(TrainingApplication.isHealthConnectHrvImportEnabled())
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        assertFalse(TrainingApplication.isHealthConnectHrvImportEnabled())
    }

    @Tst("TST-SET-100.6")
    @Test
    fun healthConnectSettingsDialog_available_displaysPrivacyTriggerAndDispatchesCallback_tstSet100_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        var showRationaleClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                HealthConnectSettingsDialog(
                    onDismiss = {},
                    onShowRationale = { showRationaleClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        val button = composeTestRule.onNodeWithTag("health_connect_show_rationale_button")
        button.performScrollTo().assertIsDisplayed()
        assertTrue(
            "Touch target height must be >= 48.dp",
            button.getUnclippedBoundsInRoot().height >= 48.dp
        )

        button.performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, showRationaleClicks)
    }

    @Tst("TST-SET-100.6")
    @Test
    fun healthConnectSettingsDialog_unavailable_displaysPrivacyTriggerAndDispatchesCallback_tstSet100_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE
        var showRationaleClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                HealthConnectSettingsDialog(
                    onDismiss = {},
                    onShowRationale = { showRationaleClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_not_available))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("health_connect_show_rationale_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, showRationaleClicks)
    }

    @Tst("TST-SET-100.6")
    @Test
    fun healthConnectSettingsDialog_tappingTriggerOpensRationaleSheetAndDismissReturnsCleanly_tstSet100_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        var openPolicyClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                var showRationale by remember { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxSize()) {
                    // Underlying host screen remains mounted (Rule 47).
                    Text(text = "Host Screen Sentinel")
                    HealthConnectSettingsDialog(
                        onDismiss = {},
                        onShowRationale = { showRationale = true }
                    )
                    if (showRationale) {
                        HealthConnectRationaleSheet(
                            onOpenPrivacyPolicy = { openPolicyClicks++ },
                            onDismiss = { showRationale = false }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Toggle workout sync switch (unsaved) to verify state survives rationale round-trip.
        composeTestRule.onNodeWithTag("health_connect_sync_switch").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("health_connect_sync_switch").assertIsOn()

        // Tap in-app Privacy & Data Usage trigger.
        composeTestRule.onNodeWithTag("health_connect_show_rationale_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // Rationale sheet opens cleanly displaying localized copy and Privacy Policy CTA.
        composeTestRule.onNodeWithText(context.getString(R.string.health_connect_rationale_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("health_connect_rationale_open_policy_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openPolicyClicks)

        // Dismiss rationale sheet and verify clean return to settings dialog + preserved state.
        composeTestRule.onNodeWithTag("health_connect_rationale_close_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Host Screen Sentinel").assertExists()
        composeTestRule.onNodeWithTag("health_connect_sync_switch").assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_show_rationale_button").assertIsDisplayed()
    }

    @Tst("TST-SET-100.6")
    @Test
    fun healthConnectSettingsDialog_allNineLocalesAt360dpAnd130PercentFontScale_noWrapOrClip_tstSet100_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val allNineLocales = listOf("en", "de", "pl", "es", "fr", "it", "ja", "nl", "pt")
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = allNineLocales,
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                    ATrainingTrackerTheme {
                        HealthConnectSettingsDialog(
                            onDismiss = {},
                            onShowRationale = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedCta = localizedContext.getString(R.string.health_connect_privacy_info_cta)
                val buttonNode = composeTestRule.onNodeWithTag("health_connect_show_rationale_button")
                buttonNode.performScrollTo().assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = buttonNode,
                    label = "health_connect_privacy_info_cta[$localeTag]",
                    expectedText = expectedCta,
                    containerBounds = composeTestRule.onNodeWithTag("health_connect_show_rationale_button")
                        .getUnclippedBoundsInRoot()
                )
            }
        )
    }

    @Tst("TST-SET-153.1")
    @Test
    fun morningCheckExportSwitch_requestsPermissionsHandlesPartialGrantDenialAndSaveCancelConsistency_tstSet153_1() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns emptySet()
        HealthConnectManager.clientProvider = { mockClient }

        var requestedPerms: Any? = null
        var nextGrantResponse: Set<String> = emptySet()
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    requestedPerms = input
                    dispatchResult(requestCode, nextGrantResponse)
                }
            }
        }

        var dismissCount = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    HealthConnectSettingsDialog(
                        onDismiss = { dismissCount++ },
                        onShowRationale = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Default OFF
        val switchNode = composeTestRule.onNodeWithTag("health_connect_morning_check_export_switch")
        switchNode.performScrollTo().assertIsDisplayed().assertIsOff()
        assertFalse(HealthConnectMorningCheckExporter.isEnabled(context))

        // 1. All 3 write permissions denied -> reverts to OFF
        nextGrantResponse = emptySet()
        switchNode.performClick()
        composeTestRule.waitForIdle()
        assertEquals(HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS, requestedPerms)
        switchNode.assertIsOff()

        // 2. Partial grant (HRV + RHR granted, Sleep denied) -> stays ON and shows concise Grant Permissions button
        nextGrantResponse = setOf(
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getWritePermission(RestingHeartRateRecord::class)
        )
        switchNode.performClick()
        composeTestRule.waitForIdle()
        switchNode.assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_morning_check_permissions_button")
            .performScrollTo()
            .assertIsDisplayed()

        // 3. Tapping Cancel discards unsaved toggle change
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertFalse("Cancel must NOT persist unsaved Morning Check export toggle", HealthConnectMorningCheckExporter.isEnabled(context))

        // 4. Tapping Save persists toggle ON
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, dismissCount)
        assertTrue("Save must persist Morning Check export toggle ON", HealthConnectMorningCheckExporter.isEnabled(context))
    }

    @Tst("TST-SET-153.1")
    @Test
    fun morningCheckPermissionsButton_allNineLocalesAt360dpAnd130PercentFontScale_singleLineZeroOverflow_tstSet153_1() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        HealthConnectMorningCheckExporter.setEnabled(context, true)
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)
        )
        HealthConnectManager.clientProvider = { mockClient }

        val allNineLocales = listOf("en", "de", "pl", "es", "fr", "it", "ja", "nl", "pt")
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = allNineLocales,
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                    ATrainingTrackerTheme {
                        HealthConnectSettingsDialog(
                            onDismiss = {},
                            onShowRationale = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedGrant = localizedContext.getString(R.string.health_connect_grant_permissions_cta)
                val grantBtn = composeTestRule.onNodeWithTag("health_connect_morning_check_permissions_button")
                grantBtn.performScrollTo().assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = grantBtn,
                    label = "health_connect_grant_permissions_cta[$localeTag]",
                    expectedText = expectedGrant,
                    containerBounds = grantBtn.getUnclippedBoundsInRoot()
                )
            }
        )
    }

    @Tst("TST-SET-153.1")
    @Test
    fun healthConnectSettingsDialog_optionalVisualSnapshotCapture_enAndDe_tstSet153_1() {
        if (!GoldenScreenshotOutput.isGoldenUpdateEnabled()) return
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)
        )
        HealthConnectManager.clientProvider = { mockClient }
        HealthConnectMorningCheckExporter.setEnabled(context, true)

        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("en", "de"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = 1.0f,
            content = { localeTag, _ ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                    ATrainingTrackerTheme(darkTheme = localeTag == "en") {
                        HealthConnectSettingsDialog(
                            onDismiss = {},
                            onShowRationale = {}
                        )
                    }
                }
            },
            verify = { localeTag, _ ->
                composeTestRule.onNodeWithTag("health_connect_morning_check_permissions_button")
                    .performScrollTo()
                    .assertIsDisplayed()
                val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
                val file = GoldenScreenshotOutput.saveBitmapPng(
                    bitmap = bitmap,
                    trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10860_health_connect_settings_${localeTag}.png"
                )
                assertTrue(file.exists() && file.length() > 0L)
            }
        )
    }

    @Tst("TST-SET-156.3")
    @Test
    fun hrvToggleAndCancel_doesNotPersistOrBackfill_andSavePersistsBeforeLaunchingNonUiBackfill_tstSet156_3() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val hrvReadPerm = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(hrvReadPerm)
        HealthConnectManager.clientProvider = { mockClient }

        var backfillCalls = 0
        var capturedDaysBack = -1
        var prefWasTrueWhenBackfillStarted = false
        var launchedJob: CompletableJob? = null
        HealthConnectHrvImporter.backfillAsyncDelegate = { _, daysBack ->
            backfillCalls++
            capturedDaysBack = daysBack
            prefWasTrueWhenBackfillStarted = TrainingApplication.isHealthConnectHrvImportEnabled()
            Job().also { launchedJob = it }
        }

        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        var visible by mutableStateOf(true)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    if (visible) {
                        HealthConnectSettingsDialog(
                            onDismiss = { visible = false },
                            onShowRationale = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Toggle HRV import ON -> MUST NOT write preference or launch backfill before Save
        composeTestRule.onNodeWithTag("health_connect_hrv_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(
            "Toggling HRV switch must NOT mutate TrainingApplication before Save",
            TrainingApplication.isHealthConnectHrvImportEnabled()
        )
        assertEquals("Toggling HRV switch must NOT trigger backfill before Save", 0, backfillCalls)

        // 2. Tap Cancel -> preference stays false and zero backfills run
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        composeTestRule.waitForIdle()
        assertFalse(TrainingApplication.isHealthConnectHrvImportEnabled())
        assertEquals(0, backfillCalls)

        // 3. Re-open dialog, toggle HRV ON, tap Save -> persists true BEFORE backfill, Job survives dismiss
        visible = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("health_connect_hrv_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertFalse("Dialog must dismiss on Save", visible)
        assertTrue(TrainingApplication.isHealthConnectHrvImportEnabled())
        assertEquals("Backfill must trigger once on Save", 1, backfillCalls)
        assertEquals(60, capturedDaysBack)
        assertTrue(
            "setHealthConnectHrvImportEnabled(true) MUST be persisted BEFORE launching backfill",
            prefWasTrueWhenBackfillStarted
        )
        assertTrue(
            "Non-UI backfill Job MUST remain active (not cancelled) after dialog dismissal",
            launchedJob?.isActive == true
        )
        launchedJob?.cancel()
    }

    @Tst("TST-SET-156.3")
    @Test
    fun savePreferences_gatesOnPermissions_andIpcSecurityExceptionFailsClosedWithoutCrash_tstSet156_3() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } throws SecurityException("IPC denied")
        HealthConnectManager.clientProvider = { mockClient }

        // Pre-set toggles in prefs to simulate stale true values without granted permissions
        TrainingApplication.setSyncToHealthConnect(true)
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectMorningCheckExporter.setEnabled(context, true)

        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        var dismissed = false
        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    HealthConnectSettingsDialog(
                        onDismiss = { dismissed = true },
                        onShowRationale = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // IPC SecurityException did not crash; Save is enabled and persists false for unpermitted flags
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()

        assertTrue(dismissed)
        assertFalse("Workout sync must NOT persist true without granted permissions", TrainingApplication.syncToHealthConnect())
        assertFalse("HRV import must NOT persist true without granted permissions", TrainingApplication.isHealthConnectHrvImportEnabled())
        assertFalse("Morning Check export must NOT persist true without granted permissions", HealthConnectMorningCheckExporter.isEnabled(context))
    }

    @Tst("TST-SET-103.6")
    @Test
    fun recoveryImportSwitch_requestsAllThreePermissions_supportsPartialGrantAndRevertsOnFullDenial_tstSet103_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns emptySet()
        HealthConnectManager.clientProvider = { mockClient }

        var backfillCalls = 0
        var capturedDaysBack = -1
        HealthConnectHrvImporter.backfillAsyncDelegate = { _, daysBack ->
            backfillCalls++
            capturedDaysBack = daysBack
            Job()
        }

        var requestedPerms: Any? = null
        var nextGrantResponse: Set<String> = emptySet()
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    requestedPerms = input
                    dispatchResult(requestCode, nextGrantResponse)
                }
            }
        }

        var dismissCount = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    HealthConnectSettingsDialog(
                        onDismiss = { dismissCount++ },
                        onShowRationale = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val switchNode = composeTestRule.onNodeWithTag("health_connect_hrv_switch")
        switchNode.performScrollTo().assertIsDisplayed().assertIsOff()

        // Criterion 1 & 3: All 3 recovery permissions requested; full denial reverts OFF with 0 backfill
        nextGrantResponse = emptySet()
        switchNode.performClick()
        composeTestRule.waitForIdle()
        assertEquals(HealthConnectManager.RECOVERY_READ_PERMISSIONS, requestedPerms)
        switchNode.assertIsOff()
        assertEquals(0, backfillCalls)

        // Criterion 2: Partial grant (Sleep + Resting HR, HRV denied) keeps toggle ON + shows non-error remaining CTA
        nextGrantResponse = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        switchNode.performClick()
        composeTestRule.waitForIdle()
        assertEquals(HealthConnectManager.RECOVERY_READ_PERMISSIONS, requestedPerms)
        switchNode.assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("health_connect_recovery_error_prompt").assertDoesNotExist()
        val remainingCta = composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button")
        remainingCta.performScrollTo().assertIsDisplayed()
        assertTrue(remainingCta.getUnclippedBoundsInRoot().height >= 48.dp)

        // Re-opening via remaining CTA with Sleep-only (1/3) still keeps toggle ON
        requestedPerms = null
        nextGrantResponse = setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))
        remainingCta.performClick()
        composeTestRule.waitForIdle()
        assertEquals(HealthConnectManager.RECOVERY_READ_PERMISSIONS, requestedPerms)
        switchNode.assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").assertIsDisplayed()

        // Save persists true and triggers 60-day backfill under partial grant
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertTrue(TrainingApplication.isHealthConnectHrvImportEnabled())
        assertEquals(1, backfillCalls)
        assertEquals(60, capturedDaysBack)

        // Granting all 3 permissions clears partial hint and CTA
        nextGrantResponse = HealthConnectManager.RECOVERY_READ_PERMISSIONS
        remainingCta.performClick()
        composeTestRule.waitForIdle()
        switchNode.assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").assertDoesNotExist()
        composeTestRule.onNodeWithTag("health_connect_recovery_error_prompt").assertDoesNotExist()
        composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button").assertDoesNotExist()
    }

    @Tst("TST-SET-103.6")
    @Test
    fun recoveryImport_preEnabledBackwardsCompatibility_handlesRevokedErrorPromptAndUpgradeGrant_tstSet103_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        TrainingApplication.setHealthConnectHrvImportEnabled(true)

        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        // Simulate external OS revocation: toggle persisted ON, 0/3 permissions currently granted
        coEvery { mockPermController.getGrantedPermissions() } returns emptySet()
        HealthConnectManager.clientProvider = { mockClient }

        var backfillCalls = 0
        HealthConnectHrvImporter.backfillAsyncDelegate = { _, _ ->
            backfillCalls++
            Job()
        }

        var nextGrantResponse: Set<String> = HealthConnectManager.RECOVERY_READ_PERMISSIONS
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    dispatchResult(requestCode, nextGrantResponse)
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    HealthConnectSettingsDialog(
                        onDismiss = {},
                        onShowRationale = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Criterion 4: pre-existing opt-in preserved ON; 0/3 granted shows error prompt + filled Grant CTA
        composeTestRule.onNodeWithTag("health_connect_hrv_switch").performScrollTo().assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_error_prompt")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").assertDoesNotExist()
        val grantBtn = composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button")
        grantBtn.performScrollTo().assertIsDisplayed()

        // Re-granting Sleep + RHR clears error prompt, shows partial hint, and Save launches 60-day backfill
        nextGrantResponse = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        grantBtn.performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("health_connect_recovery_error_prompt").assertDoesNotExist()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertTrue(TrainingApplication.isHealthConnectHrvImportEnabled())
        assertEquals(1, backfillCalls)
    }

    @Tst("TST-SET-103.6")
    @Test
    fun recoveryImport_cancelBackReturningEmptySet_reQueriesPreservesPartialGrantAndRevertsWhenTrulyEmpty_tstSet103_6() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        TrainingApplication.setHealthConnectHrvImportEnabled(true)

        val partialGrant = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        var currentOsGranted: Set<String> = partialGrant
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } answers { currentOsGranted }
        HealthConnectManager.clientProvider = { mockClient }

        var backfillCalls = 0
        HealthConnectHrvImporter.backfillAsyncDelegate = { _, _ ->
            backfillCalls++
            Job()
        }

        // Simulate OS Health Connect Cancel/Back (Activity.RESULT_CANCELED -> emptySet())
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    dispatchResult(requestCode, emptySet<String>())
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                ATrainingTrackerTheme {
                    HealthConnectSettingsDialog(
                        onDismiss = {},
                        onShowRationale = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val switchNode = composeTestRule.onNodeWithTag("health_connect_hrv_switch")
        val remainingCta = composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button")
        switchNode.performScrollTo().assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").performScrollTo().assertIsDisplayed()

        // 1. User taps "Grant more permissions" and presses Cancel/Back (emptySet) while OS still holds 2/3 grants
        remainingCta.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        switchNode.assertIsOn()
        composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("health_connect_recovery_error_prompt").assertDoesNotExist()

        // Save preserves enabled=true without spuriously re-triggering backfill
        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            "Cancel/Back on permission sheet must NOT disable active partial-grant recovery import",
            TrainingApplication.isHealthConnectHrvImportEnabled()
        )
        assertEquals(0, backfillCalls)

        // 2. When OS genuinely holds 0/3 recovery permissions, emptySet re-query reverts switch cleanly to OFF
        currentOsGranted = emptySet()
        remainingCta.performScrollTo().performClick()
        composeTestRule.waitForIdle()
        switchNode.assertIsOff()

        composeTestRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeTestRule.waitForIdle()
        assertFalse(
            "Genuine 0/3 recovery permissions on re-query must revert and persist OFF",
            TrainingApplication.isHealthConnectHrvImportEnabled()
        )
        assertEquals(0, backfillCalls)
    }

    @Tst("TST-SET-103.3")
    @Test
    fun recoveryImportSection_allNineLocalesAt360dpAnd130PercentFontScale_singleLineZeroOverflowNoEmojis_tstSet103_3() {
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        HealthConnectManager.clientProvider = { mockClient }

        val allNineLocales = listOf("en", "de", "pl", "es", "fr", "it", "ja", "nl", "pt")
        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = allNineLocales,
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                    ATrainingTrackerTheme {
                        HealthConnectSettingsDialog(
                            onDismiss = {},
                            onShowRationale = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val stringsToAudit = listOf(
                    localizedContext.getString(R.string.health_connect_hrv_import_title),
                    localizedContext.getString(R.string.health_connect_hrv_import_summary),
                    localizedContext.getString(R.string.health_connect_hrv_permissions_needed),
                    localizedContext.getString(R.string.health_connect_recovery_partial_permissions_hint),
                    localizedContext.getString(R.string.health_connect_grant_remaining_permissions_cta)
                )
                stringsToAudit.forEach { text ->
                    assertFalse(
                        "Recovery string in [$localeTag] must not contain decorative emojis: $text",
                        text.codePoints().anyMatch { cp ->
                            cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
                        }
                    )
                }

                composeTestRule.onNodeWithTag("health_connect_recovery_partial_hint")
                    .performScrollTo()
                    .assertIsDisplayed()

                val expectedRemainingCta =
                    localizedContext.getString(R.string.health_connect_grant_remaining_permissions_cta)
                val ctaBtn = composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button")
                ctaBtn.performScrollTo().assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = ctaBtn,
                    label = "health_connect_grant_remaining_permissions_cta[$localeTag]",
                    expectedText = expectedRemainingCta,
                    containerBounds = ctaBtn.getUnclippedBoundsInRoot()
                )
            }
        )
    }

    @Tst("TST-SET-103.6")
    @Test
    fun recoveryImportDialog_optionalVisualSnapshotCapture_partialAndRevoked_enDePl_tstSet103_6() {
        if (!GoldenScreenshotOutput.isGoldenUpdateEnabled()) return
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        val mockPermController = mockk<PermissionController>()
        coEvery { mockClient.permissionController } returns mockPermController
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
        HealthConnectManager.clientProvider = { mockClient }

        val testRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) = Unit
            }
        }

        // Capture partial-grant state in EN Dark (1.0x), DE Light (1.3x), PL Light (1.3x)
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("en", "de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { localeTag, _ ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides testRegistryOwner) {
                    ATrainingTrackerTheme(darkTheme = localeTag == "en") {
                        HealthConnectSettingsDialog(
                            onDismiss = {},
                            onShowRationale = {}
                        )
                    }
                }
            },
            verify = { localeTag, _ ->
                composeTestRule.onNodeWithTag("health_connect_recovery_permissions_button")
                    .performScrollTo()
                    .assertIsDisplayed()
                val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
                val file = GoldenScreenshotOutput.saveBitmapPng(
                    bitmap = bitmap,
                    trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-11027_recovery_partial_${localeTag}.png"
                )
                assertTrue(file.exists() && file.length() > 0L)
            }
        )
    }
}
