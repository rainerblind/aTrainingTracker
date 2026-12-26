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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale

private const val SPOTLIGHT_CARD_RADIUS_DP = 12
private const val SPOTLIGHT_TILE_RADIUS_DP = 8
private const val SPOTLIGHT_PILL_ALPHA = 0.14f
private const val SPOTLIGHT_DIVIDER_ALPHA = 0.4f
private const val EPIC_THUMB_SIZE_DP = 56
private const val EPIC_STORY_MAX_LINES = 2
private const val EPIC_METRICS_MAX_LINES = 2
private const val CTA_MAX_LINES = 2

/**
 * Races & Epics Spotlight card surfacing official `RaceResults` PRs, podium/placement stats,
 * standout `EPIC = 1` workouts with drill-down, and direct cross-navigation to
 * `RacesAndEpicsScreen` (`REQ-SPT-007.1`, `ATT-9840`).
 */
@Composable
fun RacesAndEpicsSpotlightCard(
    spotlight: SportingRaceAndEpicSpotlight,
    isImperial: Boolean,
    onWorkoutClick: (Long) -> Unit,
    onViewAllRacesAndEpics: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!spotlight.hasContent) return
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    val locale = LocalConfiguration.current.safePrimaryLocale()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_races_epics_card"),
        shape = RoundedCornerShape(SPOTLIGHT_CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardSurface),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RacesAndEpicsHeader(spotlight = spotlight, palette = palette)
            if (spotlight.bestPlacement != null) {
                BestPlacementBanner(
                    spotlight = spotlight,
                    palette = palette,
                    locale = locale,
                    onWorkoutClick = onWorkoutClick
                )
            }
            if (spotlight.racePrs.isNotEmpty()) {
                RacePrsBlock(
                    racePrs = spotlight.racePrs,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick
                )
            }
            if (spotlight.epicWorkouts.isNotEmpty()) {
                if (spotlight.racePrs.isNotEmpty() || spotlight.bestPlacement != null) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = SPOTLIGHT_DIVIDER_ALPHA)
                    )
                }
                EpicsHighlightBlock(
                    epics = spotlight.epicWorkouts,
                    isImperial = isImperial,
                    locale = locale,
                    palette = palette,
                    onWorkoutClick = onWorkoutClick
                )
            }
            ViewAllRacesEpicsButton(onClick = onViewAllRacesAndEpics)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RacesAndEpicsHeader(
    spotlight: SportingRaceAndEpicSpotlight,
    palette: TTColor.SportingJourneyPalette
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.sporting_journey_races_epics_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        if (spotlight.totalRacesCount > 0 || spotlight.podiumCount > 0) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (spotlight.totalRacesCount > 0) {
                    SpotlightStatPill(
                        label = stringResource(
                            R.string.sporting_journey_races_summary,
                            spotlight.totalRacesCount
                        ),
                        accent = palette.circadianAccent
                    )
                }
                if (spotlight.podiumCount > 0) {
                    SpotlightStatPill(
                        label = stringResource(
                            R.string.sporting_journey_races_podiums_count,
                            spotlight.podiumCount
                        ),
                        accent = palette.accent
                    )
                }
            }
        }
    }
}

