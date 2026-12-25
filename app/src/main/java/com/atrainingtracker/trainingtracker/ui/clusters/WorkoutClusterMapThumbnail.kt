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

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_HEATMAP_ROUTE_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_PRIMARY_ROUTE_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil

/** Standard landscape map preview width in dp (`REQ-UI-493.3`, `ATT-8748`). */
internal const val THUMBNAIL_WIDTH_DP = 175

/** Standard landscape map preview height in dp (`REQ-UI-493.3`, `ATT-8748`). */
internal const val THUMBNAIL_HEIGHT_DP = 120

/** Camera bounds padding in pixels for landscape card previews (`16..20 px`, `REQ-UI-493.3`). */
internal const val THUMBNAIL_BOUNDS_PADDING_PX = 18

internal const val CLUSTER_THUMBNAIL_TEST_TAG = "cluster_map_preview_thumbnail"
internal const val WORKOUT_THUMBNAIL_TEST_TAG = "unclustered_workout_map_preview_thumbnail"
internal const val CLUSTER_METADATA_TEST_TAG = "cluster_metadata_block"
internal const val WORKOUT_METADATA_TEST_TAG = "unclustered_workout_metadata_block"

internal const val THUMBNAIL_SPACER_DP = 12
internal const val THUMBNAIL_CORNER_RADIUS_DP = 12
internal const val HEATMAP_POLYLINE_ALPHA = 0.38f

private const val MIN_METADATA_WIDTH_DP = 160
private const val MIN_THUMBNAIL_WIDTH_DP = 110
private const val CARD_HORIZONTAL_OVERHEAD_DP = 52
private const val AUTHORITATIVE_ROUTE_Z_INDEX = 10f
private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val MAX_VALID_LAT = 90.0

/**
 * Resolves the landscape map preview width in dp so metadata retains at least 160 dp on narrow
 * viewports (e.g., 360 dp) without placing `BoxWithConstraints` inside `IntrinsicSize.Min`.
 */
internal fun resolveClusterThumbnailWidthDp(screenWidthDp: Int): Int {
    val maxThumbnailForMetadata = screenWidthDp - CARD_HORIZONTAL_OVERHEAD_DP - MIN_METADATA_WIDTH_DP
    return maxThumbnailForMetadata.coerceIn(MIN_THUMBNAIL_WIDTH_DP, THUMBNAIL_WIDTH_DP)
}

internal fun resolveClusterMapBounds(
    minLat: Double?,
    maxLat: Double?,
    minLng: Double?,
    maxLng: Double?,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?
): LatLngBounds? {
    val hasExplicitBounds = minLat != null && maxLat != null &&
        minLng != null && maxLng != null &&
        minLat < MAX_VALID_LAT
    return when {
        hasExplicitBounds -> LatLngBounds(LatLng(minLat!!, minLng!!), LatLng(maxLat!!, maxLng!!))
        start != null && end != null && apex != null -> {
            LatLngBounds.Builder().include(start).include(end).include(apex).build()
        }
        else -> null
    }
}

private fun decodePolylineSafely(encoded: String): List<LatLng> {
    if (encoded.isBlank()) return emptyList()
    return try {
        PolyUtil.decode(encoded)
    } catch (_: IllegalArgumentException) {
        emptyList()
    } catch (_: IndexOutOfBoundsException) {
        emptyList()
    }
}

/**
 * Decodes cluster heatmap preview polylines and an optional authoritative route polyline into
 * styled [PreviewPolyline] overlays for [PathPreviewMap] (`REQ-UI-2789.3`, `REQ-UI-493.3`).
 */
internal fun buildClusterThumbnailPolylines(
    previewPolylines: List<String>,
    authoritativePolyline: String?,
    pathColor: Color,
    authoritativeColor: Color = TTColor.RouteSelected
): List<PreviewPolyline> = buildList {
    val isHeatmap = previewPolylines.size > 1
    previewPolylines.forEach { encoded ->
        val points = decodePolylineSafely(encoded)
        if (points.isNotEmpty()) {
            add(
                PreviewPolyline(
                    points = points,
                    color = if (isHeatmap) pathColor.copy(alpha = HEATMAP_POLYLINE_ALPHA) else pathColor,
                    roundCaps = true,
                    widthDp = if (isHeatmap) PREVIEW_HEATMAP_ROUTE_WIDTH_DP else PREVIEW_PRIMARY_ROUTE_WIDTH_DP,
                    cased = !isHeatmap
                )
            )
        }
    }
    authoritativePolyline?.let { encoded ->
        val points = decodePolylineSafely(encoded)
        if (points.isNotEmpty()) {
            add(
                PreviewPolyline(
                    points = points,
                    color = authoritativeColor,
                    roundCaps = true,
                    zIndex = AUTHORITATIVE_ROUTE_Z_INDEX,
                    widthDp = PREVIEW_PRIMARY_ROUTE_WIDTH_DP,
                    cased = true
                )
            )
        }
    }
}

@Composable
internal fun ClusterMapPreviewThumbnail(
    widthDp: Int,
    bounds: LatLngBounds?,
    previewPolylines: List<String>,
    authoritativePolyline: String?,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    sportTypeId: Long? = null,
    bSportType: BSportType? = null
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
    val pathColor = MaterialTheme.colorScheme.primary
    val authoritativeColor = if (isDark) TTColor.DarkMapTrackCyan else TTColor.RouteSelected
    val additionalPaths = remember(previewPolylines, authoritativePolyline, pathColor, authoritativeColor) {
        buildClusterThumbnailPolylines(
            previewPolylines = previewPolylines,
            authoritativePolyline = authoritativePolyline,
            pathColor = pathColor,
            authoritativeColor = authoritativeColor
        )
    }

    Surface(
        modifier = Modifier
            .size(width = widthDp.dp, height = THUMBNAIL_HEIGHT_DP.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(THUMBNAIL_CORNER_RADIUS_DP.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        PathPreviewMap(
            modifier = Modifier.fillMaxSize(),
            start = start,
            end = end,
            apex = apex,
            targetBounds = bounds,
            onMapClick = onClick,
            additionalPaths = additionalPaths,
            boundsPaddingPx = THUMBNAIL_BOUNDS_PADDING_PX,
            onMapLongClick = onLongClick,
            sportTypeId = sportTypeId,
            bSportType = bSportType
        )
    }
}
