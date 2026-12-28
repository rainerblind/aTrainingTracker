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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val RADAR_SURFACE_RADIUS_DP = 8
private const val RADAR_CANVAS_MAX_DP = 272
private const val RADAR_LABEL_MARGIN_DP = 26
private const val RADAR_CARDINAL_OFFSET_DP = 14
private const val RADAR_RIM_INSET_DP = 12
private const val RADAR_HIT_TOLERANCE_DP = 36
private const val RADAR_SPOKE_COUNT = 8
private const val RADAR_SPOKE_STEP_DEG = 45.0
private const val RADAR_RING_LABEL_ANGLE_DEG = 38.0
private const val RADAR_RING_LABEL_MIN_RADIUS_DP = 16
private const val RADAR_RING_LABEL_PAD_H_DP = 3
private const val RADAR_RING_LABEL_PAD_V_DP = 1
private const val RADAR_RING_LABEL_GAP_DP = 2
private const val RADAR_RAD_PER_DEG = PI / 180.0
private const val RADAR_CARDINAL_SPOKE_ALPHA = 0.65f
private const val RADAR_INTERCARDINAL_SPOKE_ALPHA = 0.35f
private const val RADAR_RING_ALPHA = 0.80f
private const val RADAR_RING_ACTIVE_ALPHA = 0.55f
private const val RADAR_OUTER_RING_ALPHA = 0.45f
private const val RADAR_BAND_FILL_ALPHA = 0.12f
private const val RADAR_LABEL_BG_ALPHA = 0.88f
private const val RADAR_DIMMED_ALPHA = 0.18f
private const val RADAR_BUBBLE_ALPHA = 0.92f
private const val RADAR_UNLINKED_FILL_ALPHA = 0.20f
private const val RADAR_UNLINKED_DIMMED_FILL_ALPHA = 0.06f
private const val RADAR_UNLINKED_DIMMED_STROKE_ALPHA = 0.24f
private const val RADAR_UNLINKED_STROKE_DP = 2f
private const val RADAR_SELECTED_RING_STROKE_DP = 2f
private const val RADAR_HALO_HIGH_ALPHA = 0.22f
private const val RADAR_HALO_LOW_ALPHA = 0.14f
private const val RADAR_HIGH_FREQ_THRESHOLD = 10
private const val RADAR_HALO_HIGH_EXTRA_DP = 4.5f
private const val RADAR_HALO_LOW_EXTRA_DP = 2.5f
private const val RADAR_SELECTED_HALO_EXTRA_DP = 6f
private const val RADAR_SELECTED_RING_EXTRA_DP = 3f
private const val RADAR_SELECTED_CUTOUT_EXTRA_DP = 1.5f
private const val RADAR_TETHER_ALPHA = 0.80f
private const val RADAR_TETHER_DASH_ON = 8f
private const val RADAR_TETHER_DASH_OFF = 6f
private const val RADAR_ANCHOR_GLOW_DP = 8
private const val RADAR_ANCHOR_RING_DP = 5
private const val RADAR_ANCHOR_CORE_DP = 3.5f
private const val RADAR_ANCHOR_GLOW_ALPHA = 0.22f
private const val RADAR_ORIGIN_ICON_DP = 13
private const val RADAR_ORIGIN_MAX_WIDTH_DP = 96
private const val CARDINAL_NORTH_DEG = 0.0
private const val CARDINAL_EAST_DEG = 90.0
private const val CARDINAL_SOUTH_DEG = 180.0
private const val CARDINAL_WEST_DEG = 270.0
private const val RADAR_INTER_SPOKE_DP = 0.75f
private const val RADAR_TETHER_STROKE_DP = 1.75f

private data class RadarCardinalLabels(
    val north: String,
    val east: String,
    val south: String,
    val west: String
)

private data class RadarDrawStyle(
    val palette: TTColor.SportingJourneyPalette,
    val fallbackAnchorColor: Color,
    val cardinalStyle: TextStyle,
    val ringLabelStyle: TextStyle,
    val cardinals: RadarCardinalLabels,
    val ringStroke: Stroke,
    val unlinkedStroke: Stroke,
    val selectedRingStroke: Stroke,
    val tetherDashEffect: PathEffect
)

private data class RadarDrawState(
    val clusters: List<SportingFootprintCluster>,
    val ringDistancesKm: List<Double>,
    val maxScaleKm: Double,
    val activeZone: FootprintDistanceZone?,
    val activeSource: FootprintClusterSource?,
    val selectedCluster: SportingFootprintCluster?,
    val isHomeAnchor: Boolean,
    val isImperial: Boolean
)

