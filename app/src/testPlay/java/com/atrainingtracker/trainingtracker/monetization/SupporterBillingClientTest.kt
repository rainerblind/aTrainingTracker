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
import com.android.billingclient.api.AccountIdentifiers
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.AcknowledgePurchaseResponseListener
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.supporter.handlePlanSelection
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
import io.mockk.verify
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [SupporterBillingClient], [SupporterBillingCache], [Context.findActivity],
 * [ProductDetails] offer mapping, single-flight dual refresh drain, purchase acknowledgment,
 * cold-start cache, same-subscription `WITHOUT_PRORATION` replacement, silent restoration, Debug safety, and
 * [handlePlanSelection] (REQ-SET-086.6, REQ-SET-086.9, TST-SET-086.8, TST-SET-086.11, ATT-6291, ATT-10823).
 */
// Linked test specs: TST-SET-086, TST-SET-150
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupporterBillingClientTest {

    private class InMemoryBillingCache(initial: CachedBillingSnapshot = CachedBillingSnapshot()) : SupporterBillingCache {
        var snapshot: CachedBillingSnapshot = initial
        var readCount: Int = 0
        var writeAccountIdCount: Int = 0
        override fun read(): CachedBillingSnapshot {
            readCount++
            return snapshot
        }
        override fun writeActive(purchaseToken: String, basePlanId: String?, tier: SupporterTier) {
            snapshot = snapshot.copy(
                purchaseToken = purchaseToken,
                basePlanId = basePlanId,
                tier = tier,
                hadPlayPurchase = true
            )
        }
        override fun clearActivePreservingHistory() {
            snapshot = snapshot.copy(purchaseToken = null, basePlanId = null, tier = null)
        }
        override fun writeObfuscatedAccountId(obfuscatedAccountId: String) {
            writeAccountIdCount++
            snapshot = snapshot.copy(obfuscatedAccountId = obfuscatedAccountId)
        }
    }

    private fun billingResult(code: Int): BillingResult =
        BillingResult.newBuilder().setResponseCode(code).build()

    private fun mockProductDetails(basePlanIds: List<String> = listOf("silver-yearly", "gold-yearly")): ProductDetails {
        val offers = basePlanIds.map { bp ->
            val phase = mockk<ProductDetails.PricingPhase> {
                every { priceAmountMicros } returns 25_000_000L
                every { formattedPrice } returns "25,00 €"
                every { billingPeriod } returns "P1Y"
                every { billingCycleCount } returns 0
            }
            val phases = mockk<ProductDetails.PricingPhases> { every { pricingPhaseList } returns listOf(phase) }
            mockk<ProductDetails.SubscriptionOfferDetails> {
                every { basePlanId } returns bp
                every { offerId } returns null
                every { offerToken } returns "token-$bp"
                every { pricingPhases } returns phases
            }
        }
        return mockk(relaxed = true) {
            every { productId } returns SupporterBasePlan.PRODUCT_ID
            every { subscriptionOfferDetails } returns offers
        }
    }

    private fun mockPurchase(
        token: String,
        profileId: String?,
        state: Int = Purchase.PurchaseState.PURCHASED,
        acknowledged: Boolean = false,
        suspended: Boolean = false,
        products: List<String> = listOf(SupporterBasePlan.PRODUCT_ID),
        accountId: String? = null
    ): Purchase {
        val ids = if (profileId != null || accountId != null) {
            mockk<AccountIdentifiers> {
                every { obfuscatedProfileId } returns profileId
                every { obfuscatedAccountId } returns accountId
            }
        } else {
            null
        }
        return mockk(relaxed = true) {
            every { this@mockk.products } returns products
            every { purchaseToken } returns token
            every { purchaseState } returns state
            every { isAcknowledged } returns acknowledged
            every { isAutoRenewing } returns true
            every { isSuspended } returns suspended
            every { accountIdentifiers } returns ids
            every { purchaseTime } returns 1_000L
            every { pendingPurchaseUpdate } returns null
        }
    }

    @After
    fun tearDown() {
        SupporterBillingClient.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-SET-086")
    fun findActivity_unwrapsNestedContextWrappersAndReturnsNullForApplication() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        assertNull(appContext.findActivity())

        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, wrapped.findActivity())
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.8")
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
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun createForTesting_doesNotEagerlyTouchSettingsDataStore_andFailsClosedSafely() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        var dataStoreAccessed = false
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = {
                dataStoreAccessed = true
                mockk(relaxed = true)
            },
            billingCache = InMemoryBillingCache()
        )
        assertFalse("SettingsDataStore must resolve lazily (coding standards §5.5)", dataStoreAccessed)

        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        client.refreshOffers()
        assertTrue(client.subscriptionOffers.value.isEmpty())
        assertFalse(client.launchSubscriptionFlow(activity, silver, SupporterTier.FREE, isPioneer = false))
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun singleFlightConnection_drainsBothOffersAndPurchasesOnSetupOk_usingActiveProductId() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val stateListenerSlot = slot<BillingClientStateListener>()
        val productListenerSlot = slot<ProductDetailsResponseListener>()
        val purchasesListenerSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returnsMany listOf(false, false, true, true)
            every { startConnection(capture(stateListenerSlot)) } returns Unit
            every { queryProductDetailsAsync(any<QueryProductDetailsParams>(), capture(productListenerSlot)) } returns Unit
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesListenerSlot)) } returns Unit
        }
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = InMemoryBillingCache(),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        client.refreshOffers()
        client.refreshPurchases()
        verify(exactly = 1) { mockBilling.startConnection(any()) }

        stateListenerSlot.captured.onBillingSetupFinished(billingResult(BillingClient.BillingResponseCode.OK))
        verify(exactly = 1) { mockBilling.queryProductDetailsAsync(any(), any()) }
        verify(exactly = 1) { mockBilling.queryPurchasesAsync(any<QueryPurchasesParams>(), any<PurchasesResponseListener>()) }

        val pd = mockProductDetails()
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(pd) }
        productListenerSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)
        assertEquals(2, client.subscriptionOffers.value.size)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun onPurchasesUpdated_acknowledgesOncePersistsTier_andSilentRefreshDoesNotSpamOrDuplicateAck() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        val cache = InMemoryBillingCache()
        var capturedListener: PurchasesUpdatedListener? = null
        val purchasesListenerSlot = slot<PurchasesResponseListener>()
        val ackListenerSlot = slot<AcknowledgePurchaseResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { acknowledgePurchase(any<AcknowledgePurchaseParams>(), capture(ackListenerSlot)) } answers {
                ackListenerSlot.captured.onAcknowledgePurchaseResponse(billingResult(BillingClient.BillingResponseCode.OK))
            }
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesListenerSlot)) } returns Unit
        }

        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, listener ->
                capturedListener = listener
                mockBilling
            },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshPurchases() // triggers factory

        val events = mutableListOf<SupporterBillingEvent>()
        val collectJob = CoroutineScope(Dispatchers.Unconfined).launch {
            client.billingEvents.collect { events.add(it) }
        }

        val unackedSilver = mockPurchase("tok-s1", "plan:silver-yearly", acknowledged = false)
        capturedListener!!.onPurchasesUpdated(billingResult(BillingClient.BillingResponseCode.OK), listOf(unackedSilver))

        verify(exactly = 1) { mockBilling.acknowledgePurchase(any(), any()) }
        coVerify(exactly = 1) { mockSettings.setSupporterTier(SupporterTier.SILVER) }
        assertEquals("silver-yearly", client.activeBasePlanId.value)
        assertEquals(SupporterTier.SILVER, cache.snapshot.tier)
        assertEquals(listOf(SupporterBillingEvent.PurchaseActivated(SupporterTier.SILVER)), events)

        // Immediate onResume() refreshPurchases() reading stale unacknowledged cache must NOT duplicate ack or spam snackbar
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(unackedSilver)
        )
        verify(exactly = 1) { mockBilling.acknowledgePurchase(any(), any()) }
        assertEquals(1, events.size)
        collectJob.cancel()
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun failedAcknowledge_retriesOnNextRefresh_andPendingToPurchasedEmitsActivationOnce() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        val purchasesListenerSlot = slot<PurchasesResponseListener>()
        var ackAttempt = 0
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesListenerSlot)) } returns Unit
            every { acknowledgePurchase(any(), any()) } answers {
                ackAttempt++
                val code = if (ackAttempt == 1) BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE else BillingClient.BillingResponseCode.OK
                secondArg<AcknowledgePurchaseResponseListener>().onAcknowledgePurchaseResponse(billingResult(code))
            }
        }
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = InMemoryBillingCache(),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        val events = mutableListOf<SupporterBillingEvent>()
        val collectJob = CoroutineScope(Dispatchers.Unconfined).launch {
            client.billingEvents.collect { events.add(it) }
        }

        // First: PENDING does not unlock Pro or acknowledge
        client.refreshPurchases()
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-p", "plan:gold-yearly", state = Purchase.PurchaseState.PENDING, acknowledged = false))
        )
        coVerify(exactly = 0) { mockSettings.setSupporterTier(SupporterTier.GOLD) }
        verify(exactly = 0) { mockBilling.acknowledgePurchase(any(), any()) }
        assertEquals(listOf(SupporterBillingEvent.PurchasePending), events)

        // Second: transitions PENDING -> PURCHASED, ack attempt 1 fails transiently
        client.refreshPurchases()
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-p", "plan:gold-yearly", state = Purchase.PurchaseState.PURCHASED, acknowledged = false))
        )
        verify(exactly = 1) { mockBilling.acknowledgePurchase(any(), any()) }
        assertEquals(listOf(SupporterBillingEvent.PurchasePending, SupporterBillingEvent.PurchaseActivated(SupporterTier.GOLD)), events)

        // Third: next resume retries failed ack and succeeds without duplicating snackbar
        client.refreshPurchases()
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-p", "plan:gold-yearly", state = Purchase.PurchaseState.PURCHASED, acknowledged = false))
        )
        verify(exactly = 2) { mockBilling.acknowledgePurchase(any(), any()) }
        assertEquals(2, events.size)
        collectJob.cancel()
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun coldStartUntaggedRestore_preservesGoldTierFromBillingCache_andOfflinePreservesTier() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.GOLD)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        val cache = InMemoryBillingCache(
            CachedBillingSnapshot(purchaseToken = "tok-gold", basePlanId = "gold-yearly", tier = SupporterTier.GOLD, hadPlayPurchase = true)
        )
        val purchasesListenerSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesListenerSlot)) } returns Unit
        }
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        assertEquals("gold-yearly", client.activeBasePlanId.value)

        // Offline / BILLING_UNAVAILABLE must NEVER wipe cached tier
        client.refreshPurchases()
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.BILLING_UNAVAILABLE),
            emptyList()
        )
        coVerify(exactly = 0) { mockSettings.setSupporterTier(SupporterTier.FREE) }

        // Untagged restored purchase with matching token preserves GOLD instead of downgrading to BRONZE
        client.refreshPurchases()
        purchasesListenerSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-gold", profileId = null, acknowledged = true))
        )
        coVerify(exactly = 1) { mockSettings.setSupporterTier(SupporterTier.GOLD) }
        assertEquals("gold-yearly", client.activeBasePlanId.value)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun emptyAuthoritativeQuery_downgradesInRelease_andProtectsLocalDebugShortcutUnlessPlayPurchaseObserved() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
        }

        // Debug without prior Play purchase preserves local shortcut
        val debugSettingsNoPlay = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.SILVER)
        }
        val debugClientNoPlay = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { debugSettingsNoPlay },
            billingCache = InMemoryBillingCache(CachedBillingSnapshot(hadPlayPurchase = false)),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isDebugBuild = true
        )
        debugClientNoPlay.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(billingResult(BillingClient.BillingResponseCode.OK), emptyList())
        coVerify(exactly = 0) { debugSettingsNoPlay.setSupporterTier(SupporterTier.FREE) }

        // Debug WITH prior Play purchase (License Tester expiry) downgrades to FREE
        val debugSettingsWithPlay = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.SILVER)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        val debugClientWithPlay = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { debugSettingsWithPlay },
            billingCache = InMemoryBillingCache(CachedBillingSnapshot("tok-1", "silver-yearly", SupporterTier.SILVER, hadPlayPurchase = true)),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isDebugBuild = true
        )
        debugClientWithPlay.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(billingResult(BillingClient.BillingResponseCode.OK), emptyList())
        coVerify(exactly = 1) { debugSettingsWithPlay.setSupporterTier(SupporterTier.FREE) }

        // Release ALWAYS downgrades to FREE on authoritative OK empty list
        val releaseSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.SILVER)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        val releaseClient = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { releaseSettings },
            billingCache = InMemoryBillingCache(CachedBillingSnapshot(hadPlayPurchase = false)),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isDebugBuild = false
        )
        releaseClient.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(billingResult(BillingClient.BillingResponseCode.OK), emptyList())
        coVerify(exactly = 1) { releaseSettings.setSupporterTier(SupporterTier.FREE) }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun launchSubscriptionFlow_handlesItemAlreadyOwnedSamePlanGuardAndWithoutProrationSwitchInApp() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.SILVER)
        }
        val productListenerSlot = slot<ProductDetailsResponseListener>()
        val createdBuilders = mutableListOf<BillingFlowParams.Builder>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productListenerSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returnsMany listOf(
                billingResult(BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED),
                billingResult(BillingClient.BillingResponseCode.OK),
                billingResult(BillingClient.BillingResponseCode.OK)
            )
        }
        val cache = InMemoryBillingCache(
            CachedBillingSnapshot("tok-silver", "silver-yearly", SupporterTier.SILVER, hadPlayPurchase = true)
        )
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, _ -> mockBilling },
            billingFlowParamsBuilderFactory = {
                spyk(BillingFlowParams.newBuilder()).also(createdBuilders::add)
            },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshOffers()
        val pd = mockProductDetails(listOf("silver-yearly", "gold-yearly", "bronze-monthly"))
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(pd) }
        productListenerSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        val silver = SupporterBasePlan.fromBasePlanId("silver-yearly")!!
        val gold = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
        val bronzeMonthly = SupporterBasePlan.fromBasePlanId("bronze-monthly")!!

        // 1. Same active base plan returns true without redundant launchBillingFlow
        assertTrue(client.launchSubscriptionFlow(activity, silver, SupporterTier.SILVER, isPioneer = false))
        verify(exactly = 0) { mockBilling.launchBillingFlow(any(), any()) }
        verify(exactly = 1) { mockBilling.queryPurchasesAsync(any<QueryPurchasesParams>(), any<PurchasesResponseListener>()) }

        // 2. ITEM_ALREADY_OWNED returns true (handled in-app, NO browser fallback) and triggers refreshPurchases()
        assertTrue(client.launchSubscriptionFlow(activity, gold, SupporterTier.SILVER, isPioneer = false))
        verify(exactly = 1) { mockBilling.launchBillingFlow(activity, any()) }
        verify(exactly = 2) { mockBilling.queryPurchasesAsync(any<QueryPurchasesParams>(), any<PurchasesResponseListener>()) }

        // 3. Upgrade and downgrade/cadence switch launch OK with WITHOUT_PRORATION (never WITH_TIME_PRORATION)
        assertTrue(client.launchSubscriptionFlow(activity, gold, SupporterTier.SILVER, isPioneer = false))
        assertTrue(client.launchSubscriptionFlow(activity, bronzeMonthly, SupporterTier.SILVER, isPioneer = false))
        verify(exactly = 3) { mockBilling.launchBillingFlow(activity, any()) }

        assertEquals(3, createdBuilders.size)
        createdBuilders.forEach { builder ->
            val detailsListSlot = slot<List<BillingFlowParams.ProductDetailsParams>>()
            verify(exactly = 1) { builder.setProductDetailsParamsList(capture(detailsListSlot)) }
            val replacementParams = detailsListSlot.captured.single().subscriptionProductReplacementParams
            assertNotNull(replacementParams)
            assertEquals(SupporterBasePlan.PRODUCT_ID, replacementParams?.oldProductId)
            assertEquals(
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
                    .ReplacementMode.WITHOUT_PRORATION,
                replacementParams?.replacementMode
            )
            assertNotEquals(
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
                    .ReplacementMode.WITH_TIME_PRORATION,
                replacementParams?.replacementMode
            )
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.8")
    fun handlePlanSelection_dispatchesPlayBillingFlowFirstAndSkipsFallbackWhenLaunched() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrappedContext = ContextWrapper(activity)
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val mockSettings = mockk<SettingsDataStore>(relaxed = true)
        var launchedPlanId: String? = null

        val fakeProvider = object : SupporterBillingOfferProvider {
            override val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>> = MutableStateFlow(emptyList())
            override val activeBasePlanId: StateFlow<String?> = MutableStateFlow(null)
            override val billingEvents: SharedFlow<SupporterBillingEvent> = MutableSharedFlow()
            override fun refreshOffers() = Unit
            override fun refreshPurchases() = Unit
            override fun launchSubscriptionFlow(
                activity: Activity,
                plan: SupporterBasePlan,
                effectiveTier: SupporterTier,
                isPioneer: Boolean
            ): Boolean {
                launchedPlanId = plan.basePlanId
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
        coVerify(exactly = 0) { mockSettings.setSupporterTier(any()) }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.8")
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

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun concurrentEmptyRefreshAndPurchaseUpdate_areSerializedWithoutLosingPaidTier() = runBlocking {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val refreshInsideMutex = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        val silverPersisted = CompletableDeferred<Unit>()
        val writtenTiers = mutableListOf<SupporterTier>()
        var readCount = 0
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } answers {
                val callIndex = ++readCount
                flow {
                    if (callIndex == 1) {
                        refreshInsideMutex.complete(Unit)
                        releaseRefresh.await()
                    }
                    emit(writtenTiers.lastOrNull() ?: SupporterTier.FREE)
                }
            }
            coEvery { setSupporterTier(any()) } answers {
                val tier = firstArg<SupporterTier>()
                synchronized(writtenTiers) { writtenTiers.add(tier) }
                if (tier == SupporterTier.SILVER) silverPersisted.complete(Unit)
            }
        }
        val cache = InMemoryBillingCache()
        var capturedListener: PurchasesUpdatedListener? = null
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
            every { acknowledgePurchase(any(), any()) } answers {
                secondArg<AcknowledgePurchaseResponseListener>()
                    .onAcknowledgePurchaseResponse(billingResult(BillingClient.BillingResponseCode.OK))
            }
        }
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, listener -> capturedListener = listener; mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            isDebugBuild = false
        )

        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(billingResult(BillingClient.BillingResponseCode.OK), emptyList())
        withTimeout(5_000L) { refreshInsideMutex.await() }

        // Purchase completes concurrently while empty onResume refresh holds entitlementMutex
        val silverPurchase = mockPurchase("tok-s-race", "plan:silver-yearly", acknowledged = false)
        capturedListener!!.onPurchasesUpdated(billingResult(BillingClient.BillingResponseCode.OK), listOf(silverPurchase))
        assertFalse("Purchase update must wait for entitlementMutex", silverPersisted.isCompleted)

        releaseRefresh.complete(Unit)
        withTimeout(5_000L) { silverPersisted.await() }

        assertEquals(listOf(SupporterTier.FREE, SupporterTier.SILVER), writtenTiers)
        assertEquals(SupporterTier.SILVER, cache.snapshot.tier)
        assertEquals("silver-yearly", client.activeBasePlanId.value)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.11")
    fun emptyUserInitiatedPurchasesUpdated_clearsPendingLaunchedBasePlanId() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        var capturedListener: PurchasesUpdatedListener? = null
        val productSlot = slot<ProductDetailsResponseListener>()
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productSlot)) } returns Unit
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returns billingResult(BillingClient.BillingResponseCode.OK)
        }
        val cache = InMemoryBillingCache()
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, listener -> capturedListener = listener; mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshOffers()
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(mockProductDetails()) }
        productSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        val gold = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
        assertTrue(client.launchSubscriptionFlow(activity, gold, SupporterTier.FREE, isPioneer = false))

        // Empty user-initiated callback must clear pendingLaunchedBasePlanId
        capturedListener!!.onPurchasesUpdated(billingResult(BillingClient.BillingResponseCode.OK), emptyList())

        // Subsequent untagged purchase must NOT inherit stale gold-yearly pending plan
        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-untagged", profileId = null, acknowledged = true))
        )
        coVerify(exactly = 1) { mockSettings.setSupporterTier(SupporterTier.BRONZE) }
        assertNull(client.activeBasePlanId.value)
    }

    @Test
    @Tst("TST-SET-150.4")
    fun pendingToUntaggedPurchased_preservesPendingLaunchedBasePlanIdAndResolvesGoldNotBronze() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        var capturedListener: PurchasesUpdatedListener? = null
        val productSlot = slot<ProductDetailsResponseListener>()
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productSlot)) } returns Unit
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returns billingResult(BillingClient.BillingResponseCode.OK)
            every { acknowledgePurchase(any(), any()) } answers {
                secondArg<AcknowledgePurchaseResponseListener>()
                    .onAcknowledgePurchaseResponse(billingResult(BillingClient.BillingResponseCode.OK))
            }
        }
        val cache = InMemoryBillingCache()
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, listener -> capturedListener = listener; mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshOffers()
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(mockProductDetails()) }
        productSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        val gold = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
        assertTrue(client.launchSubscriptionFlow(activity, gold, SupporterTier.FREE, isPioneer = false))

        // Step 1: Slow-payment enters PENDING -> pendingLaunchedBasePlanId MUST be preserved
        capturedListener!!.onPurchasesUpdated(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-gold-slow", profileId = null, state = Purchase.PurchaseState.PENDING, acknowledged = false))
        )

        // Step 2: Later settles to PURCHASED without obfuscatedProfileId -> MUST resolve GOLD (NOT BRONZE!)
        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-gold-slow", profileId = null, state = Purchase.PurchaseState.PURCHASED, acknowledged = false))
        )
        coVerify(exactly = 1) { mockSettings.setSupporterTier(SupporterTier.GOLD) }
        assertEquals("gold-yearly", client.activeBasePlanId.value)
        assertEquals(SupporterTier.GOLD, cache.snapshot.tier)
    }

    @Test
    @Tst("TST-SET-150.4")
    fun pendingFollowedByAuthoritativeEmpty_clearsPendingLaunchedBasePlanId() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
            coEvery { setSupporterTier(any()) } returns Unit
        }
        var capturedListener: PurchasesUpdatedListener? = null
        val productSlot = slot<ProductDetailsResponseListener>()
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productSlot)) } returns Unit
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returns billingResult(BillingClient.BillingResponseCode.OK)
        }
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = InMemoryBillingCache(),
            billingClientFactory = { _, listener -> capturedListener = listener; mockBilling },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshOffers()
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(mockProductDetails()) }
        productSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        val gold = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
        assertTrue(client.launchSubscriptionFlow(activity, gold, SupporterTier.FREE, isPioneer = false))

        // Enter PENDING, then authoritative empty query (pending purchase cancelled/expired) clears pending plan
        capturedListener!!.onPurchasesUpdated(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-exp", profileId = null, state = Purchase.PurchaseState.PENDING, acknowledged = false))
        )
        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(billingResult(BillingClient.BillingResponseCode.OK), emptyList())

        // Subsequent unrelated untagged purchase must NOT inherit stale gold-yearly
        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-unrelated", profileId = null, state = Purchase.PurchaseState.PURCHASED, acknowledged = true))
        )
        coVerify(exactly = 1) { mockSettings.setSupporterTier(SupporterTier.BRONZE) }
        assertNull(client.activeBasePlanId.value)
    }

    @Test
    @Tst("TST-SET-150.4")
    fun persistedTierHelpers_propagateCancellationException_andDefaultScopeInstallsExceptionHandler() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()

        // 1. Production singleton scope installs a CoroutineExceptionHandler
        val singleton = SupporterBillingClient.getInstance(appContext) as SupporterBillingClient
        val scopeField = SupporterBillingClient::class.java.getDeclaredField("coroutineScope")
        scopeField.isAccessible = true
        val defaultScope = scopeField.get(singleton) as CoroutineScope
        assertTrue(
            "Default SupporterBillingClient coroutineScope must install a CoroutineExceptionHandler",
            defaultScope.coroutineContext[CoroutineExceptionHandler] != null
        )

        // 2. CancellationException thrown by DataStore read/write propagates (never swallowed by runCatchingCancellable)
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flow { throw CancellationException("read-cancelled") }
            coEvery { setSupporterTier(any()) } throws CancellationException("write-cancelled")
        }
        val purchasesSlot = slot<PurchasesResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
        }
        val recordedUnhandled = mutableListOf<Throwable>()
        val testScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, t -> recordedUnhandled.add(t) }
        )
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = InMemoryBillingCache(),
            billingClientFactory = { _, _ -> mockBilling },
            coroutineScope = testScope
        )
        client.refreshPurchases()
        purchasesSlot.captured.onQueryPurchasesResponse(
            billingResult(BillingClient.BillingResponseCode.OK),
            listOf(mockPurchase("tok-cancel", "plan:silver-yearly", acknowledged = true))
        )
        // Because readPersistedTierSafely rethrew CancellationException, writeActive/setSupporterTier were never reached
        coVerify(exactly = 0) { mockSettings.setSupporterTier(any()) }
        assertTrue("CancellationException is handled by coroutine machinery, not uncaught handler", recordedUnhandled.isEmpty())
    }

    @Test
    @Tst("TST-SET-151.4")
    fun openSourceBuild_isCleanNoOp_zeroBillingClientCreationOrErrors_tstSet151_4() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        var factoryCalls = 0
        var settingsAccessed = false

        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = {
                settingsAccessed = true
                mockk(relaxed = true)
            },
            billingCache = InMemoryBillingCache(),
            billingClientFactory = { _, _ ->
                factoryCalls++
                mockk(relaxed = true)
            },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isOpenSourceBuild = true
        )

        val events = mutableListOf<SupporterBillingEvent>()
        val collectJob = CoroutineScope(Dispatchers.Unconfined).launch {
            client.billingEvents.collect { events.add(it) }
        }

        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        client.refreshOffers()
        client.refreshPurchases()
        val launched = client.launchSubscriptionFlow(activity, silver, SupporterTier.OPEN_SOURCE, isPioneer = false)

        assertFalse("launchSubscriptionFlow must return false on Open Source build", launched)
        assertEquals("BillingClient factory must never be invoked on Open Source build", 0, factoryCalls)
        assertFalse("SettingsDataStore must never be touched by billing client on Open Source build", settingsAccessed)
        assertTrue("Subscription offers must remain empty", client.subscriptionOffers.value.isEmpty())
        assertNull("Active base plan must remain null", client.activeBasePlanId.value)
        assertTrue("Zero billing error events may be emitted", events.isEmpty())
        collectJob.cancel()
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.13")
    fun launchSubscriptionFlow_alwaysSetsPairedPersistedObfuscatedAccountAndProfileIds_tstSet086_13() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val productListenerSlot = slot<ProductDetailsResponseListener>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productListenerSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returns billingResult(BillingClient.BillingResponseCode.OK)
        }
        val createdBuilders = mutableListOf<BillingFlowParams.Builder>()
        val cache = InMemoryBillingCache()
        val client = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = cache,
            billingClientFactory = { _, _ -> mockBilling },
            billingFlowParamsBuilderFactory = {
                spyk(BillingFlowParams.newBuilder()).also(createdBuilders::add)
            },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        client.refreshOffers()
        val pd = mockProductDetails(listOf("silver-yearly", "bronze-monthly", "gold-yearly"))
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(pd) }
        productListenerSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        val silver = SupporterBasePlan.fromBasePlanId("silver-yearly")!!
        val bronzeMonthly = SupporterBasePlan.fromBasePlanId("bronze-monthly")!!
        val gold = SupporterBasePlan.fromBasePlanId("gold-yearly")!!

        // 1. Initial checkout: silver-yearly and bronze-monthly
        assertTrue(client.launchSubscriptionFlow(activity, silver, SupporterTier.FREE, isPioneer = false))
        assertTrue(client.launchSubscriptionFlow(activity, bronzeMonthly, SupporterTier.FREE, isPioneer = false))

        // 2. Same-subscription WITHOUT_PRORATION upgrade switch also pairs obfuscatedAccountId + obfuscatedProfileId
        val upgradeClient = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockSettings },
            billingCache = InMemoryBillingCache(
                CachedBillingSnapshot(
                    purchaseToken = "tok-silver",
                    basePlanId = "silver-yearly",
                    tier = SupporterTier.SILVER,
                    hadPlayPurchase = true,
                    obfuscatedAccountId = cache.snapshot.obfuscatedAccountId
                )
            ),
            billingClientFactory = { _, _ -> mockBilling },
            billingFlowParamsBuilderFactory = {
                spyk(BillingFlowParams.newBuilder()).also(createdBuilders::add)
            },
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        upgradeClient.refreshOffers()
        productListenerSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)
        assertTrue(upgradeClient.launchSubscriptionFlow(activity, gold, SupporterTier.SILVER, isPioneer = false))

        assertEquals(3, createdBuilders.size)
        val expectedProfiles = listOf("plan:silver-yearly", "plan:bronze-monthly", "plan:gold-yearly")
        val observedAccountIds = createdBuilders.mapIndexed { idx, builder ->
            val accountSlot = slot<String>()
            val profileSlot = slot<String>()
            verify(exactly = 1) { builder.setObfuscatedAccountId(capture(accountSlot)) }
            verify(exactly = 1) { builder.setObfuscatedProfileId(capture(profileSlot)) }
            assertEquals(expectedProfiles[idx], profileSlot.captured)
            assertTrue(SupporterPurchaseProcessor.isValidObfuscatedAccountId(accountSlot.captured))
            assertTrue(accountSlot.captured.length <= 64)
            assertEquals(4, UUID.fromString(accountSlot.captured).version())
            accountSlot.captured
        }
        assertEquals(1, observedAccountIds.toSet().size)
        assertEquals(cache.snapshot.obfuscatedAccountId, observedAccountIds.first())
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.13")
    fun sharedPreferencesBillingCache_persistsObfuscatedAccountIdAcrossRestartsAndClearHistory_tstSet086_13() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        appContext.getSharedPreferences(SharedPreferencesSupporterBillingCache.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()

        // 1. Off-Main-Thread write verification + racing launchSubscriptionFlow converges to a single UUID
        val deferredDispatcher = StandardTestDispatcher()
        val deferredScope = CoroutineScope(SupervisorJob() + deferredDispatcher)
        val trackingCache = InMemoryBillingCache()
        val productListenerSlot = slot<ProductDetailsResponseListener>()
        val createdBuilders = mutableListOf<BillingFlowParams.Builder>()
        val mockBilling = mockk<BillingClient>(relaxed = true) {
            every { isReady } returns true
            every { queryProductDetailsAsync(any(), capture(productListenerSlot)) } returns Unit
            every { launchBillingFlow(activity, any()) } returns billingResult(BillingClient.BillingResponseCode.OK)
        }
        val racingClient = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockk(relaxed = true) },
            billingCache = trackingCache,
            billingClientFactory = { _, _ -> mockBilling },
            billingFlowParamsBuilderFactory = {
                spyk(BillingFlowParams.newBuilder()).also(createdBuilders::add)
            },
            coroutineScope = deferredScope
        )
        racingClient.refreshOffers()
        val queryResult = mockk<QueryProductDetailsResult> { every { productDetailsList } returns listOf(mockProductDetails()) }
        productListenerSlot.captured.onProductDetailsResponse(billingResult(BillingClient.BillingResponseCode.OK), queryResult)

        // Launch BEFORE deferred IO dispatcher runs: zero synchronous writes on caller thread
        val silver = SupporterBasePlan.fromBasePlanId("silver-yearly")!!
        assertTrue(racingClient.launchSubscriptionFlow(activity, silver, SupporterTier.FREE, isPioneer = false))
        assertEquals("writeObfuscatedAccountId must run off Main Thread", 0, trackingCache.writeAccountIdCount)
        val launchedAccountSlot = slot<String>()
        verify(exactly = 1) { createdBuilders.single().setObfuscatedAccountId(capture(launchedAccountSlot)) }

        // Drain deferred IO dispatcher: init IO coroutine converges on the exact same UUID and persists it
        deferredDispatcher.scheduler.advanceUntilIdle()
        assertEquals(launchedAccountSlot.captured, trackingCache.snapshot.obfuscatedAccountId)

        // 2. Real SharedPreferencesSupporterBillingCache persists across restarts & clearActivePreservingHistory()
        val prefsCache = SharedPreferencesSupporterBillingCache(appContext)
        val firstClient = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockk(relaxed = true) },
            billingCache = prefsCache,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        val persistedId = prefsCache.read().obfuscatedAccountId
        assertNotNull(persistedId)
        assertTrue(SupporterPurchaseProcessor.isValidObfuscatedAccountId(persistedId))

        prefsCache.writeActive("tok-1", "silver-yearly", SupporterTier.SILVER)
        prefsCache.clearActivePreservingHistory()
        assertEquals(persistedId, prefsCache.read().obfuscatedAccountId)

        // Cold restart reads identical persisted ID without regenerating
        val secondClient = SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockk(relaxed = true) },
            billingCache = prefsCache,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        assertNotNull(firstClient)
        assertNotNull(secondClient)
        assertEquals(persistedId, prefsCache.read().obfuscatedAccountId)

        // Corrupt/PII stored value is discarded and self-heals on next client start
        appContext.getSharedPreferences(SharedPreferencesSupporterBillingCache.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("obfuscated_account_id", "pii@example.com").commit()
        assertNull(prefsCache.read().obfuscatedAccountId)
        SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockk(relaxed = true) },
            billingCache = prefsCache,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        val healedId = prefsCache.read().obfuscatedAccountId
        assertNotNull(healedId)
        assertNotEquals("pii@example.com", healedId)
        assertTrue(SupporterPurchaseProcessor.isValidObfuscatedAccountId(healedId))

        // Open Source flavor performs zero cache reads or UUID writes
        val ossCache = InMemoryBillingCache()
        SupporterBillingClient.createForTesting(
            context = appContext,
            settingsDataStoreProvider = { mockk(relaxed = true) },
            billingCache = ossCache,
            coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isOpenSourceBuild = true
        )
        assertEquals(0, ossCache.readCount)
        assertEquals(0, ossCache.writeAccountIdCount)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.13")
    fun reinstallRestore_decodesProfileIdIndependentlyOfNewInstallObfuscatedAccountId_tstSet086_13() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val priorInstallAccountId = "11111111-1111-4111-8111-111111111111"
        val cases = listOf(
            "silver-yearly" to SupporterTier.SILVER,
            "gold-yearly" to SupporterTier.GOLD,
            "diamond-yearly" to SupporterTier.DIAMOND,
            "bronze-monthly" to SupporterTier.BRONZE
        )

        cases.forEach { (basePlanId, expectedTier) ->
            val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
                every { supporterTier } returns flowOf(SupporterTier.FREE)
                coEvery { setSupporterTier(any()) } returns Unit
            }
            val freshInstallCache = InMemoryBillingCache()
            val purchasesSlot = slot<PurchasesResponseListener>()
            val mockBilling = mockk<BillingClient>(relaxed = true) {
                every { isReady } returns true
                every { queryPurchasesAsync(any<QueryPurchasesParams>(), capture(purchasesSlot)) } returns Unit
            }
            val freshClient = SupporterBillingClient.createForTesting(
                context = appContext,
                settingsDataStoreProvider = { mockSettings },
                billingCache = freshInstallCache,
                billingClientFactory = { _, _ -> mockBilling },
                coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            )
            val newInstallAccountId = freshInstallCache.snapshot.obfuscatedAccountId
            assertNotNull(newInstallAccountId)
            assertNotEquals(priorInstallAccountId, newInstallAccountId)

            freshClient.refreshPurchases()
            purchasesSlot.captured.onQueryPurchasesResponse(
                billingResult(BillingClient.BillingResponseCode.OK),
                listOf(
                    mockPurchase(
                        token = "tok-restored-$basePlanId",
                        profileId = "plan:$basePlanId",
                        acknowledged = true,
                        accountId = priorInstallAccountId
                    )
                )
            )

            coVerify(exactly = 1) { mockSettings.setSupporterTier(expectedTier) }
            assertEquals(basePlanId, freshClient.activeBasePlanId.value)
            assertEquals(expectedTier, freshInstallCache.snapshot.tier)
            assertEquals(newInstallAccountId, freshInstallCache.snapshot.obfuscatedAccountId)
        }
    }

    @Tst("TST-BLD-004.3", "TST-SET-086.11")
    @Test
    fun testSupporterPurchaseProcessor_constantsMatchPlayBillingSdk_tstBld004_3() {
        assertEquals(Purchase.PurchaseState.PURCHASED, SupporterPurchaseProcessor.PURCHASE_STATE_PURCHASED)
        assertEquals(Purchase.PurchaseState.PENDING, SupporterPurchaseProcessor.PURCHASE_STATE_PENDING)
        assertEquals(
            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
                .ReplacementMode.WITHOUT_PRORATION,
            SupporterPurchaseProcessor.REPLACEMENT_MODE_WITHOUT_PRORATION
        )
        val goldYearly = SupporterBasePlan.fromBasePlanId("gold-yearly")!!
        val bronzeMonthly = SupporterBasePlan.fromBasePlanId("bronze-monthly")!!
        assertNotEquals(
            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
                .ReplacementMode.WITH_TIME_PRORATION,
            SupporterPurchaseProcessor.selectReplacementMode("silver-yearly", goldYearly)
        )
        assertNotEquals(
            BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
                .ReplacementMode.WITH_TIME_PRORATION,
            SupporterPurchaseProcessor.selectReplacementMode("gold-yearly", bronzeMonthly)
        )
    }
}
