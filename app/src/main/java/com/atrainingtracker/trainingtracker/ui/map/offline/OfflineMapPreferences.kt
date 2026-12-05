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
    const val KEY_HILLSHADING_ENABLED = "offline_map_hillshading_enabled"
    const val DEFAULT_DOWNLOAD_WIFI_ONLY = true
    const val DEFAULT_HILLSHADING_ENABLED = true

    private val _baseSourceFlow = MutableStateFlow(MapBaseSource.DEFAULT)
    private val _wifiOnlyDownloadsFlow = MutableStateFlow(DEFAULT_DOWNLOAD_WIFI_ONLY)
    private val _renderThemeFlow = MutableStateFlow(OfflineMapRenderTheme.DEFAULT)
    private val _hillshadingEnabledFlow = MutableStateFlow(DEFAULT_HILLSHADING_ENABLED)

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
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putString(KEY_MAP_BASE_SOURCE, source.name).apply()
                } catch (_: Throwable) {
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
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putBoolean(KEY_DOWNLOAD_WIFI_ONLY, wifiOnly).apply()
                } catch (_: Throwable) {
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

    /** Persists the Offline OSM 3D hillshading toggle immediately (`REQ-MAP-081.1`). */
    @JvmStatic
    fun setHillshadingEnabled(context: Context?, enabled: Boolean) {
        synchronized(this) {
            safePrefs(context)?.let { prefs ->
                try {
                    prefs.edit().putBoolean(KEY_HILLSHADING_ENABLED, enabled).apply()
                } catch (_: Throwable) {
                    // Defensive guard for mocked/JVM test contexts
                }
            }
            hydratedFromDisk = true
            _hillshadingEnabledFlow.value = enabled
        }
    }

    private fun ensureHydrated(context: Context?) {
        if (hydratedFromDisk || context == null) return
        synchronized(this) {
            if (hydratedFromDisk) return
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
            val resolvedHillshading = try {
                prefs.getBoolean(KEY_HILLSHADING_ENABLED, DEFAULT_HILLSHADING_ENABLED)
            } catch (_: Throwable) {
                DEFAULT_HILLSHADING_ENABLED
            }
            _baseSourceFlow.value = resolvedSource
            _wifiOnlyDownloadsFlow.value = resolvedWifiOnly
            _renderThemeFlow.value = resolvedTheme
            _hillshadingEnabledFlow.value = resolvedHillshading
            hydratedFromDisk = true
        }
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
        initialHillshadingEnabled: Boolean = DEFAULT_HILLSHADING_ENABLED
    ) {
        synchronized(this) {
            hydratedFromDisk = false
            _baseSourceFlow.value = initialSource
            _wifiOnlyDownloadsFlow.value = initialWifiOnly
            _renderThemeFlow.value = initialRenderTheme
            _hillshadingEnabledFlow.value = initialHillshadingEnabled
        }
    }
}
