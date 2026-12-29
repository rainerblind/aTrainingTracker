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
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Isolated preference store for the orthogonal binary [MapBaseSource] setting (`REQ-MAP-071.3`),
 * Wi-Fi-only download preference (`REQ-MAP-072.2`), and built-in [OfflineMapRenderTheme] preset
 * (`REQ-MAP-073.2`, `ATT-10048`).
 *
 * Persists strictly in `"offline_map_prefs"` without touching `SettingsDataStore` or
 * `MyPreferenceManager` (preserving `WorkoutBaseMapType` orthogonally and avoiding background
 * DataStore coroutine launches on mocked/JVM test contexts per `Coding Standards §5.5`).
 */
object OfflineMapPreferences {
    const val PREFS_NAME = "offline_map_prefs"
    const val KEY_MAP_BASE_SOURCE = "map_base_source"
    const val KEY_DOWNLOAD_WIFI_ONLY = "offline_map_download_wifi_only"
    const val KEY_RENDER_THEME = "offline_map_render_theme"
    const val KEY_BSPORT_THEME_BIKE = "offline_map_render_theme_bsport_bike"
    const val KEY_BSPORT_THEME_RUN = "offline_map_render_theme_bsport_run"
    const val KEY_BSPORT_THEME_UNKNOWN = "offline_map_render_theme_bsport_unknown"
    const val KEY_HILLSHADING_ENABLED = "offline_map_hillshading_enabled"
    const val KEY_DEM_UNAVAILABLE_TILES = "offline_dem_unavailable_tiles"
    const val MAX_CACHED_UNAVAILABLE_DEM_TILES = 512
    const val DEFAULT_DOWNLOAD_WIFI_ONLY = true
    const val DEFAULT_HILLSHADING_ENABLED = true

    private val _baseSourceFlow = MutableStateFlow(MapBaseSource.DEFAULT)
    private val _wifiOnlyDownloadsFlow = MutableStateFlow(DEFAULT_DOWNLOAD_WIFI_ONLY)
    private val _renderThemeFlow = MutableStateFlow(OfflineMapRenderTheme.DEFAULT)
    private val _bSportRenderThemesFlow = MutableStateFlow(defaultBSportThemesMap())
    private val _hillshadingEnabledFlow = MutableStateFlow(DEFAULT_HILLSHADING_ENABLED)
    private val _unavailableDemTilesFlow = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Returns the canonical Tier-2 Smart Default [OfflineMapRenderTheme] for [bSportType] when no
     * preference key has been written yet (`REQ-MAP-082.2`):
     * - [BSportType.BIKE] -> [OfflineMapRenderTheme.CYCLING_GRAVEL]
     * - [BSportType.RUN] -> [OfflineMapRenderTheme.HIKING_TRAIL]
     * - [BSportType.UNKNOWN] / [BSportType.CONFLICT] -> `null` (inherit Global fallback)
     */
    @JvmStatic
    fun defaultBSportRenderTheme(bSportType: BSportType): OfflineMapRenderTheme? = when (bSportType) {
        BSportType.BIKE -> OfflineMapRenderTheme.CYCLING_GRAVEL
        BSportType.RUN -> OfflineMapRenderTheme.HIKING_TRAIL
        BSportType.UNKNOWN, BSportType.CONFLICT -> null
    }

    private fun defaultBSportThemesMap(): Map<BSportType, OfflineMapRenderTheme?> = mapOf(
        BSportType.BIKE to defaultBSportRenderTheme(BSportType.BIKE),
        BSportType.RUN to defaultBSportRenderTheme(BSportType.RUN),
        BSportType.UNKNOWN to defaultBSportRenderTheme(BSportType.UNKNOWN)
    )

    private fun prefKeyFor(bSportType: BSportType): String? = when (bSportType) {
        BSportType.BIKE -> KEY_BSPORT_THEME_BIKE
        BSportType.RUN -> KEY_BSPORT_THEME_RUN
        BSportType.UNKNOWN -> KEY_BSPORT_THEME_UNKNOWN
        BSportType.CONFLICT -> null
    }

