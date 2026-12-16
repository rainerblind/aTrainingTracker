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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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
private const val SPECTRUM_BAR_HEIGHT_DP = 8
private const val SPECTRUM_BAR_RADIUS_DP = 4
private const val SPECTRUM_MIN_VISUAL_SHARE = 0.03f
private const val SPECTRUM_DIMMED_ALPHA = 0.25f
private const val CHIP_SELECTED_BG_ALPHA = 0.14f
private const val CHIP_DISABLED_ALPHA = 0.45f
private const val CHIP_COLUMNS = 2
private const val RING_KILO_THRESHOLD = 1_000.0
private const val STEPPER_BUTTON_SIZE_DP = 44
private const val PREVIEW_WORKOUT_LOCAL = 2_480
private const val PREVIEW_WORKOUT_REGION = 148
private const val PREVIEW_WORKOUT_TRAVEL = 24
private const val PREVIEW_WORKOUT_WORLD = 3
private const val PREVIEW_MAX_RADIUS_KM = 9_420.0
private const val CARDINAL_NORTH_DEG = 0.0
private const val CARDINAL_EAST_DEG = 90.0
private const val CARDINAL_SOUTH_DEG = 180.0
private const val CARDINAL_WEST_DEG = 270.0
private const val RADAR_INTER_SPOKE_DP = 0.75f
private const val RADAR_TETHER_STROKE_DP = 1.75f
private const val CHIP_SELECTED_BORDER_DP = 1.5f
private const val PREVIEW_CLUSTER_ID = 9L
private const val PREVIEW_ROUTE_VISITS = 46
private const val PREVIEW_ROUTE_DIST_KM = 54.2
private const val PREVIEW_ROUTE_LATEST_ID = 401L
private const val PREVIEW_WORLD_BEARING = 264.0
private const val PREVIEW_TRAVEL_DIST_KM = 285.0
private const val PREVIEW_TRAVEL_BEARING = 195.0
private const val PREVIEW_REGION_DIST_KM = 48.0
private const val PREVIEW_REGION_BEARING = 165.0
private const val PREVIEW_LOCAL_DIST_KM = 2.4
private const val PREVIEW_LOCAL_BEARING = 42.0
private const val PREVIEW_CLUSTER_ID_1 = 1
private const val PREVIEW_CLUSTER_ID_2 = 2
private const val PREVIEW_CLUSTER_ID_3 = 3
private const val PREVIEW_CLUSTER_ID_4 = 4
private const val PREVIEW_WID_1 = 901L
private const val PREVIEW_WID_2 = 902L
private const val PREVIEW_WID_3 = 903L
private const val PREVIEW_WID_4 = 904L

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
    val cardinals: RadarCardinalLabels
)

private data class RadarDrawState(
    val clusters: List<SportingFootprintCluster>,
    val ringDistancesKm: List<Double>,
    val maxScaleKm: Double,
    val activeZone: FootprintDistanceZone?,
    val selectedCluster: SportingFootprintCluster?,
    val isHomeAnchor: Boolean,
    val isImperial: Boolean
)

