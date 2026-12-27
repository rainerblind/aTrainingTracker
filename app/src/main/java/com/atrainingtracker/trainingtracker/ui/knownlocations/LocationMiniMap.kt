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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.createCenteredHeartGlyphMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import java.util.Locale

private const val MINI_MAP_DEFAULT_ZOOM = 15f
private const val MINI_MAP_WORLD_ZOOM = 2f
private const val MINI_MAP_CIRCLE_RADIUS_FACTOR = 0.35f
private const val MINI_MAP_HEART_ALPHA = 0.85f
private const val MINI_MAP_STROKE_WIDTH = 2f
private const val MARKER_ANCHOR_CENTER = 0.5f
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

private val MINI_MAP_UI_SETTINGS = MapUiSettings(
    zoomControlsEnabled = false,
    myLocationButtonEnabled = false,
    compassEnabled = false,
    mapToolbarEnabled = false
)

/**
 * Inline mini-map showing the known location marker and its geofence radius (`REQ-STB-058.2`).
 * Handles [LocalInspectionMode] gracefully and supports interactive coordinate picking in create mode.
 */
@Composable
fun LocationMiniMap(
    latLng: LatLng,
    radius: Double,
    modifier: Modifier = Modifier,
    isInteractive: Boolean = false,
    onMapClick: ((LatLng) -> Unit)? = null
) {
    val hasValidCoordinates = GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)
    val isInspection = LocalInspectionMode.current
    val mapsReadinessState = if (isInspection) {
        MapsReadinessState.UNAVAILABLE
    } else {
        rememberGoogleMapsReadinessState()
    }
    if (isInspection || mapsReadinessState != MapsReadinessState.READY) {
        LocationMiniMapPlaceholder(latLng, radius, hasValidCoordinates, modifier)
    } else {
        LocationMiniMapGoogleMap(latLng, radius, hasValidCoordinates, isInteractive, onMapClick, modifier)
    }
}

@Composable
private fun LocationMiniMapPlaceholder(
    latLng: LatLng,
    radius: Double,
    hasValidCoordinates: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val circleRadius = size.minDimension * MINI_MAP_CIRCLE_RADIUS_FACTOR
            drawCircle(color = TTColor.GeofenceFill, radius = circleRadius, center = center)
            drawCircle(
                color = TTColor.GeofenceStroke,
                radius = circleRadius,
                center = center,
                style = Stroke(width = MINI_MAP_STROKE_WIDTH.dp.toPx())
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = TTColor.GeofencePin
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (hasValidCoordinates) {
                    String.format(Locale.US, "%.5f, %.5f (r=%.0fm)", latLng.latitude, latLng.longitude, radius)
                } else {
                    "-- , --"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LocationMiniMapGoogleMap(
    latLng: LatLng,
    radius: Double,
    hasValidCoordinates: Boolean,
    isInteractive: Boolean,
    onMapClick: ((LatLng) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(
            if (hasValidCoordinates) latLng else LatLng(0.0, 0.0),
            if (hasValidCoordinates) MINI_MAP_DEFAULT_ZOOM else MINI_MAP_WORLD_ZOOM
        )
    }
    val heartMarkerIcon = remember(context) {
        createCenteredHeartGlyphMarker(context, TTColor.GeofencePin, Color.White, MINI_MAP_HEART_ALPHA)
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val offlineBaseMapState = rememberOfflineBaseMapState(
        isDark = isDark,
        targetPoints = remember(latLng, hasValidCoordinates) {
            if (hasValidCoordinates) listOf(latLng) else emptyList()
        },
        checkTargetCoverage = true,
        coveredWhenNoTargetGeometry = false
    )
    var isMapLoaded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        GoogleMap(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) TTColor.DarkMapCanvas else Color.White),
            cameraPositionState = cameraPositionState,
            mapViewFactory = ::CleanupMapView,
            properties = offlineBaseMapState.mapProperties,
            onMapLoaded = { isMapLoaded = true },
            onMapClick = { tapped ->
                if (isInteractive && GeoUtils.isValidGpsCoordinate(tapped.latitude, tapped.longitude)) {
                    onMapClick?.invoke(tapped)
                }
            },
            uiSettings = MINI_MAP_UI_SETTINGS
        ) {
            OfflineBaseTileOverlay(offlineBaseMapState)
            if (hasValidCoordinates) {
                Marker(
                    state = remember(latLng) { MarkerState(position = latLng) },
                    icon = heartMarkerIcon,
                    anchor = Offset(MARKER_ANCHOR_CENTER, MARKER_ANCHOR_CENTER)
                )
                Circle(
                    center = latLng,
                    radius = radius,
                    fillColor = TTColor.GeofenceFill,
                    strokeColor = TTColor.GeofenceStroke,
                    strokeWidth = MINI_MAP_STROKE_WIDTH
                )
            }
        }
        DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)
        OfflineOsmAttributionOverlay(offlineBaseMapState)
    }
}
