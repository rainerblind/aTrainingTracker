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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsUnavailablePlaceholder
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsWarmingUpPlaceholder
import com.atrainingtracker.trainingtracker.ui.map.LapSegmentUtils
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState

private const val MAP_SECTION_LOG_TAG = "LapEditMapSection"
private const val MAP_CARD_HEIGHT_DP = 200
private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val CAMERA_BOUNDS_PADDING_PX = 70
private const val CAMERA_ANIMATE_DURATION_MS = 500
private const val FULL_TRACK_ALPHA = 0.5f
private const val FULL_TRACK_WIDTH_PX = 5f
private const val LAP_TRACK_WIDTH_PX = 10f
private const val Z_INDEX_FULL_TRACK = 1f
private const val Z_INDEX_LAP_TRACK = 2f
private const val Z_INDEX_MARKER = 3f

@Composable
internal fun LapEditMapSection(
    workoutData: WorkoutData,
    currentLap: LapData,
    isPlayServiceAvailable: Boolean
) {
    if (workoutData.mapPolyline.isEmpty()) {
        NoGpsTrackCard()
        return
    }

    val allPoints = remember(workoutData.mapPolyline) {
        try {
            PolyUtil.decode(workoutData.mapPolyline)
        } catch (e: IllegalArgumentException) {
            Log.w(MAP_SECTION_LOG_TAG, "Failed to decode workout polyline", e)
            emptyList()
        } catch (e: StringIndexOutOfBoundsException) {
            Log.w(MAP_SECTION_LOG_TAG, "Truncated workout polyline", e)
            emptyList()
        }
    }
    if (allPoints.isEmpty()) {
        NoGpsTrackCard()
        return
    }

    val allDistances = remember(workoutData.encodedDistances) {
        decodeEncodedDistancesSafely(workoutData.encodedDistances)
    }

    val (startDistM, endDistM) = remember(workoutData.laps, currentLap.lapNr) {
        LapSegmentUtils.calculateLapDistanceRange(workoutData.laps, currentLap.lapNr)
    }
    val lapSegment = remember(allPoints, allDistances, startDistM, endDistM) {
        LapSegmentUtils.sliceLapSegment(allPoints, allDistances, startDistM, endDistM)
    }
    val workoutBounds = remember(allPoints) {
        LapSegmentUtils.calculateWorkoutBounds(allPoints)
    }

    LapEditMapCard(
        allPoints = allPoints,
        lapSegment = lapSegment,
        workoutBounds = workoutBounds,
        isPlayServiceAvailable = isPlayServiceAvailable
    )
}

@Composable
private fun LapEditMapCard(
    allPoints: List<LatLng>,
    lapSegment: List<LatLng>,
    workoutBounds: LatLngBounds?,
    isPlayServiceAvailable: Boolean
) {
    val mapsReadinessState = rememberGoogleMapsReadinessState()

    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(MAP_CARD_HEIGHT_DP.dp)
    ) {
        val isMapsUnavailable = !isPlayServiceAvailable ||
            mapsReadinessState == MapsReadinessState.UNAVAILABLE
        when {
            isMapsUnavailable -> GoogleMapsUnavailablePlaceholder(modifier = Modifier.fillMaxSize())
            mapsReadinessState == MapsReadinessState.WARMING_UP ->
                GoogleMapsWarmingUpPlaceholder(modifier = Modifier.fillMaxSize())
            else -> LapEditInteractiveMap(
                allPoints = allPoints,
                lapSegment = lapSegment,
                workoutBounds = workoutBounds
            )
        }
    }
}

@Composable
private fun LapEditInteractiveMap(
    allPoints: List<LatLng>,
    lapSegment: List<LatLng>,
    workoutBounds: LatLngBounds?
) {
    val cameraPositionState = rememberCameraPositionState()
    var isMapLoaded by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
    val offlineBaseMapState = rememberOfflineBaseMapState(
        isDark = isDark,
        targetPoints = allPoints,
        targetBounds = workoutBounds,
        checkTargetCoverage = true,
        coveredWhenNoTargetGeometry = false
    )

    LaunchedEffect(workoutBounds, isMapLoaded) {
        if (isMapLoaded && workoutBounds != null) {
            animateOrMoveMapBounds(cameraPositionState, workoutBounds)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val mapCanvasColor = if (isDark) TTColor.DarkMapCanvas else TTColor.LightMapCanvas
        GoogleMap(
            modifier = Modifier
                .fillMaxSize()
                .background(mapCanvasColor),
            cameraPositionState = cameraPositionState,
            mapViewFactory = ::CleanupMapView,
            uiSettings = lapEditMapUiSettings(),
            properties = offlineBaseMapState.mapProperties,
            onMapLoaded = { isMapLoaded = true }
        ) {
            OfflineBaseTileOverlay(offlineBaseMapState)
            LapEditMapOverlays(allPoints = allPoints, lapSegment = lapSegment)
        }
        DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)
        OfflineOsmAttributionOverlay(offlineBaseMapState)
    }
}

