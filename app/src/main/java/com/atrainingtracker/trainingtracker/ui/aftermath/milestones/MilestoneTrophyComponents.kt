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

@file:Suppress("MatchingDeclarationName")

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsDisplayStrip
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

private const val HOF_COUNT_COL_WEIGHT = 1.02f
private const val HOF_DISTANCE_COL_WEIGHT = 0.98f
private const val HOF_TIME_COL_WEIGHT = 1.0f

private data class HallOfFameThemeColors(
    val container: Color,
    val content: Color,
    val accent: Color
)

@Composable
private fun resolveHallOfFameThemeColors(isRace: Boolean): HallOfFameThemeColors {
    val journeyPalette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val epicColors = TTColor.epicBadgeColors()
    return if (isRace) {
        HallOfFameThemeColors(
            container = journeyPalette.accentContainer,
            content = journeyPalette.onAccentContainer,
            accent = journeyPalette.accent
        )
    } else {
        HallOfFameThemeColors(
            container = epicColors.container,
            content = epicColors.onContainer,
            accent = epicColors.accent
        )
    }
}

/**
 * Celebratory Hall-of-Fame aggregate summary card displayed at the top of each milestone tab
 * (`REQ-REV-019.3.1`, `REQ-REV-019.5.2`, `ATT-9023`, `ATT-10737`).
 *
 * Harmonizes Races on the aTrainingTracker Blue brand palette (`TTColor.resolveSportingJourneyPalette`)
 * and Epics on warm gold/amber (`TTColor.epicBadgeColors()`) across Light, Dark, and AMOLED themes
 * with zero inline hex literals. Omits misleading near-zero `Ascent` on Races when most races are
 * standalone entries lacking elevation, surfacing compact discipline breakdown chips instead.
 */
@Composable
fun MilestoneHallOfFameCard(
    tab: MilestoneTab,
    stats: MilestoneAggregateStats,
    modifier: Modifier = Modifier,
    officialStats: RaceHallOfFameOfficialStats = RaceHallOfFameOfficialStats(),
    disciplineBreakdown: List<RaceDisciplineBreakdownItem> = emptyList(),
    activeSportFilter: RaceSportType? = null
) {
    val isRace = tab == MilestoneTab.RACES
    val colors = resolveHallOfFameThemeColors(isRace)
    val baseTitle = stringResource(
        if (isRace) R.string.milestones_races_hall_of_fame else R.string.milestones_epics_hall_of_fame
    )
    val headerTitle = if (isRace && activeSportFilter != null) {
        "$baseTitle · ${stringResource(activeSportFilter.labelRes)}"
    } else {
        baseTitle
    }
    val tag = if (isRace) MilestoneTestTags.RACES_HALL_OF_FAME else MilestoneTestTags.EPICS_HALL_OF_FAME

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = colors.container,
        contentColor = colors.content,
        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.35f)),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HallOfFameHeaderRow(
                title = headerTitle,
                icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome,
                colors = colors
            )
            HorizontalDivider(color = colors.accent.copy(alpha = 0.22f))
            HallOfFameMetricsSection(
                isRace = isRace,
                stats = stats,
                contentColor = colors.content
            )
            if (isRace && disciplineBreakdown.isNotEmpty()) {
                HallOfFameDisciplineBreakdownRow(
                    items = disciplineBreakdown,
                    contentColor = colors.content,
                    accentColor = colors.accent
                )
            }
            if (isRace && officialStats.hasPlacementHighlights) {
                HorizontalDivider(color = colors.accent.copy(alpha = 0.22f))
                HallOfFameOfficialHighlightsRow(
                    officialStats = officialStats,
                    accentColor = colors.accent
                )
            }
        }
    }
}

@Composable
private fun HallOfFameHeaderRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    colors: HallOfFameThemeColors
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HallOfFameMetricsSection(
    isRace: Boolean,
    stats: MilestoneAggregateStats,
    contentColor: Color
) {
    val countLabel = stringResource(if (isRace) R.string.milestones_tab_races else R.string.epic)
    val showAscent = !isRace || shouldShowRaceHallOfFameAscent(stats)
    if (showAscent) {
        HallOfFameMetricsGridWithAscent(countLabel, stats, contentColor)
    } else {
        HallOfFameMetricsCompactRow(countLabel, stats, contentColor)
    }
}

