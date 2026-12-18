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
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Unwraps nested [ContextWrapper] instances to locate the hosting [Activity] without retaining it. */
fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull()

/**
 * Abstraction over Play Billing offer querying, purchase launching, acknowledgment, proration,
 * and startup restoration for [SupporterBasePlan.PRODUCT_ID] (`"att_suppoerter_sub"`) (REQ-SET-086).
 */
interface SupporterBillingOfferProvider {
    val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>>
    val activeBasePlanId: StateFlow<String?>
    val billingEvents: SharedFlow<SupporterBillingEvent>

    fun refreshOffers()
    fun refreshPurchases()

    fun launchSubscriptionFlow(
        activity: Activity,
        plan: SupporterBasePlan,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean
}

/**
 * Google Play Billing Library 9.1.0 adapter for querying [ProductDetails.subscriptionOfferDetails],
 * launching prorated [BillingClient.launchBillingFlow] with paired non-PII `obfuscatedAccountId`
 * and `obfuscatedProfileId`, acknowledging verified purchases within 3 days, and restoring active
 * subscriptions across restarts and device migrations (REQ-SET-086.6, REQ-SET-086.9, REQ-SET-086.10,
 * ATT-6291, ATT-10684).
 */
class SupporterBillingClient private constructor(
    context: Context,
    private val settingsDataStoreProvider: () -> SettingsDataStore,
    private val billingCache: SupporterBillingCache,
    private val billingClientFactory: ((Context, PurchasesUpdatedListener) -> BillingClient?)? = null,
    private val billingFlowParamsBuilderFactory: () -> BillingFlowParams.Builder = { BillingFlowParams.newBuilder() },
    private val coroutineScope: CoroutineScope = defaultCoroutineScope(),
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
    private val isOpenSourceBuild: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD
) : SupporterBillingOfferProvider {

    private data class ProductOfferSnapshot(
        val productDetails: ProductDetails?,
        val offers: List<SubscriptionOfferCandidate>
    )

    private val appContext: Context = context.applicationContext ?: context
    private val connectionLock = Any()
    private val ackLock = Any()
    private val accountIdLock = Any()
    private val entitlementMutex = Mutex()

    private val _subscriptionOffers = MutableStateFlow<List<SubscriptionOfferCandidate>>(emptyList())
    override val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>> = _subscriptionOffers.asStateFlow()

    private val _activeBasePlanId = MutableStateFlow<String?>(null)
    override val activeBasePlanId: StateFlow<String?> = _activeBasePlanId.asStateFlow()

    private val _billingEvents = MutableSharedFlow<SupporterBillingEvent>(
        replay = 0,
        extraBufferCapacity = EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val billingEvents: SharedFlow<SupporterBillingEvent> = _billingEvents.asSharedFlow()

    @Volatile private var productOfferSnapshot = ProductOfferSnapshot(null, emptyList())
    @Volatile private var billingClient: BillingClient? = null
    @Volatile private var activePurchaseToken: String? = null
    @Volatile private var pendingLaunchedBasePlanId: String? = null
    @Volatile private var cachedObfuscatedAccountId: String? = null
    @Volatile private var hadPendingPurchaseObserved: Boolean = false

    private var isConnecting: Boolean = false
    private var pendingOfferRefresh: Boolean = false
    private var pendingPurchaseRefresh: Boolean = false
    private var pendingPurchaseNotifyIfActive: Boolean = false
    private val inFlightAckTokens = mutableSetOf<String>()
    private val acknowledgedTokens = mutableSetOf<String>()

    init {
        if (!isOpenSourceBuild) {
            runCatching {
                val cached = billingCache.read()
                activePurchaseToken = cached.purchaseToken
                _activeBasePlanId.value = cached.basePlanId
                cachedObfuscatedAccountId = cached.obfuscatedAccountId
                    ?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)
            }
            if (cachedObfuscatedAccountId == null) {
                coroutineScope.launch { ensurePersistedObfuscatedAccountId() }
            }
        }
    }

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> processPurchaseRecords(
                records = purchases.orEmpty().map(::mapPurchaseToRecord),
                isAuthoritativeQuery = false,
                isUserInitiated = true
            )
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                pendingLaunchedBasePlanId = null
                refreshPurchasesInternal(notifyIfActive = true)
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                pendingLaunchedBasePlanId = null
                Log.d(TAG, "Play Billing flow canceled by user")
            }
            else -> {
                pendingLaunchedBasePlanId = null
                Log.w(TAG, "Play Billing flow code=${billingResult.responseCode}: ${billingResult.debugMessage}")
                _billingEvents.tryEmit(SupporterBillingEvent.PurchaseError)
            }
        }
    }

    override fun refreshOffers() {
        if (isOpenSourceBuild) return
        scheduleConnectionAction(requestOffers = true, requestPurchases = false, notifyIfActive = false)
    }

    override fun refreshPurchases() {
        if (isOpenSourceBuild) return
        refreshPurchasesInternal(notifyIfActive = false)
    }

    private fun refreshPurchasesInternal(notifyIfActive: Boolean) =
        scheduleConnectionAction(requestOffers = false, requestPurchases = true, notifyIfActive = notifyIfActive)

    private fun drainPendingFlagsLocked(): Triple<Boolean, Boolean, Boolean> {
        val drained = Triple(pendingOfferRefresh, pendingPurchaseRefresh, pendingPurchaseNotifyIfActive)
        pendingOfferRefresh = false
        pendingPurchaseRefresh = false
        pendingPurchaseNotifyIfActive = false
        return drained
    }

    private fun scheduleConnectionAction(requestOffers: Boolean, requestPurchases: Boolean, notifyIfActive: Boolean) {
        val client = getOrCreateBillingClient() ?: return
        try {
            var shouldStart = false
            var immediate = Triple(false, false, false)
            synchronized(connectionLock) {
                if (requestOffers) pendingOfferRefresh = true
                if (requestPurchases) pendingPurchaseRefresh = true
                if (notifyIfActive) pendingPurchaseNotifyIfActive = true
                if (client.isReady) {
                    immediate = drainPendingFlagsLocked()
                } else if (!isConnecting) {
                    isConnecting = true
                    shouldStart = true
                }
            }
            if (immediate.first) querySupporterProductDetails(client)
            if (immediate.second) queryActiveSubscriptions(client, notifyIfActive = immediate.third)
            if (shouldStart) {
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        val drained = synchronized(connectionLock) {
                            isConnecting = false
                            drainPendingFlagsLocked()
                        }
                        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            if (drained.first) querySupporterProductDetails(client)
                            if (drained.second) queryActiveSubscriptions(client, notifyIfActive = drained.third)
                        } else {
                            clearOffersFailClosed("setup code=${billingResult.responseCode}")
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        synchronized(connectionLock) { isConnecting = false }
                        Log.d(TAG, "Play Billing service disconnected; auto-reconnection enabled")
                    }
                })
            }
        } catch (t: Throwable) {
            synchronized(connectionLock) {
                isConnecting = false
                drainPendingFlagsLocked()
            }
            clearOffersFailClosed("refresh exception: ${t.javaClass.simpleName}")
        }
    }

    override fun launchSubscriptionFlow(
        activity: Activity,
        plan: SupporterBasePlan,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean {
        if (isOpenSourceBuild) return false
        val snapshot = productOfferSnapshot
        val productDetails = snapshot.productDetails ?: return false
        val resolved = SupporterOfferSelector.selectPreferredOffer(plan, snapshot.offers, effectiveTier, isPioneer)
        val offerToken = resolved.offerToken?.takeIf { it.isNotBlank() } ?: return false
        val client = getOrCreateBillingClient() ?: return false
        return try {
            if (!client.isReady) return false
            val currentToken = activePurchaseToken
            val currentBasePlanId = _activeBasePlanId.value
            if (SupporterPurchaseProcessor.isSameActiveBasePlan(currentToken, currentBasePlanId, plan)) {
                refreshPurchasesInternal(notifyIfActive = false)
                return true
            }
            val flowParams = buildBillingFlowParams(productDetails, offerToken, plan, currentToken, currentBasePlanId)
            pendingLaunchedBasePlanId = plan.basePlanId
            handleLaunchBillingResult(client.launchBillingFlow(activity, flowParams))
        } catch (t: Throwable) {
            pendingLaunchedBasePlanId = null
            Log.w(TAG, "launchBillingFlow unavailable: ${t.javaClass.simpleName}")
            false
        }
    }

    private fun buildBillingFlowParams(
        productDetails: ProductDetails,
        offerToken: String,
        plan: SupporterBasePlan,
        currentToken: String?,
        currentBasePlanId: String?
    ): BillingFlowParams {
        val isReplacement = SupporterPurchaseProcessor.shouldAttachSubscriptionUpdate(
            currentToken, currentBasePlanId, plan
        )
        val productDetailsParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
            .setOfferToken(offerToken)
        if (isReplacement) {
            val mode = SupporterPurchaseProcessor.selectReplacementMode(currentBasePlanId, plan)
            productDetailsParamsBuilder.setSubscriptionProductReplacementParams(
                BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.newBuilder()
                    .setOldProductId(SupporterBasePlan.PRODUCT_ID)
                    .setReplacementMode(mode)
                    .build()
            )
        }
        val identifiers = SupporterPurchaseProcessor.buildBillingIdentifiers(
            obfuscatedAccountId = getOrCreateObfuscatedAccountId(),
            basePlanId = plan.basePlanId
        )
        val paramsBuilder = billingFlowParamsBuilderFactory()
            .setProductDetailsParamsList(listOf(productDetailsParamsBuilder.build()))
            .setObfuscatedAccountId(identifiers.obfuscatedAccountId)
            .setObfuscatedProfileId(identifiers.obfuscatedProfileId)
        if (isReplacement) {
            paramsBuilder.setSubscriptionUpdateParams(
                BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                    .setOldPurchaseToken(currentToken!!)
                    .build()
            )
        }
        return paramsBuilder.build()
    }

    /** Generates or loads a persisted per-install UUID off the Main Thread (REQ-SET-086.10). */
    private fun ensurePersistedObfuscatedAccountId() {
        val fromDisk = runCatchingCancellable { billingCache.read().obfuscatedAccountId }
            .getOrNull()
            ?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)
        val resolved = synchronized(accountIdLock) {
            cachedObfuscatedAccountId?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)
                ?: (fromDisk ?: SupporterPurchaseProcessor.generateObfuscatedAccountId()).also {
                    cachedObfuscatedAccountId = it
                }
        }
        if (fromDisk != resolved) {
            runCatchingCancellable { billingCache.writeObfuscatedAccountId(resolved) }
        }
    }

    /** Returns the cached per-install UUID without Main-Thread disk I/O, persisting asynchronously on race. */
    private fun getOrCreateObfuscatedAccountId(): String {
        cachedObfuscatedAccountId?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)?.let { return it }
        var generatedForPersist: String? = null
        val resolved = synchronized(accountIdLock) {
            cachedObfuscatedAccountId?.takeIf(SupporterPurchaseProcessor::isValidObfuscatedAccountId)
                ?: SupporterPurchaseProcessor.generateObfuscatedAccountId().also {
                    cachedObfuscatedAccountId = it
                    generatedForPersist = it
                }
        }
        generatedForPersist?.let { id ->
            coroutineScope.launch {
                runCatchingCancellable { billingCache.writeObfuscatedAccountId(id) }
            }
        }
        return resolved
    }

    private fun handleLaunchBillingResult(result: BillingResult): Boolean {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                pendingLaunchedBasePlanId = null
                refreshPurchasesInternal(notifyIfActive = true)
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                pendingLaunchedBasePlanId = null
            }
            else -> {
                pendingLaunchedBasePlanId = null
                Log.w(TAG, "launchBillingFlow code=${result.responseCode}: ${result.debugMessage}")
                _billingEvents.tryEmit(SupporterBillingEvent.PurchaseError)
            }
        }
        return true
    }

    private fun getOrCreateBillingClient(): BillingClient? {
        billingClient?.let { return it }
        return synchronized(this) {
            billingClient ?: try {
                val created = billingClientFactory?.invoke(appContext, purchasesUpdatedListener)
                    ?: BillingClient.newBuilder(appContext)
                        .setListener(purchasesUpdatedListener)
                        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                        .enableAutoServiceReconnection()
                        .build()
                created.also { billingClient = it }
            } catch (t: Throwable) {
                Log.w(TAG, "BillingClient creation unavailable: ${t.javaClass.simpleName}")
                null
            }
        }
    }

    private fun querySupporterProductDetails(client: BillingClient) {
        try {
            val product = QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SupporterBasePlan.PRODUCT_ID)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
            val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
            client.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    clearOffersFailClosed("query code=${billingResult.responseCode}")
                    return@queryProductDetailsAsync
                }
                val productDetails = queryProductDetailsResult.productDetailsList
                    .firstOrNull { it.productId == SupporterBasePlan.PRODUCT_ID }
                if (productDetails == null) {
                    clearOffersFailClosed("no ProductDetails for ${SupporterBasePlan.PRODUCT_ID}")
                    return@queryProductDetailsAsync
                }
                val mappedOffers = mapProductDetailsToOfferCandidates(productDetails)
                productOfferSnapshot = ProductOfferSnapshot(productDetails, mappedOffers)
                _subscriptionOffers.value = mappedOffers
            }
        } catch (t: Throwable) {
            clearOffersFailClosed("query exception: ${t.javaClass.simpleName}")
        }
    }

    private fun queryActiveSubscriptions(client: BillingClient, notifyIfActive: Boolean) {
        try {
            val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
            client.queryPurchasesAsync(params) { billingResult, purchases ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.d(TAG, "queryPurchasesAsync non-OK (${billingResult.responseCode}); preserving cached tier")
                    return@queryPurchasesAsync
                }
                processPurchaseRecords(
                    records = purchases.map(::mapPurchaseToRecord),
                    isAuthoritativeQuery = true,
                    isUserInitiated = notifyIfActive
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "queryPurchasesAsync exception: ${t.javaClass.simpleName}")
        }
    }

    private fun processPurchaseRecords(
        records: List<SupporterPurchaseRecord>,
        isAuthoritativeQuery: Boolean,
        isUserInitiated: Boolean
    ) {
        coroutineScope.launch {
            entitlementMutex.withLock {
                val cached = runCatchingCancellable { billingCache.read() }.getOrDefault(CachedBillingSnapshot())
                val persistedTier = readPersistedTierSafely(cached.tier ?: SupporterTier.FREE)
                val entitlement = SupporterPurchaseProcessor.resolveEntitlement(
                    purchases = records,
                    pendingLaunchedBasePlanId = pendingLaunchedBasePlanId,
                    previouslyPersistedTier = persistedTier,
                    lastKnownPurchaseToken = activePurchaseToken ?: cached.purchaseToken,
                    lastKnownBasePlanId = _activeBasePlanId.value ?: cached.basePlanId
                )
                applyResolvedEntitlement(entitlement, cached, isAuthoritativeQuery, isUserInitiated)
            }
        }
    }

    private suspend fun applyResolvedEntitlement(
        entitlement: ResolvedPurchaseEntitlement,
        cached: CachedBillingSnapshot,
        isAuthoritativeQuery: Boolean,
        isUserInitiated: Boolean
    ) {
        val wasPending = hadPendingPurchaseObserved
        hadPendingPurchaseObserved = entitlement.hasPendingPurchase
        when {
            entitlement.tier.isPro -> applyActiveEntitlement(entitlement, isUserInitiated, wasPending)
            entitlement.hasPendingPurchase -> {
                // Keep pendingLaunchedBasePlanId on PENDING for untagged settlement (REQ-SET-150.4).
                if (isUserInitiated || !wasPending) _billingEvents.tryEmit(SupporterBillingEvent.PurchasePending)
            }
            isAuthoritativeQuery -> applyEmptyAuthoritativeResult(cached, isUserInitiated)
            isUserInitiated -> pendingLaunchedBasePlanId = null
        }
    }

    private suspend fun applyActiveEntitlement(
        entitlement: ResolvedPurchaseEntitlement,
        isUserInitiated: Boolean,
        wasPending: Boolean
    ) {
        pendingLaunchedBasePlanId = null
        activePurchaseToken = entitlement.activePurchaseToken
        _activeBasePlanId.value = entitlement.activeBasePlanId
        entitlement.activePurchaseToken?.let { token ->
            billingCache.writeActive(token, entitlement.activeBasePlanId, entitlement.tier)
        }
        writePersistedTierSafely(entitlement.tier)
        entitlement.purchaseTokensToAcknowledge.forEach(::acknowledgeTokenIfNeeded)
        if (isUserInitiated || (wasPending && !entitlement.hasPendingPurchase)) {
            _billingEvents.tryEmit(SupporterBillingEvent.PurchaseActivated(entitlement.tier))
        }
    }

    private suspend fun applyEmptyAuthoritativeResult(cached: CachedBillingSnapshot, isUserInitiated: Boolean) {
        pendingLaunchedBasePlanId = null
        activePurchaseToken = null
        _activeBasePlanId.value = null
        val shouldClearPersisted = !isDebugBuild || cached.hadPlayPurchase
        billingCache.clearActivePreservingHistory()
        if (shouldClearPersisted) writePersistedTierSafely(SupporterTier.FREE)
        if (isUserInitiated) _billingEvents.tryEmit(SupporterBillingEvent.PurchaseError)
    }

    private fun acknowledgeTokenIfNeeded(purchaseToken: String) {
        val client = getOrCreateBillingClient()
        if (client == null || !client.isReady || !tryMarkAckInFlight(purchaseToken)) return
        try {
            val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()
            client.acknowledgePurchase(params) { billingResult ->
                synchronized(ackLock) {
                    inFlightAckTokens.remove(purchaseToken)
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        acknowledgedTokens.add(purchaseToken)
                    } else {
                        Log.w(TAG, "acknowledgePurchase failed (${billingResult.responseCode}); will retry on resume")
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(ackLock) { inFlightAckTokens.remove(purchaseToken) }
            Log.w(TAG, "acknowledgePurchase exception: ${t.javaClass.simpleName}")
        }
    }

    private fun tryMarkAckInFlight(purchaseToken: String): Boolean = synchronized(ackLock) {
        if (purchaseToken in acknowledgedTokens || purchaseToken in inFlightAckTokens) false
        else inFlightAckTokens.add(purchaseToken)
    }

    private suspend fun readPersistedTierSafely(fallback: SupporterTier): SupporterTier =
        runCatchingCancellable { settingsDataStoreProvider().supporterTier.first() }.getOrDefault(fallback)

    private suspend fun writePersistedTierSafely(tier: SupporterTier) {
        runCatchingCancellable { settingsDataStoreProvider().setSupporterTier(tier) }
    }

    private fun clearOffersFailClosed(reason: String) {
        Log.d(TAG, "Supporter Billing fail-closed ($reason)")
        productOfferSnapshot = ProductOfferSnapshot(null, emptyList())
        _subscriptionOffers.value = emptyList()
    }

    companion object {
        private const val TAG = "SupporterBillingClient"
        private const val EVENT_BUFFER_CAPACITY = 8

        private fun defaultCoroutineScope(): CoroutineScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
                runCatching { Log.e(TAG, "Unhandled SupporterBillingClient coroutine error", throwable) }
            }
        )

        @Volatile private var instance: SupporterBillingOfferProvider? = null

        @JvmStatic
        @Synchronized
        fun getInstance(context: Context): SupporterBillingOfferProvider {
            val appContext = context.applicationContext ?: context
            return instance ?: SupporterBillingClient(
                context = appContext,
                settingsDataStoreProvider = { SettingsDataStore.getInstance(appContext) },
                billingCache = SharedPreferencesSupporterBillingCache(appContext)
            ).also { instance = it }
        }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            settingsDataStoreProvider: () -> SettingsDataStore = {
                SettingsDataStore.getInstance(context.applicationContext ?: context)
            },
            billingCache: SupporterBillingCache = SharedPreferencesSupporterBillingCache(context),
            billingClientFactory: ((Context, PurchasesUpdatedListener) -> BillingClient?)? = null,
            billingFlowParamsBuilderFactory: () -> BillingFlowParams.Builder = { BillingFlowParams.newBuilder() },
            coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            isDebugBuild: Boolean = false,
            isOpenSourceBuild: Boolean = false
        ): SupporterBillingClient = SupporterBillingClient(
            context,
            settingsDataStoreProvider,
            billingCache,
            billingClientFactory,
            billingFlowParamsBuilderFactory,
            coroutineScope,
            isDebugBuild,
            isOpenSourceBuild
        )

        @VisibleForTesting
        @Synchronized
        fun setInstanceForTesting(provider: SupporterBillingOfferProvider?) {
            instance = provider
        }

        @VisibleForTesting
        internal fun mapPurchaseToRecord(purchase: Purchase): SupporterPurchaseRecord = SupporterPurchaseRecord(
            products = purchase.products, purchaseToken = purchase.purchaseToken,
            purchaseState = purchase.purchaseState, isAcknowledged = purchase.isAcknowledged,
            isAutoRenewing = purchase.isAutoRenewing, isSuspended = purchase.isSuspended,
            obfuscatedProfileId = purchase.accountIdentifiers?.obfuscatedProfileId,
            purchaseTime = purchase.purchaseTime, hasPendingPurchaseUpdate = purchase.pendingPurchaseUpdate != null
        )

        @VisibleForTesting
        internal fun mapProductDetailsToOfferCandidates(
            productDetails: ProductDetails
        ): List<SubscriptionOfferCandidate> =
            productDetails.subscriptionOfferDetails.orEmpty().map { d ->
                val phases = d.pricingPhases.pricingPhaseList.map { p ->
                    SubscriptionPricingPhase(
                        p.priceAmountMicros, p.formattedPrice, p.billingPeriod, p.billingCycleCount
                    )
                }
                SubscriptionOfferCandidate(d.basePlanId, d.offerId, d.offerToken, phases)
            }
    }
}
