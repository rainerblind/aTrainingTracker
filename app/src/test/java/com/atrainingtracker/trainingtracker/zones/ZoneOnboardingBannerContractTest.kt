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

package com.atrainingtracker.trainingtracker.zones

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceListViewModel
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.settings.TEST_TAG_ZONE_ONBOARDING_BANNER
import com.atrainingtracker.trainingtracker.ui.settings.TEST_TAG_ZONE_ONBOARDING_DISMISS
import com.atrainingtracker.trainingtracker.ui.settings.TEST_TAG_ZONE_ONBOARDING_TEXT
import com.atrainingtracker.trainingtracker.ui.settings.ZoneOnboardingBanner
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI and deep-link contract test for [ZoneOnboardingBanner]
 * under REQ-UI-374.3 and REQ-UI-374.4 (`TST-UI-337.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoneOnboardingBannerContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-337.4", "TST-GEO-004.4")
    fun testZoneOnboardingBanner_rendersHrMessageAndDispatchesDismiss() {
        var dismissed = false
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneOnboardingBanner(
                    promptReason = DeviceListViewModel.PROMPT_REASON_HR_PAIRED,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithTag(TEST_TAG_ZONE_ONBOARDING_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TEST_TAG_ZONE_ONBOARDING_TEXT)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.zone_onboarding_hr_banner))

        composeTestRule.onNodeWithTag(TEST_TAG_ZONE_ONBOARDING_DISMISS).performClick()
        assertTrue("Clicking dismiss button must invoke onDismiss callback", dismissed)
    }

    @Test
    @Tst("TST-UI-337.4", "TST-GEO-004.4")
    fun testZoneOnboardingBanner_rendersPowerMessage() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneOnboardingBanner(
                    promptReason = DeviceListViewModel.PROMPT_REASON_PWR_PAIRED,
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(TEST_TAG_ZONE_ONBOARDING_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TEST_TAG_ZONE_ONBOARDING_TEXT)
            .assertTextEquals(context.getString(R.string.zone_onboarding_pwr_banner))
    }

    @Test
    @Tst("TST-UI-337.4", "TST-GEO-004.4")
    fun testZoneOnboardingBanner_unknownReasonRendersNothing() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneOnboardingBanner(
                    promptReason = "unknown_reason",
                    onDismiss = {}
                )
            }
        }

        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(TEST_TAG_ZONE_ONBOARDING_BANNER).fetchSemanticsNodes().size
        )
    }

    @Test
    @Tst("TST-UI-337.4", "TST-GEO-004.4")
    fun testZoneNavigationDeepLinkRouteFormat() {
        val hrRoute = NavRoutes.trainingZones(0, DeviceListViewModel.PROMPT_REASON_HR_PAIRED)
        val pwrRoute = NavRoutes.trainingZones(2, DeviceListViewModel.PROMPT_REASON_PWR_PAIRED)
        assertTrue(hrRoute.contains("initialTab=0"))
        assertTrue(hrRoute.contains("promptReason=${DeviceListViewModel.PROMPT_REASON_HR_PAIRED}"))
        assertTrue(pwrRoute.contains("initialTab=2"))
        assertTrue(pwrRoute.contains("promptReason=${DeviceListViewModel.PROMPT_REASON_PWR_PAIRED}"))
        assertTrue(NavRoutes.TRAINING_ZONES_PATTERN.contains(NavRoutes.ARG_INITIAL_TAB))
        assertTrue(NavRoutes.TRAINING_ZONES_PATTERN.contains(NavRoutes.ARG_PROMPT_REASON))
    }
}
