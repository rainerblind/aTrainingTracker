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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntSize
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraPositionState
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sin

internal const val PREVIEW_BOUNDS_PADDING_PX = 20
internal const val WORLD_TILE_DP = 256.0
internal const val MIN_ESTIMATED_ZOOM = 1f
internal const val MAX_ESTIMATED_ZOOM = 17f
internal const val SINGLE_POINT_DEFAULT_ZOOM = 15f
internal const val MAX_CAMERA_RETRY_ATTEMPTS = 3
internal const val CAMERA_RETRY_DELAY_MS = 16L
internal const val DEFAULT_PREVIEW_WIDTH_DP = 360f
internal const val DEFAULT_PREVIEW_HEIGHT_DP = 200f
internal const val PREVIEW_PRIMARY_ROUTE_WIDTH_DP = 3.75f
internal const val PREVIEW_HEATMAP_ROUTE_WIDTH_DP = 2.5f
internal const val PREVIEW_CASING_EXTRA_WIDTH_DP = 2.75f
internal const val PREVIEW_COMPACT_DOT_DIAMETER_DP = 7.5f
internal const val PREVIEW_COMPACT_DOT_RING_WIDTH_DP = 1.75f

private const val MAX_MERCATOR_LATITUDE = 85.05112878
private const val MAX_LONGITUDE = 180.0
private const val FULL_WORLD_LONGITUDE_SPAN = 360.0
private const val ZERO_SPAN_EPSILON = 1e-6
private const val MERCATOR_Y_SCALE = 4.0 * Math.PI
private const val DOUBLE_FACTOR = 2.0
private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val POLYLINE_STROKE_WIDTH_PX = 8f

/**
 * Styled raw-coordinate polyline overlay for [PathPreviewMap], supporting multi-polyline cluster
 * heatmaps, density-scaled strokes, and 2-pass cased authoritative routes (`REQ-UI-2789.3`, `REQ-MAP-083.3`).
 */
data class PreviewPolyline(
    val points: List<LatLng>,
    val color: Color,
    val widthPx: Float = POLYLINE_STROKE_WIDTH_PX,
    val roundCaps: Boolean = false,
    val zIndex: Float = 0f,
    val widthDp: Float? = null,
    val cased: Boolean = false
)

internal fun resolvePreviewRouteCasingColor(isDark: Boolean): Color =
    if (isDark) TTColor.PreviewRouteCasingDark else TTColor.PreviewRouteCasingLight

internal fun resolvePreviewMarkerRingColor(isDark: Boolean): Color =
    if (isDark) TTColor.PreviewMarkerRingDark else TTColor.PreviewMarkerRingLight

internal fun resolvePreviewTrackColor(baseColor: Color, isDark: Boolean): Color =
    if (isDark && (baseColor == Color.Blue || baseColor == TTColor.RouteSelected)) {
        TTColor.DarkMapTrackCyan
    } else {
        baseColor
    }

internal fun shouldRenderPreviewApexMarker(apex: LatLng?, apexIconRes: Int): Boolean =
    apex != null && apexIconRes != R.drawable.ic_distance

internal fun resolvePreviewPolylineCoreWidthPx(poly: PreviewPolyline, density: Float): Float =
    poly.widthDp?.let { it * density } ?: poly.widthPx

internal fun resolvePreviewPolylineCasingWidthPx(coreWidthPx: Float, density: Float): Float =
    coreWidthPx + PREVIEW_CASING_EXTRA_WIDTH_DP * density

internal fun computeNormalizedLongitudeSpan(swLng: Double, neLng: Double): Double =
    if (neLng >= swLng) neLng - swLng else (FULL_WORLD_LONGITUDE_SPAN - swLng) + neLng

private fun isValidCoordinate(latLng: LatLng): Boolean =
    GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)

/**
 * Validates raw bounding-box coordinates and constructs a [LatLngBounds].
 * Rejects nulls, non-finite values, out-of-range coordinates, Null-Island corners (§5.9),
 * or inverted latitudes (`minLat > maxLat`). Antimeridian wraps (`minLng > maxLng`) are
 * preserved natively by [LatLngBounds].
 */
internal fun buildValidatedBounds(
    minLat: Double?,
    minLng: Double?,
    maxLat: Double?,
    maxLng: Double?
): LatLngBounds? {
    val coordsValid = GeoUtils.isValidGpsCoordinate(minLat, minLng) &&
        GeoUtils.isValidGpsCoordinate(maxLat, maxLng)
    return if (coordsValid && requireNotNull(minLat) <= requireNotNull(maxLat)) {
        LatLngBounds(LatLng(minLat, requireNotNull(minLng)), LatLng(maxLat, requireNotNull(maxLng)))
    } else {
        null
    }
}

