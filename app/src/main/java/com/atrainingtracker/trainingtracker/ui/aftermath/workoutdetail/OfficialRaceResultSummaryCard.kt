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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsDisplayStrip
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter

/**
 * Deterministic semantics test tags for [OfficialRaceResultSummaryCard] (`REQ-WKO-040.4`, `ATT-9026`).
 */
object OfficialRaceResultSummaryTestTags {
    const val CARD = "official_race_result_summary_card"
    const val DISTANCE_BADGE = "official_race_result_summary_distance"
    const val OFFICIAL_TIME = "official_race_result_summary_time"
    const val OFFICIAL_PACE_OR_SPEED = "official_race_result_summary_pace_or_speed"
    const val OVERALL_PLACEMENT = "official_race_result_summary_overall"
    const val AG_PLACEMENT = "official_race_result_summary_ag"
    const val GENDER_PLACEMENT = "official_race_result_summary_gender"
    const val BIB_BADGE = "official_race_result_summary_bib"
    const val RESULTS_LINK = "official_race_result_summary_link"
}

/**
 * Returns `true` when [raceResult] carries at least one user-visible official race attribute
 * suitable for display in [OfficialRaceResultSummaryCard].
 */
fun RaceResult.hasDisplayableOfficialSummary(): Boolean {
    val hasPreset = RaceDistancePreset.fromCategoryKey(distanceCategory)
        ?.takeIf { it != RaceDistancePreset.PRESET_CUSTOM } != null
    val hasDistance = officialDistanceM != null && officialDistanceM.isFinite() && officialDistanceM > 0.0
    val hasTime = officialTimeMs != null && officialTimeMs > 0L
    val hasPlacements = (placeOverall != null && placeOverall > 0) ||
        (placeAgeGroup != null && placeAgeGroup > 0) ||
        (placeGender != null && placeGender > 0)
    val hasBib = !bibNumber.isNullOrBlank()
    val hasValidUrl = resultsUrl?.let { RaceResultFormatting.isValidResultsUrl(it) } == true
    return hasPreset || hasDistance || hasTime || hasPlacements || hasBib || hasValidUrl || hasAnyTriathlonSplit()
}

/**
 * Compact Official Result summary card shown in Workout Detail (`WorkoutDetailTabbedContent`)
 * whenever `workoutData.race == true` and a persisted [RaceResult] exists (`REQ-WKO-040.4`, `ATT-9026`).
 */