/**
 * Interactive Logarithmic Home-Turf Polar Radar section combining:
 * 1. Square 1:1 Compose `Canvas` with dynamic log-spaced rings, 8 spokes, localized cardinals,
 *    density-weighted zone bubbles, radial tether + selection ring, and magnetic-snap tap.
 * 2. Thumb-friendly Readout Bar with `◀` / `▶` stepper buttons and workout click-through.
 * 3. Proportional *Heimrevier-Spektrum* bar + interactive 2×2 zone filter chips.
 *
 * (`REQ-SPT-007.5`, `ATT-10473`).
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

    var activeZone by remember(footprint) { mutableStateOf<FootprintDistanceZone?>(null) }
    var selectedClusterId by remember(footprint) { mutableStateOf<Int?>(null) }

    val navigableClusters = remember(clusters, activeZone) {
        sortNavigableClusters(clusters, activeZone)
    }
    val selectedCluster = remember(clusters, selectedClusterId) {
        selectedClusterId?.let { id -> clusters.firstOrNull { it.id == id } }
    }
    val farthestCluster = remember(clusters) { clusters.maxByOrNull { it.distanceKm } }
    val drawState = RadarDrawState(
        clusters = clusters,
        ringDistancesKm = ringDistancesKm,
        maxScaleKm = maxScaleKm,
        activeZone = activeZone,
        selectedCluster = selectedCluster,
        isHomeAnchor = footprint.isHomeAnchor,
        isImperial = isImperial
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolarRadarCanvasBox(
            footprint = footprint,
            drawState = drawState,
            palette = palette,
            onSnapCluster = { snapped -> selectedClusterId = snapped?.id }
        )
        PolarRadarReadoutBar(
            selectedCluster = selectedCluster,
            farthestCluster = farthestCluster,
            navigableClusters = navigableClusters,
            isImperial = isImperial,
            locale = locale,
            palette = palette,
            onStep = { delta ->
                selectedClusterId = computeSteppedClusterId(navigableClusters, selectedClusterId, delta)
            },
            onWorkoutClick = onWorkoutClick,
            onFootprintWorkoutsClick = onFootprintWorkoutsClick
        )
        HeimrevierSpectrumSection(
            clusters = clusters,
            activeZone = activeZone,
            isImperial = isImperial,
            palette = palette,
            onToggleZone = { zone ->
                val toggled = toggleRadarZoneFilter(clusters, activeZone, zone)
                activeZone = toggled.first
                selectedClusterId = toggled.second
            }
        )
    }
}

private fun sortNavigableClusters(
    clusters: List<SportingFootprintCluster>,
    activeZone: FootprintDistanceZone?
): List<SportingFootprintCluster> {
    val filtered = if (activeZone != null) clusters.filter { it.zone == activeZone } else clusters
    return filtered.sortedWith(
        compareByDescending<SportingFootprintCluster> { it.distanceKm }
            .thenByDescending { it.workoutCount }
    )
}

private fun toggleRadarZoneFilter(
    clusters: List<SportingFootprintCluster>,
    currentZone: FootprintDistanceZone?,
    tappedZone: FootprintDistanceZone
): Pair<FootprintDistanceZone?, Int?> = if (currentZone == tappedZone) {
    null to null
} else {
    tappedZone to clusters.filter { it.zone == tappedZone }.maxByOrNull { it.distanceKm }?.id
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
                            val candidates = state.activeZone?.let { z -> state.clusters.filter { it.zone == z } }
                                ?: state.clusters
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
private fun rememberRadarDrawStyle(palette: TTColor.SportingJourneyPalette): RadarDrawStyle = RadarDrawStyle(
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
    )
)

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
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 96.dp)
        )
    }
}

@Composable
private fun PolarRadarReadoutBar(
    selectedCluster: SportingFootprintCluster?,
    farthestCluster: SportingFootprintCluster?,
    navigableClusters: List<SportingFootprintCluster>,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onStep: (Int) -> Unit,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit
) {
    val canStep = navigableClusters.isNotEmpty()
    val borderColor = selectedCluster?.let { resolveZoneColor(it.zone, palette) } ?: palette.cardBorder

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RADAR_SURFACE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { onStep(-1) },
                enabled = canStep,
                modifier = Modifier
                    .size(STEPPER_BUTTON_SIZE_DP.dp)
                    .testTag("sporting_journey_radar_prev")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.sporting_journey_radar_prev_cd),
                    tint = if (canStep) MaterialTheme.colorScheme.onSurface else palette.cardBorder
                )
            }
            RadarReadoutContent(
                selectedCluster = selectedCluster,
                farthestCluster = farthestCluster,
                isImperial = isImperial,
                locale = locale,
                palette = palette,
                onWorkoutClick = onWorkoutClick,
                onFootprintWorkoutsClick = onFootprintWorkoutsClick,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { onStep(1) },
                enabled = canStep,
                modifier = Modifier
                    .size(STEPPER_BUTTON_SIZE_DP.dp)
                    .testTag("sporting_journey_radar_next")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.sporting_journey_radar_next_cd),
                    tint = if (canStep) MaterialTheme.colorScheme.onSurface else palette.cardBorder
                )
            }
        }
    }
}

@Composable
private fun RadarReadoutContent(
    selectedCluster: SportingFootprintCluster?,
    farthestCluster: SportingFootprintCluster?,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val unnamedLabel = stringResource(R.string.sporting_journey_radar_unnamed_destination)
    if (selectedCluster != null) {
        SelectedClusterReadout(
            cluster = selectedCluster,
            unnamedLabel = unnamedLabel,
            isImperial = isImperial,
            locale = locale,
            palette = palette,
            onWorkoutClick = onWorkoutClick,
            onFootprintWorkoutsClick = onFootprintWorkoutsClick,
            modifier = modifier
        )
    } else {
        DefaultRadarReadout(
            farthestCluster = farthestCluster,
            unnamedLabel = unnamedLabel,
            isImperial = isImperial,
            locale = locale,
            modifier = modifier
        )
    }
}

@Composable
private fun SelectedClusterReadout(
    cluster: SportingFootprintCluster,
    unnamedLabel: String,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val isMulti = cluster.isMultiWorkout
    val actionIcon = if (isMulti) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.AutoMirrored.Filled.OpenInNew
    val actionCd = if (isMulti) {
        stringResource(R.string.sporting_journey_radar_open_workouts_cd, cluster.workoutCount)
    } else {
        stringResource(R.string.sporting_journey_radar_open_workout_cd)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(RADAR_SURFACE_RADIUS_DP.dp))
            .clickable {
                if (isMulti) {
                    onFootprintWorkoutsClick(cluster.effectiveWorkoutIds, cluster.label.ifBlank { null })
                } else {
                    onWorkoutClick(cluster.latestWorkoutId)
                }
            }
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag("sporting_journey_radar_readout"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(SPECTRUM_BAR_HEIGHT_DP.dp)
                .clip(CircleShape)
                .background(resolveZoneColor(cluster.zone, palette))
        )
        SelectedClusterReadoutLabels(
            cluster = cluster,
            unnamedLabel = unnamedLabel,
            isImperial = isImperial,
            locale = locale,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = actionIcon,
            contentDescription = actionCd,
            tint = palette.accent,
            modifier = Modifier.size(RADAR_RING_LABEL_MIN_RADIUS_DP.dp)
        )
    }
}

@Composable
private fun SelectedClusterReadoutLabels(
    cluster: SportingFootprintCluster,
    unnamedLabel: String,
    isImperial: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val displayLabel = cluster.label.ifBlank { unnamedLabel }
    val distText = formatRadarDistance(cluster.distanceKm, isImperial, locale)
    val compassText = localizedCompassSector(
        SportingJourneyPolarRadarMath.bearingToCompassSector(cluster.bearingDeg)
    )
    Column(modifier = modifier) {
        Text(
            text = displayLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(
                R.string.sporting_journey_radar_cluster_meta,
                cluster.workoutCount,
                distText,
                compassText
            ),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DefaultRadarReadout(
    farthestCluster: SportingFootprintCluster?,
    unnamedLabel: String,
    isImperial: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("sporting_journey_radar_readout"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (farthestCluster != null) {
            val farLabel = farthestCluster.label.ifBlank { unnamedLabel }
            val farDist = formatRadarDistance(farthestCluster.distanceKm, isImperial, locale)
            val farCompass = localizedCompassSector(
                SportingJourneyPolarRadarMath.bearingToCompassSector(farthestCluster.bearingDeg)
            )
            val prefixStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.sporting_journey_radar_farthest_prefix, farLabel),
                    style = prefixStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = " · $farDist $farCompass",
                    style = prefixStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Text(
            text = stringResource(R.string.sporting_journey_radar_explore_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HeimrevierSpectrumSection(
    clusters: List<SportingFootprintCluster>,
    activeZone: FootprintDistanceZone?,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onToggleZone: (FootprintDistanceZone) -> Unit
) {
    val zoneCounts = remember(clusters) {
        FootprintDistanceZone.entries.associateWith { zone ->
            clusters.filter { it.zone == zone }.sumOf { it.workoutCount }
        }
    }
    val totalWorkouts = remember(zoneCounts) { zoneCounts.values.sum() }
    val visibleZones = remember(zoneCounts) {
        SportingJourneyPolarRadarMath.resolveVisibleZones(zoneCounts)
    }
    if (totalWorkouts <= 0 || visibleZones.isEmpty()) return

    val percentages = remember(zoneCounts) {
        SportingJourneyPolarRadarMath.computeZonePercentages(zoneCounts)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.sporting_journey_radar_spectrum_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SpectrumProportionalBar(
            visibleZones = visibleZones,
            zoneCounts = zoneCounts,
            totalWorkouts = totalWorkouts,
            activeZone = activeZone,
            palette = palette
        )
        ZoneChipGrid(
            visibleZones = visibleZones,
            zoneCounts = zoneCounts,
            percentages = percentages,
            activeZone = activeZone,
            isImperial = isImperial,
            palette = palette,
            onToggleZone = onToggleZone
        )
    }
}

@Composable
private fun SpectrumProportionalBar(
    visibleZones: List<FootprintDistanceZone>,
    zoneCounts: Map<FootprintDistanceZone, Int>,
    totalWorkouts: Int,
    activeZone: FootprintDistanceZone?,
    palette: TTColor.SportingJourneyPalette
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(SPECTRUM_BAR_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(SPECTRUM_BAR_RADIUS_DP.dp))
            .background(palette.progressTrack)
            .testTag("sporting_journey_radar_spectrum_bar")
    ) {
        for (zone in visibleZones) {
            val count = zoneCounts[zone] ?: 0
            if (count > 0) {
                val weight = maxOf(count.toFloat(), totalWorkouts * SPECTRUM_MIN_VISUAL_SHARE)
                val baseColor = resolveZoneColor(zone, palette)
                val color = if (activeZone != null && activeZone != zone) {
                    baseColor.copy(alpha = SPECTRUM_DIMMED_ALPHA)
                } else {
                    baseColor
                }
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .height(SPECTRUM_BAR_HEIGHT_DP.dp)
                        .background(color)
                )
            }
        }
    }
}

@Composable
private fun ZoneChipGrid(
    visibleZones: List<FootprintDistanceZone>,
    zoneCounts: Map<FootprintDistanceZone, Int>,
    percentages: Map<FootprintDistanceZone, Int>,
    activeZone: FootprintDistanceZone?,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onToggleZone: (FootprintDistanceZone) -> Unit
) {
    val rows = visibleZones.chunked(CHIP_COLUMNS)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (rowZones in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (zone in rowZones) {
                    ZoneFilterChip(
                        zone = zone,
                        count = zoneCounts[zone] ?: 0,
                        percent = percentages[zone] ?: 0,
                        isSelected = activeZone == zone,
                        isImperial = isImperial,
                        palette = palette,
                        onClick = { onToggleZone(zone) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowZones.size < CHIP_COLUMNS) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ZoneFilterChip(
    zone: FootprintDistanceZone,
    count: Int,
    percent: Int,
    isSelected: Boolean,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = count > 0
    val zoneColor = resolveZoneColor(zone, palette)
    val pctLabel = resolveZonePercentLabel(count, percent)

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(RADAR_SURFACE_RADIUS_DP.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("sporting_journey_zone_chip_${zone.name.lowercase(Locale.ROOT)}"),
        shape = RoundedCornerShape(RADAR_SURFACE_RADIUS_DP.dp),
        color = if (isSelected) zoneColor.copy(alpha = CHIP_SELECTED_BG_ALPHA) else palette.statSurface,
        border = BorderStroke(
            width = if (isSelected) CHIP_SELECTED_BORDER_DP.dp else 1.dp,
            color = if (isSelected) zoneColor else palette.cardBorder
        )
    ) {
        ZoneFilterChipBody(
            zone = zone,
            pctLabel = pctLabel,
            zoneColor = zoneColor,
            enabled = enabled,
            isSelected = isSelected,
            isImperial = isImperial
        )
    }
}

@Composable
private fun resolveZonePercentLabel(count: Int, percent: Int): String = when {
    count <= 0 -> stringResource(R.string.sporting_journey_zone_pct, 0)
    percent <= 0 -> stringResource(R.string.sporting_journey_zone_sub_one_pct)
    else -> stringResource(R.string.sporting_journey_zone_pct, percent)
}

@Composable
private fun ZoneFilterChipBody(
    zone: FootprintDistanceZone,
    pctLabel: String,
    zoneColor: Color,
    enabled: Boolean,
    isSelected: Boolean,
    isImperial: Boolean
) {
    val titleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = CHIP_DISABLED_ALPHA)
    }
    Column(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(SPECTRUM_BAR_HEIGHT_DP.dp)
                    .clip(CircleShape)
                    .background(if (enabled) zoneColor else zoneColor.copy(alpha = CHIP_DISABLED_ALPHA))
            )
            Text(
                text = localizedZoneTitle(zone),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = localizedZoneRange(zone, isImperial),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pctLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (enabled) zoneColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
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
        clusters = state.clusters,
        maxScaleKm = state.maxScaleKm,
        activeZone = state.activeZone,
        selectedCluster = state.selectedCluster,
        palette = style.palette
    )
    drawRingScaleLabels(center, plotRadius, state, textMeasurer, style)
    if (state.selectedCluster != null) {
        drawSelectedClusterOverlay(center, plotRadius, state.selectedCluster, state.maxScaleKm, style.palette)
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
    val strokePx = 1.dp.toPx()
    drawCircle(
        color = style.palette.cardBorder.copy(alpha = RADAR_OUTER_RING_ALPHA),
        radius = rimRadius,
        center = center,
        style = Stroke(width = strokePx)
    )
    for (ringKm in state.ringDistancesKm) {
        val r = SportingJourneyPolarRadarMath.calculateLogRadarFraction(ringKm, state.maxScaleKm) * plotRadius
        val ringColor = state.activeZone
            ?.let { resolveZoneColor(it, style.palette).copy(alpha = RADAR_RING_ACTIVE_ALPHA) }
            ?: style.palette.cardBorder.copy(alpha = RADAR_RING_ALPHA)
        drawCircle(color = ringColor, radius = r, center = center, style = Stroke(width = strokePx))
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
    clusters: List<SportingFootprintCluster>,
    maxScaleKm: Double,
    activeZone: FootprintDistanceZone?,
    selectedCluster: SportingFootprintCluster?,
    palette: TTColor.SportingJourneyPalette
) {
    val sortedBackToFront = clusters.sortedByDescending { it.workoutCount }
    val cutoutStroke = 1.dp.toPx()
    for (cluster in sortedBackToFront) {
        if (cluster.id == selectedCluster?.id) continue
        val (x, y) = SportingJourneyPolarRadarMath.polarToCanvasPosition(
            distanceKm = cluster.distanceKm,
            bearingDeg = cluster.bearingDeg,
            maxScaleKm = maxScaleKm,
            centerX = center.x,
            centerY = center.y,
            outerRadiusPx = outerRadius
        )
        val pos = Offset(x, y)
        val baseColor = resolveZoneColor(cluster.zone, palette)
        val isDimmed = activeZone != null && cluster.zone != activeZone
        val radiusPx = SportingJourneyPolarRadarMath.computeBubbleRadiusDp(cluster.workoutCount).dp.toPx()
        if (!isDimmed) {
            val isHighFreq = cluster.workoutCount >= RADAR_HIGH_FREQ_THRESHOLD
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
                color = palette.statSurface,
                radius = radiusPx,
                center = pos,
                style = Stroke(width = cutoutStroke)
            )
        }
    }
}

private fun DrawScope.drawSelectedClusterOverlay(
    center: Offset,
    outerRadius: Float,
    selected: SportingFootprintCluster,
    maxScaleKm: Double,
    palette: TTColor.SportingJourneyPalette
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
    val zoneColor = resolveZoneColor(selected.zone, palette)
    val radiusPx = SportingJourneyPolarRadarMath.computeBubbleRadiusDp(selected.workoutCount).dp.toPx()

    drawLine(
        color = zoneColor.copy(alpha = RADAR_TETHER_ALPHA),
        start = center,
        end = pos,
        strokeWidth = RADAR_TETHER_STROKE_DP.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(RADAR_TETHER_DASH_ON, RADAR_TETHER_DASH_OFF))
    )
    drawCircle(
        color = zoneColor.copy(alpha = RADAR_HALO_HIGH_ALPHA),
        radius = radiusPx + RADAR_SELECTED_HALO_EXTRA_DP.dp.toPx(),
        center = pos
    )
    drawCircle(
        color = palette.statSurface,
        radius = radiusPx + RADAR_SELECTED_CUTOUT_EXTRA_DP.dp.toPx(),
        center = pos
    )
    drawCircle(color = zoneColor, radius = radiusPx, center = pos)
    drawCircle(
        color = zoneColor,
        radius = radiusPx + RADAR_SELECTED_RING_EXTRA_DP.dp.toPx(),
        center = pos,
        style = Stroke(width = 2.dp.toPx())
    )
}

internal fun computeSteppedClusterId(
    navigableClusters: List<SportingFootprintCluster>,
    currentSelectedId: Int?,
    delta: Int
): Int? {
    if (navigableClusters.isEmpty()) return null
    val currentIdx = currentSelectedId?.let { id -> navigableClusters.indexOfFirst { it.id == id } } ?: -1
    val nextIdx = if (currentIdx < 0) {
        if (delta >= 0) 0 else navigableClusters.lastIndex
    } else {
        (currentIdx + delta + navigableClusters.size) % navigableClusters.size
    }
    return navigableClusters[nextIdx].id
}

internal fun formatRingScaleLabel(ringKm: Double, isImperial: Boolean, includeUnit: Boolean): String {
    val userVal = if (isImperial) ringKm / SportingJourneyPolarRadarMath.KM_PER_MILE else ringKm
    val rounded = userVal.roundToInt()
    val kilo = RING_KILO_THRESHOLD.toInt()
    val numeric = if (rounded >= kilo) "${rounded / kilo}k" else "$rounded"
    return if (includeUnit) "$numeric ${if (isImperial) "mi" else "km"}" else numeric
}

private fun formatRadarDistance(distanceKm: Double, isImperial: Boolean, locale: Locale): String {
    val decimals = if (distanceKm < SportingJourneyPolarRadarMath.FOOTPRINT_HOME_TURF_MAX_KM) 1 else 0
    return formatJourneyDistance(distanceKm = distanceKm, decimals = decimals, isImperial = isImperial, locale = locale)
}

private fun resolveZoneColor(
    zone: FootprintDistanceZone,
    palette: TTColor.SportingJourneyPalette
): Color = when (zone) {
    FootprintDistanceZone.HOME_TURF -> palette.accent
    FootprintDistanceZone.REGION -> palette.explorerAccent
    FootprintDistanceZone.TRAVEL -> palette.powerAccent
    FootprintDistanceZone.WORLDWIDE -> palette.biologicalAccent
}

@Composable
private fun localizedCompassSector(sector: CompassSector): String = stringResource(
    when (sector) {
        CompassSector.N -> R.string.sporting_journey_compass_n
        CompassSector.NE -> R.string.sporting_journey_compass_ne
        CompassSector.E -> R.string.sporting_journey_compass_e
        CompassSector.SE -> R.string.sporting_journey_compass_se
        CompassSector.S -> R.string.sporting_journey_compass_s
        CompassSector.SW -> R.string.sporting_journey_compass_sw
        CompassSector.W -> R.string.sporting_journey_compass_w
        CompassSector.NW -> R.string.sporting_journey_compass_nw
    }
)

@Composable
private fun localizedZoneTitle(zone: FootprintDistanceZone): String = stringResource(
    when (zone) {
        FootprintDistanceZone.HOME_TURF -> R.string.sporting_journey_zone_home_turf
        FootprintDistanceZone.REGION -> R.string.sporting_journey_zone_region
        FootprintDistanceZone.TRAVEL -> R.string.sporting_journey_zone_travel
        FootprintDistanceZone.WORLDWIDE -> R.string.sporting_journey_zone_worldwide
    }
)

@Composable
private fun localizedZoneRange(zone: FootprintDistanceZone, isImperial: Boolean): String = stringResource(
    when (zone) {
        FootprintDistanceZone.HOME_TURF -> if (isImperial) {
            R.string.sporting_journey_zone_range_home_imperial
        } else {
            R.string.sporting_journey_zone_range_home_metric
        }
        FootprintDistanceZone.REGION -> if (isImperial) {
            R.string.sporting_journey_zone_range_region_imperial
        } else {
            R.string.sporting_journey_zone_range_region_metric
        }
        FootprintDistanceZone.TRAVEL -> if (isImperial) {
            R.string.sporting_journey_zone_range_travel_imperial
        } else {
            R.string.sporting_journey_zone_range_travel_metric
        }
        FootprintDistanceZone.WORLDWIDE -> if (isImperial) {
            R.string.sporting_journey_zone_range_world_imperial
        } else {
            R.string.sporting_journey_zone_range_world_metric
        }
    }
)

internal fun previewGeographicFootprint(): SportingGeographicFootprint = SportingGeographicFootprint(
    topLocations = listOf(
        SportingLocationSpotlight("Home Munich", PREVIEW_WORKOUT_LOCAL, isHome = true),
        SportingLocationSpotlight("Tegernsee Pier", PREVIEW_WORKOUT_REGION, isHome = false)
    ),
    favoriteRoute = SportingRouteSpotlight(
        clusterId = PREVIEW_CLUSTER_ID,
        name = "Isar Valley Classic",
        visitCount = PREVIEW_ROUTE_VISITS,
        distanceKm = PREVIEW_ROUTE_DIST_KM,
        latestWorkoutId = PREVIEW_ROUTE_LATEST_ID
    ),
    clusters = listOf(
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_1,
            workoutCount = PREVIEW_WORKOUT_WORLD,
            distanceKm = PREVIEW_MAX_RADIUS_KM,
            bearingDeg = PREVIEW_WORLD_BEARING,
            zone = FootprintDistanceZone.WORLDWIDE,
            label = "Marin Headlands Loop",
            latestWorkoutId = PREVIEW_WID_1
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_2,
            workoutCount = PREVIEW_WORKOUT_TRAVEL,
            distanceKm = PREVIEW_TRAVEL_DIST_KM,
            bearingDeg = PREVIEW_TRAVEL_BEARING,
            zone = FootprintDistanceZone.TRAVEL,
            label = "Sella Ronda Epic",
            latestWorkoutId = PREVIEW_WID_2
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_3,
            workoutCount = PREVIEW_WORKOUT_REGION,
            distanceKm = PREVIEW_REGION_DIST_KM,
            bearingDeg = PREVIEW_REGION_BEARING,
            zone = FootprintDistanceZone.REGION,
            label = "Tegernsee Loop",
            latestWorkoutId = PREVIEW_WID_3
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_4,
            workoutCount = PREVIEW_WORKOUT_LOCAL,
            distanceKm = PREVIEW_LOCAL_DIST_KM,
            bearingDeg = PREVIEW_LOCAL_BEARING,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "#bike2work direkt",
            latestWorkoutId = PREVIEW_WID_4
        )
    ),
    maxRadiusKm = PREVIEW_MAX_RADIUS_KM,
    isHomeAnchor = true,
    anchorLabel = "Home Munich"
)

@Preview(showBackground = true, name = "Polar Radar - Light", widthDp = 360)
@Composable
private fun PolarRadarLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        GeographicFootprintCard(
            footprint = previewGeographicFootprint(),
            isImperial = false,
            onWorkoutClick = {},
            onClusterClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Polar Radar - Dark", widthDp = 360)
@Composable
private fun PolarRadarDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        GeographicFootprintCard(
            footprint = previewGeographicFootprint(),
            isImperial = false,
            onWorkoutClick = {},
            onClusterClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Polar Radar - AMOLED Imperial", widthDp = 360)
@Composable
private fun PolarRadarAmoledImperialPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        GeographicFootprintCard(
            footprint = previewGeographicFootprint(),
            isImperial = true,
            onWorkoutClick = {},
            onClusterClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