    @Volatile
    private var hydratedFromDisk = false

    /**
     * Returns the reactive [StateFlow] of the persisted [MapBaseSource], lazily hydrating from
     * [SharedPreferences] once on first access.
     */
    fun observeBaseSource(context: Context?): StateFlow<MapBaseSource> {
        ensureHydrated(context)
        return _baseSourceFlow.asStateFlow()
    }

    /**
     * Returns the reactive [StateFlow] of the Wi-Fi-only offline map download preference
     * (`REQ-MAP-072.2`, default `true`).
     */
    fun observeWifiOnlyDownloads(context: Context?): StateFlow<Boolean> {
        ensureHydrated(context)
        return _wifiOnlyDownloadsFlow.asStateFlow()
    }

    /**
     * Returns the reactive [StateFlow] of the selected [OfflineMapRenderTheme] (`REQ-MAP-073.2`,
     * default [OfflineMapRenderTheme.CYCLING_GRAVEL]).
     */
    fun observeRenderTheme(context: Context?): StateFlow<OfflineMapRenderTheme> {
        ensureHydrated(context)
        return _renderThemeFlow.asStateFlow()
    }

    /**
     * Returns the reactive [StateFlow] of persisted Tier-2 per-[BSportType] theme overrides
     * (`BIKE`, `RUN`, `UNKNOWN`, where `null` means inherit Global) (`REQ-MAP-082.2`).
     */
    fun observeBSportRenderThemes(context: Context?): StateFlow<Map<BSportType, OfflineMapRenderTheme?>> {
        ensureHydrated(context)
        return _bSportRenderThemesFlow.asStateFlow()
    }

    /**
     * Returns the reactive [StateFlow] of the Offline OSM 3D hillshading preference
     * (`REQ-MAP-081.1`, default `true`).
     */
    fun observeHillshadingEnabled(context: Context?): StateFlow<Boolean> {
        ensureHydrated(context)
        return _hillshadingEnabledFlow.asStateFlow()
    }

    /** Reads the currently persisted [MapBaseSource], defaulting safely to [MapBaseSource.GOOGLE]. */
    @JvmStatic
    fun getBaseSource(context: Context?): MapBaseSource {
        ensureHydrated(context)
        return _baseSourceFlow.value
    }

    /** Reads the persisted Wi-Fi-only offline map download preference (default `true`). */
    @JvmStatic
    fun isWifiOnlyDownloads(context: Context?): Boolean {
        ensureHydrated(context)
        return _wifiOnlyDownloadsFlow.value
    }

    /** Reads the persisted [OfflineMapRenderTheme] (default [OfflineMapRenderTheme.CYCLING_GRAVEL]). */
    @JvmStatic
    fun getRenderTheme(context: Context?): OfflineMapRenderTheme {
        ensureHydrated(context)
        return _renderThemeFlow.value
    }

    /**
     * Reads the persisted Tier-2 [OfflineMapRenderTheme] override for [bSportType], returning
     * `null` when inheriting Global or for [BSportType.CONFLICT] (`REQ-MAP-082.2`).
     */
    @JvmStatic
    fun getBSportRenderTheme(context: Context?, bSportType: BSportType): OfflineMapRenderTheme? {
        if (bSportType == BSportType.CONFLICT) return null
        ensureHydrated(context)
        return _bSportRenderThemesFlow.value[bSportType]
    }

    /** Reads the persisted Offline OSM 3D hillshading toggle (`REQ-MAP-081.1`, default `true`). */
    @JvmStatic
    fun isHillshadingEnabled(context: Context?): Boolean {
        ensureHydrated(context)
        return _hillshadingEnabledFlow.value
    }

