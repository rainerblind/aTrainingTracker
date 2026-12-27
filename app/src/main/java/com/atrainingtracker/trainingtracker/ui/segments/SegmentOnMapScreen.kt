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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.MapDetailAnalyticsOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailDisplayOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailInteractionCallbacks
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout
import com.atrainingtracker.trainingtracker.ui.map.MappablePath
import com.atrainingtracker.trainingtracker.ui.map.buildValidatedLatLngBounds
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.routes.RouteSegmentMatcher
import com.atrainingtracker.trainingtracker.routes.SegmentMatchedRoute
import com.atrainingtracker.trainingtracker.segments.SegmentWithPath
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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
    onHeaderHeightMeasured: ((Dp) -> Unit)? = null,
    matcherDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    val bSportType = segment?.bSportType ?: segmentSummary?.bSportType ?: BSportType.UNKNOWN

    val segmentBounds = remember(segmentSummary) { computeExplicitSegmentBounds(segmentSummary) }

    val matchingRoutes by rememberMatchingRoutesForSegment(
        segmentPath = segment?.path,
        segmentSummary = segmentSummary,
        candidateRoutes = candidateRoutes,
        matcherDispatcher = matcherDispatcher
    )

    MapDetailLayout(
        bSportType = bSportType,
        zoomFocus = if (segmentBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
        activeScrubPath = segment?.path,
        displayOptions = MapDetailDisplayOptions(
            useStatusBarsPadding = useStatusBarsPadding,
            showMap = showMap
        ),
        analyticsOptions = MapDetailAnalyticsOptions(initialBounds = segmentBounds),
        callbacks = MapDetailInteractionCallbacks(onHeaderHeightMeasured = onHeaderHeightMeasured),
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.fillMaxWidth(),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    SegmentDetails(
                        summary = it,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
                    )
                }
            }
        },
        mapContent = {
            if (segment != null) segments(listOf(segment))
            contextualPaths(backgroundPaths)
        },
        modifier = modifier
    )
}

@Composable
internal fun rememberMatchingRoutesForSegment(
    segmentPath: List<com.atrainingtracker.trainingtracker.ui.map.PathPoint>?,
    segmentSummary: SegmentSummary?,
    candidateRoutes: List<RouteWithPath>,
    matcherDispatcher: CoroutineDispatcher = Dispatchers.Default
): State<List<SegmentMatchedRoute>> = produceState<List<SegmentMatchedRoute>>(
    initialValue = emptyList(),
    segmentPath,
    candidateRoutes,
    segmentSummary,
    matcherDispatcher
) {
    value = if (!segmentPath.isNullOrEmpty() && candidateRoutes.isNotEmpty() && segmentSummary != null) {
        val segmentWithPath = SegmentWithPath(
            summary = segmentSummary,
            path = segmentPath
        )
        RouteSegmentMatcher.findRoutesContainingSegment(
            segment = segmentWithPath,
            candidateRoutes = candidateRoutes,
            dispatcher = matcherDispatcher
        )
    } else {
        emptyList()
    }
}

internal fun computeExplicitSegmentBounds(
    segmentSummary: SegmentSummary?
): com.google.android.gms.maps.model.LatLngBounds? = buildValidatedLatLngBounds(
    minLat = segmentSummary?.minLat,
    minLng = segmentSummary?.minLng,
    maxLat = segmentSummary?.maxLat,
    maxLng = segmentSummary?.maxLng
)
