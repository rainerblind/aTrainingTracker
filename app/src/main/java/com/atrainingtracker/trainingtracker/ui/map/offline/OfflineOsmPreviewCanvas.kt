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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_COMPACT_DOT_DIAMETER_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_COMPACT_DOT_RING_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_PRIMARY_ROUTE_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.map.createCenteredHeartGlyphBitmap
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarkerBitmap
import com.atrainingtracker.trainingtracker.ui.map.createWaypointBadgeBitmap
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewMarkerRingColor
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewPolylineCasingWidthPx
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewPolylineCoreWidthPx
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewRouteCasingColor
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
import kotlin.math.abs
import kotlin.math.roundToInt

/** Compose test tag identifying the zero-OpenGL Offline OSM preview surface (`REQ-MAP-078.4`). */
const val OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG = "offline_osm_preview_canvas"

private const val MAX_CONCURRENT_PREVIEW_DECODES = 2
private const val MAX_MARKER_BITMAP_CACHE_ENTRIES = 32
private const val FALLBACK_MARKER_RADIUS_DP = 5f
private const val PREVIEW_WAYPOINT_SIZE_DP = 20
private const val DEFAULT_HEART_MARKER_ALPHA = 0.85f
private const val DEFAULT_HEART_MARKER_SIZE_DP = 16
private const val ATTRIBUTION_PADDING_DP = 6
private const val COMPACT_ATTRIBUTION_PADDING_DP = 4
private const val MIN_POLYLINE_POINTS = 2
private const val MARKER_KIND_SENSOR_PIN = 1
private const val MARKER_KIND_WAYPOINT = 2
private const val MARKER_KIND_HEART = 3
private const val LIGHT_TILE_MUTED_SATURATION = 0.30f
private const val LIGHT_TILE_SCRIM_ALPHA = 0.28f
private const val DARK_TILE_MUTED_SATURATION = 0.45f
private const val DARK_TILE_SCRIM_ALPHA = 0.18f
private const val HALF_DIVISOR = 2f

/** Theme-aware base-tile desaturation & scrim parameters for route preview legibility (`REQ-MAP-083.1`, `.2`). */
@Immutable
internal data class OfflineOsmTileMuteStyle(
    val saturation: Float,
    val scrimColor: Color,
    val scrimAlpha: Float
)

internal fun resolveOfflineOsmTileMuteStyle(isDark: Boolean): OfflineOsmTileMuteStyle = if (isDark) {
    OfflineOsmTileMuteStyle(
        saturation = DARK_TILE_MUTED_SATURATION,
        scrimColor = TTColor.PreviewTileDimDark,
        scrimAlpha = DARK_TILE_SCRIM_ALPHA
    )
} else {
    OfflineOsmTileMuteStyle(
        saturation = LIGHT_TILE_MUTED_SATURATION,
        scrimColor = TTColor.PreviewTileWashLight,
        scrimAlpha = LIGHT_TILE_SCRIM_ALPHA
    )
}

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

    /** Concentric Material heart glyph anchored at `(0.5f, 0.5f)` matching `KnownLocationThumbnailMap`. */
    @Immutable
    data class CenteredHeart(
        override val position: LatLng,
        val heartColor: Color = TTColor.GeofencePin,
        val outlineColor: Color = Color.White,
        val alpha: Float = DEFAULT_HEART_MARKER_ALPHA,
        val sizeDp: Int = DEFAULT_HEART_MARKER_SIZE_DP
    ) : OfflineOsmPreviewMarker

    /** Compact ringed circular endpoint dot anchored at center `(0.5f, 0.5f)` (`REQ-MAP-083.4`). */
    @Immutable
    data class CompactDot(
        override val position: LatLng,
        val fillColor: Color,
        val ringColor: Color,
        val diameterDp: Float = PREVIEW_COMPACT_DOT_DIAMETER_DP,
        val ringWidthDp: Float = PREVIEW_COMPACT_DOT_RING_WIDTH_DP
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
            val key = Key(
                MARKER_KIND_SENSOR_PIN, iconResId, pin.toArgb(), icon.toArgb(),
                java.lang.Float.floatToRawIntBits(d)
            )
            cache[key] ?: runCatching { createSensorMarkerBitmap(context, iconResId, pin, icon).asImageBitmap() }
                .getOrNull()?.also { cache[key] = it }
        }
    }

    fun getOrCreateWaypointBadge(context: Context, type: WaypointType, sizeDp: Int): ImageBitmap? {
        val density = runCatching { context.resources.displayMetrics.density }.getOrNull()
        return density?.let { d ->
            val key = Key(MARKER_KIND_WAYPOINT, type.ordinal, sizeDp, 0, java.lang.Float.floatToRawIntBits(d))
            cache[key] ?: runCatching { createWaypointBadgeBitmap(context, type, sizeDp).asImageBitmap() }
                .getOrNull()?.also { cache[key] = it }
        }
    }

    fun getOrCreateCenteredHeart(
        context: Context,
        heartColor: Color,
        outlineColor: Color,
        alpha: Float,
        sizeDp: Int
    ): ImageBitmap? {
        val density = runCatching { context.resources.displayMetrics.density }.getOrNull()
        return density?.let { d ->
            val key = Key(
                MARKER_KIND_HEART,
                heartColor.copy(alpha = alpha).toArgb(),
                outlineColor.toArgb(),
                sizeDp,
                java.lang.Float.floatToRawIntBits(d)
            )
            cache[key] ?: runCatching {
                createCenteredHeartGlyphBitmap(context, heartColor, outlineColor, alpha, sizeDp).asImageBitmap()
            }.getOrNull()?.also { cache[key] = it }
        }
    }

    fun clear() = cache.clear()
    fun size(): Int = cache.size
}