/**
 * Interactive Logarithmic Home-Turf Polar Radar section combining:
 * 1. Square 1:1 Compose `Canvas` with dynamic log-spaced rings, 8 spokes, localized cardinals,
 *    solid *Lieblingsstrecken* (`RouteCluster`) bubbles vs. hollow-ring unlinked bubbles,
 *    radial tether + selection ring, and magnetic-snap tap.
 * 2. Thumb-friendly Readout Bar with `◀` / `▶` stepper buttons, source indicator, and drill-down.
 * 3. Interactive 2-column Bubble Source Legend/Filter row (`Favorite Routes` | `Unlinked`).
 * 4. Proportional *Heimrevier-Spektrum* bar + interactive 2×2 zone filter chips.
 *
 * (`REQ-SPT-007.5`, `ATT-10473`, `ATT-10558`, `ATT-10634`).
 */
@Composable
internal fun FootprintPolarRadarSection(
    footprint: SportingGeographicFootprint,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onWorkoutClick)
    }
) {
    if (!footprint.hasRadarData) return

    val clusters = footprint.clusters
    val maxDataKm = maxOf(footprint.maxRadiusKm, clusters.maxOfOrNull { it.distanceKm } ?: 0.0)
    val (ringDistancesKm, maxScaleKm) = remember(maxDataKm, isImperial) {
        SportingJourneyPolarRadarMath.computeRadarRingDistancesKm(maxDataKm, isImperial)
    }

    var filterState by remember(footprint) { mutableStateOf(RadarFilterState()) }

    val navigableClusters = remember(clusters, filterState.activeZone, filterState.activeSource) {
        sortNavigableClusters(clusters, filterState.activeZone, filterState.activeSource)
    }
    val selectedCluster = remember(clusters, filterState.selectedClusterId) {
        filterState.selectedClusterId?.let { id -> clusters.firstOrNull { it.id == id } }
    }
    val farthestCluster = remember(navigableClusters, clusters) {
        navigableClusters.firstOrNull() ?: clusters.maxByOrNull { it.distanceKm }
    }
    val drawState = RadarDrawState(
        clusters = clusters,
        ringDistancesKm = ringDistancesKm,
        maxScaleKm = maxScaleKm,
        activeZone = filterState.activeZone,
        activeSource = filterState.activeSource,
        selectedCluster = selectedCluster,
        isHomeAnchor = footprint.isHomeAnchor,
        isImperial = isImperial
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolarRadarCanvasBox(
            footprint = footprint,
            drawState = drawState,
            palette = palette,
            onSnapCluster = { snapped -> filterState = filterState.copy(selectedClusterId = snapped?.id) }
        )
        PolarRadarControlsStack(
            state = PolarRadarControlsState(
                footprint = footprint,
                filterState = filterState,
                selectedCluster = selectedCluster,
                farthestCluster = farthestCluster,
                navigableClusters = navigableClusters,
                isImperial = isImperial,
                locale = locale,
                palette = palette
            ),
            onFilterStateChange = { filterState = it },
            onWorkoutClick = onWorkoutClick,
            onFootprintWorkoutsClick = onFootprintWorkoutsClick
        )
    }
}

@Composable
private fun PolarRadarCanvasBox(
    footprint: SportingGeographicFootprint,
    drawState: RadarDrawState,
    palette: TTColor.SportingJourneyPalette,
    onSnapCluster: (SportingFootprintCluster?) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val style = rememberRadarDrawStyle(palette = palette)
    val anchorCaption = resolveOriginAnchorCaption(footprint)
    val currentDrawState by rememberUpdatedState(drawState)
    val currentOnSnap by rememberUpdatedState(onSnapCluster)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RADAR_SURFACE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp)) {
            RadarOriginBadge(
                isHome = footprint.isHomeAnchor,
                label = anchorCaption,
                palette = palette,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 2.dp)
            )
            Canvas(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = RADAR_CANVAS_MAX_DP.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .testTag("sporting_journey_footprint_canvas")
                    .pointerInput(Unit) {
                        detectTapGestures { tapOffset ->
                            val state = currentDrawState
                            val totalInsetPx = (RADAR_LABEL_MARGIN_DP + RADAR_RIM_INSET_DP).dp.toPx()
                            val geometry = PolarRadarGeometry(
                                centerX = size.width / 2f,
                                centerY = size.height / 2f,
                                outerRadiusPx = (minOf(size.width, size.height) / 2f - totalInsetPx)
                                    .coerceAtLeast(1f),
                                maxScaleKm = state.maxScaleKm
                            )
                            val candidates = state.clusters.filter {
                                matchesRadarFilters(it, state.activeZone, state.activeSource)
                            }
                            val snapped = SportingJourneyPolarRadarMath.findNearestSnappedCluster(
                                tapX = tapOffset.x,
                                tapY = tapOffset.y,
                                candidates = candidates,
                                geometry = geometry,
                                hitTolerancePx = RADAR_HIT_TOLERANCE_DP.dp.toPx()
                            )
                            currentOnSnap(snapped)
                        }
                    }
            ) {
                drawPolarRadar(state = drawState, textMeasurer = textMeasurer, style = style)
            }
        }
    }
}

