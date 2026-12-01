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
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying ProFeatureManager tier resolution hierarchy, Pioneer grandfathering,
 * Free tier device quota checks, and debug override invariants (REQ-SET-085, REQ-SET-086, REQ-SET-087).
 */
class ProFeatureManagerTest {

    @Test
    fun testFreeTierDefaultResolution() {
        val tier = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.AUTO,
            isPioneer = false,
            subscriptionTier = SupporterTier.FREE,
            isDebug = false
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
            isDebug = false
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
            isDebug = false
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
            isDebug = true
        )
        assertEquals(SupporterTier.DIAMOND, tier)
        assertTrue(tier.isPro)

        val forcedFree = ProFeatureManager.resolveEffectiveTier(
            override = SupporterTierOverride.FORCE_FREE,
            isPioneer = true,
            subscriptionTier = SupporterTier.GOLD,
            isDebug = true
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
            isDebug = false // Release build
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
}
