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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * Unit tests verifying ProFeatureManager tier resolution hierarchy, Pioneer grandfathering,
 * pre-cutoff always-Pioneer window without premature persistence, Free tier device quota checks,
 * debug override invariants, and atomic hydration/dispatcher safety
 * (REQ-SET-085, REQ-SET-086, REQ-SET-087, REQ-SET-150, TST-SET-085.7, TST-SET-150).
 */
// Linked test specs: TST-SET-085, TST-SET-150
@OptIn(ExperimentalCoroutinesApi::class)
class ProFeatureManagerTest {

    companion object {
        // 2027-01-31 23:59:59.000 UTC and 2027-01-31 23:59:59.999 UTC (pre-cutoff)
        private const val BEFORE_CUTOFF_MILLIS = 1801439999_000L
        private const val EXACT_CUTOFF_END_MILLIS = 1801439999_999L
        // 2027-02-01 00:00:00.000 UTC (first millisecond after cutoff)
        private const val AFTER_CUTOFF_MILLIS = 1801440000_000L
    }

    @After
    fun tearDown() {
        ProFeatureManager.setInstanceForTesting(null)
    }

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
            isDebugBuild = false,
            nowMillisProvider = { AFTER_CUTOFF_MILLIS }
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
        assertEquals(EXACT_CUTOFF_END_MILLIS, ProFeatureManager.PIONEER_CUTOFF_EPOCH_MILLIS)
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

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testPreCutoffZeroWorkouts_grantsTemporaryPioneerWithoutPersistingAndAvoidsFreeFlash() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false
        every { mockDbManager.getEarliestWorkoutYear() } returns null