@Composable
private fun rememberRadarDrawStyle(palette: TTColor.SportingJourneyPalette): RadarDrawStyle {
    val density = LocalDensity.current
    val ringStroke = remember(density) { Stroke(width = with(density) { 1.dp.toPx() }) }
    val unlinkedStroke = remember(density) { Stroke(width = with(density) { RADAR_UNLINKED_STROKE_DP.dp.toPx() }) }
    val selectedRingStroke = remember(density) {
        Stroke(width = with(density) { RADAR_SELECTED_RING_STROKE_DP.dp.toPx() })
    }
    val tetherDashEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(RADAR_TETHER_DASH_ON, RADAR_TETHER_DASH_OFF))
    }
    return RadarDrawStyle(
        palette = palette,
        fallbackAnchorColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cardinalStyle = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        ringLabelStyle = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        cardinals = RadarCardinalLabels(
            north = stringResource(R.string.sporting_journey_compass_n),
            east = stringResource(R.string.sporting_journey_compass_e),
            south = stringResource(R.string.sporting_journey_compass_s),
            west = stringResource(R.string.sporting_journey_compass_w)
        ),
        ringStroke = ringStroke,
        unlinkedStroke = unlinkedStroke,
        selectedRingStroke = selectedRingStroke,
        tetherDashEffect = tetherDashEffect
    )
}

@Composable
private fun resolveOriginAnchorCaption(footprint: SportingGeographicFootprint): String = if (footprint.isHomeAnchor) {
    footprint.anchorLabel?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.sporting_journey_hometurf_home_tag)
} else {
    stringResource(R.string.sporting_journey_radar_center_fallback)
}

@Composable
private fun RadarOriginBadge(
    isHome: Boolean,
    label: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.testTag("sporting_journey_radar_origin_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = if (isHome) Icons.Default.Home else Icons.Default.MyLocation,
            contentDescription = null,
            tint = if (isHome) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(RADAR_ORIGIN_ICON_DP.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = RADAR_ORIGIN_MAX_WIDTH_DP.dp)
        )
    }
}

private fun DrawScope.drawPolarRadar(
    state: RadarDrawState,
    textMeasurer: TextMeasurer,
    style: RadarDrawStyle
) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val rimRadius = (minOf(size.width, size.height) / 2f - RADAR_LABEL_MARGIN_DP.dp.toPx()).coerceAtLeast(1f)
    val plotRadius = (rimRadius - RADAR_RIM_INSET_DP.dp.toPx()).coerceAtLeast(1f)

    if (state.activeZone != null) {
        drawActiveZoneAnnulus(center, plotRadius, state.maxScaleKm, state.activeZone, style.palette)
    }
    drawRadialSpokes(center, rimRadius, style.palette)
    drawLogRings(center, rimRadius, plotRadius, state, style)
    drawCardinalCompassLabels(center, rimRadius, textMeasurer, style)
    drawOriginAnchorMarker(center, state.isHomeAnchor, style)
    drawClusterBubbles(
        center = center,
        outerRadius = plotRadius,
        state = state,
        style = style
    )
    drawRingScaleLabels(center, plotRadius, state, textMeasurer, style)
    if (state.selectedCluster != null) {
        drawSelectedClusterOverlay(center, plotRadius, state.selectedCluster, state.maxScaleKm, style)
    }
}

