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

import com.atrainingtracker.trainingtracker.testing.Tst
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [SupporterBasePlan.PRODUCT_ID], [SupporterPurchaseProcessor]
 * purchase validation, non-PII `obfuscatedProfileId` tagging, cold-start fallback cascade,
 * 3-day acknowledgment filtering, and same-subscription `WITHOUT_PRORATION` replacement policy
 * (REQ-SET-086.1, REQ-SET-086.9, TST-SET-086.11, ATT-6291, ATT-10823).
 */
// Linked test specs: TST-SET-086
class SupporterPurchaseProcessorTest {

    private val silverYearly = SupporterBasePlan.fromBasePlanId("silver-yearly")!!
    private val goldYearly = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
    private val bronzeMonthly = SupporterBasePlan.fromBasePlanId("bronze-monthly")!!

    private fun purchase(
        products: List<String> = listOf(SupporterBasePlan.PRODUCT_ID),
        token: String = "tok-1",
        state: Int = SupporterPurchaseProcessor.PURCHASE_STATE_PURCHASED,
        acknowledged: Boolean = false,
        suspended: Boolean = false,
        profileId: String? = SupporterPurchaseProcessor.encodeProfileId("silver-yearly"),
        purchaseTime: Long = 1_000L,
        pendingUpdate: Boolean = false
    ) = SupporterPurchaseRecord(
        products = products,
        purchaseToken = token,
        purchaseState = state,
        isAcknowledged = acknowledged,
        isAutoRenewing = true,
        isSuspended = suspended,
        obfuscatedProfileId = profileId,
        purchaseTime = purchaseTime,
        hasPendingPurchaseUpdate = pendingUpdate
    )

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun productIdAndProfileTagEncoding_matchActivePlayConsoleConfiguration() {
        assertEquals("att_suppoerter_sub", SupporterBasePlan.PRODUCT_ID)
        SupporterBasePlan.PLANS.forEach { plan ->
            val encoded = SupporterPurchaseProcessor.encodeProfileId(plan.basePlanId)
            assertTrue("Profile ID must stay <= 64 chars", encoded.length <= 64)
            assertEquals(plan.basePlanId, SupporterPurchaseProcessor.decodeBasePlanId(encoded))
            assertEquals(plan, SupporterBasePlan.fromBasePlanId(plan.basePlanId))
        }
        assertNull(SupporterPurchaseProcessor.decodeBasePlanId(null))
        assertNull(SupporterPurchaseProcessor.decodeBasePlanId(""))
        assertNull(SupporterPurchaseProcessor.decodeBasePlanId("vote:radar"))
        assertNull(SupporterPurchaseProcessor.decodeBasePlanId("plan:unknown-plan"))
        assertNull(SupporterBasePlan.fromBasePlanId("nonexistent"))
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun resolveEntitlement_validPurchasedRecord_unlocksTierAndCollectsUnacknowledgedTokens() {
        val unacked = purchase(token = "tok-silver", acknowledged = false, profileId = "plan:silver-yearly")
        val resolved = SupporterPurchaseProcessor.resolveEntitlement(listOf(unacked))

        assertEquals(SupporterTier.SILVER, resolved.tier)
        assertEquals("silver-yearly", resolved.activeBasePlanId)
        assertEquals("tok-silver", resolved.activePurchaseToken)
        assertEquals(listOf("tok-silver"), resolved.purchaseTokensToAcknowledge)
        assertFalse(resolved.hasPendingPurchase)

        val acked = purchase(token = "tok-silver", acknowledged = true, profileId = "plan:silver-yearly")
        val resolvedAcked = SupporterPurchaseProcessor.resolveEntitlement(listOf(acked))
        assertEquals(SupporterTier.SILVER, resolvedAcked.tier)
        assertTrue(resolvedAcked.purchaseTokensToAcknowledge.isEmpty())
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun resolveEntitlement_pendingSuspendedAndForeignProducts_neverUnlockProOrAcknowledge() {
        val pending = purchase(token = "tok-pend", state = SupporterPurchaseProcessor.PURCHASE_STATE_PENDING, acknowledged = false)
        val suspended = purchase(token = "tok-susp", state = SupporterPurchaseProcessor.PURCHASE_STATE_PURCHASED, suspended = true, acknowledged = false)
        val foreign = purchase(products = listOf("att_supporter_sub"), token = "tok-old", state = SupporterPurchaseProcessor.PURCHASE_STATE_PURCHASED)

        val pendingRes = SupporterPurchaseProcessor.resolveEntitlement(listOf(pending))
        assertEquals(SupporterTier.FREE, pendingRes.tier)
        assertTrue(pendingRes.hasPendingPurchase)
        assertTrue(pendingRes.purchaseTokensToAcknowledge.isEmpty())
        assertNull(pendingRes.activePurchaseToken)

        val suspendedRes = SupporterPurchaseProcessor.resolveEntitlement(listOf(suspended, foreign))
        assertEquals(SupporterTier.FREE, suspendedRes.tier)
        assertFalse(suspendedRes.hasPendingPurchase)
        assertTrue(suspendedRes.purchaseTokensToAcknowledge.isEmpty())
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun resolveEntitlement_untaggedPurchase_usesSessionColdStartCacheAndBronzeFallbackCascade() {
        val untagged = purchase(token = "tok-u", profileId = null)

        // 1. In-session pendingLaunchedBasePlanId takes precedence when untagged
        val fromPending = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            pendingLaunchedBasePlanId = "gold-yearly",
            previouslyPersistedTier = SupporterTier.FREE
        )
        assertEquals(SupporterTier.GOLD, fromPending.tier)
        assertEquals("gold-yearly", fromPending.activeBasePlanId)

        // 2. Cold-start untagged restore preserves persisted paid tier when lastKnownToken is null
        val fromColdStartNullToken = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            pendingLaunchedBasePlanId = null,
            previouslyPersistedTier = SupporterTier.DIAMOND,
            lastKnownPurchaseToken = null,
            lastKnownBasePlanId = "diamond-yearly"
        )
        assertEquals(SupporterTier.DIAMOND, fromColdStartNullToken.tier)
        assertEquals("diamond-yearly", fromColdStartNullToken.activeBasePlanId)

        // 3. Matching token preserves persisted paid tier
        val fromMatchingToken = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            previouslyPersistedTier = SupporterTier.GOLD,
            lastKnownPurchaseToken = "tok-u",
            lastKnownBasePlanId = "gold-yearly"
        )
        assertEquals(SupporterTier.GOLD, fromMatchingToken.tier)
        assertEquals("gold-yearly", fromMatchingToken.activeBasePlanId)

        // 4. Mismatched token or Pioneer/FREE falls back safely to minimum paid BRONZE (Pro active)
        val fromFallback = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            previouslyPersistedTier = SupporterTier.GOLD,
            lastKnownPurchaseToken = "other-token"
        )
        assertEquals(SupporterTier.BRONZE, fromFallback.tier)
        assertTrue(fromFallback.tier.isPro)
        assertNull(fromFallback.activeBasePlanId)

