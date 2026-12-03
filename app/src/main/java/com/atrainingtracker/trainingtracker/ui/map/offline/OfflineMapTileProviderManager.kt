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

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File

/**
 * Process-wide singleton coordinator for the shared [MapsforgeOfflineTileProvider] (`REQ-MAP-071.2`,
 * `REQ-MAP-071.4`, `REQ-MAP-051`).
 *
 * Ensures:
 * 1. All `ATrainingTrackerMap` surfaces share one referentially stable (`===`) tile provider and
 *    one capability-gated, memory-bounded PNG LRU cache (`<= 16 MiB` standard, `<= 8 MiB` low-RAM,
 *    `24–32 MiB` only in `512x512` HiDPI mode) across 1-Hz live tracking updates.
 * 2. Zero background coroutines or `AndroidGraphicFactory.INSTANCE` accesses occur on plain-JVM /
 *    mocked contexts or when zero `.map` files are installed (Gate 3 Watchpoint 6).
 * 3. `ATT-8174` (map download/delete) and `ATT-8173` (theme switch) can hot-swap `.map` files and
 *    render themes atomically via [reload].
 */
object OfflineMapTileProviderManager {
    @Volatile
    private var providerInstance: MapsforgeOfflineTileProvider? = null

    @Volatile
    private var initialScanCompleted: Boolean = false

    @Volatile
    private var lastObservedDarkMode: Boolean = false

    private val _activeThemeKeyFlow = MutableStateFlow<String?>(null)
    val activeThemeKeyFlow: StateFlow<String?> = _activeThemeKeyFlow.asStateFlow()

    private val _installedBoundsFlow = MutableStateFlow<List<OfflineMapBounds>>(emptyList())
    val installedBoundsFlow: StateFlow<List<OfflineMapBounds>> = _installedBoundsFlow.asStateFlow()

    /**
     * Returns the process-wide referentially stable [MapsforgeOfflineTileProvider].
     *
     * On first call on Android (`sdkInt > 0`), performs a lightweight directory scan of
     * [OfflineMapStorage] and only initializes `AndroidGraphicFactory` / opens `MultiMapDataStore`
     * if at least one valid `.map` file is present, immediately applying the resolved cycling/topo,
     * AMOLED dark, or custom XML render theme (`REQ-MAP-073.2`).
     */
    fun getOrCreateProvider(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT,
        isDark: Boolean = lastObservedDarkMode
    ): MapsforgeOfflineTileProvider {
        val existing = providerInstance
        if (existing != null && (initialScanCompleted || context == null || sdkInt <= 0)) {
            return existing
        }

        return synchronized(this) {
            lastObservedDarkMode = isDark
            val provider = providerInstance ?: createConfiguredProvider(context, sdkInt).also {
                providerInstance = it
            }
            if (!initialScanCompleted && context != null && sdkInt > 0) {
                initialScanCompleted = true
                val files = OfflineMapStorage.listInstalledMapFiles(context)
                _installedBoundsFlow.value = parseInstalledBounds(files)
                if (files.isNotEmpty()) {
                    ensureGraphicsInitialized(context, sdkInt)
                    if (OfflineMapGraphicInitializer.isInitialized()) {
                        val resolved = OfflineMapThemeManager.resolveActiveTheme(context, isDark)
                        provider.reload(files, resolved.xmlRenderTheme)
                        OfflineOsmPreviewTileCache.evictAll()
                        OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
                        _activeThemeKeyFlow.value = resolved.themeKey
                    }
                }
            }
            provider
        }
    }

    /**
     * Synchronizes the active Mapsforge render theme with the current [isDark] mode and persisted
     * [OfflineMapPreferences] (`REQ-MAP-073.2`).
     *
     * Fast `O(1)` no-op when the effective theme key has not changed (preserving 1-Hz tracking
     * cache warmth and referential stability per `REQ-MAP-051`); hot-swaps the `RenderThemeFuture`,
     * evicts stale PNG tiles, and bumps `revisionFlow` when switching Light <-> Dark or changing
     * render theme preferences.
     *
     * @return `true` iff a theme hot-swap reload was triggered.
     */
    fun syncRenderTheme(
        context: Context?,
        isDark: Boolean = lastObservedDarkMode,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        lastObservedDarkMode = isDark
        val provider = providerInstance ?: return false
        val resolved = OfflineMapThemeManager.resolveActiveTheme(context, isDark)
        if (_activeThemeKeyFlow.value == resolved.themeKey) {
            return false
        }
        synchronized(this) {
            if (_activeThemeKeyFlow.value == resolved.themeKey) {
                return false
            }
            val currentProvider = providerInstance ?: return false
            if (currentProvider.installedMapCount <= 0 &&
                OfflineMapStorage.listInstalledMapFiles(context).isEmpty()
            ) {
                _activeThemeKeyFlow.value = resolved.themeKey
                return false
            }
            reload(
                context = context,
                renderTheme = resolved.xmlRenderTheme,
                sdkInt = sdkInt,
                themeKey = resolved.themeKey
            )
            return true
        }
    }

    /** Returns the last applied render theme cache key (for diagnostics & unit tests). */
    fun getActiveThemeKey(): String? = _activeThemeKeyFlow.value