private fun DrawScope.drawActiveZoneAnnulus(
    center: Offset,
    outerRadius: Float,
    maxScaleKm: Double,
    activeZone: FootprintDistanceZone,
    palette: TTColor.SportingJourneyPalette
) {
    val (minKm, maxKm) = when (activeZone) {
        FootprintDistanceZone.HOME_TURF -> 0.0 to SportingJourneyPolarRadarMath.FOOTPRINT_HOME_TURF_MAX_KM
        FootprintDistanceZone.REGION -> SportingJourneyPolarRadarMath.FOOTPRINT_HOME_TURF_MAX_KM to
            SportingJourneyPolarRadarMath.FOOTPRINT_REGION_MAX_KM
        FootprintDistanceZone.TRAVEL -> SportingJourneyPolarRadarMath.FOOTPRINT_REGION_MAX_KM to
            SportingJourneyPolarRadarMath.FOOTPRINT_TRAVEL_MAX_KM
        FootprintDistanceZone.WORLDWIDE -> SportingJourneyPolarRadarMath.FOOTPRINT_TRAVEL_MAX_KM to maxScaleKm
    }
    val innerR = SportingJourneyPolarRadarMath.calculateLogRadarFraction(minKm, maxScaleKm) * outerRadius
    val outerR = SportingJourneyPolarRadarMath.calculateLogRadarFraction(maxKm, maxScaleKm) * outerRadius
    val bandWidth = (outerR - innerR).coerceAtLeast(1f)
    val midR = innerR + bandWidth / 2f
    drawCircle(
        color = resolveZoneColor(activeZone, palette).copy(alpha = RADAR_BAND_FILL_ALPHA),
        radius = midR,
        center = center,
        style = Stroke(width = bandWidth)
    )
}

private fun DrawScope.drawRadialSpokes(
    center: Offset,
    outerRadius: Float,
    palette: TTColor.SportingJourneyPalette
) {
    val cardinalStroke = 1.dp.toPx()
    val interStroke = RADAR_INTER_SPOKE_DP.dp.toPx()
    for (idx in 0 until RADAR_SPOKE_COUNT) {
        val isCardinal = idx % 2 == 0
        val angleRad = (idx * RADAR_SPOKE_STEP_DEG) * RADAR_RAD_PER_DEG
        val end = Offset(
            x = center.x + outerRadius * sin(angleRad).toFloat(),
            y = center.y - outerRadius * cos(angleRad).toFloat()
        )
        drawLine(
            color = palette.cardBorder.copy(
                alpha = if (isCardinal) RADAR_CARDINAL_SPOKE_ALPHA else RADAR_INTERCARDINAL_SPOKE_ALPHA
            ),
            start = center,
            end = end,
            strokeWidth = if (isCardinal) cardinalStroke else interStroke
        )
    }
}

private fun DrawScope.drawLogRings(
    center: Offset,
    rimRadius: Float,
    plotRadius: Float,
    state: RadarDrawState,
    style: RadarDrawStyle
) {
    drawCircle(
        color = style.palette.cardBorder.copy(alpha = RADAR_OUTER_RING_ALPHA),
        radius = rimRadius,
        center = center,
        style = style.ringStroke
    )
    for (ringKm in state.ringDistancesKm) {
        val r = SportingJourneyPolarRadarMath.calculateLogRadarFraction(ringKm, state.maxScaleKm) * plotRadius
        val ringColor = state.activeZone
            ?.let { resolveZoneColor(it, style.palette).copy(alpha = RADAR_RING_ACTIVE_ALPHA) }
            ?: style.palette.cardBorder.copy(alpha = RADAR_RING_ALPHA)
        drawCircle(color = ringColor, radius = r, center = center, style = style.ringStroke)
    }
}

