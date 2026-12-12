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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewCanvas
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjection
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapEffect
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.delay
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

private const val MAX_LATITUDE = 90.0
private const val MAX_MERCATOR_LATITUDE = 85.05112878
private const val MAX_LONGITUDE = 180.0
private const val FULL_WORLD_LONGITUDE_SPAN = 360.0
private const val ZERO_SPAN_EPSILON = 1e-6
private const val MERCATOR_Y_SCALE = 4.0 * Math.PI
private const val DOUBLE_FACTOR = 2.0
private const val CENTER_NORMALIZED = 0.5f
private const val MIN_POLYLINE_POINTS = 2
private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val POLYLINE_STROKE_WIDTH_PX = 8f
private const val CASING_Z_INDEX_OFFSET = 0.1f
private const val DEFAULT_PATH_Z_INDEX = -1f
private const val PIN_TOP_CLEARANCE_DP = 40f
private const val PIN_TOP_MAX_DIVISOR = 3
private const val INSPECTION_PADDING_DP = 16f
private const val INSPECTION_GRID_STEPS = 4
private const val INSPECTION_GRID_ALPHA = 0.25f
private const val STUB_FRACTION_18 = 0.18f
private const val STUB_FRACTION_25 = 0.25f
private const val STUB_FRACTION_32 = 0.32f
private const val STUB_FRACTION_48 = 0.48f
private const val STUB_FRACTION_78 = 0.78f
private const val STUB_FRACTION_82 = 0.82f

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

private fun isValidLatitude(lat: Double?): Boolean =
    lat != null && lat.isFinite() && lat in -MAX_LATITUDE..MAX_LATITUDE

private fun isValidLongitude(lng: Double?): Boolean =
    lng != null && lng.isFinite() && lng in -MAX_LONGITUDE..MAX_LONGITUDE

private fun isValidCoordinate(latLng: LatLng): Boolean =
    isValidLatitude(latLng.latitude) && isValidLongitude(latLng.longitude)

/**
 * Validates raw bounding-box coordinates and constructs a [LatLngBounds].
 * Rejects nulls, non-finite values, out-of-range coordinates, or inverted latitudes (`minLat > maxLat`).
 * Antimeridian wraps (`minLng > maxLng`) are preserved natively by [LatLngBounds].
 */
internal fun buildValidatedBounds(
    minLat: Double?,
    minLng: Double?,
    maxLat: Double?,
    maxLng: Double?
): LatLngBounds? {
    val coordsValid = isValidLatitude(minLat) &&
        isValidLatitude(maxLat) &&
        isValidLongitude(minLng) &&
        isValidLongitude(maxLng)
    return if (coordsValid && minLat!! <= maxLat!!) {
        LatLngBounds(LatLng(minLat, minLng!!), LatLng(maxLat, maxLng!!))
    } else {
        null
    }
}

/**
 * Validates an existing [LatLngBounds] instance against finite and range constraints.
 */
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
    allPaths.forEach { p ->
        p.latLngs.forEach {
            if (isValidCoordinate(it)) {
                boundsBuilder.include(it)
                count++
            }
        }
    }
    additionalPaths.forEach { extra ->
        extra.points.forEach { point ->
            if (isValidCoordinate(point)) {
                boundsBuilder.include(point)
                count++
            }
        }
    }
    listOfNotNull(start, end, apex).forEach { point ->
        if (isValidCoordinate(point)) {
            boundsBuilder.include(point)
            count++
        }
    }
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
    val swLng = bounds.southwest.longitude
    val neLng = bounds.northeast.longitude

    val centerLat = (swLat + neLat) / DOUBLE_FACTOR
    val lngSpan = if (neLng >= swLng) {
        neLng - swLng
    } else {
        (FULL_WORLD_LONGITUDE_SPAN - swLng) + neLng
    }
    val rawCenterLng = swLng + lngSpan / DOUBLE_FACTOR
    val centerLng = if (rawCenterLng > MAX_LONGITUDE) {
        rawCenterLng - FULL_WORLD_LONGITUDE_SPAN
    } else {
        rawCenterLng
    }
    val center = LatLng(centerLat, centerLng)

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

    val latFraction = abs(mercatorYFraction(neLat) - mercatorYFraction(swLat))
    val lngFraction = lngSpan / FULL_WORLD_LONGITUDE_SPAN

    val latZoom = if (latFraction > ZERO_SPAN_EPSILON) {
        ln(effectiveHeightDp / WORLD_TILE_DP / latFraction) / ln(DOUBLE_FACTOR)
    } else {
        Double.POSITIVE_INFINITY
    }
    val lngZoom = if (lngFraction > ZERO_SPAN_EPSILON) {
        ln(effectiveWidthDp / WORLD_TILE_DP / lngFraction) / ln(DOUBLE_FACTOR)
    } else {
        Double.POSITIVE_INFINITY
    }

    val rawZoom = minOf(latZoom, lngZoom)
    val clampedZoom = if (rawZoom.isFinite()) {
        rawZoom.toFloat().coerceIn(MIN_ESTIMATED_ZOOM, MAX_ESTIMATED_ZOOM)
    } else {
        SINGLE_POINT_DEFAULT_ZOOM
    }
    return CameraPosition.fromLatLngZoom(center, clampedZoom)
}

