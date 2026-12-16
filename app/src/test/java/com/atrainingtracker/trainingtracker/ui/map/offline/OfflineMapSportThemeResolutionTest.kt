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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral verification suite for 3-tier Offline OSM render theme resolution
 * (`SportType -> BSportType -> Global`), Tier-2 `OfflineMapPreferences` persistence & `"INHERIT"`
 * sentinel, `OfflineMapTileProviderManager` theme-aware eviction & muted isolation, and `Rule 82`
 * Frame-0 cold-IO `isThemeReady` deferral (`REQ-MAP-082.2`, `REQ-MAP-082.4`, `REQ-MAP-082.5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMapSportThemeResolutionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapThemeResolver.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapThemeResolver.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    @Tst("TST-MAP-082.2")
    fun safeValueOfOrNull_handlesValidTokensInheritBlankAndRetiredCustom() {
        assertEquals(OfflineMapRenderTheme.MAPSFORGE_BIKER, OfflineMapRenderTheme.safeValueOfOrNull("MAPSFORGE_BIKER"))
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, OfflineMapRenderTheme.safeValueOfOrNull("  HIKING_TRAIL "))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull(null))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull(""))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull("   "))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull(OfflineMapRenderTheme.INHERIT_TOKEN))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull("CUSTOM"))
        assertNull(OfflineMapRenderTheme.safeValueOfOrNull("NON_EXISTENT_THEME"))
    }

    @Test
    @Tst("TST-MAP-082.2")
    fun tier2Preferences_smartDefaultsAndInheritSentinelSurviveColdRestart() {
        // Fresh smart defaults: BIKE -> CYCLING_GRAVEL, RUN -> HIKING_TRAIL, UNKNOWN -> null
        assertEquals(
            OfflineMapRenderTheme.CYCLING_GRAVEL,
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.BIKE)
        )
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.RUN)
        )
        assertNull(OfflineMapPreferences.getBSportRenderTheme(context, BSportType.UNKNOWN))
        assertNull(OfflineMapPreferences.getBSportRenderTheme(context, BSportType.CONFLICT))

        // Set RUN explicitly to INHERIT (null) and BIKE to ROAD_TOURING
        OfflineMapPreferences.setBSportRenderTheme(context, BSportType.RUN, null)
        OfflineMapPreferences.setBSportRenderTheme(context, BSportType.BIKE, OfflineMapRenderTheme.ROAD_TOURING)
        OfflineMapPreferences.setBSportRenderTheme(context, BSportType.UNKNOWN, OfflineMapRenderTheme.MINIMAL_COURSE)

        // Simulate cold process restart (clear in-memory StateFlows while keeping SharedPreferences intact)
        OfflineMapPreferences.resetForTesting()

        assertNull(
            "Explicit INHERIT on RUN must persist across cold restart instead of snapping back to HIKING_TRAIL",
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.RUN)
        )
        assertEquals(
            OfflineMapRenderTheme.ROAD_TOURING,
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.BIKE)
        )
        assertEquals(
            OfflineMapRenderTheme.MINIMAL_COURSE,
            OfflineMapPreferences.getBSportRenderTheme(context, BSportType.UNKNOWN)
        )
    }

    @Test
    @Tst("TST-MAP-082.2")
    fun resolveRenderTheme_matchesAllSevenDefaultSportsAnd3TierHierarchy() {
        // Fresh DB + smart defaults -> AC 1 verification for all 7 built-in sports
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.STANDARD_STREET)

        // 1=Other(UNKNOWN) -> Global (STANDARD_STREET)
        assertEquals(
            OfflineMapRenderTheme.STANDARD_STREET,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 1L, bSportType = BSportType.UNKNOWN)
        )
        // 2=Run(RUN) -> Tier 2 RUN (HIKING_TRAIL)
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 2L, bSportType = BSportType.RUN)
        )
        // 3=Bike(BIKE) -> Tier 1 (MAPSFORGE_BIKER)
        assertEquals(
            OfflineMapRenderTheme.MAPSFORGE_BIKER,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 3L, bSportType = BSportType.BIKE)
        )
        // 4=Walk(RUN) -> Tier 2 RUN (HIKING_TRAIL)
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 4L, bSportType = BSportType.RUN)
        )
        // 5=MTB(BIKE) -> Tier 1 (HIKING_TRAIL)
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 5L, bSportType = BSportType.BIKE)
        )
        // 6=Gravel(BIKE) -> Tier 1 (CYCLING_GRAVEL)
        assertEquals(
            OfflineMapRenderTheme.CYCLING_GRAVEL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 6L, bSportType = BSportType.BIKE)
        )
        // 7=Hike(RUN) -> Tier 2 RUN (HIKING_TRAIL)
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 7L, bSportType = BSportType.RUN)
        )

        // sportTypeId alone without explicit bSportType resolves DB bSportType cleanly
        assertEquals(
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId = 2L, bSportType = null)
        )

        // BSportType.CONFLICT falls through straight to Tier 3 Global
        val conflictResult = OfflineMapThemeResolver.resolveRenderThemeWithSource(
            context = context,
            sportTypeId = null,
            bSportType = BSportType.CONFLICT
        )
        assertEquals(OfflineMapRenderTheme.STANDARD_STREET, conflictResult.effectiveTheme)
        assertEquals(OfflineRenderThemeResolutionTier.GLOBAL, conflictResult.tier)

        // Changing Tier 1 on Run (2L) overrides Tier 2 RUN
        SportTypesRepository.getInstance(context).updateOsmRenderTheme(2L, OfflineMapRenderTheme.MINIMAL_COURSE.name)
        OfflineMapThemeResolver.invalidateSportCache()
        val overriddenRun = OfflineMapThemeResolver.resolveRenderThemeWithSource(
            context = context,
            sportTypeId = 2L,
            bSportType = BSportType.RUN
        )
        assertEquals(OfflineMapRenderTheme.MINIMAL_COURSE, overriddenRun.effectiveTheme)
        assertEquals(OfflineRenderThemeResolutionTier.SPORT_TYPE, overriddenRun.tier)

        // Resetting Tier 1 on Run back to null falls back to Tier 2 RUN -> Tier 3 Global when RUN is INHERIT
        SportTypesRepository.getInstance(context).updateOsmRenderTheme(2L, null)
        OfflineMapThemeResolver.invalidateSportCache()
        OfflineMapPreferences.setBSportRenderTheme(context, BSportType.RUN, null)
        val inheritedRun = OfflineMapThemeResolver.resolveRenderThemeWithSource(
            context = context,
            sportTypeId = 2L,
            bSportType = BSportType.RUN
        )
        assertEquals(OfflineMapRenderTheme.STANDARD_STREET, inheritedRun.effectiveTheme)
        assertEquals(OfflineRenderThemeResolutionTier.GLOBAL, inheritedRun.tier)
    }

    private fun buildFakeProvider(isMuted: Boolean): MapsforgeOfflineTileProvider =
        MapsforgeOfflineTileProvider(
            isMutedTheme = isMuted,
            engineFactory = { _, _, _, _ ->
                object : OfflineVectorTileEngine {
                    override val loadedMapCount: Int = 1
                    override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                    override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray =
                        byteArrayOf(1, 2, 3, if (isMuted) 99 else 42)
                    override fun close() = Unit
                }
            },
            resourceCacheClearer = {}
        ).also { it.reload(listOf(java.io.File("fake_region.map"))) }

    @Test
    @Tst("TST-MAP-082.4")
    fun providerManager_syncRenderThemeTriggersReloadOnThemeChangeIsNoOpWhenUnchangedAndIsolatesMutedSlot() {
        val stdProvider = buildFakeProvider(isMuted = false)
        val mutedProvider = buildFakeProvider(isMuted = true)
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = stdProvider,
            customMutedProvider = mutedProvider
        )
        val primary = OfflineMapTileProviderManager.getOrCreateProvider(
            context = context,
            sdkInt = 0,
            isDark = false,
            useMutedTheme = false,
            renderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER
        )
        val muted = OfflineMapTileProviderManager.getOrCreateProvider(
            context = context,
            sdkInt = 0,
            isDark = false,
            useMutedTheme = true
        )
        // Initial sync establishes MAPSFORGE_BIKER on primary & muted on secondary
        assertTrue(
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                sdkInt = 0,
                isDark = false,
                useMutedTheme = false,
                renderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER
            )
        )
        assertTrue(
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                sdkInt = 0,
                isDark = false,
                useMutedTheme = true
            )
        )
        val initialPrimaryRev = primary.revisionFlow.value
        val initialMutedRev = muted.revisionFlow.value

        // Same theme -> O(1) no-op (no reload / no revision bump)
        assertFalse(
            "Identical renderTheme sync must be O(1) no-op",
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                sdkInt = 0,
                isDark = false,
                useMutedTheme = false,
                renderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER
            )
        )
        assertEquals("Identical renderTheme sync must not bump revision", initialPrimaryRev, primary.revisionFlow.value)

        // Switching to HIKING_TRAIL reloads primary and bumps revision, leaving muted slot untouched
        assertTrue(
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                sdkInt = 0,
                isDark = false,
                useMutedTheme = false,
                renderTheme = OfflineMapRenderTheme.HIKING_TRAIL
            )
        )
        assertTrue(
            "Theme swap must bump primary revisionFlow",
            primary.revisionFlow.value > initialPrimaryRev
        )
        assertEquals(
            "Primary activeThemeKeyFlow must reflect HIKING_TRAIL",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, isDark = false),
            OfflineMapTileProviderManager.activeThemeKeyFlow.value
        )
        assertEquals(
            "Muted Period slot MUST stay isolated from primary sport-theme swaps",
            initialMutedRev,
            muted.revisionFlow.value
        )
    }

    @Test
    @Tst("TST-MAP-082.5")
    fun rememberOfflineBaseMapState_holdsIsThemeReadyFalseWhilePendingColdResolution() {
        val stdProvider = buildFakeProvider(isMuted = false)
        OfflineMapTileProviderManager.resetForTesting(customProvider = stdProvider)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.CYCLING_GRAVEL)

        val pendingState = mutableStateOf(true)
        val overrideState = mutableStateOf<OfflineMapRenderTheme?>(null)
        var observedState: OfflineBaseMapState? = null

        composeRule.setContent {
            observedState = rememberOfflineBaseMapState(
                isDark = false,
                checkTargetCoverage = false,
                renderThemeOverride = overrideState.value,
                isThemePending = pendingState.value
            )
        }
        composeRule.waitForIdle()

        assertFalse(
            "Rule 82: isThemeReady MUST stay false during pending cold IO lookup",
            observedState!!.isThemeReady
        )

        // Once cold IO resolves to HIKING_TRAIL, theme sync runs and flips isThemeReady = true
        composeRule.runOnUiThread {
            overrideState.value = OfflineMapRenderTheme.HIKING_TRAIL
            pendingState.value = false
        }
        composeRule.waitForIdle()
        val deadline = System.currentTimeMillis() + 5_000L
        while (!observedState.isThemeReady && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
            composeRule.waitForIdle()
        }
        assertTrue(
            "Expected isThemeReady=true, state=$observedState, activeKey=${OfflineMapTileProviderManager.activeThemeKeyFlow.value}",
            observedState.isThemeReady
        )
        assertEquals(
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, isDark = false),
            OfflineMapTileProviderManager.activeThemeKeyFlow.value
        )
    }

    @Tst("TST-MAP-087.6")
    @Test
    fun loadAndCacheSportEntry_skipsCachingOnTransientRepoFailureAndRecovers_tstMap087_6() {
        val context: Context = ApplicationProvider.getApplicationContext()
        OfflineMapThemeResolver.resetForTesting()
        try {
            val mockRepo = mockk<SportTypesRepository>()
            every { mockRepo.getOsmRenderTheme(42L) } returns OfflineMapRenderTheme.HIKING_TRAIL.name
            every { mockRepo.getBSportType(42L) } returns BSportType.RUN

            // 1. Transient repository acquisition failure -> returns fallback WITHOUT poisoning sportCache
            val fallback = OfflineMapThemeResolver.loadAndCacheSportEntry(context, 42L) {
                throw IllegalStateException("Transient SQLite busy")
            }
            assertNull(fallback.osmRenderTheme)
            assertEquals(BSportType.UNKNOWN, fallback.bSportType)
            assertNull("Transient failure MUST NOT be cached", OfflineMapThemeResolver.getCachedSportEntry(42L))

            // 2. Subsequent call recovers and populates cache cleanly
            val recovered = OfflineMapThemeResolver.loadAndCacheSportEntry(context, 42L) { mockRepo }
            assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, recovered.osmRenderTheme)
            assertEquals(BSportType.RUN, recovered.bSportType)
            assertEquals(recovered, OfflineMapThemeResolver.getCachedSportEntry(42L))

            // 3. CancellationException must propagate instead of being swallowed
            OfflineMapThemeResolver.resetForTesting()
            var cancelled = false
            try {
                OfflineMapThemeResolver.loadAndCacheSportEntry(context, 99L) {
                    throw CancellationException("Cancelled lookup")
                }
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue("CancellationException MUST propagate", cancelled)
        } finally {
            OfflineMapThemeResolver.resetForTesting()
        }
    }
}
