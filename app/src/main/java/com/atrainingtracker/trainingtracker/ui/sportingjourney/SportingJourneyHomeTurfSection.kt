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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val TURF_CARD_RADIUS_DP = 12
private const val TURF_TILE_RADIUS_DP = 8
private const val TURF_BAR_HEIGHT_DP = 10
private const val TURF_BAR_RADIUS_DP = 5
private const val TURF_PERCENT_MAX = 100
private const val TURF_PILL_BG_ALPHA = 0.14f
private const val MIN_DISPLAY_RADIUS_KM = 0.1

/**
 * Visual proportional Explorer vs. Ritual bar replacing the text-only readout
 * (`REQ-SPT-007.5`, `ATT-9840`).
 */
@Composable
fun ExplorerRitualProportionalBar(
    ritualPercentage: Int,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    val clampedRitual = ritualPercentage.coerceIn(0, TURF_PERCENT_MAX)
    val explorerPct = TURF_PERCENT_MAX - clampedRitual

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_explorer_ritual_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TURF_BAR_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(TURF_BAR_RADIUS_DP.dp))
                .background(palette.progressTrack)
        ) {
            if (clampedRitual > 0) {
                Box(
                    modifier = Modifier
                        .weight(clampedRitual.toFloat())
                        .height(TURF_BAR_HEIGHT_DP.dp)
                        .background(palette.accent)
                )
            }
            if (explorerPct > 0) {
                Box(
                    modifier = Modifier
                        .weight(explorerPct.toFloat())
                        .height(TURF_BAR_HEIGHT_DP.dp)
                        .background(palette.explorerAccent)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.sporting_journey_explorer_bar_ritual, clampedRitual),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = palette.accent,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = stringResource(R.string.sporting_journey_explorer_bar_explorer, explorerPct),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = palette.explorerAccent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Geographic Footprint & Home Turf spotlight displaying the interactive Logarithmic Home-Turf
 * Polar Radar, *Heimrevier-Spektrum* zone explorer, Top *Lieblingsorte*, and Most-Ridden
 * *Lieblingsstrecke* (`REQ-SPT-007.5`, `ATT-9840`, `ATT-10473`). Omitted when no spatial data exists.
 */
@Composable
fun GeographicFootprintCard(
    footprint: SportingGeographicFootprint,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onClusterClick: (Long) -> Unit = {},
    onFootprintWorkoutsClick: (List<Long>, String?) -> Unit = { ids, _ ->
        ids.firstOrNull()?.let(onWorkoutClick)
    }
) {
    if (!footprint.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val radiusPill = resolveRadiusPillLabel(footprint.maxRadiusKm, isImperial, locale)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_hometurf_card"),
        shape = RoundedCornerShape(TURF_CARD_RADIUS_DP.dp),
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
                icon = Icons.Default.Map,
                iconTint = palette.explorerAccent,
                title = stringResource(R.string.sporting_journey_hometurf_title),
                pillLabel = radiusPill,
                pillColor = palette.explorerAccent
            )
            if (footprint.hasRadarData) {
                FootprintPolarRadarSection(
                    footprint = footprint,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick,
                    onFootprintWorkoutsClick = onFootprintWorkoutsClick
                )
            }
            if (footprint.topLocations.isNotEmpty()) {
                TopLocationsBlock(locations = footprint.topLocations, palette = palette)
            }
            footprint.favoriteRoute?.let { route ->
                FavoriteRouteRow(
                    route = route,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onClusterClick = onClusterClick
                )
            }
        }
    }
}

@Composable
private fun resolveRadiusPillLabel(radiusKm: Double, isImperial: Boolean, locale: Locale): String? {
    if (radiusKm <= MIN_DISPLAY_RADIUS_KM) return null
    val formattedRadius = formatJourneyDistance(
        distanceKm = radiusKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    return stringResource(R.string.sporting_journey_hometurf_radius_pill, formattedRadius)
}

@Composable
private fun TopLocationsBlock(
    locations: List<SportingLocationSpotlight>,
    palette: TTColor.SportingJourneyPalette
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.sporting_journey_hometurf_locations_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        locations.forEach { location ->
            TopLocationRow(location = location, palette = palette)
        }
    }
}

