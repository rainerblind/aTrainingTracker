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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val ELEV_CARD_RADIUS_DP = 12
private const val ELEV_TILE_RADIUS_DP = 8
private const val ELEV_CANVAS_HEIGHT_DP = 196
private const val ELEV_TOP_PAD_DP = 24
private const val ELEV_BOTTOM_PAD_DP = 12
private const val ELEV_SIDE_PAD_DP = 10
private const val ELEV_RIDGE_STROKE_DP = 2.5f
private const val ELEV_LINE_STROKE_DP = 1.2f
private const val ELEV_PEAK_HALO_DP = 7
private const val ELEV_PEAK_CORE_DP = 3.5f
private const val ELEV_PILL_PAD_H_DP = 6
private const val ELEV_PILL_PAD_V_DP = 2
private const val ELEV_PILL_RADIUS_DP = 6
private const val ELEV_MIN_LABEL_GAP_DP = 4
private const val ELEV_TOP_PILL_OVERHANG_FRAC = 0.4f
private const val ELEV_DASH_ON_PX = 8f
private const val ELEV_DASH_OFF_PX = 6f
private const val ELEV_SKY_TINT_ALPHA = 0.08f
private const val ELEV_BACK_RIDGE_ALPHA = 0.55f
private const val ELEV_BACK_BOTTOM_ALPHA = 0.08f
private const val ELEV_MID_RIDGE_ALPHA = 0.22f
private const val ELEV_FRONT_TOP_ALPHA = 0.78f
private const val ELEV_FRONT_BOTTOM_ALPHA = 0.14f
private const val ELEV_UNREACHED_LINE_ALPHA = 0.45f
private const val ELEV_PILL_BG_ALPHA = 0.92f
private const val ELEV_PEAK_HALO_ALPHA = 0.28f
private const val ELEV_MIN_SILHOUETTE_FRAC = 0.08f
private const val ELEV_SUMMIT_X_FRAC = 0.25f

private const val PREVIEW_ELEV_ULTRA_M = 142_500
private const val PREVIEW_ELEV_EVEREST_M = 9_640
private const val PREVIEW_SUMMIT_STELVIO_M = 2_758
private const val PREVIEW_SUMMIT_PASS_M = 2_115
private const val PREVIEW_SUMMIT_WORKOUT_ID = 201L
private const val PREVIEW_PASS_WORKOUT_ID = 12L

private val BACK_RANGE_PROFILE = listOf(
    0.00f to 0.34f,
    0.16f to 0.62f,
    0.30f to 0.48f,
    0.48f to 0.88f,
    0.64f to 0.58f,
    0.78f to 0.74f,
    0.91f to 0.45f,
    1.00f to 0.30f
)

private val MID_RANGE_PROFILE = listOf(
    0.00f to 0.20f,
    0.18f to 0.42f,
    0.34f to 0.30f,
    0.54f to 0.56f,
    0.72f to 0.36f,
    0.86f to 0.46f,
    1.00f to 0.22f
)

private val ATHLETE_RANGE_PROFILE = listOf(
    0.00f to 0.18f,
    0.10f to 0.48f,
    0.17f to 0.36f,
    ELEV_SUMMIT_X_FRAC to 1.00f,
    0.43f to 0.56f,
    0.62f to 0.72f,
    0.80f to 0.42f,
    1.00f to 0.16f
)

private data class ResolvedLandmarkLabel(
    val landmark: SportingElevationLandmark,
    val labelText: String
)

private class ElevationDrawCache {
    val fillPath = Path()
    val ridgePath = Path()
    var cachedHeight: Float = Float.NaN
    var cachedSummitY: Float = Float.NaN
    var cachedPalette: TTColor.SportingJourneyPalette? = null
    var skyBrush: Brush? = null
    var backBrush: Brush? = null
    var midBrush: Brush? = null
    var frontBrush: Brush? = null