internal data class PreparedPreviewPath(
    val path: Path,
    val color: Color,
    val stroke: Stroke,
    val casingColor: Color? = null,
    val casingStroke: Stroke? = null
)
internal data class PreparedCompactDot(
    val fillColor: Color,
    val ringColor: Color,
    val fillRadiusPx: Float,
    val outerRadiusPx: Float
)
internal data class PreparedPreviewMarker(
    val offset: Offset,
    val bitmap: ImageBitmap?,
    val anchorBottomCenter: Boolean,
    val fallbackColor: Color,
    val compactDot: PreparedCompactDot? = null
)
private data class TileFetchBatchResult(val tiles: Map<Long, ImageBitmap>, val allTilesUnsupported: Boolean)
private data class PreviewTileFetchRequest(
    val context: Context,
    val provider: MapsforgeOfflineTileProvider,
    val revision: Long,
    val isDark: Boolean,
    val renderTheme: OfflineMapRenderTheme?
)
private data class PreviewDrawLayers(
    val baseTiles: Map<Long, ImageBitmap>,
    val overlayTiles: Map<Long, ImageBitmap>,
    val baseTileColorFilter: ColorFilter?,
    val baseTileScrimColor: Color?,
    val preparedPaths: List<PreparedPreviewPath>,
    val preparedMarkers: List<PreparedPreviewMarker>,
    val underlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)?,
    val overlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)?
)

/**
 * Reusable zero-OpenGL Jetpack Compose `Canvas` preview stitching Mapsforge Web Mercator tiles off
 * the main thread (`REQ-MAP-078.3`, `REQ-MAP-078.4`, `REQ-MAP-083`). Shared by `PathPreviewMap`
 * (`ATT-9851`), `PeriodSummaryCard`, and `KnownLocationsScreen` (`ATT-9852`).
 */