/**
 * Builds Lite Mode [GoogleMapOptions] pre-seeded with [initialCameraPosition] when available.
 */
internal fun createLiteModeMapOptions(initialCameraPosition: CameraPosition?): GoogleMapOptions =
    GoogleMapOptions().liteMode(true).apply {
        if (initialCameraPosition != null) {
            camera(initialCameraPosition)
        }
    }

/**
 * Attempts a bounds camera update and returns `true` when successful, or `false` when a
 * transient zero-size [IllegalStateException] indicates layout is not yet ready for retry.
 */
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

/**
 * Clamps [requestedPaddingPx] so `2 * padding < min(widthPx, heightPx)`, preventing
 * `CameraUpdateFactory.newLatLngBounds(bounds, width, height, padding)` overflow errors.
 */
internal fun resolveSafeBoundsPaddingPx(
    widthPx: Int,
    heightPx: Int,
    requestedPaddingPx: Int
): Int {
    val maxSafePadding = (minOf(widthPx, heightPx) / 2 - 1).coerceAtLeast(0)
    return requestedPaddingPx.coerceIn(0, maxSafePadding)
}

/**
 * Synchronizes a static preview [CameraPositionState] whenever [targetCameraPosition] updates
 * (including async post-trim bounds shrinks when `zoom > 0f`, `REQ-WKO-041.7`).
 */
internal fun syncPreviewCameraPosition(
    cameraPositionState: CameraPositionState,
    targetCameraPosition: CameraPosition?
): Boolean {
    if (targetCameraPosition == null) return false
    return tryApplyPreviewBounds {
        cameraPositionState.position = targetCameraPosition
    }
}

