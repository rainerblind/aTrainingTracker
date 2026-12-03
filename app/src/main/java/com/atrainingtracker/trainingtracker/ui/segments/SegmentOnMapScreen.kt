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

package com.atrainingtracker.trainingtracker.ui.segments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.helpers.combineWorkoutAndShare
import com.atrainingtracker.trainingtracker.segments.SegmentSummary
import com.atrainingtracker.trainingtracker.ui.segments.SegmentHeader
import com.atrainingtracker.trainingtracker.ui.segments.SegmentDetails
import com.atrainingtracker.trainingtracker.ui.map.ATrainingTrackerMap
import com.atrainingtracker.trainingtracker.ui.map.ElevationProfile
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout
import com.atrainingtracker.trainingtracker.ui.map.MappablePath
import com.atrainingtracker.trainingtracker.ui.map.SegmentOverlapMatcher
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.routes.RouteSegmentMatcher
import com.atrainingtracker.trainingtracker.routes.SegmentMatchedRoute
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Computes which segments on [SegmentOnMapScreen] spatially overlap a displayed [MapRoute] or
 * [MapTrack] in [backgroundPaths] (`REQ-UI-319`, `ATT-10019`). Returns empty when inspecting a
 * standalone segment with no underlying route or track.
 */
internal fun findOverlappingSegmentOnMapIds(
    segment: MapSegment?,
    backgroundPaths: List<MappablePath>
): Set<Long> {
    val underlyingPolylines = backgroundPaths
        .filter { it is MapRoute || it is MapTrack }
        .map { it.latLngs }
    if (underlyingPolylines.isEmpty()) return emptySet()

    val candidateSegments = buildList {
        if (segment != null) add(segment)
        backgroundPaths.forEach { path ->
            if (path is MapSegment) add(path)
        }
    }
    return SegmentOverlapMatcher.findOverlappingSegmentIds(candidateSegments, underlyingPolylines)
}

/**
 * Resolves overlap-aware [MapSegment.isDashed] flags for [SegmentOnMapScreen] (`REQ-UI-319`,
 * `ATT-10019`): standalone segments always render solid (`isDashed = false`), even if an incoming
 * [MapSegment] arrived dashed from another surface (e.g., `MapScreenWithTrack`).
 */
internal fun resolveSegmentOnMapPaths(
    segment: MapSegment?,
    backgroundPaths: List<MappablePath>,
    overlappingSegmentIds: Set<Long>
): Pair<MapSegment?, List<MappablePath>> {
    val resolvedPrimary = segment?.let { seg ->
        val shouldDash = seg.stravaId in overlappingSegmentIds
        if (seg.isDashed == shouldDash) seg else seg.copy(isDashed = shouldDash)
    }
    val resolvedBackground = backgroundPaths.map { path ->
        if (path is MapSegment) {
            val shouldDash = path.stravaId in overlappingSegmentIds
            if (path.isDashed == shouldDash) path else path.copy(isDashed = shouldDash)
        } else {
            path
        }
    }
    return resolvedPrimary to resolvedBackground
}

@Composable
fun SegmentOnMapScreen(
    segmentSummary: SegmentSummary?,
    segment: MapSegment?,
    backgroundPaths: List<MappablePath> = emptyList(),
    candidateRoutes: List<RouteWithPath> = emptyList(),
    onRouteClick: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier,
    useStatusBarsPadding: Boolean = true,
    showMap: Boolean = true,
    onHeaderHeightMeasured: ((Dp) -> Unit)? = null
) {
    val bSportType = segment?.bSportType ?: segmentSummary?.bSportType ?: BSportType.UNKNOWN

    val segmentBounds = remember(segmentSummary) {
        if (segmentSummary?.minLat != null && segmentSummary.maxLat != null && segmentSummary.minLng != null && segmentSummary.maxLng != null) {
            com.google.android.gms.maps.model.LatLngBounds(
                LatLng(segmentSummary.minLat, segmentSummary.minLng),
                LatLng(segmentSummary.maxLat, segmentSummary.maxLng)
            )
        } else null
    }

    val matchingRoutes by produceState(
        initialValue = emptyList<SegmentMatchedRoute>(),
        key1 = segment?.path,
        key2 = candidateRoutes,
        key3 = segmentSummary
    ) {
        val segPath = segment?.path
        value = if (!segPath.isNullOrEmpty() && candidateRoutes.isNotEmpty() && segmentSummary != null) {
            val segmentWithPath = SegmentWithPath(
                summary = segmentSummary,
                path = segPath
            )
            RouteSegmentMatcher.findRoutesContainingSegment(
                segment = segmentWithPath,
                candidateRoutes = candidateRoutes
            )
        } else {
            emptyList()
        }
    }

    val overlappingSegmentIds by produceState<Set<Long>>(
        initialValue = emptySet(),
        key1 = segment,
        key2 = backgroundPaths
    ) {
        value = withContext(Dispatchers.Default) {
            findOverlappingSegmentOnMapIds(segment, backgroundPaths)
        }
    }

    val (resolvedSegment, resolvedBackgroundPaths) = remember(segment, backgroundPaths, overlappingSegmentIds) {
        resolveSegmentOnMapPaths(segment, backgroundPaths, overlappingSegmentIds)
    }

    MapDetailLayout(
        bSportType = bSportType,
        zoomFocus = if (segmentBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        initialBounds = segmentBounds,
        activeScrubPath = segment?.path,
        useStatusBarsPadding = useStatusBarsPadding,
        showMap = showMap,
        onHeaderHeightMeasured = onHeaderHeightMeasured,
        analyticsContent = if (matchingRoutes.isNotEmpty()) {
            {
                SegmentRoutesSection(
                    matchingRoutes = matchingRoutes,
                    onRouteClick = onRouteClick
                )
            }
        } else null,
        header = {
            segmentSummary?.let {
                Column {
                    SegmentHeader(
                        summary = it,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.fillMaxWidth(),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    SegmentDetails(
                        summary = it,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
                    )
                }
            }
        },
        mapContent = {
            if (resolvedSegment != null) segments(listOf(resolvedSegment))
            contextualPaths(resolvedBackgroundPaths)
        },
        modifier = modifier
    )
}
