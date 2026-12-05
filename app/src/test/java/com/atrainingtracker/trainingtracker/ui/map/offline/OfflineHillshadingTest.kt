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
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verification suite for Offline OSM 3D Hillshading preference persistence, RAM-bounded Mapsforge
 * `HillsRenderConfig` creation/teardown, and multi-layer tile cache invalidation
 * (`REQ-MAP-081.1`..`REQ-MAP-081.3`, `TST-MAP-081.1`..`TST-MAP-081.3`, `ATT-10047`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineHillshadingTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.getDemDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.notifyDemStorageChanged()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.getDemDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.notifyDemStorageChanged()
    }

    @Tst("TST-MAP-081.1")
    @Test
    fun hillshadingPreference_defaultsTruePersistsAcrossRestartAndStaysOrthogonal() = runTest {
        val prefManager = MyPreferenceManager.createForTesting(context, InMemoryPreferencesDataStore())
        prefManager.setWorkoutMapBaseType(WorkoutBaseMapType.TERRAIN)

        assertTrue(OfflineMapPreferences.isHillshadingEnabled(context))
        val flow = OfflineMapPreferences.observeHillshadingEnabled(context)
        assertTrue(flow.value)

        // Disable, simulate cold process restart, and verify persisted value hydrates cleanly
        OfflineMapPreferences.setHillshadingEnabled(context, false)
        assertFalse(flow.value)
        OfflineMapPreferences.resetForTesting()
        assertFalse(OfflineMapPreferences.isHillshadingEnabled(context))

        // Re-enable and verify WorkoutBaseMapType remains untouched
        OfflineMapPreferences.setHillshadingEnabled(context, true)
        assertTrue(OfflineMapPreferences.isHillshadingEnabled(context))
        assertEquals(WorkoutBaseMapType.TERRAIN, prefManager.workoutMapLayerConfigFlow.first().baseMapType)
    }

    @Tst("TST-MAP-081.2")
    @Test
    fun hillshadingConfigFactory_gatesQualityByRamGuardsEmptyAndCreatesDestroyableHillsRenderConfig() {
        // Pure-JVM RAM quality gating
        assertEquals(
            true to OfflineHillshadingConfigFactory.STANDARD_QUALITY_SCALE,
            OfflineHillshadingConfigFactory.selectQualityParams(memoryClassMb = 512, isLowRamDevice = false)
        )
        assertEquals(
            false to OfflineHillshadingConfigFactory.LOW_RAM_QUALITY_SCALE,
            OfflineHillshadingConfigFactory.selectQualityParams(memoryClassMb = 512, isLowRamDevice = true)
        )
        assertEquals(
            false to OfflineHillshadingConfigFactory.LOW_RAM_QUALITY_SCALE,
            OfflineHillshadingConfigFactory.selectQualityParams(memoryClassMb = 128, isLowRamDevice = false)
        )

        // Zero .hgt files -> null config (zero overhead)
        assertNull(OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt = 34, useMutedTheme = false))
        assertEquals(OfflineHillshadingConfigFactory.KEY_OFF, OfflineHillshadingConfigFactory.buildCacheKey(null))

        // Install a valid synthetic SRTM3 .hgt tile into scoped dem/ directory
        val demDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = true)!!
        writeSyntheticSrtm3Tile(demDir, "N48E009.hgt")
        OfflineDemStorage.notifyDemStorageChanged()

        // Muted Period/Heatmap slot always resolves null
        assertNull(OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt = 34, useMutedTheme = true))

        // Disabled preference resolves null even when .hgt tiles exist
        OfflineMapPreferences.setHillshadingEnabled(context, false)
        assertNull(OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt = 34, useMutedTheme = false))

        // Enabled preference + capable device -> HQ true, 0.75 quality scale
        OfflineMapPreferences.setHillshadingEnabled(context, true)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        Shadows.shadowOf(am).apply {
            setIsLowRamDevice(false)
            setMemoryClass(512)
        }
        val capableConfig = OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt = 34, useMutedTheme = false)
        assertNotNull(capableConfig)
        assertEquals(demDir.path, capableConfig!!.demDirectory.path)
        assertTrue(capableConfig.isHighQuality)
        assertEquals(OfflineHillshadingConfigFactory.STANDARD_QUALITY_SCALE, capableConfig.qualityScale, 1e-6)

        // Low-RAM device -> HQ false, 0.50 quality scale
        Shadows.shadowOf(am).setIsLowRamDevice(true)
        val lowRamConfig = OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt = 34, useMutedTheme = false)
        assertNotNull(lowRamConfig)
        assertFalse(lowRamConfig!!.isHighQuality)
        assertEquals(OfflineHillshadingConfigFactory.LOW_RAM_QUALITY_SCALE, lowRamConfig.qualityScale, 1e-6)

        // Real Mapsforge 0.25.0 HillsRenderConfig instantiation + indexOnThread() + clean interruptAndDestroy()
        AndroidGraphicFactory.createInstance(context.applicationContext as Application)
        val hillsConfig = OfflineHillshadingConfigFactory.createHillsRenderConfig(
            config = capableConfig,
            graphicFactory = AndroidGraphicFactory.INSTANCE
        )
        assertNotNull("Real Mapsforge HillsRenderConfig must initialize from valid dem/ folder", hillsConfig)
        assertTrue("AdaptiveClasyHillShading must support wide zoom range", hillsConfig!!.isWideZoomRange)
        assertTrue("AdaptiveClasyHillShading must enable adaptive zoom", hillsConfig.isAdaptiveZoomEnabled)
        hillsConfig.interruptAndDestroy()
    }

    @Tst("TST-MAP-081.3")
    @Test
    fun tileProviderManager_invalidatesTileAndPreviewCachesOnToggleAndDemRevisionWhileIsolatingMutedSlot() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "alps.map").writeBytes(byteArrayOf(1, 2, 3, 4))

        val receivedHillsConfigs = mutableListOf<OfflineHillshadingConfig?>()
        val stdClosed = AtomicInteger(0)
        val mutedHillsConfigs = mutableListOf<OfflineHillshadingConfig?>()

        val stdProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { _, _, _, _ -> null },
            resourceCacheClearer = {},
            hillsEngineFactory = { files, _, _, _, hills ->
                if (files.isEmpty()) {
                    null
                } else {
                    receivedHillsConfigs.add(hills)
                    val tag = receivedHillsConfigs.size
                    object : OfflineVectorTileEngine {
                        override val loadedMapCount: Int = files.size
                        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray =
                            solidTilePng(tag)
                        override fun close() {
                            stdClosed.incrementAndGet()
                        }
                    }
                }
            }
        )
        val mutedProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = true,
            engineFactory = { _, _, _, _ -> null },
            resourceCacheClearer = {},
            hillsEngineFactory = { files, _, _, _, hills ->
                if (files.isEmpty()) {
                    null
                } else {
                    mutedHillsConfigs.add(hills)
                    object : OfflineVectorTileEngine {
                        override val loadedMapCount: Int = files.size
                        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray = solidTilePng(99)
                        override fun close() = Unit
                    }
                }
            }
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = stdProvider,
            customMutedProvider = mutedProvider
        )

        // Initial sync with 0 .hgt files -> hills == null, activeHillshadingKey == "off"
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = true))
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(OfflineHillshadingConfigFactory.KEY_OFF, OfflineMapTileProviderManager.getActiveHillshadingKey())
        assertNull(receivedHillsConfigs.last())
        assertEquals(1L, stdProvider.revision)
        assertEquals(1L, mutedProvider.revision)

        // Warm both tile LRU and preview bitmap LRU
        val t1 = stdProvider.getTile(10, 10, 12)
        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(stdProvider, stdProvider.revision, false, 10, 10, 12, t1.data!!))
        mutedProvider.getTile(10, 10, 12)
        assertEquals(1, stdProvider.cacheEntryCount())
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())
        assertEquals(1, mutedProvider.cacheEntryCount())

        // Toggling hillshading OFF while 0 .hgt files exist is a zero-cost no-op (caches stay warm!)
        OfflineMapPreferences.setHillshadingEnabled(context, false)
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertEquals(1L, stdProvider.revision)
        assertEquals(1, stdProvider.cacheEntryCount())

        // Re-enable and install a valid .hgt file -> triggers reload, evicts PNG & preview caches, bumps revision
        OfflineMapPreferences.setHillshadingEnabled(context, true)
        val demDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = true)!!
        writeSyntheticSrtm3Tile(demDir, "N47E011.hgt")
        OfflineDemStorage.notifyDemStorageChanged()

        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertNotNull("Valid .hgt tile + enabled toggle must wire OfflineHillshadingConfig", receivedHillsConfigs.last())
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey())
        assertNotEquals(OfflineHillshadingConfigFactory.KEY_OFF, OfflineMapTileProviderManager.getActiveHillshadingKey())
        assertEquals(2L, stdProvider.revision)
        assertEquals("Standard PNG LRU must be evicted on DEM addition", 0, stdProvider.cacheEntryCount())
        assertEquals("Preview tile cache must be fenced/evicted on DEM addition", 0, OfflineOsmPreviewTileCache.entryCount())
        assertEquals("Prior engine must be closed cleanly", 1, stdClosed.get())
        assertEquals("Muted Period provider must remain warm & isolated", 1L, mutedProvider.revision)
        assertEquals(1, mutedProvider.cacheEntryCount())
        assertNull(mutedHillsConfigs.last())

        // Repeated 1-Hz sync with unchanged hillshading & DEM revision is an O(1) no-op
        val t2 = stdProvider.getTile(10, 10, 12)
        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(stdProvider, stdProvider.revision, false, 10, 10, 12, t2.data!!))
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertEquals(2L, stdProvider.revision)
        assertEquals(1, stdProvider.cacheEntryCount())
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())

        // Toggle hillshading OFF -> reloads with null hillsConfig, closes old engine, evicts both caches, bumps revision
        OfflineMapPreferences.setHillshadingEnabled(context, false)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertNull(receivedHillsConfigs.last())
        assertEquals(OfflineHillshadingConfigFactory.KEY_OFF, OfflineMapTileProviderManager.getActiveHillshadingKey())
        assertEquals(3L, stdProvider.revision)
        assertEquals(0, stdProvider.cacheEntryCount())
        assertEquals(0, OfflineOsmPreviewTileCache.entryCount())
        assertEquals(2, stdClosed.get())

        // Re-enable, then delete all .hgt tiles -> reloads back to off/null cleanly
        OfflineMapPreferences.setHillshadingEnabled(context, true)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertNotNull(receivedHillsConfigs.last())
        assertEquals(4L, stdProvider.revision)

        assertEquals(1, OfflineDemStorage.deleteAllTiles(context))
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0, useMutedTheme = false))
        assertNull(receivedHillsConfigs.last())
        assertEquals(OfflineHillshadingConfigFactory.KEY_OFF, OfflineMapTileProviderManager.getActiveHillshadingKey())
        assertEquals(5L, stdProvider.revision)
    }

    private companion object {
        fun writeSyntheticSrtm3Tile(demDir: File, fileName: String) {
            val file = File(demDir, fileName)
            file.writeBytes(ByteArray(HgtDemReader.SRTM3_FILE_SIZE_BYTES.toInt()))
        }

        fun solidTilePng(tag: Int): ByteArray {
            val bm = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            Canvas(bm).drawColor(android.graphics.Color.rgb(tag * 10, 128, 200))
            val out = ByteArrayOutputStream(512)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }
    }
}