    fun ensureBrushes(
        palette: TTColor.SportingJourneyPalette,
        topPad: Float,
        baseY: Float,
        summitY: Float,
        canvasHeight: Float
    ) {
        if (cachedPalette == palette && cachedHeight == canvasHeight && cachedSummitY == summitY) return
        cachedPalette = palette
        cachedHeight = canvasHeight
        cachedSummitY = summitY
        skyBrush = Brush.verticalGradient(
            colors = listOf(palette.circadianAccent.copy(alpha = ELEV_SKY_TINT_ALPHA), Color.Transparent),
            startY = 0f,
            endY = canvasHeight
        )
        backBrush = Brush.verticalGradient(
            colors = listOf(
                palette.progressTrack.copy(alpha = ELEV_BACK_RIDGE_ALPHA),
                palette.progressTrack.copy(alpha = ELEV_BACK_BOTTOM_ALPHA)
            ),
            startY = topPad,
            endY = baseY
        )
        midBrush = Brush.verticalGradient(
            colors = listOf(palette.explorerAccent.copy(alpha = ELEV_MID_RIDGE_ALPHA), Color.Transparent),
            startY = topPad,
            endY = baseY
        )
        frontBrush = Brush.verticalGradient(
            colors = listOf(
                palette.explorerAccent.copy(alpha = ELEV_FRONT_TOP_ALPHA),
                palette.explorerAccent.copy(alpha = ELEV_FRONT_BOTTOM_ALPHA)
            ),
            startY = summitY,
            endY = baseY
        )
    }
}

private data class ElevationCanvasSpec(
    val elevation: SportingElevationProfileData,
    val sortedLandmarks: List<ResolvedLandmarkLabel>,
    val palette: TTColor.SportingJourneyPalette,
    val unreachedLineColor: Color,
    val textMeasurer: TextMeasurer,
    val reachedLabelStyle: TextStyle,
    val aheadLabelStyle: TextStyle,
    val dashEffect: PathEffect,
    val ridgeStroke: Stroke,
    val pillBorderStroke: Stroke,
    val drawCache: ElevationDrawCache
)

private data class ElevationPlotMetrics(
    val topPad: Float,
    val baseY: Float,
    val plotH: Float,
    val sidePad: Float
)

/**
 * Layered Alpine Elevation Silhouette visualization comparing cumulative ascent against
 * auto-scaled real-world elevation landmarks (`Mont Blanc` -> `Mt. Everest` -> `Commercial Cruise`
 * -> `Stratosphere` -> `Kármán Line` / `N× Everest`) plus the highest recorded altitude badge
 * (`REQ-SPT-008.3`, `ATT-9839`).
 *
 * Omitted completely when [elevation] is `null` or `totalElevationM <= 0` (AC3).
 */
@Composable
fun AlpineElevationSilhouetteCard(
    elevation: SportingElevationProfileData?,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (elevation == null || !elevation.hasContent) return

    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val resolvedLandmarks = elevation.landmarks.map { item ->
        val name = resolveLandmarkName(item)
        val formattedAlt = formatJourneyElevation(item.altitudeMeters, isImperial = isImperial, locale = locale)
        ResolvedLandmarkLabel(landmark = item, labelText = "$name · $formattedAlt")
    }
    val benchmarkCaption = resolveElevationBenchmarkCaption(elevation, isImperial, locale)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_elevation_chart_card"),
        shape = RoundedCornerShape(ELEV_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InsightCardHeader(
                icon = Icons.Default.Terrain,
                iconTint = palette.explorerAccent,
                title = stringResource(R.string.sporting_journey_chart_elevation_title),
                pillLabel = stringResource(R.string.sporting_journey_hero_everest_sub, elevation.everestMultiplier),
                pillColor = palette.explorerAccent
            )
            ElevationHeadlineBlock(
                totalElevationM = elevation.totalElevationM,
                benchmarkCaption = benchmarkCaption,
                isImperial = isImperial,
                locale = locale
            )
            AlpineElevationCanvas(
                elevation = elevation,
                resolvedLandmarks = resolvedLandmarks,
                palette = palette
            )
            elevation.highestAltitudePoint?.let { summit ->
                HighestSummitBadgeRow(
                    summit = summit,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick
                )
            }
        }
    }
}

@Composable
private fun ElevationHeadlineBlock(
    totalElevationM: Int,
    benchmarkCaption: String?,
    isImperial: Boolean,
    locale: Locale
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = formatJourneyElevation(totalElevationM, isImperial = isImperial, locale = locale),
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!benchmarkCaption.isNullOrBlank()) {
            Text(
                text = benchmarkCaption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlpineElevationCanvas(
    elevation: SportingElevationProfileData,
    resolvedLandmarks: List<ResolvedLandmarkLabel>,
    palette: TTColor.SportingJourneyPalette
) {
    val density = LocalDensity.current
    val sortedLandmarks = remember(resolvedLandmarks) {
        resolvedLandmarks.sortedBy { it.landmark.altitudeMeters }
    }
    val dashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(ELEV_DASH_ON_PX, ELEV_DASH_OFF_PX), 0f)
    }
    val ridgeStroke = remember(density) {
        Stroke(
            width = with(density) { ELEV_RIDGE_STROKE_DP.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    }
    val pillBorderStroke = remember(density) {
        Stroke(width = with(density) { 1.dp.toPx() })
    }
    val drawCache = remember { ElevationDrawCache() }
    val spec = ElevationCanvasSpec(
        elevation = elevation,
        sortedLandmarks = sortedLandmarks,
        palette = palette,
        unreachedLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ELEV_UNREACHED_LINE_ALPHA),
        textMeasurer = rememberTextMeasurer(),
        reachedLabelStyle = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
            color = palette.accent
        ),
        aheadLabelStyle = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        dashEffect = dashEffect,
        ridgeStroke = ridgeStroke,
        pillBorderStroke = pillBorderStroke,
        drawCache = drawCache
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_elevation_canvas"),
        shape = RoundedCornerShape(ELEV_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(ELEV_CANVAS_HEIGHT_DP.dp)
        ) {
            drawAlpineElevationSilhouette(spec)
        }
    }
}

