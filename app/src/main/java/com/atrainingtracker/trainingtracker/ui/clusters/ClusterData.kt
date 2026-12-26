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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import java.util.EnumMap

private const val MEMBER_MARKER_ALPHA = 0.5f

enum class ClusterMarkerType {
    START, END, DISTANCE, ALTITUDE_MIN, ALTITUDE_MAX
}

data class ClusterPeakMarker(
    val workoutId: Long,
    val pos: LatLng,
    val iconResId: Int,
    val title: String,
    val markerType: ClusterMarkerType
)

/**
 * Preloaded off-Main sport metadata for cluster cards, headers, dashboards, and candidate dialogs
 * (`REQ-STB-057.2`, `REQ-NFR-018`).
 */
data class ClusterSportMetadata(
    val sportName: String,
    val bSportType: BSportType,
    val linkedEquipment: List<String> = emptyList()
)

/**
 * Encapsulates the UI state for the cluster detail map (ATT-359).
 * Pre-calculating this in the background prevents main-thread jank.
 */
data class ClusterMapState(
    val tracks: List<MapTrack> = emptyList(),
    val heatmapPaths: List<List<LatLng>> = emptyList(),
    val memberMarkers: List<ClusterPeakMarker> = emptyList(),
    val isLoading: Boolean = false
)

/**
 * Pure in-memory geodesic location lookup matching `KnownLocationsDatabaseManager.getMyLocation`
 * semantics (`distance < radius`, picking nearest match) with zero SQLite queries (`REQ-STB-057.2`).
 */
internal fun resolveLocationNameFromKnownLocations(
    lat: Double,
    lng: Double,
    locations: List<KnownLocationItem>
): String? {
    if (!GeoUtils.isValidGpsCoordinate(lat, lng) || locations.isEmpty()) return null
    var bestName: String? = null
    var minDistance = Double.MAX_VALUE
    for (loc in locations) {
        if (loc.radius > 0 && GeoUtils.isValidGpsCoordinate(loc.latLng.latitude, loc.latLng.longitude)) {
            val dist = GeoUtils.haversineDistanceMeters(lat, lng, loc.latLng.latitude, loc.latLng.longitude)
            if (dist < loc.radius && dist < minDistance) {
                minDistance = dist
                bestName = loc.name
            }
        }
    }
    return bestName
}

internal fun buildWorkoutPeakMarkers(
    application: Application,
    w: WorkoutData
): List<ClusterPeakMarker> = buildList {
    w.startLatLng?.let {
        add(
            ClusterPeakMarker(
                w.id, it, R.drawable.control_start,
                application.getString(R.string.start), ClusterMarkerType.START
            )
        )
    }
    w.endLatLng?.let {
        add(
            ClusterPeakMarker(
                w.id, it, R.drawable.control_stop,
                application.getString(R.string.end), ClusterMarkerType.END
            )
        )
    }
    w.maxDisplacementLatLng?.let {
        val apexTitle = application.getString(
            if (w.isPointToPoint) R.string.route_apex else R.string.max_line_distance
        )
        add(ClusterPeakMarker(w.id, it, R.drawable.ic_distance, apexTitle, ClusterMarkerType.DISTANCE))
    }
    w.minAltitudeLatLng?.let {
        add(
            ClusterPeakMarker(
                w.id, it, R.drawable.ic_altitude_min,
                application.getString(R.string.marker_min_altitude), ClusterMarkerType.ALTITUDE_MIN
            )
        )
    }
    w.maxAltitudeLatLng?.let {
        add(
            ClusterPeakMarker(
                w.id, it, R.drawable.ic_altitude_max,
                application.getString(R.string.marker_max_altitude), ClusterMarkerType.ALTITUDE_MAX
            )
        )
    }
}

private fun clusterMarkerTypeStyle(type: ClusterMarkerType): Pair<Int, Color> = when (type) {
    ClusterMarkerType.START -> R.drawable.control_start to TTColor.StartPoint
    ClusterMarkerType.END -> R.drawable.control_stop to TTColor.EndPoint
    ClusterMarkerType.DISTANCE -> R.drawable.ic_distance to TTColor.ApexPoint
    ClusterMarkerType.ALTITUDE_MIN -> R.drawable.ic_altitude_min to TTColor.MinAltitude
    ClusterMarkerType.ALTITUDE_MAX -> R.drawable.ic_altitude_max to TTColor.MaxAltitude
}

/**
 * Resolves at most one cached [BitmapDescriptor] per enabled [ClusterMarkerType] (`<= 5` per screen),
 * strictly gated on [isGoogleMapsReady] so null descriptors are never cached before Maps SDK init
 * (`REQ-STB-057.1`).
 */
internal fun resolveClusterMarkerDescriptors(
    context: Context,
    enabledMarkerTypes: Set<ClusterMarkerType>,
    isGoogleMapsReady: Boolean,
    iconColor: Color = Color.White,
    descriptorProvider: (Context, Int, Color, Color) -> BitmapDescriptor? = ::createSensorMarker
): Map<ClusterMarkerType, BitmapDescriptor?> {
    if (!isGoogleMapsReady || enabledMarkerTypes.isEmpty()) return emptyMap()
    val descriptors = EnumMap<ClusterMarkerType, BitmapDescriptor?>(ClusterMarkerType::class.java)
    for (type in enabledMarkerTypes) {
        val (iconResId, pinColor) = clusterMarkerTypeStyle(type)
        descriptors[type] = descriptorProvider(context, iconResId, pinColor, iconColor)
    }
    return descriptors
}

/**
 * Maps member [ClusterPeakMarker]s into [LocationMarker]s reusing pre-resolved [descriptorsByType]
 * (`<= 5` per screen) across both `WorkoutClusterHeatmapScreen` and `ClusterOnMapSheet` (`REQ-STB-057.1`).
 */
internal fun buildClusterMemberLocationMarkers(
    memberMarkers: List<ClusterPeakMarker>,
    enabledMarkerTypes: Set<ClusterMarkerType>,
    descriptorsByType: Map<ClusterMarkerType, BitmapDescriptor?>,
    onSelectWorkout: ((Long) -> Unit)? = null
): List<LocationMarker> {
    if (memberMarkers.isEmpty() || enabledMarkerTypes.isEmpty()) return emptyList()
    return memberMarkers
        .filter { it.markerType in enabledMarkerTypes }
        .map { marker ->
            LocationMarker(
                position = marker.pos,
                iconResId = marker.iconResId,
                title = marker.title,
                iconDescriptor = descriptorsByType[marker.markerType],
                alpha = MEMBER_MARKER_ALPHA,
                onClick = if (onSelectWorkout != null) {
                    {
                        onSelectWorkout(marker.workoutId)
                        true
                    }
                } else {
                    { false }
                }
            )
        }
}
