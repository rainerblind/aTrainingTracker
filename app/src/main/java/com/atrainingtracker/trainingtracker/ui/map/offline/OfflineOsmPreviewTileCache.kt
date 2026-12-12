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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.atomic.AtomicBoolean

/** Composite key isolating decoded preview tiles by provider, revision, theme, Light/Dark, and muted style. */
internal data class DecodedPreviewTileKey(
    val providerId: Int,
    val revision: Long,
    val isDark: Boolean,
    val tileKey: Long,
    val isMuted: Boolean = false,
    val themeOrdinal: Int = DEFAULT_THEME_ORDINAL
) {
    companion object {
        const val DEFAULT_THEME_ORDINAL: Int = -1
    }
}

/**
 * Pure-JVM, thread-safe, byte-bounded, revision-fenced LRU cache (`REQ-MAP-078.3`).
 * Never calls `Bitmap.recycle()` on eviction so active Compose frames never hit recycled bitmaps.
 */
internal class ByteBoundedDecodedTileLru<T>(initialMaxBytes: Int) {
    private data class SizedEntry<T>(val value: T, val byteCount: Int)
    private val entries = LinkedHashMap<DecodedPreviewTileKey, SizedEntry<T>>(32, 0.75f, true)
    private val latestRevisionByProvider = HashMap<Int, Long>(4)
    private var maxBytesLimit: Int = initialMaxBytes
    private var currentBytes: Int = 0

    init { require(initialMaxBytes > 0) { "maxBytes must be positive, was $initialMaxBytes" } }

    @Synchronized fun maxBytes(): Int = maxBytesLimit
    @Synchronized fun sizeBytes(): Int = currentBytes
    @Synchronized fun entryCount(): Int = entries.size

    @Synchronized fun updateMaxBytes(newMaxBytes: Int) {
        if (newMaxBytes <= 0 || newMaxBytes == maxBytesLimit) return
        maxBytesLimit = newMaxBytes
        trimToSizeLocked()
    }

    @Synchronized fun get(key: DecodedPreviewTileKey): T? {
        val latest = latestRevisionByProvider[key.providerId]
        return if (latest != null && key.revision < latest) null else entries[key]?.value
    }

    @Synchronized fun put(key: DecodedPreviewTileKey, value: T, byteCount: Int): Boolean {
        val latest = latestRevisionByProvider[key.providerId]
        if (byteCount !in 1..maxBytesLimit || (latest != null && key.revision < latest)) return false
        fenceRevision(key.providerId, key.revision)
        entries.put(key, SizedEntry(value, byteCount))?.let { currentBytes -= it.byteCount }
        currentBytes += byteCount
        trimToSizeLocked()
        return true
    }

    @Synchronized fun fenceRevision(providerId: Int, minValidRevision: Long) {
        val latest = latestRevisionByProvider[providerId]
        if (latest == null || minValidRevision > latest) {
            latestRevisionByProvider[providerId] = minValidRevision
            evictOlderRevisionsLocked(providerId, minValidRevision)
        }
    }

    @Synchronized fun evictAll() {
        entries.clear(); latestRevisionByProvider.clear(); currentBytes = 0
    }

    private fun evictOlderRevisionsLocked(providerId: Int, minValidRevision: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.providerId == providerId && entry.key.revision < minValidRevision) {
                currentBytes -= entry.value.byteCount
                iterator.remove()
            }
        }
    }

    private fun trimToSizeLocked() {
        val iterator = entries.entries.iterator()
        while (currentBytes > maxBytesLimit && iterator.hasNext()) {
            val eldest = iterator.next()
            currentBytes -= eldest.value.byteCount
            iterator.remove()
        }
    }
}

/**
 * Process-shared bounded LRU cache for decoded opaque `RGB_565` Mapsforge preview tile bitmaps
 * (`4 MiB` low-RAM / `8 MiB` standard, `REQ-MAP-078.3`, `REQ-STB-027.3`).
 */
object OfflineOsmPreviewTileCache {
    const val LOW_RAM_MAX_BYTES: Int = 4 * 1024 * 1024
    const val STANDARD_MAX_BYTES: Int = 8 * 1024 * 1024
    private const val STANDARD_MEMORY_CLASS_MB: Int = 256

