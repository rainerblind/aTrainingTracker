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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.roundToInt

private const val CTRL_SURFACE_RADIUS_DP = 8
private const val CTRL_STEPPER_SIZE_DP = 44
private const val CTRL_ACTION_ICON_DP = 16
private const val CTRL_ROUTE_BADGE_ICON_DP = 14
private const val CTRL_DOT_SIZE_DP = 8
private const val CTRL_HOLLOW_BORDER_DP = 1.75f
private const val CTRL_HOLLOW_FILL_ALPHA = 0.20f
private const val CTRL_CHIP_SELECTED_BG_ALPHA = 0.14f
private const val CTRL_CHIP_DISABLED_ALPHA = 0.45f
private const val CTRL_CHIP_SELECTED_BORDER_DP = 1.5f
private const val CTRL_CHIP_TITLE_MIN_SP = 8.5f
private const val CTRL_CHIP_TITLE_STEP_SP = 0.5f
private const val CTRL_RING_KILO_THRESHOLD = 1_000.0

internal data class RadarFilterState(
    val activeZone: FootprintDistanceZone? = null,
    val activeSource: FootprintClusterSource? = null,
    val selectedClusterId: Int? = null
)

internal fun matchesRadarFilters(
    cluster: SportingFootprintCluster,
    activeZone: FootprintDistanceZone?,
    activeSource: FootprintClusterSource?
): Boolean {
    val zoneOk = activeZone == null || cluster.zone == activeZone
    val sourceOk = activeSource == null || cluster.source == activeSource
    return zoneOk && sourceOk
}

internal fun sortNavigableClusters(
    clusters: List<SportingFootprintCluster>,
    activeZone: FootprintDistanceZone?,
    activeSource: FootprintClusterSource?
): List<SportingFootprintCluster> = clusters
    .filter { matchesRadarFilters(it, activeZone, activeSource) }
    .sortedWith(
        compareByDescending<SportingFootprintCluster> { it.distanceKm }
            .thenByDescending { it.workoutCount }
            .thenByDescending { it.isRouteCluster }
    )

internal fun sortRadarBubblesBackToFront(
    clusters: List<SportingFootprintCluster>,
    activeZone: FootprintDistanceZone?,
    activeSource: FootprintClusterSource?
): List<SportingFootprintCluster> = clusters.sortedWith(
    compareBy<SportingFootprintCluster> { matchesRadarFilters(it, activeZone, activeSource) }
        .thenByDescending { it.workoutCount }
)

internal fun toggleRadarZoneFilter(
    clusters: List<SportingFootprintCluster>,
    current: RadarFilterState,
    tappedZone: FootprintDistanceZone
): RadarFilterState = if (current.activeZone == tappedZone) {
    val nextSelected = current.activeSource?.let { src ->
        clusters.filter { it.source == src }.maxByOrNull { it.distanceKm }?.id
    }
    current.copy(activeZone = null, selectedClusterId = nextSelected)
} else {
    val matching = clusters.filter { matchesRadarFilters(it, tappedZone, current.activeSource) }
    val nextSelected = matching.maxByOrNull { it.distanceKm }?.id
    current.copy(activeZone = tappedZone, selectedClusterId = nextSelected)
}

internal fun toggleRadarSourceFilter(
    clusters: List<SportingFootprintCluster>,
    current: RadarFilterState,
    tappedSource: FootprintClusterSource
): RadarFilterState = if (current.activeSource == tappedSource) {
    val nextSelected = current.activeZone?.let { zone ->
        clusters.filter { it.zone == zone }.maxByOrNull { it.distanceKm }?.id
    }
    current.copy(activeSource = null, selectedClusterId = nextSelected)
} else {
    val withCurrentZone = current.activeZone?.let { zone ->
        clusters.filter { matchesRadarFilters(it, zone, tappedSource) }
    }.orEmpty()
    val resolvedZone = if (withCurrentZone.isNotEmpty()) current.activeZone else null
    val resolvedCandidates = if (resolvedZone != null) {
        withCurrentZone
    } else {
        clusters.filter { it.source == tappedSource }
    }
    RadarFilterState(
        activeZone = resolvedZone,
        activeSource = tappedSource,
        selectedClusterId = resolvedCandidates.maxByOrNull { it.distanceKm }?.id
    )
}

internal data class PolarRadarControlsState(
    val footprint: SportingGeographicFootprint,
    val filterState: RadarFilterState,
    val selectedCluster: SportingFootprintCluster?,
    val farthestCluster: SportingFootprintCluster?,
    val navigableClusters: List<SportingFootprintCluster>,
    val isImperial: Boolean,
    val locale: Locale,
    val palette: TTColor.SportingJourneyPalette
)

