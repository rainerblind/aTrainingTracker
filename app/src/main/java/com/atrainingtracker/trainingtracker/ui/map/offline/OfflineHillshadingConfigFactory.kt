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
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import org.mapsforge.core.graphics.GraphicFactory
import org.mapsforge.map.layer.hills.AdaptiveClasyHillShading
import org.mapsforge.map.layer.hills.DemFolderFS
import org.mapsforge.map.layer.hills.HillsRenderConfig
import org.mapsforge.map.layer.hills.MemoryCachingHgtReaderTileSource
import java.io.File

/**
 * Immutable descriptor for Mapsforge `0.25.0` 3D terrain hillshading (`REQ-MAP-081.2`, `ATT-10047`).
 *
 * @property demDirectory Flat scoped directory containing canonical `.hgt` DEM tiles (`N48E009.hgt`).
 * @property isHighQuality Whether bicubic 4×4 high-quality shading is enabled at high zoom levels.
 * @property qualityScale Adaptive resolution scale (`0.5` on constrained/low-RAM devices, `0.75` standard).
 * @property demRevision Snapshot of [OfflineDemStorage.revisionFlow] used for cache invalidation keys.
 */
data class OfflineHillshadingConfig(
    val demDirectory: File,
    val isHighQuality: Boolean,
    val qualityScale: Double,
    val demRevision: Long
)

/**
 * Pure-JVM-safe factory constructing RAM-bounded Mapsforge `0.25.0` [HillsRenderConfig] instances
 * backed by [OfflineDemStorage.getDemDirectory] (`REQ-MAP-081.2`, `ATT-10047`).
 *
 * Guarantees zero CPU/RAM/thread overhead whenever hillshading is disabled, zero valid `.hgt`
 * files are installed, or a Period/Heatmap muted slot (`useMutedTheme = true`) is requested.
 */
object OfflineHillshadingConfigFactory {
    private const val TAG = "OfflineHillshading"
    const val KEY_OFF: String = "off"
    const val STANDARD_QUALITY_SCALE: Double = 0.75
    const val LOW_RAM_QUALITY_SCALE: Double = 0.50
    const val HQ_MIN_MEMORY_CLASS_MB: Int = MapsforgeOfflineTileProvider.HIDPI_MIN_MEMORY_CLASS_MB

    /**
     * Resolves device-RAM-gated quality parameters (`isHighQuality` & `qualityScale`) cleanly
     * without requiring live Android framework services on plain JVM (`sdkInt <= 0`).
     */
    @JvmStatic
    fun selectQualityParams(memoryClassMb: Int, isLowRamDevice: Boolean): Pair<Boolean, Double> {
        val capable = !isLowRamDevice && memoryClassMb >= HQ_MIN_MEMORY_CLASS_MB
        return if (capable) {
            true to STANDARD_QUALITY_SCALE
        } else {
            false to LOW_RAM_QUALITY_SCALE
        }
    }

    /**
     * Resolves an [OfflineHillshadingConfig] when [useMutedTheme] is `false`, hillshading is
     * enabled in [OfflineMapPreferences], and at least one valid `.hgt` tile exists in
     * [OfflineDemStorage]; returns `null` otherwise (zero allocation / zero threads).
     */
    @JvmStatic
    @JvmOverloads
    fun resolveConfig(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT,
        useMutedTheme: Boolean = false
    ): OfflineHillshadingConfig? {
        val enabled = !useMutedTheme && context != null && OfflineMapPreferences.isHillshadingEnabled(context)
        val demDir = if (enabled) OfflineDemStorage.getDemDirectory(context, createIfMissing = false) else null
        return if (demDir != null && OfflineDemStorage.listInstalledTilesInDirectory(demDir).isNotEmpty()) {
            val (isHighQuality, qualityScale) = resolveDeviceQualityParams(context!!, sdkInt)
            OfflineHillshadingConfig(
                demDirectory = demDir,
                isHighQuality = isHighQuality,
                qualityScale = qualityScale,
                demRevision = OfflineDemStorage.revisionFlow.value
            )
        } else {
            null
        }
    }

    /**
     * Deterministic cache-invalidation key encoding whether hillshading is active, the DEM
     * directory path, [OfflineDemStorage.revisionFlow], and quality profile.
     */
    @JvmStatic
    fun buildCacheKey(config: OfflineHillshadingConfig?): String = if (config == null) {
        KEY_OFF
    } else {
        "on:${config.demDirectory.path}:r${config.demRevision}:hq${config.isHighQuality}"
    }

    /**
     * Instantiates a live Mapsforge `0.25.0` [HillsRenderConfig] using [DemFolderFS],
     * [AdaptiveClasyHillShading], and [MemoryCachingHgtReaderTileSource], initiating asynchronous
     * `.hgt` directory indexing via [HillsRenderConfig.indexOnThread].
     *
     * Callers MUST invoke [HillsRenderConfig.interruptAndDestroy] when releasing the engine.
     */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun createHillsRenderConfig(
        config: OfflineHillshadingConfig,
        graphicFactory: GraphicFactory
    ): HillsRenderConfig? {
        if (!config.demDirectory.isDirectory) return null
        return try {
            val demFolder = DemFolderFS(config.demDirectory)
            val algorithm = AdaptiveClasyHillShading(config.isHighQuality).apply {
                setCustomQualityScale(config.qualityScale)
            }
            val tileSource = MemoryCachingHgtReaderTileSource(
                demFolder,
                algorithm,
                graphicFactory,
                /* isEnableInterpolationOverlap = */ true
            )
            HillsRenderConfig(tileSource).indexOnThread()
        } catch (t: Throwable) {
            safeLogWarn("Failed to initialize Mapsforge HillsRenderConfig", t)
            null
        }
    }

    private fun resolveDeviceQualityParams(context: Context, sdkInt: Int): Pair<Boolean, Double> {
        val am = if (sdkInt > 0) {
            runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
        } else {
            null
        }
        if (am == null) {
            return false to STANDARD_QUALITY_SCALE
        }
        val isLowRam = runCatching { am.isLowRamDevice }.getOrDefault(true)
        val memoryClassMb = runCatching { am.memoryClass }.getOrDefault(0)
        return selectQualityParams(memoryClassMb = memoryClassMb, isLowRamDevice = isLowRam)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun safeLogWarn(message: String, t: Throwable) {
        try {
            Log.w(TAG, message, t)
        } catch (_: Throwable) {
            // Plain JVM unit test safety
        }
    }
}
