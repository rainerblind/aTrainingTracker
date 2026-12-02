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
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarkerBitmap
import com.atrainingtracker.trainingtracker.ui.map.createWaypointBadgeBitmap
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** Compose test tag identifying the zero-OpenGL Offline OSM preview surface (`REQ-MAP-078.4`). */
const val OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG = "offline_osm_preview_canvas"

private const val MAX_CONCURRENT_PREVIEW_DECODES = 2
private const val MAX_MARKER_BITMAP_CACHE_ENTRIES = 32
private const val FALLBACK_MARKER_RADIUS_DP = 5f
private const val PREVIEW_WAYPOINT_SIZE_DP = 20
private const val ATTRIBUTION_PADDING_DP = 6
private const val MIN_POLYLINE_POINTS = 2

/** Bounded off-main-thread dispatcher preventing coroutine storms during fast `LazyColumn` flings. */
@OptIn(ExperimentalCoroutinesApi::class)
val OFFLINE_PREVIEW_TILE_DISPATCHER: CoroutineDispatcher =
    Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_PREVIEW_DECODES)

/** Marker descriptor rendered on [OfflineOsmPreviewCanvas] without `BitmapDescriptorFactory`. */
@Immutable
sealed interface OfflineOsmPreviewMarker {
    val position: LatLng

    /** Teardrop sensor pin anchored at bottom-center `(0.5f, 1.0f)` matching Google Maps `Marker`. */
    @Immutable
    data class SensorPin(
        override val position: LatLng,
        @param:DrawableRes val iconResId: Int,
        val pinColor: Color,
        val iconColor: Color = Color.White
    ) : OfflineOsmPreviewMarker

    /** Circular route waypoint badge anchored at center `(0.5f, 0.5f)` matching `RouteWaypointsLayer`. */
    @Immutable
    data class WaypointBadge(
        override val position: LatLng,
        val waypointType: WaypointType,
        val sizeDp: Int = PREVIEW_WAYPOINT_SIZE_DP
    ) : OfflineOsmPreviewMarker
}

/** Bounded preview marker `ImageBitmap` cache cleared by `MapMemoryTrimHelper` without `.recycle()`. */
internal object OfflineOsmPreviewMarkerCache {
    private data class Key(val kind: Int, val a: Int, val b: Int, val c: Int, val densityBits: Int)

    private val cache: MutableMap<Key, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<Key, ImageBitmap>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>?): Boolean =
                size > MAX_MARKER_BITMAP_CACHE_ENTRIES
        }
    )

    fun getOrCreateSensorPin(context: Context, @DrawableRes iconResId: Int, pin: Color, icon: Color): ImageBitmap? {
        val density = runCatching { context.resources.displayMetrics.density }.getOrNull()
        return density?.let { d ->
            val key = Key(1, iconResId, pin.toArgb(), icon.toArgb(), java.lang.Float.floatToRawIntBits(d))
            cache[key] ?: runCatching { createSensorMarkerBitmap(context, iconResId, pin, icon).asImageBitmap() }
                .getOrNull()?.also { cache[key] = it }
        }
    }

    fun getOrCreateWaypointBadge(context: Context, type: WaypointType, sizeDp: Int): ImageBitmap? {
        val density = runCatching { context.resources.displayMetrics.density }.getOrNull()
        return density?.let { d ->
            val key = Key(2, type.ordinal, sizeDp, 0, java.lang.Float.floatToRawIntBits(d))
            cache[key] ?: runCatching { createWaypointBadgeBitmap(context, type, sizeDp).asImageBitmap() }
                .getOrNull()?.also { cache[key] = it }
        }
    }

    fun clear() = cache.clear()
    fun size(): Int = cache.size
}

private data class PreparedPreviewPath(val path: Path, val color: Color, val stroke: Stroke)
private data class PreparedPreviewMarker(
    val offset: Offset, val bitmap: ImageBitmap?, val anchorBottomCenter: Boolean, val fallbackColor: Color
)
private data class TileFetchBatchResult(val tiles: Map<Long, ImageBitmap>, val allTilesUnsupported: Boolean)

/**
 * Reusable zero-OpenGL Jetpack Compose `Canvas` preview stitching Mapsforge Web Mercator tiles off
 * the main thread (`REQ-MAP-078.3`, `REQ-MAP-078.4`). Reusable by `PathPreviewMap` (`ATT-9851`)
 * and `PeriodSummaryCard` / `KnownLocationsScreen` (`ATT-9852`).
 */