@Composable
private fun TopLocationRow(
    location: SportingLocationSpotlight,
    palette: TTColor.SportingJourneyPalette
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TURF_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (location.isHome) Icons.Default.Home else Icons.Default.LocationOn,
                contentDescription = null,
                tint = if (location.isHome) palette.accent else palette.explorerAccent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = location.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (location.isHome) {
                HomeBadgePill(palette = palette)
            }
            Text(
                text = stringResource(R.string.sporting_journey_hometurf_visits, location.visitCount),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HomeBadgePill(palette: TTColor.SportingJourneyPalette) {
    Surface(
        shape = RoundedCornerShape(TURF_TILE_RADIUS_DP.dp),
        color = palette.accent.copy(alpha = TURF_PILL_BG_ALPHA)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_hometurf_home_tag),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.accent,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun FavoriteRouteRow(
    route: SportingRouteSpotlight,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onClusterClick: (Long) -> Unit
) {
    val distText = formatJourneyDistance(route.distanceKm, decimals = 1, isImperial = isImperial, locale = locale)
    val isClickable = route.clusterId > 0L
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.sporting_journey_hometurf_route_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(TURF_TILE_RADIUS_DP.dp))
                .clickable(enabled = isClickable) { onClusterClick(route.clusterId) }
                .testTag("sporting_journey_favorite_route_row"),
            shape = RoundedCornerShape(TURF_TILE_RADIUS_DP.dp),
            color = palette.statSurface,
            border = BorderStroke(1.dp, palette.cardBorder)
        ) {
            FavoriteRouteRowContent(
                route = route,
                distText = distText,
                showChevron = isClickable,
                palette = palette
            )
        }
    }
}

@Composable
private fun FavoriteRouteRowContent(
    route: SportingRouteSpotlight,
    distText: String,
    showChevron: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    Row(
        modifier = Modifier.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Route,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = route.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = distText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.sporting_journey_hometurf_visits, route.visitCount),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = palette.accent,
            maxLines = 1,
            softWrap = false
        )
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private const val PREVIEW_TURF_RADIUS_KM = 42.5
private const val PREVIEW_TURF_VISITS_HOME = 186
private const val PREVIEW_TURF_VISITS_SPOT = 44
private const val PREVIEW_TURF_ROUTE_KM = 28.4
private const val PREVIEW_TURF_ROUTE_VISITS = 72
private const val PREVIEW_TURF_RITUAL_PCT = 64

private fun previewHomeTurfFootprint(): SportingGeographicFootprint = SportingGeographicFootprint(
    maxRadiusKm = PREVIEW_TURF_RADIUS_KM,
    topLocations = listOf(
        SportingLocationSpotlight(name = "Home Base", visitCount = PREVIEW_TURF_VISITS_HOME, isHome = true),
        SportingLocationSpotlight(name = "Alpine Trailhead", visitCount = PREVIEW_TURF_VISITS_SPOT, isHome = false)
    ),
    favoriteRoute = SportingRouteSpotlight(
        clusterId = 1L,
        name = "River Valley Loop",
        distanceKm = PREVIEW_TURF_ROUTE_KM,
        visitCount = PREVIEW_TURF_ROUTE_VISITS
    )
)

@Preview(name = "Home Turf Card Light", showBackground = true, widthDp = 360)
@Composable
private fun GeographicFootprintCardLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExplorerRitualProportionalBar(ritualPercentage = PREVIEW_TURF_RITUAL_PCT, palette = palette)
            GeographicFootprintCard(
                footprint = previewHomeTurfFootprint(),
                isImperial = false,
                onWorkoutClick = {}
            )
        }
    }
}

@Preview(name = "Home Turf Card Dark", showBackground = true, widthDp = 360)
@Composable
private fun GeographicFootprintCardDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        GeographicFootprintCard(
            footprint = previewHomeTurfFootprint(),
            isImperial = false,
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Home Turf Card AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun GeographicFootprintCardAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        GeographicFootprintCard(
            footprint = previewHomeTurfFootprint(),
            isImperial = true,
            onWorkoutClick = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