/**
 * Applies [resolvedBounds] to a preview map using explicit pixel dimensions and safe padding,
 * routing degenerate single-point bounds to [initialCameraPosition] (`REQ-WKO-041.7`).
 */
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
    val lngSpan = if (ne.longitude >= sw.longitude) {
        ne.longitude - sw.longitude
    } else {
        (FULL_WORLD_LONGITUDE_SPAN - sw.longitude) + ne.longitude
    }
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
                resolvedBounds = state.resolvedBounds, containerSize = containerSize, boundsPaddingPx = boundsPaddingPx,
                density = density, actualStart = state.actualStart, actualEnd = state.actualEnd, actualApex = apex,
                apexIconRes = apexIconRes, apexColor = apexColor, offlineProvider = activeOfflineProvider,
                providerRevision = state.offlineState.providerRevision, isDark = state.isDark,
                isThemeReady = state.offlineState.isThemeReady && state.resolvedRenderTheme != null,
                renderTheme = state.resolvedRenderTheme,
                onMapClick = onMapClick, onMapLongClick = onMapLongClick,
                onAllTilesUnsupported = { allTilesUnsupported = true }
            )
        } else {
            PathPreviewGoogleOrInspectionContent(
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
    val offlineState: com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseMapState?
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
    val allPaths = remember(path, paths) {
        if (path != null) listOf(path) + paths else paths
    }
    // Keep implicit start/end fallback strictly scoped to MappablePath (never additionalPaths).
    val actualStart = start ?: allPaths.firstOrNull()?.latLngs?.firstOrNull()
    val actualEnd = end ?: allPaths.lastOrNull()?.latLngs?.lastOrNull()
    val resolvedBounds = remember(targetBounds, allPaths, additionalPaths, actualStart, actualEnd, apex) {
        resolvePreviewBounds(targetBounds, allPaths, actualStart, actualEnd, apex, additionalPaths)
    }
    val widthDp = if (containerSize.width > 0) containerSize.width / density else DEFAULT_PREVIEW_WIDTH_DP
    val heightDp = if (containerSize.height > 0) containerSize.height / density else DEFAULT_PREVIEW_HEIGHT_DP
    val initialCameraPosition = remember(resolvedBounds, widthDp, heightDp, boundsPaddingPx, density) {
        resolvedBounds?.let {
            estimateInitialCameraPosition(it, widthDp, heightDp, boundsPaddingPx, density)
        }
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
            isDark = isDark, targetPoints = targetPoints, targetBounds = resolvedBounds,
            checkTargetCoverage = true, coveredWhenNoTargetGeometry = false,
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
private fun PathPreviewGoogleOrInspectionContent(
    isInspection: Boolean, path: MappablePath?, paths: List<MappablePath>, allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>, resolvedBounds: LatLngBounds?, initialCameraPosition: CameraPosition?,
    boundsPaddingPx: Int, containerSize: IntSize, actualStart: LatLng?, actualEnd: LatLng?, actualApex: LatLng?,
    startTitle: String?, endTitle: String?, apexTitle: String?, apexIconRes: Int, apexColor: Color,
    isDark: Boolean, onMapClick: () -> Unit, onMapLongClick: (() -> Unit)?
) {
    val mapsReady = !isInspection && rememberGoogleMapsReadinessState() == MapsReadinessState.READY
    if (!mapsReady) {
        PathPreviewInspectionCanvas(
            allPaths = allPaths, additionalPaths = additionalPaths, resolvedBounds = resolvedBounds,
            actualStart = actualStart, actualEnd = actualEnd, actualApex = actualApex,
            apexIconRes = apexIconRes, apexColor = apexColor, isDark = isDark,
            onMapClick = onMapClick, onMapLongClick = onMapLongClick
        )
    } else {
        PathPreviewLiveMap(
            path = path, paths = paths, allPaths = allPaths, additionalPaths = additionalPaths,
            resolvedBounds = resolvedBounds, initialCameraPosition = initialCameraPosition,
            boundsPaddingPx = boundsPaddingPx, containerSize = containerSize,
            actualStart = actualStart, actualEnd = actualEnd, actualApex = actualApex,
            startTitle = startTitle, endTitle = endTitle, apexTitle = apexTitle,
            apexIconRes = apexIconRes, apexColor = apexColor, isDark = isDark,
            onMapClick = onMapClick, onMapLongClick = onMapLongClick
        )
    }
}

private fun collectPreviewTargetPoints(
    allPaths: List<MappablePath>, additionalPaths: List<PreviewPolyline>,
    actualStart: LatLng?, actualEnd: LatLng?, apex: LatLng?
): List<LatLng> = buildList {
    actualStart?.let(::add); actualEnd?.let(::add); apex?.let(::add)
    allPaths.forEach { it.latLngs.firstOrNull()?.let(::add); it.latLngs.lastOrNull()?.let(::add) }
    additionalPaths.forEach { it.points.firstOrNull()?.let(::add); it.points.lastOrNull()?.let(::add) }
}

@Composable
private fun OfflineOsmPathMapContent(
    path: MappablePath?, paths: List<MappablePath>, allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>, resolvedBounds: LatLngBounds, containerSize: IntSize,
    boundsPaddingPx: Int, density: Float, actualStart: LatLng?, actualEnd: LatLng?, actualApex: LatLng?,
    apexIconRes: Int, apexColor: Color, offlineProvider: MapsforgeOfflineTileProvider, providerRevision: Long,
    isDark: Boolean, isThemeReady: Boolean, renderTheme: OfflineMapRenderTheme?,
    onMapClick: () -> Unit, onMapLongClick: (() -> Unit)?,
    onAllTilesUnsupported: () -> Unit
) {
    val hasInteractiveApexPin = shouldRenderPreviewApexMarker(actualApex, apexIconRes)
    val viewport = remember(resolvedBounds, containerSize, boundsPaddingPx, density, hasInteractiveApexPin) {
        val pinTopPad = if (hasInteractiveApexPin && containerSize.height > 0) {
            (PIN_TOP_CLEARANCE_DP * density).toInt().coerceAtMost(containerSize.height / PIN_TOP_MAX_DIVISOR)
        } else boundsPaddingPx
        OfflineOsmPreviewProjection.computeViewportForBounds(
            resolvedBounds, containerSize.width, containerSize.height, boundsPaddingPx, density,
            MIN_ESTIMATED_ZOOM, MAX_ESTIMATED_ZOOM, topPaddingPx = maxOf(boundsPaddingPx, pinTopPad)
        )
    }
    val polylines = remember(allPaths, additionalPaths, isDark) {
        buildList(allPaths.size + additionalPaths.size) {
            allPaths.forEach { p ->
                if (p.latLngs.isNotEmpty()) {
                    add(
                        PreviewPolyline(
                            points = p.latLngs,
                            color = resolvePreviewTrackColor(p.color, isDark),
                            roundCaps = true,
                            zIndex = DEFAULT_PATH_Z_INDEX,
                            widthDp = PREVIEW_PRIMARY_ROUTE_WIDTH_DP,
                            cased = true
                        )
                    )
                }
            }
            addAll(additionalPaths)
        }
    }
    val markerRingColor = resolvePreviewMarkerRingColor(isDark)
    val markers = remember(path, paths, actualStart, actualEnd, actualApex, apexIconRes, apexColor, markerRingColor) {
        buildList {
            if (path is MapRoute) {
                path.waypoints.forEach { add(OfflineOsmPreviewMarker.WaypointBadge(it.latLng, it.type)) }
            }
            paths.filterIsInstance<MapRoute>().forEach { r ->
                r.waypoints.forEach { add(OfflineOsmPreviewMarker.WaypointBadge(it.latLng, it.type)) }
            }
            if (shouldRenderPreviewApexMarker(actualApex, apexIconRes)) {
                actualApex?.let { add(OfflineOsmPreviewMarker.SensorPin(it, apexIconRes, apexColor)) }
            }
            actualStart?.let {
                add(OfflineOsmPreviewMarker.CompactDot(it, TTColor.StartPoint, markerRingColor))
            }
            actualEnd?.let {
                add(OfflineOsmPreviewMarker.CompactDot(it, TTColor.EndPoint, markerRingColor))
            }
        }
    }
    OfflineOsmPreviewCanvas(
        viewport = viewport, provider = offlineProvider, providerRevision = providerRevision, isDark = isDark,
        modifier = Modifier.fillMaxSize(), polylines = polylines, markers = markers, showAttribution = true,
        onMapClick = onMapClick, onMapLongClick = onMapLongClick, onAllTilesUnsupported = onAllTilesUnsupported,
        isThemeReady = isThemeReady, compactAttribution = true, muteBaseTiles = true,
        renderTheme = renderTheme
    )
}

@OptIn(MapsComposeExperimentalApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PathPreviewLiveMap(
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
    val context = LocalContext.current
    val cameraPositionState = rememberCameraPositionState {
        initialCameraPosition?.let { position = it }
    }
    LaunchedEffect(resolvedBounds, initialCameraPosition) {
        syncPreviewCameraPosition(cameraPositionState, initialCameraPosition)
    }

    var isMapLoaded by remember { mutableStateOf(false) }
    var retryCount by remember(resolvedBounds, boundsPaddingPx) { mutableIntStateOf(0) }
    val mapProperties = remember(isDark, context) {
        DarkMapStyle.resolveMapProperties(isDark, context)
    }

    GoogleMap(
        modifier = Modifier.fillMaxSize(),
        cameraPositionState = cameraPositionState,
        googleMapOptionsFactory = { createLiteModeMapOptions(initialCameraPosition) },
        mapViewFactory = ::CleanupMapView,
        uiSettings = previewMapUiSettings(),
        properties = mapProperties,
        onMapLoaded = { isMapLoaded = true },
        onMapClick = { onMapClick() }
    ) {
        PathPreviewMapOverlays(
            path = path,
            paths = paths,
            allPaths = allPaths,
            additionalPaths = additionalPaths,
            actualStart = actualStart,
            actualEnd = actualEnd,
            actualApex = actualApex,
            startTitle = startTitle,
            endTitle = endTitle,
            apexTitle = apexTitle,
            apexIconRes = apexIconRes,
            apexColor = apexColor,
            isDark = isDark
        )

        MapEffect(
            resolvedBounds,
            initialCameraPosition,
            containerSize,
            isMapLoaded,
            retryCount,
            boundsPaddingPx
        ) { map ->
            if (resolvedBounds != null && containerSize.width > 0 && containerSize.height > 0) {
                val moved = applyPreviewBoundsToMap(
                    resolvedBounds = resolvedBounds,
                    initialCameraPosition = initialCameraPosition,
                    containerSize = containerSize,
                    boundsPaddingPx = boundsPaddingPx,
                    moveBounds = { bounds, width, height, padding ->
                        map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, width, height, padding))
                    },
                    moveCamera = { cam ->
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(cam))
                    }
                )
                if (moved) {
                    retryCount = 0
                } else if (retryCount < MAX_CAMERA_RETRY_ATTEMPTS) {
                    delay(CAMERA_RETRY_DELAY_MS)
                    retryCount++
                } else {
                    syncPreviewCameraPosition(cameraPositionState, initialCameraPosition)
                }
            }
        }
    }

    DarkMapAntiFlashOverlay(
        isMapLoaded = isMapLoaded,
        isDark = isDark
    )

    if (onMapLongClick != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(onClick = onMapClick, onLongClick = onMapLongClick)
        )
    }
}

