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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private const val YEAR_PILL_HEIGHT_DP = 34
private const val YEAR_PILL_RADIUS_DP = 10
private const val SPORT_SEGMENT_HEIGHT_DP = 36
private const val ACHIEVEMENT_GRID_COLUMNS = 4
private const val ACHIEVEMENT_TILE_HEIGHT_DP = 96
private const val CIRCADIAN_WINDOW_HOURS = 2
private const val HOURS_PER_DAY = 24
private const val PERCENT_MAX = 100
private const val PILL_BG_ALPHA = 0.14f
private const val LOCKED_TILE_ALPHA = 0.5f
private const val PASSPORT_SUBTITLE_ALPHA = 0.78f
private const val PASSPORT_RADIUS_DP = 16
private const val CARD_RADIUS_DP = 12
private const val BADGE_RADIUS_DP = 6
private const val DOW_SUNDAY = 0
private const val DOW_MONDAY = 1
private const val DOW_TUESDAY = 2
private const val DOW_WEDNESDAY = 3
private const val DOW_THURSDAY = 4
private const val DOW_FRIDAY = 5
private const val DOW_SATURDAY = 6

/**
 * Compact filter header pairing a single-row scrollable year pill strip with a Material 3
 * single-row [SingleChoiceSegmentedButtonRow] for sport selection (REQ-SPT-002, REQ-SPT-005).
 */
@Composable
fun SportingJourneyFilters(
    horizon: SportingHorizon,
    sportFilter: SportingSportFilter,
    availableYears: List<Int>,
    onSelectHorizon: (SportingHorizon) -> Unit,
    onSelectSport: (SportingSportFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        YearPillStrip(
            horizon = horizon,
            availableYears = availableYears,
            palette = palette,
            onSelectHorizon = onSelectHorizon
        )
        SportSegmentedControl(
            sportFilter = sportFilter,
            palette = palette,
            onSelectSport = onSelectSport
        )
    }
}

@Composable
private fun YearPillStrip(
    horizon: SportingHorizon,
    availableYears: List<Int>,
    palette: TTColor.SportingJourneyPalette,
    onSelectHorizon: (SportingHorizon) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_year_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all_time") {
            YearPill(
                label = stringResource(R.string.sporting_journey_horizon_all_time),
                selected = horizon is SportingHorizon.AllTime,
                palette = palette,
                onClick = { onSelectHorizon(SportingHorizon.AllTime) },
                modifier = Modifier.testTag("sporting_journey_year_all_time")
            )
        }
        items(items = availableYears, key = { it }) { yr ->
            YearPill(
                label = yr.toString(),
                selected = (horizon as? SportingHorizon.Year)?.year == yr,
                palette = palette,
                onClick = { onSelectHorizon(SportingHorizon.Year(yr)) },
                modifier = Modifier.testTag("sporting_journey_year_$yr")
            )
        }
    }
}

