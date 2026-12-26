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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val PHOTO_CARD_WIDTH_DP = 148
private const val PHOTO_CARD_HEIGHT_DP = 156
private const val PHOTO_CARD_RADIUS_DP = 12
private const val PHOTO_MIN_DECODE_PX = 160
private const val PHOTO_MAX_DECODE_PX = 480
private const val PHOTO_CACHE_MAX_BYTES = 8 * 1024 * 1024
private const val SCRIM_TOP_ALPHA = 0.0f
private const val SCRIM_BOTTOM_ALPHA = 0.88f
private const val SCRIM_SUBTITLE_ALPHA = 0.84f

/**
 * Reference-counted cache entry ensuring a pooled thumbnail [Bitmap] is recycled strictly after
 * both [LruCache] eviction (`inCache == false`) and Compose unpinning (`activePins == 0`)
 * (`REQ-SPT-010.1`).
 */
internal class ManagedBitmapEntry(val bitmap: Bitmap) {
    internal var inCache: Boolean = false
    internal var activePins: Int = 0
    internal val byteCount: Int = bitmap.allocationByteCount.coerceAtLeast(1)

    internal fun recycleIfUnreferencedLocked() {
        if (!inCache && activePins <= 0 && !bitmap.isRecycled) bitmap.recycle()
    }
}

/**
 * Bounded 8 MiB reference-counted [LruCache] for [SampledPhotoThumbnail] bitmaps (`REQ-SPT-010.1`).
 */
internal object SportingJourneyPhotoThumbnailCache {
    private val cacheLock = Any()
    private var lruCache: LruCache<String, ManagedBitmapEntry> = buildCache(PHOTO_CACHE_MAX_BYTES)

    private fun buildCache(limitBytes: Int): LruCache<String, ManagedBitmapEntry> =
        object : LruCache<String, ManagedBitmapEntry>(limitBytes.coerceAtLeast(1)) {
            override fun sizeOf(key: String, value: ManagedBitmapEntry): Int = value.byteCount
            override fun entryRemoved(
                evicted: Boolean,
                key: String,
                oldValue: ManagedBitmapEntry,
                newValue: ManagedBitmapEntry?
            ) {
                synchronized(cacheLock) {
                    if (oldValue !== newValue) {
                        oldValue.inCache = false
                        oldValue.recycleIfUnreferencedLocked()
                    }
                }
            }
        }

    fun cacheKey(filePath: String, maxDimPx: Int): String = "$filePath@$maxDimPx"

    fun acquireCached(key: String): ManagedBitmapEntry? = synchronized(cacheLock) {
        lruCache.get(key)?.takeIf { !it.bitmap.isRecycled }?.also { it.activePins++ }
    }

    fun putAndAcquire(key: String, bitmap: Bitmap): ManagedBitmapEntry = synchronized(cacheLock) {
        val existing = lruCache.get(key)?.takeIf { !it.bitmap.isRecycled }
        if (existing != null) {
            if (existing.bitmap !== bitmap && !bitmap.isRecycled) bitmap.recycle()
            existing.activePins++
            return@synchronized existing
        }
        ManagedBitmapEntry(bitmap).apply { inCache = true; activePins = 1 }.also { lruCache.put(key, it) }
    }

    fun release(entry: ManagedBitmapEntry) = synchronized(cacheLock) {
        entry.activePins = (entry.activePins - 1).coerceAtLeast(0)
        entry.recycleIfUnreferencedLocked()
    }

    fun clear() = synchronized(cacheLock) { lruCache.evictAll() }

    internal fun resetForTesting(limitBytes: Int = PHOTO_CACHE_MAX_BYTES) = synchronized(cacheLock) {
        lruCache.evictAll()
        lruCache = buildCache(limitBytes)
    }
}

private class ThumbnailPinHolder {
    var entry: ManagedBitmapEntry? = null
    var disposed: Boolean = false
}

