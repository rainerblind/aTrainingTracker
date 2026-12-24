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

package com.atrainingtracker.trainingtracker.ui.settings.supporter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.devicelist.KeepExternalSensorBottomSheet
import com.atrainingtracker.banalservice.ui.devices.devicelist.SwapOrUpgradeDialog
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI verification for 30-day free trial badge, unified-price
 * renewal subtitle, strict Pro/Pioneer/monthly suppression, and quota-sheet hints
 * (REQ-SET-086.6, REQ-SET-115.5, TST-SET-117.6, ATT-9637).
 */
// Linked test specs: TST-SET-117
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class SupporterTrialUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleDevice(id: Long, name: String) = DeviceUiData(
        id = id,
        protocol = Protocol.BLUETOOTH_LE,
        deviceType = DeviceType.HRM,
        lastSeen = null,
        manufacturer = "Test",
        deviceName = name,
        isPaired = true,
        linkedEquipment = emptyList(),
        availableEquipment = emptyList(),
        powerFeaturesFlags = null,
        batteryPercentage = 90,
        linkedSportTypes = emptyList(),
        deviceTypeIconRes = 0,
        batteryStatusIconRes = 0,
        onEquipmentResId = 0,
        wheelCircumference = null,
        calibrationFactor = null,
        powerFeatures = null,
        isConnected = true,
        mainValue = null,
        allValues = null,
        isNewlyDiscovered = false
    )

    @Test
    fun supporterPlanCard_eligibleFreeYearly_displaysTrialBadgeUnifiedRenewalPriceAndDispatchesClick() {
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val resolved = ResolvedPlanOffer(
            basePlanId = "silver-yearly",
            offerToken = "trial-token",
            hasEligibleFreeTrial = true,
            trialPeriodIso = "P30D",
            formattedRenewalPrice = "24,99 €",
            offerId = "free-trial-30d"
        )
        var clickCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SupporterPlanCard(
                    plan = silver,
                    effectiveTier = SupporterTier.FREE,
                    isPioneer = false,
                    resolvedOffer = resolved,
                    onSelectPlan = { clickCount++ }
                )
            }
        }

        composeTestRule.onNodeWithText("Recommended").assertIsDisplayed()
        composeTestRule.onNodeWithText("30 days free").assertIsDisplayed()
        composeTestRule.onNodeWithText("30 days free, then 24,99 € / year — cancel anytime in Google Play")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Support").performClick()
        assertEquals(1, clickCount)
    }

    @Test
    fun supporterPlanCard_suppressesTrialForProPioneerAndMonthly_usesUnifiedRenewalPrice() {
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val monthly = SupporterBasePlan.PLANS.first { it.basePlanId == "bronze-monthly" }
        val fakeTrialOffer = ResolvedPlanOffer(
            basePlanId = "silver-yearly",
            offerToken = "trial-token",
            hasEligibleFreeTrial = true,
            trialPeriodIso = "P30D",
            formattedRenewalPrice = "24,99 €",
            offerId = "free-trial-30d"
        )
        val monthlyOffer = ResolvedPlanOffer(
            basePlanId = "bronze-monthly",
            offerToken = "monthly-token",
            hasEligibleFreeTrial = true,
            trialPeriodIso = "P30D",
            formattedRenewalPrice = "1,99 €",
            offerId = "bogus"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                androidx.compose.foundation.layout.Column {
                    // Pioneer must suppress even if resolvedOffer mistakenly flagged trial
                    SupporterPlanCard(
                        plan = silver,
                        effectiveTier = SupporterTier.FREE,
                        isPioneer = true,
                        resolvedOffer = fakeTrialOffer,
                        onSelectPlan = {}
                    )
                    // Monthly plan must suppress even for Free non-Pioneer user
                    SupporterPlanCard(
                        plan = monthly,
                        effectiveTier = SupporterTier.FREE,
                        isPioneer = false,
                        resolvedOffer = monthlyOffer,
                        onSelectPlan = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("30 days free").assertDoesNotExist()
        composeTestRule.onNodeWithText("24,99 € / year").assertIsDisplayed()
        composeTestRule.onNodeWithText("1,99 € / month").assertIsDisplayed()
    }

    @Test
    fun swapOrUpgradeDialog_showsTrialHintStrictlyWhenEligible() {
        val candidate = sampleDevice(3L, "Stages Power")
        val paired = listOf(sampleDevice(2L, "Polar H10"))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SwapOrUpgradeDialog(
                    candidateDevice = candidate,
                    currentlyPairedDevices = paired,
                    recommendedUnpairDeviceId = 2L,
                    onSwapConfirmed = { _, _ -> },
                    onNavigateToSupporter = {},
                    onDismiss = {},
                    showFreeTrialHint = true
                )
            }
        }

        composeTestRule.onNodeWithText("Yearly Supporter plans include a 30-day free trial — cancel anytime in Google Play.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Support Development").assertIsDisplayed()
    }

    @Test
    fun keepExternalSensorBottomSheet_suppressesTrialHintWhenIneligible() {
        val paired = listOf(sampleDevice(1L, "Polar H10"), sampleDevice(2L, "Stages Power"))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                KeepExternalSensorBottomSheet(
                    currentlyPairedDevices = paired,
                    defaultKeepDeviceIds = setOf(1L),
                    onConfirmSelection = {},
                    onNavigateToSupporter = {},
                    onDismiss = {},
                    showFreeTrialHint = false
                )
            }
        }

        composeTestRule.onNodeWithText("Yearly Supporter plans include a 30-day free trial — cancel anytime in Google Play.")
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("Support Development").assertIsDisplayed()
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun supporterScreenBody_activeBronzeMonthly_showsActiveOnMonthlyAndSwitchOnYearly() {
        var clickedPlanId: String? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SupporterScreenBody(
                    effectiveTier = SupporterTier.BRONZE,
                    isPioneerBanner = false,
                    isPioneerForTrial = false,
                    pioneerSinceYear = null,
                    qualifiedLeague = GarageLeague.NONE,
                    resolvedOffers = emptyMap(),
                    activeBasePlanId = "bronze-monthly",
                    preSelectedPlanId = null,
                    onSelectPlan = { clickedPlanId = it.basePlanId }
                )
            }
        }

        composeTestRule.onNodeWithTag("supporter_plan_cta_bronze-monthly")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithText("Active").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("supporter_plan_cta_bronze-yearly")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeTestRule.onNodeWithText("Switch").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("bronze-yearly", clickedPlanId)
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    fun pioneerStatusBanner_switchesBetweenPreCutoffAndPermanentCopy_andSuppressesBodyWhenNull() {
        val permanentState = androidx.compose.runtime.mutableStateOf<Boolean?>(null)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                PioneerStatusBanner(
                    sinceYear = null,
                    isPermanentPioneer = permanentState.value
                )
            }
        }

        // Frame-0 unhydrated (null): header shown, neither body copy flashes
        composeTestRule.onNodeWithTag("pioneer_banner_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pioneer_banner_body").assertDoesNotExist()

        // Pre-cutoff 0-workout temporary Pioneer (false): tailored copy displayed
        permanentState.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pioneer_banner_body").assertIsDisplayed()
        composeTestRule.onNodeWithText("2027-01-31", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Thank you for recording your workouts", substring = true).assertDoesNotExist()

        // Permanent workout-backed Pioneer (true): existing copy preserved
        permanentState.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pioneer_banner_body").assertIsDisplayed()
        composeTestRule.onNodeWithText("Thank you for recording your workouts", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("2027-01-31", substring = true).assertDoesNotExist()
    }
}