@Composable
fun OfflineOsmPreviewCanvas(
    viewport: OfflineOsmPreviewViewport?, provider: MapsforgeOfflineTileProvider, providerRevision: Long,
    isDark: Boolean, modifier: Modifier = Modifier, polylines: List<PreviewPolyline> = emptyList(),
    markers: List<OfflineOsmPreviewMarker> = emptyList(), showAttribution: Boolean = true,
    onMapClick: (() -> Unit)? = null, onMapLongClick: (() -> Unit)? = null,
    onAllTilesUnsupported: (() -> Unit)? = null,
    tileDispatcher: CoroutineDispatcher = OFFLINE_PREVIEW_TILE_DISPATCHER, isThemeReady: Boolean = true,
    overlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)? = null
) {
    val context = LocalContext.current
    remember(context) { OfflineOsmPreviewTileCache.ensureConfigured(context); true }
    val currentOnAllTilesUnsupported by rememberUpdatedState(onAllTilesUnsupported)

    val initialCached = remember(viewport, provider, providerRevision, isDark, isThemeReady) {
        if (isThemeReady) lookupCachedTiles(viewport, provider, providerRevision, isDark) else emptyMap()
    }
    var decodedTiles by remember(viewport, provider, providerRevision, isDark, isThemeReady) {
        mutableStateOf(initialCached)
    }

    LaunchedEffect(viewport, provider, providerRevision, isDark, isThemeReady) {
        val ready = isThemeReady && viewport != null &&
            viewport.tiles.isNotEmpty() && initialCached.size < viewport.tiles.size
        if (!ready) return@LaunchedEffect
        val batch = withContext(tileDispatcher) {
            fetchMissingTiles(viewport, initialCached, provider, providerRevision, isDark)
        }
        ensureActive()
        if (batch.allTilesUnsupported && provider.installedMapCount > 0) {
            currentOnAllTilesUnsupported?.invoke(); return@LaunchedEffect
        }
        if (batch.tiles.size != decodedTiles.size) decodedTiles = batch.tiles
    }

    val preparedPaths = remember(viewport, polylines) { preparePreviewPaths(viewport, polylines) }
    val preparedMarkers = remember(viewport, markers, context) { preparePreviewMarkers(viewport, markers, context) }
    val backgroundColor = if (isDark) TTColor.DarkMapCanvas else MaterialTheme.colorScheme.surfaceContainerLow

    Box(
        modifier = modifier.background(backgroundColor).clipToBounds()
            .then(buildPreviewGestureModifier(onMapClick, onMapLongClick))
            .testTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (viewport != null) {
                drawStitchedPreview(viewport, decodedTiles, preparedPaths, preparedMarkers, overlayContent)
            }
        }
        if (showAttribution) {
            OfflineOsmAttributionBadge(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = ATTRIBUTION_PADDING_DP.dp, bottom = ATTRIBUTION_PADDING_DP.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun buildPreviewGestureModifier(onMapClick: (() -> Unit)?, onMapLongClick: (() -> Unit)?): Modifier = when {
    onMapLongClick != null ->
        Modifier.combinedClickable(onClick = onMapClick ?: {}, onLongClick = onMapLongClick)
    onMapClick != null -> Modifier.clickable(onClick = onMapClick)
    else -> Modifier
}

private fun preparePreviewPaths(
    viewport: OfflineOsmPreviewViewport?, polylines: List<PreviewPolyline>
): List<PreparedPreviewPath> =
    if (viewport == null || polylines.isEmpty()) emptyList()
    else polylines.sortedBy { it.zIndex }.mapNotNull { buildPreparedPath(viewport, it) }

private fun preparePreviewMarkers(
    viewport: OfflineOsmPreviewViewport?, markers: List<OfflineOsmPreviewMarker>, context: Context
): List<PreparedPreviewMarker> =
    if (viewport == null || markers.isEmpty()) emptyList()
    else markers.map { buildPreparedMarker(viewport, it, context) }

private fun DrawScope.drawStitchedPreview(
    viewport: OfflineOsmPreviewViewport,
    decodedTiles: Map<Long, ImageBitmap>,
    preparedPaths: List<PreparedPreviewPath>,
    preparedMarkers: List<PreparedPreviewMarker>,
    overlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)?
) {
    viewport.tiles.forEach { placement ->
        val bm = decodedTiles[MapsforgeOfflineTileProvider.packTileKey(placement.x, placement.y, placement.zoom)]
        if (bm != null) {
            drawImage(
                image = bm,
                dstOffset = IntOffset(placement.dstLeftPx, placement.dstTopPx),
                dstSize = IntSize(placement.dstWidthPx, placement.dstHeightPx),
                filterQuality = FilterQuality.Medium
            )
        }
    }
    preparedPaths.forEach { drawPath(path = it.path, color = it.color, style = it.stroke) }
    val fallbackRadiusPx = FALLBACK_MARKER_RADIUS_DP.dp.toPx()
    preparedMarkers.forEach { marker ->
        val bm = marker.bitmap
        if (bm != null) {
            val dstX = (marker.offset.x - bm.width / 2f).roundToInt().toFloat()
            val dstY = (if (marker.anchorBottomCenter) marker.offset.y - bm.height
            else marker.offset.y - bm.height / 2f).roundToInt().toFloat()
            drawImage(image = bm, topLeft = Offset(dstX, dstY))
        } else {
            drawCircle(color = marker.fallbackColor, radius = fallbackRadiusPx, center = marker.offset)
        }
    }
    overlayContent?.invoke(this, viewport)
}

private fun lookupCachedTiles(
    viewport: OfflineOsmPreviewViewport?, provider: MapsforgeOfflineTileProvider, revision: Long, isDark: Boolean
): Map<Long, ImageBitmap> {
    if (viewport == null || viewport.tiles.isEmpty()) return emptyMap()
    return buildMap(viewport.tiles.size) {
        viewport.tiles.forEach { p ->
            OfflineOsmPreviewTileCache.get(provider, revision, isDark, p.x, p.y, p.zoom)?.let {
                put(MapsforgeOfflineTileProvider.packTileKey(p.x, p.y, p.zoom), it)
            }
        }
    }
}

private suspend fun fetchMissingTiles(
    viewport: OfflineOsmPreviewViewport, initialCached: Map<Long, ImageBitmap>,
    provider: MapsforgeOfflineTileProvider, revision: Long, isDark: Boolean
): TileFetchBatchResult {
    val result = HashMap<Long, ImageBitmap>(viewport.tiles.size).apply { putAll(initialCached) }
    var anySupported = initialCached.isNotEmpty()
    for (p in viewport.tiles) {
        coroutineContext.ensureActive()
        val tileKey = MapsforgeOfflineTileProvider.packTileKey(p.x, p.y, p.zoom)
        if (result.containsKey(tileKey) || !provider.supportsTile(p.x, p.y, p.zoom)) continue
        anySupported = true
        coroutineContext.ensureActive()
        val tile = provider.getTile(p.x, p.y, p.zoom)
        coroutineContext.ensureActive()
        val bytes = if (tile != TileProvider.NO_TILE) tile.data else null
        if (bytes != null) {
            OfflineOsmPreviewTileCache.decodeAndPut(provider, revision, isDark, p.x, p.y, p.zoom, bytes)
                ?.let { result[tileKey] = it }
        }
    }
    return TileFetchBatchResult(result, allTilesUnsupported = !anySupported)
}

private fun buildPreparedPath(viewport: OfflineOsmPreviewViewport, poly: PreviewPolyline): PreparedPreviewPath? {
    if (poly.points.size < MIN_POLYLINE_POINTS) return null
    val path = Path()
    poly.points.forEachIndexed { idx, pt ->
        val o = viewport.project(pt)
        if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
    }
    val stroke = if (poly.roundCaps) Stroke(poly.widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    else Stroke(poly.widthPx)
    return PreparedPreviewPath(path, poly.color, stroke)
}

private fun buildPreparedMarker(
    viewport: OfflineOsmPreviewViewport, marker: OfflineOsmPreviewMarker, context: Context
): PreparedPreviewMarker {
    val offset = viewport.project(marker.position)
    return when (marker) {
        is OfflineOsmPreviewMarker.SensorPin -> PreparedPreviewMarker(
            offset, OfflineOsmPreviewMarkerCache.getOrCreateSensorPin(
                context, marker.iconResId, marker.pinColor, marker.iconColor
            ), true, marker.pinColor
        )
        is OfflineOsmPreviewMarker.WaypointBadge -> PreparedPreviewMarker(
            offset, OfflineOsmPreviewMarkerCache.getOrCreateWaypointBadge(
                context, marker.waypointType, marker.sizeDp
            ), false, TTColor.ApexPoint
        )
    }
}

@Suppress("MagicNumber")
@Composable
private fun OfflineOsmPreviewSample(darkTheme: Boolean, amoled: Boolean = false) {
    val points = remember {
        listOf(LatLng(43.7320, 7.4160), LatLng(43.7384, 7.4246), LatLng(43.7440, 7.4320), LatLng(43.7355, 7.4290))
    }
    val viewport = remember {
        OfflineOsmPreviewProjection.computeViewportForBounds(
            LatLngBounds(LatLng(43.7320, 7.4160), LatLng(43.7440, 7.4320)), 720, 360, 24, 2f
        )
    }
    val provider = remember {
        MapsforgeOfflineTileProvider(engineFactory = { _, _, _, _ -> null }, resourceCacheClearer = {})
    }
    val trackColor = if (darkTheme) TTColor.DarkMapTrackCyan else TTColor.RouteSelected
    ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
        OfflineOsmPreviewCanvas(
            viewport = viewport, provider = provider, providerRevision = 0L, isDark = darkTheme,
            modifier = Modifier.width(360.dp).height(180.dp),
            polylines = listOf(PreviewPolyline(points, trackColor, 8f, true)),
            markers = listOf(
                OfflineOsmPreviewMarker.SensorPin(points.first(), R.drawable.control_start, TTColor.StartPoint),
                OfflineOsmPreviewMarker.SensorPin(points.last(), R.drawable.control_stop, TTColor.EndPoint)
            )
        )
    }
}

@Preview(name = "OfflineOsmPreview Light", showBackground = true)
@Composable
private fun OfflineOsmPreviewLightPreview() = OfflineOsmPreviewSample(darkTheme = false)
@Preview(name = "OfflineOsmPreview Dark", showBackground = true)
@Composable
private fun OfflineOsmPreviewDarkPreview() = OfflineOsmPreviewSample(darkTheme = true)
@Preview(name = "OfflineOsmPreview AMOLED", showBackground = true)
@Composable
private fun OfflineOsmPreviewAmoledPreview() = OfflineOsmPreviewSample(darkTheme = true, amoled = true)
