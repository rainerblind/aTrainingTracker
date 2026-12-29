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

import androidx.annotation.StringRes
import com.atrainingtracker.R

private const val RANK_OPEN_SOURCE = 6

/**
 * Supporter tiers and rank definitions for the aTrainingTracker monetization model (REQ-SET-086).
 */
enum class SupporterTier(val rank: Int, @StringRes val titleRes: Int) {
    FREE(0, R.string.supporter_tier_free),
    PIONEER(1, R.string.supporter_tier_pioneer),
    BRONZE(2, R.string.supporter_tier_bronze),
    SILVER(3, R.string.supporter_tier_silver),
    GOLD(4, R.string.supporter_tier_gold),
    DIAMOND(5, R.string.supporter_tier_diamond),
    OPEN_SOURCE(RANK_OPEN_SOURCE, R.string.supporter_tier_open_source);

    val isPro: Boolean get() = this != FREE
}

/**
 * Diagnostic debug overrides for local and UI verification in BuildConfig.DEBUG (REQ-SET-087).
 */
enum class SupporterTierOverride {
    AUTO,
    FORCE_FREE,
    FORCE_PIONEER,
    FORCE_BRONZE,
    FORCE_SILVER,
    FORCE_GOLD,
    FORCE_DIAMOND,
    FORCE_OPEN_SOURCE;

    fun toSupporterTier(): SupporterTier? = when (this) {
        AUTO -> null
        FORCE_FREE -> SupporterTier.FREE
        FORCE_PIONEER -> SupporterTier.PIONEER
        FORCE_BRONZE -> SupporterTier.BRONZE
        FORCE_SILVER -> SupporterTier.SILVER
        FORCE_GOLD -> SupporterTier.GOLD
        FORCE_DIAMOND -> SupporterTier.DIAMOND
        FORCE_OPEN_SOURCE -> SupporterTier.OPEN_SOURCE
    }
}

/**
 * Google Play Billing base plan configuration for "att_suppoerter_sub" (REQ-SET-086.1, ATT-6291).
 */
data class SupporterBasePlan(
    val basePlanId: String,
    val tier: SupporterTier,
    val priceFormatted: String,
    val period: String,
    val isRecommended: Boolean = false
) {
    /** Whether this base plan bills on an annual cadence eligible for yearly free-trial offers (REQ-SET-086.6). */
    val isYearly: Boolean get() = period == "year"

    /**
     * Returns the localized 1-2 line fairness/persona subtitle resource for this base plan (REQ-SET-115.3).
     */
    @StringRes
    fun subtitleRes(): Int = when (basePlanId) {
        "bronze-monthly" -> R.string.supporter_plan_subtitle_bronze_monthly
        "bronze-yearly" -> R.string.supporter_plan_subtitle_bronze_yearly
        "silver-yearly" -> R.string.supporter_plan_subtitle_silver_yearly
        "gold-yearly" -> R.string.supporter_plan_subtitle_gold_yearly
        "diamond-yearly" -> R.string.supporter_plan_subtitle_diamond_yearly
        else -> R.string.supporter_plan_subtitle_silver_yearly
    }

    companion object {
        const val PRODUCT_ID = "att_suppoerter_sub"

        // Silver-first fair anchoring order (REQ-SET-086.1, REQ-SET-115.3, ATT-9637)
        val PLANS = listOf(
            SupporterBasePlan("silver-yearly", SupporterTier.SILVER, "25 €", "year", isRecommended = true),
            SupporterBasePlan("gold-yearly", SupporterTier.GOLD, "50 €", "year"),
            SupporterBasePlan("diamond-yearly", SupporterTier.DIAMOND, "100 €", "year"),
            SupporterBasePlan("bronze-yearly", SupporterTier.BRONZE, "10 €", "year"),
            SupporterBasePlan("bronze-monthly", SupporterTier.BRONZE, "2 €", "month")
        )

        /** Resolves a canonical [SupporterBasePlan] from its Play Billing [basePlanId], or null if unrecognized. */
        fun fromBasePlanId(basePlanId: String?): SupporterBasePlan? =
            basePlanId?.let { id -> PLANS.firstOrNull { it.basePlanId == id } }
    }
}
