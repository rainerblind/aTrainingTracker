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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.TileProvider
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-JVM unit & concurrency verification suite for [MapsforgeOfflineTileProvider],
 * [ByteBoundedTileLruCache], and [MapsforgeVectorTileEngine] (`REQ-MAP-071.2`, `TST-MAP-074.1`).
 */
class MapsforgeOfflineTileProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeTileEngine(
        override val loadedMapCount: Int,
        private val tagByte: Byte,
        private val supportedPredicate: (Int, Int, Int) -> Boolean = { _, _, _ -> true },
        private val yieldOnRender: Boolean = false
    ) : OfflineVectorTileEngine {
        val renderCalls = AtomicInteger(0)
        val closed = AtomicBoolean(false)
        val inFlight = AtomicInteger(0)
        val maxConcurrentRenders = AtomicInteger(0)

        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
            if (closed.get()) throw IllegalStateException("supportsTile called on closed engine")
            return supportedPredicate(x, y, zoom)
        }

        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? {
            if (closed.get()) throw IllegalStateException("renderTilePng called on closed engine")
            val current = inFlight.incrementAndGet()
            maxConcurrentRenders.accumulateAndGet(current) { prev, next -> maxOf(prev, next) }
            try {
                if (yieldOnRender) Thread.yield()
                renderCalls.incrementAndGet()
                return byteArrayOf(tagByte, zoom.toByte(), (x and 0xFF).toByte(), (y and 0xFF).toByte())
            } finally {
                inFlight.decrementAndGet()
            }
        }

        override fun close() {
            closed.set(true)
        }
    }

    @Test
    fun tileCoordinateValidation_rejectsOutOfBoundsAndAcceptsValidCorners() {
        assertTrue(MapsforgeOfflineTileProvider.isValidTileCoordinate(0, 0, 0))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(1, 0, 0))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(0, 1, 0))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(-1, 0, 10))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(0, -1, 10))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(0, 0, -1))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(0, 0, 23))

        val maxZ14 = (1 shl 14) - 1
        assertTrue(MapsforgeOfflineTileProvider.isValidTileCoordinate(maxZ14, maxZ14, 14))
        assertFalse(MapsforgeOfflineTileProvider.isValidTileCoordinate(maxZ14 + 1, 0, 14))

        val maxZ22 = (1 shl 22) - 1
        assertTrue(MapsforgeOfflineTileProvider.isValidTileCoordinate(maxZ22, maxZ22, 22))
        assertNotEquals(
            MapsforgeOfflineTileProvider.packTileKey(100, 200, 14),
            MapsforgeOfflineTileProvider.packTileKey(200, 100, 14)
        )
        assertNotEquals(
            MapsforgeOfflineTileProvider.packTileKey(100, 200, 14),
            MapsforgeOfflineTileProvider.packTileKey(100, 200, 15)
        )
    }

    @Test
    fun byteBoundedLruCache_evictsLeastRecentlyUsedWithinCeiling() {
        val cache = ByteBoundedTileLruCache(maxBytes = 10)
        cache.put(1L, ByteArray(4) { 1 })
        cache.put(2L, ByteArray(4) { 2 })
        assertEquals(8, cache.sizeBytes())
        assertEquals(2, cache.entryCount())

        // Touch key 1 so key 2 becomes LRU
        assertNotNull(cache.get(1L))
        cache.put(3L, ByteArray(4) { 3 })

        assertTrue("Cache must stay <= maxBytes", cache.sizeBytes() <= 10)
        assertNotNull("Recently accessed key 1 must remain", cache.get(1L))
        assertNull("LRU key 2 must be evicted", cache.get(2L))
        assertNotNull("Newly inserted key 3 must remain", cache.get(3L))

        // Oversized single entry must be ignored without clearing valid entries
        cache.put(99L, ByteArray(20))
        assertNull(cache.get(99L))
        assertEquals(8, cache.sizeBytes())

        cache.evictAll()
        assertEquals(0, cache.sizeBytes())
        assertEquals(0, cache.entryCount())
    }

    @Test
    fun getTile_returnsNoTileWhenEmptyOrUnsupportedOrOutOfBounds() {
        val fake = FakeTileEngine(
            loadedMapCount = 1,
            tagByte = 1,
            supportedPredicate = { x, y, z -> z == 12 && x == 2170 && y == 1420 }
        )
        val provider = MapsforgeOfflineTileProvider(engineFactory = { _, _, _, _ -> fake })

        // Before any reload
        assertSame(TileProvider.NO_TILE, provider.getTile(2170, 1420, 12))

        assertEquals(1, provider.reload(listOf(tempFolder.newFile("region.map"))))
        assertEquals(1, provider.installedMapCount)
        assertEquals(1L, provider.revision)

        // Unsupported tile -> NO_TILE without rasterizing
        assertSame(TileProvider.NO_TILE, provider.getTile(10, 10, 12))
        // Invalid coordinate -> NO_TILE without rasterizing
        assertSame(TileProvider.NO_TILE, provider.getTile(-1, 1420, 12))
        assertSame(TileProvider.NO_TILE, provider.getTile(0, 0, 25))
        assertEquals(0, fake.renderCalls.get())

        // Supported tile -> rendered once, cached on repeat (REQ-MAP-051)
        val first = provider.getTile(2170, 1420, 12)
        val second = provider.getTile(2170, 1420, 12)
        assertEquals(256, first.width)
        assertEquals(256, first.height)
        assertArrayEquals(byteArrayOf(1, 12, (2170 and 0xFF).toByte(), (1420 and 0xFF).toByte()), first.data)
        assertArrayEquals(first.data, second.data)
        assertEquals("Second fetch must hit PNG LRU cache without re-rasterizing", 1, fake.renderCalls.get())

        provider.close()
        assertTrue(fake.closed.get())
        assertEquals(0, provider.installedMapCount)
        assertEquals(0, provider.cacheEntryCount())
        assertSame(TileProvider.NO_TILE, provider.getTile(2170, 1420, 12))
    }

    @Test
    fun reload_closesOldEngineEvictsCacheAndBumpsRevision() {
        val engines = mutableListOf<FakeTileEngine>()
        val generationTag = AtomicInteger(1)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null
                else FakeTileEngine(files.size, generationTag.getAndIncrement().toByte()).also { engines.add(it) }
            }
        )

        val mapA = tempFolder.newFile("bavaria.map")
        val mapB = tempFolder.newFile("tyrol.map")

        assertEquals(1, provider.reload(listOf(mapA)))
        val tileV1 = provider.getTile(100, 200, 14)
        assertEquals(1.toByte(), tileV1.data!![0])
        assertEquals(1L, provider.revision)
        assertEquals(1, provider.cacheEntryCount())

        // Hot-swap with two adjacent regional maps
        assertEquals(2, provider.reload(listOf(mapA, mapB), MapsforgeThemes.DEFAULT))
        assertTrue("Previous engine must be closed on reload", engines[0].closed.get())
        assertEquals(2, provider.installedMapCount)
        assertEquals(2L, provider.revision)
        assertEquals("Cache must be evicted on reload", 0, provider.cacheEntryCount())

        val tileV2 = provider.getTile(100, 200, 14)
        assertEquals(2.toByte(), tileV2.data!![0])

        // Hot-swap to empty list falls back cleanly
        assertEquals(0, provider.reload(emptyList()))
        assertTrue(engines[1].closed.get())
        assertEquals(0, provider.installedMapCount)
        assertEquals(3L, provider.revision)
        assertSame(TileProvider.NO_TILE, provider.getTile(100, 200, 14))
        provider.close()
    }

    @Test
    fun concurrentGetTileAndHotSwapReloadAndClose_zeroRacesAndSerializedRenderer() {
        val genCounter = AtomicInteger(1)
        val createdEngines = java.util.Collections.synchronizedList(mutableListOf<FakeTileEngine>())
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null
                else FakeTileEngine(
                    loadedMapCount = files.size,
                    tagByte = genCounter.getAndIncrement().toByte(),
                    yieldOnRender = true
                ).also { createdEngines.add(it) }
            }
        )
        val dummyFile = tempFolder.newFile("alps.map")
        provider.reload(listOf(dummyFile))

        val failure = AtomicReference<Throwable?>(null)
        val stopSignal = AtomicBoolean(false)
        val readersCount = 6
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(readersCount + 1)
        val pool = Executors.newFixedThreadPool(readersCount + 1)

        repeat(readersCount) { readerIdx ->
            pool.submit {
                try {
                    startLatch.await(2, TimeUnit.SECONDS)
                    var iter = 0
                    while (!stopSignal.get()) {
                        val tile = provider.getTile(1000 + (iter % 8), 2000 + readerIdx, 14)
                        if (tile !== TileProvider.NO_TILE) {
                            assertEquals(256, tile.width)
                            assertNotNull(tile.data)
                        }
                        iter++
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        pool.submit {
            try {
                startLatch.await(2, TimeUnit.SECONDS)
                repeat(15) {
                    provider.reload(listOf(dummyFile))
                    Thread.yield()
                }
                provider.close()
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            } finally {
                stopSignal.set(true)
                doneLatch.countDown()
            }
        }

        startLatch.countDown()
        assertTrue("Concurrency stress test timed out", doneLatch.await(15, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertNull("Expected zero exceptions under concurrent getTile/reload/close", failure.get())
        assertTrue("Every created engine must be closed after close()", createdEngines.all { it.closed.get() })
        assertTrue(
            "renderLock must serialize DatabaseRenderer calls (max concurrency <= 1)",
            createdEngines.all { it.maxConcurrentRenders.get() <= 1 }
        )
        assertSame(TileProvider.NO_TILE, provider.getTile(1000, 2000, 14))
    }

    @Test
    fun normalizedUserScaleFactor_cancelsDoubleHiDpiScaling() {
        val pixel8Scale = MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(256, 2.625f)
        assertEquals(1.0f, pixel8Scale * 2.625f, 1e-4f)

        val hidpi512At2x = MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(512, 2.0f)
        assertEquals(1.0f, hidpi512At2x, 1e-4f)
        assertEquals(2.0f, hidpi512At2x * 2.0f, 1e-4f)

        val hidpi512Pixel10 = MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(512, 2.625f)
        assertEquals(2.0f, hidpi512Pixel10 * 2.625f, 1e-4f)

        val hidpi512Scale = MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(512, 3.0f)
        assertEquals(2.0f, hidpi512Scale * 3.0f, 1e-4f)

        assertEquals(1.0f, MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(256, 0f), 1e-4f)
        assertEquals(1.0f, MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(256, Float.NaN), 1e-4f)
    }

    // Linked test specs: TST-MAP-074.1
    @Test
    fun selectTileSize_requiresAllFourHiDpiCapabilitiesAndFallsBackTo256Otherwise() {
        val fourGiB = 4L * 1024L * 1024L * 1024L

        // All 4 conditions satisfied (exact boundary and typical Pixel 10 flagship) -> 512x512
        assertEquals(
            512,
            MapsforgeOfflineTileProvider.selectTileSize(
                density = 2.0f,
                isLowRamDevice = false,
                memoryClassMb = 256,
                totalMemBytes = fourGiB
            )
        )
        assertEquals(
            512,
            MapsforgeOfflineTileProvider.selectTileSize(
                density = 2.625f,
                isLowRamDevice = false,
                memoryClassMb = 512,
                totalMemBytes = 12L * 1024L * 1024L * 1024L
            )
        )

        // Fallback 1: density < 2.0f (or non-finite) -> 256x256
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(1.99f, false, 512, fourGiB * 2))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(1.5f, false, 256, fourGiB * 2))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(Float.NaN, false, 512, fourGiB * 2))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(Float.POSITIVE_INFINITY, false, 512, fourGiB * 2))

        // Fallback 2: isLowRamDevice = true even on HiDPI -> 256x256
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(3.0f, true, 512, fourGiB * 2))

        // Fallback 3: memoryClass < 256 even on HiDPI -> 256x256
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(3.0f, false, 255, fourGiB * 2))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(2.625f, false, 192, fourGiB * 2))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(2.625f, false, 128, fourGiB * 2))

        // Fallback 4: totalMem < 4 GiB even on HiDPI -> 256x256
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(3.0f, false, 256, fourGiB - 1L))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(2.625f, false, 256, 3L * 1024L * 1024L * 1024L))
        assertEquals(256, MapsforgeOfflineTileProvider.selectTileSize(2.625f, false, 256, 0L))
    }

    // Linked test specs: TST-MAP-074.1, TST-STB-027.3
    @Test
    fun computeDynamicCacheBytes_boundsCacheAcrossMemoryClassesAndModes() {
        val mib = 1024 * 1024

        // 256x256 standard mode: strictly <= 16 MiB, lower on constrained/low-RAM devices
        assertEquals(4 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 0, isLowRamDevice = false))
        assertEquals(4 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 64, isLowRamDevice = false))
        assertEquals(8 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 128, isLowRamDevice = false))
        assertEquals(12 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 192, isLowRamDevice = false))
        assertEquals(16 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 256, isLowRamDevice = false))
        assertEquals(16 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 512, isLowRamDevice = false))

        // Low-RAM devices cap <= 8 MiB even with larger memoryClass
        assertEquals(4 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 64, isLowRamDevice = true))
        assertEquals(8 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 128, isLowRamDevice = true))
        assertEquals(8 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(256, 256, isLowRamDevice = true))

        // 512x512 HiDPI mode scales to 24-32 MiB ONLY when !isLowRamDevice && memoryClass >= 256
        assertEquals(24 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 256, isLowRamDevice = false))
        assertEquals(32 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 384, isLowRamDevice = false))
        assertEquals(32 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 512, isLowRamDevice = false))

        // Safety guard: passing tileSize=512 with < 256 MiB or isLowRamDevice NEVER allocates 24-32 MiB
        assertEquals(8 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 128, isLowRamDevice = false))
        assertEquals(12 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 192, isLowRamDevice = false))
        assertEquals(8 * mib, MapsforgeOfflineTileProvider.computeDynamicCacheBytes(512, 256, isLowRamDevice = true))

        // PNG buffer tuning & SDK_INT == 0 fallback config
        assertEquals(16 * 1024, MapsforgeOfflineTileProvider.computePngBufferBytes(256))
        assertEquals(64 * 1024, MapsforgeOfflineTileProvider.computePngBufferBytes(512))
        val jvmFallback = MapsforgeOfflineTileProvider.resolveTileConfig(context = null, sdkInt = 0)
        assertEquals(256, jvmFallback.tileSize)
        assertEquals(16 * mib, jvmFallback.maxCacheBytes)
    }

    // Linked test specs: TST-MAP-074.1, TST-STB-027.3
    @Test
    fun getTile_andTrimMemory_emit512x512HiDpiTilesAndEvictDynamicallyBoundedCache() {
        val observedTileSizes = mutableListOf<Int>()
        val resourceClears = AtomicInteger(0)
        val fake512 = FakeTileEngine(loadedMapCount = 1, tagByte = 0x51)
        val cacheCap = MapsforgeOfflineTileProvider.computeDynamicCacheBytes(
            tileSize = 512,
            memoryClassMb = 256,
            isLowRamDevice = false
        )
        val provider = MapsforgeOfflineTileProvider(
            tileSize = 512,
            maxCacheBytes = cacheCap,
            engineFactory = { _, _, size, _ ->
                observedTileSizes.add(size)
                fake512
            },
            resourceCacheClearer = { resourceClears.incrementAndGet() }
        )

        assertEquals(512, provider.tileSize)
        assertEquals(24 * 1024 * 1024, provider.maxCacheBytes)
        assertEquals(1, provider.reload(listOf(tempFolder.newFile("hidpi.map"))))
        assertEquals(listOf(512), observedTileSizes)

        val first = provider.getTile(2170, 1420, 12)
        val cached = provider.getTile(2170, 1420, 12)
        assertEquals(512, first.width)
        assertEquals(512, first.height)
        assertEquals(512, cached.width)
        assertEquals(512, cached.height)
        assertArrayEquals(first.data, cached.data)
        assertEquals("Cache hit must avoid re-rasterizing 512x512 tile", 1, fake512.renderCalls.get())
        assertEquals(4, provider.cacheSizeBytes())

        // trimMemory() evicts 512x512 tile cache non-blockingly without disturbing active engine
        assertFalse(provider.trimMemory())
        assertEquals(0, resourceClears.get())
        assertEquals(0, provider.cacheSizeBytes())
        assertEquals(0, provider.cacheEntryCount())
        assertTrue(provider.hasActiveEngine())

        // Subsequent fetch re-renders 512x512 tile cleanly
        val postTrim = provider.getTile(2170, 1420, 12)
        assertEquals(512, postTrim.width)
        assertEquals(512, postTrim.height)
        assertEquals(2, fake512.renderCalls.get())
        provider.close()
    }

    @Test
    fun noOpMapsforgeTileCache_holdsZeroMemoryAndNeverThrows() {
        assertFalse(NoOpMapsforgeTileCache.containsKey(null))
        assertNull(NoOpMapsforgeTileCache.get(null))
        assertNull(NoOpMapsforgeTileCache.getImmediately(null))
        assertEquals(0, NoOpMapsforgeTileCache.getCapacity())
        assertEquals(0, NoOpMapsforgeTileCache.getCapacityFirstLevel())
        NoOpMapsforgeTileCache.put(null, null)
        NoOpMapsforgeTileCache.purge()
        NoOpMapsforgeTileCache.destroy()
        NoOpMapsforgeTileCache.setWorkingSet(null)
        NoOpMapsforgeTileCache.addObserver(null)
        NoOpMapsforgeTileCache.removeObserver(null)
    }

    @Test
    fun mapsforgeVectorTileEngine_skipsCorruptAndEmptyMapFilesSafely() {
        val emptyFile = tempFolder.newFile("empty.map")
        val corruptFile = tempFolder.newFile("corrupt.map").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05))
        }
        val missingFile = File(tempFolder.root, "does_not_exist.map")

        val engine = MapsforgeVectorTileEngine.open(
            mapFiles = listOf(emptyFile, corruptFile, missingFile),
            renderTheme = MapsforgeThemes.DEFAULT,
            tileSize = 256,
            textScale = 1.0f
        )
        assertNull("Corrupt/empty/missing files must gracefully yield null engine without throwing", engine)
    }

    // Linked test specs: TST-STB-027, TST-STB-027.3
    @Test
    fun trimMemory_withActiveEngine_evictsTileCacheOnlyAndNeverClearsResourceMemoryCache() {
        val resourceClears = AtomicInteger(0)
        val fakeEngine = FakeTileEngine(loadedMapCount = 1, tagByte = 0x55)
        val provider = MapsforgeOfflineTileProvider(
            maxCacheBytes = 16 * 1024,
            engineFactory = { _, _, _, _ -> fakeEngine },
            resourceCacheClearer = { resourceClears.incrementAndGet() }
        )

        provider.reload(listOf(File("bavaria.map")))
        val firstTile = provider.getTile(100, 200, 14)
        assertEquals(4, firstTile.data?.size ?: 0)
        assertEquals(1, provider.cacheEntryCount())
        assertEquals(4, provider.cacheSizeBytes())
        assertTrue(provider.hasActiveEngine())

        val clearedResources = provider.trimMemory()
        assertFalse("Must NEVER clear Mapsforge RESOURCE_BITMAPS while activeEngine holds RenderThemeFuture", clearedResources)
        assertEquals(0, resourceClears.get())
        assertEquals(0, provider.cacheEntryCount())
        assertEquals(0, provider.cacheSizeBytes())
        assertTrue(provider.hasActiveEngine())
        assertEquals(1, provider.installedMapCount)

        // Live rendering remains fully functional after trimMemory() (zero NO_TILE corruption).
        val postTrimTile = provider.getTile(100, 200, 14)
        assertEquals(4, postTrimTile.data?.size ?: 0)
        assertEquals(2, fakeEngine.renderCalls.get())

        // close() safely clears Mapsforge resource cache after releasing RenderThemeFuture.
        provider.close()
        assertEquals(1, resourceClears.get())
        assertFalse(provider.hasActiveEngine())
    }

    // Linked test specs: TST-STB-027, TST-STB-027.3
    @Test
    fun trimMemory_whenIdleEngine_evictsCacheAndClearsResourceMemoryCacheAtomically() {
        val resourceClears = AtomicInteger(0)
        val provider = MapsforgeOfflineTileProvider(
            maxCacheBytes = 16 * 1024,
            engineFactory = { _, _, _, _ -> null },
            resourceCacheClearer = { resourceClears.incrementAndGet() }
        )

        assertFalse(provider.hasActiveEngine())
        assertEquals(0, provider.installedMapCount)

        val clearedResources = provider.trimMemory()
        assertTrue("Idle provider with zero open maps may safely clear Mapsforge resource cache", clearedResources)
        assertEquals(1, resourceClears.get())
        assertEquals(0, provider.cacheSizeBytes())
    }

    // Linked test specs: TST-STB-027, TST-STB-027.3
    @Test
    fun concurrentTrimMemoryReloadAndGetTile_neverClearsResourceCacheWhileEngineIsLive() {
        val activeEngineLive = java.util.concurrent.atomic.AtomicBoolean(false)
        val clearedWhileLive = java.util.concurrent.atomic.AtomicBoolean(false)
        val provider = MapsforgeOfflineTileProvider(
            maxCacheBytes = 16 * 1024,
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) {
                    activeEngineLive.set(false)
                    null
                } else {
                    activeEngineLive.set(true)
                    FakeTileEngine(loadedMapCount = files.size, tagByte = 0x33)
                }
            },
            resourceCacheClearer = {
                if (activeEngineLive.get()) {
                    clearedWhileLive.set(true)
                }
            }
        )
        val pool = Executors.newFixedThreadPool(3)
        val failure = AtomicReference<Throwable?>(null)
        try {
            val mapFile = listOf(File("region.map"))
            val f1 = pool.submit {
                try {
                    repeat(60) { i ->
                        provider.reload(if (i % 2 == 0) mapFile else emptyList())
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }
            val f2 = pool.submit {
                try {
                    repeat(120) {
                        provider.trimMemory()
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }
            val f3 = pool.submit {
                try {
                    repeat(120) { i ->
                        provider.getTile(100 + (i % 4), 200, 14)
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }
            f1.get(10, TimeUnit.SECONDS)
            f2.get(10, TimeUnit.SECONDS)
            f3.get(10, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
            provider.close()
        }

        assertNull("Zero exceptions expected under concurrent trimMemory/reload/getTile", failure.get())
        assertFalse(
            "resourceCacheClearer must never execute concurrently with an active engine",
            clearedWhileLive.get()
        )
    }

    // Linked test specs: TST-STB-027, TST-STB-027.3
    @Test
    fun trimMemory_returnsImmediatelyAndEvictsTileCacheWhileBackgroundGetTileHoldsReadLock() {
        val enteredRenderLatch = java.util.concurrent.CountDownLatch(1)
        val releaseRenderLatch = java.util.concurrent.CountDownLatch(1)
        val resourceClears = AtomicInteger(0)
        val blockingEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                if (x == 999) {
                    enteredRenderLatch.countDown()
                    releaseRenderLatch.await(10, TimeUnit.SECONDS)
                }
                return byteArrayOf(0x11, 0x22, 0x33, 0x44)
            }
            override fun close() {}
        }
        val provider = MapsforgeOfflineTileProvider(
            maxCacheBytes = 16 * 1024,
            engineFactory = { _, _, _, _ -> blockingEngine },
            resourceCacheClearer = { resourceClears.incrementAndGet() }
        )
        provider.reload(listOf(File("bavaria.map")))

        // Populate tileCache first so we can prove non-blocking eviction while render is blocked.
        val cachedTile = provider.getTile(100, 200, 14)
        assertEquals(4, cachedTile.data?.size ?: 0)
        assertEquals(4, provider.cacheSizeBytes())

        val pool = Executors.newSingleThreadExecutor()
        try {
            val bgFuture = pool.submit<com.google.android.gms.maps.model.Tile> {
                provider.getTile(999, 200, 14)
            }
            assertTrue("Background getTile must enter renderTilePng holding stateLock.readLock()", enteredRenderLatch.await(5, TimeUnit.SECONDS))

            val startNs = System.nanoTime()
            val clearedResources = provider.trimMemory()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)

            assertFalse("Must skip resource cache clear when stateLock is contended", clearedResources)
            assertTrue("trimMemory() must not block Main Thread while getTile holds readLock (took ${elapsedMs}ms)", elapsedMs < 500L)
            assertEquals("tileCache must be evicted immediately without waiting for render lock", 0, provider.cacheSizeBytes())
            assertEquals(0, resourceClears.get())

            releaseRenderLatch.countDown()
            val rendered = bgFuture.get(5, TimeUnit.SECONDS)
            assertEquals(4, rendered.data?.size ?: 0)
        } finally {
            releaseRenderLatch.countDown()
            pool.shutdownNow()
            provider.close()
        }
    }

    @Test
    @Tst("TST-MAP-078.2")
    fun supportsTile_checksEngineWithoutRasterizationAndGuardsInvalidOrClosedState() {
        val renderCalls = AtomicInteger(0)
        val engine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = zoom == 13 && x == 4265 && y == 2991
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                renderCalls.incrementAndGet()
                return byteArrayOf(1, 2, 3, 4)
            }
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) engine else null },
            resourceCacheClearer = {}
        )

        assertFalse("Empty provider must return false", provider.supportsTile(4265, 2991, 13))
        provider.reload(listOf(File("monaco.map")))

        assertTrue(provider.supportsTile(4265, 2991, 13))
        assertFalse(provider.supportsTile(100, 100, 13))
        assertFalse("Out-of-bounds tile must return false", provider.supportsTile(-1, 0, 13))
        assertFalse("Invalid zoom must return false", provider.supportsTile(0, 0, 25))
        assertEquals("supportsTile MUST NOT trigger rasterization", 0, renderCalls.get())

        provider.close()
        assertFalse("Closed provider must return false", provider.supportsTile(4265, 2991, 13))
    }

    @Test
    @Tst("TST-MAP-082.4")
    fun packTileKey_isolatesThemeOrdinalDarkHillshadingAndMutedBitsWithoutCollision() {
        val seen = HashSet<Long>()
        val coords = listOf(Triple(0, 0, 0), Triple(4265, 2991, 14), Triple(131071, 131071, 19))
        for ((x, y, z) in coords) {
            for (themeOrdinal in 0..5) {
                for (isDark in listOf(false, true)) {
                    for (hillshading in listOf(false, true)) {
                        for (isMuted in listOf(false, true)) {
                            val key = MapsforgeOfflineTileProvider.packTileKey(
                                x = x,
                                y = y,
                                zoom = z,
                                isMutedTheme = isMuted,
                                themeOrdinal = themeOrdinal,
                                isDark = isDark,
                                hasHillshading = hillshading
                            )
                            assertTrue(
                                "Collision for z=$z x=$x y=$y theme=$themeOrdinal dark=$isDark hill=$hillshading muted=$isMuted",
                                seen.add(key)
                            )
                        }
                    }
                }
            }
        }
        assertEquals(coords.size * 6 * 2 * 2 * 2, seen.size)
    }

    @Test
    @Tst("TST-MAP-082.4")
    fun getTile_readsStyleKeyAtomicallyWithActiveEngineUnderStateLock() {
        val enteredRender = CountDownLatch(1)
        val releaseRender = CountDownLatch(1)
        val engineA = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                enteredRender.countDown()
                releaseRender.await(5, TimeUnit.SECONDS)
                return byteArrayOf(10, 20, 30, 40)
            }
            override fun close() = Unit
        }
        val engineB = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray = byteArrayOf(99, 98, 97, 96)
            override fun close() = Unit
        }
        var callCount = 0
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null else if (callCount++ == 0) engineA else engineB
            },
            resourceCacheClearer = {}
        )
        val pool = Executors.newFixedThreadPool(2)
        try {
            provider.reload(
                mapFiles = listOf(File("monaco.map")),
                themeOrdinal = OfflineMapRenderTheme.MAPSFORGE_BIKER.ordinal,
                isDark = false
            )
            val firstTileFuture = pool.submit<com.google.android.gms.maps.model.Tile> {
                provider.getTile(4265, 2991, 14)
            }
            assertTrue(enteredRender.await(5, TimeUnit.SECONDS))

            val reloadThread = AtomicReference<Thread?>(null)
            val reloadStarted = CountDownLatch(1)
            val reloadFuture = pool.submit {
                reloadThread.set(Thread.currentThread())
                reloadStarted.countDown()
                provider.reload(
                    mapFiles = listOf(File("monaco.map")),
                    themeOrdinal = OfflineMapRenderTheme.HIKING_TRAIL.ordinal,
                    isDark = true
                )
            }
            assertTrue(reloadStarted.await(5, TimeUnit.SECONDS))
            val waitDeadline = System.currentTimeMillis() + 2_000L
            while (reloadThread.get()?.state == Thread.State.RUNNABLE && System.currentTimeMillis() < waitDeadline) {
                Thread.yield()
            }
            assertTrue(
                "Reload thread should block on stateLock before deadline (state=${reloadThread.get()?.state})",
                reloadThread.get()?.state != Thread.State.RUNNABLE
            )
            releaseRender.countDown()

            val tileA = firstTileFuture.get(5, TimeUnit.SECONDS)
            reloadFuture.get(5, TimeUnit.SECONDS)
            assertEquals(10.toByte(), tileA.data?.get(0))

            // Post-reload getTile MUST NOT get stale bytes cached under engineA's style key
            val tileB = provider.getTile(4265, 2991, 14)
            assertEquals(99.toByte(), tileB.data?.get(0))
        } finally {
            releaseRender.countDown()
            pool.shutdownNow()
            provider.close()
        }
    }

    @Tst("TST-MAP-087.6")
    @Test
    fun vectorTileEngineOpen_closesMultiStoreAndThemeWhenInitThrowsBeforeRenderer_tstMap087_6() {
        val dummyFile = tempFolder.newFile("fd_cleanup.map")
        val mockGraphicFactory = mockk<AndroidGraphicFactory>(relaxed = true)

        // 1. Theme initialization throws before DatabaseRenderer -> multiStore MUST be closed
        val multiStore1 = mockk<MultiMapDataStore>(relaxed = true)
        var threw1 = false
        try {
            MapsforgeVectorTileEngine.openWithDependencies(
                mapFiles = listOf(dummyFile),
                renderTheme = MapsforgeThemes.DEFAULT,
                tileSize = 256,
                textScale = 1f,
                storeOpener = { multiStore1 to 1 },
                graphicFactoryProvider = { mockGraphicFactory },
                themeFutureFactory = { _, _, _ -> throw IllegalStateException("Theme XML parse failed") }
            )
        } catch (expected: IllegalStateException) {
            threw1 = expected.message == "Theme XML parse failed"
        }
        assertTrue("Expected theme init exception to propagate", threw1)
        verify(exactly = 1) { multiStore1.close() }

        // 2. Hillshading initialization throws after themeFuture compiled -> both themeFuture & multiStore cleaned up
        val multiStore2 = mockk<MultiMapDataStore>(relaxed = true)
        val mockThemeFuture = mockk<RenderThemeFuture>(relaxed = true)
        val dummyHills = OfflineHillshadingConfig(
            demDirectory = tempFolder.root,
            isHighQuality = false,
            qualityScale = 1.0,
            demRevision = 1L
        )
        var threw2 = false
        try {
            MapsforgeVectorTileEngine.openWithDependencies(
                mapFiles = listOf(dummyFile),
                renderTheme = MapsforgeThemes.DEFAULT,
                tileSize = 256,
                textScale = 1f,
                hillshadingConfig = dummyHills,
                storeOpener = { multiStore2 to 1 },
                graphicFactoryProvider = { mockGraphicFactory },
                themeFutureFactory = { _, _, _ -> mockThemeFuture },
                hillsConfigFactory = { _, _ -> throw IllegalStateException("Hillshading init failed") }
            )
        } catch (expected: IllegalStateException) {
            threw2 = expected.message == "Hillshading init failed"
        }
        assertTrue("Expected hillshading init exception to propagate", threw2)
        verify(exactly = 1) { mockThemeFuture.decrementRefCount() }
        verify(exactly = 1) { multiStore2.close() }
    }
}