internal fun validateBounds(bounds: LatLngBounds?): LatLngBounds? =
    bounds?.let {
        buildValidatedBounds(
            minLat = it.southwest.latitude,
            minLng = it.southwest.longitude,
            maxLat = it.northeast.latitude,
            maxLng = it.northeast.longitude
        )
    }

private fun resolveSinglePathBounds(
    allPaths: List<MappablePath>,
    hasExtraMarkers: Boolean
): LatLngBounds? {
    if (hasExtraMarkers || allPaths.size != 1) return null
    val singlePath = allPaths.first()
    return buildValidatedBounds(
        minLat = singlePath.minLat,
        minLng = singlePath.minLng,
        maxLat = singlePath.maxLat,
        maxLng = singlePath.maxLng
    )
}

private fun buildCompositePreviewBounds(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?
): LatLngBounds? {
    val boundsBuilder = LatLngBounds.Builder()
    var count = 0
    fun includeIfValid(point: LatLng) {
        if (isValidCoordinate(point)) {
            boundsBuilder.include(point)
            count++
        }
    }
    allPaths.forEach { it.latLngs.forEach(::includeIfValid) }
    additionalPaths.forEach { it.points.forEach(::includeIfValid) }
    listOfNotNull(start, end, apex).forEach(::includeIfValid)
    return if (count > 0) boundsBuilder.build() else null
}

/**
 * Synchronously resolves preview [LatLngBounds] prior to map composition in priority order:
 * 1) Validated explicit [targetBounds],
 * 2) Single-path precomputed bounds (`minLat..maxLng`) when no extra markers or [additionalPaths] exist,
 * 3) Composite bounds built across [allPaths], [additionalPaths], and [start]/[end]/[apex] markers.
 */
internal fun resolvePreviewBounds(
    targetBounds: LatLngBounds?,
    allPaths: List<MappablePath>,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?,
    additionalPaths: List<PreviewPolyline> = emptyList()
): LatLngBounds? {
    val hasExtraMarkersOrPaths = start != null || end != null || apex != null || additionalPaths.isNotEmpty()
    return validateBounds(targetBounds)
        ?: resolveSinglePathBounds(allPaths, hasExtraMarkersOrPaths)
        ?: buildCompositePreviewBounds(allPaths, additionalPaths, start, end, apex)
}

private fun mercatorYFraction(latDeg: Double): Double {
    val clamped = latDeg.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
    val sinLat = sin(Math.toRadians(clamped))
    return ln((1.0 + sinLat) / (1.0 - sinLat)) / MERCATOR_Y_SCALE
}

private fun computeBoundsCenter(bounds: LatLngBounds, lngSpan: Double): LatLng {
    val centerLat = (bounds.southwest.latitude + bounds.northeast.latitude) / DOUBLE_FACTOR
    val rawCenterLng = bounds.southwest.longitude + lngSpan / DOUBLE_FACTOR
    val centerLng = if (rawCenterLng > MAX_LONGITUDE) rawCenterLng - FULL_WORLD_LONGITUDE_SPAN else rawCenterLng
    return LatLng(centerLat, centerLng)
}

private fun computeMercatorAxisZoom(effectiveSpanDp: Double, fraction: Double): Double =
    if (fraction > ZERO_SPAN_EPSILON) {
        ln(effectiveSpanDp / WORLD_TILE_DP / fraction) / ln(DOUBLE_FACTOR)
    } else {
        Double.POSITIVE_INFINITY
    }

/**
 * Estimates an aspect-aware Web Mercator [CameraPosition] to seed Lite Mode maps before
 * Play Services completes layout/tile loading, avoiding initial `(0.0, 0.0), zoom = 0f` flashes.
 */
