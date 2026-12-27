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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds

private const val FULL_WORLD_LONGITUDE_SPAN = 360.0
private const val ZERO_SPAN_EPSILON = 1e-6
private const val CENTER_NORMALIZED = 0.5f
private const val MIN_POLYLINE_POINTS = 2
private const val INSPECTION_PADDING_DP = 16f
private const val INSPECTION_GRID_STEPS = 4
private const val INSPECTION_GRID_ALPHA = 0.25f
private const val STUB_FRACTION_18 = 0.18f
private const val STUB_FRACTION_25 = 0.25f
private const val STUB_FRACTION_32 = 0.32f
private const val STUB_FRACTION_48 = 0.48f
private const val STUB_FRACTION_78 = 0.78f
private const val STUB_FRACTION_82 = 0.82f
private const val SAMPLE_DIST_STEP_M = 1200.0
private const val SAMPLE_LAT_0 = 48.1351
private const val SAMPLE_LNG_0 = 11.5820
private const val SAMPLE_LAT_1 = 48.1450
private const val SAMPLE_LNG_1 = 11.5920
private const val SAMPLE_LAT_2 = 48.1520
private const val SAMPLE_LNG_2 = 11.6100
private const val SAMPLE_LAT_3 = 48.1410
private const val SAMPLE_LNG_3 = 11.6050
private const val SAMPLE_LAT_4 = 48.1360
private const val SAMPLE_LNG_4 = 11.5840
private const val SAMPLE_STEP_3 = 3
private const val SAMPLE_STEP_4 = 4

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

private fun DrawScope.drawCasedInspectionPath(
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

private fun DrawScope.drawCompactInspectionDot(
    center: Offset,
    fillColor: Color,
    ringColor: Color
) {
    val fillRadius = (PREVIEW_COMPACT_DOT_DIAMETER_DP / 2f).dp.toPx()
    val outerRadius = fillRadius + PREVIEW_COMPACT_DOT_RING_WIDTH_DP.dp.toPx()
    drawCircle(color = ringColor, radius = outerRadius, center = center)
    drawCircle(color = fillColor, radius = fillRadius, center = center)
}

private fun DrawScope.drawInspectionStubPreview(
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

private fun DrawScope.drawInspectionBoundedPaths(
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
                composePath,
                resolvePreviewTrackColor(mappablePath.color, isDark),
                primaryCorePx,
                casingColor,
                cased = true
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

private fun buildInspectionPath(points: List<LatLng>, toOffset: (LatLng) -> Offset): Path =
    Path().apply {
        points.forEachIndexed { index, latLng ->
            val offset = toOffset(latLng)
            if (index == 0) moveTo(offset.x, offset.y) else lineTo(offset.x, offset.y)
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PathPreviewInspectionCanvas(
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
        drawInspectionGrid(gridColor)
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
        val rawLngSpan = computeNormalizedLongitudeSpan(bounds.southwest.longitude, bounds.northeast.longitude)
        val toOffset: (LatLng) -> Offset = { point ->
            projectPointToCanvas(point, bounds, rawLatSpan, rawLngSpan, padPx, drawWidth, drawHeight)
        }
        val drewAny = drawInspectionBoundedPaths(
            allPaths,
            additionalPaths,
            toOffset,
            primaryCorePx,
            casingColor,
            isDark
        )
        if (!drewAny) {
            val anchorPoints = listOfNotNull(actualStart, actualApex, actualEnd)
            if (anchorPoints.size >= MIN_POLYLINE_POINTS) {
                drawCasedInspectionPath(
                    buildInspectionPath(anchorPoints, toOffset),
                    fallbackColor,
                    primaryCorePx,
                    casingColor,
                    cased = true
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

private fun DrawScope.drawInspectionGrid(gridColor: Color) {
    val stepX = size.width / INSPECTION_GRID_STEPS
    val stepY = size.height / INSPECTION_GRID_STEPS
    for (i in 1 until INSPECTION_GRID_STEPS) {
        drawLine(gridColor, Offset(stepX * i, 0f), Offset(stepX * i, size.height), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, stepY * i), Offset(size.width, stepY * i), strokeWidth = 1f)
    }
}

private fun samplePreviewTrack(): MapTrack {
    val points = listOf(
        PathPoint(0.0, LatLng(SAMPLE_LAT_0, SAMPLE_LNG_0)),
        PathPoint(SAMPLE_DIST_STEP_M, LatLng(SAMPLE_LAT_1, SAMPLE_LNG_1)),
        PathPoint(SAMPLE_DIST_STEP_M * 2, LatLng(SAMPLE_LAT_2, SAMPLE_LNG_2)),
        PathPoint(SAMPLE_DIST_STEP_M * SAMPLE_STEP_3, LatLng(SAMPLE_LAT_3, SAMPLE_LNG_3)),
        PathPoint(SAMPLE_DIST_STEP_M * SAMPLE_STEP_4, LatLng(SAMPLE_LAT_4, SAMPLE_LNG_4))
    )
    return MapTrack(
        id = 1L,
        type = TrackType.BEST,
        bSportType = BSportType.BIKE,
        path = points,
        minLat = SAMPLE_LAT_0,
        minLng = SAMPLE_LNG_0,
        maxLat = SAMPLE_LAT_2,
        maxLng = SAMPLE_LNG_2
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
