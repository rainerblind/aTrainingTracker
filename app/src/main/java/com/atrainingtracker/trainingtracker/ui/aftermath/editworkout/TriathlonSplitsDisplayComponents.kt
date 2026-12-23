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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Deterministic semantics test tags for shared Triathlon sport selector, split editor, and split
 * display components (`REQ-REV-027`, `TST-REV-027`, `ATT-10032`).
 */
object TriathlonSplitsTestTags {
    const val SPORT_CHIP_ROW = "race_sport_chip_row"
    const val SPLITS_SECTION = "triathlon_splits_section"
    const val SPLITS_HEADER = "triathlon_splits_header"
    const val SWIM_TIME_FIELD = "triathlon_split_swim_time_field"
    const val SWIM_DISTANCE_FIELD = "triathlon_split_swim_distance_field"
    const val T1_TIME_FIELD = "triathlon_split_t1_time_field"
    const val BIKE_TIME_FIELD = "triathlon_split_bike_time_field"
    const val BIKE_DISTANCE_FIELD = "triathlon_split_bike_distance_field"
    const val T2_TIME_FIELD = "triathlon_split_t2_time_field"
    const val RUN_TIME_FIELD = "triathlon_split_run_time_field"
    const val RUN_DISTANCE_FIELD = "triathlon_split_run_distance_field"
    const val SUM_SPLITS_BUTTON = "triathlon_splits_sum_button"
    const val DISPLAY_STRIP = "triathlon_splits_display_strip"

    fun sportChip(sport: RaceSportType, tagPrefix: String = "race_sport"): String =
        "${tagPrefix}_${sport.storageKey}"

    fun displayPill(legKey: String): String = "triathlon_split_pill_$legKey"
}

/**
 * Wrapping 4-option Material 3 `FilterChip` selector for [RaceSportType] in canonical order
 * (`[Run, Bike, Triathlon, Other]` with `Other` strictly far right per `Design Guidelines §1.2`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RaceSportChipRow(
    selectedSport: RaceSportType,
    onSelectSport: (RaceSportType) -> Unit,
    modifier: Modifier = Modifier,
    @StringRes labelRes: Int = R.string.race_result_sport_label,
    rowTestTag: String = TriathlonSplitsTestTags.SPORT_CHIP_ROW,
    chipTagPrefix: String = "race_sport"
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(rowTestTag),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RaceSportType.CANONICAL_ORDER.forEach { sport ->
                FilterChip(
                    selected = selectedSport == sport,
                    onClick = { onSelectSport(sport) },
                    label = {
                        Text(
                            text = stringResource(sport.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                    ),
                    modifier = Modifier.testTag(TriathlonSplitsTestTags.sportChip(sport, chipTagPrefix))
                )
            }
        }
    }
}

/**
 * Compact structured tabular-numeral split strip rendering populated Swim / Bike / Run legs in
 * aligned equal-width columns with an optional compact T1 / T2 transitions line across Workout
 * Detail, Standalone Race Cards, Linked Race Showcase Cards, and History & Trends
 * (`REQ-REV-027.3.1`, `ATT-10737`).
 */
@Composable
fun TriathlonSplitsDisplayStrip(
    splits: TriathlonSplits,
    modifier: Modifier = Modifier,
    highlightedLegKey: String? = null,
    showTransitions: Boolean = true
) {
    if (!splits.hasAnySplit()) return
    val mainLegs = buildTriathlonMainLegEntries(splits)
    val transitions = if (showTransitions) buildTriathlonTransitionEntries(splits) else emptyList()
    if (mainLegs.isEmpty() && transitions.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
        modifier = modifier
            .fillMaxWidth()
            .testTag(TriathlonSplitsTestTags.DISPLAY_STRIP)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (mainLegs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    mainLegs.forEachIndexed { index, leg ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(26.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            )
                        }
                        val legWeight = when {
                            mainLegs.size == FULL_TRIATHLON_MAIN_LEG_COUNT && leg.key == "swim" ->
                                SWIM_LEG_COL_WEIGHT
                            mainLegs.size == FULL_TRIATHLON_MAIN_LEG_COUNT ->
                                OTHER_LEG_COL_WEIGHT
                            else -> 1f
                        }
                        TriathlonSplitLegCell(
                            leg = leg,
                            isHighlighted = highlightedLegKey != null && leg.key == highlightedLegKey,
                            modifier = Modifier.weight(legWeight)
                        )
                    }
                }
            }
            if (transitions.isNotEmpty()) {
                if (mainLegs.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                TriathlonTransitionsRow(transitions = transitions)
            }
        }
    }
}

