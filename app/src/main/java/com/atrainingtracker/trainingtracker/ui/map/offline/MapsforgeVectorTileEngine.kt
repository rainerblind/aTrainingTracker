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

import android.util.Log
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
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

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
    private val map = LinkedHashMap<Long, ByteArray>(INITIAL_CAPACITY, LOAD_FACTOR, true)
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

    private companion object {
        const val INITIAL_CAPACITY = 64
        const val LOAD_FACTOR = 0.75f
    }
}

/**
 * Zero-memory no-op [TileCache] for Mapsforge `DatabaseRenderer` (`REQ-MAP-071.2`, Gate 3 Watchpoint 1).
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
 * Opaque borrowed render-theme handle returned by [OfflineVectorTileEngine.borrowRenderTheme].
 * Callers MUST close the handle in a `finally` block so reference counts are released cleanly.
 */
internal interface BorrowedRenderThemeHandle : Closeable

private object NoOpBorrowedRenderThemeHandle : BorrowedRenderThemeHandle {
    override fun close() = Unit
}

/**
 * Narrow internal rendering engine abstraction enabling deterministic pure-JVM concurrency,
 * cache, and hot-swap tests without live OpenGL or multi-hundred-MB `.map` fixtures.
 */
internal interface OfflineVectorTileEngine : Closeable {
    val loadedMapCount: Int
    fun supportsTile(x: Int, y: Int, zoom: Int): Boolean
    fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray?

    fun borrowRenderTheme(
        themeKey: String,
        xmlRenderThemeProvider: () -> XmlRenderTheme
    ): BorrowedRenderThemeHandle? = NoOpBorrowedRenderThemeHandle

    fun renderTilePngWithBorrowedTheme(
        x: Int,
        y: Int,
        zoom: Int,
        themeKey: String,
        themeHandle: BorrowedRenderThemeHandle
    ): ByteArray? = renderTilePng(x, y, zoom)

    fun evictSecondaryRenderThemes(): Int = 0
    fun retainedSecondaryRenderThemeCount(): Int = 0
}

/**
 * Production Mapsforge `0.25.0` rendering engine backed by
 * `MultiMapDataStore(DataPolicy.RETURN_ALL)`, `DatabaseRenderer(renderLabels = true, cacheLabels = false)`,
 * primary `RenderThemeFuture`, and a bounded secondary [BoundedRenderThemePool] for multi-theme
 * preview cards (`REQ-MAP-071.2`, `REQ-MAP-085.3`, Gate 3 Watchpoints 1, 2 & 4).
 */