@Composable
fun OfflineOsmPreviewCanvas(
    viewport: OfflineOsmPreviewViewport?, provider: MapsforgeOfflineTileProvider, providerRevision: Long,
    isDark: Boolean, modifier: Modifier = Modifier, polylines: List<PreviewPolyline> = emptyList(),
    markers: List<OfflineOsmPreviewMarker> = emptyList(), showAttribution: Boolean = true,
    onMapClick: (() -> Unit)? = null, onMapLongClick: (() -> Unit)? = null,
    onAllTilesUnsupported: (() -> Unit)? = null,
    tileDispatcher: CoroutineDispatcher = OFFLINE_PREVIEW_TILE_DISPATCHER, isThemeReady: Boolean = true,
    overlayTileProvider: TileProvider? = null,
    compactAttribution: Boolean = false,
    muteBaseTiles: Boolean = false,
    underlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)? = null,
    overlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)? = null,
    renderTheme: OfflineMapRenderTheme? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    remember(context) { OfflineOsmPreviewTileCache.ensureConfigured(context); true }
    val fetchRequest = remember(context, provider, providerRevision, isDark, renderTheme) {
        PreviewTileFetchRequest(context, provider, providerRevision, isDark, renderTheme)
    }
    val decodedTiles = rememberDecodedBaseTiles(
        viewport, fetchRequest, isThemeReady, tileDispatcher, onAllTilesUnsupported
    )
    val decodedOverlayTiles = rememberDecodedOverlayTiles(viewport, overlayTileProvider, tileDispatcher)
    val muteStyle = remember(muteBaseTiles, isDark) {
        if (muteBaseTiles) resolveOfflineOsmTileMuteStyle(isDark) else null
    }
    val baseTileColorFilter = remember(muteStyle) {
        muteStyle?.let { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(it.saturation) }) }
    }
    val baseTileScrimColor = muteStyle?.let { it.scrimColor.copy(alpha = it.scrimAlpha) }
    val casingColor = resolvePreviewRouteCasingColor(isDark)
    val preparedPaths = remember(viewport, polylines, density, casingColor) {
        preparePreviewPaths(viewport, polylines, density, casingColor)
    }
    val preparedMarkers = remember(viewport, markers, context, density) {
        preparePreviewMarkers(viewport, markers, context, density)
    }
    val layers = PreviewDrawLayers(
        decodedTiles, decodedOverlayTiles, baseTileColorFilter, baseTileScrimColor,
        preparedPaths, preparedMarkers, underlayContent, overlayContent
    )
    val backgroundColor = if (isDark) TTColor.DarkMapCanvas else MaterialTheme.colorScheme.surfaceContainerLow
    val attributionPad = if (compactAttribution) COMPACT_ATTRIBUTION_PADDING_DP.dp else ATTRIBUTION_PADDING_DP.dp

    Box(
        modifier = modifier.background(backgroundColor).clipToBounds()
            .then(buildPreviewGestureModifier(onMapClick, onMapLongClick))
            .testTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (viewport != null) drawStitchedPreview(viewport, layers)
        }
        if (showAttribution) {
            OfflineOsmAttributionBadge(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = attributionPad, bottom = attributionPad),
                compact = compactAttribution
            )
        }
    }
}

@Composable
private fun rememberDecodedBaseTiles(
    viewport: OfflineOsmPreviewViewport?,
    request: PreviewTileFetchRequest,
    isThemeReady: Boolean,
    tileDispatcher: CoroutineDispatcher,
    onAllTilesUnsupported: (() -> Unit)?
): Map<Long, ImageBitmap> {
    val currentOnAllTilesUnsupported by rememberUpdatedState(onAllTilesUnsupported)
    val initialCached = remember(viewport, request, isThemeReady) {
        if (isThemeReady) lookupCachedTiles(viewport, request) else emptyMap()
    }
    var decodedTiles by remember(viewport, request, isThemeReady) {
        mutableStateOf(initialCached)
    }
    LaunchedEffect(viewport, request, isThemeReady) {
        val ready = isThemeReady && viewport != null &&
            viewport.tiles.isNotEmpty() && initialCached.size < viewport.tiles.size
        if (!ready) return@LaunchedEffect
        val batch = withContext(tileDispatcher) {
            fetchMissingTiles(viewport, initialCached, request)
        }
        ensureActive()
        if (batch.allTilesUnsupported && request.provider.installedMapCount > 0) {
            currentOnAllTilesUnsupported?.invoke(); return@LaunchedEffect
        }
        if (batch.tiles.size != decodedTiles.size) decodedTiles = batch.tiles
    }
    return decodedTiles
}

