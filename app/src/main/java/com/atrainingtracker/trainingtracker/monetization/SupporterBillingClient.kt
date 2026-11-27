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
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Unwraps nested [ContextWrapper] instances (e.g., Compose [android.view.ContextThemeWrapper])
 * to locate the hosting [Activity] without retaining any Activity reference across lifecycles.
 */
fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull()

/**
 * Abstraction over Google Play Billing subscription offer querying and purchase sheet launching
 * for [SupporterBasePlan.PRODUCT_ID] (REQ-SET-086.6, ATT-9637).
 */
interface SupporterBillingOfferProvider {
    val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>>

    fun refreshOffers()

    fun launchSubscriptionFlow(
        activity: Activity,
        plan: SupporterBasePlan,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean
}

/**
 * Thin Google Play Billing Library 9.1.0 adapter for querying [ProductDetails.subscriptionOfferDetails]
 * and launching [BillingClient.launchBillingFlow] with the selected trial or base-plan `offerToken`
 * (REQ-SET-086.6, REQ-SET-128, ATT-9637).
 *
 * Retains strictly [Context.getApplicationContext] (never an [Activity]) and fails closed
 * (`emptyList()` / `false`) on Play-Store-absent environments (AOSP emulators, Robolectric,
 * offline, or pre-Play-Console setup). Full purchase acknowledgment and entitlement persistence
 * remain scoped to ATT-6291.
 */
class SupporterBillingClient private constructor(context: Context) : SupporterBillingOfferProvider {

    private data class ProductOfferSnapshot(
        val productDetails: ProductDetails?,
        val offers: List<SubscriptionOfferCandidate>
    )

    private val appContext: Context = context.applicationContext ?: context
    private val _subscriptionOffers = MutableStateFlow<List<SubscriptionOfferCandidate>>(emptyList())
    override val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>> = _subscriptionOffers.asStateFlow()

    @Volatile
    private var productOfferSnapshot = ProductOfferSnapshot(null, emptyList())

    @Volatile
    private var billingClient: BillingClient? = null

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, _ ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                Log.d(TAG, "Play Billing flow completed OK (acknowledgment & entitlement sync tracked in ATT-6291)")
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                Log.d(TAG, "Play Billing flow canceled by user")
            }
            else -> {
                Log.w(TAG, "Play Billing flow returned code=${billingResult.responseCode}: ${billingResult.debugMessage}")
            }
        }
    }

    override fun refreshOffers() {
        val client = getOrCreateBillingClient() ?: return
        try {
            if (client.isReady) {
                querySupporterProductDetails(client)
                return
            }
            client.startConnection(
                object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            querySupporterProductDetails(client)
                        } else {
                            clearOffersFailClosed("setup code=${billingResult.responseCode}")
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        Log.d(TAG, "Play Billing service disconnected; auto-reconnection enabled")
                    }
                }
            )
        } catch (t: Throwable) {
            clearOffersFailClosed("refresh exception: ${t.javaClass.simpleName}")
        }
    }

    override fun launchSubscriptionFlow(
        activity: Activity,
        plan: SupporterBasePlan,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean {
        val snapshot = productOfferSnapshot
        val productDetails = snapshot.productDetails ?: return false
        val resolved = SupporterOfferSelector.selectPreferredOffer(
            plan = plan,
            offers = snapshot.offers,
            effectiveTier = effectiveTier,
            isPioneer = isPioneer
        )
        val offerToken = resolved.offerToken?.takeIf { it.isNotBlank() } ?: return false
        val client = getOrCreateBillingClient() ?: return false
        return try {
            if (!client.isReady) return false
            val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(productDetails)
                .setOfferToken(offerToken)
                .build()
            val billingFlowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productDetailsParams))
                .build()
            val result = client.launchBillingFlow(activity, billingFlowParams)
            result.responseCode == BillingClient.BillingResponseCode.OK
        } catch (t: Throwable) {
            Log.w(TAG, "launchBillingFlow unavailable: ${t.javaClass.simpleName}")
            false
        }
    }

    private fun getOrCreateBillingClient(): BillingClient? {
        billingClient?.let { return it }
        return synchronized(this) {
            billingClient ?: try {
                BillingClient.newBuilder(appContext)
                    .setListener(purchasesUpdatedListener)
                    .enablePendingPurchases(
                        PendingPurchasesParams.newBuilder()
                            .enableOneTimeProducts()
                            .build()
                    )
                    .enableAutoServiceReconnection()
                    .build()
                    .also { billingClient = it }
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
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(listOf(product))
                .build()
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

    private fun clearOffersFailClosed(reason: String) {
        Log.d(TAG, "Supporter Billing fail-closed ($reason)")
        productOfferSnapshot = ProductOfferSnapshot(null, emptyList())
        _subscriptionOffers.value = emptyList()
    }

    companion object {
        private const val TAG = "SupporterBillingClient"

        @Volatile
        private var instance: SupporterBillingOfferProvider? = null

        @JvmStatic
        @Synchronized
        fun getInstance(context: Context): SupporterBillingOfferProvider {
            val appContext = context.applicationContext ?: context
            return instance ?: SupporterBillingClient(appContext).also { instance = it }
        }

        @VisibleForTesting
        @Synchronized
        fun setInstanceForTesting(provider: SupporterBillingOfferProvider?) {
            instance = provider
        }

        @VisibleForTesting
        internal fun mapProductDetailsToOfferCandidates(
            productDetails: ProductDetails
        ): List<SubscriptionOfferCandidate> {
            val offerDetailsList = productDetails.subscriptionOfferDetails.orEmpty()
            return offerDetailsList.map { offerDetails ->
                val phases = offerDetails.pricingPhases.pricingPhaseList.map { phase ->
                    SubscriptionPricingPhase(
                        priceAmountMicros = phase.priceAmountMicros,
                        formattedPrice = phase.formattedPrice,
                        billingPeriod = phase.billingPeriod,
                        billingCycleCount = phase.billingCycleCount
                    )
                }
                SubscriptionOfferCandidate(
                    basePlanId = offerDetails.basePlanId,
                    offerId = offerDetails.offerId,
                    offerToken = offerDetails.offerToken,
                    pricingPhases = phases
                )
            }
        }
    }
}