    /**
     * Hot-swaps the installed `.map` files and [renderTheme] across all mounted
     * `ATrainingTrackerMap` surfaces (`ATT-8174`, `ATT-8173`).
     *
     * When [renderTheme] is `null`, automatically resolves the athlete's currently active render
     * theme (Outdoor Cycling & Topo, AMOLED Dark, or Custom XML) for [lastObservedDarkMode].
     *
     * @return Count of valid `.map` files loaded.
     */
    fun reload(
        context: Context?,
        renderTheme: XmlRenderTheme? = null,
        sdkInt: Int = Build.VERSION.SDK_INT,
        themeKey: String? = null
    ): Int {
        return synchronized(this) {
            val provider = providerInstance ?: createConfiguredProvider(context, sdkInt).also {
                providerInstance = it
            }
            initialScanCompleted = true
            val resolved = if (renderTheme == null) {
                OfflineMapThemeManager.resolveActiveTheme(context, lastObservedDarkMode)
            } else {
                null
            }
            val effectiveTheme = renderTheme ?: resolved?.xmlRenderTheme ?: MapsforgeThemes.DEFAULT
            val effectiveKey = themeKey ?: resolved?.themeKey ?: _activeThemeKeyFlow.value

            val files = OfflineMapStorage.listInstalledMapFiles(context)
            _installedBoundsFlow.value = parseInstalledBounds(files)
            val reloadFiles = when {
                files.isEmpty() -> emptyList()
                sdkInt > 0 -> {
                    ensureGraphicsInitialized(context, sdkInt)
                    if (OfflineMapGraphicInitializer.isInitialized()) files else emptyList()
                }
                else -> files
            }
            val loadedCount = provider.reload(reloadFiles, effectiveTheme)
            OfflineOsmPreviewTileCache.evictAll()
            OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
            OfflineMapTileIndexReader.clearCache()
            OfflineRouteCoverageChecker.clearCache()
            _activeThemeKeyFlow.value = effectiveKey
            loadedCount
        }
    }

    /**
     * Safely releases all open `MultiMapDataStore` / `MapFile` handles before executing
     * [fileOperation] (e.g., deleting or atomically replacing a `.map` file on disk) and then
     * reloads the remaining installed `.map` files cleanly (`REQ-MAP-072.1`).
     */
    fun <T> runWithClosedHandles(
        context: Context?,
        renderTheme: XmlRenderTheme? = null,
        sdkInt: Int = Build.VERSION.SDK_INT,
        fileOperation: () -> T
    ): T {
        return synchronized(this) {
            val fallbackTheme = renderTheme ?: MapsforgeThemes.DEFAULT
            OfflineOsmPreviewTileCache.evictAll()
            OfflineMapTileIndexReader.clearCache()
            OfflineRouteCoverageChecker.clearCache()
            providerInstance?.reload(emptyList(), fallbackTheme)
            try {
                fileOperation()
            } finally {
                OfflineMapTileIndexReader.clearCache()
                OfflineRouteCoverageChecker.clearCache()
                if (providerInstance != null) {
                    reload(context, renderTheme, sdkInt)
                }
            }
        }
    }

    /** Reactive count of currently loaded valid `.map` files. */
    fun observeInstalledMapCount(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): StateFlow<Int> = getOrCreateProvider(context, sdkInt).installedMapCountFlow

    /** Monotonic revision counter bumped on every [reload] (starts at `0L`). */
    fun observeRevision(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): StateFlow<Long> = getOrCreateProvider(context, sdkInt).revisionFlow

    /**
     * Evicts cached PNG tiles from the shared [MapsforgeOfflineTileProvider] under process memory
     * pressure without blocking the Android Main Thread (`REQ-STB-027.3`).
     *
     * Reads `@Volatile` [providerInstance] directly (never contending on `synchronized(this)` with
     * background `reload()` / `OfflineMapDownloadWorker` disk I/O) and delegates to
     * `provider.trimMemory()`, which evicts `tileCache` immediately and uses non-blocking
     * `stateLock.writeLock().tryLock()` for idle resource-cache cleanup.
     * Never creates a provider or touches `AndroidGraphicFactory` when no provider exists.
     */
    @Suppress("DEPRECATION")
    fun trimMemory(level: Int): Boolean {
        val shouldTrim = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (!shouldTrim) return false

        val provider = providerInstance ?: return false
        provider.trimMemory()
        return true
    }

    /**
     * Handles [android.app.Application.onLowMemory] by evicting cached offline tiles safely (`REQ-STB-027.3`).
     */
    @Suppress("DEPRECATION")
    fun onLowMemory(): Boolean = trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    private fun createConfiguredProvider(
        context: Context?,
        sdkInt: Int
    ): MapsforgeOfflineTileProvider {
        val config = MapsforgeOfflineTileProvider.resolveTileConfig(context, sdkInt)
        return MapsforgeOfflineTileProvider(
            tileSize = config.tileSize,
            maxCacheBytes = config.maxCacheBytes
        )
    }

    private fun ensureGraphicsInitialized(context: Context?, sdkInt: Int) {
        if (OfflineMapGraphicInitializer.isInitialized() || context == null) return
        val app = try {
            (context.applicationContext as? Application) ?: (context as? Application)
        } catch (_: Throwable) {
            null
        }
        OfflineMapGraphicInitializer.initialize(app, sdkInt)
    }

    private fun parseInstalledBounds(files: List<File>): List<OfflineMapBounds> =
        files.mapNotNull { file ->
            OfflineMapHeaderParser.parse(file)?.boundingBox?.takeIf { it.isValid() }
        }

    @VisibleForTesting
    internal fun resetForTesting(
        customProvider: MapsforgeOfflineTileProvider? = null,
        customBounds: List<OfflineMapBounds> = emptyList(),
        customThemeKey: String? = null
    ) {
        synchronized(this) {
            OfflineOsmPreviewTileCache.evictAll()
            OfflineMapTileIndexReader.clearCache()
            OfflineRouteCoverageChecker.clearCache()
            providerInstance?.close()
            providerInstance = customProvider
            initialScanCompleted = customProvider != null
            _activeThemeKeyFlow.value = customThemeKey
            lastObservedDarkMode = false
            _installedBoundsFlow.value = customBounds
        }
    }
}
