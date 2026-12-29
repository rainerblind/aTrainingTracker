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
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapTileProviderManager
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewMarkerCache
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewTileCache

/**
 * Java-callable Kotlin facade coordinating map tile & marker bitmap cache eviction on Android
 * memory-pressure callbacks (`REQ-STB-027.3`, `ATT-9734`).
 *
 * Keeps `TrainingApplication.java` free of Kotlin `internal` release-mangled calls and centralizes
 * `@Suppress("DEPRECATION")` handling for `ComponentCallbacks2.TRIM_MEMORY_RUNNING_*` levels under
 * `compileSdk = 37`.
 */
object MapMemoryTrimHelper {

    /**
     * Returns `true` when [level] represents actionable memory pressure or UI backgrounding
     * (`TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL`, `TRIM_MEMORY_UI_HIDDEN`,
     * `TRIM_MEMORY_BACKGROUND`, `TRIM_MEMORY_MODERATE`, `TRIM_MEMORY_COMPLETE`).
     *
     * Returns `false` for mild foreground `TRIM_MEMORY_RUNNING_MODERATE` so active map panning
     * does not churn cached tiles unnecessarily.
     */
    @JvmStatic
    @Suppress("DEPRECATION")
    fun shouldTrimForLevel(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL

    /**
     * Dispatches memory-pressure cache trimming to Mapsforge offline tile LRU, sensor marker icon
     * cache, and radar pass marker cache.
     *
     * @return `true` iff [level] qualified for trimming.
     */
    @JvmStatic
    fun trimMemory(level: Int): Boolean {
        if (!shouldTrimForLevel(level)) return false
        OfflineMapTileProviderManager.trimMemory(level)
        OfflineOsmPreviewTileCache.evictAll()
        OfflineOsmPreviewMarkerCache.clear()
        clearSensorMarkerCache()
        RadarPassMarkerIconCache.clear()
        WorkoutPausePillIconCache.clear()
        WorkoutPhotoMarkerIconCache.clear()
        clearClusterLatLngCache()
        return true
    }

    /**
     * Handles [android.app.Application.onLowMemory] by evicting all bounded map tile & marker caches.
     */
    @JvmStatic
    fun onLowMemory() {
        OfflineMapTileProviderManager.onLowMemory()
        OfflineOsmPreviewTileCache.evictAll()
        OfflineOsmPreviewMarkerCache.clear()
        clearSensorMarkerCache()
        RadarPassMarkerIconCache.clear()
        WorkoutPausePillIconCache.clear()
        WorkoutPhotoMarkerIconCache.clear()
        clearClusterLatLngCache()
    }
}