@Composable
private fun HallOfFameMetricsGridWithAscent(
    countLabel: String,
    stats: MilestoneAggregateStats,
    contentColor: Color
) {
    val formatters = LocalMetricFormatter.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HallOfFameStatCell(
            label = countLabel,
            value = stats.workoutCount.toString(),
            contentColor = contentColor,
            modifier = Modifier.weight(1f)
        )
        HallOfFameStatCell(
            label = stringResource(R.string.distance),
            value = formatters.distance.format_with_units(stats.totalDistanceMeters),
            contentColor = contentColor,
            modifier = Modifier.weight(1f)
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HallOfFameStatCell(
            label = stringResource(R.string.ascent_short),
            value = formatters.altitude.format_with_units(stats.totalAscentMeters),
            contentColor = contentColor,
            modifier = Modifier
                .weight(1f)
                .testTag(MilestoneTestTags.RACES_HALL_OF_FAME_ASCENT)
        )
        HallOfFameStatCell(
            label = stringResource(R.string.time_active),
            value = formatters.time.format(stats.totalActiveTimeSec),
            contentColor = contentColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HallOfFameMetricsCompactRow(
    countLabel: String,
    stats: MilestoneAggregateStats,
    contentColor: Color
) {
    val formatters = LocalMetricFormatter.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HallOfFameStatCell(
            label = countLabel,
            value = stats.workoutCount.toString(),
            contentColor = contentColor,
            modifier = Modifier.weight(HOF_COUNT_COL_WEIGHT)
        )
        HallOfFameStatCell(
            label = stringResource(R.string.distance),
            value = formatters.distance.format_with_units(stats.totalDistanceMeters),
            contentColor = contentColor,
            modifier = Modifier.weight(HOF_DISTANCE_COL_WEIGHT)
        )
        HallOfFameStatCell(
            label = stringResource(R.string.time_active),
            value = formatters.time.format(stats.totalActiveTimeSec),
            contentColor = contentColor,
            modifier = Modifier.weight(HOF_TIME_COL_WEIGHT)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HallOfFameDisciplineBreakdownRow(
    items: List<RaceDisciplineBreakdownItem>,
    contentColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.RACES_HALL_OF_FAME_DISCIPLINE_CHIPS),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            val label = stringResource(
                R.string.race_hof_discipline_count_format,
                item.count,
                stringResource(item.labelRes)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                border = BorderStroke(0.5.dp, accentColor.copy(alpha = 0.28f)),
                modifier = Modifier
                    .semantics(mergeDescendants = true) {}
                    .testTag(MilestoneTestTags.disciplineChip(item.key))
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HallOfFameOfficialHighlightsRow(
    officialStats: RaceHallOfFameOfficialStats,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val podiumGold = TTColor.podiumBadgeColors(place = 1)
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.RACES_HALL_OF_FAME_OFFICIAL_HIGHLIGHTS),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        if (officialStats.podiumCount > 0 && podiumGold != null) {
            HallOfFameHighlightPill(
                icon = Icons.Filled.EmojiEvents,
                text = stringResource(R.string.milestones_hof_podiums, officialStats.podiumCount),
                containerColor = podiumGold.container,
                contentColor = podiumGold.onContainer,
                accentColor = podiumGold.accent,
                fontWeight = FontWeight.Bold,
                tag = MilestoneTestTags.RACES_HALL_OF_FAME_PODIUMS
            )
        }
        if (officialStats.topTenPercentCount > 0) {
            HallOfFameHighlightPill(
                icon = Icons.Filled.Star,
                text = stringResource(R.string.milestones_hof_top_ten_pct, officialStats.topTenPercentCount),
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                accentColor = accentColor,
                fontWeight = FontWeight.SemiBold,
                tag = MilestoneTestTags.RACES_HALL_OF_FAME_TOP_TEN
            )
        }
    }
}

@Composable
private fun HallOfFameHighlightPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    fontWeight: FontWeight,
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.55f)),
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HallOfFameStatCell(
    label: String,
    value: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = TTAlpha.Medium),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact populated sport filter chip bar rendered in **Races -> List** (`REQ-REV-026.3.1`,
 * `Design Guidelines §1.2`, `ATT-10737`).
 */
@Composable
fun RaceListSportFilterRow(
    availableSports: List<RaceSportType>,
    selectedSport: RaceSportType?,
    onSelectSport: (RaceSportType?) -> Unit,
    modifier: Modifier = Modifier
) {
    if (availableSports.size < 2) return
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.RACES_LIST_SPORT_FILTER_ROW),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "sport_filter_all") {
            FilterChip(
                selected = selectedSport == null,
                onClick = { onSelectSport(null) },
                label = {
                    Text(
                        text = stringResource(R.string.race_list_filter_all),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = chipColors,
                modifier = Modifier.testTag(MilestoneTestTags.RACES_LIST_SPORT_FILTER_ALL)
            )
        }
        items(items = availableSports, key = { it.storageKey }) { sport ->
            FilterChip(
                selected = selectedSport == sport,
                onClick = { onSelectSport(sport) },
                label = {
                    Text(
                        text = stringResource(sport.labelRes),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = chipColors,
                modifier = Modifier.testTag(MilestoneTestTags.listSportFilterChip(sport))
            )
        }
    }
}

/**
 * Clean chronological year section divider header in **Races -> List** (`REQ-REV-026.3.1`,
 * `ATT-10737`).
 */
@Composable
fun RaceYearDividerHeader(
    year: Int?,
    raceCount: Int,
    modifier: Modifier = Modifier
) {
    val label = year?.toString() ?: "--"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .testTag(MilestoneTestTags.yearHeader(year)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "· $raceCount",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}

/**
 * Trophy-grade Official Race Result block rendered directly inside Race showcase and standalone
 * cards without nested box-in-a-box clutter (`REQ-REV-019.5.1`, `REQ-REV-027.3.1`, `ATT-10737`).
 *
 * Promotes Official Finish Time to a bold tabular-numeral (`tnum`) `titleLarge` hero alongside
 * compact official distance, optional bib metadata, structured Triathlon split strip, and
 * `#1–#3` podium-accented placement pills.
 */
@Composable
internal fun MilestoneOfficialResultStrip(
    workoutId: Long,
    raceResult: RaceResult,
    modifier: Modifier = Modifier
) {
    val distanceLabel = resolveOfficialDistanceLabel(raceResult)
    val officialTimeText = raceResult.officialTimeMs
        ?.takeIf { it > 0L }
        ?.let { RaceResultFormatting.formatOfficialTime(it) }
    val bib = raceResult.bibNumber?.trim()?.takeIf { it.isNotEmpty() }
    val hasHeadlineRow = distanceLabel != null || officialTimeText != null || bib != null
    val hasPlacementRow = hasAnyOfficialPlacement(raceResult)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.officialResultStrip(workoutId)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasHeadlineRow) {
            OfficialResultHeroRow(
                workoutId = workoutId,
                officialTimeText = officialTimeText,
                distanceLabel = distanceLabel,
                bib = bib
            )
        }
        raceResult.triathlonSplits?.takeIf { it.hasAnySplit() }?.let { splits ->
            TriathlonSplitsDisplayStrip(splits = splits)
        }
        if (hasPlacementRow) {
            OfficialResultPlacementsRow(
                workoutId = workoutId,
                raceResult = raceResult
            )
        }
    }
}

@Composable
private fun resolveOfficialDistanceLabel(raceResult: RaceResult): String? {
    val formatters = LocalMetricFormatter.current
    val preset = RaceDistancePreset.fromCategoryKey(raceResult.distanceCategory)
    val officialDistanceM = raceResult.officialDistanceM
    return when {
        preset != null && preset != RaceDistancePreset.PRESET_CUSTOM -> stringResource(preset.labelRes)
        officialDistanceM != null && officialDistanceM.isFinite() && officialDistanceM > 0.0 ->
            formatters.distance.format_with_units(officialDistanceM)
        else -> null
    }
}

private fun hasAnyOfficialPlacement(raceResult: RaceResult): Boolean =
    (raceResult.placeOverall ?: 0) > 0 ||
        (raceResult.placeAgeGroup ?: 0) > 0 ||
        (raceResult.placeGender ?: 0) > 0

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfficialResultHeroRow(
    workoutId: Long,
    officialTimeText: String?,
    distanceLabel: String?,
    bib: String?
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        if (officialTimeText != null) {
            Text(
                text = officialTimeText,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(MilestoneTestTags.officialTime(workoutId))
            )
        }
        if (distanceLabel != null) {
            OfficialDistanceTag(workoutId = workoutId, label = distanceLabel)
        }
        if (bib != null) {
            Text(
                text = stringResource(R.string.race_result_bib_badge, bib),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .semantics(mergeDescendants = true) {}
                    .testTag(MilestoneTestTags.bibBadge(workoutId))
            )
        }
    }
}

@Composable
private fun OfficialDistanceTag(workoutId: Long, label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .testTag(MilestoneTestTags.officialDistanceBadge(workoutId))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfficialResultPlacementsRow(
    workoutId: Long,
    raceResult: RaceResult
) {
    val placeOverall = raceResult.placeOverall?.takeIf { it > 0 }
    val placeAg = raceResult.placeAgeGroup?.takeIf { it > 0 }
    val placeGender = raceResult.placeGender?.takeIf { it > 0 }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        if (placeOverall != null) {
            MilestonePlacementPill(
                text = formatOverallPlacementPillText(placeOverall, raceResult.totalFinishers),
                place = placeOverall,
                tag = MilestoneTestTags.overallPlacementBadge(workoutId)
            )
        }
        if (placeAg != null) {
            val agCategory = raceResult.ageGroup?.trim()?.takeIf { it.isNotEmpty() }
                ?: stringResource(R.string.race_result_age_group_fallback)
            MilestonePlacementPill(
                text = stringResource(R.string.race_result_placement_only, placeAg, agCategory),
                place = placeAg,
                tag = MilestoneTestTags.ageGroupPlacementBadge(workoutId)
            )
        }
        if (placeGender != null) {
            MilestonePlacementPill(
                text = stringResource(
                    R.string.race_result_placement_only,
                    placeGender,
                    stringResource(R.string.race_result_gender_category)
                ),
                place = placeGender,
                tag = MilestoneTestTags.genderPlacementBadge(workoutId)
            )
        }
    }
}

@Composable
private fun formatOverallPlacementPillText(placeOverall: Int, totalFinishers: Int?): String {
    val validTotal = totalFinishers?.takeIf { it >= placeOverall }
    val pct = validTotal?.let { RaceResultFormatting.formatTopPercentile(placeOverall, it) }
    return if (validTotal != null && pct != null) {
        stringResource(
            R.string.milestones_official_rank_total_pct,
            formatMilestoneInteger(placeOverall),
            formatMilestoneInteger(validTotal),
            pct
        )
    } else {
        stringResource(
            R.string.race_result_placement_only,
            placeOverall,
            stringResource(R.string.race_result_overall_category)
        )
    }
}

@Composable
private fun MilestonePlacementPill(
    text: String,
    place: Int,
    tag: String,
    modifier: Modifier = Modifier
) {
    val podiumColors = TTColor.podiumBadgeColors(place)
    val containerColor = podiumColors?.container ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = podiumColors?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant
    val border = podiumColors?.let { BorderStroke(0.75.dp, it.accent.copy(alpha = 0.65f)) }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (podiumColors != null) {
                Icon(
                    imageVector = Icons.Filled.EmojiEvents,
                    contentDescription = null,
                    tint = podiumColors.accent,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (podiumColors != null) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Lightweight muted notes/story excerpt integrated cleanly into a milestone card without a nested
 * bordered container box (`REQ-REV-019.3.1`, `REQ-REV-026.3.2`, `ATT-10737`).
 */
@Composable
internal fun MilestoneStoryCallout(
    storyText: String,
    @Suppress("UNUSED_PARAMETER") accentColor: Color = Color.Unspecified,
    maxLines: Int = 3,
    modifier: Modifier = Modifier
) {
    val notesA11yLabel = stringResource(R.string.milestones_notes_label)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.WORKOUT_NOTES),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Text(
            text = storyText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { contentDescription = "$notesA11yLabel: $storyText" }
        )
    }
}

@Preview(name = "Trophy Components Light", showBackground = true)
@Preview(name = "Trophy Components Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewMilestoneTrophyComponents() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MilestoneTrophyPreviewBody()
        }
    }
}

