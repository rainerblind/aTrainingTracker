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

package com.atrainingtracker.trainingtracker.ui.onboarding.permission

import android.app.Application
import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI, enum sequence, and resource mapping tests
 * for [PermissionOnboardingSheet] and [PermissionOnboardingContent] (REQ-PRI-007 / TST-PRI-006).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class PermissionOnboardingSheetContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-PRI-006")
    fun onboardingStepEnum_hasExpectedSequenceAndCount() {
        val steps = OnboardingStep.entries
        assertEquals("Must contain exactly 4 steps", 4, steps.size)
        assertEquals(OnboardingStep.LOCATION, steps[0])
        assertEquals(OnboardingStep.BLUETOOTH, steps[1])
        assertEquals(OnboardingStep.NOTIFICATION, steps[2])
        assertEquals(OnboardingStep.BATTERY_OPTIMIZATION, steps[3])
    }

    @Test
    @Tst("TST-PRI-006")
    fun onboardingStep_resourceProperties_areValidAndNonZero() {
        for (step in OnboardingStep.entries) {
            assertTrue("iconRes must be valid non-zero id for $step", step.iconRes != 0)
            assertTrue("titleRes must be valid non-zero id for $step", step.titleRes != 0)
            assertTrue("descRes must be valid non-zero id for $step", step.descRes != 0)
        }

        assertEquals(R.drawable.ic_location, OnboardingStep.LOCATION.iconRes)
        assertEquals(R.drawable.ic_my_paired_devices, OnboardingStep.BLUETOOTH.iconRes)
        assertEquals(R.drawable.ic_lap_timer, OnboardingStep.NOTIFICATION.iconRes)
        assertEquals(R.drawable.ic_battery_full, OnboardingStep.BATTERY_OPTIMIZATION.iconRes)

        assertEquals(R.string.permission_onboarding_location_title, OnboardingStep.LOCATION.titleRes)
        assertEquals(R.string.permission_onboarding_bluetooth_title, OnboardingStep.BLUETOOTH.titleRes)
        assertEquals(R.string.permission_onboarding_notification_title, OnboardingStep.NOTIFICATION.titleRes)
        assertEquals(R.string.permission_onboarding_battery_title, OnboardingStep.BATTERY_OPTIMIZATION.titleRes)
    }

    @Test
    @Tst("TST-PRI-006")
    fun permissionOnboardingContent_rendersLocationStepAndDispatchesGrant() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var grantClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                Surface {
                    PermissionOnboardingContent(
                        currentStep = OnboardingStep.LOCATION,
                        totalSteps = OnboardingStep.entries.size,
                        currentStepIndex = 0,
                        isCurrentStepGranted = false,
                        onGrant = { grantClicks++ },
                        onContinue = {},
                        onSkipStep = {},
                        onSkipSetup = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_location_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.permission_onboarding_grant))
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, grantClicks)
    }

    @Test
    @Tst("TST-PRI-006")
    fun isStepPermissionGranted_returnsBooleanWithoutExceptions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (step in OnboardingStep.entries) {
            val granted = isStepPermissionGranted(context, step)
            assertNotNull("isStepPermissionGranted should return a valid boolean for $step", granted)
        }
    }

    @Test
    @Tst("TST-PRI-006")
    fun rememberOnboardingStepState_preservesLocationSettingsGuideAcrossConfigChange() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val restorationTester = StateRestorationTester(composeTestRule)
        var stepIndex by mutableIntStateOf(0)
        var latestState: OnboardingStepState? = null

        restorationTester.setContent {
            latestState = rememberOnboardingStepState(
                context = context,
                currentStepIndex = stepIndex,
                currentStep = OnboardingStep.entries[stepIndex]
            )
        }
        composeTestRule.waitForIdle()

        // Simulate fast-denial guidance activation on LOCATION step
        composeTestRule.runOnIdle {
            latestState!!.locationSettingsGuide = true
        }
        composeTestRule.waitForIdle()
        assertTrue(
            "locationSettingsGuide must be enabled before recreation",
            requireNotNull(latestState).locationSettingsGuide
        )

        // Simulate configuration change / Activity recreation
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        assertTrue(
            "locationSettingsGuide must survive configuration change via rememberSaveable",
            requireNotNull(latestState).locationSettingsGuide
        )

        // Advancing to next step resets per-step saveable key
        composeTestRule.runOnIdle {
            stepIndex = 1
        }
        composeTestRule.waitForIdle()
        org.junit.Assert.assertFalse(
            "Advancing to BLUETOOTH step must reset locationSettingsGuide",
            requireNotNull(latestState).locationSettingsGuide
        )
    }
}
