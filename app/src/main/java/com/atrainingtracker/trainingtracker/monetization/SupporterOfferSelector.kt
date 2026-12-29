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

import java.util.Locale

/**
 * Pure-JVM representation of a Google Play Billing subscription pricing phase (REQ-SET-086.6).
 */
data class SubscriptionPricingPhase(
    val priceAmountMicros: Long,
    val formattedPrice: String,
    val billingPeriod: String,
    val billingCycleCount: Int = 1
)

/**
 * Pure-JVM representation of a Google Play Billing [com.android.billingclient.api.ProductDetails.SubscriptionOfferDetails]
 * entry for a base plan under [SupporterBasePlan.PRODUCT_ID] (REQ-SET-086.6).
 */
data class SubscriptionOfferCandidate(
    val basePlanId: String,
    val offerId: String?,
    val offerToken: String,
    val pricingPhases: List<SubscriptionPricingPhase>
)

/**
 * Deterministic selection output binding a [SupporterBasePlan] to the preferred Play Billing
 * [offerToken], verified 30-day free-trial eligibility, and unified [formattedRenewalPrice] (REQ-SET-086.6).
 */
data class ResolvedPlanOffer(
    val basePlanId: String,
    val offerToken: String?,
    val hasEligibleFreeTrial: Boolean,
    val trialPeriodIso: String? = null,
    val formattedRenewalPrice: String? = null,
    val offerId: String? = null
)

/**
 * Pure-JVM subscription offer selection and 30-day free-trial eligibility policy (REQ-SET-086.6, ATT-9637).
 *
 * Guarantees fail-closed suppression whenever the athlete is already Pro, Pioneer, evaluating a
 * monthly plan, or Google Play Billing does not expose a finite single-cycle 30-day (`P30D`/`P1M`)
 * zero-price phase followed by a paid recurring renewal phase.
 */
object SupporterOfferSelector {

    const val FREE_TRIAL_OFFER_ID = "free-trial-30d"

    val ELIGIBLE_TRIAL_PERIODS: Set<String> = setOf("P30D", "P1M")

    /**
     * Only Free, non-Pioneer athletes may receive free-trial UI and trial offer selection.
     */
    fun isTrialEligibleUser(effectiveTier: SupporterTier, isPioneer: Boolean): Boolean =
        !effectiveTier.isPro && !isPioneer

    /**
     * Returns true strictly when [offer] begins with a finite single-cycle (`billingCycleCount == 1`)
     * zero-price `P30D` or `P1M` trial phase followed by at least one paid recurring renewal phase
     * (`priceAmountMicros > 0L`). Rejects multi-cycle free offers (`billingCycleCount > 1`),
     * paid introductory discounts, and all-zero offers.
     */
    fun isThirtyDayFreeTrialOffer(offer: SubscriptionOfferCandidate): Boolean {
        if (offer.pricingPhases.size < 2) return false
        val phase0 = offer.pricingPhases.first()
        if (phase0.priceAmountMicros != 0L) return false
        if (phase0.billingCycleCount != 1) return false
        val normalizedPeriod = phase0.billingPeriod.trim().uppercase(Locale.ROOT)
        if (normalizedPeriod !in ELIGIBLE_TRIAL_PERIODS) return false
        return offer.pricingPhases.drop(1).any { it.priceAmountMicros > 0L }
    }

    /**
     * Selects the preferred [ResolvedPlanOffer] for [plan] from Play Billing [offers].
     *
     * - Eligible Free non-Pioneer user on a yearly plan with a valid 30-day trial offer:
     *   prefers `offerId == FREE_TRIAL_OFFER_ID` ("free-trial-30d"), else first matching trial offer.
     * - Ineligible user (Pro, Pioneer), monthly plan, or no eligible trial offer:
     *   returns `hasEligibleFreeTrial = false`, prefers standard base-plan offer (`offerId == null`)
     *   over promotional/discounted/trial offers, and NEVER returns a trial `offerToken`.
     */
    fun selectPreferredOffer(
        plan: SupporterBasePlan,
        offers: List<SubscriptionOfferCandidate>,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): ResolvedPlanOffer {
        val planOffers = offers.filter {
            it.basePlanId == plan.basePlanId && it.offerToken.isNotBlank()
        }

        val baseOffer = planOffers.firstOrNull { it.offerId == null && !hasZeroPricePhase(it) }
            ?: planOffers.firstOrNull { it.offerId == null }
            ?: planOffers.firstOrNull { !isThirtyDayFreeTrialOffer(it) && !hasZeroPricePhase(it) }
        val baseRenewalPrice = extractLastPaidRenewalPrice(baseOffer)

        if (plan.isYearly && isTrialEligibleUser(effectiveTier, isPioneer)) {
            val matchingTrials = planOffers.filter { isThirtyDayFreeTrialOffer(it) }
            val preferredTrial = matchingTrials.firstOrNull { it.offerId == FREE_TRIAL_OFFER_ID }
                ?: matchingTrials.firstOrNull()
            if (preferredTrial != null) {
                val trialRenewalPrice = preferredTrial.pricingPhases
                    .drop(1)
                    .lastOrNull { it.priceAmountMicros > 0L }
                    ?.formattedPrice
                    ?.takeIf { it.isNotBlank() }
                    ?: baseRenewalPrice
                val trialPeriod = preferredTrial.pricingPhases
                    .first()
                    .billingPeriod
                    .trim()
                    .uppercase(Locale.ROOT)
                return ResolvedPlanOffer(
                    basePlanId = plan.basePlanId,
                    offerToken = preferredTrial.offerToken,
                    hasEligibleFreeTrial = true,
                    trialPeriodIso = trialPeriod,
                    formattedRenewalPrice = trialRenewalPrice,
                    offerId = preferredTrial.offerId
                )
            }
        }

        return ResolvedPlanOffer(
            basePlanId = plan.basePlanId,
            offerToken = baseOffer?.offerToken,
            hasEligibleFreeTrial = false,
            trialPeriodIso = null,
            formattedRenewalPrice = baseRenewalPrice,
            offerId = baseOffer?.offerId
        )
    }

    fun resolveAllPlanOffers(
        plans: List<SupporterBasePlan>,
        offers: List<SubscriptionOfferCandidate>,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Map<String, ResolvedPlanOffer> = plans.associate { plan ->
        plan.basePlanId to selectPreferredOffer(
            plan = plan,
            offers = offers,
            effectiveTier = effectiveTier,
            isPioneer = isPioneer
        )
    }

    /**
     * Returns true strictly when the user is trial-eligible and at least one yearly base plan
     * currently resolves to an eligible 30-day free trial (used to gate quota-sheet trial hints).
     */
    fun hasAnyEligibleYearlyTrial(
        resolvedOffers: Map<String, ResolvedPlanOffer>,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean {
        if (!isTrialEligibleUser(effectiveTier, isPioneer)) return false
        return resolvedOffers.values.any { it.hasEligibleFreeTrial }
    }

    private fun hasZeroPricePhase(offer: SubscriptionOfferCandidate): Boolean =
        offer.pricingPhases.any { it.priceAmountMicros == 0L }

    private fun extractLastPaidRenewalPrice(offer: SubscriptionOfferCandidate?): String? =
        offer?.pricingPhases
            ?.lastOrNull { it.priceAmountMicros > 0L }
            ?.formattedPrice
            ?.takeIf { it.isNotBlank() }
}
