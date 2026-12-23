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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.helpers.PhotoTrackOverlayComposer
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutPathPreviewMap
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.roundToInt

private val SHOWCASE_PHOTO_THUMBNAIL_DP = 80.dp
private const val SHOWCASE_PHOTO_MIN_DECODE_PX = 192
private const val SHOWCASE_PHOTO_MAX_DECODE_PX = 320

/**
 * Celebratory Hall-of-Fame aggregate summary card displayed at the top of each milestone tab
 * (`REQ-REV-019.3`, `ATT-9023`).
 *
 * Uses competition Royal Blue (`tertiaryContainer` / `tertiary`) for [MilestoneTab.RACES] and
 * warm gold/amber (`TTColor.epicBadgeColors()`) for [MilestoneTab.EPICS], ensuring Light, Dark,
 * and AMOLED parity with zero inline hex literals.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MilestoneHallOfFameCard(
    tab: MilestoneTab,
    stats: MilestoneAggregateStats,
    modifier: Modifier = Modifier,
    officialStats: RaceHallOfFameOfficialStats = RaceHallOfFameOfficialStats()
) {
    val formatters = LocalMetricFormatter.current
    val isRace = tab == MilestoneTab.RACES
    val epicColors = TTColor.epicBadgeColors()

    val containerColor = if (isRace) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        epicColors.container
    }
    val contentColor = if (isRace) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        epicColors.onContainer
    }
    val accentColor = if (isRace) {
        MaterialTheme.colorScheme.tertiary
    } else {
        epicColors.accent
    }
    val headerTitle = stringResource(
        if (isRace) R.string.milestones_races_hall_of_fame else R.string.milestones_epics_hall_of_fame
    )
    val countLabel = stringResource(
        if (isRace) R.string.milestones_tab_races else R.string.epic
    )
    val icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome
    val tag = if (isRace) MilestoneTestTags.RACES_HALL_OF_FAME else MilestoneTestTags.EPICS_HALL_OF_FAME

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = accentColor.copy(alpha = 0.25f))

            // Two balanced 2-column rows so long German labels never wrap mid-word (Design Guidelines §5.20)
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
                    modifier = Modifier.weight(1f)
                )
                HallOfFameStatCell(
                    label = stringResource(R.string.time_active),
                    value = formatters.time.format(stats.totalActiveTimeSec),
                    contentColor = contentColor,
                    modifier = Modifier.weight(1f)
                )
            }

            if (isRace && officialStats.hasPlacementHighlights) {
                HorizontalDivider(color = accentColor.copy(alpha = 0.25f))
                HallOfFameOfficialHighlightsRow(
                    officialStats = officialStats,
                    accentColor = accentColor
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
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Resolved header presentation for [MilestoneWorkoutCard] (`REQ-REV-019.3.1`, `REQ-REV-027.3.1`,
 * `ATT-10736`).
 */
internal data class ResolvedMilestoneCardHeader(
    val title: String,
    @param:DrawableRes val sportIconResId: Int,
    @param:StringRes val sportLabelRes: Int?,
    val fallbackSportName: String
)

/**
 * Resolves card title, sport icon, and sport label for a linked [workout] on [MilestoneWorkoutCard]
 * (`REQ-REV-019.3.1`, `REQ-REV-027.3.1`, `ATT-10736`).
 *
 * When rendered on [MilestoneTab.RACES] with an attached [raceResult], prefers non-blank
 * [RaceResult.eventName] as the card title and [RaceSportType.fromStorageKey] for the sport icon
 * and label whenever [RaceResult.bSport] is non-blank (e.g. a recorded Bike split linked to a
 * Triathlon `RaceResult` displays the Triathlon icon, `"Triathlon"` label, and official event name).
 * Leaves Epics and unlinked workouts unchanged.
 */
