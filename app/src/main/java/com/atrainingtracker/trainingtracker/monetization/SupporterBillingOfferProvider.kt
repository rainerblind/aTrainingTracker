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
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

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