private fun DrawScope.drawRingScaleLabels(
    center: Offset,
    outerRadius: Float,
    state: RadarDrawState,
    textMeasurer: TextMeasurer,
    style: RadarDrawStyle
) {
    val labelAngleRad = RADAR_RING_LABEL_ANGLE_DEG * RADAR_RAD_PER_DEG
    val sinA = sin(labelAngleRad).toFloat()
    val cosA = cos(labelAngleRad).toFloat()
    val minRadiusPx = RADAR_RING_LABEL_MIN_RADIUS_DP.dp.toPx()
    val padH = RADAR_RING_LABEL_PAD_H_DP.dp.toPx()
    val padV = RADAR_RING_LABEL_PAD_V_DP.dp.toPx()
    val gapPx = RADAR_RING_LABEL_GAP_DP.dp.toPx()
    var prevTopY = Float.NEGATIVE_INFINITY

    for (idx in state.ringDistancesKm.lastIndex downTo 0) {
        val ringKm = state.ringDistancesKm[idx]
        val r = SportingJourneyPolarRadarMath.calculateLogRadarFraction(ringKm, state.maxScaleKm) * outerRadius
        if (r >= minRadiusPx) {
            val labelText = formatRingScaleLabel(
                ringKm = ringKm,
                isImperial = state.isImperial,
                includeUnit = idx == state.ringDistancesKm.lastIndex
            )
            val layout = textMeasurer.measure(text = labelText, style = style.ringLabelStyle)
            val lx = center.x + r * sinA - layout.size.width / 2f
            val ly = center.y - r * cosA - layout.size.height / 2f
            val collides = prevTopY != Float.NEGATIVE_INFINITY && abs(ly - prevTopY) < layout.size.height + gapPx
            if (!collides) {
                drawRoundRect(
                    color = style.palette.statSurface.copy(alpha = RADAR_LABEL_BG_ALPHA),
                    topLeft = Offset(lx - padH, ly - padV),
                    size = Size(layout.size.width + padH * 2f, layout.size.height + padV * 2f),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawText(textLayoutResult = layout, topLeft = Offset(lx, ly))
                prevTopY = ly
            }
        }
    }
}

private fun DrawScope.drawCardinalCompassLabels(
    center: Offset,
    outerRadius: Float,
    textMeasurer: TextMeasurer,
    style: RadarDrawStyle
) {
    val labelRadius = outerRadius + RADAR_CARDINAL_OFFSET_DP.dp.toPx()
    val entries = listOf(
        CARDINAL_NORTH_DEG to style.cardinals.north,
        CARDINAL_EAST_DEG to style.cardinals.east,
        CARDINAL_SOUTH_DEG to style.cardinals.south,
        CARDINAL_WEST_DEG to style.cardinals.west
    )
    for ((deg, label) in entries) {
        val rad = deg * RADAR_RAD_PER_DEG
        val layout = textMeasurer.measure(text = label, style = style.cardinalStyle)
        val cx = center.x + labelRadius * sin(rad).toFloat()
        val cy = center.y - labelRadius * cos(rad).toFloat()
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(cx - layout.size.width / 2f, cy - layout.size.height / 2f)
        )
    }
}

private fun DrawScope.drawOriginAnchorMarker(
    center: Offset,
    isHomeAnchor: Boolean,
    style: RadarDrawStyle
) {
    val coreColor = if (isHomeAnchor) style.palette.accent else style.fallbackAnchorColor
    drawCircle(
        color = coreColor.copy(alpha = RADAR_ANCHOR_GLOW_ALPHA),
        radius = RADAR_ANCHOR_GLOW_DP.dp.toPx(),
        center = center
    )
    drawCircle(
        color = style.palette.statSurface,
        radius = RADAR_ANCHOR_RING_DP.dp.toPx(),
        center = center
    )
    drawCircle(
        color = coreColor,
        radius = RADAR_ANCHOR_CORE_DP.dp.toPx(),
        center = center
    )
}

private fun DrawScope.drawClusterBubbles(
    center: Offset,
    outerRadius: Float,
    state: RadarDrawState,
    style: RadarDrawStyle
) {
    val sortedBackToFront = sortRadarBubblesBackToFront(state.clusters, state.activeZone, state.activeSource)
    for (cluster in sortedBackToFront) {
        if (cluster.id == state.selectedCluster?.id) continue
        val (x, y) = SportingJourneyPolarRadarMath.polarToCanvasPosition(
            distanceKm = cluster.distanceKm,
            bearingDeg = cluster.bearingDeg,
            maxScaleKm = state.maxScaleKm,
            centerX = center.x,
            centerY = center.y,
            outerRadiusPx = outerRadius
        )
        val pos = Offset(x, y)
        val baseColor = resolveZoneColor(cluster.zone, style.palette)
        val isDimmed = !matchesRadarFilters(cluster, state.activeZone, state.activeSource)
        val radiusPx = SportingJourneyPolarRadarMath.computeBubbleRadiusDp(cluster.workoutCount).dp.toPx()
        if (cluster.isRouteCluster) {
            drawSolidRouteBubble(
                pos = pos,
                radiusPx = radiusPx,
                workoutCount = cluster.workoutCount,
                baseColor = baseColor,
                cutoutColor = style.palette.statSurface,
                cutoutStroke = style.ringStroke,
                isDimmed = isDimmed
            )
        } else {
            drawHollowUnlinkedBubble(
                pos = pos,
                radiusPx = radiusPx,
                baseColor = baseColor,
                ringStroke = style.unlinkedStroke,
                isDimmed = isDimmed
            )
        }
    }
}