        val ioDispatcher = StandardTestDispatcher(testScheduler)
        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            ioDispatcher = ioDispatcher,
            nowMillisProvider = { EXACT_CUTOFF_END_MILLIS }
        )

        // Cold-start before ioDispatcher runs: hydrated flows remain null, effectiveTier/isPioneerActive never flash FREE
        assertNull(manager.hydratedEffectiveTier.value)
        assertNull(manager.hydratedIsPioneerActive.value)
        assertNull(manager.hydratedIsPermanentPioneer.value)
        assertFalse(manager.isPermanentPioneer.value)
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isProActive.value)
        assertTrue(manager.isPioneerActive.value)
        assertTrue(manager.isDevicePairingAllowed(4))

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.PIONEER, manager.hydratedEffectiveTier.value)
        assertEquals(true, manager.hydratedIsPioneerActive.value)
        assertEquals(false, manager.hydratedIsPermanentPioneer.value)
        assertFalse(manager.isPermanentPioneer.value)
        assertFalse(manager.awaitHydratedIsPermanentPioneer())
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)
        assertNull(manager.pioneerSinceYear.value)
        coVerify(exactly = 0) { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) }
        coVerify(exactly = 0) { mockSettingsDataStore.setPioneerSinceYear(any()) }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testPreCutoffFirstWorkout_persistsPermanentPioneerAndCachesYearImmediately() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val hasWorkout = AtomicBoolean(false)

        every { mockContext.applicationContext } returns mockContext
        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns isPioneerFlow
        every { mockSettingsDataStore.pioneerSinceYear } returns pioneerYearFlow
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } answers { hasWorkout.get() }
        every { mockDbManager.getEarliestWorkoutYear() } answers { if (hasWorkout.get()) 2026 else null }
        coEvery { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) } coAnswers { isPioneerFlow.value = true }
        coEvery { mockSettingsDataStore.setPioneerSinceYear(2026) } coAnswers { pioneerYearFlow.value = 2026 }

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            nowMillisProvider = { BEFORE_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(manager)

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertFalse(isPioneerFlow.value)
        assertFalse(manager.isPermanentPioneer.value)
        assertEquals(false, manager.hydratedIsPermanentPioneer.value)
        assertNull(manager.pioneerSinceYear.value)

        // First pre-cutoff workout recorded -> notifyWorkoutPersisted triggers permanent persistence
        hasWorkout.set(true)
        ProFeatureManager.notifyWorkoutPersisted(mockContext)
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertTrue(isPioneerFlow.value)
        assertEquals(2026, manager.pioneerSinceYear.value)
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)
        assertEquals(true, manager.hydratedIsPermanentPioneer.value)
        assertTrue(manager.isPermanentPioneer.value)
        assertTrue(manager.awaitHydratedIsPermanentPioneer())
        coVerify(exactly = 1) { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) }
        coVerify(exactly = 1) { mockSettingsDataStore.setPioneerSinceYear(2026) }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testAfterCutoffZeroWorkouts_transitionsToFreeAndEnforcesSingleExternalSensorQuota() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val clockMillis = AtomicLong(BEFORE_CUTOFF_MILLIS)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false
        every { mockDbManager.getEarliestWorkoutYear() } returns null

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            nowMillisProvider = { clockMillis.get() }
        )

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)

        // Advance clock past 2027-01-31 23:59:59 UTC with 0 workouts
        clockMillis.set(AFTER_CUTOFF_MILLIS)
        manager.checkAndPersistPioneerEligibility().join()
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertFalse(manager.isBeforePioneerCutoff())
        assertEquals(SupporterTier.FREE, manager.effectiveTier.value)
        assertEquals(SupporterTier.FREE, manager.awaitHydratedEffectiveTier())
        assertFalse(manager.isPioneerActive.value)
        assertFalse(manager.awaitHydratedIsPioneerActive())
        assertFalse(manager.isProActive.value)
        assertTrue(manager.isDevicePairingAllowed(0))
        assertFalse(manager.isDevicePairingAllowed(1))
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testAfterCutoffPersistedPioneer_remainsPermanentPioneerForever() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(true)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(2026)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            nowMillisProvider = { AFTER_CUTOFF_MILLIS }
        )

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)
        assertTrue(manager.isPermanentPioneer.value)
        assertEquals(true, manager.hydratedIsPermanentPioneer.value)
        assertTrue(manager.isProActive.value)
        assertTrue(manager.isDevicePairingAllowed(10))
        assertEquals(2026, manager.pioneerSinceYear.value)
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testPreCutoffDebugForceFree_overridesPreCutoffPioneerToFree() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.FORCE_FREE)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false

        val debugManager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = true,
            nowMillisProvider = { BEFORE_CUTOFF_MILLIS }
        )

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.FREE, debugManager.effectiveTier.value)
        assertEquals(SupporterTier.FREE, debugManager.awaitHydratedEffectiveTier())
        assertFalse(debugManager.isPioneerActive.value)
        assertFalse(debugManager.awaitHydratedIsPioneerActive())
        assertFalse(debugManager.isPermanentPioneer.value)
        assertFalse(debugManager.awaitHydratedIsPermanentPioneer())
        assertFalse(debugManager.isProActive.value)
        assertFalse(debugManager.isDevicePairingAllowed(1))

        // Release builds ignore debug FORCE_FREE and stay PIONEER before cutoff
        assertEquals(
            SupporterTier.PIONEER,
            ProFeatureManager.resolveEffectiveTier(
                override = SupporterTierOverride.FORCE_FREE,
                isPioneer = false,
                subscriptionTier = SupporterTier.FREE,
                isDebug = false,
                isOpenSourceBuild = false,
                isBeforePioneerCutoff = true
            )
        )
        assertTrue(
            ProFeatureManager.resolveIsPioneerActive(
                override = SupporterTierOverride.FORCE_FREE,
                isPioneer = false,
                isDebug = false,
                isOpenSourceBuild = false,
                isBeforePioneerCutoff = true
            )
        )
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    fun testPreCutoffActiveSilverSubscription_ranksAbovePioneerAndRevertsToPioneerOnExpiry() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val subscriptionTierFlow = MutableStateFlow(SupporterTier.SILVER)

        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns flowOf(false)
        every { mockSettingsDataStore.pioneerSinceYear } returns flowOf(null)
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns subscriptionTierFlow
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } returns false

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            nowMillisProvider = { BEFORE_CUTOFF_MILLIS }
        )

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.SILVER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)
        assertTrue(manager.isProActive.value)

        // Subscription expires -> falls back to temporary pre-cutoff PIONEER without persisting permanent flag
        subscriptionTierFlow.value = SupporterTier.FREE
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPioneerActive.value)
        assertTrue(manager.isProActive.value)
        assertFalse(manager.isPermanentPioneer.value)
        coVerify(exactly = 0) { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    fun testResolveIsPermanentPioneer_distinguishesPreCutoffTemporaryFromPermanentAndOverrides() {
        assertFalse(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.AUTO,
                isPioneer = false,
                isDebug = false,
                isOpenSourceBuild = false
            )
        )
        assertTrue(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.AUTO,
                isPioneer = true,
                isDebug = false,
                isOpenSourceBuild = false
            )
        )
        assertFalse(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.FORCE_FREE,
                isPioneer = true,
                isDebug = true,
                isOpenSourceBuild = false
            )
        )
        assertTrue(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.FORCE_PIONEER,
                isPioneer = false,
                isDebug = true,
                isOpenSourceBuild = false
            )
        )
        assertFalse(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.FORCE_SILVER,
                isPioneer = true,
                isDebug = true,
                isOpenSourceBuild = false
            )
        )
        assertFalse(
            ProFeatureManager.resolveIsPermanentPioneer(
                override = SupporterTierOverride.AUTO,
                isPioneer = true,
                isDebug = false,
                isOpenSourceBuild = true
            )
        )
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.9")
    fun testPostCutoffImportOnlyDb_staysFreeWhileRestoredTrackedUnlocksAndPersistedFlagIsIrrevocable() = runTest {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSettingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        val mockDbManager = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        val isPioneerFlow = MutableStateFlow(false)
        val pioneerYearFlow = MutableStateFlow<Int?>(null)
        val hasTrackedPreCutoff = AtomicBoolean(false)

        every { mockContext.applicationContext } returns mockContext
        every { mockSettingsDataStore.isPioneerEarlyAdopter } returns isPioneerFlow
        every { mockSettingsDataStore.pioneerSinceYear } returns pioneerYearFlow
        every { mockSettingsDataStore.supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
        every { mockSettingsDataStore.supporterTier } returns flowOf(SupporterTier.FREE)
        every { mockDbManager.hasPioneerEarlyAdopterWorkout() } answers { hasTrackedPreCutoff.get() }
        every { mockDbManager.getEarliestWorkoutYear() } answers { if (hasTrackedPreCutoff.get()) 2021 else null }
        coEvery { mockSettingsDataStore.setIsPioneerEarlyAdopter(true) } coAnswers { isPioneerFlow.value = true }
        coEvery { mockSettingsDataStore.setPioneerSinceYear(2021) } coAnswers { pioneerYearFlow.value = 2021 }

        val manager = ProFeatureManager.createForTesting(
            context = mockContext,
            settingsDataStore = mockSettingsDataStore,
            workoutSummariesDatabaseManager = mockDbManager,
            coroutineScope = backgroundScope,
            isDebugBuild = false,
            nowMillisProvider = { AFTER_CUTOFF_MILLIS }
        )
        ProFeatureManager.setInstanceForTesting(manager)

        runCurrent()
        advanceUntilIdle()
        runCurrent()

        // 1. Post-cutoff import-only DB (hasPioneerEarlyAdopterWorkout == false) -> stays FREE
        assertEquals(SupporterTier.FREE, manager.effectiveTier.value)
        assertFalse(manager.isPioneerActive.value)
        assertFalse(isPioneerFlow.value)
        assertNull(manager.pioneerSinceYear.value)

        // 2. Restoring an .attbackup with native TRACKED pre-cutoff workout unlocks permanent Pioneer + native year
        hasTrackedPreCutoff.set(true)
        ProFeatureManager.notifyWorkoutPersisted(mockContext)
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertTrue(isPioneerFlow.value)
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPermanentPioneer.value)
        assertEquals(2021, manager.pioneerSinceYear.value)

        // 3. Irrevocability invariant (REQ-SET-085.3): even if DB later has 0 native workouts, persisted flag stays true
        hasTrackedPreCutoff.set(false)
        manager.checkAndPersistPioneerEligibility().join()
        runCurrent()
        advanceUntilIdle()
        runCurrent()

        assertTrue(isPioneerFlow.value)
        assertEquals(SupporterTier.PIONEER, manager.effectiveTier.value)
        assertTrue(manager.isPermanentPioneer.value)
    }
}
