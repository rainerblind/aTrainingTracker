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

package com.atrainingtracker.trainingtracker.monetization

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.ProductDetails
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.settings.supporter.handlePlanSelection
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [SupporterBillingClient], [Context.findActivity], [ProductDetails] offer mapping,
 * and injectable [handlePlanSelection] Play Billing dispatch & fallbacks (REQ-SET-086.6, TST-SET-086.8, ATT-9637).
 */
// Linked test specs: TST-SET-086
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupporterBillingClientTest {

    @After
    fun tearDown() {
        SupporterBillingClient.setInstanceForTesting(null)
    }

    @Test
    fun findActivity_unwrapsNestedContextWrappersAndReturnsNullForApplication() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        assertNull(appContext.findActivity())

        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, wrapped.findActivity())
    }

    @Test
    fun mapProductDetailsToOfferCandidates_preservesBasePlanOfferIdTokenAndPhases() {
        val trialPhase = mockk<ProductDetails.PricingPhase> {
            every { priceAmountMicros } returns 0L
            every { formattedPrice } returns "0,00 €"
            every { billingPeriod } returns "P30D"
            every { billingCycleCount } returns 1
        }
        val renewalPhase = mockk<ProductDetails.PricingPhase> {
            every { priceAmountMicros } returns 24_990_000L
            every { formattedPrice } returns "24,99 €"
            every { billingPeriod } returns "P1Y"
            every { billingCycleCount } returns 0
        }
        val pricingPhases = mockk<ProductDetails.PricingPhases> {
            every { pricingPhaseList } returns listOf(trialPhase, renewalPhase)
        }
        val offerDetails = mockk<ProductDetails.SubscriptionOfferDetails> {
            every { basePlanId } returns "silver-yearly"
            every { offerId } returns "free-trial-30d"
            every { offerToken } returns "play-trial-token-123"
            every { this@mockk.pricingPhases } returns pricingPhases
        }
        val productDetails = mockk<ProductDetails> {
            every { subscriptionOfferDetails } returns listOf(offerDetails)
        }

        val candidates = SupporterBillingClient.mapProductDetailsToOfferCandidates(productDetails)
        assertEquals(1, candidates.size)
        val candidate = candidates.first()
        assertEquals("silver-yearly", candidate.basePlanId)
        assertEquals("free-trial-30d", candidate.offerId)
        assertEquals("play-trial-token-123", candidate.offerToken)
        assertEquals(2, candidate.pricingPhases.size)
        assertEquals(0L, candidate.pricingPhases[0].priceAmountMicros)
        assertEquals("P30D", candidate.pricingPhases[0].billingPeriod)
        assertEquals(1, candidate.pricingPhases[0].billingCycleCount)
        assertEquals("24,99 €", candidate.pricingPhases[1].formattedPrice)

        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" },
            offers = candidates,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )
        assertTrue(resolved.hasEligibleFreeTrial)
        assertEquals("play-trial-token-123", resolved.offerToken)
    }

    @Test
    fun supporterBillingClient_failsClosedSafelyWhenPlayStoreUnavailable() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val client = SupporterBillingClient.getInstance(appContext)
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }

        client.refreshOffers()
        assertTrue(client.subscriptionOffers.value.isEmpty())
        assertFalse(client.launchSubscriptionFlow(activity, silver, SupporterTier.FREE, isPioneer = false))
    }

    @Test
    fun handlePlanSelection_dispatchesPlayBillingFlowFirstAndSkipsFallbackWhenLaunched() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrappedContext = ContextWrapper(activity)
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val mockSettings = mockk<SettingsDataStore>(relaxed = true)
        var launchedPlanId: String? = null
        var launchedTier: SupporterTier? = null
        var launchedPioneer: Boolean? = null

        val fakeProvider = object : SupporterBillingOfferProvider {
            override val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>> =
                MutableStateFlow(emptyList())
            override fun refreshOffers() = Unit
            override fun launchSubscriptionFlow(
                activity: Activity,
                plan: SupporterBasePlan,
                effectiveTier: SupporterTier,
                isPioneer: Boolean
            ): Boolean {
                launchedPlanId = plan.basePlanId
                launchedTier = effectiveTier
                launchedPioneer = isPioneer
                return true
            }
        }

        handlePlanSelection(
            context = wrappedContext,
            plan = silver,
            settingsDataStore = mockSettings,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false,
            billingOfferProvider = fakeProvider,
            isDebugBuild = false
        )

        assertEquals("silver-yearly", launchedPlanId)
        assertEquals(SupporterTier.FREE, launchedTier)
        assertEquals(false, launchedPioneer)
        coVerify(exactly = 0) { mockSettings.setSupporterTier(any()) }
    }

    @Test
    fun handlePlanSelection_releaseFallbackOpensPlaySubscriptionsWhenBillingFlowUnavailable() {
        val activity = mockk<Activity>(relaxed = true)
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val mockSettings = mockk<SettingsDataStore>(relaxed = true)
        val unavailableProvider = mockk<SupporterBillingOfferProvider> {
            every { launchSubscriptionFlow(activity, silver, SupporterTier.FREE, false) } returns false
        }

        handlePlanSelection(
            context = activity,
            plan = silver,
            settingsDataStore = mockSettings,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false,
            billingOfferProvider = unavailableProvider,
            isDebugBuild = false
        )

        verify(exactly = 1) { unavailableProvider.launchSubscriptionFlow(activity, silver, SupporterTier.FREE, false) }
        verify(exactly = 1) { activity.startActivity(any()) }
    }
}