    private val configured = AtomicBoolean(false)
    private val lru = ByteBoundedDecodedTileLru<ImageBitmap>(LOW_RAM_MAX_BYTES)

    /** Returns `8 MiB` when `!isLowRamDevice && memoryClassMb >= 256`, otherwise `4 MiB`. */
    fun computeMaxBytes(memoryClassMb: Int, isLowRamDevice: Boolean): Int =
        if (!isLowRamDevice && memoryClassMb >= STANDARD_MEMORY_CLASS_MB) STANDARD_MAX_BYTES else LOW_RAM_MAX_BYTES

    /** Lazily tunes cache ceiling once from [ActivityManager] without retaining [context]. */
    fun ensureConfigured(context: Context?, sdkInt: Int = Build.VERSION.SDK_INT) {
        if (context == null || sdkInt <= 0 || configured.get()) return
        val am = runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
            ?: return
        val isLowRam = runCatching { am.isLowRamDevice }.getOrDefault(true)
        val memMb = runCatching { am.memoryClass }.getOrDefault(0)
        lru.updateMaxBytes(computeMaxBytes(memMb, isLowRam))
        configured.set(true)
    }

    fun get(
        provider: MapsforgeOfflineTileProvider,
        revision: Long,
        isDark: Boolean,
        x: Int,
        y: Int,
        zoom: Int,
        renderTheme: OfflineMapRenderTheme? = null
    ): ImageBitmap? {
        if (!MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) return null
        return lru.get(buildKey(provider, revision, isDark, x, y, zoom, renderTheme))
    }

    /** Decodes opaque PNG bytes as `RGB_565` and stores with `allocationByteCount` accounting. */
    fun decodeAndPut(
        provider: MapsforgeOfflineTileProvider,
        revision: Long,
        isDark: Boolean,
        x: Int,
        y: Int,
        zoom: Int,
        pngBytes: ByteArray,
        renderTheme: OfflineMapRenderTheme? = null
    ): ImageBitmap? {
        if (pngBytes.isEmpty() || !MapsforgeOfflineTileProvider.isValidTileCoordinate(x, y, zoom)) return null
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val bitmap = runCatching { BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size, options) }.getOrNull()
        return bitmap?.let { decoded ->
            val byteCount = decoded.allocationByteCount.coerceAtLeast(decoded.byteCount)
            val imageBitmap = decoded.asImageBitmap()
            lru.put(buildKey(provider, revision, isDark, x, y, zoom, renderTheme), imageBitmap, byteCount)
            imageBitmap
        }
    }

    fun fenceRevision(provider: MapsforgeOfflineTileProvider, minValidRevision: Long) =
        lru.fenceRevision(System.identityHashCode(provider), minValidRevision)
    fun evictAll() = lru.evictAll()
    fun sizeBytes(): Int = lru.sizeBytes()
    fun entryCount(): Int = lru.entryCount()
    fun maxBytes(): Int = lru.maxBytes()

    private fun buildKey(
        provider: MapsforgeOfflineTileProvider,
        revision: Long,
        isDark: Boolean,
        x: Int,
        y: Int,
        zoom: Int,
        renderTheme: OfflineMapRenderTheme? = null
    ): DecodedPreviewTileKey {
        val effectiveThemeOrdinal = if (provider.isMutedTheme) {
            DecodedPreviewTileKey.DEFAULT_THEME_ORDINAL
        } else {
            renderTheme?.ordinal ?: DecodedPreviewTileKey.DEFAULT_THEME_ORDINAL
        }
        return DecodedPreviewTileKey(
            providerId = System.identityHashCode(provider),
            revision = revision,
            isDark = isDark,
            tileKey = MapsforgeOfflineTileProvider.packTileKey(
                x = x,
                y = y,
                zoom = zoom,
                isMutedTheme = provider.isMutedTheme,
                themeOrdinal = if (effectiveThemeOrdinal >= 0) effectiveThemeOrdinal else 0,
                isDark = isDark
            ),
            isMuted = provider.isMutedTheme,
            themeOrdinal = effectiveThemeOrdinal
        )
    }

    @VisibleForTesting
    internal fun resetForTesting(maxBytes: Int = LOW_RAM_MAX_BYTES) {
        lru.evictAll(); lru.updateMaxBytes(maxBytes); configured.set(false)
    }
}