internal fun estimateInitialCameraPosition(
    bounds: LatLngBounds,
    widthDp: Float = DEFAULT_PREVIEW_WIDTH_DP,
    heightDp: Float = DEFAULT_PREVIEW_HEIGHT_DP,
    paddingPx: Int = PREVIEW_BOUNDS_PADDING_PX,
    density: Float = 1f
): CameraPosition {
    val swLat = bounds.southwest.latitude
    val neLat = bounds.northeast.latitude
    val lngSpan = computeNormalizedLongitudeSpan(bounds.southwest.longitude, bounds.northeast.longitude)
    val center = computeBoundsCenter(bounds, lngSpan)
    val latSpan = abs(neLat - swLat)
    if (latSpan < ZERO_SPAN_EPSILON && abs(lngSpan) < ZERO_SPAN_EPSILON) {
        return CameraPosition.fromLatLngZoom(center, SINGLE_POINT_DEFAULT_ZOOM)
    }

    val safeDensity = if (density.isFinite() && density > 0f) density else 1f
    val paddingDp = (paddingPx.coerceAtLeast(0) * DOUBLE_FACTOR) / safeDensity
    val safeWidthDp = if (widthDp.isFinite() && widthDp > 0f) {
        widthDp.toDouble()
    } else {
        DEFAULT_PREVIEW_WIDTH_DP.toDouble()
    }
    val safeHeightDp = if (heightDp.isFinite() && heightDp > 0f) {
        heightDp.toDouble()
    } else {
        DEFAULT_PREVIEW_HEIGHT_DP.toDouble()
    }
    val effectiveWidthDp = (safeWidthDp - paddingDp).coerceAtLeast(1.0)
    val effectiveHeightDp = (safeHeightDp - paddingDp).coerceAtLeast(1.0)

    val latZoom = computeMercatorAxisZoom(effectiveHeightDp, abs(mercatorYFraction(neLat) - mercatorYFraction(swLat)))
    val lngZoom = computeMercatorAxisZoom(effectiveWidthDp, lngSpan / FULL_WORLD_LONGITUDE_SPAN)
    val rawZoom = minOf(latZoom, lngZoom)
    val clampedZoom = if (rawZoom.isFinite()) {
        rawZoom.toFloat().coerceIn(MIN_ESTIMATED_ZOOM, MAX_ESTIMATED_ZOOM)
    } else {
        SINGLE_POINT_DEFAULT_ZOOM
    }
    return CameraPosition.fromLatLngZoom(center, clampedZoom)
}

internal fun createLiteModeMapOptions(initialCameraPosition: CameraPosition?): GoogleMapOptions =
    GoogleMapOptions().liteMode(true).apply {
        if (initialCameraPosition != null) {
            camera(initialCameraPosition)
        }
    }

