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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.DisplayMetrics
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapTileProviderManager
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineVectorTileEngine
import com.google.android.gms.maps.model.BitmapDescriptor
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral regression tests for [MapMemoryTrimHelper], [OfflineMapTileProviderManager.trimMemory],
 * and [RadarPassMarkerIconCache.clear] (`REQ-STB-027.3`, `TST-STB-027.3`, `ATT-9734`).
 */
// Linked test specs: TST-STB-027, TST-STB-027.3
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapMemoryTrimHelperTest {

    @Before
    fun setUp() {
        OfflineMapTileProviderManager.resetForTesting(null)
        RadarPassMarkerIconCache.clear()
        WorkoutPhotoMarkerIconCache.clear()
        clearSensorMarkerCache()
    }

    @After
    fun tearDown() {
        OfflineMapTileProviderManager.resetForTesting(null)
        RadarPassMarkerIconCache.clear()
        WorkoutPhotoMarkerIconCache.clear()
        clearSensorMarkerCache()
    }

    // Linked test specs: TST-STB-027.3
    @Test
    @Suppress("DEPRECATION")
    fun shouldTrimForLevel_acceptsMemoryPressureAndUiHiddenAndIgnoresRunningModerate() {
        assertFalse(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
        assertTrue(MapMemoryTrimHelper.shouldTrimForLevel(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    // Linked test specs: TST-STB-027.3, TST-MAP-085.4
    @Test
    @Suppress("DEPRECATION")
    fun trimMemoryAndOnLowMemory_evictTileAndRadarCachesWhilePreservingLiveEngineIdentity() {
        val resourceClears = AtomicInteger(0)
        val secondaryThemeEvictions = AtomicInteger(0)
        val stubEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray = ByteArray(2048) { 0x42 }
            override fun evictSecondaryRenderThemes(): Int {
                secondaryThemeEvictions.incrementAndGet()
                return 2
            }
            override fun close() {}
        }
        val provider = MapsforgeOfflineTileProvider(
            maxCacheBytes = 16 * 1024,
            engineFactory = { _, _, _, _ -> stubEngine },
            resourceCacheClearer = { resourceClears.incrementAndGet() }
        )
        provider.reload(listOf(File("test.map")))
        provider.getTile(10, 20, 14)
        assertEquals(2048, provider.cacheSizeBytes())

        OfflineMapTileProviderManager.resetForTesting(provider)

        // Seed RadarPassMarkerIconCache with a descriptor.
        val fakeDescriptor = mockk<BitmapDescriptor>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        val mockResources = mockk<Resources>(relaxed = true)
        val metrics = DisplayMetrics().apply {
            density = 2f
            densityDpi = 320
        }
        every { mockContext.resources } returns mockResources
        every { mockResources.displayMetrics } returns metrics
        RadarPassMarkerIconCache.getOrCreate(
            context = mockContext,
            colorCategory = RadarPassColorCategory.CLOSE_PASS,
            isLargeVehicle = false,
            zoomBucket = 2,
            descriptorFactory = { _: Bitmap -> fakeDescriptor }
        )
        assertEquals(1, RadarPassMarkerIconCache.size())

        val photoKey = WorkoutPhotoMarkerIconCache.CacheKey(
            groupId = "photo_1",
            primaryFilePath = "/tmp/p1.jpg",
            badgeText = null,
            isDark = false,
            densityBits = java.lang.Float.floatToRawIntBits(2f)
        )
        WorkoutPhotoMarkerIconCache.put(photoKey, fakeDescriptor, byteCount = 8_192)
        assertEquals(1, WorkoutPhotoMarkerIconCache.size())

        // Mild foreground pressure must NOT churn active tile, radar, or photo caches.
        assertFalse(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(2048, provider.cacheSizeBytes())
        assertEquals(1, RadarPassMarkerIconCache.size())
        assertEquals(1, WorkoutPhotoMarkerIconCache.size())

        // TRIM_MEMORY_RUNNING_LOW evicts tile LRU, radar, and photo icon caches while preserving live engine & identity.
        assertTrue(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(0, provider.cacheSizeBytes())
        assertEquals(0, RadarPassMarkerIconCache.size())
        assertEquals(0, WorkoutPhotoMarkerIconCache.size())
        assertEquals(0, WorkoutPhotoMarkerIconCache.currentBytes())
        assertSame(provider, OfflineMapTileProviderManager.getOrCreateProvider(context = null, sdkInt = 0))
        assertEquals(1, provider.installedMapCount)
        assertEquals(0, resourceClears.get())
        assertEquals(1, secondaryThemeEvictions.get())

        // Re-populate and verify onLowMemory() also evicts cleanly without crashing.
        provider.getTile(10, 20, 14)
        WorkoutPhotoMarkerIconCache.put(photoKey, fakeDescriptor, byteCount = 8_192)
        assertEquals(2048, provider.cacheSizeBytes())
        assertEquals(1, WorkoutPhotoMarkerIconCache.size())
        MapMemoryTrimHelper.onLowMemory()
        assertEquals(0, provider.cacheSizeBytes())
        assertEquals(0, WorkoutPhotoMarkerIconCache.size())
        assertEquals(0, WorkoutPhotoMarkerIconCache.currentBytes())
        assertEquals(0, resourceClears.get())
        assertEquals(2, secondaryThemeEvictions.get())
    }

    // Linked test specs: TST-STB-027.3
    @Test
    fun trimMemory_whenNoProviderInitialized_isSafeNoOp() {
        OfflineMapTileProviderManager.resetForTesting(null)
        assertFalse(OfflineMapTileProviderManager.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertTrue(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        MapMemoryTrimHelper.onLowMemory()
    }
}