    /** Persists [source] immediately and notifies all reactive observers. */
    @JvmStatic
    fun setBaseSource(context: Context?, source: MapBaseSource) {
        synchronized(this) {
            ensureHydratedLocked(context)
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putString(KEY_MAP_BASE_SOURCE, source.name).apply()
                } catch (_: Exception) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _baseSourceFlow.value = source
        }
    }

    /** Persists the Wi-Fi-only offline map download preference immediately (`REQ-MAP-072.2`). */
    @JvmStatic
    fun setWifiOnlyDownloads(context: Context?, wifiOnly: Boolean) {
        synchronized(this) {
            ensureHydratedLocked(context)
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putBoolean(KEY_DOWNLOAD_WIFI_ONLY, wifiOnly).apply()
                } catch (_: Exception) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _wifiOnlyDownloadsFlow.value = wifiOnly
        }
    }

    /** Persists the selected [OfflineMapRenderTheme] immediately (`REQ-MAP-073.2`). */
    @JvmStatic
    fun setRenderTheme(context: Context?, theme: OfflineMapRenderTheme) {
        synchronized(this) {
            ensureHydratedLocked(context)
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putString(KEY_RENDER_THEME, theme.name).apply()
                } catch (_: Throwable) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _renderThemeFlow.value = theme
        }
    }

    /**
     * Persists a Tier-2 [BSportType] theme override immediately (`null` stores explicit
     * [OfflineMapRenderTheme.INHERIT_TOKEN] so cold restarts do not revert to Smart Defaults)
     * (`REQ-MAP-082.2`). Ignores [BSportType.CONFLICT].
     */
    @JvmStatic
    fun setBSportRenderTheme(
        context: Context?,
        bSportType: BSportType,
        theme: OfflineMapRenderTheme?
    ) {
        val key = prefKeyFor(bSportType) ?: return
        synchronized(this) {
            ensureHydratedLocked(context)
            val persistedToken = theme?.name ?: OfflineMapRenderTheme.INHERIT_TOKEN
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putString(key, persistedToken).apply()
                } catch (_: Throwable) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            val updated = _bSportRenderThemesFlow.value.toMutableMap()
            updated[bSportType] = theme
            _bSportRenderThemesFlow.value = updated.toMap()
        }
    }

    /** Persists the Offline OSM 3D hillshading toggle immediately (`REQ-MAP-081.1`). */
    @JvmStatic
    fun setHillshadingEnabled(context: Context?, enabled: Boolean) {
        synchronized(this) {
            ensureHydratedLocked(context)
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putBoolean(KEY_HILLSHADING_ENABLED, enabled).apply()
                } catch (_: Exception) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _hillshadingEnabledFlow.value = enabled
        }
    }

    /** Returns cached HTTP-404 ocean/unavailable Skadi tile IDs (`REQ-MAP-081.6`). */
    @JvmStatic
    fun getUnavailableDemTiles(context: Context?): Set<String> {
        ensureHydrated(context)
        return _unavailableDemTilesFlow.value
    }

    /** Records newly discovered HTTP-404 ocean/unavailable Skadi tile IDs (bounded to 512). */
    @JvmStatic
    fun addUnavailableDemTiles(context: Context?, tileIds: Set<String>) {
        if (tileIds.isEmpty()) return
        synchronized(this) {
            ensureHydratedLocked(context)
            val merged = (_unavailableDemTilesFlow.value + tileIds)
                .sorted()
                .takeLast(MAX_CACHED_UNAVAILABLE_DEM_TILES)
                .toSet()
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putStringSet(KEY_DEM_UNAVAILABLE_TILES, merged).apply()
                } catch (_: Throwable) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _unavailableDemTilesFlow.value = merged
        }
    }

    /** Clears cached HTTP-404 ocean/unavailable Skadi tile IDs (e.g. on full DEM reset). */
    @JvmStatic
    fun clearUnavailableDemTiles(context: Context?) {
        synchronized(this) {
            ensureHydratedLocked(context)
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().remove(KEY_DEM_UNAVAILABLE_TILES).apply()
                } catch (_: Throwable) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _unavailableDemTilesFlow.value = emptySet()
        }
    }

    private fun ensureHydrated(context: Context?) {
        if (hydratedFromDisk || context == null) return
        synchronized(this) {
            ensureHydratedLocked(context)
        }
    }

    private fun ensureHydratedLocked(context: Context?) {
        if (hydratedFromDisk || context == null) return
        val prefs = safePrefs(context) ?: return
        val resolvedSource = try {
            MapBaseSource.safeValueOf(prefs.getString(KEY_MAP_BASE_SOURCE, null))
        } catch (_: Throwable) {
            MapBaseSource.DEFAULT
        }
        val resolvedWifiOnly = try {
            prefs.getBoolean(KEY_DOWNLOAD_WIFI_ONLY, DEFAULT_DOWNLOAD_WIFI_ONLY)
        } catch (_: Throwable) {
            DEFAULT_DOWNLOAD_WIFI_ONLY
        }
        val resolvedTheme = try {
            OfflineMapRenderTheme.safeValueOf(prefs.getString(KEY_RENDER_THEME, null))
        } catch (_: Throwable) {
            OfflineMapRenderTheme.DEFAULT
        }
        val resolvedBSportThemes = mapOf(
            BSportType.BIKE to readBSportThemePref(prefs, KEY_BSPORT_THEME_BIKE, BSportType.BIKE),
            BSportType.RUN to readBSportThemePref(prefs, KEY_BSPORT_THEME_RUN, BSportType.RUN),
            BSportType.UNKNOWN to readBSportThemePref(prefs, KEY_BSPORT_THEME_UNKNOWN, BSportType.UNKNOWN)
        )
        val resolvedHillshading = try {
            prefs.getBoolean(KEY_HILLSHADING_ENABLED, DEFAULT_HILLSHADING_ENABLED)
        } catch (_: Throwable) {
            DEFAULT_HILLSHADING_ENABLED
        }
        val resolvedUnavailableDem = try {
            prefs.getStringSet(KEY_DEM_UNAVAILABLE_TILES, null)?.toSet().orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }
        _baseSourceFlow.value = resolvedSource
        _wifiOnlyDownloadsFlow.value = resolvedWifiOnly
        _renderThemeFlow.value = resolvedTheme
        _bSportRenderThemesFlow.value = resolvedBSportThemes
        _hillshadingEnabledFlow.value = resolvedHillshading
        _unavailableDemTilesFlow.value = resolvedUnavailableDem
        hydratedFromDisk = true
    }

    private fun readBSportThemePref(
        prefs: SharedPreferences,
        key: String,
        bSportType: BSportType
    ): OfflineMapRenderTheme? = try {
        if (!prefs.contains(key)) {
            defaultBSportRenderTheme(bSportType)
        } else {
            OfflineMapRenderTheme.safeValueOfOrNull(prefs.getString(key, null))
        }
    } catch (_: Throwable) {
        defaultBSportRenderTheme(bSportType)
    }

    private fun safePrefs(context: Context?): SharedPreferences? {
        if (context == null) return null
        return try {
            val appCtx = context.applicationContext ?: context
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Throwable) {
            null
        }
    }

    @VisibleForTesting
    internal fun resetForTesting(
        initialSource: MapBaseSource = MapBaseSource.DEFAULT,
        initialWifiOnly: Boolean = DEFAULT_DOWNLOAD_WIFI_ONLY,
        initialRenderTheme: OfflineMapRenderTheme = OfflineMapRenderTheme.DEFAULT,
        initialHillshadingEnabled: Boolean = DEFAULT_HILLSHADING_ENABLED,
        initialBSportThemes: Map<BSportType, OfflineMapRenderTheme?> = defaultBSportThemesMap()
    ) {
        synchronized(this) {
            hydratedFromDisk = false
            _baseSourceFlow.value = initialSource
            _wifiOnlyDownloadsFlow.value = initialWifiOnly
            _renderThemeFlow.value = initialRenderTheme
            _bSportRenderThemesFlow.value = initialBSportThemes
            _hillshadingEnabledFlow.value = initialHillshadingEnabled
            _unavailableDemTilesFlow.value = emptySet()
        }
    }
}
