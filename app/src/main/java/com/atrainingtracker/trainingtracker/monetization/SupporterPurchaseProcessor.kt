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

import android.content.Context
import java.util.UUID

/** Pure-JVM snapshot of a Google Play Billing purchase record (REQ-SET-086.9, ATT-6291). */
data class SupporterPurchaseRecord(
    val products: List<String>,
    val purchaseToken: String,
    val purchaseState: Int,
    val isAcknowledged: Boolean,
    val isAutoRenewing: Boolean = true,
    val isSuspended: Boolean = false,
    val obfuscatedProfileId: String? = null,
    val purchaseTime: Long = 0L,
    val hasPendingPurchaseUpdate: Boolean = false
)

/** Deterministic entitlement resolution output from active Play Billing purchases (REQ-SET-086.9). */
data class ResolvedPurchaseEntitlement(
    val tier: SupporterTier,
    val activeBasePlanId: String?,
    val activePurchaseToken: String?,
    val purchaseTokensToAcknowledge: List<String>,
    val hasPendingPurchase: Boolean,
    val hasPendingUpdate: Boolean
)

/** Lightweight persisted billing metadata cache across cold starts (0 LoC on SettingsDataStore). */
data class CachedBillingSnapshot(
    val purchaseToken: String? = null,
    val basePlanId: String? = null,
    val tier: SupporterTier? = null,
    val hadPlayPurchase: Boolean = false,
    val obfuscatedAccountId: String? = null
)

/** Injectable persistence contract for the lightweight Supporter Play Billing metadata cache. */
interface SupporterBillingCache {
    fun read(): CachedBillingSnapshot
    fun writeActive(purchaseToken: String, basePlanId: String?, tier: SupporterTier)
    fun clearActivePreservingHistory()
    fun writeObfuscatedAccountId(obfuscatedAccountId: String)
}

/** Private [android.content.SharedPreferences]-backed [SupporterBillingCache] (coding standards §5.5). */
class SharedPreferencesSupporterBillingCache(context: Context) : SupporterBillingCache {
    private val appContext: Context = context.applicationContext ?: context

    private fun prefs() = runCatching {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }.getOrNull()

    override fun read(): CachedBillingSnapshot {
        val sp = prefs() ?: return CachedBillingSnapshot()
        return runCatching {
            val token = sp.getString(KEY_PURCHASE_TOKEN, null)?.takeIf { it.isNotBlank() }
            val basePlanId = sp.getString(KEY_BASE_PLAN_ID, null)?.takeIf { it.isNotBlank() }
            val tier = sp.getString(KEY_TIER, null)?.let { runCatching { SupporterTier.valueOf(it) }.getOrNull() }
            val accountId = sp.getString(KEY_OBFUSCATED_ACCOUNT_ID, null)
                ?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)
            CachedBillingSnapshot(token, basePlanId, tier, sp.getBoolean(KEY_HAD_PLAY_PURCHASE, false), accountId)
        }.getOrDefault(CachedBillingSnapshot())
    }

    override fun writeActive(purchaseToken: String, basePlanId: String?, tier: SupporterTier) {
        val sp = prefs() ?: return
        runCatching {
            sp.edit()
                .putString(KEY_PURCHASE_TOKEN, purchaseToken)
                .putString(KEY_BASE_PLAN_ID, basePlanId)
                .putString(KEY_TIER, tier.name)
                .putBoolean(KEY_HAD_PLAY_PURCHASE, true)
                .apply()
        }
    }

    override fun clearActivePreservingHistory() {
        val sp = prefs() ?: return
        runCatching {
            sp.edit().remove(KEY_PURCHASE_TOKEN).remove(KEY_BASE_PLAN_ID).remove(KEY_TIER).apply()
        }
    }

    override fun writeObfuscatedAccountId(obfuscatedAccountId: String) {
        if (!SupporterPurchaseProcessor.isValidObfuscatedAccountId(obfuscatedAccountId)) return
        val sp = prefs() ?: return
        runCatching {
            sp.edit().putString(KEY_OBFUSCATED_ACCOUNT_ID, obfuscatedAccountId).apply()
        }
    }

    companion object {
        const val PREFS_NAME = "supporter_billing_cache"
        private const val KEY_PURCHASE_TOKEN = "purchase_token"
        private const val KEY_BASE_PLAN_ID = "base_plan_id"
        private const val KEY_TIER = "tier"
        private const val KEY_HAD_PLAY_PURCHASE = "had_play_purchase"
        private const val KEY_OBFUSCATED_ACCOUNT_ID = "obfuscated_account_id"
    }
}