@Composable
private fun SpotlightStatPill(
    label: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp),
        color = accent.copy(alpha = SPOTLIGHT_PILL_ALPHA)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun BestPlacementBanner(
    spotlight: SportingRaceAndEpicSpotlight,
    palette: TTColor.SportingJourneyPalette,
    locale: Locale,
    onWorkoutClick: (Long) -> Unit
) {
    val context = LocalContext.current
    val placementLabel = SportingJourneyBadgeCatalog.formatPodiumPlacement(
        context = context,
        placement = spotlight.bestPlacement,
        locale = locale
    )
    if (placementLabel.isBlank()) return
    val workoutId = spotlight.bestPlacementWorkoutId
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp))
            .clickable(enabled = workoutId != null) { workoutId?.let(onWorkoutClick) }
            .testTag("sporting_journey_best_placement_row"),
        shape = RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp),
        color = palette.accentContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MilitaryTech,
                contentDescription = null,
                tint = palette.onAccentContainer,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.sporting_journey_races_best_placement, placementLabel),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.onAccentContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                spotlight.bestPlacementEventName?.takeIf { it.isNotBlank() }?.let { eventName ->
                    Text(
                        text = eventName,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onAccentContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (workoutId != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.onAccentContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun RacePrsBlock(
    racePrs: List<SportingRacePr>,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.sporting_journey_races_prs_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        racePrs.forEach { pr ->
            RacePrRow(pr = pr, palette = palette, onWorkoutClick = onWorkoutClick)
        }
    }
}

@Composable
private fun RacePrRow(
    pr: SportingRacePr,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp))
            .clickable(enabled = pr.workoutId != null) { pr.workoutId?.let(onWorkoutClick) }
            .testTag("sporting_journey_race_pr_${pr.preset.categoryKey}"),
        shape = RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(pr.preset.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(pr.eventName, pr.dateFormatted).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = RaceResultFormatting.formatOfficialTime(pr.officialTimeMs),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    maxLines = 1,
                    softWrap = false
                )
                if (pr.workoutId != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EpicsHighlightBlock(
    epics: List<SportingEpicHighlight>,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = palette.powerAccent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.sporting_journey_epics_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        epics.forEach { epic ->
            EpicHighlightRow(
                epic = epic,
                isImperial = isImperial,
                locale = locale,
                palette = palette,
                onWorkoutClick = onWorkoutClick
            )
        }
    }
}

@Composable
private fun EpicHighlightRow(
    epic: SportingEpicHighlight,
    isImperial: Boolean,
    locale: Locale,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    val distText = formatJourneyDistance(epic.distanceKm, decimals = 1, isImperial = isImperial, locale = locale)
        .replace(' ', '\u00A0')
    val elevText = if (epic.elevationM > 0) {
        formatJourneyElevation(epic.elevationM, isImperial = isImperial, locale = locale)
            .replace(' ', '\u00A0')
    } else {
        null
    }
    val metricsLine = listOfNotNull(epic.dateFormatted.takeIf { it.isNotBlank() }, distText, elevText)
        .joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp))
            .clickable { onWorkoutClick(epic.workoutId) }
            .testTag("sporting_journey_epic_row_${epic.workoutId}"),
        shape = RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp),
        color = palette.statSurface,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EpicThumbnailBox(filePath = epic.photoFilePath, name = epic.name)
            EpicTextColumn(
                epic = epic,
                metricsLine = metricsLine,
                palette = palette,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EpicThumbnailBox(filePath: String?, name: String) {
    if (filePath.isNullOrBlank()) return
    Box(
        modifier = Modifier
            .size(EPIC_THUMB_SIZE_DP.dp)
            .clip(RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp))
    ) {
        SampledPhotoThumbnail(
            filePath = filePath,
            contentDescription = name,
            targetDp = EPIC_THUMB_SIZE_DP.dp
        )
    }
}

@Composable
private fun EpicTextColumn(
    epic: SportingEpicHighlight,
    metricsLine: String,
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = epic.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = metricsLine,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = palette.accent,
            maxLines = EPIC_METRICS_MAX_LINES,
            overflow = TextOverflow.Ellipsis
        )
        epic.storyCallout?.takeIf { it.isNotBlank() }?.let { story ->
            Text(
                text = story,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = EPIC_STORY_MAX_LINES,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ViewAllRacesEpicsButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_view_all_races_epics"),
        shape = RoundedCornerShape(SPOTLIGHT_TILE_RADIUS_DP.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_races_epics_cta),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = CTA_MAX_LINES,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
    }
}

private const val PREVIEW_RACE_10K_MS = 2_385_000L
private const val PREVIEW_RACE_TOTAL = 4
private const val PREVIEW_RACE_PODIUMS = 2
private const val PREVIEW_EPIC_KM = 164.2
private const val PREVIEW_EPIC_ELEV_M = 2_840

private fun previewRacesAndEpicsSpotlight(): SportingRaceAndEpicSpotlight = SportingRaceAndEpicSpotlight(
    racePrs = listOf(
        SportingRacePr(
            preset = RaceDistancePreset.PRESET_10K,
            officialTimeMs = PREVIEW_RACE_10K_MS,
            eventName = "City 10K",
            dateFormatted = "18 Oct 2025",
            workoutId = 1L
        )
    ),
    epicWorkouts = listOf(
        SportingEpicHighlight(
            workoutId = 2L,
            name = "Black Forest Gran Fondo",
            dateFormatted = "06 Jul 2025",
            distanceKm = PREVIEW_EPIC_KM,
            elevationM = PREVIEW_EPIC_ELEV_M,
            storyCallout = "Long alpine climbs through summer mist."
        )
    ),
    totalRacesCount = PREVIEW_RACE_TOTAL,
    podiumCount = PREVIEW_RACE_PODIUMS,
    bestPlacement = PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, PREVIEW_RACE_PODIUMS),
    bestPlacementEventName = "City 10K",
    bestPlacementWorkoutId = 1L
)

@Preview(name = "Races & Epics Light", showBackground = true, widthDp = 360)
@Composable
private fun RacesAndEpicsSpotlightLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        RacesAndEpicsSpotlightCard(
            spotlight = previewRacesAndEpicsSpotlight(),
            isImperial = false,
            onWorkoutClick = {},
            onViewAllRacesAndEpics = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Races & Epics Dark", showBackground = true, widthDp = 360)
@Composable
private fun RacesAndEpicsSpotlightDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        RacesAndEpicsSpotlightCard(
            spotlight = previewRacesAndEpicsSpotlight(),
            isImperial = false,
            onWorkoutClick = {},
            onViewAllRacesAndEpics = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Races & Epics AMOLED Imperial", showBackground = true, widthDp = 360)
@Composable
private fun RacesAndEpicsSpotlightAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        RacesAndEpicsSpotlightCard(
            spotlight = previewRacesAndEpicsSpotlight(),
            isImperial = true,
            onWorkoutClick = {},
            onViewAllRacesAndEpics = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