/**
 * Horizontal scrollable Visual Memories photo strip (`LazyRow`) displaying downsampled
 * workout thumbnails with date/name scrim overlays (`REQ-SPT-007.6`, `ATT-9840`).
 *
 * Tapping any thumbnail navigates straight to that workout's detail screen. Omitted when empty.
 */
@Composable
fun PhotoMemoriesStripSection(
    photos: List<SportingPhotoMemory>,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (photos.isEmpty()) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)

    Column(
        modifier = modifier.fillMaxWidth().testTag("sporting_journey_photos_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        InsightCardHeader(
            icon = Icons.Default.PhotoLibrary,
            iconTint = palette.accent,
            title = stringResource(R.string.sporting_journey_photos_title),
            pillLabel = stringResource(R.string.sporting_journey_photos_count, photos.size),
            pillColor = palette.accent
        )
        Text(
            text = stringResource(R.string.sporting_journey_photos_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("sporting_journey_photos_row"),
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items = photos, key = { it.photoId }) { memory ->
                PhotoMemoryTile(memory = memory, palette = palette, onClick = { onWorkoutClick(memory.workoutId) })
            }
        }
    }
}

@Composable
private fun PhotoMemoryTile(memory: SportingPhotoMemory, palette: TTColor.SportingJourneyPalette, onClick: () -> Unit) {
    val scrim = Brush.verticalGradient(
        listOf(
            TTColor.VaultPassportBgStart.copy(alpha = SCRIM_TOP_ALPHA),
            TTColor.VaultPassportBgStart.copy(alpha = SCRIM_BOTTOM_ALPHA)
        )
    )
    Card(
        modifier = Modifier
            .width(PHOTO_CARD_WIDTH_DP.dp)
            .height(PHOTO_CARD_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(PHOTO_CARD_RADIUS_DP.dp))
            .clickable(onClick = onClick)
            .testTag("sporting_journey_photo_tile_${memory.photoId}"),
        shape = RoundedCornerShape(PHOTO_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.statSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            SampledPhotoThumbnail(
                filePath = memory.filePath,
                contentDescription = memory.workoutName.ifBlank { memory.dateFormatted },
                targetDp = PHOTO_CARD_HEIGHT_DP.dp
            )
            Column(
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomStart)
                    .background(scrim).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (memory.workoutName.isNotBlank()) {
                    Text(
                        text = memory.workoutName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = TTColor.VaultPassportOnBg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (memory.dateFormatted.isNotBlank()) {
                    Text(
                        text = memory.dateFormatted,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = TTColor.VaultPassportOnBg.copy(alpha = SCRIM_SUBTITLE_ALPHA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Decodes and caches a downsampled thumbnail off the main thread (`Dispatchers.IO`) via
 * [SportingJourneyPhotoThumbnailCache] and [PhotoTrackOverlayComposer.decodeSampledBitmap],
 * propagating [CancellationException] and unpinning via [DisposableEffect] (`REQ-SPT-007.6`, `REQ-SPT-010.1`).
 */
@Suppress("LongParameterList")
@Composable
internal fun SampledPhotoThumbnail(
    filePath: String,
    contentDescription: String,
    targetDp: Dp,
    modifier: Modifier = Modifier,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    bitmapDecoder: suspend (Context, String, Int) -> Bitmap? = ::decodeThumbnailFromDisk
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val maxDimPx = remember(targetDp, density) {
        (targetDp.value * density.density).roundToInt().coerceIn(PHOTO_MIN_DECODE_PX, PHOTO_MAX_DECODE_PX)
    }
    val cacheKey = remember(filePath, maxDimPx) { SportingJourneyPhotoThumbnailCache.cacheKey(filePath, maxDimPx) }
    val pinHolder = remember(filePath, maxDimPx) { ThumbnailPinHolder() }
    var bitmap by remember(filePath, maxDimPx) { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(filePath, maxDimPx) {
        onDispose {
            pinHolder.disposed = true
            pinHolder.entry?.let(SportingJourneyPhotoThumbnailCache::release)
            pinHolder.entry = null
        }
    }
    LaunchedEffect(filePath, maxDimPx) {
        acquireOrDecodeThumbnail(context, cacheKey, filePath, maxDimPx, pinHolder, ioDispatcher, bitmapDecoder)
            ?.let { bitmap = it.bitmap }
    }
    PhotoThumbnailVisual(bitmap?.takeIf { !it.isRecycled }, contentDescription, modifier)
}

@Suppress("LongParameterList")
private suspend fun acquireOrDecodeThumbnail(
    context: Context,
    cacheKey: String,
    filePath: String,
    maxDimPx: Int,
    pinHolder: ThumbnailPinHolder,
    ioDispatcher: CoroutineDispatcher,
    bitmapDecoder: suspend (Context, String, Int) -> Bitmap?
): ManagedBitmapEntry? {
    SportingJourneyPhotoThumbnailCache.acquireCached(cacheKey)?.let { return pinOrRelease(pinHolder, it) }
    val decoded = decodeThumbnailCancellably(context, filePath, maxDimPx, ioDispatcher, bitmapDecoder)
    return when {
        decoded == null -> null
        !kotlinx.coroutines.currentCoroutineContext().isActive || pinHolder.disposed -> {
            if (!decoded.isRecycled) decoded.recycle()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            null
        }
        else -> pinOrRelease(pinHolder, SportingJourneyPhotoThumbnailCache.putAndAcquire(cacheKey, decoded))
    }
}

private fun pinOrRelease(pinHolder: ThumbnailPinHolder, entry: ManagedBitmapEntry): ManagedBitmapEntry? =
    if (pinHolder.disposed) SportingJourneyPhotoThumbnailCache.release(entry).let { null }
    else entry.also { pinHolder.entry = it }

@Composable
private fun PhotoThumbnailVisual(safeBitmap: Bitmap?, contentDescription: String, modifier: Modifier) {
    if (safeBitmap != null) {
        val imageBitmap = remember(safeBitmap) { safeBitmap.asImageBitmap() }
        Image(imageBitmap, contentDescription, modifier = modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceVariant) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.PhotoCamera, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Suppress("TooGenericExceptionCaught")
internal suspend fun decodeThumbnailCancellably(
    context: Context,
    filePath: String,
    maxDimPx: Int,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    bitmapDecoder: suspend (Context, String, Int) -> Bitmap? = ::decodeThumbnailFromDisk
): Bitmap? = withContext(ioDispatcher) {
    ensureActive()
    val decoded = try {
        bitmapDecoder(context, filePath, maxDimPx)
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    }
    if (decoded != null && !isActive) {
        if (!decoded.isRecycled) decoded.recycle()
        ensureActive()
    }
    decoded
}

private fun decodeThumbnailFromDisk(context: Context, filePath: String, maxDimPx: Int): Bitmap? =
    File(filePath).takeIf { it.exists() && it.isFile }?.let {
        PhotoTrackOverlayComposer.decodeSampledBitmap(context, Uri.fromFile(it), maxDim = maxDimPx)
    }

private fun previewPhotoMemories(): List<SportingPhotoMemory> = listOf(
    SportingPhotoMemory(
        photoId = 1L,
        workoutId = 101L,
        filePath = "",
        dateFormatted = "18 Oct 2025",
        workoutName = "Alpine Pass Dawn"
    ),
    SportingPhotoMemory(
        photoId = 2L,
        workoutId = 102L,
        filePath = "",
        dateFormatted = "02 Nov 2025",
        workoutName = "Forest Gravel Loop"
    )
)

@Preview(name = "Photo Strip Light", showBackground = true, widthDp = 360)
@Composable
private fun PhotoMemoriesStripLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        PhotoMemoriesStripSection(
            photos = previewPhotoMemories(),
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Photo Strip Dark", showBackground = true, widthDp = 360)
@Composable
private fun PhotoMemoriesStripDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        PhotoMemoriesStripSection(
            photos = previewPhotoMemories(),
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Photo Strip AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun PhotoMemoriesStripAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PhotoMemoriesStripSection(
            photos = previewPhotoMemories(),
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
