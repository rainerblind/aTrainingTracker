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
    private var mutedProviderInstance: MapsforgeOfflineTileProvider? = null

    @Volatile
    private var initialScanCompleted: Boolean = false

    @Volatile
    private var mutedInitialScanCompleted: Boolean = false

    @Volatile
    private var lastObservedDarkMode: Boolean = false

    @Volatile
    private var lastObservedMutedDarkMode: Boolean = false

    @Volatile
    private var lastObservedRenderTheme: OfflineMapRenderTheme? = null

    @Volatile
    private var activeHillshadingKey: String? = null

    private val _activeThemeKeyFlow = MutableStateFlow<String?>(null)
    val activeThemeKeyFlow: StateFlow<String?> = _activeThemeKeyFlow.asStateFlow()

    private val _mutedActiveThemeKeyFlow = MutableStateFlow<String?>(null)
    val mutedActiveThemeKeyFlow: StateFlow<String?> = _mutedActiveThemeKeyFlow.asStateFlow()

    private val _installedBoundsFlow = MutableStateFlow<List<OfflineMapBounds>>(emptyList())
    val installedBoundsFlow: StateFlow<List<OfflineMapBounds>> = _installedBoundsFlow.asStateFlow()

    /**
     * Returns the process-wide referentially stable [MapsforgeOfflineTileProvider] for either
     * regular outdoor/user-selected maps (`useMutedTheme = false`) or Period/Heatmap muted maps
     * (`useMutedTheme = true`, `REQ-MAP-073.5`, `ATT-10033`).
     *
     * On first call on Android (`sdkInt > 0`), performs a lightweight directory scan of
     * [OfflineMapStorage] and only initializes `AndroidGraphicFactory` / opens `MultiMapDataStore`
     * if at least one valid `.map` file is present, immediately applying the resolved render theme.
     */
    fun getOrCreateProvider(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT,
        isDark: Boolean? = null,
        useMutedTheme: Boolean = false,
        renderTheme: OfflineMapRenderTheme? = null
    ): MapsforgeOfflineTileProvider {
        val effectiveDark = resolveSlotDarkMode(isDark, useMutedTheme)
        return if (useMutedTheme) {
            getOrCreateMutedProvider(context, sdkInt, effectiveDark)
        } else {
            getOrCreateStandardProvider(context, sdkInt, effectiveDark, renderTheme)
        }
    }

    private fun resolveSlotDarkMode(isDark: Boolean?, useMutedTheme: Boolean): Boolean =
        isDark ?: if (useMutedTheme) lastObservedMutedDarkMode else lastObservedDarkMode

    private fun canReuseExistingProvider(
        existing: MapsforgeOfflineTileProvider?,
        scanDone: Boolean,
        context: Context?,
        sdkInt: Int
    ): Boolean = existing != null && (scanDone || context == null || sdkInt <= 0)

    private fun getOrCreateStandardProvider(
        context: Context?,
        sdkInt: Int,
        isDark: Boolean,
        renderTheme: OfflineMapRenderTheme? = null
    ): MapsforgeOfflineTileProvider {
        val existing = providerInstance
        if (canReuseExistingProvider(existing, initialScanCompleted, context, sdkInt)) {
            return existing!!
        }

        return synchronized(this) {
            lastObservedDarkMode = isDark
            if (renderTheme != null) lastObservedRenderTheme = renderTheme
            val provider = providerInstance ?: createConfiguredProvider(context, sdkInt, isMutedTheme = false).also {
                providerInstance = it
            }
            if (!initialScanCompleted && context != null && sdkInt > 0) {
                initialScanCompleted = true
                val files = OfflineMapStorage.listInstalledMapFiles(context)
                _installedBoundsFlow.value = parseInstalledBounds(files)
                if (files.isNotEmpty()) {
                    ensureGraphicsInitialized(context, sdkInt)
                    if (OfflineMapGraphicInitializer.isInitialized()) {
                        val effectivePreset = renderTheme ?: OfflineMapPreferences.getRenderTheme(context)
                        lastObservedRenderTheme = effectivePreset
                        val resolved = OfflineMapThemeManager.resolveTheme(context, effectivePreset, isDark)
                        val hillsConfig = OfflineHillshadingConfigFactory.resolveConfig(
                            context = context,
                            sdkInt = sdkInt,
                            useMutedTheme = false
                        )
                        provider.reload(
                            mapFiles = files,
                            renderTheme = resolved.xmlRenderTheme,
                            hillshadingConfig = hillsConfig,
                            themeOrdinal = resolved.effectiveTheme.ordinal,
                            isDark = isDark,
                            themeKey = resolved.themeKey
                        )
                        OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
                        _activeThemeKeyFlow.value = resolved.themeKey
                        activeHillshadingKey = OfflineHillshadingConfigFactory.buildCacheKey(hillsConfig)
                    }
                }
            }
            provider
        }
    }

    private fun getOrCreateMutedProvider(
        context: Context?,
        sdkInt: Int,
        isDark: Boolean
    ): MapsforgeOfflineTileProvider {
        val existing = mutedProviderInstance
        if (canReuseExistingProvider(existing, mutedInitialScanCompleted, context, sdkInt)) {
            return existing!!
        }

        return synchronized(this) {
            lastObservedMutedDarkMode = isDark
            val provider = mutedProviderInstance ?: createConfiguredProvider(
                context = context,
                sdkInt = sdkInt,
                isMutedTheme = true
            ).also { mutedProviderInstance = it }
            if (!mutedInitialScanCompleted && context != null && sdkInt > 0) {
                mutedInitialScanCompleted = true
                val files = OfflineMapStorage.listInstalledMapFiles(context)
                _installedBoundsFlow.value = parseInstalledBounds(files)
                if (files.isNotEmpty()) {
                    ensureGraphicsInitialized(context, sdkInt)
                    if (OfflineMapGraphicInitializer.isInitialized()) {
                        val resolved = OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark)
                        provider.reload(
                            mapFiles = files,
                            renderTheme = resolved.xmlRenderTheme,
                            hillshadingConfig = null,
                            themeOrdinal = resolved.effectiveTheme.ordinal,
                            isDark = isDark,
                            themeKey = resolved.themeKey
                        )
                        OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
                        _mutedActiveThemeKeyFlow.value = resolved.themeKey
                    }
                }
            }
            provider
        }
    }

    /**
     * Synchronizes the active Mapsforge render theme with the current [isDark] mode and persisted
     * [OfflineMapPreferences] (`REQ-MAP-073.2`, `REQ-MAP-073.5`, `REQ-MAP-085`).
     *
     * Fast `O(1)` no-op when the effective theme key has not changed (preserving 1-Hz tracking
     * cache warmth and referential stability per `REQ-MAP-051`); hot-swaps strictly the target
     * slot (`standard` vs `muted`) so Period/Heatmap and regular maps never evict or bleed into
     * each other's tile caches.
     *
     * When [preserveActivePrimaryTheme] is `true` (used by `PathPreviewMap` cards which render
     * their own sport-resolved theme via `getTileForTheme`), an already-active primary preset
     * (e.g., a sport/session override on `TrackOnMapScreen`) is preserved intact while still
     * initializing an uninitialized provider and still syncing `isDark` Light<->Dark or
     * hillshading/DEM changes.
     *
     * @return `true` iff a theme hot-swap reload was triggered.
     */
    fun syncRenderTheme(
        context: Context?,
        isDark: Boolean? = null,
        sdkInt: Int = Build.VERSION.SDK_INT,
        useMutedTheme: Boolean = false,
        renderTheme: OfflineMapRenderTheme? = null,
        preserveActivePrimaryTheme: Boolean = false
    ): Boolean {
        val effectiveDark = resolveSlotDarkMode(isDark, useMutedTheme)
        val targetFlow = if (useMutedTheme) _mutedActiveThemeKeyFlow else _activeThemeKeyFlow
        val effectiveRenderTheme = resolveRequestedRenderTheme(
            useMutedTheme = useMutedTheme,
            preserveActivePrimaryTheme = preserveActivePrimaryTheme,
            activeThemeKey = targetFlow.value,
            requestedTheme = renderTheme
        )
        recordObservedThemeInputs(
            context = context,
            useMutedTheme = useMutedTheme,
            effectiveDark = effectiveDark,
            effectiveRenderTheme = effectiveRenderTheme,
            preserveActivePrimaryTheme = preserveActivePrimaryTheme
        )
        val params = buildThemeSyncParamsIfNeeded(
            context = context,
            sdkInt = sdkInt,
            useMutedTheme = useMutedTheme,
            effectiveDark = effectiveDark,
            effectiveRenderTheme = effectiveRenderTheme,
            preserveActivePrimaryTheme = preserveActivePrimaryTheme,
            activeThemeKey = targetFlow.value
        ) ?: return false
        return synchronized(this) {
            syncRenderThemeLocked(context, sdkInt, params, targetFlow)
        }
    }

    private fun resolveRequestedRenderTheme(
        useMutedTheme: Boolean,
        preserveActivePrimaryTheme: Boolean,
        activeThemeKey: String?,
        requestedTheme: OfflineMapRenderTheme?
    ): OfflineMapRenderTheme? {
        val preserved = if (!useMutedTheme && preserveActivePrimaryTheme) {
            OfflineMapThemeManager.parseBuiltInThemeKey(activeThemeKey)?.first ?: lastObservedRenderTheme
        } else {
            null
        }
        return preserved ?: requestedTheme
    }

    private fun recordObservedThemeInputs(
        context: Context?,
        useMutedTheme: Boolean,
        effectiveDark: Boolean,
        effectiveRenderTheme: OfflineMapRenderTheme?,
        preserveActivePrimaryTheme: Boolean
    ) {
        if (useMutedTheme) {
            lastObservedMutedDarkMode = effectiveDark
        } else {
            lastObservedDarkMode = effectiveDark
            if (!preserveActivePrimaryTheme) {
                lastObservedRenderTheme = effectiveRenderTheme ?: OfflineMapPreferences.getRenderTheme(context)
            }
        }
    }

    private fun buildThemeSyncParamsIfNeeded(
        context: Context?,
        sdkInt: Int,
        useMutedTheme: Boolean,
        effectiveDark: Boolean,
        effectiveRenderTheme: OfflineMapRenderTheme?,
        preserveActivePrimaryTheme: Boolean,
        activeThemeKey: String?
    ): ThemeSyncParams? {
        val hasProvider = (if (useMutedTheme) mutedProviderInstance else providerInstance) != null
        val resolved = if (hasProvider) {
            resolveThemeForSlot(context, effectiveDark, useMutedTheme, effectiveRenderTheme)
        } else {
            null
        }
        val hillsConfig = if (hasProvider && !useMutedTheme) {
            OfflineHillshadingConfigFactory.resolveConfig(context, sdkInt, useMutedTheme = false)
        } else {
            null
        }
        val expectedHillsKey = OfflineHillshadingConfigFactory.buildCacheKey(hillsConfig)
        val unchanged = resolved != null &&
            activeThemeKey == resolved.themeKey &&
            (useMutedTheme || activeHillshadingKey == expectedHillsKey)
        return if (resolved == null || unchanged) {
            null
        } else {
            ThemeSyncParams(
                useMutedTheme = useMutedTheme,
                isDark = effectiveDark,
                resolved = resolved,
                hillsConfig = hillsConfig,
                expectedHillsKey = expectedHillsKey,
                preserveActivePrimaryTheme = preserveActivePrimaryTheme
            )
        }
    }

    private data class ThemeSyncParams(
        val useMutedTheme: Boolean,
        val isDark: Boolean,
        val resolved: ResolvedOfflineTheme,
        val hillsConfig: OfflineHillshadingConfig?,
        val expectedHillsKey: String,
        val preserveActivePrimaryTheme: Boolean = false
    )

    private fun syncRenderThemeLocked(
        context: Context?,
        sdkInt: Int,
        params: ThemeSyncParams,
        targetFlow: MutableStateFlow<String?>
    ): Boolean {
        val currentProvider = if (params.useMutedTheme) mutedProviderInstance else providerInstance
        val effectiveResolved = if (!params.useMutedTheme && params.preserveActivePrimaryTheme) {
            val activePreset = OfflineMapThemeManager.parseBuiltInThemeKey(targetFlow.value)?.first
            if (activePreset != null && activePreset != params.resolved.effectiveTheme) {
                resolveThemeForSlot(context, params.isDark, useMutedTheme = false, renderTheme = activePreset)
            } else {
                params.resolved
            }
        } else {
            params.resolved
        }
        val unchanged = targetFlow.value == effectiveResolved.themeKey &&
            (params.useMutedTheme || activeHillshadingKey == params.expectedHillsKey)
        return if (currentProvider == null || unchanged) {
            false
        } else {
            if (!params.useMutedTheme) {
                lastObservedRenderTheme = effectiveResolved.effectiveTheme
            }
            val files = OfflineMapStorage.listInstalledMapFiles(context)
            if (currentProvider.installedMapCount <= 0 && files.isEmpty()) {
                targetFlow.value = effectiveResolved.themeKey
                if (!params.useMutedTheme) activeHillshadingKey = params.expectedHillsKey
                false
            } else {
                reloadSingleSlotLocked(
                    provider = currentProvider,
                    context = context,
                    files = files,
                    renderTheme = effectiveResolved.xmlRenderTheme,
                    sdkInt = sdkInt,
                    themeKey = effectiveResolved.themeKey,
                    themeKeyFlow = targetFlow,
                    hillshadingConfig = params.hillsConfig,
                    themeOrdinal = effectiveResolved.effectiveTheme.ordinal,
                    isDark = params.isDark
                )
                true
            }
        }
    }

    /** Returns the last applied render theme cache key for the requested slot (for diagnostics & unit tests). */
    fun getActiveThemeKey(useMutedTheme: Boolean = false): String? =
        if (useMutedTheme) _mutedActiveThemeKeyFlow.value else _activeThemeKeyFlow.value

    /** Returns the last applied hillshading cache key for the standard provider (for diagnostics & unit tests). */
    fun getActiveHillshadingKey(): String? = activeHillshadingKey

    /**
     * Hot-swaps the installed `.map` files and [renderTheme] across mounted offline map surfaces
     * (`ATT-8174`, `ATT-8173`, `ATT-10033`).
     *
     * When [renderTheme] is `null` (catalog add/delete reload), refreshes both the primary provider
     * (using the athlete's selected preset) and any lazily created muted Period/Heatmap provider
     * (using [OfflineMapThemeManager.resolvePeriodMutedTheme]).
     *
     * @return Count of valid `.map` files loaded.
     */
    fun reload(
        context: Context?,
        renderTheme: XmlRenderTheme? = null,
        sdkInt: Int = Build.VERSION.SDK_INT,
        themeKey: String? = null
    ): Int = synchronized(this) {
        reloadLocked(
            context = context,
            renderTheme = renderTheme,
            sdkInt = sdkInt,
            themeKey = themeKey,
            alwaysReloadMuted = renderTheme == null
        )
    }

    private fun reloadLocked(
        context: Context?,
        renderTheme: XmlRenderTheme?,
        sdkInt: Int,
        themeKey: String?,
        alwaysReloadMuted: Boolean
    ): Int {
        val provider = providerInstance ?: createConfiguredProvider(context, sdkInt, isMutedTheme = false).also {
            providerInstance = it
        }
        initialScanCompleted = true
        val resolved = if (renderTheme == null) {
            val preset = lastObservedRenderTheme ?: OfflineMapPreferences.getRenderTheme(context)
            OfflineMapThemeManager.resolveTheme(context, preset, lastObservedDarkMode)
        } else {
            null
        }
        val effectiveTheme = renderTheme ?: resolved?.xmlRenderTheme ?: MapsforgeThemes.DEFAULT
        val effectiveKey = themeKey ?: resolved?.themeKey ?: _activeThemeKeyFlow.value

        val files = OfflineMapStorage.listInstalledMapFiles(context)
        val hillsConfig = OfflineHillshadingConfigFactory.resolveConfig(
            context = context,
            sdkInt = sdkInt,
            useMutedTheme = false
        )
        val loadedCount = reloadSingleSlotLocked(
            provider = provider,
            context = context,
            files = files,
            renderTheme = effectiveTheme,
            sdkInt = sdkInt,
            themeKey = effectiveKey,
            themeKeyFlow = _activeThemeKeyFlow,
            hillshadingConfig = hillsConfig,
            themeOrdinal = resolved?.effectiveTheme?.ordinal ?: 0,
            isDark = lastObservedDarkMode
        )
        if (alwaysReloadMuted) {
            reloadMutedSlotIfPresentLocked(context, files, sdkInt)
        }
        OfflineOsmPreviewTileCache.evictAll()
        OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
        mutedProviderInstance?.let { muted ->
            OfflineOsmPreviewTileCache.fenceRevision(muted, muted.revision)
        }
        OfflineMapTileIndexReader.clearCache()
        OfflineRouteCoverageChecker.clearCache()
        return loadedCount
    }

    private fun reloadMutedSlotIfPresentLocked(
        context: Context?,
        files: List<File>,
        sdkInt: Int
    ) {
        val muted = mutedProviderInstance ?: return
        mutedInitialScanCompleted = true
        val mutedResolved = OfflineMapThemeManager.resolvePeriodMutedTheme(
            context,
            lastObservedMutedDarkMode
        )
        reloadSingleSlotLocked(
            provider = muted,
            context = context,
            files = files,
            renderTheme = mutedResolved.xmlRenderTheme,
            sdkInt = sdkInt,
            themeKey = mutedResolved.themeKey,
            themeKeyFlow = _mutedActiveThemeKeyFlow,
            hillshadingConfig = null,
            themeOrdinal = mutedResolved.effectiveTheme.ordinal,
            isDark = lastObservedMutedDarkMode
        )
    }

    /**
     * Safely releases all open `MultiMapDataStore` / `MapFile` handles across both standard and
     * muted Period/Heatmap providers before executing [fileOperation] (e.g., deleting or atomically
     * replacing a `.map` file on disk) and then reloads the remaining installed `.map` files
     * cleanly across BOTH active slots regardless of [renderTheme] (`REQ-MAP-072.1`, `ATT-10033`).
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
            mutedProviderInstance?.reload(emptyList(), fallbackTheme)
            try {
                fileOperation()
            } finally {
                OfflineMapTileIndexReader.clearCache()
                OfflineRouteCoverageChecker.clearCache()
                if (providerInstance != null) {
                    reloadLocked(
                        context = context,
                        renderTheme = renderTheme,
                        sdkInt = sdkInt,
                        themeKey = null,
                        alwaysReloadMuted = true
                    )
                } else if (mutedProviderInstance != null) {
                    val files = OfflineMapStorage.listInstalledMapFiles(context)
                    reloadMutedSlotIfPresentLocked(context, files, sdkInt)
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
     * Evicts cached PNG tiles from both standard and muted [MapsforgeOfflineTileProvider] instances
     * under process memory pressure without blocking the Android Main Thread (`REQ-STB-027.3`).
     *
     * Reads `@Volatile` provider slots directly (never contending on `synchronized(this)` with
     * background `reload()` / `OfflineMapDownloadWorker` disk I/O) and delegates to
     * `provider.trimMemory()`. Never creates a provider or touches `AndroidGraphicFactory` when
     * no provider exists.
     */
    @Suppress("DEPRECATION")
    fun trimMemory(level: Int): Boolean {
        val shouldTrim = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (!shouldTrim) return false

        val primary = providerInstance
        val muted = mutedProviderInstance
        if (primary == null && muted == null) return false
        primary?.trimMemory()
        muted?.trimMemory()
        return true
    }

    /**
     * Handles [android.app.Application.onLowMemory] by evicting cached offline tiles safely (`REQ-STB-027.3`).
     */
    @Suppress("DEPRECATION")
    fun onLowMemory(): Boolean = trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    private fun resolveThemeForSlot(
        context: Context?,
        isDark: Boolean,
        useMutedTheme: Boolean,
        renderTheme: OfflineMapRenderTheme? = null
    ): ResolvedOfflineTheme = if (useMutedTheme) {
        OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark)
    } else {
        val preset = renderTheme ?: OfflineMapPreferences.getRenderTheme(context)
        OfflineMapThemeManager.resolveTheme(context, preset, isDark)
    }

    @Suppress("LongParameterList")
    private fun reloadSingleSlotLocked(
        provider: MapsforgeOfflineTileProvider,
        context: Context?,
        files: List<File>,
        renderTheme: XmlRenderTheme,
        sdkInt: Int,
        themeKey: String?,
        themeKeyFlow: MutableStateFlow<String?>,
        hillshadingConfig: OfflineHillshadingConfig? = null,
        themeOrdinal: Int = 0,
        isDark: Boolean
    ): Int {
        _installedBoundsFlow.value = parseInstalledBounds(files)
        val reloadFiles = when {
            files.isEmpty() -> emptyList()
            sdkInt > 0 -> {
                ensureGraphicsInitialized(context, sdkInt)
                if (OfflineMapGraphicInitializer.isInitialized()) files else emptyList()
            }
            else -> files
        }
        val effectiveHills = if (provider.isMutedTheme) null else hillshadingConfig
        val loadedCount = provider.reload(
            mapFiles = reloadFiles,
            renderTheme = renderTheme,
            hillshadingConfig = effectiveHills,
            themeOrdinal = themeOrdinal,
            isDark = isDark,
            themeKey = themeKey
        )
        OfflineOsmPreviewTileCache.fenceRevision(provider, provider.revision)
        themeKeyFlow.value = themeKey
        if (!provider.isMutedTheme) {
            activeHillshadingKey = OfflineHillshadingConfigFactory.buildCacheKey(effectiveHills)
        }
        return loadedCount
    }

    private fun createConfiguredProvider(
        context: Context?,
        sdkInt: Int,
        isMutedTheme: Boolean
    ): MapsforgeOfflineTileProvider {
        val config = MapsforgeOfflineTileProvider.resolveTileConfig(
            context = context,
            sdkInt = sdkInt,
            isMutedTheme = isMutedTheme
        )
        return MapsforgeOfflineTileProvider(
            tileSize = config.tileSize,
            maxCacheBytes = config.maxCacheBytes,
            isMutedTheme = isMutedTheme,
            maxPreviewRenderThemes = config.maxPreviewRenderThemes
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
        customThemeKey: String? = null,
        customMutedProvider: MapsforgeOfflineTileProvider? = null,
        customMutedThemeKey: String? = null
    ) {
        synchronized(this) {
            OfflineOsmPreviewTileCache.evictAll()
            OfflineMapTileIndexReader.clearCache()
            OfflineRouteCoverageChecker.clearCache()
            providerInstance?.close()
            if (mutedProviderInstance !== providerInstance) {
                mutedProviderInstance?.close()
            }
            providerInstance = customProvider
            mutedProviderInstance = customMutedProvider
            initialScanCompleted = customProvider != null
            mutedInitialScanCompleted = customMutedProvider != null
            _activeThemeKeyFlow.value = customThemeKey
            _mutedActiveThemeKeyFlow.value = customMutedThemeKey
            activeHillshadingKey = if (customThemeKey != null) OfflineHillshadingConfigFactory.KEY_OFF else null
            lastObservedDarkMode = false
            lastObservedMutedDarkMode = false
            lastObservedRenderTheme = null
            _installedBoundsFlow.value = customBounds
        }
    }
}