@Composable
private fun HighestSummitBadgeRow(
    summit: SportingHighestAltitudePoint,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    val altFormatted = formatJourneyElevation(summit.altitudeMeters, isImperial = isImperial, locale = locale)
    val subtitleText = listOf(summit.workoutName, summit.dateFormatted)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ELEV_TILE_RADIUS_DP.dp))
            .clickable { onWorkoutClick(summit.workoutId) }
            .testTag("sporting_journey_highest_altitude_badge"),
        shape = RoundedCornerShape(ELEV_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        HighestSummitBadgeContent(
            subtitleText = subtitleText,
            altFormatted = altFormatted,
            palette = palette
        )
    }
}

@Composable
private fun HighestSummitBadgeContent(
    subtitleText: String,
    altFormatted: String,
    palette: TTColor.SportingJourneyPalette
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HighestSummitLabelRow(accentColor = palette.accent)
            HighestSummitValueRow(
                altFormatted = altFormatted,
                subtitleText = subtitleText,
                accentColor = palette.accent
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun HighestSummitLabelRow(accentColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Flag,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = stringResource(R.string.sporting_journey_chart_highest_summit_label),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HighestSummitValueRow(
    altFormatted: String,
    subtitleText: String,
    accentColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = altFormatted,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            softWrap = false
        )
        if (subtitleText.isNotEmpty()) {
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun DrawScope.drawAlpineElevationSilhouette(spec: ElevationCanvasSpec) {
    val topPad = ELEV_TOP_PAD_DP.dp.toPx()
    val bottomPad = ELEV_BOTTOM_PAD_DP.dp.toPx()
    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val metrics = ElevationPlotMetrics(
        topPad = topPad,
        baseY = topPad + plotH,
        plotH = plotH,
        sidePad = ELEV_SIDE_PAD_DP.dp.toPx()
    )

    val achievedFrac = computeSafeFraction(spec.elevation.totalElevationM.toDouble(), spec.elevation.scaleMaxMeters)
        .coerceIn(ELEV_MIN_SILHOUETTE_FRAC, 1f)
    val achievedHeight = plotH * achievedFrac
    val summitY = metrics.baseY - achievedHeight
    val summitX = size.width * ELEV_SUMMIT_X_FRAC

    spec.drawCache.ensureBrushes(spec.palette, topPad, metrics.baseY, summitY, size.height)
    drawBackgroundMountainRanges(metrics, spec)
    drawMountainLayer(
        profile = ATHLETE_RANGE_PROFILE,
        peakHeight = achievedHeight,
        baseY = metrics.baseY,
        fillBrush = requireNotNull(spec.drawCache.frontBrush),
        spec = spec,
        ridgeStrokeColor = spec.palette.explorerAccent
    )
    drawLandmarkReferenceLines(metrics, spec, summitCenter = Offset(summitX, summitY))
    drawCircle(
        color = spec.palette.accent.copy(alpha = ELEV_PEAK_HALO_ALPHA),
        radius = ELEV_PEAK_HALO_DP.dp.toPx(),
        center = Offset(summitX, summitY)
    )
    drawCircle(
        color = spec.palette.accent,
        radius = ELEV_PEAK_CORE_DP.dp.toPx(),
        center = Offset(summitX, summitY)
    )
}

private fun DrawScope.drawBackgroundMountainRanges(
    metrics: ElevationPlotMetrics,
    spec: ElevationCanvasSpec
) {
    drawRect(
        brush = requireNotNull(spec.drawCache.skyBrush),
        size = size
    )
    drawMountainLayer(
        profile = BACK_RANGE_PROFILE,
        peakHeight = metrics.plotH,
        baseY = metrics.baseY,
        fillBrush = requireNotNull(spec.drawCache.backBrush),
        spec = spec
    )
    drawMountainLayer(
        profile = MID_RANGE_PROFILE,
        peakHeight = metrics.plotH,
        baseY = metrics.baseY,
        fillBrush = requireNotNull(spec.drawCache.midBrush),
        spec = spec
    )
}

private fun DrawScope.drawMountainLayer(
    profile: List<Pair<Float, Float>>,
    peakHeight: Float,
    baseY: Float,
    fillBrush: Brush,
    spec: ElevationCanvasSpec,
    ridgeStrokeColor: Color? = null
) {
    if (profile.isEmpty()) return
    val fillPath = spec.drawCache.fillPath
    val ridgePath = spec.drawCache.ridgePath
    fillPath.reset()
    ridgePath.reset()
    profile.forEachIndexed { idx, (xFrac, yFrac) ->
        val px = size.width * xFrac
        val py = baseY - (peakHeight * yFrac)
        if (idx == 0) {
            fillPath.moveTo(0f, baseY)
            fillPath.lineTo(px, py)
            ridgePath.moveTo(px, py)
        } else {
            fillPath.lineTo(px, py)
            ridgePath.lineTo(px, py)
        }
    }
    fillPath.lineTo(size.width, baseY)
    fillPath.close()
    drawPath(path = fillPath, brush = fillBrush)
    if (ridgeStrokeColor != null) {
        drawPath(
            path = ridgePath,
            color = ridgeStrokeColor,
            style = spec.ridgeStroke
        )
    }
}

private fun DrawScope.drawLandmarkReferenceLines(
    metrics: ElevationPlotMetrics,
    spec: ElevationCanvasSpec,
    summitCenter: Offset
) {
    val padH = ELEV_PILL_PAD_H_DP.dp.toPx()
    val padV = ELEV_PILL_PAD_V_DP.dp.toPx()
    val pillRadius = CornerRadius(ELEV_PILL_RADIUS_DP.dp.toPx(), ELEV_PILL_RADIUS_DP.dp.toPx())
    val minGapPx = ELEV_MIN_LABEL_GAP_DP.dp.toPx()
    val summitClearPx = (ELEV_PEAK_HALO_DP + ELEV_MIN_LABEL_GAP_DP).dp.toPx()
    var lastTopEdgeY = Float.POSITIVE_INFINITY

    for (entry in spec.sortedLandmarks) {
        val frac = computeSafeFraction(entry.landmark.altitudeMeters.toDouble(), spec.elevation.scaleMaxMeters)
        val lineY = metrics.baseY - metrics.plotH * frac
        val reached = entry.landmark.reached
        val lineColor = if (reached) spec.palette.accent else spec.unreachedLineColor

        drawLine(
            color = lineColor,
            start = Offset(metrics.sidePad, lineY),
            end = Offset(size.width - metrics.sidePad, lineY),
            strokeWidth = ELEV_LINE_STROKE_DP.dp.toPx(),
            pathEffect = spec.dashEffect
        )

        val layout = spec.textMeasurer.measure(
            text = entry.labelText,
            style = if (reached) spec.reachedLabelStyle else spec.aheadLabelStyle
        )
        val pillW = layout.size.width + padH * 2f
        val pillH = layout.size.height + padV * 2f
        val pillX = (size.width - metrics.sidePad - pillW).coerceAtLeast(metrics.sidePad)
        val minY = metrics.topPad - pillH * ELEV_TOP_PILL_OVERHANG_FRAC
        val maxY = (metrics.baseY - pillH).coerceAtLeast(minY)
        val desiredY = (lineY - pillH / 2f).coerceIn(minY, maxY)
        val clampedY = minOf(desiredY, lastTopEdgeY - pillH - minGapPx).coerceAtLeast(2f)
        val pillY = resolveSummitClearedPillY(
            pillRect = Rect(pillX, clampedY, pillX + pillW, clampedY + pillH),
            summitCenter = summitCenter,
            summitClearPx = summitClearPx,
            maxBottomY = minOf(metrics.baseY, lastTopEdgeY - minGapPx)
        )
        lastTopEdgeY = pillY

        drawRoundRect(
            color = spec.palette.cardSurface.copy(alpha = ELEV_PILL_BG_ALPHA),
            topLeft = Offset(pillX, pillY),
            size = Size(pillW, pillH),
            cornerRadius = pillRadius
        )
        drawRoundRect(
            color = if (reached) spec.palette.accent else spec.palette.cardBorder,
            topLeft = Offset(pillX, pillY),
            size = Size(pillW, pillH),
            cornerRadius = pillRadius,
            style = spec.pillBorderStroke
        )
        drawText(textLayoutResult = layout, topLeft = Offset(pillX + padH, pillY + padV))
    }
}

private fun computeSafeFraction(numerator: Double, denominator: Double): Float {
    if (!numerator.isFinite() || !denominator.isFinite() || denominator <= 0.0) return 0f
    val ratio = numerator / denominator
    return if (ratio.isFinite()) ratio.toFloat().coerceIn(0f, 1f) else 0f
}

private fun resolveSummitClearedPillY(
    pillRect: Rect,
    summitCenter: Offset,
    summitClearPx: Float,
    maxBottomY: Float
): Float {
    val overlapsX = pillRect.left < summitCenter.x + summitClearPx &&
        pillRect.right > summitCenter.x - summitClearPx
    val overlapsY = pillRect.top < summitCenter.y + summitClearPx &&
        pillRect.bottom > summitCenter.y - summitClearPx
    if (!overlapsX || !overlapsY) return pillRect.top
    val belowY = summitCenter.y + summitClearPx
    val aboveY = (summitCenter.y - summitClearPx - pillRect.height).coerceAtLeast(2f)
    return if (belowY + pillRect.height <= maxBottomY) belowY else aboveY
}

@Composable
private fun resolveLandmarkName(landmark: SportingElevationLandmark): String = when (landmark.kind) {
    ElevationLandmarkKind.MONT_BLANC -> stringResource(R.string.sporting_journey_landmark_mont_blanc)
    ElevationLandmarkKind.MT_EVEREST -> stringResource(R.string.sporting_journey_landmark_mt_everest)
    ElevationLandmarkKind.COMMERCIAL_CRUISE -> stringResource(R.string.sporting_journey_landmark_cruise)
    ElevationLandmarkKind.STRATOSPHERE -> stringResource(R.string.sporting_journey_landmark_stratosphere)
    ElevationLandmarkKind.KARMAN_LINE -> stringResource(R.string.sporting_journey_landmark_karman)
    ElevationLandmarkKind.EVEREST_MULTIPLE -> stringResource(
        R.string.sporting_journey_landmark_everest_mult,
        landmark.everestMultiple
    )
}

@Composable
private fun resolveElevationBenchmarkCaption(
    elevation: SportingElevationProfileData,
    isImperial: Boolean,
    locale: Locale
): String? {
    val highestReached = elevation.landmarks.lastOrNull { it.reached }
    val nextAhead = elevation.landmarks.firstOrNull { !it.reached }
    return when {
        highestReached != null -> stringResource(
            R.string.sporting_journey_chart_elevation_surpassed,
            resolveLandmarkName(highestReached),
            formatJourneyElevation(highestReached.altitudeMeters, isImperial = isImperial, locale = locale)
        )
        nextAhead != null -> stringResource(
            R.string.sporting_journey_chart_elevation_climbing_toward,
            resolveLandmarkName(nextAhead),
            formatJourneyElevation(nextAhead.altitudeMeters, isImperial = isImperial, locale = locale)
        )
        else -> null
    }
}

internal fun previewElevationProfileData(): SportingElevationProfileData =
    SportingJourneyCalculator.buildElevationProfileData(
        totalElevationM = PREVIEW_ELEV_ULTRA_M,
        highestAltitudePoint = SportingHighestAltitudePoint(
            altitudeMeters = PREVIEW_SUMMIT_STELVIO_M,
            workoutId = PREVIEW_SUMMIT_WORKOUT_ID,
            workoutName = "Stelvio & Gavia Crossing",
            dateFormatted = "19 Jul 2025"
        )
    ) ?: SportingElevationProfileData()

@Preview(showBackground = true, name = "Alpine Elevation - Light")
@Composable
private fun AlpineElevationLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        AlpineElevationSilhouetteCard(
            elevation = previewElevationProfileData(),
            isImperial = false,
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Alpine Elevation - Dark")
@Composable
private fun AlpineElevationDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        AlpineElevationSilhouetteCard(
            elevation = SportingJourneyCalculator.buildElevationProfileData(
                totalElevationM = PREVIEW_ELEV_EVEREST_M,
                highestAltitudePoint = SportingHighestAltitudePoint(
                    altitudeMeters = PREVIEW_SUMMIT_PASS_M,
                    workoutId = PREVIEW_PASS_WORKOUT_ID,
                    workoutName = "Alpine Pass Loop",
                    dateFormatted = "4 Aug 2026"
                )
            ),
            isImperial = false,
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Alpine Elevation - AMOLED Imperial")
@Composable
private fun AlpineElevationAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        AlpineElevationSilhouetteCard(
            elevation = previewElevationProfileData(),
            isImperial = true,
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