@Composable
fun OfficialRaceResultSummaryCard(
    raceResult: RaceResult,
    bSportType: BSportType,
    modifier: Modifier = Modifier,
    onOpenResultsUrl: ((String) -> Unit)? = null
) {
    if (!raceResult.hasDisplayableOfficialSummary()) return

    val formatters = LocalMetricFormatter.current
    val uriHandler = LocalUriHandler.current

    val preset = RaceDistancePreset.fromCategoryKey(raceResult.distanceCategory)
    val distanceLabel: String? = when {
        preset != null && preset != RaceDistancePreset.PRESET_CUSTOM -> stringResource(preset.labelRes)
        raceResult.officialDistanceM != null && raceResult.officialDistanceM.isFinite() && raceResult.officialDistanceM > 0.0 ->
            formatters.distance.format_with_units(raceResult.officialDistanceM)
        else -> null
    }

    val effectiveDistanceM = raceResult.officialDistanceM
        ?.takeIf { it.isFinite() && it > 0.0 }
        ?: preset?.officialDistanceM
    val officialTimeMs = raceResult.officialTimeMs?.takeIf { it > 0L }
    val officialTimeText = officialTimeMs?.let { RaceResultFormatting.formatOfficialTime(it) }

    val resolvedRaceSport = RaceSportType.fromStorageKey(raceResult.bSport, bSportType)
    val derivedPaceOrSpeed: String? = if (
        resolvedRaceSport != RaceSportType.TRIATHLON &&
        effectiveDistanceM != null &&
        officialTimeMs != null
    ) {
        val officialTimeSec = officialTimeMs / 1000.0
        val speedMps = effectiveDistanceM / officialTimeSec
        if (speedMps.isFinite() && speedMps > 0.0) {
            if (resolvedRaceSport == RaceSportType.RUN) {
                val paceSecPerMeter = officialTimeSec / effectiveDistanceM
                formatters.pace.format_with_units(paceSecPerMeter)
            } else {
                formatters.speed.format_with_units(speedMps)
            }
        } else null
    } else null

    val overallText = formatPlacementLine(
        place = raceResult.placeOverall,
        total = raceResult.totalFinishers,
        categoryLabel = stringResource(R.string.race_result_overall_category)
    )
    val agText = formatPlacementLine(
        place = raceResult.placeAgeGroup,
        total = raceResult.totalAgeGroupFinishers,
        categoryLabel = raceResult.ageGroup?.trim()?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.race_result_age_group_fallback)
    )
    val genderText = formatPlacementLine(
        place = raceResult.placeGender,
        total = raceResult.totalGenderFinishers,
        categoryLabel = stringResource(R.string.race_result_gender_category)
    )
    val validUrl = raceResult.resultsUrl?.trim()?.takeIf { RaceResultFormatting.isValidResultsUrl(it) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(OfficialRaceResultSummaryTestTags.CARD),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row: Trophy icon + "Official Result" + optional Bib pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.EmojiEvents,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.race_result_summary_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val bib = raceResult.bibNumber?.trim()?.takeIf { it.isNotEmpty() }
                if (bib != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {}
                            .testTag(OfficialRaceResultSummaryTestTags.BIB_BADGE)
                    ) {
                        Text(
                            text = stringResource(R.string.race_result_bib_badge, bib),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Headline performance row: Distance category + Official Time + Official Pace/Speed
            if (distanceLabel != null || officialTimeText != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    if (distanceLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .semantics(mergeDescendants = true) {}
                                .testTag(OfficialRaceResultSummaryTestTags.DISTANCE_BADGE)
                        ) {
                            Text(
                                text = distanceLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (officialTimeText != null) {
                        Text(
                            text = officialTimeText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.testTag(OfficialRaceResultSummaryTestTags.OFFICIAL_TIME)
                        )
                    }
                    if (derivedPaceOrSpeed != null) {
                        Text(
                            text = derivedPaceOrSpeed,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.testTag(OfficialRaceResultSummaryTestTags.OFFICIAL_PACE_OR_SPEED)
                        )
                    }
                }
            }

            // Optional Triathlon Swim / T1 / Bike / T2 / Run split breakdown (REQ-REV-027.3)
            raceResult.triathlonSplits?.takeIf { it.hasAnySplit() }?.let { splits ->
                TriathlonSplitsDisplayStrip(splits = splits)
            }

            // Placements & Top-% percentiles
            if (overallText != null || agText != null || genderText != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (overallText != null) {
                        Text(
                            text = overallText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag(OfficialRaceResultSummaryTestTags.OVERALL_PLACEMENT)
                        )
                    }
                    if (agText != null) {
                        Text(
                            text = agText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(OfficialRaceResultSummaryTestTags.AG_PLACEMENT)
                        )
                    }
                    if (genderText != null) {
                        Text(
                            text = genderText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(OfficialRaceResultSummaryTestTags.GENDER_PLACEMENT)
                        )
                    }
                }
            }

            // Optional clickable Official Results link
            if (validUrl != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (onOpenResultsUrl != null) {
                                onOpenResultsUrl(validUrl)
                            } else {
                                runCatching { uriHandler.openUri(validUrl) }
                            }
                        }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .testTag(OfficialRaceResultSummaryTestTags.RESULTS_LINK),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.race_result_open_link),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun formatPlacementLine(
    place: Int?,
    total: Int?,
    categoryLabel: String
): String? {
    if (place == null || place < 1) return null
    val pct = if (total != null && total >= place) {
        RaceResultFormatting.formatTopPercentile(place, total)
    } else {
        null
    }
    return if (total != null && pct != null) {
        stringResource(
            R.string.race_result_placement_with_total_and_pct,
            place,
            total,
            categoryLabel,
            pct
        )
    } else {
        stringResource(R.string.race_result_placement_only, place, categoryLabel)
    }
}

@Preview(name = "Official Result Summary Light", showBackground = true)
@Preview(name = "Official Result Summary Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OfficialRaceResultSummaryCardPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            OfficialRaceResultSummaryCard(
                raceResult = RaceResult(
                    workoutId = 42L,
                    distanceCategory = RaceDistanceCategory.CAT_10K,
                    officialDistanceM = 10_000.0,
                    officialTimeMs = (42 * 60 + 18) * 1000L,
                    placeOverall = 14,
                    totalFinishers = 320,
                    ageGroup = "M40-44",
                    placeAgeGroup = 3,
                    totalAgeGroupFinishers = 45,
                    placeGender = 11,
                    totalGenderFinishers = 190,
                    bibNumber = "1482",
                    resultsUrl = "https://results.example.org/10k/1482"
                ),
                bSportType = BSportType.RUN,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