internal fun tryApplyPreviewBounds(applyMove: () -> Unit): Boolean =
    try {
        applyMove()
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: NullPointerException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

internal fun resolveSafeBoundsPaddingPx(
    widthPx: Int,
    heightPx: Int,
    requestedPaddingPx: Int
): Int {
    val maxSafePadding = (minOf(widthPx, heightPx) / 2 - 1).coerceAtLeast(0)
    return requestedPaddingPx.coerceIn(0, maxSafePadding)
}

internal fun syncPreviewCameraPosition(
    cameraPositionState: CameraPositionState,
    targetCameraPosition: CameraPosition?
): Boolean {
    if (targetCameraPosition == null) return false
    return tryApplyPreviewBounds {
        cameraPositionState.position = targetCameraPosition
    }
}

internal fun applyPreviewBoundsToMap(
    resolvedBounds: LatLngBounds,
    initialCameraPosition: CameraPosition?,
    containerSize: IntSize,
    boundsPaddingPx: Int,
    moveBounds: (LatLngBounds, Int, Int, Int) -> Unit,
    moveCamera: (CameraPosition) -> Unit
): Boolean {
    val sw = resolvedBounds.southwest
    val ne = resolvedBounds.northeast
    val latSpan = abs(ne.latitude - sw.latitude)
    val lngSpan = computeNormalizedLongitudeSpan(sw.longitude, ne.longitude)
    val isSinglePoint = latSpan < ZERO_SPAN_EPSILON && abs(lngSpan) < ZERO_SPAN_EPSILON
    return when {
        containerSize.width <= 0 || containerSize.height <= 0 -> false
        isSinglePoint && initialCameraPosition != null ->
            tryApplyPreviewBounds { moveCamera(initialCameraPosition) }
        else -> {
            val safePaddingPx = resolveSafeBoundsPaddingPx(
                widthPx = containerSize.width,
                heightPx = containerSize.height,
                requestedPaddingPx = boundsPaddingPx
            )
            tryApplyPreviewBounds {
                moveBounds(resolvedBounds, containerSize.width, containerSize.height, safePaddingPx)
            }
        }
    }
}

/**
 * Static Lite-Mode map preview for tracks, routes, workout thumbnails, and multi-polyline cluster
 * previews (`REQ-MAP-068`, `REQ-UI-2789.3`).
 */
@Composable
fun PathPreviewMap(
    path: MappablePath? = null,
    paths: List<MappablePath> = emptyList(),
    modifier: Modifier = Modifier,
    start: LatLng? = null,
    end: LatLng? = null,
    apex: LatLng? = null,
    startTitle: String? = null,
    endTitle: String? = null,
    apexTitle: String? = null,
    apexIconRes: Int = R.drawable.ic_distance,
    apexColor: Color = TTColor.ApexPoint,
    targetBounds: LatLngBounds? = null,
    onMapClick: () -> Unit = {},
    additionalPaths: List<PreviewPolyline> = emptyList(),
    boundsPaddingPx: Int = PREVIEW_BOUNDS_PADDING_PX,
    onMapLongClick: (() -> Unit)? = null,
    sportTypeId: Long? = null,
    bSportType: BSportType? = null
) {
    val density = LocalDensity.current.density
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val state = rememberPathPreviewState(
        path = path, paths = paths, start = start, end = end, apex = apex,
        targetBounds = targetBounds, additionalPaths = additionalPaths,
        boundsPaddingPx = boundsPaddingPx, containerSize = containerSize,
        density = density, sportTypeId = sportTypeId, bSportType = bSportType
    )
    var allTilesUnsupported by remember(state.resolvedBounds, state.offlineState?.providerRevision) {
        mutableStateOf(false)
    }
    val activeOfflineProvider = state.offlineState
        ?.takeIf { it.offlineOsmActive && !allTilesUnsupported }
        ?.offlineProvider

    Box(
        modifier = modifier
            .background(if (state.isDark) TTColor.DarkMapCanvas else Color.White)
            .onSizeChanged { containerSize = it }
    ) {
        if (!state.isInspection && activeOfflineProvider != null && state.resolvedBounds != null) {
            OfflineOsmPathMapContent(
                path = path, paths = paths, allPaths = state.allPaths, additionalPaths = additionalPaths,
                resolvedBounds = state.resolvedBounds, containerSize = containerSize,
                boundsPaddingPx = boundsPaddingPx, density = density, actualStart = state.actualStart,
                actualEnd = state.actualEnd, actualApex = apex, apexIconRes = apexIconRes,
                apexColor = apexColor, offlineProvider = activeOfflineProvider,
                providerRevision = state.offlineState.providerRevision, isDark = state.isDark,
                isThemeReady = state.offlineState.isThemeReady && state.resolvedRenderTheme != null,
                renderTheme = state.resolvedRenderTheme, onMapClick = onMapClick,
                onMapLongClick = onMapLongClick, onAllTilesUnsupported = { allTilesUnsupported = true }
            )
        } else {
            PathMapGoogleOrInspectionContent(
                isInspection = state.isInspection, path = path, paths = paths, allPaths = state.allPaths,
                additionalPaths = additionalPaths, resolvedBounds = state.resolvedBounds,
                initialCameraPosition = state.initialCameraPosition, boundsPaddingPx = boundsPaddingPx,
                containerSize = containerSize, actualStart = state.actualStart, actualEnd = state.actualEnd,
                actualApex = apex, startTitle = startTitle, endTitle = endTitle, apexTitle = apexTitle,
                apexIconRes = apexIconRes, apexColor = apexColor, isDark = state.isDark,
                onMapClick = onMapClick, onMapLongClick = onMapLongClick
            )
        }
    }
}

private data class PathPreviewState(
    val allPaths: List<MappablePath>,
    val actualStart: LatLng?,
    val actualEnd: LatLng?,
    val resolvedBounds: LatLngBounds?,
    val initialCameraPosition: CameraPosition?,
    val isDark: Boolean,
    val isInspection: Boolean,
    val resolvedRenderTheme: OfflineMapRenderTheme?,
    val offlineState: OfflineBaseMapState?
)

@Composable
private fun rememberPathPreviewState(
    path: MappablePath?,
    paths: List<MappablePath>,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?,
    targetBounds: LatLngBounds?,
    additionalPaths: List<PreviewPolyline>,
    boundsPaddingPx: Int,
    containerSize: IntSize,
    density: Float,
    sportTypeId: Long?,
    bSportType: BSportType?
): PathPreviewState {
    val allPaths = remember(path, paths) { if (path != null) listOf(path) + paths else paths }
    val actualStart = start ?: allPaths.firstOrNull()?.latLngs?.firstOrNull()
    val actualEnd = end ?: allPaths.lastOrNull()?.latLngs?.lastOrNull()
    val resolvedBounds = remember(targetBounds, allPaths, additionalPaths, actualStart, actualEnd, apex) {
        resolvePreviewBounds(targetBounds, allPaths, actualStart, actualEnd, apex, additionalPaths)
    }
    val widthDp = if (containerSize.width > 0) containerSize.width / density else DEFAULT_PREVIEW_WIDTH_DP
    val heightDp = if (containerSize.height > 0) containerSize.height / density else DEFAULT_PREVIEW_HEIGHT_DP
    val initialCameraPosition = remember(resolvedBounds, widthDp, heightDp, boundsPaddingPx, density) {
        resolvedBounds?.let { estimateInitialCameraPosition(it, widthDp, heightDp, boundsPaddingPx, density) }
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
    val isInspection = LocalInspectionMode.current
    val effectiveBSportType = bSportType ?: path?.bSportType ?: paths.firstOrNull()?.bSportType
    val resolvedRenderTheme = if (isInspection) {
        null
    } else {
        rememberResolvedOfflineRenderTheme(sportTypeId = sportTypeId, bSportType = effectiveBSportType)
    }
    val targetPoints = remember(allPaths, additionalPaths, actualStart, actualEnd, apex) {
        collectPreviewTargetPoints(allPaths, additionalPaths, actualStart, actualEnd, apex)
    }
    val offlineState = if (isInspection) {
        null
    } else {
        rememberOfflineBaseMapState(
            isDark = isDark,
            targetPoints = targetPoints,
            targetBounds = resolvedBounds,
            checkTargetCoverage = true,
            coveredWhenNoTargetGeometry = false,
            preserveActivePrimaryTheme = true
        )
    }
    return PathPreviewState(
        allPaths = allPaths,
        actualStart = actualStart,
        actualEnd = actualEnd,
        resolvedBounds = resolvedBounds,
        initialCameraPosition = initialCameraPosition,
        isDark = isDark,
        isInspection = isInspection,
        resolvedRenderTheme = resolvedRenderTheme,
        offlineState = offlineState
    )
}

@Composable
private fun PathMapGoogleOrInspectionContent(
    isInspection: Boolean,
    path: MappablePath?,
    paths: List<MappablePath>,
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    resolvedBounds: LatLngBounds?,
    initialCameraPosition: CameraPosition?,
    boundsPaddingPx: Int,
    containerSize: IntSize,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    actualApex: LatLng?,
    startTitle: String?,
    endTitle: String?,
    apexTitle: String?,
    apexIconRes: Int,
    apexColor: Color,
    isDark: Boolean,
    onMapClick: () -> Unit,
    onMapLongClick: (() -> Unit)?
) {
    val mapsReady = !isInspection && rememberGoogleMapsReadinessState() == MapsReadinessState.READY
    if (!mapsReady) {
        PathPreviewInspectionCanvas(
            allPaths = allPaths,
            additionalPaths = additionalPaths,
            resolvedBounds = resolvedBounds,
            actualStart = actualStart,
            actualEnd = actualEnd,
            actualApex = actualApex,
            apexIconRes = apexIconRes,
            apexColor = apexColor,
            isDark = isDark,
            onMapClick = onMapClick,
            onMapLongClick = onMapLongClick
        )
    } else {
        PathPreviewLiveMap(
            path = path,
            paths = paths,
            allPaths = allPaths,
            additionalPaths = additionalPaths,
            resolvedBounds = resolvedBounds,
            initialCameraPosition = initialCameraPosition,
            boundsPaddingPx = boundsPaddingPx,
            containerSize = containerSize,
            actualStart = actualStart,
            actualEnd = actualEnd,
            actualApex = actualApex,
            startTitle = startTitle,
            endTitle = endTitle,
            apexTitle = apexTitle,
            apexIconRes = apexIconRes,
            apexColor = apexColor,
            isDark = isDark,
            onMapClick = onMapClick,
            onMapLongClick = onMapLongClick
        )
    }
}

private fun collectPreviewTargetPoints(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    apex: LatLng?
): List<LatLng> = buildList {
    actualStart?.let(::add)
    actualEnd?.let(::add)
    apex?.let(::add)
    allPaths.forEach {
        it.latLngs.firstOrNull()?.let(::add)
        it.latLngs.lastOrNull()?.let(::add)
    }
    additionalPaths.forEach {
        it.points.firstOrNull()?.let(::add)
        it.points.lastOrNull()?.let(::add)
    }
}
