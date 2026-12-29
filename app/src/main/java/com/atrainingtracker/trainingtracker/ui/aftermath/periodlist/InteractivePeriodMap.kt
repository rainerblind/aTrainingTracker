/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.map.*
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.*
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.*
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Provides the exhaustive spatial analytics view for a specific training period.
 *
 * This component blends multiple data tiers to achieve high-performance visualization:
 * 1. **Tier 1 (Instant)**: Renders the pre-calculated spatial anchors (N/S/E/W) immediately.
 * 2. **Tier 2 (Heatmap)**: Renders the complete historical density map from the provided [mapState].
 * 3. **Tier 3 (Detail)**: Displays individual member traces and technical markers (Start/End/Apex).
 *
 * It utilizes the standard project-wide [ATrainingTrackerMap] engine with [MapZoomFocus.EXPLICIT_BOUNDS].
 */
/**
 * Provides the exhaustive spatial analytics view for a specific training period.
 *
 * This component blends multiple data tiers to achieve high-performance visualization:
 * 1. **Tier 1 (Instant)**: Renders the pre-calculated spatial anchors (N/S/E/W) immediately.
 * 2. **Tier 2 (Heatmap)**: Renders the complete historical density map from the provided [mapState].
 * 3. **Tier 3 (Detail)**: Displays individual member traces and technical markers (Start/End/Apex).
 *
 * Architectural Role: Primary analytical map view for historical periods.
 * Performance: Uses pre-simplified paths from [PeriodMapState] to ensure zero-latency population.
 */
