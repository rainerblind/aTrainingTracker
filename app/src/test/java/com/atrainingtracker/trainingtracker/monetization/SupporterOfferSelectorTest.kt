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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for Google Play Billing 30-day free-trial offer selection,
 * multi-phase validation, base-plan fallback, and strict Pro/Pioneer suppression
 * (REQ-SET-086.6, TST-SET-086.8, ATT-9637).
 */
// Linked test specs: TST-SET-086
class SupporterOfferSelectorTest {

    private val silverYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
    private val goldYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "gold-yearly" }
    private val bronzeMonthly = SupporterBasePlan.PLANS.first { it.basePlanId == "bronze-monthly" }

    private fun baseOffer(basePlanId: String, price: String, token: String = "base-$basePlanId") =
        SubscriptionOfferCandidate(
            basePlanId = basePlanId,
            offerId = null,
            offerToken = token,
            pricingPhases = listOf(
                SubscriptionPricingPhase(25_000_000L, price, "P1Y", billingCycleCount = 0)
            )
        )

    private fun trialOffer(
        basePlanId: String,
        period: String = "P30D",
        offerId: String? = SupporterOfferSelector.FREE_TRIAL_OFFER_ID,
        token: String = "trial-$basePlanId",
        renewalPrice: String = "24,99 €",
        cycleCount: Int = 1
    ) = SubscriptionOfferCandidate(
        basePlanId = basePlanId,
        offerId = offerId,
        offerToken = token,
        pricingPhases = listOf(
            SubscriptionPricingPhase(0L, "0,00 €", period, billingCycleCount = cycleCount),
            SubscriptionPricingPhase(24_990_000L, renewalPrice, "P1Y", billingCycleCount = 0)
        )
    )

    @Test
    fun selectPreferredOffer_freeNonPioneerYearly_prefersP30DFreeTrialOfferToken() {
        val offers = listOf(
            baseOffer("silver-yearly", "24,99 €"),
            trialOffer("silver-yearly", period = "P30D", offerId = "promo-trial", token = "promo-token"),
            trialOffer("silver-yearly", period = "P30D", offerId = "free-trial-30d", token = "preferred-trial-token")
        )

        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = silverYearly,
            offers = offers,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )

        assertTrue(resolved.hasEligibleFreeTrial)
        assertEquals("preferred-trial-token", resolved.offerToken)
        assertEquals("P30D", resolved.trialPeriodIso)
        assertEquals("24,99 €", resolved.formattedRenewalPrice)
        assertEquals("free-trial-30d", resolved.offerId)
    }

    @Test
    fun selectPreferredOffer_freeNonPioneerYearly_acceptsP1MCaseInsensitiveTrial() {
        val offers = listOf(
            baseOffer("gold-yearly", "49,99 €"),
            trialOffer("gold-yearly", period = " p1m ", offerId = "custom-month-trial", token = "p1m-token", renewalPrice = "49,99 €")
        )

        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = goldYearly,
            offers = offers,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )

        assertTrue(resolved.hasEligibleFreeTrial)
        assertEquals("p1m-token", resolved.offerToken)
        assertEquals("P1M", resolved.trialPeriodIso)
        assertEquals("49,99 €", resolved.formattedRenewalPrice)
    }

    @Test
    fun selectPreferredOffer_rejectsMultiCyclePaidIntroAndAllZeroOffers() {
        val multiCycleFree = trialOffer("silver-yearly", period = "P1M", cycleCount = 3, token = "multi-cycle-token")
        val paidIntro = SubscriptionOfferCandidate(
            basePlanId = "silver-yearly",
            offerId = "intro-discount",
            offerToken = "intro-token",
            pricingPhases = listOf(
                SubscriptionPricingPhase(9_990_000L, "9,99 €", "P30D", billingCycleCount = 1),
                SubscriptionPricingPhase(24_990_000L, "24,99 €", "P1Y", billingCycleCount = 0)
            )
        )
        val allZero = SubscriptionOfferCandidate(
            basePlanId = "silver-yearly",
            offerId = "free-forever",
            offerToken = "zero-token",
            pricingPhases = listOf(
                SubscriptionPricingPhase(0L, "0,00 €", "P30D", billingCycleCount = 1),
                SubscriptionPricingPhase(0L, "0,00 €", "P1Y", billingCycleCount = 0)
            )
        )
        val base = baseOffer("silver-yearly", "24,99 €", token = "base-token")

        assertFalse(SupporterOfferSelector.isThirtyDayFreeTrialOffer(multiCycleFree))
        assertFalse(SupporterOfferSelector.isThirtyDayFreeTrialOffer(paidIntro))
        assertFalse(SupporterOfferSelector.isThirtyDayFreeTrialOffer(allZero))

        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = silverYearly,
            offers = listOf(multiCycleFree, paidIntro, allZero, base),
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )

        assertFalse(resolved.hasEligibleFreeTrial)
        assertEquals("base-token", resolved.offerToken)
        assertEquals("24,99 €", resolved.formattedRenewalPrice)
        assertNull(resolved.trialPeriodIso)
    }

    @Test
    fun selectPreferredOffer_suppressesTrialForProPioneerAndMonthly_prefersBasePlanOffer() {
        val yearlyOffers = listOf(
            trialOffer("silver-yearly", token = "trial-token"),
            SubscriptionOfferCandidate(
                basePlanId = "silver-yearly",
                offerId = "seasonal-discount",
                offerToken = "promo-token",
                pricingPhases = listOf(
                    SubscriptionPricingPhase(19_990_000L, "19,99 €", "P1Y", billingCycleCount = 1),
                    SubscriptionPricingPhase(24_990_000L, "24,99 €", "P1Y", billingCycleCount = 0)
                )
            ),
            baseOffer("silver-yearly", "24,99 €", token = "base-token")
        )

        for (proTier in listOf(SupporterTier.PIONEER, SupporterTier.BRONZE, SupporterTier.SILVER, SupporterTier.GOLD, SupporterTier.DIAMOND)) {
            val resolved = SupporterOfferSelector.selectPreferredOffer(
                plan = silverYearly,
                offers = yearlyOffers,
                effectiveTier = proTier,
                isPioneer = false
            )
            assertFalse("Pro tier $proTier must suppress free trial", resolved.hasEligibleFreeTrial)
            assertEquals("base-token", resolved.offerToken)
            assertNull(resolved.offerId)
        }

        // Pioneer flag suppresses trial even if effectiveTier reports FREE
        val pioneerResolved = SupporterOfferSelector.selectPreferredOffer(
            plan = silverYearly,
            offers = yearlyOffers,
            effectiveTier = SupporterTier.FREE,
            isPioneer = true
        )
        assertFalse(pioneerResolved.hasEligibleFreeTrial)
        assertEquals("base-token", pioneerResolved.offerToken)

        // Monthly plan never receives trial even if Play Console accidentally returns a 0-price phase
        val monthlyOffers = listOf(
            trialOffer("bronze-monthly", token = "monthly-trial-token", renewalPrice = "1,99 €"),
            baseOffer("bronze-monthly", "1,99 €", token = "monthly-base-token")
        )
        val monthlyResolved = SupporterOfferSelector.selectPreferredOffer(
            plan = bronzeMonthly,
            offers = monthlyOffers,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )
        assertFalse(monthlyResolved.hasEligibleFreeTrial)
        assertEquals("monthly-base-token", monthlyResolved.offerToken)
    }

    @Test
    fun selectPreferredOffer_ineligibleWithOnlyTrialOffer_neverReturnsTrialToken() {
        val trialOnly = listOf(trialOffer("silver-yearly", token = "trial-only-token"))

        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = silverYearly,
            offers = trialOnly,
            effectiveTier = SupporterTier.SILVER,
            isPioneer = false
        )

        assertFalse(resolved.hasEligibleFreeTrial)
        assertNull("Ineligible user must never receive a trial offerToken", resolved.offerToken)
    }

    @Test
    fun resolveAllPlanOffers_andHasAnyEligibleYearlyTrial_emptyAndPopulatedStates() {
        val emptyResolved = SupporterOfferSelector.resolveAllPlanOffers(
            plans = SupporterBasePlan.PLANS,
            offers = emptyList(),
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )
        assertFalse(SupporterOfferSelector.hasAnyEligibleYearlyTrial(emptyResolved, SupporterTier.FREE, isPioneer = false))

        val offers = listOf(
            baseOffer("silver-yearly", "24,99 €"),
            trialOffer("silver-yearly", token = "silver-trial")
        )
        val eligibleResolved = SupporterOfferSelector.resolveAllPlanOffers(
            plans = SupporterBasePlan.PLANS,
            offers = offers,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false
        )
        assertTrue(SupporterOfferSelector.hasAnyEligibleYearlyTrial(eligibleResolved, SupporterTier.FREE, isPioneer = false))
        assertFalse(SupporterOfferSelector.hasAnyEligibleYearlyTrial(eligibleResolved, SupporterTier.FREE, isPioneer = true))
        assertFalse(SupporterOfferSelector.hasAnyEligibleYearlyTrial(eligibleResolved, SupporterTier.GOLD, isPioneer = false))
        assertFalse(SupporterOfferSelector.hasAnyEligibleYearlyTrial(eligibleResolved, SupporterTier.OPEN_SOURCE, isPioneer = false))
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-151.4")
    fun openSourceTier_suppressesFreeTrialEligibilityAndSelection_tstSet151_4() {
        assertFalse(SupporterOfferSelector.isTrialEligibleUser(SupporterTier.OPEN_SOURCE, isPioneer = false))
        val offers = listOf(
            trialOffer("silver-yearly", token = "trial-token"),
            baseOffer("silver-yearly", "24,99 €", token = "base-token")
        )
        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = silverYearly,
            offers = offers,
            effectiveTier = SupporterTier.OPEN_SOURCE,
            isPioneer = false
        )
        assertFalse(resolved.hasEligibleFreeTrial)
        assertEquals("base-token", resolved.offerToken)
    }
}