/** Validated paired Play Billing checkout identifiers (non-PII, <= 64 chars) (REQ-SET-086.10). */
data class BillingFlowIdentifiers(
    val obfuscatedAccountId: String,
    val obfuscatedProfileId: String
)

/** User-visible Google Play Billing feedback events surfaced on SupporterScreen (REQ-SET-086.9). */
sealed class SupporterBillingEvent {
    data class PurchaseActivated(val tier: SupporterTier) : SupporterBillingEvent()
    data object PurchasePending : SupporterBillingEvent()
    data object PurchaseError : SupporterBillingEvent()
}

/**
 * Pure-JVM processor for Play Billing purchase verification, non-PII `obfuscatedProfileId`
 * plan tagging, 3-day acknowledgment selection, and same-subscription replacement rules (REQ-SET-086.9).
 */
object SupporterPurchaseProcessor {

    const val PROFILE_ID_PREFIX = "plan:"
    const val MAX_OBFUSCATED_ID_LENGTH = 64
    /** Mirrors Play Billing `Purchase.PurchaseState.PURCHASED` (verified in `testPlay`). */
    const val PURCHASE_STATE_PURCHASED = 1
    /** Mirrors Play Billing `Purchase.PurchaseState.PENDING` (verified in `testPlay`). */
    const val PURCHASE_STATE_PENDING = 2
    /** Mirrors Play Billing `ReplacementMode.WITHOUT_PRORATION` (verified in `testPlay`). */
    const val REPLACEMENT_MODE_WITHOUT_PRORATION = 3
    private val OBFUSCATED_ACCOUNT_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")

    /** Generates a non-PII per-install RFC 4122 UUID v4 (36 chars <= 64) for `setObfuscatedAccountId`. */
    fun generateObfuscatedAccountId(): String = UUID.randomUUID().toString()

    /** Validates a non-blank, non-PII `obfuscatedAccountId` within Play Billing's 64-char limit. */
    fun isValidObfuscatedAccountId(value: String?): Boolean =
        !value.isNullOrBlank() &&
            value.length <= MAX_OBFUSCATED_ID_LENGTH &&
            OBFUSCATED_ACCOUNT_ID_REGEX.matches(value)

    /** Builds and validates paired `obfuscatedAccountId` + `obfuscatedProfileId` (`plan:<basePlanId>`). */
    fun buildBillingIdentifiers(obfuscatedAccountId: String, basePlanId: String): BillingFlowIdentifiers {
        require(isValidObfuscatedAccountId(obfuscatedAccountId)) {
            "Invalid obfuscatedAccountId: must be non-blank, non-PII, and <= $MAX_OBFUSCATED_ID_LENGTH chars"
        }
        val profileId = encodeProfileId(basePlanId)
        require(profileId.isNotBlank() && profileId.length <= MAX_OBFUSCATED_ID_LENGTH) {
            "Invalid obfuscatedProfileId: must be non-blank and <= $MAX_OBFUSCATED_ID_LENGTH chars"
        }
        return BillingFlowIdentifiers(obfuscatedAccountId = obfuscatedAccountId, obfuscatedProfileId = profileId)
    }

    /** Encodes a non-PII Play Billing `obfuscatedProfileId` tag (<= 64 chars) for [basePlanId]. */
    fun encodeProfileId(basePlanId: String): String = "$PROFILE_ID_PREFIX$basePlanId"

    /** Decodes and validates a canonical `basePlanId` from Play Billing's [obfuscatedProfileId]. */
    fun decodeBasePlanId(obfuscatedProfileId: String?): String? {
        if (obfuscatedProfileId.isNullOrBlank() || !obfuscatedProfileId.startsWith(PROFILE_ID_PREFIX)) return null
        return SupporterBasePlan.fromBasePlanId(obfuscatedProfileId.removePrefix(PROFILE_ID_PREFIX).trim())?.basePlanId
    }