@OptIn(MapsComposeExperimentalApi::class)
@Composable
fun InteractivePeriodMap(
    summary: PeriodSummary,
    mapState: PeriodMapState, // ATT-440: Adoption of discrete MapState
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    memberMarkers: List<PeriodPeakMarker> = emptyList(),
    memberTracks: List<MapTrack> = emptyList(),
    heatmapPaths: List<List<LatLng>> = emptyList(),
    cameraPositionState: CameraPositionState = rememberCameraPositionState(),
    shouldTakeSnapshot: Boolean = false,
    onSnapshotReady: (Bitmap) -> Unit = {}
) {
    val context = LocalContext.current
    val noLocation = remember { MutableStateFlow<LatLng?>(null) }
    
    // --- 1. INSTANT MAP SETUP (ATT-346 Relational, ATT-1151 Multi-Region Support) ---
    // If a specific region is selected, prioritize that region's bounds.
    // If "All Regions" is selected (selectedRegionId == null), construct bounds covering all detected regions.
    // Fallback to overall summary bounds.
    val activeRegion = remember(mapState.regions, mapState.selectedRegionId) {
        if (mapState.selectedRegionId != null) {
            mapState.regions.find { it.id == mapState.selectedRegionId }
        } else null
    }

    val periodBounds = remember(summary.periodType, summary.startTimestampS, activeRegion?.bounds, mapState.selectedRegionId, mapState.regions) {
        if (activeRegion != null) {
            activeRegion.bounds
        } else if (mapState.regions.isNotEmpty() && mapState.selectedRegionId == null) {
            val allRegionPoints = mapState.regions.flatMap { listOf(it.bounds.southwest, it.bounds.northeast) }
            SpatialRegionEngine.buildNormalizedBounds(allRegionPoints)
        } else if (summary.minLat < 90.0 && summary.minLat != 0.0 && summary.minLat <= summary.maxLat) {
            LatLngBounds(LatLng(summary.minLat, summary.minLng), LatLng(summary.maxLat, summary.maxLng))
        } else null
    }

    // --- 2. PROGRESSIVE CONTENT ---
    // Anchor routes (instantly available, pre-decoded off main thread when possible)
    val anchorTracks = remember(summary.workoutIdToPathMap, summary.workoutIdToPolylineMap) {
        if (summary.workoutIdToPathMap.isNotEmpty()) {
            summary.workoutIdToPathMap.mapNotNull { (id, path) ->
                if (path.isEmpty()) return@mapNotNull null
                val sport = summary.workoutIdToSportMap[id] ?: BSportType.UNKNOWN
                MapTrack(id, TrackType.BEST, sport, path.map { PathPoint(0.0, it, 0.0) })
            }
        } else {
            summary.workoutIdToPolylineMap.mapNotNull { (id, polyline) ->
                if (polyline.isEmpty()) return@mapNotNull null
                val path = try { PolyUtil.decode(polyline) } catch (e: Exception) { emptyList() }
                val sport = summary.workoutIdToSportMap[id] ?: BSportType.UNKNOWN
                MapTrack(id, TrackType.BEST, sport, path.map { PathPoint(0.0, it, 0.0) })
            }
        }
    }
    
    val fallbackColor = MaterialTheme.colorScheme.primary

    ATrainingTrackerMap(
        zoomFocus = if (periodBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        initialBounds = periodBounds,
        boundsFocusTrigger = mapState.focusEpochMs,
        currentLocationFlow = noLocation,
        style = MapStyle(useMutedStyle = true),
        modifier = modifier,
        onMapClick = { latLng ->
            val zoom = cameraPositionState.position.zoom
            val hitId = findClosestTrackOnMapClick(latLng, mapState.workoutIdToHeatmapPathMap, zoom)
            if (hitId != null) {
                onWorkoutClick(hitId)
            }
        },
        shouldTakeSnapshot = shouldTakeSnapshot,
        onSnapshotReady = onSnapshotReady,
        content = {
            // 1. Render Anchor Tracks (North/South/East/West/Longest) instantly during loading only (REQ-PER-021.2)
            // In period overview, suppress anchor tracks in favor of the pure line-density heatmap (REQ-PER-024.1)
            if (mapState.isLoading && memberTracks.isNotEmpty()) {
                anchorTracks.forEach { track ->
                    path(track, alpha = 0.5f, onPathClick = { onWorkoutClick(it) })
                }
            }

            // 2. Extrema Markers (Rendered only when a workout is peeked/selected - REQ-PER-024.1)
            if (memberTracks.isNotEmpty() && summary.extremaMarkers.isNotEmpty()) {
                val markersList = summary.extremaMarkers.map { marker ->
                    val color = when (marker.markerType) {
                        PeriodMarkerType.START -> TTColor.StartPoint
                        PeriodMarkerType.END -> TTColor.EndPoint
                        PeriodMarkerType.DISTANCE -> TTColor.ApexPoint
                        else -> fallbackColor
                    }
                    LocationMarker(
                        position = marker.pos, iconResId = marker.iconResId, title = marker.title,
                        iconDescriptor = createSensorMarker(
                            context,
                            marker.iconResId,
                            color,
                            TTColor.MapPinIconContent
                        ),
                        alpha = 0.9f,
                        onClick = { onWorkoutClick(marker.workoutId); true }
                    )
                }
                markers(markersList)
            }
            
            // 3. Render Detail for selected workout track (ATT-440 Cluster algorithm / REQ-PER-024.1)
            if (!mapState.isLoading && memberTracks.isNotEmpty()) {
                // High-alpha prominent highlight for the peeked workout track
                memberTracks.forEach { track ->
                    path(track, alpha = 0.95f, onPathClick = { onWorkoutClick(it) })
                }
                
                // Add filtered member markers for peeked workout
                val memberMarkersList = memberMarkers.map { marker ->
                    val color = when (marker.markerType) {
                        PeriodMarkerType.START -> TTColor.StartPoint
                        PeriodMarkerType.END -> TTColor.EndPoint
                        PeriodMarkerType.DISTANCE -> TTColor.ApexPoint
                        else -> fallbackColor
                    }
                    LocationMarker(
                        position = marker.pos, iconResId = marker.iconResId, title = marker.title,
                        iconDescriptor = createSensorMarker(
                            context,
                            marker.iconResId,
                            color,
                            TTColor.MapPinIconContent
                        ),
                        alpha = 0.9f,
                        onClick = { onWorkoutClick(marker.workoutId); true }
                    )
                }
                markers(memberMarkersList)
            }

            // 4. Render full heatmap as it becomes ready in the background (REQ-PER-024.1)
            if (heatmapPaths.isNotEmpty()) {
                heatmap(heatmapPaths, opacity = 1.0, colorLut = ThermalColorLut.HOT, normalizeCorridors = true)
            }
        }
    )
}
