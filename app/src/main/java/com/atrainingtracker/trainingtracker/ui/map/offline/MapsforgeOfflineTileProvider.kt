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
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.android.gms.maps.model.Tile
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mapsforge.core.graphics.TileBitmap
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.hills.HillsRenderConfig
import org.mapsforge.map.layer.queue.Job
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.common.Observer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Pure-JVM, thread-safe, byte-bounded LRU cache for compressed PNG tile payloads
 * (`REQ-MAP-071.2`, Gate 3 Watchpoint 3).
 *
 * Avoids `android.util.LruCache` so pure-JVM tests execute under `returnDefaultValues = false`
 * without Android framework mocks.
 */
internal class ByteBoundedTileLruCache(
    val maxBytes: Int
) {
    private val map = LinkedHashMap<Long, ByteArray>(64, 0.75f, true)
    private var currentBytes: Int = 0

    init {
        require(maxBytes > 0) { "maxBytes must be positive, was $maxBytes" }
    }

    @Synchronized
    fun get(key: Long): ByteArray? = map[key]

    @Synchronized
    fun put(key: Long, value: ByteArray) {
        val entryBytes = value.size
        if (entryBytes <= 0 || entryBytes > maxBytes) {
            return
        }
        val previous = map.put(key, value)
        if (previous != null) {
            currentBytes -= previous.size
        }
        currentBytes += entryBytes
        trimToSize()
    }

    @Synchronized
    fun evictAll() {
        map.clear()
        currentBytes = 0
    }

    @Synchronized
    fun sizeBytes(): Int = currentBytes

    @Synchronized
    fun entryCount(): Int = map.size

    private fun trimToSize() {
        val iterator = map.entries.iterator()
        while (currentBytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            currentBytes -= eldest.value.size
            iterator.remove()
        }
    }
}

/**
 * Zero-memory no-op [TileCache] for Mapsforge `DatabaseRenderer` (`REQ-MAP-071.2`, Gate 3 Watchpoint 1).
 *
 * Mapsforge `0.25.0` `DatabaseRenderer` invokes `tileCache.containsKey(...)` when `renderLabels = true`,
 * so passing `null` throws a `NullPointerException` inside `executeJob`. This zero-allocation stub
 * prevents NPEs while keeping total tile cache memory strictly bounded by [ByteBoundedTileLruCache].
 */
internal object NoOpMapsforgeTileCache : TileCache {
    override fun containsKey(key: Job?): Boolean = false
    override fun destroy() = Unit
    override fun get(key: Job?): TileBitmap? = null
    override fun getCapacity(): Int = 0
    override fun getCapacityFirstLevel(): Int = 0
    override fun getImmediately(key: Job?): TileBitmap? = null
    override fun purge() = Unit
    override fun put(key: Job?, bitmap: TileBitmap?) = Unit
    override fun setWorkingSet(workingSet: MutableSet<Job>?) = Unit
    override fun addObserver(observer: Observer?) = Unit
    override fun removeObserver(observer: Observer?) = Unit
}

/**
 * Narrow internal rendering engine abstraction enabling deterministic pure-JVM concurrency,
 * cache, and hot-swap tests without live OpenGL or multi-hundred-MB `.map` fixtures.
 */
internal interface OfflineVectorTileEngine : Closeable {
    val loadedMapCount: Int
    fun supportsTile(x: Int, y: Int, zoom: Int): Boolean
    fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray?
}

/**
 * Production Mapsforge `0.25.0` rendering engine backed by
 * `MultiMapDataStore(DataPolicy.RETURN_ALL)`, `DatabaseRenderer(renderLabels = true, cacheLabels = false)`,
 * and `RenderThemeFuture` (`REQ-MAP-071.2`, Gate 3 Watchpoints 1, 2 & 4).
 */