internal fun decodeEncodedDistancesSafely(encodedDistances: String): List<Double> =
    try {
        NumericalEncodingUtils.decodeDoubles(encodedDistances)
    } catch (e: IllegalArgumentException) {
        Log.w(MAP_SECTION_LOG_TAG, "Failed to decode workout distances", e)
        emptyList()
    } catch (e: StringIndexOutOfBoundsException) {
        Log.w(MAP_SECTION_LOG_TAG, "Truncated workout distances polyline", e)
        emptyList()
    }

// CameraUpdateFactory throws NullPointerException when Maps SDK is uninitialized and
// IllegalStateException / IllegalArgumentException when map layout bounds are not yet ready.
@Suppress("TooGenericExceptionCaught")
private suspend fun animateOrMoveMapBounds(
    cameraPositionState: com.google.maps.android.compose.CameraPositionState,
    workoutBounds: LatLngBounds
) {
    val update = try {
        CameraUpdateFactory.newLatLngBounds(workoutBounds, CAMERA_BOUNDS_PADDING_PX)
    } catch (e: IllegalStateException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map bounds update skipped before initialization", e)
        null
    } catch (e: IllegalArgumentException) {
        Log.d(MAP_SECTION_LOG_TAG, "Invalid map bounds update skipped", e)
        null
    } catch (e: NullPointerException) {
        Log.d(MAP_SECTION_LOG_TAG, "Maps CameraUpdateFactory not yet initialized", e)
        null
    } ?: return
    try {
        cameraPositionState.animate(update, durationMs = CAMERA_ANIMATE_DURATION_MS)
    } catch (e: IllegalStateException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera animate fallback to move", e)
        moveCameraSafely(cameraPositionState, update)
    } catch (e: IllegalArgumentException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera animate invalid args, fallback to move", e)
        moveCameraSafely(cameraPositionState, update)
    } catch (e: NullPointerException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera animate skipped before Maps SDK init", e)
    }
}

@Suppress("TooGenericExceptionCaught")
private fun moveCameraSafely(
    cameraPositionState: com.google.maps.android.compose.CameraPositionState,
    update: com.google.android.gms.maps.CameraUpdate
) {
    try {
        cameraPositionState.move(update)
    } catch (moveErr: IllegalStateException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera move skipped before layout", moveErr)
    } catch (moveErr: IllegalArgumentException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera move invalid bounds", moveErr)
    } catch (moveErr: NullPointerException) {
        Log.d(MAP_SECTION_LOG_TAG, "Map camera move skipped before Maps SDK init", moveErr)
    }
}

private fun lapEditMapUiSettings(): MapUiSettings = MapUiSettings(
    zoomControlsEnabled = false,
    compassEnabled = false,
    mapToolbarEnabled = false,
    myLocationButtonEnabled = false,
    scrollGesturesEnabled = true,
    zoomGesturesEnabled = true,
    rotationGesturesEnabled = false,
    tiltGesturesEnabled = false
)

@Composable
private fun LapEditMapOverlays(
    allPoints: List<LatLng>,
    lapSegment: List<LatLng>
) {
    val context = LocalContext.current
    Polyline(
        points = allPoints,
        color = MaterialTheme.colorScheme.outline.copy(alpha = FULL_TRACK_ALPHA),
        width = FULL_TRACK_WIDTH_PX,
        zIndex = Z_INDEX_FULL_TRACK
    )
    if (lapSegment.isEmpty()) return
    Polyline(
        points = lapSegment,
        color = MaterialTheme.colorScheme.primary,
        width = LAP_TRACK_WIDTH_PX,
        zIndex = Z_INDEX_LAP_TRACK
    )
    lapSegment.firstOrNull()?.let { startPoint ->
        Marker(
            state = remember(startPoint) { MarkerState(position = startPoint) },
            icon = remember { createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint) },
            zIndex = Z_INDEX_MARKER
        )
    }
    lapSegment.lastOrNull()?.let { stopPoint ->
        Marker(
            state = remember(stopPoint) { MarkerState(position = stopPoint) },
            icon = remember { createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint) },
            zIndex = Z_INDEX_MARKER
        )
    }
}

@Composable
internal fun NoGpsTrackCard() {
    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.no_gps_track_available),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