@Composable
internal fun PolarRadarControlsStack(
    state: PolarRadarControlsState,
    onFilterStateChange: (RadarFilterState) -> Unit,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit
) {
    val clusters = state.footprint.clusters
    PolarRadarReadoutBar(
        selectedCluster = state.selectedCluster,
        farthestCluster = state.farthestCluster,
        navigableClusters = state.navigableClusters,
        isImperial = state.isImperial,
        locale = state.locale,
        palette = state.palette,
        onStep = { delta ->
            val nextId = computeSteppedClusterId(state.navigableClusters, state.filterState.selectedClusterId, delta)
            onFilterStateChange(state.filterState.copy(selectedClusterId = nextId))
        },
        onWorkoutClick = onWorkoutClick,
        onFootprintWorkoutsClick = onFootprintWorkoutsClick
    )
    PolarRadarSourceFilterRow(
        footprint = state.footprint,
        activeSource = state.filterState.activeSource,
        palette = state.palette,
        onToggleSource = { source ->
            onFilterStateChange(toggleRadarSourceFilter(clusters, state.filterState, source))
        }
    )
    HeimrevierSpectrumSection(
        allClusters = clusters,
        activeSource = state.filterState.activeSource,
        activeZone = state.filterState.activeZone,
        isImperial = state.isImperial,
        palette = state.palette,
        onToggleZone = { zone ->
            onFilterStateChange(toggleRadarZoneFilter(clusters, state.filterState, zone))
        }
    )
}

@Composable
internal fun PolarRadarReadoutBar(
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
        shape = RoundedCornerShape(CTRL_SURFACE_RADIUS_DP.dp),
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
                    .size(CTRL_STEPPER_SIZE_DP.dp)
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
                    .size(CTRL_STEPPER_SIZE_DP.dp)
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
    val unnamedDestLabel = stringResource(R.string.sporting_journey_radar_unnamed_destination)
    val unnamedUnlinkedLabel = stringResource(R.string.sporting_journey_radar_unnamed_unlinked)
    if (selectedCluster != null) {
        SelectedClusterReadout(
            cluster = selectedCluster,
            fallbackLabel = if (selectedCluster.isRouteCluster) unnamedDestLabel else unnamedUnlinkedLabel,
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
            unnamedLabel = if (farthestCluster?.isRouteCluster != false) unnamedDestLabel else unnamedUnlinkedLabel,
            isImperial = isImperial,
            locale = locale,
            modifier = modifier
        )
    }
}

@Composable
private fun SelectedClusterReadout(
    cluster: SportingFootprintCluster,
    fallbackLabel: String,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit,
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val isMulti = cluster.isMultiWorkout
    val zoneColor = resolveZoneColor(cluster.zone, palette)
    val actionIcon = if (isMulti) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.AutoMirrored.Filled.OpenInNew
    val actionCd = if (isMulti) {
        stringResource(R.string.sporting_journey_radar_open_workouts_cd, cluster.workoutCount)
    } else {
        stringResource(R.string.sporting_journey_radar_open_workout_cd)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(CTRL_SURFACE_RADIUS_DP.dp))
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
        BubbleGlyphDot(isSolid = cluster.isRouteCluster, color = zoneColor)
        SelectedClusterReadoutLabels(
            cluster = cluster,
            fallbackLabel = fallbackLabel,
            zoneColor = zoneColor,
            isImperial = isImperial,
            locale = locale,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = actionIcon,
            contentDescription = actionCd,
            tint = palette.accent,
            modifier = Modifier.size(CTRL_ACTION_ICON_DP.dp)
        )
    }
}

