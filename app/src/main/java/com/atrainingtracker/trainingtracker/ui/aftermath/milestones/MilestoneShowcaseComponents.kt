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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutPathPreviewMap
import com.atrainingtracker.trainingtracker.ui.components.EmptyStatePlaceholder
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import java.time.LocalDateTime

/**
 * Celebratory Hall-of-Fame aggregate summary card displayed at the top of each milestone tab
 * (`REQ-REV-019.3`, `ATT-9023`).
 *
 * Uses competition Royal Blue (`tertiaryContainer` / `tertiary`) for [MilestoneTab.RACES] and
 * warm gold/amber (`TTColor.epicBadgeColors()`) for [MilestoneTab.EPICS], ensuring Light, Dark,
 * and AMOLED parity with zero inline hex literals.
 */
@Composable
fun MilestoneHallOfFameCard(
    tab: MilestoneTab,
    stats: MilestoneAggregateStats,
    modifier: Modifier = Modifier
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
    modifier: Modifier = Modifier
) {
    val isRaceTab = tab == MilestoneTab.RACES
    val epicColors = TTColor.epicBadgeColors()
    val accentColor = if (isRaceTab) {
        MaterialTheme.colorScheme.tertiary
    } else {
        epicColors.accent
    }
    val storyText = resolveMilestoneStoryText(workout)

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = workout.bSportType.iconResId),
                        contentDescription = workout.sportName,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = workout.workoutName,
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
                                text = workout.sportName,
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

                // 2. Route / Map Preview (when GPS polyline is present and Play Services are available)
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

                // 3. Headline Telemetry Metrics differentiated for Races vs. Epics
                if (isRaceTab) {
                    RaceHeadlineMetricsRow(workout = workout)
                } else {
                    EpicHeadlineMetricsRow(workout = workout)
                }

                // 4. Story / Workout Notes Front-and-Center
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
private fun MilestoneStoryCallout(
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
    ATrainingTrackerTheme {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MilestoneHallOfFameCard(
                    tab = MilestoneTab.RACES,
                    stats = calculateMilestoneAggregateStats(listOf(sample))
                )
                MilestoneWorkoutCard(
                    workout = sample,
                    tab = MilestoneTab.RACES,
                    isPlayServiceAvailable = false,
                    onClick = {}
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
                    onClick = {}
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