@Preview(name = "Trophy Components AMOLED", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewMilestoneTrophyComponentsAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MilestoneTrophyPreviewBody()
        }
    }
}

@Suppress("MagicNumber")
@Composable
private fun MilestoneTrophyPreviewBody() {
    val sampleTriResult = RaceResult(
        id = 12L,
        workoutId = null,
        bSport = RaceSportType.TRIATHLON.storageKey,
        raceDate = "2014-07-06",
        eventName = "Challenge Roth",
        distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
        officialDistanceM = 226_000.0,
        officialTimeMs = 37_215_000L,
        placeOverall = 412,
        totalFinishers = 3_400,
        ageGroup = "M35",
        placeAgeGroup = 3,
        bibNumber = "841",
        triathlonSplits = TriathlonSplits(
            swimTimeMs = 3_720_000L,
            t1TimeMs = 190_000L,
            bikeTimeMs = 19_800_000L,
            t2TimeMs = 165_000L,
            runTimeMs = 13_340_000L
        )
    )
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MilestoneHallOfFameCard(
            tab = MilestoneTab.RACES,
            stats = MilestoneAggregateStats(
                workoutCount = 35,
                totalDistanceMeters = 1_420_000.0,
                totalAscentMeters = 921L,
                totalActiveTimeSec = 264_000L,
                entriesWithAscentCount = 5
            ),
            disciplineBreakdown = listOf(
                RaceDisciplineBreakdownItem("run_hm", R.string.race_history_dist_half_marathon, 16),
                RaceDisciplineBreakdownItem("triathlon", R.string.race_history_sport_triathlon, 11),
                RaceDisciplineBreakdownItem("run_marathon", R.string.race_history_dist_marathon, 8)
            )
        )
        RaceListSportFilterRow(
            availableSports = listOf(RaceSportType.RUN, RaceSportType.TRIATHLON),
            selectedSport = null,
            onSelectSport = {}
        )
        RaceYearDividerHeader(year = 2014, raceCount = 4)
        MilestoneOfficialResultStrip(workoutId = -12L, raceResult = sampleTriResult)
        MilestoneStoryCallout(storyText = "Unforgettable crowd energy up Solarer Berg.")
    }
}