@Composable
private fun SelectedClusterReadoutLabels(
    cluster: SportingFootprintCluster,
    fallbackLabel: String,
    zoneColor: Color,
    isImperial: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val displayLabel = cluster.label.ifBlank { fallbackLabel }
    val distText = formatRadarDistance(cluster.distanceKm, isImperial, locale)
    val compassText = localizedCompassSector(
        SportingJourneyPolarRadarMath.bearingToCompassSector(cluster.bearingDeg)
    )
    val typeTag = stringResource(
        if (cluster.isRouteCluster) {
            R.string.sporting_journey_radar_tag_route
        } else {
            R.string.sporting_journey_radar_tag_unlinked
        }
    )
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (cluster.isRouteCluster) {
                Icon(
                    imageVector = Icons.Default.Route,
                    contentDescription = null,
                    tint = zoneColor,
                    modifier = Modifier.size(CTRL_ROUTE_BADGE_ICON_DP.dp)
                )
            }
            Text(
                text = displayLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Text(
            text = stringResource(
                R.string.sporting_journey_radar_cluster_meta_typed,
                typeTag,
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

/**
 * Interactive 2-column Bubble Source Legend & Filter row clearly distinguishing solid
 * *Lieblingsstrecken* (`RouteClusters`) bubbles from hollow-ring unlinked workout bubbles
 * (`REQ-SPT-007.5`, `ATT-10634`).
 */
@Composable
internal fun PolarRadarSourceFilterRow(
    footprint: SportingGeographicFootprint,
    activeSource: FootprintClusterSource?,
    palette: TTColor.SportingJourneyPalette,
    onToggleSource: (FootprintClusterSource) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_radar_source_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SourceFilterChip(
            isSolid = true,
            title = stringResource(R.string.sporting_journey_radar_source_routes),
            groupLabel = pluralStringResource(
                R.plurals.sporting_journey_radar_source_route_groups,
                footprint.routeClusterCount,
                footprint.routeClusterCount
            ),
            workoutCount = footprint.routeClusterWorkoutCount,
            accentColor = palette.accent,
            isSelected = activeSource == FootprintClusterSource.ROUTE_CLUSTER,
            palette = palette,
            onClick = { onToggleSource(FootprintClusterSource.ROUTE_CLUSTER) },
            modifier = Modifier
                .weight(1f)
                .testTag("sporting_journey_source_chip_routes")
        )
        SourceFilterChip(
            isSolid = false,
            title = stringResource(R.string.sporting_journey_radar_source_unlinked),
            groupLabel = pluralStringResource(
                R.plurals.sporting_journey_radar_source_unlinked_groups,
                footprint.unlinkedClusterCount,
                footprint.unlinkedClusterCount
            ),
            workoutCount = footprint.unlinkedWorkoutCount,
            accentColor = palette.explorerAccent,
            isSelected = activeSource == FootprintClusterSource.UNLINKED,
            palette = palette,
            onClick = { onToggleSource(FootprintClusterSource.UNLINKED) },
            modifier = Modifier
                .weight(1f)
                .testTag("sporting_journey_source_chip_unlinked")
        )
    }
}

@Composable
private fun SourceFilterChip(
    isSolid: Boolean,
    title: String,
    groupLabel: String,
    workoutCount: Int,
    accentColor: Color,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = workoutCount > 0
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(CTRL_SURFACE_RADIUS_DP.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(CTRL_SURFACE_RADIUS_DP.dp),
        color = if (isSelected) accentColor.copy(alpha = CTRL_CHIP_SELECTED_BG_ALPHA) else palette.statSurface,
        border = BorderStroke(
            width = if (isSelected) CTRL_CHIP_SELECTED_BORDER_DP.dp else 1.dp,
            color = if (isSelected) accentColor else palette.cardBorder
        )
    ) {
        SourceFilterChipBody(
            isSolid = isSolid,
            title = title,
            groupLabel = groupLabel,
            workoutCount = workoutCount,
            accentColor = accentColor,
            enabled = enabled,
            isSelected = isSelected
        )
    }
}

@Composable
private fun SourceFilterChipBody(
    isSolid: Boolean,
    title: String,
    groupLabel: String,
    workoutCount: Int,
    accentColor: Color,
    enabled: Boolean,
    isSelected: Boolean
) {
    Column(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        SourceFilterChipTitleRow(
            isSolid = isSolid,
            title = title,
            accentColor = accentColor,
            enabled = enabled,
            isSelected = isSelected
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = groupLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.sporting_journey_hometurf_visits, workoutCount),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (enabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SourceFilterChipTitleRow(
    isSolid: Boolean,
    title: String,
    accentColor: Color,
    enabled: Boolean,
    isSelected: Boolean
) {
    val glyphColor = if (enabled) accentColor else accentColor.copy(alpha = CTRL_CHIP_DISABLED_ALPHA)
    val titleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = CTRL_CHIP_DISABLED_ALPHA)
    }
    val titleStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
    )
    val titleAutoSize = remember(titleStyle.fontSize) {
        TextAutoSize.StepBased(
            minFontSize = CTRL_CHIP_TITLE_MIN_SP.sp,
            maxFontSize = titleStyle.fontSize,
            stepSize = CTRL_CHIP_TITLE_STEP_SP.sp
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BubbleGlyphDot(isSolid = isSolid, color = glyphColor)
        BasicText(
            text = title,
            style = titleStyle,
            color = { titleColor },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = titleAutoSize,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BubbleGlyphDot(isSolid: Boolean, color: Color) {
    val baseModifier = Modifier
        .size(CTRL_DOT_SIZE_DP.dp)
        .clip(CircleShape)
    val styledModifier = if (isSolid) {
        baseModifier.background(color)
    } else {
        baseModifier
            .background(color.copy(alpha = CTRL_HOLLOW_FILL_ALPHA))
            .border(width = CTRL_HOLLOW_BORDER_DP.dp, color = color, shape = CircleShape)
    }
    Box(modifier = styledModifier)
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
    val kilo = CTRL_RING_KILO_THRESHOLD.toInt()
    val numeric = if (rounded >= kilo) "${rounded / kilo}k" else "$rounded"
    return if (includeUnit) "$numeric ${if (isImperial) "mi" else "km"}" else numeric
}

internal fun resolveZoneColor(
    zone: FootprintDistanceZone,
    palette: TTColor.SportingJourneyPalette
): Color = when (zone) {
    FootprintDistanceZone.HOME_TURF -> palette.accent
    FootprintDistanceZone.REGION -> palette.explorerAccent
    FootprintDistanceZone.TRAVEL -> palette.powerAccent
    FootprintDistanceZone.WORLDWIDE -> palette.biologicalAccent
}

private fun formatRadarDistance(distanceKm: Double, isImperial: Boolean, locale: Locale): String {
    val decimals = if (distanceKm < SportingJourneyPolarRadarMath.FOOTPRINT_HOME_TURF_MAX_KM) 1 else 0
    return formatJourneyDistance(distanceKm = distanceKm, decimals = decimals, isImperial = isImperial, locale = locale)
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
