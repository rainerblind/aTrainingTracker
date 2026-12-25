/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.settings.supporter

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingOfferProvider
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral tests for [handlePlanSelection] lifecycle-bound coroutine scope & null-scope
 * safety (`REQ-SET-157.4`, `TST-SET-157.4`, `ATT-10254`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupporterPlanSelectionTest {

    @Test
    @Tst("TST-SET-157.4")
    fun handlePlanSelection_debugUsesCallerScopeAndRespectsCancellation_tstSet157_4() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val silver = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val started = CompletableDeferred<Unit>()
        var cancelled = false
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            coEvery { setSupporterTier(any()) } coAnswers {
                started.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    cancelled = true
                }
            }
        }
        val unavailableProvider = mockk<SupporterBillingOfferProvider>(relaxed = true) {
            every { launchSubscriptionFlow(any(), any(), any(), any()) } returns false
        }
        val callerScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

        handlePlanSelection(
            context = context,
            plan = silver,
            settingsDataStore = mockSettings,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false,
            billingOfferProvider = unavailableProvider,
            isDebugBuild = true,
            coroutineScope = callerScope
        )

        testScheduler.runCurrent()
        assertTrue("Expected callerScope to start setSupporterTier", started.isCompleted)

        // Cancelling the caller scope cancels the in-flight tier update cleanly
        callerScope.cancel()
        advanceUntilIdle()
        assertTrue("Expected in-flight debug tier coroutine to cancel with callerScope", cancelled)
    }

    @Test
    @Tst("TST-SET-157.4")
    fun handlePlanSelection_debugWithNullScopeAndNonLifecycleContext_noOpsCleanly_tstSet157_4() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val gold = SupporterBasePlan.PLANS.first { it.basePlanId == "gold-yearly" }
        val mockSettings = mockk<SettingsDataStore>(relaxed = true)
        val unavailableProvider = mockk<SupporterBillingOfferProvider>(relaxed = true) {
            every { launchSubscriptionFlow(any(), any(), any(), any()) } returns false
        }

        handlePlanSelection(
            context = appContext,
            plan = gold,
            settingsDataStore = mockSettings,
            effectiveTier = SupporterTier.FREE,
            isPioneer = false,
            billingOfferProvider = unavailableProvider,
            isDebugBuild = true,
            coroutineScope = null
        )

        coVerify(exactly = 0) { mockSettings.setSupporterTier(any()) }
    }
}