internal class MapsforgeVectorTileEngine private constructor(
    private val multiMapDataStore: MultiMapDataStore,
    private val databaseRenderer: DatabaseRenderer,
    private val renderThemeFuture: RenderThemeFuture,
    private val config: EngineConfig,
    override val loadedMapCount: Int
) : OfflineVectorTileEngine {

    private data class EngineConfig(
        val primaryThemeKey: String?,
        val hillsRenderConfig: HillsRenderConfig?,
        val displayModel: DisplayModel,
        val tileSize: Int,
        val textScale: Float,
        val maxSecondaryThemes: Int
    )

    private val secondaryThemePool = BoundedRenderThemePool<RenderThemeFuture>(
        maxEntries = config.maxSecondaryThemes.coerceAtLeast(1),
        onAcquireRef = { it.incrementRefCount() },
        onReleaseRef = { theme ->
            runCatching { theme.decrementRefCount() }
                .onFailure { t -> safeLogWarn("Error releasing secondary RenderThemeFuture", t) }
        }
    )

    private object PrimaryBorrowedRenderThemeHandle : BorrowedRenderThemeHandle {
        override fun close() = Unit
    }

    private class SecondaryBorrowedRenderThemeHandle(
        val themeFuture: RenderThemeFuture,
        private val pool: BoundedRenderThemePool<RenderThemeFuture>
    ) : BorrowedRenderThemeHandle {
        private val released = AtomicBoolean(false)

        override fun close() {
            if (released.compareAndSet(false, true)) {
                pool.releaseBorrowed(themeFuture)
            }
        }
    }

    override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
        if (!MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) return false
        val mfTile = org.mapsforge.core.model.Tile(x, y, zoom.toByte(), config.tileSize)
        return multiMapDataStore.supportsTile(mfTile)
    }

    override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? =
        renderWithThemeFuture(x, y, zoom, renderThemeFuture)

    override fun borrowRenderTheme(
        themeKey: String,
        xmlRenderThemeProvider: () -> XmlRenderTheme
    ): BorrowedRenderThemeHandle? =
        if (config.primaryThemeKey != null && themeKey == config.primaryThemeKey) {
            PrimaryBorrowedRenderThemeHandle
        } else {
            val borrowed = secondaryThemePool.borrowOrCreate(themeKey) {
                val xmlTheme = xmlRenderThemeProvider()
                RenderThemeFuture(AndroidGraphicFactory.INSTANCE, xmlTheme, config.displayModel).apply { run() }
            }
            borrowed?.let { SecondaryBorrowedRenderThemeHandle(it, secondaryThemePool) }
        }

    override fun renderTilePngWithBorrowedTheme(
        x: Int,
        y: Int,
        zoom: Int,
        themeKey: String,
        themeHandle: BorrowedRenderThemeHandle
    ): ByteArray? = when {
        !MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom) -> null
        themeHandle === PrimaryBorrowedRenderThemeHandle ->
            renderWithThemeFuture(x, y, zoom, renderThemeFuture)
        themeHandle is SecondaryBorrowedRenderThemeHandle ->
            renderWithThemeFuture(x, y, zoom, themeHandle.themeFuture)
        else -> null
    }

    override fun evictSecondaryRenderThemes(): Int = secondaryThemePool.evictAll()

    override fun retainedSecondaryRenderThemeCount(): Int = secondaryThemePool.size()

    private fun renderWithThemeFuture(
        x: Int,
        y: Int,
        zoom: Int,
        themeFuture: RenderThemeFuture
    ): ByteArray? {
        val rendered: TileBitmap? = if (MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) {
            val mfTile = org.mapsforge.core.model.Tile(x, y, zoom.toByte(), config.tileSize)
            val job = RendererJob(
                mfTile,
                multiMapDataStore,
                themeFuture,
                config.displayModel,
                config.textScale,
                /* isTransparent = */ false,
                /* labelsOnly = */ false
            )
            databaseRenderer.executeJob(job)
        } else {
            null
        }
        return if (rendered == null) {
            null
        } else {
            try {
                val out = ByteArrayOutputStream(MapsforgeOfflineTileProvider.computePngBufferBytes(config.tileSize))
                rendered.compress(out)
                out.toByteArray().takeIf { it.isNotEmpty() }
            } finally {
                rendered.decrementRefCount()
            }
        }
    }

    override fun close() {
        secondaryThemePool.close()
        config.hillsRenderConfig?.let { hillsConfig ->
            runCatching { hillsConfig.interruptAndDestroy() }
                .onFailure { t -> safeLogWarn("Error releasing HillsRenderConfig", t) }
        }
        runCatching { renderThemeFuture.decrementRefCount() }
            .onFailure { t -> safeLogWarn("Error releasing RenderThemeFuture", t) }
        runCatching { multiMapDataStore.close() }
            .onFailure { t -> safeLogWarn("Error closing MultiMapDataStore", t) }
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
            hillshadingConfig: OfflineHillshadingConfig? = null,
            primaryThemeKey: String? = null,
            maxSecondaryThemes: Int = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES
        ): MapsforgeVectorTileEngine? = openWithDependencies(
            mapFiles = mapFiles,
            renderTheme = renderTheme,
            tileSize = tileSize,
            textScale = textScale,
            hillshadingConfig = hillshadingConfig,
            primaryThemeKey = primaryThemeKey,
            maxSecondaryThemes = maxSecondaryThemes
        )

        private data class OpenEngineSpec(
            val renderTheme: XmlRenderTheme,
            val tileSize: Int,
            val textScale: Float,
            val hillshadingConfig: OfflineHillshadingConfig?,
            val primaryThemeKey: String?,
            val maxSecondaryThemes: Int,
            val graphicFactoryProvider: () -> AndroidGraphicFactory,
            val themeFutureFactory: (AndroidGraphicFactory, XmlRenderTheme, DisplayModel) -> RenderThemeFuture,
            val hillsConfigFactory: (OfflineHillshadingConfig, AndroidGraphicFactory) -> HillsRenderConfig?
        )

        internal fun openWithDependencies(
            mapFiles: List<File>,
            renderTheme: XmlRenderTheme,
            tileSize: Int,
            textScale: Float,
            hillshadingConfig: OfflineHillshadingConfig? = null,
            primaryThemeKey: String? = null,
            maxSecondaryThemes: Int = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES,
            storeOpener: (List<File>) -> Pair<MultiMapDataStore, Int>? = ::openMultiMapDataStore,
            graphicFactoryProvider: () -> AndroidGraphicFactory = { AndroidGraphicFactory.INSTANCE },
            themeFutureFactory: (AndroidGraphicFactory, XmlRenderTheme, DisplayModel) -> RenderThemeFuture =
                { gf, xml, dm -> RenderThemeFuture(gf, xml, dm).apply { run() } },
            hillsConfigFactory: (OfflineHillshadingConfig, AndroidGraphicFactory) -> HillsRenderConfig? = { cfg, gf ->
                OfflineHillshadingConfigFactory.createHillsRenderConfig(cfg, gf)
            }
        ): MapsforgeVectorTileEngine? {
            val opened = if (mapFiles.isEmpty()) null else storeOpener(mapFiles)
            val spec = OpenEngineSpec(
                renderTheme = renderTheme,
                tileSize = tileSize,
                textScale = textScale,
                hillshadingConfig = hillshadingConfig,
                primaryThemeKey = primaryThemeKey,
                maxSecondaryThemes = maxSecondaryThemes,
                graphicFactoryProvider = graphicFactoryProvider,
                themeFutureFactory = themeFutureFactory,
                hillsConfigFactory = hillsConfigFactory
            )
            return opened?.let { (multiStore, openedCount) ->
                buildEngineOrCleanup(multiStore, openedCount, spec)
            }
        }

        private fun buildEngineOrCleanup(
            multiStore: MultiMapDataStore,
            openedCount: Int,
            spec: OpenEngineSpec
        ): MapsforgeVectorTileEngine {
            var themeFuture: RenderThemeFuture? = null
            var hillsRenderConfig: HillsRenderConfig? = null
            return runCatching {
                val displayModel = DisplayModel().apply {
                    setUserScaleFactor(
                        MapsforgeOfflineTileProvider.computeNormalizedUserScaleFactor(
                            tileSize = spec.tileSize,
                            deviceScaleFactor = DisplayModel.getDeviceScaleFactor()
                        )
                    )
                    setFixedTileSize(spec.tileSize)
                }
                val graphicFactory = spec.graphicFactoryProvider()
                val compiledTheme = spec.themeFutureFactory(graphicFactory, spec.renderTheme, displayModel)
                themeFuture = compiledTheme
                val resolvedHills = spec.hillshadingConfig?.let { spec.hillsConfigFactory(it, graphicFactory) }
                hillsRenderConfig = resolvedHills
                val renderer = DatabaseRenderer(
                    multiStore,
                    graphicFactory,
                    NoOpMapsforgeTileCache,
                    /* labelStore = */ null,
                    /* renderLabels = */ true,
                    /* cacheLabels = */ false,
                    /* hillsRenderConfig = */ resolvedHills
                )
                MapsforgeVectorTileEngine(
                    multiMapDataStore = multiStore,
                    databaseRenderer = renderer,
                    renderThemeFuture = compiledTheme,
                    config = EngineConfig(
                        primaryThemeKey = spec.primaryThemeKey,
                        hillsRenderConfig = resolvedHills,
                        displayModel = displayModel,
                        tileSize = spec.tileSize,
                        textScale = spec.textScale,
                        maxSecondaryThemes = spec.maxSecondaryThemes
                    ),
                    loadedMapCount = openedCount
                )
            }.getOrElse { t ->
                runCatching { hillsRenderConfig?.interruptAndDestroy() }
                runCatching { themeFuture?.decrementRefCount() }
                runCatching { multiStore.close() }
                throw t
            }
        }

        private fun openMultiMapDataStore(mapFiles: List<File>): Pair<MultiMapDataStore, Int>? {
            val multiStore = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
            var openedCount = 0
            for (file in mapFiles) {
                if (!file.isFile || !file.canRead() || file.length() <= 0L) continue
                runCatching {
                    val mapFile = MapFile(file)
                    multiStore.addMapDataStore(mapFile, /* useStartZoomLevel = */ true, /* useStartPosition = */ true)
                    openedCount++
                }.onFailure { t ->
                    safeLogWarn("Skipping corrupt or unreadable offline map file: ${file.name}", t)
                }
            }
            return if (openedCount == 0) {
                runCatching { multiStore.close() }
                null
            } else {
                multiStore to openedCount
            }
        }

        private fun safeLogWarn(message: String, t: Throwable) {
            runCatching { Log.w(TAG, message, t) }
        }
    }
}