@Composable
private fun rememberDecodedOverlayTiles(
    viewport: OfflineOsmPreviewViewport?,
    overlayTileProvider: TileProvider?,
    tileDispatcher: CoroutineDispatcher
): Map<Long, ImageBitmap> {
    var decodedOverlayTiles by remember(viewport, overlayTileProvider) {
        mutableStateOf<Map<Long, ImageBitmap>>(emptyMap())
    }
    LaunchedEffect(viewport, overlayTileProvider) {
        if (viewport == null || overlayTileProvider == null || viewport.tiles.isEmpty()) return@LaunchedEffect
        val fetched = withContext(tileDispatcher) {
            fetchOverlayTiles(viewport, overlayTileProvider)
        }
        ensureActive()
        decodedOverlayTiles = fetched
    }
    return decodedOverlayTiles
}

@OptIn(ExperimentalFoundationApi::class)
private fun buildPreviewGestureModifier(onMapClick: (() -> Unit)?, onMapLongClick: (() -> Unit)?): Modifier = when {
    onMapLongClick != null ->
        Modifier.combinedClickable(onClick = onMapClick ?: {}, onLongClick = onMapLongClick)
    onMapClick != null -> Modifier.clickable(onClick = onMapClick)
    else -> Modifier
}

private fun preparePreviewPaths(
    viewport: OfflineOsmPreviewViewport?,
    polylines: List<PreviewPolyline>,
    density: Float,
    casingColor: Color
): List<PreparedPreviewPath> =
    if (viewport == null || polylines.isEmpty()) emptyList()
    else polylines.sortedBy { it.zIndex }.mapNotNull { buildPreparedPath(viewport, it, density, casingColor) }

private fun preparePreviewMarkers(
    viewport: OfflineOsmPreviewViewport?,
    markers: List<OfflineOsmPreviewMarker>,
    context: Context,
    density: Float
): List<PreparedPreviewMarker> =
    if (viewport == null || markers.isEmpty()) emptyList()
    else markers.mapNotNull { buildPreparedMarker(viewport, it, context, density) }

private fun DrawScope.drawTileLayer(
    viewport: OfflineOsmPreviewViewport,
    tiles: Map<Long, ImageBitmap>,
    colorFilter: ColorFilter? = null
) {
    if (tiles.isEmpty()) return
    viewport.tiles.forEach { placement ->
        val bm = tiles[MapsforgeOfflineTileProvider.packTileKey(placement.x, placement.y, placement.zoom)]
        if (bm != null) {
            drawImage(
                image = bm,
                dstOffset = IntOffset(placement.dstLeftPx, placement.dstTopPx),
                dstSize = IntSize(placement.dstWidthPx, placement.dstHeightPx),
                colorFilter = colorFilter,
                filterQuality = FilterQuality.Medium
            )
        }
    }
}

private fun DrawScope.drawStitchedPreview(
    viewport: OfflineOsmPreviewViewport,
    layers: PreviewDrawLayers
) {
    drawTileLayer(viewport, layers.baseTiles, colorFilter = layers.baseTileColorFilter)
    if (layers.baseTiles.isNotEmpty()) {
        layers.baseTileScrimColor?.let { drawRect(color = it) }
    }
    drawTileLayer(viewport, layers.overlayTiles)
    layers.underlayContent?.invoke(this, viewport)
    layers.preparedPaths.forEach { prepared ->
        val casingColor = prepared.casingColor
        val casingStroke = prepared.casingStroke
        if (casingColor != null && casingStroke != null) {
            drawPath(path = prepared.path, color = casingColor, style = casingStroke)
        }
        drawPath(path = prepared.path, color = prepared.color, style = prepared.stroke)
    }
    val fallbackRadiusPx = FALLBACK_MARKER_RADIUS_DP.dp.toPx()
    layers.preparedMarkers.forEach { marker ->
        drawPreparedMarker(marker, fallbackRadiusPx)
    }
    layers.overlayContent?.invoke(this, viewport)
}

private fun DrawScope.drawPreparedMarker(marker: PreparedPreviewMarker, fallbackRadiusPx: Float) {
    val compactDot = marker.compactDot
    if (compactDot != null) {
        drawCircle(color = compactDot.ringColor, radius = compactDot.outerRadiusPx, center = marker.offset)
        drawCircle(color = compactDot.fillColor, radius = compactDot.fillRadiusPx, center = marker.offset)
        return
    }
    val bm = marker.bitmap
    if (bm != null) {
        val dstX = (marker.offset.x - bm.width / HALF_DIVISOR).roundToInt().toFloat()
        val dstY = (if (marker.anchorBottomCenter) marker.offset.y - bm.height
        else marker.offset.y - bm.height / HALF_DIVISOR).roundToInt().toFloat()
        drawImage(image = bm, topLeft = Offset(dstX, dstY))
    } else {
        drawCircle(color = marker.fallbackColor, radius = fallbackRadiusPx, center = marker.offset)
    }
}

