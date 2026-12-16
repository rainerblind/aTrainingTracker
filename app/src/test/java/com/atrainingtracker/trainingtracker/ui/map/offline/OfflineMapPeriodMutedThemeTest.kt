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

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodType
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.SportStats
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.clearPeriodCardMapStateCache
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsListContent
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsUiState
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.rendertheme.StreamRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.rendertheme.rule.RenderThemeHandler
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Unit & behavioral Robolectric Compose UI verification suite for dedicated muted/minimalist
 * Mapsforge XML themes (`period_muted_light.xml`, `period_muted_dark.xml`), dual-slot provider
 * & tile-cache isolation, low-RAM muted cache budgeting, and concurrent Period vs regular Offline
 * OSM rendering (`REQ-MAP-073.5`, `REQ-MAP-078.6`, `TST-MAP-076.5`, `TST-MAP-078.6`, `ATT-10033`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class OfflineMapPeriodMutedThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineOsmPreviewMarkerCache.clear()
        GoogleMapsAvailabilityGuard.resetForTesting()
        clearPeriodCardMapStateCache()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        clearPeriodCardMapStateCache()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineOsmPreviewMarkerCache.clear()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        GoogleMapsAvailabilityGuard.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @Tst("TST-MAP-076.5")
    @Test
    fun periodMutedThemes_parseCleanlyViaRenderThemeHandlerAndEnforceMutedCartography() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        val displayModel = DisplayModel()
        val hexRegex = Regex("#([0-9A-Fa-f]{6})")
        val misplacedZoomRegex = Regex("<(?:caption|pathText)[^>]*zoom-(?:min|max)=")

        for (isDark in listOf(false, true)) {
            val assetName = OfflineMapThemeManager.periodMutedAssetFileNameFor(isDark)
            val bytes = context.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$assetName")
                .use { it.readBytes() }
            assertTrue("$assetName must pass XXE-safe XML validation", OfflineMapThemeManager.validateThemeXml(bytes))

            val xml = String(bytes, StandardCharsets.UTF_8)

            // Strict Mapsforge XSD hygiene: zoom-min/zoom-max must live on <rule>, never on <caption>/<pathText>
            assertFalse(
                "$assetName must not put zoom-min/zoom-max on <caption> or <pathText>",
                misplacedZoomRegex.containsMatchIn(xml)
            )
            // Suppress clutter: zero road/river pathText, zero POIs, zero buildings, zero contours
            assertFalse("$assetName must omit <pathText> road/river labels", xml.contains("<pathText"))
            assertFalse("$assetName must omit building polygons", xml.contains("k=\"building\""))
            assertFalse("$assetName must omit contour lines", xml.contains("contour_ext"))
            assertFalse("$assetName must omit outdoor POI nodes", xml.contains("drinking_water") || xml.contains("bakery") || xml.contains("alpine_hut") || xml.contains("v=\"peak"))
            // Water rule must not attach captions (fixes overlapping lake/pond names in pixel10_att9852.png)
            val waterRuleIdx = xml.indexOf("v=\"water|reservoir")
            assertTrue("$assetName must style water bodies", waterRuleIdx >= 0)
            val waterRuleEnd = xml.indexOf("</rule>", waterRuleIdx)
            val waterBlock = xml.substring(waterRuleIdx, waterRuleEnd)
            assertFalse("$assetName water rule must not render lake/pond captions", waterBlock.contains("<caption"))

            // Essential zoom-gated place labels exist for wide-region orientation
            assertTrue("$assetName must include zoom-gated city labels", xml.contains("v=\"city\" zoom-min=\"6\""))
            assertTrue("$assetName must include zoom-gated town labels", xml.contains("v=\"town\" zoom-min=\"10\""))
            assertTrue("$assetName must include zoom-gated village labels", xml.contains("v=\"village\" zoom-min=\"13\""))

            // Every color token must be muted/desaturated so workout polylines & thermal heatmaps dominate
            val colors = hexRegex.findAll(xml).map { it.groupValues[1] }.toList()
            assertTrue("$assetName must define hex colors", colors.size >= 10)
            for (hex in colors) {
                val rgb = hex.toInt(16)
                val r = ((rgb shr 16) and 0xFF) / 255f
                val g = ((rgb shr 8) and 0xFF) / 255f
                val b = (rgb and 0xFF) / 255f
                val maxC = maxOf(r, g, b)
                val minC = minOf(r, g, b)
                val delta = maxC - minC
                val lightness = (maxC + minC) / 2f
                val saturation = if (delta == 0f) 0f else delta / (1f - abs(2f * lightness - 1f))
                if (!isDark) {
                    assertTrue(
                        "Light muted color #$hex must have low saturation (<= 0.25), got $saturation",
                        saturation <= 0.25f
                    )
                } else {
                    assertTrue(
                        "Dark muted color #$hex must have subdued luminance (<= 0.60), got $lightness",
                        lightness <= 0.60f
                    )
                    // Ensure zero warm orange/yellow/red road hues that compete with ThermalColorLut.HOT
                    assertTrue(
                        "Dark muted color #$hex must not have warm red/orange chroma (r - b <= 0.08)",
                        (r - b) <= 0.08f
                    )
                }
            }

            // 1. Parse via resolved AssetsRenderTheme
            val resolved = OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark)
            assertEquals(assetName, resolved.assetFileName)
            val parsedAsset = RenderThemeHandler.getRenderTheme(
                AndroidGraphicFactory.INSTANCE,
                displayModel,
                resolved.xmlRenderTheme
            )
            assertNotNull("Mapsforge RenderThemeHandler must parse $assetName via AssetsRenderTheme", parsedAsset)
            val expectedBg = if (isDark) 0xFF121212.toInt() else 0xFFF5F5F5.toInt()
            assertEquals("Unexpected mapBackground for $assetName", expectedBg, parsedAsset.mapBackground)
            parsedAsset.destroy()

            // 2. Parse via StreamRenderTheme as well
            val streamTheme = StreamRenderTheme("", ByteArrayInputStream(bytes))
            val parsedStream = RenderThemeHandler.getRenderTheme(
                AndroidGraphicFactory.INSTANCE,
                displayModel,
                streamTheme
            )
            assertNotNull("Mapsforge RenderThemeHandler must parse $assetName via StreamRenderTheme", parsedStream)
            assertEquals(expectedBg, parsedStream.mapBackground)
            parsedStream.destroy()
        }
    }

    @Tst("TST-MAP-076.5")
    @Test
    fun periodMutedThemeResolution_isDisjointFromRegularPresetsAndKeepsOutdoorThemesUnchanged() {
        val mutedLightKey = OfflineMapThemeManager.periodMutedThemeKeyFor(isDark = false)
        val mutedDarkKey = OfflineMapThemeManager.periodMutedThemeKeyFor(isDark = true)
        assertEquals("period_muted:LIGHT", mutedLightKey)
        assertEquals("period_muted:DARK", mutedDarkKey)
        assertNotEquals(mutedLightKey, mutedDarkKey)

        // Disjoint from all 12 built-in regular (preset, isDark) keys
        for (preset in OfflineMapRenderTheme.BUILT_IN_PRESETS) {
            for (isDark in listOf(false, true)) {
                val regularKey = OfflineMapThemeManager.builtInThemeKeyFor(preset, isDark)
                assertNotEquals("Muted light key must not collide with $regularKey", mutedLightKey, regularKey)
                assertNotEquals("Muted dark key must not collide with $regularKey", mutedDarkKey, regularKey)
            }
        }

        // Changing persisted outdoor preset leaves Period muted resolution unaffected and preserves outdoor preset
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.HIKING_TRAIL)
        val activeOutdoor = OfflineMapThemeManager.resolveActiveTheme(context, isDark = false)
        val periodLight = OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark = false)
        val periodDark = OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark = true)

        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, activeOutdoor.effectiveTheme)
        assertEquals(OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL, activeOutdoor.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_PERIOD_MUTED_LIGHT, periodLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_PERIOD_MUTED_DARK, periodDark.assetFileName)
        assertEquals(mutedLightKey, periodLight.themeKey)
        assertEquals(mutedDarkKey, periodDark.themeKey)
    }

    @Tst("TST-MAP-076.5")
    @Test
    fun tileKeyAndPreviewCache_strictlyIsolateMutedAndStandardEntriesAtIdenticalCoordinates() {
        // Bit-56 namespace isolation across zoom levels
        for (zoom in listOf(0, 6, 10, 14, 18, 22)) {
            val coord = (1 shl zoom) - 1
            val standardKey = MapsforgeOfflineTileProvider.packTileKey(coord, coord, zoom, isMutedTheme = false)
            val mutedKey = MapsforgeOfflineTileProvider.packTileKey(coord, coord, zoom, isMutedTheme = true)
            assertNotEquals("Standard and muted tile keys must never collide at zoom=$zoom", standardKey, mutedKey)
            assertEquals(
                "Default 3-arg overload must match isMutedTheme=false",
                MapsforgeOfflineTileProvider.packTileKey(coord, coord, zoom),
                standardKey
            )
        }

        // Muted cache ceiling respects low-RAM (4 MiB) vs standard (8 MiB) both directly and via production resolveTileConfig
        assertEquals(
            MapsforgeOfflineTileProvider.MIN_CACHE_BYTES,
            MapsforgeOfflineTileProvider.computeMutedCacheBytes(memoryClassMb = 128, isLowRamDevice = false)
        )
        assertEquals(
            MapsforgeOfflineTileProvider.MIN_CACHE_BYTES,
            MapsforgeOfflineTileProvider.computeMutedCacheBytes(memoryClassMb = 512, isLowRamDevice = true)
        )
        assertEquals(
            MapsforgeOfflineTileProvider.MUTED_MAX_CACHE_BYTES,
            MapsforgeOfflineTileProvider.computeMutedCacheBytes(memoryClassMb = 256, isLowRamDevice = false)
        )

        // Production resolveTileConfig & getOrCreateProvider(useMutedTheme = true) wire computeMutedCacheBytes
        val sdkZeroMutedConfig = MapsforgeOfflineTileProvider.resolveTileConfig(
            context = null,
            sdkInt = 0,
            isMutedTheme = true
        )
        assertEquals(MapsforgeOfflineTileProvider.MUTED_MAX_CACHE_BYTES, sdkZeroMutedConfig.maxCacheBytes)

        val lowRamContext = contextWithActivityManager(memoryClassMb = 512, isLowRamDevice = true)
        val lowRamMutedConfig = MapsforgeOfflineTileProvider.resolveTileConfig(
            context = lowRamContext,
            sdkInt = 34,
            isMutedTheme = true
        )
        assertEquals(
            "Low-RAM device must cap muted LRU at 4 MiB in production resolveTileConfig",
            MapsforgeOfflineTileProvider.MIN_CACHE_BYTES,
            lowRamMutedConfig.maxCacheBytes
        )
        OfflineMapTileProviderManager.resetForTesting()
        val lowRamMutedProvider = OfflineMapTileProviderManager.getOrCreateProvider(
            context = lowRamContext,
            sdkInt = 34,
            useMutedTheme = true
        )
        assertTrue(lowRamMutedProvider.isMutedTheme)
        assertEquals(MapsforgeOfflineTileProvider.MIN_CACHE_BYTES, lowRamMutedProvider.maxCacheBytes)

        val constrainedContext = contextWithActivityManager(memoryClassMb = 128, isLowRamDevice = false)
        assertEquals(
            "Constrained <256 MB device must cap muted LRU at 4 MiB in production resolveTileConfig",
            MapsforgeOfflineTileProvider.MIN_CACHE_BYTES,
            MapsforgeOfflineTileProvider.resolveTileConfig(constrainedContext, sdkInt = 34, isMutedTheme = true).maxCacheBytes
        )

        val capableContext = contextWithActivityManager(memoryClassMb = 512, isLowRamDevice = false)
        OfflineMapTileProviderManager.resetForTesting()
        val capableMutedProvider = OfflineMapTileProviderManager.getOrCreateProvider(
            context = capableContext,
            sdkInt = 34,
            useMutedTheme = true
        )
        assertEquals(
            "Capable >=256 MB non-low-RAM device must allow 8 MiB muted LRU",
            MapsforgeOfflineTileProvider.MUTED_MAX_CACHE_BYTES,
            capableMutedProvider.maxCacheBytes
        )
        OfflineMapTileProviderManager.resetForTesting()

        // Decoded preview LRU isolates standard vs muted even with identical providerId, revision, isDark, and tileKey
        val lru = ByteBoundedDecodedTileLru<String>(initialMaxBytes = 4096)
        val stdKey = DecodedPreviewTileKey(providerId = 7, revision = 1L, isDark = false, tileKey = 100L, isMuted = false)
        val mutedKey = DecodedPreviewTileKey(providerId = 7, revision = 1L, isDark = false, tileKey = 100L, isMuted = true)
        assertTrue(lru.put(stdKey, "outdoor_tile", 512))
        assertTrue(lru.put(mutedKey, "period_muted_tile", 512))
        assertEquals("outdoor_tile", lru.get(stdKey))
        assertEquals("period_muted_tile", lru.get(mutedKey))
    }

    @Suppress("DEPRECATION")
    @Tst("TST-MAP-076.5")
    @Test
    fun dualProviderSlots_isolateHotSwapsAndCoordinateReloadCloseHandlesAndTrimMemory() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "region.map").writeBytes(byteArrayOf(1, 2, 3, 4))

        val stdThemes = mutableListOf<XmlRenderTheme>()
        val mutedThemes = mutableListOf<XmlRenderTheme>()
        val stdClosed = AtomicInteger(0)
        val mutedClosed = AtomicInteger(0)

        fun buildFakeProvider(
            isMuted: Boolean,
            themesLog: MutableList<XmlRenderTheme>,
            closedCounter: AtomicInteger,
            tagOffset: Int
        ): MapsforgeOfflineTileProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = isMuted,
            engineFactory = { files, theme, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    themesLog.add(theme)
                    val tag = (tagOffset + themesLog.size).toByte()
                    object : OfflineVectorTileEngine {
                        override val loadedMapCount: Int = files.size
                        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray =
                            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, tag)
                        override fun close() {
                            closedCounter.incrementAndGet()
                        }
                    }
                }
            },
            resourceCacheClearer = {}
        )

        val stdProvider = buildFakeProvider(false, stdThemes, stdClosed, tagOffset = 10)
        val mutedProvider = buildFakeProvider(true, mutedThemes, mutedClosed, tagOffset = 100)
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = stdProvider,
            customMutedProvider = mutedProvider
        )

        assertSame(stdProvider, OfflineMapTileProviderManager.getOrCreateProvider(context, sdkInt = 0, useMutedTheme = false))
        assertSame(mutedProvider, OfflineMapTileProviderManager.getOrCreateProvider(context, sdkInt = 0, useMutedTheme = true))
        assertNotSame(stdProvider, mutedProvider)

        // Initial sync on both slots
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = true))
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = false))
        assertEquals("period_muted:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))

        // Populate both caches at the identical tile coordinate (10, 10, 12)
        val stdTile1 = stdProvider.getTile(10, 10, 12)
        val mutedTile1 = mutedProvider.getTile(10, 10, 12)
        assertNotEquals("Standard and muted tiles must carry distinct payloads", stdTile1.data!!.last(), mutedTile1.data!!.last())
        assertEquals(1, stdProvider.cacheEntryCount())
        assertEquals(1, mutedProvider.cacheEntryCount())

        // Changing user outdoor preset hot-swaps ONLY standard provider; muted provider stays warm & unchanged!
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.HIKING_TRAIL)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertEquals("builtin:HIKING_TRAIL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = false))
        assertEquals("period_muted:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))
        assertEquals(0, stdProvider.cacheEntryCount())
        assertEquals("Muted tile cache must NOT be evicted when outdoor preset changes", 1, mutedProvider.cacheEntryCount())
        assertEquals(1L, mutedProvider.revision)
        assertEquals(2L, stdProvider.revision)

        // Re-populate standard cache, then flip muted slot to Dark -> standard cache stays warm & unchanged!
        stdProvider.getTile(10, 10, 12)
        assertEquals(1, stdProvider.cacheEntryCount())
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true, sdkInt = 0, useMutedTheme = true))
        assertEquals("period_muted:DARK", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))
        assertEquals("builtin:HIKING_TRAIL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = false))
        assertEquals("Standard tile cache must NOT be evicted when muted dark mode flips", 1, stdProvider.cacheEntryCount())
        assertEquals(0, mutedProvider.cacheEntryCount())
        assertEquals(2L, mutedProvider.revision)

        // Steady-state 1-Hz no-op on muted slot — omitting isDark must preserve slot-specific lastObservedMutedDarkMode (true),
        // never clobbering it with standard slot's lastObservedDarkMode (false)!
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true, sdkInt = 0, useMutedTheme = true))
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, sdkInt = 0, useMutedTheme = true))
        assertEquals("period_muted:DARK", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))

        // Populate both caches then verify trimMemory evicts BOTH slots non-blockingly
        mutedProvider.getTile(10, 10, 12)
        assertEquals(1, stdProvider.cacheEntryCount())
        assertEquals(1, mutedProvider.cacheEntryCount())
        assertTrue(OfflineMapTileProviderManager.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(0, stdProvider.cacheEntryCount())
        assertEquals(0, mutedProvider.cacheEntryCount())

        // Verify runWithClosedHandles closes BOTH engines during fileOperation and reloads BOTH cleanly afterward
        var countsInsideOp = -1 to -1
        OfflineMapTileProviderManager.runWithClosedHandles(context, sdkInt = 0) {
            countsInsideOp = stdProvider.installedMapCount to mutedProvider.installedMapCount
        }
        assertEquals(0 to 0, countsInsideOp)
        assertEquals(1, stdProvider.installedMapCount)
        assertEquals(1, mutedProvider.installedMapCount)
        assertEquals("period_muted:DARK", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))
        assertTrue("Standard engine must have been closed", stdClosed.get() >= 1)
        assertTrue("Muted engine must have been closed", mutedClosed.get() >= 1)

        // Regression (ATT-10033 Bounce 1/5): runWithClosedHandles with a non-null explicit renderTheme
        // must STILL reload mutedProviderInstance cleanly in finally (never leaving it stuck at installedMapCount == 0)!
        var countsInsideExplicitOp = -1 to -1
        OfflineMapTileProviderManager.runWithClosedHandles(
            context = context,
            renderTheme = MapsforgeThemes.DEFAULT,
            sdkInt = 0
        ) {
            countsInsideExplicitOp = stdProvider.installedMapCount to mutedProvider.installedMapCount
        }
        assertEquals(0 to 0, countsInsideExplicitOp)
        assertEquals(1, stdProvider.installedMapCount)
        assertEquals(
            "Muted provider must reload even when runWithClosedHandles receives non-null renderTheme",
            1,
            mutedProvider.installedMapCount
        )
        assertEquals("period_muted:DARK", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))

        // Also verify runWithClosedHandles when ONLY mutedProviderInstance is active (providerInstance == null)
        val mutedOnlyProvider = buildFakeProvider(true, mutedThemes, mutedClosed, tagOffset = 200)
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = null,
            customMutedProvider = mutedOnlyProvider
        )
        OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true, sdkInt = 0, useMutedTheme = true)
        assertEquals(1, mutedOnlyProvider.installedMapCount)
        var mutedOnlyCountInside = -1
        OfflineMapTileProviderManager.runWithClosedHandles(
            context = context,
            renderTheme = MapsforgeThemes.DEFAULT,
            sdkInt = 0
        ) {
            mutedOnlyCountInside = mutedOnlyProvider.installedMapCount
        }
        assertEquals(0, mutedOnlyCountInside)
        assertEquals(1, mutedOnlyProvider.installedMapCount)
        assertEquals("period_muted:DARK", OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true))
    }

    @Tst("TST-MAP-078.6")
    @Test
    fun concurrentPeriodAndRegularCards_routeToIsolatedMutedVsStandardProvidersAndSyncDarkMode() {
        writeSyntheticMonacoMap(context)

        val stdRenders = AtomicInteger(0)
        val mutedRenders = AtomicInteger(0)
        val darkFlag = AtomicBoolean(false)

        val stdProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null else object : OfflineVectorTileEngine {
                    override val loadedMapCount: Int = files.size
                    override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                    override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                        stdRenders.incrementAndGet()
                        return solidTilePng(OUTDOOR_GREEN_ARGB)
                    }
                    override fun close() = Unit
                }
            },
            resourceCacheClearer = {}
        )
        val mutedProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = true,
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null else object : OfflineVectorTileEngine {
                    override val loadedMapCount: Int = files.size
                    override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                    override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                        mutedRenders.incrementAndGet()
                        return solidTilePng(if (darkFlag.get()) TTColor.DarkMapCanvas.toArgb() else MUTED_LIGHT_ARGB)
                    }
                    override fun close() = Unit
                }
            },
            resourceCacheClearer = {}
        )

        OfflineMapTileProviderManager.resetForTesting(
            customProvider = stdProvider,
            customBounds = listOf(MONACO_BOUNDS),
            customMutedProvider = mutedProvider
        )
        OfflineMapTileProviderManager.reload(context, sdkInt = 0)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        val periodSummary = sampleMonacoPeriodSummary()
        val monacoLocation = KnownLocationItem(
            id = 99L,
            name = "Port Hercule",
            altitude = 10.0,
            radius = 500,
            latLng = LatLng(43.7384, 7.4246),
            hitCount = 5,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val locationsUiState = KnownLocationsUiState(
            locations = listOf(monacoLocation),
            filteredLocations = listOf(monacoLocation),
            isMetric = true
        )
        var isDark by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                Surface {
                    Column(modifier = Modifier.width(380.dp)) {
                        PeriodSummaryCard(
                            summary = periodSummary,
                            isPlayServiceAvailable = false,
                            onHeaderClick = {},
                            onMapClick = { _, _ -> },
                            onSportClick = { _, _ -> },
                            onLongestWorkoutClick = { _, _, _ -> }
                        )
                        KnownLocationsListContent(
                            uiState = locationsUiState,
                            onEdit = {},
                            onShowOnMap = {},
                            onDelete = {}
                        )
                    }
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            mutedRenders.get() > 0 && stdRenders.get() > 0 && OfflineOsmPreviewTileCache.entryCount() >= 2
        }
        composeRule.waitForIdle()

        val canvases = composeRule.onAllNodesWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true)
        canvases[0].assertIsDisplayed()
        canvases[1].assertIsDisplayed()

        // First canvas (PeriodSummaryCard) must render muted #F5F5F5 tiles (NOT outdoor green!)
        val periodBmp = canvases[0].captureToImage().asAndroidBitmap()
        assertTrue(
            "PeriodSummaryCard must render muted light tile canvas (#F5F5F5)",
            bitmapContainsColorNear(periodBmp, MUTED_LIGHT_ARGB, tolerance = 14)
        )
        assertFalse(
            "PeriodSummaryCard must NEVER bleed outdoor green tiles from standard provider",
            bitmapContainsColorNear(periodBmp, OUTDOOR_GREEN_ARGB, tolerance = 14)
        )

        // Second canvas (KnownLocationsListContent) must use standard outdoor provider (NOT period-muted #F5F5F5!)
        // with Compose-level muteBaseTiles = true applied (REQ-MAP-083 / ATT-10457).
        val locationBmp = canvases[1].captureToImage().asAndroidBitmap()
        assertTrue(
            "KnownLocations thumbnail must render muted standard outdoor tiles from stdProvider",
            bitmapContainsColorNear(locationBmp, OUTDOOR_GREEN_MUTED_LIGHT_ARGB, tolerance = 14)
        )
        // Sample clean top-left base tile pixel (away from centered white-outlined heart and bottom-right attribution badge)
        val cornerPx = locationBmp.getPixel(16, 16)
        assertTrue(
            "KnownLocations base tile corner must match muted stdProvider green, not period-muted #F5F5F5",
            abs(android.graphics.Color.red(cornerPx) - android.graphics.Color.red(OUTDOOR_GREEN_MUTED_LIGHT_ARGB)) <= 14 &&
                abs(android.graphics.Color.green(cornerPx) - android.graphics.Color.green(OUTDOOR_GREEN_MUTED_LIGHT_ARGB)) <= 14 &&
                abs(android.graphics.Color.blue(cornerPx) - android.graphics.Color.blue(OUTDOOR_GREEN_MUTED_LIGHT_ARGB)) <= 14 &&
                abs(android.graphics.Color.red(cornerPx) - android.graphics.Color.red(MUTED_LIGHT_ARGB)) > 14
        )

        // Flip to Dark mode -> muted provider hot-swaps to period_muted:DARK (#121212) cleanly
        darkFlag.set(true)
        composeRule.runOnIdle { isDark = true }
        composeRule.waitForIdle()
        val deadline = System.currentTimeMillis() + 5_000L
        while (OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true) != "period_muted:DARK" &&
            System.currentTimeMillis() < deadline
        ) {
            composeRule.waitForIdle()
            Thread.sleep(50L)
        }
        assertEquals(
            "Muted theme key should sync to period_muted:DARK (stdKey=${OfflineMapTileProviderManager.getActiveThemeKey(false)}, mutedRev=${mutedProvider.revision}, stdRev=${stdProvider.revision}, gfxInit=${OfflineMapGraphicInitializer.isInitialized()})",
            "period_muted:DARK",
            OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true)
        )
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val bmp = runCatching { canvases[0].captureToImage().asAndroidBitmap() }.getOrNull()
                ?: return@waitUntil false
            bitmapContainsColorNear(bmp, TTColor.DarkMapCanvas.toArgb(), tolerance = 14)
        }
    }

    private fun contextWithActivityManager(
        memoryClassMb: Int,
        isLowRamDevice: Boolean
    ): Context {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setMemoryClass(memoryClassMb)
        shadowAm.setIsLowRamDevice(isLowRamDevice)
        return context
    }

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        val MUTED_LIGHT_ARGB = android.graphics.Color.rgb(245, 245, 245)
        val OUTDOOR_GREEN_ARGB = android.graphics.Color.rgb(175, 220, 155)
        // OUTDOOR_GREEN_ARGB after Light muteBaseTiles = true (saturation 0.30f + 0.28f white wash scrim)
        val OUTDOOR_GREEN_MUTED_LIGHT_ARGB = android.graphics.Color.rgb(213, 223, 209)

        fun writeSyntheticMonacoMap(context: Context) {
            val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
            val out = ByteArrayOutputStream(64)
            DataOutputStream(out).use { data ->
                data.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                data.writeInt(40)
                data.writeInt(5)
                data.writeLong(60L)
                data.writeLong(1764028800000L)
                data.writeInt((MONACO_BOUNDS.minLat * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.minLon * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.maxLat * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.maxLon * 1_000_000.0).toInt())
            }
            File(mapsDir, "monaco.map").writeBytes(out.toByteArray())
        }

        fun solidTilePng(argb: Int): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            Canvas(bm).drawColor(argb)
            val out = ByteArrayOutputStream(2048)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }

        fun sampleMonacoPeriodSummary(): PeriodSummary {
            val poly = PolyUtil.encode(
                listOf(
                    LatLng(43.7320, 7.4160),
                    LatLng(43.7384, 7.4246),
                    LatLng(43.7440, 7.4320)
                )
            )
            return PeriodSummary(
                periodLabel = "Dec 4, 2026",
                periodDateRange = "Dec 4",
                periodType = PeriodType.DAY,
                startTimestampS = 1796342400L,
                endTimestampS = 1796428799L,
                totalWorkouts = 1,
                totalDurationSec = 3600L,
                totalDistance = 24_000.0,
                polylines = listOf(poly),
                sportStats = mapOf(
                    BSportType.BIKE to SportStats(
                        count = 1,
                        totalDurationSec = 3600L,
                        totalDistanceMeters = 24_000.0,
                        totalAscentMeters = 350L,
                        detailedSportStats = emptyMap(),
                        longestWorkout = null
                    )
                ),
                sortKey = "monaco_muted_day"
            )
        }

        fun bitmapContainsColorNear(bitmap: Bitmap, targetArgb: Int, tolerance: Int): Boolean {
            val tr = android.graphics.Color.red(targetArgb)
            val tg = android.graphics.Color.green(targetArgb)
            val tb = android.graphics.Color.blue(targetArgb)
            for (y in 0 until bitmap.height step 2) {
                for (x in 0 until bitmap.width step 2) {
                    val px = bitmap.getPixel(x, y)
                    if (abs(android.graphics.Color.red(px) - tr) <= tolerance &&
                        abs(android.graphics.Color.green(px) - tg) <= tolerance &&
                        abs(android.graphics.Color.blue(px) - tb) <= tolerance
                    ) {
                        return true
                    }
                }
            }
            return false
        }
    }

    @Tst("TST-MAP-087.6")
    @Test
    fun mutedProviderReload_passesLastObservedMutedDarkModeIndependentlyOfStandardMode_tstMap087_6() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val standardProvider = MapsforgeOfflineTileProvider(
            tileSize = 256,
            isMutedTheme = false,
            engineFactory = { _, _, _, _ -> null }
        )
        val mutedProvider = MapsforgeOfflineTileProvider(
            tileSize = 256,
            isMutedTheme = true,
            engineFactory = { _, _, _, _ -> null }
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = standardProvider,
            customMutedProvider = mutedProvider
        )
        try {
            // Standard slot observes Light (isDark = false), while Muted slot observes Dark (isDark = true)
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                isDark = false,
                sdkInt = 0,
                useMutedTheme = false
            )
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                isDark = true,
                sdkInt = 0,
                useMutedTheme = true
            )

            // Trigger reload(renderTheme = null) and runWithClosedHandles(): muted slot MUST stay Dark
            OfflineMapTileProviderManager.reload(context = context, renderTheme = null, sdkInt = 0)
            assertEquals(
                OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark = true).themeKey,
                OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = true)
            )
            assertTrue(
                "Muted provider reload MUST propagate lastObservedMutedDarkMode=true (not standard false)",
                mutedProvider.activeIsDark
            )
            assertFalse(standardProvider.activeIsDark)

            OfflineMapTileProviderManager.runWithClosedHandles(context = context, sdkInt = 0) { true }
            assertTrue(
                "runWithClosedHandles reload MUST preserve lastObservedMutedDarkMode=true on muted slot",
                mutedProvider.activeIsDark
            )
        } finally {
            OfflineMapTileProviderManager.resetForTesting()
        }
    }
}