internal class MapsforgeVectorTileEngine private constructor(
    private val multiMapDataStore: MultiMapDataStore,
    private val databaseRenderer: DatabaseRenderer,
    private val renderThemeFuture: RenderThemeFuture,
    private val hillsRenderConfig: HillsRenderConfig?,
    private val displayModel: DisplayModel,
    private val tileSize: Int,
    private val textScale: Float,
    override val loadedMapCount: Int
) : OfflineVectorTileEngine {

    override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
        if (!MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) return false
        val mfTile = org.mapsforge.core.model.Tile(x, y, zoom.toByte(), tileSize)
        return multiMapDataStore.supportsTile(mfTile)
    }

    override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? {
        if (!MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) return null
        val mfTile = org.mapsforge.core.model.Tile(x, y, zoom.toByte(), tileSize)
        val job = RendererJob(
            mfTile,
            multiMapDataStore,
            renderThemeFuture,
            displayModel,
            textScale,
            /* isTransparent = */ false,
            /* labelsOnly = */ false
        )
        val rendered: TileBitmap = databaseRenderer.executeJob(job) ?: return null
        return try {
            val out = ByteArrayOutputStream(MapsforgeOfflineTileProvider.computePngBufferBytes(tileSize))
            rendered.compress(out)
            val bytes = out.toByteArray()
            if (bytes.isNotEmpty()) bytes else null
        } finally {
            rendered.decrementRefCount()
        }
    }

    override fun close() {
        if (hillsRenderConfig != null) {
            try {
                hillsRenderConfig.interruptAndDestroy()
            } catch (t: Throwable) {
                safeLogWarn("Error releasing HillsRenderConfig", t)
            }
        }
        try {
            renderThemeFuture.decrementRefCount()
        } catch (t: Throwable) {
            safeLogWarn("Error releasing RenderThemeFuture", t)
        }
        try {
            multiMapDataStore.close()
        } catch (t: Throwable) {
            safeLogWarn("Error closing MultiMapDataStore", t)
        }
    }

    companion object {
        private const val TAG = "MapsforgeTileEngine"

        /**
         * Opens all valid readable `.map` files into a single [MultiMapDataStore] using
         * [MultiMapDataStore.DataPolicy.RETURN_ALL] for seamless multi-region border stitching.
         * Corrupt or unreadable files are skipped individually without breaking valid siblings.
         * Optionally wires Mapsforge `0.25.0` [HillsRenderConfig] when [hillshadingConfig] is non-null.
         */
        fun open(
            mapFiles: List<File>,
            renderTheme: XmlRenderTheme,
            tileSize: Int,
            textScale: Float,
            hillshadingConfig: OfflineHillshadingConfig? = null
        ): MapsforgeVectorTileEngine? {
            val opened = if (mapFiles.isEmpty()) null else openMultiMapDataStore(mapFiles)
            return opened?.let { (multiStore, openedCount) ->
                val displayModel = DisplayModel().apply {
                    setUserScaleFactor(
                        MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(
                            tileSize = tileSize,
                            deviceScaleFactor = DisplayModel.getDeviceScaleFactor()
                        )
                    )
                    setFixedTileSize(tileSize)
                }
                val graphicFactory = AndroidGraphicFactory.INSTANCE
                val themeFuture = RenderThemeFuture(graphicFactory, renderTheme, displayModel)
                themeFuture.run()

                val hillsRenderConfig = hillshadingConfig?.let {
                    OfflineHillshadingConfigFactory.createHillsRenderConfig(it, graphicFactory)
                }
                val renderer = createDatabaseRendererOrCleanup(
                    multiStore = multiStore,
                    graphicFactory = graphicFactory,
                    hillsRenderConfig = hillsRenderConfig,
                    themeFuture = themeFuture
                )

                MapsforgeVectorTileEngine(
                    multiMapDataStore = multiStore,
                    databaseRenderer = renderer,
                    renderThemeFuture = themeFuture,
                    hillsRenderConfig = hillsRenderConfig,
                    displayModel = displayModel,
                    tileSize = tileSize,
                    textScale = textScale,
                    loadedMapCount = openedCount
                )
            }
        }

        private fun openMultiMapDataStore(mapFiles: List<File>): Pair<MultiMapDataStore, Int>? {
            val multiStore = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
            var openedCount = 0
            for (file in mapFiles) {
                if (!file.isFile || !file.canRead() || file.length() <= 0L) continue
                try {
                    val mapFile = MapFile(file)
                    multiStore.addMapDataStore(mapFile, /* useStartZoomLevel = */ true, /* useStartPosition = */ true)
                    openedCount++
                } catch (t: Throwable) {
                    safeLogWarn("Skipping corrupt or unreadable offline map file: ${file.name}", t)
                }
            }
            if (openedCount == 0) {
                runCatching { multiStore.close() }
                return null
            }
            return multiStore to openedCount
        }

        private fun createDatabaseRendererOrCleanup(
            multiStore: MultiMapDataStore,
            graphicFactory: AndroidGraphicFactory,
            hillsRenderConfig: HillsRenderConfig?,
            themeFuture: RenderThemeFuture
        ): DatabaseRenderer = try {
            DatabaseRenderer(
                multiStore,
                graphicFactory,
                NoOpMapsforgeTileCache,
                /* labelStore = */ null,
                /* renderLabels = */ true,
                /* cacheLabels = */ false,
                /* hillsRenderConfig = */ hillsRenderConfig
            )
        } catch (t: Throwable) {
            runCatching { hillsRenderConfig?.interruptAndDestroy() }
            runCatching { themeFuture.decrementRefCount() }
            runCatching { multiStore.close() }
            throw t
        }

        private fun safeLogWarn(message: String, t: Throwable) {
            try {
                Log.w(TAG, message, t)
            } catch (_: Throwable) {
                // Plain JVM unit test safety
            }
        }
    }
}