private fun lookupCachedTiles(
    viewport: OfflineOsmPreviewViewport?,
    request: PreviewTileFetchRequest
): Map<Long, ImageBitmap> {
    if (viewport == null || viewport.tiles.isEmpty()) return emptyMap()
    return buildMap(viewport.tiles.size) {
        viewport.tiles.forEach { p ->
            OfflineOsmPreviewTileCache.get(
                provider = request.provider,
                revision = request.revision,
                isDark = request.isDark,
                x = p.x,
                y = p.y,
                zoom = p.zoom,
                renderTheme = request.renderTheme
            )?.let {
                put(MapsforgeOfflineTileProvider.packTileKey(p.x, p.y, p.zoom), it)
            }
        }
    }
}

private suspend fun fetchMissingTiles(
    viewport: OfflineOsmPreviewViewport,
    initialCached: Map<Long, ImageBitmap>,
    request: PreviewTileFetchRequest
): TileFetchBatchResult {
    val result = HashMap<Long, ImageBitmap>(viewport.tiles.size).apply { putAll(initialCached) }
    var anySupported = initialCached.isNotEmpty()
    val theme = request.renderTheme
    val themeKey = if (theme != null && !request.provider.isMutedTheme) {
        OfflineMapThemeManager.expectedThemeKey(theme, request.isDark)
    } else null
    for (p in viewport.tiles) {
        coroutineContext.ensureActive()
        val tileKey = MapsforgeOfflineTileProvider.packTileKey(p.x, p.y, p.zoom)
        if (result.containsKey(tileKey) || !request.provider.supportsTile(p.x, p.y, p.zoom)) continue
        anySupported = true
        coroutineContext.ensureActive()
        val tile = if (theme != null && themeKey != null) {
            request.provider.getTileForTheme(p.x, p.y, p.zoom, theme, request.isDark, themeKey) {
                OfflineMapThemeManager.resolveTheme(request.context, theme, request.isDark).xmlRenderTheme
            }
        } else {
            request.provider.getTile(p.x, p.y, p.zoom)
        }
        coroutineContext.ensureActive()
        val bytes = if (tile != TileProvider.NO_TILE) tile.data else null
        if (bytes != null) {
            OfflineOsmPreviewTileCache.decodeAndPut(
                provider = request.provider,
                revision = request.revision,
                isDark = request.isDark,
                x = p.x,
                y = p.y,
                zoom = p.zoom,
                pngBytes = bytes,
                renderTheme = theme
            )?.let { result[tileKey] = it }
        }
    }
    return TileFetchBatchResult(result, allTilesUnsupported = !anySupported)
}

private suspend fun fetchOverlayTiles(
    viewport: OfflineOsmPreviewViewport,
    overlayTileProvider: TileProvider
): Map<Long, ImageBitmap> {
    val result = HashMap<Long, ImageBitmap>(viewport.tiles.size)
    val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
    for (p in viewport.tiles) {
        coroutineContext.ensureActive()
        val tile = runCatching { overlayTileProvider.getTile(p.x, p.y, p.zoom) }.getOrNull()
        coroutineContext.ensureActive()
        val bytes = if (tile != null && tile != TileProvider.NO_TILE) tile.data else null
        if (bytes != null && bytes.isNotEmpty()) {
            val decoded = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
            if (decoded != null) {
                result[MapsforgeOfflineTileProvider.packTileKey(p.x, p.y, p.zoom)] = decoded.asImageBitmap()
            }
        }
    }
    return result
}

private const val PREVIEW_WRAP_VIEWPORT_FRACTION = 0.5f
private const val PREVIEW_ANTIMERIDIAN_JUMP_DEG = 180.0

