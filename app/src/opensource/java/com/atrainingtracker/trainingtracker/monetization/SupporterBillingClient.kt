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
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Open-source zero-connection no-op [SupporterBillingOfferProvider] omitting Google Play Billing
 * (`REQ-SET-151.4`, `REQ-BLD-004.2`, `REQ-BLD-004.3`).
 */
class SupporterBillingClient private constructor() : SupporterBillingOfferProvider {

    private val _subscriptionOffers = MutableStateFlow<List<SubscriptionOfferCandidate>>(emptyList())
    override val subscriptionOffers: StateFlow<List<SubscriptionOfferCandidate>> = _subscriptionOffers.asStateFlow()

    private val _activeBasePlanId = MutableStateFlow<String?>(null)
    override val activeBasePlanId: StateFlow<String?> = _activeBasePlanId.asStateFlow()

    private val _billingEvents = MutableSharedFlow<SupporterBillingEvent>(replay = 0)
    override val billingEvents: SharedFlow<SupporterBillingEvent> = _billingEvents.asSharedFlow()

    override fun refreshOffers() = Unit

    override fun refreshPurchases() = Unit

    @Suppress("UnusedParameter")
    override fun launchSubscriptionFlow(
        activity: Activity,
        plan: SupporterBasePlan,
        effectiveTier: SupporterTier,
        isPioneer: Boolean
    ): Boolean = false

    companion object {
        @Volatile private var instance: SupporterBillingOfferProvider? = null

        @JvmStatic
        @Synchronized
        @Suppress("UnusedParameter")
        fun getInstance(context: Context): SupporterBillingOfferProvider =
            instance ?: SupporterBillingClient().also { instance = it }

        @VisibleForTesting
        @Synchronized
        fun setInstanceForTesting(provider: SupporterBillingOfferProvider?) {
            instance = provider
        }
    }
}