    /**
     * Evaluates Play Billing [purchases] for [SupporterBasePlan.PRODUCT_ID] (`"att_suppoerter_sub"`).
     * Grants Pro and schedules acknowledgment strictly for non-suspended `PURCHASED` records.
     */
    fun resolveEntitlement(
        purchases: List<SupporterPurchaseRecord>,
        pendingLaunchedBasePlanId: String? = null,
        previouslyPersistedTier: SupporterTier = SupporterTier.FREE,
        lastKnownPurchaseToken: String? = null,
        lastKnownBasePlanId: String? = null
    ): ResolvedPurchaseEntitlement {
        val productPurchases = purchases.filter { SupporterBasePlan.PRODUCT_ID in it.products }
        val hasPendingPurchase = productPurchases.any {
            it.purchaseState == PURCHASE_STATE_PENDING && !it.isSuspended
        }
        val validActive = productPurchases.filter {
            it.purchaseState == PURCHASE_STATE_PURCHASED && !it.isSuspended && it.purchaseToken.isNotBlank()
        }
        if (validActive.isEmpty()) {
            return ResolvedPurchaseEntitlement(SupporterTier.FREE, null, null, emptyList(), hasPendingPurchase, false)
        }

        val tokensToAck = validActive.filter { !it.isAcknowledged }.map { it.purchaseToken }.distinct()
        val winner = validActive.map { record ->
            val (tier, basePlanId) = resolveTierAndBasePlan(
                record, pendingLaunchedBasePlanId, previouslyPersistedTier, lastKnownPurchaseToken, lastKnownBasePlanId
            )
            Triple(record, tier, basePlanId)
        }.maxWith(
            compareBy<Triple<SupporterPurchaseRecord, SupporterTier, String?>> { it.second.rank }
                .thenBy { it.first.purchaseTime }
        )

        return ResolvedPurchaseEntitlement(
            tier = winner.second,
            activeBasePlanId = winner.third,
            activePurchaseToken = winner.first.purchaseToken,
            purchaseTokensToAcknowledge = tokensToAck,
            hasPendingPurchase = hasPendingPurchase,
            hasPendingUpdate = winner.first.hasPendingPurchaseUpdate
        )
    }

    /** Returns true strictly when an active token exists and [targetPlan] differs from [activeBasePlanId]. */
    fun shouldAttachSubscriptionUpdate(
        activePurchaseToken: String?,
        activeBasePlanId: String?,
        targetPlan: SupporterBasePlan
    ): Boolean = !activePurchaseToken.isNullOrBlank() && activeBasePlanId != targetPlan.basePlanId

    /** Returns true when [targetPlan] matches the active base plan already backed by [activePurchaseToken]. */
    fun isSameActiveBasePlan(
        activePurchaseToken: String?,
        activeBasePlanId: String?,
        targetPlan: SupporterBasePlan
    ): Boolean = !activePurchaseToken.isNullOrBlank() && activeBasePlanId == targetPlan.basePlanId

    /**
     * Selects `WITHOUT_PRORATION` (`3`) for all same-subscription (`att_suppoerter_sub`) upgrades,
     * downgrades, and cadence switches (Google Play rejects `WITH_TIME_PRORATION` with code=5).
     */
    fun selectReplacementMode(
        @Suppress("UNUSED_PARAMETER") currentBasePlanId: String?,
        @Suppress("UNUSED_PARAMETER") targetPlan: SupporterBasePlan
    ): Int = REPLACEMENT_MODE_WITHOUT_PRORATION

    private fun resolveTierAndBasePlan(
        record: SupporterPurchaseRecord,
        pendingLaunchedBasePlanId: String?,
        previouslyPersistedTier: SupporterTier,
        lastKnownPurchaseToken: String?,
        lastKnownBasePlanId: String?
    ): Pair<SupporterTier, String?> {
        val taggedPlan = SupporterBasePlan.fromBasePlanId(decodeBasePlanId(record.obfuscatedProfileId))
        val pendingPlan = SupporterBasePlan.fromBasePlanId(pendingLaunchedBasePlanId)
        val isPaidPersisted = previouslyPersistedTier.isPro &&
            previouslyPersistedTier != SupporterTier.PIONEER &&
            previouslyPersistedTier != SupporterTier.OPEN_SOURCE
        val tokenMatches = lastKnownPurchaseToken == null || lastKnownPurchaseToken == record.purchaseToken
        val isNewToken = lastKnownPurchaseToken == null || lastKnownPurchaseToken != record.purchaseToken
        return when {
            taggedPlan != null -> taggedPlan.tier to taggedPlan.basePlanId
            pendingPlan != null && isNewToken -> pendingPlan.tier to pendingPlan.basePlanId
            isPaidPersisted && tokenMatches -> {
                val matchingBase = SupporterBasePlan.fromBasePlanId(lastKnownBasePlanId)
                    ?.takeIf { it.tier == previouslyPersistedTier }?.basePlanId
                previouslyPersistedTier to matchingBase
            }
            else -> SupporterTier.BRONZE to null
        }
    }
}