internal fun resolveLinkedRaceHeader(
    workout: WorkoutData,
    raceResult: RaceResult?,
    isRaceTab: Boolean
): ResolvedMilestoneCardHeader {
    val activeResult = raceResult?.takeIf { isRaceTab }
    val resolvedTitle = activeResult?.eventName?.trim()?.takeIf { it.isNotEmpty() }
        ?: workout.workoutName
    val resolvedRaceSport = activeResult?.bSport?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        RaceSportType.fromStorageKey(raw, fallback = workout.bSportType)
    }
    return ResolvedMilestoneCardHeader(
        title = resolvedTitle,
        sportIconResId = resolvedRaceSport?.iconResId ?: workout.bSportType.iconResId,
        sportLabelRes = resolvedRaceSport?.labelRes,
        fallbackSportName = workout.sportName
    )
}

/**
 * Prominent celebratory workout showcase card for [MilestoneTab.RACES] and [MilestoneTab.EPICS]
 * (`REQ-REV-019.3`, `ATT-9023`).
 *
 * Highlights route preview ([WorkoutPathPreviewMap]), headline telemetry differentiated by tab
 * (competition pace/speed/time/NP for Races vs. distance/ascent/time for Epics), distinction badges,
 * and prominent workout notes/story callout. Tapping the card or map drills into full Workout Details.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MilestoneWorkoutCard(
    workout: WorkoutData,
    tab: MilestoneTab,
    isPlayServiceAvailable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    raceResult: RaceResult? = null,
    photos: List<WorkoutPhotoEntry> = emptyList()
) {
    val isRaceTab = tab == MilestoneTab.RACES
    val epicColors = TTColor.epicBadgeColors()
    val accentColor = if (isRaceTab) {
        MaterialTheme.colorScheme.tertiary
    } else {
        epicColors.accent
    }
    val storyText = resolveMilestoneStoryText(workout)
    val displayableRaceResult = raceResult?.takeIf { isRaceTab && it.hasShowcaseDisplayableResult() }
    val resolvedHeader = resolveLinkedRaceHeader(
        workout = workout,
        raceResult = raceResult,
        isRaceTab = isRaceTab
    )
    val headerSportLabel = resolvedHeader.sportLabelRes?.let { stringResource(it) }
        ?: resolvedHeader.fallbackSportName

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.workoutCard(workout.id))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Transparent)
        ) {
            // Subtle top accent bar differentiating Competition (Royal Blue) vs Adventure (Gold/Amber)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(accentColor)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Header: Sport icon + Title + Date/Sport metadata + Distinction badges
                MilestoneWorkoutCardHeader(
                    workout = workout,
                    resolvedHeader = resolvedHeader,
                    headerSportLabel = headerSportLabel
                )

                // 2. Official Race Result Strip (strictly on Races tab when a displayable RaceResult exists)
                if (displayableRaceResult != null) {
                    MilestoneOfficialResultStrip(
                        workoutId = workout.id,
                        raceResult = displayableRaceResult
                    )
                }

                // 3. Route / Map Preview (when GPS polyline is present and Play Services are available)
                if (isPlayServiceAvailable && workout.mapPolyline.isNotBlank()) {
                    val startTitle = workout.startLocationName?.takeIf { it.isNotBlank() }?.let {
                        "${stringResource(R.string.Start)}: $it"
                    }
                    val endTitle = workout.endLocationName?.takeIf { it.isNotBlank() }?.let {
                        "${stringResource(R.string.Stop)}: $it"
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .testTag(MilestoneTestTags.WORKOUT_MAP_PREVIEW)
                    ) {
                        WorkoutPathPreviewMap(
                            workoutData = workout,
                            startTitle = startTitle,
                            endTitle = endTitle,
                            modifier = Modifier.matchParentSize(),
                            onMapClick = onClick
                        )
                    }
                }

                // 4. Headline Telemetry Metrics differentiated for Races vs. Epics
                if (isRaceTab) {
                    RaceHeadlineMetricsRow(workout = workout)
                } else {
                    EpicHeadlineMetricsRow(workout = workout)
                }

                // 5. Compact Attached Workout Photo Strip (omitted completely when 0 photos)
                if (photos.isNotEmpty()) {
                    MilestoneWorkoutPhotoStrip(
                        workoutId = workout.id,
                        photos = photos,
                        onPhotoClick = onClick
                    )
                }

                // 6. Story / Workout Notes Front-and-Center
                if (storyText != null) {
                    MilestoneStoryCallout(
                        storyText = storyText,
                        accentColor = accentColor
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MilestoneWorkoutCardHeader(
    workout: WorkoutData,
    resolvedHeader: ResolvedMilestoneCardHeader,
    headerSportLabel: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(
            painter = painterResource(id = resolvedHeader.sportIconResId),
            contentDescription = headerSportLabel,
            modifier = Modifier.size(32.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = resolvedHeader.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = workout.formattedDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = headerSportLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                if (workout.race) {
                    MilestoneDistinctionBadge(isRace = true)
                }
                if (workout.epic) {
                    MilestoneDistinctionBadge(isRace = false)
                }
            }
        }
    }
}

/**
 * Compact Official Race Result Strip rendered on Race showcase cards (`REQ-REV-019.5`, `ATT-9843`).
 *
 * Highlights official distance category, official chip time, optional bib badge, overall placement
 * & top percentile, and age-group/gender placement pills with celebratory `#1–#3` podium styling.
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

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.officialResultStrip(workoutId)),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (hasHeadlineRow) {
                OfficialResultHeadlineRow(
                    workoutId = workoutId,
                    distanceLabel = distanceLabel,
                    officialTimeText = officialTimeText,
                    bib = bib
                )
            }
            raceResult.triathlonSplits?.takeIf { it.hasAnySplit() }?.let { splits ->
                com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsDisplayStrip(
                    splits = splits
                )
            }
            if (hasPlacementRow) {
                OfficialResultPlacementsRow(
                    workoutId = workoutId,
                    raceResult = raceResult
                )
            }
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
private fun OfficialResultHeadlineRow(
    workoutId: Long,
    distanceLabel: String?,
    officialTimeText: String?,
    bib: String?
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.EmojiEvents,
            contentDescription = stringResource(R.string.race_result_summary_title),
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(16.dp)
        )
        if (distanceLabel != null) {
            OfficialDistancePill(workoutId = workoutId, label = distanceLabel)
        }
        if (officialTimeText != null) {
            Text(
                text = officialTimeText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(MilestoneTestTags.officialTime(workoutId))
            )
        }
        if (bib != null) {
            OfficialBibPill(workoutId = workoutId, bib = bib)
        }
    }
}

@Composable
private fun OfficialDistancePill(workoutId: Long, label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .testTag(MilestoneTestTags.officialDistanceBadge(workoutId))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun OfficialBibPill(workoutId: Long, bib: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .testTag(MilestoneTestTags.bibBadge(workoutId))
    ) {
        Text(
            text = stringResource(R.string.race_result_bib_badge, bib),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val containerColor = podiumColors?.container ?: MaterialTheme.colorScheme.secondaryContainer
    val contentColor = podiumColors?.onContainer ?: MaterialTheme.colorScheme.onSecondaryContainer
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
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (podiumColors != null) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact edge-rounded horizontal photo strip displayed on [MilestoneWorkoutCard] whenever
 * `photos.isNotEmpty()` (`REQ-REV-019.6`, `ATT-9843`).
 *
 * Thumbnail bitmaps decode strictly off the main thread (`Dispatchers.IO`) via
 * [PhotoTrackOverlayComposer.decodeSampledBitmap].
 */