/**
 * Thread-safe Google Maps [TileProvider] rendering on-device Mapsforge OpenStreetMap vector `.map`
 * files beneath `ATrainingTrackerMap` overlays (`REQ-MAP-071.2`, `REQ-STB-027.3`).
 *
 * Concurrency & Memory Guarantees:
 * - Capability-gated HiDPI (`512x512 px`) vs standard (`256x256 px`) tile selection protects
 *   older/low-RAM devices while delivering 2x linear sharpness on capable HiDPI hardware.
 * - Dynamically bounded pure-JVM PNG LRU cache (`<= 16 MiB` standard, `<= 8 MiB` on low-RAM,
 *   scaling up to `24–32 MiB` only in `512x512` mode with heap headroom) prevents re-rasterization
 *   across 1-Hz live tracking updates (`REQ-MAP-051`) and viewport revisits.
 * - [ReentrantReadWriteLock] coordinates concurrent Google Maps tile-fetcher threads (read lock)
 *   against atomic [reload] / [close] hot-swaps (write lock) for `ATT-8174` & `ATT-8173`.
 * - [renderLock] serializes `DatabaseRenderer.executeJob` calls and coalesces duplicate tile hits.
 * - Generation fencing prevents stale pre-reload tiles from entering the post-reload cache.
 */