private const val FULL_TRIATHLON_MAIN_LEG_COUNT = 3
private const val SWIM_LEG_COL_WEIGHT = 1.12f
private const val OTHER_LEG_COL_WEIGHT = 0.94f

private data class TriathlonSplitEntry(
    val key: String,
    val label: String,
    val time: String
)

@Composable
private fun TriathlonSplitLegCell(
    leg: TriathlonSplitEntry,
    isHighlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(horizontal = 2.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(TriathlonSplitsTestTags.displayPill(leg.key)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = leg.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Normal,
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = leg.time,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold,
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TriathlonTransitionsRow(
    transitions: List<TriathlonSplitEntry>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        transitions.forEach { tr ->
            Text(
                text = "${tr.label} ${tr.time}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .semantics(mergeDescendants = true) {}
                    .testTag(TriathlonSplitsTestTags.displayPill(tr.key))
            )
        }
    }
}

@Composable
private fun buildTriathlonMainLegEntries(splits: TriathlonSplits): List<TriathlonSplitEntry> = buildList {
    splits.swimTimeMs?.takeIf { it > 0L }?.let { ms ->
        add(
            TriathlonSplitEntry(
                key = "swim",
                label = stringResource(R.string.race_result_split_swim),
                time = RaceResultFormatting.formatOfficialTime(ms)
            )
        )
    }
    splits.bikeTimeMs?.takeIf { it > 0L }?.let { ms ->
        add(
            TriathlonSplitEntry(
                key = "bike",
                label = stringResource(R.string.race_result_split_bike),
                time = RaceResultFormatting.formatOfficialTime(ms)
            )
        )
    }
    splits.runTimeMs?.takeIf { it > 0L }?.let { ms ->
        add(
            TriathlonSplitEntry(
                key = "run",
                label = stringResource(R.string.race_result_split_run),
                time = RaceResultFormatting.formatOfficialTime(ms)
            )
        )
    }
}

@Composable
private fun buildTriathlonTransitionEntries(splits: TriathlonSplits): List<TriathlonSplitEntry> = buildList {
    splits.t1TimeMs?.takeIf { it > 0L }?.let { ms ->
        add(
            TriathlonSplitEntry(
                key = "t1",
                label = stringResource(R.string.race_result_split_t1),
                time = RaceResultFormatting.formatOfficialTime(ms)
            )
        )
    }
    splits.t2TimeMs?.takeIf { it > 0L }?.let { ms ->
        add(
            TriathlonSplitEntry(
                key = "t2",
                label = stringResource(R.string.race_result_split_t2),
                time = RaceResultFormatting.formatOfficialTime(ms)
            )
        )
    }
}

@Preview(name = "Triathlon Splits Light", showBackground = true)
@Preview(name = "Triathlon Splits Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TriathlonSplitsComponentsPreview() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RaceSportChipRow(selectedSport = RaceSportType.TRIATHLON, onSelectSport = {})
                TriathlonSplitsEditorSection(
                    splitsForm = TriathlonSplitsFormState(
                        swimTimeText = "28:15",
                        swimDistanceText = "1500",
                        t1TimeText = "02:10",
                        bikeTimeText = "1:08:40",
                        bikeDistanceText = "40",
                        t2TimeText = "01:45",
                        runTimeText = "41:20",
                        runDistanceText = "10"
                    ),
                    units = MyUnits.METRIC,
                    errors = TriathlonSplitsValidationErrors(),
                    showValidation = false,
                    onSplitsChange = {},
                    onApplySumToOfficialTime = {}
                )
                TriathlonSplitsDisplayStrip(
                    splits = TriathlonSplits(
                        swimTimeMs = 1_695_000L,
                        t1TimeMs = 130_000L,
                        bikeTimeMs = 4_120_000L,
                        t2TimeMs = 105_000L,
                        runTimeMs = 2_480_000L
                    )
                )
            }
        }
    }
}