@Composable
private fun MilestoneWorkoutPhotoStrip(
    workoutId: Long,
    photos: List<WorkoutPhotoEntry>,
    onPhotoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.photoStrip(workoutId)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(
            items = photos,
            key = { index, photo -> if (photo.id > 0L) photo.id else -(index + 1L) }
        ) { index, photo ->
            MilestonePhotoThumbnail(
                workoutId = workoutId,
                index = index,
                photo = photo,
                onClick = onPhotoClick
            )
        }
    }
}

@Composable
private fun MilestonePhotoThumbnail(
    workoutId: Long,
    index: Int,
    photo: WorkoutPhotoEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetMaxDim = remember(density) {
        (SHOWCASE_PHOTO_THUMBNAIL_DP.value * density.density)
            .roundToInt()
            .coerceIn(SHOWCASE_PHOTO_MIN_DECODE_PX, SHOWCASE_PHOTO_MAX_DECODE_PX)
    }

    var bitmap by remember(photo.filePath, targetMaxDim) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(photo.filePath, targetMaxDim) { mutableStateOf(true) }

    LaunchedEffect(photo.filePath, targetMaxDim) {
        bitmap = withContext(Dispatchers.IO) {
            PhotoTrackOverlayComposer.decodeSampledBitmap(context, photo.uri, maxDim = targetMaxDim)
        }
        isLoading = false
    }

    val contentDescription = photo.caption?.trim()?.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.milestones_photo_thumbnail_cd, index + 1)

    Surface(
        modifier = modifier
            .size(SHOWCASE_PHOTO_THUMBNAIL_DP)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(MilestoneTestTags.photoThumbnail(workoutId, index)),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val loadedBitmap = bitmap
            if (loadedBitmap != null) {
                Image(
                    bitmap = loadedBitmap.asImageBitmap(),
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PhotoCamera,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun MilestoneDistinctionBadge(
    isRace: Boolean,
    modifier: Modifier = Modifier
) {
    val epicColors = TTColor.epicBadgeColors()
    val containerColor = if (isRace) MaterialTheme.colorScheme.tertiaryContainer else epicColors.container
    val contentColor = if (isRace) MaterialTheme.colorScheme.onTertiaryContainer else epicColors.onContainer
    val iconTint = if (isRace) MaterialTheme.colorScheme.onTertiaryContainer else epicColors.accent
    val icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome
    val label = stringResource(if (isRace) R.string.race_badge else R.string.epic_badge)
    val border = if (isRace) null else BorderStroke(0.75.dp, epicColors.accent.copy(alpha = 0.55f))

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun RaceHeadlineMetricsRow(
    workout: WorkoutData,
    modifier: Modifier = Modifier
) {
    val formatters = LocalMetricFormatter.current
    val isRun = workout.bSportType == BSportType.RUN
    val speedOrPaceLabel = stringResource(if (isRun) R.string.pace else R.string.speed)
    val speedOrPaceValue = when {
        workout.avgSpeedMps <= 0.0 -> "--"
        isRun -> formatters.pace.format_with_units(1.0 / workout.avgSpeedMps)
        else -> formatters.speed.format_with_units(workout.avgSpeedMps)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_time_active,
                label = stringResource(R.string.time_active),
                value = formatters.time.format(workout.activeTimeSec),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
            MetricItem(
                iconRes = R.drawable.ic_distance,
                label = stringResource(R.string.distance),
                value = formatters.distance.format_with_units(workout.totalDistance),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_speed,
                label = speedOrPaceLabel,
                value = speedOrPaceValue,
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                modifier = Modifier.weight(1f)
            )
            val npWatts = workout.normalizedPowerWatts
            if (npWatts != null && npWatts > 0.0) {
                MetricItem(
                    iconRes = null,
                    label = stringResource(R.string.normalized_power_short),
                    value = stringResource(R.string.workout_power_value_watts_format, npWatts),
                    layout = MetricLayout.VERTICAL,
                    modifier = Modifier.weight(1f)
                )
            } else if (workout.ascentMeters > 0L) {
                MetricItem(
                    iconRes = R.drawable.ic_ascent,
                    label = stringResource(R.string.ascent_short),
                    value = formatters.altitude.format_with_units(workout.ascentMeters),
                    layout = MetricLayout.VERTICAL,
                    iconSize = 20.dp,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun EpicHeadlineMetricsRow(
    workout: WorkoutData,
    modifier: Modifier = Modifier
) {
    val formatters = LocalMetricFormatter.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_distance,
                label = stringResource(R.string.distance),
                value = formatters.distance.format_with_units(workout.totalDistance),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
            MetricItem(
                iconRes = R.drawable.ic_ascent,
                label = stringResource(R.string.ascent_short),
                value = formatters.altitude.format_with_units(workout.ascentMeters),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                isPrimary = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricItem(
                iconRes = R.drawable.ic_time_active,
                label = stringResource(R.string.time_active),
                value = formatters.time.format(workout.activeTimeSec),
                layout = MetricLayout.VERTICAL,
                iconSize = 20.dp,
                modifier = Modifier.weight(1f)
            )
            val isRun = workout.bSportType == BSportType.RUN
            if (workout.avgSpeedMps > 0.0) {
                MetricItem(
                    iconRes = R.drawable.ic_speed,
                    label = stringResource(if (isRun) R.string.pace else R.string.speed),
                    value = if (isRun) {
                        formatters.pace.format_with_units(1.0 / workout.avgSpeedMps)
                    } else {
                        formatters.speed.format_with_units(workout.avgSpeedMps)
                    },
                    layout = MetricLayout.VERTICAL,
                    iconSize = 20.dp,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun MilestoneStoryCallout(
    storyText: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MilestoneTestTags.WORKOUT_NOTES),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor.copy(alpha = 0.8f))
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.milestones_notes_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = storyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Localized empty state placeholder explaining how to tag workouts as Race or Epic in Edit Workout
 * (`REQ-REV-019.4`, `ATT-9023`).
 */
@Composable
fun MilestoneEmptyState(
    tab: MilestoneTab,
    modifier: Modifier = Modifier
) {
    val isRace = tab == MilestoneTab.RACES
    EmptyStatePlaceholder(
        message = stringResource(
            if (isRace) R.string.milestones_empty_races_title else R.string.milestones_empty_epics_title
        ),
        hint = stringResource(
            if (isRace) R.string.milestones_empty_races_hint else R.string.milestones_empty_epics_hint
        ),
        icon = if (isRace) Icons.Filled.EmojiEvents else Icons.Filled.AutoAwesome,
        modifier = modifier.testTag(
            if (isRace) MilestoneTestTags.EMPTY_RACES else MilestoneTestTags.EMPTY_EPICS
        )
    )
}

// --- PREVIEWS (Design Guidelines §4: Light & Dark, Populated & Empty) ---

private fun previewSampleRaceWorkout(): WorkoutData = WorkoutData(
    id = 101L,
    finished = true,
    fileBaseName = "race_preview",
    workoutName = "Berlin Half Marathon",
    sportId = 1L,
    sportName = "Running",
    bSportType = BSportType.RUN,
    startTimeS = 1_760_000_000L,
    formattedDate = "12.10.2026",
    formattedTime = "09:15",
    localDateTime = LocalDateTime.of(2026, 10, 12, 9, 15),
    equipmentName = "Carbon Racers",
    equipmentId = 1L,
    commute = false,
    trainer = false,
    race = true,
    epic = true,
    mapPolyline = "",
    encodedAltitudes = "",
    encodedDistances = "",
    uploadToStrava = 0,
    totalDistance = 21_100.0,
    maxDisplacement = 8_500.0,
    activeTimeSec = 5_112L,
    totalTimeSec = 5_112L,
    avgSpeedMps = 4.127,
    ascentMeters = 95L,
    descentMeters = 92L,
    minAltitude = 34.0,
    maxAltitude = 68.0,
    description = "Negative split through Tiergarten and a strong final 3 km kick to a new personal best.",
    goal = "Sub 1:26",
    method = null,
    stravaSportName = "Run"
)

private fun previewSampleEpicWorkout(): WorkoutData = WorkoutData(
    id = 202L,
    finished = true,
    fileBaseName = "epic_preview",
    workoutName = "Stelvio & Gavia Alpine Loop",
    sportId = 2L,
    sportName = "Road Cycling",
    bSportType = BSportType.BIKE,
    startTimeS = 1_755_000_000L,
    formattedDate = "18.08.2026",
    formattedTime = "06:30",
    localDateTime = LocalDateTime.of(2026, 8, 18, 6, 30),
    equipmentName = "Endurance Road",
    equipmentId = 2L,
    commute = false,
    trainer = false,
    race = false,
    epic = true,
    mapPolyline = "",
    encodedAltitudes = "",
    encodedDistances = "",
    uploadToStrava = 0,
    totalDistance = 148_500.0,
    maxDisplacement = 42_000.0,
    activeTimeSec = 23_400L,
    totalTimeSec = 26_100L,
    avgSpeedMps = 6.346,
    ascentMeters = 3_840L,
    descentMeters = 3_840L,
    minAltitude = 1_120.0,
    maxAltitude = 2_758.0,
    description = "48 hairpins into thin mountain air at sunrise, followed by an unforgettable descent into Bormio.",
    goal = null,
    method = null,
    stravaSportName = "Ride"
)

@Preview(name = "Race Showcase Light", showBackground = true)
@Preview(name = "Race Showcase Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewRaceShowcase() {
    val sample = previewSampleRaceWorkout()
    val sampleResult = RaceResult(
        id = 1L,
        workoutId = sample.id,
        distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = 21_097.5,
        officialTimeMs = 5_112_000L,
        placeOverall = 14,
        totalFinishers = 1_240,
        ageGroup = "M40",
        placeAgeGroup = 2,
        totalAgeGroupFinishers = 180,
        bibNumber = "1482"
    )
    val samplePhotos = listOf(
        WorkoutPhotoEntry(id = 1L, workoutId = sample.id, filePath = "/preview/finish.jpg", caption = "Finish line"),
        WorkoutPhotoEntry(id = 2L, workoutId = sample.id, filePath = "/preview/medal.jpg", caption = "Medal")
    )
    ATrainingTrackerTheme {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MilestoneHallOfFameCard(
                    tab = MilestoneTab.RACES,
                    stats = calculateMilestoneAggregateStats(listOf(sample)),
                    officialStats = calculateRaceHallOfFameOfficialStats(listOf(sample), listOf(sampleResult))
                )
                MilestoneWorkoutCard(
                    workout = sample,
                    tab = MilestoneTab.RACES,
                    isPlayServiceAvailable = false,
                    onClick = {},
                    raceResult = sampleResult,
                    photos = samplePhotos
                )
            }
        }
    }
}

@Preview(name = "Epic Showcase Light", showBackground = true)
@Preview(name = "Epic Showcase Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewEpicShowcase() {
    val sample = previewSampleEpicWorkout()
    val samplePhotos = listOf(
        WorkoutPhotoEntry(id = 10L, workoutId = sample.id, filePath = "/preview/stelvio_1.jpg", caption = "Hairpins"),
        WorkoutPhotoEntry(id = 11L, workoutId = sample.id, filePath = "/preview/stelvio_2.jpg", caption = "Summit"),
        WorkoutPhotoEntry(id = 12L, workoutId = sample.id, filePath = "/preview/stelvio_3.jpg", caption = "Bormio")
    )
    ATrainingTrackerTheme {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MilestoneHallOfFameCard(
                    tab = MilestoneTab.EPICS,
                    stats = calculateMilestoneAggregateStats(listOf(sample))
                )
                MilestoneWorkoutCard(
                    workout = sample,
                    tab = MilestoneTab.EPICS,
                    isPlayServiceAvailable = false,
                    onClick = {},
                    photos = samplePhotos
                )
            }
        }
    }
}

@Preview(name = "Empty Race State Light", showBackground = true)
@Preview(name = "Empty Epic State Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewEmptyMilestoneState() {
    ATrainingTrackerTheme {
        Surface {
            MilestoneEmptyState(tab = MilestoneTab.RACES)
        }
    }
}
