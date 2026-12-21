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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val SPEC_SURFACE_RADIUS_DP = 8
private const val SPEC_DOT_SIZE_DP = 8
private const val SPEC_BAR_HEIGHT_DP = 8
private const val SPEC_BAR_RADIUS_DP = 4
private const val SPEC_MIN_SHARE = 0.03f
private const val SPEC_DIMMED_ALPHA = 0.25f
private const val SPEC_CHIP_SELECTED_BG_ALPHA = 0.14f
private const val SPEC_CHIP_DISABLED_ALPHA = 0.45f
private const val SPEC_CHIP_SELECTED_BORDER_DP = 1.5f
private const val SPEC_CHIP_COLUMNS = 2
private const val PREVIEW_WORKOUT_LOCAL = 2_480
private const val PREVIEW_WORKOUT_REGION = 148
private const val PREVIEW_WORKOUT_TRAVEL = 24
private const val PREVIEW_WORKOUT_WORLD = 3
private const val PREVIEW_MAX_RADIUS_KM = 9_420.0
private const val PREVIEW_CLUSTER_ID = 9L
private const val PREVIEW_ROUTE_CLUSTER_REGION = 12L
private const val PREVIEW_ROUTE_CLUSTER_LOCAL = 9L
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

@Composable
internal fun HeimrevierSpectrumSection(
    allClusters: List<SportingFootprintCluster>,
    activeSource: FootprintClusterSource?,
    activeZone: FootprintDistanceZone?,
    isImperial: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onToggleZone: (FootprintDistanceZone) -> Unit
) {
    val allZoneCounts = remember(allClusters) {
        FootprintDistanceZone.entries.associateWith { zone ->
            allClusters.filter { it.zone == zone }.sumOf { it.workoutCount }
        }
    }
    val visibleZones = remember(allZoneCounts) {
        SportingJourneyPolarRadarMath.resolveVisibleZones(allZoneCounts)
    }
    val scopedClusters = remember(allClusters, activeSource) {
        activeSource?.let { src -> allClusters.filter { it.source == src } } ?: allClusters
    }
    val zoneCounts = remember(scopedClusters) {
        FootprintDistanceZone.entries.associateWith { zone ->
            scopedClusters.filter { it.zone == zone }.sumOf { it.workoutCount }
        }
    }
    val totalWorkouts = remember(zoneCounts) { zoneCounts.values.sum() }
    if (visibleZones.isEmpty()) return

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
            .height(SPEC_BAR_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(SPEC_BAR_RADIUS_DP.dp))
            .background(palette.progressTrack)
            .testTag("sporting_journey_radar_spectrum_bar")
    ) {
        if (totalWorkouts > 0) {
            for (zone in visibleZones) {
                val count = zoneCounts[zone] ?: 0
                if (count > 0) {
                    val weight = maxOf(count.toFloat(), totalWorkouts * SPEC_MIN_SHARE)
                    val baseColor = resolveZoneColor(zone, palette)
                    val color = if (activeZone != null && activeZone != zone) {
                        baseColor.copy(alpha = SPEC_DIMMED_ALPHA)
                    } else {
                        baseColor
                    }
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .height(SPEC_BAR_HEIGHT_DP.dp)
                            .background(color)
                    )
                }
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
    val rows = visibleZones.chunked(SPEC_CHIP_COLUMNS)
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
                if (rowZones.size < SPEC_CHIP_COLUMNS) {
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
            .clip(RoundedCornerShape(SPEC_SURFACE_RADIUS_DP.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("sporting_journey_zone_chip_${zone.name.lowercase(Locale.ROOT)}"),
        shape = RoundedCornerShape(SPEC_SURFACE_RADIUS_DP.dp),
        color = if (isSelected) zoneColor.copy(alpha = SPEC_CHIP_SELECTED_BG_ALPHA) else palette.statSurface,
        border = BorderStroke(
            width = if (isSelected) SPEC_CHIP_SELECTED_BORDER_DP.dp else 1.dp,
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
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = SPEC_CHIP_DISABLED_ALPHA)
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
                    .size(SPEC_DOT_SIZE_DP.dp)
                    .clip(CircleShape)
                    .background(if (enabled) zoneColor else zoneColor.copy(alpha = SPEC_CHIP_DISABLED_ALPHA))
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
            latestWorkoutId = PREVIEW_WID_1,
            routeClusterId = null
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_2,
            workoutCount = PREVIEW_WORKOUT_TRAVEL,
            distanceKm = PREVIEW_TRAVEL_DIST_KM,
            bearingDeg = PREVIEW_TRAVEL_BEARING,
            zone = FootprintDistanceZone.TRAVEL,
            label = "Sella Ronda Epic",
            latestWorkoutId = PREVIEW_WID_2,
            routeClusterId = null
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_3,
            workoutCount = PREVIEW_WORKOUT_REGION,
            distanceKm = PREVIEW_REGION_DIST_KM,
            bearingDeg = PREVIEW_REGION_BEARING,
            zone = FootprintDistanceZone.REGION,
            label = "Tegernsee Loop",
            latestWorkoutId = PREVIEW_WID_3,
            routeClusterId = PREVIEW_ROUTE_CLUSTER_REGION
        ),
        SportingFootprintCluster(
            id = PREVIEW_CLUSTER_ID_4,
            workoutCount = PREVIEW_WORKOUT_LOCAL,
            distanceKm = PREVIEW_LOCAL_DIST_KM,
            bearingDeg = PREVIEW_LOCAL_BEARING,
            zone = FootprintDistanceZone.HOME_TURF,
            label = "#bike2work direkt",
            latestWorkoutId = PREVIEW_WID_4,
            routeClusterId = PREVIEW_ROUTE_CLUSTER_LOCAL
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