private fun previewMapUiSettings(): MapUiSettings = MapUiSettings(
    zoomControlsEnabled = false,
    compassEnabled = false,
    mapToolbarEnabled = false,
    myLocationButtonEnabled = false,
    scrollGesturesEnabled = false,
    zoomGesturesEnabled = false,
    tiltGesturesEnabled = false,
    rotationGesturesEnabled = false
)

@Composable
@GoogleMapComposable
private fun PathPreviewMapOverlays(
    path: MappablePath?,
    paths: List<MappablePath>,
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    actualApex: LatLng?,
    startTitle: String?,
    endTitle: String?,
    apexTitle: String?,
    apexIconRes: Int,
    apexColor: Color,
    isDark: Boolean
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val casingColor = resolvePreviewRouteCasingColor(isDark)

    PathPreviewLivePolylines(allPaths, additionalPaths, density, casingColor, isDark)
    PathPreviewLiveMarkers(
        path, paths, actualStart, actualEnd, actualApex,
        startTitle, endTitle, apexTitle, apexIconRes, apexColor, isDark, context
    )
}

@Composable
@GoogleMapComposable
private fun PreviewLivePolyline(
    points: List<LatLng>,
    color: Color,
    coreWidthPx: Float,
    density: Float,
    casingColor: Color,
    cased: Boolean,
    roundCaps: Boolean,
    zIndex: Float
) {
    if (cased) {
        Polyline(
            points = points,
            color = casingColor,
            width = resolvePreviewPolylineCasingWidthPx(coreWidthPx, density),
            startCap = RoundCap(),
            endCap = RoundCap(),
            jointType = JointType.ROUND,
            zIndex = zIndex - CASING_Z_INDEX_OFFSET
        )
    }
    if (roundCaps || cased) {
        Polyline(
            points = points,
            color = color,
            width = coreWidthPx,
            startCap = RoundCap(),
            endCap = RoundCap(),
            jointType = JointType.ROUND,
            zIndex = zIndex
        )
    } else {
        Polyline(points = points, color = color, width = coreWidthPx, zIndex = zIndex)
    }
}

