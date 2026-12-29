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

package com.atrainingtracker.banalservice.ui.devices.devicetabs

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI contract tests verifying [ZoneOnboardingPromptDialog] rendering and
 * action callbacks for HR and Power zone onboarding prompts (REQ-UI-374.6, TST-UI-337.2, ATT-4452).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicesTabbedScreenPromptContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testZoneOnboardingPromptDialog_hrPromptRendersAndDispatchesConfigure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val title = context.getString(R.string.zone_onboarding_prompt_hr_title)
        val message = context.getString(R.string.zone_onboarding_prompt_hr_message)
        var configured = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneOnboardingPromptDialog(
                    title = title,
                    message = message,
                    onConfigure = { configured = true },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText(title).assertIsDisplayed()
        composeTestRule.onNodeWithText(message).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_onboarding_action_later)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_onboarding_action_configure))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Configure button must invoke onConfigure callback", configured)
    }

    @Test
    fun testZoneOnboardingPromptDialog_powerPromptRendersAndDispatchesDismiss() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val title = context.getString(R.string.zone_onboarding_prompt_pwr_title)
        val message = context.getString(R.string.zone_onboarding_prompt_pwr_message)
        var dismissed = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneOnboardingPromptDialog(
                    title = title,
                    message = message,
                    onConfigure = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithText(title).assertIsDisplayed()
        composeTestRule.onNodeWithText(message).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_onboarding_action_later))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Later button must invoke onDismiss callback", dismissed)
    }
}