        val fromPioneer = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            previouslyPersistedTier = SupporterTier.PIONEER
        )
        assertEquals(SupporterTier.BRONZE, fromPioneer.tier)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun resolveEntitlement_unchangedUntaggedToken_doesNotPromoteToPendingPlan_whileNewTokenDoes() {
        val unchangedBronze = purchase(token = "tok-bronze", profileId = null, acknowledged = true)
        val racingRefresh = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(unchangedBronze),
            pendingLaunchedBasePlanId = "diamond-yearly",
            previouslyPersistedTier = SupporterTier.BRONZE,
            lastKnownPurchaseToken = "tok-bronze",
            lastKnownBasePlanId = "bronze-monthly"
        )
        assertEquals(SupporterTier.BRONZE, racingRefresh.tier)
        assertEquals("bronze-monthly", racingRefresh.activeBasePlanId)

        val newUpgradeToken = purchase(token = "tok-diamond", profileId = null, acknowledged = false)
        val completedUpgrade = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(newUpgradeToken),
            pendingLaunchedBasePlanId = "diamond-yearly",
            previouslyPersistedTier = SupporterTier.BRONZE,
            lastKnownPurchaseToken = "tok-bronze",
            lastKnownBasePlanId = "bronze-monthly"
        )
        assertEquals(SupporterTier.DIAMOND, completedUpgrade.tier)
        assertEquals("diamond-yearly", completedUpgrade.activeBasePlanId)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun resolveEntitlement_multipleActivePurchases_picksHighestTierThenNewestPurchaseTime() {
        val bronze = purchase(token = "tok-b", profileId = "plan:bronze-monthly", purchaseTime = 5_000L)
        val goldOld = purchase(token = "tok-g1", profileId = "plan:gold-yearly", purchaseTime = 2_000L)
        val goldNew = purchase(token = "tok-g2", profileId = "plan:gold-yearly", purchaseTime = 9_000L)

        val resolved = SupporterPurchaseProcessor.resolveEntitlement(listOf(bronze, goldOld, goldNew))
        assertEquals(SupporterTier.GOLD, resolved.tier)
        assertEquals("tok-g2", resolved.activePurchaseToken)
        assertEquals(listOf("tok-b", "tok-g1", "tok-g2"), resolved.purchaseTokensToAcknowledge)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun subscriptionUpdatePolicy_guardsSamePlanAndUsesWithoutProration() {
        assertFalse(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate(null, null, silverYearly))
        assertFalse(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate("", "bronze-yearly", silverYearly))
        assertFalse(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate("tok-1", "silver-yearly", silverYearly))
        assertTrue(SupporterPurchaseProcessor.isSameActiveBasePlan("tok-1", "silver-yearly", silverYearly))
        assertFalse(SupporterPurchaseProcessor.isSameActiveBasePlan("tok-1", "silver-yearly", goldYearly))

        assertTrue(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate("tok-1", "silver-yearly", goldYearly))
        assertTrue(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate("tok-1", "silver-yearly", bronzeMonthly))
        assertTrue(SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate("tok-1", null, goldYearly))

        val upgradeMode = SupporterPurchaseProcessor.selectReplacementMode("silver-yearly", goldYearly)
        val downgradeCadenceMode = SupporterPurchaseProcessor.selectReplacementMode("gold-yearly", bronzeMonthly)
        val silverToBronzeMonthlyMode = SupporterPurchaseProcessor.selectReplacementMode("silver-yearly", bronzeMonthly)
        assertEquals(SupporterPurchaseProcessor.REPLACEMENT_MODE_WITHOUT_PRORATION, upgradeMode)
        assertEquals(SupporterPurchaseProcessor.REPLACEMENT_MODE_WITHOUT_PRORATION, downgradeCadenceMode)
        assertEquals(SupporterPurchaseProcessor.REPLACEMENT_MODE_WITHOUT_PRORATION, silverToBronzeMonthlyMode)
        assertNotEquals("Must never emit Play Billing WITH_TIME_PRORATION (1)", 1, upgradeMode)
        assertNotEquals("Must never emit Play Billing WITH_TIME_PRORATION (1)", 1, downgradeCadenceMode)
        assertNotEquals("Must never emit Play Billing WITH_TIME_PRORATION (1)", 1, silverToBronzeMonthlyMode)
    }

    @Test
    @Tst("TST-SET-151.3")
    fun resolveEntitlement_untaggedPurchaseWithPersistedOpenSource_fallsBackToBronzeNotOpenSource_tstSet151_3() {
        val untagged = purchase(token = "tok-untagged", profileId = null)
        val resolved = SupporterPurchaseProcessor.resolveEntitlement(
            purchases = listOf(untagged),
            previouslyPersistedTier = SupporterTier.OPEN_SOURCE
        )
        assertEquals(
            "OPEN_SOURCE must never be treated as a persisted Play subscription tier",
            SupporterTier.BRONZE,
            resolved.tier
        )
        assertNull(resolved.activeBasePlanId)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.13")
    fun obfuscatedAccountIdGenerationValidationAndIdentifierPairing_enforcePlayLimits_tstSet086_13() {
        val first = SupporterPurchaseProcessor.generateObfuscatedAccountId()
        val second = SupporterPurchaseProcessor.generateObfuscatedAccountId()
        assertNotEquals("Per-install obfuscatedAccountId must not be a static constant", first, second)
        listOf(first, second).forEach { id ->
            assertTrue("Generated ID must be valid: $id", SupporterPurchaseProcessor.isValidObfuscatedAccountId(id))
            assertTrue("Generated ID must be <= 64 chars", id.length <= SupporterPurchaseProcessor.MAX_OBFUSCATED_ID_LENGTH)
            assertEquals("Generated ID must be RFC 4122 UUID v4", 4, UUID.fromString(id).version())
            assertFalse("Generated ID must not contain PII '@'", id.contains('@'))
        }

        // Reject blank, whitespace, PII email, control characters, and >64-char strings
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId(null))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId(""))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId("   "))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId("athlete@example.com"))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId("Jane Doe"))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId("id\nline"))
        assertFalse(SupporterPurchaseProcessor.isValidObfuscatedAccountId("a".repeat(65)))
        assertTrue(SupporterPurchaseProcessor.isValidObfuscatedAccountId("a".repeat(64)))

        // All 5 plans pair cleanly with preserved "plan:<basePlanId>" prefix and <= 64-char limits
        SupporterBasePlan.PLANS.forEach { plan ->
            val ids = SupporterPurchaseProcessor.buildBillingIdentifiers(first, plan.basePlanId)
            assertEquals(first, ids.obfuscatedAccountId)
            assertEquals("plan:${plan.basePlanId}", ids.obfuscatedProfileId)
            assertTrue(ids.obfuscatedAccountId.length <= 64)
            assertTrue(ids.obfuscatedProfileId.length <= 64)
            assertEquals(plan.basePlanId, SupporterPurchaseProcessor.decodeBasePlanId(ids.obfuscatedProfileId))
        }

        assertThrows(IllegalArgumentException::class.java) {
            SupporterPurchaseProcessor.buildBillingIdentifiers("user@example.com", "silver-yearly")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SupporterPurchaseProcessor.buildBillingIdentifiers("", "silver-yearly")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SupporterPurchaseProcessor.buildBillingIdentifiers(first, "x".repeat(60))
        }
    }
}