@Composable
@GoogleMapComposable
private fun PathPreviewLivePolylines(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    density: Float,
    casingColor: Color,
    isDark: Boolean
) {
    val primaryCorePx = PREVIEW_PRIMARY_ROUTE_WIDTH_DP * density
    allPaths.forEach { p ->
        if (p.latLngs.isNotEmpty()) {
            PreviewLivePolyline(
                points = p.latLngs,
                color = resolvePreviewTrackColor(p.color, isDark),
                coreWidthPx = primaryCorePx,
                density = density,
                casingColor = casingColor,
                cased = true,
                roundCaps = true,
                zIndex = DEFAULT_PATH_Z_INDEX
            )
        }
    }
    additionalPaths.forEach { extra ->
        if (extra.points.isNotEmpty()) {
            PreviewLivePolyline(
                points = extra.points,
                color = extra.color,
                coreWidthPx = resolvePreviewPolylineCoreWidthPx(extra, density),
                density = density,
                casingColor = casingColor,
                cased = extra.cased,
                roundCaps = extra.roundCaps,
                zIndex = extra.zIndex
            )
        }
    }
}

@Composable
@GoogleMapComposable
private fun PathPreviewLiveMarkers(
    path: MappablePath?,
    paths: List<MappablePath>,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    actualApex: LatLng?,
    startTitle: String?,
    endTitle: String?,
    apexTitle: String?,
    apexIconRes: Int,
    apexColor: Color,
    isDark: Boolean,
    context: android.content.Context
) {
    val ringColor = resolvePreviewMarkerRingColor(isDark)
    val centeredAnchor = Offset(CENTER_NORMALIZED, CENTER_NORMALIZED)
    actualStart?.let {
        Marker(
            state = remember(it) { MarkerState(position = it) },
            title = startTitle,
            anchor = centeredAnchor,
            icon = remember(ringColor) { createCompactDotMarker(context, TTColor.StartPoint, ringColor) }
        )
    }
    actualEnd?.let {
        Marker(
            state = remember(it) { MarkerState(position = it) },
            title = endTitle,
            anchor = centeredAnchor,
            icon = remember(ringColor) { createCompactDotMarker(context, TTColor.EndPoint, ringColor) }
        )
    }
    if (shouldRenderPreviewApexMarker(actualApex, apexIconRes)) {
        actualApex?.let {
            Marker(
                state = remember(it) { MarkerState(position = it) },
                title = apexTitle,
                icon = remember(apexIconRes, apexColor) { createSensorMarker(context, apexIconRes, apexColor) }
            )
        }
    }
    if (path is MapRoute && path.waypoints.isNotEmpty()) {
        RouteWaypointsLayer(waypoints = path.waypoints, context = context)
    }
    paths.filterIsInstance<MapRoute>().forEach { route ->
        if (route.waypoints.isNotEmpty()) {
            RouteWaypointsLayer(waypoints = route.waypoints, context = context)
        }
    }
}