private fun tracePreparedPath(
    viewport: OfflineOsmPreviewViewport,
    points: List<LatLng>,
    path: Path
): Boolean {
    var prevPt: LatLng? = null
    var prevOff: Offset? = null
    var hasSegment = false
    val wrapThresholdPx = viewport.widthPx.toFloat().coerceAtLeast(1f) * PREVIEW_WRAP_VIEWPORT_FRACTION
    for (pt in points) {
        val o = pt.takeIf { GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude) }
            ?.let { viewport.project(it) }?.takeIf { it.x.isFinite() && it.y.isFinite() }
        if (o == null) {
            prevPt = null; prevOff = null
        } else {
            val wraps = prevPt != null && prevOff != null &&
                abs(pt.longitude - prevPt.longitude) > PREVIEW_ANTIMERIDIAN_JUMP_DEG &&
                abs(o.x - prevOff.x) > wrapThresholdPx
            if (prevPt == null || wraps) path.moveTo(o.x, o.y) else { path.lineTo(o.x, o.y); hasSegment = true }
            prevPt = pt; prevOff = o
        }
    }
    return hasSegment
}

internal fun buildPreparedPath(
    viewport: OfflineOsmPreviewViewport,
    poly: PreviewPolyline,
    density: Float,
    casingColor: Color
): PreparedPreviewPath? {
    val path = Path()
    if (poly.points.size < MIN_POLYLINE_POINTS || !tracePreparedPath(viewport, poly.points, path)) return null
    val coreWidthPx = resolvePreviewPolylineCoreWidthPx(poly, density)
    val useRoundCaps = poly.roundCaps || poly.cased
    val stroke = if (useRoundCaps) Stroke(coreWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    else Stroke(coreWidthPx)
    val casingStroke = if (poly.cased) {
        Stroke(
            width = resolvePreviewPolylineCasingWidthPx(coreWidthPx, density),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    } else null
    return PreparedPreviewPath(
        path = path,
        color = poly.color,
        stroke = stroke,
        casingColor = if (poly.cased) casingColor else null,
        casingStroke = casingStroke
    )
}

internal fun buildPreparedMarker(
    viewport: OfflineOsmPreviewViewport,
    marker: OfflineOsmPreviewMarker,
    context: Context,
    density: Float
): PreparedPreviewMarker? {
    val offset = if (GeoUtils.isValidGpsCoordinate(marker.position.latitude, marker.position.longitude)) {
        viewport.project(marker.position).takeIf { it.x.isFinite() && it.y.isFinite() }
    } else null
    if (offset == null) return null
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
        is OfflineOsmPreviewMarker.CenteredHeart -> PreparedPreviewMarker(
            offset, OfflineOsmPreviewMarkerCache.getOrCreateCenteredHeart(
                context, marker.heartColor, marker.outlineColor, marker.alpha, marker.sizeDp
            ), false, marker.heartColor
        )
        is OfflineOsmPreviewMarker.CompactDot -> {
            val fillRadiusPx = (marker.diameterDp / HALF_DIVISOR) * density
            val outerRadiusPx = fillRadiusPx + marker.ringWidthDp * density
            PreparedPreviewMarker(
                offset = offset,
                bitmap = null,
                anchorBottomCenter = false,
                fallbackColor = marker.fillColor,
                compactDot = PreparedCompactDot(
                    fillColor = marker.fillColor,
                    ringColor = marker.ringColor,
                    fillRadiusPx = fillRadiusPx,
                    outerRadiusPx = outerRadiusPx
                )
            )
        }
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
    val ringColor = resolvePreviewMarkerRingColor(darkTheme)
    ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
        OfflineOsmPreviewCanvas(
            viewport = viewport, provider = provider, providerRevision = 0L, isDark = darkTheme,
            modifier = Modifier.width(360.dp).height(180.dp),
            polylines = listOf(
                PreviewPolyline(
                    points = points,
                    color = trackColor,
                    roundCaps = true,
                    widthDp = PREVIEW_PRIMARY_ROUTE_WIDTH_DP,
                    cased = true
                )
            ),
            markers = listOf(
                OfflineOsmPreviewMarker.CompactDot(points.first(), TTColor.StartPoint, ringColor),
                OfflineOsmPreviewMarker.CompactDot(points.last(), TTColor.EndPoint, ringColor)
            ),
            compactAttribution = true,
            muteBaseTiles = true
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
