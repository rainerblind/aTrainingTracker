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
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/**
 * Unit tests verifying ProFeatureManager tier resolution hierarchy, Pioneer grandfathering,
 * Free tier device quota checks, debug override invariants, and atomic hydration/dispatcher
 * safety (REQ-SET-085, REQ-SET-086, REQ-SET-087, REQ-SET-150, TST-SET-150).
 */
// Linked test specs: TST-SET-150
@OptIn(ExperimentalCoroutinesApi::class)
class ProFeatureManagerTest {

    @Test
    fun testFreeTierDefaultResolution() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false,
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.FREE, tier)
        assertFalse(tier.isPro)
    }

    @Test
    fun testPioneerGrandfatheringGivesPioneerTier() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = true,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false,
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.PIONEER, tier)
        assertTrue(tier.isPro)
    }

    @Test
    fun testPioneerWithHigherSubscriptionUpgradesToHigherTier() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = true,
            subscriptionTier = SupporterTier.GOLD,
            isDebug = false,
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.GOLD, tier)
        assertTrue(tier.isPro)
    }

    @Test
    fun testDebugOverrideTakesPrecedenceInDebugMode() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.FORCE_DIAMOND,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = true,
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.DIAMOND, tier)
        assertTrue(tier.isPro)

        val forcedFree = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.FORCE_FREE,
            isPioneer = true,
            subscriptionTier = SupporterTier.GOLD,
            isDebug = true,
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.FREE, forcedFree)
        assertFalse(forcedFree.isPro)
    }

    @Test
    fun testDebugOverrideIgnoredInReleaseBuilds() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.FORCE_DIAMOND,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false, // Release build
            isOpenSourceBuild = false
        )
        assertEquals(SupporterTier.FREE, tier)
        assertFalse(tier.isPro)
    }

    @Test
    fun testDevicePairingAllowedQuotaRules_TST_SET_083() = runTest {
        assertFalse(SupporterTier.FREE.isPro)
        assertEquals(1, DevicesDatabaseManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES)
        assertEquals(1, SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES)

        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false
        every { mockDbManager.getEarliestWorkoutYear() } returns null

        val freeManager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false
        )

        // Free tier: 0 external sensors paired -> allowed; >= 1 external sensors paired -> blocked
        assertTrue(freeManager.isDevicePairingAllowed(0))
        assertFalse(freeManager.isDevicePairingAllowed(1))
        assertFalse(freeManager.isDevicePairingAllowed(2))

        // Pro tiers (Pioneer, Bronze, Silver, Gold, Diamond)
        listOf(
            SupporterTier.PIONEER,
            SupporterTier.BRONZE,
            SupporterTier.SILVER,
            SupporterTier.GOLD,
            SupporterTier.DIAMOND
        ).forEach { proTier ->
            assertTrue(proTier.isPro)
        }
    }

    @Test
    fun testCheckAndPersistPioneerEligibility_cachesEarliestYearWhenNull() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(true)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.getEarliestWorkoutYear() } returns 2018
        coEvery { mockSettingsDataStore.setPioneerSinceYear(2018) } returns Unit

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false
        )

        manager.checkAndPersistPioneerEligibility().join()

        coVerify { mockSettingsDataStore.setPioneerSinceYear(2018) }
    }

    @Test
    fun testPioneerCutoffTimestampIsExtendedToEndOfJanuary2027() {
        assertEquals("2027-01-31 23:59:59", WorkoutSummariesDatabaseManager.PIONEER_CUTOFF_TIMESTAMP)
    }

    @Test
    @Tst("TST-SET-150.1")
    fun testHydratedEffectiveTier_startsNullAndResolvesFirstBootPioneerAtomicallyWithoutTransientFree() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        val pioneerGate = CompletableDeferred<Boolean>()
        val isPioneerFlow = MutableStateFlow(false)
        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns isPioneerFlow
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(2020)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } answers {
            // Simulate first-boot Pioneer check before DataStore flow has echoed true
            pioneerGate.getCompleted()
        }
        coEvery { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) } returns Unit

        val ioDispatcher = StandardTestDispatcher(testScheduler)
        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            ioDispatcher = ioDispatcher
        )

        // Before Pioneer check runs on ioDispatcher, hydratedEffectiveTier MUST remain null
        assertNull("hydratedEffectiveTier must be null before hydration completes", manager.hydratedEffectiveTier.value)

        pioneerGate.complete(true)
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        // Even while DataStore flow still holds false, isPioneer || checkedPioneer resolves PIONEER atomically
        assertEquals(SupporterTier.PIONEER, manager.hydratedEffectiveTier.value)
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isProActive.value)
        assertEquals(SupporterTier.PIONEER, manager.awaitHydratedEffectiveTier())
        assertTrue(manager.awaitHydratedIsProActive())
    }

    @Test
    @Tst("TST-SET-150.3")
    fun testCheckAndPersistPioneerEligibility_usesInjectedIoDispatcherAndPropagatesCancellation() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        val dispatchCount = AtomicInteger(0)
        val delegate = StandardTestDispatcher(testScheduler)
        val trackingIoDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchCount.incrementAndGet()
                delegate.dispatch(context, block)
            }
        }

        val cancellationThrown = AtomicBoolean(false)
        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flow {
            cancellationThrown.set(true)
            throw CancellationException("test cancellation")
        }
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            ioDispatcher = trackingIoDispatcher
        )

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertTrue("Pioneer check must dispatch onto injected ioDispatcher", dispatchCount.get() >= 1)
        assertTrue("Pioneer check coroutine body must actually execute before asserting cancellation", cancellationThrown.get())
        assertNull("Cancelled Pioneer check must NOT hydrate to non-null tier", manager.hydratedEffectiveTier.value)
    }

    @Test
    @Tst("TST-SET-150.3")
    fun testCreateForTesting_defaultsIoDispatcherToScopeContinuationInterceptor() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(2021)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.GOLD)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false
        )

        // With default ContinuationInterceptor derivation, runCurrent() deterministically finishes on TestScope's scheduler without Dispatchers.IO
        runCurrent()
        advanceUntilIdle()
        runCurrent()
        assertEquals(SupporterTier.GOLD, manager.hydratedEffectiveTier.value)
        assertEquals(SupporterTier.GOLD, manager.awaitHydratedEffectiveTier())
    }

    @Test
    @Tst("TST-SET-151.3")
    fun testOpenSourceBuildResolvesOpenSourceTierAndSanitizesPlayFlavor_tstSet151_3() = runTest {
        // 1. Open Source build automatically resolves OPEN_SOURCE (isPro == true) even without Pioneer or subscription
        val osTier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false,
            isOpenSourceBuild = true
        )
        assertEquals(SupporterTier.OPEN_SOURCE, osTier)
        assertTrue(osTier.isPro)

        // 2. Debug overrides still work in debug builds on both play (FORCE_OPEN_SOURCE) and opensource (FORCE_FREE)
        assertEquals(
            SupporterTier.OPEN_SOURCE,
            ProFeatureManager.resolveEffectiveTier(
                override = SupporterTierOverride.FORCE_OPEN_SOURCE,
                isPioneer = false,
                subscriptionTier = SupporterTier.FREE,
                isDebug = true,
                isOpenSourceBuild = false
            )
        )
        assertEquals(
            SupporterTier.FREE,
            ProFeatureManager.resolveEffectiveTier(
                override = SupporterTierOverride.FORCE_FREE,
                isPioneer = false,
                subscriptionTier = SupporterTier.FREE,
                isDebug = true,
                isOpenSourceBuild = true
            )
        )
        // Release ignores FORCE_OPEN_SOURCE on play flavor
        assertEquals(
            SupporterTier.FREE,
            ProFeatureManager.resolveEffectiveTier(
                override = SupporterTierOverride.FORCE_OPEN_SOURCE,
                isPioneer = false,
                subscriptionTier = SupporterTier.FREE,
                isDebug = false,
                isOpenSourceBuild = false
            )
        )

        // 3. Stale persisted OPEN_SOURCE on play flavor is sanitized back to FREE (never unlocks Pro on Play)
        assertEquals(
            SupporterTier.FREE,
            ProFeatureManager.resolveEffectiveTier(
                override = SupporterTierOverride.AUTO,
                isPioneer = false,
                subscriptionTier = SupporterTier.OPEN_SOURCE,
                isDebug = false,
                isOpenSourceBuild = false
            )
        )

        // 4. ProFeatureManager instance with isOpenSourceBuild = true unlocks unlimited sensors on Frame 0
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val osManager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            isOpenSourceBuild = true
        )
        assertEquals(SupporterTier.OPEN_SOURCE, osManager.effectiveTier.value)
        assertTrue(osManager.isProActive.value)
        assertTrue(osManager.isDevicePairingAllowed(10))
        runCurrent()
        advanceUntilIdle()
        runCurrent()
        assertEquals(SupporterTier.OPEN_SOURCE, osManager.awaitHydratedEffectiveTier())
        assertTrue(osManager.awaitHydratedIsProActive())

        // 5. Default resolveEffectiveTier matches compiled flavor BuildConfig.IS_OPEN_SOURCE_BUILD
        val flavorDefault = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false
        )
        assertEquals(
            if (BuildConfig.IS_OPEN_SOURCE_BUILD) SupporterTier.OPEN_SOURCE else SupporterTier.FREE,
            flavorDefault
        )
    }
}