private fun projectPointToCanvas(
    point: LatLng,
    bounds: LatLngBounds,
    rawLatSpan: Double,
    rawLngSpan: Double,
    padPx: Float,
    drawWidth: Float,
    drawHeight: Float
): Offset {
    val xNorm = if (rawLngSpan < ZERO_SPAN_EPSILON) {
        CENTER_NORMALIZED
    } else {
        val lngDelta = if (point.longitude >= bounds.southwest.longitude) {
            point.longitude - bounds.southwest.longitude
        } else {
            (FULL_WORLD_LONGITUDE_SPAN - bounds.southwest.longitude) + point.longitude
        }
        (lngDelta / rawLngSpan).toFloat().coerceIn(0f, 1f)
    }
    val yNorm = if (rawLatSpan < ZERO_SPAN_EPSILON) {
        CENTER_NORMALIZED
    } else {
        ((bounds.northeast.latitude - point.latitude) / rawLatSpan).toFloat().coerceIn(0f, 1f)
    }
    return Offset(padPx + xNorm * drawWidth, padPx + yNorm * drawHeight)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCasedInspectionPath(
    path: Path,
    color: Color,
    coreWidthPx: Float,
    casingColor: Color,
    cased: Boolean
) {
    if (cased) {
        val casingWidthPx = resolvePreviewPolylineCasingWidthPx(coreWidthPx, density)
        drawPath(
            path = path,
            color = casingColor,
            style = Stroke(width = casingWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = coreWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCompactInspectionDot(
    center: Offset,
    fillColor: Color,
    ringColor: Color
) {
    val fillRadius = (PREVIEW_COMPACT_DOT_DIAMETER_DP / 2f).dp.toPx()
    val outerRadius = fillRadius + PREVIEW_COMPACT_DOT_RING_WIDTH_DP.dp.toPx()
    drawCircle(color = ringColor, radius = outerRadius, center = center)
    drawCircle(color = fillColor, radius = fillRadius, center = center)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawInspectionStubPreview(
    fallbackColor: Color,
    primaryCorePx: Float,
    casingColor: Color,
    ringColor: Color
) {
    val startPt = Offset(size.width * STUB_FRACTION_18, size.height * STUB_FRACTION_78)
    val midTop = Offset(size.width * STUB_FRACTION_48, size.height * STUB_FRACTION_25)
    val apexPt = Offset(size.width * STUB_FRACTION_82, size.height * STUB_FRACTION_32)
    val endPt = Offset(size.width * STUB_FRACTION_25, size.height * STUB_FRACTION_82)
    val stubPath = Path().apply {
        moveTo(startPt.x, startPt.y)
        lineTo(midTop.x, midTop.y)
        lineTo(apexPt.x, apexPt.y)
        lineTo(endPt.x, endPt.y)
    }
    drawCasedInspectionPath(stubPath, fallbackColor, primaryCorePx, casingColor, cased = true)
    drawCompactInspectionDot(startPt, TTColor.StartPoint, ringColor)
    drawCompactInspectionDot(endPt, TTColor.EndPoint, ringColor)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawInspectionBoundedPaths(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    toOffset: (LatLng) -> Offset,
    primaryCorePx: Float,
    casingColor: Color,
    isDark: Boolean
): Boolean {
    var drewAnyPolyline = false
    allPaths.forEach { mappablePath ->
        if (mappablePath.latLngs.size >= MIN_POLYLINE_POINTS) {
            val composePath = buildInspectionPath(mappablePath.latLngs, toOffset)
            drawCasedInspectionPath(
                composePath, resolvePreviewTrackColor(mappablePath.color, isDark),
                primaryCorePx, casingColor, cased = true
            )
            drewAnyPolyline = true
        }
    }
    additionalPaths.sortedBy { it.zIndex }.forEach { extra ->
        if (extra.points.size >= MIN_POLYLINE_POINTS) {
            val composePath = buildInspectionPath(extra.points, toOffset)
            val corePx = resolvePreviewPolylineCoreWidthPx(extra, density)
            drawCasedInspectionPath(composePath, extra.color, corePx, casingColor, cased = extra.cased)
            drewAnyPolyline = true
        }
    }
    return drewAnyPolyline
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PathPreviewInspectionCanvas(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    resolvedBounds: LatLngBounds?,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    actualApex: LatLng?,
    apexIconRes: Int,
    apexColor: Color,
    isDark: Boolean,
    onMapClick: () -> Unit,
    onMapLongClick: (() -> Unit)?
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = INSPECTION_GRID_ALPHA)
    val fallbackStrokeColor = if (isDark) TTColor.DarkMapTrackCyan else MaterialTheme.colorScheme.primary
    val casingColor = resolvePreviewRouteCasingColor(isDark)
    val ringColor = resolvePreviewMarkerRingColor(isDark)
    val showApex = shouldRenderPreviewApexMarker(actualApex, apexIconRes)
    val clickModifier = if (onMapLongClick != null) {
        Modifier.combinedClickable(onClick = onMapClick, onLongClick = onMapLongClick)
    } else {
        Modifier.clickable(onClick = onMapClick)
    }

    Canvas(modifier = Modifier.fillMaxSize().then(clickModifier)) {
        val stepX = size.width / INSPECTION_GRID_STEPS
        val stepY = size.height / INSPECTION_GRID_STEPS
        for (i in 1 until INSPECTION_GRID_STEPS) {
            drawLine(gridColor, Offset(stepX * i, 0f), Offset(stepX * i, size.height), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, stepY * i), Offset(size.width, stepY * i), strokeWidth = 1f)
        }
        val primaryCorePx = PREVIEW_PRIMARY_ROUTE_WIDTH_DP.dp.toPx()
        val fallbackColor = additionalPaths.lastOrNull()?.color ?: fallbackStrokeColor
        val bounds = resolvedBounds
        if (bounds == null) {
            drawInspectionStubPreview(fallbackColor, primaryCorePx, casingColor, ringColor)
            return@Canvas
        }
        val padPx = INSPECTION_PADDING_DP.dp.toPx()
        val drawWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
        val drawHeight = (size.height - padPx * 2f).coerceAtLeast(1f)
        val rawLatSpan = bounds.northeast.latitude - bounds.southwest.latitude
        val rawLngSpan = if (bounds.northeast.longitude >= bounds.southwest.longitude) {
            bounds.northeast.longitude - bounds.southwest.longitude
        } else {
            (FULL_WORLD_LONGITUDE_SPAN - bounds.southwest.longitude) + bounds.northeast.longitude
        }
        val toOffset: (LatLng) -> Offset = { point ->
            projectPointToCanvas(point, bounds, rawLatSpan, rawLngSpan, padPx, drawWidth, drawHeight)
        }
        val drewAny = drawInspectionBoundedPaths(
            allPaths, additionalPaths, toOffset, primaryCorePx, casingColor, isDark
        )
        if (!drewAny) {
            val anchorPoints = listOfNotNull(actualStart, actualApex, actualEnd)
            if (anchorPoints.size >= MIN_POLYLINE_POINTS) {
                drawCasedInspectionPath(
                    buildInspectionPath(anchorPoints, toOffset), fallbackColor, primaryCorePx, casingColor, cased = true
                )
            }
        }
        if (showApex) {
            actualApex?.let { drawCompactInspectionDot(toOffset(it), apexColor, ringColor) }
        }
        actualStart?.let { drawCompactInspectionDot(toOffset(it), TTColor.StartPoint, ringColor) }
        actualEnd?.let { drawCompactInspectionDot(toOffset(it), TTColor.EndPoint, ringColor) }
    }
}

private fun buildInspectionPath(points: List<LatLng>, toOffset: (LatLng) -> Offset): Path =
    Path().apply {
        points.forEachIndexed { index, latLng ->
            val offset = toOffset(latLng)
            if (index == 0) moveTo(offset.x, offset.y) else lineTo(offset.x, offset.y)
        }
    }

@Suppress("MagicNumber")
private fun samplePreviewTrack(): MapTrack {
    val points = listOf(
        PathPoint(0.0, LatLng(48.1351, 11.5820)),
        PathPoint(1200.0, LatLng(48.1450, 11.5920)),
        PathPoint(2400.0, LatLng(48.1520, 11.6100)),
        PathPoint(3600.0, LatLng(48.1410, 11.6050)),
        PathPoint(4800.0, LatLng(48.1360, 11.5840))
    )
    return MapTrack(
        id = 1L,
        type = TrackType.BEST,
        bSportType = BSportType.BIKE,
        path = points,
        minLat = 48.1351,
        minLng = 11.5820,
        maxLat = 48.1520,
        maxLng = 11.6100
    )
}

@Preview(name = "PathPreviewMap Light", showBackground = true)
@Composable
private fun PathPreviewMapLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        val track = samplePreviewTrack()
        PathPreviewMap(
            path = track,
            modifier = Modifier
                .fillMaxWidth()
                .height(DEFAULT_PREVIEW_HEIGHT_DP.dp),
            start = track.latLngs.first(),
            end = track.latLngs.last(),
            apex = track.latLngs[2]
        )
    }
}

@Preview(name = "PathPreviewMap Dark", showBackground = true)
@Composable
private fun PathPreviewMapDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        val track = samplePreviewTrack()
        PathPreviewMap(
            path = track,
            modifier = Modifier
                .fillMaxWidth()
                .height(DEFAULT_PREVIEW_HEIGHT_DP.dp),
            start = track.latLngs.first(),
            end = track.latLngs.last(),
            apex = track.latLngs[2]
        )
    }
}

@Preview(name = "PathPreviewMap AMOLED", showBackground = true)
@Composable
private fun PathPreviewMapAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        val track = samplePreviewTrack()
        PathPreviewMap(
            path = track,
            modifier = Modifier
                .fillMaxWidth()
                .height(DEFAULT_PREVIEW_HEIGHT_DP.dp),
            start = track.latLngs.first(),
            end = track.latLngs.last(),
            apex = track.latLngs[2]
        )
    }
}
