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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val TURF_CARD_RADIUS_DP = 12
private const val TURF_TILE_RADIUS_DP = 8
private const val TURF_BAR_HEIGHT_DP = 10
private const val TURF_BAR_RADIUS_DP = 5
private const val FOOTPRINT_CANVAS_HEIGHT_DP = 96
private const val FOOTPRINT_PADDING_DP = 12
private const val FOOTPRINT_HALO_ALPHA = 0.22f
private const val FOOTPRINT_GRID_ALPHA = 0.25f
private const val FOOTPRINT_HALO_RADIUS_DP = 8
private const val FOOTPRINT_DOT_RADIUS_DP = 3
private const val FOOTPRINT_MIN_SPAN_DEG = 0.001
private const val FOOTPRINT_CENTER_FRAC = 0.5
private const val FOOTPRINT_GRID_DIVISIONS = 4
private const val TURF_PERCENT_MAX = 100
private const val TURF_PILL_BG_ALPHA = 0.14f
private const val MIN_DISPLAY_SPAN_KM = 0.1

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
 * Geographic Footprint & Home Turf spotlight displaying a lightweight Compose `Canvas`
 * coordinate scatter footprint, Top *Lieblingsorte*, and Most-Ridden *Lieblingsstrecke*
 * (`REQ-SPT-007.5`, `ATT-9840`). Omitted when no spatial data exists.
 */
@Composable
fun GeographicFootprintCard(
    footprint: SportingGeographicFootprint,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!footprint.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val spanPill = resolveSpanPillLabel(footprint.geographicSpanKm, isImperial, locale)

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
                pillLabel = spanPill,
                pillColor = palette.explorerAccent
            )
            if (footprint.footprintPoints.size >= 2) {
                FootprintScatterCanvas(points = footprint.footprintPoints, palette = palette)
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
                    onWorkoutClick = onWorkoutClick
                )
            }
        }
    }
}

@Composable
private fun resolveSpanPillLabel(spanKm: Double, isImperial: Boolean, locale: Locale): String? {
    if (spanKm <= MIN_DISPLAY_SPAN_KM) return null
    val formattedSpan = formatJourneyDistance(
        distanceKm = spanKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    return stringResource(R.string.sporting_journey_hometurf_span_pill, formattedSpan)
}

@Composable
private fun FootprintScatterCanvas(
    points: List<SportingFootprintPoint>,
    palette: TTColor.SportingJourneyPalette
) {
    val gridColor = palette.cardBorder.copy(alpha = FOOTPRINT_GRID_ALPHA)
    val haloColor = palette.explorerAccent.copy(alpha = FOOTPRINT_HALO_ALPHA)
    val dotColor = palette.explorerAccent

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_footprint_canvas"),
        shape = RoundedCornerShape(TURF_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(FOOTPRINT_CANVAS_HEIGHT_DP.dp)
        ) {
            val pad = FOOTPRINT_PADDING_DP.dp.toPx()
            val plotWidth = (size.width - pad * 2f).coerceAtLeast(1f)
            val plotHeight = (size.height - pad * 2f).coerceAtLeast(1f)

            for (step in 1 until FOOTPRINT_GRID_DIVISIONS) {
                val frac = step.toFloat() / FOOTPRINT_GRID_DIVISIONS.toFloat()
                val x = pad + plotWidth * frac
                val y = pad + plotHeight * frac
                drawLine(gridColor, Offset(x, pad), Offset(x, size.height - pad), strokeWidth = 1f)
                drawLine(gridColor, Offset(pad, y), Offset(size.width - pad, y), strokeWidth = 1f)
            }

            val normalizedPoints = normalizeFootprintPoints(points)
            val haloPx = FOOTPRINT_HALO_RADIUS_DP.dp.toPx()
            val dotPx = FOOTPRINT_DOT_RADIUS_DP.dp.toPx()

            for ((normX, normY) in normalizedPoints) {
                val center = Offset(pad + normX * plotWidth, pad + normY * plotHeight)
                drawCircle(color = haloColor, radius = haloPx, center = center)
                drawCircle(color = dotColor, radius = dotPx, center = center)
            }
        }
    }
}

/**
 * Normalizes WGS-84 footprint points into `[0f..1f] × [0f..1f]` canvas fractions centered around
 * `(min + max) / 2` so narrow or co-located clusters render cleanly in the plot center rather
 * than jamming into the bottom-left `(0f, 1f)` corner (`REQ-SPT-007.5`, `ATT-9840`).
 */
internal fun normalizeFootprintPoints(
    points: List<SportingFootprintPoint>
): List<Pair<Float, Float>> {
    if (points.isEmpty()) return emptyList()
    val minLat = points.minOf { it.latitude }
    val maxLat = points.maxOf { it.latitude }
    val minLng = points.minOf { it.longitude }
    val maxLng = points.maxOf { it.longitude }
    val latCenter = (minLat + maxLat) / 2.0
    val lngCenter = (minLng + maxLng) / 2.0
    val latSpan = (maxLat - minLat).coerceAtLeast(FOOTPRINT_MIN_SPAN_DEG)
    val lngSpan = (maxLng - minLng).coerceAtLeast(FOOTPRINT_MIN_SPAN_DEG)

    return points.map { point ->
        val normX = (FOOTPRINT_CENTER_FRAC + (point.longitude - lngCenter) / lngSpan)
            .toFloat()
            .coerceIn(0f, 1f)
        val normY = (FOOTPRINT_CENTER_FRAC - (point.latitude - latCenter) / latSpan)
            .toFloat()
            .coerceIn(0f, 1f)
        normX to normY
    }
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
    onWorkoutClick: (Long) -> Unit
) {
    val distText = formatJourneyDistance(route.distanceKm, decimals = 1, isImperial = isImperial, locale = locale)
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
                .clickable(enabled = route.latestWorkoutId != null) {
                    route.latestWorkoutId?.let(onWorkoutClick)
                }
                .testTag("sporting_journey_favorite_route_row"),
            shape = RoundedCornerShape(TURF_TILE_RADIUS_DP.dp),
            color = palette.statSurface,
            border = BorderStroke(1.dp, palette.cardBorder)
        ) {
            FavoriteRouteRowContent(route = route, distText = distText, palette = palette)
        }
    }
}

@Composable
private fun FavoriteRouteRowContent(
    route: SportingRouteSpotlight,
    distText: String,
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
        if (route.latestWorkoutId != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
