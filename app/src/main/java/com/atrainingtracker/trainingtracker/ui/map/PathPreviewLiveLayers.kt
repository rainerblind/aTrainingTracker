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

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewCanvas
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjection
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.RoundCap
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

private const val CENTER_NORMALIZED = 0.5f
private const val CASING_Z_INDEX_OFFSET = 0.1f
private const val DEFAULT_PATH_Z_INDEX = -1f
private const val PIN_TOP_CLEARANCE_DP = 40f
private const val PIN_TOP_MAX_DIVISOR = 3

@Composable
internal fun OfflineOsmPathMapContent(
    path: MappablePath?,
    paths: List<MappablePath>,
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    resolvedBounds: LatLngBounds,
    containerSize: IntSize,
    boundsPaddingPx: Int,
    density: Float,
    actualStart: LatLng?,
    actualEnd: LatLng?,
    actualApex: LatLng?,
    apexIconRes: Int,
    apexColor: Color,
    offlineProvider: MapsforgeOfflineTileProvider,
    providerRevision: Long,
    isDark: Boolean,
    isThemeReady: Boolean,
    renderTheme: OfflineMapRenderTheme?,
    onMapClick: () -> Unit,
    onMapLongClick: (() -> Unit)?,
    onAllTilesUnsupported: () -> Unit
) {
    val hasInteractiveApexPin = shouldRenderPreviewApexMarker(actualApex, apexIconRes)
    val viewport = remember(resolvedBounds, containerSize, boundsPaddingPx, density, hasInteractiveApexPin) {
        val pinTopPad = if (hasInteractiveApexPin && containerSize.height > 0) {
            (PIN_TOP_CLEARANCE_DP * density).toInt().coerceAtMost(containerSize.height / PIN_TOP_MAX_DIVISOR)
        } else {
            boundsPaddingPx
        }
        OfflineOsmPreviewProjection.computeViewportForBounds(
            resolvedBounds,
            containerSize.width,
            containerSize.height,
            boundsPaddingPx,
            density,
            MIN_ESTIMATED_ZOOM,
            MAX_ESTIMATED_ZOOM,
            topPaddingPx = maxOf(boundsPaddingPx, pinTopPad)
        )
    }
    val polylines = remember(allPaths, additionalPaths, isDark) {
        buildOfflinePreviewPolylines(allPaths, additionalPaths, isDark)
    }
    val markerRingColor = resolvePreviewMarkerRingColor(isDark)
    val markers = remember(
        path, paths, actualStart, actualEnd, actualApex, apexIconRes, apexColor, markerRingColor
    ) {
        buildOfflinePreviewMarkers(
            OfflinePreviewMarkerSpec(
                path = path,
                paths = paths,
                actualStart = actualStart,
                actualEnd = actualEnd,
                actualApex = actualApex,
                apexIconRes = apexIconRes,
                apexColor = apexColor,
                markerRingColor = markerRingColor
            )
        )
    }
    OfflineOsmPreviewCanvas(
        viewport = viewport,
        provider = offlineProvider,
        providerRevision = providerRevision,
        isDark = isDark,
        modifier = Modifier.fillMaxSize(),
        polylines = polylines,
        markers = markers,
        showAttribution = true,
        onMapClick = onMapClick,
        onMapLongClick = onMapLongClick,
        onAllTilesUnsupported = onAllTilesUnsupported,
        isThemeReady = isThemeReady,
        compactAttribution = true,
        muteBaseTiles = true,
        renderTheme = renderTheme
    )
}

private fun buildOfflinePreviewPolylines(
    allPaths: List<MappablePath>,
    additionalPaths: List<PreviewPolyline>,
    isDark: Boolean
): List<PreviewPolyline> = buildList(allPaths.size + additionalPaths.size) {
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

private data class OfflinePreviewMarkerSpec(
    val path: MappablePath?,
    val paths: List<MappablePath>,
    val actualStart: LatLng?,
    val actualEnd: LatLng?,
    val actualApex: LatLng?,
    val apexIconRes: Int,
    val apexColor: Color,
    val markerRingColor: Color
)

private fun buildOfflinePreviewMarkers(spec: OfflinePreviewMarkerSpec): List<OfflineOsmPreviewMarker> = buildList {
    if (spec.path is MapRoute) {
        spec.path.waypoints.forEach { add(OfflineOsmPreviewMarker.WaypointBadge(it.latLng, it.type)) }
    }
    spec.paths.filterIsInstance<MapRoute>().forEach { r ->
        r.waypoints.forEach { add(OfflineOsmPreviewMarker.WaypointBadge(it.latLng, it.type)) }
    }
    if (shouldRenderPreviewApexMarker(spec.actualApex, spec.apexIconRes)) {
        spec.actualApex?.let { add(OfflineOsmPreviewMarker.SensorPin(it, spec.apexIconRes, spec.apexColor)) }
    }
    spec.actualStart?.let {
        add(OfflineOsmPreviewMarker.CompactDot(it, TTColor.StartPoint, spec.markerRingColor))
    }
    spec.actualEnd?.let {
        add(OfflineOsmPreviewMarker.CompactDot(it, TTColor.EndPoint, spec.markerRingColor))
    }
}

@OptIn(MapsComposeExperimentalApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PathPreviewLiveMap(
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
        PathPreviewBoundsMapEffect(
            resolvedBounds = resolvedBounds,
            initialCameraPosition = initialCameraPosition,
            containerSize = containerSize,
            isMapLoaded = isMapLoaded,
            retryCount = retryCount,
            boundsPaddingPx = boundsPaddingPx,
            onRetryCountChange = { retryCount = it },
            onFallbackSync = { syncPreviewCameraPosition(cameraPositionState, initialCameraPosition) }
        )
    }

    DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)

    if (onMapLongClick != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(onClick = onMapClick, onLongClick = onMapLongClick)
        )
    }
}

@OptIn(MapsComposeExperimentalApi::class)
@Composable
@GoogleMapComposable
private fun PathPreviewBoundsMapEffect(
    resolvedBounds: LatLngBounds?,
    initialCameraPosition: CameraPosition?,
    containerSize: IntSize,
    isMapLoaded: Boolean,
    retryCount: Int,
    boundsPaddingPx: Int,
    onRetryCountChange: (Int) -> Unit,
    onFallbackSync: () -> Unit
) {
    MapEffect(resolvedBounds, initialCameraPosition, containerSize, isMapLoaded, retryCount, boundsPaddingPx) { map ->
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
                onRetryCountChange(0)
            } else if (retryCount < MAX_CAMERA_RETRY_ATTEMPTS) {
                delay(CAMERA_RETRY_DELAY_MS)
                onRetryCountChange(retryCount + 1)
            } else {
                onFallbackSync()
            }
        }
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
        path,
        paths,
        actualStart,
        actualEnd,
        actualApex,
        startTitle,
        endTitle,
        apexTitle,
        apexIconRes,
        apexColor,
        isDark,
        context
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
    context: Context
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