class MapsforgeOfflineTileProvider internal constructor(
    val tileSize: Int = DEFAULT_TILE_SIZE,
    val textScale: Float = DEFAULT_TEXT_SCALE,
    val maxCacheBytes: Int = DEFAULT_MAX_CACHE_BYTES,
    val isMutedTheme: Boolean = false,
    private val engineFactory: (List<File>, XmlRenderTheme, Int, Float) -> OfflineVectorTileEngine?,
    private val resourceCacheClearer: () -> Unit = ::clearAndroidGraphicFactoryResourceCacheSafely,
    private val hillsEngineFactory:
        ((List<File>, XmlRenderTheme, Int, Float, OfflineHillshadingConfig?) -> OfflineVectorTileEngine?)? = null
) : TileProvider, Closeable {

    init {
        require(tileSize >= DEFAULT_TILE_SIZE) {
            "tileSize must be >= $DEFAULT_TILE_SIZE, was $tileSize"
        }
    }

    /** Resolved tile dimensions and byte-bounded LRU capacity for a device's capabilities. */
    data class TileProviderConfig(
        val tileSize: Int,
        val maxCacheBytes: Int
    )

    constructor(
        tileSize: Int = DEFAULT_TILE_SIZE,
        textScale: Float = DEFAULT_TEXT_SCALE,
        maxCacheBytes: Int = DEFAULT_MAX_CACHE_BYTES,
        isMutedTheme: Boolean = false
    ) : this(
        tileSize = tileSize,
        textScale = textScale,
        maxCacheBytes = maxCacheBytes,
        isMutedTheme = isMutedTheme,
        engineFactory = { files, theme, size, scale ->
            MapsforgeVectorTileEngine.open(files, theme, size, scale)
        },
        resourceCacheClearer = ::clearAndroidGraphicFactoryResourceCacheSafely,
        hillsEngineFactory = { files, theme, size, scale, hills ->
            MapsforgeVectorTileEngine.open(files, theme, size, scale, hills)
        }
    )

    private val stateLock = ReentrantReadWriteLock()
    private val renderLock = Any()
    private val tileCache = ByteBoundedTileLruCache(maxCacheBytes)

    private var activeEngine: OfflineVectorTileEngine? = null
    private var activeThemeOrdinal: Int = 0
    private var activeIsDark: Boolean = false
    private var activeHasHillshading: Boolean = false
    private var closed: Boolean = false
    private var generation: Long = 0L

    private val _installedMapCount = MutableStateFlow(0)
    val installedMapCountFlow: StateFlow<Int> = _installedMapCount.asStateFlow()

    private val _revision = MutableStateFlow(0L)
    val revisionFlow: StateFlow<Long> = _revision.asStateFlow()

    val installedMapCount: Int
        get() = _installedMapCount.value

    val revision: Long
        get() = _revision.value

    override fun getTile(x: Int, y: Int, zoom: Int): Tile {
        if (!isValidTileCoordinate(x, y, zoom)) {
            return TileProvider.NO_TILE
        }

        return stateLock.read {
            if (closed) return@read TileProvider.NO_TILE
            val engine = activeEngine ?: return@read TileProvider.NO_TILE
            val currentGen = generation
            val key = packTileKey(
                x = x,
                y = y,
                zoom = zoom,
                isMutedTheme = isMutedTheme,
                themeOrdinal = activeThemeOrdinal,
                isDark = activeIsDark,
                hasHillshading = activeHasHillshading
            )

            tileCache.get(key)?.let { cachedBytes ->
                return@read Tile(tileSize, tileSize, cachedBytes)
            }

            if (!engine.supportsTile(x, y, zoom)) {
                return@read TileProvider.NO_TILE
            }

            synchronized(renderLock) {
                if (closed || generation != currentGen) {
                    return@read TileProvider.NO_TILE
                }
                tileCache.get(key)?.let { coalescedBytes ->
                    return@read Tile(tileSize, tileSize, coalescedBytes)
                }

                val pngBytes = try {
                    engine.renderTilePng(x, y, zoom)
                } catch (t: Throwable) {
                    safeLogWarn("Tile rasterization failed for ($zoom/$x/$y)", t)
                    null
                } ?: return@read TileProvider.NO_TILE

                if (!closed && generation == currentGen) {
                    tileCache.put(key, pngBytes)
                }
                Tile(tileSize, tileSize, pngBytes)
            }
        }
    }

    /**
     * Thread-safely hot-swaps the active `.map` file set and [XmlRenderTheme], closing prior
     * file handles, evicting the tile cache, and bumping [revisionFlow] so mounted `TileOverlay`
     * instances clear Google Maps' internal tile cache (`ATT-8174`, `ATT-8173`).
     *
     * @return The number of valid `.map` files successfully loaded into `MultiMapDataStore`.
     */
    fun reload(
        mapFiles: List<File>,
        renderTheme: XmlRenderTheme = MapsforgeThemes.DEFAULT,
        hillshadingConfig: OfflineHillshadingConfig? = null,
        themeOrdinal: Int = activeThemeOrdinal,
        isDark: Boolean = activeIsDark
    ): Int {
        return stateLock.write {
            if (closed) return@write 0

            val previous = activeEngine
            activeEngine = null
            activeThemeOrdinal = themeOrdinal.coerceIn(0, TILE_KEY_THEME_MASK)
            activeIsDark = isDark
            activeHasHillshading = hillshadingConfig != null && !isMutedTheme
            generation++
            tileCache.evictAll()

            if (previous != null) {
                try {
                    previous.close()
                } catch (t: Throwable) {
                    safeLogWarn("Error closing previous offline tile engine during reload", t)
                }
            }

            val nextEngine = try {
                if (hillsEngineFactory != null) {
                    hillsEngineFactory.invoke(mapFiles, renderTheme, tileSize, textScale, hillshadingConfig)
                } else {
                    engineFactory(mapFiles, renderTheme, tileSize, textScale)
                }
            } catch (t: Throwable) {
                safeLogWarn("Error opening offline tile engine during reload", t)
                null
            }

            activeEngine = nextEngine
            val loadedCount = nextEngine?.loadedMapCount ?: 0
            _installedMapCount.value = loadedCount
            _revision.value = _revision.value + 1L
            loadedCount
        }
    }

    /**
     * Evicts cached PNG tiles from the bounded PNG LRU (`ByteBoundedTileLruCache`) without blocking
     * the Android Main Thread, without closing open `.map` handles, and without breaking singleton
     * identity (`REQ-STB-027.3`).
     *
     * Calls `tileCache.evictAll()` immediately (O(1), internally synchronized, never contends on
     * `stateLock` or `renderLock`). Attempts non-blocking `stateLock.writeLock().tryLock()` to
     * check whether the engine is idle (`activeEngine == null && installedMapCount == 0`); if
     * acquired while idle, clears Mapsforge resource bitmaps atomically, and if any background
     * `getTile()`/`reload()` holds `stateLock`, skips idle resource-cache clearing instead of
     * blocking Main Thread `onTrimMemory()`/`onLowMemory()`.
     *
     * Strictly NEVER invokes `AndroidGraphicFactory.clearResourceMemoryCache()` while an
     * [activeEngine] holds a live `RenderThemeFuture`.
     *
     * @return `true` iff Mapsforge resource memory cache was also cleared (idle engine only).
     */
    fun trimMemory(): Boolean {
        tileCache.evictAll()
        val writeLock = stateLock.writeLock()
        if (!writeLock.tryLock()) {
            return false
        }
        return try {
            if (activeEngine == null && _installedMapCount.value == 0) {
                resourceCacheClearer()
                true
            } else {
                false
            }
        } finally {
            writeLock.unlock()
        }
    }

    /**
     * Thread-safely closes open `.map` handles and clears the bounded PNG cache. Subsequent
     * [getTile] calls return [TileProvider.NO_TILE].
     */
    override fun close() {
        stateLock.write {
            if (closed) return@write
            closed = true
            generation++
            tileCache.evictAll()

            val previous = activeEngine
            activeEngine = null
            _installedMapCount.value = 0

            if (previous != null) {
                try {
                    previous.close()
                } catch (t: Throwable) {
                    safeLogWarn("Error closing offline tile engine", t)
                }
            }
            // Safe post-close cleanup: activeEngine is null and RenderThemeFuture has been released.
            resourceCacheClearer()
        }
    }

    internal fun hasActiveEngine(): Boolean = stateLock.read { activeEngine != null }

    /**
     * Returns `true` iff the active Mapsforge engine supports the Web Mercator tile ([x], [y],
     * [zoom]) without triggering rasterization (`REQ-MAP-078.2`). Safe to call from any thread;
     * returns `false` when closed, empty, or given out-of-bounds tile coordinates.
     */
    fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
        if (!isValidTileCoordinate(x, y, zoom)) return false
        return stateLock.read {
            if (closed) return@read false
            activeEngine?.supportsTile(x, y, zoom) == true
        }
    }

    /**
     * Returns `true` iff the active Mapsforge engine supports the Web Mercator tile covering
     * ([lat], [lon]) at [zoom] (`REQ-MAP-071.6`). Safe to call from any thread; returns `false`
     * when closed, empty, or given invalid coordinates.
     */
    fun supportsCoordinates(
        lat: Double,
        lon: Double,
        zoom: Int = DEFAULT_COORDINATE_CHECK_ZOOM
    ): Boolean {
        val (x, y) = latLonToTileXY(lat, lon, zoom) ?: return false
        return supportsTile(x, y, zoom)
    }

    internal fun cacheSizeBytes(): Int = tileCache.sizeBytes()

    internal fun cacheEntryCount(): Int = tileCache.entryCount()

    companion object {
        private const val TAG = "MapsforgeTileProvider"

        const val DEFAULT_TILE_SIZE: Int = 256
        const val HIDPI_TILE_SIZE: Int = 512
        const val HIDPI_MIN_DENSITY: Float = 2.0f
        const val HIDPI_MIN_MEMORY_CLASS_MB: Int = 256
        const val HIDPI_MIN_TOTAL_RAM_BYTES: Long = 4L * 1024L * 1024L * 1024L

        const val DEFAULT_TEXT_SCALE: Float = 1.0f
        const val MIN_CACHE_BYTES: Int = 4 * 1024 * 1024 // 4 MiB floor
        const val LOW_RAM_MAX_CACHE_BYTES: Int = 8 * 1024 * 1024 // 8 MiB ceiling for low-RAM devices
        const val MUTED_MAX_CACHE_BYTES: Int = 8 * 1024 * 1024 // 8 MiB ceiling for muted Period/Heatmap provider
        const val DEFAULT_MAX_CACHE_BYTES: Int = 16 * 1024 * 1024 // 16 MiB ceiling for 256x256 mode
        const val HIDPI_MIN_CACHE_BYTES: Int = 24 * 1024 * 1024 // 24 MiB floor for 512x512 HiDPI mode
        const val HIDPI_MAX_CACHE_BYTES: Int = 32 * 1024 * 1024 // 32 MiB ceiling for 512x512 HiDPI mode

        private const val TILE_KEY_HILLSHADING_SHIFT: Int = 62
        private const val TILE_KEY_DARK_SHIFT: Int = 61
        private const val TILE_KEY_THEME_SHIFT: Int = 57
        private const val TILE_KEY_THEME_MASK: Int = 0xF
        private const val TILE_KEY_MUTED_SHIFT: Int = 56
        private const val TILE_KEY_ZOOM_SHIFT: Int = 48
        private const val TILE_KEY_X_SHIFT: Int = 24

        const val DEFAULT_PNG_BUFFER_BYTES: Int = 16 * 1024
        const val HIDPI_PNG_BUFFER_BYTES: Int = 64 * 1024

        private const val BYTES_PER_MIB: Long = 1024L * 1024L
        private const val STANDARD_CACHE_MEMORY_NUMERATOR: Long = 1L
        private const val STANDARD_CACHE_MEMORY_DENOMINATOR: Long = 16L
        private const val HIDPI_CACHE_MEMORY_NUMERATOR: Long = 3L
        private const val HIDPI_CACHE_MEMORY_DENOMINATOR: Long = 32L

        const val MIN_ZOOM: Int = 0
        const val MAX_ZOOM: Int = 22
        const val DEFAULT_COORDINATE_CHECK_ZOOM: Int = 12
        private const val MAX_WEB_MERCATOR_LAT: Double = 85.05112878
        private const val MIN_WGS84_LAT: Double = -90.0
        private const val MAX_WGS84_LAT: Double = 90.0
        private const val MIN_WGS84_LON: Double = -180.0
        private const val MAX_WGS84_LON: Double = 180.0
        private const val LON_SPAN_DEGREES: Double = 360.0

        /**
         * Converts WGS84 ([lat], [lon]) to Web Mercator `(x, y)` tile coordinates at [zoom], or
         * returns `null` when coordinates or zoom are out of bounds.
         */
        @JvmStatic
        fun latLonToTileXY(
            lat: Double,
            lon: Double,
            zoom: Int = DEFAULT_COORDINATE_CHECK_ZOOM
        ): Pair<Int, Int>? {
            val isFiniteCoord = lat.isFinite() && lon.isFinite()
            val isWgs84Coord = lat in MIN_WGS84_LAT..MAX_WGS84_LAT &&
                lon in MIN_WGS84_LON..MAX_WGS84_LON
            if (zoom !in MIN_ZOOM..MAX_ZOOM || !isFiniteCoord || !isWgs84Coord) {
                return null
            }
            val clampedLat = lat.coerceIn(-MAX_WEB_MERCATOR_LAT, MAX_WEB_MERCATOR_LAT)
            val n = (1 shl zoom).toDouble()
            val x = (((lon - MIN_WGS84_LON) / LON_SPAN_DEGREES) * n).toInt().coerceIn(0, (1 shl zoom) - 1)
            val latRad = Math.toRadians(clampedLat)
            val mercY = (1.0 - kotlin.math.ln(kotlin.math.tan(latRad) + 1.0 / kotlin.math.cos(latRad)) / Math.PI) / 2.0
            val y = (mercY * n).toInt().coerceIn(0, (1 shl zoom) - 1)
            return x to y
        }

        /**
         * Selects `512x512 px` HiDPI tiles **only** when all four device-capability gates hold:
         * `density >= 2.0f`, `!isLowRamDevice`, `memoryClassMb >= 256`, and `totalMemBytes >= 4 GiB`.
         * Falls back cleanly to `256x256 px` on any constrained, low-RAM, or lower-density device.
         */
        @JvmStatic
        fun selectTileSize(
            density: Float,
            isLowRamDevice: Boolean,
            memoryClassMb: Int,
            totalMemBytes: Long
        ): Int {
            val hasHiDpiDensity = density.isFinite() && density >= HIDPI_MIN_DENSITY
            val hasHiDpiMemory = !isLowRamDevice &&
                memoryClassMb >= HIDPI_MIN_MEMORY_CLASS_MB &&
                totalMemBytes >= HIDPI_MIN_TOTAL_RAM_BYTES
            return if (hasHiDpiDensity && hasHiDpiMemory) HIDPI_TILE_SIZE else DEFAULT_TILE_SIZE
        }

        /**
         * Computes a safe byte-bounded [ByteBoundedTileLruCache] capacity relative to
         * `ActivityManager.memoryClass` (`REQ-STB-027.3`):
         * - `256x256` mode (or `isLowRamDevice` / `memoryClassMb < 256`): `6.25%` of `memoryClass`,
         *   clamped to `[4 MiB, 8 MiB]` on `isLowRamDevice` and `[4 MiB, 16 MiB]` otherwise.
         * - `512x512` mode with `!isLowRamDevice && memoryClassMb >= 256`: `9.375%` (`3/32`) of
         *   `memoryClass`, clamped to `[24 MiB, 32 MiB]`.
         */
        @JvmStatic
        fun computeDynamicCacheBytes(
            tileSize: Int,
            memoryClassMb: Int,
            isLowRamDevice: Boolean
        ): Int {
            val safeMemoryClassMb = memoryClassMb.coerceAtLeast(0).toLong()
            val memoryClassBytes = safeMemoryClassMb * BYTES_PER_MIB

            if (tileSize >= HIDPI_TILE_SIZE && !isLowRamDevice && memoryClassMb >= HIDPI_MIN_MEMORY_CLASS_MB) {
                val scaled = (memoryClassBytes * HIDPI_CACHE_MEMORY_NUMERATOR) / HIDPI_CACHE_MEMORY_DENOMINATOR
                return scaled.coerceIn(HIDPI_MIN_CACHE_BYTES.toLong(), HIDPI_MAX_CACHE_BYTES.toLong()).toInt()
            }

            val standard = (memoryClassBytes * STANDARD_CACHE_MEMORY_NUMERATOR) / STANDARD_CACHE_MEMORY_DENOMINATOR
            val maxStandard = if (isLowRamDevice) LOW_RAM_MAX_CACHE_BYTES.toLong() else DEFAULT_MAX_CACHE_BYTES.toLong()
            return standard.coerceIn(MIN_CACHE_BYTES.toLong(), maxStandard).toInt()
        }

        /**
         * Returns the initial `ByteArrayOutputStream` buffer capacity tuned for [tileSize]
         * (`64 KiB` for `512x512` HiDPI tiles, `16 KiB` for `256x256` standard tiles).
         */
        @JvmStatic
        fun computePngBufferBytes(tileSize: Int): Int =
            if (tileSize >= HIDPI_TILE_SIZE) HIDPI_PNG_BUFFER_BYTES else DEFAULT_PNG_BUFFER_BYTES

        /**
         * Resolves capability-gated [TileProviderConfig] from Android [Context] display & memory
         * metrics, falling back safely to `256x256` / `16 MiB` (or `8 MiB` when [isMutedTheme] is
         * `true`) when `context == null` or `sdkInt <= 0`.
         *
         * When [isMutedTheme] is `true`, delegates cache sizing to [computeMutedCacheBytes] so
         * low-RAM / `< 256 MB` devices enforce the strict `4 MiB` muted LRU ceiling (`REQ-STB-027.3`,
         * `ATT-10033`).
         */
        @JvmStatic
        @JvmOverloads
        fun resolveTileConfig(
            context: Context?,
            sdkInt: Int = Build.VERSION.SDK_INT,
            isMutedTheme: Boolean = false
        ): TileProviderConfig {
            val activityManager = if (context != null && sdkInt > 0) {
                runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
            } else {
                null
            }
            if (context == null || sdkInt <= 0 || activityManager == null) {
                return TileProviderConfig(
                    tileSize = DEFAULT_TILE_SIZE,
                    maxCacheBytes = if (isMutedTheme) MUTED_MAX_CACHE_BYTES else DEFAULT_MAX_CACHE_BYTES
                )
            }
            val density = runCatching { context.resources?.displayMetrics?.density }.getOrNull() ?: 1.0f
            val isLowRam = runCatching { activityManager.isLowRamDevice }.getOrDefault(true)
            val memoryClassMb = runCatching { activityManager.memoryClass }.getOrDefault(0)
            val totalMemBytes = runCatching {
                ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }.totalMem
            }.getOrDefault(0L)

            val tileSize = selectTileSize(
                density = density,
                isLowRamDevice = isLowRam,
                memoryClassMb = memoryClassMb,
                totalMemBytes = totalMemBytes
            )
            val maxCacheBytes = if (isMutedTheme) {
                computeMutedCacheBytes(
                    memoryClassMb = memoryClassMb,
                    isLowRamDevice = isLowRam
                )
            } else {
                computeDynamicCacheBytes(
                    tileSize = tileSize,
                    memoryClassMb = memoryClassMb,
                    isLowRamDevice = isLowRam
                )
            }
            return TileProviderConfig(tileSize = tileSize, maxCacheBytes = maxCacheBytes)
        }

        /**
         * Normalizes Mapsforge's `userScaleFactor` against `DisplayModel.getDeviceScaleFactor()` so
         * `effectiveScaleFactor = deviceScaleFactor * userScaleFactor == tileSize / 256f`.
         *
         * Prevents Google Maps `TileOverlay` (which already scales tiles to `256 dp`) from double-
         * scaling Mapsforge labels and road strokes on HiDPI displays (`deviceScaleFactor > 1f`).
         */
        @JvmStatic
        fun computeNormalizedUserScaleFactor(tileSize: Int, deviceScaleFactor: Float): Float {
            val safeTileSize = tileSize.coerceAtLeast(DEFAULT_TILE_SIZE)
            val safeDeviceScale = if (deviceScaleFactor.isFinite() && deviceScaleFactor > 0.1f) {
                deviceScaleFactor
            } else {
                1.0f
            }
            return (safeTileSize.toFloat() / DEFAULT_TILE_SIZE.toFloat()) / safeDeviceScale
        }

        /**
         * Validates tile coordinates against Web Mercator bounds `[0, 2^zoom)` and supported zoom
         * range `0..22` before bit-packing or instantiating Mapsforge `Tile` (Gate 3 Watchpoint 4).
         */
        @JvmStatic
        fun isValidTileCoordinate(x: Int, y: Int, zoom: Int): Boolean {
            if (zoom !in MIN_ZOOM..MAX_ZOOM) return false
            val limit = 1 shl zoom
            return x in 0 until limit && y in 0 until limit
        }

        /**
         * Computes a compact byte-bounded PNG LRU capacity for the secondary muted Period/Heatmap
         * provider (`4 MiB` on low-RAM / `memoryClass < 256`, `8 MiB` otherwise; `REQ-STB-027.3`,
         * `ATT-10033`).
         */
        @JvmStatic
        fun computeMutedCacheBytes(
            memoryClassMb: Int,
            isLowRamDevice: Boolean
        ): Int = if (!isLowRamDevice && memoryClassMb >= HIDPI_MIN_MEMORY_CLASS_MB) {
            MUTED_MAX_CACHE_BYTES
        } else {
            MIN_CACHE_BYTES
        }

        /**
         * Packs validated `(x, y, zoom)` and style namespace bits into a collision-free `Long` cache
         * key (zero String allocation per tile lookup; bit `56` = [isMutedTheme], bits `57..60` =
         * [themeOrdinal] `0..15`, bit `61` = [isDark], bit `62` = [hasHillshading]; `ATT-10033`,
         * `REQ-MAP-082.4`).
         */
        @JvmStatic
        @JvmOverloads
        fun packTileKey(
            x: Int,
            y: Int,
            zoom: Int,
            isMutedTheme: Boolean = false,
            themeOrdinal: Int = 0,
            isDark: Boolean = false,
            hasHillshading: Boolean = false
        ): Long {
            val mutedBit = if (isMutedTheme) 1L shl TILE_KEY_MUTED_SHIFT else 0L
            val themeBits = themeOrdinal.coerceIn(0, TILE_KEY_THEME_MASK).toLong() shl TILE_KEY_THEME_SHIFT
            val darkBit = if (isDark) 1L shl TILE_KEY_DARK_SHIFT else 0L
            val hillsBit = if (hasHillshading) 1L shl TILE_KEY_HILLSHADING_SHIFT else 0L
            return mutedBit or
                themeBits or
                darkBit or
                hillsBit or
                (zoom.toLong() shl TILE_KEY_ZOOM_SHIFT) or
                (x.toLong() shl TILE_KEY_X_SHIFT) or
                y.toLong()
        }

        private fun clearAndroidGraphicFactoryResourceCacheSafely() {
            if (!OfflineMapGraphicInitializer.isInitialized()) return
            try {
                AndroidGraphicFactory.clearResourceMemoryCache()
            } catch (t: Throwable) {
                safeLogWarn("Failed to clear Mapsforge resource memory cache", t)
            }
        }

        private fun safeLogWarn(message: String, t: Throwable) {
            try {
                Log.w(TAG, message, t)
            } catch (_: Throwable) {
                // Plain JVM unit test safety
            }
        }
    }
}