private fun DrawScope.drawSolidRouteBubble(
    pos: Offset,
    radiusPx: Float,
    workoutCount: Int,
    baseColor: Color,
    cutoutColor: Color,
    cutoutStroke: Stroke,
    isDimmed: Boolean
) {
    if (!isDimmed) {
        val isHighFreq = workoutCount >= RADAR_HIGH_FREQ_THRESHOLD
        val haloAlpha = if (isHighFreq) RADAR_HALO_HIGH_ALPHA else RADAR_HALO_LOW_ALPHA
        val haloExtra = if (isHighFreq) RADAR_HALO_HIGH_EXTRA_DP else RADAR_HALO_LOW_EXTRA_DP
        drawCircle(color = baseColor.copy(alpha = haloAlpha), radius = radiusPx + haloExtra.dp.toPx(), center = pos)
    }
    drawCircle(
        color = baseColor.copy(alpha = if (isDimmed) RADAR_DIMMED_ALPHA else RADAR_BUBBLE_ALPHA),
        radius = radiusPx,
        center = pos
    )
    if (!isDimmed) {
        drawCircle(
            color = cutoutColor,
            radius = radiusPx,
            center = pos,
            style = cutoutStroke
        )
    }
}

private fun DrawScope.drawHollowUnlinkedBubble(
    pos: Offset,
    radiusPx: Float,
    baseColor: Color,
    ringStroke: Stroke,
    isDimmed: Boolean
) {
    val fillAlpha = if (isDimmed) RADAR_UNLINKED_DIMMED_FILL_ALPHA else RADAR_UNLINKED_FILL_ALPHA
    val strokeAlpha = if (isDimmed) RADAR_UNLINKED_DIMMED_STROKE_ALPHA else RADAR_BUBBLE_ALPHA
    if (!isDimmed) {
        drawCircle(
            color = baseColor.copy(alpha = RADAR_HALO_LOW_ALPHA),
            radius = radiusPx + RADAR_HALO_LOW_EXTRA_DP.dp.toPx(),
            center = pos
        )
    }
    drawCircle(color = baseColor.copy(alpha = fillAlpha), radius = radiusPx, center = pos)
    drawCircle(
        color = baseColor.copy(alpha = strokeAlpha),
        radius = (radiusPx - ringStroke.width / 2f).coerceAtLeast(1f),
        center = pos,
        style = ringStroke
    )
}

private fun DrawScope.drawSelectedClusterOverlay(
    center: Offset,
    outerRadius: Float,
    selected: SportingFootprintCluster,
    maxScaleKm: Double,
    style: RadarDrawStyle
) {
    val (x, y) = SportingJourneyPolarRadarMath.polarToCanvasPosition(
        distanceKm = selected.distanceKm,
        bearingDeg = selected.bearingDeg,
        maxScaleKm = maxScaleKm,
        centerX = center.x,
        centerY = center.y,
        outerRadiusPx = outerRadius
    )
    val pos = Offset(x, y)
    val zoneColor = resolveZoneColor(selected.zone, style.palette)
    val radiusPx = SportingJourneyPolarRadarMath.computeBubbleRadiusDp(selected.workoutCount).dp.toPx()

    drawLine(
        color = zoneColor.copy(alpha = RADAR_TETHER_ALPHA),
        start = center,
        end = pos,
        strokeWidth = RADAR_TETHER_STROKE_DP.dp.toPx(),
        pathEffect = style.tetherDashEffect
    )
    drawCircle(
        color = zoneColor.copy(alpha = RADAR_HALO_HIGH_ALPHA),
        radius = radiusPx + RADAR_SELECTED_HALO_EXTRA_DP.dp.toPx(),
        center = pos
    )
    drawCircle(
        color = style.palette.statSurface,
        radius = radiusPx + RADAR_SELECTED_CUTOUT_EXTRA_DP.dp.toPx(),
        center = pos
    )
    if (selected.isRouteCluster) {
        drawCircle(color = zoneColor, radius = radiusPx, center = pos)
    } else {
        drawCircle(color = zoneColor.copy(alpha = RADAR_UNLINKED_FILL_ALPHA), radius = radiusPx, center = pos)
        drawCircle(
            color = zoneColor,
            radius = (radiusPx - style.unlinkedStroke.width / 2f).coerceAtLeast(1f),
            center = pos,
            style = style.unlinkedStroke
        )
    }
    drawCircle(
        color = zoneColor,
        radius = radiusPx + RADAR_SELECTED_RING_EXTRA_DP.dp.toPx(),
        center = pos,
        style = style.selectedRingStroke
    )
}
