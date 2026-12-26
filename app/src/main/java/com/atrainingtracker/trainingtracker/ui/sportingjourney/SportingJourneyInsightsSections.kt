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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Commute
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WbSunny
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import java.util.Locale

private const val INSIGHT_CARD_RADIUS_DP = 12
private const val INSIGHT_TILE_RADIUS_DP = 8
private const val INSIGHT_PILL_BG_ALPHA = 0.14f
private const val INSIGHT_METERS_PER_KM = 1000.0
private const val TILE_LABEL_MAX_LINES = 2

/**
 * Consistency Streaks card showing longest weekly & daily streaks and active streak badge
 * (`REQ-SPT-007.2`, `ATT-9840`). Omitted when no streak data exists.
 */
@Composable
fun ConsistencyStreaksCard(
    streaks: SportingConsistencyStreaks,
    modifier: Modifier = Modifier
) {
    if (!streaks.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val caption = if (streaks.hasActiveStreak) {
        stringResource(
            R.string.sporting_journey_streaks_current_desc,
            streaks.currentWeekStreak,
            streaks.currentDailyStreak
        )
    } else {
        stringResource(
            R.string.sporting_journey_streaks_totals_desc,
            streaks.activeWeeksCount,
            streaks.activeDaysCount
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_streaks_card"),
        shape = RoundedCornerShape(INSIGHT_CARD_RADIUS_DP.dp),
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
                icon = Icons.Default.LocalFireDepartment,
                iconTint = palette.biologicalAccent,
                title = stringResource(R.string.sporting_journey_streaks_title),
                pillLabel = if (streaks.hasActiveStreak) {
                    stringResource(R.string.sporting_journey_streaks_active_badge)
                } else {
                    null
                },
                pillColor = palette.explorerAccent
            )
            StreaksMetricsRow(streaks = streaks, palette = palette)
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StreaksMetricsRow(
    streaks: SportingConsistencyStreaks,
    palette: TTColor.SportingJourneyPalette
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StreakMetricTile(
            label = stringResource(R.string.sporting_journey_streaks_longest_weeks_label),
            value = stringResource(R.string.sporting_journey_streaks_weeks_value, streaks.longestWeekStreak),
            palette = palette,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .testTag("sporting_journey_streak_weeks_tile")
        )
        StreakMetricTile(
            label = stringResource(R.string.sporting_journey_streaks_longest_days_label),
            value = stringResource(R.string.sporting_journey_streaks_days_value, streaks.longestDailyStreak),
            palette = palette,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .testTag("sporting_journey_streak_days_tile")
        )
    }
}

@Composable
private fun StreakMetricTile(
    label: String,
    value: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    hyphens = Hyphens.Auto,
                    lineBreak = LineBreak.Heading
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = TILE_LABEL_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Faithful Gear Companion card highlighting #1 equipment in the selected horizon/sport
 * (`REQ-SPT-007.3`, `ATT-9840`).
 */
@Composable
fun GearCompanionCard(
    gear: SportingGearCompanion,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val distanceText = formatJourneyDistance(
        distanceKm = gear.totalDistanceKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    val hoursText = String.format(locale, "%,.1f", gear.totalActiveHours)
    val gearIcon = when {
        gear.sportType.equals("BIKE", ignoreCase = true) -> Icons.AutoMirrored.Filled.DirectionsBike
        gear.sportType.equals("RUN", ignoreCase = true) -> Icons.AutoMirrored.Filled.DirectionsRun
        else -> Icons.Default.Build
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_gear_card"),
        shape = RoundedCornerShape(INSIGHT_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InsightCardHeader(
                icon = gearIcon,
                iconTint = palette.accent,
                title = stringResource(R.string.sporting_journey_gear_title),
                pillLabel = stringResource(R.string.sporting_journey_gear_pill),
                pillColor = palette.accent
            )
            Text(
                text = gear.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(
                    R.string.sporting_journey_gear_stats,
                    distanceText,
                    hoursText,
                    gear.workoutCount
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Commute & CO₂ avoided impact card (`160 g/km` car baseline, `REQ-SPT-007.3`, `ATT-9840`).
 */
@Composable
fun CommuteImpactCard(
    commute: SportingCommuteImpact,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {
    if (!commute.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()
    val distanceText = formatJourneyDistance(
        distanceKm = commute.totalDistanceKm,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    val co2Text = String.format(locale, "%,.1f", commute.co2AvoidedKg)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_commute_card"),
        shape = RoundedCornerShape(INSIGHT_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InsightCardHeader(
                icon = Icons.Default.Commute,
                iconTint = palette.explorerAccent,
                title = stringResource(R.string.sporting_journey_commute_title),
                pillLabel = stringResource(R.string.sporting_journey_commute_pill),
                pillColor = palette.explorerAccent
            )
            Text(
                text = stringResource(R.string.sporting_journey_commute_co2_val, co2Text),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    R.string.sporting_journey_commute_desc,
                    commute.commuteCount,
                    distanceText
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Categorized Climbs Conquered card (`HC`, `Cat 1–4`) with hardest climb spotlight and
 * workout drill-down (`REQ-SPT-007.4`, `ATT-9840`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClimbsConqueredCard(
    climbs: SportingClimbsSummary,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!climbs.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_climbs_card"),
        shape = RoundedCornerShape(INSIGHT_CARD_RADIUS_DP.dp),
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
                iconTint = palette.powerAccent,
                title = stringResource(R.string.sporting_journey_climbs_title),
                pillLabel = stringResource(
                    R.string.sporting_journey_climbs_total_pill,
                    climbs.totalCategorizedClimbs
                ),
                pillColor = palette.powerAccent
            )
            ClimbCategoryPillsRow(climbs = climbs, palette = palette)
            climbs.spotlightClimb?.let { spotlight ->
                ClimbSpotlightRow(
                    spotlight = spotlight,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClimbCategoryPillsRow(
    climbs: SportingClimbsSummary,
    palette: TTColor.SportingJourneyPalette
) {
    val entries = listOf(
        Triple(ClimbCategory.HC, climbs.hcCount, R.string.sporting_journey_climbs_cat_hc),
        Triple(ClimbCategory.CAT_1, climbs.cat1Count, R.string.sporting_journey_climbs_cat_1),
        Triple(ClimbCategory.CAT_2, climbs.cat2Count, R.string.sporting_journey_climbs_cat_2),
        Triple(ClimbCategory.CAT_3, climbs.cat3Count, R.string.sporting_journey_climbs_cat_3),
        Triple(ClimbCategory.CAT_4, climbs.cat4Count, R.string.sporting_journey_climbs_cat_4)
    ).filter { it.second > 0 }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        entries.forEach { (category, count, labelRes) ->
            val catColor = resolveClimbCategoryColor(category, palette)
            Surface(
                shape = RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp),
                color = catColor.copy(alpha = INSIGHT_PILL_BG_ALPHA),
                border = BorderStroke(1.dp, catColor)
            ) {
                Text(
                    text = "${stringResource(labelRes)} · $count",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = catColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ClimbSpotlightRow(
    spotlight: SportingClimbSpotlight,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    val distText = formatJourneyDistance(
        distanceKm = spotlight.distanceMeters / INSIGHT_METERS_PER_KM,
        decimals = 1,
        isImperial = isImperial,
        locale = locale
    )
    val gainText = formatJourneyElevation(
        elevationMeters = spotlight.elevationGainMeters.toInt(),
        isImperial = isImperial,
        locale = locale
    )
    val metaLine = stringResource(
        R.string.sporting_journey_climbs_spotlight_meta,
        distText,
        gainText,
        spotlight.avgGradePercent
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp))
            .clickable(enabled = spotlight.workoutId != null) { spotlight.workoutId?.let(onWorkoutClick) }
            .testTag("sporting_journey_climb_spotlight_row"),
        shape = RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ClimbSpotlightTextColumn(
                name = Climb.resolveDisplayTitle(
                    name = spotlight.name,
                    climbTitlePrefix = stringResource(R.string.climb_title),
                    formattedDistance = distText,
                    avgGradePercent = spotlight.avgGradePercent,
                    gradeFormatter = LocalMetricFormatter.current.grade,
                    locale = locale
                ),
                metaLine = metaLine,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            if (spotlight.workoutId != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ClimbSpotlightTextColumn(
    name: String,
    metaLine: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_climbs_spotlight_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = metaLine,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Outdoor Weather / Temperature Extremes card displaying coldest & hottest recorded sessions
 * formatted in `°C`/`°F` with workout click-through (`REQ-SPT-007.4`, `ATT-9840`).
 */
@Composable
fun WeatherExtremesCard(
    extremes: SportingTemperatureExtremes,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!extremes.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_weather_card"),
        shape = RoundedCornerShape(INSIGHT_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            InsightCardHeader(
                icon = Icons.Default.Thermostat,
                iconTint = palette.circadianAccent,
                title = stringResource(R.string.sporting_journey_weather_title),
                pillLabel = null,
                pillColor = palette.circadianAccent
            )
            extremes.coldest?.let { coldest ->
                TemperatureExtremeRow(
                    label = stringResource(R.string.sporting_journey_weather_coldest),
                    extreme = coldest,
                    icon = Icons.Default.AcUnit,
                    accentColor = palette.circadianAccent,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick,
                    testTag = "sporting_journey_weather_coldest_row"
                )
            }
            extremes.hottest?.let { hottest ->
                TemperatureExtremeRow(
                    label = stringResource(R.string.sporting_journey_weather_hottest),
                    extreme = hottest,
                    icon = Icons.Default.WbSunny,
                    accentColor = palette.biologicalAccent,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick,
                    testTag = "sporting_journey_weather_hottest_row"
                )
            }
        }
    }
}

@Composable
private fun TemperatureExtremeRow(
    label: String,
    extreme: SportingTemperatureExtreme,
    icon: ImageVector,
    accentColor: Color,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit,
    testTag: String
) {
    val tempFormatted = formatJourneyTemperature(extreme.tempCelsius, isImperial = isImperial, locale = locale)
    val subtitle = listOf(extreme.workoutName, extreme.dateFormatted)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp))
            .clickable { onWorkoutClick(extreme.workoutId) }
            .testTag(testTag),
        shape = RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TemperatureExtremeTrailing(tempFormatted = tempFormatted, accentColor = accentColor)
        }
    }
}

@Composable
private fun TemperatureExtremeTrailing(tempFormatted: String, accentColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = tempFormatted,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            softWrap = false
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun InsightCardHeader(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    pillLabel: String?,
    pillColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Heading
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (!pillLabel.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(INSIGHT_TILE_RADIUS_DP.dp),
                color = pillColor.copy(alpha = INSIGHT_PILL_BG_ALPHA)
            ) {
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = pillColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

internal fun formatJourneyTemperature(
    tempCelsius: Double,
    isImperial: Boolean,
    locale: Locale
): String {
    val value = if (isImperial) SportingJourneyCalculator.celsiusToFahrenheit(tempCelsius) else tempCelsius
    val unit = if (isImperial) "°F" else "°C"
    return "${String.format(locale, "%.1f", value)} $unit"
}

private fun resolveClimbCategoryColor(
    category: ClimbCategory,
    palette: TTColor.SportingJourneyPalette
): Color = when (category) {
    ClimbCategory.HC -> TTColor.ClimbCategoryHc
    ClimbCategory.CAT_1 -> TTColor.ClimbCategory1
    ClimbCategory.CAT_2 -> TTColor.ClimbCategory2
    ClimbCategory.CAT_3 -> palette.powerAccent
    ClimbCategory.CAT_4 -> TTColor.ClimbCategory4
    ClimbCategory.UNCATEGORIZED -> TTColor.ClimbCategoryUncategorized
}

private const val PREVIEW_INSIGHT_WEEKS = 18
private const val PREVIEW_INSIGHT_DAYS = 11
private const val PREVIEW_INSIGHT_CURR_WEEKS = 6
private const val PREVIEW_INSIGHT_CURR_DAYS = 3
private const val PREVIEW_INSIGHT_ACTIVE_DAYS = 420
private const val PREVIEW_INSIGHT_ACTIVE_WEEKS = 96
private const val PREVIEW_INSIGHT_GEAR_KM = 4_850.0
private const val PREVIEW_INSIGHT_GEAR_HOURS = 192.5
private const val PREVIEW_INSIGHT_GEAR_COUNT = 148
private const val PREVIEW_INSIGHT_COMMUTE_CNT = 42
private const val PREVIEW_INSIGHT_COMMUTE_KM = 630.0
private const val PREVIEW_INSIGHT_COMMUTE_CO2 = 100.8
private const val PREVIEW_INSIGHT_CLIMB_TOTAL = 7
private const val PREVIEW_INSIGHT_CLIMB_CAT1 = 2
private const val PREVIEW_INSIGHT_CLIMB_CAT2 = 4
private const val PREVIEW_INSIGHT_CLIMB_DIST_M = 12_400.0
private const val PREVIEW_INSIGHT_CLIMB_GAIN_M = 1_060.0
private const val PREVIEW_INSIGHT_CLIMB_GRADE = 8.5
private const val PREVIEW_INSIGHT_COLD_C = -4.2
private const val PREVIEW_INSIGHT_HOT_C = 34.8
private const val PREVIEW_INSIGHT_HOT_WORKOUT_ID = 3L

private fun previewInsightsClimbs(): SportingClimbsSummary = SportingClimbsSummary(
    totalCategorizedClimbs = PREVIEW_INSIGHT_CLIMB_TOTAL,
    hcCount = 1,
    cat1Count = PREVIEW_INSIGHT_CLIMB_CAT1,
    cat2Count = PREVIEW_INSIGHT_CLIMB_CAT2,
    spotlightClimb = SportingClimbSpotlight(
        name = "Col du Galibier",
        category = ClimbCategory.HC,
        distanceMeters = PREVIEW_INSIGHT_CLIMB_DIST_M,
        elevationGainMeters = PREVIEW_INSIGHT_CLIMB_GAIN_M,
        avgGradePercent = PREVIEW_INSIGHT_CLIMB_GRADE,
        workoutId = 1L
    )
)

@Composable
private fun PreviewInsightsContent(isImperial: Boolean) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConsistencyStreaksCard(
            streaks = SportingConsistencyStreaks(
                longestWeekStreak = PREVIEW_INSIGHT_WEEKS,
                longestDailyStreak = PREVIEW_INSIGHT_DAYS,
                currentWeekStreak = PREVIEW_INSIGHT_CURR_WEEKS,
                currentDailyStreak = PREVIEW_INSIGHT_CURR_DAYS,
                activeDaysCount = PREVIEW_INSIGHT_ACTIVE_DAYS,
                activeWeeksCount = PREVIEW_INSIGHT_ACTIVE_WEEKS
            )
        )
        GearCompanionCard(
            gear = SportingGearCompanion(
                equipmentId = 1L,
                name = "Canyon Grail CF",
                sportType = "BIKE",
                totalDistanceKm = PREVIEW_INSIGHT_GEAR_KM,
                totalActiveHours = PREVIEW_INSIGHT_GEAR_HOURS,
                workoutCount = PREVIEW_INSIGHT_GEAR_COUNT
            ),
            isImperial = isImperial
        )
        CommuteImpactCard(
            commute = SportingCommuteImpact(
                commuteCount = PREVIEW_INSIGHT_COMMUTE_CNT,
                totalDistanceKm = PREVIEW_INSIGHT_COMMUTE_KM,
                co2AvoidedKg = PREVIEW_INSIGHT_COMMUTE_CO2
            ),
            isImperial = isImperial
        )
        ClimbsConqueredCard(
            climbs = previewInsightsClimbs(),
            isImperial = isImperial,
            onWorkoutClick = {}
        )
        WeatherExtremesCard(
            extremes = SportingTemperatureExtremes(
                coldest = SportingTemperatureExtreme(PREVIEW_INSIGHT_COLD_C, 2L, "Frosty Ridge", "14 Jan 2026"),
                hottest = SportingTemperatureExtreme(
                    PREVIEW_INSIGHT_HOT_C,
                    PREVIEW_INSIGHT_HOT_WORKOUT_ID,
                    "Summer Valley",
                    "29 Jul 2025"
                )
            ),
            isImperial = isImperial,
            onWorkoutClick = {}
        )
    }
}

@Preview(name = "Insights Sections Light", showBackground = true, widthDp = 360)
@Composable
private fun InsightsSectionsLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        PreviewInsightsContent(isImperial = false)
    }
}

@Preview(name = "Insights Sections Dark", showBackground = true, widthDp = 360)
@Composable
private fun InsightsSectionsDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        PreviewInsightsContent(isImperial = false)
    }
}

@Preview(name = "Insights Sections AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun InsightsSectionsAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        PreviewInsightsContent(isImperial = true)
    }
}
