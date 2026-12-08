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
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        TrainingApplication.setSyncToHealthConnect(false)
    }

    @After
    fun tearDown() {
        HealthConnectManager.sdkStatusOverride = null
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
}