@Composable
private fun YearPill(
    label: String,
    selected: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (selected) palette.accentContainer else palette.cardSurface
    val contentColor = if (selected) palette.onAccentContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = if (selected) palette.accent else palette.cardBorder

    Surface(
        modifier = modifier
            .height(YEAR_PILL_HEIGHT_DP.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(YEAR_PILL_RADIUS_DP.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportSegmentedControl(
    sportFilter: SportingSportFilter,
    palette: TTColor.SportingJourneyPalette,
    onSelectSport: (SportingSportFilter) -> Unit
) {
    val options = listOf(
        SportingSportFilter.ALL to R.string.sporting_journey_sport_all,
        SportingSportFilter.CYCLING to R.string.sporting_journey_sport_cycling,
        SportingSportFilter.RUNNING to R.string.sporting_journey_sport_running
    )
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(SPORT_SEGMENT_HEIGHT_DP.dp)
            .testTag("sporting_journey_sport_switcher")
    ) {
        options.forEachIndexed { index, (option, labelRes) ->
            SegmentedButton(
                selected = sportFilter == option,
                onClick = { onSelectSport(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.accentContainer,
                    activeContentColor = palette.onAccentContainer,
                    activeBorderColor = palette.accent,
                    inactiveContainerColor = palette.cardSurface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    inactiveBorderColor = palette.cardBorder
                ),
                modifier = Modifier.testTag("sporting_journey_sport_${option.name.lowercase(Locale.ROOT)}")
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (sportFilter == option) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Evaluates whether the cycling crank-revolution Hidden Gem should be rendered (REQ-SPT-005).
 */
internal fun shouldShowCranksGem(
    gems: SportingHiddenGems,
    sportFilter: SportingSportFilter
): Boolean = sportFilter != SportingSportFilter.RUNNING &&
    gems.cadenceTrackedRidesCount > 0 &&
    gems.pedalRevolutions > 0L

/**
 * Evaluates whether the mechanical kWh Human Power Plant Hidden Gem should be rendered (REQ-SPT-005).
 */
internal fun shouldShowPowerGem(gems: SportingHiddenGems): Boolean =
    gems.powerTrackedWorkoutsCount > 0 && gems.mechanicalKwh > 0.0

/**
 * Section displaying conditional Hidden Gems discovered from offline telemetry (REQ-SPT-003, REQ-SPT-005).
 */
@Composable
fun HiddenGemsSection(
    gems: SportingHiddenGems,
    modifier: Modifier = Modifier,
    sportFilter: SportingSportFilter = SportingSportFilter.ALL,
    isImperial: Boolean = resolveIsImperial()
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HiddenGemsHeader(palette = palette)
        Text(
            text = stringResource(R.string.sporting_journey_hidden_gems_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (shouldShowCranksGem(gems, sportFilter)) {
            CranksGemCard(gems = gems, locale = locale, palette = palette)
        }
        if (shouldShowPowerGem(gems)) {
            PowerGemCard(gems = gems, isImperial = isImperial, locale = locale, palette = palette)
        }
        gems.mostActiveHourStart?.let { startHour ->
            CircadianGemCard(
                startHour = startHour,
                mostActiveDayOfWeek = gems.mostActiveDayOfWeek,
                locale = locale,
                palette = palette
            )
        }
        ExplorerRitualGemCard(gems = gems, palette = palette)
    }
}

@Composable
private fun HiddenGemsHeader(palette: TTColor.SportingJourneyPalette) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_hidden_gems_header),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(BADGE_RADIUS_DP.dp),
            color = palette.accentContainer
        ) {
            Text(
                text = stringResource(R.string.sporting_journey_hidden_gems_badge),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onAccentContainer,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun CranksGemCard(
    gems: SportingHiddenGems,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    GemCard(
        categoryTitle = stringResource(R.string.sporting_journey_gem_engine_title),
        pillLabel = stringResource(R.string.sporting_journey_gem_engine_pill),
        pillColor = palette.biologicalAccent,
        headline = stringResource(
            R.string.sporting_journey_gem_cranks_val,
            String.format(locale, "%,d", gems.pedalRevolutions)
        ),
        description = stringResource(
            R.string.sporting_journey_gem_cranks_desc,
            gems.cadenceTrackedRidesCount,
            String.format(locale, "%,d", gems.pedalRevolutions),
            String.format(locale, "%,d", gems.estimatedHeartbeats)
        ),
        palette = palette,
        modifier = Modifier.testTag("sporting_journey_gem_cranks")
    )
}

@Composable
private fun PowerGemCard(
    gems: SportingHiddenGems,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val ebikeRange = formatJourneyDistance(
        distanceKm = gems.ebikeKmEquivalent,
        decimals = 0,
        isImperial = isImperial,
        locale = locale
    )
    GemCard(
        categoryTitle = stringResource(R.string.sporting_journey_gem_power_title),
        pillLabel = stringResource(R.string.sporting_journey_gem_power_pill, gems.powerTrackedWorkoutsCount),
        pillColor = palette.powerAccent,
        headline = stringResource(R.string.sporting_journey_gem_kwh_val, gems.mechanicalKwh),
        description = stringResource(
            R.string.sporting_journey_gem_kwh_desc,
            String.format(locale, "%,.0f", gems.mechanicalKj),
            ebikeRange,
            gems.espressosEquivalent,
            gems.phoneChargesEquivalent
        ),
        palette = palette,
        modifier = Modifier.testTag("sporting_journey_gem_power")
    )
}

@Composable
private fun CircadianGemCard(
    startHour: Int,
    mostActiveDayOfWeek: Int?,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette
) {
    val endHour = (startHour + CIRCADIAN_WINDOW_HOURS) % HOURS_PER_DAY
    val dowName = remember(mostActiveDayOfWeek, locale) {
        resolveDayOfWeek(mostActiveDayOfWeek).getDisplayName(TextStyle.FULL, locale)
    }
    GemCard(
        categoryTitle = stringResource(R.string.sporting_journey_gem_circadian_title),
        pillLabel = stringResource(R.string.sporting_journey_gem_circadian_pill),
        pillColor = palette.circadianAccent,
        headline = stringResource(R.string.sporting_journey_gem_circadian_val, startHour, endHour),
        description = stringResource(R.string.sporting_journey_gem_circadian_desc, startHour, endHour, dowName),
        palette = palette,
        modifier = Modifier.testTag("sporting_journey_gem_circadian")
    )
}

@Composable
private fun ExplorerRitualGemCard(
    gems: SportingHiddenGems,
    palette: TTColor.SportingJourneyPalette
) {
    GemCard(
        categoryTitle = stringResource(R.string.sporting_journey_gem_explorer_title),
        pillLabel = stringResource(R.string.sporting_journey_gem_explorer_pill),
        pillColor = palette.explorerAccent,
        headline = stringResource(
            R.string.sporting_journey_gem_explorer_val,
            gems.ritualPercentage,
            PERCENT_MAX - gems.ritualPercentage
        ),
        description = stringResource(
            R.string.sporting_journey_gem_explorer_desc,
            gems.ritualWorkoutsCount,
            gems.recurringRoutesCount,
            gems.explorerWorkoutsCount
        ),
        palette = palette,
        modifier = Modifier.testTag("sporting_journey_gem_explorer")
    )
}

private fun resolveDayOfWeek(dow: Int?): DayOfWeek = when (dow) {
    DOW_SUNDAY -> DayOfWeek.SUNDAY
    DOW_MONDAY -> DayOfWeek.MONDAY
    DOW_TUESDAY -> DayOfWeek.TUESDAY
    DOW_WEDNESDAY -> DayOfWeek.WEDNESDAY
    DOW_THURSDAY -> DayOfWeek.THURSDAY
    DOW_FRIDAY -> DayOfWeek.FRIDAY
    DOW_SATURDAY -> DayOfWeek.SATURDAY
    else -> DayOfWeek.FRIDAY
}

@Composable
private fun GemCard(
    categoryTitle: String,
    pillLabel: String,
    pillColor: Color,
    headline: String,
    description: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = categoryTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = pillColor,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(BADGE_RADIUS_DP.dp),
                    color = pillColor.copy(alpha = PILL_BG_ALPHA)
                ) {
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = pillColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Section presenting Signature Milestones with click-through navigation (REQ-SPT-003, REQ-SPT-005).
 */
@Composable
fun MilestonesSection(
    milestones: List<SportingMilestone>,
    onMilestoneClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.sporting_journey_milestones_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sporting_journey_milestones_hint),
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        milestones.forEach { item ->
            MilestoneRow(item = item, palette = palette, onMilestoneClick = onMilestoneClick)
        }
    }
}

@Composable
private fun MilestoneRow(
    item: SportingMilestone,
    palette: TTColor.SportingJourneyPalette,
    onMilestoneClick: (Long) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = item.workoutId != null) { item.workoutId?.let(onMilestoneClick) },
        shape = RoundedCornerShape(CARD_RADIUS_DP.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MilestoneLeadingInfo(item = item, palette = palette, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            MilestoneTrailingValue(item = item, palette = palette)
        }
    }
}

@Composable
private fun MilestoneLeadingInfo(
    item: SportingMilestone,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = palette.accentContainer,
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = resolveMilestoneIcon(item.id),
                    contentDescription = null,
                    tint = palette.onAccentContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MilestoneTrailingValue(
    item: SportingMilestone,
    palette: TTColor.SportingJourneyPalette
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = item.value,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = palette.accent,
            maxLines = 1,
            softWrap = false
        )
        if (item.workoutId != null) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun resolveMilestoneIcon(id: String): ImageVector = when (id) {
    "first_workout" -> Icons.Default.History
    "longest_workout" -> Icons.Default.Timer
    "highest_climb" -> Icons.Default.Terrain
    "busiest_month" -> Icons.Default.DateRange
    else -> Icons.Default.Star
}

/**
 * Section displaying the Achievement Room with uniform 4-column grid (REQ-SPT-003, REQ-SPT-005).
 */
@Composable
fun AchievementRoomSection(
    achievements: List<SportingAchievement>,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    var selectedBadge by remember(achievements) {
        mutableStateOf(achievements.firstOrNull { it.isUnlocked } ?: achievements.firstOrNull())
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AchievementRoomHeader(achievements = achievements, palette = palette)
        AchievementBadgeGrid(
            achievements = achievements,
            selectedBadgeId = selectedBadge?.id,
            palette = palette,
            onSelectBadge = { selectedBadge = it }
        )
        selectedBadge?.let { badge ->
            AchievementStoryCard(badge = badge, palette = palette, onWorkoutClick = onWorkoutClick)
        }
    }
}

@Composable
private fun AchievementRoomHeader(
    achievements: List<SportingAchievement>,
    palette: TTColor.SportingJourneyPalette
) {
    val unlockedCount = achievements.count { it.isUnlocked }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_achievements_header"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_achievements_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.sporting_journey_achievements_count, unlockedCount, achievements.size),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.accent
        )
        Text(
            text = stringResource(R.string.sporting_journey_achievements_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AchievementBadgeGrid(
    achievements: List<SportingAchievement>,
    selectedBadgeId: String?,
    palette: TTColor.SportingJourneyPalette,
    onSelectBadge: (SportingAchievement) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        achievements.chunked(ACHIEVEMENT_GRID_COLUMNS).forEach { rowBadges ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowBadges.forEach { badge ->
                    AchievementBadgeTile(
                        badge = badge,
                        isSelected = selectedBadgeId == badge.id,
                        palette = palette,
                        onClick = { onSelectBadge(badge) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(ACHIEVEMENT_GRID_COLUMNS - rowBadges.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AchievementBadgeTile(
    badge: SportingAchievement,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when {
        badge.isUnlocked && isSelected -> palette.accentContainer
        badge.isUnlocked -> palette.cardSurface
        else -> palette.statSurface.copy(alpha = LOCKED_TILE_ALPHA)
    }
    val borderColor = when {
        isSelected -> palette.accent
        badge.isUnlocked -> palette.cardBorder
        else -> palette.cardBorder.copy(alpha = LOCKED_TILE_ALPHA)
    }
    Surface(
        modifier = modifier
            .height(ACHIEVEMENT_TILE_HEIGHT_DP.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(CARD_RADIUS_DP.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (badge.isUnlocked) resolveBadgeIcon(badge.id) else Icons.Default.Lock,
                contentDescription = null,
                tint = if (badge.isUnlocked) palette.accent else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = badge.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = if (badge.isUnlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = badge.subtitle,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = if (badge.isUnlocked) palette.accent else MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun AchievementStoryCard(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = badge.workoutId != null) { badge.workoutId?.let(onWorkoutClick) },
        shape = RoundedCornerShape(CARD_RADIUS_DP.dp),
        color = palette.accentContainer,
        border = BorderStroke(1.dp, palette.accent)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = badge.storyTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.onAccentContainer
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = badge.storyText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.onAccentContainer
            )
        }
    }
}

private fun resolveBadgeIcon(id: String): ImageVector = when (id) {
    "century_rider" -> Icons.AutoMirrored.Filled.DirectionsBike
    "everest_club" -> Icons.Default.Terrain
    "dawn_patrol" -> Icons.Default.WbSunny
    "million_cranks" -> Icons.Default.Repeat
    "pioneer_athlete" -> Icons.Default.EmojiEvents
    "local_legend" -> Icons.Default.Place
    "human_power_plant", "human_powerplant" -> Icons.Default.Bolt
    "half_way_world", "halfway_world" -> Icons.Default.Public
    else -> Icons.Default.Star
}

/**
 * Shareable Athlete Passport Card with native [android.content.Intent.ACTION_SEND] dispatch (REQ-SPT-004).
 */
@Composable
fun AthletePassportShareCard(
    data: SportingJourneyData,
    tier: SupporterTier,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val unlockedCount = data.achievements.count { it.isUnlocked }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_passport_card"),
        shape = RoundedCornerShape(PASSPORT_RADIUS_DP.dp),
        border = BorderStroke(1.dp, TTColor.VaultCardBorder),
        colors = CardDefaults.cardColors(containerColor = TTColor.VaultPassportBgStart)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(TTColor.VaultPassportBgStart, TTColor.VaultPassportBgEnd))
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AthletePassportHeader(
                tier = tier,
                unlockedCount = unlockedCount,
                totalAchievements = data.achievements.size,
                locale = locale
            )
            Button(
                onClick = onShareClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sporting_journey_passport_share_button"),
                shape = RoundedCornerShape(YEAR_PILL_RADIUS_DP.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TTColor.VaultAmber,
                    contentColor = TTColor.VaultPassportBgStart
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.sporting_journey_share_card),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("sporting_journey_passport_share_label")
                )
            }
        }
    }
}

@Composable
private fun AthletePassportHeader(
    tier: SupporterTier,
    unlockedCount: Int,
    totalAchievements: Int,
    locale: Locale
) {
    val emblemRes = resolveSupporterEmblemRes(tier)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (emblemRes != null) {
            Icon(
                painter = painterResource(emblemRes),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(32.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = null,
                tint = TTColor.VaultAmber,
                modifier = Modifier.size(28.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.sporting_journey_share_title).uppercase(locale),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = TTColor.VaultAmber
            )
            Text(
                text = stringResource(R.string.sporting_journey_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TTColor.VaultPassportOnBg
            )
            if (totalAchievements > 0) {
                Text(
                    text = stringResource(
                        R.string.sporting_journey_achievements_count,
                        unlockedCount,
                        totalAchievements
                    ).replace(" / ", "\u00A0/\u00A0"),
                    style = MaterialTheme.typography.bodySmall,
                    color = TTColor.VaultPassportOnBg.copy(alpha = PASSPORT_SUBTITLE_ALPHA)
                )
            }
        }
    }
}
